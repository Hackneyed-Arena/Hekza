package com.hackneyed.hekza.downloader.stream

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.SystemClock
import com.hackneyed.hekza.data.DownloadEntity
import com.hackneyed.hekza.data.DownloadRepository
import com.hackneyed.hekza.downloader.FileTarget
import com.hackneyed.hekza.downloader.RandomAccessTarget
import com.hackneyed.hekza.downloader.SpeedLimiter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Resume state for a stream. Kept in the existing `segmentState` column so no
 * database migration is needed: completed segments are committed atomically,
 * a partially written segment is re-fetched on resume.
 */
data class StreamState(
    val completed: Int,
    val committedBytes: Long,
    val totalSegments: Int,
) {
    fun serialize(): String = "STREAM|$completed|$committedBytes|$totalSegments"

    companion object {
        fun parse(raw: String): StreamState? {
            if (!raw.startsWith("STREAM|")) return null
            val parts = raw.split('|')
            if (parts.size != 4) return null
            return StreamState(
                completed = parts[1].toIntOrNull() ?: return null,
                committedBytes = parts[2].toLongOrNull() ?: return null,
                totalSegments = parts[3].toIntOrNull() ?: return null,
            )
        }
    }
}

/**
 * Downloads an HLS/DASH manifest segment by segment, decrypting AES-128
 * segments and appending them to the destination in order.
 */
class StreamAssembler(
    private val client: OkHttpClient,
    private val repository: DownloadRepository,
    private val speeds: MutableStateFlow<Map<Long, Long>>,
    private val cacheDir: File,
    private val speedLimiter: SpeedLimiter,
) {

    suspend fun assemble(
        download: DownloadEntity,
        manifest: StreamManifest,
        target: RandomAccessTarget,
        fresh: Boolean,
    ): Long = withContext(Dispatchers.IO) {
        val items = buildList {
            manifest.initSegment?.let(::add)
            addAll(manifest.segments)
        }

        val saved = if (fresh) {
            null
        } else {
            StreamState.parse(download.segmentState)
                ?.takeIf { it.totalSegments == items.size && it.completed in 0..items.size }
        }
        var completed = saved?.completed ?: 0
        var committed = saved?.committedBytes ?: 0L
        target.truncate(if (fresh) 0L else committed)

        val keyCache = mutableMapOf<String, ByteArray>()
        var lastPersist = SystemClock.elapsedRealtime()
        var lastSampleBytes = committed
        var lastSampleTime = lastPersist

        try {
            for (index in completed until items.size) {
                var segmentBytes = 0L
                fetchSegment(items[index], keyCache) { buffer, read ->
                    target.writeAt(committed + segmentBytes, buffer, read)
                    segmentBytes += read

                    val now = SystemClock.elapsedRealtime()
                    if (now - lastPersist >= PERSIST_INTERVAL_MS) {
                        val elapsed = (now - lastSampleTime).coerceAtLeast(1L)
                        val written = committed + segmentBytes
                        val speed = ((written - lastSampleBytes) * 1000L / elapsed)
                            .coerceAtLeast(0L)
                        repository.updateProgress(
                            id = download.id,
                            downloadedBytes = written,
                            totalBytes = estimateTotal(committed, completed, items.size),
                            speedBytesPerSec = speed,
                            segmentState = StreamState(completed, committed, items.size).serialize(),
                        )
                        speeds.update { it + (download.id to speed) }
                        lastPersist = now
                        lastSampleTime = now
                        lastSampleBytes = written
                    }
                }

                committed += segmentBytes
                completed = index + 1
                repository.updateProgress(
                    id = download.id,
                    downloadedBytes = committed,
                    totalBytes = estimateTotal(committed, completed, items.size),
                    speedBytesPerSec = 0,
                    segmentState = StreamState(completed, committed, items.size).serialize(),
                )
            }
            committed
        } finally {
            withContext(NonCancellable) {
                repository.updateProgress(
                    id = download.id,
                    downloadedBytes = committed,
                    totalBytes = estimateTotal(committed, completed, items.size),
                    speedBytesPerSec = 0,
                    segmentState = StreamState(completed, committed, items.size).serialize(),
                )
                speeds.update { it - download.id }
            }
        }
    }

    private suspend fun fetchSegment(
        segment: StreamSegment,
        keyCache: MutableMap<String, ByteArray>,
        onChunk: suspend (buffer: ByteArray, read: Int) -> Unit,
    ) {
        val request = Request.Builder()
            .url(segment.url)
            .header("Accept-Encoding", "identity")
            .apply {
                val start = segment.rangeStart
                if (start != null) {
                    val length = segment.rangeLength ?: 1L
                    header("Range", "bytes=$start-${start + length - 1}")
                }
            }
            .build()

        val call = client.newCall(request)
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("HTTP ${response.code} for a stream segment")
                }
                val body = response.body ?: throw IOException("Empty stream segment")

                val input = if (segment.key != null) {
                    val key = keyCache.getOrPut(segment.key.uri) { fetchKey(segment.key.uri) }
                    val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
                    cipher.init(
                        Cipher.DECRYPT_MODE,
                        SecretKeySpec(key, "AES"),
                        IvParameterSpec(segment.key.iv ?: ByteArray(16)),
                    )
                    CipherInputStream(body.byteStream(), cipher)
                } else {
                    body.byteStream()
                }

                input.use { stream ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = stream.read(buffer)
                        if (read == -1) break
                        speedLimiter.acquire(read)
                        onChunk(buffer, read)
                    }
                }
            }
        } finally {
            call.cancel()
        }
    }

    private fun fetchKey(uri: String): ByteArray {
        val call = client.newCall(Request.Builder().url(uri).build())
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) throw IOException("HTTP ${response.code} for AES key")
                val bytes = response.body?.bytes() ?: throw IOException("Empty AES key")
                if (bytes.size < 16) throw IOException("Invalid AES key")
                return bytes.copyOfRange(0, 16)
            }
        } finally {
            call.cancel()
        }
    }

    /**
     * Downloads the video and audio tracks separately, muxes them into an MP4
     * with MediaMuxer, then copies the result into the real destination.
     *
     * Resume state:
     * `MUX|phase|vDone|vCommitted|vTotal|aDone|aCommitted|aTotal|copiedBytes`
     */
    suspend fun assembleMuxed(
        download: DownloadEntity,
        manifest: StreamManifest,
        target: RandomAccessTarget,
        fresh: Boolean,
    ): Long = withContext(Dispatchers.IO) {
        val directory = File(cacheDir, "stream_${download.id}")
        if (fresh) directory.deleteRecursively()
        if (!directory.exists() && !directory.mkdirs()) {
            throw IOException("Unable to create the stream cache")
        }

        val videoItems = buildList {
            manifest.initSegment?.let(::add)
            addAll(manifest.segments)
        }
        val audioItems = buildList {
            manifest.audioInitSegment?.let(::add)
            addAll(manifest.audioSegments)
        }
        val videoFile = File(directory, "video.${manifest.extension}")
        val audioFile = File(directory, "audio.${audioExtension(manifest.audioMimeType)}")
        val muxedFile = File(directory, "muxed.mp4")

        fun initialState() = MuxState(
            videoTotal = videoItems.size,
            audioTotal = audioItems.size,
        )

        var state = if (fresh) {
            initialState()
        } else {
            MuxState.parse(download.segmentState)
                ?.takeIf {
                    it.videoTotal == videoItems.size && it.audioTotal == audioItems.size
                }
                ?: initialState()
        }
        if (fresh) target.truncate(0)

        var lastTime = SystemClock.elapsedRealtime()
        var lastBytes = state.videoCommitted + state.audioCommitted
        speeds.update { it - download.id }

        suspend fun persist(speed: Long) {
            val written: Long
            val total: Long
            if (state.phase == PHASE_COPY) {
                written = state.copiedBytes
                total = muxedFile.takeIf { it.exists() }?.length() ?: 0L
            } else {
                written = state.videoCommitted + state.audioCommitted
                total = estimateTotal(
                    committed = written,
                    completed = state.videoDone + state.audioDone,
                    totalSegments = videoItems.size + audioItems.size,
                )
            }
            repository.updateProgress(download.id, written, total, speed, state.serialize())
        }

        try {
            if (state.phase == PHASE_TRACKS) {
                if (state.videoDone < videoItems.size) {
                    downloadTrack(
                        items = videoItems,
                        file = videoFile,
                        startIndex = state.videoDone,
                        startBytes = state.videoCommitted,
                    ) { done, committed ->
                        state = state.copy(videoDone = done, videoCommitted = committed)
                        val now = SystemClock.elapsedRealtime()
                        val written = state.videoCommitted + state.audioCommitted
                        val speed = ((written - lastBytes) * 1000L /
                            (now - lastTime).coerceAtLeast(1L)).coerceAtLeast(0L)
                        speeds.update { it + (download.id to speed) }
                        persist(speed)
                        lastTime = now
                        lastBytes = written
                    }
                }
                if (state.audioDone < audioItems.size) {
                    downloadTrack(
                        items = audioItems,
                        file = audioFile,
                        startIndex = state.audioDone,
                        startBytes = state.audioCommitted,
                    ) { done, committed ->
                        state = state.copy(audioDone = done, audioCommitted = committed)
                        val now = SystemClock.elapsedRealtime()
                        val written = state.videoCommitted + state.audioCommitted
                        val speed = ((written - lastBytes) * 1000L /
                            (now - lastTime).coerceAtLeast(1L)).coerceAtLeast(0L)
                        speeds.update { it + (download.id to speed) }
                        persist(speed)
                        lastTime = now
                        lastBytes = written
                    }
                }
                state = state.copy(phase = PHASE_MUX)
                persist(0L)
            }

            if (state.phase == PHASE_MUX) {
                try {
                    muxTracks(videoFile, audioFile, muxedFile)
                } catch (_: Exception) {
                    // A codec the device cannot mux: keep the video track
                    // rather than losing the whole download.
                    videoFile.copyTo(muxedFile, overwrite = true)
                }
                state = state.copy(phase = PHASE_COPY, copiedBytes = 0L)
                persist(0L)
            }

            target.truncate(state.copiedBytes)
            lastTime = SystemClock.elapsedRealtime()
            lastBytes = state.copiedBytes
            copyInto(muxedFile, target, state.copiedBytes) { copied ->
                state = state.copy(copiedBytes = copied)
                val now = SystemClock.elapsedRealtime()
                val speed = ((copied - lastBytes) * 1000L /
                    (now - lastTime).coerceAtLeast(1L)).coerceAtLeast(0L)
                speeds.update { it + (download.id to speed) }
                persist(speed)
                lastTime = now
                lastBytes = copied
            }
            runCatching { target.flush() }
            val length = muxedFile.length()
            directory.deleteRecursively()
            length
        } finally {
            withContext(NonCancellable) {
                persist(0L)
                speeds.update { it - download.id }
            }
        }
    }

    private suspend fun downloadTrack(
        items: List<StreamSegment>,
        file: File,
        startIndex: Int,
        startBytes: Long,
        onProgress: suspend (completed: Int, committed: Long) -> Unit,
    ) {
        val keyCache = mutableMapOf<String, ByteArray>()
        val target = FileTarget(file)
        try {
            target.truncate(startBytes)
            var completed = startIndex
            var committed = startBytes
            for (index in startIndex until items.size) {
                var segmentBytes = 0L
                fetchSegment(items[index], keyCache) { buffer, read ->
                    target.writeAt(committed + segmentBytes, buffer, read)
                    segmentBytes += read
                }
                committed += segmentBytes
                completed = index + 1
                onProgress(completed, committed)
            }
        } finally {
            runCatching { target.flush() }
            target.close()
        }
    }

    private fun muxTracks(videoFile: File, audioFile: File, output: File) {
        if (output.exists()) output.delete()
        val videoExtractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            videoExtractor.setDataSource(videoFile.absolutePath)
            audioExtractor.setDataSource(audioFile.absolutePath)

            val videoTrack = firstTrack(videoExtractor, "video/")
                ?: throw IOException("No video track to mux")
            val audioTrack = firstTrack(audioExtractor, "audio/")
                ?: throw IOException("No audio track to mux")
            videoExtractor.selectTrack(videoTrack)
            audioExtractor.selectTrack(audioTrack)

            val videoFormat = videoExtractor.getTrackFormat(videoTrack)
            val audioFormat = audioExtractor.getTrackFormat(audioTrack)

            muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val videoOut = muxer.addTrack(videoFormat)
            val audioOut = muxer.addTrack(audioFormat)
            muxer.start()
            writeTrack(videoExtractor, videoFormat, muxer, videoOut)
            writeTrack(audioExtractor, audioFormat, muxer, audioOut)
            muxer.stop()
        } finally {
            runCatching { muxer?.release() }
            videoExtractor.release()
            audioExtractor.release()
        }
    }

    private fun firstTrack(extractor: MediaExtractor, mimePrefix: String): Int? =
        (0 until extractor.trackCount).firstOrNull { index ->
            extractor.getTrackFormat(index)
                .getString(MediaFormat.KEY_MIME)
                ?.startsWith(mimePrefix) == true
        }

    private fun writeTrack(
        extractor: MediaExtractor,
        format: MediaFormat,
        muxer: MediaMuxer,
        track: Int,
    ) {
        val maxSize = if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
            format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE)
        } else {
            1 shl 20
        }
        val buffer = ByteBuffer.allocateDirect(maxSize.coerceAtLeast(64 * 1024))
        val info = MediaCodec.BufferInfo()
        while (true) {
            val size = extractor.readSampleData(buffer, 0)
            if (size < 0) break
            // Extractor sample flags are not BufferInfo flags; map the ones
            // the muxer understands.
            var flags = 0
            val sampleFlags = extractor.sampleFlags
            if (sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) {
                flags = flags or MediaCodec.BUFFER_FLAG_KEY_FRAME
            }
            if (sampleFlags and MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME != 0) {
                flags = flags or MediaCodec.BUFFER_FLAG_PARTIAL_FRAME
            }
            info.set(0, size, extractor.sampleTime, flags)
            muxer.writeSampleData(track, buffer, info)
            extractor.advance()
        }
    }

    private suspend fun copyInto(
        source: File,
        target: RandomAccessTarget,
        start: Long,
        onProgress: suspend (copied: Long) -> Unit,
    ) {
        RandomAccessFile(source, "r").use { file ->
            file.seek(start)
            val buffer = ByteArray(BUFFER_SIZE)
            var copied = start
            var lastReported = start
            var lastTime = SystemClock.elapsedRealtime()
            while (true) {
                currentCoroutineContext().ensureActive()
                val read = file.read(buffer)
                if (read == -1) break
                target.writeAt(copied, buffer, read)
                copied += read
                val now = SystemClock.elapsedRealtime()
                if (copied - lastReported >= 1_000_000L || now - lastTime >= PERSIST_INTERVAL_MS) {
                    onProgress(copied)
                    lastReported = copied
                    lastTime = now
                }
            }
            if (copied != lastReported) onProgress(copied)
        }
    }

    private fun audioExtension(mimeType: String?): String =
        if (mimeType?.contains("webm", ignoreCase = true) == true) "webm" else "m4a"

    private fun estimateTotal(committed: Long, completed: Int, totalSegments: Int): Long {
        if (completed <= 0 || committed <= 0L) return 0L
        return (committed / completed * totalSegments).coerceAtLeast(committed)
    }

    companion object {
        private const val BUFFER_SIZE = 64 * 1024
        private const val PERSIST_INTERVAL_MS = 700L
    }
}

private const val PHASE_TRACKS = 0
private const val PHASE_MUX = 1
private const val PHASE_COPY = 2

/** Resume state for [StreamAssembler.assembleMuxed]. */
private data class MuxState(
    val phase: Int = PHASE_TRACKS,
    val videoDone: Int = 0,
    val videoCommitted: Long = 0L,
    val videoTotal: Int = 0,
    val audioDone: Int = 0,
    val audioCommitted: Long = 0L,
    val audioTotal: Int = 0,
    val copiedBytes: Long = 0L,
) {
    fun serialize(): String =
        "MUX|$phase|$videoDone|$videoCommitted|$videoTotal|" +
            "$audioDone|$audioCommitted|$audioTotal|$copiedBytes"

    companion object {
        fun parse(raw: String): MuxState? {
            if (!raw.startsWith("MUX|")) return null
            val parts = raw.split('|')
            if (parts.size != 9) return null
            return MuxState(
                phase = parts[1].toIntOrNull() ?: return null,
                videoDone = parts[2].toIntOrNull() ?: return null,
                videoCommitted = parts[3].toLongOrNull() ?: return null,
                videoTotal = parts[4].toIntOrNull() ?: return null,
                audioDone = parts[5].toIntOrNull() ?: return null,
                audioCommitted = parts[6].toLongOrNull() ?: return null,
                audioTotal = parts[7].toIntOrNull() ?: return null,
                copiedBytes = parts[8].toLongOrNull() ?: return null,
            )
        }
    }
}
