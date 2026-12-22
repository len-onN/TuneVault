package com.personal.tunevault.domain.model

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import kotlin.math.abs

/**
 * Defines how [SlicingTimeline.editSegment] handles boundary interactions with neighboring tracks.
 */
enum class SegmentBoundaryMode {
    /** Ajusta automaticamente a fronteira da faixa imediatamente anterior/seguinte quando a edição avança sobre ela (mantendo duração mínima). */
    ADJUST_ADJACENT,
    /** Desloca as faixas seguintes (index + 1 .. lastIndex) pelo delta aplicado ao fim, preservando hiatos/durações subsequentes. */
    CASCADE_FOLLOWING,
    /** Mantém vizinhos intactos; retorna falha diagnóstica se houver qualquer colisão com faixa adjacente. */
    STRICT_NO_OVERLAP
}

/**
 * Outcome returned by [SlicingTimeline.editSegment], indicating which neighbor adjustments occurred.
 */
data class SegmentEditOutcome(
    val timeline: SlicingTimeline,
    val adjustedAdjacentBoundary: Boolean = false,
    val cascadedFollowingCount: Int = 0
)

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

    val hasReferenceDurations: Boolean
        get() = segments.isNotEmpty() && segments.any { it.referenceDurationMs != null }

    val hasEstimatedDurations: Boolean
        get() = segments.any { it.isDurationEstimated }

    val officialTotalDurationMs: Long?
        get() = if (hasReferenceDurations) {
            segments.sumOf { it.referenceDurationMs ?: it.durationMs }
        } else {
            null
        }

    val durationDeltaMs: Long?
        get() = officialTotalDurationMs
            ?.takeIf { totalDurationMs > 0L }
            ?.let { totalDurationMs - it }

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

    /**
     * Edição direta e atômica de título, início e fim (RN-C07 / ADR-04 item 4).
     * Nunca faz clamp silencioso: retorna [AppResult.Failure] com mensagem diagnóstica quando
     * a operação violaria a duração mínima de uma faixa vizinha ou o limite total do áudio.
     */
    fun editSegment(
        index: Int,
        newTitle: String,
        newStartMs: Long,
        newEndMs: Long,
        boundaryMode: SegmentBoundaryMode = SegmentBoundaryMode.ADJUST_ADJACENT,
        minSegmentDurationMs: Long = DEFAULT_MIN_SEGMENT_DURATION_MS
    ): AppResult<SegmentEditOutcome, DomainError.InvalidInput> {
        if (index !in segments.indices) {
            return AppResult.Failure(
                DomainError.InvalidInput("Faixa selecionada não encontrada na timeline.")
            )
        }
        if (minSegmentDurationMs < 1L) {
            return AppResult.Failure(
                DomainError.InvalidInput("A duração mínima da faixa deve ser positiva.")
            )
        }
        if (newStartMs < 0L) {
            return AppResult.Failure(
                DomainError.InvalidInput("O tempo inicial não pode ser negativo.")
            )
        }
        if (newEndMs <= newStartMs) {
            return AppResult.Failure(
                DomainError.InvalidInput("O tempo final deve ser maior que o inicial.")
            )
        }
        if (newEndMs > totalDurationMs) {
            return AppResult.Failure(
                DomainError.InvalidInput(
                    "O tempo final não pode exceder a duração do áudio (${formatTimestamp(totalDurationMs)})."
                )
            )
        }

        val target = segments[index]
        val boundariesChanged = newStartMs != target.startMs || newEndMs != target.endMs
        val requiredTargetMin = minOf(minSegmentDurationMs, totalDurationMs.coerceAtLeast(1L))
        if (boundariesChanged && (newEndMs - newStartMs) < requiredTargetMin) {
            return AppResult.Failure(
                DomainError.InvalidInput(
                    "A faixa deve ter pelo menos ${formatSeconds(requiredTargetMin)} de duração."
                )
            )
        }

        val updated = segments.toMutableList()
        var adjustedAdjacent = false
        var cascadedFollowingCount = 0

        if (index > 0) {
            val prev = segments[index - 1]
            if (newStartMs < prev.endMs) {
                if (boundaryMode == SegmentBoundaryMode.STRICT_NO_OVERLAP) {
                    return AppResult.Failure(
                        DomainError.InvalidInput(
                            "O início (${formatTimestamp(newStartMs)}) invade a faixa anterior #${prev.trackNumber} " +
                                "(termina em ${formatTimestamp(prev.endMs)})."
                        )
                    )
                }
                val prevMinEnd = prev.startMs + effectiveMinDuration(prev, minSegmentDurationMs)
                if (newStartMs < prevMinEnd) {
                    return AppResult.Failure(
                        DomainError.InvalidInput(
                            "O início (${formatTimestamp(newStartMs)}) invade demais a faixa anterior #${prev.trackNumber} " +
                                "(mínimo permitido: ${formatTimestamp(prevMinEnd)})."
                        )
                    )
                }
                updated[index - 1] = prev.copy(endMs = newStartMs)
                adjustedAdjacent = true
            }
        }

        if (index < segments.lastIndex) {
            when (boundaryMode) {
                SegmentBoundaryMode.ADJUST_ADJACENT -> {
                    val next = segments[index + 1]
                    if (newEndMs > next.startMs) {
                        val nextMaxStart = next.endMs - effectiveMinDuration(next, minSegmentDurationMs)
                        if (newEndMs > nextMaxStart) {
                            return AppResult.Failure(
                                DomainError.InvalidInput(
                                    "O fim (${formatTimestamp(newEndMs)}) invade demais a próxima faixa #${next.trackNumber} " +
                                        "(máximo permitido: ${formatTimestamp(nextMaxStart)})."
                                )
                            )
                        }
                        updated[index + 1] = next.copy(startMs = newEndMs)
                        adjustedAdjacent = true
                    }
                }

                SegmentBoundaryMode.CASCADE_FOLLOWING -> {
                    val deltaEnd = newEndMs - target.endMs
                    if (deltaEnd != 0L) {
                        if (deltaEnd > 0L) {
                            val last = segments.last()
                            val lastMinDuration = effectiveMinDuration(last, minSegmentDurationMs)
                            val maxDelta = totalDurationMs - lastMinDuration - last.startMs
                            if (deltaEnd > maxDelta) {
                                val excessMs = deltaEnd - maxDelta
                                return AppResult.Failure(
                                    DomainError.InvalidInput(
                                        "Não há espaço no fim do áudio para propagar as faixas seguintes " +
                                            "(+${formatSeconds(excessMs)} além do limite ${formatTimestamp(totalDurationMs)})."
                                    )
                                )
                            }
                        }
                        for (i in (index + 1)..segments.lastIndex) {
                            val follower = segments[i]
                            updated[i] = follower.copy(
                                startMs = follower.startMs + deltaEnd,
                                endMs = (follower.endMs + deltaEnd).coerceAtMost(totalDurationMs)
                            )
                        }
                        cascadedFollowingCount = segments.lastIndex - index
                    }
                }

                SegmentBoundaryMode.STRICT_NO_OVERLAP -> {
                    val next = segments[index + 1]
                    if (newEndMs > next.startMs) {
                        return AppResult.Failure(
                            DomainError.InvalidInput(
                                "O fim (${formatTimestamp(newEndMs)}) invade a próxima faixa #${next.trackNumber} " +
                                    "(inicia em ${formatTimestamp(next.startMs)})."
                            )
                        )
                    }
                }
            }
        }

        val resolvedTitle = newTitle.trim().ifEmpty { target.title }
        updated[index] = target.copy(
            title = resolvedTitle,
            startMs = newStartMs,
            endMs = newEndMs
        )

        val newTimeline = if (updated == segments) this else copy(segments = updated)
        return AppResult.Success(
            SegmentEditOutcome(
                timeline = newTimeline,
                adjustedAdjacentBoundary = adjustedAdjacent,
                cascadedFollowingCount = cascadedFollowingCount
            )
        )
    }

    /**
     * Insere uma nova faixa em ordem cronológica preservando IDs e durações de referência das
     * demais faixas, falhando explicitamente em caso de sobreposição (sem descarte silencioso).
     */
    fun insertSegment(
        title: String,
        startMs: Long,
        endMs: Long,
        minSegmentDurationMs: Long = DEFAULT_MIN_SEGMENT_DURATION_MS
    ): AppResult<SlicingTimeline, DomainError.InvalidInput> {
        if (minSegmentDurationMs < 1L) {
            return AppResult.Failure(
                DomainError.InvalidInput("A duração mínima da faixa deve ser positiva.")
            )
        }
        if (startMs < 0L) {
            return AppResult.Failure(
                DomainError.InvalidInput("O tempo inicial não pode ser negativo.")
            )
        }
        if (endMs <= startMs) {
            return AppResult.Failure(
                DomainError.InvalidInput("O tempo final deve ser maior que o inicial.")
            )
        }
        if (endMs > totalDurationMs) {
            return AppResult.Failure(
                DomainError.InvalidInput(
                    "O tempo final não pode exceder a duração do áudio (${formatTimestamp(totalDurationMs)})."
                )
            )
        }
        val requiredMin = minOf(minSegmentDurationMs, totalDurationMs.coerceAtLeast(1L))
        if ((endMs - startMs) < requiredMin) {
            return AppResult.Failure(
                DomainError.InvalidInput(
                    "A faixa deve ter pelo menos ${formatSeconds(requiredMin)} de duração."
                )
            )
        }

        val conflicting = segments.firstOrNull { existing ->
            startMs < existing.endMs && endMs > existing.startMs
        }
        if (conflicting != null) {
            return AppResult.Failure(
                DomainError.InvalidInput(
                    "O intervalo sobrepõe a faixa #${conflicting.trackNumber} \"${conflicting.title}\" " +
                        "(${formatTimestamp(conflicting.startMs)} – ${formatTimestamp(conflicting.endMs)})."
                )
            )
        }

        val insertIndex = segments.indexOfFirst { it.startMs >= endMs }.let { idx ->
            if (idx == -1) segments.size else idx
        }
        val existingIds = segments.mapTo(mutableSetOf()) { it.id }
        val newSegment = SliceSegment(
            id = generateUniqueManualId(startMs, existingIds),
            trackNumber = insertIndex + 1,
            title = title.trim().ifEmpty { "Faixa ${segments.size + 1}" },
            startMs = startMs,
            endMs = endMs
        )
        val updated = buildList(segments.size + 1) {
            addAll(segments.subList(0, insertIndex))
            add(newSegment)
            addAll(segments.subList(insertIndex, segments.size))
        }
        return AppResult.Success(copy(segments = renumber(updated)))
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
        val firstHalf = target.copy(
            endMs = splitPointMs,
            referenceDurationMs = null,
            isDurationEstimated = false
        )
        val secondHalf = SliceSegment(
            id = newId,
            trackNumber = target.trackNumber + 1,
            title = secondTitle?.trim()?.takeIf { it.isNotEmpty() } ?: "${target.title} (2)",
            startMs = splitPointMs,
            endMs = target.endMs,
            referenceDurationMs = null,
            isDurationEstimated = false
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
        val mergedRefDuration = if (first.referenceDurationMs != null && second.referenceDurationMs != null) {
            first.referenceDurationMs + second.referenceDurationMs
        } else {
            null
        }
        val merged = first.copy(
            endMs = second.endMs,
            referenceDurationMs = mergedRefDuration,
            isDurationEstimated = mergedRefDuration != null &&
                (first.isDurationEstimated || second.isDurationEstimated)
        )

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

    /**
     * Re-anchors `segments[index].startMs` at [playheadMs].
     * Allows backward re-anchoring onto a contiguous previous segment by trimming
     * `segments[index - 1].endMs` down to the new start (respecting its minimum duration).
     * When [cascade] is true, shifts `index..lastIndex` together by the same clamped delta.
     */
    fun anchorStartAt(
        index: Int,
        playheadMs: Long,
        cascade: Boolean = true,
        minSegmentDurationMs: Long = DEFAULT_MIN_SEGMENT_DURATION_MS
    ): SlicingTimeline {
        requireValidIndex(index)
        require(minSegmentDurationMs >= 1L) { "minSegmentDurationMs must be >= 1" }

        val target = segments[index]
        val minAllowedStart = if (index == 0) {
            0L
        } else {
            val prev = segments[index - 1]
            prev.startMs + effectiveMinDuration(prev, minSegmentDurationMs)
        }

        val maxAllowedStart = if (!cascade) {
            (target.endMs - effectiveMinDuration(target, minSegmentDurationMs))
                .coerceAtLeast(minAllowedStart)
        } else {
            val last = segments.last()
            val maxDelta = (totalDurationMs - effectiveMinDuration(last, minSegmentDurationMs) - last.startMs)
                .coerceAtLeast(0L)
            (target.startMs + maxDelta).coerceAtLeast(minAllowedStart)
        }

        val clampedStart = playheadMs.coerceIn(minAllowedStart, maxAllowedStart)
        val effectiveDelta = clampedStart - target.startMs
        if (effectiveDelta == 0L) return this

        val updated = segments.mapIndexed { i, segment ->
            when {
                i < index - 1 -> segment
                i == index - 1 -> if (clampedStart < segment.endMs) {
                    segment.copy(endMs = clampedStart)
                } else {
                    segment
                }
                i == index -> if (!cascade) {
                    segment.copy(startMs = clampedStart)
                } else {
                    segment.copy(
                        startMs = clampedStart,
                        endMs = (segment.endMs + effectiveDelta).coerceAtMost(totalDurationMs)
                    )
                }
                else -> if (!cascade) {
                    segment
                } else {
                    segment.copy(
                        startMs = segment.startMs + effectiveDelta,
                        endMs = (segment.endMs + effectiveDelta).coerceAtMost(totalDurationMs)
                    )
                }
            }
        }
        return copy(segments = updated)
    }

    /**
     * Recalculates segment positions from [SliceSegment.referenceDurationMs] (falling back to
     * current duration when absent), applying [introOffsetMs] before track 1 and
     * [interTrackGapMs] between consecutive tracks. Never inflates [totalDurationMs].
     */
    fun recalculateFromReferenceDurations(
        introOffsetMs: Long = 0L,
        interTrackGapMs: Long = 0L
    ): SlicingTimeline {
        require(introOffsetMs >= 0L) { "introOffsetMs cannot be negative: $introOffsetMs" }
        require(interTrackGapMs >= 0L) { "interTrackGapMs cannot be negative: $interTrackGapMs" }
        if (segments.isEmpty() || totalDurationMs < segments.size) return this

        val n = segments.size
        val minTrackMs = minOf(DEFAULT_MIN_SEGMENT_DURATION_MS, (totalDurationMs / n).coerceAtLeast(1L))
        val refDurations = segments.map { (it.referenceDurationMs ?: it.durationMs).coerceAtLeast(1L) }

        val safeIntro = introOffsetMs.coerceAtMost((totalDurationMs - n * minTrackMs).coerceAtLeast(0L))
        val availableAfterIntro = totalDurationMs - safeIntro
        val safeGap = if (n <= 1) {
            0L
        } else {
            minOf(interTrackGapMs, ((availableAfterIntro - n * minTrackMs).coerceAtLeast(0L)) / (n - 1))
        }
        val trackBudgetMs = availableAfterIntro - safeGap * (n - 1)
        val sumRef = refDurations.sum()
        val actualDurations = if (sumRef <= trackBudgetMs) {
            refDurations
        } else {
            allocateProportionalDurations(refDurations, trackBudgetMs, minTrackMs)
        }

        var cursor = safeIntro
        val updated = segments.mapIndexed { i, seg ->
            val start = cursor
            val end = cursor + actualDurations[i]
            cursor = end + if (i < n - 1) safeGap else 0L
            seg.copy(
                startMs = start,
                endMs = end,
                referenceDurationMs = seg.referenceDurationMs ?: refDurations[i]
            )
        }
        return if (updated == segments) this else copy(segments = updated)
    }

    /**
     * Proportionally scales reference durations (or current durations) across the useful audio
     * window `[introOffsetMs, totalDurationMs - outroMarginMs]`, preserving `referenceDurationMs`.
     */
    fun scaleToAudioDuration(
        introOffsetMs: Long = segments.firstOrNull()?.startMs ?: 0L,
        outroMarginMs: Long = 0L
    ): SlicingTimeline {
        require(introOffsetMs >= 0L) { "introOffsetMs cannot be negative: $introOffsetMs" }
        require(outroMarginMs >= 0L) { "outroMarginMs cannot be negative: $outroMarginMs" }
        if (segments.isEmpty() || totalDurationMs < segments.size) return this

        val n = segments.size
        val minTrackMs = minOf(DEFAULT_MIN_SEGMENT_DURATION_MS, (totalDurationMs / n).coerceAtLeast(1L))
        val safeIntro = introOffsetMs.coerceIn(0L, (totalDurationMs - n * minTrackMs).coerceAtLeast(0L))
        val safeEnd = (totalDurationMs - outroMarginMs).coerceIn(safeIntro + n * minTrackMs, totalDurationMs)
        val windowMs = safeEnd - safeIntro
        val weights = segments.map { (it.referenceDurationMs ?: it.durationMs).coerceAtLeast(1L) }
        val scaledDurations = allocateProportionalDurations(weights, windowMs, minTrackMs)

        var cursor = safeIntro
        val updated = segments.mapIndexed { i, seg ->
            val start = cursor
            val end = cursor + scaledDurations[i]
            cursor = end
            seg.copy(
                startMs = start,
                endMs = end,
                referenceDurationMs = seg.referenceDurationMs ?: weights[i]
            )
        }
        return if (updated == segments) this else copy(segments = updated)
    }

    /**
     * Sequential duration-guided silence snapping (RN-C05, ADR-04 item 2).
     *
     * Anchors Track 0, predicts each track's end as `actualStart[i] + referenceDuration[i]`,
     * snaps to a local silence valley within `[predictedEndMs ± toleranceMs]`, and propagates
     * the resulting start of Track `i + 1` as the new anchor — eliminating cumulative drift
     * while preserving gapless transitions when no silence exists near a predicted boundary.
     */
    fun snapToSilencesGuidedByDurations(
        silences: List<LongRange>,
        toleranceMs: Long = DEFAULT_GUIDED_SNAP_TOLERANCE_MS,
        leadingToleranceMs: Long = DEFAULT_LEADING_SNAP_TOLERANCE_MS
    ): SlicingTimeline {
        if (segments.isEmpty() || silences.isEmpty() || toleranceMs < 0L || totalDurationMs < segments.size) {
            return this
        }

        val validSilences = silences
            .mapNotNull { range ->
                val start = range.first.coerceAtLeast(0L)
                val end = range.last.coerceAtMost(totalDurationMs)
                if (end > start) start..end else null
            }
            .sortedBy { it.first }

        if (validSilences.isEmpty()) return this

        val n = segments.size
        val minTrackMs = minOf(DEFAULT_MIN_SEGMENT_DURATION_MS, (totalDurationMs / n).coerceAtLeast(1L))
        val maxInitialStart = (totalDurationMs - n * minTrackMs).coerceAtLeast(0L)

        // Step 1: Anchor Track 0 start.
        val firstStartRef = segments[0].startMs
        var cursorStartMs = firstStartRef.coerceIn(0L, maxInitialStart)
        if (leadingToleranceMs >= 0L) {
            val maxLeadEnd = maxOf(leadingToleranceMs, firstStartRef + leadingToleranceMs)
            val leadingSilence = validSilences
                .filter {
                    it.first <= OUTER_ANCHOR_THRESHOLD_MS &&
                        it.last <= maxLeadEnd &&
                        distanceToPoint(it, firstStartRef) <= leadingToleranceMs
                }
                .minByOrNull { distanceToPoint(it, firstStartRef) }
            if (leadingSilence != null) {
                cursorStartMs = maxOf(leadingSilence.first, leadingSilence.last - SILENCE_ATTACK_MS)
                    .coerceIn(0L, maxInitialStart)
            }
        }

        val updated = ArrayList<SliceSegment>(n)

        // Step 2: Propagate anchor sequentially across tracks 0..n-2.
        for (i in 0 until n - 1) {
            val seg = segments[i]
            val refDuration = (seg.referenceDurationMs ?: seg.durationMs).coerceAtLeast(minTrackMs)
            val remainingAfter = (n - 1) - i
            val minAllowedEnd = cursorStartMs + minTrackMs
            val maxAllowedNextStart = totalDurationMs - remainingAfter * minTrackMs
            val predictedEndMs = cursorStartMs + refDuration

            val bestCandidate = validSilences
                .mapNotNull { silence ->
                    val dist = distanceToPoint(silence, predictedEndMs)
                    if (dist > toleranceMs) return@mapNotNull null

                    var candEnd = minOf(silence.last, silence.first + SILENCE_DECAY_MS)
                    var candNextStart = maxOf(silence.first, silence.last - SILENCE_ATTACK_MS)
                    if (candEnd > candNextStart) {
                        val midpoint = silence.first + ((silence.last - silence.first) / 2L)
                        candEnd = midpoint
                        candNextStart = midpoint
                    }
                    if (candEnd >= minAllowedEnd && candNextStart <= maxAllowedNextStart && candEnd <= candNextStart) {
                        GuidedSnapCandidate(silence, dist, candEnd, candNextStart)
                    } else {
                        null
                    }
                }
                .minWithOrNull(
                    compareBy<GuidedSnapCandidate> { it.distance }
                        .thenBy { abs(it.silence.first - predictedEndMs) }
                        .thenByDescending { it.silence.last - it.silence.first }
                )

            val (endMs, nextStartMs) = if (bestCandidate != null) {
                bestCandidate.endMs to bestCandidate.nextStartMs
            } else {
                val gaplessEnd = predictedEndMs.coerceIn(minAllowedEnd, maxAllowedNextStart)
                gaplessEnd to gaplessEnd
            }

            updated += seg.copy(startMs = cursorStartMs, endMs = endMs)
            cursorStartMs = nextStartMs
        }

        // Step 3: Resolve final track end.
        val last = segments.last()
        val dLast = (last.referenceDurationMs ?: last.durationMs).coerceAtLeast(minTrackMs)
        val minLastEnd = (cursorStartMs + minTrackMs).coerceAtMost(totalDurationMs)
        val predictedLastEnd = (cursorStartMs + dLast).coerceIn(minLastEnd, totalDurationMs)

        val trailingSilence = validSilences
            .mapNotNull { silence ->
                val dist = distanceToPoint(silence, predictedLastEnd)
                if (dist > toleranceMs) return@mapNotNull null
                val candEnd = minOf(silence.last, silence.first + SILENCE_DECAY_MS)
                if (candEnd in minLastEnd..totalDurationMs) {
                    Triple(silence, dist, candEnd)
                } else {
                    null
                }
            }
            .minWithOrNull(
                compareBy<Triple<LongRange, Long, Long>> { it.second }
                    .thenBy { abs(it.first.first - predictedLastEnd) }
            )

        val finalEndMs = when {
            trailingSilence != null -> trailingSilence.third
            totalDurationMs - predictedLastEnd <= toleranceMs -> totalDurationMs
            else -> predictedLastEnd
        }

        updated += last.copy(startMs = cursorStartMs, endMs = finalEndMs)
        return if (updated == segments) this else copy(segments = updated)
    }

    private data class GuidedSnapCandidate(
        val silence: LongRange,
        val distance: Long,
        val endMs: Long,
        val nextStartMs: Long
    )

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

    private fun generateUniqueManualId(
        startMs: Long,
        existingIds: Set<String>
    ): String {
        val candidate = "manual_$startMs"
        if (candidate !in existingIds) return candidate
        var suffix = 2
        while ("${candidate}_$suffix" in existingIds) {
            suffix++
        }
        return "${candidate}_$suffix"
    }

    private fun formatTimestamp(ms: Long): String {
        val safeMs = ms.coerceAtLeast(0L)
        val totalSeconds = safeMs / 1_000L
        val hours = totalSeconds / 3_600L
        val minutes = (totalSeconds % 3_600L) / 60L
        val seconds = totalSeconds % 60L
        val tenths = (safeMs % 1_000L) / 100L
        val mm = minutes.toString().padStart(2, '0')
        val ss = seconds.toString().padStart(2, '0')
        return if (hours > 0L) {
            "${hours.toString().padStart(2, '0')}:$mm:$ss.$tenths"
        } else {
            "$mm:$ss.$tenths"
        }
    }

    private fun formatSeconds(ms: Long): String {
        val safe = ms.coerceAtLeast(0L)
        val whole = safe / 1_000L
        val rem = safe % 1_000L
        return if (rem % 100L == 0L) {
            "$whole.${rem / 100L}s"
        } else {
            val frac = rem.toString().padStart(3, '0').trimEnd('0')
            "$whole.${frac}s"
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
        const val DEFAULT_GUIDED_SNAP_TOLERANCE_MS = 12_000L
        const val DEFAULT_LEADING_SNAP_TOLERANCE_MS = 10_000L
        const val SILENCE_DECAY_MS = 150L
        const val SILENCE_ATTACK_MS = 100L
        private const val OUTER_ANCHOR_THRESHOLD_MS = 200L

        private fun allocateProportionalDurations(
            weights: List<Long>,
            targetWindowMs: Long,
            minTrackMs: Long = DEFAULT_MIN_SEGMENT_DURATION_MS
        ): List<Long> {
            val n = weights.size
            require(n > 0) { "weights cannot be empty" }
            require(targetWindowMs >= n) {
                "targetWindowMs ($targetWindowMs) must be >= track count ($n)"
            }

            val floorMs = minOf(minTrackMs.coerceAtLeast(1L), targetWindowMs / n)
            val safeWeights = weights.map { it.coerceAtLeast(1L) }
            val totalWeight = safeWeights.sum().coerceAtLeast(1L).toDouble()

            val exact = DoubleArray(n) { i ->
                targetWindowMs.toDouble() * safeWeights[i].toDouble() / totalWeight
            }
            val allocated = LongArray(n) { i ->
                exact[i].toLong().coerceAtLeast(floorMs)
            }

            var diff = targetWindowMs - allocated.sum()
            if (diff > 0L) {
                val order = (0 until n).sortedByDescending { exact[it] - exact[it].toLong() }
                var cursor = 0
                while (diff > 0L) {
                    allocated[order[cursor % n]] += 1L
                    diff -= 1L
                    cursor += 1
                }
            } else if (diff < 0L) {
                var remaining = -diff
                while (remaining > 0L) {
                    val candidateIndex = (0 until n)
                        .filter { allocated[it] > floorMs }
                        .maxByOrNull { allocated[it] }
                        ?: break
                    allocated[candidateIndex] -= 1L
                    remaining -= 1L
                }
            }
            return allocated.toList()
        }

        /**
         * Builds a contiguous [SlicingTimeline] from duration-based [TimeSegment] items
         * (e.g., MusicBrainz). Never inflates [totalDurationMs] and never drops tracks when
         * the official duration sum exceeds [totalDurationMs]: scales proportionally instead
         * while preserving each segment's official `referenceDurationMs`.
         */
        fun fromDurationSegments(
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

            val usableSegments = if (totalDurationMs < timeSegments.size) {
                timeSegments.take(totalDurationMs.toInt())
            } else {
                timeSegments
            }

            val refDurations = usableSegments.map { seg ->
                (seg.referenceDurationMs ?: seg.durationMs ?: DEFAULT_MIN_SEGMENT_DURATION_MS)
                    .coerceAtLeast(1L)
            }
            val sumRefMs = refDurations.sum()
            val actualDurations = if (sumRefMs <= totalDurationMs) {
                refDurations
            } else {
                allocateProportionalDurations(refDurations, totalDurationMs)
            }

            var cursor = 0L
            val built = ArrayList<SliceSegment>(usableSegments.size)
            for (i in usableSegments.indices) {
                val seg = usableSegments[i]
                val start = cursor
                val end = cursor + actualDurations[i]
                built += SliceSegment(
                    id = "${idPrefix}_${i + 1}_$start",
                    trackNumber = i + 1,
                    title = seg.title.ifBlank { "Track ${i + 1}" },
                    startMs = start,
                    endMs = end,
                    referenceDurationMs = seg.referenceDurationMs ?: refDurations[i],
                    isDurationEstimated = seg.isDurationEstimated
                )
                cursor = end
            }
            return SlicingTimeline(totalDurationMs = totalDurationMs, segments = built)
        }

        /**
         * Builds a valid non-overlapping [SlicingTimeline] from parsed [TimeSegment] items.
         * Delegates to [fromDurationSegments] when segments originate from catalog durations.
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
            if (timeSegments.all { it.referenceDurationMs != null || it.source == SegmentSource.MUSICBRAINZ }) {
                return fromDurationSegments(timeSegments, totalDurationMs, idPrefix)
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
                        endMs = clampedEnd,
                        referenceDurationMs = current.referenceDurationMs,
                        isDurationEstimated = current.isDurationEstimated
                    )
                }
            }
            return SlicingTimeline(totalDurationMs = totalDurationMs, segments = built)
        }
    }
}
