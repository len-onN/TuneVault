package com.personal.tunevault.domain.usecase.storage

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.repository.DownloadTaskRepository
import com.personal.tunevault.domain.repository.MediaRepository
import com.personal.tunevault.domain.repository.PreferencesRepository
import com.personal.tunevault.domain.repository.SlicingDraftRepository
import com.personal.tunevault.domain.service.AlbumSliceScheduler
import com.personal.tunevault.domain.service.AlbumSliceWorkState
import com.personal.tunevault.domain.service.StorageGateway
import com.personal.tunevault.domain.usecase.ReconcileLibraryUseCase
import com.personal.tunevault.domain.util.FolderPathUtils
import kotlinx.coroutines.flow.first

data class RenameFolderResult(
    val oldRelativePath: String,
    val newRelativePath: String,
    val healedCount: Int
)

/**
 * Safely renames a SAF subfolder while protecting the root folder, rejecting active download/slice
 * targets, updating `media_items`/`slicing_drafts`/`download_tasks` path prefixes, and running
 * auto-healing reconciliation to preserve `mediaId`, playlists, and chapters (RN-D02, ADR-02).
 *
 * Pure Kotlin domain use case with zero Android framework imports.
 */
class RenameFolderUseCase(
    private val preferencesRepository: PreferencesRepository,
    private val storageGateway: StorageGateway,
    private val mediaRepository: MediaRepository,
    private val slicingDraftRepository: SlicingDraftRepository,
    private val downloadTaskRepository: DownloadTaskRepository,
    private val albumSliceScheduler: AlbumSliceScheduler,
    private val reconcileLibraryUseCase: ReconcileLibraryUseCase
) {
    suspend operator fun invoke(
        oldRelativePath: String,
        newFolderName: String
    ): AppResult<RenameFolderResult, DomainError> {
        val oldPath = FolderPathUtils.normalizeRelativePath(oldRelativePath)
        if (oldPath.isEmpty()) {
            return AppResult.Failure(
                DomainError.InvalidInput("A Pasta Geral (raiz) não pode ser renomeada.")
            )
        }

        val validatedName = when (val result = FolderPathUtils.validateSingleFolderName(newFolderName)) {
            is AppResult.Success -> result.data
            is AppResult.Failure -> return result
        }

        val parentPath = FolderPathUtils.parentPathOf(oldPath)
        val newPath = FolderPathUtils.joinPath(parentPath, validatedName)
        if (newPath == oldPath) {
            return AppResult.Failure(
                DomainError.InvalidInput("Informe um nome diferente do atual.")
            )
        }

        val treeUri = preferencesRepository.getPreferences().primaryRootUri
        if (treeUri.isNullOrBlank()) {
            return AppResult.Failure(
                DomainError.PermissionDenied("Configure uma pasta raiz SAF nos Ajustes primeiro.")
            )
        }

        checkActiveOperationsForFolder(
            targetPath = oldPath,
            downloadTaskRepository = downloadTaskRepository,
            slicingDraftRepository = slicingDraftRepository,
            albumSliceScheduler = albumSliceScheduler
        )?.let { return AppResult.Failure(it) }

        val existingFolders = when (val listResult = storageGateway.listSubfolders(treeUri)) {
            is AppResult.Success -> listResult.data
            is AppResult.Failure -> return listResult
        }
        val hasConflict = existingFolders.any { raw ->
            val normalized = FolderPathUtils.normalizeRelativePath(raw)
            !normalized.equals(oldPath, ignoreCase = true) &&
                normalized.equals(newPath, ignoreCase = true)
        }
        if (hasConflict) {
            return AppResult.Failure(
                DomainError.InvalidInput("Já existe uma pasta com o nome \"$validatedName\" neste local.")
            )
        }

        val renamedResult = when (
            val result = storageGateway.renameSubfolder(treeUri, oldPath, validatedName)
        ) {
            is AppResult.Success -> result.data
            is AppResult.Failure -> return result
        }

        val resolvedNewPath = FolderPathUtils.normalizeRelativePath(renamedResult).ifEmpty { newPath }

        mediaRepository.updateRelativePathPrefix(oldPath, resolvedNewPath)
        slicingDraftRepository.updateTargetPathPrefix(oldPath, resolvedNewPath)
        downloadTaskRepository.updateTargetPathPrefix(oldPath, resolvedNewPath)

        val healedCount = when (val report = reconcileLibraryUseCase()) {
            is AppResult.Success -> report.data.healedCount
            is AppResult.Failure -> 0
        }

        return AppResult.Success(
            RenameFolderResult(
                oldRelativePath = oldPath,
                newRelativePath = resolvedNewPath,
                healedCount = healedCount
            )
        )
    }
}

internal suspend fun checkActiveOperationsForFolder(
    targetPath: String,
    downloadTaskRepository: DownloadTaskRepository,
    slicingDraftRepository: SlicingDraftRepository,
    albumSliceScheduler: AlbumSliceScheduler
): DomainError? {
    val activeDownload = downloadTaskRepository.getAllTasksSnapshot().firstOrNull { task ->
        !task.isTerminal && FolderPathUtils.isSameOrDescendant(task.targetRelativePath, targetPath)
    }
    if (activeDownload != null) {
        return DomainError.InvalidInput(
            "Há um download ativo direcionado para esta pasta (\"${activeDownload.title}\"). Aguarde ou cancele antes de continuar."
        )
    }

    val targetDrafts = slicingDraftRepository.getAllDraftsSnapshot().filter { draft ->
        draft.id > 0L && FolderPathUtils.isSameOrDescendant(draft.targetRelativePath, targetPath)
    }
    for (draft in targetDrafts) {
        val workState = albumSliceScheduler.observeWorkState(draft.id).first()
        if (workState is AlbumSliceWorkState.Running) {
            return DomainError.InvalidInput(
                "Há um fatiamento em andamento direcionado para esta pasta (\"${draft.albumTitle}\"). Aguarde ou cancele antes de continuar."
            )
        }
    }

    return null
}
