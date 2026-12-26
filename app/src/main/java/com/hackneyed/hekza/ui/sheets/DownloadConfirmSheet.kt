package com.hackneyed.hekza.ui.sheets

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import com.hackneyed.hekza.browser.SniffedLink
import com.hackneyed.hekza.data.AppSettings
import com.hackneyed.hekza.data.FolderRef
import com.hackneyed.hekza.data.SettingsStore
import com.hackneyed.hekza.downloader.DownloadFiles
import com.hackneyed.hekza.downloader.ProbeResult
import com.hackneyed.hekza.downloader.stream.StreamVariant
import com.hackneyed.hekza.ui.components.fileVisualFor
import com.hackneyed.hekza.ui.components.resumableLabel
import com.hackneyed.hekza.util.Format
import java.util.Locale

/** Playlist-style names that say nothing about the actual video. */
private fun isGenericMediaName(name: String): Boolean {
    val stem = name.substringBeforeLast('.').lowercase()
    return stem in setOf(
        "master", "index", "playlist", "media", "manifest", "video",
        "stream", "chunklist", "prog_index", "file",
    )
}

/**
 * Mandatory confirmation before a download starts. Every entry point (browser
 * link, sniffer sheet, manual URL) funnels through this sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadConfirmSheet(
    link: SniffedLink,
    probe: ProbeResult?,
    settings: AppSettings,
    onProbe: () -> Unit,
    onDismiss: () -> Unit,
    onStart: (fileName: String, folder: FolderRef, variantIndex: Int) -> Unit,
) {
    val context = LocalContext.current
    val visual = fileVisualFor(link.fileName, link.mimeType)

    // Generic playlist names ("master.m3u8") are replaced by the page or
    // video title when one was captured.
    val defaultFileName = remember(link) {
        DownloadFiles.sanitizeFileName(
            if (isGenericMediaName(link.fileName) && !link.title.isNullOrBlank()) {
                val extension = link.fileName.substringAfterLast('.', "")
                if (extension.isBlank()) {
                    link.title!!
                } else {
                    "${link.title}.$extension"
                }
            } else {
                link.fileName
            },
        )
    }
    var fileName by rememberSaveable(link.url) { mutableStateOf(defaultFileName) }
    var folder by remember(link.url, settings.disableCataloguing, settings.defaultFolder) {
        mutableStateOf(
            if (settings.disableCataloguing) {
                settings.defaultFolder
            } else {
                SettingsStore.catalogFolder(settings.defaultFolder, visual.suggestedFolder)
            },
        )
    }
    var folderExpanded by remember { mutableStateOf(false) }
    var qualityExpanded by remember { mutableStateOf(false) }
    var qualityIndex by remember(link.url) { mutableIntStateOf(-1) }
    val variants = probe?.streamVariants.orEmpty()

    LaunchedEffect(variants) {
        if (qualityIndex < 0 && variants.isNotEmpty()) {
            qualityIndex = variants.indices.maxBy { variants[it].bandwidth }
        }
    }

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
            folder = FolderRef(uri.toString(), name?.let { "/$it" } ?: "/Selected folder")
        }
    }

    LaunchedEffect(link.url) { onProbe() }

    LaunchedEffect(probe) {
        val probed = probe?.fileName?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        if (fileName == defaultFileName) {
            fileName = DownloadFiles.sanitizeFileName(probed)
        }
    }

    val size = when {
        link.sizeBytes > 0 -> link.sizeBytes
        (probe?.contentLength ?: -1L) > 0 -> probe!!.contentLength
        else -> -1L
    }
    val mime = probe?.mimeType?.takeIf { it.isNotBlank() } ?: link.mimeType
    val streamLabel = when {
        link.url.substringBefore('?').endsWith(".m3u8", ignoreCase = true) -> "HLS stream"
        link.url.substringBefore('?').endsWith(".mpd", ignoreCase = true) -> "DASH stream"
        else -> null
    }
    val isStream = streamLabel != null || probe?.streamVariants?.isNotEmpty() == true
    val resumable: Boolean? = when {
        isStream -> true
        probe != null -> probe.supportsRanges
        else -> null
    }
    val meta = buildAnnotatedString {
        append(
            buildList {
                add(visual.kindLabel)
                if (streamLabel != null) {
                    add(streamLabel)
                } else {
                    add(if (size > 0) Format.bytes(size) else "Size unknown")
                }
                mime.takeIf { it.isNotBlank() }?.let(::add)
                if (probe?.encrypted == true) {
                    add(if (probe.multiKey) "Encrypted (multi-key)" else "Encrypted")
                }
            }.joinToString(" · "),
        )
        if (resumable != null) {
            append(" · ")
            append(resumableLabel(resumable))
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ) {
                    Box(modifier = Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                        Icon(visual.icon, null, modifier = Modifier.size(20.dp))
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("Start download?", style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            OutlinedTextField(
                value = fileName,
                onValueChange = { fileName = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("File name") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
            )

            probe?.error?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            if (variants.size > 1) {
                ExposedDropdownMenuBox(
                    expanded = qualityExpanded,
                    onExpandedChange = { qualityExpanded = it },
                ) {
                    OutlinedTextField(
                        value = variants.getOrNull(qualityIndex)?.let(::qualityLabel)
                            ?: "Auto (best)",
                        onValueChange = {},
                        readOnly = true,
                        modifier = Modifier
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth(),
                        label = { Text("Quality") },
                        leadingIcon = { Icon(Icons.Rounded.Tune, null) },
                        trailingIcon = {
                            ExposedDropdownMenuDefaults.TrailingIcon(expanded = qualityExpanded)
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                    )
                    ExposedDropdownMenu(
                        expanded = qualityExpanded,
                        onDismissRequest = { qualityExpanded = false },
                    ) {
                        variants.forEachIndexed { index, variant ->
                            DropdownMenuItem(
                                text = { Text(qualityLabel(variant)) },
                                leadingIcon = {
                                    if (index == qualityIndex) Icon(Icons.Rounded.Check, null)
                                },
                                onClick = {
                                    qualityIndex = index
                                    qualityExpanded = false
                                },
                            )
                        }
                    }
                }
            }

            ExposedDropdownMenuBox(
                expanded = folderExpanded,
                onExpandedChange = { folderExpanded = it },
            ) {
                OutlinedTextField(
                    value = folder.path,
                    onValueChange = {},
                    readOnly = true,
                    modifier = Modifier
                        .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                        .fillMaxWidth(),
                    label = { Text("Save to folder") },
                    leadingIcon = { Icon(Icons.Rounded.Folder, null) },
                    trailingIcon = {
                        ExposedDropdownMenuDefaults.TrailingIcon(expanded = folderExpanded)
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                )
                ExposedDropdownMenu(
                    expanded = folderExpanded,
                    onDismissRequest = { folderExpanded = false },
                ) {
                    SettingsStore.PRESET_FOLDERS.forEach { preset ->
                        DropdownMenuItem(
                            text = { Text(preset.path) },
                            leadingIcon = { Icon(Icons.Rounded.Folder, null) },
                            onClick = {
                                folder = preset
                                folderExpanded = false
                            },
                        )
                    }
                    if (settings.defaultFolder !in SettingsStore.PRESET_FOLDERS) {
                        DropdownMenuItem(
                            text = { Text("Default · ${settings.defaultFolder.path}") },
                            leadingIcon = { Icon(Icons.Rounded.Folder, null) },
                            onClick = {
                                folder = settings.defaultFolder
                                folderExpanded = false
                            },
                        )
                    }
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("Choose folder…") },
                        leadingIcon = { Icon(Icons.Rounded.FolderOpen, null) },
                        onClick = {
                            folderExpanded = false
                            folderLauncher.launch(null)
                        },
                    )
                }
            }

            Spacer(Modifier.height(2.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
                Button(
                    onClick = {
                        onStart(
                            DownloadFiles.sanitizeFileName(fileName),
                            folder,
                            qualityIndex,
                        )
                    },
                    enabled = fileName.isNotBlank() && probe?.error == null,
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text("Start download")
                }
            }
        }
    }
}

private fun qualityLabel(variant: StreamVariant): String {
    val name = variant.resolution?.takeIf { it.isNotBlank() }
        ?: variant.name?.takeIf { it.isNotBlank() }
        ?: "Default"
    if (variant.bandwidth <= 0L) return name
    val rate = if (variant.bandwidth >= 1_000_000L) {
        String.format(Locale.US, "%.1f Mbps", variant.bandwidth / 1_000_000.0)
    } else {
        "${variant.bandwidth / 1000} kbps"
    }
    return "$name · $rate"
}
