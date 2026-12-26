package com.hackneyed.hekza.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.Image
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hackneyed.hekza.data.DownloadEntity
import com.hackneyed.hekza.data.FileInspection
import com.hackneyed.hekza.data.DownloadStatus
import com.hackneyed.hekza.ui.components.DownloadRow
import com.hackneyed.hekza.util.Format

private enum class DownloadFilter(val label: String) {
    ALL("All"),
    ACTIVE("Active"),
    COMPLETED("Completed"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilesScreen(
    downloads: List<DownloadEntity>,
    aggregateSpeed: Long,
    onToggle: (DownloadEntity) -> Unit,
    onOpen: (DownloadEntity) -> Unit,
    onDelete: (DownloadEntity, Boolean) -> Unit,
    onPauseAll: () -> Unit,
    onResumeAll: () -> Unit,
    onSettings: () -> Unit,
    onChecksum: suspend (DownloadEntity, String) -> String?,
    onUpdateUrl: (DownloadEntity, String) -> Unit,
    onImportLinks: (android.net.Uri) -> Unit,
    onImportTorrent: (android.net.Uri) -> Unit,
    onGenerateSequence: (String, Int, Int) -> Unit,
    onInspect: suspend (DownloadEntity) -> FileInspection?,
    onRefreshLink: (DownloadEntity) -> Unit,
    onAbout: () -> Unit,
    showResumableDot: Boolean = true,
    modifier: Modifier = Modifier,
) {
    var searchExpanded by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(DownloadFilter.ALL) }
    var menuExpanded by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<DownloadEntity?>(null) }
    var verifyDownload by remember { mutableStateOf<DownloadEntity?>(null) }
    var editLinkDownload by remember { mutableStateOf<DownloadEntity?>(null) }
    var showSequence by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(setOf<Long>()) }
    var showDeleteSelected by remember { mutableStateOf(false) }
    var inspectDownload by remember { mutableStateOf<DownloadEntity?>(null) }
    var inspection by remember { mutableStateOf<FileInspection?>(null) }
    var inspecting by remember { mutableStateOf(false) }

    LaunchedEffect(inspectDownload) {
        val download = inspectDownload ?: return@LaunchedEffect
        inspecting = true
        inspection = onInspect(download)
        inspecting = false
    }

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
    val importLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) onImportLinks(uri)
    }
    val torrentLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) onImportTorrent(uri)
    }

    val filtered = remember(downloads, query, filter) {
        downloads.filter { download ->
            val matchesQuery = query.isBlank() ||
                download.fileName.contains(query, ignoreCase = true)
            val matchesFilter = when (filter) {
                DownloadFilter.ALL -> true
                DownloadFilter.ACTIVE -> download.statusEnum in setOf(
                    DownloadStatus.ACTIVE,
                    DownloadStatus.PAUSED,
                    DownloadStatus.QUEUED,
                )

                DownloadFilter.COMPLETED -> download.statusEnum == DownloadStatus.COMPLETED
            }
            matchesQuery && matchesFilter
        }
    }

    val hasActive = downloads.any { it.statusEnum == DownloadStatus.ACTIVE }

    // Back leaves selection mode instead of leaving the app.
    androidx.activity.compose.BackHandler(enabled = selectedIds.isNotEmpty()) {
        selectedIds = emptySet()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
    ) {
        LargeTopAppBar(
            title = {
                if (selectedIds.isNotEmpty()) {
                    Text("${selectedIds.size} selected")
                } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 16.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Text("Downloads", modifier = Modifier.weight(1f))
                    Text(
                        text = Format.speed(aggregateSpeed),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }
                }
            },
            navigationIcon = {
                if (selectedIds.isNotEmpty()) {
                    IconButton(onClick = { selectedIds = emptySet() }) {
                        Icon(Icons.Rounded.Close, "Clear selection")
                    }
                }
            },
            actions = {
                if (selectedIds.isNotEmpty()) {
                    val selectedItems = downloads.filter { it.id in selectedIds }
                    if (selectedItems.size == 1 &&
                        selectedItems.first().statusEnum == DownloadStatus.FAILED
                    ) {
                        val item = selectedItems.first()
                        IconButton(onClick = { onRefreshLink(item) }) {
                            Icon(Icons.Rounded.Refresh, "Refresh link")
                        }
                    }
                    if (selectedItems.size == 1 &&
                        selectedItems.first().statusEnum == DownloadStatus.COMPLETED
                    ) {
                        val item = selectedItems.first()
                        IconButton(onClick = { inspectDownload = item; inspection = null }) {
                            Icon(Icons.Rounded.Info, "File info")
                        }
                        IconButton(onClick = { verifyDownload = item }) {
                            Icon(Icons.Rounded.Fingerprint, "Verify checksum")
                        }
                        IconButton(onClick = { onOpen(item) }) {
                            Icon(Icons.Rounded.OpenInNew, "Open")
                        }
                    }
                    IconButton(onClick = { showDeleteSelected = true }) {
                        Icon(Icons.Rounded.Delete, "Delete")
                    }
                } else {
                // The lens hides while the search bar is open; the bar's own
                // close button brings it back.
                if (!searchExpanded) {
                    IconButton(onClick = { searchExpanded = true }) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = "Search",
                        )
                    }
                }
                Box {
                    IconButton(onClick = { menuExpanded = true }) {
                        Icon(Icons.Rounded.MoreVert, "More options")
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                        shape = RoundedCornerShape(24.dp),
                    ) {
                        DropdownMenuItem(
                            text = { Text(if (hasActive) "Pause all" else "Resume all") },
                            leadingIcon = {
                                Icon(
                                    if (hasActive) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    null,
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                if (hasActive) onPauseAll() else onResumeAll()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Import links") },
                            leadingIcon = { Icon(Icons.Rounded.FileOpen, null) },
                            onClick = {
                                menuExpanded = false
                                importLauncher.launch(
                                    arrayOf("text/*", "text/plain", "application/octet-stream"),
                                )
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Import torrent") },
                            leadingIcon = { Icon(Icons.Rounded.Download, null) },
                            onClick = {
                                menuExpanded = false
                                torrentLauncher.launch(
                                    arrayOf("application/x-bittorrent", "application/octet-stream"),
                                )
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Generate sequence") },
                            leadingIcon = { Icon(Icons.Rounded.Tag, null) },
                            onClick = {
                                menuExpanded = false
                                showSequence = true
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Settings") },
                            leadingIcon = { Icon(Icons.Rounded.Tune, null) },
                            onClick = {
                                menuExpanded = false
                                onSettings()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("About") },
                            leadingIcon = { Icon(Icons.Rounded.Info, null) },
                            onClick = {
                                menuExpanded = false
                                onAbout()
                            },
                        )
                    }
                }
                }
            },
            scrollBehavior = scrollBehavior,
            colors = TopAppBarDefaults.largeTopAppBarColors(
                containerColor = MaterialTheme.colorScheme.surface,
            ),
        )

        AnimatedVisibility(visible = searchExpanded && selectedIds.isEmpty()) {
            TextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                placeholder = { Text("Filter by filename…") },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                trailingIcon = {
                    IconButton(
                        onClick = {
                            if (query.isNotEmpty()) {
                                query = ""
                            } else {
                                searchExpanded = false
                            }
                        },
                    ) {
                        Icon(
                            Icons.Rounded.Close,
                            if (query.isNotEmpty()) "Clear" else "Close search",
                        )
                    }
                },
                singleLine = true,
                shape = CircleShape,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
            )
        }

        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = filter == DownloadFilter.ALL,
                onClick = { filter = DownloadFilter.ALL },
                label = { Text("All") },
                leadingIcon = if (filter == DownloadFilter.ALL) {
                    { Icon(Icons.Rounded.Check, null, modifier = Modifier.size(16.dp)) }
                } else {
                    null
                },
            )
            FilterChip(
                selected = filter == DownloadFilter.ACTIVE,
                onClick = { filter = DownloadFilter.ACTIVE },
                label = { Text("Active") },
            )
            FilterChip(
                selected = filter == DownloadFilter.COMPLETED,
                onClick = { filter = DownloadFilter.COMPLETED },
                label = { Text("Completed") },
            )
        }

        if (filtered.isEmpty()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(
                    Icons.Rounded.Inbox,
                    null,
                    modifier = Modifier.size(36.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = if (query.isBlank()) "No files here" else "No matches for \"$query\"",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 6.dp,
                    bottom = 120.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(filtered, key = { it.id }) { download ->
                    DownloadRow(
                        download = download,
                        onToggle = { onToggle(download) },
                        onOpen = { onOpen(download) },
                        onEditLink = { editLinkDownload = download },
                        onDeleteRequest = { pendingDelete = download },
                        selected = download.id in selectedIds,
                        selectionMode = selectedIds.isNotEmpty(),
                        showResumableDot = showResumableDot,
                        onSelectToggle = {
                            selectedIds = if (download.id in selectedIds) {
                                selectedIds - download.id
                            } else {
                                selectedIds + download.id
                            }
                        },
                        onLongPress = { selectedIds = selectedIds + download.id },
                    )
                }
            }
        }
    }

    if (showDeleteSelected) {
        val items = downloads.filter { it.id in selectedIds }
        val hasCompleted = items.any { it.statusEnum == DownloadStatus.COMPLETED }
        AlertDialog(
            onDismissRequest = { showDeleteSelected = false },
            title = {
                Text(
                    if (items.size == 1) {
                        "Remove 1 download?"
                    } else {
                        "Remove ${items.size} downloads?"
                    },
                )
            },
            text = {
                Text(
                    if (hasCompleted) {
                        "Finished files can be kept on disk or deleted too."
                    } else {
                        "Unfinished downloads will be stopped and their partial files deleted."
                    },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        items.forEach { onDelete(it, false) }
                        selectedIds = emptySet()
                        showDeleteSelected = false
                    },
                ) {
                    Text(if (hasCompleted) "Keep files" else "Remove")
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { showDeleteSelected = false }) { Text("Cancel") }
                    if (hasCompleted) {
                        TextButton(
                            onClick = {
                                items.forEach { onDelete(it, true) }
                                selectedIds = emptySet()
                                showDeleteSelected = false
                            },
                        ) {
                            Text("Delete files", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            },
        )
    }

    inspectDownload?.let { download ->
        FileInspectionDialog(
            inspection = inspection,
            busy = inspecting,
            onOpen = { onOpen(download) },
            onDismiss = { inspectDownload = null; inspection = null },
        )
    }

    if (showSequence) {
        SequenceDialog(
            onDismiss = { showSequence = false },
            onConfirm = { pattern, from, to ->
                onGenerateSequence(pattern, from, to)
                showSequence = false
            },
        )
    }

    verifyDownload?.let { download ->
        ChecksumDialog(
            download = download,
            onCompute = onChecksum,
            onDismiss = { verifyDownload = null },
        )
    }

    editLinkDownload?.let { download ->
        UpdateLinkDialog(
            download = download,
            onDismiss = { editLinkDownload = null },
            onConfirm = { url ->
                onUpdateUrl(download, url)
                editLinkDownload = null
            },
        )
    }

    pendingDelete?.let { download ->
        DeleteDownloadDialog(
            download = download,
            onDismiss = { pendingDelete = null },
            onKeepFile = {
                onDelete(download, false)
                pendingDelete = null
            },
            onDeleteFile = {
                onDelete(download, true)
                pendingDelete = null
            },
        )
    }
}

@Composable
private fun FileInspectionDialog(
    inspection: FileInspection?,
    busy: Boolean,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = inspection?.fileName ?: "File info",
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        text = {
            if (busy) {
                Text("Reading…")
            } else if (inspection == null) {
                Text("Could not read the file")
            } else {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val preview = inspection.preview
                    if (preview != null) {
                        Image(
                            bitmap = preview.asImageBitmap(),
                            contentDescription = null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 220.dp),
                            contentScale = ContentScale.Fit,
                        )
                    }
                    InfoLine("Size", Format.bytes(inspection.sizeBytes))
                    InfoLine("Type", inspection.mimeType.ifBlank { "Unknown" })
                    InfoLine("Folder", inspection.folderPath)
                    inspection.packageName?.let { pkg ->
                        HorizontalDivider()
                        InfoLine("Package", pkg)
                        InfoLine(
                            "Version",
                            "${inspection.versionName ?: "-"} (${inspection.versionCode})",
                        )
                        inspection.signatureSha256?.let { cert ->
                            InfoLine("Signature", cert.take(32) + "…")
                        }
                        if (inspection.permissions.isNotEmpty()) {
                            HorizontalDivider()
                            Text(
                                "Permissions (${inspection.permissions.size})",
                                style = MaterialTheme.typography.labelLarge,
                            )
                            inspection.permissions.take(12).forEach { permission ->
                                Text(
                                    text = permission.substringAfterLast('.'),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (inspection.permissions.size > 12) {
                                Text(
                                    "+${inspection.permissions.size - 12} more",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onOpen) { Text("Open") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(verticalAlignment = Alignment.Top) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.35f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(0.65f),
        )
    }
}

@Composable
private fun SequenceDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, Int, Int) -> Unit,
) {
    var pattern by remember { mutableStateOf("https://example.com/file_{n}.zip") }
    var from by remember { mutableStateOf("1") }
    var to by remember { mutableStateOf("50") }
    val first = from.toIntOrNull()
    val last = to.toIntOrNull()
    val count = if (first != null && last != null && last >= first) last - first + 1 else 0
    val valid = pattern.contains("{n}") && count in 1..500

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Generate sequence") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = pattern,
                    onValueChange = { pattern = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("URL pattern ({n} is the number)") },
                    singleLine = true,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = from,
                        onValueChange = { from = it.filter(Char::isDigit) },
                        modifier = Modifier.weight(1f),
                        label = { Text("From") },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = to,
                        onValueChange = { to = it.filter(Char::isDigit) },
                        modifier = Modifier.weight(1f),
                        label = { Text("To") },
                        singleLine = true,
                    )
                }
                Text(
                    text = if (valid) "$count links will be queued" else "Enter a pattern with {n}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(pattern, first ?: 0, last ?: 0) },
                enabled = valid,
            ) {
                Text("Generate")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun UpdateLinkDialog(
    download: DownloadEntity,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var url by remember { mutableStateOf(download.url) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Update link") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "The new link must point to the same file to keep " +
                        "the ${Format.bytes(download.downloadedBytes)} already downloaded.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("URL") },
                    singleLine = true,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(url) },
                enabled = url.startsWith("http://") || url.startsWith("https://"),
            ) {
                Text("Update & resume")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun ChecksumDialog(
    download: DownloadEntity,
    onCompute: suspend (DownloadEntity, String) -> String?,
    onDismiss: () -> Unit,
) {
    var algorithm by remember { mutableStateOf("SHA-256") }
    var expected by remember { mutableStateOf("") }
    var computed by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(algorithm) {
        busy = true
        computed = onCompute(download, algorithm)
        busy = false
    }

    val normalized = expected.trim().lowercase()
    val matches = normalized.isNotEmpty() && computed != null && normalized == computed

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Checksum") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = download.fileName,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("MD5", "SHA-1", "SHA-256").forEach { name ->
                        FilterChip(
                            selected = algorithm == name,
                            onClick = { algorithm = name },
                            label = { Text(name) },
                        )
                    }
                }
                Text(
                    text = when {
                        busy -> "Calculating…"
                        computed == null -> "Could not read the file"
                        else -> computed.orEmpty()
                    },
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = expected,
                    onValueChange = { expected = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Expected hash (optional)") },
                    singleLine = true,
                )
                if (normalized.isNotEmpty() && computed != null) {
                    Text(
                        text = if (matches) "Matches" else "Does not match",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (matches) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

@Composable
private fun DeleteDownloadDialog(
    download: DownloadEntity,
    onDismiss: () -> Unit,
    onKeepFile: () -> Unit,
    onDeleteFile: () -> Unit,
) {
    val completed = download.statusEnum == DownloadStatus.COMPLETED
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (completed) "Remove from downloads?" else "Cancel download?") },
        text = {
            Text(
                if (completed) {
                    "The downloaded file will stay in ${download.folderPath} unless you delete it."
                } else {
                    "The download will be stopped, its partial file deleted and removed from the list."
                },
            )
        },
        confirmButton = {
            TextButton(onClick = onKeepFile) {
                Text(if (completed) "Keep file" else "Remove")
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onDismiss) { Text("Cancel") }
                if (completed) {
                    TextButton(onClick = onDeleteFile) {
                        Text("Delete file", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
    )
}
