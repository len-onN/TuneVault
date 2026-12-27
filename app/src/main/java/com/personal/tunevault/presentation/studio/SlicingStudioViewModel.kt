package com.personal.tunevault.presentation.studio

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.TimeFormatters
import com.personal.tunevault.domain.model.AlbumReleaseSummary
import com.personal.tunevault.domain.model.AudioFormat
import com.personal.tunevault.domain.model.MediaItem
import com.personal.tunevault.domain.model.MediaType
import com.personal.tunevault.domain.model.SegmentBoundaryMode
import com.personal.tunevault.domain.model.SegmentEditOutcome
import com.personal.tunevault.domain.model.SegmentSource
import com.personal.tunevault.domain.model.SliceSegment
import com.personal.tunevault.domain.model.SlicingDraft
import com.personal.tunevault.domain.model.SlicingTimeline
import com.personal.tunevault.domain.model.TimeSegment
import com.personal.tunevault.domain.model.TracklistCandidate
import com.personal.tunevault.domain.model.TracklistQuery
import com.personal.tunevault.domain.repository.ChapterRepository
import com.personal.tunevault.domain.repository.MediaRepository
import com.personal.tunevault.domain.repository.PlaylistRepository
import com.personal.tunevault.domain.repository.PreferencesRepository
import com.personal.tunevault.domain.repository.SlicingDraftRepository
import com.personal.tunevault.domain.service.AlbumSliceScheduler
import com.personal.tunevault.domain.service.AlbumSliceWorkState
import com.personal.tunevault.domain.service.EnqueueAlbumSliceParams
import com.personal.tunevault.domain.service.PlaybackController
import com.personal.tunevault.domain.service.ReleaseCatalogGateway
import com.personal.tunevault.domain.service.StorageGateway
import com.personal.tunevault.domain.usecase.slice.DetectAudioSilencesUseCase
import com.personal.tunevault.domain.usecase.slice.SaveTimelineAsChaptersSpec
import com.personal.tunevault.domain.usecase.slice.SaveTimelineAsChaptersUseCase
import com.personal.tunevault.domain.usecase.storage.AuditLibraryAudioQualityUseCase
import com.personal.tunevault.domain.usecase.storage.DeleteFolderUseCase
import com.personal.tunevault.domain.usecase.storage.RenameFolderUseCase
import com.personal.tunevault.domain.usecase.tracklist.DiscoverTracklistsUseCase
import com.personal.tunevault.domain.util.AudioQualityClassifier
import com.personal.tunevault.domain.util.FolderPathUtils
import com.personal.tunevault.domain.util.TimestampParser
import com.personal.tunevault.domain.util.YoutubeUrlSanitizer
import com.personal.tunevault.playback.controller.PreviewMode
import com.personal.tunevault.playback.controller.PreviewTransitionController
import com.personal.tunevault.presentation.common.FolderDeletePromptState
import com.personal.tunevault.presentation.common.computeVirtualOnlyFolders
import com.personal.tunevault.presentation.common.deleteVirtualFolderSet
import com.personal.tunevault.presentation.common.hasSiblingFolderConflict
import com.personal.tunevault.presentation.common.inspectVirtualSubfolder
import com.personal.tunevault.presentation.common.isVirtualOnlyFolder
import com.personal.tunevault.presentation.common.rewriteVirtualFolderSet
import com.personal.tunevault.presentation.common.validateRelativeFolderPath
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.Locale
import javax.inject.Inject
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
class SlicingStudioViewModel @Inject constructor(
    private val slicingDraftRepository: SlicingDraftRepository,
    private val mediaRepository: MediaRepository,
    private val chapterRepository: ChapterRepository,
    private val playlistRepository: PlaylistRepository,
    private val preferencesRepository: PreferencesRepository,
    private val storageGateway: StorageGateway,
    private val discoverTracklistsUseCase: DiscoverTracklistsUseCase,
    private val releaseCatalogGateway: ReleaseCatalogGateway,
    private val detectAudioSilencesUseCase: DetectAudioSilencesUseCase,
    private val saveTimelineAsChaptersUseCase: SaveTimelineAsChaptersUseCase,
    private val albumSliceScheduler: AlbumSliceScheduler,
    private val previewController: PreviewTransitionController,
    private val playbackController: PlaybackController,
    private val renameFolderUseCase: RenameFolderUseCase,
    private val deleteFolderUseCase: DeleteFolderUseCase
) : ViewModel() {

    private val _uiState = MutableStateFlow(SlicingStudioUiState())
    val uiState: StateFlow<SlicingStudioUiState> = _uiState.asStateFlow()

    private val undoStack = ArrayDeque<SlicingTimeline>()
    private val detectedSilencesCache = mutableMapOf<String, List<LongRange>>()

    private var autoSaveJob: Job? = null
    private var musicBrainzJob: Job? = null
    private var sliceWorkObserverJob: Job? = null
    private var observedSliceSawRunning = false
    private var sliceEnqueuedInCurrentEditor = false
    private var lastLoadedRootUri: String? = null
    private var safSubfolders: List<String> = emptyList()
    private var stagedFolders = emptySet<String>()

    init {
        slicingDraftRepository.observeDrafts()
            .onEach { drafts ->
                _uiState.update { it.copy(drafts = drafts) }
            }
            .launchIn(viewModelScope)

        mediaRepository.observeAllMedia(mediaTypeFilter = null, includeMissing = false)
            .onEach { items ->
                _uiState.update { state ->
                    val dbFolders = items.map { it.relativePath }
                    val mergedFolders = buildFolderList(dbFolders = dbFolders)
                    state.copy(
                        libraryMedia = items,
                        availableFolders = mergedFolders,
                        stagedFolders = computeVirtualOnlyFolders(dbFolders + safSubfolders, stagedFolders)
                    )
                }
            }
            .launchIn(viewModelScope)

        playlistRepository.observePlaylists()
            .onEach { playlists ->
                _uiState.update { it.copy(availablePlaylists = playlists) }
            }
            .launchIn(viewModelScope)

        preferencesRepository.observePreferences()
            .onEach { prefs ->
                val rootUri = prefs.primaryRootUri
                _uiState.update { it.copy(primaryRootUri = rootUri) }
                if (!rootUri.isNullOrBlank() && rootUri != lastLoadedRootUri) {
                    lastLoadedRootUri = rootUri
                    refreshSafSubfolders(rootUri)
                }
            }
            .launchIn(viewModelScope)

        previewController.state
            .onEach { preview ->
                _uiState.update { current ->
                    val resolvedRealMs = preview.durationMs.takeIf { it > 0L } ?: current.realAudioDurationMs
                    val adjustedTimeline = if (
                        current.viewMode == StudioViewMode.EDITOR &&
                        preview.durationMs > 0L &&
                        preview.durationMs != current.timeline.totalDurationMs
                    ) {
                        if (preview.durationMs > current.timeline.totalDurationMs) {
                            SlicingTimeline(
                                totalDurationMs = preview.durationMs,
                                segments = current.timeline.segments
                            )
                        } else {
                            buildSafeTimeline(
                                segments = current.timeline.segments,
                                totalDurationMs = preview.durationMs,
                                clampToRealAudio = true
                            )
                        }
                    } else {
                        current.timeline
                    }
                    current.copy(
                        previewState = preview,
                        realAudioDurationMs = resolvedRealMs,
                        timeline = adjustedTimeline
                    )
                }
            }
            .launchIn(viewModelScope)
    }

    // -------------------------------------------------------------------------
    // Project Hub & Lifecycle
    // -------------------------------------------------------------------------

    fun openDraft(draftId: Long) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingDraft = true, errorMessage = null) }
            val draft = slicingDraftRepository.getDraftById(draftId)
            if (draft == null) {
                _uiState.update {
                    it.copy(
                        isLoadingDraft = false,
                        errorMessage = "Rascunho de fatiamento não encontrado."
                    )
                }
                return@launch
            }
            activateDraft(draft)
        }
    }

    fun openLibraryMediaInStudio(mediaId: Long) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoadingDraft = true,
                    errorMessage = null,
                    libraryPickerDialog = LibraryMediaPickerDialogState(isVisible = false)
                )
            }
            val media = mediaRepository.getMediaById(mediaId)
            if (media == null) {
                _uiState.update {
                    it.copy(
                        isLoadingDraft = false,
                        errorMessage = "Mídia não encontrada na biblioteca."
                    )
                }
                return@launch
            }

            val existingDraft = slicingDraftRepository.getDraftBySourceFile(media.documentUri)
            if (existingDraft != null) {
                activateDraft(existingDraft, knownMedia = media)
                return@launch
            }

            val initialSegments = buildInitialSegmentsFromLibraryMedia(media)
            val newDraft = SlicingDraft(
                sourceFilePath = media.documentUri,
                sourceYoutubeUrl = media.sourceYoutubeId?.takeIf { it.isNotBlank() }?.let { id ->
                    "https://www.youtube.com/watch?v=$id"
                },
                albumTitle = media.album?.takeIf { it.isNotBlank() } ?: media.title,
                artistName = media.artist,
                coverArtPath = media.thumbnailPath,
                targetRelativePath = media.relativePath,
                createPlaylist = true,
                segments = initialSegments,
                updatedAtEpochMs = System.currentTimeMillis()
            )
            val draftId = slicingDraftRepository.upsertDraft(newDraft)
            activateDraft(newDraft.copy(id = draftId), knownMedia = media)
        }
    }

    private suspend fun activateDraft(
        draft: SlicingDraft,
        knownMedia: MediaItem? = null
    ) {
        autoSaveJob?.cancel()
        undoStack.clear()

        val linkedMedia = knownMedia ?: mediaRepository.getMediaByDocumentUri(draft.sourceFilePath)
        val extractedMeta = when (val meta = storageGateway.extractLocalMetadata(draft.sourceFilePath)) {
            is AppResult.Success -> meta.data
            is AppResult.Failure -> null
        }
        val metadataDurationMs = extractedMeta?.durationMs ?: 0L
        val resolvedAudioCodec = AudioQualityClassifier.normalizeCodec(linkedMedia?.audioCodec)
            ?: AudioQualityClassifier.normalizeCodec(extractedMeta?.audioCodec)
        val resolvedAudioBitrateKbps = linkedMedia?.audioBitrateKbps?.takeIf { it > 0 }
            ?: extractedMeta?.audioBitrateKbps?.takeIf { it > 0 }

        val updatedLinkedMedia = if (
            linkedMedia != null &&
            linkedMedia.id > 0L &&
            linkedMedia.mediaType == MediaType.AUDIO &&
            linkedMedia.audioCodec == null &&
            linkedMedia.audioBitrateKbps == null &&
            extractedMeta != null
        ) {
            val persistCodec = resolvedAudioCodec ?: AuditLibraryAudioQualityUseCase.deriveFallbackCodec(linkedMedia)
            runCatching {
                mediaRepository.updateAudioQuality(
                    mediaId = linkedMedia.id,
                    audioCodec = persistCodec,
                    audioBitrateKbps = resolvedAudioBitrateKbps
                )
            }
            linkedMedia.copy(
                audioCodec = persistCodec,
                audioBitrateKbps = resolvedAudioBitrateKbps
            )
        } else {
            linkedMedia
        }

        val knownAudioMs = maxOf(updatedLinkedMedia?.durationMs ?: 0L, metadataDurationMs)
        val maxSegmentEndMs = draft.segments.maxOfOrNull { it.endMs } ?: 0L
        val resolvedTotalMs = if (knownAudioMs > 0L) knownAudioMs else maxSegmentEndMs

        val safeTimeline = buildSafeTimeline(
            segments = draft.segments,
            totalDurationMs = resolvedTotalMs,
            clampToRealAudio = knownAudioMs > 0L
        )
        _uiState.update {
            it.copy(
                viewMode = StudioViewMode.EDITOR,
                activeDraft = draft,
                linkedLibraryMedia = updatedLinkedMedia,
                sourceAudioCodec = resolvedAudioCodec,
                sourceAudioBitrateKbps = resolvedAudioBitrateKbps,
                realAudioDurationMs = knownAudioMs,
                timeline = safeTimeline,
                focusedTransitionIndex = 0,
                cascadeEnabled = if (safeTimeline.hasReferenceDurations) true else it.cascadeEnabled,
                calibrationControls = CalibrationControlsState(),
                undoCount = 0,
                lastSegmentSource = if (safeTimeline.hasReferenceDurations) {
                    SegmentSource.MUSICBRAINZ
                } else {
                    inferInitialSource(updatedLinkedMedia, draft.segments)
                },
                isLoadingDraft = false,
                sliceWorkState = AlbumSliceWorkState.Idle,
                errorMessage = null
            )
        }

        previewController.loadSource(draft.sourceFilePath, knownAudioMs)
        startObservingSliceWork(draft.id)
    }

    fun closeActiveDraft() {
        viewModelScope.launch {
            flushDraftNow()
            musicBrainzJob?.cancel()
            previewController.pause()
            sliceWorkObserverJob?.cancel()
            sliceEnqueuedInCurrentEditor = false
            observedSliceSawRunning = false
            undoStack.clear()
            _uiState.update {
                it.copy(
                    viewMode = StudioViewMode.HUB,
                    activeDraft = null,
                    linkedLibraryMedia = null,
                    sourceAudioCodec = null,
                    sourceAudioBitrateKbps = null,
                    realAudioDurationMs = 0L,
                    timeline = SlicingTimeline(totalDurationMs = 0L, segments = emptyList()),
                    calibrationControls = CalibrationControlsState(),
                    undoCount = 0,
                    sliceWorkState = AlbumSliceWorkState.Idle
                )
            }
        }
    }

    fun deleteDraft(draftId: Long) {
        viewModelScope.launch {
            if (_uiState.value.activeDraft?.id == draftId) {
                autoSaveJob?.cancel()
                previewController.pause()
                sliceWorkObserverJob?.cancel()
                undoStack.clear()
                _uiState.update {
                    it.copy(
                        viewMode = StudioViewMode.HUB,
                        activeDraft = null,
                        linkedLibraryMedia = null,
                        sourceAudioCodec = null,
                        sourceAudioBitrateKbps = null,
                        timeline = SlicingTimeline(0L, emptyList()),
                        undoCount = 0
                    )
                }
            }
            slicingDraftRepository.deleteDraft(draftId)
            _uiState.update { it.copy(snackbarMessage = "Rascunho removido.") }
        }
    }

    fun onOpenLibraryPicker() {
        _uiState.update { it.copy(libraryPickerDialog = LibraryMediaPickerDialogState(isVisible = true)) }
    }

    fun onDismissLibraryPicker() {
        _uiState.update { it.copy(libraryPickerDialog = LibraryMediaPickerDialogState(isVisible = false)) }
    }

    fun onLibraryPickerQueryChanged(query: String) {
        _uiState.update {
            it.copy(libraryPickerDialog = it.libraryPickerDialog.copy(searchQuery = query))
        }
    }

    // -------------------------------------------------------------------------
    // Draft Metadata
    // -------------------------------------------------------------------------

    fun onOpenMetadataDialog() {
        val draft = _uiState.value.activeDraft ?: return
        _uiState.update {
            it.copy(
                metadataDialog = DraftMetadataDialogState(
                    isVisible = true,
                    albumTitle = draft.albumTitle,
                    artistName = draft.artistName.orEmpty(),
                    coverArtPath = draft.coverArtPath.orEmpty()
                )
            )
        }
    }

    fun onDismissMetadataDialog() {
        _uiState.update { it.copy(metadataDialog = DraftMetadataDialogState(isVisible = false)) }
    }

    fun onUpdateMetadataDraft(albumTitle: String, artistName: String, coverArtPath: String) {
        _uiState.update {
            it.copy(
                metadataDialog = it.metadataDialog.copy(
                    albumTitle = albumTitle,
                    artistName = artistName,
                    coverArtPath = coverArtPath
                )
            )
        }
    }

    fun onSaveMetadataDialog() {
        val draft = _uiState.value.activeDraft ?: return
        val dialog = _uiState.value.metadataDialog
        val updatedDraft = draft.copy(
            albumTitle = dialog.albumTitle.trim().ifEmpty { draft.albumTitle },
            artistName = dialog.artistName.trim().takeIf { it.isNotEmpty() },
            coverArtPath = dialog.coverArtPath.trim().takeIf { it.isNotEmpty() },
            updatedAtEpochMs = System.currentTimeMillis()
        )
        _uiState.update {
            it.copy(
                activeDraft = updatedDraft,
                metadataDialog = DraftMetadataDialogState(isVisible = false),
                snackbarMessage = "Metadados do projeto atualizados."
            )
        }
        scheduleAutoSave()
    }

    // -------------------------------------------------------------------------
    // Timeline Editing, Cascade & Immutable Undo Stack
    // -------------------------------------------------------------------------

    fun onToggleCascade(enabled: Boolean) {
        _uiState.update { it.copy(cascadeEnabled = enabled) }
    }

    fun onAdjustSegmentStart(index: Int, deltaMs: Long) {
        val state = _uiState.value
        val current = state.timeline
        if (index !in current.segments.indices) return
        val updated = current.adjustStart(
            index = index,
            deltaMs = deltaMs,
            cascade = state.cascadeEnabled
        )
        if (updated == current && deltaMs != 0L) {
            notifyBlockedBoundaryNudge(
                isStart = true,
                deltaMs = deltaMs,
                index = index,
                timeline = current,
                cascadeEnabled = state.cascadeEnabled
            )
            return
        }
        commitTimelineMutation(updated)
    }

    fun onAdjustSegmentEnd(index: Int, deltaMs: Long) {
        val state = _uiState.value
        val current = state.timeline
        if (index !in current.segments.indices) return
        val updated = current.adjustEnd(
            index = index,
            deltaMs = deltaMs,
            cascade = state.cascadeEnabled
        )
        if (updated == current && deltaMs != 0L) {
            notifyBlockedBoundaryNudge(
                isStart = false,
                deltaMs = deltaMs,
                index = index,
                timeline = current,
                cascadeEnabled = state.cascadeEnabled
            )
            return
        }
        commitTimelineMutation(updated)
    }

    private fun notifyBlockedBoundaryNudge(
        isStart: Boolean,
        deltaMs: Long,
        index: Int,
        timeline: SlicingTimeline,
        cascadeEnabled: Boolean
    ) {
        if (cascadeEnabled) return
        val target = timeline.segments.getOrNull(index) ?: return
        val message = when {
            isStart && deltaMs < 0L && index > 0 && target.startMs == timeline.segments[index - 1].endMs ->
                "Limite da faixa anterior (#${timeline.segments[index - 1].trackNumber}). Ative Propagar em Cascata ou toque em Editar."
            !isStart && deltaMs > 0L && index < timeline.segments.lastIndex && target.endMs == timeline.segments[index + 1].startMs ->
                "Limite da próxima faixa (#${timeline.segments[index + 1].trackNumber}). Ative Propagar em Cascata ou toque em Editar."
            else -> return
        }
        _uiState.update { it.copy(snackbarMessage = message) }
    }

    fun onAnchorSegmentStartAtPlayhead(index: Int) {
        val state = _uiState.value
        if (index !in state.timeline.segments.indices) return
        val playheadMs = state.previewState.positionMs
        val updated = state.timeline.anchorStartAt(
            index = index,
            playheadMs = playheadMs,
            cascade = state.cascadeEnabled
        )
        if (updated == state.timeline) return
        commitTimelineMutation(updated)
        val seg = updated.segments[index]
        _uiState.update {
            it.copy(
                snackbarMessage = "Início de #${seg.trackNumber} ancorado em ${TimeFormatters.formatPrecise(seg.startMs)}."
            )
        }
    }

    fun onToggleCalibrationExpanded() {
        _uiState.update { state ->
            state.copy(
                calibrationControls = state.calibrationControls.copy(
                    isExpanded = !state.calibrationControls.isExpanded
                )
            )
        }
    }

    fun onCalibrationInputsChanged(introSecondsText: String, gapSecondsText: String) {
        _uiState.update { state ->
            state.copy(
                calibrationControls = state.calibrationControls.copy(
                    introOffsetSecondsText = introSecondsText,
                    interTrackGapSecondsText = gapSecondsText
                )
            )
        }
    }

    fun onUsePlayheadAsCalibrationIntro() {
        val playheadMs = _uiState.value.previewState.positionMs.coerceAtLeast(0L)
        val formatted = String.format(Locale.US, "%.1f", playheadMs / 1_000.0)
        _uiState.update { state ->
            state.copy(
                calibrationControls = state.calibrationControls.copy(
                    introOffsetSecondsText = formatted
                )
            )
        }
    }

    fun onApplyReferenceCalibration() {
        val controls = _uiState.value.calibrationControls
        val introMs = parseNonNegativeSecondsToMs(controls.introOffsetSecondsText)
        val gapMs = parseNonNegativeSecondsToMs(controls.interTrackGapSecondsText)
        if (introMs == null || gapMs == null) {
            _uiState.update {
                it.copy(errorMessage = "Informe valores válidos em segundos (ex: 0, 3.5 ou 1.0) para offset e pausa.")
            }
            return
        }
        applyReferenceCalibration(introOffsetMs = introMs, interTrackGapMs = gapMs)
    }

    fun applyReferenceCalibration(introOffsetMs: Long, interTrackGapMs: Long) {
        val current = _uiState.value.timeline
        if (!current.hasReferenceDurations) return
        val updated = current.recalculateFromReferenceDurations(
            introOffsetMs = introOffsetMs.coerceAtLeast(0L),
            interTrackGapMs = interTrackGapMs.coerceAtLeast(0L)
        )
        if (updated == current) {
            _uiState.update {
                it.copy(snackbarMessage = "A timeline já corresponde ao offset e pausa informados.")
            }
            return
        }
        commitTimelineMutation(updated)
        _uiState.update {
            it.copy(
                snackbarMessage = "Faixas recalculadas (offset ${formatSecondsCompact(introOffsetMs)} • pausa ${formatSecondsCompact(interTrackGapMs)}). Use Desfazer se preferir."
            )
        }
    }

    fun onScaleTimelineToAudio(outroMarginMs: Long = 0L) {
        val current = _uiState.value.timeline
        if (current.segments.isEmpty() || current.totalDurationMs <= 0L) return
        val introMs = current.segments.first().startMs
        val updated = current.scaleToAudioDuration(
            introOffsetMs = introMs,
            outroMarginMs = outroMarginMs.coerceAtLeast(0L)
        )
        if (updated == current) {
            _uiState.update {
                it.copy(snackbarMessage = "As faixas já estão ajustadas proporcionalmente ao áudio.")
            }
            return
        }
        commitTimelineMutation(updated)
        _uiState.update {
            it.copy(
                snackbarMessage = "Durações ajustadas proporcionalmente ao áudio local. Use Desfazer se preferir."
            )
        }
    }

    fun onSplitSegment(index: Int) {
        val state = _uiState.value
        val segment = state.timeline.segments.getOrNull(index) ?: return
        val previewPos = state.previewState.positionMs
        val canSplitAtPlayhead = previewPos > segment.startMs + MIN_SPLIT_MARGIN_MS &&
            previewPos < segment.endMs - MIN_SPLIT_MARGIN_MS
        val splitPointMs = if (canSplitAtPlayhead) {
            previewPos
        } else {
            segment.startMs + (segment.durationMs / 2L)
        }
        if (splitPointMs <= segment.startMs || splitPointMs >= segment.endMs) {
            _uiState.update { it.copy(errorMessage = "Faixa muito curta para dividir.") }
            return
        }
        val updated = state.timeline.splitSegment(index = index, splitPointMs = splitPointMs)
        commitTimelineMutation(updated)
    }

    fun onMergeWithNext(index: Int) {
        val current = _uiState.value.timeline
        if (index !in 0 until current.segments.lastIndex) return
        val updated = current.mergeWithNext(index)
        commitTimelineMutation(updated)
    }

    fun onRemoveSegment(index: Int) {
        val current = _uiState.value.timeline
        if (index !in current.segments.indices) return
        val updated = current.removeSegment(index)
        commitTimelineMutation(updated)
    }

    fun onOpenAddSegmentDialog() {
        val state = _uiState.value
        val lastEnd = state.timeline.segments.lastOrNull()?.endMs ?: 0L
        val playhead = state.previewState.positionMs
        val startMs = if (playhead >= lastEnd && playhead < state.effectiveDurationMs) {
            playhead
        } else {
            lastEnd
        }
        val defaultEndMs = if (state.effectiveDurationMs > startMs) {
            minOf(state.effectiveDurationMs, startMs + DEFAULT_NEW_SEGMENT_DURATION_MS)
        } else {
            startMs + DEFAULT_NEW_SEGMENT_DURATION_MS
        }
        val resolvedAudioDurationMs = resolveKnownAudioDurationMs(state).takeIf { it > 0L }
            ?: state.timeline.totalDurationMs
        _uiState.update {
            it.copy(
                segmentEditorDialog = SegmentEditorDialogState(
                    isVisible = true,
                    editingIndex = null,
                    title = "Faixa ${state.timeline.segments.size + 1}",
                    startText = TimeFormatters.formatPrecise(startMs),
                    endText = TimeFormatters.formatPrecise(defaultEndMs),
                    cascadeFollowing = false,
                    prevSegmentEndMs = null,
                    nextSegmentStartMs = null,
                    audioDurationMs = resolvedAudioDurationMs
                )
            )
        }
    }

    fun onOpenEditSegmentDialog(index: Int) {
        val state = _uiState.value
        val segments = state.timeline.segments
        val segment = segments.getOrNull(index) ?: return
        val resolvedAudioDurationMs = resolveKnownAudioDurationMs(state).takeIf { it > 0L }
            ?: state.timeline.totalDurationMs
        _uiState.update {
            it.copy(
                segmentEditorDialog = SegmentEditorDialogState(
                    isVisible = true,
                    editingIndex = index,
                    title = segment.title,
                    startText = TimeFormatters.formatPrecise(segment.startMs),
                    endText = TimeFormatters.formatPrecise(segment.endMs),
                    cascadeFollowing = state.cascadeEnabled,
                    prevSegmentEndMs = segments.getOrNull(index - 1)?.endMs,
                    nextSegmentStartMs = segments.getOrNull(index + 1)?.startMs,
                    audioDurationMs = resolvedAudioDurationMs
                )
            )
        }
    }

    fun onDismissSegmentEditorDialog() {
        _uiState.update { it.copy(segmentEditorDialog = SegmentEditorDialogState(isVisible = false)) }
    }

    fun onSegmentEditorChanged(title: String, startText: String, endText: String) {
        _uiState.update {
            it.copy(
                segmentEditorDialog = it.segmentEditorDialog.copy(
                    title = title,
                    startText = startText,
                    endText = endText,
                    validationError = null
                )
            )
        }
    }

    fun onSegmentEditorCascadeChanged(enabled: Boolean) {
        _uiState.update {
            it.copy(
                segmentEditorDialog = it.segmentEditorDialog.copy(
                    cascadeFollowing = enabled,
                    validationError = null
                )
            )
        }
    }

    fun onUsePlayheadForSegmentEditorStart() {
        val playheadMs = _uiState.value.previewState.positionMs.coerceAtLeast(0L)
        _uiState.update { state ->
            if (!state.segmentEditorDialog.isVisible) return@update state
            state.copy(
                segmentEditorDialog = state.segmentEditorDialog.copy(
                    startText = TimeFormatters.formatPrecise(playheadMs),
                    validationError = null
                )
            )
        }
    }

    fun onUsePlayheadForSegmentEditorEnd() {
        val playheadMs = _uiState.value.previewState.positionMs.coerceAtLeast(0L)
        _uiState.update { state ->
            if (!state.segmentEditorDialog.isVisible) return@update state
            state.copy(
                segmentEditorDialog = state.segmentEditorDialog.copy(
                    endText = TimeFormatters.formatPrecise(playheadMs),
                    validationError = null
                )
            )
        }
    }

    fun onConfirmSegmentEditor() {
        val state = _uiState.value
        val dialog = state.segmentEditorDialog
        val startMs = TimeFormatters.parseToMillis(dialog.startText)
        val endMs = TimeFormatters.parseToMillis(dialog.endText)
        if (startMs == null || endMs == null) {
            _uiState.update {
                it.copy(
                    segmentEditorDialog = dialog.copy(
                        validationError = "Use formato válido (MM:SS, H:MM:SS, HH:MM:SS.d ou HH:MM:SS,d)."
                    )
                )
            }
            return
        }
        if (endMs <= startMs) {
            _uiState.update {
                it.copy(
                    segmentEditorDialog = dialog.copy(
                        validationError = "O tempo final deve ser maior que o inicial."
                    )
                )
            }
            return
        }

        val knownAudioMs = resolveKnownAudioDurationMs(state)
        if (knownAudioMs > 0L && endMs > knownAudioMs) {
            _uiState.update {
                it.copy(
                    segmentEditorDialog = dialog.copy(
                        validationError = "O tempo final não pode exceder a duração do áudio (${TimeFormatters.formatPrecise(knownAudioMs)})."
                    )
                )
            }
            return
        }

        val editingIndex = dialog.editingIndex
        val newTitle = dialog.title.trim().ifEmpty {
            "Faixa ${(editingIndex ?: state.timeline.segments.size) + 1}"
        }
        val effectiveTotal = if (knownAudioMs > 0L) knownAudioMs else maxOf(state.timeline.totalDurationMs, endMs)
        val baseTimeline = if (effectiveTotal > state.timeline.totalDurationMs) {
            state.timeline.copy(totalDurationMs = effectiveTotal)
        } else {
            state.timeline
        }

        if (editingIndex != null && editingIndex in state.timeline.segments.indices) {
            val boundaryMode = if (dialog.cascadeFollowing) {
                SegmentBoundaryMode.CASCADE_FOLLOWING
            } else {
                SegmentBoundaryMode.ADJUST_ADJACENT
            }
            when (
                val result = baseTimeline.editSegment(
                    index = editingIndex,
                    newTitle = newTitle,
                    newStartMs = startMs,
                    newEndMs = endMs,
                    boundaryMode = boundaryMode
                )
            ) {
                is AppResult.Failure -> {
                    _uiState.update {
                        it.copy(segmentEditorDialog = dialog.copy(validationError = result.error.message))
                    }
                }
                is AppResult.Success -> {
                    val outcome = result.data
                    _uiState.update {
                        it.copy(
                            segmentEditorDialog = SegmentEditorDialogState(isVisible = false),
                            snackbarMessage = buildEditConfirmationMessage(outcome)
                        )
                    }
                    commitTimelineMutation(outcome.timeline)
                }
            }
        } else {
            when (
                val result = baseTimeline.insertSegment(
                    title = newTitle,
                    startMs = startMs,
                    endMs = endMs
                )
            ) {
                is AppResult.Failure -> {
                    _uiState.update {
                        it.copy(segmentEditorDialog = dialog.copy(validationError = result.error.message))
                    }
                }
                is AppResult.Success -> {
                    _uiState.update {
                        it.copy(
                            segmentEditorDialog = SegmentEditorDialogState(isVisible = false),
                            snackbarMessage = "Faixa \"$newTitle\" adicionada."
                        )
                    }
                    commitTimelineMutation(result.data)
                }
            }
        }
    }

    private fun buildEditConfirmationMessage(outcome: SegmentEditOutcome): String = when {
        outcome.cascadedFollowingCount > 0 && outcome.adjustedAdjacentBoundary ->
            "Faixa atualizada (fronteira anterior ajustada e ${outcome.cascadedFollowingCount} faixa(s) seguinte(s) deslocada(s))."
        outcome.cascadedFollowingCount > 0 ->
            "Faixa atualizada (${outcome.cascadedFollowingCount} faixa(s) seguinte(s) deslocada(s))."
        outcome.adjustedAdjacentBoundary ->
            "Faixa atualizada (fronteira da faixa vizinha ajustada)."
        else ->
            "Faixa atualizada."
    }

    fun onUndo() {
        val previous = undoStack.removeLastOrNull() ?: return
        _uiState.update {
            it.copy(
                timeline = previous,
                undoCount = undoStack.size,
                focusedTransitionIndex = clampFocusedTransition(it.focusedTransitionIndex, previous.segments.size),
                snackbarMessage = "Alteração desfeita."
            )
        }
        scheduleAutoSave()
    }

    // -------------------------------------------------------------------------
    // Local Preview & Transition Audition (RN-C01, RN-C02, ADR-04 item 1)
    // -------------------------------------------------------------------------

    fun onTogglePreviewPlayPause() {
        if (!_uiState.value.previewState.isPlaying) {
            playbackController.pause()
        }
        previewController.togglePlayPause()
    }

    fun onPreviewSeekTo(positionMs: Long) {
        previewController.seekTo(positionMs)
    }

    fun onPreviewSeekBy(deltaMs: Long) {
        previewController.seekBy(deltaMs)
    }

    fun onPreviewSegmentStart(index: Int) {
        val segment = _uiState.value.timeline.segments.getOrNull(index) ?: return
        val activeMode = _uiState.value.previewState.activeMode
        if (activeMode is PreviewMode.SegmentStart &&
            activeMode.segmentId == segment.id &&
            _uiState.value.previewState.isPlaying
        ) {
            previewController.pause()
            return
        }
        playbackController.pause()
        previewController.previewSegmentStart(segment)
    }

    fun onPreviewSegmentEnd(index: Int) {
        val segment = _uiState.value.timeline.segments.getOrNull(index) ?: return
        val activeMode = _uiState.value.previewState.activeMode
        if (activeMode is PreviewMode.SegmentEnd &&
            activeMode.segmentId == segment.id &&
            _uiState.value.previewState.isPlaying
        ) {
            previewController.pause()
            return
        }
        playbackController.pause()
        previewController.previewSegmentEnd(segment)
    }

    fun onPreviewTransition(fromIndex: Int) {
        val segments = _uiState.value.timeline.segments
        if (fromIndex !in 0 until segments.lastIndex) return
        val from = segments[fromIndex]
        val to = segments[fromIndex + 1]
        val activeMode = _uiState.value.previewState.activeMode
        if (activeMode is PreviewMode.Transition &&
            activeMode.fromSegmentId == from.id &&
            activeMode.toSegmentId == to.id &&
            _uiState.value.previewState.isPlaying
        ) {
            previewController.pause()
            return
        }
        _uiState.update { it.copy(focusedTransitionIndex = fromIndex) }
        playbackController.pause()
        previewController.previewTransition(fromSegment = from, toSegment = to)
    }

    // -------------------------------------------------------------------------
    // Auto-Snap to Silences (RN-C05, ADR-04 item 2)
    // -------------------------------------------------------------------------

    fun onAlignToSilences() {
        val state = _uiState.value
        val draft = state.activeDraft ?: return
        if (state.timeline.segments.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Importe ou adicione faixas antes de alinhar aos silêncios.") }
            return
        }
        if (state.isDetectingSilences) return

        viewModelScope.launch {
            _uiState.update { it.copy(isDetectingSilences = true, errorMessage = null) }
            val silences = detectedSilencesCache[draft.sourceFilePath] ?: run {
                when (val result = detectAudioSilencesUseCase.detect(draft.sourceFilePath)) {
                    is AppResult.Success -> {
                        detectedSilencesCache[draft.sourceFilePath] = result.data
                        result.data
                    }
                    is AppResult.Failure -> {
                        _uiState.update {
                            it.copy(
                                isDetectingSilences = false,
                                errorMessage = result.error.message
                            )
                        }
                        return@launch
                    }
                }
            }

            if (silences.isEmpty()) {
                _uiState.update {
                    it.copy(
                        isDetectingSilences = false,
                        snackbarMessage = "Nenhum vale de silêncio detectado neste áudio."
                    )
                }
                return@launch
            }

            val currentTimeline = _uiState.value.timeline
            val usedGuidedSnap = currentTimeline.hasReferenceDurations
            val snapped = if (usedGuidedSnap) {
                currentTimeline.snapToSilencesGuidedByDurations(silences)
            } else {
                currentTimeline.snapToSilences(silences)
            }
            val changedCount = countChangedBoundaries(currentTimeline.segments, snapped.segments)
            if (changedCount == 0) {
                _uiState.update {
                    it.copy(
                        isDetectingSilences = false,
                        snackbarMessage = "Os cortes já estão alinhados aos silêncios (${silences.size} vales encontrados)."
                    )
                }
            } else {
                commitTimelineMutation(snapped)
                val modeSuffix = if (usedGuidedSnap) " (modo sequencial por durações)" else ""
                _uiState.update {
                    it.copy(
                        isDetectingSilences = false,
                        snackbarMessage = "$changedCount marcador(es) alinhado(s) aos silêncios$modeSuffix. Use Desfazer se preferir."
                    )
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // 4 Tracklist Importers (Módulo B)
    // -------------------------------------------------------------------------

    fun onImportYoutubeDescription() {
        val state = _uiState.value
        val draft = state.activeDraft ?: return
        if (state.isImportingDescription) return

        viewModelScope.launch {
            _uiState.update { it.copy(isImportingDescription = true, errorMessage = null) }
            val query = TracklistQuery(
                youtubeUrl = draft.sourceYoutubeUrl,
                youtubeId = state.linkedLibraryMedia?.sourceYoutubeId
                    ?: draft.sourceYoutubeUrl?.let(YoutubeUrlSanitizer::extractVideoId),
                rawDescription = state.linkedLibraryMedia?.rawDescription,
                totalDurationMs = state.effectiveDurationMs.takeIf { it > 0L }
            )

            val collected = mutableListOf<TracklistCandidate>()
            var lastError: String? = null

            when (val nativeRes = discoverTracklistsUseCase(SegmentSource.YOUTUBE_NATIVE, query)) {
                is AppResult.Success -> collected += nativeRes.data
                is AppResult.Failure -> lastError = nativeRes.error.message
            }
            if (!query.rawDescription.isNullOrBlank()) {
                when (val descRes = discoverTracklistsUseCase(SegmentSource.YOUTUBE_DESCRIPTION, query)) {
                    is AppResult.Success -> {
                        val existingKeys = collected.map { it.segments.map { s -> s.startMs to s.title } }.toSet()
                        collected += descRes.data.filter { cand ->
                            cand.segments.map { s -> s.startMs to s.title } !in existingKeys
                        }
                    }
                    is AppResult.Failure -> if (lastError == null) lastError = descRes.error.message
                }
            }

            when {
                collected.size == 1 -> {
                    _uiState.update { it.copy(isImportingDescription = false) }
                    applyCandidate(collected.first())
                }
                collected.size > 1 -> {
                    _uiState.update {
                        it.copy(
                            isImportingDescription = false,
                            descriptionCandidatesDialog = DescriptionCandidatesDialogState(
                                isVisible = true,
                                candidates = collected
                            )
                        )
                    }
                }
                else -> {
                    _uiState.update {
                        it.copy(
                            isImportingDescription = false,
                            snackbarMessage = lastError ?: "Nenhuma minutagem encontrada nos capítulos ou descrição."
                        )
                    }
                }
            }
        }
    }

    fun onSelectDescriptionCandidate(candidate: TracklistCandidate) {
        _uiState.update {
            it.copy(descriptionCandidatesDialog = DescriptionCandidatesDialogState(isVisible = false))
        }
        applyCandidate(candidate)
    }

    fun onDismissDescriptionCandidatesDialog() {
        _uiState.update {
            it.copy(descriptionCandidatesDialog = DescriptionCandidatesDialogState(isVisible = false))
        }
    }

    fun onOpenCommentsDialog() {
        val state = _uiState.value
        val prefillUrl = state.activeDraft?.sourceYoutubeUrl
            ?: state.linkedLibraryMedia?.sourceYoutubeId?.let { "https://www.youtube.com/watch?v=$it" }
            ?: ""
        _uiState.update {
            it.copy(
                commentsDialog = CommentsDialogState(
                    isVisible = true,
                    youtubeUrlInput = prefillUrl
                )
            )
        }
        if (prefillUrl.isNotBlank()) {
            onSearchComments()
        }
    }

    fun onDismissCommentsDialog() {
        _uiState.update { it.copy(commentsDialog = CommentsDialogState(isVisible = false)) }
    }

    fun onCommentsUrlChanged(url: String) {
        _uiState.update {
            it.copy(commentsDialog = it.commentsDialog.copy(youtubeUrlInput = url, errorMessage = null))
        }
    }

    fun onSearchComments() {
        val state = _uiState.value
        val rawUrl = state.commentsDialog.youtubeUrlInput.trim()
        if (rawUrl.isEmpty()) {
            _uiState.update {
                it.copy(
                    commentsDialog = it.commentsDialog.copy(
                        errorMessage = "Informe a URL do YouTube para buscar nos comentários."
                    )
                )
            }
            return
        }
        val normalizedUrl = YoutubeUrlSanitizer.normalizeUrl(rawUrl)
        if (normalizedUrl == null) {
            _uiState.update {
                it.copy(
                    commentsDialog = it.commentsDialog.copy(
                        errorMessage = "URL do YouTube inválida."
                    )
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    commentsDialog = it.commentsDialog.copy(
                        isLoading = true,
                        errorMessage = null,
                        youtubeUrlInput = normalizedUrl
                    )
                )
            }
            val query = TracklistQuery(
                youtubeUrl = normalizedUrl,
                totalDurationMs = state.effectiveDurationMs.takeIf { it > 0L }
            )
            when (val result = discoverTracklistsUseCase(SegmentSource.YOUTUBE_COMMENT, query)) {
                is AppResult.Success -> {
                    _uiState.update {
                        it.copy(
                            commentsDialog = it.commentsDialog.copy(
                                isLoading = false,
                                hasSearched = true,
                                candidates = result.data
                            )
                        )
                    }
                }
                is AppResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            commentsDialog = it.commentsDialog.copy(
                                isLoading = false,
                                hasSearched = true,
                                errorMessage = result.error.message
                            )
                        )
                    }
                }
            }
        }
    }

    fun onSelectCommentCandidate(candidate: TracklistCandidate) {
        val urlUsed = _uiState.value.commentsDialog.youtubeUrlInput.trim().takeIf { it.isNotEmpty() }
        val draft = _uiState.value.activeDraft
        if (draft != null && draft.sourceYoutubeUrl.isNullOrBlank() && urlUsed != null) {
            _uiState.update { it.copy(activeDraft = draft.copy(sourceYoutubeUrl = urlUsed)) }
        }
        _uiState.update { it.copy(commentsDialog = CommentsDialogState(isVisible = false)) }
        applyCandidate(candidate)
    }

    fun onOpenMusicBrainzDialog() {
        val draft = _uiState.value.activeDraft ?: return
        val (artistGuess, albumGuess) = guessArtistAndAlbum(draft.artistName, draft.albumTitle)
        _uiState.update {
            it.copy(
                musicBrainzDialog = MusicBrainzDialogState(
                    isVisible = true,
                    artistQuery = artistGuess,
                    albumQuery = albumGuess
                )
            )
        }
    }

    fun onDismissMusicBrainzDialog() {
        musicBrainzJob?.cancel()
        musicBrainzJob = null
        _uiState.update { it.copy(musicBrainzDialog = MusicBrainzDialogState(isVisible = false)) }
    }

    fun onMusicBrainzQueryChanged(artist: String, album: String) {
        _uiState.update {
            it.copy(
                musicBrainzDialog = it.musicBrainzDialog.copy(
                    artistQuery = artist,
                    albumQuery = album,
                    selectedRelease = null,
                    pendingInspection = null,
                    selectedCandidateIndex = 0,
                    errorMessage = null
                )
            )
        }
    }

    fun onMusicBrainzOptionsChanged(applyCover: Boolean, updateMetadata: Boolean) {
        _uiState.update {
            it.copy(
                musicBrainzDialog = it.musicBrainzDialog.copy(
                    applyOfficialCover = applyCover,
                    updateAlbumMetadata = updateMetadata
                )
            )
        }
    }

    fun onSearchMusicBrainz() {
        val dialog = _uiState.value.musicBrainzDialog
        val artist = dialog.artistQuery.trim().takeIf { it.isNotEmpty() }
        val album = dialog.albumQuery.trim().takeIf { it.isNotEmpty() }
        if (artist == null && album == null) {
            _uiState.update {
                it.copy(
                    musicBrainzDialog = dialog.copy(
                        errorMessage = "Informe ao menos o artista ou o álbum."
                    )
                )
            }
            return
        }

        musicBrainzJob?.cancel()
        musicBrainzJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    musicBrainzDialog = it.musicBrainzDialog.copy(
                        isLoading = true,
                        loadingReleaseId = null,
                        selectedRelease = null,
                        pendingInspection = null,
                        selectedCandidateIndex = 0,
                        errorMessage = null
                    )
                )
            }
            when (val result = releaseCatalogGateway.searchReleases(artist = artist, album = album)) {
                is AppResult.Success -> {
                    _uiState.update {
                        it.copy(
                            musicBrainzDialog = it.musicBrainzDialog.copy(
                                isLoading = false,
                                hasSearched = true,
                                releases = result.data,
                                loadingReleaseId = null,
                                selectedRelease = null,
                                pendingInspection = null,
                                selectedCandidateIndex = 0,
                                errorMessage = null
                            )
                        )
                    }
                }
                is AppResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            musicBrainzDialog = it.musicBrainzDialog.copy(
                                isLoading = false,
                                hasSearched = true,
                                loadingReleaseId = null,
                                errorMessage = result.error.message
                            )
                        )
                    }
                }
            }
        }
    }

    fun onSelectMusicBrainzRelease(release: AlbumReleaseSummary) {
        val currentDialog = _uiState.value.musicBrainzDialog
        if (currentDialog.isBusy) return

        val targetAudioDurationMs = resolveKnownAudioDurationMs().takeIf { it > 0L }
        musicBrainzJob?.cancel()
        musicBrainzJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    musicBrainzDialog = it.musicBrainzDialog.copy(
                        loadingReleaseId = release.releaseId,
                        selectedRelease = release,
                        pendingInspection = null,
                        selectedCandidateIndex = 0,
                        errorMessage = null
                    )
                )
            }

            when (
                val result = releaseCatalogGateway.inspectReleaseTracklists(
                    releaseId = release.releaseId,
                    targetAudioDurationMs = targetAudioDurationMs
                )
            ) {
                is AppResult.Success -> {
                    val inspection = result.data
                    if (!inspection.isMultiDisc) {
                        applyMusicBrainzSelection(release, inspection.recommendedCandidate)
                    } else {
                        _uiState.update {
                            it.copy(
                                musicBrainzDialog = it.musicBrainzDialog.copy(
                                    loadingReleaseId = null,
                                    selectedRelease = release,
                                    pendingInspection = inspection,
                                    selectedCandidateIndex = inspection.recommendedIndex,
                                    errorMessage = null
                                )
                            )
                        }
                    }
                }
                is AppResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            musicBrainzDialog = it.musicBrainzDialog.copy(
                                loadingReleaseId = null,
                                selectedRelease = null,
                                errorMessage = result.error.message
                            )
                        )
                    }
                }
            }
        }
    }

    fun onSelectMusicBrainzDiscOption(index: Int) {
        _uiState.update { state ->
            val inspection = state.musicBrainzDialog.pendingInspection ?: return@update state
            if (index !in inspection.candidates.indices) return@update state
            state.copy(
                musicBrainzDialog = state.musicBrainzDialog.copy(selectedCandidateIndex = index)
            )
        }
    }

    fun onConfirmMusicBrainzDiscSelection() {
        val dialog = _uiState.value.musicBrainzDialog
        val inspection = dialog.pendingInspection ?: return
        val chosen = inspection.candidates.getOrNull(dialog.selectedCandidateIndex)
            ?: inspection.recommendedCandidate
        applyMusicBrainzSelection(dialog.selectedRelease, chosen)
    }

    fun onBackToMusicBrainzReleases() {
        _uiState.update {
            it.copy(
                musicBrainzDialog = it.musicBrainzDialog.copy(
                    selectedRelease = null,
                    pendingInspection = null,
                    selectedCandidateIndex = 0,
                    errorMessage = null
                )
            )
        }
    }

    private fun applyMusicBrainzSelection(
        release: AlbumReleaseSummary?,
        candidate: TracklistCandidate
    ) {
        val dialog = _uiState.value.musicBrainzDialog
        val draft = _uiState.value.activeDraft
        if (draft != null) {
            val resolvedCover = candidate.coverArtUrl ?: release?.coverArtUrl
            val resolvedArtist = dialog.artistQuery.trim().takeIf { it.isNotEmpty() }
                ?: release?.artistName?.trim()?.takeIf { it.isNotEmpty() }
            val resolvedAlbum = dialog.albumQuery.trim().takeIf { it.isNotEmpty() }
                ?: release?.title?.trim()?.takeIf { it.isNotEmpty() }

            val updatedDraft = draft.copy(
                coverArtPath = if (dialog.applyOfficialCover && !resolvedCover.isNullOrBlank()) {
                    resolvedCover
                } else {
                    draft.coverArtPath
                },
                artistName = if (dialog.updateAlbumMetadata && resolvedArtist != null) {
                    resolvedArtist
                } else {
                    draft.artistName
                },
                albumTitle = if (dialog.updateAlbumMetadata && resolvedAlbum != null) {
                    resolvedAlbum
                } else {
                    draft.albumTitle
                },
                updatedAtEpochMs = System.currentTimeMillis()
            )
            _uiState.update { it.copy(activeDraft = updatedDraft) }
        }
        _uiState.update { it.copy(musicBrainzDialog = MusicBrainzDialogState(isVisible = false)) }
        applyCandidate(candidate)
    }

    fun onOpenPasteDialog() {
        _uiState.update { it.copy(pasteDialog = PasteTracklistDialogState(isVisible = true)) }
    }

    fun onDismissPasteDialog() {
        _uiState.update { it.copy(pasteDialog = PasteTracklistDialogState(isVisible = false)) }
    }

    fun onPasteTextChanged(rawText: String) {
        _uiState.update {
            it.copy(pasteDialog = it.pasteDialog.copy(rawText = rawText, errorMessage = null))
        }
    }

    fun onConfirmPasteTracklist() {
        val state = _uiState.value
        val rawText = state.pasteDialog.rawText.trim()
        if (rawText.isEmpty()) {
            _uiState.update {
                it.copy(
                    pasteDialog = it.pasteDialog.copy(
                        errorMessage = "Cole a lista de faixas com minutagens."
                    )
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(pasteDialog = it.pasteDialog.copy(isLoading = true, errorMessage = null))
            }
            val query = TracklistQuery(
                pastedText = rawText,
                totalDurationMs = state.effectiveDurationMs.takeIf { it > 0L }
            )
            when (val result = discoverTracklistsUseCase(SegmentSource.USER_MANUAL, query)) {
                is AppResult.Success -> {
                    val candidate = result.data.firstOrNull()
                    if (candidate == null || candidate.segments.isEmpty()) {
                        _uiState.update {
                            it.copy(
                                pasteDialog = it.pasteDialog.copy(
                                    isLoading = false,
                                    errorMessage = "Nenhum timestamp reconhecido no texto colado."
                                )
                            )
                        }
                    } else {
                        _uiState.update { it.copy(pasteDialog = PasteTracklistDialogState(isVisible = false)) }
                        applyCandidate(candidate)
                    }
                }
                is AppResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            pasteDialog = it.pasteDialog.copy(
                                isLoading = false,
                                errorMessage = result.error.message
                            )
                        )
                    }
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // Export / Conclusion Actions (RN-C06 & RN-E04)
    // -------------------------------------------------------------------------

    fun onOpenExportDialog() {
        val state = _uiState.value
        val draft = state.activeDraft ?: return
        if (state.timeline.segments.isEmpty()) {
            _uiState.update {
                it.copy(errorMessage = "Adicione ou importe ao menos uma faixa antes de fatiar.")
            }
            return
        }
        val normalizedTarget = FolderPathUtils.normalizeRelativePath(draft.targetRelativePath)
        val physicalFolders = currentPhysicalFolders(state)
        if (normalizedTarget.isNotEmpty() && physicalFolders.none { it.equals(normalizedTarget, ignoreCase = true) }) {
            stagedFolders = stagedFolders + normalizedTarget
        }
        _uiState.update { current ->
            current.copy(
                availableFolders = buildFolderList(dbFolders = current.libraryMedia.map { it.relativePath }),
                stagedFolders = computeVirtualOnlyFolders(physicalFolders, stagedFolders),
                exportDialog = SliceExportDialogState(
                    isVisible = true,
                    targetRelativePath = normalizedTarget,
                    createPlaylist = draft.createPlaylist,
                    playlistName = draft.albumTitle,
                    existingPlaylistId = null,
                    outputFormat = null,
                    deleteSourceAfterSlice = false
                )
            )
        }
    }

    fun onDismissExportDialog() {
        _uiState.update { it.copy(exportDialog = SliceExportDialogState(isVisible = false)) }
    }

    fun onUpdateExportOptions(
        targetRelativePath: String? = null,
        createPlaylist: Boolean? = null,
        playlistName: String? = null,
        existingPlaylistId: Long? = null,
        clearExistingPlaylist: Boolean = false,
        outputFormat: AudioFormat? = null,
        clearOutputFormat: Boolean = false,
        deleteSourceAfterSlice: Boolean? = null
    ) {
        _uiState.update { state ->
            val current = state.exportDialog
            state.copy(
                exportDialog = current.copy(
                    targetRelativePath = targetRelativePath ?: current.targetRelativePath,
                    createPlaylist = createPlaylist ?: current.createPlaylist,
                    playlistName = playlistName ?: current.playlistName,
                    existingPlaylistId = if (clearExistingPlaylist) null else (existingPlaylistId ?: current.existingPlaylistId),
                    outputFormat = if (clearOutputFormat) null else (outputFormat ?: current.outputFormat),
                    deleteSourceAfterSlice = deleteSourceAfterSlice ?: current.deleteSourceAfterSlice
                )
            )
        }
    }

    fun onCreateSubfolderForExport(rawPath: String) {
        val treeUri = _uiState.value.primaryRootUri
        if (treeUri.isNullOrBlank()) {
            val msg = "Configure uma pasta raiz SAF nos Ajustes."
            _uiState.update {
                it.copy(
                    errorMessage = msg,
                    folderManagement = it.folderManagement.copy(errorMessage = msg)
                )
            }
            return
        }
        val clean = when (val validation = validateRelativeFolderPath(rawPath)) {
            is AppResult.Success -> validation.data
            is AppResult.Failure -> {
                _uiState.update {
                    it.copy(
                        folderManagement = it.folderManagement.copy(
                            errorMessage = validation.error.message
                        )
                    )
                }
                return
            }
        }

        val existing = _uiState.value.availableFolders.firstOrNull {
            it.equals(clean, ignoreCase = true)
        }
        if (existing != null) {
            _uiState.update { state ->
                state.copy(
                    exportDialog = state.exportDialog.copy(
                        isCreatingSubfolder = false,
                        targetRelativePath = existing
                    ),
                    folderManagement = state.folderManagement.copy(
                        isCreatingFolder = false,
                        errorMessage = null
                    )
                )
            }
            return
        }

        // Lazy/virtual staging: physical SAF folders are only created in copyLocalFileToSaf (ADR-02 item 4).
        stagedFolders = stagedFolders + clean
        _uiState.update { state ->
            val dbFolders = state.libraryMedia.map { it.relativePath }
            state.copy(
                availableFolders = buildFolderList(dbFolders = dbFolders),
                stagedFolders = computeVirtualOnlyFolders(dbFolders + safSubfolders, stagedFolders),
                exportDialog = state.exportDialog.copy(
                    isCreatingSubfolder = false,
                    targetRelativePath = clean
                ),
                folderManagement = state.folderManagement.copy(
                    isCreatingFolder = false,
                    errorMessage = null
                ),
                snackbarMessage = "Pasta \"$clean\" preparada (será criada ao salvar)."
            )
        }
    }

    fun onApplySuggestedExportFolder(suggestedPath: String) {
        val normalized = FolderPathUtils.normalizeRelativePath(suggestedPath)
        if (normalized.isEmpty()) return
        val existing = _uiState.value.availableFolders.firstOrNull {
            it.equals(normalized, ignoreCase = true)
        }
        if (existing != null) {
            onUpdateExportOptions(targetRelativePath = existing)
        } else {
            onCreateSubfolderForExport(normalized)
        }
    }

    fun onRenameFolder(oldRelativePath: String, newFolderName: String) {
        val oldPath = FolderPathUtils.normalizeRelativePath(oldRelativePath)
        if (oldPath.isEmpty()) return

        val physicalFolders = currentPhysicalFolders()
        if (isVirtualOnlyFolder(oldPath, physicalFolders, stagedFolders)) {
            val validatedName = when (val validation = FolderPathUtils.validateSingleFolderName(newFolderName)) {
                is AppResult.Success -> validation.data
                is AppResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            folderManagement = it.folderManagement.copy(
                                errorMessage = validation.error.message
                            )
                        )
                    }
                    return
                }
            }
            if (hasSiblingFolderConflict(oldPath, validatedName, _uiState.value.availableFolders)) {
                _uiState.update {
                    it.copy(
                        folderManagement = it.folderManagement.copy(
                            errorMessage = "Já existe uma pasta com o nome \"$validatedName\" neste local."
                        )
                    )
                }
                return
            }
            val newPath = FolderPathUtils.joinPath(FolderPathUtils.parentPathOf(oldPath), validatedName)
            stagedFolders = rewriteVirtualFolderSet(stagedFolders, oldPath, newPath)
            _uiState.update { state ->
                val dbFolders = state.libraryMedia.map { it.relativePath }
                val updatedExportPath = FolderPathUtils.rewritePathPrefix(
                    state.exportDialog.targetRelativePath,
                    oldPath,
                    newPath
                ) ?: state.exportDialog.targetRelativePath
                val updatedDraft = state.activeDraft?.let { draft ->
                    val rewritten = FolderPathUtils.rewritePathPrefix(
                        draft.targetRelativePath,
                        oldPath,
                        newPath
                    )
                    if (rewritten != null) draft.copy(targetRelativePath = rewritten) else draft
                }
                state.copy(
                    activeDraft = updatedDraft,
                    availableFolders = buildFolderList(dbFolders = dbFolders),
                    stagedFolders = computeVirtualOnlyFolders(dbFolders + safSubfolders, stagedFolders),
                    exportDialog = state.exportDialog.copy(targetRelativePath = updatedExportPath),
                    folderManagement = state.folderManagement.copy(
                        isRenamingFolder = false,
                        errorMessage = null
                    ),
                    snackbarMessage = "Pasta renomeada para \"$newPath\"."
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    folderManagement = it.folderManagement.copy(
                        isRenamingFolder = true,
                        errorMessage = null
                    )
                )
            }
            when (val result = renameFolderUseCase(oldPath, newFolderName)) {
                is AppResult.Success -> {
                    val newPath = result.data.newRelativePath
                    stagedFolders = rewriteVirtualFolderSet(stagedFolders, oldPath, newPath)
                    safSubfolders = safSubfolders.map { folder ->
                        FolderPathUtils.rewritePathPrefix(folder, oldPath, newPath) ?: folder
                    }.filter { it.isNotEmpty() }.distinct()
                    _uiState.value.primaryRootUri?.takeIf { it.isNotBlank() }?.let(::refreshSafSubfolders)

                    _uiState.update { state ->
                        val rewrittenDbFolders = state.libraryMedia.map { it.relativePath }.map { p ->
                            FolderPathUtils.rewritePathPrefix(p, oldPath, newPath) ?: p
                        }
                        val updatedExportPath = FolderPathUtils.rewritePathPrefix(
                            state.exportDialog.targetRelativePath,
                            oldPath,
                            newPath
                        ) ?: state.exportDialog.targetRelativePath
                        val updatedDraft = state.activeDraft?.let { draft ->
                            val rewritten = FolderPathUtils.rewritePathPrefix(
                                draft.targetRelativePath,
                                oldPath,
                                newPath
                            )
                            if (rewritten != null) draft.copy(targetRelativePath = rewritten) else draft
                        }
                        state.copy(
                            activeDraft = updatedDraft,
                            availableFolders = buildFolderList(dbFolders = rewrittenDbFolders),
                            stagedFolders = computeVirtualOnlyFolders(
                                rewrittenDbFolders + safSubfolders,
                                stagedFolders
                            ),
                            exportDialog = state.exportDialog.copy(targetRelativePath = updatedExportPath),
                            folderManagement = state.folderManagement.copy(
                                isRenamingFolder = false,
                                errorMessage = null
                            ),
                            snackbarMessage = "Pasta renomeada para \"$newPath\"."
                        )
                    }
                }
                is AppResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            folderManagement = it.folderManagement.copy(
                                isRenamingFolder = false,
                                errorMessage = result.error.message
                            ),
                            errorMessage = result.error.message
                        )
                    }
                }
            }
        }
    }

    fun onRequestDeleteFolder(relativePath: String) {
        val targetPath = FolderPathUtils.normalizeRelativePath(relativePath)
        if (targetPath.isEmpty()) return

        if (isVirtualOnlyFolder(targetPath, currentPhysicalFolders(), stagedFolders)) {
            val inspection = inspectVirtualSubfolder(targetPath, stagedFolders)
            _uiState.update {
                it.copy(
                    folderManagement = it.folderManagement.copy(
                        deletePrompt = FolderDeletePromptState.Ready(inspection),
                        errorMessage = null
                    )
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    folderManagement = it.folderManagement.copy(
                        deletePrompt = FolderDeletePromptState.Inspecting(targetPath),
                        errorMessage = null
                    )
                )
            }
            when (val result = deleteFolderUseCase.inspect(targetPath)) {
                is AppResult.Success -> {
                    _uiState.update {
                        it.copy(
                            folderManagement = it.folderManagement.copy(
                                deletePrompt = FolderDeletePromptState.Ready(result.data)
                            )
                        )
                    }
                }
                is AppResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            folderManagement = it.folderManagement.copy(
                                deletePrompt = FolderDeletePromptState.Idle,
                                errorMessage = result.error.message
                            ),
                            errorMessage = result.error.message
                        )
                    }
                }
            }
        }
    }

    fun onDismissDeleteFolderPrompt() {
        _uiState.update {
            it.copy(
                folderManagement = it.folderManagement.copy(
                    deletePrompt = FolderDeletePromptState.Idle
                )
            )
        }
    }

    fun onConfirmDeleteFolder(relativePath: String, moveContentsToParent: Boolean) {
        val targetPath = FolderPathUtils.normalizeRelativePath(relativePath)
        if (targetPath.isEmpty()) return

        if (isVirtualOnlyFolder(targetPath, currentPhysicalFolders(), stagedFolders)) {
            val parentPath = FolderPathUtils.parentPathOf(targetPath)
            stagedFolders = deleteVirtualFolderSet(stagedFolders, targetPath, moveContentsToParent)
            _uiState.update { state ->
                val dbFolders = state.libraryMedia.map { it.relativePath }
                val updatedExportPath = if (
                    FolderPathUtils.isSameOrDescendant(state.exportDialog.targetRelativePath, targetPath)
                ) {
                    if (moveContentsToParent) {
                        FolderPathUtils.rewritePathPrefix(
                            state.exportDialog.targetRelativePath,
                            targetPath,
                            parentPath
                        ) ?: parentPath
                    } else {
                        parentPath
                    }
                } else {
                    state.exportDialog.targetRelativePath
                }
                val updatedDraft = state.activeDraft?.let { draft ->
                    if (FolderPathUtils.isSameOrDescendant(draft.targetRelativePath, targetPath)) {
                        val nextPath = if (moveContentsToParent) {
                            FolderPathUtils.rewritePathPrefix(
                                draft.targetRelativePath,
                                targetPath,
                                parentPath
                            ) ?: parentPath
                        } else {
                            parentPath
                        }
                        draft.copy(targetRelativePath = nextPath)
                    } else {
                        draft
                    }
                }
                state.copy(
                    activeDraft = updatedDraft,
                    availableFolders = buildFolderList(dbFolders = dbFolders),
                    stagedFolders = computeVirtualOnlyFolders(dbFolders + safSubfolders, stagedFolders),
                    exportDialog = state.exportDialog.copy(targetRelativePath = updatedExportPath),
                    folderManagement = state.folderManagement.copy(
                        isDeletingFolder = false,
                        deletePrompt = FolderDeletePromptState.Idle,
                        errorMessage = null
                    ),
                    snackbarMessage = if (moveContentsToParent) {
                        "Pasta removida e subpastas movidas para a pasta pai."
                    } else {
                        "Pasta removida."
                    }
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update { state ->
                val ready = state.folderManagement.deletePrompt as? FolderDeletePromptState.Ready
                state.copy(
                    folderManagement = state.folderManagement.copy(
                        isDeletingFolder = true,
                        deletePrompt = ready?.copy(isDeleting = true) ?: state.folderManagement.deletePrompt,
                        errorMessage = null
                    )
                )
            }
            when (val result = deleteFolderUseCase(targetPath, moveContentsToParent)) {
                is AppResult.Success -> {
                    val parentPath = FolderPathUtils.parentPathOf(targetPath)
                    stagedFolders = deleteVirtualFolderSet(stagedFolders, targetPath, moveContentsToParent)
                    safSubfolders = safSubfolders.mapNotNull { folder ->
                        when {
                            !FolderPathUtils.isSameOrDescendant(folder, targetPath) -> folder
                            moveContentsToParent -> FolderPathUtils.rewritePathPrefix(folder, targetPath, parentPath)
                                ?.takeIf { it.isNotEmpty() }
                            else -> null
                        }
                    }.distinct()
                    _uiState.value.primaryRootUri?.takeIf { it.isNotBlank() }?.let(::refreshSafSubfolders)

                    _uiState.update { state ->
                        val updatedExportPath = if (
                            FolderPathUtils.isSameOrDescendant(state.exportDialog.targetRelativePath, targetPath)
                        ) {
                            if (moveContentsToParent) {
                                FolderPathUtils.rewritePathPrefix(
                                    state.exportDialog.targetRelativePath,
                                    targetPath,
                                    parentPath
                                ) ?: parentPath
                            } else {
                                parentPath
                            }
                        } else {
                            state.exportDialog.targetRelativePath
                        }
                        val updatedDraft = state.activeDraft?.let { draft ->
                            if (FolderPathUtils.isSameOrDescendant(draft.targetRelativePath, targetPath)) {
                                val nextPath = if (moveContentsToParent) {
                                    FolderPathUtils.rewritePathPrefix(
                                        draft.targetRelativePath,
                                        targetPath,
                                        parentPath
                                    ) ?: parentPath
                                } else {
                                    parentPath
                                }
                                draft.copy(targetRelativePath = nextPath)
                            } else {
                                draft
                            }
                        }
                        val remainingDbFolders = state.libraryMedia.mapNotNull { item ->
                            when {
                                !FolderPathUtils.isSameOrDescendant(item.relativePath, targetPath) -> item.relativePath
                                moveContentsToParent -> FolderPathUtils.rewritePathPrefix(item.relativePath, targetPath, parentPath)
                                else -> null
                            }
                        }
                        state.copy(
                            activeDraft = updatedDraft,
                            availableFolders = buildFolderList(dbFolders = remainingDbFolders),
                            stagedFolders = computeVirtualOnlyFolders(
                                remainingDbFolders + safSubfolders,
                                stagedFolders
                            ),
                            exportDialog = state.exportDialog.copy(targetRelativePath = updatedExportPath),
                            folderManagement = state.folderManagement.copy(
                                isDeletingFolder = false,
                                deletePrompt = FolderDeletePromptState.Idle,
                                errorMessage = null
                            ),
                            snackbarMessage = if (moveContentsToParent) {
                                "Pasta excluída e conteúdo movido para a pasta pai."
                            } else {
                                "Pasta excluída."
                            }
                        )
                    }
                }
                is AppResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            folderManagement = it.folderManagement.copy(
                                isDeletingFolder = false,
                                deletePrompt = FolderDeletePromptState.Idle,
                                errorMessage = result.error.message
                            ),
                            errorMessage = result.error.message
                        )
                    }
                }
            }
        }
    }

    fun onClearFolderError() {
        _uiState.update {
            it.copy(folderManagement = it.folderManagement.copy(errorMessage = null))
        }
    }

    fun onConfirmSliceAlbum() {
        val state = _uiState.value
        val draft = state.activeDraft ?: return
        val export = state.exportDialog

        if (state.primaryRootUri.isNullOrBlank()) {
            _uiState.update {
                it.copy(errorMessage = "Configure uma pasta raiz SAF nos Ajustes antes de fatiar.")
            }
            return
        }

        val updatedDraft = draft.copy(
            targetRelativePath = export.targetRelativePath.trim().trim('/'),
            createPlaylist = export.createPlaylist && export.existingPlaylistId == null,
            segments = state.timeline.segments,
            updatedAtEpochMs = System.currentTimeMillis()
        )

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    activeDraft = updatedDraft,
                    exportDialog = SliceExportDialogState(isVisible = false),
                    errorMessage = null
                )
            }
            autoSaveJob?.cancel()
            val persistedId = slicingDraftRepository.upsertDraft(updatedDraft)
            if (persistedId != updatedDraft.id) {
                _uiState.update { it.copy(activeDraft = updatedDraft.copy(id = persistedId)) }
            }

            previewController.pause()
            sliceEnqueuedInCurrentEditor = true
            observedSliceSawRunning = false
            startObservingSliceWork(persistedId)

            val sourceDocumentUri = updatedDraft.sourceFilePath.takeIf {
                export.deleteSourceAfterSlice && it.startsWith("content://", ignoreCase = true)
            }
            albumSliceScheduler.enqueue(
                EnqueueAlbumSliceParams(
                    draftId = persistedId,
                    outputFormat = export.outputFormat,
                    deleteSourceAfterSlice = export.deleteSourceAfterSlice,
                    targetPlaylistId = export.existingPlaylistId,
                    playlistName = export.playlistName.trim().takeIf { it.isNotEmpty() },
                    targetTreeUri = state.primaryRootUri,
                    sourceDocumentUri = sourceDocumentUri
                ),
                replaceExisting = true
            )
            _uiState.update {
                it.copy(
                    sliceWorkState = AlbumSliceWorkState.Running(
                        currentTrack = 0,
                        totalTracks = state.timeline.segments.size
                    ),
                    snackbarMessage = "Fatiamento iniciado em segundo plano (${state.timeline.segments.size} faixas)."
                )
            }
        }
    }

    fun onCancelSliceJob() {
        val draftId = _uiState.value.activeDraft?.id ?: return
        albumSliceScheduler.cancel(draftId)
        _uiState.update {
            it.copy(
                sliceWorkState = AlbumSliceWorkState.Cancelled,
                snackbarMessage = "Fatiamento cancelado."
            )
        }
    }

    fun onSaveAsClickableChapters() {
        val state = _uiState.value
        val draft = state.activeDraft ?: return
        if (state.isSavingChapters) return
        if (state.timeline.segments.isEmpty()) {
            _uiState.update {
                it.copy(errorMessage = "Adicione ou importe tópicos antes de salvar o índice clicável.")
            }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSavingChapters = true, errorMessage = null) }
            previewController.pause()
            val persistedDraft = flushDraftNow() ?: draft

            val result = saveTimelineAsChaptersUseCase(
                SaveTimelineAsChaptersSpec(
                    draft = persistedDraft,
                    segments = state.timeline.segments,
                    totalDurationMs = state.effectiveDurationMs,
                    source = state.lastSegmentSource,
                    deleteDraftAfterSave = true
                )
            )
            when (result) {
                is AppResult.Success -> {
                    val outcome = result.data
                    sliceWorkObserverJob?.cancel()
                    undoStack.clear()
                    val msg = if (outcome.importedToLibrary) {
                        "Arquivo salvo na Biblioteca com índice de ${outcome.chapterCount} tópicos!"
                    } else {
                        "Índice clicável salvo (${outcome.chapterCount} tópicos)!"
                    }
                    _uiState.update {
                        it.copy(
                            isSavingChapters = false,
                            viewMode = StudioViewMode.HUB,
                            activeDraft = null,
                            linkedLibraryMedia = null,
                            timeline = SlicingTimeline(0L, emptyList()),
                            undoCount = 0,
                            snackbarMessage = msg
                        )
                    }
                }
                is AppResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isSavingChapters = false,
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

    override fun onCleared() {
        autoSaveJob?.cancel()
        musicBrainzJob?.cancel()
        sliceWorkObserverJob?.cancel()
        previewController.release()
        super.onCleared()
    }

    // -------------------------------------------------------------------------
    // Internal Helpers
    // -------------------------------------------------------------------------

    private fun commitTimelineMutation(newTimeline: SlicingTimeline) {
        val current = _uiState.value.timeline
        if (newTimeline == current) return
        pushUndo(current)
        _uiState.update {
            it.copy(
                timeline = newTimeline,
                undoCount = undoStack.size,
                focusedTransitionIndex = clampFocusedTransition(it.focusedTransitionIndex, newTimeline.segments.size)
            )
        }
        scheduleAutoSave()
    }

    private fun applyCandidate(candidate: TracklistCandidate) {
        val state = _uiState.value
        val knownAudioMs = resolveKnownAudioDurationMs(state)
        val maxCandidateEnd = candidate.segments.maxOfOrNull { it.endMs ?: (it.startMs + 60_000L) } ?: 0L
        val resolvedTotal = if (knownAudioMs > 0L) {
            knownAudioMs
        } else {
            maxOf(state.timeline.totalDurationMs, maxCandidateEnd)
        }
        val isDurationBased = candidate.source == SegmentSource.MUSICBRAINZ ||
            candidate.segments.any { it.referenceDurationMs != null }

        val newTimeline = if (isDurationBased) {
            SlicingTimeline.fromDurationSegments(
                timeSegments = candidate.segments,
                totalDurationMs = resolvedTotal
            )
        } else {
            SlicingTimeline.fromTimeSegments(
                timeSegments = candidate.segments,
                totalDurationMs = resolvedTotal
            )
        }
        if (newTimeline.segments.isEmpty()) {
            _uiState.update { it.copy(snackbarMessage = "Nenhuma faixa válida encontrada nesta fonte.") }
            return
        }
        pushUndo(state.timeline)
        val officialSumMs = newTimeline.officialTotalDurationMs
        val noteParts = buildList {
            if (isDurationBased) add("Cascata ativada")
            if (knownAudioMs > 0L && officialSumMs != null && officialSumMs > knownAudioMs) {
                add("ajustado proporcionalmente ao fim do áudio")
            }
            if (newTimeline.hasEstimatedDurations) {
                add("contém faixa estimada (~)")
            }
        }
        val noteSuffix = if (noteParts.isNotEmpty()) " (${noteParts.joinToString(", ")})" else ""
        _uiState.update {
            it.copy(
                timeline = newTimeline,
                undoCount = undoStack.size,
                focusedTransitionIndex = 0,
                cascadeEnabled = if (isDurationBased) true else it.cascadeEnabled,
                calibrationControls = if (isDurationBased) CalibrationControlsState() else it.calibrationControls,
                lastSegmentSource = candidate.source ?: SegmentSource.USER_MANUAL,
                snackbarMessage = "${newTimeline.segments.size} faixas importadas de ${candidate.providerLabel}$noteSuffix."
            )
        }
        scheduleAutoSave()
    }

    private fun resolveKnownAudioDurationMs(state: SlicingStudioUiState = _uiState.value): Long =
        state.realAudioDurationMs.takeIf { it > 0L }
            ?: state.previewState.durationMs.takeIf { it > 0L }
            ?: state.linkedLibraryMedia?.durationMs?.takeIf { it > 0L }
            ?: 0L

    private fun pushUndo(snapshot: SlicingTimeline) {
        if (undoStack.size >= MAX_UNDO_STACK) {
            undoStack.removeFirst()
        }
        undoStack.addLast(snapshot)
    }

    private fun scheduleAutoSave() {
        autoSaveJob?.cancel()
        autoSaveJob = viewModelScope.launch {
            delay(AUTO_SAVE_DEBOUNCE_MS)
            flushDraftNow()
        }
    }

    private suspend fun flushDraftNow(): SlicingDraft? {
        autoSaveJob?.cancel()
        val state = _uiState.value
        val draft = state.activeDraft ?: return null
        val updated = draft.copy(
            segments = state.timeline.segments,
            updatedAtEpochMs = System.currentTimeMillis()
        )
        val savedId = slicingDraftRepository.upsertDraft(updated)
        val persisted = updated.copy(id = savedId)
        _uiState.update { current ->
            if (current.activeDraft?.id == draft.id) {
                current.copy(activeDraft = persisted)
            } else {
                current
            }
        }
        return persisted
    }

    private fun startObservingSliceWork(draftId: Long) {
        sliceWorkObserverJob?.cancel()
        if (draftId <= 0L) return
        sliceWorkObserverJob = albumSliceScheduler.observeWorkState(draftId)
            .onEach { workState ->
                when (workState) {
                    is AlbumSliceWorkState.Running -> {
                        observedSliceSawRunning = true
                        _uiState.update { it.copy(sliceWorkState = workState) }
                    }
                    is AlbumSliceWorkState.Succeeded -> {
                        if (observedSliceSawRunning || sliceEnqueuedInCurrentEditor) {
                            observedSliceSawRunning = false
                            sliceEnqueuedInCurrentEditor = false
                            previewController.pause()
                            undoStack.clear()
                            _uiState.update {
                                it.copy(
                                    viewMode = StudioViewMode.HUB,
                                    activeDraft = null,
                                    linkedLibraryMedia = null,
                                    timeline = SlicingTimeline(0L, emptyList()),
                                    undoCount = 0,
                                    sliceWorkState = workState,
                                    snackbarMessage = "Álbum fatiado com sucesso! ${workState.createdCount} faixas salvas na Biblioteca."
                                )
                            }
                        }
                    }
                    is AlbumSliceWorkState.Failed -> {
                        if (observedSliceSawRunning || sliceEnqueuedInCurrentEditor) {
                            observedSliceSawRunning = false
                            sliceEnqueuedInCurrentEditor = false
                            _uiState.update {
                                it.copy(
                                    sliceWorkState = workState,
                                    errorMessage = workState.errorMessage
                                )
                            }
                        }
                    }
                    AlbumSliceWorkState.Cancelled -> {
                        if (observedSliceSawRunning || sliceEnqueuedInCurrentEditor) {
                            observedSliceSawRunning = false
                            sliceEnqueuedInCurrentEditor = false
                            _uiState.update { it.copy(sliceWorkState = AlbumSliceWorkState.Cancelled) }
                        }
                    }
                    AlbumSliceWorkState.Idle -> {
                        if (!sliceEnqueuedInCurrentEditor) {
                            _uiState.update { it.copy(sliceWorkState = AlbumSliceWorkState.Idle) }
                        }
                    }
                }
            }
            .launchIn(viewModelScope)
    }

    private suspend fun buildInitialSegmentsFromLibraryMedia(media: MediaItem): List<SliceSegment> {
        val chapters = chapterRepository.getChapters(media.id)
        val rawSegments = if (chapters.isNotEmpty()) {
            chapters.sortedBy { it.startMs }.map { it.toTimeSegment() }
        } else {
            media.rawDescription?.let { desc ->
                TimestampParser.parse(
                    rawText = desc,
                    source = SegmentSource.YOUTUBE_DESCRIPTION,
                    totalDurationMs = media.durationMs.takeIf { it > 0L }
                )
            }.orEmpty()
        }
        val maxEnd = rawSegments.maxOfOrNull { it.endMs ?: (it.startMs + 60_000L) } ?: 0L
        val total = maxOf(media.durationMs, maxEnd)
        return if (rawSegments.isEmpty() || total <= 0L) {
            emptyList()
        } else {
            SlicingTimeline.fromTimeSegments(rawSegments, total).segments
        }
    }

    private fun buildSafeTimeline(
        segments: List<SliceSegment>,
        totalDurationMs: Long,
        clampToRealAudio: Boolean = false
    ): SlicingTimeline {
        if (segments.isEmpty()) {
            return SlicingTimeline(totalDurationMs = totalDurationMs.coerceAtLeast(0L), segments = emptyList())
        }
        val safeTotal = if (clampToRealAudio && totalDurationMs > 0L) {
            totalDurationMs
        } else {
            maxOf(totalDurationMs, segments.maxOf { it.endMs })
        }
        return runCatching {
            SlicingTimeline(totalDurationMs = safeTotal, segments = segments)
        }.getOrElse {
            val hasRefDurations = segments.any { it.referenceDurationMs != null }
            val timeSegments = segments.map {
                TimeSegment(
                    title = it.title,
                    startMs = it.startMs,
                    endMs = it.endMs,
                    source = if (hasRefDurations) SegmentSource.MUSICBRAINZ else SegmentSource.USER_MANUAL,
                    referenceDurationMs = it.referenceDurationMs,
                    isDurationEstimated = it.isDurationEstimated
                )
            }
            if (hasRefDurations) {
                SlicingTimeline.fromDurationSegments(timeSegments, safeTotal)
            } else {
                SlicingTimeline.fromTimeSegments(timeSegments, safeTotal)
            }
        }
    }

    private fun parseNonNegativeSecondsToMs(raw: String): Long? {
        val normalized = raw.trim().replace(',', '.')
        if (normalized.isEmpty()) return 0L
        val seconds = normalized.toDoubleOrNull() ?: return null
        if (!seconds.isFinite() || seconds < 0.0) return null
        return (seconds * 1_000.0).roundToLong()
    }

    private fun formatSecondsCompact(ms: Long): String {
        val sign = if (ms < 0L) "-" else ""
        val absMs = abs(ms)
        return String.format(Locale.US, "%s%.1fs", sign, absMs / 1_000.0)
    }

    private fun inferInitialSource(
        linkedMedia: MediaItem?,
        segments: List<SliceSegment>
    ): SegmentSource = when {
        segments.isNotEmpty() && linkedMedia?.chapterCount?.let { it > 0 } == true ->
            SegmentSource.YOUTUBE_NATIVE
        segments.isNotEmpty() -> SegmentSource.YOUTUBE_DESCRIPTION
        else -> SegmentSource.USER_MANUAL
    }

    private fun currentPhysicalFolders(state: SlicingStudioUiState = _uiState.value): List<String> =
        state.libraryMedia.map { it.relativePath } + safSubfolders

    private fun refreshSafSubfolders(treeUri: String) {
        viewModelScope.launch {
            when (val result = storageGateway.listSubfolders(treeUri)) {
                is AppResult.Success -> {
                    safSubfolders = result.data
                        .map(FolderPathUtils::normalizeRelativePath)
                        .filter { it.isNotEmpty() }
                        .distinct()
                    _uiState.update { state ->
                        val dbFolders = state.libraryMedia.map { it.relativePath }
                        state.copy(
                            availableFolders = buildFolderList(dbFolders = dbFolders),
                            stagedFolders = computeVirtualOnlyFolders(dbFolders + safSubfolders, stagedFolders)
                        )
                    }
                }
                is AppResult.Failure -> Unit
            }
        }
    }

    private fun buildFolderList(
        dbFolders: List<String>
    ): List<String> {
        val cleaned = linkedSetOf<String>()
        cleaned += ""
        (dbFolders + safSubfolders + stagedFolders)
            .map(FolderPathUtils::normalizeRelativePath)
            .filter { it.isNotEmpty() }
            .sortedWith(String.CASE_INSENSITIVE_ORDER)
            .forEach(cleaned::add)
        return cleaned.toList()
    }

    private fun guessArtistAndAlbum(artistName: String?, albumTitle: String): Pair<String, String> {
        if (!artistName.isNullOrBlank()) {
            return artistName.trim() to stripNoiseFromAlbumTitle(albumTitle)
        }
        val cleanTitle = stripNoiseFromAlbumTitle(albumTitle)
        val separators = listOf(" - ", " – ", " — ")
        for (sep in separators) {
            if (cleanTitle.contains(sep)) {
                val parts = cleanTitle.split(sep, limit = 2)
                return parts[0].trim() to parts[1].trim()
            }
        }
        return "" to cleanTitle
    }

    private fun stripNoiseFromAlbumTitle(raw: String): String =
        raw.replace(ALBUM_NOISE_REGEX, "").replace(MULTI_SPACE_REGEX, " ").trim()

    private fun clampFocusedTransition(index: Int, segmentCount: Int): Int =
        if (segmentCount >= 2) index.coerceIn(0, segmentCount - 2) else 0

    private fun countChangedBoundaries(
        before: List<SliceSegment>,
        after: List<SliceSegment>
    ): Int {
        if (before.size != after.size) return 0
        var count = 0
        for (i in before.indices) {
            if (before[i].startMs != after[i].startMs) count++
            if (before[i].endMs != after[i].endMs) count++
        }
        return count
    }

    companion object {
        private const val AUTO_SAVE_DEBOUNCE_MS = 250L
        private const val MAX_UNDO_STACK = 50
        private const val MIN_SPLIT_MARGIN_MS = 200L
        private const val DEFAULT_NEW_SEGMENT_DURATION_MS = 60_000L

        private val ALBUM_NOISE_REGEX = Regex(
            """[\(\[](full album|album completo|remastered|official audio|hd|hq|4k|lp|vinyl)[\)\]]""",
            RegexOption.IGNORE_CASE
        )
        private val MULTI_SPACE_REGEX = Regex("""\s+""")
    }
}
