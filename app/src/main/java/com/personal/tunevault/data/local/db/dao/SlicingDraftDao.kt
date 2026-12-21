package com.personal.tunevault.data.local.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.personal.tunevault.data.local.db.entity.SlicingDraftEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SlicingDraftDao {

    @Query("SELECT * FROM slicing_drafts ORDER BY updatedAtEpochMs DESC, id DESC")
    fun observeDrafts(): Flow<List<SlicingDraftEntity>>

    @Query("SELECT * FROM slicing_drafts WHERE id = :draftId LIMIT 1")
    fun observeDraftById(draftId: Long): Flow<SlicingDraftEntity?>

    @Query("SELECT * FROM slicing_drafts WHERE id = :draftId LIMIT 1")
    suspend fun getDraftById(draftId: Long): SlicingDraftEntity?

    @Query(
        """
        SELECT * FROM slicing_drafts
        WHERE sourceFilePath = :sourceFilePath
        ORDER BY updatedAtEpochMs DESC, id DESC
        LIMIT 1
        """
    )
    suspend fun getDraftBySourceFile(sourceFilePath: String): SlicingDraftEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: SlicingDraftEntity): Long

    @Update
    suspend fun update(entity: SlicingDraftEntity)

    @Query("DELETE FROM slicing_drafts WHERE id = :draftId")
    suspend fun deleteDraft(draftId: Long)
}
