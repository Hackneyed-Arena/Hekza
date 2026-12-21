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
    val privateMode: Boolean = false,
) {
    val controller = BrowserController()

    var title by mutableStateOf(title)
    var url by mutableStateOf(url)
    var hasPage by mutableStateOf(hasPage)
    var desktopMode by mutableStateOf(false)
    var webViewState: Bundle? = null
}

data class Bookmark(
    val title: String,
    val url: String,
    val folder: String = "",
)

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

    /** Download waiting for a refreshed link captured in the browser. */
    var pendingRefresh by mutableStateOf<com.hackneyed.hekza.data.DownloadEntity?>(null)
        private set

    private var nextId = 1L

    var recentPages by mutableStateOf(readRecents())
        private set

    var bookmarks by mutableStateOf(readBookmarks())
        private set

    val currentTab: BrowserTab?
        get() = tabs.firstOrNull { it.id == selectedTabId }

    init {
        // Drop the old seeded shortcut bookmarks on installs that still have them.
        val kept = bookmarks.filterNot { it in LEGACY_DEFAULT_BOOKMARKS }
        if (kept.size != bookmarks.size) {
            bookmarks = kept
            persistBookmarks()
        }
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

    fun beginRefresh(download: com.hackneyed.hekza.data.DownloadEntity) {
        pendingRefresh = download
    }

    fun cancelRefresh() {
        pendingRefresh = null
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

    /** Private tabs are never written to disk and never record history. */
    fun newPrivateTab(): BrowserTab {
        val tab = BrowserTab(
            id = nextId++,
            title = "Private tab",
            url = "",
            hasPage = false,
            privateMode = true,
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
        val persisted = tabs.filterNot { it.privateMode }
        if (persisted.isEmpty()) {
            prefs.edit {
                remove(KEY_TABS)
                remove(KEY_SELECTED)
            }
            return
        }
        val array = JSONArray()
        persisted.forEach { tab ->
            array.put(
                JSONObject()
                    .put("id", tab.id)
                    .put("title", tab.title)
                    .put("url", tab.url)
                    .put("hasPage", tab.hasPage)
                    .put("desktop", tab.desktopMode),
            )
        }
        prefs.edit {
            putString(KEY_TABS, array.toString())
            putLong(
                KEY_SELECTED,
                selectedTabId.takeIf { id -> persisted.any { it.id == id } }
                    ?: persisted.first().id,
            )
        }
    }

    fun recordVisit(url: String) {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return
        val updated = (listOf(url) + recentPages).distinct().take(MAX_RECENTS)
        if (updated == recentPages) return
        recentPages = updated
        prefs.edit { putString(KEY_RECENTS, updated.joinToString("\n")) }
    }

    fun clearHistory() {
        recentPages = emptyList()
        prefs.edit { remove(KEY_RECENTS) }
    }

    fun removeHistoryEntry(url: String) {
        val updated = recentPages.filterNot { it == url }
        if (updated == recentPages) return
        recentPages = updated
        prefs.edit {
            if (updated.isEmpty()) remove(KEY_RECENTS) else putString(KEY_RECENTS, updated.joinToString("\n"))
        }
    }

    fun isBookmarked(url: String): Boolean = bookmarks.any { it.url == url }

    fun toggleBookmark(title: String, url: String) {
        if (url.isBlank()) return
        if (isBookmarked(url)) removeBookmark(url) else addBookmark(title, url)
    }

    fun addBookmark(title: String, url: String, folder: String = "") {
        if (url.isBlank()) return
        val normalized = if (url.startsWith("http://") || url.startsWith("https://")) {
            url
        } else {
            "https://$url"
        }
        bookmarks = listOf(
            Bookmark(title.ifBlank { normalized }, normalized, folder.trim()),
        ) + bookmarks.filterNot { it.url == normalized }
        persistBookmarks()
    }

    fun removeBookmark(url: String) {
        bookmarks = bookmarks.filterNot { it.url == url }
        persistBookmarks()
    }

    fun updateBookmark(previousUrl: String, title: String, url: String, folder: String) {
        if (url.isBlank()) return
        val normalized = if (url.startsWith("http://") || url.startsWith("https://")) {
            url
        } else {
            "https://$url"
        }
        bookmarks = bookmarks
            .map {
                if (it.url == previousUrl) {
                    Bookmark(title.ifBlank { normalized }, normalized, folder.trim())
                } else {
                    it
                }
            }
            .distinctBy { it.url }
        persistBookmarks()
    }

    private fun persistBookmarks() {
        val array = JSONArray()
        bookmarks.forEach { bookmark ->
            array.put(
                JSONObject()
                    .put("title", bookmark.title)
                    .put("url", bookmark.url)
                    .put("folder", bookmark.folder),
            )
        }
        prefs.edit { putString(KEY_BOOKMARKS, array.toString()) }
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
            ).apply {
                desktopMode = json.optBoolean("desktop", false)
            }
        }
    }.getOrDefault(emptyList())

    private fun readRecents(): List<String> =
        prefs.getString(KEY_RECENTS, null)
            ?.split('\n')
            ?.filter { it.isNotBlank() }
            .orEmpty()

    private fun readBookmarks(): List<Bookmark> {
        val raw = prefs.getString(KEY_BOOKMARKS, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).map { index ->
                val json = array.getJSONObject(index)
                Bookmark(
                    title = json.getString("title"),
                    url = json.getString("url"),
                    folder = json.optString("folder", ""),
                )
            }
        }.getOrDefault(emptyList())
    }

    companion object {
        private const val KEY_TABS = "tabs"
        private const val KEY_SELECTED = "selected_tab"
        private const val KEY_RECENTS = "recent_pages"
        private const val KEY_BOOKMARKS = "bookmarks"
        private const val MAX_RECENTS = 200

        /** Shortcuts that used to be seeded on a fresh install. */
        private val LEGACY_DEFAULT_BOOKMARKS = setOf(
            Bookmark("Android SDK", "https://developer.android.com/studio", "Dev"),
            Bookmark("Open Media", "https://archive.org/details/movies", "Media"),
            Bookmark(
                "GitHub APK",
                "https://github.com/AuroraOSS/AuroraStore/releases",
                "Dev",
            ),
        )
    }
}
