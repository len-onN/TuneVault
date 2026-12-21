package com.personal.tunevault.domain.service

import com.personal.tunevault.domain.model.AudioFormat
import kotlinx.coroutines.flow.Flow

/**
 * Parameters required to enqueue a background album slicing job (RN-C06, ADR-04, ADR-05).
 */
data class EnqueueAlbumSliceParams(
    val draftId: Long,
    val outputFormat: AudioFormat? = null,
    val deleteSourceAfterSlice: Boolean = false,
    val targetPlaylistId: Long? = null,
    val playlistName: String? = null,
    val targetTreeUri: String? = null,
    val sourceDocumentUri: String? = null
)

/**
 * Live status of a background album slicing job observed by the Slicing Studio.
 */
sealed interface AlbumSliceWorkState {
    data object Idle : AlbumSliceWorkState

    data class Running(
        val currentTrack: Int = 0,
        val totalTracks: Int = 0,
        val trackTitle: String? = null
    ) : AlbumSliceWorkState

    data class Succeeded(
        val createdCount: Int,
        val playlistId: Long?
    ) : AlbumSliceWorkState

    data class Failed(
        val errorMessage: String,
        val timedOut: Boolean = false
    ) : AlbumSliceWorkState

    data object Cancelled : AlbumSliceWorkState
}

/**
 * Pure Kotlin gateway scheduling, cancelling, and observing background album slicing jobs.
 */
interface AlbumSliceScheduler {
    fun enqueue(params: EnqueueAlbumSliceParams, replaceExisting: Boolean = true)

    fun cancel(draftId: Long)

    fun observeWorkState(draftId: Long): Flow<AlbumSliceWorkState>
}
