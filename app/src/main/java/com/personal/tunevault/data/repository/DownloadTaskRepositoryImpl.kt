package com.personal.tunevault.data.repository

import com.personal.tunevault.data.local.db.dao.DownloadTaskDao
import com.personal.tunevault.data.local.db.entity.DownloadTaskEntity
import com.personal.tunevault.data.local.db.mapper.escapeSqlLike
import com.personal.tunevault.data.local.db.mapper.normalizeRelativePath
import com.personal.tunevault.data.local.db.mapper.toDomain
import com.personal.tunevault.data.local.db.mapper.toEntity
import com.personal.tunevault.domain.model.DownloadStatus
import com.personal.tunevault.domain.model.DownloadTask
import com.personal.tunevault.domain.repository.DownloadTaskRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

@Singleton
class DownloadTaskRepositoryImpl @Inject constructor(
    private val downloadTaskDao: DownloadTaskDao
) : DownloadTaskRepository {

    override fun observeTasks(): Flow<List<DownloadTask>> =
        downloadTaskDao.observeTasks().map { rows -> rows.map(DownloadTaskEntity::toDomain) }

    override fun observeTaskById(taskId: String): Flow<DownloadTask?> =
        downloadTaskDao.observeTaskById(taskId).map { it?.toDomain() }

    override suspend fun getTaskById(taskId: String): DownloadTask? =
        downloadTaskDao.getTaskById(taskId)?.toDomain()

    override suspend fun getAllTasksSnapshot(): List<DownloadTask> =
        downloadTaskDao.getAllTasks().map(DownloadTaskEntity::toDomain)

    override suspend fun getNextQueuedTask(): DownloadTask? =
        downloadTaskDao.getNextQueuedTask(DownloadStatus.QUEUED.name)?.toDomain()

    override suspend fun getTasksByBatchId(batchId: String): List<DownloadTask> =
        downloadTaskDao.getTasksByBatchId(batchId).map(DownloadTaskEntity::toDomain)

    override suspend fun updateTargetPathPrefix(oldPrefix: String, newPrefix: String): Int {
        val normalizedOld = normalizeRelativePath(oldPrefix)
        if (normalizedOld.isEmpty()) return 0
        val normalizedNew = normalizeRelativePath(newPrefix)
        return downloadTaskDao.updateTargetPathPrefix(
            oldPrefix = normalizedOld,
            escapedOldPrefix = escapeSqlLike(normalizedOld),
            newPrefix = normalizedNew
        )
    }

    override suspend fun resetTargetPathForPrefix(oldPrefix: String, fallbackPath: String): Int {
        val normalizedOld = normalizeRelativePath(oldPrefix)
        if (normalizedOld.isEmpty()) return 0
        return downloadTaskDao.resetTargetPathForPrefix(
            oldPrefix = normalizedOld,
            escapedOldPrefix = escapeSqlLike(normalizedOld),
            fallbackPath = normalizeRelativePath(fallbackPath)
        )
    }

    override suspend fun upsertTask(task: DownloadTask) {
        downloadTaskDao.upsertTask(task.toEntity())
    }

    override suspend fun upsertTasks(tasks: List<DownloadTask>) {
        if (tasks.isEmpty()) return
        downloadTaskDao.upsertTasks(tasks.map(DownloadTask::toEntity))
    }

    override suspend fun updateProgress(
        taskId: String,
        status: DownloadStatus,
        progressPercent: Int,
        errorMessage: String?
    ) {
        downloadTaskDao.updateProgress(
            taskId = taskId,
            status = status.name,
            progressPercent = progressPercent.coerceIn(0, 100),
            errorMessage = errorMessage
        )
    }

    override suspend fun updateCompleted(taskId: String, rawTempFilePath: String?) {
        downloadTaskDao.updateCompleted(
            taskId = taskId,
            status = DownloadStatus.COMPLETED.name,
            rawTempFilePath = rawTempFilePath
        )
    }

    override suspend fun cancelBatch(batchId: String): List<String> {
        val activeIds = downloadTaskDao.getTasksByBatchId(batchId)
            .map(DownloadTaskEntity::toDomain)
            .filterNot { it.isTerminal }
            .map { it.id }
        if (activeIds.isEmpty()) return emptyList()
        downloadTaskDao.cancelActiveTasksInBatch(
            batchId = batchId,
            cancelledStatus = DownloadStatus.CANCELLED.name,
            terminalStatuses = listOf(
                DownloadStatus.COMPLETED.name,
                DownloadStatus.FAILED.name,
                DownloadStatus.CANCELLED.name
            )
        )
        return activeIds
    }

    override suspend fun retryFailedTasksInBatch(batchId: String): Int =
        downloadTaskDao.retryFailedTasksInBatch(
            batchId = batchId,
            failedStatus = DownloadStatus.FAILED.name,
            queuedStatus = DownloadStatus.QUEUED.name
        )

    override suspend fun deleteBatch(batchId: String) {
        downloadTaskDao.deleteByBatchId(batchId)
    }

    override suspend fun deleteTask(taskId: String) {
        downloadTaskDao.deleteTask(taskId)
    }

    override suspend fun clearCompletedTasks() {
        downloadTaskDao.deleteByStatus(DownloadStatus.COMPLETED.name)
    }
}
