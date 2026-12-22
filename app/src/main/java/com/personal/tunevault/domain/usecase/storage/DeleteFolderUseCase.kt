package com.personal.tunevault.domain.usecase.storage

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.SubfolderInspection
import com.personal.tunevault.domain.repository.DownloadTaskRepository
import com.personal.tunevault.domain.repository.MediaRepository
import com.personal.tunevault.domain.repository.PreferencesRepository
import com.personal.tunevault.domain.repository.SlicingDraftRepository
import com.personal.tunevault.domain.service.AlbumSliceScheduler
import com.personal.tunevault.domain.service.StorageGateway
import com.personal.tunevault.domain.usecase.ReconcileLibraryUseCase
import com.personal.tunevault.domain.util.FolderPathUtils

data class DeleteFolderResult(
    val deletedRelativePath: String,
    val movedToParentPath: String?,
    val deletedMediaCount: Int,
    val healedCount: Int
)

/**
 * Inspects and deletes a SAF subfolder with explicit handling for non-empty directories:
 * either moving all contents safely to the parent directory (preserving `mediaId`, playlists, and
 * chapters) or deleting everything recursively and cleaning indexed rows (RN-D02, ADR-02).
 *
 * Pure Kotlin domain use case with zero Android framework imports.
 */
class DeleteFolderUseCase(
    private val preferencesRepository: PreferencesRepository,
    private val storageGateway: StorageGateway,
    private val mediaRepository: MediaRepository,
    private val slicingDraftRepository: SlicingDraftRepository,
    private val downloadTaskRepository: DownloadTaskRepository,
    private val albumSliceScheduler: AlbumSliceScheduler,
    private val reconcileLibraryUseCase: ReconcileLibraryUseCase
) {
    suspend fun inspect(relativePath: String): AppResult<SubfolderInspection, DomainError> {
        val normalized = FolderPathUtils.normalizeRelativePath(relativePath)
        if (normalized.isEmpty()) {
            return AppResult.Failure(
                DomainError.InvalidInput("A Pasta Geral (raiz) não pode ser excluída.")
            )
        }

        val treeUri = preferencesRepository.getPreferences().primaryRootUri
        if (treeUri.isNullOrBlank()) {
            return AppResult.Failure(
                DomainError.PermissionDenied("Configure uma pasta raiz SAF nos Ajustes primeiro.")
            )
        }

        return storageGateway.inspectSubfolder(treeUri, normalized)
    }

    suspend operator fun invoke(
        relativePath: String,
        moveContentsToParent: Boolean
    ): AppResult<DeleteFolderResult, DomainError> {
        val targetPath = FolderPathUtils.normalizeRelativePath(relativePath)
        if (targetPath.isEmpty()) {
            return AppResult.Failure(
                DomainError.InvalidInput("A Pasta Geral (raiz) não pode ser excluída.")
            )
        }

        val treeUri = preferencesRepository.getPreferences().primaryRootUri
        if (treeUri.isNullOrBlank()) {
            return AppResult.Failure(
                DomainError.PermissionDenied("Configure uma pasta raiz SAF nos Ajustes primeiro.")
            )
        }

        checkActiveOperationsForFolder(
            targetPath = targetPath,
            downloadTaskRepository = downloadTaskRepository,
            slicingDraftRepository = slicingDraftRepository,
            albumSliceScheduler = albumSliceScheduler
        )?.let { return AppResult.Failure(it) }

        val parentPath = FolderPathUtils.parentPathOf(targetPath)

        when (
            val deleteResult = storageGateway.deleteSubfolder(
                treeUri = treeUri,
                relativePath = targetPath,
                moveContentsToParent = moveContentsToParent
            )
        ) {
            is AppResult.Success -> Unit
            is AppResult.Failure -> return deleteResult
        }

        return if (moveContentsToParent) {
            mediaRepository.updateRelativePathPrefix(targetPath, parentPath)
            slicingDraftRepository.updateTargetPathPrefix(targetPath, parentPath)
            downloadTaskRepository.updateTargetPathPrefix(targetPath, parentPath)

            val healedCount = when (val report = reconcileLibraryUseCase()) {
                is AppResult.Success -> report.data.healedCount
                is AppResult.Failure -> 0
            }

            AppResult.Success(
                DeleteFolderResult(
                    deletedRelativePath = targetPath,
                    movedToParentPath = parentPath,
                    deletedMediaCount = 0,
                    healedCount = healedCount
                )
            )
        } else {
            val deletedMediaCount = mediaRepository.deleteMediaByFolderPrefix(targetPath)
            slicingDraftRepository.resetTargetPathForPrefix(targetPath, parentPath)
            downloadTaskRepository.resetTargetPathForPrefix(targetPath, parentPath)

            val healedCount = when (val report = reconcileLibraryUseCase()) {
                is AppResult.Success -> report.data.healedCount
                is AppResult.Failure -> 0
            }

            AppResult.Success(
                DeleteFolderResult(
                    deletedRelativePath = targetPath,
                    movedToParentPath = null,
                    deletedMediaCount = deletedMediaCount,
                    healedCount = healedCount
                )
            )
        }
    }
}
