package com.hackneyed.hekza.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.print.PrintManager
import android.webkit.CookieManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.FindInPage
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hackneyed.hekza.R
import com.hackneyed.hekza.browser.BrowserController
import com.hackneyed.hekza.browser.BrowserTab
import com.hackneyed.hekza.browser.BrowserViewModel
import com.hackneyed.hekza.browser.BlobDownloadBridge
import com.hackneyed.hekza.browser.Bookmark
import com.hackneyed.hekza.browser.BrowsingDataCleaner
import com.hackneyed.hekza.browser.FileChooserHost
import com.hackneyed.hekza.browser.FullscreenState
import com.hackneyed.hekza.browser.JsDialog
import com.hackneyed.hekza.browser.JsDialogState
import com.hackneyed.hekza.browser.JsDialogType
import com.hackneyed.hekza.browser.LinkSnifferState
import com.hackneyed.hekza.browser.LinkSnifferWebView
import com.hackneyed.hekza.browser.PagePermissionHost
import com.hackneyed.hekza.browser.PopupWindowState
import com.hackneyed.hekza.browser.RefreshMatcher
import com.hackneyed.hekza.browser.SearchEngine
import com.hackneyed.hekza.browser.SearchSuggestions
import com.hackneyed.hekza.browser.ServiceWorkerFetchBridge
import com.hackneyed.hekza.browser.SniffedLink
import com.hackneyed.hekza.browser.SniffSource
import com.hackneyed.hekza.di.ServiceLocator
import com.hackneyed.hekza.downloader.DownloadFiles
import com.hackneyed.hekza.downloader.FileTarget
import com.hackneyed.hekza.ui.components.fileVisualFor
import com.hackneyed.hekza.util.Format
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun BrowserScreen(
    onGet: (SniffedLink) -> Unit,
    fullscreen: FullscreenState,
    popupState: PopupWindowState,
    searchEngine: SearchEngine,
    navExpanded: Boolean = true,
    adBlockEnabled: Boolean = true,
    onAdBlockChange: (Boolean) -> Unit = {},
    onSettings: () -> Unit = {},
    visible: Boolean = true,
    refreshRequest: com.hackneyed.hekza.data.DownloadEntity? = null,
    onRefreshHandled: () -> Unit = {},
    onRefreshApply: (com.hackneyed.hekza.data.DownloadEntity, SniffedLink) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    val session: BrowserViewModel = viewModel()
    val tab = session.currentTab ?: return
    val controller = tab.controller
    val sniffer = remember { LinkSnifferState() }
    val jsDialogs = remember { JsDialogState() }
    val fileChooser = remember { FileChooserHost() }
    val permissionHost = remember { PagePermissionHost() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentOnGet by rememberUpdatedState(onGet)
    val currentController by rememberUpdatedState(controller)
    val serviceWorkerBridge = remember { ServiceLocator.serviceWorkerBridge }
    val blobBridge = remember {
        BlobDownloadBridge(
            cacheRoot = context.cacheDir,
            onBlobReady = { url, fileName, mimeType, size ->
                currentOnGet(
                    SniffedLink(
                        url = url,
                        fileName = fileName,
                        mimeType = mimeType,
                        sizeBytes = size,
                        source = SniffSource.DOWNLOAD,
                    ),
                )
            },
            onFailed = { blobUrl, fileName, mimeType ->
                // The page could not read the blob (MSE): try the network URL
                // it was mapped to, through the page's service worker.
                val networkUrl = sniffer.networkUrlForObjectUrl(blobUrl)
                val mediaUrl = networkUrl?.takeIf { url ->
                    val path = url.substringBefore('?').lowercase()
                    !path.endsWith(".m3u8") && !path.endsWith(".mpd")
                }
                if (mediaUrl != null && serviceWorkerBridge.isSupported()) {
                    scope.launch {
                        val directory = File(context.cacheDir, "blobs").apply { mkdirs() }
                        val file = File(directory, "sw_${System.currentTimeMillis()}.bin")
                        val target = FileTarget(file)
                        val saved = runCatching {
                            serviceWorkerBridge.fetch(
                                url = mediaUrl,
                                target = target,
                                options = ServiceWorkerFetchBridge.Options(
                                    userAgent = currentController.webView
                                        ?.settings?.userAgentString,
                                    acceptThirdPartyCookies = currentController.webView?.let {
                                        CookieManager.getInstance()
                                            .acceptThirdPartyCookies(it)
                                    } ?: true,
                                    referer = currentController.currentUrl.ifBlank { null },
                                ),
                            )
                        }.getOrNull()
                        runCatching { target.flush() }
                        runCatching { target.close() }
                        if (saved != null && saved > 0L) {
                            currentOnGet(
                                SniffedLink(
                                    url = DownloadFiles.BLOB_CACHE_PREFIX + file.absolutePath,
                                    fileName = fileName,
                                    mimeType = mimeType,
                                    sizeBytes = saved,
                                    source = SniffSource.DOWNLOAD,
                                ),
                            )
                        } else {
                            file.delete()
                        }
                    }
                }
            },
        )
    }
    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        fileChooser.onResult(result.resultCode, result.data)
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        permissionHost.onAndroidPermissionResult(
            grants.isNotEmpty() && grants.values.all { it },
        )
        fileChooser.onCameraPermissionResult(
            grants[Manifest.permission.CAMERA] == true,
        )
    }
    SideEffect {
        fileChooser.launch = { intent -> filePicker.launch(intent) }
        fileChooser.requestCameraPermission = {
            permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA))
        }
        permissionHost.launchAndroidPermissions = { permissions ->
            permissionLauncher.launch(permissions)
        }
    }
    val links by sniffer.links.collectAsStateWithLifecycle()

    var address by remember(tab.id) { mutableStateOf(tab.url) }
    var hasPage by remember(tab.id) { mutableStateOf(tab.hasPage) }
    var addressFocused by remember { mutableStateOf(false) }
    var showSnifferSheet by rememberSaveable { mutableStateOf(false) }
    var showTabsSheet by rememberSaveable { mutableStateOf(false) }
    var showHistorySheet by rememberSaveable { mutableStateOf(false) }
    var showAddBookmark by rememberSaveable { mutableStateOf(false) }
    var longPressedLink by remember { mutableStateOf<String?>(null) }
    var editingBookmark by remember { mutableStateOf<Bookmark?>(null) }
    var showClearDataDialog by remember { mutableStateOf(false) }
    var suggestions by remember { mutableStateOf<List<AddressSuggestion>>(emptyList()) }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current

    DisposableEffect(Unit) {
        onDispose { popupState.close() }
    }

    LaunchedEffect(tab.id) { sniffer.reset() }

    LaunchedEffect(controller.currentUrl, addressFocused) {
        if (!addressFocused && controller.currentUrl.isNotBlank()) {
            address = controller.currentUrl
            tab.url = controller.currentUrl
            tab.hasPage = true
            hasPage = true
        }
    }

    LaunchedEffect(controller.title, controller.currentUrl, hasPage) {
        if (hasPage) {
            tab.title = controller.title.takeIf { it.isNotBlank() } ?: pageTitle(tab.url)
            session.persistTabs()
        }
    }

    LaunchedEffect(controller.currentUrl, hasPage) {
        if (hasPage && !tab.privateMode && controller.currentUrl.startsWith("http")) {
            session.recordVisit(controller.currentUrl)
        }
    }

    // Omnibox suggestions: action row + local matches + debounced query
    // completions from the search engine.
    LaunchedEffect(address, addressFocused) {
        if (!addressFocused || address.isBlank()) {
            suggestions = emptyList()
            return@LaunchedEffect
        }
        val query = address.trim()
        val looksLikeUrl = !query.contains(' ') && query.contains('.')
        val action = AddressSuggestion(
            title = if (looksLikeUrl) "Go to $query" else "Search for \"$query\"",
            subtitle = if (looksLikeUrl) query else searchEngine.label,
            url = normalizeAddress(query, searchEngine),
            kind = if (looksLikeUrl) SuggestionKind.Go else SuggestionKind.Search,
        )
        val local = localSuggestions(query, session.bookmarks, session.recentPages)
        suggestions = (listOf(action) + local).distinctBy { it.url }.take(MAX_SUGGESTIONS)

        if (looksLikeUrl || tab.privateMode) return@LaunchedEffect
        delay(SUGGEST_DEBOUNCE_MS)
        val remote = SearchSuggestions.fetch(searchEngine, query)
        suggestions = (
            listOf(action) +
                local +
                remote.map { text ->
                    AddressSuggestion(
                        title = text,
                        subtitle = searchEngine.label,
                        url = searchEngine.searchUrl(text),
                        kind = SuggestionKind.Search,
                    )
                }
            ).distinctBy { it.url }.take(MAX_SUGGESTIONS)
    }

    val goHome: () -> Unit = {
        hasPage = false
        tab.hasPage = false
        tab.url = ""
        tab.title = "New tab"
        address = ""
        controller.pauseMedia()
        controller.stopLoading()
        sniffer.reset()
        session.persistTabs()
    }

    // The browser stays composed (hidden) on other tabs so its WebView never
    // has to be rebuilt; it must not grab focus, back presses or keep playing
    // media while hidden.
    LaunchedEffect(visible) {
        if (!visible) {
            focusManager.clearFocus()
            keyboard?.hide()
            controller.pauseMedia()
            popupState.pauseMedia()
        }
    }

    BackHandler(enabled = visible && (controller.findActive || hasPage)) {
        when {
            controller.findActive -> controller.stopFind()
            controller.canGoBack -> controller.back()
            else -> goHome()
        }
    }

    val navigate: (String) -> Unit = { input ->
        val target = normalizeAddress(input, searchEngine)
        if (target.isNotBlank()) {
            hasPage = true
            tab.hasPage = true
            tab.url = target
            address = target
            session.persistTabs()
            controller.load(target)
        }
    }

    // Refresh-link flow: reopen the source page and wait for a new capture.
    LaunchedEffect(refreshRequest) {
        val target = refreshRequest ?: return@LaunchedEffect
        val page = target.sourcePageUrl
        if (!page.isNullOrBlank()) {
            session.beginRefresh(target)
            navigate(page)
        }
        onRefreshHandled()
    }

    val pendingRefresh = session.pendingRefresh
    var refreshCandidate by remember { mutableStateOf<SniffedLink?>(null) }
    LaunchedEffect(links, pendingRefresh) {
        val target = pendingRefresh ?: return@LaunchedEffect
        links.firstOrNull { RefreshMatcher.matches(target, it) }?.let { refreshCandidate = it }
    }

    refreshCandidate?.let { candidate ->
        val target = pendingRefresh
        AlertDialog(
            onDismissRequest = {
                refreshCandidate = null
                session.cancelRefresh()
            },
            title = { Text("Refreshed link found") },
            text = {
                Text(
                    "Update \"${target?.fileName}\" with the new link and resume " +
                        "it from where it stopped?",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (target != null) onRefreshApply(target, candidate)
                        refreshCandidate = null
                    },
                ) {
                    Text("Update & resume")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        refreshCandidate = null
                        session.cancelRefresh()
                    },
                ) {
                    Text("Cancel")
                }
            },
        )
    }

    var menuExpanded by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxSize()) {
        BrowserTopBar(
            controller = controller,
            address = address,
            hasPage = hasPage,
            bookmarked = session.isBookmarked(controller.currentUrl.ifBlank { address }),
            tabCount = session.tabs.size,
            menuExpanded = menuExpanded,
            onMenuExpandedChange = { menuExpanded = it },
            onHome = goHome,
            onAddressChange = { address = it },
            onAddressFocusChange = { addressFocused = it },
            onNavigate = {
                navigate(address)
                addressFocused = false
                focusManager.clearFocus()
            },
            onBookmarkClick = {
                val url = controller.currentUrl.ifBlank { address }
                if (url.isNotBlank()) {
                    session.toggleBookmark(
                        controller.title.ifBlank { pageTitle(url) },
                        url,
                    )
                }
            },
            onTabsClick = { showTabsSheet = true },
            onNewTab = {
                session.newTab()
                sniffer.reset()
            },
            onHistory = { showHistorySheet = true },
            onSettings = onSettings,
            onClearBrowsingData = { showClearDataDialog = true },
            onNewPrivateTab = {
                session.newPrivateTab()
                sniffer.reset()
            },
            privateMode = tab.privateMode,
            onFindInPage = { controller.startFind() },
            desktopEnabled = tab.desktopMode,
            onToggleDesktop = {
                tab.desktopMode = !tab.desktopMode
                session.persistTabs()
                controller.applyDesktopMode(tab.desktopMode)
            },
            adBlockEnabled = adBlockEnabled,
            onToggleAdBlock = { onAdBlockChange(!adBlockEnabled) },
            canShare = hasPage,
            onOpenExternal = {
                val url = controller.currentUrl.ifBlank { address }
                if (url.isNotBlank()) {
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }
                }
            },
            onShare = {
                val url = controller.currentUrl.ifBlank { address }
                if (url.isNotBlank()) {
                    val send = Intent(Intent.ACTION_SEND)
                        .setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, url)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(Intent.createChooser(send, "Share link")) }
                }
            },
            onPrint = {
                val webView = controller.webView
                if (webView != null && hasPage) {
                    val jobName = controller.title.ifBlank { "Hekza page" }
                    runCatching {
                        context.getSystemService(PrintManager::class.java)
                            ?.print(
                                jobName,
                                webView.createPrintDocumentAdapter(jobName),
                                null,
                            )
                    }
                }
            },
            onSwipeTab = { delta ->
                val tabs = session.tabs
                val current = session.currentTab?.id
                if (tabs.size > 1 && current != null) {
                    val index = tabs.indexOfFirst { it.id == current }.coerceAtLeast(0)
                    val next = (index + delta).coerceIn(0, tabs.lastIndex)
                    if (next != index) {
                        session.selectTab(tabs[next].id)
                    }
                }
            },
        )

        if (addressFocused && suggestions.isNotEmpty()) {
            AddressSuggestions(
                suggestions = suggestions,
                onClick = { suggestion ->
                    address = suggestion.url
                    addressFocused = false
                    suggestions = emptyList()
                    focusManager.clearFocus()
                    keyboard?.hide()
                    navigate(suggestion.url)
                },
            )
        }

        // Subtle top loading line (2dp).
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp),
        ) {
            if (controller.isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(controller.progress)
                        .height(2.dp)
                        .background(MaterialTheme.colorScheme.primary),
                )
            }
        }

        if (controller.findActive) {
            FindInPageBar(
                query = controller.findQuery,
                current = controller.findCurrent,
                total = controller.findTotal,
                onQueryChange = controller::updateFindQuery,
                onPrevious = { controller.findNext(false) },
                onNext = { controller.findNext(true) },
                onClose = controller::stopFind,
            )
        }

        Box(modifier = Modifier.weight(1f)) {
            // Reserve room for the navigation capsule only while it is shown;
            // when it is tucked away the page uses the whole height.
            val pillPad = if (fullscreen == null && navExpanded) 96.dp else 0.dp
            val snifferPad = if (fullscreen == null && !navExpanded) 72.dp else pillPad
            Column(modifier = Modifier.fillMaxSize()) {
                Box(modifier = Modifier.weight(1f)) {
                    key(tab.id) {
                        LinkSnifferWebView(
                            controller = controller,
                            sniffer = sniffer,
                            jsDialogs = jsDialogs,
                            fileChooser = fileChooser,
                            fullscreen = fullscreen,
                            permissionHost = permissionHost,
                            popupState = popupState,
                            desktopMode = tab.desktopMode,
                            privateMode = tab.privateMode,
                            adBlockEnabled = adBlockEnabled,
                            blobBridge = blobBridge,
                            restoredState = tab.webViewState,
                            initialUrl = if (tab.webViewState == null) {
                                tab.url.takeIf { tab.hasPage }
                            } else {
                                null
                            },
                            onSaveSessionState = { bundle ->
                                tab.webViewState = bundle
                                tab.url = address
                                tab.hasPage = hasPage
                                session.persistTabs()
                            },
                            onLinkLongPress = { url -> longPressedLink = url },
                            onOpenInNewTab = { url ->
                                session.newTab(url)
                                sniffer.reset()
                            },
                            onDownloadRequest = { link ->
                                // The click supersedes any sniffed copy.
                                sniffer.remove(link)
                                onGet(link)
                            },
                            tabId = tab.id,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    if (!hasPage) {
                        StartPage(
                            searchEngine = searchEngine,
                            bookmarks = session.bookmarks,
                            onOpen = { url -> navigate(url) },
                            onAddBookmark = { showAddBookmark = true },
                            onRemoveBookmark = session::removeBookmark,
                            onEditBookmark = { editingBookmark = it },
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.surface),
                        )
                    }
                }
                if (pillPad > 0.dp) {
                    Spacer(Modifier.height(pillPad))
                }
            }

            if (links.isNotEmpty()) {
                SnifferPill(
                    count = links.size,
                    onClick = { showSnifferSheet = true },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = snifferPad),
                )
            }
        }
    }

    if (showSnifferSheet) {
        SnifferSheet(
            links = links,
            onGet = { link ->
                showSnifferSheet = false
                onGet(link)
            },
            onDismiss = { showSnifferSheet = false },
        )
    }

    if (showTabsSheet) {
        TabsSheet(
            tabs = session.tabs,
            selectedId = session.selectedTabId,
            onSelect = { id ->
                session.selectTab(id)
                showTabsSheet = false
            },
            onClose = { id -> session.closeTab(id) },
            onNewTab = {
                session.newTab()
                showTabsSheet = false
            },
            onDismiss = { showTabsSheet = false },
        )
    }

    if (showHistorySheet) {
        HistorySheet(
            entries = session.recentPages,
            onOpen = { url ->
                showHistorySheet = false
                navigate(url)
            },
            onClear = session::clearHistory,
            onRemove = session::removeHistoryEntry,
            onDismiss = { showHistorySheet = false },
        )
    }

    if (showAddBookmark) {
        BookmarkDialog(
            folders = session.bookmarks.map { it.folder }.filter { it.isNotBlank() }.distinct(),
            onSave = { title, url, folder ->
                session.addBookmark(title, url, folder)
                showAddBookmark = false
            },
            onDismiss = { showAddBookmark = false },
        )
    }

    editingBookmark?.let { bookmark ->
        BookmarkDialog(
            dialogTitle = "Edit bookmark",
            confirmLabel = "Save",
            initialTitle = bookmark.title,
            initialUrl = bookmark.url,
            initialFolder = bookmark.folder,
            folders = session.bookmarks.map { it.folder }.filter { it.isNotBlank() }.distinct(),
            onSave = { title, url, folder ->
                session.updateBookmark(bookmark.url, title, url, folder)
                editingBookmark = null
            },
            onDismiss = { editingBookmark = null },
        )
    }

    jsDialogs.current?.let { dialog ->
        JsDialogDialog(
            dialog = dialog,
            onResult = { confirmed, value -> jsDialogs.dismiss(confirmed, value) },
        )
    }

    permissionHost.geolocationPrompt?.let { prompt ->
        AlertDialog(
            onDismissRequest = { permissionHost.denyGeolocation() },
            title = { Text("Location request") },
            text = { Text("${prompt.origin} wants to know your location.") },
            confirmButton = {
                TextButton(onClick = { permissionHost.allowGeolocation(context) }) {
                    Text("Allow")
                }
            },
            dismissButton = {
                TextButton(onClick = { permissionHost.denyGeolocation() }) {
                    Text("Block")
                }
            },
        )
    }

    longPressedLink?.let { url ->
        LinkActionsSheet(
            url = url,
            onOpenInNewTab = {
                session.newTab(url)
                longPressedLink = null
            },
            onCopy = {
                context.getSystemService(ClipboardManager::class.java)
                    ?.setPrimaryClip(ClipData.newPlainText("Link", url))
                Toast.makeText(context, "Link copied", Toast.LENGTH_SHORT).show()
                longPressedLink = null
            },
            onShare = {
                val send = Intent(Intent.ACTION_SEND)
                    .setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, url)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(Intent.createChooser(send, "Share link")) }
                longPressedLink = null
            },
            onDownload = {
                val name = DownloadFiles.fileNameFromUrl(url)
                onGet(
                    SniffedLink(
                        url = url,
                        fileName = name,
                        mimeType = DownloadFiles.guessMimeType(name),
                        source = SniffSource.USER,
                    ),
                )
                longPressedLink = null
            },
            onDismiss = { longPressedLink = null },
        )
    }

    if (showClearDataDialog) {
        AlertDialog(
            onDismissRequest = { showClearDataDialog = false },
            title = { Text("Clear browsing data?") },
            text = {
                Text(
                    "Removes cookies, site data, the page cache and browsing " +
                        "history. Bookmarks and downloads are kept.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        BrowsingDataCleaner.clear(controller.webView)
                        session.clearHistory()
                        showClearDataDialog = false
                        Toast.makeText(
                            context,
                            "Browsing data cleared",
                            Toast.LENGTH_SHORT,
                        ).show()
                    },
                ) {
                    Text("Clear")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDataDialog = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun JsDialogDialog(
    dialog: JsDialog,
    onResult: (confirmed: Boolean, promptValue: String?) -> Unit,
) {
    var promptValue by remember(dialog) { mutableStateOf(dialog.defaultValue) }
    AlertDialog(
        onDismissRequest = { onResult(false, null) },
        title = { Text("This page says") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(dialog.message)
                if (dialog.type == JsDialogType.PROMPT) {
                    OutlinedTextField(
                        value = promptValue,
                        onValueChange = { promptValue = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onResult(true, promptValue) }) { Text("OK") }
        },
        dismissButton = if (dialog.type != JsDialogType.ALERT) {
            {
                TextButton(onClick = { onResult(false, null) }) { Text("Cancel") }
            }
        } else {
            null
        },
    )
}

@Composable
private fun BrowserTopBar(
    controller: BrowserController,
    address: String,
    hasPage: Boolean,
    bookmarked: Boolean,
    tabCount: Int,
    menuExpanded: Boolean,
    onMenuExpandedChange: (Boolean) -> Unit,
    onHome: () -> Unit,
    onAddressChange: (String) -> Unit,
    onAddressFocusChange: (Boolean) -> Unit,
    onNavigate: () -> Unit,
    onBookmarkClick: () -> Unit,
    onTabsClick: () -> Unit,
    onNewTab: () -> Unit,
    onHistory: () -> Unit,
    onSettings: () -> Unit,
    onClearBrowsingData: () -> Unit,
    onNewPrivateTab: () -> Unit,
    privateMode: Boolean,
    onFindInPage: () -> Unit,
    desktopEnabled: Boolean,
    onToggleDesktop: () -> Unit,
    adBlockEnabled: Boolean,
    onToggleAdBlock: () -> Unit,
    canShare: Boolean,
    onOpenExternal: () -> Unit,
    onShare: () -> Unit,
    onPrint: () -> Unit,
    onSwipeTab: (Int) -> Unit,
) {
    val addressFocus = remember { FocusRequester() }
    var fieldValue by remember { mutableStateOf(TextFieldValue(address)) }
    var addressHasFocus by remember { mutableStateOf(false) }

    // Keep the field in sync with external navigation, without disturbing the
    // user's cursor while they are typing.
    LaunchedEffect(address) {
        if (fieldValue.text != address) fieldValue = TextFieldValue(address)
    }

    LaunchedEffect(addressHasFocus) {
        if (addressHasFocus) {
            delay(120)
            fieldValue = fieldValue.copy(selection = TextRange(0, fieldValue.text.length))
        }
    }
    var tabSwipeTotal by remember { mutableStateOf(0f) }
    var tabSwipeHandled by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        IconButton(onClick = onHome, modifier = Modifier.size(36.dp)) {
            Icon(
                Icons.Rounded.Home,
                "Start page",
                modifier = Modifier.size(19.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Surface(
            modifier = Modifier
                .weight(1f)
                .pointerInput(addressHasFocus) {
                    if (addressHasFocus) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragStart = { tabSwipeTotal = 0f; tabSwipeHandled = false },
                        onDragEnd = { tabSwipeTotal = 0f; tabSwipeHandled = false },
                        onDragCancel = { tabSwipeTotal = 0f; tabSwipeHandled = false },
                        onHorizontalDrag = { _, amount ->
                            if (tabSwipeHandled) return@detectHorizontalDragGestures
                            tabSwipeTotal += amount
                            if (tabSwipeTotal > 80f) {
                                tabSwipeHandled = true
                                onSwipeTab(-1)
                            } else if (tabSwipeTotal < -80f) {
                                tabSwipeHandled = true
                                onSwipeTab(1)
                            }
                        },
                    )
                },
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Row(
                modifier = Modifier.padding(start = 12.dp, end = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = when {
                        privateMode -> Icons.Rounded.VisibilityOff
                        hasPage -> Icons.Rounded.Lock
                        else -> Icons.Rounded.Search
                    },
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                ) {
                    BasicTextField(
                        value = fieldValue,
                        onValueChange = { value ->
                            fieldValue = value
                            onAddressChange(value.text)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(addressFocus)
                            .onFocusChanged { focusState ->
                                onAddressFocusChange(focusState.isFocused)
                                addressHasFocus = focusState.isFocused
                            },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Go,
                        ),
                        keyboardActions = KeyboardActions(onGo = { onNavigate() }),
                        decorationBox = { inner ->
                            Box {
                                if (fieldValue.text.isEmpty()) {
                                    Text(
                                        text = "Search or enter URL…",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                                inner()
                            }
                        },
                    )
                }
                if (address.isNotEmpty()) {
                    IconButton(
                        onClick = {
                            onAddressChange("")
                            addressFocus.requestFocus()
                        },
                        modifier = Modifier.size(26.dp),
                    ) {
                        Icon(
                            Icons.Rounded.Close,
                            "Clear address",
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (hasPage) {
                    IconButton(onClick = onBookmarkClick, modifier = Modifier.size(30.dp)) {
                        Icon(
                            imageVector = if (bookmarked) {
                                Icons.Rounded.Star
                            } else {
                                Icons.Rounded.StarBorder
                            },
                            contentDescription = if (bookmarked) {
                                "Remove bookmark"
                            } else {
                                "Add bookmark"
                            },
                            modifier = Modifier.size(16.dp),
                            tint = if (bookmarked) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
                IconButton(
                    onClick = controller::reload,
                    enabled = hasPage,
                    modifier = Modifier.size(30.dp),
                ) {
                    Icon(
                        Icons.Rounded.Refresh,
                        "Reload",
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        IconButton(
            onClick = onTabsClick,
            modifier = Modifier
                .size(36.dp)
                .semantics { contentDescription = "Tabs ($tabCount)" },
        ) {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .border(
                        width = 1.5.dp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        shape = RoundedCornerShape(6.dp),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = tabCount.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Box {
            IconButton(
                onClick = { onMenuExpandedChange(true) },
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    Icons.Rounded.MoreVert,
                    "More",
                    modifier = Modifier.size(19.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { onMenuExpandedChange(false) },
                shape = RoundedCornerShape(24.dp),
            ) {
                DropdownMenuItem(
                    text = { Text("New tab") },
                    leadingIcon = { Icon(Icons.Rounded.Add, null) },
                    onClick = {
                        onMenuExpandedChange(false)
                        onNewTab()
                    },
                )
                DropdownMenuItem(
                    text = { Text("New private tab") },
                    leadingIcon = { Icon(Icons.Rounded.VisibilityOff, null) },
                    onClick = {
                        onMenuExpandedChange(false)
                        onNewPrivateTab()
                    },
                )
                DropdownMenuItem(
                    text = { Text("History") },
                    leadingIcon = { Icon(Icons.Rounded.History, null) },
                    onClick = {
                        onMenuExpandedChange(false)
                        onHistory()
                    },
                )
                DropdownMenuItem(
                    text = { Text("Find in page") },
                    leadingIcon = { Icon(Icons.Rounded.FindInPage, null) },
                    onClick = {
                        onMenuExpandedChange(false)
                        onFindInPage()
                    },
                )
                DropdownMenuItem(
                    text = { Text("Desktop site") },
                    leadingIcon = { Icon(Icons.Rounded.DesktopWindows, null) },
                    trailingIcon = if (desktopEnabled) {
                        { Icon(Icons.Rounded.Check, null) }
                    } else {
                        null
                    },
                    onClick = {
                        onMenuExpandedChange(false)
                        onToggleDesktop()
                    },
                )
                DropdownMenuItem(
                    text = { Text("Ad blocker") },
                    leadingIcon = { Icon(Icons.Rounded.Block, null) },
                    trailingIcon = if (adBlockEnabled) {
                        { Icon(Icons.Rounded.Check, null) }
                    } else {
                        null
                    },
                    onClick = {
                        onMenuExpandedChange(false)
                        onToggleAdBlock()
                    },
                )
                DropdownMenuItem(
                    text = { Text("Open in browser") },
                    leadingIcon = { Icon(Icons.Rounded.OpenInNew, null) },
                    enabled = canShare,
                    onClick = {
                        onMenuExpandedChange(false)
                        onOpenExternal()
                    },
                )
                DropdownMenuItem(
                    text = { Text("Share") },
                    leadingIcon = { Icon(Icons.Rounded.Share, null) },
                    enabled = canShare,
                    onClick = {
                        onMenuExpandedChange(false)
                        onShare()
                    },
                )
                DropdownMenuItem(
                    text = { Text("Print") },
                    leadingIcon = { Icon(Icons.Rounded.Print, null) },
                    enabled = canShare,
                    onClick = {
                        onMenuExpandedChange(false)
                        onPrint()
                    },
                )
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text("Settings") },
                    leadingIcon = { Icon(Icons.Rounded.Tune, null) },
                    onClick = {
                        onMenuExpandedChange(false)
                        onSettings()
                    },
                )
                DropdownMenuItem(
                    text = { Text("Clear browsing data") },
                    leadingIcon = { Icon(Icons.Rounded.DeleteSweep, null) },
                    onClick = {
                        onMenuExpandedChange(false)
                        onClearBrowsingData()
                    },
                )
            }
        }
    }
}

@Composable
private fun SnifferPill(count: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shadowElevation = 6.dp,
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f),
        ),
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Rounded.Radar, null, modifier = Modifier.size(18.dp))
            Text(
                text = "$count downloadable ${if (count == 1) "file" else "files"} detected",
                style = MaterialTheme.typography.labelLarge,
            )
            Icon(Icons.Rounded.ExpandLess, null, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun StartPage(
    searchEngine: SearchEngine,
    bookmarks: List<Bookmark>,
    onOpen: (String) -> Unit,
    onAddBookmark: () -> Unit,
    onRemoveBookmark: (String) -> Unit,
    onEditBookmark: (Bookmark) -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by rememberSaveable { mutableStateOf("") }
    Box(
        // Extra bottom padding lifts the content slightly above the exact
        // middle, like Chrome's start page.
        modifier = modifier
            .padding(horizontal = 20.dp)
            .padding(top = 24.dp, bottom = 120.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SearchEngineMark(
                        engine = searchEngine,
                        modifier = Modifier.size(20.dp),
                    )
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = {
                            val q = query.trim()
                            if (q.isNotEmpty()) onOpen(searchEngine.searchUrl(q))
                        }),
                        decorationBox = { inner ->
                            Box {
                                if (query.isEmpty()) {
                                    Text(
                                        text = "Search or type URL",
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                inner()
                            }
                        },
                    )
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }, modifier = Modifier.size(28.dp)) {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = "Clear",
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }

            FilledTonalButton(onClick = onAddBookmark, shape = CircleShape) {
                Icon(
                    Icons.Rounded.Bookmark,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text("Bookmark")
            }

            if (bookmarks.isNotEmpty()) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    bookmarks.chunked(3).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            rowItems.forEach { bookmark ->
                                HomeBookmarkTile(
                                    bookmark = bookmark,
                                    container = bookmarkContainer(bookmark.url.hashCode()),
                                    onOpen = { onOpen(bookmark.url) },
                                    onRemove = { onRemoveBookmark(bookmark.url) },
                                    onEdit = { onEditBookmark(bookmark) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            repeat(3 - rowItems.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun bookmarkContainer(index: Int): Color = when (((index % 3) + 3) % 3) {
    0 -> MaterialTheme.colorScheme.primaryContainer
    1 -> MaterialTheme.colorScheme.secondaryContainer
    else -> MaterialTheme.colorScheme.surfaceContainerHigh
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HomeBookmarkTile(
    bookmark: Bookmark,
    container: Color,
    onOpen: () -> Unit,
    onRemove: () -> Unit,
    onEdit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(onClick = onOpen, onLongClick = onEdit),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = container,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ) {
                    Box(modifier = Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Rounded.Bookmark,
                            null,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Text(
                    text = bookmark.title,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }

        Surface(
            onClick = onRemove,
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(
                1.dp,
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
            ),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(x = 4.dp, y = (-4).dp)
                .size(20.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Rounded.Close,
                    "Remove bookmark",
                    modifier = Modifier.size(12.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Brand mark for the selected search engine, shown inside the search box. */
@Composable
private fun SearchEngineMark(engine: SearchEngine, modifier: Modifier = Modifier) {
    val res = when (engine) {
        SearchEngine.GOOGLE -> R.drawable.ic_engine_google
        SearchEngine.DUCKDUCKGO -> R.drawable.ic_engine_duckduckgo
        SearchEngine.BING -> R.drawable.ic_engine_bing
    }
    Image(
        painter = painterResource(res),
        contentDescription = engine.label,
        modifier = modifier,
    )
}



@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SnifferSheet(
    links: List<SniffedLink>,
    onGet: (SniffedLink) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Detected on page", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "Intercepted via WebView network sniffer",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, "Close")
                }
            }
            Spacer(Modifier.height(12.dp))
            LazyColumn(
                modifier = Modifier.heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(links, key = { it.url }) { link ->
                    SniffedLinkRow(link = link, onGet = { onGet(link) })
                }
            }
        }
    }
}

@Composable
private fun SniffedLinkRow(link: SniffedLink, onGet: () -> Unit) {
    val visual = fileVisualFor(link.fileName, link.mimeType)
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ) {
                Box(modifier = Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                    Icon(visual.icon, null, modifier = Modifier.size(19.dp))
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = link.fileName,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = buildString {
                        append(visual.kindLabel)
                        append(" · ")
                        append(if (link.sizeBytes > 0) Format.bytes(link.sizeBytes) else "Size unknown")
                        append(" · ")
                        append(
                            when (link.source) {
                                SniffSource.DOWNLOAD -> "Direct"
                                SniffSource.NETWORK -> "Sniffed"
                                SniffSource.USER -> "Link"
                            },
                        )
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            FilledTonalButton(onClick = onGet) { Text("Get") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TabsSheet(
    tabs: List<BrowserTab>,
    selectedId: Long,
    onSelect: (Long) -> Unit,
    onClose: (Long) -> Unit,
    onNewTab: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Open tabs", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "Session & WebView state persisted",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                FilledTonalButton(onClick = onNewTab, shape = CircleShape) {
                    Icon(Icons.Rounded.Add, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("New tab")
                }
            }
            Spacer(Modifier.height(12.dp))
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.heightIn(max = 420.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(tabs, key = { it.id }) { item ->
                    Surface(
                        onClick = { onSelect(item.id) },
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = if (item.id == selectedId) {
                            BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
                        } else {
                            null
                        },
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (item.privateMode) {
                                    Icon(
                                        Icons.Rounded.VisibilityOff,
                                        "Private tab",
                                        modifier = Modifier.size(13.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Spacer(Modifier.width(4.dp))
                                }
                                Text(
                                    text = pageHost(item.url).ifBlank { "New tab" },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(
                                    onClick = { onClose(item.id) },
                                    modifier = Modifier.size(24.dp),
                                ) {
                                    Icon(
                                        Icons.Rounded.Close,
                                        "Close tab",
                                        modifier = Modifier.size(14.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LinkActionsSheet(
    url: String,
    onOpenInNewTab: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onDownload: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text("Link", style = MaterialTheme.typography.titleLarge)
            Text(
                text = url,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(8.dp))
            LinkActionRow(Icons.Rounded.OpenInNew, "Open in new tab", onOpenInNewTab)
            LinkActionRow(Icons.Rounded.ContentCopy, "Copy link", onCopy)
            LinkActionRow(Icons.Rounded.Share, "Share link", onShare)
            LinkActionRow(Icons.Rounded.Download, "Download link", onDownload)
        }
    }
}

@Composable
private fun LinkActionRow(icon: ImageVector, label: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(label, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HistorySheet(
    entries: List<String>,
    onOpen: (String) -> Unit,
    onClear: () -> Unit,
    onRemove: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "History",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                if (entries.isNotEmpty()) {
                    TextButton(onClick = onClear) { Text("Clear history") }
                }
            }
            Spacer(Modifier.height(8.dp))

            if (entries.isEmpty()) {
                Text(
                    text = "No history yet",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            } else {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 480.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(entries, key = { it }) { url ->
                        Surface(
                            onClick = { onOpen(url) },
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.History,
                                    null,
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = pageTitle(url),
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = pageHost(url),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                IconButton(
                                    onClick = { onRemove(url) },
                                    modifier = Modifier.size(28.dp),
                                ) {
                                    Icon(
                                        Icons.Rounded.Close,
                                        "Remove from history",
                                        modifier = Modifier.size(14.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BookmarkDialog(
    onSave: (title: String, url: String, folder: String) -> Unit,
    onDismiss: () -> Unit,
    dialogTitle: String = "Add bookmark",
    confirmLabel: String = "Add",
    initialTitle: String = "",
    initialUrl: String = "",
    initialFolder: String = "",
    folders: List<String> = emptyList(),
) {
    var title by remember { mutableStateOf(initialTitle) }
    var url by remember { mutableStateOf(initialUrl) }
    var folder by remember { mutableStateOf(initialFolder) }
    var folderMenu by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(dialogTitle) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                Box {
                    OutlinedTextField(
                        value = folder,
                        onValueChange = { folder = it },
                        label = { Text("Folder (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        trailingIcon = if (folders.isNotEmpty()) {
                            {
                                IconButton(onClick = { folderMenu = true }) {
                                    Icon(Icons.Rounded.ArrowDropDown, "Pick folder")
                                }
                            }
                        } else {
                            null
                        },
                    )
                    DropdownMenu(
                        expanded = folderMenu,
                        onDismissRequest = { folderMenu = false },
                    ) {
                        folders.forEach { name ->
                            DropdownMenuItem(
                                text = { Text(name) },
                                onClick = {
                                    folder = name
                                    folderMenu = false
                                },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(title, url, folder) },
                enabled = url.isNotBlank(),
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun FindInPageBar(
    query: String,
    current: Int,
    total: Int,
    onQueryChange: (String) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
        keyboard?.show()
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Surface(
            modifier = Modifier.weight(1f),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Row(
                modifier = Modifier.padding(start = 12.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Rounded.Search,
                    null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp, vertical = 10.dp)
                        .focusRequester(focusRequester),
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onNext() }),
                    decorationBox = { inner ->
                        Box {
                            if (query.isEmpty()) {
                                Text(
                                    text = "Find in page",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            inner()
                        }
                    },
                )
                Text(
                    text = if (total > 0) "$current/$total" else "0/0",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        IconButton(onClick = onPrevious, modifier = Modifier.size(32.dp)) {
            Icon(
                Icons.Rounded.KeyboardArrowUp,
                "Previous match",
                modifier = Modifier.size(18.dp),
            )
        }
        IconButton(onClick = onNext, modifier = Modifier.size(32.dp)) {
            Icon(
                Icons.Rounded.KeyboardArrowDown,
                "Next match",
                modifier = Modifier.size(18.dp),
            )
        }
        IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Rounded.Close, "Close find", modifier = Modifier.size(18.dp))
        }
    }
}

private enum class SuggestionKind { Go, Search, Bookmark, History }

private data class AddressSuggestion(
    val title: String,
    val subtitle: String,
    val url: String,
    val kind: SuggestionKind,
)

private const val MAX_SUGGESTIONS = 6
private const val SUGGEST_DEBOUNCE_MS = 250L

private fun localSuggestions(
    query: String,
    bookmarks: List<Bookmark>,
    history: List<String>,
): List<AddressSuggestion> {
    val needle = query.lowercase()
    val result = mutableListOf<AddressSuggestion>()

    bookmarks
        .filter {
            it.title.lowercase().contains(needle) || it.url.lowercase().contains(needle)
        }
        .take(3)
        .forEach {
            result += AddressSuggestion(
                title = it.title,
                subtitle = pageHost(it.url),
                url = it.url,
                kind = SuggestionKind.Bookmark,
            )
        }

    history
        .filter { it.lowercase().contains(needle) }
        .take(3)
        .forEach { url ->
            if (result.none { it.url == url }) {
                result += AddressSuggestion(
                    title = pageTitle(url),
                    subtitle = url,
                    url = url,
                    kind = SuggestionKind.History,
                )
            }
        }
    return result
}

@Composable
private fun AddressSuggestions(
    suggestions: List<AddressSuggestion>,
    onClick: (AddressSuggestion) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 3.dp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 2.dp),
    ) {
        Column {
            suggestions.forEach { suggestion ->
                Surface(
                    onClick = { onClick(suggestion) },
                    color = Color.Transparent,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = when (suggestion.kind) {
                                SuggestionKind.Go -> Icons.Rounded.Public
                                SuggestionKind.Search -> Icons.Rounded.Search
                                SuggestionKind.Bookmark -> Icons.Rounded.Bookmark
                                SuggestionKind.History -> Icons.Rounded.History
                            },
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = suggestion.title,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = suggestion.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun normalizeAddress(input: String, engine: SearchEngine): String {
    val trimmed = input.trim()
    if (trimmed.isEmpty()) return ""
    if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) return trimmed
    if (!trimmed.contains(' ') && (trimmed.contains('.') || trimmed.startsWith("localhost"))) {
        return "https://$trimmed"
    }
    return engine.searchUrl(trimmed)
}

private fun pageTitle(url: String): String {
    val parsed = Uri.parse(url)
    return parsed.lastPathSegment?.takeIf { it.isNotBlank() } ?: parsed.host ?: url
}

private fun pageHost(url: String): String = Uri.parse(url).host ?: url
