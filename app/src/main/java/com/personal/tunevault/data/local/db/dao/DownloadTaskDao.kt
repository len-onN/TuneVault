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

    @Query("SELECT * FROM download_tasks ORDER BY createdAtEpochMs DESC, id ASC")
    suspend fun getAllTasks(): List<DownloadTaskEntity>

    @Query("SELECT * FROM download_tasks WHERE id = :taskId LIMIT 1")
    fun observeTaskById(taskId: String): Flow<DownloadTaskEntity?>

    @Query("SELECT * FROM download_tasks WHERE id = :taskId LIMIT 1")
    suspend fun getTaskById(taskId: String): DownloadTaskEntity?

    @Query(
        """
        SELECT * FROM download_tasks
        WHERE status = :queuedStatus
        ORDER BY createdAtEpochMs ASC,
                 COALESCE(trackNumber, 2147483647) ASC,
                 id ASC
        LIMIT 1
        """
    )
    suspend fun getNextQueuedTask(queuedStatus: String): DownloadTaskEntity?

    @Query(
        """
        SELECT * FROM download_tasks
        WHERE batchId = :batchId
        ORDER BY COALESCE(trackNumber, 2147483647) ASC,
                 createdAtEpochMs ASC,
                 id ASC
        """
    )
    suspend fun getTasksByBatchId(batchId: String): List<DownloadTaskEntity>

    @Query(
        """
        UPDATE download_tasks
        SET targetRelativePath = CASE
            WHEN targetRelativePath = :oldPrefix THEN :newPrefix
            WHEN :newPrefix = '' THEN SUBSTR(targetRelativePath, LENGTH(:oldPrefix) + 2)
            ELSE :newPrefix || '/' || SUBSTR(targetRelativePath, LENGTH(:oldPrefix) + 2)
        END
        WHERE targetRelativePath = :oldPrefix
           OR targetRelativePath LIKE :escapedOldPrefix || '/%' ESCAPE '\'
        """
    )
    suspend fun updateTargetPathPrefix(
        oldPrefix: String,
        escapedOldPrefix: String,
        newPrefix: String
    ): Int

    @Query(
        """
        UPDATE download_tasks
        SET targetRelativePath = :fallbackPath
        WHERE targetRelativePath = :oldPrefix
           OR targetRelativePath LIKE :escapedOldPrefix || '/%' ESCAPE '\'
        """
    )
    suspend fun resetTargetPathForPrefix(
        oldPrefix: String,
        escapedOldPrefix: String,
        fallbackPath: String
    ): Int

    @Upsert
    suspend fun upsertTask(entity: DownloadTaskEntity)

    @Upsert
    suspend fun upsertTasks(entities: List<DownloadTaskEntity>)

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

    @Query(
        """
        UPDATE download_tasks
        SET status = :cancelledStatus,
            errorMessage = NULL
        WHERE batchId = :batchId
          AND status NOT IN (:terminalStatuses)
        """
    )
    suspend fun cancelActiveTasksInBatch(
        batchId: String,
        cancelledStatus: String,
        terminalStatuses: List<String>
    ): Int

    @Query(
        """
        UPDATE download_tasks
        SET status = :queuedStatus,
            progressPercent = 0,
            errorMessage = NULL
        WHERE batchId = :batchId
          AND status = :failedStatus
        """
    )
    suspend fun retryFailedTasksInBatch(
        batchId: String,
        failedStatus: String,
        queuedStatus: String
    ): Int

    @Query("DELETE FROM download_tasks WHERE batchId = :batchId")
    suspend fun deleteByBatchId(batchId: String)

    @Query("DELETE FROM download_tasks WHERE id = :taskId")
    suspend fun deleteTask(taskId: String)

    @Query("DELETE FROM download_tasks WHERE status = :status")
    suspend fun deleteByStatus(status: String)
}
