package com.personal.tunevault.presentation.studio

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DispatcherProvider
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.AlbumReleaseSummary
import com.personal.tunevault.domain.model.DownloadStatus
import com.personal.tunevault.domain.model.DownloadTask
import com.personal.tunevault.domain.model.LocalMediaMetadata
import com.personal.tunevault.domain.model.MediaChapter
import com.personal.tunevault.domain.model.MediaItem
import com.personal.tunevault.domain.model.MediaType
import com.personal.tunevault.domain.model.MonitoredRoot
import com.personal.tunevault.domain.model.PlayScope
import com.personal.tunevault.domain.model.PlaybackState
import com.personal.tunevault.domain.model.Playlist
import com.personal.tunevault.domain.model.PlaylistWithItems
import com.personal.tunevault.domain.model.ReconciliationReport
import com.personal.tunevault.domain.model.ReleaseTracklistInspection
import com.personal.tunevault.domain.model.RepeatMode
import com.personal.tunevault.domain.model.SafFileEntry
import com.personal.tunevault.domain.model.SegmentSource
import com.personal.tunevault.domain.model.SleepTimerOption
import com.personal.tunevault.domain.model.SliceProgress
import com.personal.tunevault.domain.model.SliceRequest
import com.personal.tunevault.domain.model.SliceSegment
import com.personal.tunevault.domain.model.SlicingDraft
import com.personal.tunevault.domain.model.SubfolderInspection
import com.personal.tunevault.domain.model.TimeSegment
import com.personal.tunevault.domain.model.TracklistCandidate
import com.personal.tunevault.domain.model.TracklistQuery
import com.personal.tunevault.domain.model.UserPreferences
import com.personal.tunevault.domain.repository.ChapterRepository
import com.personal.tunevault.domain.repository.DownloadTaskRepository
import com.personal.tunevault.domain.repository.MediaRepository
import com.personal.tunevault.domain.repository.PlaylistRepository
import com.personal.tunevault.domain.repository.SlicingDraftRepository
import com.personal.tunevault.domain.service.AlbumSliceScheduler
import com.personal.tunevault.domain.service.AlbumSliceWorkState
import com.personal.tunevault.domain.service.AudioSlicerGateway
import com.personal.tunevault.domain.service.EnqueueAlbumSliceParams
import com.personal.tunevault.domain.service.LibraryScannerGateway
import com.personal.tunevault.domain.service.PlaybackController
import com.personal.tunevault.domain.service.ReleaseCatalogGateway
import com.personal.tunevault.domain.service.StorageGateway
import com.personal.tunevault.domain.service.TracklistProvider
import com.personal.tunevault.domain.usecase.ReconcileLibraryUseCase
import com.personal.tunevault.domain.usecase.slice.DetectAudioSilencesUseCase
import com.personal.tunevault.domain.usecase.slice.SaveTimelineAsChaptersUseCase
import com.personal.tunevault.domain.usecase.storage.DeleteFolderUseCase
import com.personal.tunevault.domain.usecase.storage.InMemoryPreferencesRepository
import com.personal.tunevault.domain.usecase.storage.RenameFolderUseCase
import com.personal.tunevault.domain.usecase.tracklist.DiscoverTracklistsUseCase
import com.personal.tunevault.domain.util.FolderPathUtils
import com.personal.tunevault.playback.controller.LocalPreviewPlayer
import com.personal.tunevault.playback.controller.PreviewMode
import com.personal.tunevault.playback.controller.PreviewTransitionController
import com.personal.tunevault.testing.MainDispatcherRule
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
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
class SlicingStudioViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun `imports 4 sources, edits with cascade, aligns silences, undoes, auto-saves, previews transition and finishes`() = runTest {
        val draft = SlicingDraft(
            id = 1L,
            sourceFilePath = "/tmp/album.m4a",
            sourceYoutubeUrl = "https://www.youtube.com/watch?v=cc0TestVid1",
            albumTitle = "Open Archive - Open Session (Full Album)",
            artistName = null,
            targetRelativePath = "Rock",
            segments = listOf(
                SliceSegment("s1", 1, "Track 1", 0L, 60_000L),
                SliceSegment("s2", 2, "Track 2", 60_000L, 120_000L)
            )
        )
        val draftRepo = FakeStudioDraftRepo(listOf(draft))
        val mediaRepo = FakeStudioMediaRepo(
            listOf(
                MediaItem(
                    id = 10L,
                    documentUri = "content://doc/podcast",
                    relativePath = "Podcasts",
                    fileName = "pod.m4a",
                    title = "Podcast #1",
                    mediaType = MediaType.AUDIO,
                    durationMs = 300_000L,
                    fileSizeBytes = 1000L,
                    partialHashHex = "h10",
                    rawDescription = "00:00 Intro\n01:30 Tema Principal"
                )
            )
        )
        val chapterRepo = FakeStudioChapterRepo()
        val playlistRepo = FakeStudioPlaylistRepo()
        val prefsRepo = InMemoryPreferencesRepository(
            UserPreferences(onboardingCompleted = true, primaryRootUri = "content://tree/TuneVault")
        )
        val storage = FakeStudioStorageGateway(durationMs = 300_000L)
        val slicerGateway = FakeStudioAudioSlicerGateway(silences = listOf(61_800L..62_500L))
        val sliceScheduler = FakeAlbumSliceScheduler()
        val fakePreviewPlayer = FakeLocalPreviewPlayer(durationMs = 300_000L)
        val previewDispatcher = StandardTestDispatcher(testScheduler)
        val previewController = PreviewTransitionController(
            playerFactory = { fakePreviewPlayer },
            dispatcherProvider = object : DispatcherProvider {
                override val main: CoroutineDispatcher = previewDispatcher
                override val io: CoroutineDispatcher = previewDispatcher
                override val default: CoroutineDispatcher = previewDispatcher
                override val unconfined: CoroutineDispatcher = previewDispatcher
            }
        )
        val mainPlayback = FakeStudioPlaybackController()

        val providers = setOf(
            fakeProvider(
                SegmentSource.YOUTUBE_NATIVE,
                TracklistCandidate(
                    providerLabel = "Descrição YT",
                    segments = listOf(
                        TimeSegment("Opening", 0L, 60_000L, SegmentSource.YOUTUBE_DESCRIPTION),
                        TimeSegment("Horizon", 60_000L, 180_000L, SegmentSource.YOUTUBE_DESCRIPTION)
                    ),
                    source = SegmentSource.YOUTUBE_DESCRIPTION
                )
            ),
            fakeProvider(
                SegmentSource.YOUTUBE_COMMENT,
                TracklistCandidate(
                    providerLabel = "Comentário fixado",
                    segments = listOf(
                        TimeSegment("Abertura", 0L, 50_000L, SegmentSource.YOUTUBE_COMMENT),
                        TimeSegment("Meio", 50_000L, 150_000L, SegmentSource.YOUTUBE_COMMENT)
                    ),
                    source = SegmentSource.YOUTUBE_COMMENT
                )
            ),
            fakeProvider(
                SegmentSource.MUSICBRAINZ,
                TracklistCandidate(
                    providerLabel = "MusicBrainz: US 1973 CD (2 faixas)",
                    coverArtUrl = "https://coverartarchive.org/release/mbid-1/front-500",
                    segments = listOf(
                        TimeSegment("Opening Theme", 0L, 62_000L, SegmentSource.MUSICBRAINZ),
                        TimeSegment("Horizon", 62_000L, 190_000L, SegmentSource.MUSICBRAINZ)
                    ),
                    source = SegmentSource.MUSICBRAINZ,
                    releaseId = "mbid-1"
                )
            ),
            fakeProvider(
                SegmentSource.USER_MANUAL,
                TracklistCandidate(
                    providerLabel = "Texto colado",
                    segments = listOf(
                        TimeSegment("Manual 1", 0L, 40_000L, SegmentSource.USER_MANUAL),
                        TimeSegment("Manual 2", 40_000L, 100_000L, SegmentSource.USER_MANUAL)
                    ),
                    source = SegmentSource.USER_MANUAL
                )
            )
        )

        val releaseCatalog = FakeReleaseCatalogGateway(
            releases = listOf(
                AlbumReleaseSummary(
                    releaseId = "mbid-1",
                    title = "Open Session",
                    artistName = "Open Archive",
                    releaseYear = "1973",
                    country = "US",
                    mediaFormat = "CD",
                    trackCount = 2,
                    coverArtUrl = "https://coverartarchive.org/release/mbid-1/front-500"
                )
            ),
            tracklistsById = mapOf(
                "mbid-1" to AppResult.Success(
                    TracklistCandidate(
                        providerLabel = "MusicBrainz: US 1973 CD (2 faixas)",
                        coverArtUrl = "https://coverartarchive.org/release/mbid-1/front-500",
                        segments = listOf(
                            TimeSegment("Opening Theme", 0L, 62_000L, SegmentSource.MUSICBRAINZ),
                            TimeSegment("Horizon", 62_000L, 190_000L, SegmentSource.MUSICBRAINZ)
                        ),
                        source = SegmentSource.MUSICBRAINZ,
                        releaseId = "mbid-1"
                    )
                )
            )
        )

        val studioTaskRepo = NoOpStudioTaskRepo()
        val studioReconcile = ReconcileLibraryUseCase(NoOpStudioScanner)
        val viewModel = SlicingStudioViewModel(
            slicingDraftRepository = draftRepo,
            mediaRepository = mediaRepo,
            chapterRepository = chapterRepo,
            playlistRepository = playlistRepo,
            preferencesRepository = prefsRepo,
            storageGateway = storage,
            discoverTracklistsUseCase = DiscoverTracklistsUseCase(providers),
            releaseCatalogGateway = releaseCatalog,
            detectAudioSilencesUseCase = DetectAudioSilencesUseCase(slicerGateway),
            saveTimelineAsChaptersUseCase = SaveTimelineAsChaptersUseCase(
                mediaRepo, chapterRepo, draftRepo, prefsRepo, storage
            ),
            albumSliceScheduler = sliceScheduler,
            previewController = previewController,
            playbackController = mainPlayback,
            renameFolderUseCase = RenameFolderUseCase(
                prefsRepo, storage, mediaRepo, draftRepo, studioTaskRepo, sliceScheduler, studioReconcile
            ),
            deleteFolderUseCase = DeleteFolderUseCase(
                prefsRepo, storage, mediaRepo, draftRepo, studioTaskRepo, sliceScheduler, studioReconcile
            )
        )
        advanceUntilIdle()

        // 1. Open existing draft
        viewModel.openDraft(1L)
        advanceUntilIdle()
        assertEquals(StudioViewMode.EDITOR, viewModel.uiState.value.viewMode)
        assertEquals(2, viewModel.uiState.value.timeline.segments.size)
        // Reset cascade for manual check later
        viewModel.onToggleCascade(false)

        // 2. Import from YouTube Description
        viewModel.onImportYoutubeDescription()
        advanceUntilIdle()
        assertEquals(listOf("Opening", "Horizon"), viewModel.uiState.value.timeline.segments.map { it.title })

        // 3. Import from Comments
        viewModel.onOpenCommentsDialog()
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.commentsDialog.candidates.size)
        viewModel.onSelectCommentCandidate(viewModel.uiState.value.commentsDialog.candidates.first())
        advanceUntilIdle()
        assertEquals(listOf("Abertura", "Meio"), viewModel.uiState.value.timeline.segments.map { it.title })

        // 4. Import from MusicBrainz in 2 on-demand steps (search summaries -> fetch selected detail)
        viewModel.onOpenMusicBrainzDialog()
        assertEquals("Open Archive", viewModel.uiState.value.musicBrainzDialog.artistQuery)
        assertEquals("Open Session", viewModel.uiState.value.musicBrainzDialog.albumQuery)
        viewModel.onSearchMusicBrainz()
        advanceUntilIdle()
        assertEquals(1, releaseCatalog.searchCalls)
        assertEquals(0, releaseCatalog.detailCalls.size)
        assertEquals(1, viewModel.uiState.value.musicBrainzDialog.releases.size)
        viewModel.onSelectMusicBrainzRelease(viewModel.uiState.value.musicBrainzDialog.releases.first())
        advanceUntilIdle()
        assertEquals(listOf("mbid-1"), releaseCatalog.detailCalls)
        // MusicBrainz import automatically enables cascade mode (RN-C04).
        assertTrue(viewModel.uiState.value.cascadeEnabled)
        assertEquals(
            "https://coverartarchive.org/release/mbid-1/front-500",
            viewModel.uiState.value.activeDraft?.coverArtPath
        )
        assertEquals("Open Archive", viewModel.uiState.value.activeDraft?.artistName)
        assertEquals("Open Session", viewModel.uiState.value.activeDraft?.albumTitle)

        // 5. Cascade nudge +1s on Track 1 start shifts both tracks
        viewModel.onAdjustSegmentStart(0, 1_000L)
        assertEquals(1_000L, viewModel.uiState.value.timeline.segments[0].startMs)
        assertEquals(63_000L, viewModel.uiState.value.timeline.segments[1].startMs)

        // 6. Undo restores previous timeline
        assertTrue(viewModel.uiState.value.canUndo)
        viewModel.onUndo()
        assertEquals(0L, viewModel.uiState.value.timeline.segments[0].startMs)
        assertEquals(62_000L, viewModel.uiState.value.timeline.segments[1].startMs)

        // 7. Auto-align to silences snaps 62_000ms boundary inside 61_800..62_500 -> decay 61_950 / attack 62_400
        viewModel.onAlignToSilences()
        advanceUntilIdle()
        assertEquals(61_950L, viewModel.uiState.value.timeline.segments[0].endMs)
        assertEquals(62_400L, viewModel.uiState.value.timeline.segments[1].startMs)

        // 8. Auto-save persists edited segments
        advanceTimeBy(400L)
        advanceUntilIdle()
        assertEquals(61_950L, draftRepo.getDraftById(1L)?.segments?.get(0)?.endMs)

        // 9. Transition preview starts at E - 3s (58_950ms) and pauses main playback
        viewModel.onPreviewTransition(0)
        assertTrue(mainPlayback.pauseCount > 0)
        assertEquals(58_950L, fakePreviewPlayer.currentPositionMs)
        assertTrue(previewController.state.value.activeMode is PreviewMode.Transition)
        previewController.pause()

        // 10. Import via pasted text
        viewModel.onOpenPasteDialog()
        viewModel.onPasteTextChanged("00:00 Manual 1\n00:40 Manual 2")
        viewModel.onConfirmPasteTracklist()
        advanceUntilIdle()
        assertEquals(listOf("Manual 1", "Manual 2"), viewModel.uiState.value.timeline.segments.map { it.title })

        // 11. Enqueue slice job
        viewModel.onOpenExportDialog()
        viewModel.onConfirmSliceAlbum()
        advanceUntilIdle()
        assertEquals(1L, sliceScheduler.lastParams?.draftId)

        // Simulate worker completion -> returns to HUB
        sliceScheduler.emitState(AlbumSliceWorkState.Running(1, 2, "Manual 1"))
        advanceUntilIdle()
        sliceScheduler.emitState(AlbumSliceWorkState.Succeeded(createdCount = 2, playlistId = 5L))
        advanceUntilIdle()
        assertEquals(StudioViewMode.HUB, viewModel.uiState.value.viewMode)

        // 12. Open Library Media in Studio and save as clickable chapters
        viewModel.openLibraryMediaInStudio(10L)
        advanceUntilIdle()
        assertEquals(StudioViewMode.EDITOR, viewModel.uiState.value.viewMode)
        assertEquals(listOf("Intro", "Tema Principal"), viewModel.uiState.value.timeline.segments.map { it.title })

        viewModel.onSaveAsClickableChapters()
        advanceUntilIdle()
        assertEquals(StudioViewMode.HUB, viewModel.uiState.value.viewMode)
        assertEquals(2, chapterRepo.getChapters(10L).size)
        assertNull(viewModel.uiState.value.activeDraft)

        previewController.release()
    }

    @Test
    fun `MusicBrainz two-step flow shows loading per release, preserves list on incomplete error, and ignores duplicate taps`() = runTest {
        val draft = SlicingDraft(
            id = 1L,
            sourceFilePath = "/tmp/album.m4a",
            albumTitle = "Winter Acoustic Set",
            artistName = "Open Archive",
            targetRelativePath = "Rock",
            segments = listOf(SliceSegment("s1", 1, "Existing", 0L, 60_000L))
        )
        val draftRepo = FakeStudioDraftRepo(listOf(draft))
        val mediaRepo = FakeStudioMediaRepo(emptyList())
        val chapterRepo = FakeStudioChapterRepo()
        val playlistRepo = FakeStudioPlaylistRepo()
        val prefsRepo = InMemoryPreferencesRepository(
            UserPreferences(onboardingCompleted = true, primaryRootUri = "content://tree/TuneVault")
        )
        val storage = FakeStudioStorageGateway(durationMs = 300_000L)
        val previewDispatcher = StandardTestDispatcher(testScheduler)
        val previewController = PreviewTransitionController(
            playerFactory = { FakeLocalPreviewPlayer(durationMs = 300_000L) },
            dispatcherProvider = object : DispatcherProvider {
                override val main: CoroutineDispatcher = previewDispatcher
                override val io: CoroutineDispatcher = previewDispatcher
                override val default: CoroutineDispatcher = previewDispatcher
                override val unconfined: CoroutineDispatcher = previewDispatcher
            }
        )

        val badRelease = AlbumReleaseSummary(
            releaseId = "mbid-incomplete",
            title = "Winter Acoustic Set (Bootleg)",
            artistName = "Open Archive",
            releaseYear = "1975",
            country = "US",
            mediaFormat = "Vinyl",
            trackCount = 5
        )
        val goodRelease = AlbumReleaseSummary(
            releaseId = "mbid-good",
            title = "Winter Acoustic Set",
            artistName = "Open Archive",
            releaseYear = "1975",
            country = "GB",
            mediaFormat = "CD",
            trackCount = 2,
            coverArtUrl = "https://coverartarchive.org/release/mbid-good/front-500"
        )
        val pendingGoodDetail = CompletableDeferred<AppResult<TracklistCandidate, DomainError>>()
        val releaseCatalog = FakeReleaseCatalogGateway(
            releases = listOf(badRelease, goodRelease),
            tracklistsById = mapOf(
                "mbid-incomplete" to AppResult.Failure(
                    DomainError.NotFound("Esta edição não possui durações completas.")
                )
            ),
            deferredById = mapOf("mbid-good" to pendingGoodDetail)
        )

        val sliceScheduler = FakeAlbumSliceScheduler()
        val studioTaskRepo = NoOpStudioTaskRepo()
        val studioReconcile = ReconcileLibraryUseCase(NoOpStudioScanner)
        val viewModel = SlicingStudioViewModel(
            slicingDraftRepository = draftRepo,
            mediaRepository = mediaRepo,
            chapterRepository = chapterRepo,
            playlistRepository = playlistRepo,
            preferencesRepository = prefsRepo,
            storageGateway = storage,
            discoverTracklistsUseCase = DiscoverTracklistsUseCase(emptySet()),
            releaseCatalogGateway = releaseCatalog,
            detectAudioSilencesUseCase = DetectAudioSilencesUseCase(FakeStudioAudioSlicerGateway(emptyList())),
            saveTimelineAsChaptersUseCase = SaveTimelineAsChaptersUseCase(
                mediaRepo, chapterRepo, draftRepo, prefsRepo, storage
            ),
            albumSliceScheduler = sliceScheduler,
            previewController = previewController,
            playbackController = FakeStudioPlaybackController(),
            renameFolderUseCase = RenameFolderUseCase(
                prefsRepo, storage, mediaRepo, draftRepo, studioTaskRepo, sliceScheduler, studioReconcile
            ),
            deleteFolderUseCase = DeleteFolderUseCase(
                prefsRepo, storage, mediaRepo, draftRepo, studioTaskRepo, sliceScheduler, studioReconcile
            )
        )
        advanceUntilIdle()

        viewModel.openDraft(1L)
        advanceUntilIdle()

        // Step 1: search lists summaries in 1 call
        viewModel.onOpenMusicBrainzDialog()
        viewModel.onSearchMusicBrainz()
        advanceUntilIdle()
        assertEquals(1, releaseCatalog.searchCalls)
        assertEquals(2, viewModel.uiState.value.musicBrainzDialog.releases.size)

        // Step 2a: selecting incomplete release keeps dialog open and preserves list
        viewModel.onSelectMusicBrainzRelease(badRelease)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.musicBrainzDialog.isVisible)
        assertNull(viewModel.uiState.value.musicBrainzDialog.loadingReleaseId)
        assertEquals(2, viewModel.uiState.value.musicBrainzDialog.releases.size)
        assertTrue(viewModel.uiState.value.musicBrainzDialog.errorMessage!!.contains("durações completas"))
        assertEquals(listOf("Existing"), viewModel.uiState.value.timeline.segments.map { it.title })

        // Step 2b: selecting good release sets loadingReleaseId and blocks duplicate click
        viewModel.onSelectMusicBrainzRelease(goodRelease)
        advanceTimeBy(10L)
        assertEquals("mbid-good", viewModel.uiState.value.musicBrainzDialog.loadingReleaseId)
        assertTrue(viewModel.uiState.value.musicBrainzDialog.isBusy)
        viewModel.onSelectMusicBrainzRelease(badRelease) // ignored while busy
        assertEquals(listOf("mbid-incomplete", "mbid-good"), releaseCatalog.detailCalls)

        pendingGoodDetail.complete(
            AppResult.Success(
                TracklistCandidate(
                    providerLabel = "MusicBrainz: GB 1975 CD (2 faixas)",
                    coverArtUrl = goodRelease.coverArtUrl,
                    segments = listOf(
                        TimeSegment("Dawn Overture", 0L, 120_000L, SegmentSource.MUSICBRAINZ),
                        TimeSegment("Signal Processing", 120_000L, 240_000L, SegmentSource.MUSICBRAINZ)
                    ),
                    source = SegmentSource.MUSICBRAINZ,
                    releaseId = "mbid-good"
                )
            )
        )
        advanceUntilIdle()

        assertEquals(false, viewModel.uiState.value.musicBrainzDialog.isVisible)
        assertEquals(listOf("Dawn Overture", "Signal Processing"), viewModel.uiState.value.timeline.segments.map { it.title })
        assertEquals(goodRelease.coverArtUrl, viewModel.uiState.value.activeDraft?.coverArtPath)

        previewController.release()
    }

    @Test
    fun `MusicBrainz dialog surfaces Step 1 HTTP 503 diagnostic error and cancels in-flight fetch on dismiss`() = runTest {
        val draft = SlicingDraft(
            id = 1L,
            sourceFilePath = "/tmp/album.m4a",
            albumTitle = "Field Notes",
            artistName = "Open Archive",
            targetRelativePath = "",
            segments = emptyList()
        )
        val draftRepo = FakeStudioDraftRepo(listOf(draft))
        val mediaRepo = FakeStudioMediaRepo(emptyList())
        val chapterRepo = FakeStudioChapterRepo()
        val playlistRepo = FakeStudioPlaylistRepo()
        val prefsRepo = InMemoryPreferencesRepository(
            UserPreferences(onboardingCompleted = true, primaryRootUri = "content://tree/TuneVault")
        )
        val storage = FakeStudioStorageGateway(durationMs = 300_000L)
        val previewDispatcher = StandardTestDispatcher(testScheduler)
        val previewController = PreviewTransitionController(
            playerFactory = { FakeLocalPreviewPlayer(durationMs = 300_000L) },
            dispatcherProvider = object : DispatcherProvider {
                override val main: CoroutineDispatcher = previewDispatcher
                override val io: CoroutineDispatcher = previewDispatcher
                override val default: CoroutineDispatcher = previewDispatcher
                override val unconfined: CoroutineDispatcher = previewDispatcher
            }
        )
        val pendingSearch = CompletableDeferred<AppResult<List<AlbumReleaseSummary>, DomainError>>()
        val releaseCatalog = FakeReleaseCatalogGateway(
            searchResultOverride = AppResult.Failure(
                DomainError.Network("HTTP 503: sobrecarga global", httpCode = 503)
            )
        )
        val sliceScheduler = FakeAlbumSliceScheduler()
        val studioTaskRepo = NoOpStudioTaskRepo()
        val studioReconcile = ReconcileLibraryUseCase(NoOpStudioScanner)
        val viewModel = SlicingStudioViewModel(
            slicingDraftRepository = draftRepo,
            mediaRepository = mediaRepo,
            chapterRepository = chapterRepo,
            playlistRepository = playlistRepo,
            preferencesRepository = prefsRepo,
            storageGateway = storage,
            discoverTracklistsUseCase = DiscoverTracklistsUseCase(emptySet()),
            releaseCatalogGateway = releaseCatalog,
            detectAudioSilencesUseCase = DetectAudioSilencesUseCase(FakeStudioAudioSlicerGateway(emptyList())),
            saveTimelineAsChaptersUseCase = SaveTimelineAsChaptersUseCase(
                mediaRepo, chapterRepo, draftRepo, prefsRepo, storage
            ),
            albumSliceScheduler = sliceScheduler,
            previewController = previewController,
            playbackController = FakeStudioPlaybackController(),
            renameFolderUseCase = RenameFolderUseCase(
                prefsRepo, storage, mediaRepo, draftRepo, studioTaskRepo, sliceScheduler, studioReconcile
            ),
            deleteFolderUseCase = DeleteFolderUseCase(
                prefsRepo, storage, mediaRepo, draftRepo, studioTaskRepo, sliceScheduler, studioReconcile
            )
        )
        advanceUntilIdle()
        viewModel.openDraft(1L)
        advanceUntilIdle()

        viewModel.onOpenMusicBrainzDialog()
        viewModel.onSearchMusicBrainz()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.musicBrainzDialog.hasSearched)
        assertEquals(false, viewModel.uiState.value.musicBrainzDialog.isLoading)
        assertTrue(viewModel.uiState.value.musicBrainzDialog.errorMessage!!.contains("503"))

        // Switch to deferred search and dismiss before completion
        releaseCatalog.deferredSearch = pendingSearch
        viewModel.onSearchMusicBrainz()
        advanceTimeBy(10L)
        viewModel.onDismissMusicBrainzDialog()
        pendingSearch.complete(
            AppResult.Success(listOf(AlbumReleaseSummary("mbid-stale", "Stale")))
        )
        advanceUntilIdle()
        assertEquals(false, viewModel.uiState.value.musicBrainzDialog.isVisible)
        assertTrue(viewModel.uiState.value.musicBrainzDialog.releases.isEmpty())

        previewController.release()
    }

    @Test
    fun `export folder suggestion rename and delete update exportDialog and activeDraft without ghost folders`() = runTest {
        val draft = SlicingDraft(
            id = 1L,
            sourceFilePath = "/tmp/album.m4a",
            albumTitle = "Open Session (Full Album)",
            artistName = "Open Archive",
            targetRelativePath = "Rock",
            segments = listOf(SliceSegment("s1", 1, "Opening", 0L, 60_000L))
        )
        val draftRepo = FakeStudioDraftRepo(listOf(draft))
        val mediaRepo = FakeStudioMediaRepo(emptyList())
        val chapterRepo = FakeStudioChapterRepo()
        val playlistRepo = FakeStudioPlaylistRepo()
        val prefsRepo = InMemoryPreferencesRepository(
            UserPreferences(onboardingCompleted = true, primaryRootUri = "content://tree/TuneVault")
        )
        val storage = FakeStudioStorageGateway(durationMs = 300_000L)
        val sliceScheduler = FakeAlbumSliceScheduler()
        val taskRepo = NoOpStudioTaskRepo()
        val reconcile = ReconcileLibraryUseCase(NoOpStudioScanner)
        val previewDispatcher = StandardTestDispatcher(testScheduler)
        val previewController = PreviewTransitionController(
            playerFactory = { FakeLocalPreviewPlayer(durationMs = 300_000L) },
            dispatcherProvider = object : DispatcherProvider {
                override val main: CoroutineDispatcher = previewDispatcher
                override val io: CoroutineDispatcher = previewDispatcher
                override val default: CoroutineDispatcher = previewDispatcher
                override val unconfined: CoroutineDispatcher = previewDispatcher
            }
        )

        val viewModel = SlicingStudioViewModel(
            slicingDraftRepository = draftRepo,
            mediaRepository = mediaRepo,
            chapterRepository = chapterRepo,
            playlistRepository = playlistRepo,
            preferencesRepository = prefsRepo,
            storageGateway = storage,
            discoverTracklistsUseCase = DiscoverTracklistsUseCase(emptySet()),
            releaseCatalogGateway = FakeReleaseCatalogGateway(),
            detectAudioSilencesUseCase = DetectAudioSilencesUseCase(FakeStudioAudioSlicerGateway(emptyList())),
            saveTimelineAsChaptersUseCase = SaveTimelineAsChaptersUseCase(
                mediaRepo, chapterRepo, draftRepo, prefsRepo, storage
            ),
            albumSliceScheduler = sliceScheduler,
            previewController = previewController,
            playbackController = FakeStudioPlaybackController(),
            renameFolderUseCase = RenameFolderUseCase(
                prefsRepo, storage, mediaRepo, draftRepo, taskRepo, sliceScheduler, reconcile
            ),
            deleteFolderUseCase = DeleteFolderUseCase(
                prefsRepo, storage, mediaRepo, draftRepo, taskRepo, sliceScheduler, reconcile
            )
        )
        advanceUntilIdle()

        viewModel.openDraft(1L)
        advanceUntilIdle()
        assertEquals("Open Archive/Open Session", viewModel.uiState.value.suggestedExportFolderPath)

        viewModel.onOpenExportDialog()
        viewModel.onApplySuggestedExportFolder("Open Archive/Open Session")
        advanceUntilIdle()
        assertEquals("Open Archive/Open Session", viewModel.uiState.value.exportDialog.targetRelativePath)
        assertTrue("Open Archive/Open Session" in viewModel.uiState.value.stagedFolders)
        assertTrue(storage.createSubfolderCalls.isEmpty())

        viewModel.onRenameFolder("Open Archive", "Archive")
        advanceUntilIdle()
        assertTrue(storage.renameSubfolderCalls.isEmpty())
        assertEquals("Archive/Open Session", viewModel.uiState.value.exportDialog.targetRelativePath)
        assertTrue("Archive/Open Session" in viewModel.uiState.value.availableFolders)
        assertTrue("Archive/Open Session" in viewModel.uiState.value.stagedFolders)
        assertTrue("Open Archive/Open Session" !in viewModel.uiState.value.availableFolders)

        viewModel.onRequestDeleteFolder("Archive/Open Session")
        advanceUntilIdle()
        assertTrue(storage.inspectSubfolderCalls.isEmpty())

        viewModel.onConfirmDeleteFolder("Archive/Open Session", moveContentsToParent = false)
        advanceUntilIdle()
        assertTrue(storage.deleteSubfolderCalls.isEmpty())
        assertEquals("Archive", viewModel.uiState.value.exportDialog.targetRelativePath)
        assertTrue("Archive/Open Session" !in viewModel.uiState.value.availableFolders)
        assertTrue("Archive/Open Session" !in viewModel.uiState.value.stagedFolders)

        // Physical folder operations still delegate to SAF use cases.
        viewModel.onRenameFolder("Rock", "Classic Rock")
        advanceUntilIdle()
        assertEquals(listOf("Rock" to "Classic Rock"), storage.renameSubfolderCalls)
        assertTrue("Classic Rock" in viewModel.uiState.value.availableFolders)

        previewController.release()
    }

    @Test
    fun `MusicBrainz multi-disc selection protects EOF auto-enables cascade calibrates anchors and routes guided snap`() = runTest {
        val realAudioMs = 200_000L
        val draft = SlicingDraft(
            id = 1L,
            sourceFilePath = "/tmp/album.m4a",
            albumTitle = "Double Album",
            artistName = "Band",
            targetRelativePath = "Rock",
            segments = emptyList()
        )
        val draftRepo = FakeStudioDraftRepo(listOf(draft))
        val mediaRepo = FakeStudioMediaRepo(emptyList())
        val chapterRepo = FakeStudioChapterRepo()
        val playlistRepo = FakeStudioPlaylistRepo()
        val prefsRepo = InMemoryPreferencesRepository(
            UserPreferences(onboardingCompleted = true, primaryRootUri = "content://tree/TuneVault")
        )
        val storage = FakeStudioStorageGateway(durationMs = realAudioMs)
        // Silences with +16s drift on Track 2 -> only duration-guided sequential snap catches it.
        val slicerGateway = FakeStudioAudioSlicerGateway(
            silences = listOf(
                0L..2_000L,
                62_000L..68_000L,
                138_000L..142_000L,
                198_000L..200_000L
            )
        )
        val fakePreviewPlayer = FakeLocalPreviewPlayer(durationMs = realAudioMs)
        val previewDispatcher = StandardTestDispatcher(testScheduler)
        val previewController = PreviewTransitionController(
            playerFactory = { fakePreviewPlayer },
            dispatcherProvider = object : DispatcherProvider {
                override val main: CoroutineDispatcher = previewDispatcher
                override val io: CoroutineDispatcher = previewDispatcher
                override val default: CoroutineDispatcher = previewDispatcher
                override val unconfined: CoroutineDispatcher = previewDispatcher
            }
        )

        val multiDiscRelease = AlbumReleaseSummary(
            releaseId = "mbid-multi",
            title = "Double Album",
            artistName = "Band",
            releaseYear = "1980",
            mediaFormat = "2xCD"
        )
        val disc1Candidate = TracklistCandidate(
            providerLabel = "MusicBrainz: 1980 2xCD • Disco 1 (3 faixas)",
            discLabel = "Disco 1",
            discNumber = 1,
            segments = listOf(
                TimeSegment("D1 T1", 0L, 60_000L, SegmentSource.MUSICBRAINZ, referenceDurationMs = 60_000L),
                TimeSegment("D1 T2", 60_000L, 130_000L, SegmentSource.MUSICBRAINZ, referenceDurationMs = 70_000L),
                TimeSegment("D1 T3", 130_000L, 210_000L, SegmentSource.MUSICBRAINZ, referenceDurationMs = 80_000L)
            ),
            source = SegmentSource.MUSICBRAINZ,
            releaseId = "mbid-multi",
            officialTotalDurationMs = 210_000L
        )
        val disc2Candidate = TracklistCandidate(
            providerLabel = "MusicBrainz: 1980 2xCD • Disco 2 (1 faixa)",
            discLabel = "Disco 2",
            discNumber = 2,
            segments = listOf(
                TimeSegment("D2 T1", 0L, 198_000L, SegmentSource.MUSICBRAINZ, referenceDurationMs = 198_000L)
            ),
            source = SegmentSource.MUSICBRAINZ,
            releaseId = "mbid-multi",
            officialTotalDurationMs = 198_000L
        )
        val inspection = ReleaseTracklistInspection(
            releaseId = "mbid-multi",
            releaseTitle = "Double Album",
            artistName = "Band",
            candidates = listOf(disc1Candidate, disc2Candidate),
            recommendedIndex = 1,
            targetAudioDurationMs = realAudioMs,
            ignoredVideoOrDataTrackCount = 2
        )
        val releaseCatalog = FakeReleaseCatalogGateway(
            releases = listOf(multiDiscRelease),
            inspectionsById = mapOf("mbid-multi" to AppResult.Success(inspection))
        )
        val sliceScheduler = FakeAlbumSliceScheduler()
        val taskRepo = NoOpStudioTaskRepo()
        val reconcile = ReconcileLibraryUseCase(NoOpStudioScanner)
        val viewModel = SlicingStudioViewModel(
            slicingDraftRepository = draftRepo,
            mediaRepository = mediaRepo,
            chapterRepository = chapterRepo,
            playlistRepository = playlistRepo,
            preferencesRepository = prefsRepo,
            storageGateway = storage,
            discoverTracklistsUseCase = DiscoverTracklistsUseCase(emptySet()),
            releaseCatalogGateway = releaseCatalog,
            detectAudioSilencesUseCase = DetectAudioSilencesUseCase(slicerGateway),
            saveTimelineAsChaptersUseCase = SaveTimelineAsChaptersUseCase(
                mediaRepo, chapterRepo, draftRepo, prefsRepo, storage
            ),
            albumSliceScheduler = sliceScheduler,
            previewController = previewController,
            playbackController = FakeStudioPlaybackController(),
            renameFolderUseCase = RenameFolderUseCase(
                prefsRepo, storage, mediaRepo, draftRepo, taskRepo, sliceScheduler, reconcile
            ),
            deleteFolderUseCase = DeleteFolderUseCase(
                prefsRepo, storage, mediaRepo, draftRepo, taskRepo, sliceScheduler, reconcile
            )
        )
        advanceUntilIdle()
        viewModel.openDraft(1L)
        advanceUntilIdle()

        // Search and pick multi-disc release -> opens disc scope picker without closing dialog.
        viewModel.onOpenMusicBrainzDialog()
        viewModel.onSearchMusicBrainz()
        advanceUntilIdle()
        viewModel.onSelectMusicBrainzRelease(multiDiscRelease)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.musicBrainzDialog.isVisible)
        assertTrue(viewModel.uiState.value.musicBrainzDialog.isSelectingDiscScope)
        assertEquals(1, viewModel.uiState.value.musicBrainzDialog.selectedCandidateIndex)
        assertEquals(realAudioMs, releaseCatalog.lastTargetDurationMs)

        // Choose Disco 1 (official sum 210s > local audio 200s) and confirm.
        viewModel.onSelectMusicBrainzDiscOption(0)
        viewModel.onConfirmMusicBrainzDiscSelection()
        advanceUntilIdle()

        val stateAfterImport = viewModel.uiState.value
        assertEquals(false, stateAfterImport.musicBrainzDialog.isVisible)
        assertTrue(stateAfterImport.cascadeEnabled)
        assertTrue(stateAfterImport.showCalibrationCard)
        // EOF protection: totalDurationMs stays strictly at realAudioMs (200_000), never 210_000!
        assertEquals(realAudioMs, stateAfterImport.timeline.totalDurationMs)
        assertEquals(210_000L, stateAfterImport.officialTotalDurationMs)
        assertEquals(-10_000L, stateAfterImport.durationDeltaMs)
        assertEquals(3, stateAfterImport.timeline.segments.size)

        // Anchor Track 0 at cursor (5_000ms) with cascade enabled.
        viewModel.onPreviewSeekTo(5_000L)
        advanceUntilIdle()
        viewModel.onAnchorSegmentStartAtPlayhead(0)
        assertEquals(5_000L, viewModel.uiState.value.timeline.segments[0].startMs)

        // Undo restores anchored change.
        viewModel.onUndo()
        assertEquals(0L, viewModel.uiState.value.timeline.segments[0].startMs)

        // Batch calibration: offset 2s + gap 1s (and undo).
        viewModel.applyReferenceCalibration(introOffsetMs = 2_000L, interTrackGapMs = 1_000L)
        assertEquals(2_000L, viewModel.uiState.value.timeline.segments[0].startMs)
        assertEquals(1_000L, viewModel.uiState.value.timeline.segments[1].startMs - viewModel.uiState.value.timeline.segments[0].endMs)
        viewModel.onUndo()

        // Guided silence alignment snaps leading 0..2_000, gap 62_000..68_000, drifted 138_000..142_000, trailing 198_000..200_000.
        viewModel.onAlignToSilences()
        advanceUntilIdle()
        val snapped = viewModel.uiState.value.timeline.segments
        assertEquals(1_900L, snapped[0].startMs)
        assertEquals(62_150L, snapped[0].endMs)
        assertEquals(67_900L, snapped[1].startMs)
        assertEquals(138_150L, snapped[1].endMs)
        assertEquals(141_900L, snapped[2].startMs)
        assertEquals(198_150L, snapped[2].endMs)

        // Scale to audio keeps totalDurationMs == realAudioMs.
        viewModel.onScaleTimelineToAudio()
        assertEquals(realAudioMs, viewModel.uiState.value.timeline.totalDurationMs)
        assertEquals(realAudioMs, viewModel.uiState.value.timeline.segments.last().endMs)

        previewController.release()
    }

    @Test
    fun `segment editor edits contiguously with and without cascade supports comma decimal cursor shortcuts undo and keeps errors open`() = runTest {
        val realAudioMs = 150_000L
        val draft = SlicingDraft(
            id = 1L,
            sourceFilePath = "/tmp/album.m4a",
            albumTitle = "Studio Test",
            targetRelativePath = "Rock",
            segments = listOf(
                SliceSegment("id-1", 1, "Track 1", 0L, 30_000L, referenceDurationMs = 30_000L),
                SliceSegment("id-2", 2, "Track 2", 30_000L, 60_000L, referenceDurationMs = 30_000L),
                SliceSegment("id-3", 3, "Track 3", 60_000L, 100_000L, referenceDurationMs = 40_000L)
            )
        )
        val draftRepo = FakeStudioDraftRepo(listOf(draft))
        val mediaRepo = FakeStudioMediaRepo(emptyList())
        val chapterRepo = FakeStudioChapterRepo()
        val playlistRepo = FakeStudioPlaylistRepo()
        val prefsRepo = InMemoryPreferencesRepository(
            UserPreferences(onboardingCompleted = true, primaryRootUri = "content://tree/TuneVault")
        )
        val storage = FakeStudioStorageGateway(durationMs = realAudioMs)
        val previewDispatcher = StandardTestDispatcher(testScheduler)
        val previewController = PreviewTransitionController(
            playerFactory = { FakeLocalPreviewPlayer(durationMs = realAudioMs) },
            dispatcherProvider = object : DispatcherProvider {
                override val main: CoroutineDispatcher = previewDispatcher
                override val io: CoroutineDispatcher = previewDispatcher
                override val default: CoroutineDispatcher = previewDispatcher
                override val unconfined: CoroutineDispatcher = previewDispatcher
            }
        )
        val sliceScheduler = FakeAlbumSliceScheduler()
        val taskRepo = NoOpStudioTaskRepo()
        val reconcile = ReconcileLibraryUseCase(NoOpStudioScanner)
        val viewModel = SlicingStudioViewModel(
            slicingDraftRepository = draftRepo,
            mediaRepository = mediaRepo,
            chapterRepository = chapterRepo,
            playlistRepository = playlistRepo,
            preferencesRepository = prefsRepo,
            storageGateway = storage,
            discoverTracklistsUseCase = DiscoverTracklistsUseCase(emptySet()),
            releaseCatalogGateway = FakeReleaseCatalogGateway(),
            detectAudioSilencesUseCase = DetectAudioSilencesUseCase(FakeStudioAudioSlicerGateway(emptyList())),
            saveTimelineAsChaptersUseCase = SaveTimelineAsChaptersUseCase(
                mediaRepo, chapterRepo, draftRepo, prefsRepo, storage
            ),
            albumSliceScheduler = sliceScheduler,
            previewController = previewController,
            playbackController = FakeStudioPlaybackController(),
            renameFolderUseCase = RenameFolderUseCase(
                prefsRepo, storage, mediaRepo, draftRepo, taskRepo, sliceScheduler, reconcile
            ),
            deleteFolderUseCase = DeleteFolderUseCase(
                prefsRepo, storage, mediaRepo, draftRepo, taskRepo, sliceScheduler, reconcile
            )
        )
        advanceUntilIdle()
        viewModel.openDraft(1L)
        advanceUntilIdle()

        // 1. Nudge blocked on contiguous boundary without cascade emits discreet snackbar without polluting undo.
        viewModel.onToggleCascade(false)
        viewModel.onDismissSnackbar()
        viewModel.onAdjustSegmentStart(1, -1_000L)
        assertEquals(0, viewModel.uiState.value.undoCount)
        assertTrue(viewModel.uiState.value.snackbarMessage!!.contains("faixa anterior"))
        viewModel.onDismissSnackbar()
        viewModel.onAdjustSegmentEnd(0, 1_000L)
        assertEquals(0, viewModel.uiState.value.undoCount)
        assertTrue(viewModel.uiState.value.snackbarMessage!!.contains("próxima faixa"))

        // 2. Open edit dialog for middle track: checks neighbor bounds & cascade initialization.
        viewModel.onOpenEditSegmentDialog(1)
        val dialogInit = viewModel.uiState.value.segmentEditorDialog
        assertTrue(dialogInit.isVisible)
        assertFalse(dialogInit.cascadeFollowing)
        assertEquals(30_000L, dialogInit.prevSegmentEndMs)
        assertEquals(60_000L, dialogInit.nextSegmentStartMs)
        assertEquals(realAudioMs, dialogInit.audioDurationMs)

        // 3. Edit with comma decimal separator in ADJUST_ADJACENT mode -> adjusts neighbors, saves, and supports undo.
        viewModel.onSegmentEditorChanged("Track 2 Edited", "00:00:25,5", "00:01:05,5")
        viewModel.onConfirmSegmentEditor()
        advanceTimeBy(400L)
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.segmentEditorDialog.isVisible)
        assertTrue(viewModel.uiState.value.snackbarMessage!!.contains("vizinha ajustada"))
        assertEquals(25_500L, viewModel.uiState.value.timeline.segments[0].endMs)
        assertEquals(25_500L, viewModel.uiState.value.timeline.segments[1].startMs)
        assertEquals(65_500L, viewModel.uiState.value.timeline.segments[1].endMs)
        assertEquals(65_500L, viewModel.uiState.value.timeline.segments[2].startMs)
        assertEquals("Track 2 Edited", draftRepo.getDraftById(1L)?.segments?.get(1)?.title)

        viewModel.onUndo()
        assertEquals(30_000L, viewModel.uiState.value.timeline.segments[0].endMs)
        assertEquals(60_000L, viewModel.uiState.value.timeline.segments[1].endMs)

        // 4. Edit with cascade enabled -> shifts Track 3 and reports cascaded count.
        viewModel.onToggleCascade(true)
        viewModel.onOpenEditSegmentDialog(1)
        assertTrue(viewModel.uiState.value.segmentEditorDialog.cascadeFollowing)
        viewModel.onSegmentEditorChanged("Track 2", "00:00:30.0", "00:01:10.0")
        viewModel.onConfirmSegmentEditor()
        assertFalse(viewModel.uiState.value.segmentEditorDialog.isVisible)
        assertTrue(viewModel.uiState.value.snackbarMessage!!.contains("1 faixa(s) seguinte(s) deslocada(s)"))
        assertEquals(70_000L, viewModel.uiState.value.timeline.segments[1].endMs)
        assertEquals(70_000L, viewModel.uiState.value.timeline.segments[2].startMs)
        assertEquals(110_000L, viewModel.uiState.value.timeline.segments[2].endMs)

        // 5. Validation failure (cascade overflows EOF even though endMs itself == 150s) keeps dialog open with explicit validationError.
        viewModel.onOpenEditSegmentDialog(1)
        viewModel.onSegmentEditorChanged("Track 2", "00:00:30.0", "00:02:30.0")
        viewModel.onConfirmSegmentEditor()
        assertTrue(viewModel.uiState.value.segmentEditorDialog.isVisible)
        assertNotNull(viewModel.uiState.value.segmentEditorDialog.validationError)
        assertTrue(viewModel.uiState.value.segmentEditorDialog.validationError!!.contains("propagar"))
        assertEquals(70_000L, viewModel.uiState.value.timeline.segments[1].endMs)

        // Switching off cascade inside dialog still rejects swallowing Track 3 completely.
        viewModel.onSegmentEditorCascadeChanged(false)
        assertFalse(viewModel.uiState.value.segmentEditorDialog.cascadeFollowing)
        viewModel.onSegmentEditorChanged("Track 2", "00:00:30.0", "00:01:50.0")
        viewModel.onConfirmSegmentEditor()
        assertTrue(viewModel.uiState.value.segmentEditorDialog.isVisible)
        assertTrue(viewModel.uiState.value.segmentEditorDialog.validationError!!.contains("próxima"))
        assertEquals(70_000L, viewModel.uiState.value.timeline.segments[1].endMs)

        // 6. Cursor shortcuts populate start/end fields from preview playhead.
        viewModel.onPreviewSeekTo(31_500L)
        advanceUntilIdle()
        viewModel.onUsePlayheadForSegmentEditorStart()
        assertEquals("00:00:31.5", viewModel.uiState.value.segmentEditorDialog.startText)
        assertNull(viewModel.uiState.value.segmentEditorDialog.validationError)
        viewModel.onPreviewSeekTo(55_000L)
        advanceUntilIdle()
        viewModel.onUsePlayheadForSegmentEditorEnd()
        assertEquals("00:00:55.0", viewModel.uiState.value.segmentEditorDialog.endText)
        viewModel.onDismissSegmentEditorDialog()

        // 7. Manual insertion: rejects overlapping interval explicitly; accepts valid gap interval preserving IDs & refs.
        viewModel.onOpenAddSegmentDialog()
        viewModel.onSegmentEditorChanged("Overlap", "00:00:10,0", "00:00:20,0")
        viewModel.onConfirmSegmentEditor()
        assertTrue(viewModel.uiState.value.segmentEditorDialog.isVisible)
        assertTrue(viewModel.uiState.value.segmentEditorDialog.validationError!!.contains("sobrepõe"))

        viewModel.onSegmentEditorChanged("Outro", "00:01:50,0", "00:02:15,0")
        viewModel.onConfirmSegmentEditor()
        assertFalse(viewModel.uiState.value.segmentEditorDialog.isVisible)
        val afterInsert = viewModel.uiState.value.timeline.segments
        assertEquals(4, afterInsert.size)
        assertEquals("id-1", afterInsert[0].id)
        assertEquals(30_000L, afterInsert[0].referenceDurationMs)
        assertEquals("Outro", afterInsert[3].title)
        assertEquals(110_000L, afterInsert[3].startMs)
        assertEquals(135_000L, afterInsert[3].endMs)

        previewController.release()
    }

    private fun fakeProvider(source: SegmentSource, candidate: TracklistCandidate) = object : TracklistProvider {
        override val sourceType: SegmentSource = source
        override suspend fun discover(query: TracklistQuery): AppResult<List<TracklistCandidate>, DomainError> =
            AppResult.Success(listOf(candidate))
    }
}

private class FakeReleaseCatalogGateway(
    private val releases: List<AlbumReleaseSummary> = emptyList(),
    private val tracklistsById: Map<String, AppResult<TracklistCandidate, DomainError>> = emptyMap(),
    private val inspectionsById: Map<String, AppResult<ReleaseTracklistInspection, DomainError>> = emptyMap(),
    private val deferredById: Map<String, CompletableDeferred<AppResult<TracklistCandidate, DomainError>>> = emptyMap(),
    private val searchResultOverride: AppResult<List<AlbumReleaseSummary>, DomainError>? = null
) : ReleaseCatalogGateway {
    var searchCalls = 0
    val detailCalls = mutableListOf<String>()
    var lastTargetDurationMs: Long? = null
    var deferredSearch: CompletableDeferred<AppResult<List<AlbumReleaseSummary>, DomainError>>? = null

    override suspend fun searchReleases(
        artist: String?,
        album: String?
    ): AppResult<List<AlbumReleaseSummary>, DomainError> {
        searchCalls += 1
        deferredSearch?.let { return it.await() }
        return searchResultOverride ?: AppResult.Success(releases)
    }

    override suspend fun inspectReleaseTracklists(
        releaseId: String,
        targetAudioDurationMs: Long?
    ): AppResult<ReleaseTracklistInspection, DomainError> {
        detailCalls += releaseId
        lastTargetDurationMs = targetAudioDurationMs
        inspectionsById[releaseId]?.let { return it }
        val result = deferredById[releaseId]?.await()
            ?: tracklistsById[releaseId]
            ?: AppResult.Failure(DomainError.NotFound("Release not configured: $releaseId"))
        return when (result) {
            is AppResult.Success -> AppResult.Success(
                ReleaseTracklistInspection(
                    releaseId = releaseId,
                    releaseTitle = result.data.providerLabel,
                    coverArtUrl = result.data.coverArtUrl,
                    candidates = listOf(result.data),
                    recommendedIndex = 0,
                    targetAudioDurationMs = targetAudioDurationMs
                )
            )
            is AppResult.Failure -> result
        }
    }
}

private class FakeStudioDraftRepo(initial: List<SlicingDraft>) : SlicingDraftRepository {
    private val drafts = MutableStateFlow(initial)
    private var nextId = (initial.maxOfOrNull { it.id } ?: 0L) + 1L

    override fun observeDrafts(): Flow<List<SlicingDraft>> = drafts
    override fun observeDraftById(draftId: Long): Flow<SlicingDraft?> = drafts.map { l -> l.firstOrNull { it.id == draftId } }
    override suspend fun getDraftById(draftId: Long): SlicingDraft? = drafts.value.firstOrNull { it.id == draftId }
    override suspend fun getDraftBySourceFile(sourceFilePath: String): SlicingDraft? = drafts.value.firstOrNull { it.sourceFilePath == sourceFilePath }
    override suspend fun getAllDraftsSnapshot(): List<SlicingDraft> = drafts.value
    override suspend fun updateTargetPathPrefix(oldPrefix: String, newPrefix: String): Int = 0
    override suspend fun resetTargetPathForPrefix(oldPrefix: String, fallbackPath: String): Int = 0
    override suspend fun upsertDraft(draft: SlicingDraft): Long {
        val resolved = if (draft.id > 0L) draft else draft.copy(id = nextId++)
        drafts.update { list ->
            if (list.any { it.id == resolved.id }) list.map { if (it.id == resolved.id) resolved else it }
            else list + resolved
        }
        return resolved.id
    }
    override suspend fun deleteDraft(draftId: Long) {
        drafts.update { list -> list.filterNot { it.id == draftId } }
    }
}

private class FakeStudioMediaRepo(initial: List<MediaItem>) : MediaRepository {
    private val items = MutableStateFlow(initial)
    override fun observeAllMedia(mediaTypeFilter: MediaType?, includeMissing: Boolean): Flow<List<MediaItem>> = items
    override fun observeMediaByFolder(relativePath: String, includeSubfolders: Boolean, mediaTypeFilter: MediaType?): Flow<List<MediaItem>> = items
    override fun observeMediaById(mediaId: Long): Flow<MediaItem?> = items.map { l -> l.firstOrNull { it.id == mediaId } }
    override fun searchMedia(query: String, mediaTypeFilter: MediaType?): Flow<List<MediaItem>> = items
    override fun observeDistinctFolderPaths(): Flow<List<String>> = items.map { l -> l.map { it.relativePath }.distinct() }
    override fun observeMonitoredRoots(): Flow<List<MonitoredRoot>> = MutableStateFlow(emptyList())
    override suspend fun getMediaById(mediaId: Long): MediaItem? = items.value.firstOrNull { it.id == mediaId }
    override suspend fun getMediaByDocumentUri(documentUri: String): MediaItem? = items.value.firstOrNull { it.documentUri == documentUri }
    override suspend fun getAllMediaSnapshot(includeMissing: Boolean): List<MediaItem> = items.value
    override suspend fun getMediaForScope(scope: PlayScope): List<MediaItem> = items.value
    override suspend fun upsertMedia(item: MediaItem): Long {
        items.update { list -> list.map { if (it.id == item.id) item else it } }
        return item.id
    }
    override suspend fun upsertAllMedia(items: List<MediaItem>): List<Long> = items.map { it.id }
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

private class FakeStudioChapterRepo : ChapterRepository {
    private val map = mutableMapOf<Long, List<MediaChapter>>()
    override fun observeChapters(mediaId: Long): Flow<List<MediaChapter>> = MutableStateFlow(map[mediaId].orEmpty())
    override suspend fun getChapters(mediaId: Long): List<MediaChapter> = map[mediaId].orEmpty()
    override suspend fun upsertChapter(chapter: MediaChapter): Long = 1L
    override suspend fun replaceChapters(mediaId: Long, chapters: List<MediaChapter>) {
        map[mediaId] = chapters
    }
    override suspend fun deleteChapter(chapterId: Long) = Unit
    override suspend fun deleteAllChaptersForMedia(mediaId: Long) {
        map.remove(mediaId)
    }
}

private class FakeStudioPlaylistRepo : PlaylistRepository {
    override fun observePlaylists(): Flow<List<Playlist>> = MutableStateFlow(emptyList())
    override fun observePlaylistWithItems(playlistId: Long): Flow<PlaylistWithItems?> = MutableStateFlow(null)
    override suspend fun getPlaylistWithItems(playlistId: Long): PlaylistWithItems? = null
    override suspend fun createPlaylist(name: String, description: String?): Long = 1L
    override suspend fun updatePlaylist(playlistId: Long, name: String, description: String?) = Unit
    override suspend fun deletePlaylist(playlistId: Long) = Unit
    override suspend fun addMediaToPlaylist(playlistId: Long, mediaId: Long) = Unit
    override suspend fun addMultipleMediaToPlaylist(playlistId: Long, mediaIds: List<Long>) = Unit
    override suspend fun removeMediaFromPlaylist(playlistId: Long, mediaId: Long) = Unit
    override suspend fun reorderPlaylistEntries(playlistId: Long, orderedMediaIds: List<Long>) = Unit
}

private class FakeStudioStorageGateway(private val durationMs: Long) : StorageGateway {
    private val folders = mutableListOf("Rock", "Podcasts")
    val createSubfolderCalls = mutableListOf<String>()
    val inspectSubfolderCalls = mutableListOf<String>()
    val renameSubfolderCalls = mutableListOf<Pair<String, String>>()
    val deleteSubfolderCalls = mutableListOf<Pair<String, Boolean>>()

    override suspend fun persistTreePermission(treeUri: String) = error("unused")
    override suspend fun listSubfolders(treeUri: String) = AppResult.Success(folders.toList())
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
    override suspend fun listSupportedFiles(treeUri: String) = AppResult.Success(emptyList<SafFileEntry>())
    override suspend fun copyLocalFileToSaf(localFilePath: String, treeUri: String, relativePath: String, targetFileName: String, mimeType: String) = error("unused")
    override suspend fun copySafFileToLocal(documentUri: String, localDestPath: String) = error("unused")
    override suspend fun deleteDocument(documentUri: String) = AppResult.Success(Unit)
    override suspend fun computeFastContentHash(documentUri: String, fileSizeBytes: Long) = AppResult.Success("hash")
    override suspend fun extractLocalMetadata(documentUri: String) =
        AppResult.Success(LocalMediaMetadata(null, null, null, null, durationMs))
}

private class FakeStudioAudioSlicerGateway(private val silences: List<LongRange>) : AudioSlicerGateway {
    override suspend fun detectSilences(inputFilePath: String, noiseDb: Int, minDurationSec: Double) =
        AppResult.Success(silences)
    override fun sliceAlbum(request: SliceRequest): Flow<SliceProgress> = emptyFlow()
    override suspend fun cancelProcess(processId: String) = Unit
}

private class FakeAlbumSliceScheduler : AlbumSliceScheduler {
    private val state = MutableStateFlow<AlbumSliceWorkState>(AlbumSliceWorkState.Idle)
    var lastParams: EnqueueAlbumSliceParams? = null

    fun emitState(newState: AlbumSliceWorkState) {
        state.value = newState
    }

    override fun enqueue(params: EnqueueAlbumSliceParams, replaceExisting: Boolean) {
        lastParams = params
    }
    override fun cancel(draftId: Long) {
        state.value = AlbumSliceWorkState.Cancelled
    }
    override fun observeWorkState(draftId: Long): Flow<AlbumSliceWorkState> = state
}

private class FakeLocalPreviewPlayer(override val durationMs: Long) : LocalPreviewPlayer {
    override var isReady: Boolean = false
    override var isPlaying: Boolean = false
    override var isEnded: Boolean = false
    override var currentPositionMs: Long = 0L
    private var listener: LocalPreviewPlayer.Listener? = null

    override fun setListener(listener: LocalPreviewPlayer.Listener?) {
        this.listener = listener
    }
    override fun load(sourcePathOrUri: String) {
        isReady = true
        isPlaying = false
        currentPositionMs = 0L
        listener?.onStateChanged()
    }
    override fun play() {
        isPlaying = true
        listener?.onStateChanged()
    }
    override fun pause() {
        isPlaying = false
        listener?.onStateChanged()
    }
    override fun seekTo(positionMs: Long) {
        currentPositionMs = positionMs.coerceIn(0L, durationMs)
        listener?.onStateChanged()
    }
    override fun release() {
        isPlaying = false
        listener = null
    }
}

private class FakeStudioPlaybackController : PlaybackController {
    private val _state = MutableStateFlow(PlaybackState())
    override val state: StateFlow<PlaybackState> = _state.asStateFlow()
    var pauseCount = 0

    override suspend fun connect() = Unit
    override fun playQueue(items: List<MediaItem>, startIndex: Int, startPositionMs: Long) = Unit
    override fun playPause() = Unit
    override fun play() = Unit
    override fun pause() {
        pauseCount++
    }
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

private object NoOpStudioScanner : LibraryScannerGateway {
    override suspend fun scanAndReconcile(): AppResult<ReconciliationReport, DomainError> =
        AppResult.Success(ReconciliationReport(0, 0, 0, 0, 0))
}

private class NoOpStudioTaskRepo : DownloadTaskRepository {
    override fun observeTasks(): Flow<List<DownloadTask>> = emptyFlow()
    override fun observeTaskById(taskId: String): Flow<DownloadTask?> = emptyFlow()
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
