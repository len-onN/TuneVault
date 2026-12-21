package com.personal.tunevault.playback.controller

import com.personal.tunevault.core.common.DispatcherProvider
import com.personal.tunevault.domain.model.SliceSegment
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PreviewTransitionControllerTest {

    @Test
    fun `previewTransition plays -3s skips discarded gap to S and pauses at S + 4s`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val fakePlayer = SimulatedLocalPreviewPlayer(
            totalDurationMs = 300_000L,
            clockMs = { testScheduler.currentTime }
        )
        val controller = PreviewTransitionController(
            playerFactory = LocalPreviewPlayerFactory { fakePlayer },
            dispatcherProvider = PreviewTestDispatcherProvider(dispatcher)
        )

        val track1 = SliceSegment(id = "t1", trackNumber = 1, title = "Track 1", startMs = 0L, endMs = 60_000L)
        val track2 = SliceSegment(id = "t2", trackNumber = 2, title = "Track 2", startMs = 65_000L, endMs = 120_000L)

        controller.loadSource("/cache/album.m4a", totalDurationMs = 300_000L)
        controller.previewTransition(track1, track2)
        runCurrent()

        // Step 1: starts at E - 3s = 57_000ms in PRE_BOUNDARY phase
        assertTrue(controller.state.value.isPlaying)
        assertEquals(listOf(57_000L), fakePlayer.seekHistory)
        val initialMode = controller.state.value.activeMode as PreviewMode.Transition
        assertEquals(TransitionPhase.PRE_BOUNDARY, initialMode.phase)

        // Advance 2.5s -> still in PRE_BOUNDARY at ~59.5s, no gap jump yet
        advanceTimeBy(2_500L)
        runCurrent()
        assertEquals(listOf(57_000L), fakePlayer.seekHistory)
        assertEquals(
            TransitionPhase.PRE_BOUNDARY,
            (controller.state.value.activeMode as PreviewMode.Transition).phase
        )

        // Advance past E (60_000ms) -> immediately seeks to S (65_000ms) and enters POST_BOUNDARY
        advanceTimeBy(600L)
        runCurrent()
        assertEquals(listOf(57_000L, 65_000L), fakePlayer.seekHistory)
        assertEquals(
            TransitionPhase.POST_BOUNDARY,
            (controller.state.value.activeMode as PreviewMode.Transition).phase
        )
        assertTrue(controller.state.value.isPlaying)

        // Advance 3.5s after jump -> still playing near 68.5s
        advanceTimeBy(3_500L)
        runCurrent()
        assertTrue(controller.state.value.isPlaying)

        // Advance past S + 4s (69_000ms) -> auto-pauses and returns to Idle
        advanceTimeBy(700L)
        runCurrent()
        assertFalse(controller.state.value.isPlaying)
        assertFalse(fakePlayer.isPlaying)
        assertEquals(PreviewMode.Idle, controller.state.value.activeMode)
        assertEquals(69_000L, controller.state.value.positionMs)

        controller.release()
    }

    @Test
    fun `previewTransition with contiguous segments does not perform redundant seek at boundary`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val fakePlayer = SimulatedLocalPreviewPlayer(
            totalDurationMs = 200_000L,
            clockMs = { testScheduler.currentTime }
        )
        val controller = PreviewTransitionController(
            playerFactory = LocalPreviewPlayerFactory { fakePlayer },
            dispatcherProvider = PreviewTestDispatcherProvider(dispatcher)
        )

        val track1 = SliceSegment(id = "t1", trackNumber = 1, title = "Track 1", startMs = 0L, endMs = 50_000L)
        val track2 = SliceSegment(id = "t2", trackNumber = 2, title = "Track 2", startMs = 50_000L, endMs = 100_000L)

        controller.loadSource("/cache/album.m4a", totalDurationMs = 200_000L)
        controller.previewTransition(track1, track2)
        runCurrent()

        advanceTimeBy(3_100L)
        runCurrent()
        // Only the initial seek to 47_000ms — no gap jump needed when S == E.
        assertEquals(listOf(47_000L), fakePlayer.seekHistory)
        assertEquals(
            TransitionPhase.POST_BOUNDARY,
            (controller.state.value.activeMode as PreviewMode.Transition).phase
        )

        advanceTimeBy(4_200L)
        runCurrent()
        assertFalse(controller.state.value.isPlaying)
        assertEquals(PreviewMode.Idle, controller.state.value.activeMode)

        controller.release()
    }

    @Test
    fun `previewSegmentStart and previewSegmentEnd audition 4s edges and auto-pause`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val fakePlayer = SimulatedLocalPreviewPlayer(
            totalDurationMs = 180_000L,
            clockMs = { testScheduler.currentTime }
        )
        val controller = PreviewTransitionController(
            playerFactory = LocalPreviewPlayerFactory { fakePlayer },
            dispatcherProvider = PreviewTestDispatcherProvider(dispatcher)
        )

        val segment = SliceSegment(id = "s1", trackNumber = 1, title = "Song", startMs = 10_000L, endMs = 40_000L)
        controller.loadSource("/cache/album.m4a", totalDurationMs = 180_000L)

        // Ouvir Início: [10_000, 14_000]
        controller.previewSegmentStart(segment)
        runCurrent()
        assertTrue(controller.state.value.activeMode is PreviewMode.SegmentStart)
        assertEquals(10_000L, fakePlayer.seekHistory.last())

        advanceTimeBy(4_100L)
        runCurrent()
        assertFalse(controller.state.value.isPlaying)
        assertEquals(PreviewMode.Idle, controller.state.value.activeMode)

        // Ouvir Fim: [36_000, 40_000]
        controller.previewSegmentEnd(segment)
        runCurrent()
        assertTrue(controller.state.value.activeMode is PreviewMode.SegmentEnd)
        assertEquals(36_000L, fakePlayer.seekHistory.last())

        advanceTimeBy(4_100L)
        runCurrent()
        assertFalse(controller.state.value.isPlaying)
        assertEquals(PreviewMode.Idle, controller.state.value.activeMode)

        controller.release()
    }

    @Test
    fun `previewTransition clamps start near 0 and stop at short next segment end`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val fakePlayer = SimulatedLocalPreviewPlayer(
            totalDurationMs = 20_000L,
            clockMs = { testScheduler.currentTime }
        )
        val controller = PreviewTransitionController(
            playerFactory = LocalPreviewPlayerFactory { fakePlayer },
            dispatcherProvider = PreviewTestDispatcherProvider(dispatcher)
        )

        val shortIntro = SliceSegment(id = "intro", trackNumber = 1, title = "Intro", startMs = 0L, endMs = 1_500L)
        val shortNext = SliceSegment(id = "next", trackNumber = 2, title = "Next", startMs = 3_000L, endMs = 5_000L)

        controller.loadSource("/cache/short.m4a", totalDurationMs = 20_000L)
        controller.previewTransition(shortIntro, shortNext)
        runCurrent()

        assertEquals(0L, fakePlayer.seekHistory.first())

        // 1.5s pre + jump to 3.0s + 2.0s post (clamped to shortNext.endMs = 5.0s)
        advanceTimeBy(3_800L)
        runCurrent()
        assertEquals(listOf(0L, 3_000L), fakePlayer.seekHistory)
        assertFalse(controller.state.value.isPlaying)
        assertEquals(5_000L, controller.state.value.positionMs)

        controller.release()
    }
}

private class PreviewTestDispatcherProvider(
    private val testDispatcher: CoroutineDispatcher
) : DispatcherProvider {
    override val main: CoroutineDispatcher = testDispatcher
    override val io: CoroutineDispatcher = testDispatcher
    override val default: CoroutineDispatcher = testDispatcher
    override val unconfined: CoroutineDispatcher = testDispatcher
}

private class SimulatedLocalPreviewPlayer(
    private val totalDurationMs: Long,
    private val clockMs: () -> Long
) : LocalPreviewPlayer {

    private var listener: LocalPreviewPlayer.Listener? = null
    private var basePositionMs: Long = 0L
    private var playStartClockMs: Long = 0L

    val seekHistory = mutableListOf<Long>()
    var released: Boolean = false

    override var isReady: Boolean = false
    override var isPlaying: Boolean = false
    override var isEnded: Boolean = false

    override val currentPositionMs: Long
        get() {
            val raw = if (isPlaying) {
                basePositionMs + (clockMs() - playStartClockMs).coerceAtLeast(0L)
            } else {
                basePositionMs
            }
            return raw.coerceIn(0L, totalDurationMs)
        }

    override val durationMs: Long
        get() = totalDurationMs

    override fun setListener(listener: LocalPreviewPlayer.Listener?) {
        this.listener = listener
    }

    override fun load(sourcePathOrUri: String) {
        isReady = true
        isPlaying = false
        isEnded = false
        basePositionMs = 0L
        listener?.onStateChanged()
    }

    override fun play() {
        if (!isPlaying) {
            basePositionMs = currentPositionMs
            playStartClockMs = clockMs()
            isPlaying = true
            isEnded = false
            listener?.onStateChanged()
        }
    }

    override fun pause() {
        if (isPlaying) {
            basePositionMs = currentPositionMs
            isPlaying = false
            listener?.onStateChanged()
        }
    }

    override fun seekTo(positionMs: Long) {
        val clamped = positionMs.coerceIn(0L, totalDurationMs)
        seekHistory.add(clamped)
        basePositionMs = clamped
        if (isPlaying) {
            playStartClockMs = clockMs()
        }
        listener?.onStateChanged()
    }

    override fun release() {
        released = true
        isPlaying = false
        listener = null
    }
}
