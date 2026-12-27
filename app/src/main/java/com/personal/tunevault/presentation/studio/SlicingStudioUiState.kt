package com.personal.tunevault.presentation.studio

import com.personal.tunevault.domain.model.AlbumReleaseSummary
import com.personal.tunevault.domain.model.AudioFormat
import com.personal.tunevault.domain.model.AudioQualityTier
import com.personal.tunevault.domain.model.MediaItem
import com.personal.tunevault.domain.model.Playlist
import com.personal.tunevault.domain.model.ReleaseTracklistInspection
import com.personal.tunevault.domain.model.SegmentSource
import com.personal.tunevault.domain.model.SlicingDraft
import com.personal.tunevault.domain.model.SlicingTimeline
import com.personal.tunevault.domain.model.TracklistCandidate
import com.personal.tunevault.domain.service.AlbumSliceWorkState
import com.personal.tunevault.domain.util.AudioQualityClassifier
import com.personal.tunevault.domain.util.FolderPathUtils
import com.personal.tunevault.playback.controller.PreviewPlaybackState
import com.personal.tunevault.presentation.common.FolderManagementUiState

enum class StudioViewMode {
    HUB,
    EDITOR
}

data class MusicBrainzDialogState(
    val isVisible: Boolean = false,
    val artistQuery: String = "",
    val albumQuery: String = "",
    val isLoading: Boolean = false,
    val releases: List<AlbumReleaseSummary> = emptyList(),
    val loadingReleaseId: String? = null,
    val selectedRelease: AlbumReleaseSummary? = null,
    val pendingInspection: ReleaseTracklistInspection? = null,
    val selectedCandidateIndex: Int = 0,
    val hasSearched: Boolean = false,
    val applyOfficialCover: Boolean = true,
    val updateAlbumMetadata: Boolean = true,
    val errorMessage: String? = null
) {
    val isBusy: Boolean
        get() = isLoading || loadingReleaseId != null

    val isSelectingDiscScope: Boolean
        get() = pendingInspection != null && pendingInspection.isMultiDisc
}

data class CalibrationControlsState(
    val introOffsetSecondsText: String = "0.0",
    val interTrackGapSecondsText: String = "0.0",
    val isExpanded: Boolean = false
)

data class CommentsDialogState(
    val isVisible: Boolean = false,
    val youtubeUrlInput: String = "",
    val isLoading: Boolean = false,
    val candidates: List<TracklistCandidate> = emptyList(),
    val hasSearched: Boolean = false,
    val errorMessage: String? = null
)

data class PasteTracklistDialogState(
    val isVisible: Boolean = false,
    val rawText: String = "",
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)

data class DescriptionCandidatesDialogState(
    val isVisible: Boolean = false,
    val candidates: List<TracklistCandidate> = emptyList()
)

data class SegmentEditorDialogState(
    val isVisible: Boolean = false,
    val editingIndex: Int? = null,
    val title: String = "",
    val startText: String = "",
    val endText: String = "",
    val cascadeFollowing: Boolean = false,
    val prevSegmentEndMs: Long? = null,
    val nextSegmentStartMs: Long? = null,
    val audioDurationMs: Long = 0L,
    val validationError: String? = null
) {
    val isEditing: Boolean
        get() = editingIndex != null
}

data class DraftMetadataDialogState(
    val isVisible: Boolean = false,
    val albumTitle: String = "",
    val artistName: String = "",
    val coverArtPath: String = ""
)

data class SliceExportDialogState(
    val isVisible: Boolean = false,
    val targetRelativePath: String = "",
    val createPlaylist: Boolean = true,
    val playlistName: String = "",
    val existingPlaylistId: Long? = null,
    val outputFormat: AudioFormat? = null,
    val deleteSourceAfterSlice: Boolean = false,
    val isCreatingSubfolder: Boolean = false
)

data class LibraryMediaPickerDialogState(
    val isVisible: Boolean = false,
    val searchQuery: String = ""
)

data class SlicingStudioUiState(
    val viewMode: StudioViewMode = StudioViewMode.HUB,
    val drafts: List<SlicingDraft> = emptyList(),
    val libraryMedia: List<MediaItem> = emptyList(),
    val availableFolders: List<String> = emptyList(),
    val stagedFolders: Set<String> = emptySet(),
    val availablePlaylists: List<Playlist> = emptyList(),
    val primaryRootUri: String? = null,
    val activeDraft: SlicingDraft? = null,
    val linkedLibraryMedia: MediaItem? = null,
    val sourceAudioCodec: String? = null,
    val sourceAudioBitrateKbps: Int? = null,
    val realAudioDurationMs: Long = 0L,
    val timeline: SlicingTimeline = SlicingTimeline(totalDurationMs = 0L, segments = emptyList()),
    val previewState: PreviewPlaybackState = PreviewPlaybackState(),
    val focusedTransitionIndex: Int = 0,
    val cascadeEnabled: Boolean = false,
    val calibrationControls: CalibrationControlsState = CalibrationControlsState(),
    val undoCount: Int = 0,
    val lastSegmentSource: SegmentSource = SegmentSource.USER_MANUAL,
    val isLoadingDraft: Boolean = false,
    val isImportingDescription: Boolean = false,
    val isDetectingSilences: Boolean = false,
    val isSavingChapters: Boolean = false,
    val sliceWorkState: AlbumSliceWorkState = AlbumSliceWorkState.Idle,
    val musicBrainzDialog: MusicBrainzDialogState = MusicBrainzDialogState(),
    val commentsDialog: CommentsDialogState = CommentsDialogState(),
    val pasteDialog: PasteTracklistDialogState = PasteTracklistDialogState(),
    val descriptionCandidatesDialog: DescriptionCandidatesDialogState = DescriptionCandidatesDialogState(),
    val segmentEditorDialog: SegmentEditorDialogState = SegmentEditorDialogState(),
    val metadataDialog: DraftMetadataDialogState = DraftMetadataDialogState(),
    val exportDialog: SliceExportDialogState = SliceExportDialogState(),
    val folderManagement: FolderManagementUiState = FolderManagementUiState(),
    val libraryPickerDialog: LibraryMediaPickerDialogState = LibraryMediaPickerDialogState(),
    val snackbarMessage: String? = null,
    val errorMessage: String? = null
) {
    val canUndo: Boolean
        get() = undoCount > 0

    val isSlicing: Boolean
        get() = sliceWorkState is AlbumSliceWorkState.Running

    val hasMultipleSegments: Boolean
        get() = timeline.segments.size >= 2

    val safeFocusedTransitionIndex: Int
        get() = if (timeline.segments.size >= 2) {
            focusedTransitionIndex.coerceIn(0, timeline.segments.lastIndex - 1)
        } else {
            0
        }

    val isLinkedLibraryItem: Boolean
        get() = linkedLibraryMedia != null

    val effectiveDurationMs: Long
        get() = when {
            realAudioDurationMs > 0L -> realAudioDurationMs
            previewState.durationMs > 0L -> previewState.durationMs
            else -> timeline.totalDurationMs
        }

    val showCalibrationCard: Boolean
        get() = timeline.hasReferenceDurations

    val officialTotalDurationMs: Long?
        get() = timeline.officialTotalDurationMs

    val durationDeltaMs: Long?
        get() = officialTotalDurationMs
            ?.takeIf { effectiveDurationMs > 0L }
            ?.let { effectiveDurationMs - it }

    val suggestedExportFolderPath: String?
        get() = FolderPathUtils.suggestArtistAlbumPath(
            artist = activeDraft?.artistName,
            albumOrTitle = activeDraft?.albumTitle
        )

    val sourceAudioQualityTier: AudioQualityTier
        get() = AudioQualityClassifier.classify(sourceAudioCodec, sourceAudioBitrateKbps)

    val sourceDetailedQualityLabel: String?
        get() = AudioQualityClassifier.formatDetailedLabel(
            sourceAudioCodec,
            sourceAudioBitrateKbps,
            sourceAudioQualityTier
        )
}
