package com.personal.tunevault.domain.usecase.download

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.domain.model.DownloadResult
import com.personal.tunevault.domain.model.DownloadStatus
import com.personal.tunevault.domain.model.DownloadTask
import com.personal.tunevault.domain.repository.DownloadTaskRepository
import kotlinx.coroutines.delay

data class DrainQueueSummary(
    val succeededCount: Int,
    val failedCount: Int,
    val cancelledCount: Int
) {
    val totalProcessed: Int
        get() = succeededCount + failedCount + cancelledCount
}

/**
 * Pure Kotlin serial queue drainer executing one queued [DownloadTask] at a time with
 * anti-throttle spacing and strict per-track failure isolation (RN-A04, ADR-05 item 4).
 */
class DrainDownloadQueueUseCase(
    private val downloadTaskRepository: DownloadTaskRepository,
    private val runDownloadTaskUseCase: RunDownloadTaskUseCase,
    private val interTaskDelayMs: Long = DEFAULT_INTER_TASK_DELAY_MS,
    private val delayFn: suspend (Long) -> Unit = { delay(it) }
) {
    suspend operator fun invoke(
        outputDirectoryProvider: (DownloadTask) -> String,
        onTaskStarted: suspend (DownloadTask) -> Unit = {},
        onTaskFinished: suspend (DownloadTask, AppResult<DownloadExecutionOutcome, *>) -> Unit = { _, _ -> },
        onProgress: suspend (task: DownloadTask, status: DownloadStatus, percent: Int, title: String) -> Unit = { _, _, _, _ -> },
        resolveThumbnailPath: suspend (DownloadTask, DownloadResult) -> String? = { _, _ -> null }
    ): DrainQueueSummary {
        var succeeded = 0
        var failed = 0
        var cancelled = 0
        var shouldDelayBeforeNext = false

        while (true) {
            val next = downloadTaskRepository.getNextQueuedTask() ?: break

            if (shouldDelayBeforeNext && interTaskDelayMs > 0L) {
                delayFn(interTaskDelayMs)
                shouldDelayBeforeNext = false
                // Re-read after pause in case the task or batch was cancelled while waiting.
                val refreshed = downloadTaskRepository.getTaskById(next.id)
                if (refreshed == null || refreshed.status != DownloadStatus.QUEUED) {
                    continue
                }
            } else {
                // Guard against tasks cancelled before execution without incurring inter-task delay.
                val current = downloadTaskRepository.getTaskById(next.id)
                if (current == null || current.status != DownloadStatus.QUEUED) {
                    continue
                }
            }

            onTaskStarted(next)

            val outcome = runDownloadTaskUseCase(
                taskId = next.id,
                outputDirectoryPath = outputDirectoryProvider(next),
                onProgress = { status, percent, title ->
                    onProgress(next, status, percent, title)
                },
                resolveThumbnailPath = { downloadResult ->
                    resolveThumbnailPath(next, downloadResult)
                }
            )

            // Apply anti-throttle spacing only after iterations that actually invoked the extractor.
            shouldDelayBeforeNext = true
            onTaskFinished(next, outcome)

            when (outcome) {
                is AppResult.Success -> {
                    if (outcome.data.cancelled) {
                        cancelled++
                    } else {
                        succeeded++
                    }
                }
                is AppResult.Failure -> {
                    // Isolated failure: record only this track as FAILED and keep draining the queue.
                    failed++
                }
            }
        }

        return DrainQueueSummary(
            succeededCount = succeeded,
            failedCount = failed,
            cancelledCount = cancelled
        )
    }

    companion object {
        const val DEFAULT_INTER_TASK_DELAY_MS = 650L
    }
}
