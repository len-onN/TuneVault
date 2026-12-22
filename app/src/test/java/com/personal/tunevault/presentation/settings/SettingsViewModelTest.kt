package com.personal.tunevault.presentation.settings

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.AudioFormat
import com.personal.tunevault.domain.model.DownloadProgress
import com.personal.tunevault.domain.model.DownloadRequest
import com.personal.tunevault.domain.model.ExtractorUpdateStatus
import com.personal.tunevault.domain.model.LocalMediaMetadata
import com.personal.tunevault.domain.model.MonitoredRoot
import com.personal.tunevault.domain.model.ReconciliationReport
import com.personal.tunevault.domain.model.SafFileEntry
import com.personal.tunevault.domain.model.SubfolderInspection
import com.personal.tunevault.domain.model.VideoComment
import com.personal.tunevault.domain.model.VideoInfo
import com.personal.tunevault.domain.model.VideoQuality
import com.personal.tunevault.domain.service.LibraryScannerGateway
import com.personal.tunevault.domain.service.StorageGateway
import com.personal.tunevault.domain.service.VideoExtractorGateway
import com.personal.tunevault.domain.usecase.ReconcileLibraryUseCase
import com.personal.tunevault.domain.usecase.download.UpdateExtractorUseCase
import com.personal.tunevault.domain.usecase.storage.ConfigureMonitoredRootUseCase
import com.personal.tunevault.domain.usecase.storage.InMemoryPreferencesRepository
import com.personal.tunevault.domain.usecase.storage.InMemoryRootsMediaRepository
import com.personal.tunevault.testing.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun `reconcile action populates detailed report and preferences update reactively`() = runTest {
        val prefsRepo = InMemoryPreferencesRepository()
        val mediaRepo = InMemoryRootsMediaRepository()
        val extractor = FakeVideoExtractorGateway(initialVersion = "2026.01.01")
        val report = ReconciliationReport(
            scannedFilesCount = 12,
            unchangedCount = 4,
            newlyImportedCount = 3,
            healedCount = 5,
            missingCount = 0,
            durationMs = 240L
        )

        val viewModel = SettingsViewModel(
            preferencesRepository = prefsRepo,
            mediaRepository = mediaRepo,
            configureMonitoredRootUseCase = ConfigureMonitoredRootUseCase(
                storageGateway = FakeSettingsStorageGateway(),
                mediaRepository = mediaRepo,
                preferencesRepository = prefsRepo
            ),
            reconcileLibraryUseCase = ReconcileLibraryUseCase(
                object : LibraryScannerGateway {
                    override suspend fun scanAndReconcile(): AppResult<ReconciliationReport, DomainError> =
                        AppResult.Success(report)
                }
            ),
            updateExtractorUseCase = UpdateExtractorUseCase(extractor, prefsRepo),
            videoExtractorGateway = extractor
        )
        advanceUntilIdle()

        assertEquals("2026.01.01", viewModel.uiState.value.ytDlpVersion)

        viewModel.onScanAndReconcile()
        advanceUntilIdle()
        assertEquals(report, viewModel.uiState.value.lastReconciliationReport)
        assertNull(viewModel.uiState.value.scanErrorMessage)

        viewModel.onSelectDefaultVideoQuality(VideoQuality.P1080)
        viewModel.onSelectDefaultAudioFormat(AudioFormat.OPUS)
        advanceUntilIdle()
        assertEquals(VideoQuality.P1080, viewModel.uiState.value.defaultVideoQuality)
        assertEquals(AudioFormat.OPUS, viewModel.uiState.value.defaultAudioFormat)
    }

    @Test
    fun `update extractor persists new version and surfaces status message`() = runTest {
        val prefsRepo = InMemoryPreferencesRepository()
        val mediaRepo = InMemoryRootsMediaRepository()
        val extractor = FakeVideoExtractorGateway(
            initialVersion = "2026.01.01",
            updateResult = AppResult.Success(
                ExtractorUpdateStatus(
                    updated = true,
                    version = "2026.03.10",
                    message = "yt-dlp atualizado para a versão 2026.03.10."
                )
            )
        )

        val viewModel = SettingsViewModel(
            preferencesRepository = prefsRepo,
            mediaRepository = mediaRepo,
            configureMonitoredRootUseCase = ConfigureMonitoredRootUseCase(
                storageGateway = FakeSettingsStorageGateway(),
                mediaRepository = mediaRepo,
                preferencesRepository = prefsRepo
            ),
            reconcileLibraryUseCase = ReconcileLibraryUseCase(
                object : LibraryScannerGateway {
                    override suspend fun scanAndReconcile(): AppResult<ReconciliationReport, DomainError> =
                        AppResult.Success(ReconciliationReport(0, 0, 0, 0, 0))
                }
            ),
            updateExtractorUseCase = UpdateExtractorUseCase(extractor, prefsRepo),
            videoExtractorGateway = extractor
        )
        advanceUntilIdle()

        viewModel.onUpdateExtractor()
        advanceUntilIdle()

        assertEquals("2026.03.10", viewModel.uiState.value.ytDlpVersion)
        assertEquals("2026.03.10", prefsRepo.getPreferences().ytDlpVersion)
        assertTrue(viewModel.uiState.value.extractorUpdateStatus?.updated == true)
        assertNull(viewModel.uiState.value.extractorErrorMessage)
    }

    @Test
    fun `managing roots supports adding extra promoting and blocks removing last root`() = runTest {
        val prefsRepo = InMemoryPreferencesRepository()
        val mediaRepo = InMemoryRootsMediaRepository()
        val extractor = FakeVideoExtractorGateway()

        val viewModel = SettingsViewModel(
            preferencesRepository = prefsRepo,
            mediaRepository = mediaRepo,
            configureMonitoredRootUseCase = ConfigureMonitoredRootUseCase(
                storageGateway = FakeSettingsStorageGateway(),
                mediaRepository = mediaRepo,
                preferencesRepository = prefsRepo
            ),
            reconcileLibraryUseCase = ReconcileLibraryUseCase(
                object : LibraryScannerGateway {
                    override suspend fun scanAndReconcile(): AppResult<ReconciliationReport, DomainError> =
                        AppResult.Success(ReconciliationReport(0, 0, 0, 0, 0))
                }
            ),
            updateExtractorUseCase = UpdateExtractorUseCase(extractor, prefsRepo),
            videoExtractorGateway = extractor
        )

        viewModel.onPrimaryRootPicked("content://tree/Main")
        advanceUntilIdle()
        val mainId = viewModel.uiState.value.primaryRoot!!.id

        viewModel.onRemoveMonitoredRoot(mainId)
        advanceUntilIdle()
        assertNotNull(viewModel.uiState.value.storageErrorMessage)
        assertEquals(1, viewModel.uiState.value.monitoredRoots.size)

        viewModel.onExtraRootPicked("content://tree/Extra")
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.extraRoots.size)
        val extraId = viewModel.uiState.value.extraRoots.first().id

        viewModel.onPromoteToPrimaryRoot(extraId)
        advanceUntilIdle()
        assertEquals(extraId, viewModel.uiState.value.primaryRoot?.id)
        assertEquals("content://tree/Extra", prefsRepo.getPreferences().primaryRootUri)
    }
}

private class FakeVideoExtractorGateway(
    private val initialVersion: String? = null,
    private val updateResult: AppResult<ExtractorUpdateStatus, DomainError> = AppResult.Success(
        ExtractorUpdateStatus(updated = false, version = initialVersion, message = "Atualizado")
    )
) : VideoExtractorGateway {
    override suspend fun ensureInitialized(): AppResult<Unit, DomainError> = AppResult.Success(Unit)

    override suspend fun fetchVideoInfo(url: String): AppResult<VideoInfo, DomainError> = error("Not used")

    override suspend fun fetchTopComments(url: String, maxComments: Int): AppResult<List<VideoComment>, DomainError> =
        AppResult.Success(emptyList())

    override fun download(request: DownloadRequest): Flow<DownloadProgress> = emptyFlow()

    override suspend fun cancelProcess(processId: String) = Unit

    override suspend fun updateExtractor(): AppResult<ExtractorUpdateStatus, DomainError> = updateResult

    override suspend fun getExtractorVersion(): String? = initialVersion
}

private class FakeSettingsStorageGateway : StorageGateway {
    override suspend fun persistTreePermission(treeUri: String): AppResult<MonitoredRoot, DomainError> =
        AppResult.Success(
            MonitoredRoot(
                treeUri = treeUri,
                displayName = treeUri.substringAfterLast('/'),
                isPrimaryRoot = false
            )
        )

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

    override suspend fun copySafFileToLocal(documentUri: String, localDestPath: String): AppResult<String, DomainError> =
        error("Not used")

    override suspend fun deleteDocument(documentUri: String): AppResult<Unit, DomainError> =
        AppResult.Success(Unit)

    override suspend fun computeFastContentHash(documentUri: String, fileSizeBytes: Long): AppResult<String, DomainError> =
        error("Not used")

    override suspend fun extractLocalMetadata(documentUri: String): AppResult<LocalMediaMetadata, DomainError> =
        error("Not used")
}
