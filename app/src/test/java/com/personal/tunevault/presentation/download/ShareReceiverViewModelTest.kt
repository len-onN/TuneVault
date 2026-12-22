package com.personal.tunevault.presentation.download

import app.cash.turbine.test
import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.DownloadMode
import com.personal.tunevault.domain.model.ReconciliationReport
import com.personal.tunevault.domain.model.UserPreferences
import com.personal.tunevault.domain.model.VideoQuality
import com.personal.tunevault.domain.service.AlbumSliceScheduler
import com.personal.tunevault.domain.service.AlbumSliceWorkState
import com.personal.tunevault.domain.service.EnqueueAlbumSliceParams
import com.personal.tunevault.domain.service.LibraryScannerGateway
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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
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
