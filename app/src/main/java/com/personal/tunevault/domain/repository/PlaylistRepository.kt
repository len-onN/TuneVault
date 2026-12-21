package com.personal.tunevault.domain.repository

import com.personal.tunevault.domain.model.Playlist
import com.personal.tunevault.domain.model.PlaylistWithItems
import kotlinx.coroutines.flow.Flow

interface PlaylistRepository {
    fun observePlaylists(): Flow<List<Playlist>>

    fun observePlaylistWithItems(playlistId: Long): Flow<PlaylistWithItems?>

    suspend fun getPlaylistWithItems(playlistId: Long): PlaylistWithItems?

    suspend fun createPlaylist(name: String, description: String? = null): Long

    suspend fun updatePlaylist(playlistId: Long, name: String, description: String?)

    suspend fun deletePlaylist(playlistId: Long)

    suspend fun addMediaToPlaylist(playlistId: Long, mediaId: Long)

    suspend fun addMultipleMediaToPlaylist(playlistId: Long, mediaIds: List<Long>)

    suspend fun removeMediaFromPlaylist(playlistId: Long, mediaId: Long)

    suspend fun reorderPlaylistEntries(playlistId: Long, orderedMediaIds: List<Long>)
}
