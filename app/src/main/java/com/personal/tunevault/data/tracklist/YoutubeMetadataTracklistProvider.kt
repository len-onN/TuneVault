package com.personal.tunevault.data.tracklist

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.SegmentSource
import com.personal.tunevault.domain.model.TimeSegment
import com.personal.tunevault.domain.model.TracklistCandidate
import com.personal.tunevault.domain.model.TracklistQuery
import com.personal.tunevault.domain.service.TracklistProvider
import com.personal.tunevault.domain.service.VideoExtractorGateway
import com.personal.tunevault.domain.util.TimestampParser
import com.personal.tunevault.domain.util.YoutubeUrlSanitizer

/**
 * Strategy 1 (RN-B01): Prioritizes native YouTube `chapters`; falls back to parsing
 * timestamps from `rawDescription` via [TimestampParser].
 *
 * When neither `nativeChapters` nor `rawDescription` is provided locally and a valid YouTube
 * URL/ID is supplied, optionally fetches metadata through [videoExtractorGateway] if available.
 */
class YoutubeMetadataTracklistProvider(
    private val videoExtractorGateway: VideoExtractorGateway? = null
) : TracklistProvider {

    override val sourceType: SegmentSource = SegmentSource.YOUTUBE_NATIVE

    override suspend fun discover(query: TracklistQuery): AppResult<List<TracklistCandidate>, DomainError> {
        val totalDurationMs = query.totalDurationMs?.takeIf { it > 0L }

        // 1. Prioritize native chapters when supplied locally.
        val nativeSegments = normalizeNativeChapters(
            chapters = query.nativeChapters,
            totalDurationMs = totalDurationMs
        )
        if (nativeSegments.isNotEmpty()) {
            return AppResult.Success(listOf(buildNativeCandidate(nativeSegments)))
        }

        // 2. Fall back to cached/supplied description (works 100% offline).
        val rawDescription = query.rawDescription
        if (rawDescription != null) {
            val descriptionSegments = TimestampParser.parse(
                rawText = rawDescription,
                source = SegmentSource.YOUTUBE_DESCRIPTION,
                totalDurationMs = totalDurationMs
            )
            return if (descriptionSegments.isNotEmpty()) {
                AppResult.Success(listOf(buildDescriptionCandidate(descriptionSegments)))
            } else {
                AppResult.Success(emptyList())
            }
        }

        // 3. Only hit yt-dlp remotely when no local description was supplied at all.
        val canonicalUrl = resolveCanonicalYoutubeUrl(query) ?: return AppResult.Success(emptyList())
        val extractor = videoExtractorGateway ?: return AppResult.Success(emptyList())

        return when (val infoResult = extractor.fetchVideoInfo(canonicalUrl)) {
            is AppResult.Failure -> infoResult
            is AppResult.Success -> {
                val info = infoResult.data
                val resolvedDurationMs = info.durationMs.takeIf { it > 0L } ?: totalDurationMs
                val remoteNative = normalizeNativeChapters(
                    chapters = info.chapters.map { chapter ->
                        TimeSegment(
                            title = chapter.title,
                            startMs = chapter.startMs,
                            endMs = chapter.endMs,
                            source = SegmentSource.YOUTUBE_NATIVE
                        )
                    },
                    totalDurationMs = resolvedDurationMs
                )
                if (remoteNative.isNotEmpty()) {
                    return AppResult.Success(listOf(buildNativeCandidate(remoteNative)))
                }

                val remoteDescription = info.description
                    ?.let { description ->
                        TimestampParser.parse(
                            rawText = description,
                            source = SegmentSource.YOUTUBE_DESCRIPTION,
                            totalDurationMs = resolvedDurationMs
                        )
                    }
                    .orEmpty()

                if (remoteDescription.isNotEmpty()) {
                    AppResult.Success(listOf(buildDescriptionCandidate(remoteDescription)))
                } else {
                    AppResult.Success(emptyList())
                }
            }
        }
    }

    private fun normalizeNativeChapters(
        chapters: List<TimeSegment>,
        totalDurationMs: Long?
    ): List<TimeSegment> {
        if (chapters.isEmpty()) return emptyList()

        val sorted = chapters
            .filter { segment ->
                segment.title.isNotBlank() &&
                    (totalDurationMs == null || segment.startMs < totalDurationMs)
            }
            .sortedBy { it.startMs }
            .distinctBy { it.startMs }

        return sorted.mapIndexed { index, segment ->
            val nextStart = sorted.getOrNull(index + 1)?.startMs
            val candidateEnd = segment.endMs ?: nextStart ?: totalDurationMs
            val boundedEnd = candidateEnd?.let { rawEnd ->
                var result = rawEnd
                if (nextStart != null) result = minOf(result, nextStart)
                if (totalDurationMs != null) result = minOf(result, totalDurationMs)
                result.takeIf { it > segment.startMs }
            }
            TimeSegment(
                title = segment.title.trim(),
                startMs = segment.startMs,
                endMs = boundedEnd,
                source = SegmentSource.YOUTUBE_NATIVE
            )
        }
    }

    private fun buildNativeCandidate(segments: List<TimeSegment>): TracklistCandidate =
        TracklistCandidate(
            providerLabel = "Capítulos do YouTube (${formatTrackCount(segments.size)})",
            segments = segments,
            source = SegmentSource.YOUTUBE_NATIVE
        )

    private fun buildDescriptionCandidate(segments: List<TimeSegment>): TracklistCandidate =
        TracklistCandidate(
            providerLabel = "Descrição do YouTube (${formatTrackCount(segments.size)})",
            segments = segments,
            source = SegmentSource.YOUTUBE_DESCRIPTION
        )
}

internal fun resolveCanonicalYoutubeUrl(query: TracklistQuery): String? {
    query.youtubeUrl?.let { rawUrl ->
        YoutubeUrlSanitizer.normalizeUrl(rawUrl)?.let { return it }
    }
    query.youtubeId?.trim()?.takeIf { it.isNotEmpty() }?.let { id ->
        return YoutubeUrlSanitizer.normalizeUrl("https://www.youtube.com/watch?v=$id")
    }
    return null
}

internal fun formatTrackCount(count: Int): String =
    if (count == 1) "1 faixa" else "$count faixas"
