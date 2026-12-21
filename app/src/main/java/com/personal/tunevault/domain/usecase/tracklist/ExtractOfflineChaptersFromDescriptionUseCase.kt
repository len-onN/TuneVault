package com.personal.tunevault.domain.usecase.tracklist

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.MediaChapter
import com.personal.tunevault.domain.model.MediaItem
import com.personal.tunevault.domain.model.SegmentSource
import com.personal.tunevault.domain.repository.ChapterRepository
import com.personal.tunevault.domain.repository.MediaRepository
import com.personal.tunevault.domain.util.TimestampParser

/**
 * Generates clickable [MediaChapter] entries 100% offline from a media item's cached
 * `rawDescription` saved at download time (RN-A05, RN-E04).
 *
 * Pure Kotlin domain use case with zero Android or framework imports.
 */
class ExtractOfflineChaptersFromDescriptionUseCase(
    private val mediaRepository: MediaRepository,
    private val chapterRepository: ChapterRepository
) {
    /**
     * Parses [mediaItem.rawDescription] without modifying persistent storage.
     */
    fun preview(mediaItem: MediaItem): AppResult<List<MediaChapter>, DomainError> {
        val rawDescription = mediaItem.rawDescription
        if (rawDescription.isNullOrBlank()) {
            return AppResult.Failure(
                DomainError.InvalidInput("Esta mídia não possui descrição salva offline.")
            )
        }

        val totalDurationMs = mediaItem.durationMs.takeIf { it > 0L }
        val segments = TimestampParser.parse(
            rawText = rawDescription,
            source = SegmentSource.YOUTUBE_DESCRIPTION,
            totalDurationMs = totalDurationMs
        )

        if (segments.isEmpty()) {
            return AppResult.Failure(
                DomainError.NotFound("Nenhuma minutagem encontrada na descrição salva.")
            )
        }

        val chapters = segments.mapIndexed { index, segment ->
            MediaChapter(
                mediaId = mediaItem.id,
                title = segment.title,
                startMs = segment.startMs,
                endMs = segment.endMs,
                source = SegmentSource.YOUTUBE_DESCRIPTION,
                orderIndex = index
            )
        }
        return AppResult.Success(chapters)
    }

    /**
     * Loads the media item, parses chapters offline from `rawDescription`, replaces its
     * stored chapters in [chapterRepository], and returns the persisted chapter list.
     */
    suspend operator fun invoke(mediaId: Long): AppResult<List<MediaChapter>, DomainError> {
        val mediaItem = mediaRepository.getMediaById(mediaId)
            ?: return AppResult.Failure(
                DomainError.NotFound("Mídia não encontrada (id=$mediaId).")
            )

        val chapters = when (val previewResult = preview(mediaItem)) {
            is AppResult.Failure -> return previewResult
            is AppResult.Success -> previewResult.data
        }

        chapterRepository.replaceChapters(mediaId, chapters)
        return AppResult.Success(chapterRepository.getChapters(mediaId))
    }
}
