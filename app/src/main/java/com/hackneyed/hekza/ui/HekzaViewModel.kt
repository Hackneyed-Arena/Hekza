package com.hackneyed.hekza.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hackneyed.hekza.browser.SniffedLink
import com.hackneyed.hekza.data.AppSettings
import com.hackneyed.hekza.data.DownloadEntity
import com.hackneyed.hekza.data.DownloadStatus
import com.hackneyed.hekza.data.FolderRef
import com.hackneyed.hekza.di.ServiceLocator
import com.hackneyed.hekza.downloader.DownloadFiles
import com.hackneyed.hekza.downloader.ProbeResult
import kotlinx.coroutines.Job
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

    fun enqueue(link: SniffedLink, fileName: String, folder: FolderRef) {
        viewModelScope.launch {
            val sanitized = DownloadFiles.sanitizeFileName(fileName)
            val id = repository.insert(
                DownloadEntity(
                    url = link.url,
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

    fun setSegments(segments: Int) = settingsStore.setSegments(segments)

    fun setWifiOnly(enabled: Boolean) = settingsStore.setWifiOnly(enabled)

    fun setDefaultFolder(folder: FolderRef) = settingsStore.setDefaultFolder(folder)
}
