package com.hackneyed.hekza.browser

import android.webkit.CookieManager
import com.hackneyed.hekza.downloader.stream.HlsPlaylist
import com.hackneyed.hekza.downloader.stream.HlsPlaylistParser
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
        // HLS playlists are probed so their parts can enter the pending cache;
        // other known media extensions are captured directly.
        if (extension == "m3u8") return true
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
        var body = ByteArray(0)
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
                val head = prefix.copyOf(read)
                if (MediaUrls.manifestKind(String(head, Charsets.UTF_8)) ==
                    MediaUrls.ManifestKind.HLS
                ) {
                    // Playlists can be long: read the rest (bounded) so every
                    // part is registered, not just the first 10 KB.
                    val extra = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(16 * 1024)
                    while (head.size + extra.size() < MAX_PLAYLIST_SIZE) {
                        val count = input.read(buffer)
                        if (count <= 0) break
                        extra.write(buffer, 0, count)
                    }
                    body = head + extra.toByteArray()
                } else {
                    body = head
                }
            }
            if (probeGeneration != generation) return
            val prefixText = String(body, Charsets.UTF_8)
            val kind = MediaUrls.manifestKind(prefixText)
            val subtitle = MediaUrls.subtitleExtension(prefixText)
            if (kind == MediaUrls.ManifestKind.HLS) {
                registerPlaylist(url, prefixText)
            }
            sniffer.offer(
                LinkSniffer.fromProbe(
                    url = url,
                    mimeType = mime,
                    length = total,
                    kind = kind,
                    requestHeaders = requestHeaders,
                    subtitleExtension = subtitle,
                ),
            )
        } catch (_: Exception) {
            // Probing is best effort; a failure just means no candidate.
        } finally {
            connection?.disconnect()
        }
    }

    /**
     * Feeds the pending-playlist cache: its parts are matched against later
     * segment loads so refreshed query tokens can be transplanted.
     */
    private fun registerPlaylist(url: String, text: String) {
        runCatching {
            when (val playlist = HlsPlaylistParser.parse(url, text)) {
                is HlsPlaylist.Master ->
                    sniffer.registerPlaylist(url, playlist.variants.map { it.url })

                is HlsPlaylist.Media -> sniffer.registerPlaylist(
                    url,
                    buildList {
                        playlist.initSegment?.let { add(it.url) }
                        addAll(playlist.segments.map { it.url })
                    },
                )
            }
        }
    }

    private companion object {
        const val MAX_PARALLEL = 2
        const val PREFIX_SIZE = 10 * 1024
        const val MAX_PLAYLIST_SIZE = 2 * 1024 * 1024

        val STATIC_EXTENSIONS = setOf(
            "js", "css", "png", "jpg", "jpeg", "gif", "svg", "webp", "ico",
            "woff", "woff2", "ttf", "json", "html", "htm", "xml", "txt", "map",
        )
    }
}
