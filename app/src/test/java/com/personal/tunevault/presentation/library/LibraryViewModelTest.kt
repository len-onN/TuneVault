package com.personal.tunevault.presentation.library

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.DownloadStatus
import com.personal.tunevault.domain.model.DownloadTask
import com.personal.tunevault.domain.model.LocalMediaMetadata
import com.personal.tunevault.domain.model.MediaItem
import com.personal.tunevault.domain.model.MediaType
import com.personal.tunevault.domain.model.MonitoredRoot
import com.personal.tunevault.domain.model.PlayScope
import com.personal.tunevault.domain.model.PlaybackState
import com.personal.tunevault.domain.model.Playlist
import com.personal.tunevault.domain.model.PlaylistWithItems
import com.personal.tunevault.domain.model.ReconciliationReport
import com.personal.tunevault.domain.model.RepeatMode
import com.personal.tunevault.domain.model.SafFileEntry
import com.personal.tunevault.domain.model.SleepTimerOption
import com.personal.tunevault.domain.model.SlicingDraft
import com.personal.tunevault.domain.model.SubfolderInspection
import com.personal.tunevault.domain.model.UserPreferences
import com.personal.tunevault.domain.repository.DownloadTaskRepository
import com.personal.tunevault.domain.repository.MediaRepository
import com.personal.tunevault.domain.repository.PlaylistRepository
import com.personal.tunevault.domain.repository.SlicingDraftRepository
import com.personal.tunevault.domain.service.AlbumSliceScheduler
import com.personal.tunevault.domain.service.AlbumSliceWorkState
import com.personal.tunevault.domain.service.EnqueueAlbumSliceParams
import com.personal.tunevault.domain.service.LibraryScannerGateway
import com.personal.tunevault.domain.service.PlaybackController
import com.personal.tunevault.domain.service.StorageGateway
import com.personal.tunevault.domain.usecase.ReconcileLibraryUseCase
import com.personal.tunevault.domain.usecase.playback.PlayScopeUseCase
import com.personal.tunevault.domain.usecase.storage.DeleteFolderUseCase
import com.personal.tunevault.domain.usecase.storage.InMemoryPreferencesRepository
import com.personal.tunevault.domain.usecase.storage.RenameFolderUseCase
import com.personal.tunevault.domain.util.FolderPathUtils
import com.personal.tunevault.presentation.common.FolderDeletePromptState
import com.personal.tunevault.testing.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private fun sampleItem(
        id: Long,
        title: String,
        path: String = "",
        type: MediaType = MediaType.AUDIO,
        audioCodec: String? = null,
        audioBitrateKbps: Int? = null
    ) =
        MediaItem(
            id = id,
            documentUri = "content://doc/$id",
            relativePath = path,
            fileName = "item_$id.m4a",
            title = title,
            mediaType = type,
            durationMs = 200_000L,
            fileSizeBytes = 2048L,
            partialHashHex = "h$id",
            chapterCount = if (id == 3L) 5 else 0,
            audioCodec = audioCodec,
            audioBitrateKbps = audioBitrateKbps
        )

    @Test
    fun `plays folder isolated and supports playlist crud and reorder`() = runTest {
        val m1 = sampleItem(1, "Alpha", path = "")
        val m2 = sampleItem(2, "Time", path = "Rock/Open Archive")
        val m3 = sampleItem(3, "Podcast #1", path = "Podcasts", type = MediaType.VIDEO)

        val mediaRepo = FakeLibraryMediaRepository(listOf(m1, m2, m3))
        val playlistRepo = FakeLibraryPlaylistRepository()
        val prefsRepo = InMemoryPreferencesRepository(
            UserPreferences(onboardingCompleted = true, primaryRootUri = "content://tree/TuneVault")
        )
        val playback = FakeLibraryPlaybackController()
        val storage = FakeLibraryStorageGateway(subfolders = listOf("Extras"))
        val scanner = object : LibraryScannerGateway {
            override suspend fun scanAndReconcile(): AppResult<ReconciliationReport, DomainError> =
                AppResult.Success(
                    ReconciliationReport(
                        scannedFilesCount = 3,
                        unchangedCount = 2,
                        newlyImportedCount = 1,
                        healedCount = 0,
                        missingCount = 0
                    )
                )
        }

        val reconcileUseCase = ReconcileLibraryUseCase(scanner)
        val draftRepo = NoOpLibraryDraftRepository()
        val taskRepo = NoOpLibraryTaskRepository()
        val sliceScheduler = IdleLibrarySliceScheduler

        val viewModel = LibraryViewModel(
            mediaRepository = mediaRepo,
            playlistRepository = playlistRepo,
            preferencesRepository = prefsRepo,
            storageGateway = storage,
            reconcileLibraryUseCase = reconcileUseCase,
            playScopeUseCase = PlayScopeUseCase(mediaRepo, playback),
            playbackController = playback,
            renameFolderUseCase = RenameFolderUseCase(
                prefsRepo, storage, mediaRepo, draftRepo, taskRepo, sliceScheduler, reconcileUseCase
            ),
            deleteFolderUseCase = DeleteFolderUseCase(
                prefsRepo, storage, mediaRepo, draftRepo, taskRepo, sliceScheduler, reconcileUseCase
            )
        )
        advanceUntilIdle()

        assertEquals(3, viewModel.uiState.value.allMedia.size)

        // Filter videos
        viewModel.onSelectMediaFilter(MediaFilter.VIDEO)
        advanceUntilIdle()
        assertEquals(listOf(m3.id), viewModel.uiState.value.allMedia.map { it.id })

        // Play isolated folder
        viewModel.onSelectMediaFilter(MediaFilter.ALL)
        viewModel.onPlayFolder("Rock/Open Archive", includeSubfolders = false)
        advanceUntilIdle()
        assertEquals(listOf(m2.id), playback.lastPlayedQueue.map { it.id })

        // Create playlist, add items, select, reorder
        viewModel.onCreatePlaylist("Favoritas", "Minhas favoritas")
        advanceUntilIdle()
        val playlist = viewModel.uiState.value.playlists.first()
        viewModel.onAddMultipleMediaToPlaylist(playlist.id, listOf(m1.id, m2.id, m3.id))
        viewModel.onSelectTab(LibraryTab.PLAYLISTS)
        viewModel.onSelectPlaylist(playlist.id)
        advanceUntilIdle()

        assertEquals(listOf(m1.id, m2.id, m3.id), viewModel.uiState.value.selectedPlaylistDetail?.items?.map { it.id })

        viewModel.onMovePlaylistItem(playlist.id, fromIndex = 0, toIndex = 2)
        advanceUntilIdle()
        assertEquals(listOf(m2.id, m3.id, m1.id), viewModel.uiState.value.selectedPlaylistDetail?.items?.map { it.id })

        // Reconcile library reports summary
        viewModel.onReconcileLibrary()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.snackbarMessage?.contains("1 novos") == true)

        // Delete playlist clears detail
        viewModel.onDeletePlaylist(playlist.id)
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.selectedPlaylistDetail)
        assertTrue(viewModel.uiState.value.playlists.isEmpty())
    }

    @Test
    fun `renames and deletes subfolders updating selectedDetail and preserving media on move to parent`() = runTest {
        val m1 = sampleItem(1, "Time", path = "Rock/Open Archive")
        val mediaRepo = FakeLibraryMediaRepository(listOf(m1))
        val playlistRepo = FakeLibraryPlaylistRepository()
        val prefsRepo = InMemoryPreferencesRepository(
            UserPreferences(onboardingCompleted = true, primaryRootUri = "content://tree/TuneVault")
        )
        val playback = FakeLibraryPlaybackController()
        val storage = FakeLibraryStorageGateway(subfolders = listOf("Rock", "Rock/Open Archive", "Empty"))
        val reconcileUseCase = ReconcileLibraryUseCase(object : LibraryScannerGateway {
            override suspend fun scanAndReconcile() = AppResult.Success(ReconciliationReport(1, 0, 0, 1, 0))
        })
        val draftRepo = NoOpLibraryDraftRepository()
        val taskRepo = NoOpLibraryTaskRepository()
        val sliceScheduler = IdleLibrarySliceScheduler

        val viewModel = LibraryViewModel(
            mediaRepository = mediaRepo,
            playlistRepository = playlistRepo,
            preferencesRepository = prefsRepo,
            storageGateway = storage,
            reconcileLibraryUseCase = reconcileUseCase,
            playScopeUseCase = PlayScopeUseCase(mediaRepo, playback),
            playbackController = playback,
            renameFolderUseCase = RenameFolderUseCase(
                prefsRepo, storage, mediaRepo, draftRepo, taskRepo, sliceScheduler, reconcileUseCase
            ),
            deleteFolderUseCase = DeleteFolderUseCase(
                prefsRepo, storage, mediaRepo, draftRepo, taskRepo, sliceScheduler, reconcileUseCase
            )
        )
        advanceUntilIdle()

        viewModel.onSelectTab(LibraryTab.FOLDERS)
        viewModel.onSelectFolder("Rock/Open Archive")
        advanceUntilIdle()

        // Rename active folder -> selectedDetail follows renamed path
        viewModel.onRenameFolder("Rock/Open Archive", "Archive")
        advanceUntilIdle()
        assertEquals(LibraryDetailSelection.FolderDetail("Rock/Archive"), viewModel.uiState.value.selectedDetail)
        assertEquals("Rock/Archive", mediaRepo.getMediaById(1L)?.relativePath)

        // Delete non-empty folder moving contents to parent ("Rock")
        viewModel.onRequestDeleteFolder("Rock/Archive")
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.folderManagement.deletePrompt is FolderDeletePromptState.Ready)
        viewModel.onConfirmDeleteFolder("Rock/Archive", moveContentsToParent = true)
        advanceUntilIdle()
        assertEquals(FolderDeletePromptState.Idle, viewModel.uiState.value.folderManagement.deletePrompt)
        assertEquals(LibraryDetailSelection.FolderDetail("Rock"), viewModel.uiState.value.selectedDetail)
        assertEquals("Rock", mediaRepo.getMediaById(1L)?.relativePath)
    }

    @Test
    fun `filters low quality audio across ALL and FOLDERS and resets automatically when none remain`() = runTest {
        val highOpus = sampleItem(1, "Clean Opus", path = "Rock", audioCodec = "OPUS", audioBitrateKbps = 160)
        val lowHeAac = sampleItem(2, "Degraded 48k", path = "Rock", audioCodec = "HE-AAC", audioBitrateKbps = 48)
        val lowAac = sampleItem(3, "Degraded 64k", path = "Pop", audioCodec = "AAC", audioBitrateKbps = 64)

        val mediaRepo = FakeLibraryMediaRepository(listOf(highOpus, lowHeAac, lowAac))
        val playlistRepo = FakeLibraryPlaylistRepository()
        val prefsRepo = InMemoryPreferencesRepository(
            UserPreferences(onboardingCompleted = true, primaryRootUri = "content://tree/TuneVault")
        )
        val playback = FakeLibraryPlaybackController()
        val storage = FakeLibraryStorageGateway(subfolders = listOf("Rock", "Pop"))
        val reconcileUseCase = ReconcileLibraryUseCase(object : LibraryScannerGateway {
            override suspend fun scanAndReconcile() = AppResult.Success(ReconciliationReport(3, 3, 0, 0, 0))
        })
        val draftRepo = NoOpLibraryDraftRepository()
        val taskRepo = NoOpLibraryTaskRepository()
        val sliceScheduler = IdleLibrarySliceScheduler

        val viewModel = LibraryViewModel(
            mediaRepository = mediaRepo,
            playlistRepository = playlistRepo,
            preferencesRepository = prefsRepo,
            storageGateway = storage,
            reconcileLibraryUseCase = reconcileUseCase,
            playScopeUseCase = PlayScopeUseCase(mediaRepo, playback),
            playbackController = playback,
            renameFolderUseCase = RenameFolderUseCase(
                prefsRepo, storage, mediaRepo, draftRepo, taskRepo, sliceScheduler, reconcileUseCase
            ),
            deleteFolderUseCase = DeleteFolderUseCase(
                prefsRepo, storage, mediaRepo, draftRepo, taskRepo, sliceScheduler, reconcileUseCase
            )
        )
        advanceUntilIdle()

        assertEquals(2, viewModel.uiState.value.lowQualityAudioCount)
        assertEquals(false, viewModel.uiState.value.onlyLowQualityAudio)

        viewModel.onToggleOnlyLowQualityAudio()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.onlyLowQualityAudio)
        assertEquals(listOf(2L, 3L), viewModel.uiState.value.allMedia.map { it.id })

        // Folder detail also honors the low-quality chip
        viewModel.onSelectTab(LibraryTab.FOLDERS)
        viewModel.onSelectFolder("Rock")
        advanceUntilIdle()
        assertEquals(listOf(2L), viewModel.uiState.value.selectedFolderItems.map { it.id })

        // Removing remaining low-quality items hides chip & resets filter automatically
        viewModel.onDeleteMedia(lowHeAac, deletePhysicalFile = false)
        viewModel.onDeleteMedia(lowAac, deletePhysicalFile = false)
        advanceUntilIdle()
        assertEquals(0, viewModel.uiState.value.lowQualityAudioCount)
        assertEquals(false, viewModel.uiState.value.onlyLowQualityAudio)
        assertEquals(listOf(1L), viewModel.uiState.value.allMedia.map { it.id })
    }
}

private class FakeLibraryMediaRepository(initialItems: List<MediaItem>) : MediaRepository {
    private val items = MutableStateFlow(initialItems)

    override fun observeAllMedia(mediaTypeFilter: MediaType?, includeMissing: Boolean): Flow<List<MediaItem>> =
        items.map { list ->
            list.filter { (includeMissing || !it.isMissing) && (mediaTypeFilter == null || it.mediaType == mediaTypeFilter) }
        }

    override fun observeMediaByFolder(
        relativePath: String,
        includeSubfolders: Boolean,
        mediaTypeFilter: MediaType?
    ): Flow<List<MediaItem>> = items.map { list ->
        list.filter { item ->
            val pathMatches = if (includeSubfolders) {
                relativePath.isEmpty() || item.relativePath == relativePath || item.relativePath.startsWith("$relativePath/")
            } else {
                item.relativePath == relativePath
            }
            pathMatches && !item.isMissing && (mediaTypeFilter == null || item.mediaType == mediaTypeFilter)
        }
    }

    override fun observeMediaById(mediaId: Long): Flow<MediaItem?> =
        items.map { list -> list.firstOrNull { it.id == mediaId } }

    override fun searchMedia(query: String, mediaTypeFilter: MediaType?): Flow<List<MediaItem>> =
        items.map { list ->
            list.filter {
                !it.isMissing &&
                    (mediaTypeFilter == null || it.mediaType == mediaTypeFilter) &&
                    it.title.contains(query, ignoreCase = true)
            }
        }

    override fun observeDistinctFolderPaths(): Flow<List<String>> =
        items.map { list -> list.map { it.relativePath }.distinct() }

    override fun observeMonitoredRoots(): Flow<List<MonitoredRoot>> = MutableStateFlow(emptyList())

    override suspend fun getMediaById(mediaId: Long): MediaItem? = items.value.firstOrNull { it.id == mediaId }
    override suspend fun getMediaByDocumentUri(documentUri: String): MediaItem? = items.value.firstOrNull { it.documentUri == documentUri }
    override suspend fun getAllMediaSnapshot(includeMissing: Boolean): List<MediaItem> = items.value

    override suspend fun getMediaForScope(scope: PlayScope): List<MediaItem> = when (scope) {
        is PlayScope.All -> items.value.filter { scope.mediaTypeFilter == null || it.mediaType == scope.mediaTypeFilter }
        is PlayScope.GeneralFolder -> items.value.filter { it.relativePath.isEmpty() && (scope.mediaTypeFilter == null || it.mediaType == scope.mediaTypeFilter) }
        is PlayScope.Folder -> items.value.filter { item ->
            val matches = if (scope.includeSubfolders) {
                item.relativePath == scope.relativePath || item.relativePath.startsWith("${scope.relativePath}/")
            } else {
                item.relativePath == scope.relativePath
            }
            matches && (scope.mediaTypeFilter == null || item.mediaType == scope.mediaTypeFilter)
        }
        is PlayScope.Playlist -> emptyList()
    }

    override suspend fun upsertMedia(item: MediaItem): Long = item.id
    override suspend fun upsertAllMedia(items: List<MediaItem>): List<Long> = items.map { it.id }
    override suspend fun updateMediaLocation(mediaId: Long, documentUri: String, relativePath: String, fileName: String, isMissing: Boolean) = Unit
    override suspend fun updateRelativePathPrefix(oldPrefix: String, newPrefix: String): Int {
        var count = 0
        items.update { list ->
            list.map { item ->
                val rewritten = FolderPathUtils.rewritePathPrefix(item.relativePath, oldPrefix, newPrefix)
                if (rewritten != null) {
                    count++
                    item.copy(relativePath = rewritten)
                } else {
                    item
                }
            }
        }
        return count
    }
    override suspend fun markMissing(mediaIds: List<Long>, isMissing: Boolean) = Unit
    override suspend fun updateLastPlayedPosition(mediaId: Long, positionMs: Long) = Unit
    override suspend fun updateRawDescription(mediaId: Long, rawDescription: String?) = Unit
    override suspend fun deleteMediaById(mediaId: Long) {
        items.update { list -> list.filterNot { it.id == mediaId } }
    }
    override suspend fun deleteMediaByFolderPrefix(relativePathPrefix: String): Int {
        val before = items.value.size
        items.update { list -> list.filterNot { FolderPathUtils.isSameOrDescendant(it.relativePath, relativePathPrefix) } }
        return before - items.value.size
    }
    override suspend fun deleteMissingMedia(): Int = 0
    override suspend fun getMonitoredRootsSnapshot(): List<MonitoredRoot> = emptyList()
    override suspend fun upsertMonitoredRoot(root: MonitoredRoot): Long = 1L
    override suspend fun deleteMonitoredRoot(rootId: Long) = Unit
    override suspend fun setPrimaryRoot(rootId: Long) = Unit
}

private class FakeLibraryPlaylistRepository : PlaylistRepository {
    private val playlists = MutableStateFlow<List<Playlist>>(emptyList())
    private val entries = MutableStateFlow<Map<Long, List<Long>>>(emptyMap())
    private var nextId = 1L

    override fun observePlaylists(): Flow<List<Playlist>> = playlists
    override fun observePlaylistWithItems(playlistId: Long): Flow<PlaylistWithItems?> =
        entries.map { map ->
            val pl = playlists.value.firstOrNull { it.id == playlistId } ?: return@map null
            val mediaIds = map[playlistId].orEmpty()
            PlaylistWithItems(
                playlist = pl.copy(itemCount = mediaIds.size),
                items = mediaIds.map { id ->
                    MediaItem(
                        id = id,
                        documentUri = "content://doc/$id",
                        relativePath = "",
                        fileName = "f_$id.m4a",
                        title = "Track $id",
                        mediaType = MediaType.AUDIO,
                        durationMs = 1000L,
                        fileSizeBytes = 100L,
                        partialHashHex = "h$id"
                    )
                }
            )
        }

    override suspend fun getPlaylistWithItems(playlistId: Long): PlaylistWithItems? = null

    override suspend fun createPlaylist(name: String, description: String?): Long {
        val id = nextId++
        playlists.update { it + Playlist(id = id, name = name, description = description) }
        return id
    }

    override suspend fun updatePlaylist(playlistId: Long, name: String, description: String?) {
        playlists.update { list -> list.map { if (it.id == playlistId) it.copy(name = name, description = description) else it } }
    }

    override suspend fun deletePlaylist(playlistId: Long) {
        playlists.update { list -> list.filterNot { it.id == playlistId } }
        entries.update { it - playlistId }
    }

    override suspend fun addMediaToPlaylist(playlistId: Long, mediaId: Long) {
        addMultipleMediaToPlaylist(playlistId, listOf(mediaId))
    }

    override suspend fun addMultipleMediaToPlaylist(playlistId: Long, mediaIds: List<Long>) {
        entries.update { map ->
            val current = map[playlistId].orEmpty()
            map + (playlistId to (current + mediaIds).distinct())
        }
    }

    override suspend fun removeMediaFromPlaylist(playlistId: Long, mediaId: Long) {
        entries.update { map ->
            map + (playlistId to map[playlistId].orEmpty().filterNot { it == mediaId })
        }
    }

    override suspend fun reorderPlaylistEntries(playlistId: Long, orderedMediaIds: List<Long>) {
        entries.update { map -> map + (playlistId to orderedMediaIds) }
    }
}

private class FakeLibraryStorageGateway(subfolders: List<String>) : StorageGateway {
    private val folders = subfolders.toMutableList()
    override suspend fun persistTreePermission(treeUri: String): AppResult<MonitoredRoot, DomainError> =
        AppResult.Success(MonitoredRoot(treeUri = treeUri, displayName = "TuneVault", isPrimaryRoot = true))
    override suspend fun listSubfolders(treeUri: String): AppResult<List<String>, DomainError> =
        AppResult.Success(folders.toList())
    override suspend fun createSubfolder(treeUri: String, relativePath: String): AppResult<String, DomainError> {
        folders += relativePath
        return AppResult.Success(relativePath)
    }
    override suspend fun inspectSubfolder(treeUri: String, relativePath: String): AppResult<SubfolderInspection, DomainError> =
        AppResult.Success(SubfolderInspection(relativePath, directFileCount = 1, totalFileCount = 1, directSubfolderCount = 0, totalSubfolderCount = 0))
    override suspend fun renameSubfolder(treeUri: String, oldRelativePath: String, newFolderName: String): AppResult<String, DomainError> {
        val parent = FolderPathUtils.parentPathOf(oldRelativePath)
        val newPath = FolderPathUtils.joinPath(parent, newFolderName)
        val updated = folders.map { FolderPathUtils.rewritePathPrefix(it, oldRelativePath, newPath) ?: it }
        folders.clear()
        folders.addAll(updated)
        return AppResult.Success(newPath)
    }
    override suspend fun deleteSubfolder(treeUri: String, relativePath: String, moveContentsToParent: Boolean): AppResult<Unit, DomainError> {
        val parent = FolderPathUtils.parentPathOf(relativePath)
        val updated = folders.mapNotNull {
            when {
                !FolderPathUtils.isSameOrDescendant(it, relativePath) -> it
                moveContentsToParent -> FolderPathUtils.rewritePathPrefix(it, relativePath, parent)?.takeIf { p -> p.isNotEmpty() }
                else -> null
            }
        }
        folders.clear()
        folders.addAll(updated)
        return AppResult.Success(Unit)
    }
    override suspend fun listSupportedFiles(treeUri: String): AppResult<List<SafFileEntry>, DomainError> =
        AppResult.Success(emptyList())
    override suspend fun copyLocalFileToSaf(localFilePath: String, treeUri: String, relativePath: String, targetFileName: String, mimeType: String): AppResult<SafFileEntry, DomainError> = error("unused")
    override suspend fun copySafFileToLocal(documentUri: String, localDestPath: String): AppResult<String, DomainError> = error("unused")
    override suspend fun deleteDocument(documentUri: String): AppResult<Unit, DomainError> = AppResult.Success(Unit)
    override suspend fun computeFastContentHash(documentUri: String, fileSizeBytes: Long): AppResult<String, DomainError> = error("unused")
    override suspend fun extractLocalMetadata(documentUri: String): AppResult<LocalMediaMetadata, DomainError> = error("unused")
}

private class FakeLibraryPlaybackController : PlaybackController {
    private val _state = MutableStateFlow(PlaybackState())
    override val state: StateFlow<PlaybackState> = _state.asStateFlow()
    var lastPlayedQueue: List<MediaItem> = emptyList()

    override suspend fun connect() {
        _state.update { it.copy(isConnected = true) }
    }

    override fun playQueue(items: List<MediaItem>, startIndex: Int, startPositionMs: Long) {
        lastPlayedQueue = items
        _state.update { it.copy(currentItem = items.getOrNull(startIndex), queue = items, currentIndex = startIndex, isPlaying = true) }
    }

    override fun playPause() = Unit
    override fun play() = Unit
    override fun pause() = Unit
    override fun seekTo(positionMs: Long) = Unit
    override fun seekBy(deltaMs: Long) = Unit
    override fun skipToNext() = Unit
    override fun skipToPrevious() = Unit
    override fun skipToQueueIndex(index: Int) = Unit
    override fun setPlaybackSpeed(speed: Float) = Unit
    override fun setRepeatMode(repeatMode: RepeatMode) = Unit
    override fun setShuffleEnabled(enabled: Boolean) = Unit
    override fun setSleepTimer(option: SleepTimerOption) = Unit
    override fun enqueueNext(item: MediaItem) = Unit
    override fun enqueueAtEnd(item: MediaItem) = Unit
    override fun removeFromQueue(index: Int) = Unit
    override fun moveQueueItem(fromIndex: Int, toIndex: Int) = Unit
    override fun stopAndClear() = Unit
    override fun release() = Unit
}

private object IdleLibrarySliceScheduler : AlbumSliceScheduler {
    override fun enqueue(params: EnqueueAlbumSliceParams, replaceExisting: Boolean) = Unit
    override fun cancel(draftId: Long) = Unit
    override fun observeWorkState(draftId: Long): Flow<AlbumSliceWorkState> = flowOf(AlbumSliceWorkState.Idle)
}

private class NoOpLibraryDraftRepository : SlicingDraftRepository {
    override fun observeDrafts(): Flow<List<SlicingDraft>> = flowOf(emptyList())
    override fun observeDraftById(draftId: Long): Flow<SlicingDraft?> = flowOf(null)
    override suspend fun getDraftById(draftId: Long): SlicingDraft? = null
    override suspend fun getDraftBySourceFile(sourceFilePath: String): SlicingDraft? = null
    override suspend fun getAllDraftsSnapshot(): List<SlicingDraft> = emptyList()
    override suspend fun updateTargetPathPrefix(oldPrefix: String, newPrefix: String): Int = 0
    override suspend fun resetTargetPathForPrefix(oldPrefix: String, fallbackPath: String): Int = 0
    override suspend fun upsertDraft(draft: SlicingDraft): Long = draft.id
    override suspend fun deleteDraft(draftId: Long) = Unit
}

private class NoOpLibraryTaskRepository : DownloadTaskRepository {
    override fun observeTasks(): Flow<List<DownloadTask>> = flowOf(emptyList())
    override fun observeTaskById(taskId: String): Flow<DownloadTask?> = flowOf(null)
    override suspend fun getTaskById(taskId: String): DownloadTask? = null
    override suspend fun getAllTasksSnapshot(): List<DownloadTask> = emptyList()
    override suspend fun updateTargetPathPrefix(oldPrefix: String, newPrefix: String): Int = 0
    override suspend fun resetTargetPathForPrefix(oldPrefix: String, fallbackPath: String): Int = 0
    override suspend fun upsertTask(task: DownloadTask) = Unit
    override suspend fun updateProgress(taskId: String, status: DownloadStatus, progressPercent: Int, errorMessage: String?) = Unit
    override suspend fun updateCompleted(taskId: String, rawTempFilePath: String?) = Unit
    override suspend fun deleteTask(taskId: String) = Unit
    override suspend fun clearCompletedTasks() = Unit
}
