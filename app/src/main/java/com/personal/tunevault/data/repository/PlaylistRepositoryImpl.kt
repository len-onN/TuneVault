package com.personal.tunevault.data.repository

import androidx.room.withTransaction
import com.personal.tunevault.data.local.db.TuneVaultDatabase
import com.personal.tunevault.data.local.db.dao.MediaItemWithChapterCount
import com.personal.tunevault.data.local.db.dao.PlaylistDao
import com.personal.tunevault.data.local.db.dao.PlaylistWithItemCount
import com.personal.tunevault.data.local.db.entity.PlaylistEntity
import com.personal.tunevault.data.local.db.entity.PlaylistEntryEntity
import com.personal.tunevault.data.local.db.mapper.toDomain
import com.personal.tunevault.domain.model.Playlist
import com.personal.tunevault.domain.model.PlaylistWithItems
import com.personal.tunevault.domain.repository.PlaylistRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

@Singleton
class PlaylistRepositoryImpl @Inject constructor(
    private val database: TuneVaultDatabase,
    private val playlistDao: PlaylistDao
) : PlaylistRepository {

    override fun observePlaylists(): Flow<List<Playlist>> =
        playlistDao.observePlaylists().map { rows -> rows.map(PlaylistWithItemCount::toDomain) }

    override fun observePlaylistWithItems(playlistId: Long): Flow<PlaylistWithItems?> =
        combine(
            playlistDao.observePlaylistById(playlistId),
            playlistDao.observePlaylistMediaItems(playlistId)
        ) { playlistRow, itemRows ->
            playlistRow?.let {
                PlaylistWithItems(
                    playlist = it.toDomain(),
                    items = itemRows.map(MediaItemWithChapterCount::toDomain)
                )
            }
        }.distinctUntilChanged()

    override suspend fun getPlaylistWithItems(playlistId: Long): PlaylistWithItems? {
        val playlistRow = playlistDao.getPlaylistById(playlistId) ?: return null
        val itemRows = playlistDao.getPlaylistMediaItems(playlistId)
        return PlaylistWithItems(
            playlist = playlistRow.toDomain(),
            items = itemRows.map(MediaItemWithChapterCount::toDomain)
        )
    }

    override suspend fun createPlaylist(name: String, description: String?): Long {
        val trimmedName = name.trim()
        require(trimmedName.isNotEmpty()) { "Playlist name cannot be blank" }
        val now = System.currentTimeMillis()
        return playlistDao.insertPlaylist(
            PlaylistEntity(
                name = trimmedName,
                description = description?.trim()?.takeIf { it.isNotEmpty() },
                createdAtEpochMs = now,
                updatedAtEpochMs = now
            )
        )
    }

    override suspend fun updatePlaylist(playlistId: Long, name: String, description: String?) {
        val trimmedName = name.trim()
        require(trimmedName.isNotEmpty()) { "Playlist name cannot be blank" }
        playlistDao.updatePlaylist(
            playlistId = playlistId,
            name = trimmedName,
            description = description?.trim()?.takeIf { it.isNotEmpty() },
            updatedAtEpochMs = System.currentTimeMillis()
        )
    }

    override suspend fun deletePlaylist(playlistId: Long) {
        playlistDao.deletePlaylist(playlistId)
    }

    override suspend fun addMediaToPlaylist(playlistId: Long, mediaId: Long) {
        addMultipleMediaToPlaylist(playlistId, listOf(mediaId))
    }

    override suspend fun addMultipleMediaToPlaylist(playlistId: Long, mediaIds: List<Long>) {
        if (mediaIds.isEmpty()) return
        database.withTransaction {
            val existingIds = playlistDao.getMediaIdsInPlaylist(playlistId).toHashSet()
            val newMediaIds = mediaIds.distinct().filterNot { it in existingIds }
            if (newMediaIds.isEmpty()) return@withTransaction

            var nextPosition = (playlistDao.getMaxPositionIndex(playlistId) ?: -1) + 1
            val now = System.currentTimeMillis()
            val entries = newMediaIds.map { mediaId ->
                PlaylistEntryEntity(
                    playlistId = playlistId,
                    mediaId = mediaId,
                    positionIndex = nextPosition++,
                    addedAtEpochMs = now
                )
            }
            playlistDao.insertEntriesIgnore(entries)
            playlistDao.touchPlaylist(playlistId, now)
        }
    }

    override suspend fun removeMediaFromPlaylist(playlistId: Long, mediaId: Long) {
        database.withTransaction {
            playlistDao.deleteEntry(playlistId, mediaId)
            val remaining = playlistDao.getEntriesForPlaylist(playlistId)
            val compacted = remaining.mapIndexedNotNull { index, entry ->
                if (entry.positionIndex == index) null else entry.copy(positionIndex = index)
            }
            if (compacted.isNotEmpty()) {
                playlistDao.updateEntries(compacted)
            }
            playlistDao.touchPlaylist(playlistId, System.currentTimeMillis())
        }
    }

    override suspend fun reorderPlaylistEntries(playlistId: Long, orderedMediaIds: List<Long>) {
        database.withTransaction {
            val currentEntries = playlistDao.getEntriesForPlaylist(playlistId)
            if (currentEntries.isEmpty()) return@withTransaction

            val entriesByMediaId = currentEntries.associateBy { it.mediaId }
            val reordered = mutableListOf<PlaylistEntryEntity>()
            val seenMediaIds = HashSet<Long>(currentEntries.size)

            for (mediaId in orderedMediaIds) {
                if (seenMediaIds.add(mediaId)) {
                    entriesByMediaId[mediaId]?.let(reordered::add)
                }
            }
            // Append any entries omitted from orderedMediaIds so reordering never drops tracks.
            for (entry in currentEntries) {
                if (seenMediaIds.add(entry.mediaId)) {
                    reordered.add(entry)
                }
            }

            val updated = reordered.mapIndexedNotNull { index, entry ->
                if (entry.positionIndex == index) null else entry.copy(positionIndex = index)
            }
            if (updated.isNotEmpty()) {
                playlistDao.updateEntries(updated)
            }
            playlistDao.touchPlaylist(playlistId, System.currentTimeMillis())
        }
    }
}
