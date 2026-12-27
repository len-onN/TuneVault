package com.personal.tunevault.presentation.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.domain.model.AudioQualityTier
import com.personal.tunevault.domain.model.MediaItem
import com.personal.tunevault.domain.model.PlayScope
import com.personal.tunevault.domain.model.Playlist
import com.personal.tunevault.domain.model.PlaylistWithItems
import com.personal.tunevault.domain.repository.MediaRepository
import com.personal.tunevault.domain.repository.PlaylistRepository
import com.personal.tunevault.domain.repository.PreferencesRepository
import com.personal.tunevault.domain.service.PlaybackController
import com.personal.tunevault.domain.service.StorageGateway
import com.personal.tunevault.domain.usecase.ReconcileLibraryUseCase
import com.personal.tunevault.domain.usecase.playback.PlayScopeUseCase
import com.personal.tunevault.domain.usecase.storage.DeleteFolderUseCase
import com.personal.tunevault.domain.usecase.storage.RenameFolderUseCase
import com.personal.tunevault.domain.util.FolderPathUtils
import com.personal.tunevault.presentation.common.FolderDeletePromptState
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val mediaRepository: MediaRepository,
    private val playlistRepository: PlaylistRepository,
    private val preferencesRepository: PreferencesRepository,
    private val storageGateway: StorageGateway,
    private val reconcileLibraryUseCase: ReconcileLibraryUseCase,
    private val playScopeUseCase: PlayScopeUseCase,
    private val playbackController: PlaybackController,
    private val renameFolderUseCase: RenameFolderUseCase,
    private val deleteFolderUseCase: DeleteFolderUseCase
) : ViewModel() {

    private val _uiState = MutableStateFlow(LibraryUiState())
    val uiState: StateFlow<LibraryUiState> = _uiState.asStateFlow()

    private val selectedTab = MutableStateFlow(LibraryTab.ALL)
    private val mediaFilter = MutableStateFlow(MediaFilter.ALL)
    private val onlyLowQualityAudio = MutableStateFlow(false)
    private val searchQuery = MutableStateFlow("")
    private val includeSubfolders = MutableStateFlow(false)
    private val selectedDetail = MutableStateFlow<LibraryDetailSelection>(LibraryDetailSelection.None)
    private val safSubfolders = MutableStateFlow<List<String>>(emptyList())
    private val extraCreatedFolders = MutableStateFlow<Set<String>>(emptySet())

    private var lastLoadedRootUri: String? = null

    init {
        val allTabMediaFlow: Flow<List<MediaItem>> = combine(
            searchQuery,
            mediaFilter,
            onlyLowQualityAudio
        ) { query, filter, lowOnly ->
            Triple(query.trim(), filter, lowOnly)
        }.flatMapLatest { (query, filter, lowOnly) ->
            val baseFlow = if (query.isNotEmpty()) {
                mediaRepository.searchMedia(query, filter.domainType)
            } else {
                mediaRepository.observeAllMedia(filter.domainType, includeMissing = false)
            }
            if (lowOnly) {
                baseFlow.map { items ->
                    items.filter { it.audioQualityTier == AudioQualityTier.LOW }
                }
            } else {
                baseFlow
            }
        }

        val allAvailableMediaFlow: Flow<List<MediaItem>> =
            mediaRepository.observeAllMedia(mediaTypeFilter = null, includeMissing = false)

        val foldersFlow: Flow<List<LibraryFolderSummary>> = combine(
            allAvailableMediaFlow,
            safSubfolders,
            extraCreatedFolders,
            searchQuery
        ) { media, listedSaf, created, query ->
            val mergedSaf = (listedSaf + created).distinct()
            LibraryFolderBuilder.build(
                mediaItems = media,
                safSubfolders = mergedSaf,
                searchQuery = query
            )
        }

        val playlistsFlow: Flow<List<Playlist>> = combine(
            playlistRepository.observePlaylists(),
            searchQuery
        ) { playlists, query ->
            val trimmed = query.trim()
            if (trimmed.isEmpty()) {
                playlists
            } else {
                playlists.filter { playlist ->
                    playlist.name.contains(trimmed, ignoreCase = true) ||
                        (playlist.description?.contains(trimmed, ignoreCase = true) == true)
                }
            }
        }

        val detailDataFlow: Flow<DetailPayload> = combine(
            selectedDetail,
            includeSubfolders,
            mediaFilter,
            searchQuery,
            onlyLowQualityAudio
        ) { detail, includeSubs, filter, query, lowOnly ->
            DetailQuery(detail, includeSubs, filter, query.trim(), lowOnly)
        }.flatMapLatest { q ->
            when (val detail = q.detail) {
                LibraryDetailSelection.None -> flowOf(DetailPayload())
                is LibraryDetailSelection.FolderDetail ->
                    mediaRepository
                        .observeMediaByFolder(
                            relativePath = detail.relativePath,
                            includeSubfolders = q.includeSubfolders,
                            mediaTypeFilter = q.filter.domainType
                        )
                        .map { items ->
                            val filtered = items.filter { item ->
                                (q.query.isEmpty() || item.matchesQuery(q.query)) &&
                                    (!q.onlyLowQualityAudio || item.audioQualityTier == AudioQualityTier.LOW)
                            }
                            DetailPayload(folderItems = filtered)
                        }
                is LibraryDetailSelection.PlaylistDetail ->
                    playlistRepository
                        .observePlaylistWithItems(detail.playlistId)
                        .map { playlistWithItems ->
                            DetailPayload(playlistDetail = playlistWithItems)
                        }
            }
        }

        combine(
            allTabMediaFlow,
            foldersFlow,
            playlistsFlow,
            detailDataFlow,
            allAvailableMediaFlow
        ) { allTabMedia, folders, playlists, detailPayload, pickerMedia ->
            DataSnapshot(
                allTabMedia = allTabMedia,
                folders = folders,
                playlists = playlists,
                detailPayload = detailPayload,
                pickerMedia = pickerMedia
            )
        }
            .onEach { snapshot ->
                val lowQualityCount = snapshot.pickerMedia.count {
                    it.audioQualityTier == AudioQualityTier.LOW
                }
                val keepLowFilter = lowQualityCount > 0 && onlyLowQualityAudio.value
                if (onlyLowQualityAudio.value && !keepLowFilter) {
                    onlyLowQualityAudio.value = false
                }
                _uiState.update { current ->
                    val resolvedDetail = when (val detail = current.selectedDetail) {
                        is LibraryDetailSelection.PlaylistDetail ->
                            if (snapshot.playlists.any { it.id == detail.playlistId } ||
                                snapshot.detailPayload.playlistDetail != null
                            ) {
                                detail
                            } else {
                                LibraryDetailSelection.None
                            }
                        else -> detail
                    }
                    if (resolvedDetail != current.selectedDetail) {
                        selectedDetail.value = resolvedDetail
                    }
                    current.copy(
                        allMedia = snapshot.allTabMedia,
                        folders = snapshot.folders,
                        playlists = snapshot.playlists,
                        selectedDetail = resolvedDetail,
                        selectedFolderItems = snapshot.detailPayload.folderItems,
                        selectedPlaylistDetail = snapshot.detailPayload.playlistDetail,
                        allAvailableMediaForPicker = snapshot.pickerMedia,
                        lowQualityAudioCount = lowQualityCount,
                        onlyLowQualityAudio = keepLowFilter
                    )
                }
            }
            .launchIn(viewModelScope)

        preferencesRepository.observePreferences()
            .onEach { prefs ->
                val rootUri = prefs.primaryRootUri
                _uiState.update { it.copy(primaryRootUri = rootUri) }
                if (!rootUri.isNullOrBlank() && rootUri != lastLoadedRootUri) {
                    lastLoadedRootUri = rootUri
                    refreshSafSubfolders(rootUri)
                }
            }
            .launchIn(viewModelScope)

        playbackController.state
            .onEach { playback ->
                _uiState.update {
                    it.copy(
                        currentlyPlayingMediaId = playback.currentItem?.id,
                        isCurrentlyPlaying = playback.isPlaying
                    )
                }
            }
            .launchIn(viewModelScope)
    }

    fun onSelectTab(tab: LibraryTab) {
        if (selectedTab.value == tab) return
        selectedTab.value = tab
        selectedDetail.value = LibraryDetailSelection.None
        _uiState.update {
            it.copy(
                selectedTab = tab,
                selectedDetail = LibraryDetailSelection.None
            )
        }
    }

    fun onSelectMediaFilter(filter: MediaFilter) {
        mediaFilter.value = filter
        _uiState.update { it.copy(mediaFilter = filter) }
    }

    fun onToggleOnlyLowQualityAudio() {
        val next = !onlyLowQualityAudio.value
        onlyLowQualityAudio.value = next
        _uiState.update { it.copy(onlyLowQualityAudio = next) }
    }

    fun onSearchActiveChanged(active: Boolean) {
        if (!active) {
            searchQuery.value = ""
        }
        _uiState.update {
            it.copy(
                isSearchActive = active,
                searchQuery = if (active) it.searchQuery else ""
            )
        }
    }

    fun onSearchQueryChanged(query: String) {
        searchQuery.value = query
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun onSelectFolder(relativePath: String) {
        val normalized = LibraryFolderBuilder.normalizePath(relativePath)
        val detail = LibraryDetailSelection.FolderDetail(normalized)
        selectedDetail.value = detail
        _uiState.update { it.copy(selectedDetail = detail) }
    }

    fun onSelectPlaylist(playlistId: Long) {
        val detail = LibraryDetailSelection.PlaylistDetail(playlistId)
        selectedDetail.value = detail
        _uiState.update { it.copy(selectedDetail = detail) }
    }

    fun onClearDetailSelection() {
        selectedDetail.value = LibraryDetailSelection.None
        _uiState.update { it.copy(selectedDetail = LibraryDetailSelection.None) }
    }

    fun onToggleIncludeSubfolders() {
        val next = !includeSubfolders.value
        includeSubfolders.value = next
        _uiState.update { it.copy(includeSubfolders = next) }
    }

    fun onReconcileLibrary() {
        if (_uiState.value.isReconciling) return
        viewModelScope.launch {
            _uiState.update { it.copy(isReconciling = true, errorMessage = null) }
            when (val result = reconcileLibraryUseCase()) {
                is AppResult.Success -> {
                    val report = result.data
                    _uiState.value.primaryRootUri?.takeIf { it.isNotBlank() }?.let { rootUri ->
                        refreshSafSubfolders(rootUri)
                    }
                    _uiState.update {
                        it.copy(
                            isReconciling = false,
                            snackbarMessage = "Biblioteca atualizada: ${report.newlyImportedCount} novos, " +
                                "${report.healedCount} reconciliados, ${report.missingCount} ausentes."
                        )
                    }
                }
                is AppResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isReconciling = false,
                            errorMessage = result.error.message
                        )
                    }
                }
            }
        }
    }

    fun onPlayAll(startMediaId: Long? = null, shuffle: Boolean = false) {
        val filterType = mediaFilter.value.domainType
        val scope = PlayScope.All(mediaTypeFilter = filterType)
        launchPlayScope(scope, startMediaId, shuffle)
    }

    fun onPlayFolder(
        relativePath: String,
        includeSubfolders: Boolean = false,
        startMediaId: Long? = null,
        shuffle: Boolean = false
    ) {
        val normalized = LibraryFolderBuilder.normalizePath(relativePath)
        val filterType = mediaFilter.value.domainType
        val scope = if (normalized.isEmpty() && !includeSubfolders) {
            PlayScope.GeneralFolder(mediaTypeFilter = filterType)
        } else {
            PlayScope.Folder(
                relativePath = normalized,
                includeSubfolders = includeSubfolders,
                mediaTypeFilter = filterType
            )
        }
        launchPlayScope(scope, startMediaId, shuffle)
    }

    fun onPlayPlaylist(
        playlistId: Long,
        startMediaId: Long? = null,
        shuffle: Boolean = false
    ) {
        launchPlayScope(PlayScope.Playlist(playlistId), startMediaId, shuffle)
    }

    private fun launchPlayScope(scope: PlayScope, startMediaId: Long?, shuffle: Boolean) {
        viewModelScope.launch {
            val result = playScopeUseCase(
                scope = scope,
                startMediaId = startMediaId,
                shuffle = if (shuffle) true else null
            )
            if (result is AppResult.Failure) {
                _uiState.update { it.copy(errorMessage = result.error.message) }
            }
        }
    }

    fun onEnqueueNext(item: MediaItem) {
        viewModelScope.launch {
            runCatching {
                playbackController.connect()
                if (playbackController.state.value.currentItem == null) {
                    playbackController.playQueue(listOf(item))
                } else {
                    playbackController.enqueueNext(item)
                }
            }.onSuccess {
                _uiState.update { it.copy(snackbarMessage = "\"${item.title}\" será reproduzido a seguir.") }
            }.onFailure { err ->
                _uiState.update { it.copy(errorMessage = err.message ?: "Não foi possível adicionar à fila.") }
            }
        }
    }

    fun onEnqueueAtEnd(item: MediaItem) {
        viewModelScope.launch {
            runCatching {
                playbackController.connect()
                if (playbackController.state.value.currentItem == null) {
                    playbackController.playQueue(listOf(item))
                } else {
                    playbackController.enqueueAtEnd(item)
                }
            }.onSuccess {
                _uiState.update { it.copy(snackbarMessage = "\"${item.title}\" adicionado ao fim da fila.") }
            }.onFailure { err ->
                _uiState.update { it.copy(errorMessage = err.message ?: "Não foi possível adicionar à fila.") }
            }
        }
    }

    fun onCreateSubfolder(rawPath: String) {
        val normalized = LibraryFolderBuilder.normalizePath(rawPath)
        if (normalized.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Informe um nome válido para a subpasta.") }
            return
        }
        val treeUri = _uiState.value.primaryRootUri
        if (treeUri.isNullOrBlank()) {
            _uiState.update { it.copy(errorMessage = "Configure uma pasta raiz nos Ajustes primeiro.") }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isCreatingSubfolder = true,
                    errorMessage = null,
                    folderManagement = it.folderManagement.copy(
                        isCreatingFolder = true,
                        errorMessage = null
                    )
                )
            }
            when (val result = storageGateway.createSubfolder(treeUri, normalized)) {
                is AppResult.Success -> {
                    val created = LibraryFolderBuilder.normalizePath(result.data).ifEmpty { normalized }
                    extraCreatedFolders.update { it + created }
                    _uiState.update {
                        it.copy(
                            isCreatingSubfolder = false,
                            folderManagement = it.folderManagement.copy(
                                isCreatingFolder = false,
                                errorMessage = null
                            ),
                            snackbarMessage = "Subpasta \"$created\" criada."
                        )
                    }
                }
                is AppResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isCreatingSubfolder = false,
                            errorMessage = result.error.message,
                            folderManagement = it.folderManagement.copy(
                                isCreatingFolder = false,
                                errorMessage = result.error.message
                            )
                        )
                    }
                }
            }
        }
    }

    fun onRenameFolder(oldRelativePath: String, newFolderName: String) {
        val oldPath = LibraryFolderBuilder.normalizePath(oldRelativePath)
        if (oldPath.isEmpty()) return

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    errorMessage = null,
                    folderManagement = it.folderManagement.copy(
                        isRenamingFolder = true,
                        errorMessage = null
                    )
                )
            }
            when (val result = renameFolderUseCase(oldPath, newFolderName)) {
                is AppResult.Success -> {
                    val newPath = result.data.newRelativePath
                    extraCreatedFolders.update { set ->
                        set.map { folder ->
                            FolderPathUtils.rewritePathPrefix(folder, oldPath, newPath) ?: folder
                        }.filter { it.isNotEmpty() }.toSet()
                    }
                    safSubfolders.update { list ->
                        list.map { folder ->
                            FolderPathUtils.rewritePathPrefix(folder, oldPath, newPath) ?: folder
                        }.filter { it.isNotEmpty() }.distinct()
                    }
                    _uiState.value.primaryRootUri?.takeIf { it.isNotBlank() }?.let(::refreshSafSubfolders)

                    val currentDetail = selectedDetail.value
                    val updatedDetail = if (currentDetail is LibraryDetailSelection.FolderDetail) {
                        val rewritten = FolderPathUtils.rewritePathPrefix(currentDetail.relativePath, oldPath, newPath)
                        if (rewritten != null) LibraryDetailSelection.FolderDetail(rewritten) else currentDetail
                    } else {
                        currentDetail
                    }
                    if (updatedDetail != currentDetail) {
                        selectedDetail.value = updatedDetail
                    }

                    _uiState.update {
                        it.copy(
                            selectedDetail = updatedDetail,
                            folderManagement = it.folderManagement.copy(
                                isRenamingFolder = false,
                                errorMessage = null
                            ),
                            snackbarMessage = "Pasta renomeada para \"$newPath\"."
                        )
                    }
                }
                is AppResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            errorMessage = result.error.message,
                            folderManagement = it.folderManagement.copy(
                                isRenamingFolder = false,
                                errorMessage = result.error.message
                            )
                        )
                    }
                }
            }
        }
    }

    fun onRequestDeleteFolder(relativePath: String) {
        val targetPath = LibraryFolderBuilder.normalizePath(relativePath)
        if (targetPath.isEmpty()) return

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    errorMessage = null,
                    folderManagement = it.folderManagement.copy(
                        deletePrompt = FolderDeletePromptState.Inspecting(targetPath),
                        errorMessage = null
                    )
                )
            }
            when (val result = deleteFolderUseCase.inspect(targetPath)) {
                is AppResult.Success -> {
                    _uiState.update {
                        it.copy(
                            folderManagement = it.folderManagement.copy(
                                deletePrompt = FolderDeletePromptState.Ready(result.data)
                            )
                        )
                    }
                }
                is AppResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            errorMessage = result.error.message,
                            folderManagement = it.folderManagement.copy(
                                deletePrompt = FolderDeletePromptState.Idle,
                                errorMessage = result.error.message
                            )
                        )
                    }
                }
            }
        }
    }

    fun onDismissDeleteFolderPrompt() {
        _uiState.update {
            it.copy(
                folderManagement = it.folderManagement.copy(
                    deletePrompt = FolderDeletePromptState.Idle
                )
            )
        }
    }

    fun onConfirmDeleteFolder(relativePath: String, moveContentsToParent: Boolean) {
        val targetPath = LibraryFolderBuilder.normalizePath(relativePath)
        if (targetPath.isEmpty()) return

        viewModelScope.launch {
            _uiState.update { current ->
                val ready = current.folderManagement.deletePrompt as? FolderDeletePromptState.Ready
                current.copy(
                    errorMessage = null,
                    folderManagement = current.folderManagement.copy(
                        isDeletingFolder = true,
                        deletePrompt = ready?.copy(isDeleting = true) ?: current.folderManagement.deletePrompt,
                        errorMessage = null
                    )
                )
            }
            when (val result = deleteFolderUseCase(targetPath, moveContentsToParent)) {
                is AppResult.Success -> {
                    val parentPath = FolderPathUtils.parentPathOf(targetPath)
                    extraCreatedFolders.update { set ->
                        set.mapNotNull { folder ->
                            when {
                                !FolderPathUtils.isSameOrDescendant(folder, targetPath) -> folder
                                moveContentsToParent -> FolderPathUtils.rewritePathPrefix(folder, targetPath, parentPath)
                                    ?.takeIf { it.isNotEmpty() }
                                else -> null
                            }
                        }.toSet()
                    }
                    safSubfolders.update { list ->
                        list.mapNotNull { folder ->
                            when {
                                !FolderPathUtils.isSameOrDescendant(folder, targetPath) -> folder
                                moveContentsToParent -> FolderPathUtils.rewritePathPrefix(folder, targetPath, parentPath)
                                    ?.takeIf { it.isNotEmpty() }
                                else -> null
                            }
                        }.distinct()
                    }
                    _uiState.value.primaryRootUri?.takeIf { it.isNotBlank() }?.let(::refreshSafSubfolders)

                    val currentDetail = selectedDetail.value
                    val updatedDetail = if (
                        currentDetail is LibraryDetailSelection.FolderDetail &&
                        FolderPathUtils.isSameOrDescendant(currentDetail.relativePath, targetPath)
                    ) {
                        LibraryDetailSelection.FolderDetail(parentPath)
                    } else {
                        currentDetail
                    }
                    if (updatedDetail != currentDetail) {
                        selectedDetail.value = updatedDetail
                    }

                    val message = if (moveContentsToParent) {
                        val destLabel = if (parentPath.isEmpty()) {
                            LibraryFolderBuilder.GENERAL_FOLDER_DISPLAY_NAME
                        } else {
                            parentPath
                        }
                        "Pasta excluída e conteúdo movido para \"$destLabel\"."
                    } else {
                        "Pasta excluída."
                    }
                    _uiState.update {
                        it.copy(
                            selectedDetail = updatedDetail,
                            folderManagement = it.folderManagement.copy(
                                isDeletingFolder = false,
                                deletePrompt = FolderDeletePromptState.Idle,
                                errorMessage = null
                            ),
                            snackbarMessage = message
                        )
                    }
                }
                is AppResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            errorMessage = result.error.message,
                            folderManagement = it.folderManagement.copy(
                                isDeletingFolder = false,
                                deletePrompt = FolderDeletePromptState.Idle,
                                errorMessage = result.error.message
                            )
                        )
                    }
                }
            }
        }
    }

    fun onClearFolderError() {
        _uiState.update {
            it.copy(
                errorMessage = null,
                folderManagement = it.folderManagement.copy(errorMessage = null)
            )
        }
    }

    fun onCreatePlaylist(name: String, description: String? = null, initialMediaId: Long? = null) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Informe um nome para a playlist.") }
            return
        }
        viewModelScope.launch {
            runCatching {
                val createdId = playlistRepository.createPlaylist(trimmed, description)
                if (initialMediaId != null) {
                    playlistRepository.addMediaToPlaylist(createdId, initialMediaId)
                }
                createdId
            }.onSuccess {
                _uiState.update {
                    it.copy(
                        snackbarMessage = if (initialMediaId != null) {
                            "Playlist \"$trimmed\" criada e item adicionado."
                        } else {
                            "Playlist \"$trimmed\" criada."
                        }
                    )
                }
            }.onFailure { err ->
                _uiState.update { it.copy(errorMessage = err.message ?: "Não foi possível criar a playlist.") }
            }
        }
    }

    fun onUpdatePlaylist(playlistId: Long, name: String, description: String?) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "O nome da playlist não pode ficar em branco.") }
            return
        }
        viewModelScope.launch {
            runCatching {
                playlistRepository.updatePlaylist(playlistId, trimmed, description)
            }.onSuccess {
                _uiState.update { it.copy(snackbarMessage = "Playlist atualizada.") }
            }.onFailure { err ->
                _uiState.update { it.copy(errorMessage = err.message ?: "Não foi possível atualizar a playlist.") }
            }
        }
    }

    fun onDeletePlaylist(playlistId: Long) {
        viewModelScope.launch {
            runCatching {
                playlistRepository.deletePlaylist(playlistId)
            }.onSuccess {
                if (selectedDetail.value == LibraryDetailSelection.PlaylistDetail(playlistId)) {
                    onClearDetailSelection()
                }
                _uiState.update { it.copy(snackbarMessage = "Playlist excluída.") }
            }.onFailure { err ->
                _uiState.update { it.copy(errorMessage = err.message ?: "Não foi possível excluir a playlist.") }
            }
        }
    }

    fun onAddMediaToPlaylist(playlistId: Long, mediaId: Long) {
        viewModelScope.launch {
            runCatching {
                playlistRepository.addMediaToPlaylist(playlistId, mediaId)
            }.onSuccess {
                _uiState.update { it.copy(snackbarMessage = "Adicionado à playlist.") }
            }.onFailure { err ->
                _uiState.update { it.copy(errorMessage = err.message ?: "Falha ao adicionar à playlist.") }
            }
        }
    }

    fun onAddMultipleMediaToPlaylist(playlistId: Long, mediaIds: List<Long>) {
        if (mediaIds.isEmpty()) return
        viewModelScope.launch {
            runCatching {
                playlistRepository.addMultipleMediaToPlaylist(playlistId, mediaIds)
            }.onSuccess {
                _uiState.update {
                    it.copy(snackbarMessage = "${mediaIds.size} item(ns) adicionado(s) à playlist.")
                }
            }.onFailure { err ->
                _uiState.update { it.copy(errorMessage = err.message ?: "Falha ao adicionar itens à playlist.") }
            }
        }
    }

    fun onRemoveMediaFromPlaylist(playlistId: Long, mediaId: Long) {
        viewModelScope.launch {
            runCatching {
                playlistRepository.removeMediaFromPlaylist(playlistId, mediaId)
            }.onFailure { err ->
                _uiState.update { it.copy(errorMessage = err.message ?: "Falha ao remover item da playlist.") }
            }
        }
    }

    fun onMovePlaylistItem(playlistId: Long, fromIndex: Int, toIndex: Int) {
        val currentItems = _uiState.value.selectedPlaylistDetail
            ?.takeIf { it.playlist.id == playlistId }
            ?.items
            ?: return
        if (fromIndex !in currentItems.indices || toIndex !in currentItems.indices || fromIndex == toIndex) {
            return
        }
        val reordered = currentItems.toMutableList()
        val moved = reordered.removeAt(fromIndex)
        reordered.add(toIndex, moved)
        val orderedIds = reordered.map { it.id }

        viewModelScope.launch {
            runCatching {
                playlistRepository.reorderPlaylistEntries(playlistId, orderedIds)
            }.onFailure { err ->
                _uiState.update { it.copy(errorMessage = err.message ?: "Falha ao reordenar playlist.") }
            }
        }
    }

    fun onDeleteMedia(item: MediaItem, deletePhysicalFile: Boolean) {
        viewModelScope.launch {
            if (deletePhysicalFile) {
                val deleteResult = storageGateway.deleteDocument(item.documentUri)
                if (deleteResult is AppResult.Failure) {
                    _uiState.update {
                        it.copy(errorMessage = "Não foi possível apagar o arquivo físico: ${deleteResult.error.message}")
                    }
                    return@launch
                }
            }
            runCatching {
                mediaRepository.deleteMediaById(item.id)
            }.onSuccess {
                _uiState.update {
                    it.copy(
                        snackbarMessage = if (deletePhysicalFile) {
                            "Mídia e arquivo excluídos."
                        } else {
                            "Mídia removida da biblioteca."
                        }
                    )
                }
            }.onFailure { err ->
                _uiState.update { it.copy(errorMessage = err.message ?: "Falha ao remover mídia.") }
            }
        }
    }

    fun onDismissSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    fun onDismissError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    private fun refreshSafSubfolders(treeUri: String) {
        viewModelScope.launch {
            when (val result = storageGateway.listSubfolders(treeUri)) {
                is AppResult.Success -> safSubfolders.value = result.data
                is AppResult.Failure -> Unit
            }
        }
    }

    private fun MediaItem.matchesQuery(query: String): Boolean =
        title.contains(query, ignoreCase = true) ||
            (artist?.contains(query, ignoreCase = true) == true) ||
            (album?.contains(query, ignoreCase = true) == true) ||
            fileName.contains(query, ignoreCase = true)

    private data class DetailQuery(
        val detail: LibraryDetailSelection,
        val includeSubfolders: Boolean,
        val filter: MediaFilter,
        val query: String,
        val onlyLowQualityAudio: Boolean
    )

    private data class DetailPayload(
        val folderItems: List<MediaItem> = emptyList(),
        val playlistDetail: PlaylistWithItems? = null
    )

    private data class DataSnapshot(
        val allTabMedia: List<MediaItem>,
        val folders: List<LibraryFolderSummary>,
        val playlists: List<Playlist>,
        val detailPayload: DetailPayload,
        val pickerMedia: List<MediaItem>
    )
}
