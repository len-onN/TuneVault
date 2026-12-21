package com.personal.tunevault.data.tracklist

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.SegmentSource
import com.personal.tunevault.domain.model.TracklistCandidate
import com.personal.tunevault.domain.model.TracklistQuery
import com.personal.tunevault.domain.service.TracklistProvider
import com.personal.tunevault.domain.util.TimestampParser
import javax.inject.Inject

/**
 * Strategy 4 (RN-B04): Parses arbitrary pasted tracklist text (Wikipedia, Discogs, Setlist.fm, etc.)
 * using [TimestampParser].
 */
class RawTextTracklistProvider @Inject constructor() : TracklistProvider {

    override val sourceType: SegmentSource = SegmentSource.USER_MANUAL

    override suspend fun discover(query: TracklistQuery): AppResult<List<TracklistCandidate>, DomainError> {
        val rawText = query.pastedText
        if (rawText.isNullOrBlank()) {
            return AppResult.Success(emptyList())
        }

        val totalDurationMs = query.totalDurationMs?.takeIf { it > 0L }
        val segments = TimestampParser.parse(
            rawText = rawText,
            source = SegmentSource.USER_MANUAL,
            totalDurationMs = totalDurationMs
        )

        if (segments.isEmpty()) {
            return AppResult.Success(emptyList())
        }

        return AppResult.Success(
            listOf(
                TracklistCandidate(
                    providerLabel = "Texto colado (${formatTrackCount(segments.size)})",
                    segments = segments,
                    source = SegmentSource.USER_MANUAL
                )
            )
        )
    }
}
