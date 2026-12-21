package com.personal.tunevault.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SlicingTimelineTest {

    private fun sampleTimeline(
        totalDurationMs: Long = 120_000L
    ): SlicingTimeline = SlicingTimeline(
        totalDurationMs = totalDurationMs,
        segments = listOf(
            SliceSegment(id = "t1", trackNumber = 1, title = "Track 1", startMs = 0L, endMs = 30_000L),
            SliceSegment(id = "t2", trackNumber = 2, title = "Track 2", startMs = 32_000L, endMs = 60_000L),
            SliceSegment(id = "t3", trackNumber = 3, title = "Track 3", startMs = 65_000L, endMs = 100_000L)
        )
    )

    @Test(expected = IllegalArgumentException::class)
    fun `overlapping segments are rejected`() {
        SlicingTimeline(
            totalDurationMs = 60_000L,
            segments = listOf(
                SliceSegment("t1", 1, "A", 0L, 25_000L),
                SliceSegment("t2", 2, "B", 24_999L, 50_000L)
            )
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun `segment ending past totalDurationMs is rejected`() {
        SlicingTimeline(
            totalDurationMs = 50_000L,
            segments = listOf(SliceSegment("t1", 1, "A", 0L, 50_001L))
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun `negative startMs in SliceSegment is rejected`() {
        SliceSegment("t1", 1, "A", -1L, 1_000L)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `non-positive duration in SliceSegment is rejected`() {
        SliceSegment("t1", 1, "A", 5_000L, 5_000L)
    }

    @Test
    fun `adjustStart without cascade modifies only target and respects neighbors and min duration`() {
        val timeline = sampleTimeline()

        // Pulling start of track 2 earlier stops at track 1's end (30_000).
        val pulledBack = timeline.adjustStart(index = 1, deltaMs = -10_000L, cascade = false)
        assertEquals(30_000L, pulledBack.segments[1].startMs)
        assertEquals(60_000L, pulledBack.segments[1].endMs)
        assertEquals(timeline.segments[0], pulledBack.segments[0])
        assertEquals(timeline.segments[2], pulledBack.segments[2])

        // Pushing start past end preserves DEFAULT_MIN_SEGMENT_DURATION_MS (100ms).
        val pushedForward = timeline.adjustStart(index = 1, deltaMs = 50_000L, cascade = false)
        assertEquals(59_900L, pushedForward.segments[1].startMs)
        assertEquals(60_000L, pushedForward.segments[1].endMs)
    }

    @Test
    fun `adjustStart of first track clamps at zero`() {
        val timeline = sampleTimeline()
        val adjusted = timeline.adjustStart(index = 0, deltaMs = -5_000L, cascade = true)
        assertSame(timeline, adjusted)

        val shifted = timeline.adjustStart(index = 1, deltaMs = -5_000L, cascade = true)
        // Gap between track 1 (end 30_000) and track 2 (start 32_000) allows at most -2_000ms shift.
        assertEquals(0L, shifted.segments[0].startMs)
        assertEquals(30_000L, shifted.segments[0].endMs)
        assertEquals(30_000L, shifted.segments[1].startMs)
        assertEquals(58_000L, shifted.segments[1].endMs)
        assertEquals(63_000L, shifted.segments[2].startMs)
        assertEquals(98_000L, shifted.segments[2].endMs)
    }

    @Test
    fun `adjustStart with positive cascade shifts target and all following tracks keeping gaps intact`() {
        val timeline = sampleTimeline()
        val adjusted = timeline.adjustStart(index = 1, deltaMs = 3_500L, cascade = true)

        // Earlier track untouched.
        assertEquals(0L, adjusted.segments[0].startMs)
        assertEquals(30_000L, adjusted.segments[0].endMs)

        // Target and following tracks shifted by +3_500ms.
        assertEquals(35_500L, adjusted.segments[1].startMs)
        assertEquals(63_500L, adjusted.segments[1].endMs)
        assertEquals(68_500L, adjusted.segments[2].startMs)
        assertEquals(103_500L, adjusted.segments[2].endMs)

        // Gap between track 2 and track 3 preserved (5_000ms).
        assertEquals(5_000L, adjusted.segments[2].startMs - adjusted.segments[1].endMs)
    }

    @Test
    fun `adjustStart with positive cascade works when final track ends at totalDurationMs`() {
        val timeline = SlicingTimeline(
            totalDurationMs = 120_000L,
            segments = listOf(
                SliceSegment("t1", 1, "Intro", 0L, 60_000L),
                SliceSegment("t2", 2, "Outro", 60_000L, 120_000L)
            )
        )

        val shifted = timeline.adjustStart(index = 0, deltaMs = 3_500L, cascade = true)
        assertEquals(3_500L, shifted.segments[0].startMs)
        assertEquals(63_500L, shifted.segments[0].endMs)
        assertEquals(63_500L, shifted.segments[1].startMs)
        assertEquals(120_000L, shifted.segments[1].endMs)
    }

    @Test
    fun `adjustStart with extreme positive cascade keeps final track valid`() {
        val timeline = sampleTimeline(totalDurationMs = 105_000L)
        val shifted = timeline.adjustStart(index = 0, deltaMs = 500_000L, cascade = true)

        val last = shifted.segments.last()
        assertEquals(105_000L, last.endMs)
        assertEquals(SlicingTimeline.DEFAULT_MIN_SEGMENT_DURATION_MS, last.durationMs)
    }

    @Test
    fun `adjustEnd without cascade respects next track start and total duration`() {
        val timeline = sampleTimeline()

        // Cannot cross track 2 start (32_000).
        val cappedAtNext = timeline.adjustEnd(index = 0, deltaMs = 10_000L, cascade = false)
        assertEquals(32_000L, cappedAtNext.segments[0].endMs)
        assertEquals(timeline.segments[1], cappedAtNext.segments[1])

        // Last track cannot exceed totalDurationMs (120_000).
        val cappedAtEnd = timeline.adjustEnd(index = 2, deltaMs = 50_000L, cascade = false)
        assertEquals(120_000L, cappedAtEnd.segments[2].endMs)

        // Shrinking respects min duration.
        val shrunk = timeline.adjustEnd(index = 0, deltaMs = -50_000L, cascade = false)
        assertEquals(100L, shrunk.segments[0].endMs)
    }

    @Test
    fun `adjustEnd with cascade shifts following tracks preserving gaps`() {
        val timeline = sampleTimeline()

        val extended = timeline.adjustEnd(index = 0, deltaMs = 2_000L, cascade = true)
        assertEquals(0L, extended.segments[0].startMs)
        assertEquals(32_000L, extended.segments[0].endMs)
        // Original 2_000ms gap between t1 and t2 preserved.
        assertEquals(34_000L, extended.segments[1].startMs)
        assertEquals(62_000L, extended.segments[1].endMs)
        assertEquals(67_000L, extended.segments[2].startMs)
        assertEquals(102_000L, extended.segments[2].endMs)

        val shortened = timeline.adjustEnd(index = 1, deltaMs = -5_000L, cascade = true)
        assertEquals(timeline.segments[0], shortened.segments[0])
        assertEquals(32_000L, shortened.segments[1].startMs)
        assertEquals(55_000L, shortened.segments[1].endMs)
        assertEquals(60_000L, shortened.segments[2].startMs)
        assertEquals(95_000L, shortened.segments[2].endMs)
    }

    @Test
    fun `setStart setEnd and updateTitle delegate cleanly`() {
        val timeline = sampleTimeline()
        val updated = timeline
            .setStart(0, 1_500L)
            .setEnd(0, 29_500L)
            .updateTitle(0, "  Opening Track  ")

        assertEquals(1_500L, updated.segments[0].startMs)
        assertEquals(29_500L, updated.segments[0].endMs)
        assertEquals("Opening Track", updated.segments[0].title)
    }

    @Test
    fun `splitSegment removeSegment and mergeWithNext renumber tracks properly`() {
        val timeline = sampleTimeline()

        val split = timeline.splitSegment(index = 1, splitPointMs = 45_000L, secondTitle = "Track 2b")
        assertEquals(4, split.segments.size)
        assertEquals(listOf(1, 2, 3, 4), split.segments.map { it.trackNumber })
        assertEquals(32_000L, split.segments[1].startMs)
        assertEquals(45_000L, split.segments[1].endMs)
        assertEquals(45_000L, split.segments[2].startMs)
        assertEquals(60_000L, split.segments[2].endMs)
        assertEquals("Track 2b", split.segments[2].title)

        val merged = split.mergeWithNext(index = 1)
        assertEquals(3, merged.segments.size)
        assertEquals(listOf(1, 2, 3), merged.segments.map { it.trackNumber })
        assertEquals(32_000L, merged.segments[1].startMs)
        assertEquals(60_000L, merged.segments[1].endMs)
        assertEquals("Track 2", merged.segments[1].title)

        val removed = merged.removeSegment(index = 0)
        assertEquals(2, removed.segments.size)
        assertEquals(listOf(1, 2), removed.segments.map { it.trackNumber })
        assertEquals("Track 2", removed.segments[0].title)
        assertEquals("Track 3", removed.segments[1].title)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `splitSegment rejects point outside segment range`() {
        sampleTimeline().splitSegment(index = 0, splitPointMs = 30_000L)
    }

    @Test
    fun `snapToSilences applies 150ms decay and 100ms attack margins per ADR-04`() {
        val timeline = SlicingTimeline(
            totalDurationMs = 120_000L,
            segments = listOf(
                SliceSegment("t1", 1, "Song 1", 0L, 30_000L),
                SliceSegment("t2", 2, "Song 2", 30_000L, 60_000L),
                SliceSegment("t3", 3, "Song 3", 60_000L, 120_000L)
            )
        )

        val silences = listOf(
            0L..2_000L,         // leading silence anchored at 0ms
            31_000L..32_500L,   // within +/-5s of boundary 30_000
            70_000L..72_000L,   // outside +/-5s of boundary 60_000 -> ignored
            118_000L..120_000L  // trailing silence anchored at end
        )

        val snapped = timeline.snapToSilences(silences, toleranceMs = 5_000L)

        // Leading silence: maxOf(0, 2000 - 100) = 1900
        assertEquals(1_900L, snapped.segments[0].startMs)

        // Internal boundary 1->2 snapped to 31_000..32_500:
        // prev.end = minOf(32500, 31000 + 150) = 31150
        // next.start = maxOf(31000, 32500 - 100) = 32400
        assertEquals(31_150L, snapped.segments[0].endMs)
        assertEquals(32_400L, snapped.segments[1].startMs)

        // Internal boundary 2->3 unchanged (silence at 70s is beyond 5s tolerance).
        assertEquals(60_000L, snapped.segments[1].endMs)
        assertEquals(60_000L, snapped.segments[2].startMs)

        // Trailing silence: minOf(120000, 118000 + 150) = 118150
        assertEquals(118_150L, snapped.segments[2].endMs)
    }

    @Test
    fun `snapToSilences handles very short silence without crossing boundaries`() {
        val timeline = SlicingTimeline(
            totalDurationMs = 60_000L,
            segments = listOf(
                SliceSegment("t1", 1, "Song 1", 0L, 20_000L),
                SliceSegment("t2", 2, "Song 2", 20_000L, 60_000L)
            )
        )

        // Silence shorter than 150ms + 100ms = 250ms.
        val snapped = timeline.snapToSilences(listOf(20_400L..20_520L), toleranceMs = 5_000L)
        assertEquals(20_460L, snapped.segments[0].endMs)
        assertEquals(20_460L, snapped.segments[1].startMs)
    }

    @Test
    fun `snapToSilences ignores internal opening pauses not anchored to start`() {
        val timeline = SlicingTimeline(
            totalDurationMs = 60_000L,
            segments = listOf(
                SliceSegment("t1", 1, "Song 1", 0L, 60_000L)
            )
        )

        val snapped = timeline.snapToSilences(listOf(2_000L..2_800L), toleranceMs = 5_000L)
        assertSame(timeline, snapped)
    }

    @Test
    fun `immutability enables clean undo stack via ArrayDeque`() {
        val initial = sampleTimeline()
        val undoStack = ArrayDeque<SlicingTimeline>()

        undoStack.addLast(initial)
        val afterCascade = initial.adjustStart(0, 2_000L, cascade = true)
        undoStack.addLast(afterCascade)
        val afterSnap = afterCascade.removeSegment(2)

        assertEquals(2, afterSnap.segments.size)
        val undoneOnce = undoStack.removeLast()
        assertEquals(afterCascade, undoneOnce)
        assertEquals(3, undoneOnce.segments.size)
        assertEquals(2_000L, undoneOnce.segments[0].startMs)

        val undoneTwice = undoStack.removeLast()
        assertEquals(initial, undoneTwice)
        assertEquals(0L, undoneTwice.segments[0].startMs)
    }

    @Test
    fun `fromTimeSegments sorts deduplicates and clamps to totalDurationMs`() {
        val timeSegments = listOf(
            TimeSegment("Second", 30_000L, null, SegmentSource.YOUTUBE_DESCRIPTION),
            TimeSegment("First", 0L, null, SegmentSource.YOUTUBE_DESCRIPTION),
            TimeSegment("Duplicate", 30_000L, null, SegmentSource.YOUTUBE_DESCRIPTION),
            TimeSegment("Too late", 95_000L, null, SegmentSource.YOUTUBE_DESCRIPTION)
        )

        val timeline = SlicingTimeline.fromTimeSegments(timeSegments, totalDurationMs = 90_000L)
        assertEquals(2, timeline.segments.size)
        assertEquals("First", timeline.segments[0].title)
        assertEquals(0L, timeline.segments[0].startMs)
        assertEquals(30_000L, timeline.segments[0].endMs)
        assertEquals("Second", timeline.segments[1].title)
        assertEquals(30_000L, timeline.segments[1].startMs)
        assertEquals(90_000L, timeline.segments[1].endMs)
        assertTrue(timeline.segments.map { it.trackNumber } == listOf(1, 2))
    }
}
