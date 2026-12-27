package com.personal.tunevault.presentation.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.Player
import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.TimeFormatters
import com.personal.tunevault.domain.model.MediaChapter
import com.personal.tunevault.domain.model.PlaybackAudioTrack
import com.personal.tunevault.domain.model.RepeatMode
import com.personal.tunevault.domain.model.SegmentSource
import com.personal.tunevault.domain.model.SleepTimerOption
import com.personal.tunevault.domain.repository.ChapterRepository
import com.personal.tunevault.domain.service.PlaybackController
import com.personal.tunevault.domain.usecase.tracklist.ExtractOfflineChaptersFromDescriptionUseCase
import com.personal.tunevault.playback.controller.Media3PlayerProvider
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
class PlayerViewModel @Inject constructor(
    private val playbackController: PlaybackController,
    private val media3PlayerProvider: Media3PlayerProvider,
    private val chapterRepository: ChapterRepository,
    private val extractOfflineChaptersUseCase: ExtractOfflineChaptersFromDescriptionUseCase
) : ViewModel() {

    private val _uiState = MutableStateFlow(PlayerUiState(playbackState = playbackController.state.value))
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    val activePlayer: StateFlow<Player?> = media3PlayerProvider.activePlayer

    private var lastAutoSelectedMediaId: Long? = null

    init {
        playbackController.state
            .onEach { playback ->
                _uiState.update { current ->
                    val currentId = playback.currentItem?.id
                    val shouldAutoSwitch = currentId != null && currentId != lastAutoSelectedMediaId
                    val nextTab = if (shouldAutoSwitch) {
                        lastAutoSelectedMediaId = currentId
                        if (playback.chapters.isNotEmpty()) {
                            PlayerBottomTab.CHAPTERS
                        } else {
                            current.selectedTab
                        }
                    } else {
                        current.selectedTab
                    }
                    current.copy(
                        playbackState = playback,
                        selectedTab = nextTab,
                        showAudioTrackSheet = current.showAudioTrackSheet && playback.hasMultipleAudioTracks
                    )
                }
            }
            .launchIn(viewModelScope)
    }

    fun onPlayPause() = playbackController.playPause()

    fun onSeekTo(positionMs: Long) = playbackController.seekTo(positionMs)

    fun onSeekBy(deltaMs: Long) = playbackController.seekBy(deltaMs)

    fun onSkipPrevious() = playbackController.skipToPrevious()

    fun onSkipNext() = playbackController.skipToNext()

    fun onSkipToQueueIndex(index: Int) = playbackController.skipToQueueIndex(index)

    fun onToggleShuffle() {
        val next = !_uiState.value.playbackState.shuffleEnabled
        playbackController.setShuffleEnabled(next)
    }

    fun onCycleRepeatMode() {
        val next = when (_uiState.value.playbackState.repeatMode) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
        playbackController.setRepeatMode(next)
    }

    fun onSelectPlaybackSpeed(speed: Float) {
        playbackController.setPlaybackSpeed(speed)
        _uiState.update { it.copy(showSpeedSheet = false) }
    }

    fun onSelectSleepTimer(option: SleepTimerOption) {
        playbackController.setSleepTimer(option)
        _uiState.update {
            it.copy(
                showSleepTimerSheet = false,
                snackbarMessage = when (option) {
                    SleepTimerOption.Off -> "Sleep timer desativado."
                    SleepTimerOption.EndOfTrack -> "Reprodução será pausada ao fim da faixa."
                    is SleepTimerOption.Minutes -> "Sleep timer definido para ${option.minutes} min."
                }
            )
        }
    }

    fun onRemoveFromQueue(index: Int) = playbackController.removeFromQueue(index)

    fun onMoveQueueItem(fromIndex: Int, toIndex: Int) =
        playbackController.moveQueueItem(fromIndex, toIndex)

    fun onSelectTab(tab: PlayerBottomTab) {
        _uiState.update { it.copy(selectedTab = tab) }
    }

    fun onToggleSpeedSheet(visible: Boolean) {
        _uiState.update { it.copy(showSpeedSheet = visible) }
    }

    fun onToggleSleepTimerSheet(visible: Boolean) {
        _uiState.update { it.copy(showSleepTimerSheet = visible) }
    }

    fun onToggleAudioTrackSheet(visible: Boolean) {
        _uiState.update { it.copy(showAudioTrackSheet = visible) }
    }

    fun onSelectAudioTrack(track: PlaybackAudioTrack) {
        val currentActiveId = _uiState.value.playbackState.activeAudioTrack?.id
        val didChange = currentActiveId != track.id
        if (didChange) {
            playbackController.selectAudioTrack(track.id)
        }
        _uiState.update { current ->
            current.copy(
                showAudioTrackSheet = false,
                snackbarMessage = if (didChange) {
                    "Áudio alterado para ${track.label}."
                } else {
                    current.snackbarMessage
                }
            )
        }
    }

    fun onSeekToChapter(chapter: MediaChapter) {
        playbackController.seekTo(chapter.startMs)
    }

    fun onOpenMarkCurrentMoment() {
        val positionMs = _uiState.value.playbackState.positionMs.coerceAtLeast(0L)
        _uiState.update {
            it.copy(
                selectedTab = PlayerBottomTab.CHAPTERS,
                chapterEditor = ChapterEditorState(
                    chapterId = null,
                    title = "",
                    timeText = TimeFormatters.formatDisplay(positionMs),
                    validationError = null
                )
            )
        }
    }

    fun onOpenEditChapter(chapter: MediaChapter) {
        _uiState.update {
            it.copy(
                chapterEditor = ChapterEditorState(
                    chapterId = chapter.id,
                    title = chapter.title,
                    timeText = TimeFormatters.formatDisplay(chapter.startMs),
                    validationError = null
                )
            )
        }
    }

    fun onChapterEditorTitleChanged(value: String) {
        _uiState.update { current ->
            current.copy(
                chapterEditor = current.chapterEditor?.copy(title = value, validationError = null)
            )
        }
    }

    fun onChapterEditorTimeChanged(value: String) {
        _uiState.update { current ->
            current.copy(
                chapterEditor = current.chapterEditor?.copy(timeText = value, validationError = null)
            )
        }
    }

    fun onDismissChapterEditor() {
        _uiState.update { it.copy(chapterEditor = null) }
    }

    fun onSaveChapter() {
        val state = _uiState.value
        val editor = state.chapterEditor ?: return
        val currentItem = state.playbackState.currentItem ?: return
        val totalDurationMs = maxOf(state.playbackState.durationMs, currentItem.durationMs)

        val parsedStartMs = TimeFormatters.parseToMillis(editor.timeText)
        if (parsedStartMs == null) {
            _uiState.update {
                it.copy(
                    chapterEditor = editor.copy(
                        validationError = "Use o formato MM:SS ou H:MM:SS."
                    )
                )
            }
            return
        }
        if (totalDurationMs > 0L && parsedStartMs >= totalDurationMs) {
            _uiState.update {
                it.copy(
                    chapterEditor = editor.copy(
                        validationError = "O tempo deve ser menor que ${TimeFormatters.formatDisplay(totalDurationMs)}."
                    )
                )
            }
            return
        }

        val cleanTitle = editor.title.trim()
        if (editor.isEditing && cleanTitle.isEmpty()) {
            _uiState.update {
                it.copy(
                    chapterEditor = editor.copy(
                        validationError = "Informe um título para o tópico."
                    )
                )
            }
            return
        }
        val finalTitle = cleanTitle.ifEmpty {
            "Marcador ${TimeFormatters.formatDisplay(parsedStartMs)}"
        }

        viewModelScope.launch {
            runCatching {
                val existing = state.playbackState.chapters.toMutableList()
                val updatedSource = if (editor.isEditing) {
                    existing.firstOrNull { it.id == editor.chapterId }?.source ?: SegmentSource.USER_MANUAL
                } else {
                    SegmentSource.USER_MANUAL
                }

                if (editor.isEditing) {
                    val idx = existing.indexOfFirst { it.id == editor.chapterId }
                    if (idx >= 0) {
                        existing[idx] = existing[idx].copy(
                            title = finalTitle,
                            startMs = parsedStartMs,
                            endMs = null,
                            source = updatedSource
                        )
                    } else {
                        existing += MediaChapter(
                            mediaId = currentItem.id,
                            title = finalTitle,
                            startMs = parsedStartMs,
                            endMs = null,
                            source = updatedSource
                        )
                    }
                } else {
                    existing += MediaChapter(
                        mediaId = currentItem.id,
                        title = finalTitle,
                        startMs = parsedStartMs,
                        endMs = null,
                        source = SegmentSource.USER_MANUAL
                    )
                }

                val normalized = normalizeChapterBoundaries(
                    mediaId = currentItem.id,
                    chapters = existing,
                    totalDurationMs = totalDurationMs.takeIf { it > 0L }
                )
                chapterRepository.replaceChapters(currentItem.id, normalized)
            }.onSuccess {
                _uiState.update {
                    it.copy(
                        chapterEditor = null,
                        selectedTab = PlayerBottomTab.CHAPTERS,
                        snackbarMessage = if (editor.isEditing) {
                            "Tópico atualizado."
                        } else {
                            "Marcador salvo em ${TimeFormatters.formatDisplay(parsedStartMs)}."
                        }
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        errorMessage = err.message ?: "Não foi possível salvar o marcador."
                    )
                }
            }
        }
    }

    fun onDeleteChapter(chapter: MediaChapter) {
        val currentItem = _uiState.value.playbackState.currentItem ?: return
        val totalDurationMs = maxOf(_uiState.value.playbackState.durationMs, currentItem.durationMs)
        viewModelScope.launch {
            runCatching {
                val remaining = _uiState.value.playbackState.chapters.filterNot { it.id == chapter.id }
                if (remaining.isEmpty()) {
                    chapterRepository.deleteChapter(chapter.id)
                } else {
                    val normalized = normalizeChapterBoundaries(
                        mediaId = currentItem.id,
                        chapters = remaining,
                        totalDurationMs = totalDurationMs.takeIf { it > 0L }
                    )
                    chapterRepository.replaceChapters(currentItem.id, normalized)
                }
            }.onSuccess {
                _uiState.update { it.copy(snackbarMessage = "Tópico removido.") }
            }.onFailure { err ->
                _uiState.update { it.copy(errorMessage = err.message ?: "Falha ao excluir tópico.") }
            }
        }
    }

    fun onExtractChaptersFromDescription() {
        val currentItem = _uiState.value.playbackState.currentItem ?: return
        if (_uiState.value.isExtractingChapters) return

        viewModelScope.launch {
            _uiState.update { it.copy(isExtractingChapters = true, errorMessage = null) }
            when (val result = extractOfflineChaptersUseCase(currentItem.id)) {
                is AppResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isExtractingChapters = false,
                            selectedTab = PlayerBottomTab.CHAPTERS,
                            snackbarMessage = "${result.data.size} tópicos extraídos da descrição offline."
                        )
                    }
                }
                is AppResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isExtractingChapters = false,
                            errorMessage = result.error.message
                        )
                    }
                }
            }
        }
    }

    fun onDismissSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    fun onDismissError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    companion object {
        /**
         * Sorts chapters chronologically and recomputes contiguous `endMs` boundaries so
         * `PlaybackState.activeChapter` always highlights the right topic.
         */
        internal fun normalizeChapterBoundaries(
            mediaId: Long,
            chapters: List<MediaChapter>,
            totalDurationMs: Long?
        ): List<MediaChapter> {
            val sorted = chapters.sortedWith(compareBy<MediaChapter> { it.startMs }.thenBy { it.orderIndex })
            return sorted.mapIndexed { index, chapter ->
                val nextStart = sorted.getOrNull(index + 1)?.startMs
                val endMs = when {
                    nextStart != null && nextStart > chapter.startMs -> nextStart
                    nextStart == null && totalDurationMs != null && totalDurationMs > chapter.startMs -> totalDurationMs
                    else -> null
                }
                chapter.copy(
                    mediaId = mediaId,
                    endMs = endMs,
                    orderIndex = index
                )
            }
        }
    }
}
