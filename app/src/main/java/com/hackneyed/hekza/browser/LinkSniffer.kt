package com.hackneyed.hekza.browser

import android.net.Uri
import com.hackneyed.hekza.downloader.DownloadFiles
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Collections

enum class SniffSource {
    NETWORK,
    DOWNLOAD,
    USER,
}

data class SniffedLink(
    val url: String,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long = -1L,
    val source: SniffSource = SniffSource.NETWORK,
)

/**
 * Extension based link detection shared by the WebView network interceptor and
 * the download listener.
 */
object LinkSniffer {

    /** Media and archive extensions worth surfacing to the user. */
    val EXTENSIONS = setOf(
        // video / streams
        "mp4", "m4v", "mkv", "webm", "mov", "m3u8", "mpd",
        // audio
        "mp3", "m4a", "flac", "wav", "ogg", "opus",
        // archives / packages / documents
        "zip", "tar", "gz", "7z", "rar", "iso", "apk", "apks", "xapk", "pdf", "epub",
    )

    fun isHttp(url: String): Boolean =
        url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)

    fun extensionOf(url: String): String? {
        if (!isHttp(url)) return null
        val path = runCatching { Uri.parse(url).path }.getOrNull()
            ?: url.substringBefore('?')
        return path.substringAfterLast('.', "").lowercase().takeIf { it in EXTENSIONS }
    }

    /** Media and stream types worth offering even without a file extension. */
    val MEDIA_MIMES = setOf(
        "video/mp4", "video/webm", "video/quicktime", "video/x-flv", "video/x-matroska",
        "audio/mpeg", "audio/mp4", "audio/aac", "audio/ogg", "audio/webm", "audio/x-wav",
        "application/vnd.apple.mpegurl", "application/x-mpegurl", "application/dash+xml",
    )

    /**
     * Sniff a response by its MIME type: catches extension-less media URLs
     * (for example YouTube's videoplayback) while ignoring stream segments,
     * whose manifests are captured instead.
     */
    fun sniffMime(url: String, mimeType: String?): SniffedLink? {
        if (!isHttp(url)) return null
        val mime = mimeType?.substringBefore(';')?.trim()?.lowercase() ?: return null
        if (mime !in MEDIA_MIMES) return null
        if (isSegment(url)) return null
        val extension = when {
            mime.contains("mpegurl") -> "m3u8"
            mime.contains("dash") -> "mpd"
            else -> mime.substringAfter('/').substringBefore('+')
        }
        val derived = DownloadFiles.fileNameFromUrl(url)
        val fileName = if (derived.contains('.')) derived else "media.$extension"
        return SniffedLink(
            url = url,
            fileName = fileName,
            mimeType = mime,
            source = SniffSource.NETWORK,
        )
    }

    /** Individual stream fragments, not a whole file. */
    private fun isSegment(url: String): Boolean {
        val path = url.substringBefore('?').lowercase()
        return path.endsWith(".ts") || path.endsWith(".m4s") ||
            path.endsWith(".cmfv") || path.endsWith(".cmfa") ||
            path.endsWith(".m4v") || path.contains("/segment")
    }

    /** Sniff a network request URL; only known downloadable extensions pass. */
    fun sniffNetwork(url: String): SniffedLink? {
        val extension = extensionOf(url) ?: return null
        val fileName = DownloadFiles.fileNameFromUrl(url)
        return SniffedLink(
            url = url,
            fileName = fileName,
            mimeType = DownloadFiles.guessMimeType(fileName.ifBlank { "file.$extension" }),
            source = SniffSource.NETWORK,
        )
    }

    /**
     * A WebView download listener hit is always downloadable, even when the
     * URL has no extension (for example a signed CDN URL).
     */
    fun fromDownload(
        url: String,
        contentDisposition: String?,
        mimeType: String?,
        contentLength: Long,
    ): SniffedLink? {
        if (!isHttp(url)) return null
        val dispositionName = DownloadFiles.parseContentDisposition(contentDisposition)
        val fileName = DownloadFiles.sanitizeFileName(
            dispositionName ?: DownloadFiles.fileNameFromUrl(url),
        )
        return SniffedLink(
            url = url,
            fileName = fileName,
            mimeType = mimeType?.takeIf { it.isNotBlank() }
                ?: DownloadFiles.guessMimeType(fileName),
            sizeBytes = contentLength,
            source = SniffSource.DOWNLOAD,
        )
    }
}

/**
 * Thread-safe collection of links found on the current page. WebView network
 * callbacks arrive on background threads, so updates go through a StateFlow.
 */
class LinkSnifferState {

    private val seen = Collections.synchronizedSet(mutableSetOf<String>())

    private val _links = MutableStateFlow<List<SniffedLink>>(emptyList())
    val links: StateFlow<List<SniffedLink>> = _links.asStateFlow()

    fun reset() {
        synchronized(seen) { seen.clear() }
        _links.value = emptyList()
    }

    fun offer(link: SniffedLink?) {
        if (link == null) return
        val key = link.url.substringBefore('#')
        if (!seen.add(key)) return
        _links.update { current -> current + link }
    }

    fun offerNetwork(url: String) = offer(LinkSniffer.sniffNetwork(url))

    fun offerDownload(
        url: String,
        contentDisposition: String?,
        mimeType: String?,
        contentLength: Long,
    ) = offer(LinkSniffer.fromDownload(url, contentDisposition, mimeType, contentLength))

    fun remove(link: SniffedLink) {
        synchronized(seen) { seen.remove(link.url.substringBefore('#')) }
        _links.update { current -> current.filterNot { it.url == link.url } }
    }
}
