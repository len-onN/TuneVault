package com.personal.tunevault.domain.usecase.download

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.AudioFormat
import com.personal.tunevault.domain.model.DownloadMode
import com.personal.tunevault.domain.model.DownloadStatus
import com.personal.tunevault.domain.model.DownloadTask
import com.personal.tunevault.domain.model.VideoQuality
import com.personal.tunevault.domain.repository.DownloadTaskRepository
import com.personal.tunevault.domain.service.DownloadScheduler
import com.personal.tunevault.domain.util.YoutubeUrlSanitizer
import java.util.UUID

data class EnqueueDownloadParams(
    val rawUrlOrText: String,
    val title: String,
    val mode: DownloadMode,
    val targetRelativePath: String = "",
    val targetPlaylistId: Long? = null,
    val videoQuality: VideoQuality = VideoQuality.P720,
    val audioFormat: AudioFormat = AudioFormat.AUTO,
    val trimStartMs: Long? = null,
    val trimEndMs: Long? = null,
    val knownDurationMs: Long? = null,
    val selectedAudioTrackKeys: List<String> = emptyList()
)

/**
 * Validates user download configuration, persists a queued [DownloadTask], and schedules
 * background execution via [DownloadScheduler] (RN-A02, RN-A03, RN-A04).
 *
 * Pure Kotlin domain use case.
 */
class EnqueueDownloadUseCase(
    private val downloadTaskRepository: DownloadTaskRepository,
    private val downloadScheduler: DownloadScheduler,
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    suspend operator fun invoke(
        params: EnqueueDownloadParams
    ): AppResult<DownloadTask, DomainError> {
        val sanitized = when (val result = YoutubeUrlSanitizer.sanitizeOrError(params.rawUrlOrText)) {
            is AppResult.Success -> result.data
            is AppResult.Failure -> return result
        }

        val effectiveTrimStart = if (params.mode == DownloadMode.SINGLE_AUDIO) params.trimStartMs else null
        val effectiveTrimEnd = if (params.mode == DownloadMode.SINGLE_AUDIO) params.trimEndMs else null

        if (effectiveTrimStart != null && effectiveTrimStart < 0L) {
            return AppResult.Failure(
                DomainError.InvalidInput("O início do recorte não pode ser negativo.")
            )
        }
        val durationMs = params.knownDurationMs?.takeIf { it > 0L }
        if (effectiveTrimStart != null && durationMs != null && effectiveTrimStart >= durationMs) {
            return AppResult.Failure(
                DomainError.InvalidInput("O início do recorte deve ser menor que a duração do vídeo.")
            )
        }
        if (effectiveTrimEnd != null) {
            val baseStart = effectiveTrimStart ?: 0L
            if (effectiveTrimEnd <= baseStart) {
                return AppResult.Failure(
                    DomainError.InvalidInput("O fim do recorte deve ser maior que o início.")
                )
            }
            if (durationMs != null && effectiveTrimEnd > durationMs) {
                return AppResult.Failure(
                    DomainError.InvalidInput("O fim do recorte não pode ultrapassar a duração do vídeo.")
                )
            }
        }

        val normalizedPath = normalizeRelativePath(params.targetRelativePath)
        val requestedQuality = when (params.mode) {
            DownloadMode.VIDEO -> params.videoQuality.name
            DownloadMode.SINGLE_AUDIO,
            DownloadMode.ALBUM_TO_SLICE -> params.audioFormat.name
        }
        val resolvedTitle = params.title.trim().ifEmpty { "YouTube ${sanitized.videoId}" }
        val sanitizedAudioTrackKeys = params.selectedAudioTrackKeys
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .let { keys ->
                if (params.mode == DownloadMode.VIDEO) keys else keys.take(1)
            }

        val task = DownloadTask(
            id = idGenerator(),
            youtubeUrl = sanitized.canonicalUrl,
            title = resolvedTitle,
            mode = params.mode,
            targetRelativePath = normalizedPath,
            targetPlaylistId = if (params.mode == DownloadMode.ALBUM_TO_SLICE) null else params.targetPlaylistId,
            trimStartMs = effectiveTrimStart,
            trimEndMs = effectiveTrimEnd,
            status = DownloadStatus.QUEUED,
            progressPercent = 0,
            requestedQuality = requestedQuality,
            createdAtEpochMs = clock(),
            requestedAudioTracks = sanitizedAudioTrackKeys
        )

        downloadTaskRepository.upsertTask(task)
        downloadScheduler.enqueue(task.id, replaceExisting = false)
        return AppResult.Success(task)
    }

    private fun normalizeRelativePath(rawPath: String): String =
        rawPath
            .replace('\\', '/')
            .split('/')
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != "." && it != ".." }
            .joinToString(separator = "/")
}
