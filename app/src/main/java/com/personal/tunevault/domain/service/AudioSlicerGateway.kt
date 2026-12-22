package com.personal.tunevault.domain.service

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.SliceProgress
import com.personal.tunevault.domain.model.SliceRequest
import kotlinx.coroutines.flow.Flow

/**
 * Gateway isolating FFmpeg silence detection and lossless batch audio slicing (ADR-04).
 */
interface AudioSlicerGateway {
    suspend fun detectSilences(
        inputFilePath: String,
        noiseDb: Int = -35,
        minDurationSec: Double = 0.4
    ): AppResult<List<LongRange>, DomainError>

    fun sliceAlbum(request: SliceRequest): Flow<SliceProgress>

    suspend fun applyAudioMetadataLossless(
        inputFilePath: String,
        title: String,
        artist: String? = null,
        album: String? = null,
        trackNumber: Int? = null,
        trackTotal: Int? = null
    ): AppResult<String, DomainError> = AppResult.Success(inputFilePath)

    suspend fun cancelProcess(processId: String)
}
