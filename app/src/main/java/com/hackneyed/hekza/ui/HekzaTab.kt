package com.hackneyed.hekza.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.ui.graphics.vector.ImageVector

/** The three top-level destinations of the floating navigation pill. */
enum class HekzaTab(
    val label: String,
    val icon: ImageVector,
) {
    FILES("Files", Icons.Rounded.Download),
    BROWSER("Browser", Icons.Rounded.Public),
    SETTINGS("Settings", Icons.Rounded.Tune),
}
