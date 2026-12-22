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
import com.personal.tunevault.domain.model.DownloadTask
import com.personal.tunevault.domain.repository.DownloadTaskRepository
import com.personal.tunevault.domain.service.VideoExtractorGateway
import com.personal.tunevault.domain.usecase.download.DrainDownloadQueueUseCase
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * Background `dataSync` foreground worker draining the persistent download queue strictly
 * one track at a time with anti-throttle spacing, isolated per-track failures, and safe
 * continuation across Android 15/16 `dataSync` foreground timeouts (RN-A04, ADR-05 item 4).
 */
@HiltWorker
class DownloadWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val drainDownloadQueueUseCase: DrainDownloadQueueUseCase,
    private val downloadTaskRepository: DownloadTaskRepository,
    private val videoExtractorGateway: VideoExtractorGateway
) : CoroutineWorker(appContext, workerParams) {

    @Volatile
    private var currentActiveTask: DownloadTask? = null

    @Volatile
    private var currentWorkDir: File? = null

    @Volatile
    private var completedInThisRun: Int = 0

    override suspend fun doWork(): Result {
        val notificationId = WorkerNotificationHelper.DOWNLOAD_NOTIFICATION_BASE_ID

        runCatching {
            setForeground(
                WorkerNotificationHelper.buildDownloadForegroundInfo(
                    context = applicationContext,
                    workerId = id,
                    notificationId = notificationId,
                    title = "TuneVault Downloads",
                    contentText = "Verificando fila de downloads…",
                    progressPercent = 0,
                    indeterminate = true
                )
            )
        }

        return try {
            val summary = drainDownloadQueueUseCase(
                outputDirectoryProvider = { task ->
                    val workDir = resolveWorkDir(task)
                    workDir.mkdirs()
                    currentWorkDir = workDir
                    workDir.absolutePath
                },
                onTaskStarted = { task ->
                    currentActiveTask = task
                    val notifTitle = formatNotificationTitle(task)
                    runCatching {
                        setForeground(
                            WorkerNotificationHelper.buildDownloadForegroundInfo(
                                context = applicationContext,
                                workerId = id,
                                notificationId = notificationId,
                                title = notifTitle,
                                contentText = formatNotificationSubtitle(task, DownloadStatus.DOWNLOADING, 0),
                                progressPercent = 0,
                                indeterminate = true
                            )
                        )
                    }
                },
                onProgress = { task, status, percent, title ->
                    val notifTitle = formatNotificationTitle(task, fallbackTitle = title)
                    val contentText = formatNotificationSubtitle(task, status, percent)
                    runCatching {
                        setForeground(
                            WorkerNotificationHelper.buildDownloadForegroundInfo(
                                context = applicationContext,
                                workerId = id,
                                notificationId = notificationId,
                                title = notifTitle,
                                contentText = contentText,
                                progressPercent = percent,
                                indeterminate = status == DownloadStatus.PROCESSING
                            )
                        )
                    }
                    setProgress(
                        workDataOf(
                            KEY_TASK_ID to task.id,
                            KEY_PROGRESS to percent
                        )
                    )
                },
                resolveThumbnailPath = { task, downloadResult ->
                    val workDir = currentWorkDir ?: resolveWorkDir(task)
                    persistThumbnailIfAvailable(workDir, downloadResult, task.id)
                },
                onTaskFinished = { task, outcome ->
                    val isAlbumMode = task.mode == DownloadMode.ALBUM_TO_SLICE
                    val workDir = currentWorkDir ?: resolveWorkDir(task)
                    val wasCancelled = outcome is AppResult.Success && outcome.data.cancelled
                    if (!isAlbumMode || wasCancelled) {
                        runCatching { workDir.deleteRecursively() }
                    }
                    if (outcome is AppResult.Success && !outcome.data.cancelled) {
                        completedInThisRun++
                    }
                    if (currentActiveTask?.id == task.id) {
                        currentActiveTask = null
                        currentWorkDir = null
                    }
                }
            )

            Result.success(
                workDataOf(
                    KEY_SUCCEEDED_COUNT to summary.succeededCount,
                    KEY_FAILED_COUNT to summary.failedCount,
                    KEY_CANCELLED_COUNT to summary.cancelledCount
                )
            )
        } catch (_: CancellationException) {
            val timedOut = isForegroundTimeout()
            val active = currentActiveTask
            val activeWorkDir = currentWorkDir

            val shouldEnqueueFreshContinuation = withContext(NonCancellable) {
                handleCancellationOrTimeout(
                    activeTask = active,
                    activeWorkDir = activeWorkDir,
                    timedOut = timedOut
                )
            }

            if (timedOut) {
                when {
                    completedInThisRun > 0 && shouldEnqueueFreshContinuation -> {
                        enqueueQueueDrain(WorkManager.getInstance(applicationContext), replaceExisting = false)
                        Result.success(workDataOf(KEY_TIMED_OUT to true))
                    }
                    runAttemptCount < MAX_TIMEOUT_RETRIES -> {
                        Result.retry()
                    }
                    shouldEnqueueFreshContinuation -> {
                        enqueueQueueDrain(WorkManager.getInstance(applicationContext), replaceExisting = false)
                        Result.success(workDataOf(KEY_TIMED_OUT to true))
                    }
                    else -> {
                        Result.failure(
                            workDataOf(
                                KEY_TIMED_OUT to true,
                                KEY_ERROR to "Tempo limite do sistema atingido durante o download."
                            )
                        )
                    }
                }
            } else {
                Result.failure(
                    workDataOf(
                        KEY_TIMED_OUT to false,
                        KEY_ERROR to "Fila de downloads cancelada."
                    )
                )
            }
        }
    }

    internal suspend fun handleCancellationOrTimeout(
        activeTask: DownloadTask?,
        activeWorkDir: File?,
        timedOut: Boolean = isForegroundTimeout()
    ): Boolean {
        if (activeTask != null) {
            videoExtractorGateway.cancelProcess(activeTask.id)
            val isAlbumMode = activeTask.mode == DownloadMode.ALBUM_TO_SLICE
            if (timedOut) {
                val shouldRequeueCurrent = completedInThisRun > 0 || runAttemptCount < MAX_TIMEOUT_RETRIES
                downloadTaskRepository.updateProgress(
                    taskId = activeTask.id,
                    status = if (shouldRequeueCurrent) DownloadStatus.QUEUED else DownloadStatus.FAILED,
                    progressPercent = 0,
                    errorMessage = if (shouldRequeueCurrent) {
                        "Download pausado pelo limite de tempo do Android."
                    } else {
                        "Tempo limite do sistema atingido repetidamente."
                    }
                )
            } else {
                val latest = downloadTaskRepository.getTaskById(activeTask.id)
                if (latest != null && !latest.isTerminal) {
                    downloadTaskRepository.updateProgress(
                        taskId = activeTask.id,
                        status = DownloadStatus.CANCELLED,
                        progressPercent = latest.progressPercent,
                        errorMessage = null
                    )
                }
                if (isAlbumMode) {
                    activeWorkDir?.let { runCatching { it.deleteRecursively() } }
                }
            }
            if (!isAlbumMode) {
                activeWorkDir?.let { runCatching { it.deleteRecursively() } }
            }
        }
        return timedOut && downloadTaskRepository.getNextQueuedTask() != null
    }

    private fun resolveWorkDir(task: DownloadTask): File =
        if (task.mode == DownloadMode.ALBUM_TO_SLICE) {
            File(applicationContext.filesDir, "album_sources/${task.id}")
        } else {
            File(applicationContext.cacheDir, "downloads/${task.id}")
        }

    private fun formatNotificationTitle(
        task: DownloadTask,
        fallbackTitle: String = task.title
    ): String {
        val batchTitle = task.batchTitle?.takeIf { it.isNotBlank() }
        val trackNumber = task.trackNumber
        val trackTotal = task.trackTotal
        return when {
            batchTitle != null && trackNumber != null && trackTotal != null ->
                "$batchTitle ($trackNumber/$trackTotal)"
            batchTitle != null -> batchTitle
            else -> fallbackTitle.ifBlank { "Baixando mídia" }
        }
    }

    private fun formatNotificationSubtitle(
        task: DownloadTask,
        status: DownloadStatus,
        percent: Int
    ): String {
        val actionLabel = when (status) {
            DownloadStatus.PROCESSING -> "Salvando na biblioteca…"
            else -> "Baixando ($percent%)"
        }
        return if (task.isPartOfBatch && task.title.isNotBlank()) {
            "${task.title} • $actionLabel"
        } else {
            actionLabel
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
        val target = File(thumbsDir, "$idToken.${candidate.extension.lowercase()}")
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
        const val KEY_SUCCEEDED_COUNT = "succeeded_count"
        const val KEY_FAILED_COUNT = "failed_count"
        const val KEY_CANCELLED_COUNT = "cancelled_count"
        const val KEY_TIMED_OUT = "timed_out"
        const val KEY_ERROR = "error"

        const val TAG_DOWNLOAD = "tunevault_download"
        const val UNIQUE_QUEUE_WORK_NAME = "tunevault_download_serial_queue"
        const val INTER_TRACK_DELAY_MS = DrainDownloadQueueUseCase.DEFAULT_INTER_TASK_DELAY_MS
        private const val MAX_TIMEOUT_RETRIES = 2
        private val THUMBNAIL_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")

        fun uniqueWorkName(taskId: String): String = "download_$taskId"

        fun createQueueDrainRequest(): OneTimeWorkRequest =
            OneTimeWorkRequestBuilder<DownloadWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .addTag(TAG_DOWNLOAD)
                .build()

        fun enqueueQueueDrain(
            workManager: WorkManager,
            replaceExisting: Boolean = false
        ) {
            val policy = if (replaceExisting) {
                ExistingWorkPolicy.REPLACE
            } else {
                // APPEND_OR_REPLACE guarantees a follow-up drain if the current worker finishes
                // right as a new task is persisted in Room.
                ExistingWorkPolicy.APPEND_OR_REPLACE
            }
            workManager.enqueueUniqueWork(
                UNIQUE_QUEUE_WORK_NAME,
                policy,
                createQueueDrainRequest()
            )
        }

        fun enqueue(
            workManager: WorkManager,
            taskId: String,
            replaceExisting: Boolean = false
        ) {
            enqueueQueueDrain(workManager = workManager, replaceExisting = replaceExisting)
        }
    }
}
