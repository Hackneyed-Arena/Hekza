package com.hackneyed.hekza.browser

import android.net.Uri
import com.hackneyed.hekza.downloader.DownloadFiles
import com.hackneyed.hekza.util.MediaUrls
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
    /** Session headers captured from the browser request (Referer, Origin, UA, Cookie). */
    val requestHeaders: Map<String, String> = emptyMap(),
    /** Page or video title, used when the URL name is generic. */
    val title: String? = null,
    /** blob: URL a media element played, when it could be mapped. */
    val objectUrl: String? = null,
    val capturedAt: Long = System.currentTimeMillis(),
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
        // subtitles
        "vtt", "srt", "ass", "ssa", "ttml",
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
        "text/vtt", "application/x-subrip", "text/x-ssa", "application/ttml+xml",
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
            else -> MediaUrls.subtitleExtensionForMime(mime)
                ?: mime.substringAfter('/').substringBefore('+')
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
    private fun isSegment(url: String): Boolean = MediaUrls.isSegmentUrl(url)

    /**
     * Candidate produced by the background probe: classifies the bounded body
     * prefix and MIME type, applies the size floor and derives a file name.
     */
    fun fromProbe(
        url: String,
        mimeType: String?,
        length: Long,
        kind: MediaUrls.ManifestKind?,
        requestHeaders: Map<String, String> = emptyMap(),
        subtitleExtension: String? = null,
    ): SniffedLink? {
        if (!isHttp(url)) return null
        val mime = MediaUrls.normalizeMime(mimeType)
        val subtitle = subtitleExtension ?: MediaUrls.subtitleExtensionForMime(mime)
        val extension = when {
            subtitle != null -> subtitle
            kind == MediaUrls.ManifestKind.HLS || mime?.contains("mpegurl") == true -> "m3u8"
            kind == MediaUrls.ManifestKind.DASH || mime?.contains("dash") == true -> "mpd"
            mime?.contains("mp2t") == true -> "ts"
            else -> null
        }
        val mediaMime = mime?.startsWith("video/") == true || mime?.startsWith("audio/") == true
        if (extension == null && !mediaMime) return null
        // Non-manifest items below the floor are trackers or tiny icons;
        // subtitles are legitimately small.
        if (subtitle == null && extension == null && length in 1 until MediaUrls.MIN_MEDIA_SIZE) {
            return null
        }
        val derived = DownloadFiles.fileNameFromUrl(url)
        val fileName = when {
            derived.contains('.') -> derived
            subtitle != null -> "subtitle.$subtitle"
            extension != null -> "media.$extension"
            else -> "media." + (mime?.substringAfter('/')?.substringBefore('+') ?: "bin")
        }
        return SniffedLink(
            url = url,
            fileName = DownloadFiles.sanitizeFileName(fileName),
            mimeType = if (subtitle != null) {
                MediaUrls.subtitleMime(subtitle)
            } else {
                mime ?: extension?.let { DownloadFiles.guessMimeType("file.$it") }.orEmpty()
            },
            sizeBytes = length,
            source = SniffSource.NETWORK,
            requestHeaders = requestHeaders,
        )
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

    /** blob: URLs created by the page, with their creation time. */
    private data class ObjectUrlInfo(val mime: String, val size: Long, val createdAt: Long)

    private val objectUrls = java.util.concurrent.ConcurrentHashMap<String, ObjectUrlInfo>()

    /** Titles reported for a URL before the link itself was captured. */
    private val titlesByBase = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** Playlists captured by the probe, with a bounded part cache. */
    val pendingPlaylists = PendingPlaylists()

    private val _links = MutableStateFlow<List<SniffedLink>>(emptyList())
    val links: StateFlow<List<SniffedLink>> = _links.asStateFlow()

    fun reset() {
        synchronized(seen) { seen.clear() }
        objectUrls.clear()
        titlesByBase.clear()
        pendingPlaylists.clear()
        _links.value = emptyList()
    }

    /** Remembers a playlist's parts so refreshed tokens can be transplanted. */
    fun registerPlaylist(playlistUrl: String, parts: List<String>) {
        pendingPlaylists.register(playlistUrl, parts)
    }

    /**
     * Called for every resource the browser loads. A segment carrying a new
     * query token refreshes the matching playlist parts; the resulting URLs
     * are published for the download engine.
     */
    fun onResourceLoaded(url: String) {
        val refresh = pendingPlaylists.onResourceLoaded(url) ?: return
        com.hackneyed.hekza.util.PlaylistTokens.record(refresh.parts)
    }

    /** Registers a blob: URL created by the page (for blob -> media mapping). */
    fun noteObjectUrl(url: String, mime: String, size: Long, createdAt: Long) {
        objectUrls[url] = ObjectUrlInfo(mime, size, createdAt)
    }

    /** Remembers a page/video title for the link with the same base URL. */
    fun noteTitle(url: String, title: String) {
        if (title.isBlank()) return
        val base = MediaUrls.baseUrl(url)
        titlesByBase[base] = title
        _links.update { current ->
            current.map { item ->
                if (MediaUrls.baseUrl(item.url) == base) item.copy(title = title) else item
            }
        }
    }

    /**
     * Maps a blob: URL played by a media element to the nearest captured
     * candidate (1 s before to 3 s after its creation).
     */
    fun attachObjectUrl(objectUrl: String) {
        val info = objectUrls[objectUrl] ?: return
        val candidate = _links.value
            .filter { it.capturedAt in (info.createdAt - 1_000)..(info.createdAt + 3_000) }
            .minByOrNull { kotlin.math.abs(it.capturedAt - info.createdAt) }
            ?: return
        _links.update { current ->
            current.map { if (it === candidate) it.copy(objectUrl = objectUrl) else it }
        }
    }

    fun offer(link: SniffedLink?) {
        if (link == null) return
        // Segments belong to a manifest candidate, never to the list.
        if (MediaUrls.isSegmentUrl(link.url)) return
        val key = link.url.substringBefore('#')
        if (!seen.add(key)) {
            // A later capture of the same URL may carry the session headers
            // the first one lacked (for example the probe after a WebView hit).
            if (link.requestHeaders.isNotEmpty() || link.sizeBytes > 0) {
                _links.update { current ->
                    current.map { item ->
                        if (item.url.substringBefore('#') == key) {
                            item.copy(
                                requestHeaders = item.requestHeaders + link.requestHeaders,
                                sizeBytes = if (item.sizeBytes > 0) {
                                    item.sizeBytes
                                } else {
                                    link.sizeBytes
                                },
                            )
                        } else {
                            item
                        }
                    }
                }
            }
            return
        }
        // Re-capture of the same item (refreshed query token): update it in
        // place instead of listing a duplicate.
        val existing = _links.value.firstOrNull { item ->
            MediaUrls.baseUrl(item.url) == MediaUrls.baseUrl(link.url) &&
                item.fileName == link.fileName &&
                item.mimeType == link.mimeType &&
                item.sizeBytes == link.sizeBytes
        }
        if (existing != null) {
            _links.update { current ->
                current.map { item ->
                    if (item === existing) {
                        existing.copy(
                            url = link.url,
                            requestHeaders = link.requestHeaders.ifEmpty {
                                existing.requestHeaders
                            },
                        )
                    } else {
                        item
                    }
                }
            }
            return
        }
        val titled = link.copy(
            title = link.title ?: titlesByBase[MediaUrls.baseUrl(link.url)],
        )
        _links.update { current -> current + titled }
    }

    fun offerNetwork(url: String) = offer(LinkSniffer.sniffNetwork(url))

    fun offerDownload(
        url: String,
        contentDisposition: String?,
        mimeType: String?,
        contentLength: Long,
    ) = offer(LinkSniffer.fromDownload(url, contentDisposition, mimeType, contentLength))

    fun networkUrlForObjectUrl(objectUrl: String): String? =
        _links.value.firstOrNull { it.objectUrl == objectUrl }?.url

    fun remove(link: SniffedLink) {
        synchronized(seen) { seen.remove(link.url.substringBefore('#')) }
        _links.update { current -> current.filterNot { it.url == link.url } }
    }
}
