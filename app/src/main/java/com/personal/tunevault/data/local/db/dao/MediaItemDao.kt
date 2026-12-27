package com.personal.tunevault.data.local.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.personal.tunevault.data.local.db.entity.MediaItemEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MediaItemDao {

    @Query(
        """
        SELECT m.*,
               (SELECT COUNT(*) FROM media_chapters c WHERE c.mediaId = m.id) AS chapterCount
        FROM media_items m
        WHERE (:mediaTypeFilter IS NULL OR m.mediaType = :mediaTypeFilter)
          AND (:includeMissing = 1 OR m.isMissing = 0)
        ORDER BY m.relativePath ASC,
                 COALESCE(m.album, '') COLLATE NOCASE ASC,
                 COALESCE(m.trackNumber, 2147483647) ASC,
                 m.title COLLATE NOCASE ASC,
                 m.id ASC
        """
    )
    fun observeAllMedia(
        mediaTypeFilter: String?,
        includeMissing: Boolean
    ): Flow<List<MediaItemWithChapterCount>>

    @Query(
        """
        SELECT m.*,
               (SELECT COUNT(*) FROM media_chapters c WHERE c.mediaId = m.id) AS chapterCount
        FROM media_items m
        WHERE (:mediaTypeFilter IS NULL OR m.mediaType = :mediaTypeFilter)
          AND (:includeMissing = 1 OR m.isMissing = 0)
        ORDER BY m.relativePath ASC,
                 COALESCE(m.album, '') COLLATE NOCASE ASC,
                 COALESCE(m.trackNumber, 2147483647) ASC,
                 m.title COLLATE NOCASE ASC,
                 m.id ASC
        """
    )
    suspend fun getAllMedia(
        mediaTypeFilter: String?,
        includeMissing: Boolean
    ): List<MediaItemWithChapterCount>

    @Query(
        """
        SELECT m.*,
               (SELECT COUNT(*) FROM media_chapters c WHERE c.mediaId = m.id) AS chapterCount
        FROM media_items m
        WHERE m.relativePath = :relativePath
          AND m.isMissing = 0
          AND (:mediaTypeFilter IS NULL OR m.mediaType = :mediaTypeFilter)
        ORDER BY COALESCE(m.trackNumber, 2147483647) ASC,
                 m.title COLLATE NOCASE ASC,
                 m.fileName COLLATE NOCASE ASC,
                 m.id ASC
        """
    )
    fun observeMediaByExactFolder(
        relativePath: String,
        mediaTypeFilter: String?
    ): Flow<List<MediaItemWithChapterCount>>

    @Query(
        """
        SELECT m.*,
               (SELECT COUNT(*) FROM media_chapters c WHERE c.mediaId = m.id) AS chapterCount
        FROM media_items m
        WHERE m.relativePath = :relativePath
          AND m.isMissing = 0
          AND (:mediaTypeFilter IS NULL OR m.mediaType = :mediaTypeFilter)
        ORDER BY COALESCE(m.trackNumber, 2147483647) ASC,
                 m.title COLLATE NOCASE ASC,
                 m.fileName COLLATE NOCASE ASC,
                 m.id ASC
        """
    )
    suspend fun getMediaByExactFolder(
        relativePath: String,
        mediaTypeFilter: String?
    ): List<MediaItemWithChapterCount>

    @Query(
        """
        SELECT m.*,
               (SELECT COUNT(*) FROM media_chapters c WHERE c.mediaId = m.id) AS chapterCount
        FROM media_items m
        WHERE (m.relativePath = :relativePath OR m.relativePath LIKE :escapedPrefix || '/%' ESCAPE '\')
          AND m.isMissing = 0
          AND (:mediaTypeFilter IS NULL OR m.mediaType = :mediaTypeFilter)
        ORDER BY m.relativePath ASC,
                 COALESCE(m.trackNumber, 2147483647) ASC,
                 m.title COLLATE NOCASE ASC,
                 m.fileName COLLATE NOCASE ASC,
                 m.id ASC
        """
    )
    fun observeMediaByFolderRecursive(
        relativePath: String,
        escapedPrefix: String,
        mediaTypeFilter: String?
    ): Flow<List<MediaItemWithChapterCount>>

    @Query(
        """
        SELECT m.*,
               (SELECT COUNT(*) FROM media_chapters c WHERE c.mediaId = m.id) AS chapterCount
        FROM media_items m
        WHERE (m.relativePath = :relativePath OR m.relativePath LIKE :escapedPrefix || '/%' ESCAPE '\')
          AND m.isMissing = 0
          AND (:mediaTypeFilter IS NULL OR m.mediaType = :mediaTypeFilter)
        ORDER BY m.relativePath ASC,
                 COALESCE(m.trackNumber, 2147483647) ASC,
                 m.title COLLATE NOCASE ASC,
                 m.fileName COLLATE NOCASE ASC,
                 m.id ASC
        """
    )
    suspend fun getMediaByFolderRecursive(
        relativePath: String,
        escapedPrefix: String,
        mediaTypeFilter: String?
    ): List<MediaItemWithChapterCount>

    @Query(
        """
        SELECT m.*,
               (SELECT COUNT(*) FROM media_chapters c WHERE c.mediaId = m.id) AS chapterCount
        FROM media_items m
        WHERE m.id = :mediaId
        LIMIT 1
        """
    )
    fun observeMediaById(mediaId: Long): Flow<MediaItemWithChapterCount?>

    @Query(
        """
        SELECT m.*,
               (SELECT COUNT(*) FROM media_chapters c WHERE c.mediaId = m.id) AS chapterCount
        FROM media_items m
        WHERE m.id = :mediaId
        LIMIT 1
        """
    )
    suspend fun getMediaById(mediaId: Long): MediaItemWithChapterCount?

    @Query(
        """
        SELECT m.*,
               (SELECT COUNT(*) FROM media_chapters c WHERE c.mediaId = m.id) AS chapterCount
        FROM media_items m
        WHERE m.documentUri = :documentUri
        LIMIT 1
        """
    )
    suspend fun getMediaByDocumentUri(documentUri: String): MediaItemWithChapterCount?

    @Query("SELECT * FROM media_items WHERE documentUri = :documentUri LIMIT 1")
    suspend fun getEntityByDocumentUri(documentUri: String): MediaItemEntity?

    @Query(
        """
        SELECT DISTINCT sourceYoutubeId
        FROM media_items
        WHERE isMissing = 0
          AND sourceYoutubeId IS NOT NULL
          AND sourceYoutubeId IN (:youtubeIds)
        """
    )
    suspend fun getExistingYoutubeIds(youtubeIds: List<String>): List<String>

    @Query(
        """
        SELECT m.*,
               (SELECT COUNT(*) FROM media_chapters c WHERE c.mediaId = m.id) AS chapterCount
        FROM media_items m
        WHERE m.isMissing = 0
          AND (:mediaTypeFilter IS NULL OR m.mediaType = :mediaTypeFilter)
          AND (
              m.title LIKE '%' || :escapedQuery || '%' ESCAPE '\'
              OR COALESCE(m.artist, '') LIKE '%' || :escapedQuery || '%' ESCAPE '\'
              OR COALESCE(m.album, '') LIKE '%' || :escapedQuery || '%' ESCAPE '\'
              OR m.fileName LIKE '%' || :escapedQuery || '%' ESCAPE '\'
              OR m.relativePath LIKE '%' || :escapedQuery || '%' ESCAPE '\'
          )
        ORDER BY m.title COLLATE NOCASE ASC, m.id ASC
        """
    )
    fun searchMedia(
        escapedQuery: String,
        mediaTypeFilter: String?
    ): Flow<List<MediaItemWithChapterCount>>

    @Query(
        """
        SELECT DISTINCT relativePath
        FROM media_items
        WHERE isMissing = 0 AND relativePath != ''
        ORDER BY relativePath COLLATE NOCASE ASC
        """
    )
    fun observeDistinctFolderPaths(): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: MediaItemEntity): Long

    @Update
    suspend fun update(entity: MediaItemEntity)

    @Query(
        """
        UPDATE media_items
        SET documentUri = :documentUri,
            relativePath = :relativePath,
            fileName = :fileName,
            isMissing = :isMissing
        WHERE id = :mediaId
        """
    )
    suspend fun updateMediaLocation(
        mediaId: Long,
        documentUri: String,
        relativePath: String,
        fileName: String,
        isMissing: Boolean
    )

    @Query(
        """
        UPDATE media_items
        SET relativePath = CASE
            WHEN relativePath = :oldPrefix THEN :newPrefix
            WHEN :newPrefix = '' THEN SUBSTR(relativePath, LENGTH(:oldPrefix) + 2)
            ELSE :newPrefix || '/' || SUBSTR(relativePath, LENGTH(:oldPrefix) + 2)
        END
        WHERE relativePath = :oldPrefix
           OR relativePath LIKE :escapedOldPrefix || '/%' ESCAPE '\'
        """
    )
    suspend fun updateRelativePathPrefix(
        oldPrefix: String,
        escapedOldPrefix: String,
        newPrefix: String
    ): Int

    @Query("UPDATE media_items SET isMissing = :isMissing WHERE id IN (:mediaIds)")
    suspend fun markMissing(mediaIds: List<Long>, isMissing: Boolean)

    @Query("UPDATE media_items SET lastPlayedPositionMs = :positionMs WHERE id = :mediaId")
    suspend fun updateLastPlayedPosition(mediaId: Long, positionMs: Long)

    @Query("UPDATE media_items SET rawDescription = :rawDescription WHERE id = :mediaId")
    suspend fun updateRawDescription(mediaId: Long, rawDescription: String?)

    @Query(
        """
        SELECT m.*,
               (SELECT COUNT(*) FROM media_chapters c WHERE c.mediaId = m.id) AS chapterCount
        FROM media_items m
        WHERE m.isMissing = 0
          AND m.audioBitrateKbps IS NULL
          AND m.audioCodec IS NULL
        ORDER BY m.createdAtEpochMs DESC, m.id DESC
        LIMIT :limit
        """
    )
    suspend fun getItemsMissingAudioQuality(limit: Int): List<MediaItemWithChapterCount>

    @Query(
        """
        SELECT COUNT(*)
        FROM media_items
        WHERE isMissing = 0
          AND audioBitrateKbps IS NULL
          AND audioCodec IS NULL
        """
    )
    suspend fun countItemsMissingAudioQuality(): Int

    @Query(
        """
        SELECT COUNT(*)
        FROM media_items
        WHERE isMissing = 0
          AND audioBitrateKbps IS NULL
          AND audioCodec IS NULL
        """
    )
    fun observeMissingAudioQualityCount(): Flow<Int>

    @Query(
        """
        UPDATE media_items
        SET audioCodec = :audioCodec,
            audioBitrateKbps = :audioBitrateKbps
        WHERE id = :mediaId
        """
    )
    suspend fun updateAudioQuality(
        mediaId: Long,
        audioCodec: String?,
        audioBitrateKbps: Int?
    )

    @Query("DELETE FROM media_items WHERE id = :mediaId")
    suspend fun deleteById(mediaId: Long)

    @Query(
        """
        DELETE FROM media_items
        WHERE relativePath = :prefix
           OR relativePath LIKE :escapedPrefix || '/%' ESCAPE '\'
        """
    )
    suspend fun deleteByFolderPrefix(
        prefix: String,
        escapedPrefix: String
    ): Int

    @Query("DELETE FROM media_items WHERE isMissing = 1")
    suspend fun deleteMissing(): Int
}
