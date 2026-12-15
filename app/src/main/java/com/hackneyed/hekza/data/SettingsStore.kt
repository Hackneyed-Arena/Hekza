package com.hackneyed.hekza.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * A destination folder.
 *
 * [uri] == null means one of the app's built-in presets rooted at the app's
 * external files directory (no storage permission needed). Otherwise [uri] is
 * a persisted SAF tree URI and [path] is only a display label.
 */
data class FolderRef(
    val uri: String? = null,
    val path: String = "/Download",
) {
    val isTree: Boolean get() = uri != null
}

data class AppSettings(
    val defaultFolder: FolderRef = FolderRef(),
    val segments: Int = 8,
    val wifiOnly: Boolean = false,
)

class SettingsStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("hekza_settings", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private fun read(): AppSettings = AppSettings(
        defaultFolder = FolderRef(
            uri = prefs.getString(KEY_FOLDER_URI, null),
            path = prefs.getString(KEY_FOLDER_PATH, "/Download") ?: "/Download",
        ),
        segments = prefs.getInt(KEY_SEGMENTS, 8).coerceIn(1, 32),
        wifiOnly = prefs.getBoolean(KEY_WIFI_ONLY, false),
    )

    fun setDefaultFolder(folder: FolderRef) {
        prefs.edit()
            .putString(KEY_FOLDER_URI, folder.uri)
            .putString(KEY_FOLDER_PATH, folder.path)
            .apply()
        _settings.update { it.copy(defaultFolder = folder) }
    }

    fun setSegments(segments: Int) {
        val clamped = segments.coerceIn(1, 32)
        prefs.edit().putInt(KEY_SEGMENTS, clamped).apply()
        _settings.update { it.copy(segments = clamped) }
    }

    fun setWifiOnly(wifiOnly: Boolean) {
        prefs.edit().putBoolean(KEY_WIFI_ONLY, wifiOnly).apply()
        _settings.update { it.copy(wifiOnly = wifiOnly) }
    }

    companion object {
        private const val KEY_FOLDER_URI = "default_folder_uri"
        private const val KEY_FOLDER_PATH = "default_folder_path"
        private const val KEY_SEGMENTS = "segments"
        private const val KEY_WIFI_ONLY = "wifi_only"

        val PRESET_FOLDERS = listOf(
            "/Download",
            "/Download/Media",
            "/Download/APKs",
            "/Documents",
        )
    }
}
