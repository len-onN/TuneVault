package com.personal.tunevault.domain.repository

import com.personal.tunevault.domain.model.DownloadStatus
import com.personal.tunevault.domain.model.DownloadTask
import kotlinx.coroutines.flow.Flow

interface DownloadTaskRepository {
    fun observeTasks(): Flow<List<DownloadTask>>

    fun observeTaskById(taskId: String): Flow<DownloadTask?>

    suspend fun getTaskById(taskId: String): DownloadTask?

    suspend fun getAllTasksSnapshot(): List<DownloadTask>

    suspend fun updateTargetPathPrefix(oldPrefix: String, newPrefix: String): Int

    suspend fun resetTargetPathForPrefix(oldPrefix: String, fallbackPath: String): Int

    suspend fun upsertTask(task: DownloadTask)

    suspend fun updateProgress(
        taskId: String,
        status: DownloadStatus,
        progressPercent: Int,
        errorMessage: String? = null
    )

    suspend fun updateCompleted(taskId: String, rawTempFilePath: String? = null)

    suspend fun deleteTask(taskId: String)

    suspend fun clearCompletedTasks()
}
