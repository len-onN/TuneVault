package com.personal.tunevault.domain.usecase.playback

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.MediaItem
import com.personal.tunevault.domain.model.MediaType
import com.personal.tunevault.domain.model.MonitoredRoot
import com.personal.tunevault.domain.model.PlayScope
import com.personal.tunevault.domain.model.PlaybackState
import com.personal.tunevault.domain.model.RepeatMode
import com.personal.tunevault.domain.model.SleepTimerOption
import com.personal.tunevault.domain.repository.MediaRepository
import com.personal.tunevault.domain.service.PlaybackController
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayScopeUseCaseTest {

    @Test
    fun `plays all media scope with mediaType filter and skips missing items`() = runTest {
        val song = media(1L, relativePath = "", type = MediaType.AUDIO, durationMs = 200_000L)
        val video = media(2L, relativePath = "Shows", type = MediaType.VIDEO, durationMs = 1_200_000L)
        val missingAudio = media(3L, relativePath = "", type = MediaType.AUDIO, isMissing = true)

        val repo = FakeScopeMediaRepository(
            byScope = mapOf(
                PlayScope.All(MediaType.AUDIO) to listOf(song, missingAudio),
                PlayScope.All(null) to listOf(song, video)
            )
        )
        val controller = RecordingPlaybackController()
        val useCase = PlayScopeUseCase(repo, controller)

        val result = useCase(PlayScope.All(MediaType.AUDIO))

        assertTrue(result is AppResult.Success)
        assertEquals(listOf(song), (result as AppResult.Success).data)
        assertEquals(1, controller.connectCount)
        assertEquals(listOf(song), controller.lastPlayedQueue)
        assertEquals(0, controller.lastStartIndex)
        assertEquals(0L, controller.lastStartPositionMs)
    }

    @Test
    fun `plays general folder, isolated subfolder, recursive subfolder, and playlist scopes`() = runTest {
        val generalTrack = media(10L, relativePath = "")
        val rockTrack = media(11L, relativePath = "Rock")
        val rock90sTrack = media(12L, relativePath = "Rock/90s")
        val playlistTracks = listOf(rock90sTrack, generalTrack)

        val scopes = mapOf(
            PlayScope.GeneralFolder() to listOf(generalTrack),
            PlayScope.Folder("Rock", includeSubfolders = false) to listOf(rockTrack),
            PlayScope.Folder("Rock", includeSubfolders = true) to listOf(rockTrack, rock90sTrack),
            PlayScope.Playlist(playlistId = 42L) to playlistTracks
        )
        val repo = FakeScopeMediaRepository(byScope = scopes)
        val controller = RecordingPlaybackController()
        val useCase = PlayScopeUseCase(repo, controller)

        val generalRes = useCase(PlayScope.GeneralFolder()) as AppResult.Success
        assertEquals(listOf(generalTrack), generalRes.data)

        val isolatedRes = useCase(PlayScope.Folder("Rock", includeSubfolders = false)) as AppResult.Success
        assertEquals(listOf(rockTrack), isolatedRes.data)

        val recursiveRes = useCase(PlayScope.Folder("Rock", includeSubfolders = true)) as AppResult.Success
        assertEquals(listOf(rockTrack, rock90sTrack), recursiveRes.data)

        val playlistRes = useCase(PlayScope.Playlist(42L), startMediaId = 10L) as AppResult.Success
        assertEquals(playlistTracks, playlistRes.data)
        assertEquals(1, controller.lastStartIndex)
    }

    @Test
    fun `resumes saved position for long media unless disabled`() = runTest {
        val podcast = media(
            id = 5L,
            relativePath = "Podcasts",
            durationMs = 3_600_000L,
            lastPlayedPositionMs = 1_234_000L
        )
        val repo = FakeScopeMediaRepository(
            byScope = mapOf(PlayScope.Folder("Podcasts") to listOf(podcast))
        )
        val controller = RecordingPlaybackController()
        val useCase = PlayScopeUseCase(repo, controller)

        useCase(PlayScope.Folder("Podcasts"), resumeSavedPosition = true)
        assertEquals(1_234_000L, controller.lastStartPositionMs)

        useCase(PlayScope.Folder("Podcasts"), resumeSavedPosition = false)
        assertEquals(0L, controller.lastStartPositionMs)
    }

    @Test
    fun `shuffle without explicit startMediaId picks index from randomIndexProvider`() = runTest {
        val items = listOf(media(1L), media(2L), media(3L))
        val repo = FakeScopeMediaRepository(byScope = mapOf(PlayScope.All() to items))
        val controller = RecordingPlaybackController()
        val useCase = PlayScopeUseCase(
            mediaRepository = repo,
            playbackController = controller,
            randomIndexProvider = { 2 }
        )

        useCase(PlayScope.All(), shuffle = true)

        assertEquals(true, controller.lastShuffleEnabled)
        assertEquals(2, controller.lastStartIndex)
    }

    @Test
    fun `returns NotFound failure when scope has no playable media`() = runTest {
        val repo = FakeScopeMediaRepository(byScope = emptyMap())
        val controller = RecordingPlaybackController()
        val useCase = PlayScopeUseCase(repo, controller)

        val result = useCase(PlayScope.Playlist(99L))

        assertTrue(result is AppResult.Failure)
        assertTrue((result as AppResult.Failure).error is DomainError.NotFound)
        assertEquals(0, controller.connectCount)
    }

    private fun media(
        id: Long,
        relativePath: String = "",
        type: MediaType = MediaType.AUDIO,
        durationMs: Long = 180_000L,
        lastPlayedPositionMs: Long = 0L,
        isMissing: Boolean = false
    ) = MediaItem(
        id = id,
        documentUri = "content://tunevault/$id",
        relativePath = relativePath,
        fileName = "track_$id.m4a",
        title = "Track $id",
        mediaType = type,
        durationMs = durationMs,
        fileSizeBytes = 2048L,
        partialHashHex = "hash_$id",
        lastPlayedPositionMs = lastPlayedPositionMs,
        isMissing = isMissing
    )
}

private class FakeScopeMediaRepository(
    private val byScope: Map<PlayScope, List<MediaItem>>
) : MediaRepository {
    override suspend fun getMediaForScope(scope: PlayScope): List<MediaItem> =
        byScope[scope].orEmpty()

    override fun observeAllMedia(mediaTypeFilter: MediaType?, includeMissing: Boolean): Flow<List<MediaItem>> = emptyFlow()
    override fun observeMediaByFolder(relativePath: String, includeSubfolders: Boolean, mediaTypeFilter: MediaType?): Flow<List<MediaItem>> = emptyFlow()
    override fun observeMediaById(mediaId: Long): Flow<MediaItem?> = emptyFlow()
    override fun searchMedia(query: String, mediaTypeFilter: MediaType?): Flow<List<MediaItem>> = emptyFlow()
    override fun observeDistinctFolderPaths(): Flow<List<String>> = emptyFlow()
    override fun observeMonitoredRoots(): Flow<List<MonitoredRoot>> = emptyFlow()
    override suspend fun getMediaById(mediaId: Long): MediaItem? = null
    override suspend fun getMediaByDocumentUri(documentUri: String): MediaItem? = null
    override suspend fun getAllMediaSnapshot(includeMissing: Boolean): List<MediaItem> = emptyList()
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

private class RecordingPlaybackController : PlaybackController {
    override val state: StateFlow<PlaybackState> = MutableStateFlow(PlaybackState())
    var connectCount = 0
    var lastPlayedQueue: List<MediaItem> = emptyList()
    var lastStartIndex: Int = -1
    var lastStartPositionMs: Long = -1L
    var lastShuffleEnabled: Boolean? = null

    override suspend fun connect() {
        connectCount++
    }

    override fun playQueue(items: List<MediaItem>, startIndex: Int, startPositionMs: Long) {
        lastPlayedQueue = items
        lastStartIndex = startIndex
        lastStartPositionMs = startPositionMs
    }

    override fun setShuffleEnabled(enabled: Boolean) {
        lastShuffleEnabled = enabled
    }

    override fun playPause() = Unit
    override fun play() = Unit
    override fun pause() = Unit
    override fun seekTo(positionMs: Long) = Unit
    override fun seekBy(deltaMs: Long) = Unit
    override fun skipToNext() = Unit
    override fun skipToPrevious() = Unit
    override fun skipToQueueIndex(index: Int) = Unit
    override fun setPlaybackSpeed(speed: Float) = Unit
    override fun setRepeatMode(repeatMode: RepeatMode) = Unit
    override fun setSleepTimer(option: SleepTimerOption) = Unit
    override fun enqueueNext(item: MediaItem) = Unit
    override fun enqueueAtEnd(item: MediaItem) = Unit
    override fun removeFromQueue(index: Int) = Unit
    override fun moveQueueItem(fromIndex: Int, toIndex: Int) = Unit
    override fun stopAndClear() = Unit
    override fun release() = Unit
}
