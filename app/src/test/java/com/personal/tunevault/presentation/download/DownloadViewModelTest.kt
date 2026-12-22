package com.personal.tunevault.presentation.download

import app.cash.turbine.test
import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.DownloadMode
import com.personal.tunevault.domain.model.DownloadProgress
import com.personal.tunevault.domain.model.DownloadRequest
import com.personal.tunevault.domain.model.DownloadStatus
import com.personal.tunevault.domain.model.DownloadTask
import com.personal.tunevault.domain.model.ExtractorUpdateStatus
import com.personal.tunevault.domain.model.LocalMediaMetadata
import com.personal.tunevault.domain.model.MediaItem
import com.personal.tunevault.domain.model.MediaType
import com.personal.tunevault.domain.model.MonitoredRoot
import com.personal.tunevault.domain.model.PlayScope
import com.personal.tunevault.domain.model.Playlist
import com.personal.tunevault.domain.model.PlaylistEntryInfo
import com.personal.tunevault.domain.model.PlaylistInfo
import com.personal.tunevault.domain.model.PlaylistWithItems
import com.personal.tunevault.domain.model.SafFileEntry
import com.personal.tunevault.domain.model.SlicingDraft
import com.personal.tunevault.domain.model.SubfolderInspection
import com.personal.tunevault.domain.model.UserPreferences
import com.personal.tunevault.domain.model.VideoChapterInfo
import com.personal.tunevault.domain.model.VideoComment
import com.personal.tunevault.domain.model.VideoInfo
import com.personal.tunevault.domain.model.VideoQuality
import com.personal.tunevault.domain.repository.MediaRepository
import com.personal.tunevault.domain.repository.PlaylistRepository
import com.personal.tunevault.domain.repository.SlicingDraftRepository
import com.personal.tunevault.domain.service.AlbumSliceScheduler
import com.personal.tunevault.domain.service.AlbumSliceWorkState
import com.personal.tunevault.domain.service.DownloadScheduler
import com.personal.tunevault.domain.service.EnqueueAlbumSliceParams
import com.personal.tunevault.domain.service.LibraryScannerGateway
import com.personal.tunevault.domain.service.StorageGateway
import com.personal.tunevault.domain.service.VideoExtractorGateway
import com.personal.tunevault.domain.usecase.ReconcileLibraryUseCase
import com.personal.tunevault.domain.usecase.download.EnqueueDownloadUseCase
import com.personal.tunevault.domain.usecase.download.EnqueuePlaylistBatchUseCase
import com.personal.tunevault.domain.usecase.download.InMemoryDownloadTaskRepository
import com.personal.tunevault.domain.usecase.download.InspectYoutubePlaylistUseCase
import com.personal.tunevault.domain.usecase.download.InspectYoutubeUrlUseCase
import com.personal.tunevault.domain.usecase.download.RecordingDownloadScheduler
import com.personal.tunevault.domain.usecase.storage.DeleteFolderUseCase
import com.personal.tunevault.domain.usecase.storage.InMemoryPreferencesRepository
import com.personal.tunevault.domain.usecase.storage.RenameFolderUseCase
import com.personal.tunevault.domain.util.FolderPathUtils
import com.personal.tunevault.domain.model.ReconciliationReport
import com.personal.tunevault.testing.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DownloadViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun `submit inspects url creates subfolder and playlist and enqueues download`() = runTest {
        val prefsRepo = InMemoryPreferencesRepository(
            UserPreferences(
                defaultVideoQuality = VideoQuality.P720,
                onboardingCompleted = true,
                primaryRootUri = "content://tree/TuneVault"
            )
        )
        val taskRepo = InMemoryDownloadTaskRepository()
        val scheduler = RecordingDownloadScheduler()
        val storage = FakeDownloadStorageGateway(initialSubfolders = listOf("Podcasts"))
        val playlists = FakePlaylistRepository()
        val drafts = FakeSlicingDraftRepository()
        val extractor = FakeDownloadExtractorGateway(
            videoInfo = VideoInfo(
                youtubeId = "abc123def45",
                canonicalUrl = "https://www.youtube.com/watch?v=abc123def45",
                title = "Live Set",
                uploader = "Canal Teste",
                durationMs = 300_000L,
                availableHeights = listOf(1080, 720, 480),
                chapters = listOf(
                    VideoChapterInfo("Intro", 0L, 60_000L),
                    VideoChapterInfo("Faixa 2", 60_000L, 300_000L)
                )
            )
        )

        val mediaRepo = FakeDownloadMediaRepository(folders = listOf("Rock"))
        val idleSliceScheduler = object : AlbumSliceScheduler {
            override fun enqueue(params: EnqueueAlbumSliceParams, replaceExisting: Boolean) = Unit
            override fun cancel(draftId: Long) = Unit
            override fun observeWorkState(draftId: Long): Flow<AlbumSliceWorkState> = flowOf(AlbumSliceWorkState.Idle)
        }
        val reconcile = ReconcileLibraryUseCase(object : LibraryScannerGateway {
            override suspend fun scanAndReconcile() = AppResult.Success(ReconciliationReport(0, 0, 0, 0, 0))
        })

        val viewModel = DownloadViewModel(
            inspectYoutubeUrlUseCase = InspectYoutubeUrlUseCase(extractor),
            inspectYoutubePlaylistUseCase = InspectYoutubePlaylistUseCase(extractor, mediaRepo),
            enqueueDownloadUseCase = EnqueueDownloadUseCase(taskRepo, scheduler, idGenerator = { "job-1" }),
            enqueuePlaylistBatchUseCase = EnqueuePlaylistBatchUseCase(taskRepo, playlists, scheduler),
            storageGateway = storage,
            mediaRepository = mediaRepo,
            playlistRepository = playlists,
            preferencesRepository = prefsRepo,
            renameFolderUseCase = RenameFolderUseCase(
                prefsRepo, storage, mediaRepo, drafts, taskRepo, idleSliceScheduler, reconcile
            ),
            deleteFolderUseCase = DeleteFolderUseCase(
                prefsRepo, storage, mediaRepo, drafts, taskRepo, idleSliceScheduler, reconcile
            ),
            downloadTaskRepository = taskRepo,
            downloadScheduler = scheduler,
            slicingDraftRepository = drafts
        )
        advanceUntilIdle()

        // Merged folder list from SAF + DB
        assertEquals(listOf("Podcasts", "Rock"), viewModel.uiState.value.configState.availableFolders)

        viewModel.onSubmitUrl("Live Set\nhttps://m.youtube.com/watch?v=abc123def45&list=RDabc123def45")
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.showConfigSheet)
        assertEquals("Live Set", viewModel.uiState.value.configState.videoInfo?.title)
        assertEquals(2, viewModel.uiState.value.configState.videoInfo?.chapters?.size)

        viewModel.onCreateSubfolder("Shows/2026")
        viewModel.onCreatePlaylist("Para ouvir na rua")
        advanceUntilIdle()

        assertEquals("Shows/2026", viewModel.uiState.value.configState.selectedRelativePath)
        assertNotNull(viewModel.uiState.value.configState.selectedPlaylistId)

        viewModel.onModeSelected(DownloadMode.SINGLE_AUDIO)
        viewModel.onTrimEnabledChanged(true)
        viewModel.onTrimStartChanged("00:10")
        viewModel.onTrimEndChanged("02:00")
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.configState.trimError)

        viewModel.onConfirmDownload()
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.showConfigSheet)
        val savedTask = taskRepo.getTaskById("job-1")
        assertNotNull(savedTask)
        assertEquals("Shows/2026", savedTask?.targetRelativePath)
        assertEquals(10_000L, savedTask?.trimStartMs)
        assertEquals(120_000L, savedTask?.trimEndMs)
        assertEquals(listOf("job-1" to false), scheduler.enqueued)
    }

    @Test
    fun `retry uses replaceExisting cancel updates status and open in studio resolves draft id`() = runTest {
        val prefsRepo = InMemoryPreferencesRepository(
            UserPreferences(onboardingCompleted = true, primaryRootUri = "content://tree/TuneVault")
        )
        val taskRepo = InMemoryDownloadTaskRepository()
        val scheduler = RecordingDownloadScheduler()
        val drafts = FakeSlicingDraftRepository()
        val draftId = drafts.upsertDraft(
            SlicingDraft(
                sourceFilePath = "/files/album_sources/a1/album.m4a",
                albumTitle = "Album Completo"
            )
        )

        val failedTask = DownloadTask(
            id = "f1",
            youtubeUrl = "https://www.youtube.com/watch?v=abc123def45",
            title = "Falho",
            mode = DownloadMode.VIDEO,
            status = DownloadStatus.FAILED,
            errorMessage = "Erro de rede"
        )
        val runningTask = DownloadTask(
            id = "r1",
            youtubeUrl = "https://www.youtube.com/watch?v=abc123def46",
            title = "Ativo",
            mode = DownloadMode.SINGLE_AUDIO,
            status = DownloadStatus.DOWNLOADING,
            progressPercent = 40
        )
        val completedAlbumTask = DownloadTask(
            id = "a1",
            youtubeUrl = "https://www.youtube.com/watch?v=abc123def47",
            title = "Album Completo",
            mode = DownloadMode.ALBUM_TO_SLICE,
            status = DownloadStatus.COMPLETED,
            progressPercent = 100,
            rawTempFilePath = "/files/album_sources/a1/album.m4a"
        )
        taskRepo.upsertTask(failedTask)
        taskRepo.upsertTask(runningTask)
        taskRepo.upsertTask(completedAlbumTask)

        val storage = FakeDownloadStorageGateway()
        val mediaRepo = FakeDownloadMediaRepository()
        val idleSliceScheduler = object : AlbumSliceScheduler {
            override fun enqueue(params: EnqueueAlbumSliceParams, replaceExisting: Boolean) = Unit
            override fun cancel(draftId: Long) = Unit
            override fun observeWorkState(draftId: Long): Flow<AlbumSliceWorkState> = flowOf(AlbumSliceWorkState.Idle)
        }
        val reconcile = ReconcileLibraryUseCase(object : LibraryScannerGateway {
            override suspend fun scanAndReconcile() = AppResult.Success(ReconciliationReport(0, 0, 0, 0, 0))
        })

        val playlists = FakePlaylistRepository()
        val extractor = FakeDownloadExtractorGateway()
        val viewModel = DownloadViewModel(
            inspectYoutubeUrlUseCase = InspectYoutubeUrlUseCase(extractor),
            inspectYoutubePlaylistUseCase = InspectYoutubePlaylistUseCase(extractor, mediaRepo),
            enqueueDownloadUseCase = EnqueueDownloadUseCase(taskRepo, scheduler),
            enqueuePlaylistBatchUseCase = EnqueuePlaylistBatchUseCase(taskRepo, playlists, scheduler),
            storageGateway = storage,
            mediaRepository = mediaRepo,
            playlistRepository = playlists,
            preferencesRepository = prefsRepo,
            renameFolderUseCase = RenameFolderUseCase(
                prefsRepo, storage, mediaRepo, drafts, taskRepo, idleSliceScheduler, reconcile
            ),
            deleteFolderUseCase = DeleteFolderUseCase(
                prefsRepo, storage, mediaRepo, drafts, taskRepo, idleSliceScheduler, reconcile
            ),
            downloadTaskRepository = taskRepo,
            downloadScheduler = scheduler,
            slicingDraftRepository = drafts
        )
        advanceUntilIdle()

        viewModel.onRetryTask(failedTask)
        viewModel.onCancelTask("r1")
        advanceUntilIdle()

        assertEquals(listOf("f1" to false), scheduler.enqueued)
        assertEquals(listOf("r1"), scheduler.cancelled)
        assertEquals(DownloadStatus.QUEUED, taskRepo.getTaskById("f1")?.status)
        assertEquals(DownloadStatus.CANCELLED, taskRepo.getTaskById("r1")?.status)

        viewModel.events.test {
            viewModel.onOpenAlbumInStudio(completedAlbumTask)
            assertEquals(DownloadScreenEvent.OpenInStudio(draftId), awaitItem())
            cancelAndIgnoreRemainingEvents()
        }

        viewModel.onClearCompleted()
        advanceUntilIdle()
        assertNull(taskRepo.getTaskById("a1"))
    }

    @Test
    fun `suggestedFolderPath rename and delete keep selectedRelativePath and folder list consistent`() = runTest {
        val prefsRepo = InMemoryPreferencesRepository(
            UserPreferences(onboardingCompleted = true, primaryRootUri = "content://tree/TuneVault")
        )
        val taskRepo = InMemoryDownloadTaskRepository()
        val scheduler = RecordingDownloadScheduler()
        val storage = FakeDownloadStorageGateway(initialSubfolders = listOf("Pink Floyd", "Pink Floyd/Animals"))
        val mediaRepo = FakeDownloadMediaRepository()
        val drafts = FakeSlicingDraftRepository()
        val idleSliceScheduler = object : AlbumSliceScheduler {
            override fun enqueue(params: EnqueueAlbumSliceParams, replaceExisting: Boolean) = Unit
            override fun cancel(draftId: Long) = Unit
            override fun observeWorkState(draftId: Long): Flow<AlbumSliceWorkState> = flowOf(AlbumSliceWorkState.Idle)
        }
        val reconcile = ReconcileLibraryUseCase(object : LibraryScannerGateway {
            override suspend fun scanAndReconcile() = AppResult.Success(ReconciliationReport(0, 0, 0, 0, 0))
        })

        val playlists = FakePlaylistRepository()
        val extractor = FakeDownloadExtractorGateway(
            videoInfo = VideoInfo(
                youtubeId = "xyz123abc45",
                canonicalUrl = "https://www.youtube.com/watch?v=xyz123abc45",
                title = "Pink Floyd - Wish You Were Here (Full Album)",
                uploader = "Classic Rock Channel",
                durationMs = 2_600_000L
            )
        )
        val viewModel = DownloadViewModel(
            inspectYoutubeUrlUseCase = InspectYoutubeUrlUseCase(extractor),
            inspectYoutubePlaylistUseCase = InspectYoutubePlaylistUseCase(extractor, mediaRepo),
            enqueueDownloadUseCase = EnqueueDownloadUseCase(taskRepo, scheduler),
            enqueuePlaylistBatchUseCase = EnqueuePlaylistBatchUseCase(taskRepo, playlists, scheduler),
            storageGateway = storage,
            mediaRepository = mediaRepo,
            playlistRepository = playlists,
            preferencesRepository = prefsRepo,
            renameFolderUseCase = RenameFolderUseCase(
                prefsRepo, storage, mediaRepo, drafts, taskRepo, idleSliceScheduler, reconcile
            ),
            deleteFolderUseCase = DeleteFolderUseCase(
                prefsRepo, storage, mediaRepo, drafts, taskRepo, idleSliceScheduler, reconcile
            ),
            downloadTaskRepository = taskRepo,
            downloadScheduler = scheduler,
            slicingDraftRepository = drafts
        )
        advanceUntilIdle()

        viewModel.onSubmitUrl("https://www.youtube.com/watch?v=xyz123abc45")
        advanceUntilIdle()
        assertEquals(
            "Pink Floyd/Wish You Were Here",
            viewModel.uiState.value.configState.suggestedFolderPath
        )

        viewModel.onApplySuggestedFolder("Pink Floyd/Wish You Were Here")
        advanceUntilIdle()
        assertEquals("Pink Floyd/Wish You Were Here", viewModel.uiState.value.configState.selectedRelativePath)

        viewModel.onRenameFolder("Pink Floyd", "Floyd")
        advanceUntilIdle()
        assertEquals("Floyd/Wish You Were Here", viewModel.uiState.value.configState.selectedRelativePath)
        assertTrue("Floyd/Wish You Were Here" in viewModel.uiState.value.configState.availableFolders)
        assertFalse("Pink Floyd/Wish You Were Here" in viewModel.uiState.value.configState.availableFolders)

        viewModel.onRequestDeleteFolder("Floyd/Wish You Were Here")
        advanceUntilIdle()
        viewModel.onConfirmDeleteFolder("Floyd/Wish You Were Here", moveContentsToParent = false)
        advanceUntilIdle()
        assertEquals("Floyd", viewModel.uiState.value.configState.selectedRelativePath)
        assertFalse("Floyd/Wish You Were Here" in viewModel.uiState.value.configState.availableFolders)
    }

    @Test
    fun `playlist flow deduplicates tracks, creates batch group, cancels and retries failures`() = runTest {
        val prefsRepo = InMemoryPreferencesRepository(
            UserPreferences(onboardingCompleted = true, primaryRootUri = "content://tree/TuneVault")
        )
        val taskRepo = InMemoryDownloadTaskRepository()
        val scheduler = RecordingDownloadScheduler()
        val storage = FakeDownloadStorageGateway()
        val playlists = FakePlaylistRepository()
        val drafts = FakeSlicingDraftRepository()
        val existingTrack = MediaItem(
            id = 5L,
            documentUri = "content://doc/t1",
            relativePath = "Pink Floyd/Animals",
            fileName = "01 - Pigs on the Wing 1.m4a",
            title = "Pigs on the Wing 1",
            mediaType = MediaType.AUDIO,
            durationMs = 85_000L,
            fileSizeBytes = 1_000_000L,
            partialHashHex = "h1",
            sourceYoutubeId = "trk00000001"
        )
        val mediaRepo = FakeDownloadMediaRepository(existingItems = listOf(existingTrack))
        val playlistInfo = PlaylistInfo(
            playlistId = "OLAK5uy_animals",
            canonicalUrl = "https://www.youtube.com/playlist?list=OLAK5uy_animals",
            title = "Album - Animals",
            uploader = "Pink Floyd - Topic",
            entries = listOf(
                PlaylistEntryInfo(1, "trk00000001", "https://www.youtube.com/watch?v=trk00000001", "Pigs on the Wing 1", durationMs = 85_000L),
                PlaylistEntryInfo(2, "trk00000002", "https://www.youtube.com/watch?v=trk00000002", "Dogs", durationMs = 1_024_000L),
                PlaylistEntryInfo(3, "trk00000003", "https://www.youtube.com/watch?v=trk00000003", "Sheep", durationMs = 620_000L)
            )
        )
        val extractor = FakeDownloadExtractorGateway(playlistInfo = playlistInfo)
        val idleSliceScheduler = object : AlbumSliceScheduler {
            override fun enqueue(params: EnqueueAlbumSliceParams, replaceExisting: Boolean) = Unit
            override fun cancel(draftId: Long) = Unit
            override fun observeWorkState(draftId: Long): Flow<AlbumSliceWorkState> = flowOf(AlbumSliceWorkState.Idle)
        }
        val reconcile = ReconcileLibraryUseCase(object : LibraryScannerGateway {
            override suspend fun scanAndReconcile() = AppResult.Success(ReconciliationReport(0, 0, 0, 0, 0))
        })

        var seq = 0
        val viewModel = DownloadViewModel(
            inspectYoutubeUrlUseCase = InspectYoutubeUrlUseCase(extractor),
            inspectYoutubePlaylistUseCase = InspectYoutubePlaylistUseCase(extractor, mediaRepo),
            enqueueDownloadUseCase = EnqueueDownloadUseCase(taskRepo, scheduler),
            enqueuePlaylistBatchUseCase = EnqueuePlaylistBatchUseCase(
                taskRepo,
                playlists,
                scheduler,
                idGenerator = { "seq_${++seq}" }
            ),
            storageGateway = storage,
            mediaRepository = mediaRepo,
            playlistRepository = playlists,
            preferencesRepository = prefsRepo,
            renameFolderUseCase = RenameFolderUseCase(
                prefsRepo, storage, mediaRepo, drafts, taskRepo, idleSliceScheduler, reconcile
            ),
            deleteFolderUseCase = DeleteFolderUseCase(
                prefsRepo, storage, mediaRepo, drafts, taskRepo, idleSliceScheduler, reconcile
            ),
            downloadTaskRepository = taskRepo,
            downloadScheduler = scheduler,
            slicingDraftRepository = drafts
        )
        advanceUntilIdle()

        viewModel.onSubmitUrl("https://music.youtube.com/watch?v=trk00000002&list=OLAK5uy_animals")
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.configState.isVideoInPlaylist)
        assertFalse(viewModel.uiState.value.configState.isPlaylistMode)

        viewModel.onInspectionScopeSelected(TargetInspectionScope.PLAYLIST)
        advanceUntilIdle()
        val cfg = viewModel.uiState.value.configState
        assertTrue(cfg.isPlaylistMode)
        assertEquals("Animals", cfg.playlistAlbumTitleInput)
        assertEquals("Pink Floyd", cfg.playlistArtistInput)
        assertEquals("Pink Floyd/Animals", cfg.suggestedFolderPath)
        // Track 1 already exists in library so only tracks 2 & 3 are pre-selected.
        assertEquals(setOf("trk00000002", "trk00000003"), cfg.selectedPlaylistEntryIds)

        viewModel.onConfirmDownload()
        advanceUntilIdle()

        val batchGroups = viewModel.uiState.value.queueItems.filterIsInstance<DownloadQueueItem.BatchGroup>()
        assertEquals(1, batchGroups.size)
        val batch = batchGroups.single()
        assertEquals(2, batch.totalCount)
        assertEquals(listOf(DownloadScheduler.QUEUE_DRAIN_TOKEN to false), scheduler.enqueued)

        val failedId = batch.tasks[0].id
        taskRepo.updateProgress(failedId, DownloadStatus.FAILED, 0, "Erro 403")
        advanceUntilIdle()

        viewModel.onRetryFailedInBatch(batch.batchId)
        advanceUntilIdle()
        assertEquals(DownloadStatus.QUEUED, taskRepo.getTaskById(failedId)?.status)

        viewModel.onCancelBatch(batch.batchId)
        advanceUntilIdle()
        assertTrue(taskRepo.getTasksByBatchId(batch.batchId).all { it.status == DownloadStatus.CANCELLED })
    }
}

internal class FakeDownloadExtractorGateway(
    private val videoInfo: VideoInfo = VideoInfo(
        youtubeId = "abc123def45",
        canonicalUrl = "https://www.youtube.com/watch?v=abc123def45",
        title = "Sample Video",
        uploader = "Uploader",
        durationMs = 180_000L
    ),
    private val playlistInfo: PlaylistInfo? = null,
    private val failInspect: Boolean = false
) : VideoExtractorGateway {
    override suspend fun ensureInitialized(): AppResult<Unit, DomainError> = AppResult.Success(Unit)

    override suspend fun fetchVideoInfo(url: String): AppResult<VideoInfo, DomainError> =
        if (failInspect) {
            AppResult.Failure(DomainError.Extraction("Sem conexão"))
        } else {
            AppResult.Success(videoInfo.copy(canonicalUrl = url))
        }

    override suspend fun fetchPlaylistInfo(
        url: String,
        maxEntries: Int
    ): AppResult<PlaylistInfo, DomainError> =
        if (failInspect || playlistInfo == null) {
            AppResult.Failure(DomainError.Extraction("Playlist indisponível"))
        } else {
            AppResult.Success(playlistInfo.copy(canonicalUrl = url))
        }

    override suspend fun fetchTopComments(url: String, maxComments: Int): AppResult<List<VideoComment>, DomainError> =
        AppResult.Success(emptyList())

    override fun download(request: DownloadRequest): Flow<DownloadProgress> = emptyFlow()

    override suspend fun cancelProcess(processId: String) = Unit

    override suspend fun updateExtractor(): AppResult<ExtractorUpdateStatus, DomainError> =
        AppResult.Success(ExtractorUpdateStatus(updated = false, message = "OK"))

    override suspend fun getExtractorVersion(): String? = "2026.01.01"
}

internal class FakeDownloadStorageGateway(
    initialSubfolders: List<String> = emptyList()
) : StorageGateway {
    private val folders = initialSubfolders.toMutableList()

    override suspend fun persistTreePermission(treeUri: String): AppResult<MonitoredRoot, DomainError> =
        AppResult.Success(MonitoredRoot(treeUri = treeUri, displayName = "TuneVault", isPrimaryRoot = true))

    override suspend fun listSubfolders(treeUri: String): AppResult<List<String>, DomainError> =
        AppResult.Success(folders.toList())

    override suspend fun createSubfolder(treeUri: String, relativePath: String): AppResult<String, DomainError> {
        if (relativePath !in folders) folders += relativePath
        return AppResult.Success(relativePath)
    }

    override suspend fun inspectSubfolder(treeUri: String, relativePath: String): AppResult<SubfolderInspection, DomainError> =
        AppResult.Success(SubfolderInspection(relativePath, 0, 0, 0, 0))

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

    override suspend fun copyLocalFileToSaf(
        localFilePath: String,
        treeUri: String,
        relativePath: String,
        targetFileName: String,
        mimeType: String
    ): AppResult<SafFileEntry, DomainError> = error("Not used")

    override suspend fun copySafFileToLocal(documentUri: String, localDestPath: String): AppResult<String, DomainError> =
        error("Not used")

    override suspend fun deleteDocument(documentUri: String): AppResult<Unit, DomainError> = AppResult.Success(Unit)

    override suspend fun computeFastContentHash(documentUri: String, fileSizeBytes: Long): AppResult<String, DomainError> =
        error("Not used")

    override suspend fun extractLocalMetadata(documentUri: String): AppResult<LocalMediaMetadata, DomainError> =
        error("Not used")
}

internal class FakeDownloadMediaRepository(
    folders: List<String> = emptyList(),
    private val existingItems: List<MediaItem> = emptyList()
) : MediaRepository {
    private val folderFlow = MutableStateFlow(folders)

    override fun observeAllMedia(mediaTypeFilter: MediaType?, includeMissing: Boolean): Flow<List<MediaItem>> = emptyFlow()
    override fun observeMediaByFolder(relativePath: String, includeSubfolders: Boolean, mediaTypeFilter: MediaType?): Flow<List<MediaItem>> = emptyFlow()
    override fun observeMediaById(mediaId: Long): Flow<MediaItem?> = emptyFlow()
    override fun searchMedia(query: String, mediaTypeFilter: MediaType?): Flow<List<MediaItem>> = emptyFlow()
    override fun observeDistinctFolderPaths(): Flow<List<String>> = folderFlow
    override fun observeMonitoredRoots(): Flow<List<MonitoredRoot>> = emptyFlow()
    override suspend fun getMediaById(mediaId: Long): MediaItem? = null
    override suspend fun getMediaByDocumentUri(documentUri: String): MediaItem? = null
    override suspend fun getAllMediaSnapshot(includeMissing: Boolean): List<MediaItem> = existingItems
    override suspend fun getMediaForScope(scope: PlayScope): List<MediaItem> = emptyList()
    override suspend fun upsertMedia(item: MediaItem): Long = 1L
    override suspend fun upsertAllMedia(items: List<MediaItem>): List<Long> = emptyList()
    override suspend fun updateMediaLocation(mediaId: Long, documentUri: String, relativePath: String, fileName: String, isMissing: Boolean) = Unit
    override suspend fun updateRelativePathPrefix(oldPrefix: String, newPrefix: String): Int = 0
    override suspend fun markMissing(mediaIds: List<Long>, isMissing: Boolean) = Unit
    override suspend fun updateLastPlayedPosition(mediaId: Long, positionMs: Long) = Unit
    override suspend fun updateRawDescription(mediaId: Long, rawDescription: String?) = Unit
    override suspend fun deleteMediaById(mediaId: Long) = Unit
    override suspend fun deleteMediaByFolderPrefix(relativePathPrefix: String): Int = 0
    override suspend fun deleteMissingMedia(): Int = 0
    override suspend fun getMonitoredRootsSnapshot(): List<MonitoredRoot> = emptyList()
    override suspend fun upsertMonitoredRoot(root: MonitoredRoot): Long = 1L
    override suspend fun deleteMonitoredRoot(rootId: Long) = Unit
    override suspend fun setPrimaryRoot(rootId: Long) = Unit
}

internal class FakePlaylistRepository : PlaylistRepository {
    private val items = MutableStateFlow<List<Playlist>>(emptyList())
    private var nextId = 1L

    override fun observePlaylists(): Flow<List<Playlist>> = items
    override fun observePlaylistWithItems(playlistId: Long): Flow<PlaylistWithItems?> = emptyFlow()
    override suspend fun getPlaylistWithItems(playlistId: Long): PlaylistWithItems? = null

    override suspend fun createPlaylist(name: String, description: String?): Long {
        val id = nextId++
        items.value = items.value + Playlist(id = id, name = name, description = description)
        return id
    }

    override suspend fun updatePlaylist(playlistId: Long, name: String, description: String?) = Unit
    override suspend fun deletePlaylist(playlistId: Long) = Unit
    override suspend fun addMediaToPlaylist(playlistId: Long, mediaId: Long) = Unit
    override suspend fun addMultipleMediaToPlaylist(playlistId: Long, mediaIds: List<Long>) = Unit
    override suspend fun removeMediaFromPlaylist(playlistId: Long, mediaId: Long) = Unit
    override suspend fun reorderPlaylistEntries(playlistId: Long, orderedMediaIds: List<Long>) = Unit
}

internal class FakeSlicingDraftRepository : SlicingDraftRepository {
    private val drafts = MutableStateFlow<List<SlicingDraft>>(emptyList())
    private var nextId = 1L

    override fun observeDrafts(): Flow<List<SlicingDraft>> = drafts
    override fun observeDraftById(draftId: Long): Flow<SlicingDraft?> =
        drafts.map { list -> list.firstOrNull { it.id == draftId } }

    override suspend fun getDraftById(draftId: Long): SlicingDraft? =
        drafts.value.firstOrNull { it.id == draftId }

    override suspend fun getDraftBySourceFile(sourceFilePath: String): SlicingDraft? =
        drafts.value.firstOrNull { it.sourceFilePath == sourceFilePath }

    override suspend fun getAllDraftsSnapshot(): List<SlicingDraft> = drafts.value

    override suspend fun updateTargetPathPrefix(oldPrefix: String, newPrefix: String): Int = 0

    override suspend fun resetTargetPathForPrefix(oldPrefix: String, fallbackPath: String): Int = 0

    override suspend fun upsertDraft(draft: SlicingDraft): Long {
        val id = if (draft.id == 0L) nextId++ else draft.id
        drafts.value = drafts.value.filterNot { it.id == id } + draft.copy(id = id)
        return id
    }

    override suspend fun deleteDraft(draftId: Long) {
        drafts.value = drafts.value.filterNot { it.id == draftId }
    }
}
