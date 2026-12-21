package com.hackneyed.hekza.downloader.stream

import java.io.File

/**
 * Media container recognised from the first bytes of a stream part.
 *
 * The extension/MIME pair is the one a completed download should carry:
 * MPEG-TS and ADTS AAC are remuxed into MP4 when possible, so their raw
 * values are only used when conversion is disabled or fails.
 */
enum class ContainerFormat(val extension: String, val mimeType: String) {
    FMP4("mp4", "video/mp4"),
    MPEG_TS("ts", "video/mp2t"),
    ADTS_AAC("aac", "audio/aac"),
    WEBM("webm", "video/webm"),
    MP3("mp3", "audio/mpeg"),
    UNKNOWN("bin", "application/octet-stream"),
}

/**
 * Byte-level container sniffing. Only the first bytes of a part are needed,
 * which keeps the check cheap enough to run before a download is assembled.
 */
object ContainerDetector {

    private val MP4_BOX_TYPES = setOf(
        "ftyp", "styp", "moof", "moov", "mdat", "sidx", "free", "skip", "emsg", "prft",
    )

    fun detect(header: ByteArray, length: Int = header.size): ContainerFormat {
        val size = minOf(length, header.size)
        if (size <= 0) return ContainerFormat.UNKNOWN

        // WebM/Matroska EBML header.
        if (size >= 4 &&
            header[0] == 0x1A.toByte() && header[1] == 0x45.toByte() &&
            header[2] == 0xDF.toByte() && header[3] == 0xA3.toByte()
        ) {
            return ContainerFormat.WEBM
        }

        // MPEG-TS: 0x47 sync byte repeats every 188 bytes.
        if (header[0] == 0x47.toByte()) {
            if (size < 189 || header[188] == 0x47.toByte()) {
                return ContainerFormat.MPEG_TS
            }
        }

        // ISO BMFF (fMP4): a box length followed by a known box type.
        if (size >= 8) {
            val type = String(header, 4, 4, Charsets.US_ASCII)
            if (type in MP4_BOX_TYPES) return ContainerFormat.FMP4
        }

        // ADTS AAC: 12-bit sync, layer bits 00.
        if (size >= 2) {
            val b0 = header[0].toInt() and 0xFF
            val b1 = header[1].toInt() and 0xFF
            if (b0 == 0xFF && (b1 and 0xF6) == 0xF0) return ContainerFormat.ADTS_AAC
            // MP3: ID3 tag or an MPEG audio frame sync (layer != 00).
            if ((header[0] == 'I'.code.toByte() && size >= 3 &&
                    header[1] == 'D'.code.toByte() && header[2] == '3'.code.toByte()) ||
                (b0 == 0xFF && (b1 and 0xE0) == 0xE0)
            ) {
                return ContainerFormat.MP3
            }
        }
        return ContainerFormat.UNKNOWN
    }

    fun detect(file: File, maxBytes: Int = 512): ContainerFormat {
        if (!file.exists()) return ContainerFormat.UNKNOWN
        val header = ByteArray(maxBytes)
        val read = runCatching {
            file.inputStream().use { input -> input.read(header) }
        }.getOrDefault(-1)
        if (read <= 0) return ContainerFormat.UNKNOWN
        return detect(header, read)
    }

    /** True when the parts can be appended byte for byte without a muxer. */
    fun isDirectlyConcatenable(format: ContainerFormat): Boolean = when (format) {
        ContainerFormat.FMP4, ContainerFormat.WEBM, ContainerFormat.UNKNOWN -> true
        ContainerFormat.MPEG_TS, ContainerFormat.ADTS_AAC, ContainerFormat.MP3 -> false
    }
}
