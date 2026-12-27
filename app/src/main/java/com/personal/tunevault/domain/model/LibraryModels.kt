package com.personal.tunevault.domain.model

import com.personal.tunevault.domain.util.AudioQualityClassifier

/**
 * Indexed offline media item stored in a public SAF folder.
 * `relativePath == ""` represents the root ("Pasta Geral").
 */
data class MediaItem(
    val id: Long = 0L,
    val documentUri: String,
    val relativePath: String,
    val fileName: String,
    val title: String,
    val artist: String? = null,
    val album: String? = null,
    val trackNumber: Int? = null,
    val mediaType: MediaType,
    val durationMs: Long,
    val fileSizeBytes: Long,
    val partialHashHex: String,
    val thumbnailPath: String? = null,
    val sourceYoutubeId: String? = null,
    val rawDescription: String? = null,
    val lastPlayedPositionMs: Long = 0L,
    val chapterCount: Int = 0,
    val isMissing: Boolean = false,
    val createdAtEpochMs: Long = 0L,
    val audioCodec: String? = null,
    val audioBitrateKbps: Int? = null
) {
    init {
        require(durationMs >= 0L) { "durationMs cannot be negative: $durationMs" }
        require(fileSizeBytes >= 0L) { "fileSizeBytes cannot be negative: $fileSizeBytes" }
        require(lastPlayedPositionMs >= 0L) {
            "lastPlayedPositionMs cannot be negative: $lastPlayedPositionMs"
        }
        require(chapterCount >= 0) { "chapterCount cannot be negative: $chapterCount" }
    }

    val isInGeneralFolder: Boolean
        get() = relativePath.isEmpty()

    val hasChapters: Boolean
        get() = chapterCount > 0

    val audioQualityTier: AudioQualityTier
        get() = AudioQualityClassifier.classify(audioCodec, audioBitrateKbps)

    val compactQualityLabel: String?
        get() = AudioQualityClassifier.formatBadge(audioCodec, audioBitrateKbps, audioQualityTier)

    val detailedQualityLabel: String?
        get() = AudioQualityClassifier.formatDetailedLabel(audioCodec, audioBitrateKbps, audioQualityTier)
}

/**
 * Clickable chapter or bookmark persisted inside `media_chapters` (RN-E04).
 */
data class MediaChapter(
    val id: Long = 0L,
    val mediaId: Long,
    val title: String,
    val startMs: Long,
    val endMs: Long? = null,
    val source: SegmentSource,
    val orderIndex: Int = 0
) {
    init {
        require(startMs >= 0L) { "startMs cannot be negative: $startMs" }
        require(endMs == null || endMs > startMs) {
            "endMs ($endMs) must be greater than startMs ($startMs)"
        }
        require(orderIndex >= 0) { "orderIndex cannot be negative: $orderIndex" }
    }

    fun toTimeSegment(): TimeSegment = TimeSegment(
        title = title,
        startMs = startMs,
        endMs = endMs,
        source = source
    )
}

data class Playlist(
    val id: Long = 0L,
    val name: String,
    val description: String? = null,
    val itemCount: Int = 0,
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L
) {
    init {
        require(name.isNotBlank()) { "Playlist name cannot be blank" }
        require(itemCount >= 0) { "itemCount cannot be negative: $itemCount" }
    }
}

data class PlaylistWithItems(
    val playlist: Playlist,
    val items: List<MediaItem>
)

data class MonitoredRoot(
    val id: Long = 0L,
    val treeUri: String,
    val displayName: String,
    val isPrimaryRoot: Boolean,
    val addedAtEpochMs: Long = 0L
)
