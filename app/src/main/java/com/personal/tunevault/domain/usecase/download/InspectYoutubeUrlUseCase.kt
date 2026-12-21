package com.personal.tunevault.domain.usecase.download

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.VideoInfo
import com.personal.tunevault.domain.service.VideoExtractorGateway
import com.personal.tunevault.domain.util.YoutubeUrlSanitizer

/**
 * Sanitizes any raw URL or Firefox share text and fetches YouTube metadata via [VideoExtractorGateway].
 * Pure Kotlin domain use case.
 */
class InspectYoutubeUrlUseCase(
    private val videoExtractorGateway: VideoExtractorGateway
) {
    suspend operator fun invoke(rawInput: String): AppResult<VideoInfo, DomainError> {
        val sanitized = when (val result = YoutubeUrlSanitizer.sanitizeOrError(rawInput)) {
            is AppResult.Success -> result.data
            is AppResult.Failure -> return result
        }
        return videoExtractorGateway.fetchVideoInfo(sanitized.canonicalUrl)
    }
}
