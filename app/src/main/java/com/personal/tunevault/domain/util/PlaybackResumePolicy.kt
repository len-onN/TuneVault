package com.personal.tunevault.domain.util

import com.personal.tunevault.domain.model.MediaItem

/**
 * Pure Kotlin playback rules for speed bounds and automatic resume/persistence of long media
 * (podcasts, lectures, full concerts — RN-E03, Session 07).
 */
object PlaybackResumePolicy {

    /** Media strictly longer than 10 minutes qualifies for periodic resume persistence. */
    const val LONG_MEDIA_THRESHOLD_MS: Long = 10L * 60L * 1_000L

    /** Interval between periodic `lastPlayedPositionMs` writes while playing long media. */
    const val PERIODIC_PERSIST_INTERVAL_MS: Long = 10_000L

    /** Minimum saved position worth resuming from (avoids resuming 1s into a track). */
    const val MIN_RESUME_POSITION_MS: Long = 3_000L

    /** If within the last 5 seconds of a long item (or ended), reset saved position to 0. */
    const val COMPLETION_RESET_MARGIN_MS: Long = 5_000L

    const val MIN_PLAYBACK_SPEED: Float = 0.5f
    const val MAX_PLAYBACK_SPEED: Float = 2.0f

    fun isLongMedia(durationMs: Long): Boolean = durationMs > LONG_MEDIA_THRESHOLD_MS

    fun shouldPersistPosition(
        item: MediaItem,
        effectiveDurationMs: Long = item.durationMs
    ): Boolean {
        if (item.id <= 0L) return false
        val duration = maxOf(item.durationMs, effectiveDurationMs)
        return isLongMedia(duration)
    }

    fun computePersistedPosition(
        positionMs: Long,
        durationMs: Long,
        reachedNaturalEnd: Boolean = false
    ): Long {
        if (reachedNaturalEnd) return 0L
        val safePosition = positionMs.coerceAtLeast(0L)
        if (durationMs > 0L && safePosition >= (durationMs - COMPLETION_RESET_MARGIN_MS).coerceAtLeast(0L)) {
            return 0L
        }
        return safePosition
    }

    fun resolveResumePosition(item: MediaItem): Long {
        if (!isLongMedia(item.durationMs)) return 0L
        val saved = item.lastPlayedPositionMs
        if (saved < MIN_RESUME_POSITION_MS) return 0L
        val maxResumable = (item.durationMs - COMPLETION_RESET_MARGIN_MS).coerceAtLeast(0L)
        return if (saved < maxResumable) saved else 0L
    }

    fun clampPlaybackSpeed(speed: Float): Float {
        if (!speed.isFinite()) return 1.0f
        return speed.coerceIn(MIN_PLAYBACK_SPEED, MAX_PLAYBACK_SPEED)
    }
}
