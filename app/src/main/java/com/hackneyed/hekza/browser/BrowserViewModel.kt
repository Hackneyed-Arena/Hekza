package com.hackneyed.hekza.browser

import android.app.Application
import android.content.Context
import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import org.json.JSONArray
import org.json.JSONObject

/**
 * One browser tab. [webViewState] is the saved WebView history bundle; it
 * cannot be persisted to disk, so restored tabs reload [url] on first use.
 */
class BrowserTab(
    val id: Long,
    title: String,
    url: String,
    hasPage: Boolean,
) {
    val controller = BrowserController()

    var title by mutableStateOf(title)
    var url by mutableStateOf(url)
    var hasPage by mutableStateOf(hasPage)
    var webViewState: Bundle? = null
}

/**
 * Keeps tabs and the WebView session alive across tab switches, rotation and
 * (for tab metadata) process death.
 */
class BrowserViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs =
        application.getSharedPreferences("hekza_browser", Context.MODE_PRIVATE)

    val tabs = mutableStateListOf<BrowserTab>()

    var selectedTabId by mutableStateOf(-1L)
        private set

    private var nextId = 1L

    var recentPages by mutableStateOf(readRecents())
        private set

    val currentTab: BrowserTab?
        get() = tabs.firstOrNull { it.id == selectedTabId }

    init {
        val restored = readTabs()
        if (restored.isEmpty()) {
            tabs += BrowserTab(nextId++, "New tab", "", false)
        } else {
            tabs += restored
            nextId = restored.maxOf { it.id } + 1
        }
        selectedTabId = prefs.getLong(KEY_SELECTED, -1L)
            .takeIf { id -> tabs.any { it.id == id } }
            ?: tabs.first().id
    }

    fun newTab(url: String = ""): BrowserTab {
        val tab = BrowserTab(
            id = nextId++,
            title = if (url.isBlank()) "New tab" else url,
            url = url,
            hasPage = url.isNotBlank(),
        )
        tabs += tab
        selectedTabId = tab.id
        persistTabs()
        return tab
    }

    fun selectTab(id: Long) {
        if (tabs.none { it.id == id }) return
        selectedTabId = id
        persistTabs()
    }

    fun closeTab(id: Long) {
        val index = tabs.indexOfFirst { it.id == id }
        if (index < 0) return
        tabs.removeAt(index)
        if (tabs.isEmpty()) {
            tabs += BrowserTab(nextId++, "New tab", "", false)
        }
        if (selectedTabId == id) {
            selectedTabId = tabs[index.coerceAtMost(tabs.lastIndex)].id
        }
        persistTabs()
    }

    fun persistTabs() {
        val array = JSONArray()
        tabs.forEach { tab ->
            array.put(
                JSONObject()
                    .put("id", tab.id)
                    .put("title", tab.title)
                    .put("url", tab.url)
                    .put("hasPage", tab.hasPage),
            )
        }
        prefs.edit {
            putString(KEY_TABS, array.toString())
            putLong(KEY_SELECTED, selectedTabId)
        }
    }

    fun recordVisit(url: String) {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return
        val updated = (listOf(url) + recentPages).distinct().take(MAX_RECENTS)
        if (updated == recentPages) return
        recentPages = updated
        prefs.edit { putString(KEY_RECENTS, updated.joinToString("\n")) }
    }

    private fun readTabs(): List<BrowserTab> = runCatching {
        val raw = prefs.getString(KEY_TABS, null) ?: return emptyList()
        val array = JSONArray(raw)
        (0 until array.length()).map { index ->
            val json = array.getJSONObject(index)
            BrowserTab(
                id = json.getLong("id"),
                title = json.optString("title", "New tab"),
                url = json.optString("url", ""),
                hasPage = json.optBoolean("hasPage", false),
            )
        }
    }.getOrDefault(emptyList())

    private fun readRecents(): List<String> =
        prefs.getString(KEY_RECENTS, null)
            ?.split('\n')
            ?.filter { it.isNotBlank() }
            .orEmpty()

    companion object {
        private const val KEY_TABS = "tabs"
        private const val KEY_SELECTED = "selected_tab"
        private const val KEY_RECENTS = "recent_pages"
        private const val MAX_RECENTS = 8
    }
}
