package com.personal.tunevault.domain.usecase.download

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.ExtractorUpdateStatus
import com.personal.tunevault.domain.repository.PreferencesRepository
import com.personal.tunevault.domain.service.VideoExtractorGateway

/**
 * Triggers an online `yt-dlp` STABLE update and stores the resulting version string (RN-F01, ADR-01).
 * Pure Kotlin domain use case.
 */
class UpdateExtractorUseCase(
    private val videoExtractorGateway: VideoExtractorGateway,
    private val preferencesRepository: PreferencesRepository
) {
    suspend operator fun invoke(): AppResult<ExtractorUpdateStatus, DomainError> {
        val result = videoExtractorGateway.updateExtractor()
        if (result is AppResult.Success) {
            val version = result.data.version
            if (!version.isNullOrBlank()) {
                preferencesRepository.setYtDlpVersion(version)
            }
        }
        return result
    }
}
