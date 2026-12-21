package com.hackneyed.hekza.util

/**
 * Pure helpers shared by the browser sniffer and the download engine.
 * Kept free of Android APIs so they can be unit tested on the JVM.
 */
object MediaUrls {

    /** Smallest non-manifest file worth offering. */
    const val MIN_MEDIA_SIZE = 10 * 1024L

    enum class ManifestKind { HLS, DASH }

    private val HLS_TAGS = listOf("#EXTM3U", "#EXTINF", "#EXT-X-MEDIA", "#EXT-X-STREAM-INF")

    /** Lower-case MIME without parameters; vendor aliases are normalised. */
    fun normalizeMime(raw: String?): String? {
        val mime = raw?.substringBefore(';')?.trim()?.lowercase() ?: return null
        if (mime.isEmpty()) return null
        return when (mime) {
            "application/octet-stream-ts" -> "video/mp2t"
            "application/x-mpegurl", "audio/mpegurl", "audio/x-mpegurl" ->
                "application/vnd.apple.mpegurl"

            else -> mime
        }
    }

    /**
     * Recognises a manifest from a bounded body prefix: HLS by its leading
     * tag, DASH by an MPD root element (optionally after an XML declaration).
     */
    fun manifestKind(prefix: String): ManifestKind? {
        val text = prefix.trimStart { it.isWhitespace() || it == '\uFEFF' }
        if (text.isEmpty()) return null
        if (text.startsWith("#EXTM3U") || HLS_TAGS.any { text.startsWith(it) }) {
            return ManifestKind.HLS
        }
        if (text.startsWith("<MPD") || (text.startsWith("<?xml") && text.contains("<MPD"))) {
            return ManifestKind.DASH
        }
        return null
    }

    /** URL without query or fragment, used to match re-captures. */
    fun baseUrl(url: String): String =
        url.substringBefore('?').substringBefore('#').trimEnd('/')

    /** Individual stream fragment rather than a whole file. */
    fun isSegmentUrl(url: String): Boolean {
        val path = url.substringBefore('?').lowercase()
        if (path.endsWith(".ts") || path.endsWith(".m4s") || path.endsWith(".m4v") ||
            path.endsWith(".cmfv") || path.endsWith(".cmfa")
        ) {
            return true
        }
        return Regex("/seg(ment)?[-_]?\\d+").containsMatchIn(path)
    }
}
