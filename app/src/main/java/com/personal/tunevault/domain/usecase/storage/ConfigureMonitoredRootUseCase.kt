package com.personal.tunevault.domain.usecase.storage

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.MonitoredRoot
import com.personal.tunevault.domain.repository.MediaRepository
import com.personal.tunevault.domain.repository.PreferencesRepository
import com.personal.tunevault.domain.service.StorageGateway

/**
 * Coordinates SAF tree permission persistence, `monitored_roots` consistency, and DataStore
 * primary root preferences (RN-D01, ADR-02).
 *
 * Pure Kotlin domain use case with zero Android framework imports.
 */
class ConfigureMonitoredRootUseCase(
    private val storageGateway: StorageGateway,
    private val mediaRepository: MediaRepository,
    private val preferencesRepository: PreferencesRepository
) {
    /**
     * Persists read/write SAF access for [treeUri], stores it as the sole primary root, and
     * updates [PreferencesRepository.setPrimaryRootUri].
     *
     * Does not flip `onboardingCompleted`; callers decide when onboarding finishes so users can
     * complete optional permission prompts (such as `POST_NOTIFICATIONS`) before entering.
     */
    suspend fun setPrimaryRoot(treeUri: String): AppResult<MonitoredRoot, DomainError> {
        val persistedRoot = when (val result = storageGateway.persistTreePermission(treeUri)) {
            is AppResult.Success -> result.data
            is AppResult.Failure -> return result
        }

        val savedId = mediaRepository.upsertMonitoredRoot(persistedRoot.copy(isPrimaryRoot = true))
        mediaRepository.setPrimaryRoot(savedId)
        preferencesRepository.setPrimaryRootUri(persistedRoot.treeUri)

        return AppResult.Success(persistedRoot.copy(id = savedId, isPrimaryRoot = true))
    }

    /**
     * Persists read/write SAF access for an extra monitored folder without displacing the current
     * primary root. If [treeUri] is already registered as the primary root, preserves its flag.
     */
    suspend fun addExtraRoot(treeUri: String): AppResult<MonitoredRoot, DomainError> {
        val persistedRoot = when (val result = storageGateway.persistTreePermission(treeUri)) {
            is AppResult.Success -> result.data
            is AppResult.Failure -> return result
        }

        val existing = mediaRepository.getMonitoredRootsSnapshot()
            .firstOrNull { it.treeUri == persistedRoot.treeUri }
        val keepPrimary = existing?.isPrimaryRoot == true

        val savedId = mediaRepository.upsertMonitoredRoot(
            persistedRoot.copy(
                id = existing?.id ?: 0L,
                isPrimaryRoot = keepPrimary
            )
        )
        return AppResult.Success(persistedRoot.copy(id = savedId, isPrimaryRoot = keepPrimary))
    }

    /**
     * Promotes an existing monitored root to primary and mirrors its URI in DataStore preferences.
     */
    suspend fun promoteToPrimaryRoot(rootId: Long): AppResult<MonitoredRoot, DomainError> {
        val target = mediaRepository.getMonitoredRootsSnapshot()
            .firstOrNull { it.id == rootId }
            ?: return AppResult.Failure(
                DomainError.NotFound("Pasta monitorada não encontrada (id=$rootId).")
            )

        mediaRepository.setPrimaryRoot(rootId)
        preferencesRepository.setPrimaryRootUri(target.treeUri)
        return AppResult.Success(target.copy(isPrimaryRoot = true))
    }

    /**
     * Removes a monitored root. Refuses removing the last remaining root so the library always
     * retains an active SAF location; if removing the primary root while alternatives exist,
     * promotes the first remaining root automatically.
     */
    suspend fun removeMonitoredRoot(rootId: Long): AppResult<Unit, DomainError> {
        val roots = mediaRepository.getMonitoredRootsSnapshot()
        val target = roots.firstOrNull { it.id == rootId }
            ?: return AppResult.Failure(
                DomainError.NotFound("Pasta monitorada não encontrada (id=$rootId).")
            )

        val remaining = roots.filterNot { it.id == rootId }
        if (remaining.isEmpty()) {
            return AppResult.Failure(
                DomainError.InvalidInput(
                    "Não é possível remover a única pasta configurada. Escolha outra pasta principal primeiro."
                )
            )
        }

        if (target.isPrimaryRoot) {
            val replacement = remaining.first()
            mediaRepository.setPrimaryRoot(replacement.id)
            preferencesRepository.setPrimaryRootUri(replacement.treeUri)
        }

        mediaRepository.deleteMonitoredRoot(rootId)
        return AppResult.Success(Unit)
    }
}
