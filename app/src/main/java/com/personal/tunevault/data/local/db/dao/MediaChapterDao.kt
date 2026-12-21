package com.personal.tunevault.data.local.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.personal.tunevault.data.local.db.entity.MediaChapterEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MediaChapterDao {

    @Query(
        """
        SELECT * FROM media_chapters
        WHERE mediaId = :mediaId
        ORDER BY startMs ASC, orderIndex ASC, id ASC
        """
    )
    fun observeChapters(mediaId: Long): Flow<List<MediaChapterEntity>>

    @Query(
        """
        SELECT * FROM media_chapters
        WHERE mediaId = :mediaId
        ORDER BY startMs ASC, orderIndex ASC, id ASC
        """
    )
    suspend fun getChapters(mediaId: Long): List<MediaChapterEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: MediaChapterEntity): Long

    @Update
    suspend fun update(entity: MediaChapterEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(entities: List<MediaChapterEntity>)

    @Query("DELETE FROM media_chapters WHERE id = :chapterId")
    suspend fun deleteById(chapterId: Long)

    @Query("DELETE FROM media_chapters WHERE mediaId = :mediaId")
    suspend fun deleteAllForMedia(mediaId: Long)
}
