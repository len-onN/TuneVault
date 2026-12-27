package com.personal.tunevault.presentation.download

import app.cash.turbine.test
import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.AudioTrackOption
import com.personal.tunevault.domain.model.AudioTrackRole
import com.personal.tunevault.domain.model.DownloadMode
import com.personal.tunevault.domain.model.DownloadProgress
import com.personal.tunevault.domain.model.DownloadRequest
import com.personal.tunevault.domain.model.ExtractorUpdateStatus
import com.personal.tunevault.domain.model.ReconciliationReport
import com.personal.tunevault.domain.model.UserPreferences
import com.personal.tunevault.domain.model.VideoComment
import com.personal.tunevault.domain.model.VideoInfo
import com.personal.tunevault.domain.model.VideoQuality
import com.personal.tunevault.domain.model.VideoQuickPreview
import com.personal.tunevault.domain.service.AlbumSliceScheduler
import com.personal.tunevault.domain.service.AlbumSliceWorkState
import com.personal.tunevault.domain.service.EnqueueAlbumSliceParams
import com.personal.tunevault.domain.service.LibraryScannerGateway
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
import com.personal.tunevault.testing.MainDispatcherRule
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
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
class ShareReceiverViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun `sanitizes firefox share text and emits close event on enqueue`() = runTest {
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
        val drafts = FakeSlicingDraftRepository()
        val idleSliceScheduler = IdleAlbumSliceScheduler
        val reconcile = ReconcileLibraryUseCase(NoOpScanner)

        val playlists = FakePlaylistRepository()
        val extractor = FakeDownloadExtractorGateway()
        val viewModel = ShareReceiverViewModel(
            inspectYoutubeUrlUseCase = InspectYoutubeUrlUseCase(extractor),
            inspectYoutubePlaylistUseCase = InspectYoutubePlaylistUseCase(extractor, mediaRepo),
            enqueueDownloadUseCase = EnqueueDownloadUseCase(taskRepo, scheduler, idGenerator = { "ff-1" }),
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
            )
        )
        advanceUntilIdle()

        viewModel.handleSharedText(
            "Meu Vídeo no Firefox\nhttps://m.youtube.com/watch?v=dQw4w9WgXcQ&list=RDdQw4w9WgXcQ&pp=ygU"
        )
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.invalidUrlMessage)
        assertEquals(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            viewModel.uiState.value.configState.canonicalUrl
        )
        assertEquals("dQw4w9WgXcQ", viewModel.uiState.value.configState.youtubeId)

        viewModel.onModeSelected(DownloadMode.VIDEO)
        viewModel.events.test {
            viewModel.onConfirmDownload()
            val event = awaitItem()
            assertTrue(event is ShareReceiverEvent.QueuedAndClose)
            cancelAndIgnoreRemainingEvents()
        }

        val task = taskRepo.getTaskById("ff-1")
        assertNotNull(task)
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", task?.youtubeUrl)
        assertEquals(DownloadMode.VIDEO, task?.mode)
        assertEquals(listOf("ff-1" to false), scheduler.enqueued)
    }

    @Test
    fun `rejects non-youtube shared payload gracefully`() = runTest {
        val taskRepo = InMemoryDownloadTaskRepository()
        val storage = FakeDownloadStorageGateway()
        val mediaRepo = FakeDownloadMediaRepository()
        val prefsRepo = InMemoryPreferencesRepository()
        val drafts = FakeSlicingDraftRepository()
        val idleSliceScheduler = IdleAlbumSliceScheduler
        val reconcile = ReconcileLibraryUseCase(NoOpScanner)

        val playlists = FakePlaylistRepository()
        val scheduler = RecordingDownloadScheduler()
        val extractor = FakeDownloadExtractorGateway()
        val viewModel = ShareReceiverViewModel(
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
            )
        )
        advanceUntilIdle()

        viewModel.handleSharedText("Artigo interessante https://example.com/news")
        advanceUntilIdle()

        assertNotNull(viewModel.uiState.value.invalidUrlMessage)
        assertEquals("", viewModel.uiState.value.configState.canonicalUrl)
    }

    @Test
    fun `dismissing ShareReceiver overlay cancels in-flight full inspection immediately`() = runTest {
        val prefsRepo = InMemoryPreferencesRepository(
            UserPreferences(onboardingCompleted = true, primaryRootUri = "content://tree/TuneVault")
        )
        val taskRepo = InMemoryDownloadTaskRepository()
        val scheduler = RecordingDownloadScheduler()
        val storage = FakeDownloadStorageGateway()
        val mediaRepo = FakeDownloadMediaRepository()
        val playlists = FakePlaylistRepository()
        val drafts = FakeSlicingDraftRepository()
        val reconcile = ReconcileLibraryUseCase(NoOpScanner)

        val quickDeferred = CompletableDeferred<AppResult<VideoQuickPreview, DomainError>>()
        val fullDeferred = CompletableDeferred<AppResult<VideoInfo, DomainError>>()
        var fullCancelled = false

        val extractor = object : VideoExtractorGateway {
            override suspend fun ensureInitialized() = AppResult.Success(Unit)
            override suspend fun fetchVideoInfo(url: String): AppResult<VideoInfo, DomainError> = try {
                fullDeferred.await()
            } catch (e: CancellationException) {
                fullCancelled = true
                throw e
            }
            override suspend fun fetchTopComments(url: String, maxComments: Int) = AppResult.Success(emptyList<VideoComment>())
            override fun download(request: DownloadRequest): Flow<DownloadProgress> = emptyFlow()
            override suspend fun cancelProcess(processId: String) = Unit
            override suspend fun updateExtractor() = AppResult.Success(ExtractorUpdateStatus(false, message = "ok"))
            override suspend fun getExtractorVersion(): String? = null
        }
        val quickGateway = object : YoutubeQuickPreviewGateway {
            override suspend fun fetchQuickPreview(canonicalVideoUrl: String) = quickDeferred.await()
        }

        val viewModel = ShareReceiverViewModel(
            inspectYoutubeUrlUseCase = InspectYoutubeUrlUseCase(extractor),
            inspectYoutubePlaylistUseCase = InspectYoutubePlaylistUseCase(extractor, mediaRepo),
            enqueueDownloadUseCase = EnqueueDownloadUseCase(taskRepo, scheduler),
            enqueuePlaylistBatchUseCase = EnqueuePlaylistBatchUseCase(taskRepo, playlists, scheduler),
            storageGateway = storage,
            mediaRepository = mediaRepo,
            playlistRepository = playlists,
            preferencesRepository = prefsRepo,
            renameFolderUseCase = RenameFolderUseCase(
                prefsRepo, storage, mediaRepo, drafts, taskRepo, IdleAlbumSliceScheduler, reconcile
            ),
            deleteFolderUseCase = DeleteFolderUseCase(
                prefsRepo, storage, mediaRepo, drafts, taskRepo, IdleAlbumSliceScheduler, reconcile
            ),
            youtubeQuickPreviewGateway = quickGateway
        )
        advanceUntilIdle()

        viewModel.handleSharedText("https://m.youtube.com/watch?v=dQw4w9WgXcQ")
        runCurrent()
        quickDeferred.complete(
            AppResult.Success(
                VideoQuickPreview(
                    youtubeId = "dQw4w9WgXcQ",
                    canonicalUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
                    title = "Fast Overlay Title",
                    uploader = "Firefox Channel"
                )
            )
        )
        runCurrent()
        assertEquals("Fast Overlay Title", viewModel.uiState.value.configState.videoInfo?.title)
        assertTrue(viewModel.uiState.value.configState.isRefiningMetadata)

        viewModel.onDismiss()
        advanceUntilIdle()

        assertTrue(fullCancelled)
        assertFalse(viewModel.uiState.value.configState.isRefiningMetadata)
    }

    @Test
    fun `firefox share overlay curates multi-audio selection and persists requestedAudioTracks`() = runTest {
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
        val reconcile = ReconcileLibraryUseCase(NoOpScanner)

        val extractor = FakeDownloadExtractorGateway(
            videoInfo = VideoInfo(
                youtubeId = "dQw4w9WgXcQ",
                canonicalUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
                title = "Dubbed Firefox Video",
                uploader = "Global Creator",
                durationMs = 420_000L,
                availableHeights = listOf(1080, 720),
                availableAudioTracks = listOf(
                    AudioTrackOption(
                        selectionKey = "orig:en-US",
                        languageCode = "en-US",
                        displayLabel = "Inglês (EUA) • Original",
                        shortChipLabel = "Inglês (Original)",
                        role = AudioTrackRole.ORIGINAL
                    ),
                    AudioTrackOption(
                        selectionKey = "dub:pt-BR",
                        languageCode = "pt-BR",
                        displayLabel = "Português (Brasil)",
                        shortChipLabel = "Português (BR)",
                        role = AudioTrackRole.DUBBED
                    )
                )
            )
        )

        val viewModel = ShareReceiverViewModel(
            inspectYoutubeUrlUseCase = InspectYoutubeUrlUseCase(extractor),
            inspectYoutubePlaylistUseCase = InspectYoutubePlaylistUseCase(extractor, mediaRepo),
            enqueueDownloadUseCase = EnqueueDownloadUseCase(taskRepo, scheduler, idGenerator = { "ff-multi-1" }),
            enqueuePlaylistBatchUseCase = EnqueuePlaylistBatchUseCase(taskRepo, playlists, scheduler),
            storageGateway = storage,
            mediaRepository = mediaRepo,
            playlistRepository = playlists,
            preferencesRepository = prefsRepo,
            renameFolderUseCase = RenameFolderUseCase(
                prefsRepo, storage, mediaRepo, drafts, taskRepo, IdleAlbumSliceScheduler, reconcile
            ),
            deleteFolderUseCase = DeleteFolderUseCase(
                prefsRepo, storage, mediaRepo, drafts, taskRepo, IdleAlbumSliceScheduler, reconcile
            )
        )
        advanceUntilIdle()

        viewModel.handleSharedText("https://m.youtube.com/watch?v=dQw4w9WgXcQ")
        advanceUntilIdle()

        assertEquals(listOf("orig:en-US"), viewModel.uiState.value.configState.selectedAudioTrackKeys)
        viewModel.onModeSelected(DownloadMode.VIDEO)
        viewModel.onAudioTrackToggled("dub:pt-BR")
        runCurrent()
        assertEquals(
            listOf("orig:en-US", "dub:pt-BR"),
            viewModel.uiState.value.configState.selectedAudioTrackKeys
        )

        viewModel.events.test {
            viewModel.onConfirmDownload()
            val event = awaitItem()
            assertTrue(event is ShareReceiverEvent.QueuedAndClose)
            cancelAndIgnoreRemainingEvents()
        }

        val task = taskRepo.getTaskById("ff-multi-1")
        assertNotNull(task)
        assertEquals(listOf("orig:en-US", "dub:pt-BR"), task?.requestedAudioTracks)
    }
}

private object IdleAlbumSliceScheduler : AlbumSliceScheduler {
    override fun enqueue(params: EnqueueAlbumSliceParams, replaceExisting: Boolean) = Unit
    override fun cancel(draftId: Long) = Unit
    override fun observeWorkState(draftId: Long): Flow<AlbumSliceWorkState> = flowOf(AlbumSliceWorkState.Idle)
}

private object NoOpScanner : LibraryScannerGateway {
    override suspend fun scanAndReconcile(): AppResult<ReconciliationReport, DomainError> =
        AppResult.Success(ReconciliationReport(0, 0, 0, 0, 0))
}
