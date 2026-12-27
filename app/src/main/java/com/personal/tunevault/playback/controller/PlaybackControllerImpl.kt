package com.personal.tunevault.playback.controller

import androidx.media3.common.Player
import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DispatcherProvider
import com.personal.tunevault.domain.model.MediaItem
import com.personal.tunevault.domain.model.MediaType
import com.personal.tunevault.domain.model.PlaybackState
import com.personal.tunevault.domain.model.RepeatMode
import com.personal.tunevault.domain.model.SleepTimerOption
import com.personal.tunevault.domain.repository.ChapterRepository
import com.personal.tunevault.domain.repository.MediaRepository
import com.personal.tunevault.domain.service.PlaybackController
import com.personal.tunevault.domain.service.StorageGateway
import com.personal.tunevault.domain.usecase.storage.AuditLibraryAudioQualityUseCase
import com.personal.tunevault.domain.util.AudioQualityClassifier
import com.personal.tunevault.domain.util.PlaybackResumePolicy
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Concrete [PlaybackController] backed by Media3 `MediaController` connected to `PlaybackService`.
 *
 * Responsibilities:
 * - Exposes reactive [PlaybackState] including current queue, chapters, and active chapter.
 * - Exposes [activePlayer] via [Media3PlayerProvider] for Compose `PlayerView` video attachment.
 * - Manages sleep timer (`Off`, `Minutes`, `EndOfTrack`), playback speed clamping (`0.5x..2.0x`),
 *   repeat, shuffle, and dynamic queue edits.
 * - Periodically persists `lastPlayedPositionMs` for long media (`> 10 min`) and resets to `0` on
 *   natural completion (RN-E03).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class PlaybackControllerImpl(
    private val connector: MediaControllerConnector,
    private val mediaRepository: MediaRepository,
    private val chapterRepository: ChapterRepository,
    private val dispatcherProvider: DispatcherProvider,
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val storageGateway: StorageGateway? = null
) : PlaybackController, Media3PlayerProvider {

    @Inject
    constructor(
        connector: MediaControllerConnector,
        mediaRepository: MediaRepository,
        chapterRepository: ChapterRepository,
        storageGateway: StorageGateway,
        dispatcherProvider: DispatcherProvider
    ) : this(
        connector = connector,
        mediaRepository = mediaRepository,
        chapterRepository = chapterRepository,
        dispatcherProvider = dispatcherProvider,
        clockMs = System::currentTimeMillis,
        storageGateway = storageGateway
    )

    private val scope = CoroutineScope(SupervisorJob() + dispatcherProvider.main)
    private val connectMutex = Mutex()

    private val _state = MutableStateFlow(PlaybackState())
    override val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private val _activePlayer = MutableStateFlow<Player?>(null)
    override val activePlayer: StateFlow<Player?> = _activePlayer.asStateFlow()

    private val currentMediaIdFlow = MutableStateFlow<Long?>(null)
    private val itemsById = ConcurrentHashMap<Long, MediaItem>()
    private val probedMediaIds: MutableSet<Long> = ConcurrentHashMap.newKeySet()

    @Volatile
    private var adapter: PlaybackPlayerAdapter? = null

    private var positionTickerJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var pendingQueueCommand: PendingQueueCommand? = null
    private var pendingShuffle: Boolean? = null
    private var pendingRepeat: RepeatMode? = null
    private var pendingSpeed: Float? = null

    private var trackedItem: MediaItem? = null
    private var trackedPositionMs: Long = 0L
    private var trackedDurationMs: Long = 0L
    private var lastPersistTimestampMs: Long = 0L

    private val adapterListener = object : PlaybackPlayerAdapter.Listener {
        override fun onSnapshotChanged() {
            syncStateFromAdapter()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) {
                startPositionTicker()
            } else {
                stopPositionTicker()
                persistTrackedPosition(reachedNaturalEnd = false)
            }
            syncStateFromAdapter()
        }

        override fun onMediaItemTransition(newIndex: Int, isAutoTransition: Boolean) {
            persistTrackedPosition(
                reachedNaturalEnd = isAutoTransition,
                useAdapterPosition = false
            )

            if (isAutoTransition && _state.value.sleepTimer is SleepTimerOption.EndOfTrack) {
                cancelSleepTimerState()
                adapter?.pause()
                adapter?.seekTo(0L)
            }

            syncStateFromAdapter()
        }

        override fun onPlaybackEnded() {
            stopPositionTicker()
            persistTrackedPosition(reachedNaturalEnd = true)
            if (_state.value.sleepTimer is SleepTimerOption.EndOfTrack) {
                cancelSleepTimerState()
            }
            syncStateFromAdapter()
        }
    }

    init {
        currentMediaIdFlow
            .flatMapLatest { mediaId ->
                if (mediaId == null || mediaId <= 0L) {
                    flowOf(emptyList())
                } else {
                    flow {
                        emit(emptyList())
                        emitAll(chapterRepository.observeChapters(mediaId))
                    }
                }
            }
            .onEach { chapters ->
                _state.update { it.copy(chapters = chapters) }
            }
            .launchIn(scope)
    }

    override suspend fun connect() {
        connectMutex.withLock {
            if (adapter != null) return
            val connected = withContext(dispatcherProvider.main) {
                connector.connect()
            }
            adapter = connected
            connected.setListener(adapterListener)
            _activePlayer.value = connected.media3Player
            _state.update { it.copy(isConnected = true) }

            applyPendingPreferences(connected)

            val pending = pendingQueueCommand
            pendingQueueCommand = null
            if (pending != null) {
                executePlayQueue(connected, pending.items, pending.startIndex, pending.startPositionMs)
            } else {
                hydrateMissingItemsFromRepository(connected.queueMediaIds)
                syncStateFromAdapter()
                if (connected.isPlaying) {
                    startPositionTicker()
                }
            }
        }
    }

    override fun playQueue(
        items: List<MediaItem>,
        startIndex: Int,
        startPositionMs: Long
    ) {
        if (items.isEmpty()) {
            stopAndClear()
            return
        }

        items.forEach { itemsById[it.id] = it }

        val currentAdapter = adapter
        if (currentAdapter == null) {
            pendingQueueCommand = PendingQueueCommand(
                items = items,
                startIndex = startIndex,
                startPositionMs = startPositionMs
            )
            scope.launch { connect() }
            return
        }

        executePlayQueue(currentAdapter, items, startIndex, startPositionMs)
    }

    override fun playPause() {
        val currentAdapter = adapter ?: return
        if (currentAdapter.isPlaying) {
            pause()
        } else {
            play()
        }
    }

    override fun play() {
        adapter?.play()
    }

    override fun pause() {
        persistTrackedPosition(reachedNaturalEnd = false)
        adapter?.pause()
    }

    override fun seekTo(positionMs: Long) {
        val currentAdapter = adapter ?: return
        val maxDuration = currentAdapter.durationMs.takeIf { it > 0L }
            ?: _state.value.durationMs
        val clamped = if (maxDuration > 0L) {
            positionMs.coerceIn(0L, maxDuration)
        } else {
            positionMs.coerceAtLeast(0L)
        }
        currentAdapter.seekTo(clamped)
        trackedPositionMs = clamped
        _state.update { it.copy(positionMs = clamped) }
        persistTrackedPosition(reachedNaturalEnd = false)
    }

    override fun seekBy(deltaMs: Long) {
        val currentPosition = adapter?.currentPositionMs ?: _state.value.positionMs
        seekTo(currentPosition + deltaMs)
    }

    override fun skipToNext() {
        persistTrackedPosition(reachedNaturalEnd = false)
        adapter?.skipToNext()
    }

    override fun skipToPrevious() {
        persistTrackedPosition(reachedNaturalEnd = false)
        adapter?.skipToPrevious()
    }

    override fun skipToQueueIndex(index: Int) {
        val currentAdapter = adapter ?: return
        val queueSize = currentAdapter.queueMediaIds.size
        if (index !in 0 until queueSize) return
        persistTrackedPosition(reachedNaturalEnd = false)
        currentAdapter.seekToIndex(index, 0L)
    }

    override fun setPlaybackSpeed(speed: Float) {
        val clamped = PlaybackResumePolicy.clampPlaybackSpeed(speed)
        pendingSpeed = clamped
        adapter?.setPlaybackSpeed(clamped)
        _state.update { it.copy(playbackSpeed = clamped) }
    }

    override fun setRepeatMode(repeatMode: RepeatMode) {
        pendingRepeat = repeatMode
        adapter?.setRepeatMode(repeatMode)
        _state.update { it.copy(repeatMode = repeatMode) }
    }

    override fun setShuffleEnabled(enabled: Boolean) {
        pendingShuffle = enabled
        adapter?.setShuffleEnabled(enabled)
        _state.update { it.copy(shuffleEnabled = enabled) }
    }

    override fun setSleepTimer(option: SleepTimerOption) {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        _state.update { it.copy(sleepTimer = option) }

        if (option is SleepTimerOption.Minutes) {
            val delayMs = option.minutes.toLong() * 60_000L
            sleepTimerJob = scope.launch {
                delay(delayMs)
                persistTrackedPosition(reachedNaturalEnd = false)
                adapter?.pause()
                _state.update { it.copy(sleepTimer = SleepTimerOption.Off) }
                sleepTimerJob = null
            }
        }
    }

    override fun selectAudioTrack(trackId: String) {
        val currentAdapter = adapter ?: return
        currentAdapter.selectAudioTrack(trackId)
        syncStateFromAdapter()
    }

    override fun enqueueNext(item: MediaItem) {
        itemsById[item.id] = item
        val currentAdapter = adapter ?: return
        val insertIndex = if (currentAdapter.queueMediaIds.isEmpty()) {
            0
        } else {
            (currentAdapter.currentIndex + 1).coerceIn(0, currentAdapter.queueMediaIds.size)
        }
        currentAdapter.addItemAt(insertIndex, item)
        syncStateFromAdapter()
    }

    override fun enqueueAtEnd(item: MediaItem) {
        itemsById[item.id] = item
        val currentAdapter = adapter ?: return
        currentAdapter.addItemAtEnd(item)
        syncStateFromAdapter()
    }

    override fun removeFromQueue(index: Int) {
        val currentAdapter = adapter ?: return
        if (index !in currentAdapter.queueMediaIds.indices) return
        if (index == currentAdapter.currentIndex) {
            persistTrackedPosition(reachedNaturalEnd = false)
        }
        currentAdapter.removeItemAt(index)
        syncStateFromAdapter()
    }

    override fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        val currentAdapter = adapter ?: return
        val indices = currentAdapter.queueMediaIds.indices
        if (fromIndex !in indices || toIndex !in indices || fromIndex == toIndex) return
        currentAdapter.moveItem(fromIndex, toIndex)
        syncStateFromAdapter()
    }

    override fun stopAndClear() {
        persistTrackedPosition(reachedNaturalEnd = false)
        stopPositionTicker()
        cancelSleepTimerState()
        pendingQueueCommand = null
        trackedItem = null
        trackedPositionMs = 0L
        trackedDurationMs = 0L
        currentMediaIdFlow.value = null
        adapter?.stopAndClear()
        _state.update { current ->
            current.copy(
                currentItem = null,
                queue = emptyList(),
                currentIndex = -1,
                isPlaying = false,
                isBuffering = false,
                positionMs = 0L,
                durationMs = 0L,
                chapters = emptyList(),
                audioTracks = emptyList()
            )
        }
    }

    override fun release() {
        persistTrackedPosition(reachedNaturalEnd = false, detached = true)
        stopPositionTicker()
        cancelSleepTimerState()
        pendingQueueCommand = null
        adapter?.release()
        adapter = null
        _activePlayer.value = null
        _state.update { it.copy(isConnected = false, isPlaying = false, isBuffering = false) }
        scope.cancel()
    }

    private fun applyPendingPreferences(connected: PlaybackPlayerAdapter) {
        pendingSpeed?.let(connected::setPlaybackSpeed)
        pendingRepeat?.let(connected::setRepeatMode)
        pendingShuffle?.let(connected::setShuffleEnabled)
    }

    private fun executePlayQueue(
        currentAdapter: PlaybackPlayerAdapter,
        items: List<MediaItem>,
        startIndex: Int,
        startPositionMs: Long
    ) {
        persistTrackedPosition(reachedNaturalEnd = false)
        val safeIndex = startIndex.coerceIn(0, items.lastIndex)
        val safePosition = startPositionMs.coerceAtLeast(0L)
        currentAdapter.setQueue(items, safeIndex, safePosition)
        lastPersistTimestampMs = clockMs()
        syncStateFromAdapter()
        if (currentAdapter.isPlaying) {
            startPositionTicker()
        }
    }

    private fun syncStateFromAdapter() {
        val currentAdapter = adapter ?: return
        val queueIds = currentAdapter.queueMediaIds
        val missingIds = queueIds.filterNot { itemsById.containsKey(it) }
        if (missingIds.isNotEmpty()) {
            scope.launch {
                hydrateMissingItemsFromRepository(missingIds)
                applyAdapterSnapshot(currentAdapter)
            }
        }
        applyAdapterSnapshot(currentAdapter)
    }

    private fun applyAdapterSnapshot(currentAdapter: PlaybackPlayerAdapter) {
        val queueIds = currentAdapter.queueMediaIds
        val resolvedQueue = queueIds.mapNotNull { itemsById[it] }
        val rawIndex = currentAdapter.currentIndex
        val currentItem = if (rawIndex in queueIds.indices) {
            itemsById[queueIds[rawIndex]]
        } else {
            null
        }
        val effectiveIndex = if (currentItem != null) {
            resolvedQueue.indexOfFirst { it.id == currentItem.id }.takeIf { it >= 0 } ?: rawIndex
        } else {
            -1
        }

        val positionMs = currentAdapter.currentPositionMs
        val durationMs = currentAdapter.durationMs.takeIf { it > 0L }
            ?: currentItem?.durationMs
            ?: 0L

        if (currentItem?.id != trackedItem?.id) {
            lastPersistTimestampMs = clockMs()
        }
        trackedItem = currentItem
        trackedPositionMs = positionMs
        trackedDurationMs = durationMs

        if (currentMediaIdFlow.value != currentItem?.id) {
            currentMediaIdFlow.value = currentItem?.id
        }

        currentItem?.let(::maybeLazyProbeAudioQuality)

        _state.update { current ->
            current.copy(
                currentItem = currentItem,
                queue = resolvedQueue,
                currentIndex = effectiveIndex,
                isPlaying = currentAdapter.isPlaying,
                isBuffering = currentAdapter.isBuffering,
                positionMs = positionMs,
                durationMs = durationMs,
                playbackSpeed = currentAdapter.playbackSpeed,
                repeatMode = currentAdapter.repeatMode,
                shuffleEnabled = currentAdapter.shuffleEnabled,
                isConnected = true,
                audioTracks = currentAdapter.audioTracks
            )
        }
    }

    private suspend fun hydrateMissingItemsFromRepository(ids: List<Long>) {
        if (ids.isEmpty()) return
        withContext(dispatcherProvider.io) {
            for (id in ids) {
                if (id > 0L && !itemsById.containsKey(id)) {
                    mediaRepository.getMediaById(id)?.let { item ->
                        itemsById[item.id] = item
                    }
                }
            }
        }
    }

    private fun maybeLazyProbeAudioQuality(item: MediaItem) {
        val gateway = storageGateway ?: return
        if (item.id <= 0L || item.mediaType != MediaType.AUDIO) return
        if (item.audioCodec != null || item.audioBitrateKbps != null || item.documentUri.isBlank()) return
        if (!probedMediaIds.add(item.id)) return

        scope.launch {
            val probed = withContext(dispatcherProvider.io) {
                val metadata = try {
                    when (val result = gateway.extractLocalMetadata(item.documentUri)) {
                        is AppResult.Success -> result.data
                        is AppResult.Failure -> null
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    null
                }
                val codec = AudioQualityClassifier.normalizeCodec(metadata?.audioCodec)
                    ?: AuditLibraryAudioQualityUseCase.deriveFallbackCodec(item)
                val bitrate = metadata?.audioBitrateKbps?.takeIf { it > 0 }
                runCatching {
                    mediaRepository.updateAudioQuality(item.id, codec, bitrate)
                }
                codec to bitrate
            }

            val (codec, bitrate) = probed
            itemsById[item.id]?.let { latest ->
                itemsById[item.id] = latest.copy(audioCodec = codec, audioBitrateKbps = bitrate)
            }
            if (trackedItem?.id == item.id) {
                trackedItem = trackedItem?.copy(audioCodec = codec, audioBitrateKbps = bitrate)
            }
            _state.update { current ->
                val updatedCurrent = current.currentItem?.let { ci ->
                    if (ci.id == item.id) ci.copy(audioCodec = codec, audioBitrateKbps = bitrate) else ci
                }
                val updatedQueue = if (current.queue.any { it.id == item.id }) {
                    current.queue.map { q ->
                        if (q.id == item.id) q.copy(audioCodec = codec, audioBitrateKbps = bitrate) else q
                    }
                } else {
                    current.queue
                }
                current.copy(currentItem = updatedCurrent, queue = updatedQueue)
            }
        }
    }

    private fun startPositionTicker() {
        if (positionTickerJob?.isActive == true) return
        positionTickerJob = scope.launch {
            while (isActive) {
                val currentAdapter = adapter ?: break
                val positionMs = currentAdapter.currentPositionMs
                val durationMs = currentAdapter.durationMs.takeIf { it > 0L }
                    ?: trackedDurationMs
                trackedPositionMs = positionMs
                trackedDurationMs = durationMs

                _state.update { current ->
                    if (current.positionMs == positionMs && current.durationMs == durationMs) {
                        current
                    } else {
                        current.copy(positionMs = positionMs, durationMs = durationMs)
                    }
                }

                maybePersistPeriodically()

                if (!currentAdapter.isPlaying) {
                    break
                }
                delay(POSITION_POLL_INTERVAL_MS)
            }
            positionTickerJob = null
        }
    }

    private fun stopPositionTicker() {
        positionTickerJob?.cancel()
        positionTickerJob = null
    }

    private fun maybePersistPeriodically() {
        val item = trackedItem ?: return
        if (!PlaybackResumePolicy.shouldPersistPosition(item, trackedDurationMs)) return
        val now = clockMs()
        if (now - lastPersistTimestampMs < PlaybackResumePolicy.PERIODIC_PERSIST_INTERVAL_MS) return
        lastPersistTimestampMs = now
        persistPositionAsync(item, trackedPositionMs, trackedDurationMs, reachedNaturalEnd = false)
    }

    private fun persistTrackedPosition(
        reachedNaturalEnd: Boolean,
        useAdapterPosition: Boolean = true,
        detached: Boolean = false
    ) {
        val item = trackedItem ?: return
        if (!PlaybackResumePolicy.shouldPersistPosition(item, trackedDurationMs)) return
        val positionSnapshot = if (useAdapterPosition && !reachedNaturalEnd) {
            adapter?.currentPositionMs ?: trackedPositionMs
        } else {
            trackedPositionMs
        }
        lastPersistTimestampMs = clockMs()
        persistPositionAsync(
            item = item,
            positionMs = positionSnapshot,
            durationMs = trackedDurationMs,
            reachedNaturalEnd = reachedNaturalEnd,
            detached = detached
        )
    }

    private fun persistPositionAsync(
        item: MediaItem,
        positionMs: Long,
        durationMs: Long,
        reachedNaturalEnd: Boolean,
        detached: Boolean = false
    ) {
        val effectiveDuration = maxOf(item.durationMs, durationMs)
        val persistedPosition = PlaybackResumePolicy.computePersistedPosition(
            positionMs = positionMs,
            durationMs = effectiveDuration,
            reachedNaturalEnd = reachedNaturalEnd
        )
        itemsById[item.id] = item.copy(lastPlayedPositionMs = persistedPosition)
        val targetScope = if (detached) {
            CoroutineScope(SupervisorJob() + dispatcherProvider.io)
        } else {
            scope
        }
        targetScope.launch(dispatcherProvider.io) {
            runCatching {
                mediaRepository.updateLastPlayedPosition(item.id, persistedPosition)
            }
        }
    }

    private fun cancelSleepTimerState() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        _state.update { it.copy(sleepTimer = SleepTimerOption.Off) }
    }

    private data class PendingQueueCommand(
        val items: List<MediaItem>,
        val startIndex: Int,
        val startPositionMs: Long
    )

    companion object {
        const val POSITION_POLL_INTERVAL_MS = 250L
    }
}
