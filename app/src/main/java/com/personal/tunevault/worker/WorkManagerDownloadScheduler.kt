package com.personal.tunevault.worker

import android.content.Context
import androidx.work.WorkManager
import com.personal.tunevault.domain.service.DownloadScheduler
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * WorkManager-backed [DownloadScheduler] delegating to [DownloadWorker] (RN-A04, ADR-05).
 */
@Singleton
class WorkManagerDownloadScheduler @Inject constructor(
    @param:ApplicationContext private val context: Context
) : DownloadScheduler {

    private val workManager: WorkManager
        get() = WorkManager.getInstance(context)

    override fun enqueue(taskId: String, replaceExisting: Boolean) {
        DownloadWorker.enqueue(
            workManager = workManager,
            taskId = taskId,
            replaceExisting = replaceExisting
        )
    }

    override fun cancel(taskId: String) {
        workManager.cancelUniqueWork(DownloadWorker.uniqueWorkName(taskId))
    }
}
