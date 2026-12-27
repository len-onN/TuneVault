package com.personal.tunevault.domain.usecase.storage

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DispatcherProvider
import com.personal.tunevault.domain.model.AudioQualityAuditReport
import com.personal.tunevault.domain.model.AudioQualityTier
import com.personal.tunevault.domain.model.MediaItem
import com.personal.tunevault.domain.model.MediaType
import com.personal.tunevault.domain.repository.MediaRepository
import com.personal.tunevault.domain.service.StorageGateway
import com.personal.tunevault.domain.util.AudioQualityClassifier
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext

data class AudioQualityAuditProgress(
    val currentIndex: Int,
    val totalCount: Int,
    val currentTitle: String? = null,
    val report: AudioQualityAuditReport? = null
) {
    val isFinished: Boolean
        get() = report != null
}

/**
 * Cooperatively audits legacy library items missing audio quality telemetry (`audioCodec IS NULL
 * AND audioBitrateKbps IS NULL`) without impacting the O(1) Auto-Healing fast-path
 * (RN-F04 / ADR-07 Part C.3).
 *
 * Always persists at least a container-derived codec (or [UNKNOWN_CODEC_SENTINEL]) when bitrate
 * cannot be extracted safely so unreadable files are never re-scanned infinitely.
 */
class AuditLibraryAudioQualityUseCase(
    private val mediaRepository: MediaRepository,
    private val storageGateway: StorageGateway,
    private val dispatchers: DispatcherProvider,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    operator fun invoke(limit: Int = DEFAULT_BATCH_LIMIT): Flow<AudioQualityAuditProgress> = flow {
        val startedAtMs = clock()
        val pending = withContext(dispatchers.io) {
            mediaRepository.getItemsMissingAudioQuality(limit.coerceAtLeast(1))
        }

        if (pending.isEmpty()) {
            val emptyReport = AudioQualityAuditReport(
                inspectedCount = 0,
                highOrStandardCount = 0,
                lowQualityCount = 0,
                unreadableOrSkippedCount = 0,
                durationMs = (clock() - startedAtMs).coerceAtLeast(0L)
            )
            emit(AudioQualityAuditProgress(currentIndex = 0, totalCount = 0, report = emptyReport))
            return@flow
        }

        var inspectedCount = 0
        var highOrStandardCount = 0
        var lowQualityCount = 0
        var unreadableOrSkippedCount = 0

        for ((index, item) in pending.withIndex()) {
            currentCoroutineContext().ensureActive()
            emit(
                AudioQualityAuditProgress(
                    currentIndex = index + 1,
                    totalCount = pending.size,
                    currentTitle = item.title
                )
            )

            val tier = withContext(dispatchers.io) {
                inspectAndPersist(item)
            }
            inspectedCount++
            when (tier) {
                AudioQualityTier.HIGH,
                AudioQualityTier.STANDARD -> highOrStandardCount++
                AudioQualityTier.LOW -> lowQualityCount++
                AudioQualityTier.UNKNOWN -> unreadableOrSkippedCount++
            }
        }

        val report = AudioQualityAuditReport(
            inspectedCount = inspectedCount,
            highOrStandardCount = highOrStandardCount,
            lowQualityCount = lowQualityCount,
            unreadableOrSkippedCount = unreadableOrSkippedCount,
            durationMs = (clock() - startedAtMs).coerceAtLeast(0L)
        )
        emit(
            AudioQualityAuditProgress(
                currentIndex = inspectedCount,
                totalCount = pending.size,
                report = report
            )
        )
    }

    private suspend fun inspectAndPersist(item: MediaItem): AudioQualityTier {
        val metadata = when (val result = storageGateway.extractLocalMetadata(item.documentUri)) {
            is AppResult.Success -> result.data
            is AppResult.Failure -> null
        }
        currentCoroutineContext().ensureActive()

        val extractedCodec = AudioQualityClassifier.normalizeCodec(metadata?.audioCodec)
        val extractedBitrate = metadata?.audioBitrateKbps?.takeIf { it > 0 }
        val codecToPersist = extractedCodec ?: deriveFallbackCodec(item)

        mediaRepository.updateAudioQuality(
            mediaId = item.id,
            audioCodec = codecToPersist,
            audioBitrateKbps = extractedBitrate
        )
        return AudioQualityClassifier.classify(codecToPersist, extractedBitrate)
    }

    companion object {
        const val DEFAULT_BATCH_LIMIT: Int = 500
        const val UNKNOWN_CODEC_SENTINEL: String = "UNKNOWN"

        fun deriveFallbackCodec(item: MediaItem): String {
            val ext = item.fileName
                .substringAfterLast('.', missingDelimiterValue = "")
                .trim()
                .lowercase()
            return if (item.mediaType == MediaType.VIDEO) {
                when (ext) {
                    "mp4", "m4v", "mov" -> "AAC"
                    "webm" -> "OPUS"
                    else -> UNKNOWN_CODEC_SENTINEL
                }
            } else {
                AudioQualityClassifier.codecFromExtension(ext) ?: UNKNOWN_CODEC_SENTINEL
            }
        }
    }
}
