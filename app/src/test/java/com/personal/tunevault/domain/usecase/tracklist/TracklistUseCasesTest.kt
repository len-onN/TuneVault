package com.personal.tunevault.domain.usecase.tracklist

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.MediaChapter
import com.personal.tunevault.domain.model.MediaItem
import com.personal.tunevault.domain.model.MediaType
import com.personal.tunevault.domain.model.MonitoredRoot
import com.personal.tunevault.domain.model.PlayScope
import com.personal.tunevault.domain.model.SegmentSource
import com.personal.tunevault.domain.model.TimeSegment
import com.personal.tunevault.domain.model.TracklistCandidate
import com.personal.tunevault.domain.model.TracklistQuery
import com.personal.tunevault.domain.repository.ChapterRepository
import com.personal.tunevault.domain.repository.MediaRepository
import com.personal.tunevault.domain.service.TracklistProvider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TracklistUseCasesTest {

    @Test
    fun `DiscoverTracklistsUseCase delegates YOUTUBE_DESCRIPTION to YOUTUBE_NATIVE without native chapters`() = runTest {
        var capturedQuery: TracklistQuery? = null
        val metadataProvider = object : TracklistProvider {
            override val sourceType: SegmentSource = SegmentSource.YOUTUBE_NATIVE
            override suspend fun discover(query: TracklistQuery): AppResult<List<TracklistCandidate>, DomainError> {
                capturedQuery = query
                return AppResult.Success(
                    listOf(
                        TracklistCandidate(
                            providerLabel = "Descrição",
                            segments = listOf(TimeSegment("Desc Track", 0L, 60_000L, SegmentSource.YOUTUBE_DESCRIPTION)),
                            source = SegmentSource.YOUTUBE_DESCRIPTION
                        )
                    )
                )
            }
        }
        val useCase = DiscoverTracklistsUseCase(setOf(metadataProvider))

        val result = useCase(
            source = SegmentSource.YOUTUBE_DESCRIPTION,
            query = TracklistQuery(
                nativeChapters = listOf(TimeSegment("Native", 0L, 60_000L, SegmentSource.YOUTUBE_NATIVE)),
                rawDescription = "00:00 Desc Track"
            )
        )

        assertTrue(result is AppResult.Success)
        assertTrue(capturedQuery!!.nativeChapters.isEmpty())
        assertEquals("00:00 Desc Track", capturedQuery!!.rawDescription)
    }

    @Test
    fun `DiscoverTracklistsUseCase discoverAll aggregates eligible sources and isolates errors`() = runTest {
        val nativeProvider = stubProvider(
            source = SegmentSource.YOUTUBE_NATIVE,
            result = AppResult.Success(
                listOf(
                    TracklistCandidate(
                        providerLabel = "Native",
                        segments = listOf(TimeSegment("Track 1", 0L, 60_000L, SegmentSource.YOUTUBE_NATIVE)),
                        source = SegmentSource.YOUTUBE_NATIVE
                    )
                )
            )
        )
        val commentsProvider = stubProvider(
            source = SegmentSource.YOUTUBE_COMMENT,
            result = AppResult.Failure(DomainError.Network("Offline"))
        )
        var musicBrainzCalled = false
        val musicBrainzProvider = object : TracklistProvider {
            override val sourceType: SegmentSource = SegmentSource.MUSICBRAINZ
            override suspend fun discover(query: TracklistQuery): AppResult<List<TracklistCandidate>, DomainError> {
                musicBrainzCalled = true
                return AppResult.Success(emptyList())
            }
        }

        val useCase = DiscoverTracklistsUseCase(setOf(nativeProvider, commentsProvider, musicBrainzProvider))
        val discovery = useCase.discoverAll(
            TracklistQuery(
                youtubeUrl = "https://www.youtube.com/watch?v=abc123def45",
                nativeChapters = listOf(TimeSegment("Track 1", 0L, 60_000L, SegmentSource.YOUTUBE_NATIVE))
            )
        )

        assertEquals(1, discovery.candidates.size)
        assertEquals("Native", discovery.candidates[0].providerLabel)
        assertTrue(discovery.errorsBySource[SegmentSource.YOUTUBE_COMMENT] is DomainError.Network)
        assertEquals(false, musicBrainzCalled)
    }

    @Test
    fun `DiscoverTracklistsUseCase returns NotFound for unregistered source`() = runTest {
        val useCase = DiscoverTracklistsUseCase(emptySet())

        val result = useCase(SegmentSource.MUSICBRAINZ, TracklistQuery(albumQuery = "Echo Suite"))

        assertTrue(result is AppResult.Failure)
        assertTrue((result as AppResult.Failure).error is DomainError.NotFound)
    }

    @Test
    fun `ExtractOfflineChaptersFromDescriptionUseCase parses offline description and replaces chapters`() = runTest {
        val mediaRepo = FakeMediaRepository(
            listOf(
                MediaItem(
                    id = 42L,
                    documentUri = "content://saf/doc/podcast42.m4a",
                    relativePath = "Podcasts",
                    fileName = "ep142.m4a",
                    title = "Podcast TI #142",
                    mediaType = MediaType.AUDIO,
                    durationMs = 3_600_000L,
                    fileSizeBytes = 50_000_000L,
                    partialHashHex = "abcd1234",
                    rawDescription = """
                        Neste episódio conversamos sobre mobile:
                        00:00 Introdução
                        12:30 Mercado Mobile
                        38:00 Clean Architecture
                    """.trimIndent()
                )
            )
        )
        val chapterRepo = FakeChapterRepository()
        val useCase = ExtractOfflineChaptersFromDescriptionUseCase(mediaRepo, chapterRepo)

        val result = useCase(42L)

        assertTrue(result is AppResult.Success)
        val chapters = (result as AppResult.Success).data
        assertEquals(3, chapters.size)
        assertEquals(42L, chapters[0].mediaId)
        assertEquals(0, chapters[0].orderIndex)
        assertEquals("Introdução", chapters[0].title)
        assertEquals(0L, chapters[0].startMs)
        assertEquals(750_000L, chapters[0].endMs)
        assertEquals(SegmentSource.YOUTUBE_DESCRIPTION, chapters[0].source)
        assertEquals(2, chapters[2].orderIndex)
        assertEquals(2_280_000L, chapters[2].startMs)
        assertEquals(3_600_000L, chapters[2].endMs)
        assertEquals(1, chapterRepo.replaceCalls)
    }

    @Test
    fun `ExtractOfflineChaptersFromDescriptionUseCase returns typed errors for missing media or empty description`() = runTest {
        val mediaRepo = FakeMediaRepository(
            listOf(
                MediaItem(
                    id = 1L,
                    documentUri = "content://saf/doc/no_desc.mp3",
                    relativePath = "",
                    fileName = "no_desc.mp3",
                    title = "Sem descrição",
                    mediaType = MediaType.AUDIO,
                    durationMs = 120_000L,
                    fileSizeBytes = 1_000_000L,
                    partialHashHex = "hash1",
                    rawDescription = null
                ),
                MediaItem(
                    id = 2L,
                    documentUri = "content://saf/doc/no_ts.mp3",
                    relativePath = "",
                    fileName = "no_ts.mp3",
                    title = "Sem minutagens",
                    mediaType = MediaType.AUDIO,
                    durationMs = 120_000L,
                    fileSizeBytes = 1_000_000L,
                    partialHashHex = "hash2",
                    rawDescription = "Apenas um texto sem nenhum timestamp."
                )
            )
        )
        val chapterRepo = FakeChapterRepository()
        val useCase = ExtractOfflineChaptersFromDescriptionUseCase(mediaRepo, chapterRepo)

        val missing = useCase(999L)
        assertTrue(missing is AppResult.Failure)
        assertTrue((missing as AppResult.Failure).error is DomainError.NotFound)

        val noDesc = useCase(1L)
        assertTrue(noDesc is AppResult.Failure)
        assertTrue((noDesc as AppResult.Failure).error is DomainError.InvalidInput)

        val noTs = useCase(2L)
        assertTrue(noTs is AppResult.Failure)
        assertTrue((noTs as AppResult.Failure).error is DomainError.NotFound)

        assertEquals(0, chapterRepo.replaceCalls)
    }

    private fun stubProvider(
        source: SegmentSource,
        result: AppResult<List<TracklistCandidate>, DomainError>
    ): TracklistProvider = object : TracklistProvider {
        override val sourceType: SegmentSource = source
        override suspend fun discover(query: TracklistQuery) = result
    }

    private class FakeChapterRepository : ChapterRepository {
        private val stored = mutableMapOf<Long, List<MediaChapter>>()
        private var nextId = 1L
        var replaceCalls = 0

        override fun observeChapters(mediaId: Long): Flow<List<MediaChapter>> =
            flowOf(stored[mediaId].orEmpty())

        override suspend fun getChapters(mediaId: Long): List<MediaChapter> =
            stored[mediaId].orEmpty()

        override suspend fun upsertChapter(chapter: MediaChapter): Long {
            val id = if (chapter.id == 0L) nextId++ else chapter.id
            val updated = stored[chapter.mediaId].orEmpty().filterNot { it.id == id } + chapter.copy(id = id)
            stored[chapter.mediaId] = updated.sortedBy { it.startMs }
            return id
        }

        override suspend fun replaceChapters(mediaId: Long, chapters: List<MediaChapter>) {
            replaceCalls += 1
            stored[mediaId] = chapters.map { it.copy(id = nextId++) }
        }

        override suspend fun deleteChapter(chapterId: Long) = Unit
        override suspend fun deleteAllChaptersForMedia(mediaId: Long) {
            stored.remove(mediaId)
        }
    }

    private class FakeMediaRepository(items: List<MediaItem>) : MediaRepository {
        private val byId = items.associateBy { it.id }

        override fun observeAllMedia(mediaTypeFilter: MediaType?, includeMissing: Boolean) = flowOf(emptyList<MediaItem>())
        override fun observeMediaByFolder(relativePath: String, includeSubfolders: Boolean, mediaTypeFilter: MediaType?) = flowOf(emptyList<MediaItem>())
        override fun observeMediaById(mediaId: Long) = flowOf(byId[mediaId])
        override fun searchMedia(query: String, mediaTypeFilter: MediaType?) = flowOf(emptyList<MediaItem>())
        override fun observeDistinctFolderPaths() = flowOf(emptyList<String>())
        override fun observeMonitoredRoots() = flowOf(emptyList<MonitoredRoot>())
        override suspend fun getMediaById(mediaId: Long): MediaItem? = byId[mediaId]
        override suspend fun getMediaByDocumentUri(documentUri: String): MediaItem? = null
        override suspend fun getAllMediaSnapshot(includeMissing: Boolean): List<MediaItem> = byId.values.toList()
        override suspend fun getMediaForScope(scope: PlayScope): List<MediaItem> = emptyList()
        override suspend fun upsertMedia(item: MediaItem): Long = item.id
        override suspend fun upsertAllMedia(items: List<MediaItem>): List<Long> = emptyList()
        override suspend fun updateMediaLocation(mediaId: Long, documentUri: String, relativePath: String, fileName: String, isMissing: Boolean) = Unit
        override suspend fun updateRelativePathPrefix(oldPrefix: String, newPrefix: String): Int = 0
        override suspend fun markMissing(mediaIds: List<Long>, isMissing: Boolean) = Unit
        override suspend fun updateLastPlayedPosition(mediaId: Long, positionMs: Long) = Unit
        override suspend fun updateRawDescription(mediaId: Long, rawDescription: String?) = Unit
        override suspend fun deleteMediaById(mediaId: Long) = Unit
        override suspend fun deleteMediaByFolderPrefix(relativePathPrefix: String): Int = 0
        override suspend fun deleteMissingMedia(): Int = 0
        override suspend fun getMonitoredRootsSnapshot(): List<MonitoredRoot> = emptyList()
        override suspend fun upsertMonitoredRoot(root: MonitoredRoot): Long = 0L
        override suspend fun deleteMonitoredRoot(rootId: Long) = Unit
        override suspend fun setPrimaryRoot(rootId: Long) = Unit
    }
}
