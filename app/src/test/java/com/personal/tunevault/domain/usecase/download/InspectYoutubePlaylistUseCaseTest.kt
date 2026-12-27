package com.personal.tunevault.domain.usecase.download

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.DownloadMode
import com.personal.tunevault.domain.model.DownloadProgress
import com.personal.tunevault.domain.model.DownloadRequest
import com.personal.tunevault.domain.model.ExtractorUpdateStatus
import com.personal.tunevault.domain.model.MediaItem
import com.personal.tunevault.domain.model.MediaType
import com.personal.tunevault.domain.model.MonitoredRoot
import com.personal.tunevault.domain.model.PlayScope
import com.personal.tunevault.domain.model.PlaylistEntryInfo
import com.personal.tunevault.domain.model.PlaylistInfo
import com.personal.tunevault.domain.model.VideoComment
import com.personal.tunevault.domain.model.VideoInfo
import com.personal.tunevault.domain.repository.MediaRepository
import com.personal.tunevault.domain.service.VideoExtractorGateway
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InspectYoutubePlaylistUseCaseTest {

    @Test
    fun `marks entries already present in local library via sourceYoutubeId`() = runTest {
        val playlistInfo = PlaylistInfo(
            playlistId = "OLAK5uy_abc123",
            canonicalUrl = "https://www.youtube.com/playlist?list=OLAK5uy_abc123",
            title = "Open Session",
            uploader = "Open Archive - Topic",
            entries = listOf(
                PlaylistEntryInfo(1, "vid00000001", "https://www.youtube.com/watch?v=vid00000001", "Opening Theme", durationMs = 65_000L),
                PlaylistEntryInfo(2, "vid00000002", "https://www.youtube.com/watch?v=vid00000002", "Horizon", durationMs = 169_000L),
                PlaylistEntryInfo(3, "vid00000003", "https://www.youtube.com/watch?v=vid00000003", "Time", durationMs = 413_000L)
            )
        )
        val extractor = object : VideoExtractorGateway {
            override suspend fun ensureInitialized() = AppResult.Success(Unit)
            override suspend fun fetchVideoInfo(url: String) = AppResult.Failure(DomainError.NotFound("unused"))
            override suspend fun fetchPlaylistInfo(url: String, maxEntries: Int) = AppResult.Success(playlistInfo)
            override suspend fun fetchTopComments(url: String, maxComments: Int) = AppResult.Success(emptyList<VideoComment>())
            override fun download(request: DownloadRequest): Flow<DownloadProgress> = emptyFlow()
            override suspend fun cancelProcess(processId: String) = Unit
            override suspend fun updateExtractor() = AppResult.Success(ExtractorUpdateStatus(false, message = "ok"))
            override suspend fun getExtractorVersion(): String? = null
        }
        val existingMedia = MediaItem(
            id = 10L,
            documentUri = "content://doc/horizon",
            relativePath = "Open Archive/Open Session",
            fileName = "02 - Horizon.m4a",
            title = "Horizon",
            mediaType = MediaType.AUDIO,
            durationMs = 169_000L,
            fileSizeBytes = 3_000_000L,
            partialHashHex = "abc",
            sourceYoutubeId = "vid00000002"
        )
        val mediaRepo = object : MediaRepository {
            override fun observeAllMedia(mediaTypeFilter: MediaType?, includeMissing: Boolean) = emptyFlow<List<MediaItem>>()
            override fun observeMediaByFolder(relativePath: String, includeSubfolders: Boolean, mediaTypeFilter: MediaType?) = emptyFlow<List<MediaItem>>()
            override fun observeMediaById(mediaId: Long) = emptyFlow<MediaItem?>()
            override fun searchMedia(query: String, mediaTypeFilter: MediaType?) = emptyFlow<List<MediaItem>>()
            override fun observeDistinctFolderPaths() = emptyFlow<List<String>>()
            override fun observeMonitoredRoots() = emptyFlow<List<MonitoredRoot>>()
            override suspend fun getMediaById(mediaId: Long) = null
            override suspend fun getMediaByDocumentUri(documentUri: String) = null
            override suspend fun getAllMediaSnapshot(includeMissing: Boolean) = listOf(existingMedia)
            override suspend fun getMediaForScope(scope: PlayScope) = listOf(existingMedia)
            override suspend fun upsertMedia(item: MediaItem) = 1L
            override suspend fun upsertAllMedia(items: List<MediaItem>) = emptyList<Long>()
            override suspend fun updateMediaLocation(mediaId: Long, documentUri: String, relativePath: String, fileName: String, isMissing: Boolean) = Unit
            override suspend fun updateRelativePathPrefix(oldPrefix: String, newPrefix: String) = 0
            override suspend fun markMissing(mediaIds: List<Long>, isMissing: Boolean) = Unit
            override suspend fun updateLastPlayedPosition(mediaId: Long, positionMs: Long) = Unit
            override suspend fun updateRawDescription(mediaId: Long, rawDescription: String?) = Unit
            override suspend fun deleteMediaById(mediaId: Long) = Unit
            override suspend fun deleteMediaByFolderPrefix(relativePathPrefix: String) = 0
            override suspend fun deleteMissingMedia() = 0
            override suspend fun getMonitoredRootsSnapshot() = emptyList<MonitoredRoot>()
            override suspend fun upsertMonitoredRoot(root: MonitoredRoot) = 1L
            override suspend fun deleteMonitoredRoot(rootId: Long) = Unit
            override suspend fun setPrimaryRoot(rootId: Long) = Unit
        }

        val useCase = InspectYoutubePlaylistUseCase(extractor, mediaRepo)
        val result = useCase("https://music.youtube.com/watch?v=vid00000001&list=OLAK5uy_abc123")

        assertTrue(result is AppResult.Success)
        val info = (result as AppResult.Success).data
        assertFalse(info.entries[0].alreadyInLibrary)
        assertTrue(info.entries[1].alreadyInLibrary)
        assertFalse(info.entries[2].alreadyInLibrary)
    }

    @Test
    fun `rejects single video url without playlist`() = runTest {
        val extractor = object : VideoExtractorGateway {
            override suspend fun ensureInitialized() = AppResult.Success(Unit)
            override suspend fun fetchVideoInfo(url: String): AppResult<VideoInfo, DomainError> = error("should not be called")
            override suspend fun fetchTopComments(url: String, maxComments: Int) = AppResult.Success(emptyList<VideoComment>())
            override fun download(request: DownloadRequest): Flow<DownloadProgress> = emptyFlow()
            override suspend fun cancelProcess(processId: String) = Unit
            override suspend fun updateExtractor() = AppResult.Success(ExtractorUpdateStatus(false, message = "ok"))
            override suspend fun getExtractorVersion(): String? = null
        }
        val mediaRepo = object : MediaRepository {
            override fun observeAllMedia(mediaTypeFilter: MediaType?, includeMissing: Boolean) = emptyFlow<List<MediaItem>>()
            override fun observeMediaByFolder(relativePath: String, includeSubfolders: Boolean, mediaTypeFilter: MediaType?) = emptyFlow<List<MediaItem>>()
            override fun observeMediaById(mediaId: Long) = emptyFlow<MediaItem?>()
            override fun searchMedia(query: String, mediaTypeFilter: MediaType?) = emptyFlow<List<MediaItem>>()
            override fun observeDistinctFolderPaths() = emptyFlow<List<String>>()
            override fun observeMonitoredRoots() = emptyFlow<List<MonitoredRoot>>()
            override suspend fun getMediaById(mediaId: Long) = null
            override suspend fun getMediaByDocumentUri(documentUri: String) = null
            override suspend fun getAllMediaSnapshot(includeMissing: Boolean) = emptyList<MediaItem>()
            override suspend fun getMediaForScope(scope: PlayScope) = emptyList<MediaItem>()
            override suspend fun upsertMedia(item: MediaItem) = 1L
            override suspend fun upsertAllMedia(items: List<MediaItem>) = emptyList<Long>()
            override suspend fun updateMediaLocation(mediaId: Long, documentUri: String, relativePath: String, fileName: String, isMissing: Boolean) = Unit
            override suspend fun updateRelativePathPrefix(oldPrefix: String, newPrefix: String) = 0
            override suspend fun markMissing(mediaIds: List<Long>, isMissing: Boolean) = Unit
            override suspend fun updateLastPlayedPosition(mediaId: Long, positionMs: Long) = Unit
            override suspend fun updateRawDescription(mediaId: Long, rawDescription: String?) = Unit
            override suspend fun deleteMediaById(mediaId: Long) = Unit
            override suspend fun deleteMediaByFolderPrefix(relativePathPrefix: String) = 0
            override suspend fun deleteMissingMedia() = 0
            override suspend fun getMonitoredRootsSnapshot() = emptyList<MonitoredRoot>()
            override suspend fun upsertMonitoredRoot(root: MonitoredRoot) = 1L
            override suspend fun deleteMonitoredRoot(rootId: Long) = Unit
            override suspend fun setPrimaryRoot(rootId: Long) = Unit
        }

        val useCase = InspectYoutubePlaylistUseCase(extractor, mediaRepo)
        val result = useCase("https://www.youtube.com/watch?v=vid00000001&list=RDvid00000001")

        assertTrue(result is AppResult.Failure && result.error is DomainError.InvalidInput)
    }
}
