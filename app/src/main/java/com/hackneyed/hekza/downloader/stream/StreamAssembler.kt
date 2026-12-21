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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Outcome of assembling a stream: the final byte count plus the container the
 * bytes actually ended up in (remuxing can change `.ts` to `.mp4` and can fall
 * back to the raw container on failure).
 */
data class StreamResult(
    val bytes: Long,
    val extension: String,
    val mimeType: String,
    val converted: Boolean = false,
    /** Parts that could not be downloaded and were skipped. */
    val prunedParts: Int = 0,
)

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
 *
 * When the parts turn out to be MPEG-TS or ADTS AAC (or a mix), they are
 * collected in a cache file and stream-copied into MP4 with [Mp4Remuxer].
 * A failed remux keeps the raw download instead of losing it.
 */
class StreamAssembler(
    private val client: OkHttpClient,
    private val repository: DownloadRepository,
    private val speeds: MutableStateFlow<Map<Long, Long>>,
    private val cacheDir: File,
    private val speedLimiter: SpeedLimiter,
    private val remuxer: Mp4Remuxer = Mp4Remuxer(),
) {

    suspend fun assemble(
        download: DownloadEntity,
        manifest: StreamManifest,
        target: RandomAccessTarget,
        fresh: Boolean,
        requestHeaders: Map<String, String> = emptyMap(),
        convertToMp4: Boolean = true,
    ): StreamResult = withContext(Dispatchers.IO) {
        validateEncryption(manifest)
        val items = buildList {
            manifest.initSegment?.let(::add)
            addAll(manifest.segments)
        }
        if (items.isEmpty()) throw IOException("No stream parts to download")

        val keyCache = mutableMapOf<String, ByteArray>()
        val detected = detectContainer(items.first(), keyCache, requestHeaders, manifest)
        // An fMP4 init section followed by TS media must not be concatenated
        // blindly: trust the media part when the two disagree.
        val mediaDetected = if (manifest.initSegment != null && manifest.segments.isNotEmpty()) {
            detectContainer(manifest.segments.first(), keyCache, requestHeaders, manifest)
        } else {
            detected
        }
        val container = if (detected == ContainerFormat.FMP4 &&
            mediaDetected != ContainerFormat.FMP4
        ) {
            mediaDetected
        } else {
            detected
        }
        val remux = convertToMp4 && !ContainerDetector.isDirectlyConcatenable(container)

        if (!remux) {
            assembleDirect(
                download = download,
                items = items,
                target = target,
                fresh = fresh,
                keyCache = keyCache,
                requestHeaders = requestHeaders,
                container = container,
            )
        } else {
            assembleRemuxed(
                download = download,
                items = items,
                detected = container,
                target = target,
                fresh = fresh,
                keyCache = keyCache,
                requestHeaders = requestHeaders,
            )
        }
    }

    private suspend fun assembleDirect(
        download: DownloadEntity,
        items: List<StreamSegment>,
        target: RandomAccessTarget,
        fresh: Boolean,
        keyCache: MutableMap<String, ByteArray>,
        requestHeaders: Map<String, String>,
        container: ContainerFormat,
    ): StreamResult {
        val saved = if (fresh) {
            null
        } else {
            StreamState.parse(download.segmentState)
                ?.takeIf {
                    it.totalSegments == items.size &&
                        it.completed in 0..items.size &&
                        // A run that pruned every part must be retryable.
                        !(it.completed == items.size && it.committedBytes == 0L)
                }
        }
        var completed = saved?.completed ?: 0
        var committed = saved?.committedBytes ?: 0L
        target.truncate(if (fresh) 0L else committed)

        var lastPersist = SystemClock.elapsedRealtime()
        var lastSampleBytes = committed
        var lastSampleTime = lastPersist
        var pruned = 0
        var lastError: Exception? = null

        try {
            for (index in completed until items.size) {
                var segmentBytes = 0L
                try {
                    retryPart {
                        // A failed attempt may have written half a part:
                        // restart it at the last complete boundary.
                        target.truncate(committed)
                        segmentBytes = 0L
                        fetchSegment(items[index], keyCache, requestHeaders) { buffer, read ->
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
                                    segmentState = StreamState(completed, committed, items.size)
                                        .serialize(),
                                )
                                speeds.update { it + (download.id to speed) }
                                lastPersist = now
                                lastSampleTime = now
                                lastSampleBytes = written
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Prune the broken part instead of failing the whole file;
                    // the playable remainder is still worth keeping.
                    pruned++
                    lastError = e
                    runCatching { target.truncate(committed) }
                    segmentBytes = 0L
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
            if (committed == 0L) {
                throw IOException(
                    "All stream parts failed" + (lastError?.message?.let { ": $it" } ?: ""),
                )
            }
            return StreamResult(
                bytes = committed,
                extension = container.extension,
                mimeType = container.mimeType,
                prunedParts = pruned,
            )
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

    /**
     * Downloads the parts into a cache file, remuxes it to MP4 (stream copy)
     * and copies the result into [target].
     *
     * The progress bar is split in two halves: parts fill the first half, the
     * remux/copy fills the second, so it never jumps backwards. The remux
     * percentage itself is reported in the segment state.
     */
    private suspend fun assembleRemuxed(
        download: DownloadEntity,
        items: List<StreamSegment>,
        detected: ContainerFormat,
        target: RandomAccessTarget,
        fresh: Boolean,
        keyCache: MutableMap<String, ByteArray>,
        requestHeaders: Map<String, String>,
    ): StreamResult {
        val directory = File(cacheDir, "stream_${download.id}")
        if (fresh) directory.deleteRecursively()
        if (!directory.exists() && !directory.mkdirs()) {
            throw IOException("Unable to create the stream cache")
        }
        val source = File(directory, "source.${detected.extension}")
        val remuxed = File(directory, "remuxed.mp4")

        var state = if (fresh) {
            RemuxState(totalSegments = items.size)
        } else {
            RemuxState.parse(download.segmentState)
                ?.takeIf { it.totalSegments == items.size }
                ?: RemuxState(totalSegments = items.size)
        }
        // A previous run that pruned every part leaves done at the end with
        // nothing committed: start over on retry instead of remuxing nothing.
        if (state.phase == RMX_PARTS && state.done > 0 && state.committed == 0L) {
            state = RemuxState(totalSegments = items.size)
        }
        // A copy can only resume into an output that still exists.
        if (state.phase == RMX_COPY && !state.raw && !remuxed.exists()) {
            state = RemuxState(totalSegments = items.size)
        }
        if (state.phase != RMX_PARTS && !source.exists()) {
            state = RemuxState(totalSegments = items.size)
        }
        if (fresh) target.truncate(0)

        suspend fun persist(speed: Long, muxPercent: Int? = null, inFlight: Long = 0L) {
            val written: Long
            val total: Long
            when (state.phase) {
                RMX_REMUX -> {
                    written = state.committed
                    total = (state.progressBase * 2).coerceAtLeast(written)
                }

                RMX_COPY -> {
                    written = state.committed + state.copiedBytes
                    total = state.committed + state.outputBytes.coerceAtLeast(state.copiedBytes)
                }

                else -> {
                    written = state.committed + inFlight
                    total = (state.progressBase * 2).coerceAtLeast(written)
                }
            }
            val serialized = if (muxPercent != null) {
                state.serialize() + "|mux=$muxPercent"
            } else {
                state.serialize()
            }
            repository.updateProgress(download.id, written, total, speed, serialized)
        }

        speeds.update { it - download.id }
        try {
            if (state.phase == RMX_PARTS) {
                val sourceTarget = FileTarget(source)
                try {
                    sourceTarget.truncate(state.committed)
                    var lastPersist = SystemClock.elapsedRealtime()
                    var lastBytes = state.committed
                    var lastError: Exception? = null
                    for (index in state.done until items.size) {
                        var segmentBytes = 0L
                        try {
                            retryPart {
                                sourceTarget.truncate(state.committed)
                                segmentBytes = 0L
                                fetchSegment(items[index], keyCache, requestHeaders) { buffer, read ->
                                    sourceTarget.writeAt(state.committed + segmentBytes, buffer, read)
                                    segmentBytes += read
                                    val now = SystemClock.elapsedRealtime()
                                    if (now - lastPersist >= PERSIST_INTERVAL_MS) {
                                        val written = state.committed + segmentBytes
                                        val speed = ((written - lastBytes) * 1000L /
                                            (now - lastPersist).coerceAtLeast(1L))
                                            .coerceAtLeast(0L)
                                        speeds.update { it + (download.id to speed) }
                                        persist(speed, inFlight = segmentBytes)
                                        lastPersist = now
                                        lastBytes = written
                                    }
                                }
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            lastError = e
                            runCatching { sourceTarget.truncate(state.committed) }
                            segmentBytes = 0L
                        }
                        state = state.copy(
                            done = index + 1,
                            committed = state.committed + segmentBytes,
                        )
                        state = state.copy(
                            progressBase = maxOf(
                                state.progressBase,
                                estimateTotal(state.committed, state.done, items.size),
                            ),
                        )
                        persist(0)
                    }
                    if (state.committed == 0L) {
                        throw IOException(
                            "All stream parts failed" +
                                (lastError?.message?.let { ": $it" } ?: ""),
                        )
                    }
                    sourceTarget.flush()
                } finally {
                    sourceTarget.close()
                }
                state = state.copy(phase = RMX_REMUX, sourceBytes = source.length())
                persist(0)
            }

            if (state.phase == RMX_REMUX) {
                val converted = remuxer.remux(source, remuxed) { fraction ->
                    persist(0, (fraction * 100).toInt().coerceIn(0, 100))
                }
                state = if (converted && remuxed.exists() && remuxed.length() > 0L) {
                    state.copy(
                        phase = RMX_COPY,
                        outputBytes = remuxed.length(),
                        copiedBytes = 0,
                        raw = false,
                    )
                } else {
                    state.copy(
                        phase = RMX_COPY,
                        outputBytes = source.length(),
                        copiedBytes = 0,
                        raw = true,
                    )
                }
                target.truncate(0)
                persist(0)
            }

            if (state.phase == RMX_COPY) {
                val output = if (state.raw) source else remuxed
                target.truncate(state.copiedBytes)
                var lastBytes = state.copiedBytes
                var lastTime = SystemClock.elapsedRealtime()
                copyInto(output, target, state.copiedBytes) { copied ->
                    state = state.copy(copiedBytes = copied)
                    val now = SystemClock.elapsedRealtime()
                    val speed = ((copied - lastBytes) * 1000L /
                        (now - lastTime).coerceAtLeast(1L)).coerceAtLeast(0L)
                    persist(speed)
                    lastBytes = copied
                    lastTime = now
                }
                target.flush()
                val length = output.length()
                val extension = when {
                    state.raw -> detected.extension
                    detected == ContainerFormat.ADTS_AAC -> "m4a"
                    else -> "mp4"
                }
                val mime = when {
                    state.raw -> detected.mimeType
                    detected == ContainerFormat.ADTS_AAC -> "audio/mp4"
                    else -> "video/mp4"
                }
                directory.deleteRecursively()
                return StreamResult(length, extension, mime, converted = !state.raw)
            }
            throw IOException("The stream conversion did not finish")
        } finally {
            withContext(NonCancellable) {
                persist(0)
                speeds.update { it - download.id }
            }
        }
    }

    private fun validateEncryption(manifest: StreamManifest) {
        val parts = buildList {
            manifest.initSegment?.let(::add)
            addAll(manifest.segments)
            manifest.audioInitSegment?.let(::add)
            addAll(manifest.audioSegments)
        }
        parts.mapNotNull { it.key }.forEach { key ->
            if (!key.method.equals("AES-128", ignoreCase = true)) {
                throw UnsupportedStreamException(
                    "DRM-protected stream (${key.method}) is not supported; only AES-128 is",
                )
            }
            if (key.uri.isBlank()) {
                throw UnsupportedStreamException("AES-128 key URI is missing")
            }
        }
    }

    /** Retries a flaky part a few times before the caller prunes it. */
    private suspend fun <T> retryPart(block: suspend () -> T): T {
        var attempt = 0
        while (true) {
            try {
                return block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                attempt++
                if (attempt >= MAX_PART_ATTEMPTS) throw e
                delay(PART_RETRY_DELAY_MS * attempt)
            }
        }
    }

    private suspend fun fetchSegment(
        segment: StreamSegment,
        keyCache: MutableMap<String, ByteArray>,
        requestHeaders: Map<String, String>,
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
                requestHeaders.forEach { (name, value) -> header(name, value) }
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
                    val key = fetchKey(segment.key, keyCache, requestHeaders)
                    decryptStream(body.byteStream(), key, segment.key.iv ?: ByteArray(16))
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

    /** Reads the first bytes of a part (decrypting when needed) to identify it. */
    private suspend fun detectContainer(
        segment: StreamSegment,
        keyCache: MutableMap<String, ByteArray>,
        requestHeaders: Map<String, String>,
        manifest: StreamManifest,
    ): ContainerFormat {
        val prefix = runCatching {
            fetchPrefix(segment, keyCache, requestHeaders)
        }.getOrNull()
        if (prefix != null && prefix.isNotEmpty()) {
            val detected = ContainerDetector.detect(prefix)
            if (detected != ContainerFormat.UNKNOWN) return detected
        }
        return when {
            manifest.initSegment != null -> ContainerFormat.FMP4
            manifest.extension == "webm" -> ContainerFormat.WEBM
            manifest.mimeType.contains("mp2t") -> ContainerFormat.MPEG_TS
            manifest.mimeType.contains("aac") -> ContainerFormat.ADTS_AAC
            else -> ContainerFormat.UNKNOWN
        }
    }

    private suspend fun fetchPrefix(
        segment: StreamSegment,
        keyCache: MutableMap<String, ByteArray>,
        requestHeaders: Map<String, String>,
        size: Int = PREFIX_SIZE,
    ): ByteArray {
        val start = segment.rangeStart ?: 0L
        val request = Request.Builder()
            .url(segment.url)
            .header("Range", "bytes=$start-${start + size - 1}")
            .header("Accept-Encoding", "identity")
            .apply { requestHeaders.forEach { (name, value) -> header(name, value) } }
            .build()
        val call = client.newCall(request)
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                val body = response.body ?: throw IOException("Empty stream prefix")
                val raw = ByteArray(size)
                var read = 0
                body.byteStream().use { input ->
                    while (read < raw.size) {
                        val count = input.read(raw, read, raw.size - read)
                        if (count <= 0) break
                        read += count
                    }
                }
                val bytes = raw.copyOf(read)
                // A byte range in the middle of an encrypted part is not
                // block-aligned with the segment's IV, so don't guess.
                if (segment.key == null) return bytes
                if (start != 0L) return ByteArray(0)
                val key = fetchKey(segment.key, keyCache, requestHeaders)
                return decryptPrefix(bytes, key, segment.key.iv ?: ByteArray(16))
            }
        } finally {
            call.cancel()
        }
    }

    private fun decryptPrefix(bytes: ByteArray, key: ByteArray, iv: ByteArray): ByteArray {
        val usable = bytes.size - bytes.size % 16
        if (usable <= 0) return ByteArray(0)
        val cipher = Cipher.getInstance("AES/CBC/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return cipher.update(bytes, 0, usable) ?: ByteArray(0)
    }

    private fun decryptStream(input: InputStream, key: ByteArray, iv: ByteArray): InputStream {
        // PKCS7 is PKCS5 with a 16-byte block; fall back when the platform
        // provider only knows the PKCS5 alias.
        val cipher = runCatching { Cipher.getInstance("AES/CBC/PKCS7Padding") }
            .getOrElse { Cipher.getInstance("AES/CBC/PKCS5Padding") }
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return CipherInputStream(input, cipher)
    }

    private fun fetchKey(
        key: StreamKey,
        keyCache: MutableMap<String, ByteArray>,
        requestHeaders: Map<String, String>,
    ): ByteArray = keyCache.getOrPut(key.uri) {
        val bytes = if (key.uri.startsWith("data:", ignoreCase = true)) {
            decodeDataUri(key.uri)
        } else {
            val request = Request.Builder()
                .url(key.uri)
                .header("Accept-Encoding", "identity")
                .apply { requestHeaders.forEach { (name, value) -> header(name, value) } }
                .build()
            val call = client.newCall(request)
            try {
                call.execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException(
                            "AES key unavailable (${key.uri}): HTTP ${response.code}",
                        )
                    }
                    response.body?.bytes() ?: throw IOException("Empty AES key from ${key.uri}")
                }
            } finally {
                call.cancel()
            }
        }
        if (bytes.size < 16) throw IOException("Invalid AES key from ${key.uri}")
        bytes.copyOfRange(0, 16)
    }

    private fun decodeDataUri(uri: String): ByteArray {
        val payload = uri.substringAfter(',', "")
        return if (uri.contains(";base64", ignoreCase = true)) {
            android.util.Base64.decode(payload, android.util.Base64.DEFAULT)
        } else {
            java.net.URLDecoder.decode(payload, "UTF-8").toByteArray()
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
        requestHeaders: Map<String, String> = emptyMap(),
    ): StreamResult = withContext(Dispatchers.IO) {
        validateEncryption(manifest)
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
                val base = state.videoCommitted + state.audioCommitted
                written = base + state.copiedBytes
                total = base + (muxedFile.takeIf { it.exists() }?.length() ?: 0L)
                    .coerceAtLeast(state.copiedBytes)
            } else {
                written = state.videoCommitted + state.audioCommitted
                total = (estimateTotal(
                    committed = written,
                    completed = state.videoDone + state.audioDone,
                    totalSegments = videoItems.size + audioItems.size,
                ) * 2).coerceAtLeast(written)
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
                        requestHeaders = requestHeaders,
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
                        requestHeaders = requestHeaders,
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
                val hasVideo = videoFile.length() > 0L
                val hasAudio = audioFile.length() > 0L
                if (!hasVideo && !hasAudio) {
                    // Reset so the next retry downloads the parts again.
                    state = initialState()
                    throw IOException("All stream parts failed")
                }
                if (hasVideo && hasAudio) {
                    try {
                        muxTracks(videoFile, audioFile, muxedFile)
                    } catch (_: Exception) {
                        // A codec the device cannot mux: keep the video track
                        // rather than losing the whole download.
                        videoFile.copyTo(muxedFile, overwrite = true)
                    }
                } else if (hasVideo) {
                    videoFile.copyTo(muxedFile, overwrite = true)
                } else {
                    audioFile.copyTo(muxedFile, overwrite = true)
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
            // Trust the bytes, not the mux attempt: a failed mux leaves the
            // raw track in place under the .mp4 name.
            val outputFormat = ContainerDetector.detect(muxedFile)
            val extension = when {
                outputFormat != ContainerFormat.FMP4 -> outputFormat.extension
                videoItems.isEmpty() || videoFile.length() == 0L -> "m4a"
                else -> "mp4"
            }
            val mime = when (extension) {
                "m4a" -> "audio/mp4"
                "mp4" -> "video/mp4"
                else -> outputFormat.mimeType
            }
            directory.deleteRecursively()
            StreamResult(length, extension, mime, converted = outputFormat == ContainerFormat.FMP4)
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
        requestHeaders: Map<String, String>,
        onProgress: suspend (completed: Int, committed: Long) -> Unit,
    ) {
        if (items.isEmpty()) return
        val keyCache = mutableMapOf<String, ByteArray>()
        val target = FileTarget(file)
        try {
            target.truncate(startBytes)
            var completed = startIndex
            var committed = startBytes
            for (index in startIndex until items.size) {
                var segmentBytes = 0L
                try {
                    retryPart {
                        target.truncate(committed)
                        segmentBytes = 0L
                        fetchSegment(items[index], keyCache, requestHeaders) { buffer, read ->
                            target.writeAt(committed + segmentBytes, buffer, read)
                            segmentBytes += read
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Pruned: the other parts (or track) may still be usable.
                    runCatching { target.truncate(committed) }
                    segmentBytes = 0L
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
        private const val PREFIX_SIZE = 512
        private const val MAX_PART_ATTEMPTS = 3
        private const val PART_RETRY_DELAY_MS = 500L
    }
}

private const val PHASE_TRACKS = 0
private const val PHASE_MUX = 1
private const val PHASE_COPY = 2

private const val RMX_PARTS = 0
private const val RMX_REMUX = 1
private const val RMX_COPY = 2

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

/** Resume state for [StreamAssembler.assembleRemuxed]. */
private data class RemuxState(
    val phase: Int = RMX_PARTS,
    val done: Int = 0,
    val committed: Long = 0L,
    val totalSegments: Int = 0,
    val sourceBytes: Long = 0L,
    val outputBytes: Long = 0L,
    val copiedBytes: Long = 0L,
    val raw: Boolean = false,
    val progressBase: Long = 0L,
) {
    fun serialize(): String =
        "RMX|$phase|$done|$committed|$totalSegments|$sourceBytes|" +
            "$outputBytes|$copiedBytes|${if (raw) 1 else 0}|$progressBase"

    companion object {
        fun parse(raw: String): RemuxState? {
            if (!raw.startsWith("RMX|")) return null
            val parts = raw.split('|')
            if (parts.size < 10) return null
            return RemuxState(
                phase = parts[1].toIntOrNull() ?: return null,
                done = parts[2].toIntOrNull() ?: return null,
                committed = parts[3].toLongOrNull() ?: return null,
                totalSegments = parts[4].toIntOrNull() ?: return null,
                sourceBytes = parts[5].toLongOrNull() ?: return null,
                outputBytes = parts[6].toLongOrNull() ?: return null,
                copiedBytes = parts[7].toLongOrNull() ?: return null,
                raw = parts[8] == "1",
                progressBase = parts[9].toLongOrNull() ?: return null,
            )
        }
    }
}
