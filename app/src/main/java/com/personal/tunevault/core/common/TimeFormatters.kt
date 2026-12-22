package com.personal.tunevault.core.common

import java.util.Locale

/**
 * Pure Kotlin formatting and parsing helpers for media durations and slicing studio timestamps.
 */
object TimeFormatters {

    private const val MS_PER_TENTH = 100L
    private const val MS_PER_SECOND = 1_000L
    private const val SECONDS_PER_MINUTE = 60L
    private const val SECONDS_PER_HOUR = 3_600L

    private val TIMESTAMP_REGEX = Regex("""^(?:(\d+):)?([0-5]?\d):([0-5]\d)(?:[.,](\d{1,3}))?$""")

    /**
     * Formats milliseconds as `HH:MM:SS.d` (tenths of a second, truncated toward zero
     * so displayed positions never exceed the actual track duration).
     */
    fun formatPrecise(durationMs: Long): String {
        val safeMs = durationMs.coerceAtLeast(0L)
        val totalSeconds = safeMs / MS_PER_SECOND
        val hours = totalSeconds / SECONDS_PER_HOUR
        val minutes = (totalSeconds % SECONDS_PER_HOUR) / SECONDS_PER_MINUTE
        val seconds = totalSeconds % SECONDS_PER_MINUTE
        val tenths = (safeMs % MS_PER_SECOND) / MS_PER_TENTH
        return String.format(Locale.US, "%02d:%02d:%02d.%d", hours, minutes, seconds, tenths)
    }

    /**
     * Formats milliseconds for compact UI display: `MM:SS` under one hour, `H:MM:SS` at or above one hour.
     */
    fun formatDisplay(durationMs: Long): String {
        val safeMs = durationMs.coerceAtLeast(0L)
        val totalSeconds = safeMs / MS_PER_SECOND
        val hours = totalSeconds / SECONDS_PER_HOUR
        val minutes = (totalSeconds % SECONDS_PER_HOUR) / SECONDS_PER_MINUTE
        val seconds = totalSeconds % SECONDS_PER_MINUTE
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    /**
     * Parses `MM:SS`, `H:MM:SS`, `HH:MM:SS.d`, or `HH:MM:SS.mmm` (accepting either `.` or `,`
     * as the decimal separator) into milliseconds, returning `null` if the string does not
     * represent a valid timestamp.
     */
    fun parseToMillis(raw: String): Long? {
        val match = TIMESTAMP_REGEX.matchEntire(raw.trim()) ?: return null
        val hours = match.groupValues[1].takeIf { it.isNotEmpty() }?.toLongOrNull() ?: 0L
        val minutes = match.groupValues[2].toLongOrNull() ?: return null
        val seconds = match.groupValues[3].toLongOrNull() ?: return null
        val fractionStr = match.groupValues[4]
        val fractionMs = if (fractionStr.isEmpty()) {
            0L
        } else {
            fractionStr.padEnd(3, '0').toLongOrNull() ?: return null
        }

        val totalSeconds = (hours * SECONDS_PER_HOUR) + (minutes * SECONDS_PER_MINUTE) + seconds
        return (totalSeconds * MS_PER_SECOND) + fractionMs
    }
}
