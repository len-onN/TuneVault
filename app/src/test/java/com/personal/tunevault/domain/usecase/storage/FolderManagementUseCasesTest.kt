package com.personal.tunevault.domain.usecase.storage

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.DownloadMode
import com.personal.tunevault.domain.model.DownloadStatus
import com.personal.tunevault.domain.model.DownloadTask
import com.personal.tunevault.domain.model.LocalMediaMetadata
import com.personal.tunevault.domain.model.MediaItem
import com.personal.tunevault.domain.model.MediaType
import com.personal.tunevault.domain.model.MonitoredRoot
import com.personal.tunevault.domain.model.PlayScope
import com.personal.tunevault.domain.model.ReconciliationReport
import com.personal.tunevault.domain.model.SafFileEntry
import com.personal.tunevault.domain.model.SlicingDraft
import com.personal.tunevault.domain.model.SubfolderInspection
import com.personal.tunevault.domain.model.UserPreferences
import com.personal.tunevault.domain.repository.DownloadTaskRepository
import com.personal.tunevault.domain.repository.MediaRepository
import com.personal.tunevault.domain.repository.SlicingDraftRepository
import com.personal.tunevault.domain.service.AlbumSliceScheduler
import com.personal.tunevault.domain.service.AlbumSliceWorkState
import com.personal.tunevault.domain.service.EnqueueAlbumSliceParams
import com.personal.tunevault.domain.service.LibraryScannerGateway
import com.personal.tunevault.domain.service.StorageGateway
import com.personal.tunevault.domain.usecase.ReconcileLibraryUseCase
import com.personal.tunevault.domain.util.FolderPathUtils
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderManagementUseCasesTest {

    private fun createEnv(
        primaryRootUri: String? = "content://tree/TuneVault",
        subfolders: List<String> = emptyList(),
        mediaItems: List<MediaItem> = emptyList(),
        drafts: List<SlicingDraft> = emptyList(),
        tasks: List<DownloadTask> = emptyList()
    ): TestEnv {
        val prefs = InMemoryPreferencesRepository(UserPreferences(primaryRootUri = primaryRootUri))
        val storage = FolderFakeStorageGateway(subfolders)
        val mediaRepo = FolderFakeMediaRepository(mediaItems)
        val draftRepo = FolderFakeDraftRepository(drafts)
        val taskRepo = FolderFakeTaskRepository(tasks)
        val sliceScheduler = FolderFakeSliceScheduler()
        val scanner = CountingScanner()
        val reconcile = ReconcileLibraryUseCase(scanner)

        return TestEnv(
            prefs = prefs,
            storage = storage,
            mediaRepo = mediaRepo,
            draftRepo = draftRepo,
            taskRepo = taskRepo,
            sliceScheduler = sliceScheduler,
            scanner = scanner,
            renameUseCase = RenameFolderUseCase(
                prefs, storage, mediaRepo, draftRepo, taskRepo, sliceScheduler, reconcile
            ),
            deleteUseCase = DeleteFolderUseCase(
                prefs, storage, mediaRepo, draftRepo, taskRepo, sliceScheduler, reconcile
            )
        )
    }

    private fun media(id: Long, path: String) = MediaItem(
        id = id,
        documentUri = "content://doc/$id",
        relativePath = path,
        fileName = "f_$id.m4a",
        title = "Track $id",
        mediaType = MediaType.AUDIO,
        durationMs = 120_000L,
        fileSizeBytes = 1024L,
        partialHashHex = "h$id"
    )

    @Test
    fun `rename rejects root, invalid name, unchanged name, and sibling conflict`() = runTest {
        val env = createEnv(subfolders = listOf("Rock", "Rock/Open Archive", "Rock/Acoustic Commons"))

        val rootErr = env.renameUseCase("", "NewName")
        assertTrue(rootErr is AppResult.Failure && rootErr.error is DomainError.InvalidInput)

        val badCharErr = env.renameUseCase("Rock/Open Archive", "Open/Archive")
        assertTrue(badCharErr is AppResult.Failure && badCharErr.error is DomainError.InvalidInput)

        val sameNameErr = env.renameUseCase("Rock/Open Archive", "Open Archive")
        assertTrue(sameNameErr is AppResult.Failure && sameNameErr.error is DomainError.InvalidInput)

        val conflictErr = env.renameUseCase("Rock/Open Archive", "acoustic commons")
        assertTrue(conflictErr is AppResult.Failure && conflictErr.error is DomainError.InvalidInput)

        assertEquals(0, env.storage.renameCalls.size)
        assertEquals(0, env.scanner.scanCount)
    }

    @Test
    fun `rename blocks active download or active slicing job targeting folder or descendant`() = runTest {
        val envDownload = createEnv(
            subfolders = listOf("Rock", "Rock/Open Archive"),
            tasks = listOf(
                DownloadTask(
                    id = "t1",
                    youtubeUrl = "https://www.youtube.com/watch?v=abc123def45",
                    title = "Nocturne",
                    mode = DownloadMode.SINGLE_AUDIO,
                    targetRelativePath = "Rock/Open Archive",
                    status = DownloadStatus.DOWNLOADING
                )
            )
        )
        val blockedByDownload = envDownload.renameUseCase("Rock", "Classic Rock")
        assertTrue(blockedByDownload is AppResult.Failure)
        assertTrue(blockedByDownload is AppResult.Failure && blockedByDownload.error.message.contains("download ativo"))

        val envSlice = createEnv(
            subfolders = listOf("Rock", "Rock/Open Archive"),
            drafts = listOf(
                SlicingDraft(
                    id = 7L,
                    sourceFilePath = "/tmp/raw.m4a",
                    albumTitle = "Field Notes",
                    targetRelativePath = "Rock/Open Archive"
                )
            )
        )
        envSlice.sliceScheduler.statesByDraftId[7L] = AlbumSliceWorkState.Running(1, 5, "Pigs")
        val blockedBySlice = envSlice.renameUseCase("Rock", "Classic Rock")
        assertTrue(blockedBySlice is AppResult.Failure)
        assertTrue(blockedBySlice is AppResult.Failure && blockedBySlice.error.message.contains("fatiamento em andamento"))
    }

    @Test
    fun `rename allows terminal tasks, updates all prefixes, preserves mediaIds, and reconciles`() = runTest {
        val env = createEnv(
            subfolders = listOf("Rock", "Rock/Open Archive", "Rockabilly"),
            mediaItems = listOf(
                media(1L, "Rock"),
                media(2L, "Rock/Open Archive"),
                media(3L, "Rockabilly")
            ),
            drafts = listOf(
                SlicingDraft(id = 10L, sourceFilePath = "/tmp/a.m4a", albumTitle = "A", targetRelativePath = "Rock/Open Archive"),
                SlicingDraft(id = 11L, sourceFilePath = "/tmp/b.m4a", albumTitle = "B", targetRelativePath = "Rockabilly")
            ),
            tasks = listOf(
                DownloadTask(
                    id = "done",
                    youtubeUrl = "https://www.youtube.com/watch?v=abc123def45",
                    title = "Done",
                    mode = DownloadMode.SINGLE_AUDIO,
                    targetRelativePath = "Rock/Open Archive",
                    status = DownloadStatus.COMPLETED
                )
            )
        )

        val result = env.renameUseCase("Rock", "Classic Rock")
        assertTrue(result is AppResult.Success)
        val data = (result as AppResult.Success).data
        assertEquals("Classic Rock", data.newRelativePath)
        assertEquals(1, env.scanner.scanCount)

        assertEquals("Classic Rock", env.mediaRepo.getMediaById(1L)?.relativePath)
        assertEquals("Classic Rock/Open Archive", env.mediaRepo.getMediaById(2L)?.relativePath)
        assertEquals("Rockabilly", env.mediaRepo.getMediaById(3L)?.relativePath)
        assertEquals("Classic Rock/Open Archive", env.draftRepo.getDraftById(10L)?.targetRelativePath)
        assertEquals("Rockabilly", env.draftRepo.getDraftById(11L)?.targetRelativePath)
        assertEquals("Classic Rock/Open Archive", env.taskRepo.getTaskById("done")?.targetRelativePath)
    }

    @Test
    fun `delete protects root and blocks active operations`() = runTest {
        val env = createEnv(
            subfolders = listOf("Podcasts"),
            tasks = listOf(
                DownloadTask(
                    id = "q1",
                    youtubeUrl = "https://www.youtube.com/watch?v=abc123def45",
                    title = "Ep 1",
                    mode = DownloadMode.VIDEO,
                    targetRelativePath = "Podcasts",
                    status = DownloadStatus.QUEUED
                )
            )
        )

        assertTrue(env.deleteUseCase.inspect("") is AppResult.Failure)
        assertTrue(env.deleteUseCase("", moveContentsToParent = false) is AppResult.Failure)
        assertTrue(env.deleteUseCase("Podcasts", moveContentsToParent = true) is AppResult.Failure)
        assertEquals(0, env.storage.deleteCalls.size)
    }

    @Test
    fun `delete with moveContentsToParent preserves mediaIds and moves nested or top-level contents`() = runTest {
        val env = createEnv(
            subfolders = listOf("Rock", "Rock/Open Archive", "Rock/Open Archive/Open Session"),
            mediaItems = listOf(
                media(1L, "Rock/Open Archive"),
                media(2L, "Rock/Open Archive/Open Session"),
                media(3L, "Rock")
            ),
            drafts = listOf(
                SlicingDraft(id = 5L, sourceFilePath = "/tmp/a.m4a", albumTitle = "A", targetRelativePath = "Rock/Open Archive/Open Session")
            ),
            tasks = listOf(
                DownloadTask(
                    id = "t1",
                    youtubeUrl = "https://www.youtube.com/watch?v=abc123def45",
                    title = "Done",
                    mode = DownloadMode.SINGLE_AUDIO,
                    targetRelativePath = "Rock/Open Archive",
                    status = DownloadStatus.COMPLETED
                )
            )
        )

        val nestedResult = env.deleteUseCase("Rock/Open Archive", moveContentsToParent = true)
        assertTrue(nestedResult is AppResult.Success)
        assertEquals("Rock", (nestedResult as AppResult.Success).data.movedToParentPath)
        assertEquals("Rock", env.mediaRepo.getMediaById(1L)?.relativePath)
        assertEquals("Rock/Open Session", env.mediaRepo.getMediaById(2L)?.relativePath)
        assertEquals("Rock/Open Session", env.draftRepo.getDraftById(5L)?.targetRelativePath)
        assertEquals("Rock", env.taskRepo.getTaskById("t1")?.targetRelativePath)
        assertEquals(1, env.scanner.scanCount)

        // Delete top-level folder moving contents to Pasta Geral ("")
        val topResult = env.deleteUseCase("Rock", moveContentsToParent = true)
        assertTrue(topResult is AppResult.Success)
        assertEquals("", (topResult as AppResult.Success).data.movedToParentPath)
        assertEquals("", env.mediaRepo.getMediaById(1L)?.relativePath)
        assertEquals("Open Session", env.mediaRepo.getMediaById(2L)?.relativePath)
        assertEquals("", env.mediaRepo.getMediaById(3L)?.relativePath)
        assertEquals(2, env.scanner.scanCount)
    }

    @Test
    fun `delete all removes indexed media under prefix and resets drafts and tasks to parent`() = runTest {
        val env = createEnv(
            subfolders = listOf("Rock", "Rock/Trash", "Rock/Trash/Sub"),
            mediaItems = listOf(
                media(1L, "Rock"),
                media(2L, "Rock/Trash"),
                media(3L, "Rock/Trash/Sub")
            ),
            drafts = listOf(
                SlicingDraft(id = 1L, sourceFilePath = "/tmp/d1.m4a", albumTitle = "D1", targetRelativePath = "Rock/Trash/Sub")
            ),
            tasks = listOf(
                DownloadTask(
                    id = "t1",
                    youtubeUrl = "https://www.youtube.com/watch?v=abc123def45",
                    title = "T1",
                    mode = DownloadMode.SINGLE_AUDIO,
                    targetRelativePath = "Rock/Trash",
                    status = DownloadStatus.COMPLETED
                )
            )
        )

        val result = env.deleteUseCase("Rock/Trash", moveContentsToParent = false)
        assertTrue(result is AppResult.Success)
        val data = (result as AppResult.Success).data
        assertNull(data.movedToParentPath)
        assertEquals(2, data.deletedMediaCount)

        assertNotNull(env.mediaRepo.getMediaById(1L))
        assertNull(env.mediaRepo.getMediaById(2L))
        assertNull(env.mediaRepo.getMediaById(3L))
        assertEquals("Rock", env.draftRepo.getDraftById(1L)?.targetRelativePath)
        assertEquals("Rock", env.taskRepo.getTaskById("t1")?.targetRelativePath)
        assertEquals(1, env.scanner.scanCount)
    }

    private data class TestEnv(
        val prefs: InMemoryPreferencesRepository,
        val storage: FolderFakeStorageGateway,
        val mediaRepo: FolderFakeMediaRepository,
        val draftRepo: FolderFakeDraftRepository,
        val taskRepo: FolderFakeTaskRepository,
        val sliceScheduler: FolderFakeSliceScheduler,
        val scanner: CountingScanner,
        val renameUseCase: RenameFolderUseCase,
        val deleteUseCase: DeleteFolderUseCase
    )
}

private class CountingScanner : LibraryScannerGateway {
    var scanCount = 0
    override suspend fun scanAndReconcile(): AppResult<ReconciliationReport, DomainError> {
        scanCount++
        return AppResult.Success(ReconciliationReport(0, 0, 0, 1, 0))
    }
}

private class FolderFakeSliceScheduler : AlbumSliceScheduler {
    val statesByDraftId = mutableMapOf<Long, AlbumSliceWorkState>()
    override fun enqueue(params: EnqueueAlbumSliceParams, replaceExisting: Boolean) = Unit
    override fun cancel(draftId: Long) = Unit
    override fun observeWorkState(draftId: Long): Flow<AlbumSliceWorkState> =
        flowOf(statesByDraftId[draftId] ?: AlbumSliceWorkState.Idle)
}

private class FolderFakeStorageGateway(initialFolders: List<String>) : StorageGateway {
    private val folders = initialFolders.toMutableList()
    val renameCalls = mutableListOf<Pair<String, String>>()
    val deleteCalls = mutableListOf<Pair<String, Boolean>>()

    override suspend fun persistTreePermission(treeUri: String): AppResult<MonitoredRoot, DomainError> =
        AppResult.Success(MonitoredRoot(1L, treeUri, "TuneVault", true))

    override suspend fun listSubfolders(treeUri: String): AppResult<List<String>, DomainError> =
        AppResult.Success(folders.toList())

    override suspend fun createSubfolder(treeUri: String, relativePath: String): AppResult<String, DomainError> {
        folders += relativePath
        return AppResult.Success(relativePath)
    }

    override suspend fun inspectSubfolder(treeUri: String, relativePath: String): AppResult<SubfolderInspection, DomainError> =
        AppResult.Success(SubfolderInspection(relativePath, 0, 0, 0, 0))

    override suspend fun renameSubfolder(treeUri: String, oldRelativePath: String, newFolderName: String): AppResult<String, DomainError> {
        renameCalls += oldRelativePath to newFolderName
        val parent = FolderPathUtils.parentPathOf(oldRelativePath)
        val newPath = FolderPathUtils.joinPath(parent, newFolderName)
        val updated = folders.map { f -> FolderPathUtils.rewritePathPrefix(f, oldRelativePath, newPath) ?: f }
        folders.clear()
        folders.addAll(updated)
        return AppResult.Success(newPath)
    }

    override suspend fun deleteSubfolder(treeUri: String, relativePath: String, moveContentsToParent: Boolean): AppResult<Unit, DomainError> {
        deleteCalls += relativePath to moveContentsToParent
        val parent = FolderPathUtils.parentPathOf(relativePath)
        val updated = folders.mapNotNull { f ->
            when {
                !FolderPathUtils.isSameOrDescendant(f, relativePath) -> f
                moveContentsToParent -> FolderPathUtils.rewritePathPrefix(f, relativePath, parent)?.takeIf { it.isNotEmpty() }
                else -> null
            }
        }
        folders.clear()
        folders.addAll(updated)
        return AppResult.Success(Unit)
    }

    override suspend fun listSupportedFiles(treeUri: String): AppResult<List<SafFileEntry>, DomainError> =
        AppResult.Success(emptyList())
    override suspend fun copyLocalFileToSaf(localFilePath: String, treeUri: String, relativePath: String, targetFileName: String, mimeType: String): AppResult<SafFileEntry, DomainError> = error("unused")
    override suspend fun copySafFileToLocal(documentUri: String, localDestPath: String): AppResult<String, DomainError> = error("unused")
    override suspend fun deleteDocument(documentUri: String): AppResult<Unit, DomainError> = AppResult.Success(Unit)
    override suspend fun computeFastContentHash(documentUri: String, fileSizeBytes: Long): AppResult<String, DomainError> = error("unused")
    override suspend fun extractLocalMetadata(documentUri: String): AppResult<LocalMediaMetadata, DomainError> = error("unused")
}

private class FolderFakeMediaRepository(initial: List<MediaItem>) : MediaRepository {
    private val items = MutableStateFlow(initial)
    override fun observeAllMedia(mediaTypeFilter: MediaType?, includeMissing: Boolean): Flow<List<MediaItem>> = items
    override fun observeMediaByFolder(relativePath: String, includeSubfolders: Boolean, mediaTypeFilter: MediaType?): Flow<List<MediaItem>> = items
    override fun observeMediaById(mediaId: Long): Flow<MediaItem?> = items.map { l -> l.firstOrNull { it.id == mediaId } }
    override fun searchMedia(query: String, mediaTypeFilter: MediaType?): Flow<List<MediaItem>> = items
    override fun observeDistinctFolderPaths(): Flow<List<String>> = items.map { l -> l.map { it.relativePath }.distinct() }
    override fun observeMonitoredRoots(): Flow<List<MonitoredRoot>> = flowOf(emptyList())
    override suspend fun getMediaById(mediaId: Long): MediaItem? = items.value.firstOrNull { it.id == mediaId }
    override suspend fun getMediaByDocumentUri(documentUri: String): MediaItem? = items.value.firstOrNull { it.documentUri == documentUri }
    override suspend fun getAllMediaSnapshot(includeMissing: Boolean): List<MediaItem> = items.value
    override suspend fun getMediaForScope(scope: PlayScope): List<MediaItem> = items.value
    override suspend fun upsertMedia(item: MediaItem): Long = item.id
    override suspend fun upsertAllMedia(items: List<MediaItem>): List<Long> = items.map { it.id }
    override suspend fun updateMediaLocation(mediaId: Long, documentUri: String, relativePath: String, fileName: String, isMissing: Boolean) = Unit
    override suspend fun updateRelativePathPrefix(oldPrefix: String, newPrefix: String): Int {
        var count = 0
        items.update { list ->
            list.map { item ->
                val rewritten = FolderPathUtils.rewritePathPrefix(item.relativePath, oldPrefix, newPrefix)
                if (rewritten != null) {
                    count++
                    item.copy(relativePath = rewritten)
                } else {
                    item
                }
            }
        }
        return count
    }
    override suspend fun markMissing(mediaIds: List<Long>, isMissing: Boolean) = Unit
    override suspend fun updateLastPlayedPosition(mediaId: Long, positionMs: Long) = Unit
    override suspend fun updateRawDescription(mediaId: Long, rawDescription: String?) = Unit
    override suspend fun deleteMediaById(mediaId: Long) {
        items.update { list -> list.filterNot { it.id == mediaId } }
    }
    override suspend fun deleteMediaByFolderPrefix(relativePathPrefix: String): Int {
        val before = items.value.size
        items.update { list -> list.filterNot { FolderPathUtils.isSameOrDescendant(it.relativePath, relativePathPrefix) } }
        return before - items.value.size
    }
    override suspend fun deleteMissingMedia(): Int = 0
    override suspend fun getMonitoredRootsSnapshot(): List<MonitoredRoot> = emptyList()
    override suspend fun upsertMonitoredRoot(root: MonitoredRoot): Long = 1L
    override suspend fun deleteMonitoredRoot(rootId: Long) = Unit
    override suspend fun setPrimaryRoot(rootId: Long) = Unit
}

private class FolderFakeDraftRepository(initial: List<SlicingDraft>) : SlicingDraftRepository {
    private val drafts = MutableStateFlow(initial)
    override fun observeDrafts(): Flow<List<SlicingDraft>> = drafts
    override fun observeDraftById(draftId: Long): Flow<SlicingDraft?> = drafts.map { l -> l.firstOrNull { it.id == draftId } }
    override suspend fun getDraftById(draftId: Long): SlicingDraft? = drafts.value.firstOrNull { it.id == draftId }
    override suspend fun getDraftBySourceFile(sourceFilePath: String): SlicingDraft? = drafts.value.firstOrNull { it.sourceFilePath == sourceFilePath }
    override suspend fun getAllDraftsSnapshot(): List<SlicingDraft> = drafts.value
    override suspend fun updateTargetPathPrefix(oldPrefix: String, newPrefix: String): Int {
        var count = 0
        drafts.update { list ->
            list.map { d ->
                val rewritten = FolderPathUtils.rewritePathPrefix(d.targetRelativePath, oldPrefix, newPrefix)
                if (rewritten != null) {
                    count++
                    d.copy(targetRelativePath = rewritten)
                } else {
                    d
                }
            }
        }
        return count
    }
    override suspend fun resetTargetPathForPrefix(oldPrefix: String, fallbackPath: String): Int {
        var count = 0
        drafts.update { list ->
            list.map { d ->
                if (FolderPathUtils.isSameOrDescendant(d.targetRelativePath, oldPrefix)) {
                    count++
                    d.copy(targetRelativePath = FolderPathUtils.normalizeRelativePath(fallbackPath))
                } else {
                    d
                }
            }
        }
        return count
    }
    override suspend fun upsertDraft(draft: SlicingDraft): Long = draft.id
    override suspend fun deleteDraft(draftId: Long) {
        drafts.update { list -> list.filterNot { it.id == draftId } }
    }
}

private class FolderFakeTaskRepository(initial: List<DownloadTask>) : DownloadTaskRepository {
    private val tasks = MutableStateFlow(initial)
    override fun observeTasks(): Flow<List<DownloadTask>> = tasks
    override fun observeTaskById(taskId: String): Flow<DownloadTask?> = tasks.map { l -> l.firstOrNull { it.id == taskId } }
    override suspend fun getTaskById(taskId: String): DownloadTask? = tasks.value.firstOrNull { it.id == taskId }
    override suspend fun getAllTasksSnapshot(): List<DownloadTask> = tasks.value
    override suspend fun updateTargetPathPrefix(oldPrefix: String, newPrefix: String): Int {
        var count = 0
        tasks.update { list ->
            list.map { t ->
                val rewritten = FolderPathUtils.rewritePathPrefix(t.targetRelativePath, oldPrefix, newPrefix)
                if (rewritten != null) {
                    count++
                    t.copy(targetRelativePath = rewritten)
                } else {
                    t
                }
            }
        }
        return count
    }
    override suspend fun resetTargetPathForPrefix(oldPrefix: String, fallbackPath: String): Int {
        var count = 0
        tasks.update { list ->
            list.map { t ->
                if (FolderPathUtils.isSameOrDescendant(t.targetRelativePath, oldPrefix)) {
                    count++
                    t.copy(targetRelativePath = FolderPathUtils.normalizeRelativePath(fallbackPath))
                } else {
                    t
                }
            }
        }
        return count
    }
    override suspend fun upsertTask(task: DownloadTask) = Unit
    override suspend fun updateProgress(taskId: String, status: DownloadStatus, progressPercent: Int, errorMessage: String?) = Unit
    override suspend fun updateCompleted(taskId: String, rawTempFilePath: String?) = Unit
    override suspend fun deleteTask(taskId: String) = Unit
    override suspend fun clearCompletedTasks() = Unit
}
