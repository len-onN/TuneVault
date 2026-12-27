package com.personal.tunevault.domain.usecase.download

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.AudioFormat
import com.personal.tunevault.domain.model.DiagnosticCategory
import com.personal.tunevault.domain.model.DiagnosticLogEntry
import com.personal.tunevault.domain.model.DiagnosticSeverity
import com.personal.tunevault.domain.model.DownloadMode
import com.personal.tunevault.domain.model.DownloadProgress
import com.personal.tunevault.domain.model.DownloadRequest
import com.personal.tunevault.domain.model.DownloadResult
import com.personal.tunevault.domain.model.DownloadStatus
import com.personal.tunevault.domain.model.DownloadTask
import com.personal.tunevault.domain.model.MediaChapter
import com.personal.tunevault.domain.model.MediaItem
import com.personal.tunevault.domain.model.MediaType
import com.personal.tunevault.domain.model.SegmentSource
import com.personal.tunevault.domain.model.SlicingDraft
import com.personal.tunevault.domain.model.SlicingTimeline
import com.personal.tunevault.domain.model.TimeSegment
import com.personal.tunevault.domain.model.VideoInfo
import com.personal.tunevault.domain.model.VideoQuality
import com.personal.tunevault.domain.repository.ChapterRepository
import com.personal.tunevault.domain.repository.DownloadTaskRepository
import com.personal.tunevault.domain.repository.MediaRepository
import com.personal.tunevault.domain.repository.PlaylistRepository
import com.personal.tunevault.domain.repository.PreferencesRepository
import com.personal.tunevault.domain.repository.SlicingDraftRepository
import com.personal.tunevault.domain.service.AudioSlicerGateway
import com.personal.tunevault.domain.service.DiagnosticLogger
import com.personal.tunevault.domain.service.NoOpDiagnosticLogger
import com.personal.tunevault.domain.service.StorageGateway
import com.personal.tunevault.domain.service.VideoExtractorGateway
import com.personal.tunevault.domain.util.AudioQualityClassifier
import com.personal.tunevault.domain.util.TimestampParser
import com.personal.tunevault.domain.util.YoutubeUrlSanitizer

data class DownloadExecutionOutcome(
    val taskId: String,
    val mode: DownloadMode,
    val mediaId: Long? = null,
    val draftId: Long? = null,
    val cancelled: Boolean = false
)

/**
 * Pure Kotlin orchestrator for a single background download task (RN-A02, RN-A03, RN-A05, ADR-03).
 *
 * - For `VIDEO` / `SINGLE_AUDIO`: applies optional batch filename standardization (`01 - Título.<ext>`)
 *   and lossless FFmpeg metadata remux, copies downloaded file to public SAF storage, computes fast hash,
 *   persists `rawDescription` and native YouTube chapters automatically, and links to target playlist.
 * - For `ALBUM_TO_SLICE`: keeps the downloaded audio in [outputDirectoryPath] and creates/updates
 *   a [SlicingDraft] pre-populated from native chapters or description timestamps.
 */
class RunDownloadTaskUseCase(
    private val videoExtractorGateway: VideoExtractorGateway,
    private val storageGateway: StorageGateway,
    private val downloadTaskRepository: DownloadTaskRepository,
    private val mediaRepository: MediaRepository,
    private val chapterRepository: ChapterRepository,
    private val playlistRepository: PlaylistRepository,
    private val slicingDraftRepository: SlicingDraftRepository,
    private val preferencesRepository: PreferencesRepository,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val audioSlicerGateway: AudioSlicerGateway? = null,
    private val diagnosticLogger: DiagnosticLogger = NoOpDiagnosticLogger
) {
    suspend operator fun invoke(
        taskId: String,
        outputDirectoryPath: String,
        onProgress: suspend (status: DownloadStatus, percent: Int, title: String) -> Unit = { _, _, _ -> },
        resolveThumbnailPath: suspend (DownloadResult) -> String? = { null }
    ): AppResult<DownloadExecutionOutcome, DomainError> {
        val task = downloadTaskRepository.getTaskById(taskId)
            ?: return AppResult.Failure(
                DomainError.NotFound("Tarefa de download não encontrada (id=$taskId).")
            )

        val preferences = preferencesRepository.getPreferences()
        val targetTreeUri = if (task.mode != DownloadMode.ALBUM_TO_SLICE) {
            resolvePrimaryTreeUri(preferences.primaryRootUri)
                ?: run {
                    val error = DomainError.PermissionDenied(
                        "Nenhuma pasta raiz SAF configurada para salvar o download."
                    )
                    diagnosticLogger.record(
                        DiagnosticLogEntry(
                            timestampEpochMs = clock(),
                            severity = DiagnosticSeverity.ERROR,
                            category = DiagnosticCategory.SAF_STORAGE,
                            operation = "resolvePrimaryTreeUri",
                            summaryMessage = error.message,
                            technicalDetails = "mode=${task.mode.name}\ntargetRelativePath=${task.targetRelativePath}\npreferredRootUri=${preferences.primaryRootUri ?: "null"}",
                            targetUrlOrPath = task.targetRelativePath.ifBlank { task.youtubeUrl },
                            contextTitle = task.title,
                            taskId = task.id,
                            batchId = task.batchId,
                            stageOrAttempt = "primary_root_missing"
                        )
                    )
                    return failTask(taskId = taskId, error = error)
                }
        } else {
            null
        }

        val canonicalUrl = YoutubeUrlSanitizer.normalizeUrl(task.youtubeUrl) ?: task.youtubeUrl
        val effectiveAudioTrackKeys = task.requestedAudioTracks
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .let { keys ->
                if (task.mode == DownloadMode.VIDEO) keys else keys.take(1)
            }
        val request = DownloadRequest(
            processId = task.id,
            url = canonicalUrl,
            mode = task.mode,
            outputDirectoryPath = outputDirectoryPath,
            videoQuality = resolveVideoQuality(task.requestedQuality, preferences.defaultVideoQuality),
            audioFormat = resolveAudioFormat(task.requestedQuality, preferences.defaultAudioFormat),
            trimStartMs = task.trimStartMs,
            trimEndMs = task.trimEndMs,
            selectedAudioTrackKeys = effectiveAudioTrackKeys
        )

        downloadTaskRepository.updateProgress(
            taskId = task.id,
            status = DownloadStatus.DOWNLOADING,
            progressPercent = 0,
            errorMessage = null
        )
        onProgress(DownloadStatus.DOWNLOADING, 0, task.title)

        var lastPercent = -1
        var terminalResult: DownloadResult? = null
        var failureMessage: String? = null
        var failureCause: Throwable? = null
        var wasCancelled = false

        videoExtractorGateway.download(request).collect { event ->
            when (event) {
                is DownloadProgress.Progress -> {
                    val safePercent = event.percent.coerceIn(0, 100)
                    if (safePercent != lastPercent) {
                        lastPercent = safePercent
                        downloadTaskRepository.updateProgress(
                            taskId = task.id,
                            status = DownloadStatus.DOWNLOADING,
                            progressPercent = safePercent,
                            errorMessage = null
                        )
                        onProgress(DownloadStatus.DOWNLOADING, safePercent, task.title)
                    }
                }
                is DownloadProgress.Completed -> {
                    terminalResult = event.result
                }
                is DownloadProgress.Failed -> {
                    failureMessage = event.message
                    failureCause = event.cause
                }
                is DownloadProgress.Cancelled -> {
                    wasCancelled = true
                }
            }
        }

        if (wasCancelled) {
            downloadTaskRepository.updateProgress(
                taskId = task.id,
                status = DownloadStatus.CANCELLED,
                progressPercent = lastPercent.coerceAtLeast(0),
                errorMessage = null
            )
            return AppResult.Success(
                DownloadExecutionOutcome(
                    taskId = task.id,
                    mode = task.mode,
                    cancelled = true
                )
            )
        }

        val completed = terminalResult
        if (completed == null) {
            val error = DomainError.Extraction(
                message = failureMessage?.takeIf { it.isNotBlank() }
                    ?: "Falha ao concluir o download.",
                cause = failureCause
            )
            return failTask(task.id, error)
        }

        downloadTaskRepository.updateProgress(
            taskId = task.id,
            status = DownloadStatus.PROCESSING,
            progressPercent = 100,
            errorMessage = null
        )
        onProgress(DownloadStatus.PROCESSING, 100, completed.videoInfo?.title ?: task.title)

        val localThumbnailPath = resolveThumbnailPath(completed)
        return when (task.mode) {
            DownloadMode.ALBUM_TO_SLICE -> finalizeAlbumDraft(
                task = task,
                result = completed,
                thumbnailPath = localThumbnailPath
            )
            DownloadMode.VIDEO,
            DownloadMode.SINGLE_AUDIO -> finalizeLibraryMedia(
                task = task,
                result = completed,
                targetTreeUri = requireNotNull(targetTreeUri),
                thumbnailPath = localThumbnailPath
            )
        }
    }

    private suspend fun finalizeAlbumDraft(
        task: DownloadTask,
        result: DownloadResult,
        thumbnailPath: String?
    ): AppResult<DownloadExecutionOutcome, DomainError> {
        val info = result.videoInfo
        val initialSegments = buildInitialSliceSegments(info, result.durationMs)
        val draft = SlicingDraft(
            sourceFilePath = result.outputFilePath,
            sourceYoutubeUrl = info?.canonicalUrl?.takeIf { it.isNotBlank() } ?: task.youtubeUrl,
            albumTitle = info?.title?.takeIf { it.isNotBlank() } ?: task.title,
            artistName = info?.uploader?.takeIf { it.isNotBlank() },
            coverArtPath = thumbnailPath ?: info?.thumbnailUrl,
            targetRelativePath = task.targetRelativePath,
            createPlaylist = true,
            segments = initialSegments,
            updatedAtEpochMs = clock()
        )
        val draftId = slicingDraftRepository.upsertDraft(draft)
        downloadTaskRepository.updateCompleted(
            taskId = task.id,
            rawTempFilePath = result.outputFilePath
        )
        return AppResult.Success(
            DownloadExecutionOutcome(
                taskId = task.id,
                mode = task.mode,
                draftId = draftId
            )
        )
    }

    private suspend fun finalizeLibraryMedia(
        task: DownloadTask,
        result: DownloadResult,
        targetTreeUri: String,
        thumbnailPath: String?
    ): AppResult<DownloadExecutionOutcome, DomainError> {
        val currentTask = downloadTaskRepository.getTaskById(task.id)
        if (currentTask?.status == DownloadStatus.CANCELLED) {
            return AppResult.Success(
                DownloadExecutionOutcome(
                    taskId = task.id,
                    mode = task.mode,
                    cancelled = true
                )
            )
        }

        val info = result.videoInfo
        val baseTitle = info?.title?.takeIf { it.isNotBlank() }
            ?: task.title.ifBlank { result.fileName.substringBeforeLast('.') }
        val overrideArtist = task.artistOverride?.trim()?.takeIf { it.isNotEmpty() }
        val overrideAlbum = task.albumOverride?.trim()?.takeIf { it.isNotEmpty() }
        val hasMetadataOverride = overrideArtist != null || overrideAlbum != null || task.trackNumber != null

        val effectiveLocalFilePath = if (
            result.mediaType == MediaType.AUDIO &&
            audioSlicerGateway != null &&
            hasMetadataOverride
        ) {
            val remuxResult = audioSlicerGateway.applyAudioMetadataLossless(
                inputFilePath = result.outputFilePath,
                title = baseTitle,
                artist = overrideArtist ?: info?.uploader?.takeIf { it.isNotBlank() },
                album = overrideAlbum,
                trackNumber = task.trackNumber,
                trackTotal = task.trackTotal
            )
            when (remuxResult) {
                is AppResult.Success -> remuxResult.data
                is AppResult.Failure -> result.outputFilePath
            }
        } else {
            result.outputFilePath
        }

        val targetFileName = if (task.trackNumber != null) {
            buildNumberedFileName(
                trackNumber = task.trackNumber,
                trackTotal = task.trackTotal,
                title = baseTitle,
                sourceFileName = result.fileName
            )
        } else {
            result.fileName
        }

        val mimeType = mimeTypeForFileName(targetFileName, result.mediaType)
        val safEntry = when (
            val copyResult = storageGateway.copyLocalFileToSaf(
                localFilePath = effectiveLocalFilePath,
                treeUri = targetTreeUri,
                relativePath = task.targetRelativePath,
                targetFileName = targetFileName,
                mimeType = mimeType
            )
        ) {
            is AppResult.Success -> copyResult.data
            is AppResult.Failure -> {
                diagnosticLogger.record(
                    DiagnosticLogEntry(
                        timestampEpochMs = clock(),
                        severity = DiagnosticSeverity.ERROR,
                        category = DiagnosticCategory.SAF_STORAGE,
                        operation = "copyLocalFileToSaf",
                        summaryMessage = copyResult.error.message,
                        technicalDetails = formatSafErrorDetails(
                            error = copyResult.error,
                            extraContext = "treeUri=$targetTreeUri\nrelativePath=${task.targetRelativePath}\ntargetFileName=$targetFileName\nmimeType=$mimeType\nlocalFilePath=$effectiveLocalFilePath"
                        ),
                        targetUrlOrPath = task.targetRelativePath.ifBlank { targetFileName },
                        contextTitle = baseTitle,
                        taskId = task.id,
                        batchId = task.batchId,
                        stageOrAttempt = "copy_to_saf"
                    )
                )
                return failTask(task.id, copyResult.error)
            }
        }

        val partialHashHex = when (
            val hashResult = storageGateway.computeFastContentHash(
                documentUri = safEntry.documentUri,
                fileSizeBytes = safEntry.fileSizeBytes
            )
        ) {
            is AppResult.Success -> hashResult.data
            is AppResult.Failure -> {
                diagnosticLogger.record(
                    DiagnosticLogEntry(
                        timestampEpochMs = clock(),
                        severity = DiagnosticSeverity.ERROR,
                        category = DiagnosticCategory.SAF_STORAGE,
                        operation = "computeFastContentHash",
                        summaryMessage = hashResult.error.message,
                        technicalDetails = formatSafErrorDetails(
                            error = hashResult.error,
                            extraContext = "documentUri=${safEntry.documentUri}\nfileSizeBytes=${safEntry.fileSizeBytes}\nrelativePath=${safEntry.relativePath}\nfileName=${safEntry.fileName}"
                        ),
                        targetUrlOrPath = safEntry.relativePath.ifBlank { safEntry.fileName },
                        contextTitle = baseTitle,
                        taskId = task.id,
                        batchId = task.batchId,
                        stageOrAttempt = "fast_content_hash"
                    )
                )
                return failTask(task.id, hashResult.error)
            }
        }

        // ADR-06 Part B.5: skip redundant SAF MediaMetadataRetriever IPC when .info.json and
        // local POSIX duration already supplied complete metadata.
        val needsLocalMetadataFallback = info == null || (result.durationMs <= 0L && info.durationMs <= 0L)
        val localMeta = if (needsLocalMetadataFallback) {
            when (val metaResult = storageGateway.extractLocalMetadata(safEntry.documentUri)) {
                is AppResult.Success -> metaResult.data
                is AppResult.Failure -> null
            }
        } else {
            null
        }

        val resolvedYoutubeId = info?.youtubeId?.takeIf { it.isNotBlank() }
            ?: YoutubeUrlSanitizer.extractVideoId(task.youtubeUrl)
        val resolvedTitle = info?.title?.takeIf { it.isNotBlank() }
            ?: localMeta?.title?.takeIf { it.isNotBlank() }
            ?: task.title.ifBlank { targetFileName.substringBeforeLast('.') }
        val resolvedArtist = overrideArtist
            ?: info?.uploader?.takeIf { it.isNotBlank() }
            ?: localMeta?.artist
        val resolvedAlbum = overrideAlbum ?: localMeta?.album
        val resolvedTrackNumber = task.trackNumber ?: localMeta?.trackNumber
        val resolvedDurationMs = result.durationMs
            .takeIf { it > 0L }
            ?: localMeta?.durationMs?.takeIf { it > 0L }
            ?: info?.durationMs
            ?: 0L
        val resolvedAudioCodec = AudioQualityClassifier.normalizeCodec(result.audioProbe.audioCodec)
            ?: AudioQualityClassifier.normalizeCodec(localMeta?.audioCodec)
            ?: if (result.mediaType == MediaType.AUDIO) {
                AudioQualityClassifier.codecFromExtension(safEntry.fileName)
            } else {
                null
            }
        val resolvedAudioBitrateKbps = result.audioProbe.audioBitrateKbps?.takeIf { it > 0 }
            ?: localMeta?.audioBitrateKbps?.takeIf { it > 0 }

        val mediaItem = MediaItem(
            documentUri = safEntry.documentUri,
            relativePath = safEntry.relativePath,
            fileName = safEntry.fileName,
            title = resolvedTitle,
            artist = resolvedArtist,
            album = resolvedAlbum,
            trackNumber = resolvedTrackNumber,
            mediaType = result.mediaType,
            durationMs = resolvedDurationMs,
            fileSizeBytes = safEntry.fileSizeBytes,
            partialHashHex = partialHashHex,
            thumbnailPath = thumbnailPath,
            sourceYoutubeId = resolvedYoutubeId,
            // RN-A05: always persist raw YouTube description for 100% offline chapter extraction.
            rawDescription = info?.description,
            createdAtEpochMs = clock(),
            audioCodec = resolvedAudioCodec,
            audioBitrateKbps = resolvedAudioBitrateKbps
        )
        val mediaId = mediaRepository.upsertMedia(mediaItem)

        // RN-A05 / ADR-03 item 1: persist native YouTube chapters automatically when not trimmed.
        val isTrimmed = task.trimStartMs != null || task.trimEndMs != null
        val nativeChapters = if (!isTrimmed && !info?.chapters.isNullOrEmpty()) {
            mapNativeChapters(
                mediaId = mediaId,
                chapters = info.chapters,
                totalDurationMs = resolvedDurationMs.takeIf { it > 0L }
            )
        } else {
            emptyList()
        }
        if (nativeChapters.isNotEmpty()) {
            chapterRepository.replaceChapters(mediaId, nativeChapters)
        }

        // RN-A03: optionally add downloaded item to the target playlist.
        val targetPlaylistId = task.targetPlaylistId
        if (targetPlaylistId != null) {
            playlistRepository.addMediaToPlaylist(targetPlaylistId, mediaId)
        }

        downloadTaskRepository.updateCompleted(taskId = task.id, rawTempFilePath = null)
        return AppResult.Success(
            DownloadExecutionOutcome(
                taskId = task.id,
                mode = task.mode,
                mediaId = mediaId
            )
        )
    }

    private fun buildNumberedFileName(
        trackNumber: Int,
        trackTotal: Int?,
        title: String,
        sourceFileName: String
    ): String {
        val ext = sourceFileName
            .substringAfterLast('.', missingDelimiterValue = "m4a")
            .lowercase()
            .ifBlank { "m4a" }
        val width = maxOf(2, (trackTotal ?: trackNumber).toString().length)
        val padded = trackNumber.toString().padStart(width, '0')
        val cleanTitle = title
            .replace(ILLEGAL_FILENAME_CHARS, "_")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
            .trimEnd('.', ' ')
            .ifEmpty { "Faixa $padded" }
        val stem = "$padded - $cleanTitle".take(MAX_FILE_STEM_LENGTH).trimEnd('.', ' ')
        return "$stem.$ext"
    }

    private companion object {
        const val MAX_FILE_STEM_LENGTH = 120
        val ILLEGAL_FILENAME_CHARS = Regex("""[\\/:*?"<>|\u0000-\u001F]""")
        val MULTI_SPACE_REGEX = Regex("""\s+""")
    }

    private suspend fun resolvePrimaryTreeUri(preferredUri: String?): String? {
        if (!preferredUri.isNullOrBlank()) return preferredUri
        val roots = mediaRepository.getMonitoredRootsSnapshot()
        return roots.firstOrNull { it.isPrimaryRoot }?.treeUri
            ?: roots.firstOrNull()?.treeUri
    }

    private suspend fun failTask(
        taskId: String,
        error: DomainError
    ): AppResult.Failure<DomainError> {
        downloadTaskRepository.updateProgress(
            taskId = taskId,
            status = DownloadStatus.FAILED,
            progressPercent = 0,
            errorMessage = error.message
        )
        return AppResult.Failure(error)
    }

    private fun buildInitialSliceSegments(
        info: VideoInfo?,
        durationMs: Long
    ) = if (info == null || durationMs <= 0L) {
        emptyList()
    } else {
        val fromChapters = info.chapters
            .filter { it.startMs < durationMs }
            .sortedBy { it.startMs }
            .map { chapter ->
                TimeSegment(
                    title = chapter.title,
                    startMs = chapter.startMs,
                    endMs = chapter.endMs,
                    source = SegmentSource.YOUTUBE_NATIVE
                )
            }
        val sourceSegments = if (fromChapters.isNotEmpty()) {
            fromChapters
        } else {
            info.description?.let { desc ->
                TimestampParser.parse(
                    rawText = desc,
                    source = SegmentSource.YOUTUBE_DESCRIPTION,
                    totalDurationMs = durationMs
                )
            }.orEmpty()
        }
        SlicingTimeline.fromTimeSegments(sourceSegments, durationMs).segments
    }

    private fun mapNativeChapters(
        mediaId: Long,
        chapters: List<com.personal.tunevault.domain.model.VideoChapterInfo>,
        totalDurationMs: Long?
    ): List<MediaChapter> {
        val sorted = chapters
            .filter { chapter ->
                chapter.title.isNotBlank() &&
                    (totalDurationMs == null || chapter.startMs < totalDurationMs)
            }
            .sortedBy { it.startMs }
            .distinctBy { it.startMs }

        return sorted.mapIndexed { index, chapter ->
            val nextStart = sorted.getOrNull(index + 1)?.startMs
            val candidateEnd = chapter.endMs ?: nextStart ?: totalDurationMs
            val boundedEnd = candidateEnd?.let { rawEnd ->
                var value = rawEnd
                if (nextStart != null) value = minOf(value, nextStart)
                if (totalDurationMs != null) value = minOf(value, totalDurationMs)
                value.takeIf { it > chapter.startMs }
            }
            MediaChapter(
                mediaId = mediaId,
                title = chapter.title.trim(),
                startMs = chapter.startMs,
                endMs = boundedEnd,
                source = SegmentSource.YOUTUBE_NATIVE,
                orderIndex = index
            )
        }
    }

    private fun formatSafErrorDetails(error: DomainError, extraContext: String): String = buildString {
        append(error::class.simpleName ?: "DomainError")
        append(": ")
        appendLine(error.message)
        val cause = when (error) {
            is DomainError.Storage -> error.cause
            is DomainError.Unexpected -> error.cause
            else -> null
        }
        if (cause != null) {
            append("Caused by: ")
            append(cause::class.simpleName ?: "Throwable")
            cause.message?.takeIf { it.isNotBlank() }?.let {
                append(": ")
                appendLine(it)
            } ?: appendLine()
        }
        appendLine()
        append(extraContext)
    }.trimEnd()

    private fun resolveVideoQuality(raw: String?, fallback: VideoQuality): VideoQuality {
        val token = raw?.trim()?.uppercase().orEmpty()
        if (token.isEmpty()) return fallback
        return VideoQuality.entries.firstOrNull {
            it.name == token || it.label.equals(raw, ignoreCase = true) || "${it.heightPx}" == token
        } ?: fallback
    }

    private fun resolveAudioFormat(raw: String?, fallback: AudioFormat): AudioFormat {
        val token = raw?.trim()?.uppercase().orEmpty()
        if (token.isEmpty()) return fallback
        return AudioFormat.entries.firstOrNull {
            it.name == token || it.extension.equals(raw, ignoreCase = true)
        } ?: fallback
    }

    private fun mimeTypeForFileName(fileName: String, mediaType: MediaType): String {
        val ext = fileName.substringAfterLast('.', missingDelimiterValue = "").lowercase()
        return when (ext) {
            "mp4" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"
            "m4a" -> "audio/mp4"
            "mp3" -> "audio/mpeg"
            "opus" -> "audio/opus"
            "ogg" -> "audio/ogg"
            "aac" -> "audio/aac"
            "flac" -> "audio/flac"
            "wav" -> "audio/wav"
            else -> if (mediaType == MediaType.VIDEO) "video/mp4" else "audio/mp4"
        }
    }
}
