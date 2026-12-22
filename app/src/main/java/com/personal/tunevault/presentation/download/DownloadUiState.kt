package com.personal.tunevault.presentation.download

import com.personal.tunevault.domain.model.AudioFormat
import com.personal.tunevault.domain.model.DownloadMode
import com.personal.tunevault.domain.model.DownloadStatus
import com.personal.tunevault.domain.model.DownloadTask
import com.personal.tunevault.domain.model.Playlist
import com.personal.tunevault.domain.model.VideoInfo
import com.personal.tunevault.domain.model.VideoQuality
import com.personal.tunevault.domain.util.FolderPathUtils
import com.personal.tunevault.presentation.common.FolderManagementUiState

/**
 * Shared immutable state for [DownloadConfigSheetContent], used both by the main Download tab
 * and by the translucent `ShareReceiverActivity` overlay invoked from Firefox.
 */
data class DownloadConfigState(
    val rawInput: String = "",
    val canonicalUrl: String = "",
    val youtubeId: String = "",
    val isInspecting: Boolean = false,
    val videoInfo: VideoInfo? = null,
    val inspectError: String? = null,
    val selectedMode: DownloadMode = DownloadMode.SINGLE_AUDIO,
    val selectedVideoQuality: VideoQuality = VideoQuality.P720,
    val selectedAudioFormat: AudioFormat = AudioFormat.M4A,
    val trimEnabled: Boolean = false,
    val trimStartText: String = "",
    val trimEndText: String = "",
    val trimError: String? = null,
    val primaryRootUri: String? = null,
    val availableFolders: List<String> = emptyList(),
    val selectedRelativePath: String = "",
    val availablePlaylists: List<Playlist> = emptyList(),
    val selectedPlaylistId: Long? = null,
    val isCreatingFolder: Boolean = false,
    val folderError: String? = null,
    val folderManagement: FolderManagementUiState = FolderManagementUiState(),
    val isCreatingPlaylist: Boolean = false,
    val playlistError: String? = null,
    val isEnqueuing: Boolean = false,
    val enqueueError: String? = null
) {
    val hasValidUrl: Boolean
        get() = canonicalUrl.isNotBlank()

    val needsStorageSetup: Boolean
        get() = primaryRootUri.isNullOrBlank()

    val suggestedFolderPath: String?
        get() = FolderPathUtils.suggestFromVideoMetadata(
            title = videoInfo?.title,
            uploader = videoInfo?.uploader
        )

    val displayTitle: String
        get() = videoInfo?.title?.takeIf { it.isNotBlank() }
            ?: if (youtubeId.isNotBlank()) "YouTube ($youtubeId)" else "Novo download"

    val selectedPlaylistName: String?
        get() = selectedPlaylistId?.let { id ->
            availablePlaylists.firstOrNull { it.id == id }?.name
        }

    val canConfirm: Boolean
        get() = hasValidUrl &&
            !isEnqueuing &&
            !(selectedMode == DownloadMode.SINGLE_AUDIO && trimEnabled && trimError != null) &&
            !(selectedMode != DownloadMode.ALBUM_TO_SLICE && needsStorageSetup)
}

data class DownloadScreenUiState(
    val urlInput: String = "",
    val urlInputError: String? = null,
    val configState: DownloadConfigState = DownloadConfigState(),
    val showConfigSheet: Boolean = false,
    val tasks: List<DownloadTask> = emptyList(),
    val snackbarMessage: String? = null,
    val errorMessage: String? = null
) {
    val hasCompletedTasks: Boolean
        get() = tasks.any { it.status == DownloadStatus.COMPLETED }

    val activeTasksCount: Int
        get() = tasks.count { !it.isTerminal }
}

data class ShareReceiverUiState(
    val sourceRawText: String = "",
    val invalidUrlMessage: String? = null,
    val configState: DownloadConfigState = DownloadConfigState()
)
