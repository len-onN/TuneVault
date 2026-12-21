package com.personal.tunevault.domain.service

/**
 * Pure Kotlin gateway scheduling and cancelling background download work (RN-A04, ADR-05).
 */
interface DownloadScheduler {
    fun enqueue(taskId: String, replaceExisting: Boolean = false)

    fun cancel(taskId: String)
}
