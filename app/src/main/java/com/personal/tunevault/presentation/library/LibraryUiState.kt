package com.personal.tunevault.presentation.library

import com.personal.tunevault.domain.model.MediaItem
import com.personal.tunevault.domain.model.MediaType
import com.personal.tunevault.domain.model.Playlist
import com.personal.tunevault.domain.model.PlaylistWithItems
import com.personal.tunevault.presentation.common.FolderManagementUiState

enum class LibraryTab(val label: String) {
    ALL("Tudo"),
    FOLDERS("Pastas"),
    PLAYLISTS("Playlists")
}

enum class MediaFilter(val label: String, val domainType: MediaType?) {
    ALL("Todos", null),
    AUDIO("Músicas", MediaType.AUDIO),
    VIDEO("Vídeos", MediaType.VIDEO)
}

/**
 * Aggregated node for rendering the hierarchical SAF folder tree (RN-D02).
 * `relativePath == ""` represents the root ("Pasta Geral").
 */
data class LibraryFolderSummary(
    val relativePath: String,
    val displayName: String,
    val depth: Int,
    val directCount: Int,
    val recursiveCount: Int,
    val audioCount: Int,
    val videoCount: Int,
    val hasChildFolders: Boolean
) {
    val isGeneralFolder: Boolean
        get() = relativePath.isEmpty()
}

sealed interface LibraryDetailSelection {
    data object None : LibraryDetailSelection
    data class FolderDetail(val relativePath: String) : LibraryDetailSelection
    data class PlaylistDetail(val playlistId: Long) : LibraryDetailSelection
}

data class LibraryUiState(
    val selectedTab: LibraryTab = LibraryTab.ALL,
    val mediaFilter: MediaFilter = MediaFilter.ALL,
    val onlyLowQualityAudio: Boolean = false,
    val lowQualityAudioCount: Int = 0,
    val searchQuery: String = "",
    val isSearchActive: Boolean = false,
    val includeSubfolders: Boolean = false,
    val allMedia: List<MediaItem> = emptyList(),
    val folders: List<LibraryFolderSummary> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val selectedDetail: LibraryDetailSelection = LibraryDetailSelection.None,
    val selectedFolderItems: List<MediaItem> = emptyList(),
    val selectedPlaylistDetail: PlaylistWithItems? = null,
    val allAvailableMediaForPicker: List<MediaItem> = emptyList(),
    val currentlyPlayingMediaId: Long? = null,
    val isCurrentlyPlaying: Boolean = false,
    val primaryRootUri: String? = null,
    val isReconciling: Boolean = false,
    val isCreatingSubfolder: Boolean = false,
    val folderManagement: FolderManagementUiState = FolderManagementUiState(),
    val snackbarMessage: String? = null,
    val errorMessage: String? = null
)
