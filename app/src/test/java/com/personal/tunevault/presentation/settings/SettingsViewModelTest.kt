package com.personal.tunevault.presentation.settings

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.AudioFormat
import com.personal.tunevault.domain.model.DiagnosticCategory
import com.personal.tunevault.domain.model.DiagnosticLogEntry
import com.personal.tunevault.domain.model.DiagnosticSeverity
import com.personal.tunevault.domain.model.DownloadProgress
import com.personal.tunevault.domain.model.DownloadRequest
import com.personal.tunevault.domain.model.ExtractorUpdateStatus
import com.personal.tunevault.domain.model.LocalMediaMetadata
import com.personal.tunevault.domain.model.MonitoredRoot
import com.personal.tunevault.domain.model.ReconciliationReport
import com.personal.tunevault.domain.model.SafFileEntry
import com.personal.tunevault.domain.model.SubfolderInspection
import com.personal.tunevault.domain.model.UserPreferences
import com.personal.tunevault.domain.model.VideoComment
import com.personal.tunevault.domain.model.VideoInfo
import com.personal.tunevault.domain.model.VideoQuality
import com.personal.tunevault.domain.repository.DiagnosticLogRepository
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
            videoExtractorGateway = extractor,
            diagnosticLogRepository = FakeSettingsDiagnosticLogRepository()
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
            videoExtractorGateway = extractor,
            diagnosticLogRepository = FakeSettingsDiagnosticLogRepository()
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
            videoExtractorGateway = extractor,
            diagnosticLogRepository = FakeSettingsDiagnosticLogRepository()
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

    @Test
    fun `diagnostic logs support category filters report formatting detail dialog and clearing`() = runTest {
        val prefsRepo = InMemoryPreferencesRepository(
            UserPreferences(primaryRootUri = "content://tree/Main", ytDlpVersion = "2026.03.21")
        )
        val mediaRepo = InMemoryRootsMediaRepository()
        val extractor = FakeVideoExtractorGateway(initialVersion = "2026.03.21")
        val logRepo = FakeSettingsDiagnosticLogRepository(
            initial = listOf(
                DiagnosticLogEntry(
                    id = 1L,
                    timestampEpochMs = 4_000L,
                    severity = DiagnosticSeverity.ERROR,
                    category = DiagnosticCategory.DOWNLOAD_EXTRACTOR,
                    operation = "download(VIDEO)",
                    summaryMessage = "HTTP 403",
                    technicalDetails = "ERROR: HTTP Error 403"
                ),
                DiagnosticLogEntry(
                    id = 2L,
                    timestampEpochMs = 3_000L,
                    severity = DiagnosticSeverity.WARNING,
                    category = DiagnosticCategory.FFMPEG_PROCESSING,
                    operation = "applyAudioMetadataLossless",
                    summaryMessage = "Fallback original",
                    technicalDetails = "ffmpeg warning"
                ),
                DiagnosticLogEntry(
                    id = 3L,
                    timestampEpochMs = 2_000L,
                    severity = DiagnosticSeverity.ERROR,
                    category = DiagnosticCategory.LIBRARY_SCAN,
                    operation = "scanAndReconcile",
                    summaryMessage = "SAF denied",
                    technicalDetails = "SecurityException"
                ),
                DiagnosticLogEntry(
                    id = 4L,
                    timestampEpochMs = 1_000L,
                    severity = DiagnosticSeverity.ERROR,
                    category = DiagnosticCategory.MUSICBRAINZ,
                    operation = "searchReleases",
                    summaryMessage = "HTTP 503",
                    technicalDetails = "X-RateLimit-Zone=per-ip"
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
            videoExtractorGateway = extractor,
            diagnosticLogRepository = logRepo
        )
        advanceUntilIdle()

        assertEquals(4, viewModel.uiState.value.diagnosticLogs.size)
        assertEquals(3, viewModel.uiState.value.diagnosticErrorCount)
        assertEquals(1, viewModel.uiState.value.diagnosticWarningCount)

        viewModel.onSelectDiagnosticFilter(DiagnosticFilter.YOUTUBE_DOWNLOADS)
        assertEquals(listOf(1L), viewModel.uiState.value.filteredDiagnosticLogs.map { it.id })

        viewModel.onSelectDiagnosticFilter(DiagnosticFilter.FFMPEG_STUDIO)
        assertEquals(listOf(2L), viewModel.uiState.value.filteredDiagnosticLogs.map { it.id })

        viewModel.onSelectDiagnosticFilter(DiagnosticFilter.SAF_STORAGE)
        assertEquals(listOf(3L), viewModel.uiState.value.filteredDiagnosticLogs.map { it.id })

        viewModel.onSelectDiagnosticFilter(DiagnosticFilter.MUSICBRAINZ)
        assertEquals(listOf(4L), viewModel.uiState.value.filteredDiagnosticLogs.map { it.id })

        val report = viewModel.formatDiagnosticReport(appVersion = "0.1.0", sdkInt = 35)
        assertTrue(report.contains("0.1.0"))
        assertTrue(report.contains("API 35"))
        assertTrue(report.contains("2026.03.21"))
        assertTrue(report.contains("X-RateLimit-Zone=per-ip"))
        assertTrue(!report.contains("HTTP Error 403"))

        val entry = viewModel.uiState.value.filteredDiagnosticLogs.single()
        viewModel.onOpenDiagnosticDetail(entry)
        assertEquals(entry, viewModel.uiState.value.selectedDiagnosticEntry)
        viewModel.onDismissDiagnosticDetail()
        assertNull(viewModel.uiState.value.selectedDiagnosticEntry)

        viewModel.onOpenDiagnosticDetail(entry)
        viewModel.onClearDiagnosticLogs()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.diagnosticLogs.isEmpty())
        assertNull(viewModel.uiState.value.selectedDiagnosticEntry)
        assertEquals("Histórico de diagnóstico limpo.", viewModel.uiState.value.diagnosticInfoMessage)
    }
}

private class FakeSettingsDiagnosticLogRepository(
    initial: List<DiagnosticLogEntry> = emptyList()
) : DiagnosticLogRepository {
    private val logs = kotlinx.coroutines.flow.MutableStateFlow(initial)

    override fun observeLogs(category: DiagnosticCategory?): Flow<List<DiagnosticLogEntry>> =
        logs

    override suspend fun getLatestForTask(taskId: String): DiagnosticLogEntry? =
        logs.value.firstOrNull { it.taskId == taskId }

    override suspend fun getLogsForBatch(batchId: String): List<DiagnosticLogEntry> =
        logs.value.filter { it.batchId == batchId }

    override suspend fun getAllSnapshot(): List<DiagnosticLogEntry> = logs.value

    override suspend fun clearAll() {
        logs.value = emptyList()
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
