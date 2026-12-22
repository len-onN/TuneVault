package com.personal.tunevault.domain.service

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.AlbumReleaseSummary
import com.personal.tunevault.domain.model.ReleaseTracklistInspection
import com.personal.tunevault.domain.model.TracklistCandidate

/**
 * Two-step release discovery contract (RN-B03, ADR-03 item 3).
 *
 * Step 1 fetches lightweight release summaries in a single request.
 * Step 2 loads track durations only for the release explicitly chosen by the user.
 */
interface ReleaseCatalogGateway {
    suspend fun searchReleases(
        artist: String?,
        album: String?
    ): AppResult<List<AlbumReleaseSummary>, DomainError>

    suspend fun inspectReleaseTracklists(
        releaseId: String,
        targetAudioDurationMs: Long? = null
    ): AppResult<ReleaseTracklistInspection, DomainError>

    suspend fun getReleaseTracklist(
        releaseId: String,
        targetAudioDurationMs: Long? = null
    ): AppResult<TracklistCandidate, DomainError> =
        when (val result = inspectReleaseTracklists(releaseId, targetAudioDurationMs)) {
            is AppResult.Success -> AppResult.Success(result.data.recommendedCandidate)
            is AppResult.Failure -> result
        }
}
