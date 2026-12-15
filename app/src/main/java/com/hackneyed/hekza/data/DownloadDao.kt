package com.hackneyed.hekza.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadDao {
    @Query("SELECT * FROM downloads ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE status IN ('QUEUED','ACTIVE') ORDER BY createdAt DESC")
    fun observeRunning(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE id = :id")
    suspend fun getById(id: Long): DownloadEntity?

    @Query("SELECT * FROM downloads WHERE status IN ('QUEUED','ACTIVE')")
    suspend fun getRunning(): List<DownloadEntity>

    @Query("SELECT * FROM downloads WHERE status IN ('QUEUED','ACTIVE','PAUSED')")
    suspend fun getUnfinished(): List<DownloadEntity>

    @Query("SELECT COUNT(*) FROM downloads WHERE fileName = :fileName AND folderPath = :folderPath")
    suspend fun countByNameAndFolder(fileName: String, folderPath: String): Int

    @Insert
    suspend fun insert(entity: DownloadEntity): Long

    @Update
    suspend fun update(entity: DownloadEntity)

    @Query(
        "UPDATE downloads SET status = :status, speedBytesPerSec = 0, " +
            "errorMessage = :error, updatedAt = :now WHERE id = :id",
    )
    suspend fun setStatus(id: Long, status: String, error: String?, now: Long)

    @Query(
        "UPDATE downloads SET status = :status, speedBytesPerSec = 0, " +
            "errorMessage = :error, updatedAt = :now WHERE id = :id AND status IN ('QUEUED','ACTIVE')",
    )
    suspend fun setStatusIfRunning(id: Long, status: String, error: String?, now: Long)

    @Query(
        "UPDATE downloads SET status = 'ACTIVE', errorMessage = NULL, updatedAt = :now " +
            "WHERE id = :id AND status != 'COMPLETED'",
    )
    suspend fun activate(id: Long, now: Long)

    @Query(
        "UPDATE downloads SET downloadedBytes = :done, totalBytes = :total, speedBytesPerSec = :speed, " +
            "segmentState = :segments, updatedAt = :now WHERE id = :id",
    )
    suspend fun updateProgress(
        id: Long,
        done: Long,
        total: Long,
        speed: Long,
        segments: String,
        now: Long,
    )

    @Query(
        "UPDATE downloads SET status = 'COMPLETED', downloadedBytes = :total, totalBytes = :total, " +
            "speedBytesPerSec = 0, errorMessage = NULL, segmentState = '', updatedAt = :now WHERE id = :id",
    )
    suspend fun markCompleted(id: Long, total: Long, now: Long)

    @Query("UPDATE downloads SET targetUri = :targetUri, fileName = :fileName, updatedAt = :now WHERE id = :id")
    suspend fun setTarget(id: Long, targetUri: String, fileName: String, now: Long)

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun deleteById(id: Long)
}
