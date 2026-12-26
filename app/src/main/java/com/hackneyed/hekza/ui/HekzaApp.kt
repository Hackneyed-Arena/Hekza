package com.hackneyed.hekza.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hackneyed.hekza.BuildConfig
import com.hackneyed.hekza.browser.BrowserViewModel
import com.hackneyed.hekza.browser.FullscreenState
import com.hackneyed.hekza.browser.PopupWindowState
import com.hackneyed.hekza.browser.SearchEngine
import com.hackneyed.hekza.data.DownloadStatus
import com.hackneyed.hekza.browser.SniffSource
import com.hackneyed.hekza.browser.SniffedLink
import com.hackneyed.hekza.downloader.DownloadFiles
import com.hackneyed.hekza.downloader.TorrentSelection
import com.hackneyed.hekza.ui.components.AboutDialog
import com.hackneyed.hekza.ui.components.BrowserHistoryPill
import com.hackneyed.hekza.ui.components.FloatingNavWithFab
import com.hackneyed.hekza.ui.components.FullscreenWebContent
import com.hackneyed.hekza.ui.components.PopupWebContent
import com.hackneyed.hekza.ui.components.TorrentSelectionDialog
import com.hackneyed.hekza.ui.components.UpdateDialog
import com.hackneyed.hekza.ui.components.UpdateDialogState
import com.hackneyed.hekza.update.AppUpdate
import com.hackneyed.hekza.update.UpdateChecker
import com.hackneyed.hekza.update.UpdateInstaller
import com.hackneyed.hekza.ui.screens.BrowserScreen
import com.hackneyed.hekza.ui.screens.FilesScreen
import com.hackneyed.hekza.ui.screens.SettingsScreen
import com.hackneyed.hekza.ui.sheets.AddLinkSheet
import com.hackneyed.hekza.ui.sheets.DownloadConfirmSheet
import kotlinx.coroutines.launch
import java.io.File
import android.widget.Toast

@Composable
fun HekzaApp(
    viewModel: HekzaViewModel = viewModel(),
    incomingTorrent: android.net.Uri? = null,
    onIncomingTorrentHandled: () -> Unit = {},
) {
    var tab by rememberSaveable { mutableStateOf(HekzaTab.FILES) }
    var navExpanded by rememberSaveable { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var showAddLink by remember { mutableStateOf(false) }
    var confirmLink by remember { mutableStateOf<SniffedLink?>(null) }
    var refreshRequest by remember { mutableStateOf<com.hackneyed.hekza.data.DownloadEntity?>(null) }

    // A .torrent opened from another app lands in the Files list.
    LaunchedEffect(incomingTorrent) {
        val uri = incomingTorrent ?: return@LaunchedEffect
        tab = HekzaTab.FILES
        viewModel.enqueueTorrentFile(uri)
        onIncomingTorrentHandled()
    }
    val fullscreen = remember { FullscreenState() }
    val popupState = remember { PopupWindowState() }
    val browserSession: BrowserViewModel = viewModel()

    // In-app updater (from the GitHub releases of the Hekza repo).
    val updateScope = rememberCoroutineScope()
    var availableUpdate by remember { mutableStateOf<AppUpdate?>(null) }
    var updateState by remember { mutableStateOf<UpdateDialogState>(UpdateDialogState.Idle) }
    var updateApk by remember { mutableStateOf<File?>(null) }
    LaunchedEffect(Unit) {
        availableUpdate = UpdateChecker.checkForUpdate(BuildConfig.VERSION_NAME)
    }

    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val aggregateSpeed by viewModel.aggregateSpeed.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val probe by viewModel.probe.collectAsStateWithLifecycle()

    // Ask once for "All files access" so torrents can save straight to the
    // user's folder; Android only grants it from a system settings page.
    val appContext = LocalContext.current
    var showAllFilesPrompt by remember { mutableStateOf(false) }
    LaunchedEffect(settings.allFilesPromptShown) {
        if (!settings.allFilesPromptShown &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            !Environment.isExternalStorageManager()
        ) {
            showAllFilesPrompt = true
        }
    }
    if (showAllFilesPrompt) {
        AlertDialog(
            onDismissRequest = {
                showAllFilesPrompt = false
                viewModel.dismissAllFilesPrompt()
            },
            title = { Text("All files access") },
            text = {
                Text(
                    "Hekza can save torrents directly into Downloads (or any folder " +
                        "you pick) if you allow access to manage all files. Without it, " +
                        "torrents can only save inside app storage.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showAllFilesPrompt = false
                        viewModel.dismissAllFilesPrompt()
                        val intent = Intent(
                            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            Uri.parse("package:${appContext.packageName}"),
                        )
                        runCatching { appContext.startActivity(intent) }
                            .onFailure {
                                runCatching {
                                    appContext.startActivity(
                                        Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION),
                                    )
                                }
                            }
                    },
                ) {
                    Text("Open settings")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showAllFilesPrompt = false
                        viewModel.dismissAllFilesPrompt()
                    },
                ) {
                    Text("Not now")
                }
            },
        )
    }


    val activity = LocalActivity.current
    val queueBusy = downloads.any {
        it.statusEnum == DownloadStatus.ACTIVE ||
            it.statusEnum == DownloadStatus.QUEUED ||
            it.statusEnum == DownloadStatus.PAUSED
    }
    val completedCount = downloads.count { it.statusEnum == DownloadStatus.COMPLETED }
    var queueWasBusy by remember { mutableStateOf(false) }
    var completedAtBusyStart by remember { mutableIntStateOf(completedCount) }
    // "Close when finished": once the queue drains after real work completes.
    // Ignore drains caused only by failures/cancellations (e.g. a bad URL).
    LaunchedEffect(queueBusy, settings.closeOnComplete, completedCount) {
        if (queueBusy) {
            if (!queueWasBusy) completedAtBusyStart = completedCount
            queueWasBusy = true
        } else if (queueWasBusy && settings.closeOnComplete && completedCount > completedAtBusyStart) {
            queueWasBusy = false
            activity?.finishAndRemoveTask()
        } else if (!queueBusy) {
            queueWasBusy = false
        }
    }

    Scaffold(containerColor = MaterialTheme.colorScheme.surface) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            // Hierarchy: inner handlers (WebView history, sheets, popups) get
            // back first; otherwise leave Browser/Settings for the Files tab.
            BackHandler(enabled = tab != HekzaTab.FILES) { tab = HekzaTab.FILES }

            // The browser stays composed on every tab so its WebView is warm:
            // the first switch after launch no longer pays the WebView setup
            // cost. When another tab is showing it is parked off-screen.
            val browserVisible = tab == HekzaTab.BROWSER
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (browserVisible) {
                            Modifier
                        } else {
                            Modifier.offset(x = (-10000).dp)
                        },
                    ),
            ) {
                BrowserScreen(
                    onGet = { link ->
                        viewModel.clearProbe()
                        confirmLink = link
                    },
                    fullscreen = fullscreen,
                    popupState = popupState,
                    searchEngine = SearchEngine.fromId(settings.searchEngine),
                    adBlockEnabled = settings.adBlock,
                    onAdBlockChange = viewModel::setAdBlock,
                    navExpanded = navExpanded,
                    onSettings = { tab = HekzaTab.SETTINGS },
                    visible = browserVisible,
                    refreshRequest = refreshRequest,
                    onRefreshHandled = { refreshRequest = null },
                    onRefreshApply = viewModel::applyRefresh,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            when (tab) {
                HekzaTab.FILES -> FilesScreen(
                    downloads = downloads,
                    aggregateSpeed = aggregateSpeed,
                    onToggle = viewModel::toggle,
                    onOpen = viewModel::open,
                    onDelete = viewModel::delete,
                    onPauseAll = viewModel::pauseAll,
                    onResumeAll = viewModel::resumeAll,
                    onSettings = { tab = HekzaTab.SETTINGS },
                    onChecksum = viewModel::checksum,
                    onUpdateUrl = viewModel::updateUrl,
                    onImportLinks = viewModel::importLinks,
                    onImportTorrent = viewModel::enqueueTorrentFile,
                    onGenerateSequence = viewModel::enqueueSequence,
                    onInspect = viewModel::inspect,
                    onRefreshLink = { download ->
                        if (download.sourcePageUrl.isNullOrBlank()) {
                            Toast.makeText(
                                appContext,
                                "No source page saved for this download",
                                Toast.LENGTH_SHORT,
                            ).show()
                        } else {
                            refreshRequest = download
                            tab = HekzaTab.BROWSER
                        }
                    },
                    onAbout = { showAbout = true },
                    showResumableDot = settings.showResumableDot,
                    modifier = Modifier.fillMaxSize(),
                )

                HekzaTab.BROWSER -> Unit

                HekzaTab.SETTINGS -> SettingsScreen(
                    settings = settings,
                    onFolderChange = { folder -> viewModel.setDefaultFolder(folder) },
                    onSegmentsChange = { segments -> viewModel.setSegments(segments) },
                    onMaxConcurrentChange = { count -> viewModel.setMaxConcurrent(count) },
                    onWifiOnlyChange = { enabled -> viewModel.setWifiOnly(enabled) },
                    onPauseOnLowBatteryChange = { enabled -> viewModel.setPauseOnLowBattery(enabled) },
                    onSpeedLimitChange = { limit -> viewModel.setSpeedLimit(limit) },
                    onSearchEngineChange = { id -> viewModel.setSearchEngine(id) },
                    onAdBlockChange = viewModel::setAdBlock,
                    onProxyChange = viewModel::setProxy,
                    onQuietHoursChange = viewModel::setQuietHours,
                    onCloseOnCompleteChange = viewModel::setCloseOnComplete,
                    onConvertTsToMp4Change = viewModel::setConvertTsToMp4,
                    onDisableCataloguingChange = viewModel::setDisableCataloguing,
                    onShowResumableDotChange = viewModel::setShowResumableDot,
                    onExportDownloads = { uri -> viewModel.exportDownloads(uri, csv = false) },
                    onImportDownloads = viewModel::importDownloads,
                    onCheckForUpdates = {
                        updateScope.launch {
                            val found = UpdateChecker.checkForUpdate(BuildConfig.VERSION_NAME)
                            if (found != null) {
                                updateState = UpdateDialogState.Idle
                                updateApk = null
                                availableUpdate = found
                            } else {
                                Toast.makeText(
                                    appContext,
                                    "Hekza is up to date",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        }
                    },
                    onAbout = { showAbout = true },
                    modifier = Modifier.fillMaxSize(),
                )
            }

            FloatingNavWithFab(
                selected = tab,
                onSelect = { next ->
                    // Collapse before switching so the browser's first frame
                    // already has the full-height layout (no content jump).
                    if (next == HekzaTab.BROWSER) navExpanded = false
                    tab = next
                },
                onFabClick = { showAddLink = true },
                leading = if (tab == HekzaTab.BROWSER) {
                    { BrowserHistoryPill(browserSession.currentTab?.controller) }
                } else {
                    null
                },
                showFab = tab != HekzaTab.BROWSER,
                collapsible = tab == HekzaTab.BROWSER,
                expanded = navExpanded,
                onExpandedChange = { navExpanded = it },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }

    // The browser stays composed in the background, so only surface its
    // fullscreen/popup overlays while the browser tab is actually showing.
    if (tab == HekzaTab.BROWSER) {
        fullscreen.view?.let { view ->
            FullscreenWebContent(view = view, onExit = { fullscreen.exit() })
        }

        popupState.view?.let { view ->
            PopupWebContent(view = view, onClose = { popupState.close() })
        }
    }

    availableUpdate?.let { update ->
        UpdateDialog(
            update = update,
            state = updateState,
            onDismiss = {
                availableUpdate = null
                updateState = UpdateDialogState.Idle
                updateApk = null
            },
            onUpdate = {
                val apk = updateApk
                if (apk != null) {
                    UpdateInstaller.install(appContext, apk)
                } else {
                    updateScope.launch {
                        updateState = UpdateDialogState.Downloading(0f)
                        val file = UpdateChecker.downloadApk(appContext, update) { done, total ->
                            updateState = UpdateDialogState.Downloading(
                                if (total > 0L) done.toFloat() / total else 0f,
                            )
                        }
                        if (file != null) {
                            updateApk = file
                            updateState = UpdateDialogState.Ready
                        } else {
                            updateState = UpdateDialogState.Failed(
                                "Download failed or the APK was not signed with the same key",
                            )
                        }
                    }
                }
            },
        )
    }

    TorrentSelection.pending?.let { request ->
        TorrentSelectionDialog(
            request = request,
            onDismiss = { TorrentSelection.resolve(null) },
            onConfirm = { selected -> TorrentSelection.resolve(selected) },
        )
    }

    if (showAddLink) {
        AddLinkSheet(
            onDismiss = { showAddLink = false },
            onConfirm = { url ->
                showAddLink = false
                if (url.startsWith("magnet:?") ||
                    url.substringBefore('?').endsWith(".torrent")
                ) {
                    viewModel.enqueueTorrent(url)
                } else {
                    val name = DownloadFiles.fileNameFromUrl(url)
                    viewModel.clearProbe()
                    confirmLink = SniffedLink(
                        url = url,
                        fileName = name,
                        mimeType = DownloadFiles.guessMimeType(name),
                        source = SniffSource.USER,
                    )
                }
            },
        )
    }

    confirmLink?.let { link ->
        DownloadConfirmSheet(
            link = link,
            probe = probe,
            settings = settings,
            onProbe = { viewModel.probeLink(link.url, link.requestHeaders) },
            onDismiss = {
                confirmLink = null
                viewModel.clearProbe()
            },
            onStart = { fileName, folder, variantIndex ->
                viewModel.enqueue(link, fileName, folder, variantIndex)
                confirmLink = null
                viewModel.clearProbe()
                tab = HekzaTab.FILES
            },
        )
    }

    if (showAbout) {
        AboutDialog(onDismiss = { showAbout = false })
    }
}
