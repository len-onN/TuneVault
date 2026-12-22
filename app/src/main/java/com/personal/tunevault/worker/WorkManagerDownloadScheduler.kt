package com.personal.tunevault.worker

import android.content.Context
import androidx.work.WorkManager
import com.personal.tunevault.core.common.DispatcherProvider
import com.personal.tunevault.domain.service.DownloadScheduler
import com.personal.tunevault.domain.service.VideoExtractorGateway
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * WorkManager-backed [DownloadScheduler] driving the single serial download queue worker
 * (`tunevault_download_serial_queue`) while supporting per-task process cancellation without
 * aborting unrelated queued items (RN-A04, ADR-05 item 4).
 */
@Singleton
class WorkManagerDownloadScheduler @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val videoExtractorGateway: VideoExtractorGateway,
    dispatchers: DispatcherProvider
) : DownloadScheduler {

    private val cancelScope = CoroutineScope(SupervisorJob() + dispatchers.io)

    private val workManager: WorkManager
        get() = WorkManager.getInstance(context)

    override fun enqueue(taskId: String, replaceExisting: Boolean) {
        // Never replace an already-running serial queue worker for a single retry/new task.
        enqueueQueueDrain(replaceExisting = false)
    }

    override fun enqueueQueueDrain(replaceExisting: Boolean) {
        DownloadWorker.enqueueQueueDrain(
            workManager = workManager,
            replaceExisting = replaceExisting
        )
    }

    override fun cancel(taskId: String) {
        if (taskId.isBlank()) return
        cancelScope.launch {
            videoExtractorGateway.cancelProcess(taskId)
        }
        // Clean up any legacy per-task unique work from before Session 15.
        workManager.cancelUniqueWork(DownloadWorker.uniqueWorkName(taskId))
    }
}
