package com.hackneyed.hekza.downloader

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Bridge between the torrent engine and the file-selection dialog: the
 * download coroutine publishes a request and suspends until the UI answers.
 */
object TorrentSelection {
    data class FileEntry(val index: Int, val path: String, val size: Long)
    data class Request(val name: String, val files: List<FileEntry>)

    var pending by mutableStateOf<Request?>(null)
        private set

    private var answer: CompletableDeferred<Set<Int>?>? = null

    /** Suspends until the user confirms (returns selected indexes) or cancels (null). */
    suspend fun choose(name: String, files: List<FileEntry>): Set<Int>? {
        val deferred = CompletableDeferred<Set<Int>?>()
        answer = deferred
        withContext(Dispatchers.Main.immediate) { pending = Request(name, files) }
        return try {
            deferred.await()
        } finally {
            withContext(Dispatchers.Main.immediate) { pending = null }
            answer = null
        }
    }

    fun resolve(selected: Set<Int>?) {
        answer?.complete(selected)
    }
}
