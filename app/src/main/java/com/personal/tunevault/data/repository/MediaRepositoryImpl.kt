package com.personal.tunevault.data.repository

import androidx.room.withTransaction
import com.personal.tunevault.data.local.db.TuneVaultDatabase
import com.personal.tunevault.data.local.db.dao.MediaItemDao
import com.personal.tunevault.data.local.db.dao.MediaItemWithChapterCount
import com.personal.tunevault.data.local.db.dao.MonitoredRootDao
import com.personal.tunevault.data.local.db.dao.PlaylistDao
import com.personal.tunevault.data.local.db.entity.MonitoredRootEntity
import com.personal.tunevault.data.local.db.mapper.escapeSqlLike
import com.personal.tunevault.data.local.db.mapper.normalizeRelativePath
import com.personal.tunevault.data.local.db.mapper.toDomain
import com.personal.tunevault.data.local.db.mapper.toEntity
import com.personal.tunevault.domain.model.MediaItem
import com.personal.tunevault.domain.model.MediaType
import com.personal.tunevault.domain.model.MonitoredRoot
import com.personal.tunevault.domain.model.PlayScope
import com.personal.tunevault.domain.repository.MediaRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

@Singleton
class MediaRepositoryImpl @Inject constructor(
    private val database: TuneVaultDatabase,
    private val mediaItemDao: MediaItemDao,
    private val monitoredRootDao: MonitoredRootDao,
    private val playlistDao: PlaylistDao
) : MediaRepository {

    override fun observeAllMedia(
        mediaTypeFilter: MediaType?,
        includeMissing: Boolean
    ): Flow<List<MediaItem>> =
        mediaItemDao
            .observeAllMedia(mediaTypeFilter?.name, includeMissing)
            .map { rows -> rows.map(MediaItemWithChapterCount::toDomain) }

    override fun observeMediaByFolder(
        relativePath: String,
        includeSubfolders: Boolean,
        mediaTypeFilter: MediaType?
    ): Flow<List<MediaItem>> {
        val normalized = normalizeRelativePath(relativePath)
        val typeFilter = mediaTypeFilter?.name
        val source = when {
            normalized.isEmpty() && includeSubfolders ->
                mediaItemDao.observeAllMedia(typeFilter, includeMissing = false)
            includeSubfolders ->
                mediaItemDao.observeMediaByFolderRecursive(
                    relativePath = normalized,
                    escapedPrefix = escapeSqlLike(normalized),
                    mediaTypeFilter = typeFilter
                )
            else ->
                mediaItemDao.observeMediaByExactFolder(
                    relativePath = normalized,
                    mediaTypeFilter = typeFilter
                )
        }
        return source.map { rows -> rows.map(MediaItemWithChapterCount::toDomain) }
    }

    override fun observeMediaById(mediaId: Long): Flow<MediaItem?> =
        mediaItemDao.observeMediaById(mediaId).map { it?.toDomain() }

    override fun searchMedia(
        query: String,
        mediaTypeFilter: MediaType?
    ): Flow<List<MediaItem>> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            return observeAllMedia(mediaTypeFilter = mediaTypeFilter, includeMissing = false)
        }
        return mediaItemDao
            .searchMedia(
                escapedQuery = escapeSqlLike(trimmed),
                mediaTypeFilter = mediaTypeFilter?.name
            )
            .map { rows -> rows.map(MediaItemWithChapterCount::toDomain) }
    }

    override fun observeDistinctFolderPaths(): Flow<List<String>> =
        mediaItemDao.observeDistinctFolderPaths()

    override fun observeMonitoredRoots(): Flow<List<MonitoredRoot>> =
        monitoredRootDao.observeAll().map { rows -> rows.map(MonitoredRootEntity::toDomain) }

    override suspend fun getMediaById(mediaId: Long): MediaItem? =
        mediaItemDao.getMediaById(mediaId)?.toDomain()

    override suspend fun getMediaByDocumentUri(documentUri: String): MediaItem? =
        mediaItemDao.getMediaByDocumentUri(documentUri)?.toDomain()

    override suspend fun getAllMediaSnapshot(includeMissing: Boolean): List<MediaItem> =
        mediaItemDao
            .getAllMedia(mediaTypeFilter = null, includeMissing = includeMissing)
            .map(MediaItemWithChapterCount::toDomain)

    override suspend fun getExistingYoutubeIds(youtubeIds: Collection<String>): Set<String> {
        val unique = youtubeIds.mapNotNull { it.trim().takeIf(String::isNotEmpty) }.distinct()
        if (unique.isEmpty()) return emptySet()
        return buildSet {
            unique.chunked(500).forEach { chunk ->
                addAll(mediaItemDao.getExistingYoutubeIds(chunk))
            }
        }
    }

    override suspend fun getMediaForScope(scope: PlayScope): List<MediaItem> {
        val rows = when (scope) {
            is PlayScope.All ->
                mediaItemDao.getAllMedia(scope.mediaTypeFilter?.name, includeMissing = false)
            is PlayScope.GeneralFolder ->
                mediaItemDao.getMediaByExactFolder("", scope.mediaTypeFilter?.name)
            is PlayScope.Folder -> {
                val normalized = normalizeRelativePath(scope.relativePath)
                val typeFilter = scope.mediaTypeFilter?.name
                when {
                    normalized.isEmpty() && scope.includeSubfolders ->
                        mediaItemDao.getAllMedia(typeFilter, includeMissing = false)
                    scope.includeSubfolders ->
                        mediaItemDao.getMediaByFolderRecursive(
                            relativePath = normalized,
                            escapedPrefix = escapeSqlLike(normalized),
                            mediaTypeFilter = typeFilter
                        )
                    else ->
                        mediaItemDao.getMediaByExactFolder(normalized, typeFilter)
                }
            }
            is PlayScope.Playlist ->
                playlistDao.getAvailablePlaylistMediaItems(scope.playlistId)
        }
        return rows.map(MediaItemWithChapterCount::toDomain)
    }

    override suspend fun upsertMedia(item: MediaItem): Long =
        database.withTransaction { upsertMediaInTransaction(item) }

    override suspend fun upsertAllMedia(items: List<MediaItem>): List<Long> {
        if (items.isEmpty()) return emptyList()
        return database.withTransaction {
            items.map { item -> upsertMediaInTransaction(item) }
        }
    }

    override suspend fun updateMediaLocation(
        mediaId: Long,
        documentUri: String,
        relativePath: String,
        fileName: String,
        isMissing: Boolean
    ) {
        mediaItemDao.updateMediaLocation(
            mediaId = mediaId,
            documentUri = documentUri,
            relativePath = normalizeRelativePath(relativePath),
            fileName = fileName,
            isMissing = isMissing
        )
    }

    override suspend fun updateRelativePathPrefix(oldPrefix: String, newPrefix: String): Int {
        val normalizedOld = normalizeRelativePath(oldPrefix)
        if (normalizedOld.isEmpty()) return 0
        val normalizedNew = normalizeRelativePath(newPrefix)
        return mediaItemDao.updateRelativePathPrefix(
            oldPrefix = normalizedOld,
            escapedOldPrefix = escapeSqlLike(normalizedOld),
            newPrefix = normalizedNew
        )
    }

    override suspend fun markMissing(mediaIds: List<Long>, isMissing: Boolean) {
        if (mediaIds.isEmpty()) return
        mediaItemDao.markMissing(mediaIds, isMissing)
    }

    override suspend fun updateLastPlayedPosition(mediaId: Long, positionMs: Long) {
        mediaItemDao.updateLastPlayedPosition(mediaId, positionMs.coerceAtLeast(0L))
    }

    override suspend fun updateRawDescription(mediaId: Long, rawDescription: String?) {
        mediaItemDao.updateRawDescription(mediaId, rawDescription)
    }

    override fun observeMissingAudioQualityCount(): Flow<Int> =
        mediaItemDao.observeMissingAudioQualityCount()

    override suspend fun getItemsMissingAudioQuality(limit: Int): List<MediaItem> =
        if (limit <= 0) {
            emptyList()
        } else {
            mediaItemDao.getItemsMissingAudioQuality(limit).map(MediaItemWithChapterCount::toDomain)
        }

    override suspend fun updateAudioQuality(
        mediaId: Long,
        audioCodec: String?,
        audioBitrateKbps: Int?
    ) {
        mediaItemDao.updateAudioQuality(
            mediaId = mediaId,
            audioCodec = audioCodec,
            audioBitrateKbps = audioBitrateKbps
        )
    }

    override suspend fun deleteMediaById(mediaId: Long) {
        mediaItemDao.deleteById(mediaId)
    }

    override suspend fun deleteMediaByFolderPrefix(relativePathPrefix: String): Int {
        val normalized = normalizeRelativePath(relativePathPrefix)
        if (normalized.isEmpty()) return 0
        return mediaItemDao.deleteByFolderPrefix(
            prefix = normalized,
            escapedPrefix = escapeSqlLike(normalized)
        )
    }

    override suspend fun deleteMissingMedia(): Int = mediaItemDao.deleteMissing()

    override suspend fun getMonitoredRootsSnapshot(): List<MonitoredRoot> =
        monitoredRootDao.getAll().map(MonitoredRootEntity::toDomain)

    override suspend fun upsertMonitoredRoot(root: MonitoredRoot): Long =
        database.withTransaction {
            val entity = root.toEntity()
            if (entity.id > 0L) {
                monitoredRootDao.update(entity)
                entity.id
            } else {
                val existing = monitoredRootDao.getByTreeUri(entity.treeUri)
                if (existing != null) {
                    monitoredRootDao.update(entity.copy(id = existing.id))
                    existing.id
                } else {
                    monitoredRootDao.insert(entity)
                }
            }
        }

    override suspend fun deleteMonitoredRoot(rootId: Long) {
        monitoredRootDao.deleteById(rootId)
    }

    override suspend fun setPrimaryRoot(rootId: Long) {
        database.withTransaction {
            monitoredRootDao.clearPrimaryRoot()
            monitoredRootDao.markPrimaryRoot(rootId)
        }
    }

    /**
     * Preserves primary keys and avoids SQLite REPLACE semantics so ON DELETE CASCADE never
     * wipes `media_chapters` or `playlist_entries` when refreshing metadata.
     */
    private suspend fun upsertMediaInTransaction(item: MediaItem): Long {
        val entity = item.toEntity()
        return if (entity.id > 0L) {
            mediaItemDao.update(entity)
            entity.id
        } else {
            val existing = mediaItemDao.getEntityByDocumentUri(entity.documentUri)
            if (existing != null) {
                mediaItemDao.update(entity.copy(id = existing.id))
                existing.id
            } else {
                mediaItemDao.insert(entity)
            }
        }
    }
}
