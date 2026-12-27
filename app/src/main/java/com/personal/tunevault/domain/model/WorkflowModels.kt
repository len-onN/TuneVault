package com.personal.tunevault.domain.model

data class DownloadTask(
    val id: String,
    val youtubeUrl: String,
    val title: String,
    val mode: DownloadMode,
    val targetRelativePath: String = "",
    val targetPlaylistId: Long? = null,
    val trimStartMs: Long? = null,
    val trimEndMs: Long? = null,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val progressPercent: Int = 0,
    val rawTempFilePath: String? = null,
    val errorMessage: String? = null,
    val requestedQuality: String? = null,
    val createdAtEpochMs: Long = 0L,
    val batchId: String? = null,
    val batchTitle: String? = null,
    val sourcePlaylistUrl: String? = null,
    val albumOverride: String? = null,
    val artistOverride: String? = null,
    val trackNumber: Int? = null,
    val trackTotal: Int? = null,
    val requestedAudioTracks: List<String> = emptyList()
) {
    init {
        require(id.isNotBlank()) { "DownloadTask id cannot be blank" }
        require(progressPercent in 0..100) {
            "progressPercent must be in 0..100: $progressPercent"
        }
        require(trimStartMs == null || trimStartMs >= 0L) {
            "trimStartMs cannot be negative: $trimStartMs"
        }
        require(trimEndMs == null || trimEndMs > (trimStartMs ?: 0L)) {
            "trimEndMs ($trimEndMs) must be greater than trimStartMs (${trimStartMs ?: 0L})"
        }
        require(trackNumber == null || trackNumber >= 1) {
            "trackNumber must be >= 1: $trackNumber"
        }
        require(trackTotal == null || trackTotal >= 1) {
            "trackTotal must be >= 1: $trackTotal"
        }
        require(trackNumber == null || trackTotal == null || trackNumber <= trackTotal) {
            "trackNumber ($trackNumber) cannot exceed trackTotal ($trackTotal)"
        }
    }

    val isTerminal: Boolean
        get() = status == DownloadStatus.COMPLETED ||
            status == DownloadStatus.FAILED ||
            status == DownloadStatus.CANCELLED

    val isPartOfBatch: Boolean
        get() = !batchId.isNullOrBlank()
}

data class SlicingDraft(
    val id: Long = 0L,
    val sourceFilePath: String,
    val sourceYoutubeUrl: String? = null,
    val albumTitle: String,
    val artistName: String? = null,
    val coverArtPath: String? = null,
    val targetRelativePath: String = "",
    val createPlaylist: Boolean = true,
    val segments: List<SliceSegment> = emptyList(),
    val updatedAtEpochMs: Long = 0L
)

/**
 * Defines which slice of the offline library is queued for playback (RN-E01, ADR-05).
 */
sealed interface PlayScope {
    data class All(val mediaTypeFilter: MediaType? = null) : PlayScope
    data class GeneralFolder(val mediaTypeFilter: MediaType? = null) : PlayScope
    data class Folder(
        val relativePath: String,
        val includeSubfolders: Boolean = false,
        val mediaTypeFilter: MediaType? = null
    ) : PlayScope
    data class Playlist(val playlistId: Long) : PlayScope
}

/**
 * Summary emitted by the SAF auto-healing reconciliation scanner (ADR-02, RN-F02).
 */
data class ReconciliationReport(
    val scannedFilesCount: Int,
    val unchangedCount: Int,
    val newlyImportedCount: Int,
    val healedCount: Int,
    val missingCount: Int,
    val durationMs: Long = 0L,
    val missingMediaIds: List<Long> = emptyList()
) {
    init {
        require(scannedFilesCount >= 0) { "scannedFilesCount cannot be negative" }
        require(unchangedCount >= 0) { "unchangedCount cannot be negative" }
        require(newlyImportedCount >= 0) { "newlyImportedCount cannot be negative" }
        require(healedCount >= 0) { "healedCount cannot be negative" }
        require(missingCount >= 0) { "missingCount cannot be negative" }
        require(durationMs >= 0L) { "durationMs cannot be negative" }
    }
}

data class UserPreferences(
    val defaultVideoQuality: VideoQuality = VideoQuality.P720,
    val defaultAudioFormat: AudioFormat = AudioFormat.AUTO,
    val onboardingCompleted: Boolean = false,
    val primaryRootUri: String? = null,
    val ytDlpVersion: String? = null
)
