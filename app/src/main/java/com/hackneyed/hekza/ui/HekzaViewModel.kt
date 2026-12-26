package com.hackneyed.hekza.ui

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hackneyed.hekza.browser.SniffedLink
import com.hackneyed.hekza.data.AppSettings
import com.hackneyed.hekza.data.DownloadEntity
import com.hackneyed.hekza.data.DownloadStatus
import com.hackneyed.hekza.data.FileInspection
import com.hackneyed.hekza.data.FolderRef
import com.hackneyed.hekza.di.ServiceLocator
import com.hackneyed.hekza.downloader.DownloadFiles
import com.hackneyed.hekza.downloader.DownloadOpener
import com.hackneyed.hekza.downloader.ProbeResult
import com.hackneyed.hekza.downloader.TorrentDownloader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class HekzaViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = ServiceLocator.repository
    private val engine = ServiceLocator.engine
    private val settingsStore = ServiceLocator.settings

    val downloads: StateFlow<List<DownloadEntity>> = repository.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val aggregateSpeed: StateFlow<Long> = engine.aggregateSpeed

    val settings: StateFlow<AppSettings> = settingsStore.settings

    private val _probe = MutableStateFlow<ProbeResult?>(null)
    val probe: StateFlow<ProbeResult?> = _probe.asStateFlow()
    private var probeJob: Job? = null

    fun probeLink(url: String, requestHeaders: Map<String, String> = emptyMap()) {
        probeJob?.cancel()
        _probe.value = null
        probeJob = viewModelScope.launch {
            _probe.value = runCatching { engine.probe(url, requestHeaders) }
                .getOrDefault(ProbeResult())
        }
    }

    fun clearProbe() {
        probeJob?.cancel()
        _probe.value = null
    }

    fun enqueue(link: SniffedLink, fileName: String, folder: FolderRef, variantIndex: Int = -1) {
        viewModelScope.launch {
            runCatching {
                val sanitized = uniqueFileName(
                    base = DownloadFiles.sanitizeFileName(fileName),
                    folderPath = folder.path,
                )
                // The chosen stream quality rides along in the URL fragment:
                // OkHttp strips it from requests, and it survives pause/resume.
                val url = if (variantIndex >= 0) {
                    "${link.url.substringBefore('#')}#hekza-q=$variantIndex"
                } else {
                    link.url
                }
                val id = repository.insert(
                    DownloadEntity(
                        url = url,
                        fileName = sanitized,
                        mimeType = link.mimeType.ifBlank { DownloadFiles.guessMimeType(sanitized) },
                        folderUri = folder.uri,
                        folderPath = folder.path,
                        totalBytes = link.sizeBytes.coerceAtLeast(0L),
                        status = DownloadStatus.QUEUED.name,
                        segmentCount = settings.value.segments,
                        requestHeaders = if (link.requestHeaders.isEmpty()) {
                            ""
                        } else {
                            org.json.JSONObject(link.requestHeaders).toString()
                        },
                        sourcePageUrl = link.requestHeaders.entries
                            .firstOrNull { it.key.equals("Referer", ignoreCase = true) }
                            ?.value
                            ?.takeIf { it.isNotBlank() },
                    ),
                )
                engine.start(id)
            }
        }
    }

    /** Avoids two queue entries (and their files) sharing one name. */
    private suspend fun uniqueFileName(base: String, folderPath: String): String {
        if (repository.countByNameAndFolder(base, folderPath) == 0) return base
        val stem = base.substringBeforeLast('.').ifBlank { base }
        val extension = base.substringAfterLast('.', "")
        var index = 1
        while (true) {
            val candidate = if (extension.isBlank()) {
                "$stem ($index)"
            } else {
                "$stem ($index).$extension"
            }
            if (repository.countByNameAndFolder(candidate, folderPath) == 0) return candidate
            index++
        }
    }

    /** Metadata, APK details or an image preview for a finished file. */
    suspend fun inspect(download: DownloadEntity): FileInspection? = withContext(Dispatchers.IO) {
        val context = getApplication<Application>()
        val target = download.targetUri ?: return@withContext null
        val uri = if (target.startsWith("content://")) Uri.parse(target) else Uri.fromFile(File(target))
        val resolver = context.contentResolver
        runCatching {
            val size = if (uri.scheme == "content") {
                resolver.openAssetFileDescriptor(uri, "r")?.use { it.length }
                    ?.takeIf { it >= 0L } ?: download.totalBytes
            } else {
                File(target).length()
            }
            val mime = download.mimeType.ifBlank { resolver.getType(uri).orEmpty() }

            var packageName: String? = null
            var versionName: String? = null
            var versionCode = 0L
            var permissions = emptyList<String>()
            var signature: String? = null
            if (mime == "application/vnd.android.package-archive" ||
                download.fileName.endsWith(".apk", ignoreCase = true)
            ) {
                val temp = File(context.cacheDir, "inspect-${download.id}.apk")
                runCatching {
                    resolver.openInputStream(uri)?.use { input ->
                        temp.outputStream().use { output -> input.copyTo(output) }
                    }
                    val pm = context.packageManager
                    @Suppress("DEPRECATION")
                    val info = pm.getPackageArchiveInfo(
                        temp.absolutePath,
                        android.content.pm.PackageManager.GET_PERMISSIONS or
                            android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES,
                    )
                    if (info != null) {
                        packageName = info.packageName
                        versionName = info.versionName
                        versionCode = if (android.os.Build.VERSION.SDK_INT >= 28) {
                            info.longVersionCode
                        } else {
                            @Suppress("DEPRECATION")
                            info.versionCode.toLong()
                        }
                        permissions = info.requestedPermissions?.toList().orEmpty()
                        val cert = info.signingInfo?.apkContentsSigners?.firstOrNull()
                        signature = cert?.toByteArray()?.let { bytes ->
                            java.security.MessageDigest.getInstance("SHA-256")
                                .digest(bytes)
                                .joinToString("") { byte -> "%02x".format(byte) }
                        }
                    }
                }
                temp.delete()
            }

            val preview = if (mime.startsWith("image/")) {
                decodePreview(resolver, uri)
            } else {
                null
            }

            FileInspection(
                fileName = download.fileName,
                mimeType = mime,
                sizeBytes = size,
                folderPath = download.folderPath,
                packageName = packageName,
                versionName = versionName,
                versionCode = versionCode,
                permissions = permissions,
                signatureSha256 = signature,
                preview = preview,
            )
        }.getOrNull()
    }

    private fun decodePreview(
        resolver: android.content.ContentResolver,
        uri: Uri,
        maxSize: Int = 1024,
    ): android.graphics.Bitmap? {
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use {
            android.graphics.BitmapFactory.decodeStream(it, null, bounds)
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > maxSize || bounds.outHeight / sample > maxSize) {
            sample *= 2
        }
        val options = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
        return resolver.openInputStream(uri)?.use {
            android.graphics.BitmapFactory.decodeStream(it, null, options)
        }
    }

    /** Hash of the finished file, or null when it cannot be read. */
    suspend fun checksum(download: DownloadEntity, algorithm: String): String? =
        withContext(Dispatchers.IO) {
            runCatching {
                val context = getApplication<Application>()
                val target = download.targetUri ?: return@runCatching null
                val stream = if (target.startsWith("content://")) {
                    context.contentResolver.openInputStream(Uri.parse(target))
                } else {
                    File(target).inputStream()
                } ?: return@runCatching null
                stream.use { input ->
                    val digest = java.security.MessageDigest.getInstance(algorithm)
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        digest.update(buffer, 0, read)
                    }
                    digest.digest().joinToString("") { byte -> "%02x".format(byte) }
                }
            }.getOrNull()
        }

    /** Queues a magnet link or a .torrent URL. */
    fun enqueueTorrent(url: String) {
        viewModelScope.launch {
            val name = if (url.startsWith("magnet:")) {
                Regex("[&?]dn=([^&]+)").find(url)?.groupValues?.get(1)
                    ?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrNull() }
            } else {
                null
            }
            startTorrent(url, name)
        }
    }

    /** Copies a .torrent document into app storage and queues it. */
    fun enqueueTorrentFile(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val context = getApplication<Application>()
            val displayName = runCatching {
                context.contentResolver
                    .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { cursor ->
                        if (cursor.moveToFirst()) cursor.getString(0) else null
                    }
            }.getOrNull() ?: "imported.torrent"
            val dir = File(context.filesDir, "torrents").apply { mkdirs() }
            val target = File(
                dir,
                "${System.currentTimeMillis()}-${DownloadFiles.sanitizeFileName(displayName)}",
            )
            val saved = runCatching {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                }
            }
            if (saved.isFailure || !target.exists()) return@launch
            startTorrent(
                TorrentDownloader.TORRENT_FILE_PREFIX + target.absolutePath,
                displayName.removeSuffix(".torrent"),
            )
        }
    }

    private suspend fun startTorrent(url: String, name: String?) {
        val id = repository.insert(
            DownloadEntity(
                url = url,
                fileName = DownloadFiles.sanitizeFileName(name ?: "torrent"),
                mimeType = "application/x-bittorrent",
                folderUri = null,
                folderPath = "/Download/Torrents",
                status = DownloadStatus.QUEUED.name,
                segmentCount = 1,
            ),
        )
        engine.start(id)
    }

    /** Queues every http(s) URL found in a text file. */
    fun importLinks(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val context = getApplication<Application>()
            val lines = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()
                    ?.use { it.readLines() }
            }.getOrNull().orEmpty()
            val urls = lines
                .map { it.trim() }
                .filter { it.startsWith("http://") || it.startsWith("https://") }
            urls.forEach { enqueueUrl(it) }
            withContext(Dispatchers.Main) {
                Toast.makeText(context, "Queued ${urls.size}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    /** Queues a numbered series: pattern must contain {n}, e.g. file_{n}.zip. */
    fun enqueueSequence(pattern: String, from: Int, to: Int) {
        if (!pattern.contains("{n}") || from > to) return
        val width = maxOf(from.toString().length, to.toString().length)
        viewModelScope.launch(Dispatchers.IO) {
            (from..to).forEach { n ->
                val number = n.toString().padStart(width, '0')
                enqueueUrl(pattern.replace("{n}", number))
            }
        }
    }

    private suspend fun enqueueUrl(url: String) {
        val folder = settings.value.defaultFolder
        val sanitized = uniqueFileName(
            base = DownloadFiles.sanitizeFileName(DownloadFiles.fileNameFromUrl(url)),
            folderPath = folder.path,
        )
        val id = repository.insert(
            DownloadEntity(
                url = url,
                fileName = sanitized,
                mimeType = DownloadFiles.guessMimeType(sanitized),
                folderUri = folder.uri,
                folderPath = folder.path,
                status = DownloadStatus.QUEUED.name,
                segmentCount = settings.value.segments,
            ),
        )
        engine.start(id)
    }

    /** Replaces a dead link and resumes from the saved segment state. */
    fun updateUrl(download: DownloadEntity, newUrl: String) {
        val url = newUrl.trim()
        if (!url.startsWith("http://") && !url.startsWith("https://")) return
        viewModelScope.launch {
            repository.update(
                download.copy(
                    url = url,
                    status = DownloadStatus.QUEUED.name,
                    errorMessage = null,
                ),
            )
            engine.start(download.id)
        }
    }

    /** Replaces an expired link (and its session headers) and resumes. */
    fun applyRefresh(download: DownloadEntity, link: SniffedLink) {
        viewModelScope.launch {
            repository.update(
                download.copy(
                    url = link.url,
                    requestHeaders = if (link.requestHeaders.isEmpty()) {
                        download.requestHeaders
                    } else {
                        org.json.JSONObject(link.requestHeaders).toString()
                    },
                    status = DownloadStatus.QUEUED.name,
                    errorMessage = null,
                ),
            )
            engine.start(download.id)
        }
    }

    fun toggle(download: DownloadEntity) {
        when (download.statusEnum) {
            DownloadStatus.ACTIVE -> engine.pause(download.id)
            DownloadStatus.QUEUED -> engine.pause(download.id)
            DownloadStatus.PAUSED -> engine.start(download.id)
            DownloadStatus.FAILED -> engine.start(download.id)
            DownloadStatus.COMPLETED -> Unit
        }
    }

    fun pauseAll() = engine.pauseAll()

    fun resumeAll() = engine.resumeAll()

    /** Writes the current download list as JSON or CSV to [uri]. */
    fun exportDownloads(uri: Uri, csv: Boolean) {
        val items = downloads.value
        viewModelScope.launch(Dispatchers.IO) {
            val context = getApplication<Application>()
            val body = if (csv) {
                buildString {
                    appendLine(
                        "fileName,url,status,totalBytes,downloadedBytes,folderPath,mimeType",
                    )
                    items.forEach { d ->
                        appendLine(
                            listOf(
                                d.fileName,
                                d.url,
                                d.status,
                                d.totalBytes,
                                d.downloadedBytes,
                                d.folderPath,
                                d.mimeType,
                            ).joinToString(",") { escapeCsv(it.toString()) },
                        )
                    }
                }
            } else {
                val array = JSONArray()
                items.forEach { d ->
                    array.put(
                        JSONObject()
                            .put("fileName", d.fileName)
                            .put("url", d.url)
                            .put("status", d.status)
                            .put("totalBytes", d.totalBytes)
                            .put("downloadedBytes", d.downloadedBytes)
                            .put("folderPath", d.folderPath)
                            .put("mimeType", d.mimeType)
                            .put("createdAt", d.createdAt),
                    )
                }
                JSONObject()
                    .put("app", "Hekza")
                    .put("version", 1)
                    .put("exportedAt", System.currentTimeMillis())
                    .put("downloads", array)
                    .toString(2)
            }
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(body.toByteArray())
                }
            }.onFailure {
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "Export failed", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    /** Re-queues unfinished entries from an exported JSON file. */
    fun importDownloads(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val context = getApplication<Application>()
            val text = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()
            val items = runCatching {
                val root = JSONObject(text.orEmpty())
                val array = root.optJSONArray("downloads") ?: JSONArray()
                (0 until array.length()).mapNotNull { index ->
                    val json = array.optJSONObject(index) ?: return@mapNotNull null
                    if (json.optString("status") == DownloadStatus.COMPLETED.name) return@mapNotNull null
                    val url = json.optString("url")
                    if (url.isBlank()) return@mapNotNull null
                    url to json.optString("fileName").ifBlank { DownloadFiles.fileNameFromUrl(url) }
                }
            }.getOrDefault(emptyList())
            if (items.isEmpty()) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "Nothing to import", Toast.LENGTH_SHORT).show()
                }
                return@launch
            }
            val folder = settings.value.defaultFolder
            items.forEach { (url, fileName) ->
                val sanitized = uniqueFileName(
                    base = DownloadFiles.sanitizeFileName(fileName),
                    folderPath = folder.path,
                )
                val id = repository.insert(
                    DownloadEntity(
                        url = url,
                        fileName = sanitized,
                        mimeType = DownloadFiles.guessMimeType(sanitized),
                        folderUri = folder.uri,
                        folderPath = folder.path,
                        status = DownloadStatus.QUEUED.name,
                        segmentCount = settings.value.segments,
                    ),
                )
                engine.start(id)
            }
            withContext(Dispatchers.Main) {
                Toast.makeText(context, "Imported ${items.size}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun escapeCsv(value: String): String =
        if (value.contains(',') || value.contains('"') || value.contains('\n')) {
            "\"" + value.replace("\"", "\"\"") + "\""
        } else {
            value
        }

    fun open(download: DownloadEntity) {
        val context = getApplication<Application>()
        val intent = DownloadOpener.intentFor(context, download)
        if (intent == null) {
            Toast.makeText(context, "File is not available", Toast.LENGTH_SHORT).show()
            return
        }
        runCatching { context.startActivity(intent) }
            .onFailure {
                Toast.makeText(context, "No app can open this file", Toast.LENGTH_SHORT).show()
            }
    }

    fun delete(download: DownloadEntity, deleteFile: Boolean) {
        if (download.statusEnum == DownloadStatus.ACTIVE ||
            download.statusEnum == DownloadStatus.QUEUED
        ) {
            engine.pause(download.id)
        }
        val context = getApplication<Application>()
        // Finished files are kept unless asked; a partial file is always
        // discarded so it can't silently eat storage.
        if (deleteFile || download.statusEnum != DownloadStatus.COMPLETED) {
            DownloadFiles.deleteTarget(context, download.targetUri)
        }
        if (download.url.startsWith(DownloadFiles.BLOB_CACHE_PREFIX)) {
            runCatching {
                File(download.url.removePrefix(DownloadFiles.BLOB_CACHE_PREFIX)).delete()
            }
        }
        File(context.cacheDir, "stream_${download.id}").deleteRecursively()
        viewModelScope.launch { repository.delete(download.id) }
    }

    fun setSegments(segments: Int) = settingsStore.setSegments(segments)

    fun setWifiOnly(enabled: Boolean) {
        settingsStore.setWifiOnly(enabled)
        if (!enabled) engine.retryWaitingForWifi()
    }

    fun setSpeedLimit(bytesPerSecond: Long) = settingsStore.setSpeedLimit(bytesPerSecond)

    fun setSearchEngine(engineId: String) = settingsStore.setSearchEngine(engineId)

    fun setAdBlock(enabled: Boolean) = settingsStore.setAdBlock(enabled)

    fun setMaxConcurrent(count: Int) = settingsStore.setMaxConcurrent(count)

    fun setProxy(type: String, host: String, port: Int) =
        settingsStore.setProxy(type, host, port)

    fun setCloseOnComplete(enabled: Boolean) = settingsStore.setCloseOnComplete(enabled)

    fun setConvertTsToMp4(enabled: Boolean) = settingsStore.setConvertTsToMp4(enabled)

    fun setDisableCataloguing(enabled: Boolean) = settingsStore.setDisableCataloguing(enabled)

    fun setShowResumableDot(enabled: Boolean) = settingsStore.setShowResumableDot(enabled)

    fun dismissAllFilesPrompt() = settingsStore.setAllFilesPromptShown()

    fun setQuietHours(enabled: Boolean, start: Int, end: Int) {
        settingsStore.setQuietHours(enabled, start, end)
        engine.retryAfterWindowSetting()
    }

    fun setPauseOnLowBattery(enabled: Boolean) {
        settingsStore.setPauseOnLowBattery(enabled)
        if (!enabled) engine.retryAfterPowerSetting()
    }

    fun setDefaultFolder(folder: FolderRef) = settingsStore.setDefaultFolder(folder)
}
