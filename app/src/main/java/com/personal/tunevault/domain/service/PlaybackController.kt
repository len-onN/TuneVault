package com.personal.tunevault.domain.service

import com.personal.tunevault.domain.model.MediaItem
import com.personal.tunevault.domain.model.PlaybackState
import com.personal.tunevault.domain.model.RepeatMode
import com.personal.tunevault.domain.model.SleepTimerOption
import kotlinx.coroutines.flow.StateFlow

/**
 * Pure Kotlin contract isolating Media3 `MediaController` / `PlaybackService` (ADR-05).
 */
interface PlaybackController {
    val state: StateFlow<PlaybackState>

    suspend fun connect()

    fun playQueue(
        items: List<MediaItem>,
        startIndex: Int = 0,
        startPositionMs: Long = 0L
    )

    fun playPause()

    fun play()

    fun pause()

    fun seekTo(positionMs: Long)

    fun seekBy(deltaMs: Long)

    fun skipToNext()

    fun skipToPrevious()

    fun skipToQueueIndex(index: Int)

    fun setPlaybackSpeed(speed: Float)

    fun setRepeatMode(repeatMode: RepeatMode)

    fun setShuffleEnabled(enabled: Boolean)

    fun setSleepTimer(option: SleepTimerOption)

    fun selectAudioTrack(trackId: String) {}

    fun enqueueNext(item: MediaItem)

    fun enqueueAtEnd(item: MediaItem)

    fun removeFromQueue(index: Int)

    fun moveQueueItem(fromIndex: Int, toIndex: Int)

    fun stopAndClear()

    fun release()
}
