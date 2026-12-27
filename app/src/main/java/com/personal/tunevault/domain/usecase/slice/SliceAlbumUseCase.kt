package com.personal.tunevault.domain.usecase.slice

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.MediaItem
import com.personal.tunevault.domain.model.MediaType
import com.personal.tunevault.domain.model.SliceProgress
import com.personal.tunevault.domain.model.SliceRequest
import com.personal.tunevault.domain.repository.MediaRepository
import com.personal.tunevault.domain.repository.PlaylistRepository
import com.personal.tunevault.domain.repository.SlicingDraftRepository
import com.personal.tunevault.domain.service.AudioSlicerGateway
import com.personal.tunevault.domain.service.StorageGateway
import com.personal.tunevault.domain.util.AudioQualityClassifier

data class AlbumSliceJobSpec(
    val request: SliceRequest,
    val draftId: Long? = null,
    val createPlaylist: Boolean = false,
    val playlistName: String? = null,
    val targetPlaylistId: Long? = null,
    val sourceYoutubeId: String? = null,
    val thumbnailPath: String? = null,
    val sourceDocumentUriToDelete: String? = null
)

data class AlbumSliceSummary(
    val createdMediaIds: List<Long>,
    val playlistId: Long?,
    val deletedSourceDocument: Boolean = false,
    val cancelled: Boolean = false
)

/**
 * Pure Kotlin orchestrator that slices an album via [AudioSlicerGateway], indexes every generated
 * track in [MediaRepository] with fast hash and tags, optionally creates/populates a [Playlist],
 * removes the completed [SlicingDraft], and deletes the source SAF document when requested (RN-C06).
 */
class SliceAlbumUseCase(
    private val audioSlicerGateway: AudioSlicerGateway,
    private val mediaRepository: MediaRepository,
    private val playlistRepository: PlaylistRepository,
    private val slicingDraftRepository: SlicingDraftRepository,
    private val storageGateway: StorageGateway,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    suspend operator fun invoke(
        spec: AlbumSliceJobSpec,
        onProgress: suspend (currentTrack: Int, totalTracks: Int, title: String) -> Unit = { _, _, _ -> }
    ): AppResult<AlbumSliceSummary, DomainError> {
        var outputs: List<com.personal.tunevault.domain.model.SlicedTrackOutput>? = null
        var failureMessage: String? = null
        var failureCause: Throwable? = null
        var wasCancelled = false

        audioSlicerGateway.sliceAlbum(spec.request).collect { progress ->
            when (progress) {
                is SliceProgress.ProcessingTrack -> onProgress(
                    progress.currentTrackIndex,
                    progress.totalTracks,
                    progress.trackTitle
                )
                is SliceProgress.Completed -> outputs = progress.outputs
                is SliceProgress.Failed -> {
                    failureMessage = progress.message
                    failureCause = progress.cause
                }
                is SliceProgress.Cancelled -> wasCancelled = true
            }
        }

        if (wasCancelled) {
            return AppResult.Success(
                AlbumSliceSummary(
                    createdMediaIds = emptyList(),
                    playlistId = null,
                    cancelled = true
                )
            )
        }

        val completedOutputs = outputs
            ?: return AppResult.Failure(
                DomainError.MediaProcessing(
                    message = failureMessage?.takeIf { it.isNotBlank() }
                        ?: "Falha ao fatiar o álbum.",
                    cause = failureCause
                )
            )

        val now = clock()
        val mediaItems = completedOutputs.map { output ->
            val resolvedAudioCodec = AudioQualityClassifier.normalizeCodec(output.audioProbe.audioCodec)
                ?: AudioQualityClassifier.codecFromExtension(output.safEntry.fileName)
            val resolvedAudioBitrateKbps = output.audioProbe.audioBitrateKbps?.takeIf { it > 0 }
            MediaItem(
                documentUri = output.safEntry.documentUri,
                relativePath = output.safEntry.relativePath,
                fileName = output.safEntry.fileName,
                title = output.segment.title.trim().ifEmpty { "Faixa ${output.segment.trackNumber}" },
                artist = spec.request.artistName?.trim()?.takeIf { it.isNotEmpty() },
                album = spec.request.albumTitle.trim().takeIf { it.isNotEmpty() },
                trackNumber = output.segment.trackNumber,
                mediaType = MediaType.AUDIO,
                durationMs = output.segment.durationMs,
                fileSizeBytes = output.safEntry.fileSizeBytes,
                partialHashHex = output.partialHashHex,
                thumbnailPath = spec.thumbnailPath,
                sourceYoutubeId = spec.sourceYoutubeId,
                createdAtEpochMs = now,
                audioCodec = resolvedAudioCodec,
                audioBitrateKbps = resolvedAudioBitrateKbps
            )
        }
        val createdMediaIds = mediaRepository.upsertAllMedia(mediaItems)

        val resolvedPlaylistId = when {
            spec.targetPlaylistId != null -> {
                playlistRepository.addMultipleMediaToPlaylist(spec.targetPlaylistId, createdMediaIds)
                spec.targetPlaylistId
            }
            spec.createPlaylist && createdMediaIds.isNotEmpty() -> {
                val resolvedName = spec.playlistName?.trim()?.takeIf { it.isNotEmpty() }
                    ?: spec.request.albumTitle.trim().ifEmpty { "Álbum Fatiado" }
                val newPlaylistId = playlistRepository.createPlaylist(
                    name = resolvedName,
                    description = spec.request.artistName?.trim()?.takeIf { it.isNotEmpty() }
                )
                playlistRepository.addMultipleMediaToPlaylist(newPlaylistId, createdMediaIds)
                newPlaylistId
            }
            else -> null
        }

        spec.draftId?.let { draftId ->
            if (draftId > 0L) {
                slicingDraftRepository.deleteDraft(draftId)
            }
        }

        val deletedSourceDocument = spec.sourceDocumentUriToDelete
            ?.takeIf { it.isNotBlank() }
            ?.let { uri ->
                val deleted = storageGateway.deleteDocument(uri) is AppResult.Success
                if (deleted) {
                    mediaRepository.getMediaByDocumentUri(uri)?.let { orphan ->
                        mediaRepository.deleteMediaById(orphan.id)
                    }
                }
                deleted
            }
            ?: false

        return AppResult.Success(
            AlbumSliceSummary(
                createdMediaIds = createdMediaIds,
                playlistId = resolvedPlaylistId,
                deletedSourceDocument = deletedSourceDocument
            )
        )
    }
}
