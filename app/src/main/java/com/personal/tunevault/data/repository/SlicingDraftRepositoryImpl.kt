package com.personal.tunevault.data.repository

import androidx.room.withTransaction
import com.personal.tunevault.data.local.db.TuneVaultDatabase
import com.personal.tunevault.data.local.db.dao.SlicingDraftDao
import com.personal.tunevault.data.local.db.mapper.SliceSegmentsSerializer
import com.personal.tunevault.data.local.db.mapper.escapeSqlLike
import com.personal.tunevault.data.local.db.mapper.normalizeRelativePath
import com.personal.tunevault.data.local.db.mapper.toDomain
import com.personal.tunevault.data.local.db.mapper.toEntity
import com.personal.tunevault.domain.model.SlicingDraft
import com.personal.tunevault.domain.repository.SlicingDraftRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

@Singleton
class SlicingDraftRepositoryImpl @Inject constructor(
    private val database: TuneVaultDatabase,
    private val slicingDraftDao: SlicingDraftDao,
    private val serializer: SliceSegmentsSerializer
) : SlicingDraftRepository {

    override fun observeDrafts(): Flow<List<SlicingDraft>> =
        slicingDraftDao.observeDrafts().map { rows ->
            rows.map { entity -> entity.toDomain(serializer) }
        }

    override fun observeDraftById(draftId: Long): Flow<SlicingDraft?> =
        slicingDraftDao.observeDraftById(draftId).map { entity ->
            entity?.toDomain(serializer)
        }

    override suspend fun getDraftById(draftId: Long): SlicingDraft? =
        slicingDraftDao.getDraftById(draftId)?.toDomain(serializer)

    override suspend fun getDraftBySourceFile(sourceFilePath: String): SlicingDraft? =
        slicingDraftDao.getDraftBySourceFile(sourceFilePath)?.toDomain(serializer)

    override suspend fun getAllDraftsSnapshot(): List<SlicingDraft> =
        slicingDraftDao.getAllDrafts().map { entity -> entity.toDomain(serializer) }

    override suspend fun updateTargetPathPrefix(oldPrefix: String, newPrefix: String): Int {
        val normalizedOld = normalizeRelativePath(oldPrefix)
        if (normalizedOld.isEmpty()) return 0
        val normalizedNew = normalizeRelativePath(newPrefix)
        return slicingDraftDao.updateTargetPathPrefix(
            oldPrefix = normalizedOld,
            escapedOldPrefix = escapeSqlLike(normalizedOld),
            newPrefix = normalizedNew
        )
    }

    override suspend fun resetTargetPathForPrefix(oldPrefix: String, fallbackPath: String): Int {
        val normalizedOld = normalizeRelativePath(oldPrefix)
        if (normalizedOld.isEmpty()) return 0
        return slicingDraftDao.resetTargetPathForPrefix(
            oldPrefix = normalizedOld,
            escapedOldPrefix = escapeSqlLike(normalizedOld),
            fallbackPath = normalizeRelativePath(fallbackPath)
        )
    }

    override suspend fun upsertDraft(draft: SlicingDraft): Long =
        database.withTransaction {
            val timestampedDraft = if (draft.updatedAtEpochMs == 0L) {
                draft.copy(updatedAtEpochMs = System.currentTimeMillis())
            } else {
                draft
            }
            val entity = timestampedDraft.toEntity(serializer)
            if (entity.id > 0L) {
                slicingDraftDao.update(entity)
                entity.id
            } else {
                val existing = slicingDraftDao.getDraftBySourceFile(entity.sourceFilePath)
                if (existing != null) {
                    slicingDraftDao.update(entity.copy(id = existing.id))
                    existing.id
                } else {
                    slicingDraftDao.insert(entity)
                }
            }
        }

    override suspend fun deleteDraft(draftId: Long) {
        slicingDraftDao.deleteDraft(draftId)
    }
}
