package com.hackneyed.hekza.ui.screens

import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hackneyed.hekza.browser.BrowserController
import com.hackneyed.hekza.browser.BrowserViewModel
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
    val controller = remember { BrowserController() }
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
    }
    SideEffect {
        fileChooser.launch = { intent -> filePicker.launch(intent) }
        permissionHost.launchAndroidPermissions = { permissions ->
            permissionLauncher.launch(permissions)
        }
    }
    val links by sniffer.links.collectAsStateWithLifecycle()

    var address by remember { mutableStateOf(session.address) }
    var hasPage by remember { mutableStateOf(session.hasPage) }
    var addressFocused by remember { mutableStateOf(false) }
    var showSnifferSheet by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(controller.currentUrl, addressFocused) {
        if (!addressFocused && controller.currentUrl.isNotBlank()) {
            address = controller.currentUrl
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
            address = target
            controller.load(target)
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        BrowserToolbar(
            controller = controller,
            address = address,
            hasPage = hasPage,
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
            LinkSnifferWebView(
                controller = controller,
                sniffer = sniffer,
                jsDialogs = jsDialogs,
                fileChooser = fileChooser,
                fullscreen = fullscreen,
                permissionHost = permissionHost,
                restoredState = session.webViewState,
                onSaveSessionState = { bundle ->
                    session.address = address
                    session.hasPage = hasPage
                    session.webViewState = bundle
                },
                modifier = Modifier.fillMaxSize(),
            )

            if (!hasPage) {
                StartPage(
                    recentPages = session.recentPages,
                    onOpen = { url -> navigate(url) },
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
    recentPages: List<String>,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = "QUICK BOOKMARKS",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BookmarkCard(
                title = "Android SDK",
                icon = Icons.Rounded.Android,
                container = MaterialTheme.colorScheme.primaryContainer,
                onContainer = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.weight(1f),
                onClick = { onOpen("https://developer.android.com/studio") },
            )
            BookmarkCard(
                title = "Open Media",
                icon = Icons.Rounded.Movie,
                container = MaterialTheme.colorScheme.secondaryContainer,
                onContainer = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.weight(1f),
                onClick = { onOpen("https://archive.org/details/movies") },
            )
            BookmarkCard(
                title = "GitHub APK",
                icon = Icons.Rounded.Code,
                container = MaterialTheme.colorScheme.surfaceContainerHigh,
                onContainer = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
                onClick = { onOpen("https://github.com/AuroraOSS/AuroraStore/releases") },
            )
        }

        if (recentPages.isNotEmpty()) {
            Text(
                text = "RECENT",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                recentPages.forEach { url ->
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

@Composable
private fun BookmarkCard(
    title: String,
    icon: ImageVector,
    container: Color,
    onContainer: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(92.dp),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = container,
                contentColor = onContainer,
            ) {
                Box(modifier = Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                    Icon(icon, null, modifier = Modifier.size(19.dp))
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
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
