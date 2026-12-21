package com.personal.tunevault.data.local.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.personal.tunevault.data.local.db.entity.DownloadTaskEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadTaskDao {

    @Query("SELECT * FROM download_tasks ORDER BY createdAtEpochMs DESC, id ASC")
    fun observeTasks(): Flow<List<DownloadTaskEntity>>

    @Query("SELECT * FROM download_tasks WHERE id = :taskId LIMIT 1")
    fun observeTaskById(taskId: String): Flow<DownloadTaskEntity?>

    @Query("SELECT * FROM download_tasks WHERE id = :taskId LIMIT 1")
    suspend fun getTaskById(taskId: String): DownloadTaskEntity?

    @Upsert
    suspend fun upsertTask(entity: DownloadTaskEntity)

    @Query(
        """
        UPDATE download_tasks
        SET status = :status,
            progressPercent = :progressPercent,
            errorMessage = :errorMessage
        WHERE id = :taskId
        """
    )
    suspend fun updateProgress(
        taskId: String,
        status: String,
        progressPercent: Int,
        errorMessage: String?
    )

    @Query(
        """
        UPDATE download_tasks
        SET status = :status,
            progressPercent = 100,
            rawTempFilePath = :rawTempFilePath,
            errorMessage = NULL
        WHERE id = :taskId
        """
    )
    suspend fun updateCompleted(
        taskId: String,
        status: String,
        rawTempFilePath: String?
    )

    @Query("DELETE FROM download_tasks WHERE id = :taskId")
    suspend fun deleteTask(taskId: String)

    @Query("DELETE FROM download_tasks WHERE status = :status")
    suspend fun deleteByStatus(status: String)
}
