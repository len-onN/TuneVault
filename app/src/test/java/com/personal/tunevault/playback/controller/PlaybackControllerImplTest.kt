package com.personal.tunevault.playback.controller

import androidx.media3.common.Player
import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DispatcherProvider
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.LocalMediaMetadata
import com.personal.tunevault.domain.model.MediaChapter
import com.personal.tunevault.domain.model.MediaItem
import com.personal.tunevault.domain.model.MediaType
import com.personal.tunevault.domain.model.MonitoredRoot
import com.personal.tunevault.domain.model.PlayScope
import com.personal.tunevault.domain.model.PlaybackAudioTrack
import com.personal.tunevault.domain.model.RepeatMode
import com.personal.tunevault.domain.model.SafFileEntry
import com.personal.tunevault.domain.model.SegmentSource
import com.personal.tunevault.domain.model.SleepTimerOption
import com.personal.tunevault.domain.model.SubfolderInspection
import com.personal.tunevault.domain.repository.ChapterRepository
import com.personal.tunevault.domain.repository.MediaRepository
import com.personal.tunevault.domain.service.StorageGateway
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackControllerImplTest {

    @Test
    fun `playQueue before connect auto-connects and applies pending speed repeat shuffle`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val fakeAdapter = FakePlaybackPlayerAdapter()
        val mediaRepo = InMemoryPlaybackMediaRepository()
        val chapterRepo = InMemoryChapterRepository()
        val controller = PlaybackControllerImpl(
            connector = object : MediaControllerConnector {
                override suspend fun connect(): PlaybackPlayerAdapter = fakeAdapter
            },
            mediaRepository = mediaRepo,
            chapterRepository = chapterRepo,
            dispatcherProvider = TestDispatcherProvider(dispatcher),
            clockMs = { testScheduler.currentTime }
        )

        val item1 = sampleItem(1L, durationMs = 200_000L)
        val item2 = sampleItem(2L, durationMs = 210_000L)

        controller.setPlaybackSpeed(1.5f)
        controller.setRepeatMode(RepeatMode.ALL)
        controller.setShuffleEnabled(true)
        controller.playQueue(listOf(item1, item2), startIndex = 1, startPositionMs = 5_000L)
        runCurrent()

        val state = controller.state.value
        assertTrue(state.isConnected)
        assertEquals(item2, state.currentItem)
        assertEquals(1, state.currentIndex)
        assertEquals(5_000L, state.positionMs)
        assertEquals(1.5f, state.playbackSpeed)
        assertEquals(RepeatMode.ALL, state.repeatMode)
        assertTrue(state.shuffleEnabled)
        assertTrue(state.isPlaying)

        controller.release()
    }

    @Test
    fun `observes chapters reactively and computes activeChapter as playback position moves`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val fakeAdapter = FakePlaybackPlayerAdapter()
        val mediaRepo = InMemoryPlaybackMediaRepository()
        val chapterRepo = InMemoryChapterRepository()
        val podcast = sampleItem(10L, durationMs = 3_600_000L)
        chapterRepo.setChapters(
            10L,
            listOf(
                MediaChapter(1L, 10L, "Intro", 0L, 600_000L, SegmentSource.YOUTUBE_NATIVE, 0),
                MediaChapter(2L, 10L, "Clean Architecture", 600_000L, 1_800_000L, SegmentSource.YOUTUBE_NATIVE, 1),
                MediaChapter(3L, 10L, "Q&A", 1_800_000L, null, SegmentSource.YOUTUBE_NATIVE, 2)
            )
        )

        val controller = PlaybackControllerImpl(
            connector = object : MediaControllerConnector {
                override suspend fun connect(): PlaybackPlayerAdapter = fakeAdapter
            },
            mediaRepository = mediaRepo,
            chapterRepository = chapterRepo,
            dispatcherProvider = TestDispatcherProvider(dispatcher),
            clockMs = { testScheduler.currentTime }
        )

        controller.connect()
        controller.playQueue(listOf(podcast), startIndex = 0, startPositionMs = 10_000L)
        runCurrent()

        assertEquals(3, controller.state.value.chapters.size)
        assertEquals("Intro", controller.state.value.activeChapter?.title)

        controller.seekTo(750_000L)
        runCurrent()
        assertEquals("Clean Architecture", controller.state.value.activeChapter?.title)

        // Adding a new manual bookmark updates state reactively.
        chapterRepo.setChapters(
            10L,
            listOf(
                MediaChapter(1L, 10L, "Intro", 0L, 600_000L, SegmentSource.YOUTUBE_NATIVE, 0),
                MediaChapter(2L, 10L, "Clean Architecture", 600_000L, 700_000L, SegmentSource.YOUTUBE_NATIVE, 1),
                MediaChapter(4L, 10L, "Media3 Deep Dive", 700_000L, 1_800_000L, SegmentSource.USER_MANUAL, 2),
                MediaChapter(3L, 10L, "Q&A", 1_800_000L, null, SegmentSource.YOUTUBE_NATIVE, 3)
            )
        )
        runCurrent()
        assertEquals("Media3 Deep Dive", controller.state.value.activeChapter?.title)

        controller.release()
    }

    @Test
    fun `persists lastPlayedPositionMs periodically for long media and resets to 0 on auto-completion`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val fakeAdapter = FakePlaybackPlayerAdapter()
        val mediaRepo = InMemoryPlaybackMediaRepository()
        val chapterRepo = InMemoryChapterRepository()
        val longPodcast = sampleItem(20L, durationMs = 2_400_000L)
        val nextTrack = sampleItem(21L, durationMs = 180_000L)

        val controller = PlaybackControllerImpl(
            connector = object : MediaControllerConnector {
                override suspend fun connect(): PlaybackPlayerAdapter = fakeAdapter
            },
            mediaRepository = mediaRepo,
            chapterRepository = chapterRepo,
            dispatcherProvider = TestDispatcherProvider(dispatcher),
            clockMs = { testScheduler.currentTime }
        )

        controller.connect()
        controller.playQueue(listOf(longPodcast, nextTrack), startIndex = 0, startPositionMs = 0L)
        runCurrent()

        // Advance playback position and virtual clock past 10s periodic persist interval.
        fakeAdapter.currentPositionMs = 45_000L
        advanceTimeBy(10_500L)
        runCurrent()

        assertEquals(45_000L, mediaRepo.savedPositions[20L])

        // Auto transition to next track resets previous long item's saved position to 0.
        fakeAdapter.simulateAutoTransitionTo(1)
        runCurrent()
        assertEquals(0L, mediaRepo.savedPositions[20L])

        // Short track (< 10 min) should NOT persist lastPlayedPositionMs.
        fakeAdapter.currentPositionMs = 90_000L
        controller.pause()
        runCurrent()
        assertNull(mediaRepo.savedPositions[21L])

        controller.release()
    }

    @Test
    fun `sleep timer Minutes pauses after duration and EndOfTrack pauses on auto transition`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val fakeAdapter = FakePlaybackPlayerAdapter()
        val mediaRepo = InMemoryPlaybackMediaRepository()
        val chapterRepo = InMemoryChapterRepository()
        val track1 = sampleItem(30L, durationMs = 200_000L)
        val track2 = sampleItem(31L, durationMs = 200_000L)

        val controller = PlaybackControllerImpl(
            connector = object : MediaControllerConnector {
                override suspend fun connect(): PlaybackPlayerAdapter = fakeAdapter
            },
            mediaRepository = mediaRepo,
            chapterRepository = chapterRepo,
            dispatcherProvider = TestDispatcherProvider(dispatcher),
            clockMs = { testScheduler.currentTime }
        )

        controller.connect()
        controller.playQueue(listOf(track1, track2))
        runCurrent()
        assertTrue(controller.state.value.isPlaying)

        // Minutes timer (1 min)
        controller.setSleepTimer(SleepTimerOption.Minutes(1))
        assertEquals(SleepTimerOption.Minutes(1), controller.state.value.sleepTimer)
        advanceTimeBy(59_000L)
        runCurrent()
        assertTrue(controller.state.value.isPlaying)

        advanceTimeBy(1_500L)
        runCurrent()
        assertFalse(controller.state.value.isPlaying)
        assertEquals(SleepTimerOption.Off, controller.state.value.sleepTimer)

        // EndOfTrack timer
        controller.play()
        controller.setSleepTimer(SleepTimerOption.EndOfTrack)
        runCurrent()
        assertTrue(controller.state.value.isPlaying)

        fakeAdapter.simulateAutoTransitionTo(1)
        runCurrent()
        assertFalse(controller.state.value.isPlaying)
        assertEquals(SleepTimerOption.Off, controller.state.value.sleepTimer)
        assertEquals(0L, controller.state.value.positionMs)

        controller.release()
    }

    @Test
    fun `queue operations enqueueNext enqueueAtEnd move remove and stopAndClear work cleanly`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val fakeAdapter = FakePlaybackPlayerAdapter()
        val mediaRepo = InMemoryPlaybackMediaRepository()
        val chapterRepo = InMemoryChapterRepository()
        val t1 = sampleItem(1L)
        val t2 = sampleItem(2L)
        val t3 = sampleItem(3L)
        val t4 = sampleItem(4L)

        val controller = PlaybackControllerImpl(
            connector = object : MediaControllerConnector {
                override suspend fun connect(): PlaybackPlayerAdapter = fakeAdapter
            },
            mediaRepository = mediaRepo,
            chapterRepository = chapterRepo,
            dispatcherProvider = TestDispatcherProvider(dispatcher),
            clockMs = { testScheduler.currentTime }
        )

        controller.connect()
        controller.playQueue(listOf(t1, t2), startIndex = 0)
        runCurrent()

        controller.enqueueNext(t3)
        controller.enqueueAtEnd(t4)
        assertEquals(listOf(1L, 3L, 2L, 4L), controller.state.value.queue.map { it.id })

        controller.moveQueueItem(fromIndex = 3, toIndex = 1)
        assertEquals(listOf(1L, 4L, 3L, 2L), controller.state.value.queue.map { it.id })

        controller.removeFromQueue(2)
        assertEquals(listOf(1L, 4L, 2L), controller.state.value.queue.map { it.id })

        controller.setPlaybackSpeed(4.0f)
        assertEquals(2.0f, controller.state.value.playbackSpeed)

        controller.stopAndClear()
        assertTrue(controller.state.value.queue.isEmpty())
        assertNull(controller.state.value.currentItem)
        assertEquals(-1, controller.state.value.currentIndex)

        controller.release()
    }

    @Test
    fun `connect hydrates already-queued items from MediaRepository on service reconnect`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val existingItem = sampleItem(77L, durationMs = 240_000L)
        val fakeAdapter = FakePlaybackPlayerAdapter().apply {
            preloadQueueIds(listOf(77L), startIndex = 0, positionMs = 15_000L, playing = false)
        }
        val mediaRepo = InMemoryPlaybackMediaRepository(items = mapOf(77L to existingItem))
        val chapterRepo = InMemoryChapterRepository()

        val controller = PlaybackControllerImpl(
            connector = object : MediaControllerConnector {
                override suspend fun connect(): PlaybackPlayerAdapter = fakeAdapter
            },
            mediaRepository = mediaRepo,
            chapterRepository = chapterRepo,
            dispatcherProvider = TestDispatcherProvider(dispatcher),
            clockMs = { testScheduler.currentTime }
        )

        controller.connect()
        runCurrent()

        assertEquals(existingItem, controller.state.value.currentItem)
        assertEquals(listOf(existingItem), controller.state.value.queue)
        assertEquals(15_000L, controller.state.value.positionMs)

        controller.release()
    }

    private fun sampleItem(
        id: Long,
        durationMs: Long = 200_000L,
        mediaType: MediaType = MediaType.AUDIO
    ) = MediaItem(
        id = id,
        documentUri = "content://tunevault/$id",
        relativePath = "",
        fileName = "track_$id.m4a",
        title = "Track $id",
        mediaType = mediaType,
        durationMs = durationMs,
        fileSizeBytes = 1024L,
        partialHashHex = "hash_$id"
    )

    @Test
    fun `lazily probes audio quality once for AUDIO items missing telemetry and skips VIDEO`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val fakeAdapter = FakePlaybackPlayerAdapter()
        val mediaRepo = InMemoryPlaybackMediaRepository()
        val chapterRepo = InMemoryChapterRepository()
        val extractedUris = mutableListOf<String>()
        val fakeStorage = object : StorageGateway {
            override suspend fun persistTreePermission(treeUri: String): AppResult<MonitoredRoot, DomainError> = error("unused")
            override suspend fun listSubfolders(treeUri: String): AppResult<List<String>, DomainError> = error("unused")
            override suspend fun createSubfolder(treeUri: String, relativePath: String): AppResult<String, DomainError> = error("unused")
            override suspend fun inspectSubfolder(treeUri: String, relativePath: String): AppResult<SubfolderInspection, DomainError> = error("unused")
            override suspend fun renameSubfolder(treeUri: String, oldRelativePath: String, newFolderName: String): AppResult<String, DomainError> = error("unused")
            override suspend fun deleteSubfolder(treeUri: String, relativePath: String, moveContentsToParent: Boolean): AppResult<Unit, DomainError> = error("unused")
            override suspend fun listSupportedFiles(treeUri: String): AppResult<List<SafFileEntry>, DomainError> = error("unused")
            override suspend fun copyLocalFileToSaf(localFilePath: String, treeUri: String, relativePath: String, targetFileName: String, mimeType: String): AppResult<SafFileEntry, DomainError> = error("unused")
            override suspend fun copySafFileToLocal(documentUri: String, localDestPath: String): AppResult<String, DomainError> = error("unused")
            override suspend fun deleteDocument(documentUri: String): AppResult<Unit, DomainError> = error("unused")
            override suspend fun computeFastContentHash(documentUri: String, fileSizeBytes: Long): AppResult<String, DomainError> = error("unused")
            override suspend fun extractLocalMetadata(documentUri: String): AppResult<LocalMediaMetadata, DomainError> {
                extractedUris += documentUri
                return AppResult.Success(LocalMediaMetadata(null, null, null, null, 180_000L, "OPUS", 156))
            }
        }

        val controller = PlaybackControllerImpl(
            connector = object : MediaControllerConnector {
                override suspend fun connect(): PlaybackPlayerAdapter = fakeAdapter
            },
            mediaRepository = mediaRepo,
            chapterRepository = chapterRepo,
            dispatcherProvider = TestDispatcherProvider(dispatcher),
            clockMs = { testScheduler.currentTime },
            storageGateway = fakeStorage
        )

        val audioItem = sampleItem(101L, durationMs = 180_000L, mediaType = MediaType.AUDIO)
        val videoItem = sampleItem(102L, durationMs = 180_000L, mediaType = MediaType.VIDEO)

        controller.connect()
        controller.playQueue(listOf(audioItem, videoItem), startIndex = 0, startPositionMs = 0L)
        runCurrent()

        assertEquals(listOf("content://tunevault/101"), extractedUris)
        assertEquals("OPUS" to 156, mediaRepo.savedQualities[101L])
        assertEquals("OPUS", controller.state.value.currentItem?.audioCodec)
        assertEquals(156, controller.state.value.currentItem?.audioBitrateKbps)

        // Switching to VIDEO must not probe; switching back to AUDIO must not re-probe
        controller.skipToNext()
        runCurrent()
        controller.skipToPrevious()
        runCurrent()
        assertEquals(listOf("content://tunevault/101"), extractedUris)

        controller.release()
    }

    @Test
    fun `dual audio video switches live preserving positionMs resets on single-track transition and clears on stop`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val fakeAdapter = FakePlaybackPlayerAdapter()
        val mediaRepo = InMemoryPlaybackMediaRepository()
        val chapterRepo = InMemoryChapterRepository()
        val dualAudioVideo = sampleItem(201L, durationMs = 1_200_000L, mediaType = MediaType.VIDEO)
        val singleTrackAudio = sampleItem(202L, durationMs = 240_000L, mediaType = MediaType.AUDIO)

        fakeAdapter.setAudioTracksForMedia(
            201L,
            listOf(
                PlaybackAudioTrack(
                    id = "g0_t0",
                    label = "Inglês (Padrão)",
                    shortBadge = "EN",
                    languageCode = "en",
                    codec = "AAC",
                    channelCount = 2,
                    bitrateKbps = 128,
                    isSelected = true,
                    isDefault = true
                ),
                PlaybackAudioTrack(
                    id = "g1_t0",
                    label = "Português (Brasil)",
                    shortBadge = "PT-BR",
                    languageCode = "pt-BR",
                    codec = "AAC",
                    channelCount = 2,
                    bitrateKbps = 128,
                    isSelected = false,
                    isDefault = false
                )
            )
        )
        fakeAdapter.setAudioTracksForMedia(
            202L,
            listOf(
                PlaybackAudioTrack(
                    id = "g0_t0",
                    label = "Português",
                    shortBadge = "PT",
                    languageCode = "pt",
                    codec = "OPUS",
                    channelCount = 2,
                    bitrateKbps = 160,
                    isSelected = true,
                    isDefault = true
                )
            )
        )

        val controller = PlaybackControllerImpl(
            connector = object : MediaControllerConnector {
                override suspend fun connect(): PlaybackPlayerAdapter = fakeAdapter
            },
            mediaRepository = mediaRepo,
            chapterRepository = chapterRepo,
            dispatcherProvider = TestDispatcherProvider(dispatcher),
            clockMs = { testScheduler.currentTime }
        )

        controller.connect()
        controller.playQueue(listOf(dualAudioVideo, singleTrackAudio), startIndex = 0, startPositionMs = 123_456L)
        runCurrent()

        val initial = controller.state.value
        assertTrue(initial.hasMultipleAudioTracks)
        assertEquals(2, initial.audioTracks.size)
        assertEquals("g0_t0", initial.activeAudioTrack?.id)
        assertEquals(123_456L, initial.positionMs)

        // Live switch preserves exact playback position (no reset to 0ms)
        controller.selectAudioTrack("g1_t0")
        runCurrent()

        val switched = controller.state.value
        assertEquals("g1_t0", switched.activeAudioTrack?.id)
        assertEquals("Português (Brasil)", switched.activeAudioTrack?.label)
        assertEquals(123_456L, switched.positionMs)

        // Unknown trackId is safely ignored
        controller.selectAudioTrack("g9_t0")
        runCurrent()
        assertEquals("g1_t0", controller.state.value.activeAudioTrack?.id)
        assertEquals(123_456L, controller.state.value.positionMs)

        // Transitioning to a single-track item clears multi-audio state
        controller.skipToNext()
        runCurrent()

        val nextState = controller.state.value
        assertEquals(1, nextState.audioTracks.size)
        assertFalse(nextState.hasMultipleAudioTracks)
        assertEquals("PT", nextState.activeAudioTrack?.shortBadge)

        // stopAndClear wipes audioTracks completely
        controller.stopAndClear()
        runCurrent()

        val cleared = controller.state.value
        assertTrue(cleared.audioTracks.isEmpty())
        assertFalse(cleared.hasMultipleAudioTracks)
        assertNull(cleared.activeAudioTrack)

        controller.release()
    }

    @Test
    fun `parseAudioTrackId validates strict gGroup_tTrack syntax`() {
        assertEquals(0 to 0, Media3PlaybackPlayerAdapter.parseAudioTrackId("g0_t0"))
        assertEquals(2 to 1, Media3PlaybackPlayerAdapter.parseAudioTrackId("g2_t1"))
        assertNull(Media3PlaybackPlayerAdapter.parseAudioTrackId("invalid"))
        assertNull(Media3PlaybackPlayerAdapter.parseAudioTrackId("g-1_t0"))
        assertNull(Media3PlaybackPlayerAdapter.parseAudioTrackId("g0_t"))
        assertNull(Media3PlaybackPlayerAdapter.parseAudioTrackId("g0_t0_extra"))
    }
}

private class TestDispatcherProvider(
    private val testDispatcher: CoroutineDispatcher
) : DispatcherProvider {
    override val main: CoroutineDispatcher = testDispatcher
    override val io: CoroutineDispatcher = testDispatcher
    override val default: CoroutineDispatcher = testDispatcher
    override val unconfined: CoroutineDispatcher = testDispatcher
}

private class FakePlaybackPlayerAdapter : PlaybackPlayerAdapter {
    private val queue = mutableListOf<Long>()
    private val durationsById = mutableMapOf<Long, Long>()
    private val audioTracksById = mutableMapOf<Long, List<PlaybackAudioTrack>>()
    private var listener: PlaybackPlayerAdapter.Listener? = null

    override val media3Player: Player? = null
    override var isPlaying: Boolean = false
    override var isBuffering: Boolean = false
    override var isEnded: Boolean = false
    override var currentIndex: Int = -1
    override val queueMediaIds: List<Long> get() = queue.toList()
    override var currentPositionMs: Long = 0L
    override var durationMs: Long = 0L
    private var _playbackSpeed: Float = 1.0f
    private var _repeatMode: RepeatMode = RepeatMode.OFF
    private var _shuffleEnabled: Boolean = false

    override val playbackSpeed: Float get() = _playbackSpeed
    override val repeatMode: RepeatMode get() = _repeatMode
    override val shuffleEnabled: Boolean get() = _shuffleEnabled
    override val audioTracks: List<PlaybackAudioTrack>
        get() = queue.getOrNull(currentIndex)?.let { audioTracksById[it] }.orEmpty()

    fun setAudioTracksForMedia(mediaId: Long, tracks: List<PlaybackAudioTrack>) {
        audioTracksById[mediaId] = tracks
    }

    fun preloadQueueIds(ids: List<Long>, startIndex: Int, positionMs: Long, playing: Boolean) {
        queue.clear()
        queue.addAll(ids)
        currentIndex = startIndex
        currentPositionMs = positionMs
        isPlaying = playing
    }

    fun simulateAutoTransitionTo(newIndex: Int) {
        currentIndex = newIndex
        currentPositionMs = 0L
        durationMs = queue.getOrNull(newIndex)?.let { durationsById[it] } ?: 0L
        listener?.onMediaItemTransition(newIndex, isAutoTransition = true)
    }

    override fun setListener(listener: PlaybackPlayerAdapter.Listener?) {
        this.listener = listener
    }

    override fun setQueue(items: List<MediaItem>, startIndex: Int, startPositionMs: Long) {
        queue.clear()
        items.forEach { durationsById[it.id] = it.durationMs }
        queue.addAll(items.map { it.id })
        currentIndex = startIndex
        currentPositionMs = startPositionMs
        durationMs = items[startIndex].durationMs
        isEnded = false
        isPlaying = true
        listener?.onIsPlayingChanged(true)
        listener?.onSnapshotChanged()
    }

    override fun play() {
        if (queue.isEmpty()) return
        isEnded = false
        isPlaying = true
        listener?.onIsPlayingChanged(true)
    }

    override fun pause() {
        isPlaying = false
        listener?.onIsPlayingChanged(false)
    }

    override fun seekTo(positionMs: Long) {
        currentPositionMs = positionMs.coerceAtLeast(0L)
        listener?.onSnapshotChanged()
    }

    override fun seekToIndex(index: Int, positionMs: Long) {
        if (index !in queue.indices) return
        currentIndex = index
        currentPositionMs = positionMs
        durationMs = queue.getOrNull(index)?.let { durationsById[it] } ?: 0L
        isPlaying = true
        listener?.onMediaItemTransition(index, isAutoTransition = false)
        listener?.onIsPlayingChanged(true)
    }

    override fun skipToNext() {
        if (currentIndex + 1 < queue.size) {
            currentIndex++
            currentPositionMs = 0L
            durationMs = queue.getOrNull(currentIndex)?.let { durationsById[it] } ?: 0L
            listener?.onMediaItemTransition(currentIndex, isAutoTransition = false)
        }
    }

    override fun skipToPrevious() {
        if (currentIndex > 0) {
            currentIndex--
            currentPositionMs = 0L
            durationMs = queue.getOrNull(currentIndex)?.let { durationsById[it] } ?: 0L
            listener?.onMediaItemTransition(currentIndex, isAutoTransition = false)
        }
    }

    override fun setPlaybackSpeed(speed: Float) {
        _playbackSpeed = speed
        listener?.onSnapshotChanged()
    }

    override fun setRepeatMode(repeatMode: RepeatMode) {
        _repeatMode = repeatMode
        listener?.onSnapshotChanged()
    }

    override fun setShuffleEnabled(enabled: Boolean) {
        _shuffleEnabled = enabled
        listener?.onSnapshotChanged()
    }

    override fun selectAudioTrack(trackId: String) {
        val currentMediaId = queue.getOrNull(currentIndex) ?: return
        val existing = audioTracksById[currentMediaId].orEmpty()
        if (existing.none { it.id == trackId }) return
        audioTracksById[currentMediaId] = existing.map { track ->
            track.copy(isSelected = track.id == trackId)
        }
        listener?.onSnapshotChanged()
    }

    override fun addItemAt(index: Int, item: MediaItem) {
        queue.add(index.coerceIn(0, queue.size), item.id)
        if (currentIndex == -1) currentIndex = 0
        listener?.onSnapshotChanged()
    }

    override fun addItemAtEnd(item: MediaItem) {
        queue.add(item.id)
        if (currentIndex == -1) currentIndex = 0
        listener?.onSnapshotChanged()
    }

    override fun removeItemAt(index: Int) {
        if (index !in queue.indices) return
        queue.removeAt(index)
        if (queue.isEmpty()) {
            currentIndex = -1
            isPlaying = false
        } else if (currentIndex >= queue.size) {
            currentIndex = queue.lastIndex
        }
        listener?.onSnapshotChanged()
    }

    override fun moveItem(fromIndex: Int, toIndex: Int) {
        val moved = queue.removeAt(fromIndex)
        queue.add(toIndex, moved)
        listener?.onSnapshotChanged()
    }

    override fun stopAndClear() {
        queue.clear()
        currentIndex = -1
        currentPositionMs = 0L
        durationMs = 0L
        isPlaying = false
        listener?.onSnapshotChanged()
    }

    override fun release() {
        listener = null
        isPlaying = false
    }
}

private class InMemoryPlaybackMediaRepository(
    private val items: Map<Long, MediaItem> = emptyMap()
) : MediaRepository {
    val savedPositions = mutableMapOf<Long, Long>()
    val savedQualities = mutableMapOf<Long, Pair<String?, Int?>>()

    override suspend fun getMediaById(mediaId: Long): MediaItem? = items[mediaId]

    override suspend fun updateLastPlayedPosition(mediaId: Long, positionMs: Long) {
        savedPositions[mediaId] = positionMs
    }

    override suspend fun updateAudioQuality(mediaId: Long, audioCodec: String?, audioBitrateKbps: Int?) {
        savedQualities[mediaId] = audioCodec to audioBitrateKbps
    }

    override fun observeAllMedia(mediaTypeFilter: MediaType?, includeMissing: Boolean): Flow<List<MediaItem>> = emptyFlow()
    override fun observeMediaByFolder(relativePath: String, includeSubfolders: Boolean, mediaTypeFilter: MediaType?): Flow<List<MediaItem>> = emptyFlow()
    override fun observeMediaById(mediaId: Long): Flow<MediaItem?> = emptyFlow()
    override fun searchMedia(query: String, mediaTypeFilter: MediaType?): Flow<List<MediaItem>> = emptyFlow()
    override fun observeDistinctFolderPaths(): Flow<List<String>> = emptyFlow()
    override fun observeMonitoredRoots(): Flow<List<MonitoredRoot>> = emptyFlow()
    override suspend fun getMediaByDocumentUri(documentUri: String): MediaItem? = null
    override suspend fun getAllMediaSnapshot(includeMissing: Boolean): List<MediaItem> = items.values.toList()
    override suspend fun getMediaForScope(scope: PlayScope): List<MediaItem> = emptyList()
    override suspend fun upsertMedia(item: MediaItem): Long = item.id
    override suspend fun upsertAllMedia(items: List<MediaItem>): List<Long> = emptyList()
    override suspend fun updateMediaLocation(mediaId: Long, documentUri: String, relativePath: String, fileName: String, isMissing: Boolean) = Unit
    override suspend fun updateRelativePathPrefix(oldPrefix: String, newPrefix: String): Int = 0
    override suspend fun markMissing(mediaIds: List<Long>, isMissing: Boolean) = Unit
    override suspend fun updateRawDescription(mediaId: Long, rawDescription: String?) = Unit
    override suspend fun deleteMediaById(mediaId: Long) = Unit
    override suspend fun deleteMediaByFolderPrefix(relativePathPrefix: String): Int = 0
    override suspend fun deleteMissingMedia(): Int = 0
    override suspend fun getMonitoredRootsSnapshot(): List<MonitoredRoot> = emptyList()
    override suspend fun upsertMonitoredRoot(root: MonitoredRoot): Long = 0L
    override suspend fun deleteMonitoredRoot(rootId: Long) = Unit
    override suspend fun setPrimaryRoot(rootId: Long) = Unit
}

private class InMemoryChapterRepository : ChapterRepository {
    private val chaptersByMediaId = MutableStateFlow<Map<Long, List<MediaChapter>>>(emptyMap())

    fun setChapters(mediaId: Long, chapters: List<MediaChapter>) {
        chaptersByMediaId.value = chaptersByMediaId.value + (mediaId to chapters)
    }

    override fun observeChapters(mediaId: Long): Flow<List<MediaChapter>> =
        chaptersByMediaId.map { it[mediaId].orEmpty() }

    override suspend fun getChapters(mediaId: Long): List<MediaChapter> =
        chaptersByMediaId.value[mediaId].orEmpty()

    override suspend fun upsertChapter(chapter: MediaChapter): Long = chapter.id
    override suspend fun replaceChapters(mediaId: Long, chapters: List<MediaChapter>) = setChapters(mediaId, chapters)
    override suspend fun deleteChapter(chapterId: Long) = Unit
    override suspend fun deleteAllChaptersForMedia(mediaId: Long) = setChapters(mediaId, emptyList())
}
