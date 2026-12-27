package com.personal.tunevault.presentation.player

import com.personal.tunevault.domain.model.PlaybackState

enum class PlayerBottomTab(val label: String) {
    QUEUE("Fila"),
    CHAPTERS("Índice")
}

data class ChapterEditorState(
    val chapterId: Long? = null,
    val title: String = "",
    val timeText: String = "",
    val validationError: String? = null
) {
    val isEditing: Boolean
        get() = chapterId != null
}

data class PlayerUiState(
    val playbackState: PlaybackState = PlaybackState(),
    val selectedTab: PlayerBottomTab = PlayerBottomTab.QUEUE,
    val isExtractingChapters: Boolean = false,
    val chapterEditor: ChapterEditorState? = null,
    val showSpeedSheet: Boolean = false,
    val showSleepTimerSheet: Boolean = false,
    val showAudioTrackSheet: Boolean = false,
    val snackbarMessage: String? = null,
    val errorMessage: String? = null
)
