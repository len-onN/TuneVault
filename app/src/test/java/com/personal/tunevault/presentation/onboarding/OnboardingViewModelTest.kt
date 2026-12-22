package com.personal.tunevault.presentation.onboarding

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.LocalMediaMetadata
import com.personal.tunevault.domain.model.MonitoredRoot
import com.personal.tunevault.domain.model.ReconciliationReport
import com.personal.tunevault.domain.model.SafFileEntry
import com.personal.tunevault.domain.model.SubfolderInspection
import com.personal.tunevault.domain.service.LibraryScannerGateway
import com.personal.tunevault.domain.service.StorageGateway
import com.personal.tunevault.domain.usecase.ReconcileLibraryUseCase
import com.personal.tunevault.domain.usecase.storage.ConfigureMonitoredRootUseCase
import com.personal.tunevault.domain.usecase.storage.InMemoryPreferencesRepository
import com.personal.tunevault.domain.usecase.storage.InMemoryRootsMediaRepository
import com.personal.tunevault.testing.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OnboardingViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun `selecting root persists it and enables finishing after optional notifications`() = runTest {
        val mediaRepo = InMemoryRootsMediaRepository()
        val prefsRepo = InMemoryPreferencesRepository()
        var scanCalls = 0
        val viewModel = OnboardingViewModel(
            configureMonitoredRootUseCase = ConfigureMonitoredRootUseCase(
                storageGateway = SimpleStorageGateway(),
                mediaRepository = mediaRepo,
                preferencesRepository = prefsRepo
            ),
            reconcileLibraryUseCase = ReconcileLibraryUseCase(
                object : LibraryScannerGateway {
                    override suspend fun scanAndReconcile(): AppResult<ReconciliationReport, DomainError> {
                        scanCalls++
                        return AppResult.Success(ReconciliationReport(0, 0, 0, 0, 0))
                    }
                }
            ),
            preferencesRepository = prefsRepo,
            mediaRepository = mediaRepo
        )
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.canFinish)

        viewModel.onFolderPicked("content://tree/TuneVault")
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.hasValidRoot)
        assertTrue(viewModel.uiState.value.canFinish)
        assertEquals("TuneVault", viewModel.uiState.value.selectedRootName)
        assertFalse(prefsRepo.getPreferences().onboardingCompleted)

        viewModel.syncNotificationEnvironment(requiresRuntimePermission = true, isGranted = false)
        viewModel.onSkipNotifications()
        assertTrue(viewModel.uiState.value.notificationPermissionSkipped)

        var completedCallback = false
        viewModel.onCompleteOnboarding { completedCallback = true }
        advanceUntilIdle()

        assertTrue(completedCallback)
        assertEquals(1, scanCalls)
        assertTrue(prefsRepo.getPreferences().onboardingCompleted)
    }

    @Test
    fun `folder permission failure surfaces error and keeps finish disabled`() = runTest {
        val mediaRepo = InMemoryRootsMediaRepository()
        val prefsRepo = InMemoryPreferencesRepository()
        val viewModel = OnboardingViewModel(
            configureMonitoredRootUseCase = ConfigureMonitoredRootUseCase(
                storageGateway = SimpleStorageGateway(fail = true),
                mediaRepository = mediaRepo,
                preferencesRepository = prefsRepo
            ),
            reconcileLibraryUseCase = ReconcileLibraryUseCase(
                object : LibraryScannerGateway {
                    override suspend fun scanAndReconcile(): AppResult<ReconciliationReport, DomainError> =
                        AppResult.Success(ReconciliationReport(0, 0, 0, 0, 0))
                }
            ),
            preferencesRepository = prefsRepo,
            mediaRepository = mediaRepo
        )

        viewModel.onFolderPicked("content://tree/blocked")
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.canFinish)
        assertNotNull(viewModel.uiState.value.errorMessage)

        viewModel.onDismissError()
        assertNull(viewModel.uiState.value.errorMessage)
    }
}

private class SimpleStorageGateway(private val fail: Boolean = false) : StorageGateway {
    override suspend fun persistTreePermission(treeUri: String): AppResult<MonitoredRoot, DomainError> =
        if (fail) {
            AppResult.Failure(DomainError.PermissionDenied("Sem acesso à pasta."))
        } else {
            AppResult.Success(
                MonitoredRoot(
                    treeUri = treeUri,
                    displayName = treeUri.substringAfterLast('/'),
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

    override suspend fun copySafFileToLocal(documentUri: String, localDestPath: String): AppResult<String, DomainError> =
        error("Not used")

    override suspend fun deleteDocument(documentUri: String): AppResult<Unit, DomainError> =
        AppResult.Success(Unit)

    override suspend fun computeFastContentHash(documentUri: String, fileSizeBytes: Long): AppResult<String, DomainError> =
        error("Not used")

    override suspend fun extractLocalMetadata(documentUri: String): AppResult<LocalMediaMetadata, DomainError> =
        error("Not used")
}
