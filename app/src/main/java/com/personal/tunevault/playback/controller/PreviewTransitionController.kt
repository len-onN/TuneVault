package com.personal.tunevault.playback.controller

import com.personal.tunevault.core.common.DispatcherProvider
import com.personal.tunevault.domain.model.SliceSegment
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class TransitionPhase {
    PRE_BOUNDARY,
    POST_BOUNDARY
}

sealed interface PreviewMode {
    data object Idle : PreviewMode
    data object FreePlayback : PreviewMode
    data class SegmentStart(
        val segmentId: String,
        val startMs: Long,
        val stopAtMs: Long
    ) : PreviewMode

    data class SegmentEnd(
        val segmentId: String,
        val startMs: Long,
        val stopAtMs: Long
    ) : PreviewMode

    data class Transition(
        val fromSegmentId: String,
        val toSegmentId: String,
        val fromEndMs: Long,
        val toStartMs: Long,
        val phase: TransitionPhase
    ) : PreviewMode
}

data class PreviewPlaybackState(
    val sourcePath: String? = null,
    val isReady: Boolean = false,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val activeMode: PreviewMode = PreviewMode.Idle
)

/**
 * Dedicated local preview player for the Audio Slicing Studio (RN-C01, RN-C02, ADR-04 item 1).
 *
 * Performs zero-copy boundary and transition auditions directly over the source audio:
 * - **Ouvir Início**: plays the first 4 seconds of a segment and auto-pauses.
 * - **Ouvir Fim**: plays the last 4 seconds of a segment and auto-pauses.
 * - **Testar Transição (`-3s / +4s`)**: plays `[E - 3s, E]`, immediately seeks across any
 *   discarded gap/silence (`S > E`) to `S`, plays `[S, S + 4s]`, and pauses automatically.
 */
class PreviewTransitionController(
    private val playerFactory: LocalPreviewPlayerFactory,
    dispatcherProvider: DispatcherProvider
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcherProvider.main)

    private val _state = MutableStateFlow(PreviewPlaybackState())
    val state: StateFlow<PreviewPlaybackState> = _state.asStateFlow()

    private var player: LocalPreviewPlayer? = null
    private var monitorJob: Job? = null
    private var fallbackDurationMs: Long = 0L

    private val listener = object : LocalPreviewPlayer.Listener {
        override fun onStateChanged() {
            syncSnapshot()
        }

        override fun onPlaybackEnded() {
            stopMonitor()
            _state.update { current ->
                current.copy(
                    isPlaying = false,
                    activeMode = PreviewMode.Idle
                )
            }
        }
    }

    fun loadSource(sourcePathOrUri: String, totalDurationMs: Long = 0L) {
        stopMonitor()
        fallbackDurationMs = totalDurationMs.coerceAtLeast(0L)
        val activePlayer = ensurePlayer()
        activePlayer.load(sourcePathOrUri)
        _state.value = PreviewPlaybackState(
            sourcePath = sourcePathOrUri,
            isReady = activePlayer.isReady,
            isPlaying = false,
            positionMs = 0L,
            durationMs = resolveDurationMs(activePlayer),
            activeMode = PreviewMode.Idle
        )
    }

    fun play() {
        val activePlayer = player ?: return
        stopMonitor()
        activePlayer.play()
        _state.update {
            it.copy(
                isPlaying = true,
                activeMode = PreviewMode.FreePlayback
            )
        }
        startFreePlaybackMonitor(activePlayer)
    }

    fun pause() {
        stopMonitor()
        player?.pause()
        _state.update {
            it.copy(
                isPlaying = false,
                activeMode = PreviewMode.Idle
            )
        }
    }

    fun togglePlayPause() {
        val activePlayer = player ?: return
        if (activePlayer.isPlaying || _state.value.isPlaying) {
            pause()
        } else {
            play()
        }
    }

    fun seekTo(positionMs: Long) {
        val activePlayer = player ?: return
        val duration = resolveDurationMs(activePlayer)
        val clamped = if (duration > 0L) {
            positionMs.coerceIn(0L, duration)
        } else {
            positionMs.coerceAtLeast(0L)
        }
        val wasTimedPreview = _state.value.activeMode !is PreviewMode.FreePlayback &&
            _state.value.activeMode !is PreviewMode.Idle
        if (wasTimedPreview) {
            stopMonitor()
        }
        activePlayer.seekTo(clamped)
        _state.update { current ->
            current.copy(
                positionMs = clamped,
                activeMode = if (wasTimedPreview) {
                    if (activePlayer.isPlaying) PreviewMode.FreePlayback else PreviewMode.Idle
                } else {
                    current.activeMode
                }
            )
        }
        if (wasTimedPreview && activePlayer.isPlaying) {
            startFreePlaybackMonitor(activePlayer)
        }
    }

    fun seekBy(deltaMs: Long) {
        val basePosition = player?.currentPositionMs ?: _state.value.positionMs
        seekTo(basePosition + deltaMs)
    }

    /**
     * Auditions the first [windowMs] (default 4s) of [segment] and auto-pauses (RN-C02).
     */
    fun previewSegmentStart(
        segment: SliceSegment,
        windowMs: Long = DEFAULT_EDGE_PREVIEW_MS
    ) {
        val activePlayer = player ?: return
        require(windowMs > 0L) { "windowMs must be positive: $windowMs" }

        stopMonitor()
        val duration = resolveDurationMs(activePlayer)
        val startPos = segment.startMs.coerceAtLeast(0L)
        val rawStop = minOf(segment.endMs, startPos + windowMs)
        val stopAt = clampUpperBound(rawStop, duration).coerceAtLeast(startPos)

        val mode = PreviewMode.SegmentStart(
            segmentId = segment.id,
            startMs = startPos,
            stopAtMs = stopAt
        )
        startBoundedWindowPreview(activePlayer, startPos, stopAt, mode)
    }

    /**
     * Auditions the last [windowMs] (default 4s) of [segment] and auto-pauses (RN-C02).
     */
    fun previewSegmentEnd(
        segment: SliceSegment,
        windowMs: Long = DEFAULT_EDGE_PREVIEW_MS
    ) {
        val activePlayer = player ?: return
        require(windowMs > 0L) { "windowMs must be positive: $windowMs" }

        stopMonitor()
        val duration = resolveDurationMs(activePlayer)
        val stopAt = clampUpperBound(segment.endMs, duration)
        val startPos = maxOf(segment.startMs, stopAt - windowMs).coerceAtLeast(0L)

        val mode = PreviewMode.SegmentEnd(
            segmentId = segment.id,
            startMs = startPos,
            stopAtMs = stopAt
        )
        startBoundedWindowPreview(activePlayer, startPos, stopAt, mode)
    }

    /**
     * Virtual zero-copy transition preview (`-3s` of [fromSegment] -> instant jump across any
     * discarded gap -> `+4s` of [toSegment] -> auto-pause) per RN-C02 & ADR-04 item 1.
     */
    fun previewTransition(
        fromSegment: SliceSegment,
        toSegment: SliceSegment,
        preTransitionMs: Long = DEFAULT_PRE_TRANSITION_MS,
        postTransitionMs: Long = DEFAULT_POST_TRANSITION_MS
    ) {
        previewTransition(
            fromEndMs = fromSegment.endMs,
            toStartMs = toSegment.startMs,
            fromSegmentId = fromSegment.id,
            toSegmentId = toSegment.id,
            fromMinStartMs = fromSegment.startMs,
            toMaxEndMs = toSegment.endMs,
            preTransitionMs = preTransitionMs,
            postTransitionMs = postTransitionMs
        )
    }

    fun previewTransition(
        fromEndMs: Long,
        toStartMs: Long,
        fromSegmentId: String = "",
        toSegmentId: String = "",
        fromMinStartMs: Long = 0L,
        toMaxEndMs: Long? = null,
        preTransitionMs: Long = DEFAULT_PRE_TRANSITION_MS,
        postTransitionMs: Long = DEFAULT_POST_TRANSITION_MS
    ) {
        val activePlayer = player ?: return
        require(fromEndMs >= 0L && toStartMs >= 0L) { "Transition timestamps cannot be negative" }
        require(preTransitionMs > 0L && postTransitionMs > 0L) {
            "Transition preview windows must be positive"
        }

        stopMonitor()
        val totalDuration = resolveDurationMs(activePlayer)
        val startPos = maxOf(fromMinStartMs.coerceAtLeast(0L), fromEndMs - preTransitionMs)
            .coerceAtLeast(0L)

        val rawPostEnd = toStartMs + postTransitionMs
        val boundedByNextSegment = if (toMaxEndMs != null && toMaxEndMs > toStartMs) {
            minOf(rawPostEnd, toMaxEndMs)
        } else {
            rawPostEnd
        }
        val finalStopAt = clampUpperBound(boundedByNextSegment, totalDuration)
            .coerceAtLeast(toStartMs)

        val initialMode = PreviewMode.Transition(
            fromSegmentId = fromSegmentId,
            toSegmentId = toSegmentId,
            fromEndMs = fromEndMs,
            toStartMs = toStartMs,
            phase = TransitionPhase.PRE_BOUNDARY
        )

        activePlayer.seekTo(startPos)
        activePlayer.play()
        _state.update {
            it.copy(
                isReady = activePlayer.isReady,
                isPlaying = true,
                positionMs = startPos,
                durationMs = resolveDurationMs(activePlayer),
                activeMode = initialMode
            )
        }

        monitorJob = scope.launch {
            var inPostPhase = false
            while (isActive) {
                var pos = activePlayer.currentPositionMs

                if (!inPostPhase && pos >= fromEndMs) {
                    inPostPhase = true
                    if (toStartMs != fromEndMs) {
                        activePlayer.seekTo(toStartMs)
                        pos = toStartMs
                    }
                    _state.update { current ->
                        current.copy(
                            positionMs = pos,
                            durationMs = resolveDurationMs(activePlayer),
                            activeMode = initialMode.copy(phase = TransitionPhase.POST_BOUNDARY)
                        )
                    }
                } else {
                    _state.update { current ->
                        current.copy(
                            isReady = activePlayer.isReady,
                            positionMs = pos,
                            durationMs = resolveDurationMs(activePlayer)
                        )
                    }
                }

                if (inPostPhase && pos >= finalStopAt) {
                    activePlayer.pause()
                    _state.update { current ->
                        current.copy(
                            isPlaying = false,
                            positionMs = finalStopAt,
                            activeMode = PreviewMode.Idle
                        )
                    }
                    break
                }

                if (activePlayer.isEnded) {
                    _state.update { current ->
                        current.copy(
                            isPlaying = false,
                            activeMode = PreviewMode.Idle
                        )
                    }
                    break
                }

                delay(PREVIEW_POLL_INTERVAL_MS)
            }
            monitorJob = null
        }
    }

    fun stopPreviewMode(pausePlayer: Boolean = true) {
        stopMonitor()
        if (pausePlayer) {
            player?.pause()
        }
        _state.update { current ->
            current.copy(
                isPlaying = if (pausePlayer) false else (player?.isPlaying ?: false),
                activeMode = if (pausePlayer) PreviewMode.Idle else PreviewMode.FreePlayback
            )
        }
    }

    fun release() {
        stopMonitor()
        player?.setListener(null)
        player?.release()
        player = null
        _state.value = PreviewPlaybackState()
        scope.cancel()
    }

    private fun startBoundedWindowPreview(
        activePlayer: LocalPreviewPlayer,
        startPos: Long,
        stopAt: Long,
        mode: PreviewMode
    ) {
        activePlayer.seekTo(startPos)
        activePlayer.play()
        _state.update {
            it.copy(
                isReady = activePlayer.isReady,
                isPlaying = true,
                positionMs = startPos,
                durationMs = resolveDurationMs(activePlayer),
                activeMode = mode
            )
        }

        monitorJob = scope.launch {
            while (isActive) {
                val pos = activePlayer.currentPositionMs
                if (pos >= stopAt || activePlayer.isEnded) {
                    activePlayer.pause()
                    _state.update { current ->
                        current.copy(
                            isPlaying = false,
                            positionMs = minOf(pos, stopAt),
                            activeMode = PreviewMode.Idle
                        )
                    }
                    break
                }

                _state.update { current ->
                    current.copy(
                        isReady = activePlayer.isReady,
                        positionMs = pos,
                        durationMs = resolveDurationMs(activePlayer)
                    )
                }
                delay(PREVIEW_POLL_INTERVAL_MS)
            }
            monitorJob = null
        }
    }

    private fun startFreePlaybackMonitor(activePlayer: LocalPreviewPlayer) {
        monitorJob = scope.launch {
            while (isActive) {
                val pos = activePlayer.currentPositionMs
                val playing = activePlayer.isPlaying
                _state.update { current ->
                    current.copy(
                        isReady = activePlayer.isReady,
                        isPlaying = playing,
                        positionMs = pos,
                        durationMs = resolveDurationMs(activePlayer),
                        activeMode = if (playing) PreviewMode.FreePlayback else PreviewMode.Idle
                    )
                }
                if (!playing || activePlayer.isEnded) {
                    break
                }
                delay(FREE_PLAYBACK_POLL_INTERVAL_MS)
            }
            monitorJob = null
        }
    }

    private fun ensurePlayer(): LocalPreviewPlayer {
        val existing = player
        if (existing != null) return existing
        return playerFactory.create().also { created ->
            created.setListener(listener)
            player = created
        }
    }

    private fun syncSnapshot() {
        val activePlayer = player ?: return
        _state.update { current ->
            current.copy(
                isReady = activePlayer.isReady,
                isPlaying = activePlayer.isPlaying,
                positionMs = activePlayer.currentPositionMs,
                durationMs = resolveDurationMs(activePlayer)
            )
        }
    }

    private fun resolveDurationMs(activePlayer: LocalPreviewPlayer): Long =
        activePlayer.durationMs.takeIf { it > 0L } ?: fallbackDurationMs

    private fun clampUpperBound(targetMs: Long, totalDurationMs: Long): Long =
        if (totalDurationMs > 0L) minOf(targetMs, totalDurationMs) else targetMs

    private fun stopMonitor() {
        monitorJob?.cancel()
        monitorJob = null
    }

    companion object {
        /** Polling interval prescribed by ADR-04 item 1. */
        const val PREVIEW_POLL_INTERVAL_MS = 25L
        const val FREE_PLAYBACK_POLL_INTERVAL_MS = 100L
        const val DEFAULT_EDGE_PREVIEW_MS = 4_000L
        const val DEFAULT_PRE_TRANSITION_MS = 3_000L
        const val DEFAULT_POST_TRANSITION_MS = 4_000L
    }
}
