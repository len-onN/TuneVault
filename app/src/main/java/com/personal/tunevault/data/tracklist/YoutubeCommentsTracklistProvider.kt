package com.personal.tunevault.data.tracklist

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.SegmentSource
import com.personal.tunevault.domain.model.TimeSegment
import com.personal.tunevault.domain.model.TracklistCandidate
import com.personal.tunevault.domain.model.TracklistQuery
import com.personal.tunevault.domain.model.VideoComment
import com.personal.tunevault.domain.service.TracklistProvider
import com.personal.tunevault.domain.service.VideoExtractorGateway
import com.personal.tunevault.domain.util.TimestampParser

/**
 * Strategy 2 (RN-B02, ADR-03 item 2): Queries pinned + top YouTube comments (`maxComments = 30`)
 * and keeps only comments containing at least 2 timestamps in strictly increasing order.
 */
class YoutubeCommentsTracklistProvider(
    private val videoExtractorGateway: VideoExtractorGateway? = null
) : TracklistProvider {

    override val sourceType: SegmentSource = SegmentSource.YOUTUBE_COMMENT

    override suspend fun discover(query: TracklistQuery): AppResult<List<TracklistCandidate>, DomainError> {
        val canonicalUrl = resolveCanonicalYoutubeUrl(query)
            ?: return AppResult.Failure(
                DomainError.InvalidInput("URL ou ID do YouTube inválido para buscar comentários.")
            )

        val extractor = videoExtractorGateway
            ?: return AppResult.Failure(
                DomainError.Extraction("Extrator de vídeo (yt-dlp) ainda não está configurado.")
            )

        val totalDurationMs = query.totalDurationMs?.takeIf { it > 0L }

        return when (val commentsResult = extractor.fetchTopComments(canonicalUrl, DEFAULT_MAX_COMMENTS)) {
            is AppResult.Failure -> commentsResult
            is AppResult.Success -> {
                val candidates = commentsResult.data
                    .mapNotNull { comment ->
                        val segments = TimestampParser.parseStrictlyIncreasing(
                            rawText = comment.text,
                            source = SegmentSource.YOUTUBE_COMMENT,
                            totalDurationMs = totalDurationMs,
                            minSegments = MIN_TIMESTAMPS_PER_COMMENT
                        )
                        if (segments.size < MIN_TIMESTAMPS_PER_COMMENT) {
                            null
                        } else {
                            ScoredCommentCandidate(comment = comment, segments = segments)
                        }
                    }
                    .sortedWith(
                        compareByDescending<ScoredCommentCandidate> { it.comment.isPinned }
                            .thenByDescending { it.comment.likeCount }
                            .thenByDescending { it.segments.size }
                    )
                    .map { scored ->
                        TracklistCandidate(
                            providerLabel = formatCommentLabel(scored.comment, scored.segments.size),
                            segments = scored.segments,
                            source = SegmentSource.YOUTUBE_COMMENT
                        )
                    }

                AppResult.Success(candidates)
            }
        }
    }

    private fun formatCommentLabel(comment: VideoComment, trackCount: Int): String {
        val rawAuthor = comment.author.trim().ifBlank { "Usuário" }
        val prefix = if (comment.isPinned) "Comentário fixado de" else "Comentário de"
        val details = buildList {
            if (comment.likeCount > 0) {
                add(if (comment.likeCount == 1) "1 like" else "${comment.likeCount} likes")
            }
            add(formatTrackCount(trackCount))
        }.joinToString(separator = " • ")
        return "$prefix $rawAuthor ($details)"
    }

    private data class ScoredCommentCandidate(
        val comment: VideoComment,
        val segments: List<TimeSegment>
    )

    companion object {
        const val DEFAULT_MAX_COMMENTS = 30
        const val MIN_TIMESTAMPS_PER_COMMENT = 2
    }
}
