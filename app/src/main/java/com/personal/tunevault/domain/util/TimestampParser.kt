package com.personal.tunevault.domain.util

import com.personal.tunevault.core.common.TimeFormatters
import com.personal.tunevault.domain.model.SegmentSource
import com.personal.tunevault.domain.model.TimeSegment

/**
 * Pure Kotlin parser that extracts ordered [TimeSegment] lists from YouTube descriptions,
 * comments, or free-form pasted tracklists (RN-B01, RN-B02, RN-B04, RN-E04).
 */
object TimestampParser {

    private const val TIME_PATTERN = """(?<![:\d])(?:(?:\d{1,2}:[0-5]\d:[0-5]\d)|(?:[0-5]?\d:[0-5]\d))(?!(?::\d)|\d)"""
    private const val RANGE_SEP = """(?:\s*[-–—~→]\s*|\s+to\s+)"""
    private const val TRACK_PREFIX_IN_LINE = """(?:(?:track|faixa)\s*)?(?:#\s*)?\d{1,3}(?:[\.\)]\s*|\s*[-–—|:]\s+)"""

    private val LEADING_RANGE_REGEX = Regex(
        """^(?:$TRACK_PREFIX_IN_LINE)?[\[\(]?($TIME_PATTERN)$RANGE_SEP($TIME_PATTERN)[\]\)]?(?:\s*[-–—|:•·.]?\s*)(.+)$""",
        RegexOption.IGNORE_CASE
    )

    private val TRAILING_RANGE_REGEX = Regex(
        """^(.+?)(?:\s*[-–—|:•·]?\s*)[\[\(]?($TIME_PATTERN)$RANGE_SEP($TIME_PATTERN)[\]\)]?$""",
        RegexOption.IGNORE_CASE
    )

    private val LEADING_TIMESTAMP_REGEX = Regex(
        """^(?:$TRACK_PREFIX_IN_LINE)?(?:\[($TIME_PATTERN)\]|\(($TIME_PATTERN)\)|($TIME_PATTERN))(\s*[-–—|:•·.]?\s*)(.+)$""",
        RegexOption.IGNORE_CASE
    )

    private val TRAILING_TIMESTAMP_REGEX = Regex(
        """^(.+?)(?:\s*[-–—|:•·]\s*|\s+)(?:\[($TIME_PATTERN)\]|\(($TIME_PATTERN)\)|($TIME_PATTERN))$"""
    )

    private val LEADING_NOISE_REGEX = Regex("""^[\s\-–—|:•·]+""")
    private val TRAILING_NOISE_REGEX = Regex("""[\s\-–—|:•·]+$""")
    private val LEADING_TRACK_NUMBER_REGEX = Regex(
        """^(?:(?:track|faixa)\s*#?\s*\d{1,3}\s*(?:[\.\)\-–—|:]\s*|\s+)|#?\d{1,3}(?:[\.\)]\s+|\s+[-–—|:]\s+|\s*[-–—|:]\s+))""",
        RegexOption.IGNORE_CASE
    )
    private val EMPTY_BRACKETS_REGEX = Regex("""\(\s*\)|\[\s*\]""")
    private val URL_LINE_REGEX = Regex("""^https?://\S+$""", RegexOption.IGNORE_CASE)

    /**
     * Parses [rawText] into sorted, deduplicated [TimeSegment] items.
     *
     * Entries with `startMs >= totalDurationMs` (when [totalDurationMs] is provided) are discarded.
     * Missing `endMs` values are filled with the next segment's `startMs`, and the final segment
     * uses [totalDurationMs] when available (or `null` otherwise).
     */
    fun parse(
        rawText: String,
        source: SegmentSource = SegmentSource.YOUTUBE_DESCRIPTION,
        totalDurationMs: Long? = null
    ): List<TimeSegment> {
        if (rawText.isBlank()) return emptyList()

        val rawEntries = extractRawEntries(rawText)
        if (rawEntries.isEmpty()) return emptyList()

        val filtered = rawEntries
            .filter { entry -> totalDurationMs == null || entry.startMs < totalDurationMs }
            .sortedBy { it.startMs }
            .distinctBy { it.startMs }

        return filtered.mapIndexed { index, entry ->
            val nextStart = filtered.getOrNull(index + 1)?.startMs
            val candidateEnd = entry.explicitEndMs ?: nextStart ?: totalDurationMs
            val boundedEnd = candidateEnd?.let { rawEnd ->
                var result = rawEnd
                if (nextStart != null) result = minOf(result, nextStart)
                if (totalDurationMs != null) result = minOf(result, totalDurationMs)
                result.takeIf { it > entry.startMs }
            }
            TimeSegment(
                title = entry.title,
                startMs = entry.startMs,
                endMs = boundedEnd,
                source = source
            )
        }
    }

    /**
     * Returns true when [rawText] contains at least [minSegments] timestamped lines
     * appearing in strictly increasing order (used to filter YouTube comments per RN-B02).
     */
    fun isValidTracklistComment(rawText: String, minSegments: Int = 2): Boolean {
        if (rawText.isBlank() || minSegments < 1) return false
        val entries = extractRawEntries(rawText)
        if (entries.size < minSegments) return false
        return entries.zipWithNext().all { (prev, next) -> next.startMs > prev.startMs }
    }

    /**
     * Parses [rawText] only if its timestamped lines appear in strictly increasing order
     * and meet [minSegments]; otherwise returns an empty list.
     */
    fun parseStrictlyIncreasing(
        rawText: String,
        source: SegmentSource = SegmentSource.YOUTUBE_COMMENT,
        totalDurationMs: Long? = null,
        minSegments: Int = 2
    ): List<TimeSegment> {
        if (!isValidTracklistComment(rawText, minSegments)) return emptyList()
        return parse(rawText = rawText, source = source, totalDurationMs = totalDurationMs)
    }

    private fun extractRawEntries(rawText: String): List<RawEntry> {
        val entries = mutableListOf<RawEntry>()
        for (rawLine in rawText.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || URL_LINE_REGEX.matches(line)) continue
            parseLine(line)?.let { entries += it }
        }
        return entries
    }

    private fun parseLine(line: String): RawEntry? {
        // 1. Leading range: "00:00 - 03:45 Intro" or "[00:00–03:45] Intro"
        LEADING_RANGE_REGEX.matchEntire(line)?.let { match ->
            val startMs = TimeFormatters.parseToMillis(match.groupValues[1]) ?: return null
            val endMs = TimeFormatters.parseToMillis(match.groupValues[2]) ?: return null
            val title = cleanTitle(match.groupValues[3])
            if (title.isNotEmpty() && endMs > startMs) {
                return RawEntry(title = title, startMs = startMs, explicitEndMs = endMs)
            }
        }

        // 2. Trailing range: "01. Intro (00:00 - 03:45)"
        TRAILING_RANGE_REGEX.matchEntire(line)?.let { match ->
            val title = cleanTitle(match.groupValues[1])
            val startMs = TimeFormatters.parseToMillis(match.groupValues[2]) ?: return null
            val endMs = TimeFormatters.parseToMillis(match.groupValues[3]) ?: return null
            if (title.isNotEmpty() && endMs > startMs) {
                return RawEntry(title = title, startMs = startMs, explicitEndMs = endMs)
            }
        }

        // 3. Leading timestamp: "00:00 Intro", "[03:45] Horizon", "01. (1:02:34) Encore"
        LEADING_TIMESTAMP_REGEX.matchEntire(line)?.let { match ->
            val timeToken = firstNonEmptyGroup(match, 1, 2, 3) ?: return null
            val bracketed = match.groupValues[1].isNotEmpty() || match.groupValues[2].isNotEmpty()
            val separator = match.groupValues[4]
            val rawRemainder = match.groupValues[5]
            if (rawRemainder.isBlank()) return null

            // Require whitespace or punctuation after an unbracketed timestamp so "00:00am" is rejected.
            val startsCleanly = bracketed || separator.isNotEmpty()
            if (!startsCleanly) return null

            val startMs = TimeFormatters.parseToMillis(timeToken) ?: return null
            val title = cleanTitle(rawRemainder)
            if (title.isNotEmpty()) {
                return RawEntry(title = title, startMs = startMs, explicitEndMs = null)
            }
        }

        // 4. Trailing timestamp: "01. Opening Theme - 00:00", "Horizon [03:45]", "Nocturne (06:53)"
        TRAILING_TIMESTAMP_REGEX.matchEntire(line)?.let { match ->
            val timeToken = firstNonEmptyGroup(match, 2, 3, 4) ?: return null
            val startMs = TimeFormatters.parseToMillis(timeToken) ?: return null
            val title = cleanTitle(match.groupValues[1])
            if (title.isNotEmpty()) {
                return RawEntry(title = title, startMs = startMs, explicitEndMs = null)
            }
        }

        return null
    }

    private fun firstNonEmptyGroup(match: MatchResult, vararg indices: Int): String? {
        for (index in indices) {
            val value = match.groupValues[index]
            if (value.isNotEmpty()) return value
        }
        return null
    }

    private fun cleanTitle(raw: String): String {
        var title = raw
            .replace(EMPTY_BRACKETS_REGEX, "")
            .trim()
            .replace(LEADING_NOISE_REGEX, "")
            .replace(TRAILING_NOISE_REGEX, "")

        // Remove track numbering prefixes like "01. ", "1) ", "01 - ", "Track 02: "
        // without corrupting titles such as "1999", "21 Guns", or "4th of July".
        var previous: String
        do {
            previous = title
            title = title
                .replace(LEADING_TRACK_NUMBER_REGEX, "")
                .replace(LEADING_NOISE_REGEX, "")
                .trim()
        } while (title != previous && title.isNotEmpty())

        title = title.replace(TRAILING_NOISE_REGEX, "").trim()
        return title
    }

    private data class RawEntry(
        val title: String,
        val startMs: Long,
        val explicitEndMs: Long?
    )
}
