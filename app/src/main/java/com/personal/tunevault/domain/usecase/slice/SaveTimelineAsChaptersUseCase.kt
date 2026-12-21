package com.personal.tunevault.domain.usecase.slice

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.MediaChapter
import com.personal.tunevault.domain.model.MediaItem
import com.personal.tunevault.domain.model.MediaType
import com.personal.tunevault.domain.model.SegmentSource
import com.personal.tunevault.domain.model.SliceSegment
import com.personal.tunevault.domain.model.SlicingDraft
import com.personal.tunevault.domain.repository.ChapterRepository
import com.personal.tunevault.domain.repository.MediaRepository
import com.personal.tunevault.domain.repository.PreferencesRepository
import com.personal.tunevault.domain.repository.SlicingDraftRepository
import com.personal.tunevault.domain.service.StorageGateway
import com.personal.tunevault.domain.util.YoutubeUrlSanitizer

data class SaveTimelineAsChaptersSpec(
    val draft: SlicingDraft,
    val segments: List<SliceSegment>,
    val totalDurationMs: Long,
    val source: SegmentSource = SegmentSource.USER_MANUAL,
    val deleteDraftAfterSave: Boolean = true
)

data class SavedChaptersOutcome(
    val mediaId: Long,
    val chapterCount: Int,
    val importedToLibrary: Boolean
)

/**
 * Pure Kotlin use case implementing `[📑 Salvar apenas como Índice Clicável]` (RN-E04).
 *
 * Works for both:
 * - existing Library SAF items (`content://...`), updating `media_chapters` in-place with zero
 *   file duplication;
 * - raw downloaded `ALBUM_TO_SLICE` files, promoting the single source file into the configured
 *   public SAF folder before saving the clickable chapter index.
 */
class SaveTimelineAsChaptersUseCase(
    private val mediaRepository: MediaRepository,
    private val chapterRepository: ChapterRepository,
    private val slicingDraftRepository: SlicingDraftRepository,
    private val preferencesRepository: PreferencesRepository,
    private val storageGateway: StorageGateway,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    suspend operator fun invoke(
        spec: SaveTimelineAsChaptersSpec
    ): AppResult<SavedChaptersOutcome, DomainError> {
        if (spec.segments.isEmpty()) {
            return AppResult.Failure(
                DomainError.InvalidInput(
                    "Adicione ao menos um tópico/faixa antes de salvar o índice clicável."
                )
            )
        }

        val draft = spec.draft
        val existingMedia = mediaRepository.getMediaByDocumentUri(draft.sourceFilePath)
        val cleanTitle = draft.albumTitle.trim()
        val cleanArtist = draft.artistName?.trim()?.takeIf { it.isNotEmpty() }
        val cleanCover = draft.coverArtPath?.trim()?.takeIf { it.isNotEmpty() }

        if (existingMedia != null) {
            val refreshedMedia = existingMedia.copy(
                title = cleanTitle.ifEmpty { existingMedia.title },
                artist = cleanArtist ?: existingMedia.artist,
                thumbnailPath = cleanCover ?: existingMedia.thumbnailPath
            )
            mediaRepository.upsertMedia(refreshedMedia)

            val chapters = buildChapters(
                mediaId = existingMedia.id,
                segments = spec.segments,
                source = spec.source
            )
            chapterRepository.replaceChapters(existingMedia.id, chapters)

            if (spec.deleteDraftAfterSave && draft.id > 0L) {
                slicingDraftRepository.deleteDraft(draft.id)
            }

            return AppResult.Success(
                SavedChaptersOutcome(
                    mediaId = existingMedia.id,
                    chapterCount = chapters.size,
                    importedToLibrary = false
                )
            )
        }

        val treeUri = resolvePrimaryTreeUri()
            ?: return AppResult.Failure(
                DomainError.PermissionDenied(
                    "Nenhuma pasta raiz SAF configurada para salvar o arquivo na biblioteca."
                )
            )

        val extension = extractExtension(draft.sourceFilePath)
        val targetFileName = buildSafeFileName(
            baseName = cleanTitle.ifEmpty { "Midia com Indice" },
            extension = extension
        )
        val mimeType = mimeTypeForExtension(extension)

        val safEntry = when (
            val copyResult = storageGateway.copyLocalFileToSaf(
                localFilePath = draft.sourceFilePath,
                treeUri = treeUri,
                relativePath = draft.targetRelativePath,
                targetFileName = targetFileName,
                mimeType = mimeType
            )
        ) {
            is AppResult.Success -> copyResult.data
            is AppResult.Failure -> return copyResult
        }

        val partialHashHex = when (
            val hashResult = storageGateway.computeFastContentHash(
                documentUri = safEntry.documentUri,
                fileSizeBytes = safEntry.fileSizeBytes
            )
        ) {
            is AppResult.Success -> hashResult.data
            is AppResult.Failure -> return hashResult
        }

        val resolvedDurationMs = spec.totalDurationMs
            .takeIf { it > 0L }
            ?: spec.segments.maxOf { it.endMs }

        val newItem = MediaItem(
            documentUri = safEntry.documentUri,
            relativePath = safEntry.relativePath,
            fileName = safEntry.fileName,
            title = cleanTitle.ifEmpty { safEntry.fileName.substringBeforeLast('.') },
            artist = cleanArtist,
            album = cleanTitle.takeIf { it.isNotEmpty() },
            mediaType = if (mimeType.startsWith("video/")) MediaType.VIDEO else MediaType.AUDIO,
            durationMs = resolvedDurationMs,
            fileSizeBytes = safEntry.fileSizeBytes,
            partialHashHex = partialHashHex,
            thumbnailPath = cleanCover,
            sourceYoutubeId = draft.sourceYoutubeUrl?.let(YoutubeUrlSanitizer::extractVideoId),
            createdAtEpochMs = clock()
        )
        val newMediaId = mediaRepository.upsertMedia(newItem)

        val chapters = buildChapters(
            mediaId = newMediaId,
            segments = spec.segments,
            source = spec.source
        )
        chapterRepository.replaceChapters(newMediaId, chapters)

        if (spec.deleteDraftAfterSave && draft.id > 0L) {
            slicingDraftRepository.deleteDraft(draft.id)
        }

        return AppResult.Success(
            SavedChaptersOutcome(
                mediaId = newMediaId,
                chapterCount = chapters.size,
                importedToLibrary = true
            )
        )
    }

    private fun buildChapters(
        mediaId: Long,
        segments: List<SliceSegment>,
        source: SegmentSource
    ): List<MediaChapter> = segments
        .sortedBy { it.startMs }
        .mapIndexed { index, segment ->
            MediaChapter(
                mediaId = mediaId,
                title = segment.title.trim().ifEmpty { "Tópico ${index + 1}" },
                startMs = segment.startMs,
                endMs = segment.endMs.takeIf { it > segment.startMs },
                source = source,
                orderIndex = index
            )
        }

    private suspend fun resolvePrimaryTreeUri(): String? {
        val preferred = preferencesRepository.getPreferences().primaryRootUri
        if (!preferred.isNullOrBlank()) return preferred
        val roots = mediaRepository.getMonitoredRootsSnapshot()
        return roots.firstOrNull { it.isPrimaryRoot }?.treeUri
            ?: roots.firstOrNull()?.treeUri
    }

    private fun extractExtension(path: String): String {
        val filePart = path.substringAfterLast('/').substringAfterLast('\\')
        val ext = filePart.substringAfterLast('.', missingDelimiterValue = "").lowercase()
        return ext.takeIf { it.isNotEmpty() && it.length <= 5 && it.all(Char::isLetterOrDigit) } ?: "m4a"
    }

    private fun buildSafeFileName(baseName: String, extension: String): String {
        val sanitized = baseName
            .replace(ILLEGAL_CHARS_REGEX, "_")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
            .trimEnd('.', ' ')
            .take(120)
            .ifEmpty { "Midia" }
        return "$sanitized.$extension"
    }

    private fun mimeTypeForExtension(ext: String): String = when (ext.lowercase()) {
        "mp4" -> "video/mp4"
        "mkv" -> "video/x-matroska"
        "webm" -> "video/webm"
        "mp3" -> "audio/mpeg"
        "opus" -> "audio/opus"
        "ogg" -> "audio/ogg"
        "aac" -> "audio/aac"
        "flac" -> "audio/flac"
        "wav" -> "audio/wav"
        else -> "audio/mp4"
    }

    companion object {
        private val ILLEGAL_CHARS_REGEX = Regex("""[\\/:*?"<>|\u0000-\u001F]""")
        private val MULTI_SPACE_REGEX = Regex("""\s+""")
    }
}
