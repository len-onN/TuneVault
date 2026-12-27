package com.personal.tunevault.domain.usecase.slice

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.domain.model.LocalMediaMetadata
import com.personal.tunevault.domain.model.MediaChapter
import com.personal.tunevault.domain.model.MediaItem
import com.personal.tunevault.domain.model.MediaType
import com.personal.tunevault.domain.model.MonitoredRoot
import com.personal.tunevault.domain.model.PlayScope
import com.personal.tunevault.domain.model.SafFileEntry
import com.personal.tunevault.domain.model.SegmentSource
import com.personal.tunevault.domain.model.SliceSegment
import com.personal.tunevault.domain.model.SlicingDraft
import com.personal.tunevault.domain.model.SubfolderInspection
import com.personal.tunevault.domain.model.UserPreferences
import com.personal.tunevault.domain.repository.ChapterRepository
import com.personal.tunevault.domain.repository.MediaRepository
import com.personal.tunevault.domain.repository.SlicingDraftRepository
import com.personal.tunevault.domain.service.StorageGateway
import com.personal.tunevault.domain.usecase.storage.InMemoryPreferencesRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SaveTimelineAsChaptersUseCaseTest {

    @Test
    fun `updates chapters in-place for existing library item and removes draft`() = runTest {
        val existing = MediaItem(
            id = 42L,
            documentUri = "content://tree/podcast_1.m4a",
            relativePath = "Podcasts",
            fileName = "podcast_1.m4a",
            title = "Podcast #1",
            mediaType = MediaType.AUDIO,
            durationMs = 600_000L,
            fileSizeBytes = 10_000L,
            partialHashHex = "abc"
        )
        val mediaRepo = FakeChaptersMediaRepo(listOf(existing))
        val chapterRepo = FakeChaptersRepo()
        val draftRepo = FakeDraftRepo(
            SlicingDraft(
                id = 7L,
                sourceFilePath = existing.documentUri,
                albumTitle = "Podcast #1 Editado",
                artistName = "Host",
                coverArtPath = "https://cover.example/1.jpg",
                segments = emptyList()
            )
        )
        val prefsRepo = InMemoryPreferencesRepository(UserPreferences(primaryRootUri = "content://tree/root"))
        val storage = FakeChaptersStorageGateway()

        val useCase = SaveTimelineAsChaptersUseCase(
            mediaRepository = mediaRepo,
            chapterRepository = chapterRepo,
            slicingDraftRepository = draftRepo,
            preferencesRepository = prefsRepo,
            storageGateway = storage
        )

        val segments = listOf(
            SliceSegment("s1", 1, "Introdução", 0L, 120_000L),
            SliceSegment("s2", 2, "Arquitetura", 120_000L, 420_000L)
        )

        val result = useCase(
            SaveTimelineAsChaptersSpec(
                draft = draftRepo.getDraftById(7L)!!,
                segments = segments,
                totalDurationMs = 600_000L,
                source = SegmentSource.YOUTUBE_DESCRIPTION
            )
        )

        assertTrue(result is AppResult.Success)
        val outcome = (result as AppResult.Success).data
        assertEquals(42L, outcome.mediaId)
        assertEquals(2, outcome.chapterCount)
        assertFalse(outcome.importedToLibrary)
        assertNull(draftRepo.getDraftById(7L))
        assertEquals(listOf("Introdução", "Arquitetura"), chapterRepo.getChapters(42L).map { it.title })
        assertEquals("Podcast #1 Editado", mediaRepo.getMediaById(42L)?.title)
        assertEquals("Host", mediaRepo.getMediaById(42L)?.artist)
        assertEquals(0, storage.copyCount)
    }

    @Test
    fun `promotes raw album file into SAF and saves clickable chapters`() = runTest {
        val mediaRepo = FakeChaptersMediaRepo(emptyList())
        val chapterRepo = FakeChaptersRepo()
        val draftRepo = FakeDraftRepo(
            SlicingDraft(
                id = 9L,
                sourceFilePath = "/data/user/0/app/files/album_sources/abc/show.m4a",
                sourceYoutubeUrl = "https://www.youtube.com/watch?v=cc0TestVid1",
                albumTitle = "Show Completo",
                artistName = "Banda",
                targetRelativePath = "Shows",
                segments = emptyList()
            )
        )
        val prefsRepo = InMemoryPreferencesRepository(UserPreferences(primaryRootUri = "content://tree/root"))
        val storage = FakeChaptersStorageGateway()

        val useCase = SaveTimelineAsChaptersUseCase(
            mediaRepository = mediaRepo,
            chapterRepository = chapterRepo,
            slicingDraftRepository = draftRepo,
            preferencesRepository = prefsRepo,
            storageGateway = storage,
            clock = { 1_000L }
        )

        val segments = listOf(
            SliceSegment("s1", 1, "Abertura", 0L, 180_000L),
            SliceSegment("s2", 2, "Bis", 180_000L, 360_000L)
        )

        val result = useCase(
            SaveTimelineAsChaptersSpec(
                draft = draftRepo.getDraftById(9L)!!,
                segments = segments,
                totalDurationMs = 360_000L,
                source = SegmentSource.MUSICBRAINZ
            )
        )

        assertTrue(result is AppResult.Success)
        val outcome = (result as AppResult.Success).data
        assertTrue(outcome.importedToLibrary)
        assertEquals(2, outcome.chapterCount)
        assertEquals(1, storage.copyCount)
        assertNull(draftRepo.getDraftById(9L))
        val savedItem = mediaRepo.getMediaById(outcome.mediaId)
        assertEquals("Shows", savedItem?.relativePath)
        assertEquals("cc0TestVid1", savedItem?.sourceYoutubeId)
        assertEquals(2, chapterRepo.getChapters(outcome.mediaId).size)
    }

    @Test
    fun `rejects empty segments`() = runTest {
        val useCase = SaveTimelineAsChaptersUseCase(
            mediaRepository = FakeChaptersMediaRepo(emptyList()),
            chapterRepository = FakeChaptersRepo(),
            slicingDraftRepository = FakeDraftRepo(null),
            preferencesRepository = InMemoryPreferencesRepository(UserPreferences(primaryRootUri = "content://tree/root")),
            storageGateway = FakeChaptersStorageGateway()
        )
        val result = useCase(
            SaveTimelineAsChaptersSpec(
                draft = SlicingDraft(id = 1L, sourceFilePath = "x.m4a", albumTitle = "A"),
                segments = emptyList(),
                totalDurationMs = 100_000L
            )
        )
        assertTrue(result is AppResult.Failure)
    }
}

private class FakeChaptersMediaRepo(initial: List<MediaItem>) : MediaRepository {
    private val items = MutableStateFlow(initial)
    private var nextId = (initial.maxOfOrNull { it.id } ?: 0L) + 1L

    override fun observeAllMedia(mediaTypeFilter: MediaType?, includeMissing: Boolean): Flow<List<MediaItem>> = items
    override fun observeMediaByFolder(relativePath: String, includeSubfolders: Boolean, mediaTypeFilter: MediaType?): Flow<List<MediaItem>> = items
    override fun observeMediaById(mediaId: Long): Flow<MediaItem?> = items.map { list -> list.firstOrNull { it.id == mediaId } }
    override fun searchMedia(query: String, mediaTypeFilter: MediaType?): Flow<List<MediaItem>> = items
    override fun observeDistinctFolderPaths(): Flow<List<String>> = items.map { list -> list.map { it.relativePath }.distinct() }
    override fun observeMonitoredRoots(): Flow<List<MonitoredRoot>> = MutableStateFlow(emptyList())
    override suspend fun getMediaById(mediaId: Long): MediaItem? = items.value.firstOrNull { it.id == mediaId }
    override suspend fun getMediaByDocumentUri(documentUri: String): MediaItem? = items.value.firstOrNull { it.documentUri == documentUri }
    override suspend fun getAllMediaSnapshot(includeMissing: Boolean): List<MediaItem> = items.value
    override suspend fun getMediaForScope(scope: PlayScope): List<MediaItem> = items.value
    override suspend fun upsertMedia(item: MediaItem): Long {
        val resolved = if (item.id > 0L) item else item.copy(id = nextId++)
        items.update { list ->
            if (list.any { it.id == resolved.id }) list.map { if (it.id == resolved.id) resolved else it }
            else list + resolved
        }
        return resolved.id
    }
    override suspend fun upsertAllMedia(items: List<MediaItem>): List<Long> = items.map { upsertMedia(it) }
    override suspend fun updateMediaLocation(mediaId: Long, documentUri: String, relativePath: String, fileName: String, isMissing: Boolean) = Unit
    override suspend fun updateRelativePathPrefix(oldPrefix: String, newPrefix: String): Int = 0
    override suspend fun markMissing(mediaIds: List<Long>, isMissing: Boolean) = Unit
    override suspend fun updateLastPlayedPosition(mediaId: Long, positionMs: Long) = Unit
    override suspend fun updateRawDescription(mediaId: Long, rawDescription: String?) = Unit
    override suspend fun deleteMediaById(mediaId: Long) = Unit
    override suspend fun deleteMediaByFolderPrefix(relativePathPrefix: String): Int = 0
    override suspend fun deleteMissingMedia(): Int = 0
    override suspend fun getMonitoredRootsSnapshot(): List<MonitoredRoot> = emptyList()
    override suspend fun upsertMonitoredRoot(root: MonitoredRoot): Long = 1L
    override suspend fun deleteMonitoredRoot(rootId: Long) = Unit
    override suspend fun setPrimaryRoot(rootId: Long) = Unit
}

private class FakeChaptersRepo : ChapterRepository {
    private val map = mutableMapOf<Long, List<MediaChapter>>()
    override fun observeChapters(mediaId: Long): Flow<List<MediaChapter>> = MutableStateFlow(map[mediaId].orEmpty())
    override suspend fun getChapters(mediaId: Long): List<MediaChapter> = map[mediaId].orEmpty()
    override suspend fun upsertChapter(chapter: MediaChapter): Long = 1L
    override suspend fun replaceChapters(mediaId: Long, chapters: List<MediaChapter>) {
        map[mediaId] = chapters
    }
    override suspend fun deleteChapter(chapterId: Long) = Unit
    override suspend fun deleteAllChaptersForMedia(mediaId: Long) {
        map.remove(mediaId)
    }
}

private class FakeDraftRepo(initial: SlicingDraft?) : SlicingDraftRepository {
    private val drafts = MutableStateFlow(listOfNotNull(initial))
    override fun observeDrafts(): Flow<List<SlicingDraft>> = drafts
    override fun observeDraftById(draftId: Long): Flow<SlicingDraft?> = drafts.map { l -> l.firstOrNull { it.id == draftId } }
    override suspend fun getDraftById(draftId: Long): SlicingDraft? = drafts.value.firstOrNull { it.id == draftId }
    override suspend fun getDraftBySourceFile(sourceFilePath: String): SlicingDraft? = drafts.value.firstOrNull { it.sourceFilePath == sourceFilePath }
    override suspend fun getAllDraftsSnapshot(): List<SlicingDraft> = drafts.value
    override suspend fun updateTargetPathPrefix(oldPrefix: String, newPrefix: String): Int = 0
    override suspend fun resetTargetPathForPrefix(oldPrefix: String, fallbackPath: String): Int = 0
    override suspend fun upsertDraft(draft: SlicingDraft): Long {
        drafts.update { list -> list.filterNot { it.id == draft.id } + draft }
        return draft.id
    }
    override suspend fun deleteDraft(draftId: Long) {
        drafts.update { list -> list.filterNot { it.id == draftId } }
    }
}

private class FakeChaptersStorageGateway : StorageGateway {
    var copyCount = 0
    override suspend fun persistTreePermission(treeUri: String) = error("unused")
    override suspend fun listSubfolders(treeUri: String) = AppResult.Success(emptyList<String>())
    override suspend fun createSubfolder(treeUri: String, relativePath: String) = AppResult.Success(relativePath)
    override suspend fun inspectSubfolder(treeUri: String, relativePath: String) = AppResult.Success(SubfolderInspection(relativePath, 0, 0, 0, 0))
    override suspend fun renameSubfolder(treeUri: String, oldRelativePath: String, newFolderName: String) = AppResult.Success(newFolderName)
    override suspend fun deleteSubfolder(treeUri: String, relativePath: String, moveContentsToParent: Boolean) = AppResult.Success(Unit)
    override suspend fun listSupportedFiles(treeUri: String) = AppResult.Success(emptyList<SafFileEntry>())
    override suspend fun copyLocalFileToSaf(
        localFilePath: String,
        treeUri: String,
        relativePath: String,
        targetFileName: String,
        mimeType: String
    ): AppResult<SafFileEntry, com.personal.tunevault.core.common.DomainError> {
        copyCount++
        return AppResult.Success(
            SafFileEntry(
                documentUri = "content://tree/doc/$targetFileName",
                relativePath = relativePath,
                fileName = targetFileName,
                fileSizeBytes = 123_456L,
                mediaType = MediaType.AUDIO
            )
        )
    }
    override suspend fun copySafFileToLocal(documentUri: String, localDestPath: String) = error("unused")
    override suspend fun deleteDocument(documentUri: String) = AppResult.Success(Unit)
    override suspend fun computeFastContentHash(documentUri: String, fileSizeBytes: Long) = AppResult.Success("hash123")
    override suspend fun extractLocalMetadata(documentUri: String) =
        AppResult.Success(LocalMediaMetadata(null, null, null, null, 0L))
}
