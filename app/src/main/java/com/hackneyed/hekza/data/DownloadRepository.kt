package com.hackneyed.hekza.data

import kotlinx.coroutines.flow.Flow

/**
 * Thin persistence facade over [DownloadDao]. The download engine and the UI
 * both go through this so every state transition is written in one place.
 */
class DownloadRepository(private val dao: DownloadDao) {

    fun observeAll(): Flow<List<DownloadEntity>> = dao.observeAll()

    fun observeRunning(): Flow<List<DownloadEntity>> = dao.observeRunning()

    suspend fun get(id: Long): DownloadEntity? = dao.getById(id)

    suspend fun getRunning(): List<DownloadEntity> = dao.getRunning()

    suspend fun getUnfinished(): List<DownloadEntity> = dao.getUnfinished()

    suspend fun insert(download: DownloadEntity): Long = dao.insert(download)

    suspend fun countByNameAndFolder(fileName: String, folderPath: String): Int =
        dao.countByNameAndFolder(fileName, folderPath)

    suspend fun update(download: DownloadEntity) =
        dao.update(download.copy(updatedAt = System.currentTimeMillis()))

    suspend fun delete(id: Long) = dao.deleteById(id)

    suspend fun setStatus(id: Long, status: DownloadStatus, error: String? = null) =
        dao.setStatus(id, status.name, error, System.currentTimeMillis())

    suspend fun setStatusIfRunning(id: Long, status: DownloadStatus, error: String? = null) =
        dao.setStatusIfRunning(id, status.name, error, System.currentTimeMillis())

    suspend fun activate(id: Long) = dao.activate(id, System.currentTimeMillis())

    suspend fun updateProgress(
        id: Long,
        downloadedBytes: Long,
        totalBytes: Long,
        speedBytesPerSec: Long,
        segmentState: String,
    ) = dao.updateProgress(
        id = id,
        done = downloadedBytes,
        total = totalBytes,
        speed = speedBytesPerSec,
        segments = segmentState,
        now = System.currentTimeMillis(),
    )

    suspend fun markCompleted(id: Long, totalBytes: Long) =
        dao.markCompleted(id, totalBytes, System.currentTimeMillis())

    suspend fun setTarget(id: Long, targetUri: String, fileName: String) =
        dao.setTarget(id, targetUri, fileName, System.currentTimeMillis())
}
