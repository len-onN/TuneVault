package com.personal.tunevault.domain.usecase.storage

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DispatcherProvider
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.AudioQualityTier
import com.personal.tunevault.domain.model.LocalMediaMetadata
import com.personal.tunevault.domain.model.MediaItem
import com.personal.tunevault.domain.model.MediaType
import com.personal.tunevault.domain.model.MonitoredRoot
import com.personal.tunevault.domain.model.PlayScope
import com.personal.tunevault.domain.model.SafFileEntry
import com.personal.tunevault.domain.model.SubfolderInspection
import com.personal.tunevault.domain.repository.MediaRepository
import com.personal.tunevault.domain.service.StorageGateway
import com.personal.tunevault.domain.util.AudioQualityClassifier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuditLibraryAudioQualityUseCaseTest {

    @Test
    fun `audits mixed batch accurately and marks unreadable item to prevent infinite rescan`() = runTest {
        val opusHigh = legacyItem(id = 1L, fileName = "01.opus", title = "Opus High")
        val aacStandard = legacyItem(id = 2L, fileName = "02.m4a", title = "AAC Standard")
        val heAacLow = legacyItem(id = 3L, fileName = "03.m4a", title = "HE-AAC Low")
        val unreadable = legacyItem(id = 4L, fileName = "04.bin", title = "Unreadable")

        val mediaRepo = FakeAuditMediaRepository(listOf(opusHigh, aacStandard, heAacLow, unreadable))
        val storage = FakeAuditStorageGateway(
            metadataByUri = mapOf(
                opusHigh.documentUri to AppResult.Success(
                    LocalMediaMetadata("Opus High", null, null, null, 200_000L, "OPUS", 160)
                ),
                aacStandard.documentUri to AppResult.Success(
                    LocalMediaMetadata("AAC Standard", null, null, null, 200_000L, "AAC", 128)
                ),
                heAacLow.documentUri to AppResult.Success(
                    LocalMediaMetadata("HE-AAC Low", null, null, null, 200_000L, "HE-AAC", 48)
                ),
                unreadable.documentUri to AppResult.Failure(
                    DomainError.Storage("Corrupted header")
                )
            )
        )

        var now = 1_000L
        val useCase = AuditLibraryAudioQualityUseCase(
            mediaRepository = mediaRepo,
            storageGateway = storage,
            dispatchers = UnconfinedDispatchers,
            clock = {
                now += 10L
                now
            }
        )

        val emissions = mutableListOf<AudioQualityAuditProgress>()
        useCase().collect { emissions += it }

        val report = emissions.last().report
        assertNotNull(report)
        assertEquals(4, report!!.inspectedCount)
        assertEquals(2, report.highOrStandardCount)
        assertEquals(1, report.lowQualityCount)
        assertEquals(1, report.unreadableOrSkippedCount)
        assertTrue(report.durationMs >= 0L)

        // Verify persisted telemetry
        assertEquals("OPUS", mediaRepo.getMediaById(1L)?.audioCodec)
        assertEquals(160, mediaRepo.getMediaById(1L)?.audioBitrateKbps)
        assertEquals("AAC", mediaRepo.getMediaById(2L)?.audioCodec)
        assertEquals(128, mediaRepo.getMediaById(2L)?.audioBitrateKbps)
        assertEquals("HE-AAC", mediaRepo.getMediaById(3L)?.audioCodec)
        assertEquals(48, mediaRepo.getMediaById(3L)?.audioBitrateKbps)
        assertEquals(AuditLibraryAudioQualityUseCase.UNKNOWN_CODEC_SENTINEL, mediaRepo.getMediaById(4L)?.audioCodec)
        assertNull(mediaRepo.getMediaById(4L)?.audioBitrateKbps)

        // Sentinel prevents infinite rescan while hiding badge in UI
        assertEquals(AudioQualityTier.UNKNOWN, mediaRepo.getMediaById(4L)?.audioQualityTier)
        assertNull(AudioQualityClassifier.formatBadge(mediaRepo.getMediaById(4L)?.audioCodec, null))

        // Second run finds zero pending items and does not call extractLocalMetadata again
        assertEquals(0, mediaRepo.observeMissingAudioQualityCount().first())
        val callsAfterFirstRun = storage.extractCalls.size
        val secondEmissions = mutableListOf<AudioQualityAuditProgress>()
        useCase().collect { secondEmissions += it }
        assertEquals(0, secondEmissions.single().report?.inspectedCount)
        assertEquals(callsAfterFirstRun, storage.extractCalls.size)
    }

    @Test
    fun `cooperative cancellation mid-batch stops further metadata reads and preserves completed updates`() = runTest {
        val items = (1L..4L).map { id ->
            legacyItem(id = id, fileName = "track_$id.opus", title = "Track $id", createdAt = 100L - id)
        }
        val mediaRepo = FakeAuditMediaRepository(items)
        val storage = FakeAuditStorageGateway(
            metadataByUri = items.associate { item ->
                item.documentUri to AppResult.Success(
                    LocalMediaMetadata(item.title, null, null, null, 180_000L, "OPUS", 156)
                )
            }
        )
        val useCase = AuditLibraryAudioQualityUseCase(
            mediaRepository = mediaRepo,
            storageGateway = storage,
            dispatchers = UnconfinedDispatchers
        )

        var sawCancel = false
        try {
            useCase().collect { progress ->
                if (progress.currentIndex == 3 && progress.report == null) {
                    throw CancellationException("User cancelled audit")
                }
            }
        } catch (_: CancellationException) {
            sawCancel = true
        }

        assertTrue(sawCancel)
        // Tracks 1 and 2 were fully inspected & saved before cancellation on track 3's emission
        assertEquals(listOf(items[0].documentUri, items[1].documentUri), storage.extractCalls)
        assertEquals("OPUS", mediaRepo.getMediaById(1L)?.audioCodec)
        assertEquals("OPUS", mediaRepo.getMediaById(2L)?.audioCodec)
        assertNull(mediaRepo.getMediaById(3L)?.audioCodec)
        assertNull(mediaRepo.getMediaById(4L)?.audioCodec)
        assertEquals(2, mediaRepo.observeMissingAudioQualityCount().first())
    }

    private fun legacyItem(
        id: Long,
        fileName: String,
        title: String,
        mediaType: MediaType = MediaType.AUDIO,
        createdAt: Long = id
    ) = MediaItem(
        id = id,
        documentUri = "content://doc/$id",
        relativePath = "Legacy",
        fileName = fileName,
        title = title,
        mediaType = mediaType,
        durationMs = 200_000L,
        fileSizeBytes = 4_000_000L,
        partialHashHex = "hash_$id",
        createdAtEpochMs = createdAt
    )

    private object UnconfinedDispatchers : DispatcherProvider {
        override val main: CoroutineDispatcher = Dispatchers.Unconfined
        override val io: CoroutineDispatcher = Dispatchers.Unconfined
        override val default: CoroutineDispatcher = Dispatchers.Unconfined
        override val unconfined: CoroutineDispatcher = Dispatchers.Unconfined
    }

    private class FakeAuditMediaRepository(initial: List<MediaItem>) : MediaRepository {
        private val items = MutableStateFlow(initial)

        override fun observeAllMedia(mediaTypeFilter: MediaType?, includeMissing: Boolean): Flow<List<MediaItem>> =
            items.map { list ->
                list.filter { (includeMissing || !it.isMissing) && (mediaTypeFilter == null || it.mediaType == mediaTypeFilter) }
            }

        override fun observeMediaByFolder(relativePath: String, includeSubfolders: Boolean, mediaTypeFilter: MediaType?): Flow<List<MediaItem>> =
            items

        override fun observeMediaById(mediaId: Long): Flow<MediaItem?> =
            items.map { list -> list.firstOrNull { it.id == mediaId } }

        override fun searchMedia(query: String, mediaTypeFilter: MediaType?): Flow<List<MediaItem>> = items
        override fun observeDistinctFolderPaths(): Flow<List<String>> = items.map { emptyList() }
        override fun observeMonitoredRoots(): Flow<List<MonitoredRoot>> = MutableStateFlow(emptyList())
        override suspend fun getMediaById(mediaId: Long): MediaItem? = items.value.firstOrNull { it.id == mediaId }
        override suspend fun getMediaByDocumentUri(documentUri: String): MediaItem? = items.value.firstOrNull { it.documentUri == documentUri }
        override suspend fun getAllMediaSnapshot(includeMissing: Boolean): List<MediaItem> = items.value
        override suspend fun getMediaForScope(scope: PlayScope): List<MediaItem> = items.value
        override suspend fun upsertMedia(item: MediaItem): Long = item.id
        override suspend fun upsertAllMedia(items: List<MediaItem>): List<Long> = items.map { it.id }
        override suspend fun updateMediaLocation(mediaId: Long, documentUri: String, relativePath: String, fileName: String, isMissing: Boolean) = Unit
        override suspend fun updateRelativePathPrefix(oldPrefix: String, newPrefix: String): Int = 0
        override suspend fun markMissing(mediaIds: List<Long>, isMissing: Boolean) = Unit
        override suspend fun updateLastPlayedPosition(mediaId: Long, positionMs: Long) = Unit
        override suspend fun updateRawDescription(mediaId: Long, rawDescription: String?) = Unit

        override fun observeMissingAudioQualityCount(): Flow<Int> =
            items.map { list -> list.count { !it.isMissing && it.audioCodec == null && it.audioBitrateKbps == null } }

        override suspend fun getItemsMissingAudioQuality(limit: Int): List<MediaItem> =
            items.value
                .filter { !it.isMissing && it.audioCodec == null && it.audioBitrateKbps == null }
                .sortedWith(compareByDescending<MediaItem> { it.createdAtEpochMs }.thenByDescending { it.id })
                .take(limit)

        override suspend fun updateAudioQuality(mediaId: Long, audioCodec: String?, audioBitrateKbps: Int?) {
            items.update { list ->
                list.map { item ->
                    if (item.id == mediaId) {
                        item.copy(audioCodec = audioCodec, audioBitrateKbps = audioBitrateKbps)
                    } else {
                        item
                    }
                }
            }
        }

        override suspend fun deleteMediaById(mediaId: Long) = Unit
        override suspend fun deleteMediaByFolderPrefix(relativePathPrefix: String): Int = 0
        override suspend fun deleteMissingMedia(): Int = 0
        override suspend fun getMonitoredRootsSnapshot(): List<MonitoredRoot> = emptyList()
        override suspend fun upsertMonitoredRoot(root: MonitoredRoot): Long = 1L
        override suspend fun deleteMonitoredRoot(rootId: Long) = Unit
        override suspend fun setPrimaryRoot(rootId: Long) = Unit
    }

    private class FakeAuditStorageGateway(
        private val metadataByUri: Map<String, AppResult<LocalMediaMetadata, DomainError>>
    ) : StorageGateway {
        val extractCalls = mutableListOf<String>()

        override suspend fun persistTreePermission(treeUri: String): AppResult<MonitoredRoot, DomainError> = error("unused")
        override suspend fun listSubfolders(treeUri: String): AppResult<List<String>, DomainError> = error("unused")
        override suspend fun createSubfolder(treeUri: String, relativePath: String): AppResult<String, DomainError> = error("unused")
        override suspend fun inspectSubfolder(treeUri: String, relativePath: String): AppResult<SubfolderInspection, DomainError> = error("unused")
        override suspend fun renameSubfolder(treeUri: String, oldRelativePath: String, newFolderName: String): AppResult<String, DomainError> = error("unused")
        override suspend fun deleteSubfolder(treeUri: String, relativePath: String, moveContentsToParent: Boolean): AppResult<Unit, DomainError> = error("unused")
        override suspend fun listSupportedFiles(treeUri: String): AppResult<List<SafFileEntry>, DomainError> = error("unused")
        override suspend fun copyLocalFileToSaf(localFilePath: String, treeUri: String, relativePath: String, targetFileName: String, mimeType: String): AppResult<SafFileEntry, DomainError> = error("unused")
        override suspend fun copySafFileToLocal(documentUri: String, localDestPath: String): AppResult<String, DomainError> = error("unused")
        override suspend fun deleteDocument(documentUri: String): AppResult<Unit, DomainError> = error("unused")
        override suspend fun computeFastContentHash(documentUri: String, fileSizeBytes: Long): AppResult<String, DomainError> = error("unused")

        override suspend fun extractLocalMetadata(documentUri: String): AppResult<LocalMediaMetadata, DomainError> {
            extractCalls += documentUri
            return metadataByUri[documentUri] ?: AppResult.Failure(DomainError.NotFound("Missing $documentUri"))
        }
    }
}
