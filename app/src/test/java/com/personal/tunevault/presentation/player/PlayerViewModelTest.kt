package com.personal.tunevault.presentation.player

import androidx.media3.common.Player
import com.personal.tunevault.domain.model.MediaChapter
import com.personal.tunevault.domain.model.MediaItem
import com.personal.tunevault.domain.model.MediaType
import com.personal.tunevault.domain.model.MonitoredRoot
import com.personal.tunevault.domain.model.PlayScope
import com.personal.tunevault.domain.model.PlaybackState
import com.personal.tunevault.domain.model.RepeatMode
import com.personal.tunevault.domain.model.SegmentSource
import com.personal.tunevault.domain.model.SleepTimerOption
import com.personal.tunevault.domain.repository.ChapterRepository
import com.personal.tunevault.domain.repository.MediaRepository
import com.personal.tunevault.domain.service.PlaybackController
import com.personal.tunevault.domain.usecase.tracklist.ExtractOfflineChaptersFromDescriptionUseCase
import com.personal.tunevault.playback.controller.Media3PlayerProvider
import com.personal.tunevault.testing.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlayerViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val podcast = MediaItem(
        id = 10L,
        documentUri = "content://doc/10",
        relativePath = "Podcasts",
        fileName = "ep142.mp4",
        title = "Podcast TI #142",
        mediaType = MediaType.VIDEO,
        durationMs = 3_600_000L,
        fileSizeBytes = 10_000L,
        partialHashHex = "abc",
        rawDescription = """
            00:00 Introdução
            12:30 Mercado Mobile
            38:00 Clean Architecture
        """.trimIndent()
    )

    @Test
    fun `extracts chapters offline edits marks current moment and deletes chapter`() = runTest {
        val playback = FakePlayerPlaybackController(
            PlaybackState(
                currentItem = podcast,
                queue = listOf(podcast),
                currentIndex = 0,
                isPlaying = true,
                positionMs = 1_500_000L, // 25:00
                durationMs = podcast.durationMs
            )
        )
        val mediaRepo = SingleItemMediaRepository(podcast)
        val chapterRepo = InMemoryChapterRepository(playback)
        val viewModel = PlayerViewModel(
            playbackController = playback,
            media3PlayerProvider = FakeMedia3PlayerProvider(),
            chapterRepository = chapterRepo,
            extractOfflineChaptersUseCase = ExtractOfflineChaptersFromDescriptionUseCase(mediaRepo, chapterRepo)
        )
        advanceUntilIdle()

        // Extract offline from cached description
        viewModel.onExtractChaptersFromDescription()
        advanceUntilIdle()

        assertEquals(PlayerBottomTab.CHAPTERS, viewModel.uiState.value.selectedTab)
        assertEquals(3, viewModel.uiState.value.playbackState.chapters.size)
        assertTrue(viewModel.uiState.value.snackbarMessage?.contains("3 tópicos") == true)

        // Mark current moment (25:00)
        viewModel.onOpenMarkCurrentMoment()
        assertEquals("25:00", viewModel.uiState.value.chapterEditor?.timeText)
        viewModel.onChapterEditorTitleChanged("Pausa para café")
        viewModel.onSaveChapter()
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.chapterEditor)
        val chaptersAfterAdd = viewModel.uiState.value.playbackState.chapters
        assertEquals(4, chaptersAfterAdd.size)
        assertEquals("Pausa para café", chaptersAfterAdd[2].title)
        assertEquals(1_500_000L, chaptersAfterAdd[2].startMs)
        // Contiguous boundary recomputed
        assertEquals(1_500_000L, chaptersAfterAdd[1].endMs)

        // Edit chapter
        val toEdit = chaptersAfterAdd[2]
        viewModel.onOpenEditChapter(toEdit)
        viewModel.onChapterEditorTitleChanged("Intervalo")
        viewModel.onSaveChapter()
        advanceUntilIdle()
        assertEquals("Intervalo", viewModel.uiState.value.playbackState.chapters[2].title)

        // Delete chapter
        val toDelete = viewModel.uiState.value.playbackState.chapters[2]
        viewModel.onDeleteChapter(toDelete)
        advanceUntilIdle()
        assertEquals(3, viewModel.uiState.value.playbackState.chapters.size)
    }

    @Test
    fun `updates transport controls speed repeat shuffle and sleep timer`() = runTest {
        val playback = FakePlayerPlaybackController(
            PlaybackState(currentItem = podcast, queue = listOf(podcast), currentIndex = 0, durationMs = 300_000L)
        )
        val mediaRepo = SingleItemMediaRepository(podcast)
        val chapterRepo = InMemoryChapterRepository(playback)
        val viewModel = PlayerViewModel(
            playbackController = playback,
            media3PlayerProvider = FakeMedia3PlayerProvider(),
            chapterRepository = chapterRepo,
            extractOfflineChaptersUseCase = ExtractOfflineChaptersFromDescriptionUseCase(mediaRepo, chapterRepo)
        )
        advanceUntilIdle()

        viewModel.onToggleShuffle()
        viewModel.onCycleRepeatMode()
        viewModel.onSelectPlaybackSpeed(1.5f)
        viewModel.onSelectSleepTimer(SleepTimerOption.Minutes(30))
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.playbackState.shuffleEnabled)
        assertEquals(RepeatMode.ALL, viewModel.uiState.value.playbackState.repeatMode)
        assertEquals(1.5f, viewModel.uiState.value.playbackState.playbackSpeed, 0.001f)
        assertEquals(SleepTimerOption.Minutes(30), viewModel.uiState.value.playbackState.sleepTimer)

        viewModel.onSeekToChapter(MediaChapter(1, podcast.id, "Intro", 45_000L, null, SegmentSource.USER_MANUAL))
        assertEquals(45_000L, playback.lastSeekPositionMs)
        assertNotNull(viewModel.uiState.value.snackbarMessage)
    }
}

private class FakeMedia3PlayerProvider : Media3PlayerProvider {
    private val _player = MutableStateFlow<Player?>(null)
    override val activePlayer: StateFlow<Player?> = _player.asStateFlow()
}

private class FakePlayerPlaybackController(initial: PlaybackState) : PlaybackController {
    private val _state = MutableStateFlow(initial)
    override val state: StateFlow<PlaybackState> = _state.asStateFlow()
    var lastSeekPositionMs: Long = -1L

    fun updateChapters(chapters: List<MediaChapter>) {
        _state.update { it.copy(chapters = chapters) }
    }

    override suspend fun connect() = Unit
    override fun playQueue(items: List<MediaItem>, startIndex: Int, startPositionMs: Long) = Unit
    override fun playPause() = _state.update { it.copy(isPlaying = !it.isPlaying) }
    override fun play() = _state.update { it.copy(isPlaying = true) }
    override fun pause() = _state.update { it.copy(isPlaying = false) }
    override fun seekTo(positionMs: Long) {
        lastSeekPositionMs = positionMs
        _state.update { it.copy(positionMs = positionMs) }
    }
    override fun seekBy(deltaMs: Long) = seekTo(_state.value.positionMs + deltaMs)
    override fun skipToNext() = Unit
    override fun skipToPrevious() = Unit
    override fun skipToQueueIndex(index: Int) = Unit
    override fun setPlaybackSpeed(speed: Float) = _state.update { it.copy(playbackSpeed = speed) }
    override fun setRepeatMode(repeatMode: RepeatMode) = _state.update { it.copy(repeatMode = repeatMode) }
    override fun setShuffleEnabled(enabled: Boolean) = _state.update { it.copy(shuffleEnabled = enabled) }
    override fun setSleepTimer(option: SleepTimerOption) = _state.update { it.copy(sleepTimer = option) }
    override fun enqueueNext(item: MediaItem) = Unit
    override fun enqueueAtEnd(item: MediaItem) = Unit
    override fun removeFromQueue(index: Int) = Unit
    override fun moveQueueItem(fromIndex: Int, toIndex: Int) = Unit
    override fun stopAndClear() = Unit
    override fun release() = Unit
}

private class InMemoryChapterRepository(
    private val playback: FakePlayerPlaybackController
) : ChapterRepository {
    private val chaptersFlow = MutableStateFlow<List<MediaChapter>>(emptyList())
    private var nextId = 1L

    override fun observeChapters(mediaId: Long): Flow<List<MediaChapter>> = chaptersFlow
    override suspend fun getChapters(mediaId: Long): List<MediaChapter> = chaptersFlow.value.filter { it.mediaId == mediaId }

    override suspend fun upsertChapter(chapter: MediaChapter): Long {
        val id = if (chapter.id == 0L) nextId++ else chapter.id
        val updated = chaptersFlow.value.filterNot { it.id == id } + chapter.copy(id = id)
        val sorted = updated.sortedBy { it.startMs }
        chaptersFlow.value = sorted
        playback.updateChapters(sorted)
        return id
    }

    override suspend fun replaceChapters(mediaId: Long, chapters: List<MediaChapter>) {
        val saved = chapters.sortedBy { it.startMs }.mapIndexed { index, ch ->
            ch.copy(id = nextId++, mediaId = mediaId, orderIndex = index)
        }
        chaptersFlow.value = saved
        playback.updateChapters(saved)
    }

    override suspend fun deleteChapter(chapterId: Long) {
        val remaining = chaptersFlow.value.filterNot { it.id == chapterId }
        chaptersFlow.value = remaining
        playback.updateChapters(remaining)
    }

    override suspend fun deleteAllChaptersForMedia(mediaId: Long) {
        chaptersFlow.value = emptyList()
        playback.updateChapters(emptyList())
    }
}

private class SingleItemMediaRepository(private val item: MediaItem) : MediaRepository {
    override fun observeAllMedia(mediaTypeFilter: MediaType?, includeMissing: Boolean): Flow<List<MediaItem>> = emptyFlow()
    override fun observeMediaByFolder(relativePath: String, includeSubfolders: Boolean, mediaTypeFilter: MediaType?): Flow<List<MediaItem>> = emptyFlow()
    override fun observeMediaById(mediaId: Long): Flow<MediaItem?> = emptyFlow()
    override fun searchMedia(query: String, mediaTypeFilter: MediaType?): Flow<List<MediaItem>> = emptyFlow()
    override fun observeDistinctFolderPaths(): Flow<List<String>> = emptyFlow()
    override fun observeMonitoredRoots(): Flow<List<MonitoredRoot>> = emptyFlow()
    override suspend fun getMediaById(mediaId: Long): MediaItem? = if (mediaId == item.id) item else null
    override suspend fun getMediaByDocumentUri(documentUri: String): MediaItem? = null
    override suspend fun getAllMediaSnapshot(includeMissing: Boolean): List<MediaItem> = listOf(item)
    override suspend fun getMediaForScope(scope: PlayScope): List<MediaItem> = listOf(item)
    override suspend fun upsertMedia(item: MediaItem): Long = item.id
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
