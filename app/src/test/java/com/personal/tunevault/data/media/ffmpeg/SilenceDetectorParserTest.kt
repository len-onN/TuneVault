package com.personal.tunevault.data.media.ffmpeg

import com.personal.tunevault.domain.model.SliceSegment
import com.personal.tunevault.domain.model.SlicingTimeline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SilenceDetectorParserTest {

    @Test
    fun `parse extracts standard ffmpeg silencedetect start and end pairs`() {
        val log = """
            [silencedetect @ 0x7a1234] silence_start: 0.000
            [silencedetect @ 0x7a1234] silence_end: 3.412 | silence_duration: 3.412
            [silencedetect @ 0x7a1234] silence_start: 70.500
            [silencedetect @ 0x7a1234] silence_end: 72.100 | silence_duration: 1.600
            [silencedetect @ 0x7a1234] silence_start: 233.900
            [silencedetect @ 0x7a1234] silence_end: 235.250 | silence_duration: 1.350
        """.trimIndent()

        val ranges = SilenceDetectorParser.parse(log)

        assertEquals(
            listOf(
                0L..3_412L,
                70_500L..72_100L,
                233_900L..235_250L
            ),
            ranges
        )
    }

    @Test
    fun `parse handles scientific notation, negative zero and orphan silence_end with duration`() {
        val log = """
            [silencedetect @ 0x1] silence_start: -0.00012
            [silencedetect @ 0x1] silence_end: 5.5e-1 | silence_duration: 0.55012
            [silencedetect @ 0x1] silence_end: 12.400 | silence_duration: 0.900
        """.trimIndent()

        val ranges = SilenceDetectorParser.parse(log)

        assertEquals(
            listOf(
                0L..550L,
                11_500L..12_400L
            ),
            ranges
        )
    }

    @Test
    fun `parse closes trailing silence_start when totalDurationMs is provided`() {
        val log = """
            [silencedetect @ 0x1] silence_start: 118.250
        """.trimIndent()

        assertTrue(SilenceDetectorParser.parse(log, totalDurationMs = null).isEmpty())
        assertEquals(
            listOf(118_250L..120_000L),
            SilenceDetectorParser.parse(log, totalDurationMs = 120_000L)
        )
    }

    @Test
    fun `parse integrates with SlicingTimeline snapToSilences using 150ms decay and 100ms attack`() {
        val log = """
            [silencedetect @ 0x1] silence_start: 60.000
            [silencedetect @ 0x1] silence_end: 62.000 | silence_duration: 2.000
        """.trimIndent()

        val silences = SilenceDetectorParser.parse(log)
        val timeline = SlicingTimeline(
            totalDurationMs = 120_000L,
            segments = listOf(
                SliceSegment("s1", 1, "Track 1", 0L, 60_800L),
                SliceSegment("s2", 2, "Track 2", 60_800L, 120_000L)
            )
        )

        val snapped = timeline.snapToSilences(silences, toleranceMs = 5_000L)

        // ADR-04 item 2: prev.end = sStart + 150ms, next.start = sEnd - 100ms.
        assertEquals(60_150L, snapped.segments[0].endMs)
        assertEquals(61_900L, snapped.segments[1].startMs)
    }
}
