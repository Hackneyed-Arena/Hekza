package com.hackneyed.hekza.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.unit.dp
import com.hackneyed.hekza.browser.BrowserController
import com.hackneyed.hekza.ui.HekzaTab

/**
 * Detached floating navigation capsule plus a squircle FAB.
 *
 * The pill scrolls horizontally so adding tabs can never squish the labels or
 * push the FAB off-screen. On the browser screen a compact history pill is
 * shown before it and the FAB is hidden.
 *
 * When [collapsible] is set (the browser), the whole capsule can slide away to
 * the right leaving only a small arrow bubble; touching it expands or hides the
 * navigation again.
 */
@Composable
fun FloatingNavWithFab(
    selected: HekzaTab,
    onSelect: (HekzaTab) -> Unit,
    onFabClick: () -> Unit,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    showFab: Boolean = true,
    collapsible: Boolean = false,
    expanded: Boolean = true,
    onExpandedChange: (Boolean) -> Unit = {},
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .height(56.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.End,
    ) {
        AnimatedVisibility(
            visible = !collapsible || expanded,
            modifier = Modifier.weight(1f),
            // Slide + fade instead of animating width: a width animation clips
            // the capsule's shadow into a visible rectangle while it runs.
            enter = slideInHorizontally(
                initialOffsetX = { it },
                animationSpec = tween(240, easing = FastOutSlowInEasing),
            ) + fadeIn(tween(180)),
            exit = slideOutHorizontally(
                targetOffsetX = { it },
                animationSpec = tween(200, easing = FastOutSlowInEasing),
            ) + fadeOut(tween(140)),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                leading?.invoke()

                Surface(
                    modifier = Modifier.weight(1f),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.97f),
                    tonalElevation = 3.dp,
                    shadowElevation = 8.dp,
                    border = BorderStroke(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .horizontalScroll(rememberScrollState())
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // Settings lives in each screen's overflow menu.
                        HekzaTab.entries.filter { it != HekzaTab.SETTINGS }.forEach { tab ->
                            NavPill(
                                tab = tab,
                                selected = tab == selected,
                                onClick = { onSelect(tab) },
                            )
                        }
                    }
                }
            }
        }

        if (collapsible) {
            Spacer(Modifier.width(10.dp))
            val arrowRotation by animateFloatAsState(
                targetValue = if (expanded) 180f else 0f,
                animationSpec = tween(240, easing = FastOutSlowInEasing),
                label = "navArrow",
            )
            Surface(
                onClick = { onExpandedChange(!expanded) },
                modifier = Modifier.size(48.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.97f),
                tonalElevation = 3.dp,
                shadowElevation = 8.dp,
                border = BorderStroke(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                ),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.ChevronLeft,
                        contentDescription = if (expanded) {
                            "Hide navigation"
                        } else {
                            "Show navigation"
                        },
                        modifier = Modifier
                            .size(22.dp)
                            .rotate(arrowRotation),
                    )
                }
            }
        } else if (showFab) {
            Surface(
                onClick = onFabClick,
                modifier = Modifier.size(48.dp),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                tonalElevation = 3.dp,
                shadowElevation = 8.dp,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "Add download",
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
    }
}

/** Compact back/forward pill shown beside the app navigation on the browser. */
@Composable
fun BrowserHistoryPill(controller: BrowserController?) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.97f),
        tonalElevation = 3.dp,
        shadowElevation = 8.dp,
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
        ),
    ) {
        Row(
            modifier = Modifier.padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = { controller?.back() },
                enabled = controller?.canGoBack == true,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    Icons.Rounded.ArrowBack,
                    "Back",
                    modifier = Modifier.size(18.dp),
                )
            }
            IconButton(
                onClick = { controller?.forward() },
                enabled = controller?.canGoForward == true,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    Icons.Rounded.ArrowForward,
                    "Forward",
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun NavPill(
    tab: HekzaTab,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            Color.Transparent
        },
        contentColor = if (selected) {
            MaterialTheme.colorScheme.onSecondaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = tab.icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = tab.label,
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}
