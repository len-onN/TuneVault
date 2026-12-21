package com.personal.tunevault.data.tracklist

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.data.remote.musicbrainz.MusicBrainzApiClient
import com.personal.tunevault.data.remote.musicbrainz.MusicBrainzMediaDto
import com.personal.tunevault.data.remote.musicbrainz.MusicBrainzReleaseDetailDto
import com.personal.tunevault.domain.model.SegmentSource
import com.personal.tunevault.domain.model.TimeSegment
import com.personal.tunevault.domain.model.TracklistCandidate
import com.personal.tunevault.domain.model.TracklistQuery
import com.personal.tunevault.domain.service.TracklistProvider
import javax.inject.Inject

/**
 * Strategy 3 (RN-B03, ADR-03 item 3): Searches official releases on MusicBrainz, fetches
 * track durations per release (rate-limited at 1,100 ms by [MusicBrainzApiClient]), converts
 * durations into cumulative [TimeSegment] ranges, and attaches the square Cover Art Archive URL.
 */
class MusicBrainzTracklistProvider @Inject constructor(
    private val apiClient: MusicBrainzApiClient
) : TracklistProvider {

    override val sourceType: SegmentSource = SegmentSource.MUSICBRAINZ

    override suspend fun discover(query: TracklistQuery): AppResult<List<TracklistCandidate>, DomainError> {
        val artist = query.artistQuery?.trim()?.takeIf { it.isNotEmpty() }
        val album = query.albumQuery?.trim()?.takeIf { it.isNotEmpty() }
        if (artist == null && album == null) {
            return AppResult.Failure(
                DomainError.InvalidInput("Informe ao menos o artista ou o álbum para buscar no MusicBrainz.")
            )
        }

        val summaries = when (val searchResult = apiClient.searchReleases(artist, album, MAX_RELEASES)) {
            is AppResult.Failure -> return searchResult
            is AppResult.Success -> searchResult.data
        }

        if (summaries.isEmpty()) {
            return AppResult.Success(emptyList())
        }

        val candidates = mutableListOf<TracklistCandidate>()
        var lastDetailError: DomainError? = null

        for (summary in summaries) {
            when (val detailResult = apiClient.getReleaseDetails(summary.id)) {
                is AppResult.Success -> {
                    buildCandidate(detailResult.data)?.let { candidates += it }
                }
                is AppResult.Failure -> {
                    val error = detailResult.error
                    if (error is DomainError.NotFound) {
                        lastDetailError = error
                    } else {
                        // Fail fast on network/rate-limit errors instead of waiting 1.1s per remaining release.
                        return if (candidates.isNotEmpty()) {
                            AppResult.Success(candidates)
                        } else {
                            AppResult.Failure(error)
                        }
                    }
                }
            }
        }

        return if (candidates.isEmpty() && lastDetailError != null) {
            AppResult.Failure(lastDetailError)
        } else {
            AppResult.Success(candidates)
        }
    }

    internal fun buildCandidate(detail: MusicBrainzReleaseDetailDto): TracklistCandidate? {
        val sortedMedia = detail.media.sortedBy { it.position ?: Int.MAX_VALUE }
        if (sortedMedia.isEmpty()) return null

        val segments = mutableListOf<TimeSegment>()
        var cursorMs = 0L
        var trackIndex = 0

        for (medium in sortedMedia) {
            val sortedTracks = medium.tracks.sortedBy { it.position ?: Int.MAX_VALUE }
            for (track in sortedTracks) {
                trackIndex += 1
                val durationMs = track.length ?: track.recording?.length
                // Skip releases with incomplete track durations to prevent drifting cumulative timestamps.
                if (durationMs == null || durationMs <= 0L) {
                    return null
                }
                val title = track.title
                    .ifBlank { track.recording?.title.orEmpty() }
                    .trim()
                    .ifBlank { "Track $trackIndex" }
                val startMs = cursorMs
                val endMs = cursorMs + durationMs
                segments += TimeSegment(
                    title = title,
                    startMs = startMs,
                    endMs = endMs,
                    source = SegmentSource.MUSICBRAINZ
                )
                cursorMs = endMs
            }
        }

        if (segments.isEmpty()) return null

        val year = detail.date?.trim()?.take(4)?.takeIf { it.isNotEmpty() }
        val country = detail.country?.trim()?.takeIf { it.isNotEmpty() }
        val mediaFormat = formatMediaSummary(sortedMedia)
        val coverArtUrl = if (detail.coverArtArchive?.front == false) {
            null
        } else {
            apiClient.buildCoverArtUrl(detail.id)
        }

        val labelDetails = listOfNotNull(country, year, mediaFormat).joinToString(separator = " ")
        val labelPrefix = if (labelDetails.isNotEmpty()) "MusicBrainz: $labelDetails" else "MusicBrainz: ${detail.title}"

        return TracklistCandidate(
            providerLabel = "$labelPrefix (${formatTrackCount(segments.size)})",
            coverArtUrl = coverArtUrl,
            segments = segments,
            source = SegmentSource.MUSICBRAINZ,
            releaseId = detail.id,
            releaseYear = year,
            country = country,
            mediaFormat = mediaFormat
        )
    }

    private fun formatMediaSummary(media: List<MusicBrainzMediaDto>): String? {
        val formats = media.mapNotNull { it.format?.trim()?.takeIf(String::isNotEmpty) }
        if (formats.isEmpty()) return null

        val counts = LinkedHashMap<String, Int>()
        for (format in formats) {
            counts[format] = (counts[format] ?: 0) + 1
        }
        return counts.entries.joinToString(separator = "+") { (format, count) ->
            if (count > 1) "${count}x$format" else format
        }
    }

    companion object {
        const val MAX_RELEASES = 5
    }
}
