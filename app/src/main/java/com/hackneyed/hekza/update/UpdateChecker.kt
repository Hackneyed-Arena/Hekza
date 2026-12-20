package com.hackneyed.hekza.update

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** A newer GitHub release with a downloadable APK. */
data class AppUpdate(
    val versionName: String,
    val changelog: List<String>,
    val apkUrl: String,
    val apkSizeBytes: Long,
    val publishedAt: String,
)

/**
 * Checks the public GitHub Releases of the Hekza repository for a newer
 * version and downloads its APK.
 *
 * Release convention: tag releases with the same version as `versionName` in
 * app/build.gradle.kts (e.g. tag `1.1` for `1.1`), put the changelog in the
 * release body, and attach the APK asset.
 */
object UpdateChecker {
    /** Repository whose GitHub Releases host the APKs. Must be public. */
    private const val REPO = "Hackneyed-Arena/Hekza"
    private const val LATEST_RELEASE_URL = "https://api.github.com/repos/$REPO/releases/latest"
    private const val USER_AGENT = "Hekza-Updater"

    suspend fun checkForUpdate(currentVersion: String): AppUpdate? =
        withContext(Dispatchers.IO) {
            val json = runCatching { fetchReleaseJson() }.getOrNull()
                ?.takeIf { it.isNotBlank() } ?: return@withContext null
            runCatching { parseRelease(json, currentVersion, Build.SUPPORTED_ABIS.toList()) }
                .getOrNull()
        }

    private fun fetchReleaseJson(): String {
        val connection = (URL(LATEST_RELEASE_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", USER_AGENT)
        }
        return try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) ""
            else connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    internal fun parseRelease(
        json: String,
        currentVersion: String,
        abis: List<String>,
    ): AppUpdate? {
        val release = JSONObject(json)
        val version = normalizeVersion(release.optString("tag_name")) ?: return null
        if (!isNewerVersion(version, currentVersion)) return null
        val assets = release.optJSONArray("assets") ?: return null
        val apks = (0 until assets.length()).mapNotNull { index ->
            val asset = assets.optJSONObject(index) ?: return@mapNotNull null
            val name = asset.optString("name")
            if (!name.endsWith(".apk", ignoreCase = true)) return@mapNotNull null
            Triple(name, asset.optString("browser_download_url"), asset.optLong("size"))
        }
        val chosen = pickApkAsset(apks.map { it.first }, abis) ?: return null
        val (_, url, size) = apks.first { it.first == chosen }
        if (url.isBlank()) return null
        return AppUpdate(
            versionName = version,
            changelog = changelogLines(release.optString("body")),
            apkUrl = url,
            apkSizeBytes = size,
            publishedAt = release.optString("published_at"),
        )
    }

    /** "v1.2.3" -> "1.2.3"; null when there is no leading number. */
    internal fun normalizeVersion(tag: String): String? {
        val cleaned = tag.trim().removePrefix("v").removePrefix("V")
        if (cleaned.isEmpty() || !cleaned.first().isDigit()) return null
        return cleaned.substringBefore('-').substringBefore('+')
    }

    /** Numeric dotted-version comparison: true when [available] > [current]. */
    internal fun isNewerVersion(available: String, current: String): Boolean {
        fun parts(v: String) = v.split('.').map { part ->
            part.takeWhile { it.isDigit() }.toIntOrNull() ?: 0
        }
        val a = parts(available)
        val b = parts(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /** Picks the APK asset matching the device ABI, or the only/universal one. */
    internal fun pickApkAsset(names: List<String>, abis: List<String>): String? {
        val apks = names.filter { it.endsWith(".apk", ignoreCase = true) }
        if (apks.isEmpty()) return null
        for (abi in abis) {
            apks.firstOrNull {
                it.contains("-$abi-", ignoreCase = true) || it.contains("-$abi.", ignoreCase = true)
            }?.let { return it }
        }
        for (abi in abis) {
            apks.firstOrNull { it.contains(abi, ignoreCase = true) }?.let { return it }
        }
        apks.firstOrNull { it.contains("universal", ignoreCase = true) }?.let { return it }
        return apks.singleOrNull()
    }

    /** Markdown release body -> plain lines for the dialog. */
    internal fun changelogLines(body: String): List<String> =
        body.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .filterNot { it.startsWith("#") }
            .map { it.removePrefix("- ").removePrefix("* ").trim() }
            .filter { it.isNotEmpty() }
            .take(12)
            .toList()

    /**
     * Downloads the APK, reporting progress, and returns it only if it is
     * signed by the same key as the installed app (an update signed by a
     * different key could never install and must not be trusted).
     */
    suspend fun downloadApk(
        context: Context,
        update: AppUpdate,
        onProgress: (downloaded: Long, total: Long) -> Unit,
    ): File? = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val target = File(dir, "update.apk")
        val connection = (URL(update.apkUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", USER_AGENT)
        }
        try {
            if (connection.responseCode !in 200..299) return@withContext null
            val total = connection.contentLengthLong.takeIf { it > 0 }
                ?: update.apkSizeBytes
            connection.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var downloaded = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        onProgress(downloaded, total)
                    }
                }
            }
            target.takeIf { isSignedBySameKey(context, it) }
        } finally {
            connection.disconnect()
        }
    }

    private fun isSignedBySameKey(context: Context, apk: File): Boolean {
        val pm = context.packageManager
        val archive = pm.getPackageArchiveInfo(
            apk.absolutePath,
            PackageManager.GET_SIGNING_CERTIFICATES,
        ) ?: return false
        if (archive.packageName != context.packageName) return false
        val archiveSigner = archive.signingInfo?.apkContentsSigners?.firstOrNull() ?: return false
        val installedSigner = pm.getPackageInfo(
            context.packageName,
            PackageManager.GET_SIGNING_CERTIFICATES,
        ).signingInfo?.apkContentsSigners?.firstOrNull() ?: return false
        return archiveSigner.toByteArray().contentEquals(installedSigner.toByteArray())
    }
}
