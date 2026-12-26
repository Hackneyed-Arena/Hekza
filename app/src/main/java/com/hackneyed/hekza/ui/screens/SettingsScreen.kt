package com.hackneyed.hekza.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FolderShared
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.documentfile.provider.DocumentFile
import com.hackneyed.hekza.BuildConfig
import com.hackneyed.hekza.data.AppSettings
import com.hackneyed.hekza.data.FolderRef
import com.hackneyed.hekza.data.SettingsStore
import com.hackneyed.hekza.browser.SearchEngine
import com.hackneyed.hekza.util.Format

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    onFolderChange: (FolderRef) -> Unit,
    onSegmentsChange: (Int) -> Unit,
    onMaxConcurrentChange: (Int) -> Unit,
    onWifiOnlyChange: (Boolean) -> Unit,
    onPauseOnLowBatteryChange: (Boolean) -> Unit,
    onProxyChange: (String, String, Int) -> Unit,
    onQuietHoursChange: (Boolean, Int, Int) -> Unit,
    onCloseOnCompleteChange: (Boolean) -> Unit,
    onConvertTsToMp4Change: (Boolean) -> Unit,
    onDisableCataloguingChange: (Boolean) -> Unit,
    onShowResumableDotChange: (Boolean) -> Unit,
    onSpeedLimitChange: (Long) -> Unit,
    onSearchEngineChange: (String) -> Unit,
    onAdBlockChange: (Boolean) -> Unit,
    onExportDownloads: (android.net.Uri) -> Unit,
    onImportDownloads: (android.net.Uri) -> Unit,
    onCheckForUpdates: () -> Unit,
    onAbout: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var folderMenu by remember { mutableStateOf(false) }
    var segmentsMenu by remember { mutableStateOf(false) }
    var concurrentMenu by remember { mutableStateOf(false) }
    var showProxyDialog by remember { mutableStateOf(false) }
    var showLicenses by remember { mutableStateOf(false) }
    var timeDialog by remember { mutableStateOf<Pair<Boolean, Int>?>(null) }
    var allFilesAccess by remember { mutableStateOf(Environment.isExternalStorageManager()) }
    val lifecycleOwner = LocalLifecycleOwner.current
    // Re-read the grant when coming back from the system settings page.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                allFilesAccess = Environment.isExternalStorageManager()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var speedMenu by remember { mutableStateOf(false) }
    var engineMenu by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) onExportDownloads(uri)
    }
    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) onImportDownloads(uri)
    }

    val openAllFilesAccess: () -> Unit = {
        val intent = Intent(
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Uri.parse("package:${context.packageName}"),
        )
        runCatching { context.startActivity(intent) }
            .onFailure {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION),
                    )
                }
            }
    }
    var showFolderAccessHint by remember { mutableStateOf(false) }

    val folderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            val name = DocumentFile.fromTreeUri(context, uri)?.name
            onFolderChange(
                FolderRef(
                    uri = uri.toString(),
                    path = name?.let { "/$it" } ?: "/Selected folder",
                ),
            )
            if (!allFilesAccess) showFolderAccessHint = true
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        LargeTopAppBar(
            title = { Text("Settings") },
            actions = {
                IconButton(onClick = onAbout) {
                    Icon(Icons.Rounded.Info, "About")
                }
            },
            colors = TopAppBarDefaults.largeTopAppBarColors(
                containerColor = MaterialTheme.colorScheme.surface,
            ),
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 4.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Column {
                    Box {
                        SettingRow(
                            icon = Icons.Rounded.FolderOpen,
                            title = "Download folder",
                            subtitle = settings.defaultFolder.path,
                            onClick = { folderMenu = true },
                            trailing = {
                                Icon(
                                    Icons.Rounded.ChevronRight,
                                    null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                        )
                        DropdownMenu(
                            expanded = folderMenu,
                            onDismissRequest = { folderMenu = false },
                        ) {
                            SettingsStore.PRESET_FOLDERS.forEach { preset ->
                                DropdownMenuItem(
                                    text = { Text(preset.path) },
                                    leadingIcon = { Icon(Icons.Rounded.Folder, null) },
                                    onClick = {
                                        folderMenu = false
                                        onFolderChange(preset)
                                        if ((preset.isMediaStore || preset.isTree) &&
                                            !allFilesAccess
                                        ) {
                                            showFolderAccessHint = true
                                        }
                                    },
                                )
                            }
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("Choose folder…") },
                                leadingIcon = { Icon(Icons.Rounded.FolderOpen, null) },
                                onClick = {
                                    folderMenu = false
                                    folderLauncher.launch(null)
                                },
                            )
                        }
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    )

                    SettingRow(
                        icon = Icons.Rounded.Folder,
                        title = "Disable cataloguing",
                        subtitle = if (settings.disableCataloguing) {
                            "Always save directly to ${settings.defaultFolder.path}"
                        } else {
                            "Sort into type folders inside ${settings.defaultFolder.path}"
                        },
                        onClick = { onDisableCataloguingChange(!settings.disableCataloguing) },
                        trailing = {
                            Switch(
                                checked = settings.disableCataloguing,
                                onCheckedChange = onDisableCataloguingChange,
                            )
                        },
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    )

                    SettingRow(
                        icon = Icons.Rounded.Bolt,
                        title = "Resumable indicator",
                        subtitle = if (settings.showResumableDot) {
                            "Green or red dot on downloading rows"
                        } else {
                            "Hidden"
                        },
                        onClick = { onShowResumableDotChange(!settings.showResumableDot) },
                        trailing = {
                            Switch(
                                checked = settings.showResumableDot,
                                onCheckedChange = onShowResumableDotChange,
                            )
                        },
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    )

                    SettingRow(
                        icon = Icons.Rounded.FolderShared,
                        title = "All files access",
                        subtitle = if (allFilesAccess) {
                            "Torrents save directly to the chosen folder"
                        } else {
                            "Let torrents save straight into Downloads"
                        },
                        onClick = openAllFilesAccess,
                        trailing = {
                            ValuePill(if (allFilesAccess) "Allowed" else "Off")
                        },
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    )

                    Box {
                        SettingRow(
                            icon = Icons.Rounded.Bolt,
                            title = "Parallel connections",
                            subtitle = "Segments per file",
                            onClick = { segmentsMenu = true },
                            trailing = {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                ) {
                                    Text(
                                        text = "${settings.segments}x",
                                        style = MaterialTheme.typography.labelMedium,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    )
                                }
                            },
                        )
                        DropdownMenu(
                            expanded = segmentsMenu,
                            onDismissRequest = { segmentsMenu = false },
                        ) {
                            listOf(2, 4, 8, 16).forEach { value ->
                                DropdownMenuItem(
                                    text = { Text("${value}x") },
                                    onClick = {
                                        segmentsMenu = false
                                        onSegmentsChange(value)
                                    },
                                )
                            }
                        }
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    )

                    Box {
                        SettingRow(
                            icon = Icons.Rounded.Download,
                            title = "Simultaneous downloads",
                            subtitle = "Files downloading at the same time",
                            onClick = { concurrentMenu = true },
                            trailing = {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                ) {
                                    Text(
                                        text = "${settings.maxConcurrent}",
                                        style = MaterialTheme.typography.labelMedium,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    )
                                }
                            },
                        )
                        DropdownMenu(
                            expanded = concurrentMenu,
                            onDismissRequest = { concurrentMenu = false },
                        ) {
                            (1..5).forEach { value ->
                                DropdownMenuItem(
                                    text = { Text("$value at a time") },
                                    leadingIcon = {
                                        if (value == settings.maxConcurrent) {
                                            Icon(Icons.Rounded.Check, null)
                                        }
                                    },
                                    onClick = {
                                        concurrentMenu = false
                                        onMaxConcurrentChange(value)
                                    },
                                )
                            }
                        }
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    )

                    SettingRow(
                        icon = Icons.Rounded.VpnKey,
                        title = "Proxy",
                        subtitle = when (settings.proxyType) {
                            "http" -> "HTTP · ${settings.proxyHost}:${settings.proxyPort}"
                            "socks" -> "SOCKS5 · ${settings.proxyHost}:${settings.proxyPort}"
                            else -> "System proxy or VPN"
                        },
                        onClick = { showProxyDialog = true },
                        trailing = {
                            ValuePill(
                                when (settings.proxyType) {
                                    "http" -> "HTTP"
                                    "socks" -> "SOCKS5"
                                    else -> "System"
                                },
                            )
                        },
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    )

                    SettingRow(
                        icon = Icons.Rounded.Schedule,
                        title = "Download hours",
                        subtitle = if (settings.quietHours) {
                            "Only ${timeLabel(settings.quietStart)} – ${timeLabel(settings.quietEnd)}"
                        } else {
                            "Run any time"
                        },
                        onClick = {
                            onQuietHoursChange(
                                !settings.quietHours,
                                settings.quietStart,
                                settings.quietEnd,
                            )
                        },
                        trailing = {
                            Switch(
                                checked = settings.quietHours,
                                onCheckedChange = {
                                    onQuietHoursChange(it, settings.quietStart, settings.quietEnd)
                                },
                            )
                        },
                    )

                    if (settings.quietHours) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        )
                        SettingRow(
                            icon = Icons.Rounded.Schedule,
                            title = "Start time",
                            subtitle = "Downloads resume at this time",
                            onClick = { timeDialog = true to settings.quietStart },
                            trailing = { ValuePill(timeLabel(settings.quietStart)) },
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        )
                        SettingRow(
                            icon = Icons.Rounded.Schedule,
                            title = "End time",
                            subtitle = "Downloads pause at this time",
                            onClick = { timeDialog = false to settings.quietEnd },
                            trailing = { ValuePill(timeLabel(settings.quietEnd)) },
                        )
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    )

                    SettingRow(
                        icon = Icons.Rounded.PowerSettingsNew,
                        title = "Close when finished",
                        subtitle = "Exit Hekza once the download queue is done",
                        onClick = { onCloseOnCompleteChange(!settings.closeOnComplete) },
                        trailing = {
                            Switch(
                                checked = settings.closeOnComplete,
                                onCheckedChange = onCloseOnCompleteChange,
                            )
                        },
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    )

                    SettingRow(
                        icon = Icons.Rounded.Movie,
                        title = "Convert TS to MP4",
                        subtitle = "Remux MPEG-TS streams, keeping the raw file on error",
                        onClick = { onConvertTsToMp4Change(!settings.convertTsToMp4) },
                        trailing = {
                            Switch(
                                checked = settings.convertTsToMp4,
                                onCheckedChange = onConvertTsToMp4Change,
                            )
                        },
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    )

                    SettingRow(
                        icon = Icons.Rounded.BatteryAlert,
                        title = "Pause on low battery",
                        subtitle = "Resume automatically when plugged in",
                        onClick = { onPauseOnLowBatteryChange(!settings.pauseOnLowBattery) },
                        trailing = {
                            Switch(
                                checked = settings.pauseOnLowBattery,
                                onCheckedChange = onPauseOnLowBatteryChange,
                            )
                        },
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    )

                    SettingRow(
                        icon = Icons.Rounded.Wifi,
                        title = "Wi-Fi only",
                        subtitle = "Pause automatically on mobile data",
                        onClick = { onWifiOnlyChange(!settings.wifiOnly) },
                        trailing = {
                            Switch(
                                checked = settings.wifiOnly,
                                onCheckedChange = onWifiOnlyChange,
                            )
                        },
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    )

                    Box {
                        SettingRow(
                            icon = Icons.Rounded.Speed,
                            title = "Speed limit",
                            subtitle = "Cap the total download speed",
                            onClick = { speedMenu = true },
                            trailing = {
                                ValuePill(
                                    if (settings.speedLimitBytesPerSec <= 0L) {
                                        "Unlimited"
                                    } else {
                                        Format.speed(settings.speedLimitBytesPerSec)
                                    },
                                )
                            },
                        )
                        DropdownMenu(
                            expanded = speedMenu,
                            onDismissRequest = { speedMenu = false },
                        ) {
                            listOf(0L, 1L, 2L, 5L, 10L).forEach { megabytes ->
                                val value = megabytes * 1024 * 1024
                                DropdownMenuItem(
                                    text = {
                                        Text(if (value == 0L) "Unlimited" else Format.speed(value))
                                    },
                                    leadingIcon = {
                                        if (value == settings.speedLimitBytesPerSec) {
                                            Icon(Icons.Rounded.Check, null)
                                        }
                                    },
                                    onClick = {
                                        speedMenu = false
                                        onSpeedLimitChange(value)
                                    },
                                )
                            }
                        }
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    )

                    Box {
                        SettingRow(
                            icon = Icons.Rounded.Search,
                            title = "Search engine",
                            subtitle = "Used by the address bar suggestions",
                            onClick = { engineMenu = true },
                            trailing = {
                                ValuePill(SearchEngine.fromId(settings.searchEngine).label)
                            },
                        )
                        DropdownMenu(
                            expanded = engineMenu,
                            onDismissRequest = { engineMenu = false },
                        ) {
                            SearchEngine.entries.forEach { engine ->
                                DropdownMenuItem(
                                    text = { Text(engine.label) },
                                    leadingIcon = {
                                        if (engine.id == settings.searchEngine) {
                                            Icon(Icons.Rounded.Check, null)
                                        }
                                    },
                                    onClick = {
                                        engineMenu = false
                                        onSearchEngineChange(engine.id)
                                    },
                                )
                            }
                        }
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    )

                    SettingRow(
                        icon = Icons.Rounded.Block,
                        title = "Ad blocker",
                        subtitle = "Block ad and tracker hosts in the browser",
                        onClick = { onAdBlockChange(!settings.adBlock) },
                        trailing = {
                            Switch(
                                checked = settings.adBlock,
                                onCheckedChange = onAdBlockChange,
                            )
                        },
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Column {
                    SettingRow(
                        icon = Icons.Rounded.FileUpload,
                        title = "Export downloads",
                        subtitle = "Save the download list as JSON",
                        onClick = { exportLauncher.launch("hekza-downloads.json") },
                        trailing = {
                            Icon(
                                Icons.Rounded.ChevronRight,
                                null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    )
                    SettingRow(
                        icon = Icons.Rounded.FileDownload,
                        title = "Import downloads",
                        subtitle = "Re-queue unfinished links from a backup",
                        onClick = {
                            importLauncher.launch(arrayOf("application/json", "text/plain"))
                        },
                        trailing = {
                            Icon(
                                Icons.Rounded.ChevronRight,
                                null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Column {
                SettingRow(
                    icon = Icons.Rounded.SystemUpdate,
                    title = "Check for updates",
                    subtitle = "Current version ${BuildConfig.VERSION_NAME}",
                    onClick = onCheckForUpdates,
                    trailing = {
                        Icon(
                            Icons.Rounded.ChevronRight,
                            null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                )
                SettingRow(
                    icon = Icons.Rounded.Info,
                    title = "About Hekza",
                    subtitle = "A Hackneyed Project",
                    onClick = onAbout,
                    trailing = {
                        Icon(
                            Icons.Rounded.ChevronRight,
                            null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                )
                SettingRow(
                    icon = Icons.Rounded.Description,
                    title = "Open source licenses",
                    subtitle = "Apache 2.0 and third-party notices",
                    onClick = { showLicenses = true },
                    trailing = {
                        Icon(
                            Icons.Rounded.ChevronRight,
                            null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                )
                }
            }

            Text(
                text = "Presets under /Download are saved to the system Downloads folder. " +
                    "Pick a folder to save anywhere else.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp),
            )

            Text(
                text = "Hekza ${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp),
            )

            if (showLicenses) {
                OpenSourceLicensesDialog(onDismiss = { showLicenses = false })
            }

            if (showFolderAccessHint) {
                AlertDialog(
                    onDismissRequest = { showFolderAccessHint = false },
                    title = { Text("Torrents need All files access") },
                    text = {
                        Text(
                            "This folder is outside app storage. Enable All files " +
                                "access so torrents can save there directly - otherwise " +
                                "torrent downloads can't use this folder.",
                        )
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                showFolderAccessHint = false
                                openAllFilesAccess()
                            },
                        ) {
                            Text("Open settings")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showFolderAccessHint = false }) {
                            Text("Keep folder")
                        }
                    },
                )
            }

            timeDialog?.let { (isStart, minutes) ->
                TimeDialog(
                    title = if (isStart) "Start time" else "End time",
                    initialMinutes = minutes,
                    onDismiss = { timeDialog = null },
                    onConfirm = { picked ->
                        timeDialog = null
                        onQuietHoursChange(
                            true,
                            if (isStart) picked else settings.quietStart,
                            if (isStart) settings.quietEnd else picked,
                        )
                    },
                )
            }

            if (showProxyDialog) {
                ProxyDialog(
                    type = settings.proxyType,
                    host = settings.proxyHost,
                    port = settings.proxyPort,
                    onDismiss = { showProxyDialog = false },
                    onConfirm = { type, host, port ->
                        onProxyChange(type, host, port)
                        showProxyDialog = false
                    },
                )
            }
        }
    }
}

private fun timeLabel(minutes: Int): String =
    "%02d:%02d".format(minutes / 60, minutes % 60)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(
    title: String,
    initialMinutes: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    val state = rememberTimePickerState(
        initialHour = initialMinutes / 60,
        initialMinute = initialMinutes % 60,
        is24Hour = true,
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { TimePicker(state = state) },
        confirmButton = {
            TextButton(onClick = { onConfirm(state.hour * 60 + state.minute) }) {
                Text("OK")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun OpenSourceLicensesDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val entries = remember {
        runCatching {
            context.assets.list(LICENSE_DIR).orEmpty().sorted().map { name ->
                name to context.assets.open("$LICENSE_DIR/$name")
                    .bufferedReader()
                    .use { it.readText() }
            }
        }.getOrDefault(emptyList())
    }
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.85f)
                    .padding(20.dp),
            ) {
                Text(
                    text = "Licenses",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "Open source components bundled with Hekza",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .padding(top = 8.dp),
                ) {
                    items(entries) { (name, text) ->
                        Text(
                            text = name.substringBeforeLast('.'),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                        )
                        Text(
                            text = reflowLicense(text),
                            fontSize = 11.sp,
                            lineHeight = 17.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.align(Alignment.End),
                ) {
                    Text("Close", fontSize = 12.sp)
                }
            }
        }
    }
}

private const val LICENSE_DIR = "licenses"

/**
 * The bundled texts are hard-wrapped for a terminal: join the lines of each
 * paragraph so the dialog can wrap them to its own width instead of showing
 * ragged, double-wrapped fragments.
 */
private fun reflowLicense(text: String): String {
    val out = StringBuilder()
    val paragraph = StringBuilder()
    fun flush() {
        if (paragraph.isNotEmpty()) {
            out.append(paragraph).append("\n\n")
            paragraph.clear()
        }
    }
    text.lineSequence().forEach { raw ->
        val line = raw.trim()
        if (line.isEmpty()) {
            flush()
        } else {
            if (paragraph.isNotEmpty()) paragraph.append(' ')
            paragraph.append(line)
        }
    }
    flush()
    return out.toString().trim()
}

@Composable
private fun ProxyDialog(
    type: String,
    host: String,
    port: Int,
    onDismiss: () -> Unit,
    onConfirm: (String, String, Int) -> Unit,
) {
    var selected by remember { mutableStateOf(type) }
    var hostValue by remember { mutableStateOf(host) }
    var portValue by remember { mutableStateOf(port.toString()) }
    val portNumber = portValue.toIntOrNull()
    val valid = selected == "system" ||
        (hostValue.isNotBlank() && portNumber != null && portNumber in 1..65535)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Proxy") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "system" to "System",
                        "http" to "HTTP",
                        "socks" to "SOCKS5",
                    ).forEach { (id, label) ->
                        FilterChip(
                            selected = selected == id,
                            onClick = { selected = id },
                            label = { Text(label) },
                        )
                    }
                }
                if (selected == "system") {
                    Text(
                        text = "Traffic follows the system proxy or VPN.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    OutlinedTextField(
                        value = hostValue,
                        onValueChange = { hostValue = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Host") },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = portValue,
                        onValueChange = { portValue = it.filter(Char::isDigit) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Port") },
                        singleLine = true,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(selected, hostValue, portNumber ?: 8080) },
                enabled = valid,
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun ValuePill(text: String) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun SettingRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: (() -> Unit)? = null,
    trailing: @Composable () -> Unit = {},
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
            )
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(22.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        trailing()
    }
}
