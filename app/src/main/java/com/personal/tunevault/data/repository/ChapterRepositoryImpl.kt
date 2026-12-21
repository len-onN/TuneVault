package com.personal.tunevault.data.repository

import androidx.room.withTransaction
import com.personal.tunevault.data.local.db.TuneVaultDatabase
import com.personal.tunevault.data.local.db.dao.MediaChapterDao
import com.personal.tunevault.data.local.db.entity.MediaChapterEntity
import com.personal.tunevault.data.local.db.mapper.toDomain
import com.personal.tunevault.data.local.db.mapper.toEntity
import com.personal.tunevault.domain.model.MediaChapter
import com.personal.tunevault.domain.repository.ChapterRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

@Singleton
class ChapterRepositoryImpl @Inject constructor(
    private val database: TuneVaultDatabase,
    private val mediaChapterDao: MediaChapterDao
) : ChapterRepository {

    override fun observeChapters(mediaId: Long): Flow<List<MediaChapter>> =
        mediaChapterDao
            .observeChapters(mediaId)
            .map { rows -> rows.map(MediaChapterEntity::toDomain) }

    override suspend fun getChapters(mediaId: Long): List<MediaChapter> =
        mediaChapterDao.getChapters(mediaId).map(MediaChapterEntity::toDomain)

    override suspend fun upsertChapter(chapter: MediaChapter): Long {
        val entity = chapter.toEntity()
        return if (entity.id > 0L) {
            mediaChapterDao.update(entity)
            entity.id
        } else {
            mediaChapterDao.insert(entity)
        }
    }

    override suspend fun replaceChapters(mediaId: Long, chapters: List<MediaChapter>) {
        database.withTransaction {
            mediaChapterDao.deleteAllForMedia(mediaId)
            if (chapters.isNotEmpty()) {
                val orderedEntities = chapters
                    .sortedWith(compareBy<MediaChapter> { it.startMs }.thenBy { it.orderIndex })
                    .mapIndexed { index, chapter ->
                        chapter.copy(
                            id = 0L,
                            mediaId = mediaId,
                            orderIndex = index
                        ).toEntity()
                    }
                mediaChapterDao.insertAll(orderedEntities)
            }
        }
    }

    override suspend fun deleteChapter(chapterId: Long) {
        mediaChapterDao.deleteById(chapterId)
    }

    override suspend fun deleteAllChaptersForMedia(mediaId: Long) {
        mediaChapterDao.deleteAllForMedia(mediaId)
    }
}
