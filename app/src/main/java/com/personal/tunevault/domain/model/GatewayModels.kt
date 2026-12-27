package com.personal.tunevault.domain.model

data class TracklistQuery(
    val youtubeUrl: String? = null,
    val youtubeId: String? = null,
    val rawDescription: String? = null,
    val nativeChapters: List<TimeSegment> = emptyList(),
    val artistQuery: String? = null,
    val albumQuery: String? = null,
    val pastedText: String? = null,
    val totalDurationMs: Long? = null
)

/**
 * Candidate tracklist returned by any [com.personal.tunevault.domain.service.TracklistProvider].
 */
data class TracklistCandidate(
    val providerLabel: String,
    val coverArtUrl: String? = null,
    val segments: List<TimeSegment>,
    val source: SegmentSource? = null,
    val releaseId: String? = null,
    val releaseYear: String? = null,
    val country: String? = null,
    val mediaFormat: String? = null,
    val discLabel: String? = null,
    val discNumber: Int? = null,
    val officialTotalDurationMs: Long? = null,
    val estimatedTrackCount: Int = segments.count { it.isDurationEstimated }
) {
    val resolvedOfficialDurationMs: Long
        get() = officialTotalDurationMs
            ?: segments.sumOf { it.referenceDurationMs ?: it.durationMs ?: 0L }

    val hasEstimatedDurations: Boolean
        get() = estimatedTrackCount > 0 || segments.any { it.isDurationEstimated }
}

/**
 * Result of inspecting a single release from the catalog (Step 2 of RN-B03).
 * For multi-disc audio editions, exposes per-disc candidates plus an all-discs option
 * generated from the same catalog response without extra HTTP requests.
 */
data class ReleaseTracklistInspection(
    val releaseId: String,
    val releaseTitle: String,
    val artistName: String? = null,
    val coverArtUrl: String? = null,
    val candidates: List<TracklistCandidate>,
    val recommendedIndex: Int = 0,
    val targetAudioDurationMs: Long? = null,
    val ignoredVideoOrDataTrackCount: Int = 0
) {
    init {
        require(candidates.isNotEmpty()) { "ReleaseTracklistInspection requires at least one candidate" }
        require(recommendedIndex in candidates.indices) {
            "recommendedIndex ($recommendedIndex) out of bounds for ${candidates.size} candidates"
        }
    }

    val isMultiDisc: Boolean
        get() = candidates.size > 1

    val recommendedCandidate: TracklistCandidate
        get() = candidates[recommendedIndex]
}

/**
 * Lightweight release summary returned in Step 1 of on-demand album discovery (RN-B03).
 * Track durations are fetched only when the user selects a specific release (Step 2).
 */
data class AlbumReleaseSummary(
    val releaseId: String,
    val title: String,
    val artistName: String? = null,
    val releaseYear: String? = null,
    val country: String? = null,
    val mediaFormat: String? = null,
    val trackCount: Int? = null,
    val coverArtUrl: String? = null
)

data class VideoChapterInfo(
    val title: String,
    val startMs: Long,
    val endMs: Long?
)

data class VideoInfo(
    val youtubeId: String,
    val canonicalUrl: String,
    val title: String,
    val uploader: String? = null,
    val durationMs: Long,
    val thumbnailUrl: String? = null,
    val description: String? = null,
    val availableHeights: List<Int> = emptyList(),
    val chapters: List<VideoChapterInfo> = emptyList(),
    val isPartialPreview: Boolean = false,
    val selectedAudioCodec: String? = null,
    val selectedAudioBitrateKbps: Double? = null,
    val selectedTotalBitrateKbps: Double? = null,
    val selectedAudioSampleRateHz: Int? = null,
    val selectedFormatId: String? = null,
    val selectedVideoCodec: String? = null,
    val availableAudioTracks: List<AudioTrackOption> = emptyList()
) {
    val hasMultipleAudioTracks: Boolean
        get() = availableAudioTracks.size > 1
}

/**
 * Lightweight preview (~200ms via HTTP oEmbed, zero Python process) for single videos (RN-A02 / ADR-06).
 */
data class VideoQuickPreview(
    val youtubeId: String,
    val canonicalUrl: String,
    val title: String,
    val uploader: String? = null,
    val thumbnailUrl: String? = null
)

fun VideoQuickPreview.toPartialVideoInfo(): VideoInfo = VideoInfo(
    youtubeId = youtubeId,
    canonicalUrl = canonicalUrl,
    title = title,
    uploader = uploader,
    durationMs = 0L,
    thumbnailUrl = thumbnailUrl,
    description = null,
    availableHeights = emptyList(),
    chapters = emptyList(),
    isPartialPreview = true
)

data class PlaylistEntryInfo(
    val index: Int,
    val youtubeId: String,
    val canonicalUrl: String,
    val title: String,
    val uploader: String? = null,
    val durationMs: Long = 0L,
    val thumbnailUrl: String? = null,
    val isAvailable: Boolean = true,
    val alreadyInLibrary: Boolean = false
)

data class PlaylistInfo(
    val playlistId: String,
    val canonicalUrl: String,
    val title: String,
    val uploader: String? = null,
    val thumbnailUrl: String? = null,
    val entries: List<PlaylistEntryInfo>,
    val isTruncated: Boolean = false,
    val unavailableCount: Int = 0
) {
    val availableEntries: List<PlaylistEntryInfo>
        get() = entries.filter { it.isAvailable }

    val totalDurationMs: Long
        get() = availableEntries.sumOf { it.durationMs.coerceAtLeast(0L) }
}

data class VideoComment(
    val id: String,
    val author: String,
    val text: String,
    val likeCount: Int = 0,
    val isPinned: Boolean = false
)

data class AudioStreamProbe(
    val audioCodec: String? = null,
    val audioBitrateKbps: Int? = null,
    val sourceFormatId: String? = null,
    val wasReencoded: Boolean = false
)

data class AudioQualityAuditReport(
    val inspectedCount: Int,
    val highOrStandardCount: Int,
    val lowQualityCount: Int,
    val unreadableOrSkippedCount: Int,
    val durationMs: Long
)

data class AudioTrackOption(
    val selectionKey: String,
    val languageCode: String? = null,
    val displayLabel: String,
    val shortChipLabel: String,
    val role: AudioTrackRole = AudioTrackRole.DUBBED,
    val bestBitrateKbps: Int? = null
) {
    val isOriginal: Boolean
        get() = role == AudioTrackRole.ORIGINAL
}

data class PlaybackAudioTrack(
    val id: String,
    val label: String,
    val shortBadge: String,
    val languageCode: String? = null,
    val codec: String? = null,
    val channelCount: Int? = null,
    val bitrateKbps: Int? = null,
    val isSelected: Boolean = false,
    val isDefault: Boolean = false
)

data class DownloadRequest(
    val processId: String,
    val url: String,
    val mode: DownloadMode,
    val outputDirectoryPath: String,
    val videoQuality: VideoQuality? = null,
    val audioFormat: AudioFormat = AudioFormat.AUTO,
    val trimStartMs: Long? = null,
    val trimEndMs: Long? = null,
    val selectedAudioTrackKeys: List<String> = emptyList()
)

sealed interface DownloadProgress {
    data class Progress(
        val percent: Int,
        val etaSeconds: Long? = null,
        val line: String? = null
    ) : DownloadProgress

    data class Completed(val result: DownloadResult) : DownloadProgress

    data class Failed(val message: String, val cause: Throwable? = null) : DownloadProgress

    data object Cancelled : DownloadProgress
}

data class DownloadResult(
    val outputFilePath: String,
    val fileName: String,
    val mediaType: MediaType,
    val durationMs: Long,
    val fileSizeBytes: Long,
    val videoInfo: VideoInfo? = null,
    val audioProbe: AudioStreamProbe = AudioStreamProbe()
)

data class ExtractorUpdateStatus(
    val updated: Boolean,
    val version: String? = null,
    val message: String
)

data class SliceRequest(
    val processId: String,
    val sourceFilePath: String,
    val workDirectoryPath: String,
    val targetTreeUri: String,
    val targetRelativePath: String,
    val albumTitle: String,
    val artistName: String? = null,
    val coverArtPath: String? = null,
    val outputFormat: AudioFormat? = null,
    val segments: List<SliceSegment>
)

sealed interface SliceProgress {
    data class ProcessingTrack(
        val currentTrackIndex: Int,
        val totalTracks: Int,
        val trackTitle: String
    ) : SliceProgress

    data class Completed(val outputs: List<SlicedTrackOutput>) : SliceProgress

    data class Failed(val message: String, val cause: Throwable? = null) : SliceProgress

    data object Cancelled : SliceProgress
}

data class SlicedTrackOutput(
    val segment: SliceSegment,
    val safEntry: SafFileEntry,
    val partialHashHex: String,
    val audioProbe: AudioStreamProbe = AudioStreamProbe()
)

data class SafFileEntry(
    val documentUri: String,
    val relativePath: String,
    val fileName: String,
    val fileSizeBytes: Long,
    val mediaType: MediaType
)

data class SubfolderInspection(
    val relativePath: String,
    val directFileCount: Int,
    val totalFileCount: Int,
    val directSubfolderCount: Int,
    val totalSubfolderCount: Int
) {
    val isEmpty: Boolean
        get() = totalFileCount == 0 && totalSubfolderCount == 0
}

data class LocalMediaMetadata(
    val title: String?,
    val artist: String?,
    val album: String?,
    val trackNumber: Int?,
    val durationMs: Long,
    val audioCodec: String? = null,
    val audioBitrateKbps: Int? = null
)

data class PlaybackState(
    val currentItem: MediaItem? = null,
    val queue: List<MediaItem> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val shuffleEnabled: Boolean = false,
    val sleepTimer: SleepTimerOption = SleepTimerOption.Off,
    val chapters: List<MediaChapter> = emptyList(),
    val isConnected: Boolean = false,
    val audioTracks: List<PlaybackAudioTrack> = emptyList()
) {
    /**
     * Active chapter corresponding to [positionMs], or null when before the first chapter or empty.
     */
    val activeChapter: MediaChapter?
        get() = chapters.lastOrNull { chapter ->
            positionMs >= chapter.startMs && (chapter.endMs == null || positionMs < chapter.endMs)
        }

    val hasMultipleAudioTracks: Boolean
        get() = audioTracks.size > 1

    val activeAudioTrack: PlaybackAudioTrack?
        get() = audioTracks.firstOrNull { it.isSelected } ?: audioTracks.firstOrNull()
}
