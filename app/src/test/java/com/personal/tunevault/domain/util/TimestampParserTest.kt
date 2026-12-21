package com.personal.tunevault.domain.util

import com.personal.tunevault.domain.model.SegmentSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimestampParserTest {

    @Test
    fun `parses standard MM SS and H MM SS formats with computed endMs`() {
        val input = """
            Album Tracklist:
            00:00 Speak to Me
            01:08 Breathe (In the Air)
            03:57 On the Run
            1:02:34 Encore Live
            Enjoy the music!
        """.trimIndent()

        val result = TimestampParser.parse(input, totalDurationMs = 4_000_000L)

        assertEquals(4, result.size)
        assertEquals("Speak to Me", result[0].title)
        assertEquals(0L, result[0].startMs)
        assertEquals(68_000L, result[0].endMs)

        assertEquals("Breathe (In the Air)", result[1].title)
        assertEquals(68_000L, result[1].startMs)
        assertEquals(237_000L, result[1].endMs)

        assertEquals("On the Run", result[2].title)
        assertEquals(237_000L, result[2].startMs)
        assertEquals(3_754_000L, result[2].endMs)

        assertEquals("Encore Live", result[3].title)
        assertEquals(3_754_000L, result[3].startMs)
        assertEquals(4_000_000L, result[3].endMs)
    }

    @Test
    fun `parses bracketed parenthesized and separator variations`() {
        val input = """
            [00:00] Intro
            (02:15) - Verse One
            04:30 – Chorus
            06:45 | Bridge
            09:00: Outro
        """.trimIndent()

        val result = TimestampParser.parse(input)

        assertEquals(5, result.size)
        assertEquals(listOf("Intro", "Verse One", "Chorus", "Bridge", "Outro"), result.map { it.title })
        assertEquals(listOf(0L, 135_000L, 270_000L, 405_000L, 540_000L), result.map { it.startMs })
        assertNull(result.last().endMs)
    }

    @Test
    fun `parses timestamps at end of line and strips numbering prefixes`() {
        val input = """
            01. Speak to Me - 00:00
            02. Breathe [01:08]
            03) On the Run (03:57)
            04 - 1999 07:32
            Track 05: 21 Guns - 10:00
        """.trimIndent()

        val result = TimestampParser.parse(input)

        assertEquals(5, result.size)
        assertEquals("Speak to Me", result[0].title)
        assertEquals(0L, result[0].startMs)
        assertEquals("Breathe", result[1].title)
        assertEquals(68_000L, result[1].startMs)
        assertEquals("On the Run", result[2].title)
        assertEquals(237_000L, result[2].startMs)
        // Ensures numeric song titles are preserved intact.
        assertEquals("1999", result[3].title)
        assertEquals(452_000L, result[3].startMs)
        assertEquals("21 Guns", result[4].title)
        assertEquals(600_000L, result[4].startMs)
    }

    @Test
    fun `parses numbered lines where timestamp precedes title`() {
        val input = """
            01. 00:00 - Opening
            2) [02:30] Second Movement
            #03 05:10 Finale
        """.trimIndent()

        val result = TimestampParser.parse(input, source = SegmentSource.USER_MANUAL)
        assertEquals(2, result.size) // "#03 05:10 Finale" has no punctuation after #03; first two match cleanly
        assertEquals("Opening", result[0].title)
        assertEquals(0L, result[0].startMs)
        assertEquals("Second Movement", result[1].title)
        assertEquals(150_000L, result[1].startMs)
        assertEquals(SegmentSource.USER_MANUAL, result[0].source)
    }

    @Test
    fun `parses explicit time ranges in leading and trailing forms`() {
        val input = """
            00:00 - 02:30 Intro Theme
            01. Main Solo (03:00 - 06:45)
        """.trimIndent()

        val result = TimestampParser.parse(input)

        assertEquals(2, result.size)
        assertEquals("Intro Theme", result[0].title)
        assertEquals(0L, result[0].startMs)
        assertEquals(150_000L, result[0].endMs)

        assertEquals("Main Solo", result[1].title)
        assertEquals(180_000L, result[1].startMs)
        assertEquals(405_000L, result[1].endMs)
    }

    @Test
    fun `ignores prose lines urls standalone timestamps and malformed times`() {
        val input = """
            Gravado às 22:30 no estúdio em 2024.
            https://www.youtube.com/watch?v=dQw4w9WgXcQ
            03:45
            12:30am coffee break
            99:99 invalid track
            00:00 Real First Track
            04:20 Real Second Track
        """.trimIndent()

        val result = TimestampParser.parse(input)

        assertEquals(2, result.size)
        assertEquals("Real First Track", result[0].title)
        assertEquals("Real Second Track", result[1].title)
    }

    @Test
    fun `discards entries starting at or after totalDurationMs`() {
        val input = """
            00:00 Track A
            05:00 Track B
            10:00 Out of Bounds
        """.trimIndent()

        val result = TimestampParser.parse(input, totalDurationMs = 600_000L)
        assertEquals(2, result.size)
        assertEquals("Track B", result[1].title)
        assertEquals(600_000L, result[1].endMs)
    }

    @Test
    fun `preserves H MM SS at end of line without truncating hour digit`() {
        val result = TimestampParser.parse("Epic Finale 1:02:34")
        assertEquals(1, result.size)
        assertEquals("Epic Finale", result[0].title)
        assertEquals(3_754_000L, result[0].startMs)
    }

    @Test
    fun `isValidTracklistComment requires strictly increasing order in source text`() {
        val validComment = """
            Tracklist pra galera:
            00:00 Intro
            03:15 Faixa Dois
            07:40 Faixa Tres
            Valeu demais!
        """.trimIndent()
        assertTrue(TimestampParser.isValidTracklistComment(validComment))
        assertEquals(3, TimestampParser.parseStrictlyIncreasing(validComment).size)

        val outOfOrder = """
            15:20 melhor solo
            02:10 melhor intro
        """.trimIndent()
        assertFalse(TimestampParser.isValidTracklistComment(outOfOrder))
        assertTrue(TimestampParser.parseStrictlyIncreasing(outOfOrder).isEmpty())

        val singleTimestamp = "04:12 que música incrível!"
        assertFalse(TimestampParser.isValidTracklistComment(singleTimestamp))
    }
}
