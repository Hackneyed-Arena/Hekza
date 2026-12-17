package com.hackneyed.hekza.downloader

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import com.hackneyed.hekza.data.DownloadEntity
import com.hackneyed.hekza.data.DownloadStatus
import com.hackneyed.hekza.data.FolderRef
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.libtorrent4j.AddTorrentParams
import org.libtorrent4j.Priority
import org.libtorrent4j.SessionManager
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.TorrentInfo
import org.libtorrent4j.swig.torrent_flags_t
import java.io.File
import java.io.IOException
import java.net.URL

data class TorrentResult(val totalBytes: Long, val targetPath: String?)

/**
 * Minimal BitTorrent engine for magnet links and .torrent URLs. Existing
 * files are re-checked by libtorrent, so pausing and re-adding a torrent
 * resumes from the pieces already on disk.
 */
class TorrentDownloader(private val context: Context) {

    private val session: SessionManager by lazy {
        SessionManager().apply {
            start()
            startDht()
        }
    }

    fun isTorrentUrl(url: String): Boolean =
        url.startsWith("magnet:?") ||
            url.startsWith(TORRENT_FILE_PREFIX) ||
            url.substringBefore('?').endsWith(".torrent")

    suspend fun download(
        url: String,
        saveDir: File,
        onProgress: suspend (done: Long, total: Long, speed: Long, name: String?) -> Unit,
    ): TorrentResult = withContext(Dispatchers.IO) {
        saveDir.mkdirs()
        val handle = if (url.startsWith("magnet:")) {
            val hash = AddTorrentParams.parseMagnetUri(url).infoHashes.getBest()
            session.download(url, saveDir, torrent_flags_t())
            awaitHandle(hash)
        } else {
            val data = if (url.startsWith(TORRENT_FILE_PREFIX)) {
                File(url.removePrefix(TORRENT_FILE_PREFIX)).readBytes()
            } else {
                URL(url).openStream().use { it.readBytes() }
            }
            val info = TorrentInfo(data)
            session.download(info, saveDir)
            awaitHandle(info.infoHash())
        } ?: throw IOException("Unable to start the torrent")

        try {
            // Magnet links start without metadata; wait for the file list.
            while (!handle.status().hasMetadata()) {
                currentCoroutineContext().ensureActive()
                delay(500)
            }
            val info = handle.torrentFile() ?: throw IOException("Missing torrent metadata")
            val storage = info.files()
            val entries = (0 until storage.numFiles()).map { index ->
                TorrentSelection.FileEntry(
                    index = index,
                    path = storage.filePath(index),
                    size = storage.fileSize(index),
                )
            }
            val selected = TorrentSelection.choose(info.name(), entries)
                ?: throw IOException("Cancelled")
            if (selected.isEmpty()) throw IOException("No files selected")
            handle.prioritizeFiles(
                Array(storage.numFiles()) { index ->
                    if (index in selected) Priority.DEFAULT else Priority.IGNORE
                },
            )

            while (true) {
                currentCoroutineContext().ensureActive()
                val status = handle.status()
                val name = if (status.hasMetadata()) handle.torrentFile()?.name() else null
                onProgress(
                    status.totalDone(),
                    status.totalWanted(),
                    status.downloadRate().toLong(),
                    name,
                )
                if (status.isSeeding() || status.isFinished()) break
                delay(1_000)
            }

            val files = handle.torrentFile()?.files()
            val largest = files?.let { fileStorage ->
                (0 until fileStorage.numFiles()).maxByOrNull { fileStorage.fileSize(it) }
            }
            TorrentResult(
                totalBytes = handle.status().totalWanted(),
                targetPath = largest?.let { files?.filePath(it, saveDir.absolutePath) },
            )
        } finally {
            runCatching {
                handle.pause()
                session.remove(handle)
            }
        }
    }

    /**
     * A real filesystem path for [folder] when libtorrent can write to it
     * directly: always for app storage, and for Downloads/SAF folder picks
     * once the user granted "All files access". Null means stage + copy.
     */
    fun directSaveDir(folder: FolderRef): File? {
        val dir = when {
            folder.uri == null -> File(
                context.getExternalFilesDir(null) ?: context.filesDir,
                folder.path.trim('/'),
            )

            folder.isMediaStore -> {
                if (!Environment.isExternalStorageManager()) return null
                File(Environment.getExternalStorageDirectory(), folder.path.trim('/'))
            }

            else -> {
                if (!Environment.isExternalStorageManager()) return null
                treeUriToFile(Uri.parse(folder.uri)) ?: return null
            }
        }
        return runCatching { if (dir.exists() || dir.mkdirs()) dir else null }.getOrNull()
    }

    /** Maps a SAF tree URI (primary or SD-card volume) to a real path. */
    private fun treeUriToFile(tree: Uri): File? {
        val documentId = runCatching { DocumentsContract.getTreeDocumentId(tree) }
            .getOrNull() ?: return null
        val volume = documentId.substringBefore(':', "")
        val relative = documentId.substringAfter(':', "")
        val root = when {
            volume == "primary" -> Environment.getExternalStorageDirectory()
            volume.matches(Regex("[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}")) -> File("/storage/$volume")
            else -> return null
        }
        return File(root, relative)
    }

    /**
     * Copies the finished files into the configured download folder (system
     * Downloads, a SAF tree or app storage) and removes the torrent copies.
     * Returns the destination of the largest file.
     */
    fun copyToFolder(saveDir: File, folder: FolderRef): String? {
        val files = saveDir.walkTopDown()
            .filter { it.isFile }
            .sortedByDescending { it.length() }
            .toList()
        var mainTarget: String? = null
        files.forEach { source ->
            val relative = source.relativeTo(saveDir)
            val parent = relative.parentFile?.path?.replace(File.separatorChar, '/').orEmpty()
            val targetFolder = if (folder.isMediaStore && parent.isNotBlank()) {
                folder.path.trimEnd('/') + "/" + parent
            } else {
                folder.path
            }
            val entity = DownloadEntity(
                url = "torrent://${relative.name}",
                fileName = DownloadFiles.sanitizeFileName(relative.name),
                mimeType = DownloadFiles.guessMimeType(relative.name),
                folderUri = folder.uri,
                folderPath = targetFolder,
                totalBytes = source.length(),
                status = DownloadStatus.ACTIVE.name,
            )
            val copied = runCatching {
                val destination = DownloadFiles.open(context, entity)
                destination.target.use { target ->
                    source.inputStream().use { input ->
                        val buffer = ByteArray(64 * 1024)
                        var offset = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            target.writeAt(offset, buffer, read)
                            offset += read
                        }
                    }
                    target.flush()
                }
                DownloadFiles.publish(context, destination.targetUri)
                destination.targetUri
            }.getOrNull()
            if (copied != null) {
                if (mainTarget == null) mainTarget = copied
                source.delete()
            }
        }
        return mainTarget
    }

    companion object {
        /** Marks a URL that is a locally stored .torrent file. */
        const val TORRENT_FILE_PREFIX = "torrent-file://"
    }

    private suspend fun awaitHandle(hash: org.libtorrent4j.Sha1Hash): TorrentHandle? {
        repeat(50) {
            session.find(hash)?.let { return it }
            currentCoroutineContext().ensureActive()
            delay(200)
        }
        return null
    }
}
