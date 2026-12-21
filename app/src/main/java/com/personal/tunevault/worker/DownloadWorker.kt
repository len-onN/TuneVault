package com.personal.tunevault.worker

import android.content.Context
import android.os.Build
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.domain.model.DownloadMode
import com.personal.tunevault.domain.model.DownloadResult
import com.personal.tunevault.domain.model.DownloadStatus
import com.personal.tunevault.domain.repository.DownloadTaskRepository
import com.personal.tunevault.domain.service.VideoExtractorGateway
import com.personal.tunevault.domain.usecase.download.RunDownloadTaskUseCase
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * Background `dataSync` foreground worker executing a single YouTube download task (RN-A04, RN-A05, ADR-05).
 */
@HiltWorker
class DownloadWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val runDownloadTaskUseCase: RunDownloadTaskUseCase,
    private val downloadTaskRepository: DownloadTaskRepository,
    private val videoExtractorGateway: VideoExtractorGateway
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val taskId = inputData.getString(KEY_TASK_ID)?.trim().orEmpty()
        if (taskId.isEmpty()) {
            return Result.failure(workDataOf(KEY_ERROR to "ID da tarefa de download ausente."))
        }

        val task = downloadTaskRepository.getTaskById(taskId)
            ?: return Result.failure(workDataOf(KEY_ERROR to "Tarefa não encontrada: $taskId"))

        val notificationId = WorkerNotificationHelper.DOWNLOAD_NOTIFICATION_BASE_ID +
            ((taskId.hashCode() and 0x7FFFFFFF) % 500)

        runCatching {
            setForeground(
                WorkerNotificationHelper.buildDownloadForegroundInfo(
                    context = applicationContext,
                    workerId = id,
                    notificationId = notificationId,
                    title = task.title.ifBlank { "Baixando mídia" },
                    contentText = "Preparando download…",
                    progressPercent = 0,
                    indeterminate = true
                )
            )
        }

        val isAlbumMode = task.mode == DownloadMode.ALBUM_TO_SLICE
        val workDir = if (isAlbumMode) {
            File(applicationContext.filesDir, "album_sources/$taskId")
        } else {
            File(applicationContext.cacheDir, "downloads/$taskId")
        }
        workDir.mkdirs()

        return try {
            val outcome = runDownloadTaskUseCase(
                taskId = taskId,
                outputDirectoryPath = workDir.absolutePath,
                onProgress = { status, percent, title ->
                    val statusLabel = when (status) {
                        DownloadStatus.PROCESSING -> "Salvando na biblioteca…"
                        else -> "Baixando ($percent%)"
                    }
                    runCatching {
                        setForeground(
                            WorkerNotificationHelper.buildDownloadForegroundInfo(
                                context = applicationContext,
                                workerId = id,
                                notificationId = notificationId,
                                title = title.ifBlank { "Baixando mídia" },
                                contentText = statusLabel,
                                progressPercent = percent,
                                indeterminate = status == DownloadStatus.PROCESSING
                            )
                        )
                    }
                    setProgress(workDataOf(KEY_PROGRESS to percent))
                },
                resolveThumbnailPath = { downloadResult ->
                    persistThumbnailIfAvailable(workDir, downloadResult, taskId)
                }
            )

            when (outcome) {
                is AppResult.Success -> {
                    val data = outcome.data
                    if (data.cancelled) {
                        if (isAlbumMode) runCatching { workDir.deleteRecursively() }
                    }
                    Result.success(
                        workDataOf(
                            KEY_TASK_ID to taskId,
                            KEY_MEDIA_ID to (data.mediaId ?: -1L),
                            KEY_DRAFT_ID to (data.draftId ?: -1L),
                            KEY_CANCELLED to data.cancelled
                        )
                    )
                }
                is AppResult.Failure -> {
                    Result.failure(
                        workDataOf(
                            KEY_TASK_ID to taskId,
                            KEY_ERROR to outcome.error.message
                        )
                    )
                }
            }
        } catch (e: CancellationException) {
            val timedOut = isForegroundTimeout()
            withContext(NonCancellable) {
                handleCancellationOrTimeout(
                    taskId = taskId,
                    workDir = workDir,
                    isAlbumMode = isAlbumMode,
                    timedOut = timedOut
                )
            }
            if (timedOut && runAttemptCount < MAX_TIMEOUT_RETRIES) {
                Result.retry()
            } else {
                Result.failure(
                    workDataOf(
                        KEY_TASK_ID to taskId,
                        KEY_TIMED_OUT to timedOut,
                        KEY_ERROR to if (timedOut) {
                            "Tempo limite do sistema atingido durante o download."
                        } else {
                            "Download cancelado."
                        }
                    )
                )
            }
        } finally {
            if (!isAlbumMode) {
                runCatching { workDir.deleteRecursively() }
            }
        }
    }

    internal suspend fun handleCancellationOrTimeout(
        taskId: String,
        workDir: File,
        isAlbumMode: Boolean,
        timedOut: Boolean = isForegroundTimeout()
    ) {
        videoExtractorGateway.cancelProcess(taskId)
        if (timedOut) {
            downloadTaskRepository.updateProgress(
                taskId = taskId,
                status = if (runAttemptCount < MAX_TIMEOUT_RETRIES) {
                    DownloadStatus.QUEUED
                } else {
                    DownloadStatus.FAILED
                },
                progressPercent = 0,
                errorMessage = "Download pausado pelo limite de tempo do Android."
            )
        } else {
            downloadTaskRepository.updateProgress(
                taskId = taskId,
                status = DownloadStatus.CANCELLED,
                progressPercent = 0,
                errorMessage = null
            )
            if (isAlbumMode) {
                runCatching { workDir.deleteRecursively() }
            }
        }
    }

    private fun persistThumbnailIfAvailable(
        workDir: File,
        result: DownloadResult,
        taskId: String
    ): String? {
        val candidate = workDir.listFiles()
            ?.filter { file ->
                file.isFile &&
                    file.length() > 0L &&
                    file.extension.lowercase() in THUMBNAIL_EXTENSIONS
            }
            ?.maxByOrNull { it.lastModified() }
            ?: return null

        val thumbsDir = File(applicationContext.filesDir, "thumbnails")
        thumbsDir.mkdirs()
        val idToken = result.videoInfo?.youtubeId?.takeIf { it.isNotBlank() } ?: taskId
        val target = File(thumbsDir, "${idToken}.${candidate.extension.lowercase()}")
        return runCatching {
            candidate.copyTo(target, overwrite = true)
            target.absolutePath
        }.getOrNull()
    }

    private fun isForegroundTimeout(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            isForegroundTimeoutStopReason(stopReason)

    private fun isForegroundTimeoutStopReason(reason: Int): Boolean =
        reason == WorkInfo.STOP_REASON_FOREGROUND_SERVICE_TIMEOUT ||
            reason == WorkInfo.STOP_REASON_TIMEOUT

    companion object {
        const val KEY_TASK_ID = "task_id"
        const val KEY_PROGRESS = "progress"
        const val KEY_MEDIA_ID = "media_id"
        const val KEY_DRAFT_ID = "draft_id"
        const val KEY_CANCELLED = "cancelled"
        const val KEY_TIMED_OUT = "timed_out"
        const val KEY_ERROR = "error"

        const val TAG_DOWNLOAD = "tunevault_download"
        private const val MAX_TIMEOUT_RETRIES = 2
        private val THUMBNAIL_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")

        fun uniqueWorkName(taskId: String): String = "download_$taskId"

        fun createRequest(taskId: String): OneTimeWorkRequest =
            OneTimeWorkRequestBuilder<DownloadWorker>()
                .setInputData(workDataOf(KEY_TASK_ID to taskId))
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .addTag(TAG_DOWNLOAD)
                .build()

        fun enqueue(
            workManager: WorkManager,
            taskId: String,
            replaceExisting: Boolean = false
        ) {
            val policy = if (replaceExisting) {
                ExistingWorkPolicy.REPLACE
            } else {
                ExistingWorkPolicy.KEEP
            }
            workManager.enqueueUniqueWork(
                uniqueWorkName(taskId),
                policy,
                createRequest(taskId)
            )
        }
    }
}
