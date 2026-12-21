package com.personal.tunevault.domain.util

import com.personal.tunevault.domain.model.MediaItem
import com.personal.tunevault.domain.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackResumePolicyTest {

    @Test
    fun `isLongMedia returns true only strictly above 10 minutes`() {
        assertFalse(PlaybackResumePolicy.isLongMedia(0L))
        assertFalse(PlaybackResumePolicy.isLongMedia(600_000L))
        assertTrue(PlaybackResumePolicy.isLongMedia(600_001L))
        assertTrue(PlaybackResumePolicy.isLongMedia(3_600_000L))
    }

    @Test
    fun `shouldPersistPosition rejects short media and unsaved ids`() {
        val shortTrack = sampleMedia(id = 1L, durationMs = 240_000L)
        val unsavedPodcast = sampleMedia(id = 0L, durationMs = 1_800_000L)
        val longPodcast = sampleMedia(id = 2L, durationMs = 1_800_000L)

        assertFalse(PlaybackResumePolicy.shouldPersistPosition(shortTrack))
        assertFalse(PlaybackResumePolicy.shouldPersistPosition(unsavedPodcast))
        assertTrue(PlaybackResumePolicy.shouldPersistPosition(longPodcast))
    }

    @Test
    fun `computePersistedPosition saves middle position and resets near or at natural end`() {
        val duration = 1_800_000L
        assertEquals(
            420_000L,
            PlaybackResumePolicy.computePersistedPosition(420_000L, duration, reachedNaturalEnd = false)
        )
        assertEquals(
            0L,
            PlaybackResumePolicy.computePersistedPosition(1_796_000L, duration, reachedNaturalEnd = false)
        )
        assertEquals(
            0L,
            PlaybackResumePolicy.computePersistedPosition(500_000L, duration, reachedNaturalEnd = true)
        )
        assertEquals(
            0L,
            PlaybackResumePolicy.computePersistedPosition(-50L, duration, reachedNaturalEnd = false)
        )
    }

    @Test
    fun `resolveResumePosition resumes only valid intermediate positions on long media`() {
        val shortItem = sampleMedia(id = 1L, durationMs = 300_000L, lastPlayedPositionMs = 120_000L)
        val tooEarly = sampleMedia(id = 2L, durationMs = 1_800_000L, lastPlayedPositionMs = 2_500L)
        val validMid = sampleMedia(id = 3L, durationMs = 1_800_000L, lastPlayedPositionMs = 640_000L)
        val nearEnd = sampleMedia(id = 4L, durationMs = 1_800_000L, lastPlayedPositionMs = 1_797_000L)

        assertEquals(0L, PlaybackResumePolicy.resolveResumePosition(shortItem))
        assertEquals(0L, PlaybackResumePolicy.resolveResumePosition(tooEarly))
        assertEquals(640_000L, PlaybackResumePolicy.resolveResumePosition(validMid))
        assertEquals(0L, PlaybackResumePolicy.resolveResumePosition(nearEnd))
    }

    @Test
    fun `clampPlaybackSpeed enforces 0_5x to 2_0x range and guards non-finite values`() {
        assertEquals(0.5f, PlaybackResumePolicy.clampPlaybackSpeed(0.1f))
        assertEquals(1.25f, PlaybackResumePolicy.clampPlaybackSpeed(1.25f))
        assertEquals(2.0f, PlaybackResumePolicy.clampPlaybackSpeed(3.5f))
        assertEquals(1.0f, PlaybackResumePolicy.clampPlaybackSpeed(Float.NaN))
        assertEquals(1.0f, PlaybackResumePolicy.clampPlaybackSpeed(Float.POSITIVE_INFINITY))
    }

    private fun sampleMedia(
        id: Long,
        durationMs: Long,
        lastPlayedPositionMs: Long = 0L
    ) = MediaItem(
        id = id,
        documentUri = "content://media/$id",
        relativePath = "",
        fileName = "item_$id.m4a",
        title = "Item $id",
        mediaType = MediaType.AUDIO,
        durationMs = durationMs,
        fileSizeBytes = 1024L,
        partialHashHex = "abc$id",
        lastPlayedPositionMs = lastPlayedPositionMs
    )
}
