package com.personal.tunevault.domain.usecase.download

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.DownloadMode
import com.personal.tunevault.domain.model.DownloadProgress
import com.personal.tunevault.domain.model.DownloadRequest
import com.personal.tunevault.domain.model.DownloadResult
import com.personal.tunevault.domain.model.DownloadStatus
import com.personal.tunevault.domain.model.DownloadTask
import com.personal.tunevault.domain.model.ExtractorUpdateStatus
import com.personal.tunevault.domain.model.LocalMediaMetadata
import com.personal.tunevault.domain.model.MediaChapter
import com.personal.tunevault.domain.model.MediaItem
import com.personal.tunevault.domain.model.MediaType
import com.personal.tunevault.domain.model.MonitoredRoot
import com.personal.tunevault.domain.model.PlayScope
import com.personal.tunevault.domain.model.Playlist
import com.personal.tunevault.domain.model.PlaylistWithItems
import com.personal.tunevault.domain.model.SafFileEntry
import com.personal.tunevault.domain.model.SlicingDraft
import com.personal.tunevault.domain.model.SubfolderInspection
import com.personal.tunevault.domain.model.UserPreferences
import com.personal.tunevault.domain.model.VideoComment
import com.personal.tunevault.domain.model.VideoInfo
import com.personal.tunevault.domain.model.VideoQuality
import com.personal.tunevault.domain.model.AudioFormat
import com.personal.tunevault.domain.repository.ChapterRepository
import com.personal.tunevault.domain.repository.MediaRepository
import com.personal.tunevault.domain.repository.PlaylistRepository
import com.personal.tunevault.domain.repository.PreferencesRepository
import com.personal.tunevault.domain.repository.SlicingDraftRepository
import com.personal.tunevault.domain.service.StorageGateway
import com.personal.tunevault.domain.service.VideoExtractorGateway
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class DrainDownloadQueueUseCaseTest {

    @Test
    fun `drains tasks strictly serially in timestamp and track order, isolates failure and applies delay`() = runTest {
        val taskRepo = InMemoryDownloadTaskRepository()
        val executionOrder = mutableListOf<String>()
        val recordedDelays = mutableListOf<Long>()

        taskRepo.upsertTasks(
            listOf(
                DownloadTask("t3", "https://www.youtube.com/watch?v=vid00000003", "Track 3", DownloadMode.SINGLE_AUDIO, createdAtEpochMs = 30L, batchId = "b1", trackNumber = 3, trackTotal = 3),
                DownloadTask("t1", "https://www.youtube.com/watch?v=vid00000001", "Track 1", DownloadMode.SINGLE_AUDIO, createdAtEpochMs = 10L, batchId = "b1", trackNumber = 1, trackTotal = 3),
                DownloadTask("t2", "https://www.youtube.com/watch?v=vid00000002", "Track 2", DownloadMode.SINGLE_AUDIO, createdAtEpochMs = 20L, batchId = "b1", trackNumber = 2, trackTotal = 3)
            )
        )

        val extractor = object : VideoExtractorGateway {
            override suspend fun ensureInitialized() = AppResult.Success(Unit)
            override suspend fun fetchVideoInfo(url: String) = AppResult.Failure(DomainError.NotFound("unused"))
            override suspend fun fetchTopComments(url: String, maxComments: Int) = AppResult.Success(emptyList<VideoComment>())
            override fun download(request: DownloadRequest): Flow<DownloadProgress> {
                executionOrder += request.processId
                return if (request.processId == "t2") {
                    flowOf(DownloadProgress.Failed("Bloqueio regional"))
                } else {
                    flowOf(
                        DownloadProgress.Completed(
                            DownloadResult(
                                outputFilePath = "/cache/${request.processId}.m4a",
                                fileName = "${request.processId}.m4a",
                                mediaType = MediaType.AUDIO,
                                durationMs = 120_000L,
                                fileSizeBytes = 1_000L,
                                videoInfo = VideoInfo(
                                    youtubeId = request.url.substringAfter("v="),
                                    canonicalUrl = request.url,
                                    title = "Title ${request.processId}",
                                    durationMs = 120_000L
                                )
                            )
                        )
                    )
                }
            }
            override suspend fun cancelProcess(processId: String) = Unit
            override suspend fun updateExtractor() = AppResult.Success(ExtractorUpdateStatus(false, message = "ok"))
            override suspend fun getExtractorVersion(): String? = null
        }

        val runner = RunDownloadTaskUseCase(
            videoExtractorGateway = extractor,
            storageGateway = NoOpStorageGateway(),
            downloadTaskRepository = taskRepo,
            mediaRepository = NoOpMediaRepository(),
            chapterRepository = NoOpChapterRepository(),
            playlistRepository = NoOpPlaylistRepository(),
            slicingDraftRepository = NoOpDraftRepository(),
            preferencesRepository = ConstantPrefsRepository(UserPreferences(primaryRootUri = "content://tree/root")),
            clock = { 100L }
        )

        val drainer = DrainDownloadQueueUseCase(
            downloadTaskRepository = taskRepo,
            runDownloadTaskUseCase = runner,
            interTaskDelayMs = 1_200L,
            delayFn = { ms -> recordedDelays += ms }
        )

        val summary = drainer(outputDirectoryProvider = { task -> "/cache/${task.id}" })

        assertEquals(listOf("t1", "t2", "t3"), executionOrder)
        assertEquals(listOf(1_200L, 1_200L), recordedDelays)
        assertEquals(2, summary.succeededCount)
        assertEquals(1, summary.failedCount)
        assertEquals(0, summary.cancelledCount)
        assertEquals(DownloadStatus.COMPLETED, taskRepo.getTaskById("t1")?.status)
        assertEquals(DownloadStatus.FAILED, taskRepo.getTaskById("t2")?.status)
        assertEquals(DownloadStatus.COMPLETED, taskRepo.getTaskById("t3")?.status)
    }

    @Test
    fun `skips task cancelled during inter-task pause`() = runTest {
        val taskRepo = InMemoryDownloadTaskRepository()
        val executionOrder = mutableListOf<String>()

        taskRepo.upsertTasks(
            listOf(
                DownloadTask("t1", "https://www.youtube.com/watch?v=vid00000001", "Track 1", DownloadMode.SINGLE_AUDIO, createdAtEpochMs = 1L),
                DownloadTask("t2", "https://www.youtube.com/watch?v=vid00000002", "Track 2", DownloadMode.SINGLE_AUDIO, createdAtEpochMs = 2L)
            )
        )

        val extractor = object : VideoExtractorGateway {
            override suspend fun ensureInitialized() = AppResult.Success(Unit)
            override suspend fun fetchVideoInfo(url: String) = AppResult.Failure(DomainError.NotFound("unused"))
            override suspend fun fetchTopComments(url: String, maxComments: Int) = AppResult.Success(emptyList<VideoComment>())
            override fun download(request: DownloadRequest): Flow<DownloadProgress> {
                executionOrder += request.processId
                return flowOf(
                    DownloadProgress.Completed(
                        DownloadResult(
                            outputFilePath = "/cache/${request.processId}.m4a",
                            fileName = "${request.processId}.m4a",
                            mediaType = MediaType.AUDIO,
                            durationMs = 60_000L,
                            fileSizeBytes = 500L
                        )
                    )
                )
            }
            override suspend fun cancelProcess(processId: String) = Unit
            override suspend fun updateExtractor() = AppResult.Success(ExtractorUpdateStatus(false, message = "ok"))
            override suspend fun getExtractorVersion(): String? = null
        }

        val runner = RunDownloadTaskUseCase(
            videoExtractorGateway = extractor,
            storageGateway = NoOpStorageGateway(),
            downloadTaskRepository = taskRepo,
            mediaRepository = NoOpMediaRepository(),
            chapterRepository = NoOpChapterRepository(),
            playlistRepository = NoOpPlaylistRepository(),
            slicingDraftRepository = NoOpDraftRepository(),
            preferencesRepository = ConstantPrefsRepository(UserPreferences(primaryRootUri = "content://tree/root"))
        )

        val drainer = DrainDownloadQueueUseCase(
            downloadTaskRepository = taskRepo,
            runDownloadTaskUseCase = runner,
            interTaskDelayMs = 1_000L,
            delayFn = {
                taskRepo.updateProgress("t2", DownloadStatus.CANCELLED, 0, null)
            }
        )

        val summary = drainer(outputDirectoryProvider = { "/cache/${it.id}" })
        assertEquals(listOf("t1"), executionOrder)
        assertEquals(1, summary.succeededCount)
        assertEquals(DownloadStatus.CANCELLED, taskRepo.getTaskById("t2")?.status)
    }

    @Test
    fun `uses 650ms default delay and does not add extra delay after skipped cancelled task`() = runTest {
        assertEquals(650L, DrainDownloadQueueUseCase.DEFAULT_INTER_TASK_DELAY_MS)

        val taskRepo = InMemoryDownloadTaskRepository()
        val executionOrder = mutableListOf<String>()
        val recordedDelays = mutableListOf<Long>()

        taskRepo.upsertTasks(
            listOf(
                DownloadTask("t1", "https://www.youtube.com/watch?v=vid00000001", "Track 1", DownloadMode.SINGLE_AUDIO, createdAtEpochMs = 1L),
                DownloadTask("t2", "https://www.youtube.com/watch?v=vid00000002", "Track 2", DownloadMode.SINGLE_AUDIO, createdAtEpochMs = 2L),
                DownloadTask("t3", "https://www.youtube.com/watch?v=vid00000003", "Track 3", DownloadMode.SINGLE_AUDIO, createdAtEpochMs = 3L)
            )
        )

        val extractor = object : VideoExtractorGateway {
            override suspend fun ensureInitialized() = AppResult.Success(Unit)
            override suspend fun fetchVideoInfo(url: String) = AppResult.Failure(DomainError.NotFound("unused"))
            override suspend fun fetchTopComments(url: String, maxComments: Int) = AppResult.Success(emptyList<VideoComment>())
            override fun download(request: DownloadRequest): Flow<DownloadProgress> {
                executionOrder += request.processId
                return flowOf(
                    DownloadProgress.Completed(
                        DownloadResult(
                            outputFilePath = "/cache/${request.processId}.m4a",
                            fileName = "${request.processId}.m4a",
                            mediaType = MediaType.AUDIO,
                            durationMs = 60_000L,
                            fileSizeBytes = 500L
                        )
                    )
                )
            }
            override suspend fun cancelProcess(processId: String) = Unit
            override suspend fun updateExtractor() = AppResult.Success(ExtractorUpdateStatus(false, message = "ok"))
            override suspend fun getExtractorVersion(): String? = null
        }

        val runner = RunDownloadTaskUseCase(
            videoExtractorGateway = extractor,
            storageGateway = NoOpStorageGateway(),
            downloadTaskRepository = taskRepo,
            mediaRepository = NoOpMediaRepository(),
            chapterRepository = NoOpChapterRepository(),
            playlistRepository = NoOpPlaylistRepository(),
            slicingDraftRepository = NoOpDraftRepository(),
            preferencesRepository = ConstantPrefsRepository(UserPreferences(primaryRootUri = "content://tree/root"))
        )

        val drainer = DrainDownloadQueueUseCase(
            downloadTaskRepository = taskRepo,
            runDownloadTaskUseCase = runner,
            delayFn = { ms ->
                recordedDelays += ms
                if (recordedDelays.size == 1) {
                    // Cancel t2 during the pause after t1; t3 should run next without a second pause.
                    taskRepo.updateProgress("t2", DownloadStatus.CANCELLED, 0, null)
                }
            }
        )

        val summary = drainer(outputDirectoryProvider = { "/cache/${it.id}" })

        assertEquals(listOf("t1", "t3"), executionOrder)
        assertEquals(listOf(650L), recordedDelays)
        assertEquals(2, summary.succeededCount)
        assertEquals(DownloadStatus.CANCELLED, taskRepo.getTaskById("t2")?.status)
    }

    private class NoOpStorageGateway : StorageGateway {
        override suspend fun persistTreePermission(treeUri: String) = AppResult.Success(MonitoredRoot(1L, treeUri, "Root", true))
        override suspend fun listSubfolders(treeUri: String) = AppResult.Success(emptyList<String>())
        override suspend fun createSubfolder(treeUri: String, relativePath: String) = AppResult.Success(relativePath)
        override suspend fun inspectSubfolder(treeUri: String, relativePath: String) = AppResult.Success(SubfolderInspection(relativePath, 0, 0, 0, 0))
        override suspend fun renameSubfolder(treeUri: String, oldRelativePath: String, newFolderName: String) = AppResult.Success(newFolderName)
        override suspend fun deleteSubfolder(treeUri: String, relativePath: String, moveContentsToParent: Boolean) = AppResult.Success(Unit)
        override suspend fun listSupportedFiles(treeUri: String) = AppResult.Success(emptyList<SafFileEntry>())
        override suspend fun copyLocalFileToSaf(localFilePath: String, treeUri: String, relativePath: String, targetFileName: String, mimeType: String) =
            AppResult.Success(SafFileEntry("content://doc/$targetFileName", relativePath, targetFileName, 1_000L, MediaType.AUDIO))
        override suspend fun copySafFileToLocal(documentUri: String, localDestPath: String) = AppResult.Success(localDestPath)
        override suspend fun deleteDocument(documentUri: String) = AppResult.Success(Unit)
        override suspend fun computeFastContentHash(documentUri: String, fileSizeBytes: Long) = AppResult.Success("hash")
        override suspend fun extractLocalMetadata(documentUri: String) = AppResult.Success(LocalMediaMetadata(null, null, null, null, 0L))
    }

    private class NoOpMediaRepository : MediaRepository {
        private var nextId = 1L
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
        override suspend fun upsertMedia(item: MediaItem) = nextId++
        override suspend fun upsertAllMedia(items: List<MediaItem>) = items.map { nextId++ }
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

    private class NoOpChapterRepository : ChapterRepository {
        override fun observeChapters(mediaId: Long) = emptyFlow<List<MediaChapter>>()
        override suspend fun getChapters(mediaId: Long) = emptyList<MediaChapter>()
        override suspend fun upsertChapter(chapter: MediaChapter) = 1L
        override suspend fun replaceChapters(mediaId: Long, chapters: List<MediaChapter>) = Unit
        override suspend fun deleteChapter(chapterId: Long) = Unit
        override suspend fun deleteAllChaptersForMedia(mediaId: Long) = Unit
    }

    private class NoOpPlaylistRepository : PlaylistRepository {
        override fun observePlaylists() = emptyFlow<List<Playlist>>()
        override fun observePlaylistWithItems(playlistId: Long) = emptyFlow<PlaylistWithItems?>()
        override suspend fun getPlaylistWithItems(playlistId: Long): PlaylistWithItems? = null
        override suspend fun createPlaylist(name: String, description: String?) = 1L
        override suspend fun updatePlaylist(playlistId: Long, name: String, description: String?) = Unit
        override suspend fun deletePlaylist(playlistId: Long) = Unit
        override suspend fun addMediaToPlaylist(playlistId: Long, mediaId: Long) = Unit
        override suspend fun addMultipleMediaToPlaylist(playlistId: Long, mediaIds: List<Long>) = Unit
        override suspend fun removeMediaFromPlaylist(playlistId: Long, mediaId: Long) = Unit
        override suspend fun reorderPlaylistEntries(playlistId: Long, orderedMediaIds: List<Long>) = Unit
    }

    private class NoOpDraftRepository : SlicingDraftRepository {
        override fun observeDrafts() = emptyFlow<List<SlicingDraft>>()
        override fun observeDraftById(draftId: Long) = emptyFlow<SlicingDraft?>()
        override suspend fun getDraftById(draftId: Long): SlicingDraft? = null
        override suspend fun getDraftBySourceFile(sourceFilePath: String): SlicingDraft? = null
        override suspend fun getAllDraftsSnapshot() = emptyList<SlicingDraft>()
        override suspend fun updateTargetPathPrefix(oldPrefix: String, newPrefix: String) = 0
        override suspend fun resetTargetPathForPrefix(oldPrefix: String, fallbackPath: String) = 0
        override suspend fun upsertDraft(draft: SlicingDraft) = 1L
        override suspend fun deleteDraft(draftId: Long) = Unit
    }

    private class ConstantPrefsRepository(initial: UserPreferences) : PreferencesRepository {
        private val flow = MutableStateFlow(initial)
        override fun observePreferences() = flow
        override suspend fun getPreferences() = flow.value
        override suspend fun setDefaultVideoQuality(quality: VideoQuality) = Unit
        override suspend fun setDefaultAudioFormat(format: AudioFormat) = Unit
        override suspend fun setOnboardingCompleted(completed: Boolean) = Unit
        override suspend fun setPrimaryRootUri(treeUri: String?) = Unit
        override suspend fun setYtDlpVersion(version: String?) = Unit
    }
}
