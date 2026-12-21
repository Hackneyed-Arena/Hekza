package com.hackneyed.hekza.downloader.stream

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer

/**
 * Stream-copy remuxer built on [MediaExtractor] + [MediaMuxer].
 *
 * AndroidX Media3 Transformer would also do this, but it adds a large
 * dependency tree for a job the platform muxer already does: TS/ADTS input
 * tracks are copied (no re-encode) into an MP4 container. Returns false on any
 * failure so the caller can keep the raw download instead of losing it.
 */
class Mp4Remuxer {

    suspend fun remux(
        input: File,
        output: File,
        onProgress: suspend (Float) -> Unit = {},
    ): Boolean {
        if (output.exists()) output.delete()
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        return try {
            extractor.setDataSource(input.absolutePath)
            val sourceTracks = (0 until extractor.trackCount).filter { index ->
                val mime = extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)
                mime != null && isSupported(mime)
            }
            if (sourceTracks.isEmpty()) return false

            muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val outputTracks = sourceTracks.map { index ->
                muxer.addTrack(extractor.getTrackFormat(index))
            }
            muxer.start()

            val durations = sourceTracks.map { index ->
                val format = extractor.getTrackFormat(index)
                if (format.containsKey(MediaFormat.KEY_DURATION)) {
                    format.getLong(MediaFormat.KEY_DURATION).coerceAtLeast(0L)
                } else {
                    0L
                }
            }
            val totalDuration = durations.sum().coerceAtLeast(1L)

            var writtenDuration = 0L
            var selected = -1
            sourceTracks.forEachIndexed { position, track ->
                if (selected >= 0) extractor.unselectTrack(selected)
                extractor.selectTrack(track)
                selected = track
                extractor.seekTo(0L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)

                val format = extractor.getTrackFormat(track)
                val maxSize = if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                    format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE)
                } else {
                    1 shl 20
                }
                val buffer = ByteBuffer.allocateDirect(maxSize.coerceAtLeast(64 * 1024))
                val info = MediaCodec.BufferInfo()
                var lastTime = 0L
                while (true) {
                    val size = extractor.readSampleData(buffer, 0)
                    if (size < 0) break
                    val time = extractor.sampleTime.coerceAtLeast(0L)
                    lastTime = time
                    var flags = 0
                    val sampleFlags = extractor.sampleFlags
                    if (sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) {
                        flags = flags or MediaCodec.BUFFER_FLAG_KEY_FRAME
                    }
                    if (sampleFlags and MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME != 0) {
                        flags = flags or MediaCodec.BUFFER_FLAG_PARTIAL_FRAME
                    }
                    info.set(0, size, time, flags)
                    muxer.writeSampleData(outputTracks[position], buffer, info)
                    extractor.advance()
                }
                writtenDuration += if (durations[position] > 0L) {
                    durations[position]
                } else {
                    lastTime
                }
                onProgress((writtenDuration.toFloat() / totalDuration).coerceIn(0f, 1f))
            }
            muxer.stop()
            true
        } catch (_: Exception) {
            output.delete()
            false
        } finally {
            runCatching { muxer?.release() }
            extractor.release()
        }
    }

    private fun isSupported(mime: String): Boolean =
        mime.startsWith("video/") || mime.startsWith("audio/")
}
