package com.personal.tunevault.presentation.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.domain.repository.MediaRepository
import com.personal.tunevault.domain.repository.PreferencesRepository
import com.personal.tunevault.domain.usecase.ReconcileLibraryUseCase
import com.personal.tunevault.domain.usecase.storage.ConfigureMonitoredRootUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val configureMonitoredRootUseCase: ConfigureMonitoredRootUseCase,
    private val reconcileLibraryUseCase: ReconcileLibraryUseCase,
    private val preferencesRepository: PreferencesRepository,
    private val mediaRepository: MediaRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(OnboardingUiState())
    val uiState: StateFlow<OnboardingUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val prefs = preferencesRepository.getPreferences()
            val primaryRoot = mediaRepository.getMonitoredRootsSnapshot()
                .firstOrNull { it.isPrimaryRoot }
            if (primaryRoot != null) {
                _uiState.update { state ->
                    if (state.selectedRootUri == null) {
                        state.copy(
                            selectedRootUri = primaryRoot.treeUri,
                            selectedRootName = primaryRoot.displayName
                        )
                    } else {
                        state
                    }
                }
            } else if (!prefs.primaryRootUri.isNullOrBlank()) {
                _uiState.update { state ->
                    if (state.selectedRootUri == null) {
                        state.copy(selectedRootUri = prefs.primaryRootUri)
                    } else {
                        state
                    }
                }
            }
        }
    }

    fun syncNotificationEnvironment(
        requiresRuntimePermission: Boolean,
        isGranted: Boolean
    ) {
        _uiState.update {
            it.copy(
                requiresNotificationPermission = requiresRuntimePermission,
                notificationPermissionGranted = isGranted,
                notificationPermissionSkipped = if (isGranted) false else it.notificationPermissionSkipped
            )
        }
    }

    fun onNotificationPermissionResult(granted: Boolean) {
        _uiState.update {
            it.copy(
                notificationPermissionGranted = granted,
                notificationPermissionSkipped = !granted
            )
        }
    }

    fun onSkipNotifications() {
        _uiState.update { it.copy(notificationPermissionSkipped = true) }
    }

    fun onFolderPicked(treeUri: String?) {
        if (treeUri.isNullOrBlank()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isPersistingRoot = true, errorMessage = null) }
            when (val result = configureMonitoredRootUseCase.setPrimaryRoot(treeUri)) {
                is AppResult.Success -> {
                    _uiState.update {
                        it.copy(
                            selectedRootUri = result.data.treeUri,
                            selectedRootName = result.data.displayName,
                            isPersistingRoot = false,
                            errorMessage = null
                        )
                    }
                }
                is AppResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isPersistingRoot = false,
                            errorMessage = result.error.message
                        )
                    }
                }
            }
        }
    }

    fun onCompleteOnboarding(onFinished: () -> Unit) {
        val current = _uiState.value
        if (!current.canFinish) {
            if (!current.hasValidRoot) {
                _uiState.update {
                    it.copy(errorMessage = "Selecione uma pasta pública antes de continuar.")
                }
            }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isFinishing = true, errorMessage = null) }
            // Best-effort initial scan imports existing media inside the chosen folder (RN-D04).
            reconcileLibraryUseCase()
            preferencesRepository.setOnboardingCompleted(true)
            _uiState.update { it.copy(isFinishing = false) }
            onFinished()
        }
    }

    fun onDismissError() {
        _uiState.update { it.copy(errorMessage = null) }
    }
}
