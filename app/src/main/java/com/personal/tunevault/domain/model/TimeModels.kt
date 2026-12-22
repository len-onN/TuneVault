package com.personal.tunevault.domain.model

/**
 * Reusable time range shared between clickable podcast/video chapters and album slicing discovery.
 */
data class TimeSegment(
    val title: String,
    val startMs: Long,
    val endMs: Long?,
    val source: SegmentSource,
    val referenceDurationMs: Long? = null,
    val isDurationEstimated: Boolean = false
) {
    init {
        require(startMs >= 0L) { "startMs cannot be negative: $startMs" }
        require(endMs == null || endMs > startMs) {
            "endMs ($endMs) must be greater than startMs ($startMs)"
        }
        require(referenceDurationMs == null || referenceDurationMs > 0L) {
            "referenceDurationMs must be positive when provided: $referenceDurationMs"
        }
    }

    val durationMs: Long?
        get() = endMs?.minus(startMs)
}

/**
 * Rich immutable segment entity owned by [SlicingTimeline].
 */
data class SliceSegment(
    val id: String,
    val trackNumber: Int,
    val title: String,
    val startMs: Long,
    val endMs: Long,
    val referenceDurationMs: Long? = null,
    val isDurationEstimated: Boolean = false
) {
    init {
        require(id.isNotBlank()) { "SliceSegment id cannot be blank" }
        require(trackNumber >= 1) { "trackNumber must be >= 1: $trackNumber" }
        require(startMs >= 0L && endMs > startMs) {
            "Invalid slice range: [$startMs, $endMs]"
        }
        require(referenceDurationMs == null || referenceDurationMs > 0L) {
            "referenceDurationMs must be positive when provided: $referenceDurationMs"
        }
    }

    val durationMs: Long
        get() = endMs - startMs
}
