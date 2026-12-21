package com.personal.tunevault.domain.usecase.playback

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.MediaItem
import com.personal.tunevault.domain.model.PlayScope
import com.personal.tunevault.domain.repository.MediaRepository
import com.personal.tunevault.domain.service.PlaybackController
import com.personal.tunevault.domain.util.PlaybackResumePolicy
import kotlin.random.Random

/**
 * Resolves an offline library [PlayScope] (All, General Folder, isolated/recursive Subfolder, or
 * Playlist) into a concrete queue and starts playback through [PlaybackController] (RN-E01, ADR-05).
 *
 * Pure Kotlin domain use case with zero Android dependencies.
 */
class PlayScopeUseCase(
    private val mediaRepository: MediaRepository,
    private val playbackController: PlaybackController,
    private val randomIndexProvider: (Int) -> Int = { size -> Random.nextInt(size) }
) {

    suspend operator fun invoke(
        scope: PlayScope,
        startMediaId: Long? = null,
        shuffle: Boolean? = null,
        resumeSavedPosition: Boolean = true
    ): AppResult<List<MediaItem>, DomainError> {
        val items = try {
            mediaRepository.getMediaForScope(scope).filterNot { it.isMissing }
        } catch (t: Throwable) {
            return AppResult.Failure(
                DomainError.Storage(
                    message = "Não foi possível carregar as mídias para reprodução.",
                    cause = t
                )
            )
        }

        if (items.isEmpty()) {
            return AppResult.Failure(DomainError.NotFound(emptyScopeMessage(scope)))
        }

        val startIndex = resolveStartIndex(
            items = items,
            startMediaId = startMediaId,
            shuffle = shuffle
        )
        val startItem = items[startIndex]
        val startPositionMs = if (resumeSavedPosition) {
            PlaybackResumePolicy.resolveResumePosition(startItem)
        } else {
            0L
        }

        try {
            playbackController.connect()
            if (shuffle != null) {
                playbackController.setShuffleEnabled(shuffle)
            }
            playbackController.playQueue(
                items = items,
                startIndex = startIndex,
                startPositionMs = startPositionMs
            )
        } catch (t: Throwable) {
            return AppResult.Failure(
                DomainError.Unexpected(
                    message = "Falha ao iniciar reprodução do escopo selecionado.",
                    cause = t
                )
            )
        }

        return AppResult.Success(items)
    }

    private fun resolveStartIndex(
        items: List<MediaItem>,
        startMediaId: Long?,
        shuffle: Boolean?
    ): Int {
        if (startMediaId != null) {
            val found = items.indexOfFirst { it.id == startMediaId }
            if (found >= 0) return found
        }
        if (shuffle == true && items.size > 1) {
            return randomIndexProvider(items.size).coerceIn(0, items.lastIndex)
        }
        return 0
    }

    private fun emptyScopeMessage(scope: PlayScope): String = when (scope) {
        is PlayScope.All -> "Nenhuma mídia disponível na biblioteca offline."
        is PlayScope.GeneralFolder -> "A Pasta Geral não possui mídias disponíveis."
        is PlayScope.Folder -> "A pasta \"${scope.relativePath.ifBlank { "Pasta Geral" }}\" não possui mídias disponíveis."
        is PlayScope.Playlist -> "Esta playlist não possui mídias disponíveis para reprodução."
    }
}
