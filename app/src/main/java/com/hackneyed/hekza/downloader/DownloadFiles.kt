package com.hackneyed.hekza.downloader

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import com.hackneyed.hekza.data.DownloadEntity
import com.hackneyed.hekza.data.FolderRef
import java.io.File
import java.io.IOException
import java.net.URLDecoder

object DownloadFiles {

    /** Prefix for locally cached `blob:` content; the rest is a file path. */
    const val BLOB_CACHE_PREFIX = "blob-cache://"

    fun open(context: Context, download: DownloadEntity): DownloadDestination {
        val fileName = sanitizeFileName(download.fileName)
        val mime = download.mimeType.ifBlank { guessMimeType(fileName) }
        val folderUri = download.folderUri?.let(Uri::parse)

        return when {
            folderUri == null -> openAppStorage(context, download, fileName)
            folderUri.toString().startsWith(FolderRef.MEDIASTORE_URI) ->
                openMediaStore(context, download, fileName, mime)

            else -> openSaf(context, download, folderUri, fileName, mime)
        }
    }

    private fun openAppStorage(
        context: Context,
        download: DownloadEntity,
        fileName: String,
    ): DownloadDestination {
        val base = context.getExternalFilesDir(null) ?: context.filesDir
        val folder = File(base, download.folderPath.trim('/').ifBlank { "Download" })
        if (!folder.exists() && !folder.mkdirs()) {
            throw IOException("Unable to create ${folder.absolutePath}")
        }
        // Only reuse a path we created earlier (stored on the record).
        // Anything else may belong to another app or an earlier download,
        // so reserve a fresh, unique name instead of overwriting it.
        val stored = download.targetUri?.let(::File)
        val file = if (stored != null && stored.exists()) {
            stored
        } else {
            reserveUniqueFile(folder, fileName)
        }
        return DownloadDestination(
            target = FileTarget(file),
            targetUri = file.absolutePath,
            resolvedFileName = file.name,
            fresh = file.length() == 0L,
        )
    }

    /**
     * Public Downloads folder through MediaStore. No storage permission is
     * needed and the file only becomes visible to other apps once the engine
     * calls [publish] after a successful download.
     */
    private fun openMediaStore(
        context: Context,
        download: DownloadEntity,
        fileName: String,
        mime: String,
    ): DownloadDestination {
        val resolver = context.contentResolver
        val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

        var documentUri: Uri? = download.targetUri
            ?.takeIf { it.startsWith(ContentResolver.SCHEME_CONTENT) }
            ?.let(Uri::parse)
        var descriptor: ParcelFileDescriptor? = documentUri?.let {
            runCatching { resolver.openFileDescriptor(it, "rw") }.getOrNull()
        }

        val fresh = descriptor == null
        var resolvedFileName = fileName
        if (descriptor == null) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, mediaStoreRelativePath(download.folderPath))
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val created = resolver.insert(collection, values)
                ?: throw IOException("Unable to create the file in Downloads")
            documentUri = created
            descriptor = resolver.openFileDescriptor(created, "rw")
                ?: throw IOException("Unable to write to Downloads")
            // MediaStore appends " (1)" itself when the name is taken.
            resolvedFileName = queryDisplayName(resolver, created) ?: fileName
        }

        val output = ParcelFileDescriptor.AutoCloseOutputStream(descriptor)
        return DownloadDestination(
            target = SafTarget(descriptor, output.channel),
            targetUri = documentUri.toString(),
            resolvedFileName = resolvedFileName,
            fresh = fresh,
        )
    }

    private fun openSaf(
        context: Context,
        download: DownloadEntity,
        treeUri: Uri,
        fileName: String,
        mime: String,
    ): DownloadDestination {
        val resolver = context.contentResolver
        var documentUri: Uri? = download.targetUri
            ?.takeIf { it.startsWith(ContentResolver.SCHEME_CONTENT) }
            ?.let(Uri::parse)

        var descriptor: ParcelFileDescriptor? = documentUri?.let {
            runCatching { resolver.openFileDescriptor(it, "rw") }.getOrNull()
        }

        val fresh = descriptor == null
        var resolvedFileName = fileName
        if (descriptor == null) {
            val created = createDocument(resolver, treeUri, mime, fileName)
                ?: throw IOException("Unable to create the file in the selected folder")
            documentUri = created
            descriptor = resolver.openFileDescriptor(created, "rw")
                ?: throw IOException("Unable to write to the selected folder")
            // The provider may have renamed the document to avoid a clash.
            resolvedFileName = queryDisplayName(resolver, created) ?: fileName
        }

        val output = ParcelFileDescriptor.AutoCloseOutputStream(descriptor)
        return DownloadDestination(
            target = SafTarget(descriptor, output.channel),
            targetUri = documentUri.toString(),
            resolvedFileName = resolvedFileName,
            fresh = fresh,
        )
    }

    private fun mediaStoreRelativePath(folderPath: String): String {
        val trimmed = folderPath.trim('/').ifBlank { Environment.DIRECTORY_DOWNLOADS }
        val relative = if (trimmed.startsWith(Environment.DIRECTORY_DOWNLOADS)) {
            trimmed
        } else {
            "${Environment.DIRECTORY_DOWNLOADS}/$trimmed"
        }
        return relative.trimEnd('/') + "/"
    }

    /** Makes a finished MediaStore download visible to other apps. */
    fun publish(context: Context, targetUri: String?) {
        val uri = targetUri?.let(Uri::parse) ?: return
        if (uri.authority != MediaStore.AUTHORITY) return
        val values = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
        runCatching { context.contentResolver.update(uri, values, null, null) }
    }

    /** Removes an unfinished MediaStore entry (for example on row delete). */
    fun discard(context: Context, targetUri: String?) {
        val uri = targetUri?.let(Uri::parse) ?: return
        if (uri.authority != MediaStore.AUTHORITY) return
        runCatching { context.contentResolver.delete(uri, null, null) }
    }

    /**
     * Renames (and re-types) a finished destination after the stream was
     * remuxed or kept in its raw container. Returns the new target URI, or
     * null when the provider refused the change.
     */
    fun rename(
        context: Context,
        targetUri: String?,
        newFileName: String,
        mimeType: String,
    ): String? {
        val target = targetUri ?: return null
        val safe = sanitizeFileName(newFileName)
        return runCatching {
            if (target.startsWith(ContentResolver.SCHEME_CONTENT)) {
                val uri = Uri.parse(target)
                if (uri.authority == MediaStore.AUTHORITY) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, safe)
                        if (mimeType.isNotBlank()) {
                            put(MediaStore.Downloads.MIME_TYPE, mimeType)
                        }
                    }
                    if (context.contentResolver.update(uri, values, null, null) > 0) {
                        target
                    } else {
                        null
                    }
                } else {
                    DocumentsContract.renameDocument(context.contentResolver, uri, safe)
                        ?.toString()
                }
            } else {
                val file = File(target)
                val renamed = File(file.parentFile, safe)
                if (file.renameTo(renamed)) renamed.absolutePath else null
            }
        }.getOrNull()
    }

    /** Deletes the stored file/document behind a finished download. */
    fun deleteTarget(context: Context, targetUri: String?) {
        val target = targetUri ?: return
        if (target.startsWith(ContentResolver.SCHEME_CONTENT)) {
            val uri = Uri.parse(target)
            runCatching {
                if (uri.authority == MediaStore.AUTHORITY) {
                    context.contentResolver.delete(uri, null, null)
                } else {
                    DocumentsContract.deleteDocument(context.contentResolver, uri)
                }
            }.onFailure {
                runCatching { context.contentResolver.delete(uri, null, null) }
            }
        } else {
            runCatching { File(target).delete() }
        }
    }

    /**
     * Atomically claims `fileName` (or the next free "name (n).ext") inside
     * [folder] by creating the file. Returns the reserved file.
     */
    internal fun reserveUniqueFile(folder: File, fileName: String): File {
        val stem = fileName.substringBeforeLast('.', fileName)
        val extension = fileName.substringAfterLast('.', "")
        var index = 0
        while (true) {
            val candidateName = when {
                index == 0 -> fileName
                extension.isBlank() -> "$stem ($index)"
                else -> "$stem ($index).$extension"
            }
            val candidate = File(folder, candidateName)
            if (candidate.createNewFile()) return candidate
            index++
        }
    }

    private fun queryDisplayName(resolver: ContentResolver, uri: Uri): String? =
        runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull()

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
            "vtt" -> "text/vtt"
            "srt" -> "application/x-subrip"
            "ass", "ssa" -> "text/x-ssa"
            "ttml" -> "application/ttml+xml"
            else -> "application/octet-stream"
        }
    }
}
