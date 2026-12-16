package com.hackneyed.hekza.ui.screens

import android.Manifest
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hackneyed.hekza.browser.BrowserController
import com.hackneyed.hekza.browser.BrowserTab
import com.hackneyed.hekza.browser.BrowserViewModel
import com.hackneyed.hekza.browser.Bookmark
import com.hackneyed.hekza.browser.FileChooserHost
import com.hackneyed.hekza.browser.FullscreenState
import com.hackneyed.hekza.browser.JsDialog
import com.hackneyed.hekza.browser.JsDialogState
import com.hackneyed.hekza.browser.JsDialogType
import com.hackneyed.hekza.browser.LinkSnifferState
import com.hackneyed.hekza.browser.LinkSnifferWebView
import com.hackneyed.hekza.browser.PagePermissionHost
import com.hackneyed.hekza.browser.SniffedLink
import com.hackneyed.hekza.browser.SniffSource
import com.hackneyed.hekza.ui.components.fileVisualFor
import com.hackneyed.hekza.util.Format

@Composable
fun BrowserScreen(
    onGet: (SniffedLink) -> Unit,
    fullscreen: FullscreenState,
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
        if (hasPage && controller.currentUrl.startsWith("http")) {
            session.recordVisit(controller.currentUrl)
        }
    }

    BackHandler(enabled = hasPage && controller.canGoBack) { controller.back() }

    val navigate: (String) -> Unit = { input ->
        val target = normalizeAddress(input)
        if (target.isNotBlank()) {
            hasPage = true
            tab.hasPage = true
            tab.url = target
            address = target
            session.persistTabs()
            controller.load(target)
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        BrowserToolbar(
            controller = controller,
            address = address,
            hasPage = hasPage,
            tabCount = session.tabs.size,
            bookmarked = session.isBookmarked(controller.currentUrl.ifBlank { address }),
            onTabsClick = { showTabsSheet = true },
            onBookmarkClick = {
                val url = controller.currentUrl.ifBlank { address }
                if (url.isNotBlank()) {
                    session.toggleBookmark(
                        controller.title.ifBlank { pageTitle(url) },
                        url,
                    )
                }
            },
            onAddressChange = { address = it },
            onAddressFocusChange = { addressFocused = it },
            onNavigate = { navigate(address) },
        )

        if (links.isNotEmpty()) {
            SnifferBanner(
                count = links.size,
                onClick = { showSnifferSheet = true },
            )
        }

        Box(modifier = Modifier.weight(1f)) {
            key(tab.id) {
                LinkSnifferWebView(
                    controller = controller,
                    sniffer = sniffer,
                    jsDialogs = jsDialogs,
                    fileChooser = fileChooser,
                    fullscreen = fullscreen,
                    permissionHost = permissionHost,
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
                    modifier = Modifier.fillMaxSize(),
                )
            }

            if (!hasPage) {
                StartPage(
                    bookmarks = session.bookmarks,
                    recentPages = session.recentPages,
                    onOpen = { url -> navigate(url) },
                    onRemoveBookmark = session::removeBookmark,
                    onAddBookmark = { showAddBookmark = true },
                    onOpenHistory = { showHistorySheet = true },
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surface),
                )
            }

            if (controller.isLoading) {
                LinearProgressIndicator(
                    progress = { controller.progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter),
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
            onDismiss = { showHistorySheet = false },
        )
    }

    if (showAddBookmark) {
        AddBookmarkDialog(
            onAdd = { title, url ->
                session.addBookmark(title, url)
                showAddBookmark = false
            },
            onDismiss = { showAddBookmark = false },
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
private fun BrowserToolbar(
    controller: BrowserController,
    address: String,
    hasPage: Boolean,
    tabCount: Int,
    bookmarked: Boolean,
    onTabsClick: () -> Unit,
    onBookmarkClick: () -> Unit,
    onAddressChange: (String) -> Unit,
    onAddressFocusChange: (Boolean) -> Unit,
    onNavigate: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        IconButton(
            onClick = controller::back,
            enabled = controller.canGoBack,
            modifier = Modifier.size(36.dp),
        ) {
            Icon(Icons.Rounded.ArrowBack, "Back", modifier = Modifier.size(18.dp))
        }
        IconButton(
            onClick = controller::forward,
            enabled = controller.canGoForward,
            modifier = Modifier.size(36.dp),
        ) {
            Icon(Icons.Rounded.ArrowForward, "Forward", modifier = Modifier.size(18.dp))
        }

        Surface(
            modifier = Modifier.weight(1f),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Row(
                modifier = Modifier.padding(start = 12.dp, end = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = if (hasPage) Icons.Rounded.Lock else Icons.Rounded.Search,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                BasicTextField(
                    value = address,
                    onValueChange = onAddressChange,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp, vertical = 10.dp)
                        .onFocusChanged { onAddressFocusChange(it.isFocused) },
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
                            if (address.isEmpty()) {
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
                IconButton(
                    onClick = onBookmarkClick,
                    enabled = hasPage,
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = if (bookmarked) {
                            Icons.Rounded.Star
                        } else {
                            Icons.Rounded.StarBorder
                        },
                        contentDescription = if (bookmarked) "Remove bookmark" else "Add bookmark",
                        modifier = Modifier.size(18.dp),
                        tint = if (bookmarked) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                IconButton(
                    onClick = controller::reload,
                    enabled = hasPage,
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        Icons.Rounded.Refresh,
                        "Reload",
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Surface(
                    onClick = onTabsClick,
                    shape = RoundedCornerShape(8.dp),
                    color = if (tabCount > 1) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        Color.Transparent
                    },
                    contentColor = if (tabCount > 1) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier
                        .padding(end = 6.dp)
                        .semantics { contentDescription = "Tabs ($tabCount)" },
                ) {
                    Text(
                        text = tabCount.toString(),
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SnifferBanner(count: Int, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Radar, null, modifier = Modifier.size(20.dp))
            Column(modifier = Modifier
                .weight(1f)
                .padding(horizontal = 10.dp)) {
                Text(
                    text = "$count downloadable ${if (count == 1) "file" else "files"} detected",
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = "Tap to view or download directly",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Icon(Icons.Rounded.ChevronRight, null, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun StartPage(
    bookmarks: List<Bookmark>,
    recentPages: List<String>,
    onOpen: (String) -> Unit,
    onRemoveBookmark: (String) -> Unit,
    onAddBookmark: () -> Unit,
    onOpenHistory: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "BOOKMARKS",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onAddBookmark, modifier = Modifier.size(28.dp)) {
                Icon(
                    Icons.Rounded.Add,
                    "Add bookmark",
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (bookmarks.isEmpty()) {
            Text(
                text = "No bookmarks yet",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                bookmarks.forEach { bookmark ->
                    Surface(
                        onClick = { onOpen(bookmark.url) },
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(
                                start = 12.dp,
                                end = 4.dp,
                                top = 4.dp,
                                bottom = 4.dp,
                            ),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                Icons.Rounded.Bookmark,
                                null,
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = bookmark.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = pageHost(bookmark.url),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(
                                onClick = { onRemoveBookmark(bookmark.url) },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.Close,
                                    "Remove bookmark",
                                    modifier = Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (recentPages.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "RECENT",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = onOpenHistory,
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) {
                    Text("View all")
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                recentPages.take(5).forEach { url ->
                    Surface(
                        onClick = { onOpen(url) },
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth(),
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
                            Icon(
                                Icons.Rounded.ChevronRight,
                                null,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.Radar, null, modifier = Modifier.size(18.dp))
                    Text("How auto-detection works", style = MaterialTheme.typography.titleSmall)
                }
                Text(
                    text = "Open any page. Hekza watches WebView requests for archives, APKs, " +
                        "video streams and documents, then lists them in the sniffer banner.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Row(
                modifier = Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    Icons.Rounded.Public,
                    null,
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Column {
                    Text("Three detection layers", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Download listener · network interceptor · page links",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Spacer(Modifier.height(72.dp))
    }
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
                Text(
                    text = "Tabs",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                FilledTonalButton(onClick = onNewTab, shape = RoundedCornerShape(12.dp)) {
                    Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("New tab")
                }
            }
            Spacer(Modifier.height(12.dp))
            LazyColumn(
                modifier = Modifier.heightIn(max = 480.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(tabs, key = { it.id }) { item ->
                    Surface(
                        onClick = { onSelect(item.id) },
                        shape = RoundedCornerShape(16.dp),
                        color = if (item.id == selectedId) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainer
                        },
                    ) {
                        Row(
                            modifier = Modifier.padding(
                                start = 14.dp,
                                end = 4.dp,
                                top = 8.dp,
                                bottom = 8.dp,
                            ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = item.url.ifBlank { "New tab" },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(onClick = { onClose(item.id) }) {
                                Icon(Icons.Rounded.Close, "Close tab")
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HistorySheet(
    entries: List<String>,
    onOpen: (String) -> Unit,
    onClear: () -> Unit,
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
                                Icon(
                                    Icons.Rounded.ChevronRight,
                                    null,
                                    modifier = Modifier.size(16.dp),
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

@Composable
private fun AddBookmarkDialog(
    onAdd: (title: String, url: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var title by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add bookmark") },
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
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onAdd(title, url) },
                enabled = url.isNotBlank(),
            ) {
                Text("Add")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

private fun normalizeAddress(input: String): String {    val trimmed = input.trim()
    if (trimmed.isEmpty()) return ""
    if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) return trimmed
    if (!trimmed.contains(' ') && (trimmed.contains('.') || trimmed.startsWith("localhost"))) {
        return "https://$trimmed"
    }
    return "https://www.google.com/search?q=" + Uri.encode(trimmed)
}

private fun pageTitle(url: String): String {
    val parsed = Uri.parse(url)
    return parsed.lastPathSegment?.takeIf { it.isNotBlank() } ?: parsed.host ?: url
}

private fun pageHost(url: String): String = Uri.parse(url).host ?: url
