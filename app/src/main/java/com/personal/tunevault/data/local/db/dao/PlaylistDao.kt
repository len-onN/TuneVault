package com.personal.tunevault.data.local.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.personal.tunevault.data.local.db.entity.PlaylistEntity
import com.personal.tunevault.data.local.db.entity.PlaylistEntryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PlaylistDao {

    @Query(
        """
        SELECT p.*,
               (SELECT COUNT(*) FROM playlist_entries pe WHERE pe.playlistId = p.id) AS itemCount
        FROM playlists p
        ORDER BY p.updatedAtEpochMs DESC, p.name COLLATE NOCASE ASC, p.id ASC
        """
    )
    fun observePlaylists(): Flow<List<PlaylistWithItemCount>>

    @Query(
        """
        SELECT p.*,
               (SELECT COUNT(*) FROM playlist_entries pe WHERE pe.playlistId = p.id) AS itemCount
        FROM playlists p
        WHERE p.id = :playlistId
        LIMIT 1
        """
    )
    fun observePlaylistById(playlistId: Long): Flow<PlaylistWithItemCount?>

    @Query(
        """
        SELECT p.*,
               (SELECT COUNT(*) FROM playlist_entries pe WHERE pe.playlistId = p.id) AS itemCount
        FROM playlists p
        WHERE p.id = :playlistId
        LIMIT 1
        """
    )
    suspend fun getPlaylistById(playlistId: Long): PlaylistWithItemCount?

    @Query(
        """
        SELECT m.*,
               (SELECT COUNT(*) FROM media_chapters c WHERE c.mediaId = m.id) AS chapterCount
        FROM playlist_entries pe
        INNER JOIN media_items m ON m.id = pe.mediaId
        WHERE pe.playlistId = :playlistId
        ORDER BY pe.positionIndex ASC, pe.id ASC
        """
    )
    fun observePlaylistMediaItems(playlistId: Long): Flow<List<MediaItemWithChapterCount>>

    @Query(
        """
        SELECT m.*,
               (SELECT COUNT(*) FROM media_chapters c WHERE c.mediaId = m.id) AS chapterCount
        FROM playlist_entries pe
        INNER JOIN media_items m ON m.id = pe.mediaId
        WHERE pe.playlistId = :playlistId
        ORDER BY pe.positionIndex ASC, pe.id ASC
        """
    )
    suspend fun getPlaylistMediaItems(playlistId: Long): List<MediaItemWithChapterCount>

    @Query(
        """
        SELECT m.*,
               (SELECT COUNT(*) FROM media_chapters c WHERE c.mediaId = m.id) AS chapterCount
        FROM playlist_entries pe
        INNER JOIN media_items m ON m.id = pe.mediaId
        WHERE pe.playlistId = :playlistId
          AND m.isMissing = 0
        ORDER BY pe.positionIndex ASC, pe.id ASC
        """
    )
    suspend fun getAvailablePlaylistMediaItems(playlistId: Long): List<MediaItemWithChapterCount>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertPlaylist(entity: PlaylistEntity): Long

    @Query(
        """
        UPDATE playlists
        SET name = :name,
            description = :description,
            updatedAtEpochMs = :updatedAtEpochMs
        WHERE id = :playlistId
        """
    )
    suspend fun updatePlaylist(
        playlistId: Long,
        name: String,
        description: String?,
        updatedAtEpochMs: Long
    )

    @Query("UPDATE playlists SET updatedAtEpochMs = :updatedAtEpochMs WHERE id = :playlistId")
    suspend fun touchPlaylist(playlistId: Long, updatedAtEpochMs: Long)

    @Query("DELETE FROM playlists WHERE id = :playlistId")
    suspend fun deletePlaylist(playlistId: Long)

    @Query(
        """
        SELECT * FROM playlist_entries
        WHERE playlistId = :playlistId
        ORDER BY positionIndex ASC, id ASC
        """
    )
    suspend fun getEntriesForPlaylist(playlistId: Long): List<PlaylistEntryEntity>

    @Query("SELECT mediaId FROM playlist_entries WHERE playlistId = :playlistId")
    suspend fun getMediaIdsInPlaylist(playlistId: Long): List<Long>

    @Query("SELECT MAX(positionIndex) FROM playlist_entries WHERE playlistId = :playlistId")
    suspend fun getMaxPositionIndex(playlistId: Long): Int?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertEntriesIgnore(entries: List<PlaylistEntryEntity>)

    @Update
    suspend fun updateEntries(entries: List<PlaylistEntryEntity>)

    @Query("DELETE FROM playlist_entries WHERE playlistId = :playlistId AND mediaId = :mediaId")
    suspend fun deleteEntry(playlistId: Long, mediaId: Long)
}
