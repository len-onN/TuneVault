package com.personal.tunevault.presentation.download

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.domain.model.AudioFormat
import com.personal.tunevault.domain.model.DownloadMode
import com.personal.tunevault.domain.model.DownloadStatus
import com.personal.tunevault.domain.model.DownloadTask
import com.personal.tunevault.domain.model.VideoQuality
import com.personal.tunevault.domain.repository.DownloadTaskRepository
import com.personal.tunevault.domain.repository.MediaRepository
import com.personal.tunevault.domain.repository.PlaylistRepository
import com.personal.tunevault.domain.repository.PreferencesRepository
import com.personal.tunevault.domain.repository.SlicingDraftRepository
import com.personal.tunevault.domain.service.DownloadScheduler
import com.personal.tunevault.domain.service.StorageGateway
import com.personal.tunevault.domain.usecase.download.EnqueueDownloadUseCase
import com.personal.tunevault.domain.usecase.download.InspectYoutubeUrlUseCase
import com.personal.tunevault.domain.usecase.storage.DeleteFolderUseCase
import com.personal.tunevault.domain.usecase.storage.RenameFolderUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface DownloadScreenEvent {
    data class OpenInStudio(val draftId: Long?) : DownloadScreenEvent
}

@HiltViewModel
class DownloadViewModel @Inject constructor(
    inspectYoutubeUrlUseCase: InspectYoutubeUrlUseCase,
    enqueueDownloadUseCase: EnqueueDownloadUseCase,
    storageGateway: StorageGateway,
    mediaRepository: MediaRepository,
    playlistRepository: PlaylistRepository,
    preferencesRepository: PreferencesRepository,
    renameFolderUseCase: RenameFolderUseCase,
    deleteFolderUseCase: DeleteFolderUseCase,
    private val downloadTaskRepository: DownloadTaskRepository,
    private val downloadScheduler: DownloadScheduler,
    private val slicingDraftRepository: SlicingDraftRepository
) : ViewModel() {

    private val configController = DownloadConfigController(
        scope = viewModelScope,
        inspectYoutubeUrlUseCase = inspectYoutubeUrlUseCase,
        enqueueDownloadUseCase = enqueueDownloadUseCase,
        storageGateway = storageGateway,
        mediaRepository = mediaRepository,
        playlistRepository = playlistRepository,
        preferencesRepository = preferencesRepository,
        renameFolderUseCase = renameFolderUseCase,
        deleteFolderUseCase = deleteFolderUseCase
    )

    private val _uiState = MutableStateFlow(DownloadScreenUiState())
    val uiState: StateFlow<DownloadScreenUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<DownloadScreenEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<DownloadScreenEvent> = _events.asSharedFlow()

    init {
        combine(
            configController.state,
            downloadTaskRepository.observeTasks()
        ) { config, tasks ->
            config to tasks
        }
            .onEach { (config, tasks) ->
                _uiState.update { state ->
                    state.copy(
                        configState = config,
                        tasks = tasks
                    )
                }
            }
            .launchIn(viewModelScope)
    }

    fun onUrlInputChanged(value: String) {
        _uiState.update { it.copy(urlInput = value, urlInputError = null) }
    }

    fun onSubmitUrl(rawInput: String = _uiState.value.urlInput) {
        val candidate = rawInput.trim()
        if (candidate.isEmpty()) {
            _uiState.update { it.copy(urlInputError = "Cole ou digite um link do YouTube.") }
            return
        }
        when (val result = configController.prepareAndInspect(candidate)) {
            is AppResult.Success -> {
                _uiState.update {
                    it.copy(
                        urlInput = result.data,
                        urlInputError = null,
                        showConfigSheet = true
                    )
                }
            }
            is AppResult.Failure -> {
                _uiState.update { it.copy(urlInputError = result.error.message) }
            }
        }
    }

    fun onPasteText(rawClipboardText: String?) {
        val text = rawClipboardText?.trim().orEmpty()
        if (text.isEmpty()) {
            _uiState.update { it.copy(urlInputError = "A área de transferência está vazia.") }
            return
        }
        _uiState.update { it.copy(urlInput = text, urlInputError = null) }
        onSubmitUrl(text)
    }

    fun onDismissConfigSheet() {
        _uiState.update { it.copy(showConfigSheet = false) }
    }

    fun onModeSelected(mode: DownloadMode) = configController.selectMode(mode)

    fun onVideoQualitySelected(quality: VideoQuality) = configController.selectVideoQuality(quality)

    fun onAudioFormatSelected(format: AudioFormat) = configController.selectAudioFormat(format)

    fun onTrimEnabledChanged(enabled: Boolean) = configController.setTrimEnabled(enabled)

    fun onTrimStartChanged(value: String) = configController.setTrimStartText(value)

    fun onTrimEndChanged(value: String) = configController.setTrimEndText(value)

    fun onFolderSelected(relativePath: String) = configController.selectFolder(relativePath)

    fun onCreateSubfolder(name: String) = configController.createSubfolder(name)

    fun onApplySuggestedFolder(suggestedPath: String) = configController.applySuggestedFolder(suggestedPath)

    fun onRenameFolder(oldRelativePath: String, newFolderName: String) =
        configController.renameFolder(oldRelativePath, newFolderName)

    fun onRequestDeleteFolder(relativePath: String) = configController.requestDeleteFolder(relativePath)

    fun onConfirmDeleteFolder(relativePath: String, moveContentsToParent: Boolean) =
        configController.confirmDeleteFolder(relativePath, moveContentsToParent)

    fun onDismissDeleteFolderPrompt() = configController.dismissDeleteFolderPrompt()

    fun onClearFolderError() = configController.clearFolderError()

    fun onPlaylistSelected(playlistId: Long?) = configController.selectPlaylist(playlistId)

    fun onCreatePlaylist(name: String) = configController.createPlaylist(name)

    fun onRetryInspection() = configController.retryInspection()

    fun onConfirmDownload() {
        viewModelScope.launch {
            when (val result = configController.enqueue()) {
                is AppResult.Success -> {
                    val task = result.data
                    configController.resetAfterEnqueue()
                    _uiState.update {
                        it.copy(
                            urlInput = "",
                            urlInputError = null,
                            showConfigSheet = false,
                            snackbarMessage = when (task.mode) {
                                DownloadMode.ALBUM_TO_SLICE ->
                                    "Álbum adicionado à fila. Ao concluir, abra no Estúdio."
                                DownloadMode.VIDEO -> "Vídeo adicionado à fila de downloads."
                                DownloadMode.SINGLE_AUDIO -> "Música adicionada à fila de downloads."
                            }
                        )
                    }
                }
                is AppResult.Failure -> {
                    // Error is already exposed inside configState.enqueueError.
                }
            }
        }
    }

    fun onCancelTask(taskId: String) {
        viewModelScope.launch {
            downloadScheduler.cancel(taskId)
            val current = downloadTaskRepository.getTaskById(taskId)
            if (current != null && !current.isTerminal) {
                downloadTaskRepository.updateProgress(
                    taskId = taskId,
                    status = DownloadStatus.CANCELLED,
                    progressPercent = current.progressPercent,
                    errorMessage = null
                )
            }
        }
    }

    fun onRetryTask(task: DownloadTask) {
        viewModelScope.launch {
            downloadTaskRepository.updateProgress(
                taskId = task.id,
                status = DownloadStatus.QUEUED,
                progressPercent = 0,
                errorMessage = null
            )
            // Replace policy is required so WorkManager re-runs a previously failed/cancelled unique work.
            downloadScheduler.enqueue(task.id, replaceExisting = true)
            _uiState.update { it.copy(snackbarMessage = "Download recolocado na fila.") }
        }
    }

    fun onRemoveTask(task: DownloadTask) {
        viewModelScope.launch {
            if (!task.isTerminal) {
                downloadScheduler.cancel(task.id)
            }
            downloadTaskRepository.deleteTask(task.id)
        }
    }

    fun onClearCompleted() {
        viewModelScope.launch {
            downloadTaskRepository.clearCompletedTasks()
        }
    }

    fun onOpenAlbumInStudio(task: DownloadTask) {
        viewModelScope.launch {
            val rawPath = task.rawTempFilePath
            val draftId = if (!rawPath.isNullOrBlank()) {
                slicingDraftRepository.getDraftBySourceFile(rawPath)?.id
            } else {
                null
            }
            _events.emit(DownloadScreenEvent.OpenInStudio(draftId))
        }
    }

    fun onDismissSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    fun onDismissError() {
        _uiState.update { it.copy(errorMessage = null) }
    }
}
