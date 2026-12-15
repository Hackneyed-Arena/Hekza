package com.hackneyed.hekza.browser

import android.app.Application
import android.content.Context
import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel

/**
 * Keeps the browser session alive across tab switches, rotation and the
 * destruction/recreation of the WebView. The WebView itself cannot live in a
 * ViewModel, so its history bundle is saved on dispose and restored on return.
 */
class BrowserViewModel(application: Application) : AndroidViewModel(application) {

    var address by mutableStateOf("")
    var hasPage by mutableStateOf(false)
    var webViewState: Bundle? = null

    private val prefs =
        application.getSharedPreferences("hekza_browser", Context.MODE_PRIVATE)

    var recentPages by mutableStateOf(readRecents())
        private set

    fun recordVisit(url: String) {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return
        val updated = (listOf(url) + recentPages).distinct().take(MAX_RECENTS)
        if (updated == recentPages) return
        recentPages = updated
        prefs.edit { putString(KEY_RECENTS, updated.joinToString("\n")) }
    }

    private fun readRecents(): List<String> =
        prefs.getString(KEY_RECENTS, null)
            ?.split('\n')
            ?.filter { it.isNotBlank() }
            .orEmpty()

    companion object {
        private const val KEY_RECENTS = "recent_pages"
        private const val MAX_RECENTS = 8
    }
}
