package com.personal.tunevault.data.local.saf

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DispatcherProvider
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.LocalMediaMetadata
import com.personal.tunevault.domain.model.MediaItem
import com.personal.tunevault.domain.model.MediaType
import com.personal.tunevault.domain.model.MonitoredRoot
import com.personal.tunevault.domain.model.PlayScope
import com.personal.tunevault.domain.model.SafFileEntry
import com.personal.tunevault.domain.model.SubfolderInspection
import com.personal.tunevault.domain.repository.MediaRepository
import com.personal.tunevault.domain.service.StorageGateway
import com.personal.tunevault.domain.usecase.ReconcileLibraryUseCase
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LibraryAutoHealScannerTest {

    private lateinit var storage: FakeStorageGateway
    private lateinit var repository: InMemoryMediaRepository
    private lateinit var scanner: LibraryAutoHealScanner
    private lateinit var useCase: ReconcileLibraryUseCase

    private var currentTimeMs = 1_700_000_000_000L

    private val primaryRootUri = "content://saf/tree/primary%3ATuneVault"

    @Before
    fun setUp() {
        storage = FakeStorageGateway()
        repository = InMemoryMediaRepository()
        scanner = LibraryAutoHealScanner(
            storageGateway = storage,
            mediaRepository = repository,
            dispatchers = UnconfinedDispatcherProvider,
            clock = {
                currentTimeMs += 5L
                currentTimeMs
            }
        )
        useCase = ReconcileLibraryUseCase(scanner)

        repository.seedRoot(
            MonitoredRoot(
                id = 1L,
                treeUri = primaryRootUri,
                displayName = "TuneVault",
                isPrimaryRoot = true
            )
        )
    }

    @Test
    fun `fast-path skips hashing and metadata extraction for unchanged files`() = runTest {
        val item = seedMedia(
            id = 10L,
            uri = "content://saf/doc/nocturne.m4a",
            relativePath = "Rock/Open Archive",
            fileName = "04 - Nocturne.m4a",
            sizeBytes = 6_500_000L,
            hash = "hash_time_04"
        )
        storage.setRootFiles(
            primaryRootUri,
            listOf(
                SafFileEntry(
                    documentUri = item.documentUri,
                    relativePath = item.relativePath,
                    fileName = item.fileName,
                    fileSizeBytes = item.fileSizeBytes,
                    mediaType = MediaType.AUDIO
                )
            )
        )

        val result = useCase()

        assertTrue(result is AppResult.Success)
        val report = (result as AppResult.Success).data
        assertEquals(1, report.scannedFilesCount)
        assertEquals(1, report.unchangedCount)
        assertEquals(0, report.healedCount)
        assertEquals(0, report.newlyImportedCount)
        assertEquals(0, report.missingCount)
        assertEquals(0, storage.hashCallCount)
        assertEquals(0, storage.metadataCallCount)
        assertEquals(10L, repository.getMediaById(10L)?.id)
    }

    @Test
    fun `external move to another subfolder heals location while preserving mediaId playlists and chapters`() = runTest {
        val original = seedMedia(
            id = 42L,
            uri = "content://saf/doc/root/nocturne.m4a",
            relativePath = "",
            fileName = "Nocturne.m4a",
            sizeBytes = 8_123_456L,
            hash = "sha256_time_fp",
            sourceYoutubeId = "yt_abc12345",
            rawDescription = "00:00 Intro\n02:15 Solo",
            lastPlayedPositionMs = 95_000L,
            chapterCount = 2
        )
        // Simulated playlist membership & chapters bound to mediaId = 42
        val playlistMediaIds = listOf(42L)
        val chapterMediaIds = listOf(42L, 42L)

        // User moved the file in Samsung My Files to a new subfolder with a brand-new SAF URI.
        val movedUri = "content://saf/doc/rock_archive/nocturne.m4a"
        storage.setRootFiles(
            primaryRootUri,
            listOf(
                SafFileEntry(
                    documentUri = movedUri,
                    relativePath = "Rock/Open Archive",
                    fileName = "Nocturne.m4a",
                    fileSizeBytes = original.fileSizeBytes,
                    mediaType = MediaType.AUDIO
                )
            )
        )
        storage.hashesByUri[movedUri] = original.partialHashHex

        val result = useCase()

        assertTrue(result is AppResult.Success)
        val report = (result as AppResult.Success).data
        assertEquals(1, report.scannedFilesCount)
        assertEquals(0, report.unchangedCount)
        assertEquals(1, report.healedCount)
        assertEquals(0, report.newlyImportedCount)
        assertEquals(0, report.missingCount)

        // Verify mediaId is 100% preserved and location updated
        val healed = repository.getMediaById(42L)
        assertNotNull(healed)
        assertEquals(42L, healed!!.id)
        assertEquals(movedUri, healed.documentUri)
        assertEquals("Rock/Open Archive", healed.relativePath)
        assertEquals("Nocturne.m4a", healed.fileName)
        assertFalse(healed.isMissing)
        assertEquals("yt_abc12345", healed.sourceYoutubeId)
        assertEquals("00:00 Intro\n02:15 Solo", healed.rawDescription)
        assertEquals(95_000L, healed.lastPlayedPositionMs)
        assertEquals(1, repository.getAllMediaSnapshot(includeMissing = true).size)

        // Playlists and chapters referencing id=42 still resolve cleanly to the healed item
        playlistMediaIds.forEach { id -> assertNotNull(repository.getMediaById(id)) }
        chapterMediaIds.forEach { id -> assertNotNull(repository.getMediaById(id)) }
    }

    @Test
    fun `external rename updates fileName and documentUri while preserving mediaId and custom title`() = runTest {
        val original = seedMedia(
            id = 77L,
            uri = "content://saf/doc/old_name.mp4",
            relativePath = "Shows",
            fileName = "live_raw.mp4",
            title = "Live Commons Session",
            mediaType = MediaType.VIDEO,
            sizeBytes = 500_000_000L,
            hash = "sha256_commons_fp"
        )

        val renamedUri = "content://saf/doc/new_name.mp4"
        storage.setRootFiles(
            primaryRootUri,
            listOf(
                SafFileEntry(
                    documentUri = renamedUri,
                    relativePath = "Shows",
                    fileName = "Open Archive - Live Commons Session (2024).mp4",
                    fileSizeBytes = original.fileSizeBytes,
                    mediaType = MediaType.VIDEO
                )
            )
        )
        storage.hashesByUri[renamedUri] = original.partialHashHex

        val report = (useCase() as AppResult.Success).data

        assertEquals(1, report.healedCount)
        assertEquals(0, report.newlyImportedCount)
        assertEquals(0, report.missingCount)

        val updated = repository.getMediaById(77L)!!
        assertEquals(77L, updated.id)
        assertEquals(renamedUri, updated.documentUri)
        assertEquals("Open Archive - Live Commons Session (2024).mp4", updated.fileName)
        assertEquals("Live Commons Session", updated.title)
        assertFalse(updated.isMissing)
    }

    @Test
    fun `external file addition imports new media with extracted metadata and filename fallback`() = runTest {
        val taggedUri = "content://saf/doc/external_song.mp3"
        val untaggedUri = "content://saf/doc/podcast_ep12.m4a"

        storage.setRootFiles(
            primaryRootUri,
            listOf(
                SafFileEntry(
                    documentUri = taggedUri,
                    relativePath = "/Jazz/Quartet/",
                    fileName = "01 - So What.mp3",
                    fileSizeBytes = 9_000_000L,
                    mediaType = MediaType.AUDIO
                ),
                SafFileEntry(
                    documentUri = untaggedUri,
                    relativePath = "",
                    fileName = "Podcast Ep 12 - Clean Architecture.m4a",
                    fileSizeBytes = 42_000_000L,
                    mediaType = MediaType.AUDIO
                )
            )
        )
        storage.hashesByUri[taggedUri] = "hash_so_what"
        storage.hashesByUri[untaggedUri] = "hash_podcast_12"
        storage.metadataByUri[taggedUri] = AppResult.Success(
            LocalMediaMetadata(
                title = "So What",
                artist = "Open Quartet",
                album = "Kind of Blue",
                trackNumber = 1,
                durationMs = 562_000L,
                audioCodec = "MP3",
                audioBitrateKbps = 245
            )
        )
        // Simulate retriever failure on untagged file -> graceful fallback to filename stem
        storage.metadataByUri[untaggedUri] = AppResult.Failure(
            DomainError.Storage("No embedded tags")
        )

        val report = (useCase() as AppResult.Success).data

        assertEquals(2, report.scannedFilesCount)
        assertEquals(2, report.newlyImportedCount)
        assertEquals(0, report.healedCount)
        assertEquals(0, report.missingCount)

        val tagged = repository.getMediaByDocumentUri(taggedUri)!!
        assertEquals("Jazz/Quartet", tagged.relativePath)
        assertEquals("So What", tagged.title)
        assertEquals("Open Quartet", tagged.artist)
        assertEquals("Kind of Blue", tagged.album)
        assertEquals(1, tagged.trackNumber)
        assertEquals(562_000L, tagged.durationMs)
        assertEquals("hash_so_what", tagged.partialHashHex)
        assertEquals("MP3", tagged.audioCodec)
        assertEquals(245, tagged.audioBitrateKbps)

        val untagged = repository.getMediaByDocumentUri(untaggedUri)!!
        assertEquals("", untagged.relativePath)
        assertEquals("Podcast Ep 12 - Clean Architecture", untagged.title)
        assertEquals(0L, untagged.durationMs)
        assertEquals(null, untagged.audioCodec)
        assertEquals(null, untagged.audioBitrateKbps)
    }

    @Test
    fun `missing file is marked isMissing without deleting record and heals when restored later`() = runTest {
        val original = seedMedia(
            id = 55L,
            uri = "content://saf/doc/echoes.flac",
            relativePath = "Rock",
            fileName = "Echoes.flac",
            sizeBytes = 120_000_000L,
            hash = "sha256_echoes"
        )

        // First scan: file temporarily removed from folder
        storage.setRootFiles(primaryRootUri, emptyList())
        val firstReport = (useCase() as AppResult.Success).data

        assertEquals(0, firstReport.scannedFilesCount)
        assertEquals(1, firstReport.missingCount)
        assertEquals(listOf(55L), firstReport.missingMediaIds)
        val markedMissing = repository.getMediaById(55L)
        assertNotNull("Missing item must not be deleted automatically", markedMissing)
        assertTrue(markedMissing!!.isMissing)

        // Second scan: user restores the file under a new folder and name
        val restoredUri = "content://saf/doc/archive/echoes_live.flac"
        storage.setRootFiles(
            primaryRootUri,
            listOf(
                SafFileEntry(
                    documentUri = restoredUri,
                    relativePath = "Archive/Prog",
                    fileName = "Echoes (Restored).flac",
                    fileSizeBytes = original.fileSizeBytes,
                    mediaType = MediaType.AUDIO
                )
            )
        )
        storage.hashesByUri[restoredUri] = original.partialHashHex

        val secondReport = (useCase() as AppResult.Success).data

        assertEquals(1, secondReport.scannedFilesCount)
        assertEquals(1, secondReport.healedCount)
        assertEquals(0, secondReport.newlyImportedCount)
        assertEquals(0, secondReport.missingCount)
        assertTrue(secondReport.missingMediaIds.isEmpty())

        val restored = repository.getMediaById(55L)!!
        assertEquals(55L, restored.id)
        assertEquals(restoredUri, restored.documentUri)
        assertEquals("Archive/Prog", restored.relativePath)
        assertEquals("Echoes (Restored).flac", restored.fileName)
        assertFalse(restored.isMissing)
    }

    @Test
    fun `combined scenario handles unchanged moved renamed newly added and missing files in one pass`() = runTest {
        val unchanged = seedMedia(1L, "content://saf/u1", "Pop", "u1.m4a", sizeBytes = 1_000L, hash = "h_u1")
        val moved = seedMedia(2L, "content://saf/m2_old", "", "m2.m4a", sizeBytes = 2_000L, hash = "h_m2")
        val renamed = seedMedia(3L, "content://saf/r3_old", "Jazz", "r3.mp3", sizeBytes = 3_000L, hash = "h_r3")
        seedMedia(4L, "content://saf/gone4", "Rock", "gone4.mp4", mediaType = MediaType.VIDEO, sizeBytes = 4_000L, hash = "h_g4")

        val movedNewUri = "content://saf/m2_new"
        val renamedNewUri = "content://saf/r3_new"
        val brandNewUri = "content://saf/new5"

        storage.setRootFiles(
            primaryRootUri,
            listOf(
                SafFileEntry(unchanged.documentUri, unchanged.relativePath, unchanged.fileName, unchanged.fileSizeBytes, MediaType.AUDIO),
                SafFileEntry(movedNewUri, "Favorites/Roadtrip", "m2.m4a", moved.fileSizeBytes, MediaType.AUDIO),
                SafFileEntry(renamedNewUri, "Jazz", "Renamed Track.mp3", renamed.fileSizeBytes, MediaType.AUDIO),
                SafFileEntry(brandNewUri, "Podcasts", "episode_99.opus", 5_000L, MediaType.AUDIO)
            )
        )
        storage.hashesByUri[movedNewUri] = moved.partialHashHex
        storage.hashesByUri[renamedNewUri] = renamed.partialHashHex
        storage.hashesByUri[brandNewUri] = "h_new5"

        val report = (useCase() as AppResult.Success).data

        assertEquals(4, report.scannedFilesCount)
        assertEquals(1, report.unchangedCount)
        assertEquals(2, report.healedCount)
        assertEquals(1, report.newlyImportedCount)
        assertEquals(1, report.missingCount)
        assertEquals(listOf(4L), report.missingMediaIds)
        assertTrue(report.durationMs >= 0L)

        // Fast-path skipped hashing u1: only 3 unknown files hashed
        assertEquals(3, storage.hashCallCount)

        // IDs 1, 2, 3 preserved; ID 4 marked missing; new item added
        assertEquals("Pop", repository.getMediaById(1L)?.relativePath)
        assertEquals("Favorites/Roadtrip", repository.getMediaById(2L)?.relativePath)
        assertEquals(movedNewUri, repository.getMediaById(2L)?.documentUri)
        assertEquals("Renamed Track.mp3", repository.getMediaById(3L)?.fileName)
        assertTrue(repository.getMediaById(4L)?.isMissing == true)
        assertNotNull(repository.getMediaByDocumentUri(brandNewUri))
    }

    @Test
    fun `duplicate files with identical fingerprint both heal without losing either mediaId`() = runTest {
        seedMedia(101L, "content://saf/a/dup.mp3", "A", "dup.mp3", sizeBytes = 7_777L, hash = "same_hash")
        seedMedia(102L, "content://saf/b/dup.mp3", "B", "dup.mp3", sizeBytes = 7_777L, hash = "same_hash")

        val newUri1 = "content://saf/c/dup1.mp3"
        val newUri2 = "content://saf/d/dup2.mp3"
        storage.setRootFiles(
            primaryRootUri,
            listOf(
                SafFileEntry(newUri1, "C", "dup1.mp3", 7_777L, MediaType.AUDIO),
                SafFileEntry(newUri2, "D", "dup2.mp3", 7_777L, MediaType.AUDIO)
            )
        )
        storage.hashesByUri[newUri1] = "same_hash"
        storage.hashesByUri[newUri2] = "same_hash"

        val report = (useCase() as AppResult.Success).data

        assertEquals(2, report.healedCount)
        assertEquals(0, report.newlyImportedCount)
        assertEquals(0, report.missingCount)
        assertEquals(newUri1, repository.getMediaById(101L)?.documentUri)
        assertEquals(newUri2, repository.getMediaById(102L)?.documentUri)
    }

    @Test
    fun `cross-swapped filenames between two files preserve both mediaIds without UNIQUE URI conflict`() = runTest {
        seedMedia(201L, "content://saf/slotA.mp3", "", "slotA.mp3", sizeBytes = 10_000L, hash = "hash_song_A")
        seedMedia(202L, "content://saf/slotB.mp3", "", "slotB.mp3", sizeBytes = 20_000L, hash = "hash_song_B")

        // Outside the app, user swapped the files at slotA and slotB
        storage.setRootFiles(
            primaryRootUri,
            listOf(
                SafFileEntry("content://saf/slotA.mp3", "", "slotA.mp3", 20_000L, MediaType.AUDIO),
                SafFileEntry("content://saf/slotB.mp3", "", "slotB.mp3", 10_000L, MediaType.AUDIO)
            )
        )
        storage.hashesByUri["content://saf/slotA.mp3"] = "hash_song_B"
        storage.hashesByUri["content://saf/slotB.mp3"] = "hash_song_A"

        val report = (useCase() as AppResult.Success).data

        assertEquals(2, report.healedCount)
        assertEquals(0, report.newlyImportedCount)
        assertEquals(0, report.missingCount)
        assertEquals("content://saf/slotB.mp3", repository.getMediaById(201L)?.documentUri)
        assertEquals("content://saf/slotA.mp3", repository.getMediaById(202L)?.documentUri)
    }

    @Test
    fun `root scan permission failure aborts safely without marking library items as missing`() = runTest {
        seedMedia(301L, "content://saf/safe.m4a", "", "safe.m4a", sizeBytes = 5_000L, hash = "hash_safe")
        storage.listErrorsByRoot[primaryRootUri] = DomainError.PermissionDenied("SAF permission revoked")

        val result = useCase()

        assertTrue(result is AppResult.Failure)
        assertTrue((result as AppResult.Failure).error is DomainError.PermissionDenied)
        assertFalse(
            "Existing items must NOT be marked missing when root scan fails",
            repository.getMediaById(301L)!!.isMissing
        )
    }

    @Test
    fun `empty monitored roots returns zeroed report without modifying database`() = runTest {
        repository.clearRoots()
        seedMedia(401L, "content://saf/existing.m4a", "", "existing.m4a", sizeBytes = 1_234L, hash = "h401")

        val report = (useCase() as AppResult.Success).data

        assertEquals(0, report.scannedFilesCount)
        assertEquals(0, report.missingCount)
        assertFalse(repository.getMediaById(401L)!!.isMissing)
    }

    @Test
    fun `deduplicates overlapping monitored roots by documentUri`() = runTest {
        val secondaryRootUri = "content://saf/tree/primary%3ATuneVault%2FRock"
        repository.seedRoot(
            MonitoredRoot(
                id = 2L,
                treeUri = secondaryRootUri,
                displayName = "Rock",
                isPrimaryRoot = false
            )
        )

        val sharedEntry = SafFileEntry(
            documentUri = "content://saf/doc/shared.m4a",
            relativePath = "Rock",
            fileName = "shared.m4a",
            fileSizeBytes = 3_333L,
            mediaType = MediaType.AUDIO
        )
        storage.setRootFiles(primaryRootUri, listOf(sharedEntry))
        storage.setRootFiles(secondaryRootUri, listOf(sharedEntry))
        storage.hashesByUri[sharedEntry.documentUri] = "hash_shared"

        val report = (useCase() as AppResult.Success).data

        assertEquals(1, report.scannedFilesCount)
        assertEquals(1, report.newlyImportedCount)
        assertEquals(1, repository.getAllMediaSnapshot(includeMissing = true).size)
    }

    private fun seedMedia(
        id: Long,
        uri: String,
        relativePath: String,
        fileName: String,
        title: String = SupportedMediaFormats.defaultTitleFromFileName(fileName),
        mediaType: MediaType = MediaType.AUDIO,
        sizeBytes: Long,
        hash: String,
        sourceYoutubeId: String? = null,
        rawDescription: String? = null,
        lastPlayedPositionMs: Long = 0L,
        chapterCount: Int = 0,
        isMissing: Boolean = false
    ): MediaItem {
        val item = MediaItem(
            id = id,
            documentUri = uri,
            relativePath = relativePath,
            fileName = fileName,
            title = title,
            mediaType = mediaType,
            durationMs = 180_000L,
            fileSizeBytes = sizeBytes,
            partialHashHex = hash,
            sourceYoutubeId = sourceYoutubeId,
            rawDescription = rawDescription,
            lastPlayedPositionMs = lastPlayedPositionMs,
            chapterCount = chapterCount,
            isMissing = isMissing,
            createdAtEpochMs = 1_600_000_000_000L
        )
        repository.seedMedia(item)
        return item
    }

    private class FakeStorageGateway : StorageGateway {
        private val filesByRoot = linkedMapOf<String, List<SafFileEntry>>()
        val listErrorsByRoot = linkedMapOf<String, DomainError>()
        val hashesByUri = linkedMapOf<String, String>()
        val metadataByUri = linkedMapOf<String, AppResult<LocalMediaMetadata, DomainError>>()

        var hashCallCount: Int = 0
            private set
        var metadataCallCount: Int = 0
            private set

        fun setRootFiles(treeUri: String, entries: List<SafFileEntry>) {
            filesByRoot[treeUri] = entries
        }

        override suspend fun persistTreePermission(treeUri: String): AppResult<MonitoredRoot, DomainError> =
            AppResult.Success(MonitoredRoot(treeUri = treeUri, displayName = "Root", isPrimaryRoot = true))

        override suspend fun listSubfolders(treeUri: String): AppResult<List<String>, DomainError> =
            AppResult.Success(emptyList())

        override suspend fun createSubfolder(treeUri: String, relativePath: String): AppResult<String, DomainError> =
            AppResult.Success(SupportedMediaFormats.normalizeRelativePath(relativePath))

        override suspend fun inspectSubfolder(treeUri: String, relativePath: String): AppResult<SubfolderInspection, DomainError> =
            AppResult.Success(SubfolderInspection(relativePath, 0, 0, 0, 0))

        override suspend fun renameSubfolder(treeUri: String, oldRelativePath: String, newFolderName: String): AppResult<String, DomainError> =
            AppResult.Success(newFolderName)

        override suspend fun deleteSubfolder(treeUri: String, relativePath: String, moveContentsToParent: Boolean): AppResult<Unit, DomainError> =
            AppResult.Success(Unit)

        override suspend fun listSupportedFiles(treeUri: String): AppResult<List<SafFileEntry>, DomainError> {
            listErrorsByRoot[treeUri]?.let { return AppResult.Failure(it) }
            return AppResult.Success(filesByRoot[treeUri].orEmpty())
        }

        override suspend fun copyLocalFileToSaf(
            localFilePath: String,
            treeUri: String,
            relativePath: String,
            targetFileName: String,
            mimeType: String
        ): AppResult<SafFileEntry, DomainError> =
            AppResult.Failure(DomainError.Unexpected("Not used in scanner tests"))

        override suspend fun copySafFileToLocal(
            documentUri: String,
            localDestPath: String
        ): AppResult<String, DomainError> =
            AppResult.Failure(DomainError.Unexpected("Not used in scanner tests"))

        override suspend fun deleteDocument(documentUri: String): AppResult<Unit, DomainError> =
            AppResult.Success(Unit)

        override suspend fun computeFastContentHash(
            documentUri: String,
            fileSizeBytes: Long
        ): AppResult<String, DomainError> {
            hashCallCount++
            val hash = hashesByUri[documentUri]
                ?: return AppResult.Failure(DomainError.NotFound("Missing fake hash for $documentUri"))
            return AppResult.Success(hash)
        }

        override suspend fun extractLocalMetadata(
            documentUri: String
        ): AppResult<LocalMediaMetadata, DomainError> {
            metadataCallCount++
            return metadataByUri[documentUri] ?: AppResult.Success(
                LocalMediaMetadata(
                    title = null,
                    artist = null,
                    album = null,
                    trackNumber = null,
                    durationMs = 0L
                )
            )
        }
    }

    /**
     * In-memory fake enforcing the exact UNIQUE(documentUri) constraint of Room's `media_items` table.
     */
    private class InMemoryMediaRepository : MediaRepository {
        private val itemsById = linkedMapOf<Long, MediaItem>()
        private val roots = mutableListOf<MonitoredRoot>()
        private var nextId = 1_000L

        fun seedMedia(item: MediaItem) {
            enforceUniqueUri(item.id, item.documentUri)
            itemsById[item.id] = item
            if (item.id >= nextId) nextId = item.id + 1L
        }

        fun seedRoot(root: MonitoredRoot) {
            roots += root
        }

        fun clearRoots() {
            roots.clear()
        }

        private fun enforceUniqueUri(targetId: Long, uri: String) {
            val conflict = itemsById.values.firstOrNull { it.documentUri == uri && it.id != targetId }
            if (conflict != null) {
                throw IllegalStateException(
                    "UNIQUE constraint failed on media_items.documentUri='$uri' (existing id=${conflict.id}, target id=$targetId)"
                )
            }
        }

        override fun observeAllMedia(mediaTypeFilter: MediaType?, includeMissing: Boolean): Flow<List<MediaItem>> =
            flowOf(itemsById.values.toList())

        override fun observeMediaByFolder(
            relativePath: String,
            includeSubfolders: Boolean,
            mediaTypeFilter: MediaType?
        ): Flow<List<MediaItem>> = flowOf(emptyList())

        override fun observeMediaById(mediaId: Long): Flow<MediaItem?> = flowOf(itemsById[mediaId])

        override fun searchMedia(query: String, mediaTypeFilter: MediaType?): Flow<List<MediaItem>> =
            flowOf(emptyList())

        override fun observeDistinctFolderPaths(): Flow<List<String>> = flowOf(emptyList())

        override fun observeMonitoredRoots(): Flow<List<MonitoredRoot>> = flowOf(roots.toList())

        override suspend fun getMediaById(mediaId: Long): MediaItem? = itemsById[mediaId]

        override suspend fun getMediaByDocumentUri(documentUri: String): MediaItem? =
            itemsById.values.firstOrNull { it.documentUri == documentUri }

        override suspend fun getAllMediaSnapshot(includeMissing: Boolean): List<MediaItem> =
            itemsById.values.filter { includeMissing || !it.isMissing }

        override suspend fun getMediaForScope(scope: PlayScope): List<MediaItem> = emptyList()

        override suspend fun upsertMedia(item: MediaItem): Long {
            val resolvedId = when {
                item.id > 0L -> item.id
                else -> getMediaByDocumentUri(item.documentUri)?.id ?: nextId++
            }
            enforceUniqueUri(resolvedId, item.documentUri)
            itemsById[resolvedId] = item.copy(
                id = resolvedId,
                relativePath = SupportedMediaFormats.normalizeRelativePath(item.relativePath)
            )
            return resolvedId
        }

        override suspend fun upsertAllMedia(items: List<MediaItem>): List<Long> =
            items.map { upsertMedia(it) }

        override suspend fun updateMediaLocation(
            mediaId: Long,
            documentUri: String,
            relativePath: String,
            fileName: String,
            isMissing: Boolean
        ) {
            val current = itemsById[mediaId] ?: error("Media item $mediaId not found")
            enforceUniqueUri(mediaId, documentUri)
            itemsById[mediaId] = current.copy(
                documentUri = documentUri,
                relativePath = SupportedMediaFormats.normalizeRelativePath(relativePath),
                fileName = fileName,
                isMissing = isMissing
            )
        }

        override suspend fun updateRelativePathPrefix(oldPrefix: String, newPrefix: String): Int = 0

        override suspend fun markMissing(mediaIds: List<Long>, isMissing: Boolean) {
            for (id in mediaIds) {
                val current = itemsById[id] ?: continue
                itemsById[id] = current.copy(isMissing = isMissing)
            }
        }

        override suspend fun updateLastPlayedPosition(mediaId: Long, positionMs: Long) = Unit

        override suspend fun updateRawDescription(mediaId: Long, rawDescription: String?) = Unit

        override fun observeMissingAudioQualityCount(): Flow<Int> =
            flowOf(itemsById.values.count { !it.isMissing && it.audioCodec == null && it.audioBitrateKbps == null })

        override suspend fun getItemsMissingAudioQuality(limit: Int): List<MediaItem> =
            itemsById.values
                .filter { !it.isMissing && it.audioCodec == null && it.audioBitrateKbps == null }
                .sortedWith(compareByDescending<MediaItem> { it.createdAtEpochMs }.thenByDescending { it.id })
                .take(limit.coerceAtLeast(0))

        override suspend fun updateAudioQuality(
            mediaId: Long,
            audioCodec: String?,
            audioBitrateKbps: Int?
        ) {
            val current = itemsById[mediaId] ?: return
            itemsById[mediaId] = current.copy(
                audioCodec = audioCodec,
                audioBitrateKbps = audioBitrateKbps
            )
        }

        override suspend fun deleteMediaById(mediaId: Long) {
            itemsById.remove(mediaId)
        }

        override suspend fun deleteMediaByFolderPrefix(relativePathPrefix: String): Int = 0

        override suspend fun deleteMissingMedia(): Int = 0

        override suspend fun getMonitoredRootsSnapshot(): List<MonitoredRoot> = roots.toList()

        override suspend fun upsertMonitoredRoot(root: MonitoredRoot): Long = root.id

        override suspend fun deleteMonitoredRoot(rootId: Long) {
            roots.removeAll { it.id == rootId }
        }

        override suspend fun setPrimaryRoot(rootId: Long) = Unit
    }

    private object UnconfinedDispatcherProvider : DispatcherProvider {
        override val main: CoroutineDispatcher = Dispatchers.Unconfined
        override val io: CoroutineDispatcher = Dispatchers.Unconfined
        override val default: CoroutineDispatcher = Dispatchers.Unconfined
        override val unconfined: CoroutineDispatcher = Dispatchers.Unconfined
    }
}
