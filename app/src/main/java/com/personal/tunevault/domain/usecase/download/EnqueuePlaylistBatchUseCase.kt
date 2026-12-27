package com.personal.tunevault.domain.usecase.download

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.AudioFormat
import com.personal.tunevault.domain.model.DownloadMode
import com.personal.tunevault.domain.model.DownloadStatus
import com.personal.tunevault.domain.model.DownloadTask
import com.personal.tunevault.domain.model.PlaylistInfo
import com.personal.tunevault.domain.model.VideoQuality
import com.personal.tunevault.domain.repository.DownloadTaskRepository
import com.personal.tunevault.domain.repository.PlaylistRepository
import com.personal.tunevault.domain.service.DownloadScheduler
import com.personal.tunevault.domain.util.FolderPathUtils
import java.util.UUID

data class EnqueuePlaylistBatchParams(
    val playlistInfo: PlaylistInfo,
    val selectedYoutubeIds: Set<String>,
    val mode: DownloadMode,
    val albumTitle: String = playlistInfo.title,
    val artistName: String? = playlistInfo.uploader,
    val targetRelativePath: String = "",
    val targetPlaylistId: Long? = null,
    val createLocalPlaylistForBatch: Boolean = false,
    val applyTrackNumberingAndMetadata: Boolean = true,
    val videoQuality: VideoQuality = VideoQuality.P720,
    val audioFormat: AudioFormat = AudioFormat.AUTO
)

data class EnqueuePlaylistBatchResult(
    val batchId: String,
    val batchTitle: String,
    val tasks: List<DownloadTask>,
    val createdPlaylistId: Long? = null
)

/**
 * Persists a batch of ordered [DownloadTask]s from an inspected YouTube playlist/album,
 * optionally creating **1 single local playlist** for the entire batch, and triggers the
 * serial queue worker once (RN-A02, RN-A03, RN-A04, ADR-05 item 4).
 *
 * Pure Kotlin domain use case.
 */
class EnqueuePlaylistBatchUseCase(
    private val downloadTaskRepository: DownloadTaskRepository,
    private val playlistRepository: PlaylistRepository,
    private val downloadScheduler: DownloadScheduler,
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    suspend operator fun invoke(
        params: EnqueuePlaylistBatchParams
    ): AppResult<EnqueuePlaylistBatchResult, DomainError> {
        if (params.mode == DownloadMode.ALBUM_TO_SLICE) {
            return AppResult.Failure(
                DomainError.InvalidInput(
                    "Playlists multi-faixa suportam apenas modo Música ou Vídeo."
                )
            )
        }

        val selectedEntries = params.playlistInfo.availableEntries
            .filter { it.youtubeId in params.selectedYoutubeIds }

        if (selectedEntries.isEmpty()) {
            return AppResult.Failure(
                DomainError.InvalidInput("Selecione ao menos uma faixa disponível para baixar.")
            )
        }

        val resolvedBatchTitle = params.albumTitle.trim()
            .ifEmpty { params.playlistInfo.title.trim() }
            .ifEmpty { "Playlist ${params.playlistInfo.playlistId}" }
        val resolvedArtist = params.artistName?.trim()?.takeIf { it.isNotEmpty() }
        val normalizedPath = FolderPathUtils.normalizeRelativePath(params.targetRelativePath)
        val requestedQuality = when (params.mode) {
            DownloadMode.VIDEO -> params.videoQuality.name
            DownloadMode.SINGLE_AUDIO,
            DownloadMode.ALBUM_TO_SLICE -> params.audioFormat.name
        }

        val createdPlaylistId = if (params.createLocalPlaylistForBatch) {
            playlistRepository.createPlaylist(name = resolvedBatchTitle)
        } else {
            null
        }
        val effectivePlaylistId = createdPlaylistId ?: params.targetPlaylistId

        val batchId = "batch_${idGenerator()}"
        val baseEpochMs = clock()
        val total = selectedEntries.size

        val tasks = selectedEntries.mapIndexed { idx, entry ->
            val trackTitle = entry.title.trim().ifEmpty { "Faixa ${idx + 1}" }
            DownloadTask(
                id = idGenerator(),
                youtubeUrl = entry.canonicalUrl,
                title = trackTitle,
                mode = params.mode,
                targetRelativePath = normalizedPath,
                targetPlaylistId = effectivePlaylistId,
                trimStartMs = null,
                trimEndMs = null,
                status = DownloadStatus.QUEUED,
                progressPercent = 0,
                requestedQuality = requestedQuality,
                // Monotonic timestamps preserve exact playlist ordering inside the serial queue.
                createdAtEpochMs = baseEpochMs + idx,
                batchId = batchId,
                batchTitle = resolvedBatchTitle,
                sourcePlaylistUrl = params.playlistInfo.canonicalUrl,
                albumOverride = if (params.applyTrackNumberingAndMetadata) resolvedBatchTitle else null,
                artistOverride = if (params.applyTrackNumberingAndMetadata) resolvedArtist else null,
                trackNumber = if (params.applyTrackNumberingAndMetadata) idx + 1 else null,
                trackTotal = if (params.applyTrackNumberingAndMetadata) total else null
            )
        }

        downloadTaskRepository.upsertTasks(tasks)
        downloadScheduler.enqueueQueueDrain(replaceExisting = false)

        return AppResult.Success(
            EnqueuePlaylistBatchResult(
                batchId = batchId,
                batchTitle = resolvedBatchTitle,
                tasks = tasks,
                createdPlaylistId = createdPlaylistId
            )
        )
    }
}
