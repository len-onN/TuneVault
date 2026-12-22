package com.personal.tunevault.domain.service

/**
 * Pure Kotlin gateway scheduling and cancelling background download work (RN-A04, ADR-05).
 */
interface DownloadScheduler {
    fun enqueue(taskId: String, replaceExisting: Boolean = false)

    fun enqueueQueueDrain(replaceExisting: Boolean = false) {
        enqueue(QUEUE_DRAIN_TOKEN, replaceExisting)
    }

    fun cancel(taskId: String)

    companion object {
        const val QUEUE_DRAIN_TOKEN = "tunevault_download_serial_queue"
    }
}
