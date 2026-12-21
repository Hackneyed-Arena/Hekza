package com.hackneyed.hekza.downloader.stream

import java.io.IOException

/** A playlist/segment manifest that cannot be downloaded as-is. */
class UnsupportedStreamException(message: String) : IOException(message)

/** Resolves a possibly relative URL against a base URL. */
fun resolveUrl(base: String, relative: String): String {
    if (relative.isBlank()) return base
    if (relative.startsWith("http://", true) || relative.startsWith("https://", true)) {
        return relative
    }
    if (relative.startsWith("//")) {
        val scheme = runCatching { java.net.URI(base).scheme }.getOrNull() ?: "https"
        return "$scheme:$relative"
    }
    return runCatching { java.net.URI(base).resolve(relative).toString() }
        .getOrElse { base.substringBeforeLast('/') + "/" + relative.trimStart('/') }
}

data class StreamKey(
    val method: String,
    val uri: String,
    val iv: ByteArray? = null,
)

data class StreamSegment(
    val url: String,
    val rangeStart: Long? = null,
    val rangeLength: Long? = null,
    val key: StreamKey? = null,
)

data class StreamVariant(
    val url: String,
    val bandwidth: Long = 0L,
    val resolution: String? = null,
    val name: String? = null,
)

/**
 * Normalized stream description produced by the HLS/DASH parsers and consumed
 * by [StreamAssembler].
 *
 * DASH commonly delivers video and audio as separate adaptation sets, so a
 * manifest can carry a second segment list for the audio track.
 */
data class StreamManifest(
    val variants: List<StreamVariant> = emptyList(),
    val selectedVariant: StreamVariant? = null,
    val segments: List<StreamSegment>,
    val initSegment: StreamSegment? = null,
    val mimeType: String,
    val extension: String,
    val audioSegments: List<StreamSegment> = emptyList(),
    val audioInitSegment: StreamSegment? = null,
    val audioMimeType: String? = null,
    /** AES-128 key URIs referenced by the parts (for the "key required" UI). */
    val keyUrls: List<String> = emptyList(),
    /** True when the parts do not all share one AES-128 key. */
    val multiKey: Boolean = false,
) {
    val isEncrypted: Boolean
        get() = segments.any { it.key != null } ||
            initSegment?.key != null ||
            audioSegments.any { it.key != null }
    val totalSegments: Int
        get() = segments.size + if (initSegment != null) 1 else 0

    val hasSeparateAudio: Boolean
        get() = audioSegments.isNotEmpty()
}
