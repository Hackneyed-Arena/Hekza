package com.hackneyed.hekza.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hackneyed.hekza.data.DownloadEntity
import com.hackneyed.hekza.data.DownloadStatus
import com.hackneyed.hekza.util.Format

@Composable
fun DownloadRow(
    download: DownloadEntity,
    onToggle: () -> Unit,
    onOpen: () -> Unit,
    onDeleteRequest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // The dismiss state outlives status changes (queued -> active -> done), so
    // the callback must read the latest row instead of the first one captured.
    val latestDeleteRequest by rememberUpdatedState(onDeleteRequest)

    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            if (value == SwipeToDismissBoxValue.EndToStart) {
                latestDeleteRequest()
            }
            // Never dismiss here: the screen asks for confirmation first.
            false
        },
    )

    SwipeToDismissBox(
        state = dismissState,
        modifier = modifier.fillMaxWidth(),
        enableDismissFromStartToEnd = false,
        backgroundContent = {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(16.dp),
                    )
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "Remove",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    Icon(
                        imageVector = Icons.Rounded.Delete,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
        },
    ) {
        DownloadRowContent(
            download = download,
            onToggle = onToggle,
            onOpen = onOpen,
        )
    }
}

@Composable
private fun DownloadRowContent(
    download: DownloadEntity,
    onToggle: () -> Unit,
    onOpen: () -> Unit,
) {
    val visual = fileVisualFor(download.fileName, download.mimeType)
    val status = download.statusEnum
    val active = status == DownloadStatus.ACTIVE
    val completed = status == DownloadStatus.COMPLETED

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (active) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    contentColor = if (active) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                ) {
                    Box(modifier = Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                        Icon(visual.icon, contentDescription = null, modifier = Modifier.size(20.dp))
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 10.dp),
                ) {
                    Text(
                        text = download.fileName,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(1.dp))
                    Text(
                        text = metaText(download),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (completed) {
                    IconButton(onClick = onOpen) {
                        Icon(
                            imageVector = Icons.Rounded.OpenInNew,
                            contentDescription = "Open",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    IconButton(onClick = onToggle) {
                        Icon(
                            imageVector = when (status) {
                                DownloadStatus.ACTIVE -> Icons.Rounded.Pause
                                DownloadStatus.PAUSED -> Icons.Rounded.PlayArrow
                                DownloadStatus.QUEUED -> Icons.Rounded.Pause
                                DownloadStatus.FAILED -> Icons.Rounded.Refresh
                                DownloadStatus.COMPLETED -> Icons.Rounded.Check
                            },
                            contentDescription = when (status) {
                                DownloadStatus.ACTIVE -> "Pause"
                                DownloadStatus.PAUSED -> "Resume"
                                DownloadStatus.QUEUED -> "Pause"
                                DownloadStatus.FAILED -> "Retry"
                                DownloadStatus.COMPLETED -> "Completed"
                            },
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (!completed) {
                Spacer(Modifier.height(2.dp))
                WavyProgressIndicator(
                    progress = download.progress,
                    active = active,
                    modifier = Modifier.padding(horizontal = 2.dp),
                )
            } else {
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.padding(horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        Icons.Rounded.Check,
                        null,
                        modifier = Modifier.size(12.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "Saved to ${download.folderPath}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private fun metaText(download: DownloadEntity): String = when (download.statusEnum) {
    DownloadStatus.COMPLETED ->
        "${Format.bytes(download.totalBytes)} · Completed"

    DownloadStatus.ACTIVE ->
        "${Format.bytes(download.downloadedBytes)} of ${Format.bytes(download.totalBytes)} · " +
            Format.speed(download.speedBytesPerSec)

    DownloadStatus.PAUSED ->
        "${Format.bytes(download.downloadedBytes)} of ${Format.bytes(download.totalBytes)} · Paused"

    DownloadStatus.QUEUED ->
        "Queued · ${Format.bytes(download.totalBytes)}"

    DownloadStatus.FAILED ->
        download.errorMessage ?: "Failed"
}
