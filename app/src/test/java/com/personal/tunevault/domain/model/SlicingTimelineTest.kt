package com.personal.tunevault.domain.model

import com.personal.tunevault.core.common.AppResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test
    fun `fromDurationSegments never inflates totalDurationMs and scales proportionally preserving reference durations`() {
        val official = listOf(
            TimeSegment("Track 1", 0L, 60_000L, SegmentSource.MUSICBRAINZ, referenceDurationMs = 60_000L),
            TimeSegment("Track 2", 60_000L, 180_000L, SegmentSource.MUSICBRAINZ, referenceDurationMs = 120_000L),
            TimeSegment("Track 3", 180_000L, 240_000L, SegmentSource.MUSICBRAINZ, referenceDurationMs = 60_000L, isDurationEstimated = true)
        )
        // Official sum = 240s, real audio = 200s (EOF protection).
        val timeline = SlicingTimeline.fromTimeSegments(official, totalDurationMs = 200_000L)

        assertEquals(200_000L, timeline.totalDurationMs)
        assertEquals(3, timeline.segments.size)
        assertEquals(0L, timeline.segments.first().startMs)
        assertEquals(200_000L, timeline.segments.last().endMs)
        assertEquals(50_000L, timeline.segments[0].durationMs)
        assertEquals(100_000L, timeline.segments[1].durationMs)
        assertEquals(50_000L, timeline.segments[2].durationMs)
        // Official reference durations remain intact for diagnostics/calibration.
        assertEquals(listOf(60_000L, 120_000L, 60_000L), timeline.segments.map { it.referenceDurationMs })
        assertEquals(240_000L, timeline.officialTotalDurationMs)
        assertEquals(-40_000L, timeline.durationDeltaMs)
        assertTrue(timeline.hasReferenceDurations)
        assertTrue(timeline.hasEstimatedDurations)
    }

    @Test
    fun `anchorStartAt reanchors first track with cascade and interior track backward trimming predecessor`() {
        val timeline = SlicingTimeline(
            totalDurationMs = 200_000L,
            segments = listOf(
                SliceSegment("t1", 1, "Track 1", 0L, 60_000L, referenceDurationMs = 60_000L),
                SliceSegment("t2", 2, "Track 2", 60_000L, 120_000L, referenceDurationMs = 60_000L),
                SliceSegment("t3", 3, "Track 3", 120_000L, 180_000L, referenceDurationMs = 60_000L)
            )
        )

        // Anchor Track 0 at 3_500ms with cascade -> shifts entire album by +3.5s.
        val shiftedFirst = timeline.anchorStartAt(index = 0, playheadMs = 3_500L, cascade = true)
        assertEquals(3_500L, shiftedFirst.segments[0].startMs)
        assertEquals(63_500L, shiftedFirst.segments[0].endMs)
        assertEquals(63_500L, shiftedFirst.segments[1].startMs)
        assertEquals(123_500L, shiftedFirst.segments[1].endMs)
        assertEquals(123_500L, shiftedFirst.segments[2].startMs)
        assertEquals(183_500L, shiftedFirst.segments[2].endMs)

        // Anchor Track 2 (index 1) backward to 55_000ms onto contiguous Track 1 -> trims Track 1 end cleanly.
        val pulledBack = timeline.anchorStartAt(index = 1, playheadMs = 55_000L, cascade = true)
        assertEquals(0L, pulledBack.segments[0].startMs)
        assertEquals(55_000L, pulledBack.segments[0].endMs)
        assertEquals(55_000L, pulledBack.segments[1].startMs)
        assertEquals(115_000L, pulledBack.segments[1].endMs)
        assertEquals(115_000L, pulledBack.segments[2].startMs)
        assertEquals(175_000L, pulledBack.segments[2].endMs)
    }

    @Test
    fun `recalculateFromReferenceDurations applies intro offset and inter-track gap safely`() {
        val timeline = SlicingTimeline(
            totalDurationMs = 200_000L,
            segments = listOf(
                SliceSegment("t1", 1, "A", 0L, 50_000L, referenceDurationMs = 60_000L),
                SliceSegment("t2", 2, "B", 50_000L, 100_000L, referenceDurationMs = 60_000L),
                SliceSegment("t3", 3, "C", 100_000L, 150_000L, referenceDurationMs = 60_000L)
            )
        )

        val calibrated = timeline.recalculateFromReferenceDurations(
            introOffsetMs = 4_000L,
            interTrackGapMs = 2_000L
        )
        assertEquals(4_000L, calibrated.segments[0].startMs)
        assertEquals(64_000L, calibrated.segments[0].endMs)
        assertEquals(66_000L, calibrated.segments[1].startMs)
        assertEquals(126_000L, calibrated.segments[1].endMs)
        assertEquals(128_000L, calibrated.segments[2].startMs)
        assertEquals(188_000L, calibrated.segments[2].endMs)

        // When offset + gaps + reference durations exceed EOF, totalDurationMs is never inflated.
        val clamped = timeline.recalculateFromReferenceDurations(
            introOffsetMs = 30_000L,
            interTrackGapMs = 5_000L
        )
        assertEquals(200_000L, clamped.totalDurationMs)
        assertEquals(30_000L, clamped.segments[0].startMs)
        assertEquals(200_000L, clamped.segments.last().endMs)
    }

    @Test
    fun `scaleToAudioDuration distributes reference durations across intro and outro margins`() {
        val timeline = SlicingTimeline(
            totalDurationMs = 206_000L,
            segments = listOf(
                SliceSegment("t1", 1, "A", 2_000L, 102_000L, referenceDurationMs = 100_000L),
                SliceSegment("t2", 2, "B", 102_000L, 202_000L, referenceDurationMs = 100_000L)
            )
        )

        val scaled = timeline.scaleToAudioDuration(introOffsetMs = 2_000L, outroMarginMs = 0L)
        assertEquals(2_000L, scaled.segments[0].startMs)
        assertEquals(104_000L, scaled.segments[0].endMs)
        assertEquals(104_000L, scaled.segments[1].startMs)
        assertEquals(206_000L, scaled.segments[1].endMs)
        assertEquals(100_000L, scaled.segments[0].referenceDurationMs)
        assertEquals(100_000L, scaled.segments[1].referenceDurationMs)
    }

    @Test
    fun `snapToSilencesGuidedByDurations eliminates cumulative drift over 20s and preserves gapless transitions`() {
        // 4 tracks of 60s official each (naive boundaries: 60s, 120s, 180s, 240s).
        // Actual audio has:
        // - 3s leading silence (0..3_000) -> Track 1 starts at 2_900
        // - 7s pause after Track 1 (63_000..70_000) -> Track 2 starts at 69_900 (drift already +9.9s)
        // - GAPLESS medley between Track 2 & Track 3 (no silence near 129_900) -> stays continuous
        // - 6s pause after Track 3 (195_000..201_000) -> cumulative drift is +21s vs naive 180s!
        // - Trailing silence at 261_000..263_000
        val timeline = SlicingTimeline(
            totalDurationMs = 263_000L,
            segments = listOf(
                SliceSegment("t1", 1, "Intro Song", 0L, 60_000L, referenceDurationMs = 60_000L),
                SliceSegment("t2", 2, "Medley Pt 1", 60_000L, 120_000L, referenceDurationMs = 60_000L),
                SliceSegment("t3", 3, "Medley Pt 2", 120_000L, 180_000L, referenceDurationMs = 60_000L),
                SliceSegment("t4", 4, "Finale", 180_000L, 240_000L, referenceDurationMs = 60_000L)
            )
        )
        val silences = listOf(
            0L..3_000L,
            63_000L..70_000L,
            195_000L..201_000L,
            261_000L..263_000L
        )

        val snapped = timeline.snapToSilencesGuidedByDurations(silences, toleranceMs = 12_000L)

        // Leading silence: maxOf(0, 3_000 - 100) = 2_900
        assertEquals(2_900L, snapped.segments[0].startMs)
        // Track 1 predicted end: 2_900 + 60_000 = 62_900 -> hits 63_000..70_000
        assertEquals(63_150L, snapped.segments[0].endMs)
        assertEquals(69_900L, snapped.segments[1].startMs)
        // Track 2 predicted end: 69_900 + 60_000 = 129_900 -> NO silence (gapless medley)
        assertEquals(129_900L, snapped.segments[1].endMs)
        assertEquals(129_900L, snapped.segments[2].startMs)
        // Track 3 predicted end: 129_900 + 60_000 = 189_900 -> hits 195_000..201_000 (+21s vs naive 180s!)
        assertEquals(195_150L, snapped.segments[2].endMs)
        assertEquals(200_900L, snapped.segments[3].startMs)
        // Track 4 predicted end: 200_900 + 60_000 = 260_900 -> hits 261_000..263_000
        assertEquals(261_150L, snapped.segments[3].endMs)
    }

    @Test
    fun `splitSegment clears referenceDurationMs and mergeWithNext sums reference durations`() {
        val timeline = SlicingTimeline(
            totalDurationMs = 120_000L,
            segments = listOf(
                SliceSegment("t1", 1, "A", 0L, 60_000L, referenceDurationMs = 60_000L),
                SliceSegment("t2", 2, "B", 60_000L, 120_000L, referenceDurationMs = 60_000L, isDurationEstimated = true)
            )
        )

        val split = timeline.splitSegment(0, 30_000L)
        assertEquals(null, split.segments[0].referenceDurationMs)
        assertEquals(null, split.segments[1].referenceDurationMs)
        assertEquals(60_000L, split.segments[2].referenceDurationMs)

        val merged = timeline.mergeWithNext(0)
        assertEquals(1, merged.segments.size)
        assertEquals(120_000L, merged.segments[0].referenceDurationMs)
        assertTrue(merged.segments[0].isDurationEstimated)
    }

    @Test
    fun `editSegment ADJUST_ADJACENT extends boundaries in contiguous tracklist and preserves reference durations`() {
        val timeline = SlicingTimeline(
            totalDurationMs = 120_000L,
            segments = listOf(
                SliceSegment("t1", 1, "Track 1", 0L, 30_000L, referenceDurationMs = 30_000L),
                SliceSegment("t2", 2, "Track 2", 30_000L, 60_000L, referenceDurationMs = 30_000L),
                SliceSegment("t3", 3, "Track 3", 60_000L, 90_000L, referenceDurationMs = 30_000L)
            )
        )

        val result = timeline.editSegment(
            index = 1,
            newTitle = "  Track 2 Extended  ",
            newStartMs = 25_000L,
            newEndMs = 68_000L,
            boundaryMode = SegmentBoundaryMode.ADJUST_ADJACENT
        )
        assertTrue(result is AppResult.Success)
        val outcome = (result as AppResult.Success).data
        assertTrue(outcome.adjustedAdjacentBoundary)
        assertEquals(0, outcome.cascadedFollowingCount)

        val segs = outcome.timeline.segments
        assertEquals(0L, segs[0].startMs)
        assertEquals(25_000L, segs[0].endMs)
        assertEquals("Track 2 Extended", segs[1].title)
        assertEquals(25_000L, segs[1].startMs)
        assertEquals(68_000L, segs[1].endMs)
        assertEquals(30_000L, segs[1].referenceDurationMs)
        assertEquals(68_000L, segs[2].startMs)
        assertEquals(90_000L, segs[2].endMs)
    }

    @Test
    fun `editSegment shortening creates and preserves gaps without moving neighbors`() {
        val timeline = SlicingTimeline(
            totalDurationMs = 120_000L,
            segments = listOf(
                SliceSegment("t1", 1, "Track 1", 0L, 30_000L),
                SliceSegment("t2", 2, "Track 2", 30_000L, 60_000L),
                SliceSegment("t3", 3, "Track 3", 60_000L, 90_000L)
            )
        )

        val result = timeline.editSegment(
            index = 1,
            newTitle = "Track 2",
            newStartMs = 35_000L,
            newEndMs = 55_000L,
            boundaryMode = SegmentBoundaryMode.ADJUST_ADJACENT
        )
        assertTrue(result is AppResult.Success)
        val outcome = (result as AppResult.Success).data
        assertFalse(outcome.adjustedAdjacentBoundary)
        assertEquals(0, outcome.cascadedFollowingCount)
        assertEquals(30_000L, outcome.timeline.segments[0].endMs)
        assertEquals(35_000L, outcome.timeline.segments[1].startMs)
        assertEquals(55_000L, outcome.timeline.segments[1].endMs)
        assertEquals(60_000L, outcome.timeline.segments[2].startMs)
    }

    @Test
    fun `editSegment supports atomic shifts where newStart ge oldEnd and newEnd le oldStart`() {
        val timeline = SlicingTimeline(
            totalDurationMs = 120_000L,
            segments = listOf(
                SliceSegment("t1", 1, "Track 1", 0L, 30_000L),
                SliceSegment("t2", 2, "Track 2", 30_000L, 60_000L)
            )
        )

        // Forward jump: Track 1 moves from [0, 30s] to [35s, 50s] (newStart >= oldEnd).
        val forwardResult = timeline.editSegment(
            index = 0,
            newTitle = "Track 1",
            newStartMs = 35_000L,
            newEndMs = 50_000L,
            boundaryMode = SegmentBoundaryMode.ADJUST_ADJACENT
        )
        assertTrue(forwardResult is AppResult.Success)
        val forward = (forwardResult as AppResult.Success).data
        assertTrue(forward.adjustedAdjacentBoundary)
        assertEquals(35_000L, forward.timeline.segments[0].startMs)
        assertEquals(50_000L, forward.timeline.segments[0].endMs)
        assertEquals(50_000L, forward.timeline.segments[1].startMs)
        assertEquals(60_000L, forward.timeline.segments[1].endMs)

        // Backward jump: Track 2 moves from [30s, 60s] to [10s, 25s] (newEnd <= oldStart).
        val backwardResult = timeline.editSegment(
            index = 1,
            newTitle = "Track 2",
            newStartMs = 10_000L,
            newEndMs = 25_000L,
            boundaryMode = SegmentBoundaryMode.ADJUST_ADJACENT
        )
        assertTrue(backwardResult is AppResult.Success)
        val backward = (backwardResult as AppResult.Success).data
        assertTrue(backward.adjustedAdjacentBoundary)
        assertEquals(0L, backward.timeline.segments[0].startMs)
        assertEquals(10_000L, backward.timeline.segments[0].endMs)
        assertEquals(10_000L, backward.timeline.segments[1].startMs)
        assertEquals(25_000L, backward.timeline.segments[1].endMs)
    }

    @Test
    fun `editSegment CASCADE_FOLLOWING propagates deltaEnd clamps only final end and rejects EOF overflow`() {
        val timeline = SlicingTimeline(
            totalDurationMs = 100_000L,
            segments = listOf(
                SliceSegment("t1", 1, "Track 1", 0L, 30_000L),
                SliceSegment("t2", 2, "Track 2", 32_000L, 60_000L),
                SliceSegment("t3", 3, "Track 3", 65_000L, 90_000L)
            )
        )

        // Extend Track 1 end by +15s -> deltaEnd = +15s shifts t2 & t3; t3.end clamps at 100s.
        val extendResult = timeline.editSegment(
            index = 0,
            newTitle = "Track 1",
            newStartMs = 0L,
            newEndMs = 45_000L,
            boundaryMode = SegmentBoundaryMode.CASCADE_FOLLOWING
        )
        assertTrue(extendResult is AppResult.Success)
        val extended = (extendResult as AppResult.Success).data
        assertFalse(extended.adjustedAdjacentBoundary)
        assertEquals(2, extended.cascadedFollowingCount)
        assertEquals(45_000L, extended.timeline.segments[0].endMs)
        assertEquals(47_000L, extended.timeline.segments[1].startMs)
        assertEquals(75_000L, extended.timeline.segments[1].endMs)
        assertEquals(80_000L, extended.timeline.segments[2].startMs)
        assertEquals(100_000L, extended.timeline.segments[2].endMs)

        // Shortening Track 2 end by -5s pulls Track 3 earlier preserving the 5s gap.
        val shortenResult = timeline.editSegment(
            index = 1,
            newTitle = "Track 2",
            newStartMs = 28_000L,
            newEndMs = 55_000L,
            boundaryMode = SegmentBoundaryMode.CASCADE_FOLLOWING
        )
        assertTrue(shortenResult is AppResult.Success)
        val shortened = (shortenResult as AppResult.Success).data
        assertTrue(shortened.adjustedAdjacentBoundary)
        assertEquals(1, shortened.cascadedFollowingCount)
        assertEquals(28_000L, shortened.timeline.segments[0].endMs)
        assertEquals(28_000L, shortened.timeline.segments[1].startMs)
        assertEquals(55_000L, shortened.timeline.segments[1].endMs)
        assertEquals(60_000L, shortened.timeline.segments[2].startMs)
        assertEquals(85_000L, shortened.timeline.segments[2].endMs)

        // Overflow: deltaEnd = +40s pushes last.start (65s) + 40s + 0.1s = 105.1s > 100s.
        val overflowResult = timeline.editSegment(
            index = 0,
            newTitle = "Track 1",
            newStartMs = 0L,
            newEndMs = 70_000L,
            boundaryMode = SegmentBoundaryMode.CASCADE_FOLLOWING
        )
        assertTrue(overflowResult is AppResult.Failure)
        val errMsg = (overflowResult as AppResult.Failure).error.message
        assertTrue(errMsg.contains("5.1s"))

        // Title / start-only edit with deltaEnd == 0 does not cascade followers.
        val startOnly = timeline.editSegment(
            index = 0,
            newTitle = "Renamed",
            newStartMs = 2_000L,
            newEndMs = 30_000L,
            boundaryMode = SegmentBoundaryMode.CASCADE_FOLLOWING
        )
        assertTrue(startOnly is AppResult.Success)
        assertEquals(0, (startOnly as AppResult.Success).data.cascadedFollowingCount)
        assertEquals(32_000L, startOnly.data.timeline.segments[1].startMs)
    }

    @Test
    fun `editSegment STRICT_NO_OVERLAP and neighbor invasion rejections return explicit failures`() {
        val timeline = SlicingTimeline(
            totalDurationMs = 120_000L,
            segments = listOf(
                SliceSegment("t1", 1, "Track 1", 0L, 30_000L),
                SliceSegment("t2", 2, "Track 2", 30_000L, 60_000L),
                SliceSegment("t3", 3, "Track 3", 60_000L, 90_000L)
            )
        )

        val strictPrevFail = timeline.editSegment(1, "T2", 29_900L, 60_000L, SegmentBoundaryMode.STRICT_NO_OVERLAP)
        assertTrue(strictPrevFail is AppResult.Failure)
        assertTrue((strictPrevFail as AppResult.Failure).error.message.contains("anterior"))

        val strictNextFail = timeline.editSegment(1, "T2", 30_000L, 60_100L, SegmentBoundaryMode.STRICT_NO_OVERLAP)
        assertTrue(strictNextFail is AppResult.Failure)
        assertTrue((strictNextFail as AppResult.Failure).error.message.contains("próxima"))

        val swallowPrev = timeline.editSegment(1, "T2", 50L, 60_000L, SegmentBoundaryMode.ADJUST_ADJACENT)
        assertTrue(swallowPrev is AppResult.Failure)
        assertTrue((swallowPrev as AppResult.Failure).error.message.contains("anterior"))

        val swallowNext = timeline.editSegment(1, "T2", 30_000L, 89_950L, SegmentBoundaryMode.ADJUST_ADJACENT)
        assertTrue(swallowNext is AppResult.Failure)
        assertTrue((swallowNext as AppResult.Failure).error.message.contains("próxima"))

        val tooShort = timeline.editSegment(1, "T2", 30_000L, 30_050L, SegmentBoundaryMode.ADJUST_ADJACENT)
        assertTrue(tooShort is AppResult.Failure)
        assertTrue((tooShort as AppResult.Failure).error.message.contains("0.1s"))

        val pastEof = timeline.editSegment(2, "T3", 60_000L, 125_000L, SegmentBoundaryMode.ADJUST_ADJACENT)
        assertTrue(pastEof is AppResult.Failure)

        val negativeStart = timeline.editSegment(0, "T1", -100L, 30_000L, SegmentBoundaryMode.ADJUST_ADJACENT)
        assertTrue(negativeStart is AppResult.Failure)

        val invertedRange = timeline.editSegment(0, "T1", 20_000L, 20_000L, SegmentBoundaryMode.ADJUST_ADJACENT)
        assertTrue(invertedRange is AppResult.Failure)
    }

    @Test
    fun `insertSegment inserts chronologically preserving ids and referenceDurations and rejects overlaps`() {
        val timeline = SlicingTimeline(
            totalDurationMs = 120_000L,
            segments = listOf(
                SliceSegment("orig-1", 1, "First", 10_000L, 30_000L, referenceDurationMs = 20_000L),
                SliceSegment("orig-2", 2, "Third", 50_000L, 80_000L, referenceDurationMs = 30_000L, isDurationEstimated = true)
            )
        )

        // Insert into middle gap [30_000, 50_000] touching both boundaries cleanly.
        val middleResult = timeline.insertSegment("Second", 30_000L, 50_000L)
        assertTrue(middleResult is AppResult.Success)
        val afterMiddle = (middleResult as AppResult.Success).data
        assertEquals(3, afterMiddle.segments.size)
        assertEquals(listOf(1, 2, 3), afterMiddle.segments.map { it.trackNumber })
        assertEquals(listOf("First", "Second", "Third"), afterMiddle.segments.map { it.title })
        assertEquals("orig-1", afterMiddle.segments[0].id)
        assertEquals(20_000L, afterMiddle.segments[0].referenceDurationMs)
        assertEquals("orig-2", afterMiddle.segments[2].id)
        assertEquals(30_000L, afterMiddle.segments[2].referenceDurationMs)
        assertTrue(afterMiddle.segments[2].isDurationEstimated)

        // Insert at start [0, 10_000].
        val headResult = afterMiddle.insertSegment("Intro", 0L, 10_000L)
        assertTrue(headResult is AppResult.Success)
        assertEquals(listOf("Intro", "First", "Second", "Third"), (headResult as AppResult.Success).data.segments.map { it.title })

        // Same startMs is rejected explicitly (never dropped silently).
        val duplicateStart = afterMiddle.insertSegment("Conflict", 10_000L, 15_000L)
        assertTrue(duplicateStart is AppResult.Failure)
        assertTrue((duplicateStart as AppResult.Failure).error.message.contains("sobrepõe"))

        // Partial overlap is rejected explicitly.
        val partialOverlap = afterMiddle.insertSegment("Overlap", 48_000L, 55_000L)
        assertTrue(partialOverlap is AppResult.Failure)
        assertTrue((partialOverlap as AppResult.Failure).error.message.contains("sobrepõe"))

        // Past EOF is rejected.
        val pastEof = afterMiddle.insertSegment("Late", 80_000L, 130_000L)
        assertTrue(pastEof is AppResult.Failure)
    }
}
