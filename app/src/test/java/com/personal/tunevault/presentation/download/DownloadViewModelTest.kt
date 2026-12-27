package com.personal.tunevault.presentation.download

import app.cash.turbine.test
import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.AudioFormat
import com.personal.tunevault.domain.model.AudioTrackOption
import com.personal.tunevault.domain.model.AudioTrackRole
import com.personal.tunevault.domain.model.DiagnosticCategory
import com.personal.tunevault.domain.model.DiagnosticLogEntry
import com.personal.tunevault.domain.model.DiagnosticSeverity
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
import com.personal.tunevault.domain.model.VideoQuickPreview
import com.personal.tunevault.domain.repository.DiagnosticLogRepository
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
import com.personal.tunevault.domain.service.YoutubeQuickPreviewGateway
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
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
            slicingDraftRepository = drafts,
            diagnosticLogRepository = FakeDiagnosticLogRepository()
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
        assertTrue("Shows/2026" in viewModel.uiState.value.configState.stagedFolders)
        assertEquals(0, storage.createSubfolderCalls.size)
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
            slicingDraftRepository = drafts,
            diagnosticLogRepository = FakeDiagnosticLogRepository()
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
        val storage = FakeDownloadStorageGateway(initialSubfolders = listOf("Open Archive", "Open Archive/Field Notes"))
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
                title = "Open Archive - Winter Acoustic Set (Full Album)",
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
            slicingDraftRepository = drafts,
            diagnosticLogRepository = FakeDiagnosticLogRepository()
        )
        advanceUntilIdle()

        viewModel.onSubmitUrl("https://www.youtube.com/watch?v=xyz123abc45")
        advanceUntilIdle()
        assertEquals(
            "Open Archive/Winter Acoustic Set",
            viewModel.uiState.value.configState.suggestedFolderPath
        )

        viewModel.onApplySuggestedFolder("Open Archive/Winter Acoustic Set")
        advanceUntilIdle()
        assertEquals("Open Archive/Winter Acoustic Set", viewModel.uiState.value.configState.selectedRelativePath)
        assertEquals(0, storage.createSubfolderCalls.size)
        assertTrue("Open Archive/Winter Acoustic Set" in viewModel.uiState.value.configState.stagedFolders)

        viewModel.onRenameFolder("Open Archive", "Archive")
        advanceUntilIdle()
        assertEquals(listOf("Open Archive" to "Archive"), storage.renameSubfolderCalls)
        assertEquals("Archive/Winter Acoustic Set", viewModel.uiState.value.configState.selectedRelativePath)
        assertTrue("Archive/Winter Acoustic Set" in viewModel.uiState.value.configState.availableFolders)
        assertTrue("Archive/Winter Acoustic Set" in viewModel.uiState.value.configState.stagedFolders)
        assertFalse("Open Archive/Winter Acoustic Set" in viewModel.uiState.value.configState.availableFolders)

        viewModel.onRequestDeleteFolder("Archive/Winter Acoustic Set")
        advanceUntilIdle()
        assertTrue(storage.inspectSubfolderCalls.isEmpty())
        viewModel.onConfirmDeleteFolder("Archive/Winter Acoustic Set", moveContentsToParent = false)
        advanceUntilIdle()
        assertTrue(storage.deleteSubfolderCalls.isEmpty())
        assertEquals("Archive", viewModel.uiState.value.configState.selectedRelativePath)
        assertFalse("Archive/Winter Acoustic Set" in viewModel.uiState.value.configState.availableFolders)
        assertFalse("Archive/Winter Acoustic Set" in viewModel.uiState.value.configState.stagedFolders)
    }

    @Test
    fun `virtual folders are staged renamed and deleted purely in memory without SAF calls`() = runTest {
        val prefsRepo = InMemoryPreferencesRepository(
            UserPreferences(onboardingCompleted = true, primaryRootUri = "content://tree/TuneVault")
        )
        val taskRepo = InMemoryDownloadTaskRepository()
        val scheduler = RecordingDownloadScheduler()
        val storage = FakeDownloadStorageGateway(initialSubfolders = listOf("Podcasts"))
        val mediaRepo = FakeDownloadMediaRepository()
        val drafts = FakeSlicingDraftRepository()
        val playlists = FakePlaylistRepository()
        val extractor = FakeDownloadExtractorGateway()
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
            slicingDraftRepository = drafts,
            diagnosticLogRepository = FakeDiagnosticLogRepository()
        )
        advanceUntilIdle()

        // Invalid name is rejected without mutating stagedFolders.
        viewModel.onCreateSubfolder("Invalid:Name")
        advanceUntilIdle()
        assertNotNull(viewModel.uiState.value.configState.folderError)
        assertTrue(viewModel.uiState.value.configState.stagedFolders.isEmpty())

        // Create nested virtual folder and verify zero SAF writes.
        viewModel.onCreateSubfolder("Open Archive/Field Notes")
        advanceUntilIdle()
        assertEquals("Open Archive/Field Notes", viewModel.uiState.value.configState.selectedRelativePath)
        assertEquals(setOf("Open Archive/Field Notes"), viewModel.uiState.value.configState.stagedFolders)
        assertTrue(storage.createSubfolderCalls.isEmpty())

        // Rename derived virtual parent "Open Archive" -> "Archive" in memory.
        viewModel.onRenameFolder("Open Archive", "Archive")
        advanceUntilIdle()
        assertEquals("Archive/Field Notes", viewModel.uiState.value.configState.selectedRelativePath)
        assertEquals(setOf("Archive/Field Notes"), viewModel.uiState.value.configState.stagedFolders)
        assertTrue(storage.renameSubfolderCalls.isEmpty())

        // Sibling conflict with physical folder "Podcasts" is rejected in memory.
        viewModel.onRenameFolder("Archive", "Podcasts")
        advanceUntilIdle()
        assertNotNull(viewModel.uiState.value.configState.folderManagement.errorMessage)
        assertEquals(setOf("Archive/Field Notes"), viewModel.uiState.value.configState.stagedFolders)

        // Inspect & delete virtual parent moving child to parent ("Field Notes").
        viewModel.onRequestDeleteFolder("Archive")
        advanceUntilIdle()
        assertTrue(storage.inspectSubfolderCalls.isEmpty())
        val prompt = viewModel.uiState.value.configState.folderManagement.deletePrompt
            as com.personal.tunevault.presentation.common.FolderDeletePromptState.Ready
        assertEquals(0, prompt.inspection.totalFileCount)
        assertEquals(1, prompt.inspection.totalSubfolderCount)

        viewModel.onConfirmDeleteFolder("Archive", moveContentsToParent = true)
        advanceUntilIdle()
        assertTrue(storage.deleteSubfolderCalls.isEmpty())
        assertEquals("Field Notes", viewModel.uiState.value.configState.selectedRelativePath)
        assertEquals(setOf("Field Notes"), viewModel.uiState.value.configState.stagedFolders)

        // Delete remaining virtual folder completely.
        viewModel.onConfirmDeleteFolder("Field Notes", moveContentsToParent = false)
        advanceUntilIdle()
        assertTrue(storage.deleteSubfolderCalls.isEmpty())
        assertEquals("", viewModel.uiState.value.configState.selectedRelativePath)
        assertTrue(viewModel.uiState.value.configState.stagedFolders.isEmpty())
    }

    @Test
    fun `editing cancelled single task restores presets reinjects virtual folder and replaces only on confirm`() = runTest {
        val prefsRepo = InMemoryPreferencesRepository(
            UserPreferences(
                defaultVideoQuality = VideoQuality.P1080,
                defaultAudioFormat = AudioFormat.M4A,
                onboardingCompleted = true,
                primaryRootUri = "content://tree/TuneVault"
            )
        )
        val taskRepo = InMemoryDownloadTaskRepository()
        val scheduler = RecordingDownloadScheduler()
        val storage = FakeDownloadStorageGateway(initialSubfolders = listOf("Existente"))
        val mediaRepo = FakeDownloadMediaRepository()
        val drafts = FakeSlicingDraftRepository()
        val playlists = FakePlaylistRepository()
        val playlistId = playlists.createPlaylist("Favoritas")
        val extractor = FakeDownloadExtractorGateway(
            videoInfo = VideoInfo(
                youtubeId = "abc123def45",
                canonicalUrl = "https://www.youtube.com/watch?v=abc123def45",
                title = "Live Track",
                uploader = "Band",
                durationMs = 240_000L
            )
        )
        val idleSliceScheduler = object : AlbumSliceScheduler {
            override fun enqueue(params: EnqueueAlbumSliceParams, replaceExisting: Boolean) = Unit
            override fun cancel(draftId: Long) = Unit
            override fun observeWorkState(draftId: Long): Flow<AlbumSliceWorkState> = flowOf(AlbumSliceWorkState.Idle)
        }
        val reconcile = ReconcileLibraryUseCase(object : LibraryScannerGateway {
            override suspend fun scanAndReconcile() = AppResult.Success(ReconciliationReport(0, 0, 0, 0, 0))
        })

        val cancelledTask = DownloadTask(
            id = "cancelled-1",
            youtubeUrl = "https://www.youtube.com/watch?v=abc123def45",
            title = "Live Track",
            mode = DownloadMode.SINGLE_AUDIO,
            targetRelativePath = "TypoBand/Album",
            targetPlaylistId = playlistId,
            trimStartMs = 15_000L,
            trimEndMs = 135_000L,
            requestedQuality = AudioFormat.OPUS.name,
            status = DownloadStatus.CANCELLED
        )
        taskRepo.upsertTask(cancelledTask)

        var seq = 0
        val viewModel = DownloadViewModel(
            inspectYoutubeUrlUseCase = InspectYoutubeUrlUseCase(extractor),
            inspectYoutubePlaylistUseCase = InspectYoutubePlaylistUseCase(extractor, mediaRepo),
            enqueueDownloadUseCase = EnqueueDownloadUseCase(taskRepo, scheduler, idGenerator = { "new-${++seq}" }),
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
            slicingDraftRepository = drafts,
            diagnosticLogRepository = FakeDiagnosticLogRepository()
        )
        advanceUntilIdle()

        // 1. Open edit -> restores presets, reinjects missing folder in stagedFolders, triggers auto-inspection.
        viewModel.onEditCancelledTask(cancelledTask)
        advanceUntilIdle()

        val cfg = viewModel.uiState.value.configState
        assertTrue(viewModel.uiState.value.showConfigSheet)
        assertEquals("https://www.youtube.com/watch?v=abc123def45", viewModel.uiState.value.urlInput)
        assertEquals(DownloadMode.SINGLE_AUDIO, cfg.selectedMode)
        assertEquals(AudioFormat.OPUS, cfg.selectedAudioFormat)
        assertEquals("TypoBand/Album", cfg.selectedRelativePath)
        assertTrue("TypoBand/Album" in cfg.stagedFolders)
        assertEquals(playlistId, cfg.selectedPlaylistId)
        assertTrue(cfg.trimEnabled)
        assertEquals("00:15", cfg.trimStartText)
        assertEquals("02:15", cfg.trimEndText)
        assertEquals(setOf("cancelled-1"), cfg.reconfiguringTaskIds)
        assertEquals(1, extractor.videoInfoCalls)
        assertTrue(storage.createSubfolderCalls.isEmpty())

        // 2. Dismiss without confirming keeps CANCELLED card intact and clears reconfiguringTaskIds.
        viewModel.onDismissConfigSheet()
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.showConfigSheet)
        assertNotNull(taskRepo.getTaskById("cancelled-1"))
        assertTrue(viewModel.uiState.value.configState.reconfiguringTaskIds.isEmpty())

        // 3. Reopen, fix folder typo virtually, confirm -> replaces old CANCELLED task with new queued task.
        viewModel.onEditCancelledTask(cancelledTask)
        advanceUntilIdle()
        viewModel.onCreateSubfolder("RightBand/Album")
        advanceUntilIdle()
        assertEquals("RightBand/Album", viewModel.uiState.value.configState.selectedRelativePath)
        assertTrue(storage.createSubfolderCalls.isEmpty())

        viewModel.onConfirmDownload()
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.showConfigSheet)
        assertNull(taskRepo.getTaskById("cancelled-1"))
        val replacement = taskRepo.getTaskById("new-1")
        assertNotNull(replacement)
        assertEquals(DownloadStatus.QUEUED, replacement?.status)
        assertEquals("RightBand/Album", replacement?.targetRelativePath)
        assertEquals(AudioFormat.OPUS.name, replacement?.requestedQuality)
        assertEquals(15_000L, replacement?.trimStartMs)
        assertEquals(135_000L, replacement?.trimEndMs)
        assertEquals(playlistId, replacement?.targetPlaylistId)
        assertTrue(viewModel.uiState.value.configState.reconfiguringTaskIds.isEmpty())
    }

    @Test
    fun `editing cancelled batch uses sourcePlaylistUrl and deletes only cancelled records on confirm`() = runTest {
        val prefsRepo = InMemoryPreferencesRepository(
            UserPreferences(onboardingCompleted = true, primaryRootUri = "content://tree/TuneVault")
        )
        val taskRepo = InMemoryDownloadTaskRepository()
        val scheduler = RecordingDownloadScheduler()
        val storage = FakeDownloadStorageGateway()
        val mediaRepo = FakeDownloadMediaRepository()
        val drafts = FakeSlicingDraftRepository()
        val playlists = FakePlaylistRepository()
        val playlistInfo = PlaylistInfo(
            playlistId = "OLAK5uy_test",
            canonicalUrl = "https://www.youtube.com/playlist?list=OLAK5uy_test",
            title = "Album - Field Notes",
            uploader = "Open Archive - Topic",
            entries = listOf(
                PlaylistEntryInfo(1, "trk00000001", "https://www.youtube.com/watch?v=trk00000001", "Track 1", durationMs = 60_000L),
                PlaylistEntryInfo(2, "trk00000002", "https://www.youtube.com/watch?v=trk00000002", "Track 2", durationMs = 120_000L)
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

        val completedTrack = DownloadTask(
            id = "b-done",
            youtubeUrl = "https://www.youtube.com/watch?v=trk00000001",
            title = "Track 1",
            mode = DownloadMode.SINGLE_AUDIO,
            status = DownloadStatus.COMPLETED,
            batchId = "batch-old",
            batchTitle = "Field Notes",
            sourcePlaylistUrl = "https://www.youtube.com/playlist?list=OLAK5uy_test",
            targetRelativePath = "Open Archve/Field Notes",
            albumOverride = "Field Notes Remaster",
            artistOverride = "Open Archive",
            requestedQuality = AudioFormat.MP3.name,
            trackNumber = 1,
            trackTotal = 2
        )
        val cancelledTrack = DownloadTask(
            id = "b-cancel",
            youtubeUrl = "https://www.youtube.com/watch?v=trk00000002",
            title = "Track 2",
            mode = DownloadMode.SINGLE_AUDIO,
            status = DownloadStatus.CANCELLED,
            batchId = "batch-old",
            batchTitle = "Field Notes",
            sourcePlaylistUrl = "https://www.youtube.com/playlist?list=OLAK5uy_test",
            targetRelativePath = "Open Archve/Field Notes",
            albumOverride = "Field Notes Remaster",
            artistOverride = "Open Archive",
            requestedQuality = AudioFormat.MP3.name,
            trackNumber = 2,
            trackTotal = 2
        )
        taskRepo.upsertTasks(listOf(completedTrack, cancelledTrack))

        var seq = 0
        val viewModel = DownloadViewModel(
            inspectYoutubeUrlUseCase = InspectYoutubeUrlUseCase(extractor),
            inspectYoutubePlaylistUseCase = InspectYoutubePlaylistUseCase(extractor, mediaRepo),
            enqueueDownloadUseCase = EnqueueDownloadUseCase(taskRepo, scheduler),
            enqueuePlaylistBatchUseCase = EnqueuePlaylistBatchUseCase(
                taskRepo, playlists, scheduler, idGenerator = { "re_${++seq}" }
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
            slicingDraftRepository = drafts,
            diagnosticLogRepository = FakeDiagnosticLogRepository()
        )
        advanceUntilIdle()

        val batchGroup = viewModel.uiState.value.queueItems.filterIsInstance<DownloadQueueItem.BatchGroup>().single()
        assertTrue(batchGroup.canEditCancelled)
        assertFalse(batchGroup.isAllCancelled)

        viewModel.onEditCancelledBatch(batchGroup)
        advanceUntilIdle()

        val cfg = viewModel.uiState.value.configState
        assertTrue(cfg.isPlaylistMode)
        assertEquals("https://www.youtube.com/playlist?list=OLAK5uy_test", cfg.playlistUrl)
        assertEquals("Open Archve/Field Notes", cfg.selectedRelativePath)
        assertTrue("Open Archve/Field Notes" in cfg.stagedFolders)
        assertEquals("Field Notes Remaster", cfg.playlistAlbumTitleInput)
        assertEquals("Open Archive", cfg.playlistArtistInput)
        assertEquals(AudioFormat.MP3, cfg.selectedAudioFormat)
        assertEquals(setOf("b-cancel"), cfg.reconfiguringTaskIds)
        assertEquals(1, extractor.playlistInfoCalls)

        viewModel.onRenameFolder("Open Archve", "Open Archive")
        advanceUntilIdle()
        assertEquals("Open Archive/Field Notes", viewModel.uiState.value.configState.selectedRelativePath)
        assertTrue(storage.renameSubfolderCalls.isEmpty())

        viewModel.onConfirmDownload()
        advanceUntilIdle()

        // Only cancelled record is removed; completed track stays intact!
        assertNull(taskRepo.getTaskById("b-cancel"))
        assertNotNull(taskRepo.getTaskById("b-done"))
        val newTasks = taskRepo.getAllTasksSnapshot().filter { it.batchId != "batch-old" }
        assertEquals(2, newTasks.size)
        assertTrue(newTasks.all { it.targetRelativePath == "Open Archive/Field Notes" })
    }

    @Test
    fun `submitting new link or failing enqueue never deletes cancelled task`() = runTest {
        val prefsRepo = InMemoryPreferencesRepository(
            UserPreferences(onboardingCompleted = true, primaryRootUri = "content://tree/TuneVault")
        )
        val taskRepo = InMemoryDownloadTaskRepository()
        val scheduler = RecordingDownloadScheduler()
        val storage = FakeDownloadStorageGateway()
        val mediaRepo = FakeDownloadMediaRepository()
        val drafts = FakeSlicingDraftRepository()
        val playlists = FakePlaylistRepository()
        val extractor = FakeDownloadExtractorGateway()
        val idleSliceScheduler = object : AlbumSliceScheduler {
            override fun enqueue(params: EnqueueAlbumSliceParams, replaceExisting: Boolean) = Unit
            override fun cancel(draftId: Long) = Unit
            override fun observeWorkState(draftId: Long): Flow<AlbumSliceWorkState> = flowOf(AlbumSliceWorkState.Idle)
        }
        val reconcile = ReconcileLibraryUseCase(object : LibraryScannerGateway {
            override suspend fun scanAndReconcile() = AppResult.Success(ReconciliationReport(0, 0, 0, 0, 0))
        })

        val cancelledTask = DownloadTask(
            id = "keep-me",
            youtubeUrl = "https://www.youtube.com/watch?v=abc123def45",
            title = "Cancelado",
            mode = DownloadMode.SINGLE_AUDIO,
            targetRelativePath = "Keep/Folder",
            trimStartMs = 30_000L,
            trimEndMs = null,
            status = DownloadStatus.CANCELLED
        )
        taskRepo.upsertTask(cancelledTask)

        var seq = 0
        val viewModel = DownloadViewModel(
            inspectYoutubeUrlUseCase = InspectYoutubeUrlUseCase(extractor),
            inspectYoutubePlaylistUseCase = InspectYoutubePlaylistUseCase(extractor, mediaRepo),
            enqueueDownloadUseCase = EnqueueDownloadUseCase(taskRepo, scheduler, idGenerator = { "other-${++seq}" }),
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
            slicingDraftRepository = drafts,
            diagnosticLogRepository = FakeDiagnosticLogRepository()
        )
        advanceUntilIdle()

        // Fail enqueue due to invalid trim end <= start; cancelled task stays intact.
        viewModel.onEditCancelledTask(cancelledTask)
        advanceUntilIdle()
        viewModel.onTrimEndChanged("00:10")
        advanceUntilIdle()
        viewModel.onConfirmDownload()
        advanceUntilIdle()
        assertNotNull(taskRepo.getTaskById("keep-me"))
        assertEquals(setOf("keep-me"), viewModel.uiState.value.configState.reconfiguringTaskIds)

        // Submit an unrelated link -> clears reconfiguringTaskIds so confirming does not delete keep-me.
        viewModel.onSubmitUrl("https://www.youtube.com/watch?v=zzzzzzzzzzz")
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.configState.reconfiguringTaskIds.isEmpty())
        viewModel.onConfirmDownload()
        advanceUntilIdle()
        assertNotNull(taskRepo.getTaskById("keep-me"))
        assertNotNull(taskRepo.getTaskById("other-1"))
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
            relativePath = "Open Archive/Field Notes",
            fileName = "01 - Prelude.m4a",
            title = "Prelude",
            mediaType = MediaType.AUDIO,
            durationMs = 85_000L,
            fileSizeBytes = 1_000_000L,
            partialHashHex = "h1",
            sourceYoutubeId = "trk00000001"
        )
        val mediaRepo = FakeDownloadMediaRepository(existingItems = listOf(existingTrack))
        val playlistInfo = PlaylistInfo(
            playlistId = "OLAK5uy_fieldnotes",
            canonicalUrl = "https://www.youtube.com/playlist?list=OLAK5uy_fieldnotes",
            title = "Album - Field Notes",
            uploader = "Open Archive - Topic",
            entries = listOf(
                PlaylistEntryInfo(1, "trk00000001", "https://www.youtube.com/watch?v=trk00000001", "Prelude", durationMs = 85_000L),
                PlaylistEntryInfo(2, "trk00000002", "https://www.youtube.com/watch?v=trk00000002", "Chapter One", durationMs = 1_024_000L),
                PlaylistEntryInfo(3, "trk00000003", "https://www.youtube.com/watch?v=trk00000003", "Chapter Two", durationMs = 620_000L)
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
            slicingDraftRepository = drafts,
            diagnosticLogRepository = FakeDiagnosticLogRepository()
        )
        advanceUntilIdle()

        viewModel.onSubmitUrl("https://music.youtube.com/watch?v=trk00000002&list=OLAK5uy_fieldnotes")
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.configState.isVideoInPlaylist)
        assertFalse(viewModel.uiState.value.configState.isPlaylistMode)

        viewModel.onInspectionScopeSelected(TargetInspectionScope.PLAYLIST)
        advanceUntilIdle()
        val cfg = viewModel.uiState.value.configState
        assertTrue(cfg.isPlaylistMode)
        assertEquals("Field Notes", cfg.playlistAlbumTitleInput)
        assertEquals("Open Archive", cfg.playlistArtistInput)
        assertEquals("Open Archive/Field Notes", cfg.suggestedFolderPath)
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

    @Test
    fun `viewing task and batch diagnostics resolves persisted logs and falls back to errorMessage`() = runTest {
        val prefsRepo = InMemoryPreferencesRepository(
            UserPreferences(onboardingCompleted = true, primaryRootUri = "content://tree/TuneVault")
        )
        val taskRepo = InMemoryDownloadTaskRepository()
        val scheduler = RecordingDownloadScheduler()
        val storage = FakeDownloadStorageGateway()
        val mediaRepo = FakeDownloadMediaRepository()
        val drafts = FakeSlicingDraftRepository()
        val playlists = FakePlaylistRepository()
        val extractor = FakeDownloadExtractorGateway()
        val idleSliceScheduler = object : AlbumSliceScheduler {
            override fun enqueue(params: EnqueueAlbumSliceParams, replaceExisting: Boolean) = Unit
            override fun cancel(draftId: Long) = Unit
            override fun observeWorkState(draftId: Long): Flow<AlbumSliceWorkState> = flowOf(AlbumSliceWorkState.Idle)
        }
        val reconcile = ReconcileLibraryUseCase(object : LibraryScannerGateway {
            override suspend fun scanAndReconcile() = AppResult.Success(ReconciliationReport(0, 0, 0, 0, 0))
        })

        val failedTrack1 = DownloadTask(
            id = "bt1",
            youtubeUrl = "https://www.youtube.com/watch?v=trk00000001",
            title = "Faixa 1",
            mode = DownloadMode.SINGLE_AUDIO,
            status = DownloadStatus.FAILED,
            errorMessage = "HTTP 403",
            batchId = "batch-diag",
            batchTitle = "Álbum Diag",
            trackNumber = 1
        )
        val failedTrack2 = DownloadTask(
            id = "bt2",
            youtubeUrl = "https://www.youtube.com/watch?v=trk00000002",
            title = "Faixa 2",
            mode = DownloadMode.SINGLE_AUDIO,
            status = DownloadStatus.FAILED,
            errorMessage = "SAF negado",
            batchId = "batch-diag",
            batchTitle = "Álbum Diag",
            trackNumber = 2
        )
        val legacyFailedTask = DownloadTask(
            id = "legacy-fail",
            youtubeUrl = "https://www.youtube.com/watch?v=trk00000003",
            title = "Legado",
            mode = DownloadMode.VIDEO,
            status = DownloadStatus.FAILED,
            errorMessage = "Erro legado de rede"
        )
        taskRepo.upsertTasks(listOf(failedTrack1, failedTrack2, legacyFailedTask))

        val diagRepo = FakeDiagnosticLogRepository(
            listOf(
                DiagnosticLogEntry(
                    id = 10L,
                    timestampEpochMs = 2_000L,
                    severity = DiagnosticSeverity.ERROR,
                    category = DiagnosticCategory.DOWNLOAD_EXTRACTOR,
                    operation = "download(SINGLE_AUDIO)",
                    summaryMessage = "HTTP 403 persistido",
                    technicalDetails = "Stage0 -> StageB -> ERROR: HTTP Error 403",
                    taskId = "bt1",
                    stageOrAttempt = "Stage0(default): HTTP 403"
                ),
                DiagnosticLogEntry(
                    id = 11L,
                    timestampEpochMs = 3_000L,
                    severity = DiagnosticSeverity.ERROR,
                    category = DiagnosticCategory.SAF_STORAGE,
                    operation = "copyLocalFileToSaf",
                    summaryMessage = "Permissão SAF revogada",
                    technicalDetails = "SecurityException",
                    taskId = "bt2",
                    batchId = "batch-diag"
                )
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
            slicingDraftRepository = drafts,
            diagnosticLogRepository = diagRepo
        )
        advanceUntilIdle()

        val batch = viewModel.uiState.value.queueItems.filterIsInstance<DownloadQueueItem.BatchGroup>().single()
        assertTrue(batch.aggregatedFailureSummary.orEmpty().contains("2 faixas falharam"))

        viewModel.onViewBatchDiagnostic(batch)
        advanceUntilIdle()
        val batchDialog = viewModel.uiState.value.activeDiagnostic
        assertNotNull(batchDialog)
        assertEquals(2, batchDialog!!.relatedEntries.size)
        assertEquals(11L, batchDialog.selectedEntry.id)
        assertEquals("Faixa 2", batchDialog.selectedEntry.contextTitle)

        // Switching entry updates selectedEntry; bt1 is enriched with task title and batchId.
        val track1Log = batchDialog.relatedEntries.last()
        assertEquals("Faixa 1", track1Log.contextTitle)
        assertEquals("batch-diag", track1Log.batchId)
        viewModel.onSelectDiagnosticEntry(track1Log)
        assertEquals(10L, viewModel.uiState.value.activeDiagnostic?.selectedEntry?.id)

        // Legacy task without DB log falls back gracefully to task.errorMessage.
        viewModel.onViewTaskDiagnostic(legacyFailedTask)
        advanceUntilIdle()
        assertEquals("Erro legado de rede", viewModel.uiState.value.activeDiagnostic?.selectedEntry?.summaryMessage)

        viewModel.onDiagnosticCopied()
        assertNotNull(viewModel.uiState.value.snackbarMessage)

        viewModel.onDismissDiagnosticDialog()
        assertNull(viewModel.uiState.value.activeDiagnostic)
    }

    @Test
    fun `progressive inspection displays fast oEmbed preview first then enriches with full yt-dlp metadata`() = runTest {
        val quickDeferred = CompletableDeferred<AppResult<VideoQuickPreview, DomainError>>()
        val fullDeferred = CompletableDeferred<AppResult<VideoInfo, DomainError>>()
        val (viewModel, _, _) = createProgressiveViewModel(quickDeferred, fullDeferred)
        advanceUntilIdle()

        viewModel.onSubmitUrl("https://www.youtube.com/watch?v=abc123def45")
        runCurrent()
        assertTrue(viewModel.uiState.value.configState.isInspecting)
        assertNull(viewModel.uiState.value.configState.videoInfo)

        // Fast oEmbed arrives first (~200ms): unlocks real title, thumbnail & folder suggestion.
        quickDeferred.complete(
            AppResult.Success(
                VideoQuickPreview(
                    youtubeId = "abc123def45",
                    canonicalUrl = "https://www.youtube.com/watch?v=abc123def45",
                    title = "Open Archive - Nocturne",
                    uploader = "Open Archive",
                    thumbnailUrl = "https://i.ytimg.com/vi/abc123def45/hqdefault.jpg"
                )
            )
        )
        runCurrent()

        val partialState = viewModel.uiState.value.configState
        assertFalse(partialState.isInspecting)
        assertTrue(partialState.isRefiningMetadata)
        assertEquals("Open Archive - Nocturne", partialState.videoInfo?.title)
        assertEquals(true, partialState.videoInfo?.isPartialPreview)
        assertEquals("Open Archive/Nocturne", partialState.suggestedFolderPath)

        // Full yt-dlp completes later: enriches duration, availableHeights & chapters.
        fullDeferred.complete(
            AppResult.Success(
                VideoInfo(
                    youtubeId = "abc123def45",
                    canonicalUrl = "https://www.youtube.com/watch?v=abc123def45",
                    title = "Open Archive - Nocturne (Remastered)",
                    uploader = "Open Archive",
                    durationMs = 413_000L,
                    thumbnailUrl = "https://i.ytimg.com/vi/abc123def45/maxresdefault.jpg",
                    availableHeights = listOf(1080, 720, 480),
                    chapters = listOf(
                        VideoChapterInfo("Ambient Intro", 0L, 120_000L),
                        VideoChapterInfo("Main Verse", 120_000L, 413_000L)
                    )
                )
            )
        )
        advanceUntilIdle()

        val fullState = viewModel.uiState.value.configState
        assertFalse(fullState.isInspecting)
        assertFalse(fullState.isRefiningMetadata)
        assertEquals(false, fullState.videoInfo?.isPartialPreview)
        assertEquals(413_000L, fullState.videoInfo?.durationMs)
        assertEquals(2, fullState.videoInfo?.chapters?.size)
        assertEquals(listOf(1080, 720, 480), fullState.videoInfo?.availableHeights)
    }

    @Test
    fun `monotonic merge guard ensures late oEmbed never overwrites full VideoInfo`() = runTest {
        val quickDeferred = CompletableDeferred<AppResult<VideoQuickPreview, DomainError>>()
        val fullDeferred = CompletableDeferred<AppResult<VideoInfo, DomainError>>()
        val (viewModel, _, _) = createProgressiveViewModel(quickDeferred, fullDeferred)
        advanceUntilIdle()

        viewModel.onSubmitUrl("https://www.youtube.com/watch?v=abc123def45")
        runCurrent()

        // Full inspect completes BEFORE quickPreview (e.g. cache hit).
        fullDeferred.complete(
            AppResult.Success(
                VideoInfo(
                    youtubeId = "abc123def45",
                    canonicalUrl = "https://www.youtube.com/watch?v=abc123def45",
                    title = "Full Cached Title",
                    uploader = "Channel",
                    durationMs = 320_000L,
                    availableHeights = listOf(1080, 720),
                    chapters = listOf(VideoChapterInfo("Part 1", 0L, 320_000L))
                )
            )
        )
        runCurrent()

        // Late quickPreview finishes afterwards: must never regress chapters/duration.
        quickDeferred.complete(
            AppResult.Success(
                VideoQuickPreview(
                    youtubeId = "abc123def45",
                    canonicalUrl = "https://www.youtube.com/watch?v=abc123def45",
                    title = "Stale Partial Title",
                    uploader = "Channel"
                )
            )
        )
        advanceUntilIdle()

        val state = viewModel.uiState.value.configState
        assertEquals("Full Cached Title", state.videoInfo?.title)
        assertEquals(320_000L, state.videoInfo?.durationMs)
        assertEquals(1, state.videoInfo?.chapters?.size)
        assertEquals(false, state.videoInfo?.isPartialPreview)
        assertFalse(state.isRefiningMetadata)
    }

    @Test
    fun `confirming download after quickPreview cancels in-flight fullInspect and uses real oEmbed title`() = runTest {
        val quickDeferred = CompletableDeferred<AppResult<VideoQuickPreview, DomainError>>()
        val fullDeferred = CompletableDeferred<AppResult<VideoInfo, DomainError>>()
        var fullInspectCancelled = false
        val (viewModel, taskRepo, _) = createProgressiveViewModel(
            quickDeferred = quickDeferred,
            fullDeferred = fullDeferred,
            onFullCancelled = { fullInspectCancelled = true }
        )
        advanceUntilIdle()

        viewModel.onSubmitUrl("https://www.youtube.com/watch?v=abc123def45")
        runCurrent()

        quickDeferred.complete(
            AppResult.Success(
                VideoQuickPreview(
                    youtubeId = "abc123def45",
                    canonicalUrl = "https://www.youtube.com/watch?v=abc123def45",
                    title = "Real oEmbed Title",
                    uploader = "Artist"
                )
            )
        )
        runCurrent()
        assertTrue(viewModel.uiState.value.configState.isRefiningMetadata)

        // User confirms immediately before Python yt-dlp finishes!
        viewModel.onConfirmDownload()
        advanceUntilIdle()

        assertTrue("In-flight Python inspection must be cancelled on enqueue()", fullInspectCancelled)
        val savedTask = taskRepo.getTaskById("prog-job-1")
        assertNotNull(savedTask)
        assertEquals("Real oEmbed Title", savedTask?.title)
        assertFalse(viewModel.uiState.value.configState.isRefiningMetadata)
    }

    @Test
    fun `fullInspect failure after quickPreview preserves partial title and folder suggestion and allows enqueue`() = runTest {
        val quickDeferred = CompletableDeferred<AppResult<VideoQuickPreview, DomainError>>()
        val fullDeferred = CompletableDeferred<AppResult<VideoInfo, DomainError>>()
        val (viewModel, taskRepo, _) = createProgressiveViewModel(quickDeferred, fullDeferred)
        advanceUntilIdle()

        viewModel.onSubmitUrl("https://www.youtube.com/watch?v=abc123def45")
        runCurrent()

        quickDeferred.complete(
            AppResult.Success(
                VideoQuickPreview(
                    youtubeId = "abc123def45",
                    canonicalUrl = "https://www.youtube.com/watch?v=abc123def45",
                    title = "Open Archive - Pulse",
                    uploader = "Open Archive"
                )
            )
        )
        runCurrent()

        fullDeferred.complete(AppResult.Failure(DomainError.Extraction("yt-dlp timeout")))
        advanceUntilIdle()

        val state = viewModel.uiState.value.configState
        assertFalse(state.isInspecting)
        assertFalse(state.isRefiningMetadata)
        assertNull("Must not pollute card with fatal error when quickPreview already succeeded", state.inspectError)
        assertEquals("Open Archive - Pulse", state.videoInfo?.title)
        assertEquals("Open Archive/Pulse", state.suggestedFolderPath)
        assertTrue(state.canConfirm)

        viewModel.onConfirmDownload()
        advanceUntilIdle()
        assertEquals("Open Archive - Pulse", taskRepo.getTaskById("prog-job-1")?.title)
    }

    @Test
    fun `dismissing config sheet cancels active inspection job immediately`() = runTest {
        val quickDeferred = CompletableDeferred<AppResult<VideoQuickPreview, DomainError>>()
        val fullDeferred = CompletableDeferred<AppResult<VideoInfo, DomainError>>()
        var fullInspectCancelled = false
        val (viewModel, _, _) = createProgressiveViewModel(
            quickDeferred = quickDeferred,
            fullDeferred = fullDeferred,
            onFullCancelled = { fullInspectCancelled = true }
        )
        advanceUntilIdle()

        viewModel.onSubmitUrl("https://www.youtube.com/watch?v=abc123def45")
        runCurrent()
        assertTrue(viewModel.uiState.value.showConfigSheet)
        assertTrue(viewModel.uiState.value.configState.isInspecting)

        viewModel.onDismissConfigSheet()
        advanceUntilIdle()

        assertTrue("Dismissing config sheet must cancel orphan Python inspection", fullInspectCancelled)
        assertFalse(viewModel.uiState.value.showConfigSheet)
        assertFalse(viewModel.uiState.value.configState.isInspecting)
        assertFalse(viewModel.uiState.value.configState.isRefiningMetadata)
    }

    @Test
    fun `multi-audio inspection pre-selects original, enforces min-1 in VIDEO, collapses to 1 in audio modes and restores on reconfig`() = runTest {
        val multiAudioTracks = listOf(
            AudioTrackOption(
                selectionKey = "orig:en-US",
                languageCode = "en-US",
                displayLabel = "Inglês (EUA) • Original",
                shortChipLabel = "Inglês (Original)",
                role = AudioTrackRole.ORIGINAL,
                bestBitrateKbps = 152
            ),
            AudioTrackOption(
                selectionKey = "dub:pt-BR",
                languageCode = "pt-BR",
                displayLabel = "Português (Brasil)",
                shortChipLabel = "Português (BR)",
                role = AudioTrackRole.DUBBED,
                bestBitrateKbps = 145
            ),
            AudioTrackOption(
                selectionKey = "autodub:es",
                languageCode = "es",
                displayLabel = "Espanhol • Auto-dublado (IA)",
                shortChipLabel = "Espanhol (IA)",
                role = AudioTrackRole.AUTO_DUBBED,
                bestBitrateKbps = 128
            )
        )
        val quickDeferred = CompletableDeferred<AppResult<VideoQuickPreview, DomainError>>()
        val fullDeferred = CompletableDeferred<AppResult<VideoInfo, DomainError>>()
        val (viewModel, taskRepo, _) = createProgressiveViewModel(
            quickDeferred = quickDeferred,
            fullDeferred = fullDeferred
        )
        advanceUntilIdle()

        viewModel.onSubmitUrl("https://www.youtube.com/watch?v=abc123def45")
        runCurrent()
        assertEquals(emptyList<String>(), viewModel.uiState.value.configState.selectedAudioTrackKeys)

        fullDeferred.complete(
            AppResult.Success(
                VideoInfo(
                    youtubeId = "abc123def45",
                    canonicalUrl = "https://www.youtube.com/watch?v=abc123def45",
                    title = "Multi-Language Talk",
                    uploader = "Channel",
                    durationMs = 600_000L,
                    availableHeights = listOf(1080, 720),
                    availableAudioTracks = multiAudioTracks
                )
            )
        )
        advanceUntilIdle()

        // Stage 2 pre-selects ONLY Original (zero blind multi-download)
        assertEquals(listOf("orig:en-US"), viewModel.uiState.value.configState.selectedAudioTrackKeys)

        // Switch to VIDEO -> multi-select allowed
        viewModel.onModeSelected(DownloadMode.VIDEO)
        viewModel.onAudioTrackToggled("dub:pt-BR")
        runCurrent()
        assertEquals(listOf("orig:en-US", "dub:pt-BR"), viewModel.uiState.value.configState.selectedAudioTrackKeys)

        // Unchecking one keeps the other; unchecking the last one is forbidden (size >= 1)
        viewModel.onAudioTrackToggled("orig:en-US")
        runCurrent()
        assertEquals(listOf("dub:pt-BR"), viewModel.uiState.value.configState.selectedAudioTrackKeys)
        viewModel.onAudioTrackToggled("dub:pt-BR")
        runCurrent()
        assertEquals(listOf("dub:pt-BR"), viewModel.uiState.value.configState.selectedAudioTrackKeys)

        // Add back orig + autodub and test resetExtraAudioTracks
        viewModel.onAudioTrackToggled("orig:en-US")
        runCurrent()
        assertEquals(listOf("dub:pt-BR", "orig:en-US"), viewModel.uiState.value.configState.selectedAudioTrackKeys)
        viewModel.onResetExtraAudioTracks()
        runCurrent()
        assertEquals(listOf("dub:pt-BR"), viewModel.uiState.value.configState.selectedAudioTrackKeys)

        // Add back orig and switch VIDEO -> SINGLE_AUDIO -> collapses to .take(1)
        viewModel.onAudioTrackToggled("orig:en-US")
        runCurrent()
        assertEquals(2, viewModel.uiState.value.configState.selectedAudioTrackKeys.size)
        viewModel.onModeSelected(DownloadMode.SINGLE_AUDIO)
        runCurrent()
        assertEquals(listOf("dub:pt-BR"), viewModel.uiState.value.configState.selectedAudioTrackKeys)

        // Single-select replacement in SINGLE_AUDIO
        viewModel.onAudioTrackToggled("autodub:es")
        runCurrent()
        assertEquals(listOf("autodub:es"), viewModel.uiState.value.configState.selectedAudioTrackKeys)

        // Switch back to VIDEO, select 2 tracks, and enqueue
        viewModel.onModeSelected(DownloadMode.VIDEO)
        viewModel.onAudioTrackToggled("dub:pt-BR")
        runCurrent()
        assertEquals(listOf("autodub:es", "dub:pt-BR"), viewModel.uiState.value.configState.selectedAudioTrackKeys)

        viewModel.onConfirmDownload()
        advanceUntilIdle()
        val saved = taskRepo.getTaskById("prog-job-1")
        assertNotNull(saved)
        assertEquals(listOf("autodub:es", "dub:pt-BR"), saved?.requestedAudioTracks)

        // Reconfigure cancelled task -> restores requestedAudioTracks including base-language reconciliation
        val cancelledTask = DownloadTask(
            id = "cancelled-audio-1",
            youtubeUrl = "https://www.youtube.com/watch?v=abc123def45",
            title = "Multi-Language Talk",
            mode = DownloadMode.VIDEO,
            targetRelativePath = "Talks",
            status = DownloadStatus.CANCELLED,
            requestedQuality = "P1080",
            requestedAudioTracks = listOf("orig:en-US", "dub:pt")
        )
        taskRepo.upsertTask(cancelledTask)
        viewModel.onEditCancelledTask(cancelledTask)
        advanceUntilIdle()

        assertEquals(
            listOf("orig:en-US", "dub:pt-BR"),
            viewModel.uiState.value.configState.selectedAudioTrackKeys
        )
    }

    private fun createProgressiveViewModel(
        quickDeferred: CompletableDeferred<AppResult<VideoQuickPreview, DomainError>>,
        fullDeferred: CompletableDeferred<AppResult<VideoInfo, DomainError>>,
        onFullCancelled: () -> Unit = {}
    ): Triple<DownloadViewModel, InMemoryDownloadTaskRepository, RecordingDownloadScheduler> {
        val prefsRepo = InMemoryPreferencesRepository(
            UserPreferences(
                defaultVideoQuality = VideoQuality.P720,
                onboardingCompleted = true,
                primaryRootUri = "content://tree/TuneVault"
            )
        )
        val taskRepo = InMemoryDownloadTaskRepository()
        val scheduler = RecordingDownloadScheduler()
        val storage = FakeDownloadStorageGateway()
        val mediaRepo = FakeDownloadMediaRepository()
        val playlists = FakePlaylistRepository()
        val drafts = FakeSlicingDraftRepository()
        val idleSliceScheduler = object : AlbumSliceScheduler {
            override fun enqueue(params: EnqueueAlbumSliceParams, replaceExisting: Boolean) = Unit
            override fun cancel(draftId: Long) = Unit
            override fun observeWorkState(draftId: Long): Flow<AlbumSliceWorkState> = flowOf(AlbumSliceWorkState.Idle)
        }
        val reconcile = ReconcileLibraryUseCase(object : LibraryScannerGateway {
            override suspend fun scanAndReconcile() = AppResult.Success(ReconciliationReport(0, 0, 0, 0, 0))
        })

        val suspendedExtractor = object : VideoExtractorGateway {
            override suspend fun ensureInitialized() = AppResult.Success(Unit)
            override suspend fun fetchVideoInfo(url: String): AppResult<VideoInfo, DomainError> = try {
                fullDeferred.await()
            } catch (e: CancellationException) {
                onFullCancelled()
                throw e
            }
            override suspend fun fetchTopComments(url: String, maxComments: Int) = AppResult.Success(emptyList<VideoComment>())
            override fun download(request: DownloadRequest): Flow<DownloadProgress> = emptyFlow()
            override suspend fun cancelProcess(processId: String) = Unit
            override suspend fun updateExtractor() = AppResult.Success(ExtractorUpdateStatus(false, message = "ok"))
            override suspend fun getExtractorVersion(): String? = null
        }

        val quickGateway = object : YoutubeQuickPreviewGateway {
            override suspend fun fetchQuickPreview(canonicalVideoUrl: String): AppResult<VideoQuickPreview, DomainError> =
                quickDeferred.await()
        }

        val vm = DownloadViewModel(
            inspectYoutubeUrlUseCase = InspectYoutubeUrlUseCase(suspendedExtractor),
            inspectYoutubePlaylistUseCase = InspectYoutubePlaylistUseCase(suspendedExtractor, mediaRepo),
            enqueueDownloadUseCase = EnqueueDownloadUseCase(taskRepo, scheduler, idGenerator = { "prog-job-1" }),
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
            slicingDraftRepository = drafts,
            diagnosticLogRepository = FakeDiagnosticLogRepository(),
            youtubeQuickPreviewGateway = quickGateway
        )
        return Triple(vm, taskRepo, scheduler)
    }
}

internal class FakeDiagnosticLogRepository(
    initial: List<DiagnosticLogEntry> = emptyList()
) : DiagnosticLogRepository {
    private val logs = MutableStateFlow(initial)

    override fun observeLogs(category: DiagnosticCategory?): Flow<List<DiagnosticLogEntry>> = logs

    override suspend fun getLatestForTask(taskId: String): DiagnosticLogEntry? =
        logs.value.filter { it.taskId == taskId }.maxByOrNull { it.timestampEpochMs }

    override suspend fun getLogsForBatch(batchId: String): List<DiagnosticLogEntry> =
        logs.value.filter { it.batchId == batchId }.sortedByDescending { it.timestampEpochMs }

    override suspend fun getAllSnapshot(): List<DiagnosticLogEntry> = logs.value

    override suspend fun clearAll() {
        logs.value = emptyList()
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
    var videoInfoCalls = 0
    var playlistInfoCalls = 0

    override suspend fun ensureInitialized(): AppResult<Unit, DomainError> = AppResult.Success(Unit)

    override suspend fun fetchVideoInfo(url: String): AppResult<VideoInfo, DomainError> {
        videoInfoCalls += 1
        return if (failInspect) {
            AppResult.Failure(DomainError.Extraction("Sem conexão"))
        } else {
            AppResult.Success(videoInfo.copy(canonicalUrl = url))
        }
    }

    override suspend fun fetchPlaylistInfo(
        url: String,
        maxEntries: Int
    ): AppResult<PlaylistInfo, DomainError> {
        playlistInfoCalls += 1
        return if (failInspect || playlistInfo == null) {
            AppResult.Failure(DomainError.Extraction("Playlist indisponível"))
        } else {
            AppResult.Success(playlistInfo.copy(canonicalUrl = url))
        }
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
    val createSubfolderCalls = mutableListOf<String>()
    val inspectSubfolderCalls = mutableListOf<String>()
    val renameSubfolderCalls = mutableListOf<Pair<String, String>>()
    val deleteSubfolderCalls = mutableListOf<Pair<String, Boolean>>()

    override suspend fun persistTreePermission(treeUri: String): AppResult<MonitoredRoot, DomainError> =
        AppResult.Success(MonitoredRoot(treeUri = treeUri, displayName = "TuneVault", isPrimaryRoot = true))

    override suspend fun listSubfolders(treeUri: String): AppResult<List<String>, DomainError> =
        AppResult.Success(folders.toList())

    override suspend fun createSubfolder(treeUri: String, relativePath: String): AppResult<String, DomainError> {
        createSubfolderCalls += relativePath
        if (relativePath !in folders) folders += relativePath
        return AppResult.Success(relativePath)
    }

    override suspend fun inspectSubfolder(treeUri: String, relativePath: String): AppResult<SubfolderInspection, DomainError> {
        inspectSubfolderCalls += relativePath
        return AppResult.Success(SubfolderInspection(relativePath, 0, 0, 0, 0))
    }

    override suspend fun renameSubfolder(treeUri: String, oldRelativePath: String, newFolderName: String): AppResult<String, DomainError> {
        renameSubfolderCalls += oldRelativePath to newFolderName
        val parent = FolderPathUtils.parentPathOf(oldRelativePath)
        val newPath = FolderPathUtils.joinPath(parent, newFolderName)
        val updated = folders.map { FolderPathUtils.rewritePathPrefix(it, oldRelativePath, newPath) ?: it }
        folders.clear()
        folders.addAll(updated)
        return AppResult.Success(newPath)
    }

    override suspend fun deleteSubfolder(treeUri: String, relativePath: String, moveContentsToParent: Boolean): AppResult<Unit, DomainError> {
        deleteSubfolderCalls += relativePath to moveContentsToParent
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
