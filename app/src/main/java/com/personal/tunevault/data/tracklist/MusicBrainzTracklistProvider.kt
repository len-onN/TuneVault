package com.personal.tunevault.data.tracklist

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.data.remote.musicbrainz.MusicBrainzApiClient
import com.personal.tunevault.data.remote.musicbrainz.MusicBrainzArtistCreditDto
import com.personal.tunevault.data.remote.musicbrainz.MusicBrainzMediaDto
import com.personal.tunevault.data.remote.musicbrainz.MusicBrainzReleaseDetailDto
import com.personal.tunevault.data.remote.musicbrainz.MusicBrainzReleaseSummaryDto
import com.personal.tunevault.domain.model.AlbumReleaseSummary
import com.personal.tunevault.domain.model.SegmentSource
import com.personal.tunevault.domain.model.TimeSegment
import com.personal.tunevault.domain.model.TracklistCandidate
import com.personal.tunevault.domain.model.TracklistQuery
import com.personal.tunevault.domain.service.ReleaseCatalogGateway
import com.personal.tunevault.domain.service.TracklistProvider
import javax.inject.Inject

/**
 * Strategy 3 (RN-B03, ADR-03 item 3): Integrates with MusicBrainz WS/2 and Cover Art Archive.
 *
 * Implements [ReleaseCatalogGateway] for the two-step on-demand Studio flow:
 * - Step 1 ([searchReleases]): returns lightweight release summaries in 1 HTTP call.
 * - Step 2 ([getReleaseTracklist]): fetches recordings/durations only for the chosen release (1 HTTP call).
 *
 * Also implements [TracklistProvider] for callers requesting eager tracklist discovery.
 */
class MusicBrainzTracklistProvider @Inject constructor(
    private val apiClient: MusicBrainzApiClient
) : TracklistProvider, ReleaseCatalogGateway {

    override val sourceType: SegmentSource = SegmentSource.MUSICBRAINZ

    override suspend fun searchReleases(
        artist: String?,
        album: String?
    ): AppResult<List<AlbumReleaseSummary>, DomainError> {
        val cleanArtist = artist?.trim()?.takeIf { it.isNotEmpty() }
        val cleanAlbum = album?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanArtist == null && cleanAlbum == null) {
            return AppResult.Failure(
                DomainError.InvalidInput("Informe ao menos o artista ou o álbum para buscar no MusicBrainz.")
            )
        }

        return when (val result = apiClient.searchReleases(cleanArtist, cleanAlbum, MAX_RELEASES)) {
            is AppResult.Failure -> result
            is AppResult.Success -> AppResult.Success(result.data.map(::toReleaseSummary))
        }
    }

    override suspend fun getReleaseTracklist(
        releaseId: String
    ): AppResult<TracklistCandidate, DomainError> {
        return when (val detailResult = apiClient.getReleaseDetails(releaseId)) {
            is AppResult.Failure -> detailResult
            is AppResult.Success -> {
                val candidate = buildCandidate(detailResult.data)
                if (candidate != null) {
                    AppResult.Success(candidate)
                } else {
                    AppResult.Failure(
                        DomainError.NotFound(
                            "Esta edição não possui durações completas para todas as faixas no MusicBrainz. Selecione outra edição ou use Descrição/Comentários."
                        )
                    )
                }
            }
        }
    }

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
                        // Fail fast on network/rate-limit errors instead of waiting for remaining releases.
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

    internal fun toReleaseSummary(summary: MusicBrainzReleaseSummaryDto): AlbumReleaseSummary {
        val year = summary.date?.trim()?.take(4)?.takeIf { it.isNotEmpty() }
            ?: summary.releaseGroup?.firstReleaseDate?.trim()?.take(4)?.takeIf { it.isNotEmpty() }
        val country = summary.country?.trim()?.takeIf { it.isNotEmpty() }
        val mediaFormat = formatMediaSummary(summary.media)
        val trackCount = summary.trackCount?.takeIf { it > 0 }
            ?: summary.media.sumOf { it.trackCount ?: it.tracks.size }.takeIf { it > 0 }
        val artistName = formatArtistCredit(summary.artistCredit)
        val coverArtUrl = if (summary.coverArtArchive?.front == false) {
            null
        } else {
            apiClient.buildCoverArtUrl(summary.id)
        }

        return AlbumReleaseSummary(
            releaseId = summary.id,
            title = summary.title.trim().ifBlank { "Álbum sem título" },
            artistName = artistName,
            releaseYear = year,
            country = country,
            mediaFormat = mediaFormat,
            trackCount = trackCount,
            coverArtUrl = coverArtUrl
        )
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

    private fun formatArtistCredit(credits: List<MusicBrainzArtistCreditDto>): String? {
        if (credits.isEmpty()) return null
        return buildString {
            for (credit in credits) {
                val name = credit.name?.takeIf { it.isNotBlank() } ?: credit.artist?.name.orEmpty()
                append(name)
                if (name.isNotEmpty()) {
                    credit.joinphrase?.let(::append)
                }
            }
        }.trim().takeIf { it.isNotEmpty() }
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
