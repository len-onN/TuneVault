package com.personal.tunevault.worker

import android.content.Context
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.personal.tunevault.domain.service.AlbumSliceScheduler
import com.personal.tunevault.domain.service.AlbumSliceWorkState
import com.personal.tunevault.domain.service.EnqueueAlbumSliceParams
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * WorkManager-backed [AlbumSliceScheduler] delegating to [AlbumSliceWorker] (RN-C06, ADR-04, ADR-05).
 */
@Singleton
class WorkManagerAlbumSliceScheduler @Inject constructor(
    @param:ApplicationContext private val context: Context
) : AlbumSliceScheduler {

    private val workManager: WorkManager
        get() = WorkManager.getInstance(context)

    override fun enqueue(params: EnqueueAlbumSliceParams, replaceExisting: Boolean) {
        AlbumSliceWorker.enqueue(
            workManager = workManager,
            draftId = params.draftId,
            outputFormat = params.outputFormat,
            deleteSourceAfterSlice = params.deleteSourceAfterSlice,
            targetPlaylistId = params.targetPlaylistId,
            playlistName = params.playlistName,
            targetTreeUri = params.targetTreeUri,
            sourceDocumentUri = params.sourceDocumentUri,
            replaceExisting = replaceExisting
        )
    }

    override fun cancel(draftId: Long) {
        workManager.cancelUniqueWork(AlbumSliceWorker.uniqueWorkName(draftId))
    }

    override fun observeWorkState(draftId: Long): Flow<AlbumSliceWorkState> =
        workManager
            .getWorkInfosForUniqueWorkFlow(AlbumSliceWorker.uniqueWorkName(draftId))
            .map { infos ->
                val info = infos.firstOrNull() ?: return@map AlbumSliceWorkState.Idle
                when (info.state) {
                    WorkInfo.State.ENQUEUED,
                    WorkInfo.State.RUNNING,
                    WorkInfo.State.BLOCKED -> AlbumSliceWorkState.Running(
                        currentTrack = info.progress.getInt(AlbumSliceWorker.KEY_CURRENT_TRACK, 0),
                        totalTracks = info.progress.getInt(AlbumSliceWorker.KEY_TOTAL_TRACKS, 0),
                        trackTitle = info.progress.getString(AlbumSliceWorker.KEY_TRACK_TITLE)
                    )
                    WorkInfo.State.SUCCEEDED -> {
                        if (info.outputData.getBoolean(AlbumSliceWorker.KEY_CANCELLED, false)) {
                            AlbumSliceWorkState.Cancelled
                        } else {
                            AlbumSliceWorkState.Succeeded(
                                createdCount = info.outputData.getInt(AlbumSliceWorker.KEY_CREATED_COUNT, 0),
                                playlistId = info.outputData.getLong(AlbumSliceWorker.KEY_PLAYLIST_ID, -1L)
                                    .takeIf { it > 0L }
                            )
                        }
                    }
                    WorkInfo.State.FAILED -> AlbumSliceWorkState.Failed(
                        errorMessage = info.outputData.getString(AlbumSliceWorker.KEY_ERROR)
                            ?.takeIf { it.isNotBlank() }
                            ?: "Falha ao fatiar o álbum.",
                        timedOut = info.outputData.getBoolean(AlbumSliceWorker.KEY_TIMED_OUT, false)
                    )
                    WorkInfo.State.CANCELLED -> AlbumSliceWorkState.Cancelled
                }
            }
}
