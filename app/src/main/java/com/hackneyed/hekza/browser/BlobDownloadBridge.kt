package com.hackneyed.hekza.browser

import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.MimeTypeMap
import com.hackneyed.hekza.downloader.DownloadFiles
import java.io.File
import java.io.FileOutputStream

/**
 * Receives `blob:` downloads from the page itself (blob URLs cannot be
 * fetched from outside the JS context). The injected script reads the blob in
 * slices and streams base64 chunks here; the finished file joins the normal
 * sniffer -> confirmation -> download pipeline through `blob-cache://<path>`.
 *
 * Exposed to pages as `HekzaBlob`, so every method is defensive: names are
 * sanitized, writes are capped and everything lands in a dedicated cache dir.
 */
class BlobDownloadBridge(
    cacheRoot: File,
    private val onBlobReady: (url: String, fileName: String, mimeType: String, size: Long) -> Unit,
    private val onFailed: (blobUrl: String, fileName: String, mimeType: String) -> Unit =
        { _, _, _ -> },
) {
    private val directory = File(cacheRoot, "blobs").apply { mkdirs() }
    private val mainHandler = Handler(Looper.getMainLooper())

    private var output: FileOutputStream? = null
    private var file: File? = null
    private var name: String = "download.bin"
    private var mime: String = "application/octet-stream"
    private var blobUrl: String = ""
    private var bytesWritten: Long = 0L

    init {
        // Old leftovers from a killed process (pending downloads keep their
        // file, so only prune clearly stale ones).
        val cutoff = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
        directory.listFiles()?.forEach { candidate ->
            if (candidate.lastModified() < cutoff) candidate.delete()
        }
    }

    @JavascriptInterface
    fun start(fileName: String, mimeType: String, blobUrl: String) {
        synchronized(this) {
            discardLocked()
            this.blobUrl = blobUrl
            val sanitized = DownloadFiles.sanitizeFileName(fileName)
            name = if (sanitized.contains('.')) {
                sanitized
            } else {
                val extension = MimeTypeMap.getSingleton()
                    .getExtensionFromMimeType(mimeType)
                if (extension.isNullOrBlank()) sanitized else "$sanitized.$extension"
            }
            mime = mimeType.ifBlank { "application/octet-stream" }
            val target = File(directory, "blob_${System.currentTimeMillis()}.bin")
            file = target
            output = FileOutputStream(target)
            bytesWritten = 0L
        }
    }

    @JavascriptInterface
    fun append(base64Chunk: String) {
        synchronized(this) {
            val stream = output ?: return
            if (bytesWritten >= MAX_BYTES) {
                discardLocked()
                return
            }
            val data = runCatching { Base64.decode(base64Chunk, Base64.DEFAULT) }.getOrNull()
                ?: return
            if (bytesWritten + data.size > MAX_BYTES) {
                discardLocked()
                return
            }
            runCatching {
                stream.write(data)
                bytesWritten += data.size
            }
        }
    }

    @JavascriptInterface
    fun finish() {
        val result: Triple<File, String, String>? = synchronized(this) {
            runCatching { output?.flush() }
            runCatching { output?.close() }
            output = null
            val finished = file ?: return
            file = null
            Triple(finished, name, mime)
        }
        if (result != null) {
            val (finished, fileName, mimeType) = result
            mainHandler.post {
                onBlobReady(
                    "${DownloadFiles.BLOB_CACHE_PREFIX}${finished.absolutePath}",
                    fileName,
                    mimeType,
                    finished.length(),
                )
            }
        }
    }

    @JavascriptInterface
    fun fail(message: String) {
        val failed = synchronized(this) {
            val current = if (file != null) Triple(blobUrl, name, mime) else null
            discardLocked()
            current
        }
        if (failed != null) {
            mainHandler.post { onFailed(failed.first, failed.second, failed.third) }
        }
    }

    fun discard() {
        synchronized(this) { discardLocked() }
    }

    private fun discardLocked() {
        runCatching { output?.close() }
        output = null
        file?.delete()
        file = null
        blobUrl = ""
        bytesWritten = 0L
    }

    companion object {
        const val JS_NAME = "HekzaBlob"
        private const val MAX_BYTES = 512L * 1024 * 1024
    }
}
