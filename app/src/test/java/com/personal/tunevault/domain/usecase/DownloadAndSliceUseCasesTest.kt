package com.personal.tunevault.domain.usecase

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.AudioFormat
import com.personal.tunevault.domain.model.AudioStreamProbe
import com.personal.tunevault.domain.model.DiagnosticCategory
import com.personal.tunevault.domain.model.DiagnosticLogEntry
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
import com.personal.tunevault.domain.model.SegmentSource
import com.personal.tunevault.domain.model.SubfolderInspection
import com.personal.tunevault.domain.model.SliceProgress
import com.personal.tunevault.domain.model.SliceRequest
import com.personal.tunevault.domain.model.SliceSegment
import com.personal.tunevault.domain.model.SlicedTrackOutput
import com.personal.tunevault.domain.model.SlicingDraft
import com.personal.tunevault.domain.model.UserPreferences
import com.personal.tunevault.domain.model.VideoChapterInfo
import com.personal.tunevault.domain.model.VideoComment
import com.personal.tunevault.domain.model.VideoInfo
import com.personal.tunevault.domain.model.VideoQuality
import com.personal.tunevault.domain.repository.ChapterRepository
import com.personal.tunevault.domain.repository.DownloadTaskRepository
import com.personal.tunevault.domain.repository.MediaRepository
import com.personal.tunevault.domain.repository.PlaylistRepository
import com.personal.tunevault.domain.repository.PreferencesRepository
import com.personal.tunevault.domain.repository.SlicingDraftRepository
import com.personal.tunevault.domain.service.AudioSlicerGateway
import com.personal.tunevault.domain.service.DiagnosticLogger
import com.personal.tunevault.domain.service.StorageGateway
import com.personal.tunevault.domain.service.VideoExtractorGateway
import com.personal.tunevault.domain.usecase.download.RunDownloadTaskUseCase
import com.personal.tunevault.domain.usecase.slice.AlbumSliceJobSpec
import com.personal.tunevault.domain.usecase.slice.SliceAlbumUseCase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadAndSliceUseCasesTest {

    @Test
    fun `RunDownloadTaskUseCase saves rawDescription, native chapters and target playlist link`() = runTest {
        val taskRepo = FakeDownloadTaskRepository()
        val mediaRepo = FakeMediaRepository()
        val chapterRepo = FakeChapterRepository()
        val playlistRepo = FakePlaylistRepository()
        val draftRepo = FakeSlicingDraftRepository()
        val prefsRepo = FakePreferencesRepository(
            UserPreferences(primaryRootUri = "content://tree/root")
        )
        val storage = FakeStorageGateway()
        val extractor = FakeExtractorGateway(
            downloadResult = DownloadResult(
                outputFilePath = "/cache/dl/podcast.mp4",
                fileName = "Podcast 142 [abc123def45].mp4",
                mediaType = MediaType.VIDEO,
                durationMs = 600_000L,
                fileSizeBytes = 10_000_000L,
                videoInfo = VideoInfo(
                    youtubeId = "abc123def45",
                    canonicalUrl = "https://www.youtube.com/watch?v=abc123def45",
                    title = "Podcast #142",
                    uploader = "Canal Tech",
                    durationMs = 600_000L,
                    description = "Descrição completa para uso offline.",
                    chapters = listOf(
                        VideoChapterInfo("Intro", 0L, 120_000L),
                        VideoChapterInfo("Arquitetura", 120_000L, 600_000L)
                    )
                ),
                audioProbe = AudioStreamProbe(
                    audioCodec = "OPUS",
                    audioBitrateKbps = 156,
                    sourceFormatId = "251"
                )
            )
        )

        val playlistId = playlistRepo.createPlaylist("Favoritos")
        taskRepo.upsertTask(
            DownloadTask(
                id = "task_1",
                youtubeUrl = "https://www.youtube.com/watch?v=abc123def45",
                title = "Podcast #142",
                mode = DownloadMode.VIDEO,
                targetRelativePath = "Podcasts",
                targetPlaylistId = playlistId
            )
        )

        val useCase = RunDownloadTaskUseCase(
            videoExtractorGateway = extractor,
            storageGateway = storage,
            downloadTaskRepository = taskRepo,
            mediaRepository = mediaRepo,
            chapterRepository = chapterRepo,
            playlistRepository = playlistRepo,
            slicingDraftRepository = draftRepo,
            preferencesRepository = prefsRepo,
            clock = { 1_000L }
        )

        val outcome = useCase(taskId = "task_1", outputDirectoryPath = "/cache/dl")

        assertTrue(outcome is AppResult.Success)
        val mediaId = requireNotNull((outcome as AppResult.Success).data.mediaId)
        val savedMedia = mediaRepo.getMediaById(mediaId)
        assertNotNull(savedMedia)
        assertEquals("Descrição completa para uso offline.", savedMedia!!.rawDescription)
        assertEquals("abc123def45", savedMedia.sourceYoutubeId)
        assertEquals("Podcasts", savedMedia.relativePath)
        assertEquals("OPUS", savedMedia.audioCodec)
        assertEquals(156, savedMedia.audioBitrateKbps)

        val savedChapters = chapterRepo.getChapters(mediaId)
        assertEquals(2, savedChapters.size)
        assertEquals(SegmentSource.YOUTUBE_NATIVE, savedChapters[0].source)
        assertEquals("Intro", savedChapters[0].title)
        assertEquals(listOf(mediaId), playlistRepo.entriesByPlaylist[playlistId])
        assertEquals(DownloadStatus.COMPLETED, taskRepo.getTaskById("task_1")?.status)
        assertEquals(
            "ADR-06 Part B.5: must skip redundant SAF extractLocalMetadata when VideoInfo and duration are already known",
            0,
            storage.extractLocalMetadataCalls
        )
    }

    @Test
    fun `RunDownloadTaskUseCase falls back to extractLocalMetadata when videoInfo is null`() = runTest {
        val taskRepo = FakeDownloadTaskRepository()
        val mediaRepo = FakeMediaRepository()
        val prefsRepo = FakePreferencesRepository(
            UserPreferences(primaryRootUri = "content://tree/root")
        )
        val storage = FakeStorageGateway(
            localMetadata = LocalMediaMetadata(
                title = "Metadata From File",
                artist = "Local Artist",
                album = "Local Album",
                trackNumber = 4,
                durationMs = 240_000L
            )
        )
        val extractor = FakeExtractorGateway(
            downloadResult = DownloadResult(
                outputFilePath = "/cache/dl/audio.m4a",
                fileName = "audio.m4a",
                mediaType = MediaType.AUDIO,
                durationMs = 0L,
                fileSizeBytes = 3_000_000L,
                videoInfo = null
            )
        )
        taskRepo.upsertTask(
            DownloadTask(
                id = "task_fallback_meta",
                youtubeUrl = "https://www.youtube.com/watch?v=abc123def45",
                title = "Fallback Title",
                mode = DownloadMode.SINGLE_AUDIO,
                targetRelativePath = ""
            )
        )

        val useCase = RunDownloadTaskUseCase(
            videoExtractorGateway = extractor,
            storageGateway = storage,
            downloadTaskRepository = taskRepo,
            mediaRepository = mediaRepo,
            chapterRepository = FakeChapterRepository(),
            playlistRepository = FakePlaylistRepository(),
            slicingDraftRepository = FakeSlicingDraftRepository(),
            preferencesRepository = prefsRepo,
            clock = { 4_000L }
        )

        val outcome = useCase(taskId = "task_fallback_meta", outputDirectoryPath = "/cache/dl")
        assertTrue(outcome is AppResult.Success)
        assertEquals(1, storage.extractLocalMetadataCalls)
        val saved = requireNotNull(mediaRepo.getMediaById(requireNotNull((outcome as AppResult.Success).data.mediaId)))
        assertEquals("Metadata From File", saved.title)
        assertEquals("Local Artist", saved.artist)
        assertEquals(240_000L, saved.durationMs)
    }

    @Test
    fun `RunDownloadTaskUseCase creates SlicingDraft pre-populated from description for ALBUM_TO_SLICE`() = runTest {
        val taskRepo = FakeDownloadTaskRepository()
        val draftRepo = FakeSlicingDraftRepository()
        val extractor = FakeExtractorGateway(
            downloadResult = DownloadResult(
                outputFilePath = "/files/album_sources/a1/album.m4a",
                fileName = "album.m4a",
                mediaType = MediaType.AUDIO,
                durationMs = 300_000L,
                fileSizeBytes = 5_000_000L,
                videoInfo = VideoInfo(
                    youtubeId = "xyz98765432",
                    canonicalUrl = "https://www.youtube.com/watch?v=xyz98765432",
                    title = "Full Album",
                    uploader = "The Band",
                    durationMs = 300_000L,
                    description = "00:00 Intro\n01:30 Track Two"
                )
            )
        )

        taskRepo.upsertTask(
            DownloadTask(
                id = "a1",
                youtubeUrl = "https://www.youtube.com/watch?v=xyz98765432",
                title = "Full Album",
                mode = DownloadMode.ALBUM_TO_SLICE,
                targetRelativePath = "Rock"
            )
        )

        val useCase = RunDownloadTaskUseCase(
            videoExtractorGateway = extractor,
            storageGateway = FakeStorageGateway(),
            downloadTaskRepository = taskRepo,
            mediaRepository = FakeMediaRepository(),
            chapterRepository = FakeChapterRepository(),
            playlistRepository = FakePlaylistRepository(),
            slicingDraftRepository = draftRepo,
            preferencesRepository = FakePreferencesRepository(UserPreferences()),
            clock = { 2_000L }
        )

        val outcome = useCase(taskId = "a1", outputDirectoryPath = "/files/album_sources/a1")

        assertTrue(outcome is AppResult.Success)
        val draftId = requireNotNull((outcome as AppResult.Success).data.draftId)
        val draft = draftRepo.getDraftById(draftId)
        assertNotNull(draft)
        assertEquals(2, draft!!.segments.size)
        assertEquals("Intro", draft.segments[0].title)
        assertEquals(90_000L, draft.segments[1].startMs)
        assertEquals("Rock", draft.targetRelativePath)
        assertEquals(
            "/files/album_sources/a1/album.m4a",
            taskRepo.getTaskById("a1")?.rawTempFilePath
        )
    }

    @Test
    fun `RunDownloadTaskUseCase applies batch numbering, album metadata overrides and lossless remux`() = runTest {
        val taskRepo = FakeDownloadTaskRepository()
        val mediaRepo = FakeMediaRepository()
        val prefsRepo = FakePreferencesRepository(
            UserPreferences(primaryRootUri = "content://tree/root")
        )
        val remuxCalls = mutableListOf<String>()
        val remuxGateway = object : AudioSlicerGateway {
            override suspend fun detectSilences(
                inputFilePath: String,
                noiseDb: Int,
                minDurationSec: Double
            ): AppResult<List<LongRange>, DomainError> = AppResult.Success(emptyList())

            override fun sliceAlbum(request: SliceRequest): Flow<SliceProgress> = emptyFlow()

            override suspend fun applyAudioMetadataLossless(
                inputFilePath: String,
                title: String,
                artist: String?,
                album: String?,
                trackNumber: Int?,
                trackTotal: Int?
            ): AppResult<String, DomainError> {
                remuxCalls += "$title|$artist|$album|$trackNumber/$trackTotal"
                return AppResult.Success("$inputFilePath.tagged")
            }

            override suspend fun cancelProcess(processId: String) = Unit
        }

        val extractor = FakeExtractorGateway(
            downloadResult = DownloadResult(
                outputFilePath = "/cache/dl/horizon.m4a",
                fileName = "Horizon [xyz98765432].m4a",
                mediaType = MediaType.AUDIO,
                durationMs = 170_000L,
                fileSizeBytes = 2_000_000L,
                videoInfo = VideoInfo(
                    youtubeId = "xyz98765432",
                    canonicalUrl = "https://www.youtube.com/watch?v=xyz98765432",
                    title = "Horizon (Extended)",
                    uploader = "Open Archive - Topic",
                    durationMs = 170_000L
                )
            )
        )

        taskRepo.upsertTask(
            DownloadTask(
                id = "b_t2",
                youtubeUrl = "https://www.youtube.com/watch?v=xyz98765432",
                title = "Horizon (Extended)",
                mode = DownloadMode.SINGLE_AUDIO,
                targetRelativePath = "Open Archive/Open Session",
                batchId = "batch_1",
                batchTitle = "Open Session Suite",
                albumOverride = "Open Session Suite",
                artistOverride = "Open Archive",
                trackNumber = 2,
                trackTotal = 10
            )
        )

        val useCase = RunDownloadTaskUseCase(
            videoExtractorGateway = extractor,
            storageGateway = FakeStorageGateway(),
            downloadTaskRepository = taskRepo,
            mediaRepository = mediaRepo,
            chapterRepository = FakeChapterRepository(),
            playlistRepository = FakePlaylistRepository(),
            slicingDraftRepository = FakeSlicingDraftRepository(),
            preferencesRepository = prefsRepo,
            clock = { 3_000L },
            audioSlicerGateway = remuxGateway
        )

        val result = useCase(taskId = "b_t2", outputDirectoryPath = "/cache/dl")
        assertTrue(result is AppResult.Success)
        val mediaId = requireNotNull((result as AppResult.Success).data.mediaId)
        val saved = requireNotNull(mediaRepo.getMediaById(mediaId))

        assertEquals("02 - Horizon (Extended).m4a", saved.fileName)
        assertEquals("Open Archive", saved.artist)
        assertEquals("Open Session Suite", saved.album)
        assertEquals(2, saved.trackNumber)
        assertEquals(listOf("Horizon (Extended)|Open Archive|Open Session Suite|2/10"), remuxCalls)
    }

    @Test
    fun `SliceAlbumUseCase indexes sliced tracks, creates playlist and removes completed draft`() = runTest {
        val mediaRepo = FakeMediaRepository()
        val playlistRepo = FakePlaylistRepository()
        val draftRepo = FakeSlicingDraftRepository()
        val storage = FakeStorageGateway()

        val draftId = draftRepo.upsertDraft(
            SlicingDraft(
                sourceFilePath = "/files/album_sources/raw.m4a",
                albumTitle = "Open Session",
                artistName = "Open Archive",
                targetRelativePath = "Rock/Archive",
                createPlaylist = true
            )
        )

        val seg1 = SliceSegment("s1", 1, "Opening Theme", 0L, 65_000L)
        val seg2 = SliceSegment("s2", 2, "Horizon", 65_000L, 234_000L)

        val slicer = object : AudioSlicerGateway {
            override suspend fun detectSilences(
                inputFilePath: String,
                noiseDb: Int,
                minDurationSec: Double
            ): AppResult<List<LongRange>, DomainError> = AppResult.Success(emptyList())

            override fun sliceAlbum(request: SliceRequest): Flow<SliceProgress> = flowOf(
                SliceProgress.ProcessingTrack(1, 2, seg1.title),
                SliceProgress.ProcessingTrack(2, 2, seg2.title),
                SliceProgress.Completed(
                    listOf(
                        SlicedTrackOutput(
                            segment = seg1,
                            safEntry = SafFileEntry(
                                documentUri = "content://doc/1",
                                relativePath = "Rock/Archive",
                                fileName = "01 - Opening Theme.m4a",
                                fileSizeBytes = 1_000_000L,
                                mediaType = MediaType.AUDIO
                            ),
                            partialHashHex = "hash1",
                            audioProbe = AudioStreamProbe(audioCodec = "AAC", audioBitrateKbps = 128)
                        ),
                        SlicedTrackOutput(
                            segment = seg2,
                            safEntry = SafFileEntry(
                                documentUri = "content://doc/2",
                                relativePath = "Rock/Archive",
                                fileName = "02 - Horizon.m4a",
                                fileSizeBytes = 2_000_000L,
                                mediaType = MediaType.AUDIO
                            ),
                            partialHashHex = "hash2",
                            audioProbe = AudioStreamProbe(audioCodec = "OPUS", audioBitrateKbps = 160)
                        )
                    )
                )
            )

            override suspend fun cancelProcess(processId: String) = Unit
        }

        val useCase = SliceAlbumUseCase(
            audioSlicerGateway = slicer,
            mediaRepository = mediaRepo,
            playlistRepository = playlistRepo,
            slicingDraftRepository = draftRepo,
            storageGateway = storage,
            clock = { 3_000L }
        )

        val result = useCase(
            AlbumSliceJobSpec(
                request = SliceRequest(
                    processId = "slice_1",
                    sourceFilePath = "/files/album_sources/raw.m4a",
                    workDirectoryPath = "/cache/slices/slice_1",
                    targetTreeUri = "content://tree/root",
                    targetRelativePath = "Rock/Archive",
                    albumTitle = "Open Session",
                    artistName = "Open Archive",
                    segments = listOf(seg1, seg2)
                ),
                draftId = draftId,
                createPlaylist = true,
                playlistName = "Open Session",
                sourceYoutubeId = "abc123def45",
                sourceDocumentUriToDelete = "content://doc/source"
            )
        )

        assertTrue(result is AppResult.Success)
        val summary = (result as AppResult.Success).data
        assertEquals(2, summary.createdMediaIds.size)
        assertNotNull(summary.playlistId)
        assertTrue(summary.deletedSourceDocument)
        assertEquals(summary.createdMediaIds, playlistRepo.entriesByPlaylist[summary.playlistId])
        assertNull(draftRepo.getDraftById(draftId))
        assertEquals(listOf("content://doc/source"), storage.deletedUris)
        val firstTrack = mediaRepo.getMediaById(summary.createdMediaIds[0])!!
        val secondTrack = mediaRepo.getMediaById(summary.createdMediaIds[1])!!
        assertEquals("AAC", firstTrack.audioCodec)
        assertEquals(128, firstTrack.audioBitrateKbps)
        assertEquals("OPUS", secondTrack.audioCodec)
        assertEquals(160, secondTrack.audioBitrateKbps)
    }

    @Test
    fun `RunDownloadTaskUseCase logs SAF_STORAGE failure with taskId and batchId and skips extractor re-log`() = runTest {
        val taskRepo = FakeDownloadTaskRepository()
        val logged = mutableListOf<DiagnosticLogEntry>()
        val logger = object : DiagnosticLogger {
            override suspend fun record(entry: DiagnosticLogEntry) {
                logged += entry
            }
        }
        val failingCopyStorage = object : StorageGateway by FakeStorageGateway() {
            override suspend fun copyLocalFileToSaf(
                localFilePath: String,
                treeUri: String,
                relativePath: String,
                targetFileName: String,
                mimeType: String
            ): AppResult<SafFileEntry, DomainError> =
                AppResult.Failure(DomainError.Storage("Permissão SAF revogada"))
        }
        val extractor = FakeExtractorGateway(
            downloadResult = DownloadResult(
                outputFilePath = "/cache/dl/song.m4a",
                fileName = "song.m4a",
                mediaType = MediaType.AUDIO,
                durationMs = 120_000L,
                fileSizeBytes = 1_500_000L
            )
        )
        taskRepo.upsertTask(
            DownloadTask(
                id = "t_saf_fail",
                youtubeUrl = "https://www.youtube.com/watch?v=abc123def45",
                title = "Faixa SAF",
                mode = DownloadMode.SINGLE_AUDIO,
                targetRelativePath = "Rock/Album",
                batchId = "batch_99"
            )
        )

        val useCase = RunDownloadTaskUseCase(
            videoExtractorGateway = extractor,
            storageGateway = failingCopyStorage,
            downloadTaskRepository = taskRepo,
            mediaRepository = FakeMediaRepository(),
            chapterRepository = FakeChapterRepository(),
            playlistRepository = FakePlaylistRepository(),
            slicingDraftRepository = FakeSlicingDraftRepository(),
            preferencesRepository = FakePreferencesRepository(
                UserPreferences(primaryRootUri = "content://tree/root")
            ),
            clock = { 4_000L },
            diagnosticLogger = logger
        )

        val res = useCase(taskId = "t_saf_fail", outputDirectoryPath = "/cache/dl")
        assertTrue(res is AppResult.Failure)
        assertEquals(1, logged.size)
        assertEquals(DiagnosticCategory.SAF_STORAGE, logged.single().category)
        assertEquals("copyLocalFileToSaf", logged.single().operation)
        assertEquals("t_saf_fail", logged.single().taskId)
        assertEquals("batch_99", logged.single().batchId)

        // Extraction failure must NOT be re-logged by RunDownloadTaskUseCase (already logged by adapter).
        logged.clear()
        val failingExtractor = object : VideoExtractorGateway {
            override suspend fun ensureInitialized() = AppResult.Success(Unit)
            override suspend fun fetchVideoInfo(url: String) = AppResult.Failure(DomainError.NotFound("x"))
            override suspend fun fetchTopComments(url: String, maxComments: Int) = AppResult.Success(emptyList<VideoComment>())
            override fun download(request: DownloadRequest): Flow<DownloadProgress> =
                flowOf(DownloadProgress.Failed("HTTP 403"))
            override suspend fun cancelProcess(processId: String) = Unit
            override suspend fun updateExtractor() = AppResult.Success(ExtractorUpdateStatus(false, null, "ok"))
            override suspend fun getExtractorVersion(): String? = null
        }
        taskRepo.upsertTask(
            DownloadTask(
                id = "t_ext_fail",
                youtubeUrl = "https://www.youtube.com/watch?v=abc123def45",
                title = "Faixa Ext",
                mode = DownloadMode.SINGLE_AUDIO
            )
        )
        val extUseCase = RunDownloadTaskUseCase(
            videoExtractorGateway = failingExtractor,
            storageGateway = FakeStorageGateway(),
            downloadTaskRepository = taskRepo,
            mediaRepository = FakeMediaRepository(),
            chapterRepository = FakeChapterRepository(),
            playlistRepository = FakePlaylistRepository(),
            slicingDraftRepository = FakeSlicingDraftRepository(),
            preferencesRepository = FakePreferencesRepository(
                UserPreferences(primaryRootUri = "content://tree/root")
            ),
            clock = { 5_000L },
            diagnosticLogger = logger
        )
        assertTrue(extUseCase(taskId = "t_ext_fail", outputDirectoryPath = "/cache/dl") is AppResult.Failure)
        assertTrue("Extraction failure must not be duplicated by use case", logged.isEmpty())
    }

    private class FakeExtractorGateway(
        private val downloadResult: DownloadResult
    ) : VideoExtractorGateway {
        override suspend fun ensureInitialized(): AppResult<Unit, DomainError> = AppResult.Success(Unit)
        override suspend fun fetchVideoInfo(url: String): AppResult<VideoInfo, DomainError> =
            AppResult.Failure(DomainError.NotFound("unused"))
        override suspend fun fetchTopComments(url: String, maxComments: Int): AppResult<List<VideoComment>, DomainError> =
            AppResult.Success(emptyList())
        override fun download(request: DownloadRequest): Flow<DownloadProgress> = flowOf(
            DownloadProgress.Progress(50, 2L, null),
            DownloadProgress.Completed(downloadResult)
        )
        override suspend fun cancelProcess(processId: String) = Unit
        override suspend fun updateExtractor(): AppResult<ExtractorUpdateStatus, DomainError> =
            AppResult.Success(ExtractorUpdateStatus(false, "2026.12.01", "ok"))
        override suspend fun getExtractorVersion(): String? = "2026.12.01"
    }

    private class FakeStorageGateway(
        private val localMetadata: LocalMediaMetadata = LocalMediaMetadata(null, null, null, null, 0L)
    ) : StorageGateway {
        val deletedUris = mutableListOf<String>()
        var extractLocalMetadataCalls: Int = 0

        override suspend fun persistTreePermission(treeUri: String): AppResult<MonitoredRoot, DomainError> =
            AppResult.Success(MonitoredRoot(1L, treeUri, "Root", true))
        override suspend fun listSubfolders(treeUri: String): AppResult<List<String>, DomainError> =
            AppResult.Success(emptyList())
        override suspend fun createSubfolder(treeUri: String, relativePath: String): AppResult<String, DomainError> =
            AppResult.Success(relativePath)
        override suspend fun inspectSubfolder(treeUri: String, relativePath: String): AppResult<SubfolderInspection, DomainError> =
            AppResult.Success(SubfolderInspection(relativePath, 0, 0, 0, 0))
        override suspend fun renameSubfolder(treeUri: String, oldRelativePath: String, newFolderName: String): AppResult<String, DomainError> =
            AppResult.Success(newFolderName)
        override suspend fun deleteSubfolder(treeUri: String, relativePath: String, moveContentsToParent: Boolean): AppResult<Unit, DomainError> =
            AppResult.Success(Unit)
        override suspend fun listSupportedFiles(treeUri: String): AppResult<List<SafFileEntry>, DomainError> =
            AppResult.Success(emptyList())
        override suspend fun copyLocalFileToSaf(
            localFilePath: String,
            treeUri: String,
            relativePath: String,
            targetFileName: String,
            mimeType: String
        ): AppResult<SafFileEntry, DomainError> = AppResult.Success(
            SafFileEntry(
                documentUri = "content://doc/$targetFileName",
                relativePath = relativePath,
                fileName = targetFileName,
                fileSizeBytes = 10_000_000L,
                mediaType = if (mimeType.startsWith("video/")) MediaType.VIDEO else MediaType.AUDIO
            )
        )
        override suspend fun copySafFileToLocal(documentUri: String, localDestPath: String): AppResult<String, DomainError> =
            AppResult.Success(localDestPath)
        override suspend fun deleteDocument(documentUri: String): AppResult<Unit, DomainError> {
            deletedUris += documentUri
            return AppResult.Success(Unit)
        }
        override suspend fun computeFastContentHash(documentUri: String, fileSizeBytes: Long): AppResult<String, DomainError> =
            AppResult.Success("abcdef0123456789")
        override suspend fun extractLocalMetadata(documentUri: String): AppResult<LocalMediaMetadata, DomainError> {
            extractLocalMetadataCalls++
            return AppResult.Success(localMetadata)
        }
    }

    private class FakeDownloadTaskRepository : DownloadTaskRepository {
        private val tasks = linkedMapOf<String, DownloadTask>()

        override fun observeTasks(): Flow<List<DownloadTask>> = emptyFlow()
        override fun observeTaskById(taskId: String): Flow<DownloadTask?> = emptyFlow()
        override suspend fun getTaskById(taskId: String): DownloadTask? = tasks[taskId]
        override suspend fun getAllTasksSnapshot(): List<DownloadTask> = tasks.values.toList()
        override suspend fun updateTargetPathPrefix(oldPrefix: String, newPrefix: String): Int = 0
        override suspend fun resetTargetPathForPrefix(oldPrefix: String, fallbackPath: String): Int = 0
        override suspend fun upsertTask(task: DownloadTask) {
            tasks[task.id] = task
        }
        override suspend fun updateProgress(taskId: String, status: DownloadStatus, progressPercent: Int, errorMessage: String?) {
            tasks[taskId]?.let {
                tasks[taskId] = it.copy(status = status, progressPercent = progressPercent, errorMessage = errorMessage)
            }
        }
        override suspend fun updateCompleted(taskId: String, rawTempFilePath: String?) {
            tasks[taskId]?.let {
                tasks[taskId] = it.copy(status = DownloadStatus.COMPLETED, progressPercent = 100, rawTempFilePath = rawTempFilePath)
            }
        }
        override suspend fun deleteTask(taskId: String) {
            tasks.remove(taskId)
        }
        override suspend fun clearCompletedTasks() {
            tasks.entries.removeAll { it.value.status == DownloadStatus.COMPLETED }
        }
    }

    private class FakeMediaRepository : MediaRepository {
        private var nextId = 1L
        private val items = linkedMapOf<Long, MediaItem>()

        override fun observeAllMedia(mediaTypeFilter: MediaType?, includeMissing: Boolean): Flow<List<MediaItem>> = emptyFlow()
        override fun observeMediaByFolder(relativePath: String, includeSubfolders: Boolean, mediaTypeFilter: MediaType?): Flow<List<MediaItem>> = emptyFlow()
        override fun observeMediaById(mediaId: Long): Flow<MediaItem?> = emptyFlow()
        override fun searchMedia(query: String, mediaTypeFilter: MediaType?): Flow<List<MediaItem>> = emptyFlow()
        override fun observeDistinctFolderPaths(): Flow<List<String>> = emptyFlow()
        override fun observeMonitoredRoots(): Flow<List<MonitoredRoot>> = emptyFlow()
        override suspend fun getMediaById(mediaId: Long): MediaItem? = items[mediaId]
        override suspend fun getMediaByDocumentUri(documentUri: String): MediaItem? = items.values.firstOrNull { it.documentUri == documentUri }
        override suspend fun getAllMediaSnapshot(includeMissing: Boolean): List<MediaItem> = items.values.toList()
        override suspend fun getMediaForScope(scope: PlayScope): List<MediaItem> = items.values.toList()
        override suspend fun upsertMedia(item: MediaItem): Long {
            val id = if (item.id > 0L) item.id else nextId++
            items[id] = item.copy(id = id)
            return id
        }
        override suspend fun upsertAllMedia(items: List<MediaItem>): List<Long> = items.map { upsertMedia(it) }
        override suspend fun updateMediaLocation(mediaId: Long, documentUri: String, relativePath: String, fileName: String, isMissing: Boolean) = Unit
        override suspend fun updateRelativePathPrefix(oldPrefix: String, newPrefix: String): Int = 0
        override suspend fun markMissing(mediaIds: List<Long>, isMissing: Boolean) = Unit
        override suspend fun updateLastPlayedPosition(mediaId: Long, positionMs: Long) = Unit
        override suspend fun updateRawDescription(mediaId: Long, rawDescription: String?) = Unit
        override suspend fun deleteMediaById(mediaId: Long) { items.remove(mediaId) }
        override suspend fun deleteMediaByFolderPrefix(relativePathPrefix: String): Int = 0
        override suspend fun deleteMissingMedia(): Int = 0
        override suspend fun getMonitoredRootsSnapshot(): List<MonitoredRoot> = emptyList()
        override suspend fun upsertMonitoredRoot(root: MonitoredRoot): Long = 1L
        override suspend fun deleteMonitoredRoot(rootId: Long) = Unit
        override suspend fun setPrimaryRoot(rootId: Long) = Unit
    }

    private class FakeChapterRepository : ChapterRepository {
        private val byMedia = mutableMapOf<Long, List<MediaChapter>>()

        override fun observeChapters(mediaId: Long): Flow<List<MediaChapter>> = emptyFlow()
        override suspend fun getChapters(mediaId: Long): List<MediaChapter> = byMedia[mediaId].orEmpty()
        override suspend fun upsertChapter(chapter: MediaChapter): Long = 1L
        override suspend fun replaceChapters(mediaId: Long, chapters: List<MediaChapter>) {
            byMedia[mediaId] = chapters
        }
        override suspend fun deleteChapter(chapterId: Long) = Unit
        override suspend fun deleteAllChaptersForMedia(mediaId: Long) {
            byMedia.remove(mediaId)
        }
    }

    private class FakePlaylistRepository : PlaylistRepository {
        private var nextId = 1L
        private val playlists = mutableMapOf<Long, Playlist>()
        val entriesByPlaylist = mutableMapOf<Long, MutableList<Long>>()

        override fun observePlaylists(): Flow<List<Playlist>> = emptyFlow()
        override fun observePlaylistWithItems(playlistId: Long): Flow<PlaylistWithItems?> = emptyFlow()
        override suspend fun getPlaylistWithItems(playlistId: Long): PlaylistWithItems? = null
        override suspend fun createPlaylist(name: String, description: String?): Long {
            val id = nextId++
            playlists[id] = Playlist(id = id, name = name, description = description)
            entriesByPlaylist[id] = mutableListOf()
            return id
        }
        override suspend fun updatePlaylist(playlistId: Long, name: String, description: String?) = Unit
        override suspend fun deletePlaylist(playlistId: Long) {
            playlists.remove(playlistId)
            entriesByPlaylist.remove(playlistId)
        }
        override suspend fun addMediaToPlaylist(playlistId: Long, mediaId: Long) {
            entriesByPlaylist.getOrPut(playlistId) { mutableListOf() }.add(mediaId)
        }
        override suspend fun addMultipleMediaToPlaylist(playlistId: Long, mediaIds: List<Long>) {
            entriesByPlaylist.getOrPut(playlistId) { mutableListOf() }.addAll(mediaIds)
        }
        override suspend fun removeMediaFromPlaylist(playlistId: Long, mediaId: Long) = Unit
        override suspend fun reorderPlaylistEntries(playlistId: Long, orderedMediaIds: List<Long>) = Unit
    }

    private class FakeSlicingDraftRepository : SlicingDraftRepository {
        private var nextId = 1L
        private val drafts = mutableMapOf<Long, SlicingDraft>()

        override fun observeDrafts(): Flow<List<SlicingDraft>> = emptyFlow()
        override fun observeDraftById(draftId: Long): Flow<SlicingDraft?> = emptyFlow()
        override suspend fun getDraftById(draftId: Long): SlicingDraft? = drafts[draftId]
        override suspend fun getDraftBySourceFile(sourceFilePath: String): SlicingDraft? =
            drafts.values.firstOrNull { it.sourceFilePath == sourceFilePath }
        override suspend fun getAllDraftsSnapshot(): List<SlicingDraft> = drafts.values.toList()
        override suspend fun updateTargetPathPrefix(oldPrefix: String, newPrefix: String): Int = 0
        override suspend fun resetTargetPathForPrefix(oldPrefix: String, fallbackPath: String): Int = 0
        override suspend fun upsertDraft(draft: SlicingDraft): Long {
            val id = if (draft.id > 0L) draft.id else nextId++
            drafts[id] = draft.copy(id = id)
            return id
        }
        override suspend fun deleteDraft(draftId: Long) {
            drafts.remove(draftId)
        }
    }

    private class FakePreferencesRepository(initial: UserPreferences) : PreferencesRepository {
        private val state = MutableStateFlow(initial)

        override fun observePreferences(): Flow<UserPreferences> = state
        override suspend fun getPreferences(): UserPreferences = state.value
        override suspend fun setDefaultVideoQuality(quality: VideoQuality) { state.value = state.value.copy(defaultVideoQuality = quality) }
        override suspend fun setDefaultAudioFormat(format: AudioFormat) { state.value = state.value.copy(defaultAudioFormat = format) }
        override suspend fun setOnboardingCompleted(completed: Boolean) { state.value = state.value.copy(onboardingCompleted = completed) }
        override suspend fun setPrimaryRootUri(treeUri: String?) { state.value = state.value.copy(primaryRootUri = treeUri) }
        override suspend fun setYtDlpVersion(version: String?) { state.value = state.value.copy(ytDlpVersion = version) }
    }
}
