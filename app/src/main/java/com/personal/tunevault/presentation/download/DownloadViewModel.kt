package com.personal.tunevault.presentation.download

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.domain.model.AudioFormat
import com.personal.tunevault.domain.model.DiagnosticCategory
import com.personal.tunevault.domain.model.DiagnosticLogEntry
import com.personal.tunevault.domain.model.DiagnosticSeverity
import com.personal.tunevault.domain.model.DownloadMode
import com.personal.tunevault.domain.model.DownloadStatus
import com.personal.tunevault.domain.model.DownloadTask
import com.personal.tunevault.domain.model.VideoQuality
import com.personal.tunevault.domain.repository.DiagnosticLogRepository
import com.personal.tunevault.domain.repository.DownloadTaskRepository
import com.personal.tunevault.domain.repository.MediaRepository
import com.personal.tunevault.domain.repository.PlaylistRepository
import com.personal.tunevault.domain.repository.PreferencesRepository
import com.personal.tunevault.domain.repository.SlicingDraftRepository
import com.personal.tunevault.domain.service.DownloadScheduler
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
    inspectYoutubePlaylistUseCase: InspectYoutubePlaylistUseCase,
    enqueueDownloadUseCase: EnqueueDownloadUseCase,
    enqueuePlaylistBatchUseCase: EnqueuePlaylistBatchUseCase,
    storageGateway: StorageGateway,
    mediaRepository: MediaRepository,
    playlistRepository: PlaylistRepository,
    preferencesRepository: PreferencesRepository,
    renameFolderUseCase: RenameFolderUseCase,
    deleteFolderUseCase: DeleteFolderUseCase,
    private val downloadTaskRepository: DownloadTaskRepository,
    private val downloadScheduler: DownloadScheduler,
    private val slicingDraftRepository: SlicingDraftRepository,
    private val diagnosticLogRepository: DiagnosticLogRepository,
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
        configController.cancelActiveInspections()
        configController.clearReconfiguration()
        _uiState.update { it.copy(showConfigSheet = false) }
    }

    fun onCancelReconfiguration() {
        configController.resetAfterEnqueue()
        _uiState.update {
            it.copy(
                urlInput = "",
                urlInputError = null,
                showConfigSheet = false
            )
        }
    }

    fun onEditCancelledTask(task: DownloadTask) {
        if (task.status != DownloadStatus.CANCELLED) return
        launchReconfiguration(listOf(task))
    }

    fun onEditCancelledBatch(batch: DownloadQueueItem.BatchGroup) {
        val cancelledTasks = batch.cancelledTasks
        if (cancelledTasks.isEmpty()) return
        launchReconfiguration(cancelledTasks)
    }

    private fun launchReconfiguration(tasks: List<DownloadTask>) {
        when (val result = configController.prepareForReconfiguration(tasks)) {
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
                _uiState.update { it.copy(errorMessage = result.error.message) }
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

    fun onConfirmDownload() {
        viewModelScope.launch {
            val replacedTaskIds = configController.state.value.reconfiguringTaskIds
            when (val result = configController.enqueue()) {
                is AppResult.Success -> {
                    val createdTaskIds = when (val action = result.data) {
                        is EnqueueActionResult.Single -> setOf(action.task.id)
                        is EnqueueActionResult.Batch -> action.result.tasks.map { it.id }.toSet()
                    }
                    // Delete replaced CANCELLED records only after the new enqueue succeeds (RN-A04).
                    replacedTaskIds.forEach { oldId ->
                        if (oldId !in createdTaskIds) {
                            downloadTaskRepository.deleteTask(oldId)
                        }
                    }

                    val message = if (replacedTaskIds.isNotEmpty()) {
                        when (val action = result.data) {
                            is EnqueueActionResult.Single ->
                                "Download atualizado e reenviado para a fila."
                            is EnqueueActionResult.Batch -> {
                                val count = action.result.tasks.size
                                if (count == 1) {
                                    "Lote atualizado: 1 faixa reenviada para a fila."
                                } else {
                                    "Lote atualizado: $count faixas reenviadas para a fila."
                                }
                            }
                        }
                    } else {
                        when (val action = result.data) {
                            is EnqueueActionResult.Single -> when (action.task.mode) {
                                DownloadMode.ALBUM_TO_SLICE ->
                                    "Álbum adicionado à fila. Ao concluir, abra no Estúdio."
                                DownloadMode.VIDEO -> "Vídeo adicionado à fila de downloads."
                                DownloadMode.SINGLE_AUDIO -> "Música adicionada à fila de downloads."
                            }
                            is EnqueueActionResult.Batch -> {
                                val count = action.result.tasks.size
                                if (count == 1) {
                                    "1 faixa da playlist adicionada à fila."
                                } else {
                                    "$count faixas de \"${action.result.batchTitle}\" adicionadas à fila."
                                }
                            }
                        }
                    }
                    configController.resetAfterEnqueue()
                    _uiState.update {
                        it.copy(
                            urlInput = "",
                            urlInputError = null,
                            showConfigSheet = false,
                            snackbarMessage = message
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

    fun onCancelBatch(batchId: String) {
        viewModelScope.launch {
            val cancelledIds = downloadTaskRepository.cancelBatch(batchId)
            cancelledIds.forEach { taskId ->
                downloadScheduler.cancel(taskId)
            }
            if (cancelledIds.isNotEmpty()) {
                _uiState.update {
                    it.copy(snackbarMessage = "${cancelledIds.size} faixa(s) do lote cancelada(s).")
                }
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
            // Keep running serial queue alive instead of replacing unrelated active work.
            downloadScheduler.enqueue(task.id, replaceExisting = false)
            _uiState.update { it.copy(snackbarMessage = "Download recolocado na fila.") }
        }
    }

    fun onRetryFailedInBatch(batchId: String) {
        viewModelScope.launch {
            val retriedCount = downloadTaskRepository.retryFailedTasksInBatch(batchId)
            if (retriedCount > 0) {
                downloadScheduler.enqueueQueueDrain(replaceExisting = false)
                _uiState.update {
                    it.copy(snackbarMessage = "$retriedCount faixa(s) com falha recolocada(s) na fila.")
                }
            }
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

    fun onRemoveBatch(batchId: String) {
        viewModelScope.launch {
            val activeIds = downloadTaskRepository.cancelBatch(batchId)
            activeIds.forEach { downloadScheduler.cancel(it) }
            downloadTaskRepository.deleteBatch(batchId)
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

    fun onViewTaskDiagnostic(task: DownloadTask) {
        viewModelScope.launch {
            val persisted = diagnosticLogRepository.getLatestForTask(task.id)
            val entry = persisted?.enrichFromTask(task) ?: buildFallbackEntry(task)
            _uiState.update {
                it.copy(
                    activeDiagnostic = DiagnosticDialogState(
                        selectedEntry = entry,
                        relatedEntries = listOf(entry)
                    )
                )
            }
        }
    }

    fun onViewBatchDiagnostic(batch: DownloadQueueItem.BatchGroup) {
        viewModelScope.launch {
            val taskById = batch.tasks.associateBy { it.id }
            val persistedByBatch = diagnosticLogRepository.getLogsForBatch(batch.batchId)
            val persistedByTasks = batch.failedTasks.mapNotNull { failedTask ->
                diagnosticLogRepository.getLatestForTask(failedTask.id)
            }
            val merged = (persistedByBatch + persistedByTasks)
                .distinctBy { entry -> if (entry.id > 0L) "id:${entry.id}" else "${entry.taskId}:${entry.timestampEpochMs}:${entry.operation}" }
                .sortedWith(
                    compareByDescending<DiagnosticLogEntry> { it.timestampEpochMs }
                        .thenByDescending { it.id }
                )
                .map { entry ->
                    val matchedTask = entry.taskId?.let(taskById::get)
                    if (matchedTask != null) {
                        entry.enrichFromTask(matchedTask, fallbackBatchId = batch.batchId)
                    } else if (entry.contextTitle.isNullOrBlank()) {
                        entry.copy(contextTitle = batch.batchTitle)
                    } else {
                        entry
                    }
                }

            val entries = if (merged.isNotEmpty()) {
                merged
            } else {
                val fallbackTasks = batch.failedTasks.ifEmpty { batch.tasks.take(1) }
                fallbackTasks.map { buildFallbackEntry(it) }
            }
            if (entries.isNotEmpty()) {
                _uiState.update {
                    it.copy(
                        activeDiagnostic = DiagnosticDialogState(
                            selectedEntry = entries.first(),
                            relatedEntries = entries
                        )
                    )
                }
            }
        }
    }

    fun onSelectDiagnosticEntry(entry: DiagnosticLogEntry) {
        _uiState.update { state ->
            val dialog = state.activeDiagnostic ?: return@update state
            state.copy(activeDiagnostic = dialog.copy(selectedEntry = entry))
        }
    }

    fun onDismissDiagnosticDialog() {
        _uiState.update { it.copy(activeDiagnostic = null) }
    }

    fun onDiagnosticCopied() {
        _uiState.update { it.copy(snackbarMessage = "Diagnóstico copiado para a área de transferência.") }
    }

    private fun DiagnosticLogEntry.enrichFromTask(
        task: DownloadTask,
        fallbackBatchId: String? = task.batchId
    ): DiagnosticLogEntry = copy(
        contextTitle = contextTitle?.takeIf { it.isNotBlank() } ?: task.title,
        batchId = batchId?.takeIf { it.isNotBlank() } ?: fallbackBatchId
    )

    private fun buildFallbackEntry(task: DownloadTask): DiagnosticLogEntry {
        val summary = task.errorMessage?.takeIf { it.isNotBlank() }
            ?: "Nenhum detalhe técnico salvo para esta tarefa (o histórico pode ter sido limpo)."
        val details = buildString {
            appendLine("Tarefa: ${task.title}")
            appendLine("URL: ${task.sourcePlaylistUrl ?: task.youtubeUrl}")
            appendLine("Modo: ${task.mode.name}")
            appendLine("Pasta: ${task.targetRelativePath.ifBlank { "Pasta Geral" }}")
            task.requestedQuality?.takeIf { it.isNotBlank() }?.let {
                appendLine("Qualidade: $it")
            }
            appendLine()
            append(summary)
        }
        return DiagnosticLogEntry(
            timestampEpochMs = task.createdAtEpochMs,
            severity = DiagnosticSeverity.ERROR,
            category = DiagnosticCategory.DOWNLOAD_EXTRACTOR,
            operation = "download(${task.mode.name})",
            summaryMessage = summary,
            technicalDetails = details,
            targetUrlOrPath = task.youtubeUrl,
            contextTitle = task.title,
            taskId = task.id,
            batchId = task.batchId
        )
    }
}
