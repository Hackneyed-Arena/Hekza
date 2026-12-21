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

    /** Stable identity of a URL: scheme, host, port and path (no query). */
    fun normalizedPath(url: String): String {
        val withoutFragment = url.substringBefore('#')
        val uri = runCatching { java.net.URI(withoutFragment) }.getOrNull()
            ?: return withoutFragment.substringBefore('?')
        val host = uri.host ?: return withoutFragment.substringBefore('?')
        val port = if (uri.port >= 0) ":${uri.port}" else ""
        return "${uri.scheme}://$host$port${uri.rawPath.orEmpty()}"
    }

    fun origin(url: String): String {
        val uri = runCatching { java.net.URI(url.substringBefore('#')) }.getOrNull() ?: return ""
        val host = uri.host ?: return ""
        val port = if (uri.port >= 0) ":${uri.port}" else ""
        return "${uri.scheme}://$host$port"
    }

    fun queryParameters(url: String): Map<String, String> {
        val query = url.substringBefore('#').substringAfter('?', "")
        if (query.isBlank()) return emptyMap()
        return query.split('&')
            .filter { it.isNotEmpty() }
            .associate { it.substringBefore('=') to it.substringAfter('=', "") }
    }

    /**
     * Merges [delta] into a URL's query, keeping the URL's own parameters and
     * their order. New parameters are appended.
     */
    fun withQueryDelta(url: String, delta: Map<String, String>): String {
        if (delta.isEmpty()) return url
        val fragment = if (url.contains('#')) "#" + url.substringAfter('#') else ""
        val withoutFragment = url.substringBefore('#')
        val base = withoutFragment.substringBefore('?')
        val pairs = withoutFragment.substringAfter('?', "")
            .split('&')
            .filter { it.isNotEmpty() }
            .map { it.substringBefore('=') to it.substringAfter('=', "") }
            .toMutableList()
        val known = pairs.map { it.first }.toMutableSet()
        pairs.replaceAll { (name, value) -> name to (delta[name] ?: value) }
        delta.forEach { (name, value) ->
            if (name !in known) pairs += name to value
        }
        val query = pairs.joinToString("&") { "${it.first}=${it.second}" }
        return base + if (query.isEmpty()) "" else "?$query" + fragment
    }

    /** Recognises subtitle bodies delivered without a useful MIME type. */
    fun subtitleExtension(prefix: String): String? {
        val text = prefix.trimStart { it.isWhitespace() || it == '\uFEFF' }
        if (text.isEmpty()) return null
        if (text.startsWith("WEBVTT", ignoreCase = true)) return "vtt"
        if (text.startsWith("[Script Info]", ignoreCase = true) ||
            (text.contains("[Events]") && text.contains("Dialogue:"))
        ) {
            return "ass"
        }
        val lines = text.lineSequence().filter { it.isNotBlank() }.take(2).toList()
        if (lines.size == 2 &&
            lines[0].trim().toIntOrNull() != null &&
            lines[1].contains("-->")
        ) {
            return "srt"
        }
        return null
    }

    fun subtitleMime(extension: String): String = when (extension.lowercase()) {
        "vtt" -> "text/vtt"
        "srt" -> "application/x-subrip"
        "ass", "ssa" -> "text/x-ssa"
        "ttml" -> "application/ttml+xml"
        else -> "text/plain"
    }

    fun subtitleExtensionForMime(mime: String?): String? {
        val value = mime?.lowercase() ?: return null
        return when {
            value.contains("vtt") -> "vtt"
            value.contains("subrip") || value.contains("srt") -> "srt"
            value.contains("ssa") || value.contains("ass") -> "ass"
            value.contains("ttml") -> "ttml"
            else -> null
        }
    }

    /** Individual stream fragment rather than a whole file. */
    fun isSegmentUrl(url: String): Boolean {
        val path = url.substringBefore('?').lowercase()
        // Subtitle tracks are separate downloadable files, even when the
        // player names them seg1.vtt.
        if (path.endsWith(".vtt") || path.endsWith(".srt") ||
            path.endsWith(".ass") || path.endsWith(".ssa") ||
            path.endsWith(".ttml")
        ) {
            return false
        }
        if (path.endsWith(".ts") || path.endsWith(".m4s") || path.endsWith(".m4v") ||
            path.endsWith(".cmfv") || path.endsWith(".cmfa")
        ) {
            return true
        }
        return Regex("/seg(ment)?[-_]?\\d+").containsMatchIn(path)
    }
}
