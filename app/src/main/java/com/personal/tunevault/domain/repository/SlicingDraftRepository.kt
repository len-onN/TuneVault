package com.personal.tunevault.domain.repository

import com.personal.tunevault.domain.model.SlicingDraft
import kotlinx.coroutines.flow.Flow

interface SlicingDraftRepository {
    fun observeDrafts(): Flow<List<SlicingDraft>>

    fun observeDraftById(draftId: Long): Flow<SlicingDraft?>

    suspend fun getDraftById(draftId: Long): SlicingDraft?

    suspend fun getDraftBySourceFile(sourceFilePath: String): SlicingDraft?

    suspend fun getAllDraftsSnapshot(): List<SlicingDraft>

    suspend fun updateTargetPathPrefix(oldPrefix: String, newPrefix: String): Int

    suspend fun resetTargetPathForPrefix(oldPrefix: String, fallbackPath: String): Int

    suspend fun upsertDraft(draft: SlicingDraft): Long

    suspend fun deleteDraft(draftId: Long)
}
