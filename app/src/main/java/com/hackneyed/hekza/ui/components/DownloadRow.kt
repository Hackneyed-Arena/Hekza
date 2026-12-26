package com.hackneyed.hekza.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Link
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hackneyed.hekza.data.DownloadEntity
import com.hackneyed.hekza.data.DownloadStatus
import com.hackneyed.hekza.ui.components.ResumableDot
import com.hackneyed.hekza.util.Format
import kotlinx.coroutines.launch
import kotlin.math.abs

@Composable
fun DownloadRow(
    download: DownloadEntity,
    onToggle: () -> Unit,
    onOpen: () -> Unit,
    onEditLink: () -> Unit,
    onDeleteRequest: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    selectionMode: Boolean = false,
    showResumableDot: Boolean = true,
    onSelectToggle: () -> Unit = {},
    onLongPress: () -> Unit = {},
) {
    // The dismiss state outlives status changes (queued -> active -> done), so
    // the callback must read the latest row instead of the first one captured.
    val latestDeleteRequest by rememberUpdatedState(onDeleteRequest)
    val scope = rememberCoroutineScope()

    // SwipeToDismissBox's velocity threshold is fixed, so a fast flick can
    // dismiss a short drag. Track the real distance and require 70% of the row.
    var rowWidth by remember { mutableIntStateOf(0) }
    var dragDistance by remember { mutableFloatStateOf(0f) }

    val dismissState = rememberSwipeToDismissBoxState(
        positionalThreshold = { totalDistance -> totalDistance * SWIPE_THRESHOLD },
    )

    SwipeToDismissBox(
        state = dismissState,
        modifier = modifier
            .fillMaxWidth()
            .onSizeChanged { rowWidth = it.width }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var lastX = down.position.x
                    var total = 0f
                    do {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id }
                        if (change != null) {
                            total += change.position.x - lastX
                            lastX = change.position.x
                        }
                    } while (event.changes.any { it.pressed })
                    dragDistance = abs(total)
                }
            },
        enableDismissFromStartToEnd = false,
        enableDismissFromEndToStart = !selectionMode,
        onDismiss = { value ->
            val deliberate = rowWidth > 0 && dragDistance >= rowWidth * SWIPE_THRESHOLD
            if (value == SwipeToDismissBoxValue.EndToStart && deliberate) {
                latestDeleteRequest()
            }
            // Never actually dismiss the row; ask first and snap back.
            scope.launch { dismissState.reset() }
        },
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
            onEditLink = onEditLink,
            selected = selected,
            selectionMode = selectionMode,
            showResumableDot = showResumableDot,
            onSelectToggle = onSelectToggle,
            onLongPress = onLongPress,
        )
    }
}

@Composable
private fun DownloadRowContent(
    download: DownloadEntity,
    onToggle: () -> Unit,
    onOpen: () -> Unit,
    onEditLink: () -> Unit,
    selected: Boolean,
    selectionMode: Boolean,
    showResumableDot: Boolean,
    onSelectToggle: () -> Unit,
    onLongPress: () -> Unit,
) {
    val visual = fileVisualFor(download.fileName, download.mimeType)
    val status = download.statusEnum
    val active = status == DownloadStatus.ACTIVE
    val completed = status == DownloadStatus.COMPLETED

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(selectionMode) {
                detectTapGestures(
                    onLongPress = { onLongPress() },
                    onTap = { if (selectionMode) onSelectToggle() },
                )
            },
        shape = RoundedCornerShape(16.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Row(
                // Same height in both modes so entering selection never
                // shifts the row contents.
                modifier = Modifier.heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (selectionMode) {
                    Icon(
                        imageVector = if (selected) {
                            Icons.Rounded.CheckCircle
                        } else {
                            Icons.Rounded.RadioButtonUnchecked
                        },
                        contentDescription = null,
                        modifier = Modifier
                            .padding(end = 6.dp)
                            .size(22.dp),
                        tint = if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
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
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = download.fileName,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (showResumableDot && !completed) {
                            Spacer(Modifier.width(6.dp))
                            ResumableDot(download.supportsRanges)
                        }
                    }
                    Spacer(Modifier.height(1.dp))
                    Text(
                        text = metaText(download),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (selectionMode) {
                    // Row actions belong to normal mode; the row itself toggles.
                } else if (completed) {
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
                    if (status == DownloadStatus.FAILED) {
                        IconButton(onClick = onEditLink) {
                            Icon(
                                imageVector = Icons.Rounded.Link,
                                contentDescription = "Update link",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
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
            }
        }
    }
}

/** Fraction of the row width a swipe must cover before asking to remove. */
private const val SWIPE_THRESHOLD = 0.4f

@Composable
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
