package com.personal.tunevault.domain.service

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.VideoQuickPreview

/**
 * Fast HTTP metadata preview gateway for single YouTube videos (RN-A02 / ADR-06 Part B).
 * Used concurrently with full `yt-dlp` inspection to unlock title, thumbnail and folder
 * suggestions in ~200-350 ms without blocking on Python startup.
 */
interface YoutubeQuickPreviewGateway {
    suspend fun fetchQuickPreview(canonicalVideoUrl: String): AppResult<VideoQuickPreview, DomainError>
}

object NoOpYoutubeQuickPreviewGateway : YoutubeQuickPreviewGateway {
    override suspend fun fetchQuickPreview(
        canonicalVideoUrl: String
    ): AppResult<VideoQuickPreview, DomainError> =
        AppResult.Failure(DomainError.NotFound("Prévia rápida indisponível."))
}
