package com.hackneyed.hekza.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class DownloadStatus {
    QUEUED,
    ACTIVE,
    PAUSED,
    COMPLETED,
    FAILED,
}

/**
 * A single download, persisted by Room.
 *
 * [folderUri] is null for the built-in presets (written under the app's
 * external files directory) and a Storage Access Framework tree URI when the
 * user picked a folder with [android.content.Intent.ACTION_OPEN_DOCUMENT_TREE].
 * [folderPath] is the human readable path shown in the UI.
 */
@Entity(
    tableName = "downloads",
    indices = [Index("status"), Index("createdAt")],
)
data class DownloadEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val url: String,
    val fileName: String,
    val mimeType: String = "",
    val folderUri: String? = null,
    val folderPath: String = "/Download",
    /** Concrete document/file URI once the destination has been created. */
    val targetUri: String? = null,
    val totalBytes: Long = 0L,
    val downloadedBytes: Long = 0L,
    val status: String = DownloadStatus.QUEUED.name,
    val speedBytesPerSec: Long = 0L,
    val segmentCount: Int = 8,
    /** Serialized per-segment progress: "start:end:done;start:end:done". */
    val segmentState: String = "",
    /** ETag or Last-Modified captured at start, to detect a changed remote file. */
    val remoteValidator: String? = null,
    /** JSON map of browser session headers (Referer, Origin, UA, Cookie). */
    val requestHeaders: String = "",
    /** Whether the server accepted Range requests for this download. */
    val supportsRanges: Boolean = false,
    /** Page the link was captured from, used to refresh expired links. */
    val sourcePageUrl: String? = null,
    val errorMessage: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
) {
    val statusEnum: DownloadStatus
        get() = runCatching { DownloadStatus.valueOf(status) }.getOrDefault(DownloadStatus.QUEUED)

    val isFinished: Boolean
        get() = statusEnum == DownloadStatus.COMPLETED

    val progress: Float
        get() = if (totalBytes <= 0L) 0f else (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
}
