package com.personal.tunevault.presentation.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personal.tunevault.core.designsystem.BannerTone
import com.personal.tunevault.core.designsystem.TuneVaultSpacing
import com.personal.tunevault.core.designsystem.TuneVaultStatusBanner
import com.personal.tunevault.core.designsystem.rememberAdaptivePaneTier
import com.personal.tunevault.domain.model.MediaItem
import com.personal.tunevault.domain.model.Playlist
import com.personal.tunevault.domain.model.PlaylistWithItems
import com.personal.tunevault.presentation.common.CreateSubfolderInParentDialog
import com.personal.tunevault.presentation.common.DeleteFolderDialog
import com.personal.tunevault.presentation.common.FolderBreadcrumbBar
import com.personal.tunevault.presentation.common.FolderDeletePromptState
import com.personal.tunevault.presentation.common.RenameFolderDialog

@Composable
fun LibraryRoute(
    onOpenSettings: () -> Unit,
    onOpenMediaInStudio: (Long) -> Unit = {},
    viewModel: LibraryViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LibraryScreen(
        uiState = uiState,
        onSelectTab = viewModel::onSelectTab,
        onSelectMediaFilter = viewModel::onSelectMediaFilter,
        onToggleOnlyLowQualityAudio = viewModel::onToggleOnlyLowQualityAudio,
        onSearchActiveChanged = viewModel::onSearchActiveChanged,
        onSearchQueryChanged = viewModel::onSearchQueryChanged,
        onReconcileLibrary = viewModel::onReconcileLibrary,
        onSelectFolder = viewModel::onSelectFolder,
        onSelectPlaylist = viewModel::onSelectPlaylist,
        onClearDetailSelection = viewModel::onClearDetailSelection,
        onToggleIncludeSubfolders = viewModel::onToggleIncludeSubfolders,
        onPlayAll = viewModel::onPlayAll,
        onPlayFolder = viewModel::onPlayFolder,
        onPlayPlaylist = viewModel::onPlayPlaylist,
        onEnqueueNext = viewModel::onEnqueueNext,
        onEnqueueAtEnd = viewModel::onEnqueueAtEnd,
        onCreateSubfolder = viewModel::onCreateSubfolder,
        onRenameFolder = viewModel::onRenameFolder,
        onRequestDeleteFolder = viewModel::onRequestDeleteFolder,
        onConfirmDeleteFolder = viewModel::onConfirmDeleteFolder,
        onDismissDeleteFolderPrompt = viewModel::onDismissDeleteFolderPrompt,
        onCreatePlaylist = viewModel::onCreatePlaylist,
        onUpdatePlaylist = viewModel::onUpdatePlaylist,
        onDeletePlaylist = viewModel::onDeletePlaylist,
        onAddMediaToPlaylist = viewModel::onAddMediaToPlaylist,
        onAddMultipleMediaToPlaylist = viewModel::onAddMultipleMediaToPlaylist,
        onRemoveMediaFromPlaylist = viewModel::onRemoveMediaFromPlaylist,
        onMovePlaylistItem = viewModel::onMovePlaylistItem,
        onDeleteMedia = viewModel::onDeleteMedia,
        onOpenMediaInStudio = { item -> onOpenMediaInStudio(item.id) },
        onOpenSettings = onOpenSettings,
        onDismissSnackbar = viewModel::onDismissSnackbar,
        onDismissError = viewModel::onDismissError
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    uiState: LibraryUiState,
    onSelectTab: (LibraryTab) -> Unit,
    onSelectMediaFilter: (MediaFilter) -> Unit,
    onSearchActiveChanged: (Boolean) -> Unit,
    onSearchQueryChanged: (String) -> Unit,
    onReconcileLibrary: () -> Unit,
    onSelectFolder: (String) -> Unit,
    onSelectPlaylist: (Long) -> Unit,
    onClearDetailSelection: () -> Unit,
    onToggleIncludeSubfolders: () -> Unit,
    onPlayAll: (startMediaId: Long?, shuffle: Boolean) -> Unit,
    onPlayFolder: (relativePath: String, includeSubfolders: Boolean, startMediaId: Long?, shuffle: Boolean) -> Unit,
    onPlayPlaylist: (playlistId: Long, startMediaId: Long?, shuffle: Boolean) -> Unit,
    onEnqueueNext: (MediaItem) -> Unit,
    onEnqueueAtEnd: (MediaItem) -> Unit,
    onCreateSubfolder: (String) -> Unit,
    onRenameFolder: (oldRelativePath: String, newFolderName: String) -> Unit = { _, _ -> },
    onRequestDeleteFolder: (relativePath: String) -> Unit = {},
    onConfirmDeleteFolder: (relativePath: String, moveContentsToParent: Boolean) -> Unit = { _, _ -> },
    onDismissDeleteFolderPrompt: () -> Unit = {},
    onCreatePlaylist: (name: String, description: String?, initialMediaId: Long?) -> Unit,
    onUpdatePlaylist: (playlistId: Long, name: String, description: String?) -> Unit,
    onDeletePlaylist: (playlistId: Long) -> Unit,
    onAddMediaToPlaylist: (playlistId: Long, mediaId: Long) -> Unit,
    onAddMultipleMediaToPlaylist: (playlistId: Long, mediaIds: List<Long>) -> Unit,
    onRemoveMediaFromPlaylist: (playlistId: Long, mediaId: Long) -> Unit,
    onMovePlaylistItem: (playlistId: Long, fromIndex: Int, toIndex: Int) -> Unit,
    onDeleteMedia: (MediaItem, deletePhysicalFile: Boolean) -> Unit,
    onOpenMediaInStudio: (MediaItem) -> Unit = {},
    onOpenSettings: () -> Unit,
    onDismissSnackbar: () -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier,
    onToggleOnlyLowQualityAudio: () -> Unit = {}
) {
    val twoPane = rememberAdaptivePaneTier().supportsTwoPane
    val snackbarHostState = remember { SnackbarHostState() }

    var showCreateSubfolderDialog by remember { mutableStateOf(false) }
    var subfolderParentHint by remember { mutableStateOf("") }
    var folderPathToRename by remember { mutableStateOf<String?>(null) }
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var pendingInitialMediaForNewPlaylist by remember { mutableStateOf<MediaItem?>(null) }
    var playlistToEdit by remember { mutableStateOf<Playlist?>(null) }
    var playlistToDelete by remember { mutableStateOf<Playlist?>(null) }
    var mediaForPlaylistPicker by remember { mutableStateOf<MediaItem?>(null) }
    var mediaToDelete by remember { mutableStateOf<MediaItem?>(null) }
    var playlistForBulkAdd by remember { mutableStateOf<PlaylistWithItems?>(null) }

    LaunchedEffect(uiState.snackbarMessage) {
        uiState.snackbarMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            onDismissSnackbar()
        }
    }

    // Auto-select default detail pane on tablet Two-Pane layout.
    LaunchedEffect(twoPane, uiState.selectedTab, uiState.selectedDetail, uiState.playlists) {
        if (twoPane && uiState.selectedDetail == LibraryDetailSelection.None) {
            when (uiState.selectedTab) {
                LibraryTab.FOLDERS -> onSelectFolder("")
                LibraryTab.PLAYLISTS -> uiState.playlists.firstOrNull()?.let { onSelectPlaylist(it.id) }
                LibraryTab.ALL -> Unit
            }
        }
    }

    BackHandler(enabled = !twoPane && uiState.selectedDetail != LibraryDetailSelection.None) {
        onClearDetailSelection()
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            LibraryTopBar(
                isSearchActive = uiState.isSearchActive,
                searchQuery = uiState.searchQuery,
                isReconciling = uiState.isReconciling,
                onSearchActiveChanged = onSearchActiveChanged,
                onSearchQueryChanged = onSearchQueryChanged,
                onReconcileLibrary = onReconcileLibrary
            )

            PrimaryTabRow(selectedTabIndex = uiState.selectedTab.ordinal) {
                LibraryTab.entries.forEach { tab ->
                    Tab(
                        selected = tab == uiState.selectedTab,
                        onClick = { onSelectTab(tab) },
                        text = {
                            Text(
                                text = tab.label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    )
                }
            }

            if (uiState.selectedTab != LibraryTab.PLAYLISTS) {
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = TuneVaultSpacing.Large, vertical = TuneVaultSpacing.Small),
                    horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
                ) {
                    items(MediaFilter.entries) { filter ->
                        FilterChip(
                            selected = uiState.mediaFilter == filter,
                            onClick = { onSelectMediaFilter(filter) },
                            label = { Text(filter.label) }
                        )
                    }
                    if (uiState.lowQualityAudioCount > 0) {
                        item(key = "low_quality_filter") {
                            FilterChip(
                                selected = uiState.onlyLowQualityAudio,
                                onClick = onToggleOnlyLowQualityAudio,
                                label = { Text("⚠️ Baixa qualidade (${uiState.lowQualityAudioCount})") },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.errorContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onErrorContainer
                                )
                            )
                        }
                    }
                }
            }

            uiState.errorMessage?.let { errorMsg ->
                TuneVaultStatusBanner(
                    message = errorMsg,
                    tone = BannerTone.ERROR,
                    onDismiss = onDismissError,
                    modifier = Modifier.padding(
                        horizontal = TuneVaultSpacing.Large,
                        vertical = TuneVaultSpacing.ExtraSmall
                    )
                )
            }

            if (uiState.primaryRootUri.isNullOrBlank()) {
                TuneVaultStatusBanner(
                    message = "Configure sua pasta raiz SAF para sincronizar e criar subpastas.",
                    tone = BannerTone.INFO,
                    modifier = Modifier
                        .padding(horizontal = TuneVaultSpacing.Large, vertical = TuneVaultSpacing.Small)
                )
                TextButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.padding(horizontal = TuneVaultSpacing.Large)
                ) {
                    Text("Abrir Ajustes")
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                when (uiState.selectedTab) {
                    LibraryTab.ALL -> {
                        AllMediaContent(
                            items = uiState.allMedia,
                            currentMediaId = uiState.currentlyPlayingMediaId,
                            isPlaying = uiState.isCurrentlyPlaying,
                            searchQuery = uiState.searchQuery,
                            onPlayAll = { onPlayAll(null, false) },
                            onShuffleAll = { onPlayAll(null, true) },
                            onItemClick = { item -> onPlayAll(item.id, false) },
                            onEnqueueNext = onEnqueueNext,
                            onEnqueueAtEnd = onEnqueueAtEnd,
                            onAddToPlaylist = { mediaForPlaylistPicker = it },
                            onOpenInStudio = onOpenMediaInStudio,
                            onDeleteRequest = { mediaToDelete = it }
                        )
                    }

                    LibraryTab.FOLDERS -> {
                        val selectedFolderPath = (uiState.selectedDetail as? LibraryDetailSelection.FolderDetail)
                            ?.relativePath
                        val canManageFolders = !uiState.primaryRootUri.isNullOrBlank() &&
                            !uiState.folderManagement.isBusy
                        if (twoPane) {
                            Row(modifier = Modifier.fillMaxSize()) {
                                FolderListPane(
                                    folders = uiState.folders,
                                    selectedFolderPath = selectedFolderPath,
                                    canManageFolders = canManageFolders,
                                    isBusy = uiState.folderManagement.isBusy,
                                    onSelectFolder = onSelectFolder,
                                    onPlayFolderDirect = { path -> onPlayFolder(path, false, null, false) },
                                    onCreateSubfolderHere = { parentPath ->
                                        subfolderParentHint = parentPath
                                        showCreateSubfolderDialog = true
                                    },
                                    onRenameFolder = { path -> folderPathToRename = path },
                                    onDeleteFolder = onRequestDeleteFolder,
                                    onNewSubfolderClick = {
                                        subfolderParentHint = selectedFolderPath.orEmpty()
                                        showCreateSubfolderDialog = true
                                    },
                                    modifier = Modifier
                                        .weight(0.42f)
                                        .fillMaxHeight()
                                )
                                VerticalDivider()
                                FolderDetailPane(
                                    relativePath = selectedFolderPath.orEmpty(),
                                    items = uiState.selectedFolderItems,
                                    includeSubfolders = uiState.includeSubfolders,
                                    currentMediaId = uiState.currentlyPlayingMediaId,
                                    isPlaying = uiState.isCurrentlyPlaying,
                                    showBackButton = false,
                                    canManageFolders = canManageFolders,
                                    onBack = onClearDetailSelection,
                                    onNavigateToFolder = onSelectFolder,
                                    onCreateSubfolderHere = { parentPath ->
                                        subfolderParentHint = parentPath
                                        showCreateSubfolderDialog = true
                                    },
                                    onRenameFolder = { path -> folderPathToRename = path },
                                    onDeleteFolder = onRequestDeleteFolder,
                                    onToggleIncludeSubfolders = onToggleIncludeSubfolders,
                                    onPlayFolder = {
                                        onPlayFolder(selectedFolderPath.orEmpty(), uiState.includeSubfolders, null, false)
                                    },
                                    onShuffleFolder = {
                                        onPlayFolder(selectedFolderPath.orEmpty(), uiState.includeSubfolders, null, true)
                                    },
                                    onItemClick = { item ->
                                        onPlayFolder(selectedFolderPath.orEmpty(), uiState.includeSubfolders, item.id, false)
                                    },
                                    onEnqueueNext = onEnqueueNext,
                                    onEnqueueAtEnd = onEnqueueAtEnd,
                                    onAddToPlaylist = { mediaForPlaylistPicker = it },
                                    onOpenInStudio = onOpenMediaInStudio,
                                    onDeleteRequest = { mediaToDelete = it },
                                    modifier = Modifier
                                        .weight(0.58f)
                                        .fillMaxHeight()
                                )
                            }
                        } else if (selectedFolderPath != null) {
                            FolderDetailPane(
                                relativePath = selectedFolderPath,
                                items = uiState.selectedFolderItems,
                                includeSubfolders = uiState.includeSubfolders,
                                currentMediaId = uiState.currentlyPlayingMediaId,
                                isPlaying = uiState.isCurrentlyPlaying,
                                showBackButton = true,
                                canManageFolders = canManageFolders,
                                onBack = onClearDetailSelection,
                                onNavigateToFolder = onSelectFolder,
                                onCreateSubfolderHere = { parentPath ->
                                    subfolderParentHint = parentPath
                                    showCreateSubfolderDialog = true
                                },
                                onRenameFolder = { path -> folderPathToRename = path },
                                onDeleteFolder = onRequestDeleteFolder,
                                onToggleIncludeSubfolders = onToggleIncludeSubfolders,
                                onPlayFolder = {
                                    onPlayFolder(selectedFolderPath, uiState.includeSubfolders, null, false)
                                },
                                onShuffleFolder = {
                                    onPlayFolder(selectedFolderPath, uiState.includeSubfolders, null, true)
                                },
                                onItemClick = { item ->
                                    onPlayFolder(selectedFolderPath, uiState.includeSubfolders, item.id, false)
                                },
                                onEnqueueNext = onEnqueueNext,
                                onEnqueueAtEnd = onEnqueueAtEnd,
                                onAddToPlaylist = { mediaForPlaylistPicker = it },
                                onOpenInStudio = onOpenMediaInStudio,
                                onDeleteRequest = { mediaToDelete = it },
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            FolderListPane(
                                folders = uiState.folders,
                                selectedFolderPath = null,
                                canManageFolders = canManageFolders,
                                isBusy = uiState.folderManagement.isBusy,
                                onSelectFolder = onSelectFolder,
                                onPlayFolderDirect = { path -> onPlayFolder(path, false, null, false) },
                                onCreateSubfolderHere = { parentPath ->
                                    subfolderParentHint = parentPath
                                    showCreateSubfolderDialog = true
                                },
                                onRenameFolder = { path -> folderPathToRename = path },
                                onDeleteFolder = onRequestDeleteFolder,
                                onNewSubfolderClick = {
                                    subfolderParentHint = ""
                                    showCreateSubfolderDialog = true
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }

                    LibraryTab.PLAYLISTS -> {
                        val selectedPlaylistId = (uiState.selectedDetail as? LibraryDetailSelection.PlaylistDetail)
                            ?.playlistId
                        if (twoPane) {
                            Row(modifier = Modifier.fillMaxSize()) {
                                PlaylistListPane(
                                    playlists = uiState.playlists,
                                    selectedPlaylistId = selectedPlaylistId,
                                    onSelectPlaylist = onSelectPlaylist,
                                    onPlayPlaylistDirect = { id -> onPlayPlaylist(id, null, false) },
                                    onCreateClick = {
                                        pendingInitialMediaForNewPlaylist = null
                                        showCreatePlaylistDialog = true
                                    },
                                    onEditPlaylist = { playlistToEdit = it },
                                    onDeletePlaylist = { playlistToDelete = it },
                                    modifier = Modifier
                                        .weight(0.42f)
                                        .fillMaxHeight()
                                )
                                VerticalDivider()
                                PlaylistDetailPane(
                                    playlistWithItems = uiState.selectedPlaylistDetail,
                                    currentMediaId = uiState.currentlyPlayingMediaId,
                                    isPlaying = uiState.isCurrentlyPlaying,
                                    showBackButton = false,
                                    onBack = onClearDetailSelection,
                                    onPlayPlaylist = { id -> onPlayPlaylist(id, null, false) },
                                    onShufflePlaylist = { id -> onPlayPlaylist(id, null, true) },
                                    onItemClick = { id, item -> onPlayPlaylist(id, item.id, false) },
                                    onAddItemsClick = { playlistForBulkAdd = it },
                                    onRemoveItem = onRemoveMediaFromPlaylist,
                                    onMoveItem = onMovePlaylistItem,
                                    onEnqueueNext = onEnqueueNext,
                                    onEnqueueAtEnd = onEnqueueAtEnd,
                                    onAddToOtherPlaylist = { mediaForPlaylistPicker = it },
                                    onOpenInStudio = onOpenMediaInStudio,
                                    onDeleteMediaRequest = { mediaToDelete = it },
                                    modifier = Modifier
                                        .weight(0.58f)
                                        .fillMaxHeight()
                                )
                            }
                        } else if (selectedPlaylistId != null) {
                            PlaylistDetailPane(
                                playlistWithItems = uiState.selectedPlaylistDetail,
                                currentMediaId = uiState.currentlyPlayingMediaId,
                                isPlaying = uiState.isCurrentlyPlaying,
                                showBackButton = true,
                                onBack = onClearDetailSelection,
                                onPlayPlaylist = { id -> onPlayPlaylist(id, null, false) },
                                onShufflePlaylist = { id -> onPlayPlaylist(id, null, true) },
                                onItemClick = { id, item -> onPlayPlaylist(id, item.id, false) },
                                onAddItemsClick = { playlistForBulkAdd = it },
                                onRemoveItem = onRemoveMediaFromPlaylist,
                                onMoveItem = onMovePlaylistItem,
                                onEnqueueNext = onEnqueueNext,
                                onEnqueueAtEnd = onEnqueueAtEnd,
                                onAddToOtherPlaylist = { mediaForPlaylistPicker = it },
                                onOpenInStudio = onOpenMediaInStudio,
                                onDeleteMediaRequest = { mediaToDelete = it },
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            PlaylistListPane(
                                playlists = uiState.playlists,
                                selectedPlaylistId = null,
                                onSelectPlaylist = onSelectPlaylist,
                                onPlayPlaylistDirect = { id -> onPlayPlaylist(id, null, false) },
                                onCreateClick = {
                                    pendingInitialMediaForNewPlaylist = null
                                    showCreatePlaylistDialog = true
                                },
                                onEditPlaylist = { playlistToEdit = it },
                                onDeletePlaylist = { playlistToDelete = it },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCreateSubfolderDialog) {
        CreateSubfolderInParentDialog(
            parentPath = subfolderParentHint,
            onDismiss = { showCreateSubfolderDialog = false },
            onConfirm = { fullPath ->
                showCreateSubfolderDialog = false
                onCreateSubfolder(fullPath)
            }
        )
    }

    folderPathToRename?.let { targetPath ->
        RenameFolderDialog(
            currentRelativePath = targetPath,
            onDismiss = { folderPathToRename = null },
            onConfirm = { newName ->
                folderPathToRename = null
                onRenameFolder(targetPath, newName)
            }
        )
    }

    if (uiState.folderManagement.deletePrompt != FolderDeletePromptState.Idle) {
        val deletingPath = when (val prompt = uiState.folderManagement.deletePrompt) {
            is FolderDeletePromptState.Inspecting -> prompt.relativePath
            is FolderDeletePromptState.Ready -> prompt.inspection.relativePath
            FolderDeletePromptState.Idle -> ""
        }
        DeleteFolderDialog(
            promptState = uiState.folderManagement.deletePrompt,
            onDismiss = onDismissDeleteFolderPrompt,
            onConfirmDelete = { moveToParent ->
                onConfirmDeleteFolder(deletingPath, moveToParent)
            }
        )
    }

    if (showCreatePlaylistDialog) {
        val initialMedia = pendingInitialMediaForNewPlaylist
        PlaylistEditorDialog(
            title = "Nova Playlist",
            confirmLabel = "Criar",
            onDismiss = {
                showCreatePlaylistDialog = false
                pendingInitialMediaForNewPlaylist = null
            },
            onConfirm = { name, desc ->
                showCreatePlaylistDialog = false
                pendingInitialMediaForNewPlaylist = null
                onCreatePlaylist(name, desc, initialMedia?.id)
            }
        )
    }

    playlistToEdit?.let { playlist ->
        PlaylistEditorDialog(
            title = "Editar Playlist",
            initialName = playlist.name,
            initialDescription = playlist.description.orEmpty(),
            confirmLabel = "Salvar",
            onDismiss = { playlistToEdit = null },
            onConfirm = { name, desc ->
                playlistToEdit = null
                onUpdatePlaylist(playlist.id, name, desc)
            }
        )
    }

    playlistToDelete?.let { playlist ->
        AlertDialog(
            onDismissRequest = { playlistToDelete = null },
            title = { Text("Excluir playlist?") },
            text = {
                Text(
                    "A playlist \"${playlist.name}\" será removida. Seus arquivos de mídia permanecerão intactos nas pastas."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        playlistToDelete = null
                        onDeletePlaylist(playlist.id)
                    }
                ) {
                    Text("Excluir")
                }
            },
            dismissButton = {
                TextButton(onClick = { playlistToDelete = null }) {
                    Text("Cancelar")
                }
            }
        )
    }

    mediaForPlaylistPicker?.let { item ->
        AddToPlaylistDialog(
            mediaItem = item,
            playlists = uiState.playlists,
            onDismiss = { mediaForPlaylistPicker = null },
            onSelectPlaylist = { playlist ->
                mediaForPlaylistPicker = null
                onAddMediaToPlaylist(playlist.id, item.id)
            },
            onCreateNewPlaylist = {
                mediaForPlaylistPicker = null
                pendingInitialMediaForNewPlaylist = item
                showCreatePlaylistDialog = true
            }
        )
    }

    playlistForBulkAdd?.let { detail ->
        PickMediaForPlaylistDialog(
            playlistName = detail.playlist.name,
            availableMedia = uiState.allAvailableMediaForPicker,
            alreadyInPlaylistIds = detail.items.mapTo(hashSetOf()) { it.id },
            onDismiss = { playlistForBulkAdd = null },
            onConfirm = { selectedIds ->
                playlistForBulkAdd = null
                onAddMultipleMediaToPlaylist(detail.playlist.id, selectedIds)
            }
        )
    }

    mediaToDelete?.let { item ->
        DeleteMediaDialog(
            item = item,
            onDismiss = { mediaToDelete = null },
            onConfirm = { deletePhysical ->
                mediaToDelete = null
                onDeleteMedia(item, deletePhysical)
            }
        )
    }
}

@Composable
private fun LibraryTopBar(
    isSearchActive: Boolean,
    searchQuery: String,
    isReconciling: Boolean,
    onSearchActiveChanged: (Boolean) -> Unit,
    onSearchQueryChanged: (String) -> Unit,
    onReconcileLibrary: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = TuneVaultSpacing.Large,
                vertical = TuneVaultSpacing.Small
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
    ) {
        if (isSearchActive) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChanged,
                placeholder = { Text("Buscar título, artista, pasta...") },
                singleLine = true,
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    IconButton(onClick = { onSearchActiveChanged(false) }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Fechar busca")
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {}),
                modifier = Modifier.weight(1f)
            )
        } else {
            Text(
                text = "Biblioteca",
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = { onSearchActiveChanged(true) }) {
                Icon(Icons.Rounded.Search, contentDescription = "Buscar na biblioteca")
            }
        }

        IconButton(
            onClick = onReconcileLibrary,
            enabled = !isReconciling
        ) {
            if (isReconciling) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Escanear e reconciliar pastas SAF"
                )
            }
        }
    }
}

@Composable
private fun AllMediaContent(
    items: List<MediaItem>,
    currentMediaId: Long?,
    isPlaying: Boolean,
    searchQuery: String,
    onPlayAll: () -> Unit,
    onShuffleAll: () -> Unit,
    onItemClick: (MediaItem) -> Unit,
    onEnqueueNext: (MediaItem) -> Unit,
    onEnqueueAtEnd: (MediaItem) -> Unit,
    onAddToPlaylist: (MediaItem) -> Unit,
    onOpenInStudio: (MediaItem) -> Unit,
    onDeleteRequest: (MediaItem) -> Unit
) {
    if (items.isEmpty()) {
        EmptyLibraryPlaceholder(
            icon = Icons.Outlined.LibraryMusic,
            title = if (searchQuery.isBlank()) "Sua biblioteca está vazia" else "Nenhum resultado",
            message = if (searchQuery.isBlank()) {
                "Baixe músicas ou vídeos na aba Baixar ou toque em ⟳ para importar arquivos da sua pasta SAF."
            } else {
                "Tente outro termo de busca ou altere o filtro de tipo."
            }
        )
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = TuneVaultSpacing.ExtraLarge)
    ) {
        item(key = "all_actions") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = TuneVaultSpacing.Large, vertical = TuneVaultSpacing.Small),
                horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
            ) {
                Button(
                    onClick = onPlayAll,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Tocar Tudo")
                }
                FilledTonalButton(
                    onClick = onShuffleAll,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Aleatório")
                }
            }
        }

        items(items, key = { it.id }) { item ->
            MediaItemRow(
                item = item,
                isCurrentTrack = item.id == currentMediaId,
                isPlaying = isPlaying && item.id == currentMediaId,
                onClick = { onItemClick(item) },
                onEnqueueNext = { onEnqueueNext(item) },
                onEnqueueAtEnd = { onEnqueueAtEnd(item) },
                onAddToPlaylist = { onAddToPlaylist(item) },
                onOpenInStudio = { onOpenInStudio(item) },
                onDeleteRequest = { onDeleteRequest(item) }
            )
            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                modifier = Modifier.padding(start = 76.dp)
            )
        }
    }
}

@Composable
private fun FolderListPane(
    folders: List<LibraryFolderSummary>,
    selectedFolderPath: String?,
    canManageFolders: Boolean,
    isBusy: Boolean,
    onSelectFolder: (String) -> Unit,
    onPlayFolderDirect: (String) -> Unit,
    onCreateSubfolderHere: (String) -> Unit,
    onRenameFolder: (String) -> Unit,
    onDeleteFolder: (String) -> Unit,
    onNewSubfolderClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        if (isBusy) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(bottom = TuneVaultSpacing.Large)
        ) {
            items(folders, key = { "folder:${it.relativePath}" }) { folder ->
                FolderRow(
                    folder = folder,
                    isSelected = selectedFolderPath == folder.relativePath,
                    canManage = canManageFolders,
                    onClick = { onSelectFolder(folder.relativePath) },
                    onPlayDirect = { onPlayFolderDirect(folder.relativePath) },
                    onCreateSubfolderHere = { onCreateSubfolderHere(folder.relativePath) },
                    onRename = { onRenameFolder(folder.relativePath) },
                    onDelete = { onDeleteFolder(folder.relativePath) }
                )
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                )
            }
            item(key = "add_subfolder_action") {
                OutlinedButton(
                    onClick = onNewSubfolderClick,
                    enabled = canManageFolders,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(TuneVaultSpacing.Large)
                ) {
                    Icon(Icons.Outlined.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(TuneVaultSpacing.Small))
                    Text("Nova Subpasta")
                }
            }
        }
    }
}

@Composable
private fun FolderDetailPane(
    relativePath: String,
    items: List<MediaItem>,
    includeSubfolders: Boolean,
    currentMediaId: Long?,
    isPlaying: Boolean,
    showBackButton: Boolean,
    canManageFolders: Boolean,
    onBack: () -> Unit,
    onNavigateToFolder: (String) -> Unit,
    onCreateSubfolderHere: (String) -> Unit,
    onRenameFolder: (String) -> Unit,
    onDeleteFolder: (String) -> Unit,
    onToggleIncludeSubfolders: () -> Unit,
    onPlayFolder: () -> Unit,
    onShuffleFolder: () -> Unit,
    onItemClick: (MediaItem) -> Unit,
    onEnqueueNext: (MediaItem) -> Unit,
    onEnqueueAtEnd: (MediaItem) -> Unit,
    onAddToPlaylist: (MediaItem) -> Unit,
    onOpenInStudio: (MediaItem) -> Unit,
    onDeleteRequest: (MediaItem) -> Unit,
    modifier: Modifier = Modifier
) {
    val displayTitle = relativePath.ifBlank { LibraryFolderBuilder.GENERAL_FOLDER_DISPLAY_NAME }
    var menuExpanded by remember { mutableStateOf(false) }

    Column(modifier = modifier) {
        FolderBreadcrumbBar(
            currentPath = relativePath,
            onNavigateTo = onNavigateToFolder,
            modifier = Modifier.padding(
                start = TuneVaultSpacing.Medium,
                end = TuneVaultSpacing.Medium,
                top = TuneVaultSpacing.Small
            )
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = TuneVaultSpacing.Medium, vertical = TuneVaultSpacing.Small),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
        ) {
            if (showBackButton) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Voltar")
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = displayTitle,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (items.size == 1) "1 mídia" else "${items.size} mídias",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            FilterChip(
                selected = includeSubfolders,
                onClick = onToggleIncludeSubfolders,
                label = { Text("Subpastas") }
            )
            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    enabled = canManageFolders
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "Opções da pasta"
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("Criar subpasta aqui") },
                        leadingIcon = { Icon(Icons.Outlined.CreateNewFolder, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onCreateSubfolderHere(relativePath)
                        }
                    )
                    if (relativePath.isNotEmpty()) {
                        DropdownMenuItem(
                            text = { Text("Renomear") },
                            leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onRenameFolder(relativePath)
                            }
                        )
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "Excluir",
                                    color = MaterialTheme.colorScheme.error
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    Icons.Outlined.DeleteOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onDeleteFolder(relativePath)
                            }
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = TuneVaultSpacing.Large, vertical = TuneVaultSpacing.ExtraSmall),
            horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
        ) {
            Button(
                onClick = onPlayFolder,
                enabled = items.isNotEmpty(),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Tocar Pasta")
            }
            FilledTonalButton(
                onClick = onShuffleFolder,
                enabled = items.isNotEmpty(),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Aleatório")
            }
        }

        Spacer(Modifier.height(TuneVaultSpacing.Small))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

        if (items.isEmpty()) {
            EmptyLibraryPlaceholder(
                icon = Icons.Outlined.FolderOpen,
                title = "Pasta vazia",
                message = "Não há mídias nesta pasta com o filtro atual."
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = TuneVaultSpacing.ExtraLarge)
            ) {
                items(items, key = { it.id }) { item ->
                    MediaItemRow(
                        item = item,
                        isCurrentTrack = item.id == currentMediaId,
                        isPlaying = isPlaying && item.id == currentMediaId,
                        onClick = { onItemClick(item) },
                        onEnqueueNext = { onEnqueueNext(item) },
                        onEnqueueAtEnd = { onEnqueueAtEnd(item) },
                        onAddToPlaylist = { onAddToPlaylist(item) },
                        onOpenInStudio = { onOpenInStudio(item) },
                        onDeleteRequest = { onDeleteRequest(item) }
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                        modifier = Modifier.padding(start = 76.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun PlaylistListPane(
    playlists: List<Playlist>,
    selectedPlaylistId: Long?,
    onSelectPlaylist: (Long) -> Unit,
    onPlayPlaylistDirect: (Long) -> Unit,
    onCreateClick: () -> Unit,
    onEditPlaylist: (Playlist) -> Unit,
    onDeletePlaylist: (Playlist) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(bottom = TuneVaultSpacing.Large)
        ) {
            if (playlists.isEmpty()) {
                item(key = "empty_playlists") {
                    EmptyLibraryPlaceholder(
                        icon = Icons.AutoMirrored.Outlined.PlaylistAdd,
                        title = "Nenhuma playlist ainda",
                        message = "Combine músicas e vídeos de diferentes pastas sem duplicar arquivos."
                    )
                }
            } else {
                items(playlists, key = { "playlist:${it.id}" }) { playlist ->
                    PlaylistRow(
                        playlist = playlist,
                        isSelected = selectedPlaylistId == playlist.id,
                        onClick = { onSelectPlaylist(playlist.id) },
                        onPlayDirect = { onPlayPlaylistDirect(playlist.id) },
                        onEdit = { onEditPlaylist(playlist) },
                        onDelete = { onDeletePlaylist(playlist) }
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                    )
                }
            }
            item(key = "new_playlist_button") {
                OutlinedButton(
                    onClick = onCreateClick,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(TuneVaultSpacing.Large)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(TuneVaultSpacing.Small))
                    Text("Nova Playlist")
                }
            }
        }
    }
}

@Composable
private fun PlaylistDetailPane(
    playlistWithItems: PlaylistWithItems?,
    currentMediaId: Long?,
    isPlaying: Boolean,
    showBackButton: Boolean,
    onBack: () -> Unit,
    onPlayPlaylist: (Long) -> Unit,
    onShufflePlaylist: (Long) -> Unit,
    onItemClick: (Long, MediaItem) -> Unit,
    onAddItemsClick: (PlaylistWithItems) -> Unit,
    onRemoveItem: (playlistId: Long, mediaId: Long) -> Unit,
    onMoveItem: (playlistId: Long, fromIndex: Int, toIndex: Int) -> Unit,
    onEnqueueNext: (MediaItem) -> Unit,
    onEnqueueAtEnd: (MediaItem) -> Unit,
    onAddToOtherPlaylist: (MediaItem) -> Unit,
    onOpenInStudio: (MediaItem) -> Unit,
    onDeleteMediaRequest: (MediaItem) -> Unit,
    modifier: Modifier = Modifier
) {
    if (playlistWithItems == null) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            EmptyLibraryPlaceholder(
                icon = Icons.Outlined.LibraryMusic,
                title = "Selecione uma playlist",
                message = "Crie ou escolha uma playlist ao lado para gerenciar e reproduzir suas faixas."
            )
        }
        return
    }

    val playlist = playlistWithItems.playlist
    val items = playlistWithItems.items
    var reorderMode by remember(playlist.id) { mutableStateOf(false) }

    Column(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = TuneVaultSpacing.Medium, vertical = TuneVaultSpacing.Small),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
        ) {
            if (showBackButton) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Voltar")
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = playlist.name,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val countLabel = if (items.size == 1) "1 mídia" else "${items.size} mídias"
                val subtitle = playlist.description?.takeIf { it.isNotBlank() }?.let { "$countLabel • $it" } ?: countLabel
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = { onAddItemsClick(playlistWithItems) }) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                    contentDescription = "Adicionar mídias"
                )
            }
            FilterChip(
                selected = reorderMode,
                onClick = { reorderMode = !reorderMode },
                leadingIcon = {
                    Icon(Icons.Rounded.SwapVert, contentDescription = null, modifier = Modifier.size(16.dp))
                },
                label = { Text("Ordem") }
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = TuneVaultSpacing.Large, vertical = TuneVaultSpacing.ExtraSmall),
            horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
        ) {
            Button(
                onClick = { onPlayPlaylist(playlist.id) },
                enabled = items.isNotEmpty(),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Tocar Playlist")
            }
            FilledTonalButton(
                onClick = { onShufflePlaylist(playlist.id) },
                enabled = items.isNotEmpty(),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Aleatório")
            }
        }

        Spacer(Modifier.height(TuneVaultSpacing.Small))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

        if (items.isEmpty()) {
            EmptyLibraryPlaceholder(
                icon = Icons.AutoMirrored.Outlined.PlaylistAdd,
                title = "Playlist vazia",
                message = "Toque no ícone + acima para adicionar músicas ou vídeos."
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = TuneVaultSpacing.ExtraLarge)
            ) {
                itemsIndexed(items, key = { _, item -> "pl:${playlist.id}:${item.id}" }) { index, item ->
                    MediaItemRow(
                        item = item,
                        isCurrentTrack = item.id == currentMediaId,
                        isPlaying = isPlaying && item.id == currentMediaId,
                        onClick = { onItemClick(playlist.id, item) },
                        onEnqueueNext = { onEnqueueNext(item) },
                        onEnqueueAtEnd = { onEnqueueAtEnd(item) },
                        onAddToPlaylist = { onAddToOtherPlaylist(item) },
                        onOpenInStudio = { onOpenInStudio(item) },
                        onDeleteRequest = { onDeleteMediaRequest(item) },
                        trailingReorderControls = if (reorderMode) {
                            {
                                ReorderItemControls(
                                    canMoveUp = index > 0,
                                    canMoveDown = index < items.lastIndex,
                                    onMoveUp = { onMoveItem(playlist.id, index, index - 1) },
                                    onMoveDown = { onMoveItem(playlist.id, index, index + 1) },
                                    onRemove = { onRemoveItem(playlist.id, item.id) }
                                )
                            }
                        } else {
                            null
                        }
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                        modifier = Modifier.padding(start = 76.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyLibraryPlaceholder(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    message: String
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(TuneVaultSpacing.Huge),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier.size(48.dp)
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
