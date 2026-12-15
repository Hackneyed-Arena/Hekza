package com.hackneyed.hekza.downloader

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.webkit.MimeTypeMap
import com.hackneyed.hekza.data.DownloadEntity
import java.io.File
import java.io.IOException
import java.net.URLDecoder

object DownloadFiles {

    fun open(context: Context, download: DownloadEntity): DownloadDestination {
        val fileName = sanitizeFileName(download.fileName)
        val mime = download.mimeType.ifBlank { guessMimeType(fileName) }

        val treeUri = download.folderUri?.let(Uri::parse)
        if (treeUri == null) {
            val base = context.getExternalFilesDir(null) ?: context.filesDir
            val folder = File(base, download.folderPath.trim('/').ifBlank { "Download" })
            if (!folder.exists() && !folder.mkdirs()) {
                throw IOException("Unable to create ${folder.absolutePath}")
            }
            val file = File(folder, fileName)
            val fresh = !file.exists() || file.length() == 0L
            return DownloadDestination(
                target = FileTarget(file),
                targetUri = file.absolutePath,
                fresh = fresh,
            )
        }

        val resolver = context.contentResolver
        var documentUri: Uri? = download.targetUri
            ?.takeIf { it.startsWith(ContentResolver.SCHEME_CONTENT) }
            ?.let(Uri::parse)

        var descriptor: ParcelFileDescriptor? = documentUri?.let {
            runCatching { resolver.openFileDescriptor(it, "rw") }.getOrNull()
        }

        val fresh = descriptor == null
        if (descriptor == null) {
            documentUri = createDocument(resolver, treeUri, mime, fileName)
                ?: throw IOException("Unable to create the file in the selected folder")
            descriptor = resolver.openFileDescriptor(documentUri, "rw")
                ?: throw IOException("Unable to write to the selected folder")
        }

        val output = ParcelFileDescriptor.AutoCloseOutputStream(descriptor)
        return DownloadDestination(
            target = SafTarget(descriptor, output.channel),
            targetUri = documentUri.toString(),
            fresh = fresh,
        )
    }

    private fun createDocument(
        resolver: ContentResolver,
        treeUri: Uri,
        mime: String,
        fileName: String,
    ): Uri? {
        val treeDocumentId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
        val parent = if (treeDocumentId != null) {
            DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocumentId)
        } else {
            treeUri
        }
        return runCatching {
            DocumentsContract.createDocument(resolver, parent, mime, fileName)
        }.getOrNull()
    }

    fun sanitizeFileName(raw: String): String {
        val cleaned = raw
            .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
            .trim()
            .trim('.')
        return cleaned.ifBlank { "download_${System.currentTimeMillis()}" }.take(180)
    }

    fun fileNameFromUrl(url: String): String {
        val withoutQuery = url.substringBefore('?').substringBefore('#').trimEnd('/')
        val last = withoutQuery.substringAfterLast('/')
        val decoded = runCatching { URLDecoder.decode(last, "UTF-8") }.getOrDefault(last)
        return sanitizeFileName(decoded.ifBlank { "download" })
    }

    fun parseContentDisposition(header: String?): String? {
        if (header.isNullOrBlank()) return null
        val utf8 = Regex("filename\\*\\s*=\\s*UTF-8''([^;]+)", RegexOption.IGNORE_CASE)
            .find(header)?.groupValues?.get(1)
        if (!utf8.isNullOrBlank()) {
            return runCatching { URLDecoder.decode(utf8.trim(), "UTF-8") }.getOrNull()
        }
        return Regex("filename\\s*=\\s*\"?([^\";]+)\"?", RegexOption.IGNORE_CASE)
            .find(header)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }
    }

    fun guessMimeType(fileName: String): String {
        val extension = fileName.substringAfterLast('.', "").lowercase()
        val fromMap = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
        if (fromMap != null) return fromMap
        return when (extension) {
            "m3u8" -> "application/vnd.apple.mpegurl"
            "mpd" -> "application/dash+xml"
            "mkv" -> "video/x-matroska"
            "flac" -> "audio/flac"
            "iso" -> "application/x-iso9660-image"
            "apk" -> "application/vnd.android.package-archive"
            "tar" -> "application/x-tar"
            "7z" -> "application/x-7z-compressed"
            "rar" -> "application/vnd.rar"
            "m4a" -> "audio/mp4"
            else -> "application/octet-stream"
        }
    }
}
