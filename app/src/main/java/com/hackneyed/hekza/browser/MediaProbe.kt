package com.hackneyed.hekza.browser

import android.webkit.CookieManager
import com.hackneyed.hekza.util.MediaUrls
import java.net.HttpURLConnection
import java.net.URL
import java.util.Collections
import java.util.concurrent.Executors

/**
 * Background `Range: bytes=0-` probe for resources the WebView loads.
 *
 * The WebView never exposes response MIME types to `shouldInterceptRequest`,
 * so extensionless media is identified by issuing the request ourselves with
 * the browser's session headers and reading a bounded body prefix.
 */
class MediaProbe(
    private val sniffer: LinkSnifferState,
    private val headers: SessionHeaders,
) {
    private val executor = Executors.newFixedThreadPool(MAX_PARALLEL)
    private val probed = Collections.synchronizedSet(mutableSetOf<String>())

    @Volatile
    private var generation = 0

    /** A navigation invalidates pending probes and their results. */
    fun onPageStarted() {
        generation++
        probed.clear()
    }

    fun onRequest(url: String) {
        // The WebView can still deliver requests while it is being released.
        if (executor.isShutdown) return
        if (!shouldProbe(url)) return
        val current = generation
        if (!probed.add(url)) return
        val requestHeaders = headers.forUrl(url)
        runCatching {
            executor.execute { probe(url, requestHeaders, current) }
        }
    }

    fun shutdown() {
        generation++
        executor.shutdownNow()
    }

    private fun shouldProbe(url: String): Boolean {
        if (!LinkSniffer.isHttp(url)) return false
        val path = url.substringBefore('?').lowercase()
        val extension = path.substringAfterLast('.', "")
        // Known media extensions are captured directly; static assets never
        // carry a stream.
        if (extension in LinkSniffer.EXTENSIONS) return false
        if (extension in STATIC_EXTENSIONS) return false
        return true
    }

    private fun probe(
        url: String,
        requestHeaders: Map<String, String>,
        probeGeneration: Int,
    ) {
        val prefix = ByteArray(PREFIX_SIZE)
        var read = 0
        var total = -1L
        var mime: String? = null
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 10_000
                readTimeout = 15_000
                setRequestProperty("Range", "bytes=0-")
                requestHeaders["Referer"]?.let { setRequestProperty("Referer", it) }
                requestHeaders["Origin"]?.let { setRequestProperty("Origin", it) }
                requestHeaders["User-Agent"]?.let { setRequestProperty("User-Agent", it) }
                val cookie = requestHeaders["Cookie"]
                    ?: CookieManager.getInstance().getCookie(url)
                if (!cookie.isNullOrBlank()) setRequestProperty("Cookie", cookie)
            }
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK && code != 206) return
            mime = MediaUrls.normalizeMime(connection.contentType)
            total = connection.getHeaderField("Content-Range")
                ?.substringAfterLast('/')
                ?.toLongOrNull()
                ?: connection.contentLengthLong
            connection.inputStream.use { input ->
                while (read < prefix.size) {
                    val count = input.read(prefix, read, prefix.size - read)
                    if (count <= 0) break
                    read += count
                }
            }
            if (probeGeneration != generation) return
            val kind = MediaUrls.manifestKind(String(prefix, 0, read, Charsets.UTF_8))
            sniffer.offer(
                LinkSniffer.fromProbe(
                    url = url,
                    mimeType = mime,
                    length = total,
                    kind = kind,
                    requestHeaders = requestHeaders,
                ),
            )
        } catch (_: Exception) {
            // Probing is best effort; a failure just means no candidate.
        } finally {
            connection?.disconnect()
        }
    }

    private companion object {
        const val MAX_PARALLEL = 2
        const val PREFIX_SIZE = 10 * 1024

        val STATIC_EXTENSIONS = setOf(
            "js", "css", "png", "jpg", "jpeg", "gif", "svg", "webp", "ico",
            "woff", "woff2", "ttf", "json", "html", "htm", "xml", "txt", "map",
        )
    }
}
