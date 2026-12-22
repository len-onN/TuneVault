package com.personal.tunevault.data.tracklist

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.data.remote.musicbrainz.MusicBrainzApiClient
import com.personal.tunevault.data.remote.musicbrainz.MusicBrainzArtistCreditDto
import com.personal.tunevault.data.remote.musicbrainz.MusicBrainzMediaDto
import com.personal.tunevault.data.remote.musicbrainz.MusicBrainzReleaseDetailDto
import com.personal.tunevault.data.remote.musicbrainz.MusicBrainzReleaseSummaryDto
import com.personal.tunevault.data.remote.musicbrainz.MusicBrainzTrackDto
import com.personal.tunevault.domain.model.AlbumReleaseSummary
import com.personal.tunevault.domain.model.ReleaseTracklistInspection
import com.personal.tunevault.domain.model.SegmentSource
import com.personal.tunevault.domain.model.TimeSegment
import com.personal.tunevault.domain.model.TracklistCandidate
import com.personal.tunevault.domain.model.TracklistQuery
import com.personal.tunevault.domain.service.ReleaseCatalogGateway
import com.personal.tunevault.domain.service.TracklistProvider
import java.util.Locale
import javax.inject.Inject
import kotlin.math.abs

/**
 * Strategy 3 (RN-B03, ADR-03 item 3): Integrates with MusicBrainz WS/2 and Cover Art Archive.
 *
 * Implements [ReleaseCatalogGateway] for the two-step on-demand Studio flow:
 * - Step 1 ([searchReleases]): returns lightweight release summaries in 1 HTTP call.
 * - Step 2 ([inspectReleaseTracklists]): fetches recordings/durations once for the chosen release,
 *   filters non-audio media/tracks, exposes per-disc and all-discs options for multi-disc releases,
 *   and infers duration when exactly 1 track is missing `length` and [targetAudioDurationMs] suffices.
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

    override suspend fun inspectReleaseTracklists(
        releaseId: String,
        targetAudioDurationMs: Long?
    ): AppResult<ReleaseTracklistInspection, DomainError> {
        return when (val detailResult = apiClient.getReleaseDetails(releaseId)) {
            is AppResult.Failure -> detailResult
            is AppResult.Success -> inspectReleaseDetail(detailResult.data, targetAudioDurationMs)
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
                    buildCandidate(detailResult.data, query.totalDurationMs)?.let { candidates += it }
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

    internal fun inspectReleaseDetail(
        detail: MusicBrainzReleaseDetailDto,
        targetAudioDurationMs: Long? = null
    ): AppResult<ReleaseTracklistInspection, DomainError> {
        val safeTargetDurationMs = targetAudioDurationMs?.takeIf { it > 0L }
        val (audioMedia, ignoredNonAudioCount) = partitionAudioMedia(detail.media)
        if (audioMedia.isEmpty()) {
            return AppResult.Failure(
                DomainError.NotFound(
                    "Esta edição contém apenas mídias de vídeo ou dados (sem faixas de áudio) no MusicBrainz."
                )
            )
        }

        val metadata = extractReleaseMetadata(detail, audioMedia.map { it.medium })

        if (audioMedia.size == 1) {
            val single = buildCandidateFromTracks(
                tracks = audioMedia.first().tracks,
                metadata = metadata,
                discLabel = null,
                discNumber = null,
                targetAudioDurationMs = safeTargetDurationMs
            )
            return when (single) {
                is TracklistBuildResult.Valid -> AppResult.Success(
                    ReleaseTracklistInspection(
                        releaseId = detail.id,
                        releaseTitle = metadata.releaseTitle,
                        artistName = metadata.artistName,
                        coverArtUrl = metadata.coverArtUrl,
                        candidates = listOf(single.candidate),
                        recommendedIndex = 0,
                        targetAudioDurationMs = safeTargetDurationMs,
                        ignoredVideoOrDataTrackCount = ignoredNonAudioCount
                    )
                )
                is TracklistBuildResult.IncompleteDurations -> AppResult.Failure(
                    incompleteDurationsError(single.missingCount, single.totalTracks)
                )
                TracklistBuildResult.Empty -> AppResult.Failure(
                    DomainError.NotFound(
                        "Esta edição não possui faixas de áudio cadastradas no MusicBrainz."
                    )
                )
            }
        }

        val validCandidates = mutableListOf<TracklistCandidate>()
        var combinedIncomplete: TracklistBuildResult.IncompleteDurations? = null
        var firstIncomplete: TracklistBuildResult.IncompleteDurations? = null

        audioMedia.forEachIndexed { index, slice ->
            val discNumber = index + 1
            val discTitle = slice.medium.title?.trim()?.takeIf { it.isNotEmpty() }
            val discLabel = if (discTitle != null) {
                "Disco $discNumber ($discTitle)"
            } else {
                "Disco $discNumber"
            }
            when (
                val discResult = buildCandidateFromTracks(
                    tracks = slice.tracks,
                    metadata = metadata,
                    discLabel = discLabel,
                    discNumber = discNumber,
                    targetAudioDurationMs = safeTargetDurationMs
                )
            ) {
                is TracklistBuildResult.Valid -> validCandidates += discResult.candidate
                is TracklistBuildResult.IncompleteDurations -> {
                    if (firstIncomplete == null) firstIncomplete = discResult
                }
                TracklistBuildResult.Empty -> Unit
            }
        }

        val allTracks = audioMedia.flatMap { it.tracks }
        val combinedLabel = "Todos os discos (${audioMedia.size})"
        when (
            val combinedResult = buildCandidateFromTracks(
                tracks = allTracks,
                metadata = metadata,
                discLabel = combinedLabel,
                discNumber = null,
                targetAudioDurationMs = safeTargetDurationMs
            )
        ) {
            is TracklistBuildResult.Valid -> validCandidates += combinedResult.candidate
            is TracklistBuildResult.IncompleteDurations -> combinedIncomplete = combinedResult
            TracklistBuildResult.Empty -> Unit
        }

        if (validCandidates.isEmpty()) {
            val incomplete = combinedIncomplete ?: firstIncomplete
            return if (incomplete != null) {
                AppResult.Failure(incompleteDurationsError(incomplete.missingCount, incomplete.totalTracks))
            } else {
                AppResult.Failure(
                    DomainError.NotFound("Esta edição não possui faixas de áudio válidas no MusicBrainz.")
                )
            }
        }

        val recommendedIndex = if (safeTargetDurationMs != null) {
            validCandidates.indices.minWithOrNull(
                compareBy<Int> { abs(validCandidates[it].resolvedOfficialDurationMs - safeTargetDurationMs) }
                    .thenBy { validCandidates[it].estimatedTrackCount }
            ) ?: 0
        } else {
            val allDiscsIdx = validCandidates.indexOfFirst { it.discNumber == null }
            if (allDiscsIdx >= 0) allDiscsIdx else 0
        }

        return AppResult.Success(
            ReleaseTracklistInspection(
                releaseId = detail.id,
                releaseTitle = metadata.releaseTitle,
                artistName = metadata.artistName,
                coverArtUrl = metadata.coverArtUrl,
                candidates = validCandidates,
                recommendedIndex = recommendedIndex,
                targetAudioDurationMs = safeTargetDurationMs,
                ignoredVideoOrDataTrackCount = ignoredNonAudioCount
            )
        )
    }

    internal fun buildCandidate(
        detail: MusicBrainzReleaseDetailDto,
        targetAudioDurationMs: Long? = null
    ): TracklistCandidate? {
        val (audioMedia, _) = partitionAudioMedia(detail.media)
        if (audioMedia.isEmpty()) return null

        val metadata = extractReleaseMetadata(detail, audioMedia.map { it.medium })
        val allTracks = audioMedia.flatMap { it.tracks }
        val result = buildCandidateFromTracks(
            tracks = allTracks,
            metadata = metadata,
            discLabel = null,
            discNumber = null,
            targetAudioDurationMs = targetAudioDurationMs?.takeIf { it > 0L }
        )
        return (result as? TracklistBuildResult.Valid)?.candidate
    }

    private fun partitionAudioMedia(
        rawMedia: List<MusicBrainzMediaDto>
    ): Pair<List<AudioMediumSlice>, Int> {
        val sortedMedia = rawMedia.sortedBy { it.position ?: Int.MAX_VALUE }
        val audioMedia = mutableListOf<AudioMediumSlice>()
        var ignoredCount = 0

        for (medium in sortedMedia) {
            if (isNonAudioMediumFormat(medium.format)) {
                ignoredCount += medium.tracks.size.coerceAtLeast(medium.trackCount ?: 0)
                continue
            }
            val sortedTracks = medium.tracks.sortedBy { it.position ?: Int.MAX_VALUE }
            val audioTracks = mutableListOf<MusicBrainzTrackDto>()
            for (track in sortedTracks) {
                if (isNonAudioTrack(track)) {
                    ignoredCount += 1
                } else {
                    audioTracks += track
                }
            }
            if (audioTracks.isNotEmpty()) {
                audioMedia += AudioMediumSlice(medium = medium, tracks = audioTracks)
            }
        }
        return audioMedia to ignoredCount
    }

    private fun buildCandidateFromTracks(
        tracks: List<MusicBrainzTrackDto>,
        metadata: ReleaseMetadata,
        discLabel: String?,
        discNumber: Int?,
        targetAudioDurationMs: Long?
    ): TracklistBuildResult {
        if (tracks.isEmpty()) return TracklistBuildResult.Empty

        val rawLengths = tracks.map { track ->
            (track.length ?: track.recording?.length)?.takeIf { it > 0L }
        }
        val missingIndices = rawLengths.indices.filter { rawLengths[it] == null }

        val inferredIndex: Int?
        val inferredDurationMs: Long?
        when (missingIndices.size) {
            0 -> {
                inferredIndex = null
                inferredDurationMs = null
            }
            1 -> {
                val sumKnownMs = rawLengths.filterNotNull().sum()
                if (targetAudioDurationMs != null && targetAudioDurationMs > sumKnownMs + MIN_INFERRED_TRACK_MS) {
                    inferredIndex = missingIndices.first()
                    inferredDurationMs = targetAudioDurationMs - sumKnownMs
                } else {
                    return TracklistBuildResult.IncompleteDurations(missingCount = 1, totalTracks = tracks.size)
                }
            }
            else -> {
                return TracklistBuildResult.IncompleteDurations(
                    missingCount = missingIndices.size,
                    totalTracks = tracks.size
                )
            }
        }

        val segments = ArrayList<TimeSegment>(tracks.size)
        var cursorMs = 0L

        for (i in tracks.indices) {
            val track = tracks[i]
            val isEstimated = i == inferredIndex
            val durationMs = if (isEstimated) inferredDurationMs!! else rawLengths[i]!!
            val title = track.title
                .ifBlank { track.recording?.title.orEmpty() }
                .trim()
                .ifBlank { "Track ${i + 1}" }

            val startMs = cursorMs
            val endMs = cursorMs + durationMs
            segments += TimeSegment(
                title = title,
                startMs = startMs,
                endMs = endMs,
                source = SegmentSource.MUSICBRAINZ,
                referenceDurationMs = durationMs,
                isDurationEstimated = isEstimated
            )
            cursorMs = endMs
        }

        val scopePart = if (discLabel != null) " • $discLabel" else ""
        val providerLabel = "${metadata.labelPrefix}$scopePart (${formatTrackCount(segments.size)})"

        return TracklistBuildResult.Valid(
            TracklistCandidate(
                providerLabel = providerLabel,
                coverArtUrl = metadata.coverArtUrl,
                segments = segments,
                source = SegmentSource.MUSICBRAINZ,
                releaseId = metadata.releaseId,
                releaseYear = metadata.year,
                country = metadata.country,
                mediaFormat = metadata.mediaFormat,
                discLabel = discLabel,
                discNumber = discNumber,
                officialTotalDurationMs = cursorMs,
                estimatedTrackCount = if (inferredIndex != null) 1 else 0
            )
        )
    }

    private fun extractReleaseMetadata(
        detail: MusicBrainzReleaseDetailDto,
        audioMedia: List<MusicBrainzMediaDto>
    ): ReleaseMetadata {
        val releaseTitle = detail.title.trim().ifBlank { "Álbum sem título" }
        val artistName = formatArtistCredit(detail.artistCredit)
        val year = detail.date?.trim()?.take(4)?.takeIf { it.isNotEmpty() }
        val country = detail.country?.trim()?.takeIf { it.isNotEmpty() }
        val mediaFormat = formatMediaSummary(audioMedia)
        val coverArtUrl = if (detail.coverArtArchive?.front == false) {
            null
        } else {
            apiClient.buildCoverArtUrl(detail.id)
        }
        val labelDetails = listOfNotNull(country, year, mediaFormat).joinToString(separator = " ")
        val labelPrefix = if (labelDetails.isNotEmpty()) {
            "MusicBrainz: $labelDetails"
        } else {
            "MusicBrainz: $releaseTitle"
        }
        return ReleaseMetadata(
            releaseId = detail.id,
            releaseTitle = releaseTitle,
            artistName = artistName,
            year = year,
            country = country,
            mediaFormat = mediaFormat,
            coverArtUrl = coverArtUrl,
            labelPrefix = labelPrefix
        )
    }

    private fun incompleteDurationsError(missingCount: Int, totalTracks: Int): DomainError.NotFound =
        DomainError.NotFound(
            "Esta edição não possui durações completas no MusicBrainz ($missingCount de $totalTracks faixa(s) sem duração cadastrada). Selecione outra edição ou use Descrição/Comentários."
        )

    private fun isNonAudioMediumFormat(rawFormat: String?): Boolean {
        val norm = rawFormat?.trim()?.uppercase(Locale.ROOT) ?: return false
        if (norm.isEmpty()) return false
        if (norm.contains("DVD-AUDIO") || norm.contains("BLU-RAY AUDIO") || norm.contains("PURE AUDIO")) {
            return false
        }
        return norm in NON_AUDIO_FORMATS
    }

    private fun isNonAudioTrack(track: MusicBrainzTrackDto): Boolean {
        if (track.recording?.video == true) return true
        if (track.title.trim().equals(DATA_TRACK_MARKER, ignoreCase = true)) return true
        if (track.recording?.title?.trim()?.equals(DATA_TRACK_MARKER, ignoreCase = true) == true) return true
        return false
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

    private data class AudioMediumSlice(
        val medium: MusicBrainzMediaDto,
        val tracks: List<MusicBrainzTrackDto>
    )

    private data class ReleaseMetadata(
        val releaseId: String,
        val releaseTitle: String,
        val artistName: String?,
        val year: String?,
        val country: String?,
        val mediaFormat: String?,
        val coverArtUrl: String?,
        val labelPrefix: String
    )

    private sealed interface TracklistBuildResult {
        data class Valid(val candidate: TracklistCandidate) : TracklistBuildResult
        data class IncompleteDurations(val missingCount: Int, val totalTracks: Int) : TracklistBuildResult
        data object Empty : TracklistBuildResult
    }

    companion object {
        const val MAX_RELEASES = 5
        const val MIN_INFERRED_TRACK_MS = 5_000L
        private const val DATA_TRACK_MARKER = "[data track]"

        private val NON_AUDIO_FORMATS = setOf(
            "DVD",
            "DVD-VIDEO",
            "DVD-ROM",
            "DVD-R",
            "HD-DVD",
            "HD DVD",
            "BLU-RAY",
            "BLU-RAY-R",
            "BD",
            "BD-R",
            "VCD",
            "SVCD",
            "CD-ROM",
            "CD-I",
            "LASERDISC",
            "VHS",
            "BETAMAX",
            "UMD",
            "DATA CD"
        )
    }
}
