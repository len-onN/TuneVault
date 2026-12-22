package com.personal.tunevault.data.remote.musicbrainz

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class MusicBrainzReleaseSearchResponseDto(
    val created: String? = null,
    val count: Int? = null,
    val offset: Int? = null,
    val releases: List<MusicBrainzReleaseSummaryDto> = emptyList()
)

@Serializable
data class MusicBrainzReleaseSummaryDto(
    val id: String,
    val title: String,
    val score: Int? = null,
    val status: String? = null,
    val date: String? = null,
    val country: String? = null,
    @SerialName("track-count")
    val trackCount: Int? = null,
    @SerialName("artist-credit")
    val artistCredit: List<MusicBrainzArtistCreditDto> = emptyList(),
    @SerialName("release-group")
    val releaseGroup: MusicBrainzReleaseGroupDto? = null,
    @SerialName("cover-art-archive")
    val coverArtArchive: MusicBrainzCoverArtInfoDto? = null,
    val media: List<MusicBrainzMediaDto> = emptyList()
)

@Serializable
data class MusicBrainzReleaseDetailDto(
    val id: String,
    val title: String,
    val status: String? = null,
    val date: String? = null,
    val country: String? = null,
    @SerialName("artist-credit")
    val artistCredit: List<MusicBrainzArtistCreditDto> = emptyList(),
    @SerialName("cover-art-archive")
    val coverArtArchive: MusicBrainzCoverArtInfoDto? = null,
    val media: List<MusicBrainzMediaDto> = emptyList()
)

@Serializable
data class MusicBrainzArtistCreditDto(
    val name: String? = null,
    val joinphrase: String? = null,
    val artist: MusicBrainzArtistDto? = null
)

@Serializable
data class MusicBrainzArtistDto(
    val id: String? = null,
    val name: String? = null,
    @SerialName("sort-name")
    val sortName: String? = null
)

@Serializable
data class MusicBrainzReleaseGroupDto(
    val id: String? = null,
    val title: String? = null,
    @SerialName("primary-type")
    val primaryType: String? = null,
    @SerialName("first-release-date")
    val firstReleaseDate: String? = null
)

@Serializable
data class MusicBrainzCoverArtInfoDto(
    val artwork: Boolean = false,
    val count: Int = 0,
    val front: Boolean = false,
    val back: Boolean = false
)

@Serializable
data class MusicBrainzMediaDto(
    val position: Int? = null,
    val format: String? = null,
    val title: String? = null,
    @SerialName("track-count")
    val trackCount: Int? = null,
    val tracks: List<MusicBrainzTrackDto> = emptyList()
)

@Serializable
data class MusicBrainzTrackDto(
    val id: String? = null,
    val number: String? = null,
    val position: Int? = null,
    val title: String = "",
    val length: Long? = null,
    val recording: MusicBrainzRecordingDto? = null
)

@Serializable
data class MusicBrainzRecordingDto(
    val id: String? = null,
    val title: String? = null,
    val length: Long? = null,
    val video: Boolean? = null
)

@Serializable
data class MusicBrainzErrorDto(
    val error: String? = null,
    val help: String? = null
)
