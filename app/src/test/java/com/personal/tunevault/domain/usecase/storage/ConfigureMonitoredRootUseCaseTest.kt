package com.personal.tunevault.domain.usecase.storage

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.AudioFormat
import com.personal.tunevault.domain.model.LocalMediaMetadata
import com.personal.tunevault.domain.model.MediaItem
import com.personal.tunevault.domain.model.MediaType
import com.personal.tunevault.domain.model.MonitoredRoot
import com.personal.tunevault.domain.model.PlayScope
import com.personal.tunevault.domain.model.SafFileEntry
import com.personal.tunevault.domain.model.SubfolderInspection
import com.personal.tunevault.domain.model.UserPreferences
import com.personal.tunevault.domain.model.VideoQuality
import com.personal.tunevault.domain.repository.MediaRepository
import com.personal.tunevault.domain.repository.PreferencesRepository
import com.personal.tunevault.domain.service.StorageGateway
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigureMonitoredRootUseCaseTest {

    @Test
    fun `setPrimaryRoot persists permission sets sole primary and updates preferences`() = runTest {
        val storage = FakeStorageGateway()
        val mediaRepo = InMemoryRootsMediaRepository()
        val prefsRepo = InMemoryPreferencesRepository()
        val useCase = ConfigureMonitoredRootUseCase(storage, mediaRepo, prefsRepo)

        val first = useCase.setPrimaryRoot("content://tree/music")
        assertTrue(first is AppResult.Success)
        val second = useCase.setPrimaryRoot("content://tree/vault")
        assertTrue(second is AppResult.Success)

        val roots = mediaRepo.getMonitoredRootsSnapshot()
        assertEquals(2, roots.size)
        assertFalse(roots.first { it.treeUri == "content://tree/music" }.isPrimaryRoot)
        assertTrue(roots.first { it.treeUri == "content://tree/vault" }.isPrimaryRoot)
        assertEquals("content://tree/vault", prefsRepo.getPreferences().primaryRootUri)
        assertFalse(prefsRepo.getPreferences().onboardingCompleted)
    }

    @Test
    fun `addExtraRoot does not overwrite primary root and preserves flag on duplicate`() = runTest {
        val storage = FakeStorageGateway()
        val mediaRepo = InMemoryRootsMediaRepository()
        val prefsRepo = InMemoryPreferencesRepository()
        val useCase = ConfigureMonitoredRootUseCase(storage, mediaRepo, prefsRepo)

        val primary = (useCase.setPrimaryRoot("content://tree/main") as AppResult.Success).data
        val extra = (useCase.addExtraRoot("content://tree/podcasts") as AppResult.Success).data
        val reAddedPrimary = (useCase.addExtraRoot("content://tree/main") as AppResult.Success).data

        assertTrue(primary.isPrimaryRoot)
        assertFalse(extra.isPrimaryRoot)
        assertTrue(reAddedPrimary.isPrimaryRoot)
        assertEquals("content://tree/main", prefsRepo.getPreferences().primaryRootUri)
        assertEquals(2, mediaRepo.getMonitoredRootsSnapshot().size)
    }

    @Test
    fun `removeMonitoredRoot blocks deleting the only root`() = runTest {
        val storage = FakeStorageGateway()
        val mediaRepo = InMemoryRootsMediaRepository()
        val prefsRepo = InMemoryPreferencesRepository()
        val useCase = ConfigureMonitoredRootUseCase(storage, mediaRepo, prefsRepo)

        val primary = (useCase.setPrimaryRoot("content://tree/only") as AppResult.Success).data
        val removal = useCase.removeMonitoredRoot(primary.id)

        assertTrue(removal is AppResult.Failure)
        assertTrue((removal as AppResult.Failure).error is DomainError.InvalidInput)
        assertEquals(1, mediaRepo.getMonitoredRootsSnapshot().size)
    }

    @Test
    fun `removeMonitoredRoot promotes replacement when removing primary root`() = runTest {
        val storage = FakeStorageGateway()
        val mediaRepo = InMemoryRootsMediaRepository()
        val prefsRepo = InMemoryPreferencesRepository()
        val useCase = ConfigureMonitoredRootUseCase(storage, mediaRepo, prefsRepo)

        val primary = (useCase.setPrimaryRoot("content://tree/first") as AppResult.Success).data
        val extra = (useCase.addExtraRoot("content://tree/second") as AppResult.Success).data

        val removal = useCase.removeMonitoredRoot(primary.id)
        assertTrue(removal is AppResult.Success)

        val remaining = mediaRepo.getMonitoredRootsSnapshot()
        assertEquals(1, remaining.size)
        assertEquals(extra.id, remaining.first().id)
        assertTrue(remaining.first().isPrimaryRoot)
        assertEquals("content://tree/second", prefsRepo.getPreferences().primaryRootUri)
    }

    @Test
    fun `setPrimaryRoot propagates storage permission failure`() = runTest {
        val storage = FakeStorageGateway(failPersist = true)
        val mediaRepo = InMemoryRootsMediaRepository()
        val prefsRepo = InMemoryPreferencesRepository()
        val useCase = ConfigureMonitoredRootUseCase(storage, mediaRepo, prefsRepo)

        val result = useCase.setPrimaryRoot("content://tree/denied")
        assertTrue(result is AppResult.Failure)
        assertTrue((result as AppResult.Failure).error is DomainError.PermissionDenied)
        assertTrue(mediaRepo.getMonitoredRootsSnapshot().isEmpty())
    }
}

private class FakeStorageGateway(
    private val failPersist: Boolean = false
) : StorageGateway {
    override suspend fun persistTreePermission(treeUri: String): AppResult<MonitoredRoot, DomainError> {
        if (failPersist) {
            return AppResult.Failure(DomainError.PermissionDenied("Permissão negada."))
        }
        val name = treeUri.substringAfterLast('/').ifBlank { "Pasta" }
        return AppResult.Success(
            MonitoredRoot(
                treeUri = treeUri,
                displayName = name,
                isPrimaryRoot = false
            )
        )
    }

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
    ): AppResult<SafFileEntry, DomainError> = error("Not used")

    override suspend fun copySafFileToLocal(
        documentUri: String,
        localDestPath: String
    ): AppResult<String, DomainError> = error("Not used")

    override suspend fun deleteDocument(documentUri: String): AppResult<Unit, DomainError> =
        AppResult.Success(Unit)

    override suspend fun computeFastContentHash(
        documentUri: String,
        fileSizeBytes: Long
    ): AppResult<String, DomainError> = error("Not used")

    override suspend fun extractLocalMetadata(documentUri: String): AppResult<LocalMediaMetadata, DomainError> =
        error("Not used")
}

internal class InMemoryRootsMediaRepository : MediaRepository {
    private var nextId = 1L
    private val roots = MutableStateFlow<List<MonitoredRoot>>(emptyList())

    override fun observeAllMedia(mediaTypeFilter: MediaType?, includeMissing: Boolean): Flow<List<MediaItem>> =
        emptyFlow()

    override fun observeMediaByFolder(
        relativePath: String,
        includeSubfolders: Boolean,
        mediaTypeFilter: MediaType?
    ): Flow<List<MediaItem>> = emptyFlow()

    override fun observeMediaById(mediaId: Long): Flow<MediaItem?> = emptyFlow()

    override fun searchMedia(query: String, mediaTypeFilter: MediaType?): Flow<List<MediaItem>> = emptyFlow()

    override fun observeDistinctFolderPaths(): Flow<List<String>> = emptyFlow()

    override fun observeMonitoredRoots(): Flow<List<MonitoredRoot>> =
        roots.map { list -> list.sortedByDescending { it.isPrimaryRoot } }

    override suspend fun getMediaById(mediaId: Long): MediaItem? = null

    override suspend fun getMediaByDocumentUri(documentUri: String): MediaItem? = null

    override suspend fun getAllMediaSnapshot(includeMissing: Boolean): List<MediaItem> = emptyList()

    override suspend fun getMediaForScope(scope: PlayScope): List<MediaItem> = emptyList()

    override suspend fun upsertMedia(item: MediaItem): Long = 0L

    override suspend fun upsertAllMedia(items: List<MediaItem>): List<Long> = emptyList()

    override suspend fun updateMediaLocation(
        mediaId: Long,
        documentUri: String,
        relativePath: String,
        fileName: String,
        isMissing: Boolean
    ) = Unit

    override suspend fun updateRelativePathPrefix(oldPrefix: String, newPrefix: String): Int = 0

    override suspend fun markMissing(mediaIds: List<Long>, isMissing: Boolean) = Unit

    override suspend fun updateLastPlayedPosition(mediaId: Long, positionMs: Long) = Unit

    override suspend fun updateRawDescription(mediaId: Long, rawDescription: String?) = Unit

    override suspend fun deleteMediaById(mediaId: Long) = Unit

    override suspend fun deleteMediaByFolderPrefix(relativePathPrefix: String): Int = 0

    override suspend fun deleteMissingMedia(): Int = 0

    override suspend fun getMonitoredRootsSnapshot(): List<MonitoredRoot> = roots.value

    override suspend fun upsertMonitoredRoot(root: MonitoredRoot): Long {
        val current = roots.value.toMutableList()
        val existingIndex = current.indexOfFirst {
            (root.id > 0L && it.id == root.id) || it.treeUri == root.treeUri
        }
        return if (existingIndex >= 0) {
            val id = current[existingIndex].id
            current[existingIndex] = root.copy(id = id)
            roots.value = current
            id
        } else {
            val id = nextId++
            current.add(root.copy(id = id))
            roots.value = current
            id
        }
    }

    override suspend fun deleteMonitoredRoot(rootId: Long) {
        roots.value = roots.value.filterNot { it.id == rootId }
    }

    override suspend fun setPrimaryRoot(rootId: Long) {
        roots.value = roots.value.map { it.copy(isPrimaryRoot = it.id == rootId) }
    }
}

internal class InMemoryPreferencesRepository(
    initial: UserPreferences = UserPreferences()
) : PreferencesRepository {
    private val state = MutableStateFlow(initial)

    override fun observePreferences(): Flow<UserPreferences> = state

    override suspend fun getPreferences(): UserPreferences = state.value

    override suspend fun setDefaultVideoQuality(quality: VideoQuality) {
        state.value = state.value.copy(defaultVideoQuality = quality)
    }

    override suspend fun setDefaultAudioFormat(format: AudioFormat) {
        state.value = state.value.copy(defaultAudioFormat = format)
    }

    override suspend fun setOnboardingCompleted(completed: Boolean) {
        state.value = state.value.copy(onboardingCompleted = completed)
    }

    override suspend fun setPrimaryRootUri(treeUri: String?) {
        state.value = state.value.copy(primaryRootUri = treeUri)
    }

    override suspend fun setYtDlpVersion(version: String?) {
        state.value = state.value.copy(ytDlpVersion = version)
    }
}
