package com.personal.tunevault.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.ForegroundInfo
import androidx.work.WorkManager
import com.personal.tunevault.R
import java.util.UUID

/**
 * Shared notification channels and API-safe [ForegroundInfo] builders for background workers
 * (`dataSync` for downloads, `mediaProcessing` on API 35+ for FFmpeg slicing — ADR-05 item 3).
 */
object WorkerNotificationHelper {

    const val DOWNLOAD_CHANNEL_ID = "tunevault_downloads"
    const val MEDIA_PROCESSING_CHANNEL_ID = "tunevault_media_processing"

    const val DOWNLOAD_NOTIFICATION_BASE_ID = 2_000
    const val SLICE_NOTIFICATION_BASE_ID = 3_000

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return

        val downloadChannel = NotificationChannel(
            DOWNLOAD_CHANNEL_ID,
            "Downloads de mídia",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Progresso dos downloads do YouTube em segundo plano"
        }

        val processingChannel = NotificationChannel(
            MEDIA_PROCESSING_CHANNEL_ID,
            "Fatiamento de álbuns",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Progresso do fatiamento local de áudio com FFmpeg"
        }

        manager.createNotificationChannel(downloadChannel)
        manager.createNotificationChannel(processingChannel)
    }

    fun buildDownloadForegroundInfo(
        context: Context,
        workerId: UUID,
        notificationId: Int,
        title: String,
        contentText: String,
        progressPercent: Int,
        indeterminate: Boolean = false
    ): ForegroundInfo {
        ensureChannels(context)
        val cancelIntent = WorkManager.getInstance(context).createCancelPendingIntent(workerId)

        val notification = NotificationCompat.Builder(context, DOWNLOAD_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_download)
            .setContentTitle(title)
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setProgress(100, progressPercent.coerceIn(0, 100), indeterminate)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "Cancelar",
                cancelIntent
            )
            .build()

        return ForegroundInfo(
            notificationId,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        )
    }

    fun buildSliceForegroundInfo(
        context: Context,
        workerId: UUID,
        notificationId: Int,
        title: String,
        contentText: String,
        currentTrack: Int,
        totalTracks: Int,
        indeterminate: Boolean = false
    ): ForegroundInfo {
        ensureChannels(context)
        val cancelIntent = WorkManager.getInstance(context).createCancelPendingIntent(workerId)
        val max = totalTracks.coerceAtLeast(1)
        val progress = currentTrack.coerceIn(0, max)

        val notification = NotificationCompat.Builder(context, MEDIA_PROCESSING_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_slice)
            .setContentTitle(title)
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setProgress(max, progress, indeterminate)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "Cancelar",
                cancelIntent
            )
            .build()

        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
        } else {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        }

        return ForegroundInfo(notificationId, notification, fgsType)
    }
}
