package com.personal.tunevault.domain.usecase.download

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.PlaylistInfo
import com.personal.tunevault.domain.repository.MediaRepository
import com.personal.tunevault.domain.service.VideoExtractorGateway
import com.personal.tunevault.domain.util.SanitizedYoutubeTarget
import com.personal.tunevault.domain.util.YoutubeUrlSanitizer

/**
 * Inspects a YouTube playlist/album URL via a single lightweight `--flat-playlist` call and
 * cross-references `sourceYoutubeId` against the local offline library for deduplication (RN-A02).
 *
 * Pure Kotlin domain use case.
 */
class InspectYoutubePlaylistUseCase(
    private val videoExtractorGateway: VideoExtractorGateway,
    private val mediaRepository: MediaRepository
) {
    suspend operator fun invoke(
        rawInput: String,
        maxEntries: Int = VideoExtractorGateway.DEFAULT_MAX_PLAYLIST_ENTRIES
    ): AppResult<PlaylistInfo, DomainError> {
        val target = when (val result = YoutubeUrlSanitizer.sanitizeTargetOrError(rawInput)) {
            is AppResult.Success -> result.data
            is AppResult.Failure -> return result
        }

        val canonicalPlaylistUrl = when (target) {
            is SanitizedYoutubeTarget.PlaylistOnly -> target.canonicalPlaylistUrl
            is SanitizedYoutubeTarget.VideoInPlaylist -> target.canonicalPlaylistUrl
            is SanitizedYoutubeTarget.SingleVideo -> return AppResult.Failure(
                DomainError.InvalidInput("O link informado é um vídeo único, não uma playlist do YouTube.")
            )
        }

        val rawInfo = when (val fetchResult = videoExtractorGateway.fetchPlaylistInfo(canonicalPlaylistUrl, maxEntries)) {
            is AppResult.Success -> fetchResult.data
            is AppResult.Failure -> return fetchResult
        }

        val existingIds = if (rawInfo.entries.isEmpty()) {
            emptySet()
        } else {
            mediaRepository.getExistingYoutubeIds(rawInfo.entries.map { it.youtubeId })
        }

        val enrichedEntries = rawInfo.entries.map { entry ->
            entry.copy(alreadyInLibrary = entry.youtubeId in existingIds)
        }
        return AppResult.Success(rawInfo.copy(entries = enrichedEntries))
    }
}
