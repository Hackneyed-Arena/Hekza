package com.hackneyed.hekza.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.ui.graphics.vector.ImageVector

/** Icon + friendly metadata for a file, derived from its extension or MIME. */
data class FileVisual(
    val icon: ImageVector,
    val kindLabel: String,
    val suggestedFolder: String,
)

fun fileVisualFor(fileName: String?, mimeType: String?): FileVisual {
    val extension = fileName
        ?.substringAfterLast('.', "")
        ?.lowercase()
        ?.takeIf { it.isNotBlank() }
        ?: mimeToExtension(mimeType)

    return when (extension) {
        "apk", "apks", "xapk" -> FileVisual(Icons.Rounded.Android, "APK", "/Download/APKs")
        "zip", "tar", "gz", "7z", "rar", "iso" -> FileVisual(Icons.Rounded.FolderZip, "Archive", "/Download")
        "mp4", "m4v", "mkv", "webm", "mov", "m3u8", "mpd", "ts" ->
            FileVisual(Icons.Rounded.Movie, "Video", "/Download/Media")

        "mp3", "m4a", "flac", "wav", "ogg", "opus" ->
            FileVisual(Icons.Rounded.AudioFile, "Audio", "/Download/Media")

        "vtt", "srt", "ass", "ssa", "ttml" ->
            FileVisual(Icons.Rounded.Subtitles, "Subtitle", "/Download/Media")

        "pdf" -> FileVisual(Icons.Rounded.PictureAsPdf, "PDF", "/Documents")
        "jpg", "jpeg", "png", "webp", "gif", "svg" -> FileVisual(Icons.Rounded.Image, "Image", "/Download")
        "doc", "docx", "txt", "md", "epub" -> FileVisual(Icons.Rounded.Description, "Document", "/Documents")
        else -> FileVisual(Icons.Rounded.InsertDriveFile, "File", "/Download")
    }
}

private fun mimeToExtension(mimeType: String?): String = when {
    mimeType == null -> ""
    mimeType.startsWith("video/") -> "mp4"
    mimeType.startsWith("audio/") -> "mp3"
    mimeType.startsWith("image/") -> "png"
    mimeType == "application/vnd.android.package-archive" -> "apk"
    mimeType == "application/pdf" -> "pdf"
    mimeType.contains("zip") -> "zip"
    mimeType.contains("mpegurl") -> "m3u8"
    mimeType.contains("dash") -> "mpd"
    mimeType.contains("vtt") -> "vtt"
    mimeType.contains("subrip") -> "srt"
    mimeType.contains("ssa") -> "ass"
    mimeType.contains("ttml") -> "ttml"
    else -> ""
}
