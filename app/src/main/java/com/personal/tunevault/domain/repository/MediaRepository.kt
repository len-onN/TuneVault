package com.personal.tunevault.domain.repository

import com.personal.tunevault.domain.model.MediaItem
import com.personal.tunevault.domain.model.MediaType
import com.personal.tunevault.domain.model.MonitoredRoot
import com.personal.tunevault.domain.model.PlayScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

interface MediaRepository {
    fun observeAllMedia(
        mediaTypeFilter: MediaType? = null,
        includeMissing: Boolean = false
    ): Flow<List<MediaItem>>

    fun observeMediaByFolder(
        relativePath: String,
        includeSubfolders: Boolean = false,
        mediaTypeFilter: MediaType? = null
    ): Flow<List<MediaItem>>

    fun observeMediaById(mediaId: Long): Flow<MediaItem?>

    fun searchMedia(
        query: String,
        mediaTypeFilter: MediaType? = null
    ): Flow<List<MediaItem>>

    fun observeDistinctFolderPaths(): Flow<List<String>>

    fun observeMonitoredRoots(): Flow<List<MonitoredRoot>>

    suspend fun getMediaById(mediaId: Long): MediaItem?

    suspend fun getMediaByDocumentUri(documentUri: String): MediaItem?

    suspend fun getAllMediaSnapshot(includeMissing: Boolean = true): List<MediaItem>

    suspend fun getExistingYoutubeIds(youtubeIds: Collection<String>): Set<String> {
        if (youtubeIds.isEmpty()) return emptySet()
        val wanted = youtubeIds.toSet()
        return getAllMediaSnapshot(includeMissing = false)
            .mapNotNull { it.sourceYoutubeId }
            .filter { it in wanted }
            .toSet()
    }

    suspend fun getMediaForScope(scope: PlayScope): List<MediaItem>

    suspend fun upsertMedia(item: MediaItem): Long

    suspend fun upsertAllMedia(items: List<MediaItem>): List<Long>

    suspend fun updateMediaLocation(
        mediaId: Long,
        documentUri: String,
        relativePath: String,
        fileName: String,
        isMissing: Boolean = false
    )

    suspend fun updateRelativePathPrefix(oldPrefix: String, newPrefix: String): Int

    suspend fun markMissing(mediaIds: List<Long>, isMissing: Boolean = true)

    suspend fun updateLastPlayedPosition(mediaId: Long, positionMs: Long)

    suspend fun updateRawDescription(mediaId: Long, rawDescription: String?)

    fun observeMissingAudioQualityCount(): Flow<Int> =
        observeAllMedia(mediaTypeFilter = null, includeMissing = false)
            .map { items -> items.count { !it.isMissing && it.audioCodec == null && it.audioBitrateKbps == null } }

    suspend fun getItemsMissingAudioQuality(limit: Int): List<MediaItem> =
        if (limit <= 0) {
            emptyList()
        } else {
            getAllMediaSnapshot(includeMissing = false)
                .filter { !it.isMissing && it.audioCodec == null && it.audioBitrateKbps == null }
                .sortedWith(compareByDescending<MediaItem> { it.createdAtEpochMs }.thenByDescending { it.id })
                .take(limit)
        }

    suspend fun updateAudioQuality(
        mediaId: Long,
        audioCodec: String?,
        audioBitrateKbps: Int?
    ) = Unit

    suspend fun deleteMediaById(mediaId: Long)

    suspend fun deleteMediaByFolderPrefix(relativePathPrefix: String): Int

    suspend fun deleteMissingMedia(): Int

    suspend fun getMonitoredRootsSnapshot(): List<MonitoredRoot>

    suspend fun upsertMonitoredRoot(root: MonitoredRoot): Long

    suspend fun deleteMonitoredRoot(rootId: Long)

    suspend fun setPrimaryRoot(rootId: Long)
}
