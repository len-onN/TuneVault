package com.personal.tunevault.presentation.download

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.core.common.TimeFormatters
import com.personal.tunevault.domain.model.AudioFormat
import com.personal.tunevault.domain.model.DownloadMode
import com.personal.tunevault.domain.model.DownloadTask
import com.personal.tunevault.domain.model.VideoQuality
import com.personal.tunevault.domain.repository.MediaRepository
import com.personal.tunevault.domain.repository.PlaylistRepository
import com.personal.tunevault.domain.repository.PreferencesRepository
import com.personal.tunevault.domain.service.StorageGateway
import com.personal.tunevault.domain.usecase.download.EnqueueDownloadParams
import com.personal.tunevault.domain.usecase.download.EnqueueDownloadUseCase
import com.personal.tunevault.domain.usecase.download.InspectYoutubeUrlUseCase
import com.personal.tunevault.domain.usecase.storage.DeleteFolderUseCase
import com.personal.tunevault.domain.usecase.storage.RenameFolderUseCase
import com.personal.tunevault.domain.util.FolderPathUtils
import com.personal.tunevault.domain.util.YoutubeUrlSanitizer
import com.personal.tunevault.presentation.common.FolderDeletePromptState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Reusable state holder managing download metadata inspection, mode/quality selection,
 * quick-trim validation, SAF subfolder creation, playlist creation, and task enqueuing.
 *
 * Composed into both [DownloadViewModel] and [ShareReceiverViewModel] to avoid any `BaseViewModel`.
 */
class DownloadConfigController(
    private val scope: CoroutineScope,
    private val inspectYoutubeUrlUseCase: InspectYoutubeUrlUseCase,
    private val enqueueDownloadUseCase: EnqueueDownloadUseCase,
    private val storageGateway: StorageGateway,
    private val mediaRepository: MediaRepository,
    private val playlistRepository: PlaylistRepository,
    private val preferencesRepository: PreferencesRepository,
    private val renameFolderUseCase: RenameFolderUseCase,
    private val deleteFolderUseCase: DeleteFolderUseCase
) {
    private val _state = MutableStateFlow(DownloadConfigState())
    val state: StateFlow<DownloadConfigState> = _state.asStateFlow()

    private val extraCreatedFolders = MutableStateFlow<Set<String>>(emptySet())
    private val safSubfolders = MutableStateFlow<List<String>>(emptyList())

    private var inspectJob: Job? = null
    private var lastLoadedRootUri: String? = null
    private var userChangedVideoQuality = false
    private var userChangedAudioFormat = false

    init {
        combine(
            preferencesRepository.observePreferences(),
            playlistRepository.observePlaylists(),
            mediaRepository.observeDistinctFolderPaths(),
            safSubfolders,
            extraCreatedFolders
        ) { prefs, playlists, dbFolders, listedSafFolders, createdFolders ->
            ConfigEnvironment(
                primaryRootUri = prefs.primaryRootUri,
                defaultVideoQuality = prefs.defaultVideoQuality,
                defaultAudioFormat = prefs.defaultAudioFormat,
                playlists = playlists,
                mergedFolders = mergeFolders(dbFolders, listedSafFolders, createdFolders)
            )
        }
            .onEach { env ->
                _state.update { current ->
                    current.copy(
                        primaryRootUri = env.primaryRootUri,
                        selectedVideoQuality = if (userChangedVideoQuality) {
                            current.selectedVideoQuality
                        } else {
                            env.defaultVideoQuality
                        },
                        selectedAudioFormat = if (userChangedAudioFormat) {
                            current.selectedAudioFormat
                        } else {
                            env.defaultAudioFormat
                        },
                        availablePlaylists = env.playlists,
                        selectedPlaylistId = current.selectedPlaylistId?.takeIf { id ->
                            env.playlists.any { it.id == id }
                        },
                        availableFolders = env.mergedFolders
                    )
                }

                if (!env.primaryRootUri.isNullOrBlank() && env.primaryRootUri != lastLoadedRootUri) {
                    lastLoadedRootUri = env.primaryRootUri
                    refreshSafSubfolders(env.primaryRootUri)
                }
            }
            .launchIn(scope)
    }

    fun prepareAndInspect(rawInput: String): AppResult<String, DomainError.InvalidInput> {
        val sanitized = when (val result = YoutubeUrlSanitizer.sanitizeOrError(rawInput)) {
            is AppResult.Success -> result.data
            is AppResult.Failure -> return result
        }

        inspectJob?.cancel()
        val sameVideo = _state.value.youtubeId == sanitized.videoId && _state.value.videoInfo != null

        _state.update { current ->
            current.copy(
                rawInput = rawInput,
                canonicalUrl = sanitized.canonicalUrl,
                youtubeId = sanitized.videoId,
                videoInfo = if (sameVideo) current.videoInfo else null,
                inspectError = null,
                enqueueError = null,
                trimError = if (sameVideo) current.trimError else null,
                trimStartText = if (sameVideo) current.trimStartText else "",
                trimEndText = if (sameVideo) current.trimEndText else "",
                trimEnabled = if (sameVideo) current.trimEnabled else false
            )
        }

        if (!sameVideo) {
            runInspection(sanitized.canonicalUrl)
        }
        return AppResult.Success(sanitized.canonicalUrl)
    }

    fun retryInspection() {
        val url = _state.value.canonicalUrl
        if (url.isBlank()) return
        inspectJob?.cancel()
        runInspection(url)
    }

    private fun runInspection(canonicalUrl: String) {
        inspectJob = scope.launch {
            _state.update { it.copy(isInspecting = true, inspectError = null) }
            when (val result = inspectYoutubeUrlUseCase(canonicalUrl)) {
                is AppResult.Success -> {
                    val info = result.data
                    _state.update { current ->
                        if (current.canonicalUrl != canonicalUrl) return@update current
                        val adjustedQuality = pickBestMatchingQuality(
                            preferred = current.selectedVideoQuality,
                            availableHeights = info.availableHeights
                        )
                        current.copy(
                            isInspecting = false,
                            videoInfo = info,
                            inspectError = null,
                            selectedVideoQuality = if (userChangedVideoQuality) {
                                current.selectedVideoQuality
                            } else {
                                adjustedQuality
                            },
                            trimError = computeTrimError(
                                enabled = current.trimEnabled,
                                mode = current.selectedMode,
                                startText = current.trimStartText,
                                endText = current.trimEndText,
                                durationMs = info.durationMs.takeIf { it > 0L }
                            )
                        )
                    }
                }
                is AppResult.Failure -> {
                    _state.update { current ->
                        if (current.canonicalUrl != canonicalUrl) return@update current
                        current.copy(
                            isInspecting = false,
                            inspectError = result.error.message
                        )
                    }
                }
            }
        }
    }

    fun selectMode(mode: DownloadMode) {
        _state.update { current ->
            current.copy(
                selectedMode = mode,
                enqueueError = null,
                trimError = computeTrimError(
                    enabled = current.trimEnabled,
                    mode = mode,
                    startText = current.trimStartText,
                    endText = current.trimEndText,
                    durationMs = current.videoInfo?.durationMs?.takeIf { it > 0L }
                )
            )
        }
    }

    fun selectVideoQuality(quality: VideoQuality) {
        userChangedVideoQuality = true
        _state.update { it.copy(selectedVideoQuality = quality, enqueueError = null) }
    }

    fun selectAudioFormat(format: AudioFormat) {
        userChangedAudioFormat = true
        _state.update { it.copy(selectedAudioFormat = format, enqueueError = null) }
    }

    fun setTrimEnabled(enabled: Boolean) {
        _state.update { current ->
            current.copy(
                trimEnabled = enabled,
                enqueueError = null,
                trimError = computeTrimError(
                    enabled = enabled,
                    mode = current.selectedMode,
                    startText = current.trimStartText,
                    endText = current.trimEndText,
                    durationMs = current.videoInfo?.durationMs?.takeIf { it > 0L }
                )
            )
        }
    }

    fun setTrimStartText(value: String) {
        _state.update { current ->
            current.copy(
                trimStartText = value,
                enqueueError = null,
                trimError = computeTrimError(
                    enabled = current.trimEnabled,
                    mode = current.selectedMode,
                    startText = value,
                    endText = current.trimEndText,
                    durationMs = current.videoInfo?.durationMs?.takeIf { it > 0L }
                )
            )
        }
    }

    fun setTrimEndText(value: String) {
        _state.update { current ->
            current.copy(
                trimEndText = value,
                enqueueError = null,
                trimError = computeTrimError(
                    enabled = current.trimEnabled,
                    mode = current.selectedMode,
                    startText = current.trimStartText,
                    endText = value,
                    durationMs = current.videoInfo?.durationMs?.takeIf { it > 0L }
                )
            )
        }
    }

    fun selectFolder(relativePath: String) {
        _state.update { it.copy(selectedRelativePath = normalizeFolderPath(relativePath), folderError = null) }
    }

    fun createSubfolder(rawName: String) {
        val normalized = normalizeFolderPath(rawName)
        if (normalized.isEmpty()) {
            _state.update {
                it.copy(
                    folderError = "Informe um nome válido para a subpasta.",
                    folderManagement = it.folderManagement.copy(
                        errorMessage = "Informe um nome válido para a subpasta."
                    )
                )
            }
            return
        }
        val treeUri = _state.value.primaryRootUri
        if (treeUri.isNullOrBlank()) {
            val msg = "Configure uma pasta raiz nos Ajustes primeiro."
            _state.update {
                it.copy(
                    folderError = msg,
                    folderManagement = it.folderManagement.copy(errorMessage = msg)
                )
            }
            return
        }

        scope.launch {
            _state.update {
                it.copy(
                    isCreatingFolder = true,
                    folderError = null,
                    folderManagement = it.folderManagement.copy(
                        isCreatingFolder = true,
                        errorMessage = null
                    )
                )
            }
            when (val result = storageGateway.createSubfolder(treeUri, normalized)) {
                is AppResult.Success -> {
                    val created = normalizeFolderPath(result.data).ifEmpty { normalized }
                    extraCreatedFolders.update { it + created }
                    _state.update { current ->
                        current.copy(
                            isCreatingFolder = false,
                            selectedRelativePath = created,
                            folderError = null,
                            folderManagement = current.folderManagement.copy(
                                isCreatingFolder = false,
                                errorMessage = null
                            )
                        )
                    }
                }
                is AppResult.Failure -> {
                    _state.update {
                        it.copy(
                            isCreatingFolder = false,
                            folderError = result.error.message,
                            folderManagement = it.folderManagement.copy(
                                isCreatingFolder = false,
                                errorMessage = result.error.message
                            )
                        )
                    }
                }
            }
        }
    }

    fun applySuggestedFolder(suggestedPath: String) {
        val normalized = normalizeFolderPath(suggestedPath)
        if (normalized.isEmpty()) return
        val existing = _state.value.availableFolders.firstOrNull {
            it.equals(normalized, ignoreCase = true)
        }
        if (existing != null) {
            selectFolder(existing)
        } else {
            createSubfolder(normalized)
        }
    }

    fun renameFolder(oldRelativePath: String, newFolderName: String) {
        val oldPath = normalizeFolderPath(oldRelativePath)
        if (oldPath.isEmpty()) return

        scope.launch {
            _state.update {
                it.copy(
                    folderError = null,
                    folderManagement = it.folderManagement.copy(
                        isRenamingFolder = true,
                        errorMessage = null
                    )
                )
            }
            when (val result = renameFolderUseCase(oldPath, newFolderName)) {
                is AppResult.Success -> {
                    val newPath = result.data.newRelativePath
                    extraCreatedFolders.update { set ->
                        set.map { folder ->
                            FolderPathUtils.rewritePathPrefix(folder, oldPath, newPath) ?: folder
                        }.filter { it.isNotEmpty() }.toSet()
                    }
                    safSubfolders.update { list ->
                        list.map { folder ->
                            FolderPathUtils.rewritePathPrefix(folder, oldPath, newPath) ?: folder
                        }.filter { it.isNotEmpty() }.distinct()
                    }
                    _state.value.primaryRootUri?.takeIf { it.isNotBlank() }?.let(::refreshSafSubfolders)
                    _state.update { current ->
                        val updatedSelected = FolderPathUtils.rewritePathPrefix(
                            current.selectedRelativePath,
                            oldPath,
                            newPath
                        ) ?: current.selectedRelativePath
                        current.copy(
                            selectedRelativePath = updatedSelected,
                            folderError = null,
                            folderManagement = current.folderManagement.copy(
                                isRenamingFolder = false,
                                errorMessage = null
                            )
                        )
                    }
                }
                is AppResult.Failure -> {
                    _state.update {
                        it.copy(
                            folderError = result.error.message,
                            folderManagement = it.folderManagement.copy(
                                isRenamingFolder = false,
                                errorMessage = result.error.message
                            )
                        )
                    }
                }
            }
        }
    }

    fun requestDeleteFolder(relativePath: String) {
        val targetPath = normalizeFolderPath(relativePath)
        if (targetPath.isEmpty()) return

        scope.launch {
            _state.update {
                it.copy(
                    folderError = null,
                    folderManagement = it.folderManagement.copy(
                        deletePrompt = FolderDeletePromptState.Inspecting(targetPath),
                        errorMessage = null
                    )
                )
            }
            when (val result = deleteFolderUseCase.inspect(targetPath)) {
                is AppResult.Success -> {
                    _state.update {
                        it.copy(
                            folderManagement = it.folderManagement.copy(
                                deletePrompt = FolderDeletePromptState.Ready(result.data)
                            )
                        )
                    }
                }
                is AppResult.Failure -> {
                    _state.update {
                        it.copy(
                            folderError = result.error.message,
                            folderManagement = it.folderManagement.copy(
                                deletePrompt = FolderDeletePromptState.Idle,
                                errorMessage = result.error.message
                            )
                        )
                    }
                }
            }
        }
    }

    fun dismissDeleteFolderPrompt() {
        _state.update {
            it.copy(
                folderManagement = it.folderManagement.copy(
                    deletePrompt = FolderDeletePromptState.Idle
                )
            )
        }
    }

    fun confirmDeleteFolder(relativePath: String, moveContentsToParent: Boolean) {
        val targetPath = normalizeFolderPath(relativePath)
        if (targetPath.isEmpty()) return

        scope.launch {
            _state.update { current ->
                val ready = current.folderManagement.deletePrompt as? FolderDeletePromptState.Ready
                current.copy(
                    folderError = null,
                    folderManagement = current.folderManagement.copy(
                        isDeletingFolder = true,
                        deletePrompt = ready?.copy(isDeleting = true) ?: current.folderManagement.deletePrompt,
                        errorMessage = null
                    )
                )
            }
            when (val result = deleteFolderUseCase(targetPath, moveContentsToParent)) {
                is AppResult.Success -> {
                    val parentPath = FolderPathUtils.parentPathOf(targetPath)
                    extraCreatedFolders.update { set ->
                        set.mapNotNull { folder ->
                            when {
                                !FolderPathUtils.isSameOrDescendant(folder, targetPath) -> folder
                                moveContentsToParent -> FolderPathUtils.rewritePathPrefix(folder, targetPath, parentPath)
                                    ?.takeIf { it.isNotEmpty() }
                                else -> null
                            }
                        }.toSet()
                    }
                    safSubfolders.update { list ->
                        list.mapNotNull { folder ->
                            when {
                                !FolderPathUtils.isSameOrDescendant(folder, targetPath) -> folder
                                moveContentsToParent -> FolderPathUtils.rewritePathPrefix(folder, targetPath, parentPath)
                                    ?.takeIf { it.isNotEmpty() }
                                else -> null
                            }
                        }.distinct()
                    }
                    _state.value.primaryRootUri?.takeIf { it.isNotBlank() }?.let(::refreshSafSubfolders)
                    _state.update { current ->
                        val updatedSelected = if (FolderPathUtils.isSameOrDescendant(current.selectedRelativePath, targetPath)) {
                            if (moveContentsToParent) {
                                FolderPathUtils.rewritePathPrefix(current.selectedRelativePath, targetPath, parentPath)
                                    ?: parentPath
                            } else {
                                parentPath
                            }
                        } else {
                            current.selectedRelativePath
                        }
                        current.copy(
                            selectedRelativePath = updatedSelected,
                            folderError = null,
                            folderManagement = current.folderManagement.copy(
                                isDeletingFolder = false,
                                deletePrompt = FolderDeletePromptState.Idle,
                                errorMessage = null
                            )
                        )
                    }
                }
                is AppResult.Failure -> {
                    _state.update {
                        it.copy(
                            folderError = result.error.message,
                            folderManagement = it.folderManagement.copy(
                                isDeletingFolder = false,
                                deletePrompt = FolderDeletePromptState.Idle,
                                errorMessage = result.error.message
                            )
                        )
                    }
                }
            }
        }
    }

    fun selectPlaylist(playlistId: Long?) {
        _state.update { it.copy(selectedPlaylistId = playlistId, playlistError = null) }
    }

    fun createPlaylist(rawName: String) {
        val trimmed = rawName.trim()
        if (trimmed.isEmpty()) {
            _state.update { it.copy(playlistError = "Informe um nome para a playlist.") }
            return
        }
        scope.launch {
            _state.update { it.copy(isCreatingPlaylist = true, playlistError = null) }
            try {
                val createdId = playlistRepository.createPlaylist(trimmed)
                _state.update { current ->
                    current.copy(
                        isCreatingPlaylist = false,
                        selectedPlaylistId = createdId,
                        playlistError = null
                    )
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        isCreatingPlaylist = false,
                        playlistError = e.message ?: "Não foi possível criar a playlist."
                    )
                }
            }
        }
    }

    fun clearFolderError() {
        _state.update {
            it.copy(
                folderError = null,
                folderManagement = it.folderManagement.copy(errorMessage = null)
            )
        }
    }

    fun clearPlaylistError() {
        _state.update { it.copy(playlistError = null) }
    }

    fun clearEnqueueError() {
        _state.update { it.copy(enqueueError = null) }
    }

    suspend fun enqueue(): AppResult<DownloadTask, DomainError> {
        val snapshot = _state.value
        if (!snapshot.hasValidUrl) {
            val error = DomainError.InvalidInput("Informe um link válido do YouTube antes de baixar.")
            _state.update { it.copy(enqueueError = error.message) }
            return AppResult.Failure(error)
        }

        if (snapshot.selectedMode != DownloadMode.ALBUM_TO_SLICE && snapshot.needsStorageSetup) {
            val error = DomainError.PermissionDenied(
                "Configure a pasta principal (SAF) no TuneVault antes de salvar downloads."
            )
            _state.update { it.copy(enqueueError = error.message) }
            return AppResult.Failure(error)
        }

        val durationMs = snapshot.videoInfo?.durationMs?.takeIf { it > 0L }
        val trimValidationError = computeTrimError(
            enabled = snapshot.trimEnabled,
            mode = snapshot.selectedMode,
            startText = snapshot.trimStartText,
            endText = snapshot.trimEndText,
            durationMs = durationMs
        )
        if (trimValidationError != null) {
            val error = DomainError.InvalidInput(trimValidationError)
            _state.update { it.copy(trimError = trimValidationError, enqueueError = error.message) }
            return AppResult.Failure(error)
        }

        val trimStartMs = if (snapshot.selectedMode == DownloadMode.SINGLE_AUDIO && snapshot.trimEnabled) {
            snapshot.trimStartText.trim().takeIf { it.isNotEmpty() }?.let(TimeFormatters::parseToMillis)
        } else {
            null
        }
        val trimEndMs = if (snapshot.selectedMode == DownloadMode.SINGLE_AUDIO && snapshot.trimEnabled) {
            snapshot.trimEndText.trim().takeIf { it.isNotEmpty() }?.let(TimeFormatters::parseToMillis)
        } else {
            null
        }

        _state.update { it.copy(isEnqueuing = true, enqueueError = null) }
        val result = enqueueDownloadUseCase(
            EnqueueDownloadParams(
                rawUrlOrText = snapshot.canonicalUrl,
                title = snapshot.videoInfo?.title ?: snapshot.displayTitle,
                mode = snapshot.selectedMode,
                targetRelativePath = snapshot.selectedRelativePath,
                targetPlaylistId = snapshot.selectedPlaylistId,
                videoQuality = snapshot.selectedVideoQuality,
                audioFormat = snapshot.selectedAudioFormat,
                trimStartMs = trimStartMs,
                trimEndMs = trimEndMs,
                knownDurationMs = durationMs
            )
        )

        return when (result) {
            is AppResult.Success -> {
                _state.update { it.copy(isEnqueuing = false, enqueueError = null) }
                result
            }
            is AppResult.Failure -> {
                _state.update {
                    it.copy(
                        isEnqueuing = false,
                        enqueueError = result.error.message
                    )
                }
                result
            }
        }
    }

    fun resetAfterEnqueue() {
        inspectJob?.cancel()
        _state.update { current ->
            current.copy(
                rawInput = "",
                canonicalUrl = "",
                youtubeId = "",
                isInspecting = false,
                videoInfo = null,
                inspectError = null,
                trimEnabled = false,
                trimStartText = "",
                trimEndText = "",
                trimError = null,
                isEnqueuing = false,
                enqueueError = null
            )
        }
    }

    private fun refreshSafSubfolders(treeUri: String) {
        scope.launch {
            when (val result = storageGateway.listSubfolders(treeUri)) {
                is AppResult.Success -> safSubfolders.value = result.data
                is AppResult.Failure -> Unit
            }
        }
    }

    private fun mergeFolders(
        dbFolders: List<String>,
        listedSafFolders: List<String>,
        createdFolders: Set<String>
    ): List<String> = buildSet {
        dbFolders.forEach { raw ->
            normalizeFolderPath(raw).takeIf { it.isNotEmpty() }?.let(::add)
        }
        listedSafFolders.forEach { raw ->
            normalizeFolderPath(raw).takeIf { it.isNotEmpty() }?.let(::add)
        }
        createdFolders.forEach { raw ->
            normalizeFolderPath(raw).takeIf { it.isNotEmpty() }?.let(::add)
        }
    }.sortedWith(String.CASE_INSENSITIVE_ORDER)

    private fun pickBestMatchingQuality(
        preferred: VideoQuality,
        availableHeights: List<Int>
    ): VideoQuality {
        if (availableHeights.isEmpty() || preferred.heightPx in availableHeights) {
            return preferred
        }
        val maxAvailable = availableHeights.maxOrNull() ?: return preferred
        return VideoQuality.entries.firstOrNull { it.heightPx <= maxAvailable }
            ?: VideoQuality.P360
    }

    private data class ConfigEnvironment(
        val primaryRootUri: String?,
        val defaultVideoQuality: VideoQuality,
        val defaultAudioFormat: AudioFormat,
        val playlists: List<com.personal.tunevault.domain.model.Playlist>,
        val mergedFolders: List<String>
    )

    companion object {
        internal fun normalizeFolderPath(rawPath: String): String =
            rawPath
                .replace('\\', '/')
                .split('/')
                .map { it.trim() }
                .filter { it.isNotEmpty() && it != "." && it != ".." }
                .joinToString(separator = "/")

        internal fun computeTrimError(
            enabled: Boolean,
            mode: DownloadMode,
            startText: String,
            endText: String,
            durationMs: Long?
        ): String? {
            if (!enabled || mode != DownloadMode.SINGLE_AUDIO) return null

            val cleanStart = startText.trim()
            val cleanEnd = endText.trim()
            val parsedStart = if (cleanStart.isEmpty()) {
                null
            } else {
                TimeFormatters.parseToMillis(cleanStart)
                    ?: return "Use o formato MM:SS ou H:MM:SS no início."
            }
            val parsedEnd = if (cleanEnd.isEmpty()) {
                null
            } else {
                TimeFormatters.parseToMillis(cleanEnd)
                    ?: return "Use o formato MM:SS ou H:MM:SS no fim."
            }

            if (parsedStart != null && durationMs != null && parsedStart >= durationMs) {
                return "O início deve ser menor que ${TimeFormatters.formatDisplay(durationMs)}."
            }
            if (parsedEnd != null) {
                val baseStart = parsedStart ?: 0L
                if (parsedEnd <= baseStart) {
                    return "O fim deve ser maior que o início."
                }
                if (durationMs != null && parsedEnd > durationMs) {
                    return "O fim não pode ultrapassar ${TimeFormatters.formatDisplay(durationMs)}."
                }
            }
            return null
        }
    }
}
