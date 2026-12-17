package com.hackneyed.hekza.downloader

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.libtorrent4j.AddTorrentParams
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
        url.startsWith("magnet:?") || url.substringBefore('?').endsWith(".torrent")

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
            val data = URL(url).openStream().use { it.readBytes() }
            val info = TorrentInfo(data)
            session.download(info, saveDir)
            awaitHandle(info.infoHash())
        } ?: throw IOException("Unable to start the torrent")

        try {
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
            val largest = files?.let { storage ->
                (0 until storage.numFiles()).maxByOrNull { storage.fileSize(it) }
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

    private suspend fun awaitHandle(hash: org.libtorrent4j.Sha1Hash): TorrentHandle? {
        repeat(50) {
            session.find(hash)?.let { return it }
            currentCoroutineContext().ensureActive()
            delay(200)
        }
        return null
    }
}
