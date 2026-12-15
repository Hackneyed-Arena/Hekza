package com.hackneyed.hekza.downloader.stream

import android.os.SystemClock
import com.hackneyed.hekza.data.DownloadEntity
import com.hackneyed.hekza.data.DownloadRepository
import com.hackneyed.hekza.downloader.RandomAccessTarget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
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

    private fun estimateTotal(committed: Long, completed: Int, totalSegments: Int): Long {
        if (completed <= 0 || committed <= 0L) return 0L
        return (committed / completed * totalSegments).coerceAtLeast(committed)
    }

    companion object {
        private const val BUFFER_SIZE = 64 * 1024
        private const val PERSIST_INTERVAL_MS = 700L
    }
}
