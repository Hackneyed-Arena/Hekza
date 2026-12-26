package com.hackneyed.hekza.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * A destination folder.
 *
 * - [uri] == null: one of the app's built-in presets rooted at app storage.
 * - [uri] starts with [MEDIASTORE_URI]: the public system Downloads
 *   collection via MediaStore (no permission required).
 * - anything else: a persisted SAF tree URI.
 */
data class FolderRef(
    val uri: String? = null,
    val path: String = "/Download",
) {
    val isTree: Boolean get() = uri != null && !isMediaStore

    val isMediaStore: Boolean get() = uri?.startsWith(MEDIASTORE_URI) == true

    companion object {
        const val MEDIASTORE_URI = "mediastore://downloads"
    }
}

data class AppSettings(
    val defaultFolder: FolderRef = FolderRef(FolderRef.MEDIASTORE_URI, "/Download"),
    val segments: Int = 8,
    val wifiOnly: Boolean = false,
    val speedLimitBytesPerSec: Long = 0L,
    val searchEngine: String = "google",
    val adBlock: Boolean = true,
    val maxConcurrent: Int = 3,
    val pauseOnLowBattery: Boolean = true,
    val proxyType: String = "system",
    val proxyHost: String = "",
    val proxyPort: Int = 8080,
    val quietHours: Boolean = false,
    /** Minutes since midnight. */
    val quietStart: Int = 23 * 60,
    val quietEnd: Int = 7 * 60,
    val closeOnComplete: Boolean = false,
    val allFilesPromptShown: Boolean = false,
    /** Show a green/red resumable dot on downloading rows. */
    val showResumableDot: Boolean = true,
    /** When on, every download uses [defaultFolder] with no type subfolders. */
    val disableCataloguing: Boolean = false,
    val convertTsToMp4: Boolean = true,
)

class SettingsStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("hekza_settings", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private fun read(): AppSettings {
        val storedUri = prefs.getString(KEY_FOLDER_URI, null)
        val storedPath = prefs.getString(KEY_FOLDER_PATH, "/Download") ?: "/Download"
        // Older builds stored "/Download" as app storage; that preset now maps
        // to the public Downloads collection.
        val folder = if (storedUri == null && storedPath in DOWNLOAD_PATHS) {
            FolderRef(FolderRef.MEDIASTORE_URI, storedPath)
        } else {
            FolderRef(storedUri, storedPath)
        }
        return AppSettings(
            defaultFolder = folder,
            segments = prefs.getInt(KEY_SEGMENTS, 8).coerceIn(1, 32),
            wifiOnly = prefs.getBoolean(KEY_WIFI_ONLY, false),
            speedLimitBytesPerSec = prefs.getLong(KEY_SPEED_LIMIT, 0L).coerceAtLeast(0L),
            searchEngine = prefs.getString(KEY_SEARCH_ENGINE, "google") ?: "google",
            adBlock = prefs.getBoolean(KEY_AD_BLOCK, true),
            maxConcurrent = prefs.getInt(KEY_MAX_CONCURRENT, 3).coerceIn(1, 10),
            pauseOnLowBattery = prefs.getBoolean(KEY_PAUSE_LOW_BATTERY, true),
            proxyType = prefs.getString(KEY_PROXY_TYPE, "system") ?: "system",
            proxyHost = prefs.getString(KEY_PROXY_HOST, "").orEmpty(),
            proxyPort = prefs.getInt(KEY_PROXY_PORT, 8080),
            quietHours = prefs.getBoolean(KEY_QUIET_HOURS, false),
            // Older builds stored whole hours; multiply them into minutes.
            quietStart = prefs.getInt(
                KEY_QUIET_START_MIN,
                prefs.getInt(KEY_QUIET_START, 23) * 60,
            ).coerceIn(0, 1439),
            quietEnd = prefs.getInt(
                KEY_QUIET_END_MIN,
                prefs.getInt(KEY_QUIET_END, 7) * 60,
            ).coerceIn(0, 1439),
            closeOnComplete = prefs.getBoolean(KEY_CLOSE_ON_COMPLETE, false),
            allFilesPromptShown = prefs.getBoolean(KEY_ALL_FILES_PROMPT, false),
            convertTsToMp4 = prefs.getBoolean(KEY_CONVERT_TS_MP4, true),
            disableCataloguing = !prefs.getBoolean(KEY_CATALOG_BY_TYPE, true),
            showResumableDot = prefs.getBoolean(KEY_SHOW_RESUMABLE_DOT, true),
        )
    }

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

    fun setSpeedLimit(bytesPerSecond: Long) {
        val clamped = bytesPerSecond.coerceAtLeast(0L)
        prefs.edit().putLong(KEY_SPEED_LIMIT, clamped).apply()
        _settings.update { it.copy(speedLimitBytesPerSec = clamped) }
    }

    fun setSearchEngine(engineId: String) {
        prefs.edit().putString(KEY_SEARCH_ENGINE, engineId).apply()
        _settings.update { it.copy(searchEngine = engineId) }
    }

    fun setAdBlock(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AD_BLOCK, enabled).apply()
        _settings.update { it.copy(adBlock = enabled) }
    }

    fun setPauseOnLowBattery(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PAUSE_LOW_BATTERY, enabled).apply()
        _settings.update { it.copy(pauseOnLowBattery = enabled) }
    }

    fun setProxy(type: String, host: String, port: Int) {
        val clamped = port.coerceIn(1, 65535)
        prefs.edit()
            .putString(KEY_PROXY_TYPE, type)
            .putString(KEY_PROXY_HOST, host.trim())
            .putInt(KEY_PROXY_PORT, clamped)
            .apply()
        _settings.update {
            it.copy(proxyType = type, proxyHost = host.trim(), proxyPort = clamped)
        }
    }

    fun setQuietHours(enabled: Boolean, start: Int, end: Int) {
        prefs.edit()
            .putBoolean(KEY_QUIET_HOURS, enabled)
            .putInt(KEY_QUIET_START_MIN, start.coerceIn(0, 1439))
            .putInt(KEY_QUIET_END_MIN, end.coerceIn(0, 1439))
            .apply()
        _settings.update {
            it.copy(
                quietHours = enabled,
                quietStart = start.coerceIn(0, 1439),
                quietEnd = end.coerceIn(0, 1439),
            )
        }
    }

    /** The first-launch "All files access" dialog is only shown once. */
    fun setAllFilesPromptShown() {
        prefs.edit().putBoolean(KEY_ALL_FILES_PROMPT, true).apply()
        _settings.update { it.copy(allFilesPromptShown = true) }
    }

    fun setCloseOnComplete(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_CLOSE_ON_COMPLETE, enabled).apply()
        _settings.update { it.copy(closeOnComplete = enabled) }
    }

    fun setConvertTsToMp4(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_CONVERT_TS_MP4, enabled).apply()
        _settings.update { it.copy(convertTsToMp4 = enabled) }
    }

    fun setShowResumableDot(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SHOW_RESUMABLE_DOT, enabled).apply()
        _settings.update { it.copy(showResumableDot = enabled) }
    }

    fun setDisableCataloguing(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_CATALOG_BY_TYPE, !enabled).apply()
        _settings.update { it.copy(disableCataloguing = enabled) }
    }

    fun setMaxConcurrent(count: Int) {
        val clamped = count.coerceIn(1, 10)
        prefs.edit().putInt(KEY_MAX_CONCURRENT, clamped).apply()
        _settings.update { it.copy(maxConcurrent = clamped) }
    }

    companion object {
        private const val KEY_FOLDER_URI = "default_folder_uri"
        private const val KEY_FOLDER_PATH = "default_folder_path"
        private const val KEY_SEGMENTS = "segments"
        private const val KEY_WIFI_ONLY = "wifi_only"
        private const val KEY_SPEED_LIMIT = "speed_limit"
        private const val KEY_SEARCH_ENGINE = "search_engine"
        private const val KEY_AD_BLOCK = "ad_block"
        private const val KEY_MAX_CONCURRENT = "max_concurrent"
        private const val KEY_PAUSE_LOW_BATTERY = "pause_low_battery"
        private const val KEY_PROXY_TYPE = "proxy_type"
        private const val KEY_PROXY_HOST = "proxy_host"
        private const val KEY_PROXY_PORT = "proxy_port"
        private const val KEY_QUIET_HOURS = "quiet_hours"
        private const val KEY_QUIET_START = "quiet_start"
        private const val KEY_QUIET_END = "quiet_end"
        private const val KEY_QUIET_START_MIN = "quiet_start_min"
        private const val KEY_QUIET_END_MIN = "quiet_end_min"
        private const val KEY_CLOSE_ON_COMPLETE = "close_on_complete"
        private const val KEY_ALL_FILES_PROMPT = "all_files_prompt"
        private const val KEY_CONVERT_TS_MP4 = "convert_ts_mp4"
        private const val KEY_CATALOG_BY_TYPE = "catalog_by_type"
        private const val KEY_SHOW_RESUMABLE_DOT = "show_resumable_dot"

        private val DOWNLOAD_PATHS = setOf("/Download", "/Download/Media", "/Download/APKs")

        /** Quick destination presets shown in the pickers. */
        val PRESET_FOLDERS = listOf(
            FolderRef(FolderRef.MEDIASTORE_URI, "/Download"),
            FolderRef(FolderRef.MEDIASTORE_URI, "/Download/Media"),
            FolderRef(FolderRef.MEDIASTORE_URI, "/Download/APKs"),
            FolderRef(null, "/Documents"),
        )

        /** Maps a type suggestion into a subfolder of [default], preserving its URI. */
        fun catalogFolder(default: FolderRef, suggestedPath: String): FolderRef {
            val sub = suggestedPath.trim('/').substringAfterLast('/')
            return if (sub in CATALOG_FOLDERS) {
                default.copy(path = default.path.trimEnd('/') + "/$sub")
            } else {
                default
            }
        }

        private val CATALOG_FOLDERS = setOf("APKs", "Media", "Documents")

        /** Maps an auto-suggested path (by file type) to its preset. */
        fun presetFor(path: String): FolderRef =
            PRESET_FOLDERS.firstOrNull { it.path == path } ?: FolderRef(null, path)
    }
}
