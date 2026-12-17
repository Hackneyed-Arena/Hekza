package com.hackneyed.hekza.ui

import android.app.Application
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hackneyed.hekza.browser.SniffedLink
import com.hackneyed.hekza.data.AppSettings
import com.hackneyed.hekza.data.DownloadEntity
import com.hackneyed.hekza.data.DownloadStatus
import com.hackneyed.hekza.data.FolderRef
import com.hackneyed.hekza.di.ServiceLocator
import com.hackneyed.hekza.downloader.DownloadFiles
import com.hackneyed.hekza.downloader.DownloadOpener
import com.hackneyed.hekza.downloader.ProbeResult
import kotlinx.coroutines.Job
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class HekzaViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = ServiceLocator.repository
    private val engine = ServiceLocator.engine
    private val settingsStore = ServiceLocator.settings

    val downloads: StateFlow<List<DownloadEntity>> = repository.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val aggregateSpeed: StateFlow<Long> = engine.aggregateSpeed

    val settings: StateFlow<AppSettings> = settingsStore.settings

    private val _probe = MutableStateFlow<ProbeResult?>(null)
    val probe: StateFlow<ProbeResult?> = _probe.asStateFlow()
    private var probeJob: Job? = null

    fun probeLink(url: String) {
        probeJob?.cancel()
        _probe.value = null
        probeJob = viewModelScope.launch {
            _probe.value = engine.probe(url)
        }
    }

    fun clearProbe() {
        probeJob?.cancel()
        _probe.value = null
    }

    fun enqueue(link: SniffedLink, fileName: String, folder: FolderRef, variantIndex: Int = -1) {
        viewModelScope.launch {
            val sanitized = uniqueFileName(
                base = DownloadFiles.sanitizeFileName(fileName),
                folderPath = folder.path,
            )
            // The chosen stream quality rides along in the URL fragment:
            // OkHttp strips it from requests, and it survives pause/resume.
            val url = if (variantIndex >= 0) {
                "${link.url.substringBefore('#')}#hekza-q=$variantIndex"
            } else {
                link.url
            }
            val id = repository.insert(
                DownloadEntity(
                    url = url,
                    fileName = sanitized,
                    mimeType = link.mimeType.ifBlank { DownloadFiles.guessMimeType(sanitized) },
                    folderUri = folder.uri,
                    folderPath = folder.path,
                    totalBytes = link.sizeBytes.coerceAtLeast(0L),
                    status = DownloadStatus.QUEUED.name,
                    segmentCount = settings.value.segments,
                ),
            )
            engine.start(id)
        }
    }

    /** Avoids two queue entries (and their files) sharing one name. */
    private suspend fun uniqueFileName(base: String, folderPath: String): String {
        if (repository.countByNameAndFolder(base, folderPath) == 0) return base
        val stem = base.substringBeforeLast('.').ifBlank { base }
        val extension = base.substringAfterLast('.', "")
        var index = 1
        while (true) {
            val candidate = if (extension.isBlank()) {
                "$stem ($index)"
            } else {
                "$stem ($index).$extension"
            }
            if (repository.countByNameAndFolder(candidate, folderPath) == 0) return candidate
            index++
        }
    }

    fun toggle(download: DownloadEntity) {
        when (download.statusEnum) {
            DownloadStatus.ACTIVE -> engine.pause(download.id)
            DownloadStatus.QUEUED -> engine.pause(download.id)
            DownloadStatus.PAUSED -> engine.start(download.id)
            DownloadStatus.FAILED -> engine.start(download.id)
            DownloadStatus.COMPLETED -> Unit
        }
    }

    fun pauseAll() = engine.pauseAll()

    fun resumeAll() = engine.resumeAll()

    fun open(download: DownloadEntity) {
        val context = getApplication<Application>()
        val intent = DownloadOpener.intentFor(context, download)
        if (intent == null) {
            Toast.makeText(context, "File is not available", Toast.LENGTH_SHORT).show()
            return
        }
        runCatching { context.startActivity(intent) }
            .onFailure {
                Toast.makeText(context, "No app can open this file", Toast.LENGTH_SHORT).show()
            }
    }

    fun delete(download: DownloadEntity, deleteFile: Boolean) {
        if (download.statusEnum == DownloadStatus.ACTIVE ||
            download.statusEnum == DownloadStatus.QUEUED
        ) {
            engine.pause(download.id)
        }
        val context = getApplication<Application>()
        if (deleteFile) {
            DownloadFiles.deleteTarget(context, download.targetUri)
        } else if (download.statusEnum != DownloadStatus.COMPLETED) {
            DownloadFiles.discard(context, download.targetUri)
        }
        if (download.url.startsWith(DownloadFiles.BLOB_CACHE_PREFIX)) {
            runCatching {
                File(download.url.removePrefix(DownloadFiles.BLOB_CACHE_PREFIX)).delete()
            }
        }
        File(context.cacheDir, "stream_${download.id}").deleteRecursively()
        viewModelScope.launch { repository.delete(download.id) }
    }

    fun setSegments(segments: Int) = settingsStore.setSegments(segments)

    fun setWifiOnly(enabled: Boolean) {
        settingsStore.setWifiOnly(enabled)
        if (!enabled) engine.retryWaitingForWifi()
    }

    fun setSpeedLimit(bytesPerSecond: Long) = settingsStore.setSpeedLimit(bytesPerSecond)

    fun setSearchEngine(engineId: String) = settingsStore.setSearchEngine(engineId)

    fun setAdBlock(enabled: Boolean) = settingsStore.setAdBlock(enabled)

    fun setMaxConcurrent(count: Int) = settingsStore.setMaxConcurrent(count)

    fun setPauseOnLowBattery(enabled: Boolean) {
        settingsStore.setPauseOnLowBattery(enabled)
        if (!enabled) engine.retryAfterPowerSetting()
    }

    fun setDefaultFolder(folder: FolderRef) = settingsStore.setDefaultFolder(folder)
}
