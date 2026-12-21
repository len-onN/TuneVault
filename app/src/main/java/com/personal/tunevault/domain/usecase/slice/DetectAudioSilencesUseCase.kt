package com.personal.tunevault.domain.usecase.slice

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.SlicingTimeline
import com.personal.tunevault.domain.service.AudioSlicerGateway

/**
 * Runs local FFmpeg silence detection and optionally snaps a [SlicingTimeline] to detected
 * silence valleys (RN-C05, ADR-04 item 2). Pure Kotlin domain use case.
 */
class DetectAudioSilencesUseCase(
    private val audioSlicerGateway: AudioSlicerGateway
) {
    suspend fun detect(
        inputFilePath: String,
        noiseDb: Int = DEFAULT_NOISE_DB,
        minDurationSec: Double = DEFAULT_MIN_DURATION_SEC
    ): AppResult<List<LongRange>, DomainError> =
        audioSlicerGateway.detectSilences(
            inputFilePath = inputFilePath,
            noiseDb = noiseDb,
            minDurationSec = minDurationSec
        )

    suspend fun snapTimeline(
        timeline: SlicingTimeline,
        inputFilePath: String,
        toleranceMs: Long = SlicingTimeline.DEFAULT_SNAP_TOLERANCE_MS,
        noiseDb: Int = DEFAULT_NOISE_DB,
        minDurationSec: Double = DEFAULT_MIN_DURATION_SEC
    ): AppResult<SlicingTimeline, DomainError> =
        when (val silencesResult = detect(inputFilePath, noiseDb, minDurationSec)) {
            is AppResult.Success -> AppResult.Success(
                timeline.snapToSilences(
                    silences = silencesResult.data,
                    toleranceMs = toleranceMs
                )
            )
            is AppResult.Failure -> silencesResult
        }

    companion object {
        const val DEFAULT_NOISE_DB = -35
        const val DEFAULT_MIN_DURATION_SEC = 0.4
    }
}
