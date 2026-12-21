package com.personal.tunevault.presentation.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.tunevault.domain.model.PlaybackState
import com.personal.tunevault.domain.repository.PreferencesRepository
import com.personal.tunevault.domain.service.PlaybackController
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface AppEntryState {
    data object Loading : AppEntryState
    data object NeedsOnboarding : AppEntryState
    data object Ready : AppEntryState
}

@HiltViewModel
class TuneVaultAppViewModel @Inject constructor(
    preferencesRepository: PreferencesRepository,
    private val playbackController: PlaybackController
) : ViewModel() {

    init {
        // Reconnect to PlaybackService on launch so the Mini-Player reflects active background audio.
        viewModelScope.launch {
            runCatching { playbackController.connect() }
        }
    }

    val entryState: StateFlow<AppEntryState> = preferencesRepository.observePreferences()
        .map { prefs ->
            if (!prefs.onboardingCompleted || prefs.primaryRootUri.isNullOrBlank()) {
                AppEntryState.NeedsOnboarding
            } else {
                AppEntryState.Ready
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = AppEntryState.Loading
        )

    val playbackState: StateFlow<PlaybackState> = playbackController.state

    fun onPlayPause() = playbackController.playPause()

    fun onSkipPrevious() = playbackController.skipToPrevious()

    fun onSkipNext() = playbackController.skipToNext()
}
