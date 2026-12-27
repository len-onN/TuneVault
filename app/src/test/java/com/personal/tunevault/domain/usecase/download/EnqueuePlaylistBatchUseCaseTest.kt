package com.personal.tunevault.domain.usecase.download

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.AudioFormat
import com.personal.tunevault.domain.model.DownloadMode
import com.personal.tunevault.domain.model.Playlist
import com.personal.tunevault.domain.model.PlaylistEntryInfo
import com.personal.tunevault.domain.model.PlaylistInfo
import com.personal.tunevault.domain.model.PlaylistWithItems
import com.personal.tunevault.domain.repository.PlaylistRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EnqueuePlaylistBatchUseCaseTest {

    private val samplePlaylist = PlaylistInfo(
        playlistId = "PL1234567890",
        canonicalUrl = "https://www.youtube.com/playlist?list=PL1234567890",
        title = "Field Notes",
        uploader = "Open Archive",
        entries = listOf(
            PlaylistEntryInfo(1, "id000000001", "https://www.youtube.com/watch?v=id000000001", "Prelude"),
            PlaylistEntryInfo(2, "id000000002", "https://www.youtube.com/watch?v=id000000002", "Chapter One"),
            PlaylistEntryInfo(3, "id000000003", "https://www.youtube.com/watch?v=id000000003", "Chapter Two")
        )
    )

    @Test
    fun `creates single local playlist, applies numbering overrides and triggers queue drain once`() = runTest {
        val taskRepo = InMemoryDownloadTaskRepository()
        val scheduler = RecordingDownloadScheduler()
        val playlistRepo = CountingPlaylistRepository()
        var seq = 0

        val useCase = EnqueuePlaylistBatchUseCase(
            downloadTaskRepository = taskRepo,
            playlistRepository = playlistRepo,
            downloadScheduler = scheduler,
            idGenerator = { "id_${++seq}" },
            clock = { 5_000L }
        )

        val result = useCase(
            EnqueuePlaylistBatchParams(
                playlistInfo = samplePlaylist,
                selectedYoutubeIds = setOf("id000000001", "id000000003"),
                mode = DownloadMode.SINGLE_AUDIO,
                albumTitle = "Field Notes (1977)",
                artistName = "Open Archive",
                targetRelativePath = "Open Archive/Field Notes",
                createLocalPlaylistForBatch = true,
                applyTrackNumberingAndMetadata = true,
                audioFormat = AudioFormat.M4A
            )
        )

        assertTrue(result is AppResult.Success)
        val batch = (result as AppResult.Success).data
        assertEquals(listOf("Field Notes (1977)"), playlistRepo.createdNames)
        assertNotNull(batch.createdPlaylistId)
        assertEquals(2, batch.tasks.size)
        assertEquals(listOf("id_1" to false).size, scheduler.enqueued.size)
        assertEquals(listOf(com.personal.tunevault.domain.service.DownloadScheduler.QUEUE_DRAIN_TOKEN to false), scheduler.enqueued)

        val t1 = batch.tasks[0]
        val t2 = batch.tasks[1]
        assertEquals(batch.batchId, t1.batchId)
        assertEquals(batch.batchId, t2.batchId)
        assertEquals(batch.createdPlaylistId, t1.targetPlaylistId)
        assertEquals(batch.createdPlaylistId, t2.targetPlaylistId)
        assertEquals(1, t1.trackNumber)
        assertEquals(2, t1.trackTotal)
        assertEquals(2, t2.trackNumber)
        assertEquals(2, t2.trackTotal)
        assertEquals("Field Notes (1977)", t1.albumOverride)
        assertEquals("Open Archive", t1.artistOverride)
        assertTrue(t1.createdAtEpochMs < t2.createdAtEpochMs)
    }

    @Test
    fun `omits metadata overrides when numbering toggle is disabled`() = runTest {
        val taskRepo = InMemoryDownloadTaskRepository()
        val scheduler = RecordingDownloadScheduler()
        val playlistRepo = CountingPlaylistRepository()

        val useCase = EnqueuePlaylistBatchUseCase(
            downloadTaskRepository = taskRepo,
            playlistRepository = playlistRepo,
            downloadScheduler = scheduler,
            clock = { 100L }
        )

        val result = useCase(
            EnqueuePlaylistBatchParams(
                playlistInfo = samplePlaylist,
                selectedYoutubeIds = setOf("id000000002"),
                mode = DownloadMode.VIDEO,
                createLocalPlaylistForBatch = false,
                targetPlaylistId = 99L,
                applyTrackNumberingAndMetadata = false
            )
        )

        assertTrue(result is AppResult.Success)
        val task = (result as AppResult.Success).data.tasks.single()
        assertTrue(playlistRepo.createdNames.isEmpty())
        assertEquals(99L, task.targetPlaylistId)
        assertNull(task.albumOverride)
        assertNull(task.artistOverride)
        assertNull(task.trackNumber)
        assertNull(task.trackTotal)
    }

    @Test
    fun `rejects ALBUM_TO_SLICE mode and empty selection`() = runTest {
        val useCase = EnqueuePlaylistBatchUseCase(
            downloadTaskRepository = InMemoryDownloadTaskRepository(),
            playlistRepository = CountingPlaylistRepository(),
            downloadScheduler = RecordingDownloadScheduler()
        )

        val badMode = useCase(
            EnqueuePlaylistBatchParams(
                playlistInfo = samplePlaylist,
                selectedYoutubeIds = setOf("id000000001"),
                mode = DownloadMode.ALBUM_TO_SLICE
            )
        )
        assertTrue(badMode is AppResult.Failure && badMode.error is DomainError.InvalidInput)

        val emptySel = useCase(
            EnqueuePlaylistBatchParams(
                playlistInfo = samplePlaylist,
                selectedYoutubeIds = emptySet(),
                mode = DownloadMode.SINGLE_AUDIO
            )
        )
        assertTrue(emptySel is AppResult.Failure && emptySel.error is DomainError.InvalidInput)
    }

    private class CountingPlaylistRepository : PlaylistRepository {
        val createdNames = mutableListOf<String>()
        private var nextId = 1L

        override fun observePlaylists(): Flow<List<Playlist>> = emptyFlow()
        override fun observePlaylistWithItems(playlistId: Long): Flow<PlaylistWithItems?> = emptyFlow()
        override suspend fun getPlaylistWithItems(playlistId: Long): PlaylistWithItems? = null
        override suspend fun createPlaylist(name: String, description: String?): Long {
            createdNames += name
            return nextId++
        }
        override suspend fun updatePlaylist(playlistId: Long, name: String, description: String?) = Unit
        override suspend fun deletePlaylist(playlistId: Long) = Unit
        override suspend fun addMediaToPlaylist(playlistId: Long, mediaId: Long) = Unit
        override suspend fun addMultipleMediaToPlaylist(playlistId: Long, mediaIds: List<Long>) = Unit
        override suspend fun removeMediaFromPlaylist(playlistId: Long, mediaId: Long) = Unit
        override suspend fun reorderPlaylistEntries(playlistId: Long, orderedMediaIds: List<Long>) = Unit
    }
}
