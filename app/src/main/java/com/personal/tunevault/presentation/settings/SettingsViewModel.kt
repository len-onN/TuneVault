package com.personal.tunevault.presentation.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.domain.model.AudioFormat
import com.personal.tunevault.domain.model.VideoQuality
import com.personal.tunevault.domain.repository.MediaRepository
import com.personal.tunevault.domain.repository.PreferencesRepository
import com.personal.tunevault.domain.service.VideoExtractorGateway
import com.personal.tunevault.domain.usecase.ReconcileLibraryUseCase
import com.personal.tunevault.domain.usecase.download.UpdateExtractorUseCase
import com.personal.tunevault.domain.usecase.storage.ConfigureMonitoredRootUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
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
    private val videoExtractorGateway: VideoExtractorGateway
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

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
}
