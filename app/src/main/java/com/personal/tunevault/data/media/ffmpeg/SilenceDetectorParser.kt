package com.personal.tunevault.data.media.ffmpeg

import kotlin.math.roundToLong

/**
 * Pure Kotlin parser for FFmpeg `silencedetect` log output (ADR-04 item 2).
 */
object SilenceDetectorParser {

    private const val NUMBER_PATTERN = """-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?"""

    private val SILENCE_START_REGEX = Regex("""silence_start:\s*($NUMBER_PATTERN)""")
    private val SILENCE_END_REGEX = Regex(
        """silence_end:\s*($NUMBER_PATTERN)(?:\s*\|\s*silence_duration:\s*($NUMBER_PATTERN))?"""
    )

    /**
     * Parses `silence_start` / `silence_end` pairs from FFmpeg logs into sorted millisecond ranges.
     */
    fun parse(
        ffmpegOutput: String,
        totalDurationMs: Long? = null
    ): List<LongRange> {
        if (ffmpegOutput.isBlank()) return emptyList()

        val ranges = mutableListOf<LongRange>()
        var pendingStartMs: Long? = null

        for (line in ffmpegOutput.lineSequence()) {
            val startMatch = SILENCE_START_REGEX.find(line)
            if (startMatch != null) {
                val startSec = startMatch.groupValues[1].toDoubleOrNull()
                if (startSec != null) {
                    pendingStartMs = secondsToMillis(startSec)
                }
            }

            val endMatch = SILENCE_END_REGEX.find(line)
            if (endMatch != null) {
                val endSec = endMatch.groupValues[1].toDoubleOrNull() ?: continue
                val endMs = secondsToMillis(endSec)
                val durationMs = endMatch.groupValues
                    .getOrNull(2)
                    ?.takeIf { it.isNotEmpty() }
                    ?.toDoubleOrNull()
                    ?.let(::secondsToMillis)

                val startMs = pendingStartMs ?: durationMs?.let { (endMs - it).coerceAtLeast(0L) }
                pendingStartMs = null

                if (startMs != null && endMs > startMs) {
                    val clampedEnd = totalDurationMs?.let { minOf(endMs, it) } ?: endMs
                    if (clampedEnd > startMs) {
                        ranges += startMs..clampedEnd
                    }
                }
            }
        }

        val openStart = pendingStartMs
        if (openStart != null && totalDurationMs != null && totalDurationMs > openStart) {
            ranges += openStart..totalDurationMs
        }

        return ranges.sortedBy { it.first }
    }

    private fun secondsToMillis(seconds: Double): Long =
        (seconds * 1_000.0).roundToLong().coerceAtLeast(0L)
}
