package com.personal.tunevault.domain.repository

import com.personal.tunevault.domain.model.DownloadStatus
import com.personal.tunevault.domain.model.DownloadTask
import kotlinx.coroutines.flow.Flow

interface DownloadTaskRepository {
    fun observeTasks(): Flow<List<DownloadTask>>

    fun observeTaskById(taskId: String): Flow<DownloadTask?>

    suspend fun getTaskById(taskId: String): DownloadTask?

    suspend fun getAllTasksSnapshot(): List<DownloadTask>

    suspend fun getNextQueuedTask(): DownloadTask? = getAllTasksSnapshot()
        .filter { it.status == DownloadStatus.QUEUED }
        .sortedWith(
            compareBy<DownloadTask> { it.createdAtEpochMs }
                .thenBy { it.trackNumber ?: Int.MAX_VALUE }
                .thenBy { it.id }
        )
        .firstOrNull()

    suspend fun getTasksByBatchId(batchId: String): List<DownloadTask> = getAllTasksSnapshot()
        .filter { it.batchId == batchId }
        .sortedWith(
            compareBy<DownloadTask> { it.trackNumber ?: Int.MAX_VALUE }
                .thenBy { it.createdAtEpochMs }
                .thenBy { it.id }
        )

    suspend fun updateTargetPathPrefix(oldPrefix: String, newPrefix: String): Int

    suspend fun resetTargetPathForPrefix(oldPrefix: String, fallbackPath: String): Int

    suspend fun upsertTask(task: DownloadTask)

    suspend fun upsertTasks(tasks: List<DownloadTask>) {
        tasks.forEach { upsertTask(it) }
    }

    suspend fun updateProgress(
        taskId: String,
        status: DownloadStatus,
        progressPercent: Int,
        errorMessage: String? = null
    )

    suspend fun updateCompleted(taskId: String, rawTempFilePath: String? = null)

    suspend fun cancelBatch(batchId: String): List<String> {
        val activeIds = getTasksByBatchId(batchId)
            .filterNot { it.isTerminal }
            .map { it.id }
        activeIds.forEach { taskId ->
            val current = getTaskById(taskId)
            updateProgress(
                taskId = taskId,
                status = DownloadStatus.CANCELLED,
                progressPercent = current?.progressPercent ?: 0,
                errorMessage = null
            )
        }
        return activeIds
    }

    suspend fun retryFailedTasksInBatch(batchId: String): Int {
        val failed = getTasksByBatchId(batchId)
            .filter { it.status == DownloadStatus.FAILED }
        failed.forEach { task ->
            updateProgress(
                taskId = task.id,
                status = DownloadStatus.QUEUED,
                progressPercent = 0,
                errorMessage = null
            )
        }
        return failed.size
    }

    suspend fun deleteBatch(batchId: String) {
        getTasksByBatchId(batchId).forEach { task -> deleteTask(task.id) }
    }

    suspend fun deleteTask(taskId: String)

    suspend fun clearCompletedTasks()
}
