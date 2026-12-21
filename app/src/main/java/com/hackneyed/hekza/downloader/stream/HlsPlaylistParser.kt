package com.hackneyed.hekza.downloader.stream

sealed interface HlsPlaylist {
    data class Master(val variants: List<StreamVariant>) : HlsPlaylist

    data class Media(
        val segments: List<StreamSegment>,
        val initSegment: StreamSegment?,
        val isLive: Boolean,
        val isFmp4: Boolean,
        val keyUrls: List<String> = emptyList(),
        val isMultiKey: Boolean = false,
    ) : HlsPlaylist
}

/**
 * Minimal but standards-aware HLS playlist parser: master variants, media
 * segments, EXT-X-MAP init sections, AES-128 keys (with derived IVs),
 * EXT-X-BYTERANGE and VOD/live detection.
 */
object HlsPlaylistParser {

    fun isHls(url: String, mimeType: String? = null): Boolean {
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        return path.endsWith(".m3u8") || mimeType?.contains("mpegurl", ignoreCase = true) == true
    }

    fun parse(playlistUrl: String, content: String): HlsPlaylist {
        val lines = content.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()

        parseMaster(playlistUrl, lines)?.let { return it }
        return parseMedia(playlistUrl, lines)
    }

    private fun parseMaster(playlistUrl: String, lines: List<String>): HlsPlaylist.Master? {
        val variants = mutableListOf<StreamVariant>()
        var pendingBandwidth = 0L
        var pendingResolution: String? = null
        var pendingName: String? = null
        var expectingUri = false

        for (line in lines) {
            when {
                line.startsWith("#EXT-X-STREAM-INF:") -> {
                    val attrs = attributes(line.substringAfter(':'))
                    pendingBandwidth = attrs["BANDWIDTH"]?.toLongOrNull() ?: 0L
                    pendingResolution = attrs["RESOLUTION"]
                    pendingName = attrs["NAME"]
                    expectingUri = true
                }

                line.startsWith("#") -> Unit

                expectingUri -> {
                    variants += StreamVariant(
                        url = resolve(playlistUrl, line),
                        bandwidth = pendingBandwidth,
                        resolution = pendingResolution,
                        name = pendingName,
                    )
                    expectingUri = false
                }
            }
        }
        return if (variants.isEmpty()) null else HlsPlaylist.Master(variants)
    }

    private fun parseMedia(playlistUrl: String, lines: List<String>): HlsPlaylist.Media {
        val segments = mutableListOf<StreamSegment>()
        var initSegment: StreamSegment? = null
        var key: StreamKey? = null
        var mediaSequence = 0L
        var segmentIndex = 0
        var pendingRange: Pair<Long, Long?>? = null
        var expectSegment = false
        var hasEndList = false
        var isFmp4 = false
        var runStart = 0
        val keyUrls = linkedSetOf<String>()
        val lastRangeEnd = mutableMapOf<String, Long>()

        for (line in lines) {
            when {
                line.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> {
                    mediaSequence = line.substringAfter(':').trim().toLongOrNull() ?: 0L
                }

                line.startsWith("#EXT-X-MAP:") -> {
                    val attrs = attributes(line.substringAfter(':'))
                    val uri = attrs["URI"] ?: continue
                    val range = attrs["BYTERANGE"]?.let(::parseByteRange)
                    initSegment = StreamSegment(
                        url = resolve(playlistUrl, uri),
                        rangeStart = range?.second,
                        rangeLength = range?.first,
                        key = key?.let { current ->
                            if (current.iv != null) {
                                current
                            } else {
                                current.copy(iv = ivFor(mediaSequence))
                            }
                        },
                    )
                    isFmp4 = true
                }

                line.startsWith("#EXT-X-KEY:") -> {
                    val attrs = attributes(line.substringAfter(':'))
                    when (val method = attrs["METHOD"] ?: "NONE") {
                        "NONE" -> key = null
                        "AES-128" -> {
                            val keyFormat = attrs["KEYFORMAT"]
                            if (keyFormat != null && !keyFormat.equals("identity", true)) {
                                throw UnsupportedStreamException(
                                    "DRM-protected stream (KEYFORMAT=$keyFormat) is not supported",
                                )
                            }
                            val uri = attrs["URI"]?.takeIf { it.isNotBlank() }
                                ?: throw UnsupportedStreamException("AES-128 key URI is missing")
                            key = StreamKey(
                                method = method,
                                uri = resolve(playlistUrl, uri),
                                iv = attrs["IV"]?.let(::parseIv),
                            )
                            keyUrls += key!!.uri
                        }

                        else -> throw UnsupportedStreamException(
                            "DRM-protected stream ($method) is not supported; only AES-128 is",
                        )
                    }
                }

                line.startsWith("#EXT-X-BYTERANGE:") -> {
                    pendingRange = parseByteRange(line.substringAfter(':'))
                }

                line.startsWith("#EXTINF") -> expectSegment = true
                line.startsWith("#EXT-X-ENDLIST") -> hasEndList = true
                line.startsWith("#EXT-X-PLAYLIST-TYPE:") -> {
                    if (line.substringAfter(':').trim().equals("LIVE", ignoreCase = true)) {
                        throw UnsupportedStreamException("Live streams are not supported")
                    }
                }

                line.startsWith("#EXT-X-DISCONTINUITY") -> {
                    // Ad pre-roll isolation: a lone segment before a break is
                    // an interstitial stitched in front of the content.
                    if (segments.size - runStart == 1) {
                        segments.removeAt(segments.lastIndex)
                    }
                    runStart = segments.size
                    pendingRange = null
                    expectSegment = false
                }

                line.startsWith("#") -> Unit

                expectSegment -> {
                    val url = resolve(playlistUrl, line)
                    var rangeStart: Long? = null
                    var rangeLength: Long? = null
                    pendingRange?.let { (length, offset) ->
                        val start = offset ?: lastRangeEnd[url] ?: 0L
                        rangeStart = start
                        rangeLength = length
                        lastRangeEnd[url] = start + length
                    }

                    val segmentKey = key?.let { current ->
                        if (current.iv != null) {
                            current
                        } else {
                            current.copy(iv = ivFor(mediaSequence + segmentIndex))
                        }
                    }

                    segments += StreamSegment(
                        url = url,
                        rangeStart = rangeStart,
                        rangeLength = rangeLength,
                        key = segmentKey,
                    )
                    segmentIndex++
                    pendingRange = null
                    expectSegment = false
                    if (url.substringBefore('?').endsWith(".mp4") || url.contains(".m4s")) {
                        isFmp4 = true
                    }
                }
            }
        }

        if (segments.isEmpty()) {
            throw UnsupportedStreamException("No media segments found in this playlist")
        }
        return HlsPlaylist.Media(
            segments = segments,
            initSegment = initSegment,
            isLive = !hasEndList,
            isFmp4 = isFmp4,
            keyUrls = keyUrls.toList(),
            isMultiKey = keyUrls.size > 1,
        )
    }

    /** Resolves a possibly relative playlist URI against the playlist URL. */
    fun resolve(base: String, relative: String): String = resolveUrl(base, relative)

    private fun parseByteRange(value: String): Pair<Long, Long?> {
        val length = value.substringBefore('@').trim().toLongOrNull() ?: 0L
        val offset = value.substringAfter('@', "").trim().toLongOrNull()
        return length to offset
    }

    private fun parseIv(value: String): ByteArray? {
        val hex = value.trim().removePrefix("0x").removePrefix("0X")
        if (hex.isEmpty() || hex.length % 2 != 0) return null
        val bytes = runCatching {
            ByteArray(hex.length / 2) { index ->
                hex.substring(index * 2, index * 2 + 2).toInt(16).toByte()
            }
        }.getOrNull() ?: return null
        return if (bytes.size >= 16) bytes.copyOfRange(bytes.size - 16, bytes.size) else {
            ByteArray(16).also { bytes.copyInto(it, 16 - bytes.size) }
        }
    }

    /** AES-128 IV defaults to the media sequence number, big-endian. */
    private fun ivFor(sequence: Long): ByteArray {
        val iv = ByteArray(16)
        var value = sequence
        for (index in 15 downTo 8) {
            iv[index] = (value and 0xFF).toByte()
            value = value ushr 8
        }
        return iv
    }

    /** Parses `KEY=value,KEY="quoted, value"` attribute lists. */
    private fun attributes(input: String): Map<String, String> {
        val result = mutableMapOf<String, String>()
        var index = 0
        while (index < input.length) {
            val equals = input.indexOf('=', index)
            if (equals < 0) break
            val key = input.substring(index, equals).trim().trimStart(',')
            var cursor = equals + 1
            val value: String
            if (cursor < input.length && input[cursor] == '"') {
                val end = input.indexOf('"', cursor + 1).let { if (it < 0) input.length else it }
                value = input.substring(cursor + 1, end)
                cursor = end + 1
            } else {
                val end = input.indexOf(',', cursor).let { if (it < 0) input.length else it }
                value = input.substring(cursor, end).trim()
                cursor = end
            }
            result[key] = value
            index = cursor
        }
        return result
    }
}
