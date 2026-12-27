package com.personal.tunevault.presentation.download

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.domain.model.AudioFormat
import com.personal.tunevault.domain.model.DownloadMode
import com.personal.tunevault.domain.model.VideoQuality
import com.personal.tunevault.domain.repository.MediaRepository
import com.personal.tunevault.domain.repository.PlaylistRepository
import com.personal.tunevault.domain.repository.PreferencesRepository
import com.personal.tunevault.domain.service.NoOpYoutubeQuickPreviewGateway
import com.personal.tunevault.domain.service.StorageGateway
import com.personal.tunevault.domain.service.YoutubeQuickPreviewGateway
import com.personal.tunevault.domain.usecase.download.EnqueueDownloadUseCase
import com.personal.tunevault.domain.usecase.download.EnqueuePlaylistBatchUseCase
import com.personal.tunevault.domain.usecase.download.InspectYoutubePlaylistUseCase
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
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface ShareReceiverEvent {
    data class QueuedAndClose(val message: String) : ShareReceiverEvent
}

@HiltViewModel
class ShareReceiverViewModel @Inject constructor(
    inspectYoutubeUrlUseCase: InspectYoutubeUrlUseCase,
    inspectYoutubePlaylistUseCase: InspectYoutubePlaylistUseCase,
    enqueueDownloadUseCase: EnqueueDownloadUseCase,
    enqueuePlaylistBatchUseCase: EnqueuePlaylistBatchUseCase,
    storageGateway: StorageGateway,
    mediaRepository: MediaRepository,
    playlistRepository: PlaylistRepository,
    preferencesRepository: PreferencesRepository,
    renameFolderUseCase: RenameFolderUseCase,
    deleteFolderUseCase: DeleteFolderUseCase,
    youtubeQuickPreviewGateway: YoutubeQuickPreviewGateway = NoOpYoutubeQuickPreviewGateway
) : ViewModel() {

    private val configController = DownloadConfigController(
        scope = viewModelScope,
        inspectYoutubeUrlUseCase = inspectYoutubeUrlUseCase,
        inspectYoutubePlaylistUseCase = inspectYoutubePlaylistUseCase,
        enqueueDownloadUseCase = enqueueDownloadUseCase,
        enqueuePlaylistBatchUseCase = enqueuePlaylistBatchUseCase,
        storageGateway = storageGateway,
        mediaRepository = mediaRepository,
        playlistRepository = playlistRepository,
        preferencesRepository = preferencesRepository,
        renameFolderUseCase = renameFolderUseCase,
        deleteFolderUseCase = deleteFolderUseCase,
        youtubeQuickPreviewGateway = youtubeQuickPreviewGateway
    )

    private val _uiState = MutableStateFlow(ShareReceiverUiState())
    val uiState: StateFlow<ShareReceiverUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<ShareReceiverEvent>(extraBufferCapacity = 2)
    val events: SharedFlow<ShareReceiverEvent> = _events.asSharedFlow()

    init {
        configController.state
            .onEach { config ->
                _uiState.update { it.copy(configState = config) }
            }
            .launchIn(viewModelScope)
    }

    fun handleSharedText(rawText: String?) {
        val text = rawText?.trim().orEmpty()
        if (text.isEmpty()) {
            _uiState.update {
                it.copy(
                    sourceRawText = "",
                    invalidUrlMessage = "Nenhum texto ou link foi compartilhado."
                )
            }
            return
        }

        when (val result = configController.prepareAndInspect(text)) {
            is AppResult.Success -> {
                _uiState.update {
                    it.copy(
                        sourceRawText = text,
                        invalidUrlMessage = null
                    )
                }
            }
            is AppResult.Failure -> {
                _uiState.update {
                    it.copy(
                        sourceRawText = text,
                        invalidUrlMessage = result.error.message
                    )
                }
            }
        }
    }

    fun onInspectionScopeSelected(scope: TargetInspectionScope) =
        configController.selectInspectionScope(scope)

    fun onTogglePlaylistEntry(youtubeId: String) =
        configController.togglePlaylistEntry(youtubeId)

    fun onSelectAllPlaylistEntries() = configController.selectAllPlaylistEntries()

    fun onSelectOnlyNewPlaylistEntries() = configController.selectOnlyNewPlaylistEntries()

    fun onClearPlaylistSelection() = configController.clearPlaylistSelection()

    fun onPlaylistAlbumTitleChanged(value: String) = configController.setPlaylistAlbumTitle(value)

    fun onPlaylistArtistChanged(value: String) = configController.setPlaylistArtist(value)

    fun onCreateLocalPlaylistForBatchChanged(enabled: Boolean) =
        configController.setCreateLocalPlaylistForBatch(enabled)

    fun onApplyBatchNumberingChanged(enabled: Boolean) =
        configController.setApplyBatchNumberingAndMetadata(enabled)

    fun onModeSelected(mode: DownloadMode) = configController.selectMode(mode)

    fun onVideoQualitySelected(quality: VideoQuality) = configController.selectVideoQuality(quality)

    fun onAudioFormatSelected(format: AudioFormat) = configController.selectAudioFormat(format)

    fun onAudioTrackToggled(selectionKey: String) = configController.toggleAudioTrack(selectionKey)

    fun onResetExtraAudioTracks() = configController.resetExtraAudioTracks()

    fun onToggleShowAllAudioTracks() = configController.toggleShowAllAudioTracks()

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

    fun onDismiss() {
        configController.cancelActiveInspections()
    }

    override fun onCleared() {
        configController.cancelActiveInspections()
        super.onCleared()
    }

    fun onConfirmDownload() {
        viewModelScope.launch {
            when (val result = configController.enqueue()) {
                is AppResult.Success -> {
                    val label = when (val action = result.data) {
                        is EnqueueActionResult.Single -> when (action.task.mode) {
                            DownloadMode.VIDEO -> "Vídeo enviado para a fila de downloads"
                            DownloadMode.SINGLE_AUDIO -> "Música enviada para a fila de downloads"
                            DownloadMode.ALBUM_TO_SLICE -> "Álbum enviado para a fila (Estúdio)"
                        }
                        is EnqueueActionResult.Batch -> {
                            val count = action.result.tasks.size
                            if (count == 1) {
                                "1 faixa da playlist enviada para a fila"
                            } else {
                                "$count faixas da playlist enviadas para a fila"
                            }
                        }
                    }
                    _events.emit(ShareReceiverEvent.QueuedAndClose(label))
                }
                is AppResult.Failure -> {
                    // Error is already surfaced in configState.enqueueError.
                }
            }
        }
    }
}
