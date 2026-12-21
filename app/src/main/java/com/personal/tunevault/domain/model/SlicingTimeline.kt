package com.personal.tunevault.domain.model

import kotlin.math.abs

/**
 * Rich immutable domain model encapsulating all album slicing rules (RN-C03, RN-C04, RN-C05, ADR-04).
 *
 * Invariants guaranteed at all times:
 * - [totalDurationMs] is non-negative.
 * - Every segment satisfies `0 <= startMs < endMs <= totalDurationMs`.
 * - Adjacent segments never overlap (`segments[i].endMs <= segments[i + 1].startMs`), while gaps are allowed.
 *
 * Because every mutation returns a new instance, undo/redo works cleanly via an `ArrayDeque<SlicingTimeline>`.
 */
data class SlicingTimeline(
    val totalDurationMs: Long,
    val segments: List<SliceSegment>
) {
    init {
        require(totalDurationMs >= 0L) {
            "totalDurationMs cannot be negative: $totalDurationMs"
        }
        segments.forEachIndexed { index, segment ->
            require(segment.endMs <= totalDurationMs) {
                "Segment #$index endMs (${segment.endMs}) exceeds totalDurationMs ($totalDurationMs)"
            }
            if (index > 0) {
                val previous = segments[index - 1]
                require(previous.endMs <= segment.startMs) {
                    "Segments #${index - 1} (${previous.startMs}..${previous.endMs}) and #$index " +
                        "(${segment.startMs}..${segment.endMs}) overlap"
                }
            }
        }
    }

    /**
     * Adjusts `segments[index].startMs` by [deltaMs].
     * When [cascade] is true, shifts `index..lastIndex` together by the same clamped delta,
     * preserving earlier tracks and internal gaps (clamping only the final track's end if needed).
     */
    fun adjustStart(
        index: Int,
        deltaMs: Long,
        cascade: Boolean = false,
        minSegmentDurationMs: Long = DEFAULT_MIN_SEGMENT_DURATION_MS
    ): SlicingTimeline {
        requireValidIndex(index)
        require(minSegmentDurationMs >= 1L) { "minSegmentDurationMs must be >= 1" }
        if (deltaMs == 0L) return this

        val target = segments[index]
        val minStart = if (index == 0) 0L else segments[index - 1].endMs

        if (!cascade) {
            val minDuration = effectiveMinDuration(target, minSegmentDurationMs)
            val maxStart = (target.endMs - minDuration).coerceAtLeast(minStart)
            val newStart = (target.startMs + deltaMs).coerceIn(minStart, maxStart)
            if (newStart == target.startMs) return this

            val updated = segments.toMutableList()
            updated[index] = target.copy(startMs = newStart)
            return copy(segments = updated)
        }

        val last = segments.last()
        val lastMinDuration = effectiveMinDuration(last, minSegmentDurationMs)
        val minDelta = minStart - target.startMs
        val maxDelta = (totalDurationMs - lastMinDuration - last.startMs).coerceAtLeast(0L)
        val effectiveDelta = deltaMs.coerceIn(minDelta, maxDelta)
        if (effectiveDelta == 0L) return this

        val updated = segments.mapIndexed { i, segment ->
            if (i < index) {
                segment
            } else {
                val shiftedStart = segment.startMs + effectiveDelta
                val shiftedEnd = (segment.endMs + effectiveDelta).coerceAtMost(totalDurationMs)
                segment.copy(startMs = shiftedStart, endMs = shiftedEnd)
            }
        }
        return copy(segments = updated)
    }

    /**
     * Adjusts `segments[index].endMs` by [deltaMs].
     * When [cascade] is true, propagates the same clamped delta to `index + 1..lastIndex`,
     * preserving the gap between `index` and `index + 1` as well as all following gaps.
     */
    fun adjustEnd(
        index: Int,
        deltaMs: Long,
        cascade: Boolean = false,
        minSegmentDurationMs: Long = DEFAULT_MIN_SEGMENT_DURATION_MS
    ): SlicingTimeline {
        requireValidIndex(index)
        require(minSegmentDurationMs >= 1L) { "minSegmentDurationMs must be >= 1" }
        if (deltaMs == 0L) return this

        val target = segments[index]
        val minDuration = effectiveMinDuration(target, minSegmentDurationMs)

        if (!cascade) {
            val minEnd = target.startMs + minDuration
            val maxEnd = if (index == segments.lastIndex) {
                totalDurationMs
            } else {
                segments[index + 1].startMs
            }
            val newEnd = (target.endMs + deltaMs).coerceIn(minEnd, maxEnd.coerceAtLeast(minEnd))
            if (newEnd == target.endMs) return this

            val updated = segments.toMutableList()
            updated[index] = target.copy(endMs = newEnd)
            return copy(segments = updated)
        }

        val minDelta = (target.startMs + minDuration) - target.endMs
        val maxDelta = if (index == segments.lastIndex) {
            (totalDurationMs - target.endMs).coerceAtLeast(0L)
        } else {
            val last = segments.last()
            val lastMinDuration = effectiveMinDuration(last, minSegmentDurationMs)
            (totalDurationMs - lastMinDuration - last.startMs).coerceAtLeast(0L)
        }
        val effectiveDelta = deltaMs.coerceIn(minDelta, maxDelta)
        if (effectiveDelta == 0L) return this

        val updated = segments.mapIndexed { i, segment ->
            when {
                i < index -> segment
                i == index -> segment.copy(
                    endMs = (segment.endMs + effectiveDelta).coerceAtMost(totalDurationMs)
                )
                else -> segment.copy(
                    startMs = segment.startMs + effectiveDelta,
                    endMs = (segment.endMs + effectiveDelta).coerceAtMost(totalDurationMs)
                )
            }
        }
        return copy(segments = updated)
    }

    fun setStart(
        index: Int,
        newStartMs: Long,
        cascade: Boolean = false,
        minSegmentDurationMs: Long = DEFAULT_MIN_SEGMENT_DURATION_MS
    ): SlicingTimeline {
        requireValidIndex(index)
        return adjustStart(
            index = index,
            deltaMs = newStartMs - segments[index].startMs,
            cascade = cascade,
            minSegmentDurationMs = minSegmentDurationMs
        )
    }

    fun setEnd(
        index: Int,
        newEndMs: Long,
        cascade: Boolean = false,
        minSegmentDurationMs: Long = DEFAULT_MIN_SEGMENT_DURATION_MS
    ): SlicingTimeline {
        requireValidIndex(index)
        return adjustEnd(
            index = index,
            deltaMs = newEndMs - segments[index].endMs,
            cascade = cascade,
            minSegmentDurationMs = minSegmentDurationMs
        )
    }

    fun updateTitle(index: Int, newTitle: String): SlicingTimeline {
        requireValidIndex(index)
        val trimmed = newTitle.trim()
        if (trimmed == segments[index].title) return this
        val updated = segments.toMutableList()
        updated[index] = segments[index].copy(title = trimmed)
        return copy(segments = updated)
    }

    fun splitSegment(
        index: Int,
        splitPointMs: Long,
        secondTitle: String? = null
    ): SlicingTimeline {
        requireValidIndex(index)
        val target = segments[index]
        require(splitPointMs > target.startMs && splitPointMs < target.endMs) {
            "splitPointMs ($splitPointMs) must be strictly inside (${target.startMs}, ${target.endMs})"
        }

        val existingIds = segments.mapTo(mutableSetOf()) { it.id }
        val newId = generateUniqueSplitId(target.id, splitPointMs, existingIds)
        val firstHalf = target.copy(endMs = splitPointMs)
        val secondHalf = SliceSegment(
            id = newId,
            trackNumber = target.trackNumber + 1,
            title = secondTitle?.trim()?.takeIf { it.isNotEmpty() } ?: "${target.title} (2)",
            startMs = splitPointMs,
            endMs = target.endMs
        )

        val updated = buildList(segments.size + 1) {
            addAll(segments.subList(0, index))
            add(firstHalf)
            add(secondHalf)
            addAll(segments.subList(index + 1, segments.size))
        }
        return copy(segments = renumber(updated))
    }

    fun removeSegment(index: Int): SlicingTimeline {
        requireValidIndex(index)
        val updated = segments.filterIndexed { i, _ -> i != index }
        return copy(segments = renumber(updated))
    }

    fun mergeWithNext(index: Int): SlicingTimeline {
        require(index in 0 until segments.lastIndex) {
            "Cannot merge segment at index $index (valid range: 0..${segments.lastIndex - 1})"
        }
        val first = segments[index]
        val second = segments[index + 1]
        val merged = first.copy(endMs = second.endMs)

        val updated = buildList(segments.size - 1) {
            addAll(segments.subList(0, index))
            add(merged)
            addAll(segments.subList(index + 2, segments.size))
        }
        return copy(segments = renumber(updated))
    }

    /**
     * Snaps segment boundaries to nearby silence intervals within [toleranceMs] (ADR-04 item 2):
     * - Previous segment end: `minOf(sEnd, sStart + 150ms)` (preserves natural decay).
     * - Next segment start: `maxOf(sStart, sEnd - 100ms)` (avoids cutting the initial attack).
     *
     * Outer boundaries are snapped only when a silence sits anchored to track start (`0ms`)
     * or track end (`totalDurationMs`) to avoid clipping intentional opening/closing pauses.
     */
    fun snapToSilences(
        silences: List<LongRange>,
        toleranceMs: Long = DEFAULT_SNAP_TOLERANCE_MS
    ): SlicingTimeline {
        if (segments.isEmpty() || silences.isEmpty() || toleranceMs < 0L) return this

        val validSilences = silences
            .mapNotNull { range ->
                val start = range.first.coerceAtLeast(0L)
                val end = range.last.coerceAtMost(totalDurationMs)
                if (end > start) start..end else null
            }
            .sortedBy { it.first }

        if (validSilences.isEmpty()) return this

        val updated = segments.toMutableList()

        // Leading silence anchored at start of file.
        val first = updated.first()
        val leadingSilence = validSilences
            .filter { it.first <= OUTER_ANCHOR_THRESHOLD_MS && it.first <= first.startMs }
            .filter { distanceToPoint(it, first.startMs) <= toleranceMs }
            .minByOrNull { distanceToPoint(it, first.startMs) }
        if (leadingSilence != null) {
            val snappedStart = maxOf(leadingSilence.first, leadingSilence.last - SILENCE_ATTACK_MS)
            if (snappedStart in 0L until first.endMs) {
                updated[0] = first.copy(startMs = snappedStart)
            }
        }

        // Internal track boundaries.
        for (i in 0 until updated.lastIndex) {
            val prev = updated[i]
            val next = updated[i + 1]
            val silence = findBestSilenceForBoundary(
                silences = validSilences,
                prevEndMs = prev.endMs,
                nextStartMs = next.startMs,
                toleranceMs = toleranceMs
            ) ?: continue

            var snappedEnd = minOf(silence.last, silence.first + SILENCE_DECAY_MS)
            var snappedStart = maxOf(silence.first, silence.last - SILENCE_ATTACK_MS)

            // Guard very short silences (< decay + attack) so snapped boundaries never cross.
            if (snappedEnd > snappedStart) {
                val midpoint = silence.first + ((silence.last - silence.first) / 2L)
                snappedEnd = midpoint
                snappedStart = midpoint
            }

            if (snappedEnd > prev.startMs && snappedStart < next.endMs && snappedEnd <= snappedStart) {
                updated[i] = prev.copy(endMs = snappedEnd)
                updated[i + 1] = next.copy(startMs = snappedStart)
            }
        }

        // Trailing silence anchored at end of file.
        val lastIndex = updated.lastIndex
        val last = updated[lastIndex]
        val trailingSilence = validSilences
            .filter {
                it.last >= (totalDurationMs - OUTER_ANCHOR_THRESHOLD_MS).coerceAtLeast(0L) &&
                    it.last >= last.endMs
            }
            .filter { distanceToPoint(it, last.endMs) <= toleranceMs }
            .minByOrNull { distanceToPoint(it, last.endMs) }
        if (trailingSilence != null) {
            val snappedEnd = minOf(trailingSilence.last, trailingSilence.first + SILENCE_DECAY_MS)
            if (snappedEnd > last.startMs && snappedEnd <= totalDurationMs) {
                updated[lastIndex] = last.copy(endMs = snappedEnd)
            }
        }

        return if (updated == segments) this else copy(segments = updated)
    }

    private fun requireValidIndex(index: Int) {
        require(index in segments.indices) {
            "Segment index $index out of bounds for size ${segments.size}"
        }
    }

    private fun effectiveMinDuration(segment: SliceSegment, requestedMinMs: Long): Long =
        minOf(requestedMinMs, segment.durationMs)

    private fun renumber(list: List<SliceSegment>): List<SliceSegment> =
        list.mapIndexed { idx, segment ->
            val expectedTrackNumber = idx + 1
            if (segment.trackNumber == expectedTrackNumber) {
                segment
            } else {
                segment.copy(trackNumber = expectedTrackNumber)
            }
        }

    private fun generateUniqueSplitId(
        baseId: String,
        splitPointMs: Long,
        existingIds: Set<String>
    ): String {
        val candidate = "${baseId}_split_$splitPointMs"
        if (candidate !in existingIds) return candidate
        var suffix = 2
        while ("${candidate}_$suffix" in existingIds) {
            suffix++
        }
        return "${candidate}_$suffix"
    }

    private fun findBestSilenceForBoundary(
        silences: List<LongRange>,
        prevEndMs: Long,
        nextStartMs: Long,
        toleranceMs: Long
    ): LongRange? {
        return silences
            .map { range -> range to distanceToBoundary(range, prevEndMs, nextStartMs) }
            .filter { (_, distance) -> distance <= toleranceMs }
            .minWithOrNull(
                compareBy<Pair<LongRange, Long>> { it.second }
                    .thenByDescending { it.first.last - it.first.first }
            )
            ?.first
    }

    private fun distanceToBoundary(range: LongRange, prevEndMs: Long, nextStartMs: Long): Long = when {
        range.last < prevEndMs -> prevEndMs - range.last
        range.first > nextStartMs -> range.first - nextStartMs
        else -> 0L
    }

    private fun distanceToPoint(range: LongRange, pointMs: Long): Long = when {
        pointMs < range.first -> range.first - pointMs
        pointMs > range.last -> pointMs - range.last
        else -> abs(0L)
    }

    companion object {
        const val DEFAULT_MIN_SEGMENT_DURATION_MS = 100L
        const val DEFAULT_SNAP_TOLERANCE_MS = 5_000L
        const val SILENCE_DECAY_MS = 150L
        const val SILENCE_ATTACK_MS = 100L
        private const val OUTER_ANCHOR_THRESHOLD_MS = 200L

        /**
         * Builds a valid non-overlapping [SlicingTimeline] from parsed [TimeSegment] items.
         */
        fun fromTimeSegments(
            timeSegments: List<TimeSegment>,
            totalDurationMs: Long,
            idPrefix: String = "seg"
        ): SlicingTimeline {
            require(totalDurationMs >= 0L) {
                "totalDurationMs cannot be negative: $totalDurationMs"
            }
            if (timeSegments.isEmpty() || totalDurationMs == 0L) {
                return SlicingTimeline(totalDurationMs = totalDurationMs, segments = emptyList())
            }

            val sorted = timeSegments
                .filter { it.startMs < totalDurationMs }
                .sortedBy { it.startMs }
                .distinctBy { it.startMs }

            val built = mutableListOf<SliceSegment>()
            for (i in sorted.indices) {
                val current = sorted[i]
                val nextStart = sorted.getOrNull(i + 1)?.startMs ?: totalDurationMs
                val rawEnd = current.endMs ?: nextStart
                val clampedEnd = rawEnd.coerceAtMost(nextStart).coerceAtMost(totalDurationMs)
                if (clampedEnd > current.startMs) {
                    built += SliceSegment(
                        id = "${idPrefix}_${built.size + 1}_${current.startMs}",
                        trackNumber = built.size + 1,
                        title = current.title.ifBlank { "Track ${built.size + 1}" },
                        startMs = current.startMs,
                        endMs = clampedEnd
                    )
                }
            }
            return SlicingTimeline(totalDurationMs = totalDurationMs, segments = built)
        }
    }
}
