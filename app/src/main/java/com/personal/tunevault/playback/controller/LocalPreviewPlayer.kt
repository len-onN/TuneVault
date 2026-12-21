package com.personal.tunevault.playback.controller

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem as Media3Item
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.personal.tunevault.playback.mapper.PlaybackMediaMapper

/**
 * Lightweight local player abstraction used by [PreviewTransitionController] for zero-latency
 * millisecond seeking inside the Audio Slicing Studio (RN-C01, ADR-04 item 1).
 */
interface LocalPreviewPlayer {
    val isReady: Boolean
    val isPlaying: Boolean
    val isEnded: Boolean
    val currentPositionMs: Long
    val durationMs: Long

    fun setListener(listener: Listener?)
    fun load(sourcePathOrUri: String)
    fun play()
    fun pause()
    fun seekTo(positionMs: Long)
    fun release()

    interface Listener {
        fun onStateChanged()
        fun onPlaybackEnded()
    }
}

fun interface LocalPreviewPlayerFactory {
    fun create(): LocalPreviewPlayer
}

class ExoPlayerPreviewFactory(
    private val context: Context
) : LocalPreviewPlayerFactory {

    override fun create(): LocalPreviewPlayer = ExoLocalPreviewPlayer(context.applicationContext)
}

class ExoLocalPreviewPlayer(
    context: Context
) : LocalPreviewPlayer {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val exoPlayer: ExoPlayer
    private var activeListener: LocalPreviewPlayer.Listener? = null
    private var released = false

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            activeListener?.onStateChanged()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            activeListener?.onStateChanged()
            if (playbackState == Player.STATE_ENDED) {
                activeListener?.onPlaybackEnded()
            }
        }
    }

    init {
        val audioAttributes = AudioAttributes.Builder()
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .setUsage(C.USAGE_MEDIA)
            .build()

        // Requesting audio focus pauses background PlaybackService automatically while auditioning.
        exoPlayer = ExoPlayer.Builder(context)
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .build()
        exoPlayer.addListener(playerListener)
    }

    override val isReady: Boolean
        get() = !released && (
            exoPlayer.playbackState == Player.STATE_READY ||
                exoPlayer.playbackState == Player.STATE_ENDED
            )

    override val isPlaying: Boolean
        get() = !released && exoPlayer.isPlaying

    override val isEnded: Boolean
        get() = !released && exoPlayer.playbackState == Player.STATE_ENDED

    override val currentPositionMs: Long
        get() = if (released) 0L else exoPlayer.currentPosition.coerceAtLeast(0L)

    override val durationMs: Long
        get() {
            if (released) return 0L
            val raw = exoPlayer.duration
            return if (raw == C.TIME_UNSET || raw < 0L) 0L else raw
        }

    override fun setListener(listener: LocalPreviewPlayer.Listener?) {
        activeListener = listener
    }

    override fun load(sourcePathOrUri: String) {
        runOnMainThread {
            if (released) return@runOnMainThread
            val uri = PlaybackMediaMapper.resolvePlayableUri(sourcePathOrUri)
            exoPlayer.stop()
            exoPlayer.setMediaItem(Media3Item.fromUri(uri))
            exoPlayer.prepare()
        }
    }

    override fun play() {
        runOnMainThread {
            if (released) return@runOnMainThread
            if (exoPlayer.playbackState == Player.STATE_IDLE && exoPlayer.mediaItemCount > 0) {
                exoPlayer.prepare()
            }
            exoPlayer.play()
        }
    }

    override fun pause() {
        runOnMainThread {
            if (!released) exoPlayer.pause()
        }
    }

    override fun seekTo(positionMs: Long) {
        runOnMainThread {
            if (!released) exoPlayer.seekTo(positionMs.coerceAtLeast(0L))
        }
    }

    override fun release() {
        runOnMainThread {
            if (released) return@runOnMainThread
            released = true
            activeListener = null
            exoPlayer.removeListener(playerListener)
            exoPlayer.release()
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
