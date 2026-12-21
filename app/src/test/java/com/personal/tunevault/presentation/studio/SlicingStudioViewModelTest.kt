package com.personal.tunevault.presentation.studio

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DispatcherProvider
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.LocalMediaMetadata
import com.personal.tunevault.domain.model.MediaChapter
import com.personal.tunevault.domain.model.MediaItem
import com.personal.tunevault.domain.model.MediaType
import com.personal.tunevault.domain.model.MonitoredRoot
import com.personal.tunevault.domain.model.PlayScope
import com.personal.tunevault.domain.model.PlaybackState
import com.personal.tunevault.domain.model.Playlist
import com.personal.tunevault.domain.model.PlaylistWithItems
import com.personal.tunevault.domain.model.RepeatMode
import com.personal.tunevault.domain.model.SafFileEntry
import com.personal.tunevault.domain.model.SegmentSource
import com.personal.tunevault.domain.model.SleepTimerOption
import com.personal.tunevault.domain.model.SliceProgress
import com.personal.tunevault.domain.model.SliceRequest
import com.personal.tunevault.domain.model.SliceSegment
import com.personal.tunevault.domain.model.SlicingDraft
import com.personal.tunevault.domain.model.TimeSegment
import com.personal.tunevault.domain.model.TracklistCandidate
import com.personal.tunevault.domain.model.TracklistQuery
import com.personal.tunevault.domain.model.UserPreferences
import com.personal.tunevault.domain.repository.ChapterRepository
import com.personal.tunevault.domain.repository.MediaRepository
import com.personal.tunevault.domain.repository.PlaylistRepository
import com.personal.tunevault.domain.repository.SlicingDraftRepository
import com.personal.tunevault.domain.service.AlbumSliceScheduler
import com.personal.tunevault.domain.service.AlbumSliceWorkState
import com.personal.tunevault.domain.service.AudioSlicerGateway
import com.personal.tunevault.domain.service.EnqueueAlbumSliceParams
import com.personal.tunevault.domain.service.PlaybackController
import com.personal.tunevault.domain.service.StorageGateway
import com.personal.tunevault.domain.service.TracklistProvider
import com.personal.tunevault.domain.usecase.slice.DetectAudioSilencesUseCase
import com.personal.tunevault.domain.usecase.slice.SaveTimelineAsChaptersUseCase
import com.personal.tunevault.domain.usecase.storage.InMemoryPreferencesRepository
import com.personal.tunevault.domain.usecase.tracklist.DiscoverTracklistsUseCase
import com.personal.tunevault.playback.controller.LocalPreviewPlayer
import com.personal.tunevault.playback.controller.PreviewMode
import com.personal.tunevault.playback.controller.PreviewTransitionController
import com.personal.tunevault.testing.MainDispatcherRule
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
            sourceYoutubeUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            albumTitle = "Pink Floyd - Dark Side (Full Album)",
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
                        TimeSegment("Speak", 0L, 60_000L, SegmentSource.YOUTUBE_DESCRIPTION),
                        TimeSegment("Breathe", 60_000L, 180_000L, SegmentSource.YOUTUBE_DESCRIPTION)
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
                        TimeSegment("Speak to Me", 0L, 62_000L, SegmentSource.MUSICBRAINZ),
                        TimeSegment("Breathe", 62_000L, 190_000L, SegmentSource.MUSICBRAINZ)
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

        val viewModel = SlicingStudioViewModel(
            slicingDraftRepository = draftRepo,
            mediaRepository = mediaRepo,
            chapterRepository = chapterRepo,
            playlistRepository = playlistRepo,
            preferencesRepository = prefsRepo,
            storageGateway = storage,
            discoverTracklistsUseCase = DiscoverTracklistsUseCase(providers),
            detectAudioSilencesUseCase = DetectAudioSilencesUseCase(slicerGateway),
            saveTimelineAsChaptersUseCase = SaveTimelineAsChaptersUseCase(
                mediaRepo, chapterRepo, draftRepo, prefsRepo, storage
            ),
            albumSliceScheduler = sliceScheduler,
            previewController = previewController,
            playbackController = mainPlayback
        )
        advanceUntilIdle()

        // 1. Open existing draft
        viewModel.openDraft(1L)
        advanceUntilIdle()
        assertEquals(StudioViewMode.EDITOR, viewModel.uiState.value.viewMode)
        assertEquals(2, viewModel.uiState.value.timeline.segments.size)

        // 2. Import from YouTube Description
        viewModel.onImportYoutubeDescription()
        advanceUntilIdle()
        assertEquals(listOf("Speak", "Breathe"), viewModel.uiState.value.timeline.segments.map { it.title })

        // 3. Import from Comments
        viewModel.onOpenCommentsDialog()
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.commentsDialog.candidates.size)
        viewModel.onSelectCommentCandidate(viewModel.uiState.value.commentsDialog.candidates.first())
        advanceUntilIdle()
        assertEquals(listOf("Abertura", "Meio"), viewModel.uiState.value.timeline.segments.map { it.title })

        // 4. Import from MusicBrainz with official cover & metadata guess
        viewModel.onOpenMusicBrainzDialog()
        assertEquals("Pink Floyd", viewModel.uiState.value.musicBrainzDialog.artistQuery)
        assertEquals("Dark Side", viewModel.uiState.value.musicBrainzDialog.albumQuery)
        viewModel.onSearchMusicBrainz()
        advanceUntilIdle()
        viewModel.onSelectMusicBrainzCandidate(viewModel.uiState.value.musicBrainzDialog.candidates.first())
        advanceUntilIdle()
        assertEquals(
            "https://coverartarchive.org/release/mbid-1/front-500",
            viewModel.uiState.value.activeDraft?.coverArtPath
        )
        assertEquals("Pink Floyd", viewModel.uiState.value.activeDraft?.artistName)
        assertEquals("Dark Side", viewModel.uiState.value.activeDraft?.albumTitle)

        // 5. Cascade nudge +1s on Track 1 start shifts both tracks
        viewModel.onToggleCascade(true)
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

    private fun fakeProvider(source: SegmentSource, candidate: TracklistCandidate) = object : TracklistProvider {
        override val sourceType: SegmentSource = source
        override suspend fun discover(query: TracklistQuery): AppResult<List<TracklistCandidate>, DomainError> =
            AppResult.Success(listOf(candidate))
    }
}

private class FakeStudioDraftRepo(initial: List<SlicingDraft>) : SlicingDraftRepository {
    private val drafts = MutableStateFlow(initial)
    private var nextId = (initial.maxOfOrNull { it.id } ?: 0L) + 1L

    override fun observeDrafts(): Flow<List<SlicingDraft>> = drafts
    override fun observeDraftById(draftId: Long): Flow<SlicingDraft?> = drafts.map { l -> l.firstOrNull { it.id == draftId } }
    override suspend fun getDraftById(draftId: Long): SlicingDraft? = drafts.value.firstOrNull { it.id == draftId }
    override suspend fun getDraftBySourceFile(sourceFilePath: String): SlicingDraft? = drafts.value.firstOrNull { it.sourceFilePath == sourceFilePath }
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
    override suspend fun markMissing(mediaIds: List<Long>, isMissing: Boolean) = Unit
    override suspend fun updateLastPlayedPosition(mediaId: Long, positionMs: Long) = Unit
    override suspend fun updateRawDescription(mediaId: Long, rawDescription: String?) = Unit
    override suspend fun deleteMediaById(mediaId: Long) = Unit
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
    override suspend fun persistTreePermission(treeUri: String) = error("unused")
    override suspend fun listSubfolders(treeUri: String) = AppResult.Success(listOf("Rock", "Podcasts"))
    override suspend fun createSubfolder(treeUri: String, relativePath: String) = AppResult.Success(relativePath)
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
