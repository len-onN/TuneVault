package com.personal.tunevault.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TimeFormattersTest {

    @Test
    fun `formatPrecise formats hours minutes seconds and tenths`() {
        assertEquals("00:00:00.0", TimeFormatters.formatPrecise(0L))
        assertEquals("00:00:00.0", TimeFormatters.formatPrecise(-500L))
        assertEquals("00:00:59.9", TimeFormatters.formatPrecise(59_999L))
        assertEquals("00:03:45.7", TimeFormatters.formatPrecise(225_780L))
        assertEquals("01:23:04.2", TimeFormatters.formatPrecise(4_984_250L))
    }

    @Test
    fun `formatDisplay omits hours when under one hour`() {
        assertEquals("00:00", TimeFormatters.formatDisplay(0L))
        assertEquals("04:09", TimeFormatters.formatDisplay(249_500L))
        assertEquals("59:59", TimeFormatters.formatDisplay(3_599_999L))
        assertEquals("1:00:00", TimeFormatters.formatDisplay(3_600_000L))
        assertEquals("2:15:08", TimeFormatters.formatDisplay(8_108_000L))
    }

    @Test
    fun `parseToMillis supports MM SS, H MM SS and fractional seconds`() {
        assertEquals(225_000L, TimeFormatters.parseToMillis("03:45"))
        assertEquals(3_661_000L, TimeFormatters.parseToMillis("1:01:01"))
        assertEquals(3_661_500L, TimeFormatters.parseToMillis("01:01:01.5"))
        assertEquals(3_661_050L, TimeFormatters.parseToMillis("01:01:01.05"))
        assertEquals(3_661_234L, TimeFormatters.parseToMillis("01:01:01.234"))
        assertEquals(0L, TimeFormatters.parseToMillis("0:00"))
    }

    @Test
    fun `parseToMillis supports comma decimal separator and surrounding whitespace`() {
        assertEquals(83_500L, TimeFormatters.parseToMillis("01:23,5"))
        assertEquals(180_200L, TimeFormatters.parseToMillis("00:03:00,2"))
        assertEquals(3_661_050L, TimeFormatters.parseToMillis("01:01:01,05"))
        assertEquals(3_661_234L, TimeFormatters.parseToMillis("01:01:01,234"))
        assertEquals(83_500L, TimeFormatters.parseToMillis("  01:23,5  "))
        assertEquals(225_000L, TimeFormatters.parseToMillis("\t03:45\n"))
    }

    @Test
    fun `parseToMillis rejects malformed timestamps`() {
        assertNull(TimeFormatters.parseToMillis(""))
        assertNull(TimeFormatters.parseToMillis("12:60"))
        assertNull(TimeFormatters.parseToMillis("12:60,5"))
        assertNull(TimeFormatters.parseToMillis("01:99:00"))
        assertNull(TimeFormatters.parseToMillis("01:23,"))
        assertNull(TimeFormatters.parseToMillis("01:23,1234"))
        assertNull(TimeFormatters.parseToMillis("01:23..5"))
        assertNull(TimeFormatters.parseToMillis("01:23.,5"))
        assertNull(TimeFormatters.parseToMillis("not-a-time"))
    }
}
