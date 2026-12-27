package com.personal.tunevault.presentation.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.domain.model.AudioFormat
import com.personal.tunevault.domain.model.DiagnosticLogEntry
import com.personal.tunevault.domain.model.VideoQuality
import com.personal.tunevault.domain.repository.DiagnosticLogRepository
import com.personal.tunevault.domain.repository.MediaRepository
import com.personal.tunevault.domain.repository.PreferencesRepository
import com.personal.tunevault.domain.service.VideoExtractorGateway
import com.personal.tunevault.domain.usecase.ReconcileLibraryUseCase
import com.personal.tunevault.domain.usecase.download.UpdateExtractorUseCase
import com.personal.tunevault.domain.usecase.storage.AuditLibraryAudioQualityUseCase
import com.personal.tunevault.domain.usecase.storage.ConfigureMonitoredRootUseCase
import com.personal.tunevault.domain.util.DiagnosticReportFormatter
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val preferencesRepository: PreferencesRepository,
    private val mediaRepository: MediaRepository,
    private val configureMonitoredRootUseCase: ConfigureMonitoredRootUseCase,
    private val reconcileLibraryUseCase: ReconcileLibraryUseCase,
    private val updateExtractorUseCase: UpdateExtractorUseCase,
    private val videoExtractorGateway: VideoExtractorGateway,
    private val diagnosticLogRepository: DiagnosticLogRepository,
    private val auditLibraryAudioQualityUseCase: AuditLibraryAudioQualityUseCase
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    private var audioAuditJob: Job? = null

    init {
        combine(
            preferencesRepository.observePreferences(),
            mediaRepository.observeMonitoredRoots()
        ) { prefs, roots ->
            prefs to roots
        }
            .onEach { (prefs, roots) ->
                _uiState.update { state ->
                    state.copy(
                        monitoredRoots = roots,
                        primaryRootUri = prefs.primaryRootUri,
                        defaultVideoQuality = prefs.defaultVideoQuality,
                        defaultAudioFormat = prefs.defaultAudioFormat,
                        ytDlpVersion = prefs.ytDlpVersion ?: state.ytDlpVersion
                    )
                }
            }
            .launchIn(viewModelScope)

        diagnosticLogRepository.observeLogs(category = null)
            .onEach { logs ->
                _uiState.update { state -> state.copy(diagnosticLogs = logs) }
            }
            .launchIn(viewModelScope)

        mediaRepository.observeMissingAudioQualityCount()
            .onEach { pendingCount ->
                _uiState.update { state -> state.copy(pendingAudioAuditCount = pendingCount) }
            }
            .launchIn(viewModelScope)

        viewModelScope.launch {
            val prefs = preferencesRepository.getPreferences()
            if (prefs.ytDlpVersion.isNullOrBlank()) {
                val detectedVersion = videoExtractorGateway.getExtractorVersion()
                if (!detectedVersion.isNullOrBlank()) {
                    _uiState.update { it.copy(ytDlpVersion = detectedVersion) }
                }
            }
        }
    }

    fun onPrimaryRootPicked(treeUri: String?) {
        if (treeUri.isNullOrBlank()) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isUpdatingRoots = true,
                    storageErrorMessage = null,
                    storageInfoMessage = null
                )
            }
            when (val result = configureMonitoredRootUseCase.setPrimaryRoot(treeUri)) {
                is AppResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isUpdatingRoots = false,
                            storageInfoMessage = "Pasta principal atualizada para \"${result.data.displayName}\"."
                        )
                    }
                }
                is AppResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isUpdatingRoots = false,
                            storageErrorMessage = result.error.message
                        )
                    }
                }
            }
        }
    }

    fun onExtraRootPicked(treeUri: String?) {
        if (treeUri.isNullOrBlank()) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isUpdatingRoots = true,
                    storageErrorMessage = null,
                    storageInfoMessage = null
                )
            }
            when (val result = configureMonitoredRootUseCase.addExtraRoot(treeUri)) {
                is AppResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isUpdatingRoots = false,
                            storageInfoMessage = "Pasta \"${result.data.displayName}\" adicionada ao monitoramento."
                        )
                    }
                }
                is AppResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isUpdatingRoots = false,
                            storageErrorMessage = result.error.message
                        )
                    }
                }
            }
        }
    }

    fun onPromoteToPrimaryRoot(rootId: Long) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isUpdatingRoots = true,
                    storageErrorMessage = null,
                    storageInfoMessage = null
                )
            }
            when (val result = configureMonitoredRootUseCase.promoteToPrimaryRoot(rootId)) {
                is AppResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isUpdatingRoots = false,
                            storageInfoMessage = "\"${result.data.displayName}\" agora é a pasta principal."
                        )
                    }
                }
                is AppResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isUpdatingRoots = false,
                            storageErrorMessage = result.error.message
                        )
                    }
                }
            }
        }
    }

    fun onRemoveMonitoredRoot(rootId: Long) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isUpdatingRoots = true,
                    storageErrorMessage = null,
                    storageInfoMessage = null
                )
            }
            when (val result = configureMonitoredRootUseCase.removeMonitoredRoot(rootId)) {
                is AppResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isUpdatingRoots = false,
                            storageInfoMessage = "Pasta removida do monitoramento (arquivos físicos mantidos)."
                        )
                    }
                }
                is AppResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isUpdatingRoots = false,
                            storageErrorMessage = result.error.message
                        )
                    }
                }
            }
        }
    }

    fun onScanAndReconcile() {
        if (_uiState.value.isScanning) return
        viewModelScope.launch {
            _uiState.update { it.copy(isScanning = true, scanErrorMessage = null) }
            when (val result = reconcileLibraryUseCase()) {
                is AppResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isScanning = false,
                            lastReconciliationReport = result.data,
                            scanErrorMessage = null
                        )
                    }
                }
                is AppResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isScanning = false,
                            scanErrorMessage = result.error.message
                        )
                    }
                }
            }
        }
    }

    fun onSelectDefaultVideoQuality(quality: VideoQuality) {
        viewModelScope.launch {
            preferencesRepository.setDefaultVideoQuality(quality)
        }
    }

    fun onSelectDefaultAudioFormat(format: AudioFormat) {
        viewModelScope.launch {
            preferencesRepository.setDefaultAudioFormat(format)
        }
    }

    fun onStartAudioQualityAudit() {
        if (_uiState.value.isAuditingAudioQuality) return
        audioAuditJob?.cancel()
        audioAuditJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isAuditingAudioQuality = true,
                    audioAuditProgressCurrent = 0,
                    audioAuditProgressTotal = it.pendingAudioAuditCount,
                    audioAuditCurrentTitle = null,
                    audioAuditErrorMessage = null
                )
            }
            try {
                auditLibraryAudioQualityUseCase().collect { progress ->
                    val report = progress.report
                    if (report != null) {
                        _uiState.update {
                            it.copy(
                                isAuditingAudioQuality = false,
                                audioAuditProgressCurrent = progress.currentIndex,
                                audioAuditProgressTotal = progress.totalCount,
                                audioAuditCurrentTitle = null,
                                lastAudioAuditReport = report,
                                audioAuditErrorMessage = null
                            )
                        }
                    } else {
                        _uiState.update {
                            it.copy(
                                audioAuditProgressCurrent = progress.currentIndex,
                                audioAuditProgressTotal = progress.totalCount,
                                audioAuditCurrentTitle = progress.currentTitle
                            )
                        }
                    }
                }
            } catch (e: CancellationException) {
                _uiState.update {
                    it.copy(
                        isAuditingAudioQuality = false,
                        audioAuditCurrentTitle = null
                    )
                }
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isAuditingAudioQuality = false,
                        audioAuditCurrentTitle = null,
                        audioAuditErrorMessage = e.message ?: "Falha ao auditar qualidade de áudio."
                    )
                }
            } finally {
                audioAuditJob = null
            }
        }
    }

    fun onCancelAudioQualityAudit() {
        audioAuditJob?.cancel()
        audioAuditJob = null
        _uiState.update {
            it.copy(
                isAuditingAudioQuality = false,
                audioAuditCurrentTitle = null
            )
        }
    }

    fun onDismissAudioAuditError() {
        _uiState.update { it.copy(audioAuditErrorMessage = null) }
    }

    fun onUpdateExtractor() {
        if (_uiState.value.isUpdatingExtractor) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isUpdatingExtractor = true,
                    extractorErrorMessage = null,
                    extractorUpdateStatus = null
                )
            }
            when (val result = updateExtractorUseCase()) {
                is AppResult.Success -> {
                    _uiState.update { state ->
                        state.copy(
                            isUpdatingExtractor = false,
                            extractorUpdateStatus = result.data,
                            ytDlpVersion = result.data.version ?: state.ytDlpVersion,
                            extractorErrorMessage = null
                        )
                    }
                }
                is AppResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isUpdatingExtractor = false,
                            extractorErrorMessage = result.error.message
                        )
                    }
                }
            }
        }
    }

    fun onDismissStorageError() {
        _uiState.update { it.copy(storageErrorMessage = null) }
    }

    fun onDismissStorageInfo() {
        _uiState.update { it.copy(storageInfoMessage = null) }
    }

    fun onDismissScanError() {
        _uiState.update { it.copy(scanErrorMessage = null) }
    }

    fun onDismissExtractorFeedback() {
        _uiState.update {
            it.copy(
                extractorUpdateStatus = null,
                extractorErrorMessage = null
            )
        }
    }

    fun onSelectDiagnosticFilter(filter: DiagnosticFilter) {
        _uiState.update { it.copy(selectedDiagnosticFilter = filter) }
    }

    fun onOpenDiagnosticDetail(entry: DiagnosticLogEntry) {
        _uiState.update { it.copy(selectedDiagnosticEntry = entry) }
    }

    fun onDismissDiagnosticDetail() {
        _uiState.update { it.copy(selectedDiagnosticEntry = null) }
    }

    fun formatDiagnosticReport(
        appVersion: String,
        sdkInt: Int,
        timestampFormatter: (Long) -> String = DiagnosticReportFormatter::formatUtcTimestamp
    ): String {
        val state = _uiState.value
        return DiagnosticReportFormatter.formatReport(
            entries = state.filteredDiagnosticLogs,
            appVersion = appVersion,
            sdkInt = sdkInt,
            extractorVersion = state.ytDlpVersion,
            hasPrimaryRoot = !state.primaryRootUri.isNullOrBlank(),
            timestampFormatter = timestampFormatter
        )
    }

    fun onDiagnosticReportCopied() {
        _uiState.update { it.copy(diagnosticInfoMessage = "Relatório de diagnóstico copiado.") }
    }

    fun onDiagnosticDetailCopied() {
        _uiState.update { it.copy(diagnosticInfoMessage = "Diagnóstico copiado.") }
    }

    fun onClearDiagnosticLogs() {
        viewModelScope.launch {
            diagnosticLogRepository.clearAll()
            _uiState.update {
                it.copy(
                    selectedDiagnosticEntry = null,
                    diagnosticInfoMessage = "Histórico de diagnóstico limpo."
                )
            }
        }
    }

    fun onDismissDiagnosticInfo() {
        _uiState.update { it.copy(diagnosticInfoMessage = null) }
    }
}
