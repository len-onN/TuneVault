package com.personal.tunevault.domain.repository

import com.personal.tunevault.domain.model.MediaChapter
import kotlinx.coroutines.flow.Flow

interface ChapterRepository {
    fun observeChapters(mediaId: Long): Flow<List<MediaChapter>>

    suspend fun getChapters(mediaId: Long): List<MediaChapter>

    suspend fun upsertChapter(chapter: MediaChapter): Long

    suspend fun replaceChapters(mediaId: Long, chapters: List<MediaChapter>)

    suspend fun deleteChapter(chapterId: Long)

    suspend fun deleteAllChaptersForMedia(mediaId: Long)
}
