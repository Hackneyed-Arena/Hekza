package com.hackneyed.hekza.downloader

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.SystemClock
import com.hackneyed.hekza.data.DownloadEntity
import com.hackneyed.hekza.data.DownloadRepository
import com.hackneyed.hekza.data.DownloadStatus
import com.hackneyed.hekza.data.SettingsStore
import com.hackneyed.hekza.downloader.stream.DashParser
import com.hackneyed.hekza.downloader.stream.HlsPlaylist
import com.hackneyed.hekza.downloader.stream.HlsPlaylistParser
import com.hackneyed.hekza.downloader.stream.StreamAssembler
import com.hackneyed.hekza.downloader.stream.StreamManifest
import com.hackneyed.hekza.downloader.stream.StreamSegment
import com.hackneyed.hekza.downloader.stream.StreamVariant
import com.hackneyed.hekza.downloader.stream.UnsupportedStreamException
import com.hackneyed.hekza.util.MediaUrls
import com.hackneyed.hekza.util.PlaylistTokens
import org.json.JSONObject
import com.hackneyed.hekza.util.Format
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

data class ProbeResult(
    val fileName: String? = null,
    val mimeType: String? = null,
    val contentLength: Long = -1L,
    val supportsRanges: Boolean = false,
    val validator: String? = null,
    val streamVariants: List<StreamVariant> = emptyList(),
    val encrypted: Boolean = false,
    val multiKey: Boolean = false,
    /** Set when the stream is known to be unplayable (DRM, live, ...). */
    val error: String? = null,
)

/**
 * Segmented HTTP download engine.
 *
 * Each download is split into N byte ranges (8 by default) that run as
 * parallel OkHttp calls. Every connection writes positionally into the target
 * file, so pause/resume simply persists the per-segment offsets and later
 * continues with `Range: bytes=<position>-<end>`.
 */
class DownloadManagerEngine(
    private val context: Context,
    private val repository: DownloadRepository,
    private val settings: SettingsStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Reads the proxy setting per request, so changing it in Settings applies
     * to running and future downloads without rebuilding the client. "system"
     * keeps whatever the OS proxy or VPN provides.
     */
    private val proxySelector = object : ProxySelector() {
        override fun select(uri: URI): List<Proxy> {
            val current = settings.settings.value
            val address = if (current.proxyHost.isNotBlank()) {
                InetSocketAddress(current.proxyHost, current.proxyPort)
            } else {
                null
            }
            return when {
                current.proxyType == "http" && address != null ->
                    listOf(Proxy(Proxy.Type.HTTP, address))

                current.proxyType == "socks" && address != null ->
                    listOf(Proxy(Proxy.Type.SOCKS, address))

                else -> ProxySelector.getDefault()?.select(uri) ?: listOf(Proxy.NO_PROXY)
            }
        }

        override fun connectFailed(uri: URI, sa: SocketAddress, ioe: IOException) = Unit
    }

    /** Session headers by host while their download runs. */
    private val sessionHeadersByHost = ConcurrentHashMap<String, Map<String, String>>()

    private val sessionHeaderInterceptor = Interceptor { chain ->
        val request = chain.request()
        val headers = sessionHeadersByHost[request.url.host]
        if (headers.isNullOrEmpty()) {
            chain.proceed(request)
        } else {
            val builder = request.newBuilder()
            headers.forEach { (name, value) ->
                if (request.header(name) == null) builder.header(name, value)
            }
            chain.proceed(builder.build())
        }
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .proxySelector(proxySelector)
        .build()

    private val jobs = ConcurrentHashMap<Long, Job>()

    /** Downloads waiting for a free slot, oldest first. Guarded by [queueLock]. */
    private val pending = ArrayDeque<Long>()
    private val queueLock = Any()

    /** Downloads paused because of a low battery, waiting for a charger. */
    private val powerPaused = ConcurrentHashMap.newKeySet<Long>()

    /** Downloads paused because they fell outside the scheduled hours. */
    private val windowPaused = ConcurrentHashMap.newKeySet<Long>()

    private val speeds = MutableStateFlow<Map<Long, Long>>(emptyMap())

    private val speedLimiter = SpeedLimiter { settings.settings.value.speedLimitBytesPerSec }

    private val assembler = StreamAssembler(client, repository, speeds, context.cacheDir, speedLimiter)

    private val torrents = TorrentDownloader(context)

    init {
        runCatching {
            context.getSystemService(ConnectivityManager::class.java)
                ?.registerDefaultNetworkCallback(
                    object : ConnectivityManager.NetworkCallback() {
                        override fun onAvailable(network: Network) {
                            if (!settings.settings.value.wifiOnly || isUnmetered()) {
                                scope.launch { retryWaitingForWifiInternal() }
                            }
                        }
                    },
                )
        }
        runCatching {
            ContextCompat.registerReceiver(
                context,
                object : BroadcastReceiver() {
                    override fun onReceive(receiverContext: Context?, intent: Intent?) {
                        when (intent?.action) {
                            Intent.ACTION_BATTERY_LOW ->
                                if (settings.settings.value.pauseOnLowBattery) pauseForPower()

                            Intent.ACTION_POWER_CONNECTED -> resumeAfterPower()
                            Intent.ACTION_BATTERY_OKAY -> resumeAfterPower()
                        }
                    }
                },
                IntentFilter().apply {
                    addAction(Intent.ACTION_BATTERY_LOW)
                    addAction(Intent.ACTION_BATTERY_OKAY)
                    addAction(Intent.ACTION_POWER_CONNECTED)
                },
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }

        // Re-evaluate the download window every minute while the process lives.
        scope.launch {
            while (true) {
                delay(60_000)
                if (isWithinDownloadWindow()) {
                    resumeAfterWindow()
                } else {
                    pauseForWindow()
                }
            }
        }

        // Raising the limit in Settings should start waiting downloads.
        scope.launch {
            settings.settings
                .map { it.maxConcurrent }
                .distinctUntilChanged()
                .collect { startNextPending() }
        }
    }

    /** Resume downloads that were parked because Wi-Fi only was enabled. */
    fun retryWaitingForWifi() {
        scope.launch { retryWaitingForWifiInternal() }
    }

    /** Resume charger-paused downloads when the battery rule is turned off. */
    fun retryAfterPowerSetting() {
        if (!settings.settings.value.pauseOnLowBattery) resumeAfterPower()
    }

    private suspend fun retryWaitingForWifiInternal() {
        repository.getUnfinished()
            .filter {
                it.statusEnum == DownloadStatus.PAUSED &&
                    it.errorMessage == WAITING_FOR_WIFI
            }
            .forEach { start(it.id) }
    }

    /**
     * Resume downloads that the database still marks as running (sticky
     * service restart or app relaunch after the process was killed).
     */
    fun resumeInterrupted() {
        scope.launch {
            repository.getUnfinished()
                .filter {
                    it.statusEnum == DownloadStatus.ACTIVE ||
                        it.statusEnum == DownloadStatus.QUEUED
                }
                .forEach { start(it.id) }
        }
    }

    val aggregateSpeed: StateFlow<Long> = speeds
        .map { entries -> entries.values.sum() }
        .stateIn(scope, SharingStarted.Eagerly, 0L)

    fun start(id: Long) {
        val max = settings.settings.value.maxConcurrent.coerceAtLeast(1)
        synchronized(queueLock) {
            if (jobs[id]?.isActive == true || id in pending) return
            if (jobs.size >= max) {
                // No slot: park it until a running download finishes.
                pending.addLast(id)
                scope.launch {
                    repository.setStatusIfRunning(id, DownloadStatus.QUEUED)
                }
                return
            }
        }
        launchDownload(id)
    }

    private fun launchDownload(id: Long) {
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                runDownload(id)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The final status was already persisted by runDownload.
            } finally {
                speeds.update { it - id }
                val idle = synchronized(queueLock) {
                    jobs.remove(id)
                    jobs.isEmpty()
                }
                startNextPending()
                if (idle) stopServiceWhenIdle()
            }
        }

        synchronized(queueLock) {
            if (jobs.putIfAbsent(id, job) != null) {
                job.cancel()
                return
            }
        }
        // Start the service before the job so a job that finishes instantly
        // still stops it afterwards (start -> stop ordering is preserved).
        DownloadService.start(context)
        job.start()
    }

    /** Starts the oldest parked download if a slot is free. */
    private fun startNextPending() {
        val next = synchronized(queueLock) {
            val max = settings.settings.value.maxConcurrent.coerceAtLeast(1)
            if (jobs.size >= max) null else pending.removeFirstOrNull()
        }
        if (next != null) launchDownload(next)
    }

    /**
     * A very short download can finish before the foreground service has even
     * been created. Stopping it immediately would race the mandatory
     * startForeground() call (and crash with ForegroundServiceDidNotStartInTime),
     * so give the service a moment to come up first.
     */
    private fun stopServiceWhenIdle() {
        scope.launch {
            delay(SERVICE_STOP_GRACE_MS)
            if (jobs.isEmpty()) DownloadService.stop(context)
        }
    }

    fun pause(id: Long) {
        synchronized(queueLock) { pending.remove(id) }
        val job = jobs[id]
        if (job != null) {
            job.cancel()
        } else {
            scope.launch { repository.setStatusIfRunning(id, DownloadStatus.PAUSED) }
        }
        speeds.update { it - id }
    }

    fun pauseAll() {
        synchronized(queueLock) { pending.clear() }
        jobs.keys.toList().forEach(::pause)
        scope.launch {
            repository.getRunning().forEach {
                repository.setStatusIfRunning(it.id, DownloadStatus.PAUSED)
            }
        }
    }

    fun resumeAll() {
        scope.launch {
            repository.getUnfinished()
                .filter { it.statusEnum == DownloadStatus.PAUSED || it.statusEnum == DownloadStatus.QUEUED }
                .forEach { start(it.id) }
        }
    }

    /** Probe used by the confirmation sheet to show size/MIME/qualities. */
    suspend fun probe(
        url: String,
        requestHeaders: Map<String, String> = emptyMap(),
    ): ProbeResult = withContext(Dispatchers.IO) {
        // A malformed URL must never crash the caller (the link sheet).
        runCatching {
            val blob = blobCacheFile(url)
            when {
                blob != null -> ProbeResult(
                    contentLength = blob.length(),
                    supportsRanges = true,
                )

                url.startsWith(DownloadFiles.BLOB_CACHE_PREFIX) -> ProbeResult()
                HlsPlaylistParser.isHls(url) -> probeHls(url, requestHeaders)
                DashParser.isDash(url) -> probeDash(url, requestHeaders)
                else -> probeFile(url, requestHeaders)
            }
        }.getOrDefault(ProbeResult())
    }

    private fun probeHls(
        url: String,
        headers: Map<String, String> = emptyMap(),
    ): ProbeResult = try {
        when (val playlist = HlsPlaylistParser.parse(url, fetchPlaylistText(url, headers))) {
            is HlsPlaylist.Master -> ProbeResult(
                mimeType = "application/vnd.apple.mpegurl",
                contentLength = -1L,
                supportsRanges = false,
                streamVariants = playlist.variants,
            )

            is HlsPlaylist.Media -> ProbeResult(
                mimeType = if (playlist.isFmp4) "video/mp4" else "video/mp2t",
                contentLength = -1L,
                supportsRanges = false,
                encrypted = playlist.keyUrls.isNotEmpty(),
                multiKey = playlist.isMultiKey,
            )
        }
    } catch (e: UnsupportedStreamException) {
        ProbeResult(error = e.message)
    } catch (_: Exception) {
        ProbeResult()
    }

    private fun probeDash(
        url: String,
        headers: Map<String, String> = emptyMap(),
    ): ProbeResult = runCatching {
        val result = DashParser.parse(url, fetchPlaylistText(url, headers))
        ProbeResult(
            mimeType = "application/dash+xml",
            contentLength = -1L,
            supportsRanges = false,
            streamVariants = result.variants,
        )
    }.getOrDefault(ProbeResult())

    /**
     * Background-style probe: `Range: bytes=0-` first so a compliant server
     * reveals the real size and the body prefix can be sniffed, HEAD only as
     * a fallback.
     */
    private fun probeFile(url: String, headers: Map<String, String>): ProbeResult {
        val ranged = Request.Builder()
            .url(url)
            .header("Range", "bytes=0-")
            .header("Accept-Encoding", "identity")
            .apply { headers.forEach { (name, value) -> header(name, value) } }
            .get()
            .build()
        val rangedResult = executeProbe(ranged)
        if (rangedResult != null) return rangedResult
        val head = Request.Builder()
            .url(url)
            .apply { headers.forEach { (name, value) -> header(name, value) } }
            .head()
            .build()
        return executeProbe(head) ?: ProbeResult()
    }

    private fun executeProbe(request: Request): ProbeResult? {
        val call = client.newCall(request)
        return try {
            call.execute().use { response ->
                if (!response.isSuccessful) return null
                var mime = MediaUrls.normalizeMime(response.header("Content-Type"))
                if (request.method == "GET") {
                    // Read a bounded prefix so manifests served as text/plain
                    // or octet-stream are still recognised.
                    val prefix = ByteArray(PROBE_PREFIX_SIZE)
                    var read = 0
                    response.body?.byteStream()?.use { input ->
                        while (read < prefix.size) {
                            val count = input.read(prefix, read, prefix.size - read)
                            if (count <= 0) break
                            read += count
                        }
                    }
                    when (MediaUrls.manifestKind(String(prefix, 0, read, Charsets.UTF_8))) {
                        MediaUrls.ManifestKind.HLS -> mime = "application/vnd.apple.mpegurl"
                        MediaUrls.ManifestKind.DASH -> mime = "application/dash+xml"
                        null -> Unit
                    }
                }
                ProbeResult(
                    fileName = DownloadFiles.parseContentDisposition(
                        response.header("Content-Disposition"),
                    ),
                    mimeType = mime,
                    contentLength = parseTotalLength(response),
                    supportsRanges = response.code == 206 ||
                        response.header("Accept-Ranges")?.contains("bytes", ignoreCase = true) == true,
                    validator = response.header("ETag") ?: response.header("Last-Modified"),
                )
            }
        } catch (_: Exception) {
            null
        } finally {
            call.cancel()
        }
    }

    private fun parseTotalLength(response: Response): Long {
        response.header("Content-Range")
            ?.substringAfterLast('/')
            ?.toLongOrNull()
            ?.let { return it }
        response.header("Content-Length")?.toLongOrNull()?.let { return it }
        return response.body?.contentLength() ?: -1L
    }

    private suspend fun runDownload(id: Long) {
        val initial = repository.get(id) ?: return
        if (initial.statusEnum == DownloadStatus.COMPLETED) return

        // Replay the browser session headers on every request for this host
        // (engine, stream assembler and playlist fetches share the client).
        val sessionHeaders = headersOf(initial)
        val sessionHost = runCatching { java.net.URI(initial.url).host }.getOrNull()
        if (sessionHost != null && sessionHeaders.isNotEmpty()) {
            sessionHeadersByHost[sessionHost] = sessionHeaders
        }

        if (settings.settings.value.wifiOnly && !isUnmetered()) {
            repository.setStatusIfRunning(id, DownloadStatus.PAUSED, WAITING_FOR_WIFI)
            return
        }

        if (settings.settings.value.pauseOnLowBattery && !isCharging() && isBatteryLow()) {
            repository.setStatusIfRunning(id, DownloadStatus.PAUSED, WAITING_FOR_POWER)
            return
        }

        if (!isWithinDownloadWindow()) {
            repository.setStatusIfRunning(id, DownloadStatus.PAUSED, WAITING_FOR_WINDOW)
            return
        }

        repository.activate(id)

        // Keep the local copy in sync with the database: later full-entity
        // updates must not write the old status or error message back.
        var download = initial.copy(status = DownloadStatus.ACTIVE.name, errorMessage = null)
        var completed = false
        var failed: Exception? = null
        var finalTotal = download.totalBytes
        var targetUri: String? = download.targetUri

        try {
            if (torrents.isTorrentUrl(download.url)) {
                // Torrents need a real filesystem path. Use the chosen
                // folder directly when possible, otherwise stage in app
                // storage and copy the finished files over.
                val folder = settings.settings.value.defaultFolder
                val saveDir = torrents.directSaveDir(folder)
                    ?: throw IOException(
                        "Torrents can't save to ${folder.path}. " +
                            "Enable All files access in Settings.",
                    )
                if (download.folderPath != saveDir.absolutePath) {
                    download = download.copy(folderPath = saveDir.absolutePath)
                    repository.update(download)
                }
                // libtorrent keeps its resume state on disk.
                if (!download.supportsRanges) {
                    download = download.copy(supportsRanges = true)
                    repository.update(download)
                }
                val result = torrents.download(download.url, saveDir) { done, total, speed, name ->
                    speeds.update { it + (id to speed) }
                    repository.updateProgress(id, done, total, speed, "")
                    if (name != null && download.fileName != name) {
                        download = download.copy(
                            fileName = DownloadFiles.sanitizeFileName(name),
                        )
                        repository.update(download)
                    }
                }
                finalTotal = result.totalBytes
                targetUri = result.targetPath
                if (targetUri != null) {
                    download = download.copy(
                        targetUri = targetUri,
                        mimeType = DownloadFiles.guessMimeType(download.fileName),
                    )
                    repository.update(download)
                }
                completed = true
                return
            }

            // Blob content lives in the app cache, captured from the page.
            val blobFile = blobCacheFile(download.url)
            if (download.url.startsWith(DownloadFiles.BLOB_CACHE_PREFIX) && blobFile == null) {
                throw IOException("The generated file is no longer available")
            }

            // Stream manifests are resolved before the destination is created:
            // the container type decides the final file name and MIME type.
            val requestedVariant = variantIndexFromUrl(download.url)
            val stream = when {
                HlsPlaylistParser.isHls(download.url, download.mimeType) ->
                    resolveHls(download.url, requestedVariant, sessionHeaders)

                DashParser.isDash(download.url, download.mimeType) ->
                    resolveDash(download.url, requestedVariant, sessionHeaders)

                else -> null
            }

            var total = download.totalBytes
            var supportsRanges = true
            var remoteChanged = false
            if (stream != null) {
                // Part-based streams can always resume from committed parts.
                val baseName = download.fileName.substringBeforeLast('.', download.fileName)
                val resolvedName = "$baseName.${stream.extension}"
                if (resolvedName != download.fileName || stream.mimeType != download.mimeType) {
                    download = download.copy(fileName = resolvedName, mimeType = stream.mimeType)
                    repository.update(download)
                }
            } else if (blobFile != null) {
                total = blobFile.length()
                supportsRanges = false
            } else {
                // Always probe: it yields the validator that detects a changed
                // remote file before resuming into stale bytes.
                val probe = probe(download.url)
                val isResume = download.segmentState.isNotBlank()
                remoteChanged = isResume &&
                    !download.remoteValidator.isNullOrBlank() &&
                    !probe.validator.isNullOrBlank() &&
                    probe.validator != download.remoteValidator

                if (remoteChanged) {
                    download = download.copy(
                        totalBytes = probe.contentLength.takeIf { it > 0L } ?: download.totalBytes,
                        segmentState = "",
                        remoteValidator = probe.validator,
                        supportsRanges = probe.supportsRanges,
                    )
                    repository.update(download)
                } else {
                    if (download.totalBytes <= 0L) total = probe.contentLength
                    val mime = download.mimeType.ifBlank { probe.mimeType.orEmpty() }
                    supportsRanges = probe.supportsRanges
                    val validator = probe.validator ?: download.remoteValidator
                    if (total != download.totalBytes ||
                        mime != download.mimeType ||
                        validator != download.remoteValidator ||
                        supportsRanges != download.supportsRanges
                    ) {
                        download = download.copy(
                            totalBytes = total,
                            mimeType = mime,
                            remoteValidator = validator,
                            supportsRanges = supportsRanges,
                        )
                        repository.update(download)
                    }
                }
            }
            if (download.supportsRanges != supportsRanges) {
                download = download.copy(supportsRanges = supportsRanges)
                repository.update(download)
            }

            // Fail early (with a readable message) instead of crashing when
            // the disk fills up halfway through.
            val expected = total.takeIf { it > 0L } ?: download.totalBytes
            val needed = if (download.targetUri == null) {
                expected
            } else {
                (expected - download.downloadedBytes).coerceAtLeast(0L)
            }
            ensureFreeSpace(needed)

            val destination = DownloadFiles.open(context, download)
            targetUri = destination.targetUri
            if (download.targetUri != destination.targetUri ||
                download.fileName != destination.resolvedFileName
            ) {
                download = download.copy(
                    targetUri = destination.targetUri,
                    fileName = destination.resolvedFileName,
                )
                repository.setTarget(id, destination.targetUri, destination.resolvedFileName)
            }

            destination.target.use { target ->
                if (remoteChanged) target.truncate(0)

                // Reserve the whole file up front: avoids fragmentation and
                // makes a full disk fail now rather than mid-download.
                if (destination.fresh && !remoteChanged && stream == null &&
                    blobFile == null && supportsRanges && total > 0L
                ) {
                    runCatching { target.truncate(total) }
                }
                when {
                    blobFile != null -> {
                        finalTotal = copyLocalFile(id, blobFile, target)
                        blobFile.delete()
                    }

                    stream != null -> {
                        val result = if (stream.hasSeparateAudio) {
                            assembler.assembleMuxed(
                                download = download,
                                manifest = stream,
                                target = target,
                                fresh = destination.fresh,
                                requestHeaders = sessionHeaders,
                            )
                        } else {
                            assembler.assemble(
                                download = download,
                                manifest = stream,
                                target = target,
                                fresh = destination.fresh,
                                requestHeaders = sessionHeaders,
                                convertToMp4 = settings.settings.value.convertTsToMp4,
                            )
                        }
                        finalTotal = result.bytes
                        // The remux decides the real container, so the record
                        // follows it (and the on-disk name when possible).
                        val base = download.fileName.substringBeforeLast('.', download.fileName)
                        val wanted = "$base.${result.extension}"
                        if (!download.fileName.equals(wanted, ignoreCase = true) ||
                            !download.mimeType.equals(result.mimeType, ignoreCase = true)
                        ) {
                            val renamed = DownloadFiles.rename(
                                context,
                                targetUri,
                                wanted,
                                result.mimeType,
                            )
                            if (renamed != null) {
                                download = download.copy(
                                    fileName = wanted,
                                    mimeType = result.mimeType,
                                    targetUri = renamed,
                                    totalBytes = result.bytes,
                                )
                                targetUri = renamed
                                repository.update(download)
                            }
                        }
                    }

                    total > 0L && supportsRanges -> {
                        try {
                            val plan = SegmentPlan.restore(
                                serialized = download.segmentState,
                                totalBytes = total,
                                targetSize = target.size,
                                fresh = destination.fresh || remoteChanged,
                            ) ?: SegmentPlan.create(total, settings.settings.value.segments)

                            runSegments(
                                id = id,
                                url = download.url,
                                target = target,
                                plan = plan,
                                total = total,
                                allowFullResponse = plan.segments.size == 1 && plan.totalDone() == 0L,
                            )
                            finalTotal = total
                        } catch (_: RangeNotSupportedException) {
                            target.truncate(0)
                            val plan = SegmentPlan.create(total, 1)
                            runSegments(
                                id = id,
                                url = download.url,
                                target = target,
                                plan = plan,
                                total = total,
                                allowFullResponse = true,
                            )
                            finalTotal = total
                        }
                    }

                    else -> finalTotal = runSingleStream(id, download.url, target, total)
                }
                runCatching { target.flush() }
            }
            completed = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed = e
            throw e
        } finally {
            withContext(NonCancellable) {
                if (sessionHost != null) sessionHeadersByHost.remove(sessionHost)
                speeds.update { it - id }
                when {
                    completed -> {
                        DownloadFiles.publish(context, targetUri)
                        repository.markCompleted(id, finalTotal)
                    }

                    failed != null -> repository.setStatusIfRunning(
                        id,
                        DownloadStatus.FAILED,
                        failed.message ?: "Download failed",
                    )

                    else -> repository.setStatusIfRunning(
                        id,
                        DownloadStatus.PAUSED,
                        when {
                            powerPaused.remove(id) -> WAITING_FOR_POWER
                            windowPaused.remove(id) -> WAITING_FOR_WINDOW
                            else -> null
                        },
                    )
                }
            }
        }
    }

    /**
     * Resolves a master playlist down to a media playlist and picks the
     * highest-bandwidth variant.
     */
    private suspend fun resolveHls(
        url: String,
        variantIndex: Int = -1,
        requestHeaders: Map<String, String> = emptyMap(),
    ): StreamManifest = withContext(Dispatchers.IO) {
        // The browser may have observed a fresher token for this playlist.
        var playlistUrl = PlaylistTokens.apply(url)
        var content = fetchPlaylistText(playlistUrl, requestHeaders)
        var variants: List<StreamVariant> = emptyList()
        var selected: StreamVariant? = null

        var playlist = HlsPlaylistParser.parse(playlistUrl, content)
        if (playlist is HlsPlaylist.Master) {
            variants = playlist.variants.map { it.copy(url = PlaylistTokens.apply(it.url)) }
            val best = variants.getOrNull(variantIndex)
                ?: variants.maxByOrNull { it.bandwidth }
                ?: variants.first()
            selected = best
            playlistUrl = best.url
            content = fetchPlaylistText(playlistUrl, requestHeaders)
            playlist = HlsPlaylistParser.parse(playlistUrl, content)
        }

        val media = playlist as? HlsPlaylist.Media
            ?: throw UnsupportedStreamException("Unsupported HLS playlist")
        if (media.isLive) throw UnsupportedStreamException("Live streams are not supported yet")

        StreamManifest(
            variants = variants,
            selectedVariant = selected,
            segments = media.segments.map(::refreshSegment),
            initSegment = media.initSegment?.let(::refreshSegment),
            mimeType = if (media.isFmp4) "video/mp4" else "video/mp2t",
            extension = if (media.isFmp4) "mp4" else "ts",
            keyUrls = media.keyUrls,
            multiKey = media.isMultiKey,
        )
    }

    /** Substitutes a part URL the browser saw with a fresher query token. */
    private fun refreshSegment(segment: StreamSegment): StreamSegment {
        val url = PlaylistTokens.apply(segment.url)
        return if (url == segment.url) segment else segment.copy(url = url)
    }

    private fun fetchPlaylistText(
        url: String,
        headers: Map<String, String> = emptyMap(),
    ): String {
        val request = Request.Builder()
            .url(url)
            .apply { headers.forEach { (name, value) -> header(name, value) } }
            .build()
        val call = client.newCall(request)
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) throw IOException("HTTP ${response.code} for playlist")
                return response.body?.string() ?: throw IOException("Empty playlist")
            }
        } finally {
            call.cancel()
        }
    }

    private suspend fun resolveDash(
        url: String,
        variantIndex: Int = -1,
        requestHeaders: Map<String, String> = emptyMap(),
    ): StreamManifest = withContext(Dispatchers.IO) {
        val result = DashParser.parse(url, fetchPlaylistText(url, requestHeaders), variantIndex)
        StreamManifest(
            variants = result.variants,
            selectedVariant = result.selected,
            segments = result.segments,
            initSegment = result.initSegment,
            mimeType = result.mimeType,
            extension = result.extension,
            audioSegments = result.audioSegments,
            audioInitSegment = result.audioInitSegment,
            audioMimeType = result.audioMimeType,
        )
    }

    private suspend fun runSegments(
        id: Long,
        url: String,
        target: RandomAccessTarget,
        plan: SegmentPlan,
        total: Long,
        allowFullResponse: Boolean,
    ) = coroutineScope {
        val progress = AtomicLong(plan.totalDone())

        val monitor = launch {
            var lastBytes = progress.get()
            var lastTime = SystemClock.elapsedRealtime()
            try {
                while (isActive) {
                    delay(700)
                    val now = SystemClock.elapsedRealtime()
                    val bytes = progress.get()
                    val elapsed = (now - lastTime).coerceAtLeast(1L)
                    val speed = ((bytes - lastBytes) * 1000L / elapsed).coerceAtLeast(0L)
                    speeds.update { it + (id to speed) }
                    repository.updateProgress(id, bytes, total, speed, plan.serialize())
                    lastBytes = bytes
                    lastTime = now
                }
            } finally {
                withContext(NonCancellable) {
                    repository.updateProgress(id, progress.get(), total, 0, plan.serialize())
                }
                speeds.update { it - id }
            }
        }

        try {
            // Segments that already finished (for example after a crash right
            // before the COMPLETED write) must not issue an empty range again.
            val pending = plan.segments.filter { it.done.get() < it.length }
            val segmentJobs = pending.map { segment ->
                launch(Dispatchers.IO) {
                    downloadSegment(url, target, segment, progress, allowFullResponse)
                }
            }
            segmentJobs.joinAll()
            if (progress.get() < total) throw IOException("Download incomplete")
        } finally {
            monitor.cancel()
        }
    }

    private suspend fun downloadSegment(
        url: String,
        target: RandomAccessTarget,
        segment: Segment,
        progress: AtomicLong,
        allowFullResponse: Boolean,
    ) = withContext(Dispatchers.IO) {
        var attempt = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            try {
                downloadSegmentAttempt(url, target, segment, progress, allowFullResponse)
                return@withContext
            } catch (e: CancellationException) {
                throw e
            } catch (e: RangeNotSupportedException) {
                throw e
            } catch (e: FatalDownloadException) {
                throw e
            } catch (e: Exception) {
                attempt++
                if (attempt > MAX_SEGMENT_RETRIES) throw e
                // The segment offset has advanced with every written chunk, so
                // the next attempt simply asks for the remaining range.
                delay(RETRY_BASE_DELAY_MS shl (attempt - 1))
            }
        }
    }

    private suspend fun downloadSegmentAttempt(
        url: String,
        target: RandomAccessTarget,
        segment: Segment,
        progress: AtomicLong,
        allowFullResponse: Boolean,
    ) {
        val request = Request.Builder()
            .url(url)
            .header("Range", "bytes=${segment.writePosition}-${segment.end}")
            .header("Accept-Encoding", "identity")
            .build()
        val call = client.newCall(request)
        try {
            call.execute().use { response ->
                if (response.code == 200 && !allowFullResponse) throw RangeNotSupportedException()
                if (response.code == 200 && segment.done.get() > 0L) {
                    // The server ignored the Range on a retry: restart the
                    // single-segment fallback instead of writing at an offset.
                    val written = segment.done.getAndSet(0L)
                    progress.addAndGet(-written)
                    target.truncate(0)
                }
                if (!response.isSuccessful) {
                    if (response.code in 400..499 &&
                        response.code != 408 &&
                        response.code != 429
                    ) {
                        throw FatalDownloadException("HTTP ${response.code}")
                    }
                    throw IOException("HTTP ${response.code}")
                }
                val body = response.body ?: throw IOException("Empty response")
                val source = body.source()
                val buffer = ByteArray(BUFFER_SIZE)
                var position = segment.writePosition

                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = source.read(buffer)
                    if (read == -1) break
                    target.writeAt(position, buffer, read)
                    position += read
                    segment.done.addAndGet(read.toLong())
                    progress.addAndGet(read.toLong())
                    speedLimiter.acquire(read)
                }

                if (segment.done.get() < segment.length) {
                    throw IOException("Connection closed before the segment finished")
                }
            }
        } finally {
            call.cancel()
        }
    }

    private class FatalDownloadException(message: String) : IOException(message)

    /**
     * Fallback for servers without range support (or unknown content length):
     * a single sequential stream that restarts from zero.
     */
    private suspend fun runSingleStream(
        id: Long,
        url: String,
        target: RandomAccessTarget,
        declaredTotal: Long,
    ): Long = withContext(Dispatchers.IO) {
        target.truncate(0)
        val call = client.newCall(
            Request.Builder()
                .url(url)
                .header("Accept-Encoding", "identity")
                .build(),
        )
        var written = 0L
        var total = declaredTotal
        var lastPersist = 0L
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                val body = response.body ?: throw IOException("Empty response")
                if (body.contentLength() > 0) total = body.contentLength()
                val source = body.source()
                val buffer = ByteArray(BUFFER_SIZE)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = source.read(buffer)
                    if (read == -1) break
                    target.writeAt(written, buffer, read)
                    written += read
                    speedLimiter.acquire(read)
                    if (written - lastPersist > 1_000_000L) {
                        repository.updateProgress(
                            id = id,
                            downloadedBytes = written,
                            totalBytes = total.coerceAtLeast(written),
                            speedBytesPerSec = 0,
                            segmentState = "",
                        )
                        lastPersist = written
                    }
                }
            }
            if (written <= 0L) throw IOException("No data received")
            written
        } finally {
            call.cancel()
        }
    }

    /**
     * Copies a locally cached `blob:` payload into the real destination while
     * reporting progress like any other download.
     */
    private suspend fun copyLocalFile(
        id: Long,
        source: File,
        target: RandomAccessTarget,
    ): Long = withContext(Dispatchers.IO) {
        val total = source.length()
        var copied = 0L
        var lastPersist = SystemClock.elapsedRealtime()
        var lastBytes = 0L

        RandomAccessFile(source, "r").use { input ->
            val buffer = ByteArray(BUFFER_SIZE)
            while (true) {
                currentCoroutineContext().ensureActive()
                val read = input.read(buffer)
                if (read == -1) break
                target.writeAt(copied, buffer, read)
                copied += read
                val now = SystemClock.elapsedRealtime()
                if (now - lastPersist >= 700L) {
                    val speed = ((copied - lastBytes) * 1000L /
                        (now - lastPersist).coerceAtLeast(1L)).coerceAtLeast(0L)
                    speeds.update { it + (id to speed) }
                    repository.updateProgress(id, copied, total, speed, "")
                    lastPersist = now
                    lastBytes = copied
                }
            }
        }
        speeds.update { it - id }
        copied
    }

    /**
     * Resolves a `blob-cache://` URL to its file, only if it lives inside the
     * app's blob cache (so a pasted URL cannot read arbitrary app files).
     */
    private fun blobCacheFile(url: String): File? {
        if (!url.startsWith(DownloadFiles.BLOB_CACHE_PREFIX)) return null
        val path = url.removePrefix(DownloadFiles.BLOB_CACHE_PREFIX)
        val root = File(context.cacheDir, "blobs").canonicalFile
        val candidate = runCatching { File(path).canonicalFile }.getOrNull() ?: return null
        return candidate.takeIf {
            it.exists() && it.path.startsWith(root.path + File.separator)
        }
    }

    /** True when the current time is inside the configured download hours. */
    private fun isWithinDownloadWindow(): Boolean {
        val current = settings.settings.value
        if (!current.quietHours) return true
        val calendar = java.util.Calendar.getInstance()
        val minute = calendar.get(java.util.Calendar.HOUR_OF_DAY) * 60 +
            calendar.get(java.util.Calendar.MINUTE)
        val start = current.quietStart.coerceIn(0, 1439)
        val end = current.quietEnd.coerceIn(0, 1439)
        if (start == end) return true
        return if (start < end) minute in start until end else minute >= start || minute < end
    }

    private fun pauseForWindow() {
        scope.launch {
            val running = repository.getRunning()
            windowPaused.addAll(running.map { it.id })
            running.forEach { download ->
                synchronized(queueLock) { pending.remove(download.id) }
                val job = jobs[download.id]
                if (job != null) {
                    job.cancel()
                } else {
                    repository.setStatusIfRunning(
                        download.id,
                        DownloadStatus.PAUSED,
                        WAITING_FOR_WINDOW,
                    )
                }
            }
        }
    }

    private fun resumeAfterWindow() {
        scope.launch {
            repository.getUnfinished()
                .filter {
                    it.statusEnum == DownloadStatus.PAUSED &&
                        it.errorMessage == WAITING_FOR_WINDOW
                }
                .forEach { start(it.id) }
        }
    }

    /** Re-checks the window right after the schedule setting changes. */
    fun retryAfterWindowSetting() {
        if (isWithinDownloadWindow()) resumeAfterWindow() else pauseForWindow()
    }

    private fun ensureFreeSpace(needed: Long) {
        if (needed <= 0L) return
        val dir = context.getExternalFilesDir(null) ?: context.filesDir
        val available = dir.usableSpace
        if (available > 0L && available < needed) {
            throw IOException(
                "Not enough storage: ${Format.bytes(needed)} needed, " +
                    "${Format.bytes(available)} free",
            )
        }
    }

    private fun batteryState(): Intent? =
        context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))

    private fun isCharging(): Boolean =
        (batteryState()?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0

    private fun isBatteryLow(): Boolean {
        val intent = batteryState() ?: return false
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        if (level < 0 || scale <= 0) return false
        return level * 100 / scale <= 15
    }

    /** Pauses every running download, remembering why. */
    private fun pauseForPower() {
        scope.launch {
            val running = repository.getRunning()
            powerPaused.addAll(running.map { it.id })
            running.forEach { download ->
                synchronized(queueLock) { pending.remove(download.id) }
                val job = jobs[download.id]
                if (job != null) {
                    job.cancel()
                } else {
                    repository.setStatusIfRunning(
                        download.id,
                        DownloadStatus.PAUSED,
                        WAITING_FOR_POWER,
                    )
                }
            }
        }
    }

    private fun resumeAfterPower() {
        scope.launch {
            repository.getUnfinished()
                .filter {
                    it.statusEnum == DownloadStatus.PAUSED &&
                        it.errorMessage == WAITING_FOR_POWER
                }
                .forEach { start(it.id) }
        }
    }

    /** Session headers persisted with the download as a JSON map. */
    private fun headersOf(download: DownloadEntity): Map<String, String> = runCatching {
        val json = JSONObject(download.requestHeaders)
        json.keys().asSequence()
            .associateWith { key -> json.optString(key) }
            .filterValues { it.isNotBlank() }
    }.getOrDefault(emptyMap())

    private fun isUnmetered(): Boolean {
        val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val network = connectivity.activeNetwork ?: return false
        val capabilities = connectivity.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) ||
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    /**
     * Quality choice is encoded in the stored URL fragment as
     * "#hekza-q=<index>"; OkHttp strips the fragment from requests.
     */
    private fun variantIndexFromUrl(url: String): Int =
        Regex("#hekza-q=(\\d+)").find(url)?.groupValues?.get(1)?.toIntOrNull() ?: -1

    companion object {
        private const val BUFFER_SIZE = 64 * 1024
        private const val PROBE_PREFIX_SIZE = 10 * 1024
        private const val MAX_SEGMENT_RETRIES = 3
        private const val RETRY_BASE_DELAY_MS = 800L
        private const val SERVICE_STOP_GRACE_MS = 2_500L
        const val WAITING_FOR_WIFI = "Waiting for Wi-Fi"
        const val WAITING_FOR_POWER = "Waiting for charger"
        const val WAITING_FOR_WINDOW = "Outside download hours"
    }
}
