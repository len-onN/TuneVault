package com.personal.tunevault.playback.controller

import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem as Media3Item
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.personal.tunevault.domain.model.MediaItem
import com.personal.tunevault.domain.model.RepeatMode
import com.personal.tunevault.playback.mapper.PlaybackMediaMapper
import com.personal.tunevault.playback.service.PlaybackService
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Thin player-session abstraction over Media3 [MediaController] so [PlaybackControllerImpl]
 * retains full production logic while remaining 100% unit-testable on the JVM.
 */
interface PlaybackPlayerAdapter {
    val media3Player: Player?
    val isPlaying: Boolean
    val isBuffering: Boolean
    val isEnded: Boolean
    val currentIndex: Int
    val queueMediaIds: List<Long>
    val currentPositionMs: Long
    val durationMs: Long
    val playbackSpeed: Float
    val repeatMode: RepeatMode
    val shuffleEnabled: Boolean

    fun setListener(listener: Listener?)
    fun setQueue(items: List<MediaItem>, startIndex: Int, startPositionMs: Long)
    fun play()
    fun pause()
    fun seekTo(positionMs: Long)
    fun seekToIndex(index: Int, positionMs: Long = 0L)
    fun skipToNext()
    fun skipToPrevious()
    fun setPlaybackSpeed(speed: Float)
    fun setRepeatMode(repeatMode: RepeatMode)
    fun setShuffleEnabled(enabled: Boolean)
    fun addItemAt(index: Int, item: MediaItem)
    fun addItemAtEnd(item: MediaItem)
    fun removeItemAt(index: Int)
    fun moveItem(fromIndex: Int, toIndex: Int)
    fun stopAndClear()
    fun release()

    interface Listener {
        fun onSnapshotChanged()
        fun onIsPlayingChanged(isPlaying: Boolean)
        fun onMediaItemTransition(newIndex: Int, isAutoTransition: Boolean)
        fun onPlaybackEnded()
    }
}

interface MediaControllerConnector {
    suspend fun connect(): PlaybackPlayerAdapter
}

class Media3MediaControllerConnector(
    private val context: Context
) : MediaControllerConnector {

    override suspend fun connect(): PlaybackPlayerAdapter {
        val sessionToken = SessionToken(
            context,
            ComponentName(context, PlaybackService::class.java)
        )
        val future = MediaController.Builder(context, sessionToken).buildAsync()
        val controller = future.awaitControllerOnMain(context)
        return Media3PlaybackPlayerAdapter(controller, future)
    }
}

class Media3PlaybackPlayerAdapter(
    private val controller: MediaController,
    private val controllerFuture: ListenableFuture<MediaController>
) : PlaybackPlayerAdapter {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeListener: PlaybackPlayerAdapter.Listener? = null
    private var released = false

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            activeListener?.onIsPlayingChanged(isPlaying)
            activeListener?.onSnapshotChanged()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            activeListener?.onSnapshotChanged()
            if (playbackState == Player.STATE_ENDED) {
                activeListener?.onPlaybackEnded()
            }
        }

        override fun onMediaItemTransition(mediaItem: Media3Item?, reason: Int) {
            val isAuto = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO
            activeListener?.onMediaItemTransition(
                newIndex = controller.currentMediaItemIndex,
                isAutoTransition = isAuto
            )
            activeListener?.onSnapshotChanged()
        }

        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
            activeListener?.onSnapshotChanged()
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            activeListener?.onSnapshotChanged()
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            activeListener?.onSnapshotChanged()
        }

        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
            activeListener?.onSnapshotChanged()
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            activeListener?.onSnapshotChanged()
        }
    }

    init {
        runOnMainThread { controller.addListener(playerListener) }
    }

    override val media3Player: Player
        get() = controller

    override val isPlaying: Boolean
        get() = !released && controller.isPlaying

    override val isBuffering: Boolean
        get() = !released && controller.playbackState == Player.STATE_BUFFERING

    override val isEnded: Boolean
        get() = !released && controller.playbackState == Player.STATE_ENDED

    override val currentIndex: Int
        get() = if (released || controller.mediaItemCount == 0) -1 else controller.currentMediaItemIndex

    override val queueMediaIds: List<Long>
        get() {
            if (released) return emptyList()
            val count = controller.mediaItemCount
            if (count == 0) return emptyList()
            return buildList(count) {
                for (i in 0 until count) {
                    val id = PlaybackMediaMapper.extractDomainMediaId(controller.getMediaItemAt(i))
                    if (id != null) add(id)
                }
            }
        }

    override val currentPositionMs: Long
        get() = if (released) 0L else controller.currentPosition.coerceAtLeast(0L)

    override val durationMs: Long
        get() {
            if (released) return 0L
            val raw = controller.duration
            return if (raw == C.TIME_UNSET || raw < 0L) 0L else raw
        }

    override val playbackSpeed: Float
        get() = if (released) 1.0f else controller.playbackParameters.speed

    override val repeatMode: RepeatMode
        get() = if (released) RepeatMode.OFF else PlaybackMediaMapper.toDomainRepeatMode(controller.repeatMode)

    override val shuffleEnabled: Boolean
        get() = !released && controller.shuffleModeEnabled

    override fun setListener(listener: PlaybackPlayerAdapter.Listener?) {
        activeListener = listener
    }

    override fun setQueue(items: List<MediaItem>, startIndex: Int, startPositionMs: Long) {
        runOnMainThread {
            if (released) return@runOnMainThread
            val media3Items = items.map(PlaybackMediaMapper::toMedia3Item)
            val safeIndex = startIndex.coerceIn(0, media3Items.lastIndex)
            controller.setMediaItems(media3Items, safeIndex, startPositionMs.coerceAtLeast(0L))
            controller.prepare()
            controller.play()
        }
    }

    override fun play() {
        runOnMainThread {
            if (released) return@runOnMainThread
            if (controller.playbackState == Player.STATE_IDLE && controller.mediaItemCount > 0) {
                controller.prepare()
            }
            if (controller.playbackState == Player.STATE_ENDED && controller.mediaItemCount > 0) {
                controller.seekToDefaultPosition(0)
            }
            controller.play()
        }
    }

    override fun pause() {
        runOnMainThread {
            if (!released) controller.pause()
        }
    }

    override fun seekTo(positionMs: Long) {
        runOnMainThread {
            if (!released) controller.seekTo(positionMs.coerceAtLeast(0L))
        }
    }

    override fun seekToIndex(index: Int, positionMs: Long) {
        runOnMainThread {
            if (released) return@runOnMainThread
            if (index !in 0 until controller.mediaItemCount) return@runOnMainThread
            controller.seekTo(index, positionMs.coerceAtLeast(0L))
            if (!controller.isPlaying) {
                controller.prepare()
                controller.play()
            }
        }
    }

    override fun skipToNext() {
        runOnMainThread {
            if (!released && controller.hasNextMediaItem()) {
                controller.seekToNextMediaItem()
            }
        }
    }

    override fun skipToPrevious() {
        runOnMainThread {
            if (!released) {
                controller.seekToPrevious()
            }
        }
    }

    override fun setPlaybackSpeed(speed: Float) {
        runOnMainThread {
            if (!released) controller.setPlaybackSpeed(speed)
        }
    }

    override fun setRepeatMode(repeatMode: RepeatMode) {
        runOnMainThread {
            if (!released) {
                controller.repeatMode = PlaybackMediaMapper.toMedia3RepeatMode(repeatMode)
            }
        }
    }

    override fun setShuffleEnabled(enabled: Boolean) {
        runOnMainThread {
            if (!released) controller.shuffleModeEnabled = enabled
        }
    }

    override fun addItemAt(index: Int, item: MediaItem) {
        runOnMainThread {
            if (released) return@runOnMainThread
            val safeIndex = index.coerceIn(0, controller.mediaItemCount)
            val wasEmpty = controller.mediaItemCount == 0
            controller.addMediaItem(safeIndex, PlaybackMediaMapper.toMedia3Item(item))
            if (wasEmpty) {
                controller.prepare()
            }
        }
    }

    override fun addItemAtEnd(item: MediaItem) {
        runOnMainThread {
            if (released) return@runOnMainThread
            val wasEmpty = controller.mediaItemCount == 0
            controller.addMediaItem(PlaybackMediaMapper.toMedia3Item(item))
            if (wasEmpty) {
                controller.prepare()
            }
        }
    }

    override fun removeItemAt(index: Int) {
        runOnMainThread {
            if (!released && index in 0 until controller.mediaItemCount) {
                controller.removeMediaItem(index)
            }
        }
    }

    override fun moveItem(fromIndex: Int, toIndex: Int) {
        runOnMainThread {
            if (released) return@runOnMainThread
            val count = controller.mediaItemCount
            if (fromIndex in 0 until count && toIndex in 0 until count && fromIndex != toIndex) {
                controller.moveMediaItem(fromIndex, toIndex)
            }
        }
    }

    override fun stopAndClear() {
        runOnMainThread {
            if (released) return@runOnMainThread
            controller.stop()
            controller.clearMediaItems()
        }
    }

    override fun release() {
        runOnMainThread {
            if (released) return@runOnMainThread
            released = true
            activeListener = null
            controller.removeListener(playerListener)
            MediaController.releaseFuture(controllerFuture)
        }
    }

    private fun runOnMainThread(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }
}

private suspend fun ListenableFuture<MediaController>.awaitControllerOnMain(
    context: Context
): MediaController =
    suspendCancellableCoroutine { continuation ->
        addListener(
            {
                try {
                    continuation.resume(get())
                } catch (e: ExecutionException) {
                    continuation.resumeWithException(e.cause ?: e)
                } catch (e: CancellationException) {
                    continuation.cancel(e)
                } catch (t: Throwable) {
                    continuation.resumeWithException(t)
                }
            },
            ContextCompat.getMainExecutor(context)
        )
        continuation.invokeOnCancellation {
            MediaController.releaseFuture(this)
        }
    }
