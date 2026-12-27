package com.personal.tunevault.presentation.studio

import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personal.tunevault.core.common.TimeFormatters
import com.personal.tunevault.core.designsystem.BannerTone
import com.personal.tunevault.core.designsystem.TuneVaultBadgePill
import com.personal.tunevault.core.designsystem.TuneVaultSectionCard
import com.personal.tunevault.core.designsystem.TuneVaultSpacing
import com.personal.tunevault.core.designsystem.TuneVaultStatusBanner
import com.personal.tunevault.core.designsystem.rememberAdaptivePaneTier
import com.personal.tunevault.domain.model.AlbumReleaseSummary
import com.personal.tunevault.domain.model.AudioQualityTier
import com.personal.tunevault.domain.model.MediaItem
import com.personal.tunevault.domain.model.MediaType
import com.personal.tunevault.domain.model.SlicingDraft
import com.personal.tunevault.domain.service.AlbumSliceWorkState
import com.personal.tunevault.playback.controller.PreviewMode
import com.personal.tunevault.presentation.common.MediaArtworkImage

@Composable
fun SlicingStudioRoute(
    pendingDraftId: Long? = null,
    pendingMediaId: Long? = null,
    onConsumePendingDraft: () -> Unit = {},
    onConsumePendingMedia: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    viewModel: SlicingStudioViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LaunchedEffect(pendingDraftId) {
        if (pendingDraftId != null && pendingDraftId > 0L) {
            viewModel.openDraft(pendingDraftId)
            onConsumePendingDraft()
        }
    }

    LaunchedEffect(pendingMediaId) {
        if (pendingMediaId != null && pendingMediaId > 0L) {
            viewModel.openLibraryMediaInStudio(pendingMediaId)
            onConsumePendingMedia()
        }
    }

    val readClipboard: () -> String? = remember(context) {
        {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            clipboard?.primaryClip?.takeIf { it.itemCount > 0 }
                ?.getItemAt(0)
                ?.coerceToText(context)
                ?.toString()
        }
    }

    SlicingStudioScreen(
        uiState = uiState,
        onOpenDraft = viewModel::openDraft,
        onDeleteDraft = viewModel::deleteDraft,
        onOpenLibraryMedia = viewModel::openLibraryMediaInStudio,
        onOpenLibraryPicker = viewModel::onOpenLibraryPicker,
        onDismissLibraryPicker = viewModel::onDismissLibraryPicker,
        onLibraryPickerQueryChanged = viewModel::onLibraryPickerQueryChanged,
        onCloseDraft = viewModel::closeActiveDraft,
        onOpenMetadataDialog = viewModel::onOpenMetadataDialog,
        onDismissMetadataDialog = viewModel::onDismissMetadataDialog,
        onUpdateMetadataDraft = viewModel::onUpdateMetadataDraft,
        onSaveMetadataDialog = viewModel::onSaveMetadataDialog,
        onToggleCascade = viewModel::onToggleCascade,
        onUndo = viewModel::onUndo,
        onAlignToSilences = viewModel::onAlignToSilences,
        onTogglePreviewPlayPause = viewModel::onTogglePreviewPlayPause,
        onPreviewSeekTo = viewModel::onPreviewSeekTo,
        onPreviewSeekBy = viewModel::onPreviewSeekBy,
        onAdjustSegmentStart = viewModel::onAdjustSegmentStart,
        onAdjustSegmentEnd = viewModel::onAdjustSegmentEnd,
        onAnchorSegmentStartAtPlayhead = viewModel::onAnchorSegmentStartAtPlayhead,
        onToggleCalibrationExpanded = viewModel::onToggleCalibrationExpanded,
        onCalibrationInputsChanged = viewModel::onCalibrationInputsChanged,
        onUsePlayheadAsCalibrationIntro = viewModel::onUsePlayheadAsCalibrationIntro,
        onApplyReferenceCalibration = viewModel::onApplyReferenceCalibration,
        onScaleTimelineToAudio = viewModel::onScaleTimelineToAudio,
        onPreviewSegmentStart = viewModel::onPreviewSegmentStart,
        onPreviewSegmentEnd = viewModel::onPreviewSegmentEnd,
        onPreviewTransition = viewModel::onPreviewTransition,
        onSplitSegment = viewModel::onSplitSegment,
        onMergeWithNext = viewModel::onMergeWithNext,
        onRemoveSegment = viewModel::onRemoveSegment,
        onOpenAddSegmentDialog = viewModel::onOpenAddSegmentDialog,
        onOpenEditSegmentDialog = viewModel::onOpenEditSegmentDialog,
        onDismissSegmentEditorDialog = viewModel::onDismissSegmentEditorDialog,
        onSegmentEditorChanged = viewModel::onSegmentEditorChanged,
        onSegmentEditorCascadeChanged = viewModel::onSegmentEditorCascadeChanged,
        onUseCursorForSegmentEditorStart = viewModel::onUsePlayheadForSegmentEditorStart,
        onUseCursorForSegmentEditorEnd = viewModel::onUsePlayheadForSegmentEditorEnd,
        onConfirmSegmentEditor = viewModel::onConfirmSegmentEditor,
        onImportYoutubeDescription = viewModel::onImportYoutubeDescription,
        onSelectDescriptionCandidate = viewModel::onSelectDescriptionCandidate,
        onDismissDescriptionCandidatesDialog = viewModel::onDismissDescriptionCandidatesDialog,
        onOpenCommentsDialog = viewModel::onOpenCommentsDialog,
        onDismissCommentsDialog = viewModel::onDismissCommentsDialog,
        onCommentsUrlChanged = viewModel::onCommentsUrlChanged,
        onSearchComments = viewModel::onSearchComments,
        onSelectCommentCandidate = viewModel::onSelectCommentCandidate,
        onOpenMusicBrainzDialog = viewModel::onOpenMusicBrainzDialog,
        onDismissMusicBrainzDialog = viewModel::onDismissMusicBrainzDialog,
        onMusicBrainzQueryChanged = viewModel::onMusicBrainzQueryChanged,
        onMusicBrainzOptionsChanged = viewModel::onMusicBrainzOptionsChanged,
        onSearchMusicBrainz = viewModel::onSearchMusicBrainz,
        onSelectMusicBrainzRelease = viewModel::onSelectMusicBrainzRelease,
        onSelectMusicBrainzDiscOption = viewModel::onSelectMusicBrainzDiscOption,
        onConfirmMusicBrainzDiscSelection = viewModel::onConfirmMusicBrainzDiscSelection,
        onBackToMusicBrainzReleases = viewModel::onBackToMusicBrainzReleases,
        onOpenPasteDialog = viewModel::onOpenPasteDialog,
        onDismissPasteDialog = viewModel::onDismissPasteDialog,
        onPasteTextChanged = viewModel::onPasteTextChanged,
        onPasteFromClipboard = { readClipboard()?.let(viewModel::onPasteTextChanged) },
        onConfirmPasteTracklist = viewModel::onConfirmPasteTracklist,
        onOpenExportDialog = viewModel::onOpenExportDialog,
        onDismissExportDialog = viewModel::onDismissExportDialog,
        onUpdateExportOptions = viewModel::onUpdateExportOptions,
        onCreateSubfolderForExport = viewModel::onCreateSubfolderForExport,
        onApplySuggestedExportFolder = viewModel::onApplySuggestedExportFolder,
        onRenameFolder = viewModel::onRenameFolder,
        onRequestDeleteFolder = viewModel::onRequestDeleteFolder,
        onConfirmDeleteFolder = viewModel::onConfirmDeleteFolder,
        onDismissDeleteFolderPrompt = viewModel::onDismissDeleteFolderPrompt,
        onClearFolderError = viewModel::onClearFolderError,
        onConfirmSliceAlbum = viewModel::onConfirmSliceAlbum,
        onCancelSliceJob = viewModel::onCancelSliceJob,
        onSaveAsClickableChapters = viewModel::onSaveAsClickableChapters,
        onOpenSettings = onOpenSettings,
        onDismissSnackbar = viewModel::onDismissSnackbar,
        onDismissError = viewModel::onDismissError
    )
}

@Composable
fun SlicingStudioScreen(
    uiState: SlicingStudioUiState,
    onOpenDraft: (Long) -> Unit,
    onDeleteDraft: (Long) -> Unit,
    onOpenLibraryMedia: (Long) -> Unit,
    onOpenLibraryPicker: () -> Unit,
    onDismissLibraryPicker: () -> Unit,
    onLibraryPickerQueryChanged: (String) -> Unit,
    onCloseDraft: () -> Unit,
    onOpenMetadataDialog: () -> Unit,
    onDismissMetadataDialog: () -> Unit,
    onUpdateMetadataDraft: (albumTitle: String, artistName: String, coverArtPath: String) -> Unit,
    onSaveMetadataDialog: () -> Unit,
    onToggleCascade: (Boolean) -> Unit,
    onUndo: () -> Unit,
    onAlignToSilences: () -> Unit,
    onTogglePreviewPlayPause: () -> Unit,
    onPreviewSeekTo: (Long) -> Unit,
    onPreviewSeekBy: (Long) -> Unit,
    onAdjustSegmentStart: (Int, Long) -> Unit,
    onAdjustSegmentEnd: (Int, Long) -> Unit,
    onAnchorSegmentStartAtPlayhead: (Int) -> Unit = {},
    onToggleCalibrationExpanded: () -> Unit = {},
    onCalibrationInputsChanged: (String, String) -> Unit = { _, _ -> },
    onUsePlayheadAsCalibrationIntro: () -> Unit = {},
    onApplyReferenceCalibration: () -> Unit = {},
    onScaleTimelineToAudio: () -> Unit = {},
    onPreviewSegmentStart: (Int) -> Unit,
    onPreviewSegmentEnd: (Int) -> Unit,
    onPreviewTransition: (Int) -> Unit,
    onSplitSegment: (Int) -> Unit,
    onMergeWithNext: (Int) -> Unit,
    onRemoveSegment: (Int) -> Unit,
    onOpenAddSegmentDialog: () -> Unit,
    onOpenEditSegmentDialog: (Int) -> Unit,
    onDismissSegmentEditorDialog: () -> Unit,
    onSegmentEditorChanged: (String, String, String) -> Unit,
    onSegmentEditorCascadeChanged: (Boolean) -> Unit = {},
    onUseCursorForSegmentEditorStart: () -> Unit = {},
    onUseCursorForSegmentEditorEnd: () -> Unit = {},
    onConfirmSegmentEditor: () -> Unit,
    onImportYoutubeDescription: () -> Unit,
    onSelectDescriptionCandidate: (com.personal.tunevault.domain.model.TracklistCandidate) -> Unit,
    onDismissDescriptionCandidatesDialog: () -> Unit,
    onOpenCommentsDialog: () -> Unit,
    onDismissCommentsDialog: () -> Unit,
    onCommentsUrlChanged: (String) -> Unit,
    onSearchComments: () -> Unit,
    onSelectCommentCandidate: (com.personal.tunevault.domain.model.TracklistCandidate) -> Unit,
    onOpenMusicBrainzDialog: () -> Unit,
    onDismissMusicBrainzDialog: () -> Unit,
    onMusicBrainzQueryChanged: (String, String) -> Unit,
    onMusicBrainzOptionsChanged: (Boolean, Boolean) -> Unit,
    onSearchMusicBrainz: () -> Unit,
    onSelectMusicBrainzRelease: (AlbumReleaseSummary) -> Unit,
    onSelectMusicBrainzDiscOption: (Int) -> Unit = {},
    onConfirmMusicBrainzDiscSelection: () -> Unit = {},
    onBackToMusicBrainzReleases: () -> Unit = {},
    onOpenPasteDialog: () -> Unit,
    onDismissPasteDialog: () -> Unit,
    onPasteTextChanged: (String) -> Unit,
    onPasteFromClipboard: () -> Unit,
    onConfirmPasteTracklist: () -> Unit,
    onOpenExportDialog: () -> Unit,
    onDismissExportDialog: () -> Unit,
    onUpdateExportOptions: (
        targetRelativePath: String?,
        createPlaylist: Boolean?,
        playlistName: String?,
        existingPlaylistId: Long?,
        clearExistingPlaylist: Boolean,
        outputFormat: com.personal.tunevault.domain.model.AudioFormat?,
        clearOutputFormat: Boolean,
        deleteSourceAfterSlice: Boolean?
    ) -> Unit,
    onCreateSubfolderForExport: (String) -> Unit,
    onApplySuggestedExportFolder: (String) -> Unit = onCreateSubfolderForExport,
    onRenameFolder: (String, String) -> Unit = { _, _ -> },
    onRequestDeleteFolder: (String) -> Unit = {},
    onConfirmDeleteFolder: (String, Boolean) -> Unit = { _, _ -> },
    onDismissDeleteFolderPrompt: () -> Unit = {},
    onClearFolderError: () -> Unit = {},
    onConfirmSliceAlbum: () -> Unit,
    onCancelSliceJob: () -> Unit,
    onSaveAsClickableChapters: () -> Unit,
    onOpenSettings: () -> Unit,
    onDismissSnackbar: () -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier,
    supportsTwoPane: Boolean = rememberAdaptivePaneTier().supportsTwoPane
) {
    val snackbarHostState = remember { SnackbarHostState() }
    var draftToDelete by remember { mutableStateOf<SlicingDraft?>(null) }

    LaunchedEffect(uiState.snackbarMessage) {
        uiState.snackbarMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            onDismissSnackbar()
        }
    }

    BackHandler(enabled = uiState.viewMode == StudioViewMode.EDITOR) {
        onCloseDraft()
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (uiState.isLoadingDraft) {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
            } else if (uiState.viewMode == StudioViewMode.HUB || uiState.activeDraft == null) {
                StudioHubContent(
                    uiState = uiState,
                    supportsTwoPane = supportsTwoPane,
                    onOpenDraft = onOpenDraft,
                    onRequestDeleteDraft = { draftToDelete = it },
                    onOpenLibraryMedia = onOpenLibraryMedia,
                    onOpenLibraryPicker = onOpenLibraryPicker,
                    onOpenSettings = onOpenSettings,
                    onDismissError = onDismissError
                )
            } else {
                val activeDraft = uiState.activeDraft
                if (supportsTwoPane) {
                    StudioEditorTwoPane(
                        draft = activeDraft,
                        uiState = uiState,
                        onCloseDraft = onCloseDraft,
                        onOpenMetadataDialog = onOpenMetadataDialog,
                        onToggleCascade = onToggleCascade,
                        onUndo = onUndo,
                        onAlignToSilences = onAlignToSilences,
                        onTogglePreviewPlayPause = onTogglePreviewPlayPause,
                        onPreviewSeekTo = onPreviewSeekTo,
                        onPreviewSeekBy = onPreviewSeekBy,
                        onAdjustSegmentStart = onAdjustSegmentStart,
                        onAdjustSegmentEnd = onAdjustSegmentEnd,
                        onAnchorSegmentStartAtPlayhead = onAnchorSegmentStartAtPlayhead,
                        onToggleCalibrationExpanded = onToggleCalibrationExpanded,
                        onCalibrationInputsChanged = onCalibrationInputsChanged,
                        onUsePlayheadAsCalibrationIntro = onUsePlayheadAsCalibrationIntro,
                        onApplyReferenceCalibration = onApplyReferenceCalibration,
                        onScaleTimelineToAudio = onScaleTimelineToAudio,
                        onPreviewSegmentStart = onPreviewSegmentStart,
                        onPreviewSegmentEnd = onPreviewSegmentEnd,
                        onPreviewTransition = onPreviewTransition,
                        onSplitSegment = onSplitSegment,
                        onMergeWithNext = onMergeWithNext,
                        onRemoveSegment = onRemoveSegment,
                        onOpenAddSegmentDialog = onOpenAddSegmentDialog,
                        onOpenEditSegmentDialog = onOpenEditSegmentDialog,
                        onImportYoutubeDescription = onImportYoutubeDescription,
                        onOpenCommentsDialog = onOpenCommentsDialog,
                        onOpenMusicBrainzDialog = onOpenMusicBrainzDialog,
                        onOpenPasteDialog = onOpenPasteDialog,
                        onOpenExportDialog = onOpenExportDialog,
                        onCancelSliceJob = onCancelSliceJob,
                        onSaveAsClickableChapters = onSaveAsClickableChapters,
                        onDismissError = onDismissError
                    )
                } else {
                    StudioEditorCompact(
                        draft = activeDraft,
                        uiState = uiState,
                        onCloseDraft = onCloseDraft,
                        onOpenMetadataDialog = onOpenMetadataDialog,
                        onToggleCascade = onToggleCascade,
                        onUndo = onUndo,
                        onAlignToSilences = onAlignToSilences,
                        onTogglePreviewPlayPause = onTogglePreviewPlayPause,
                        onPreviewSeekTo = onPreviewSeekTo,
                        onAdjustSegmentStart = onAdjustSegmentStart,
                        onAdjustSegmentEnd = onAdjustSegmentEnd,
                        onAnchorSegmentStartAtPlayhead = onAnchorSegmentStartAtPlayhead,
                        onToggleCalibrationExpanded = onToggleCalibrationExpanded,
                        onCalibrationInputsChanged = onCalibrationInputsChanged,
                        onUsePlayheadAsCalibrationIntro = onUsePlayheadAsCalibrationIntro,
                        onApplyReferenceCalibration = onApplyReferenceCalibration,
                        onScaleTimelineToAudio = onScaleTimelineToAudio,
                        onPreviewSegmentStart = onPreviewSegmentStart,
                        onPreviewSegmentEnd = onPreviewSegmentEnd,
                        onPreviewTransition = onPreviewTransition,
                        onSplitSegment = onSplitSegment,
                        onMergeWithNext = onMergeWithNext,
                        onRemoveSegment = onRemoveSegment,
                        onOpenAddSegmentDialog = onOpenAddSegmentDialog,
                        onOpenEditSegmentDialog = onOpenEditSegmentDialog,
                        onImportYoutubeDescription = onImportYoutubeDescription,
                        onOpenCommentsDialog = onOpenCommentsDialog,
                        onOpenMusicBrainzDialog = onOpenMusicBrainzDialog,
                        onOpenPasteDialog = onOpenPasteDialog,
                        onOpenExportDialog = onOpenExportDialog,
                        onCancelSliceJob = onCancelSliceJob,
                        onSaveAsClickableChapters = onSaveAsClickableChapters,
                        onDismissError = onDismissError
                    )
                }
            }
        }
    }

    // Dialogs
    if (uiState.libraryPickerDialog.isVisible) {
        LibraryMediaPickerDialog(
            state = uiState.libraryPickerDialog,
            libraryMedia = uiState.libraryMedia,
            onQueryChanged = onLibraryPickerQueryChanged,
            onSelectMedia = { onOpenLibraryMedia(it.id) },
            onDismiss = onDismissLibraryPicker
        )
    }

    if (uiState.musicBrainzDialog.isVisible) {
        MusicBrainzImporterDialog(
            state = uiState.musicBrainzDialog,
            onQueryChanged = onMusicBrainzQueryChanged,
            onOptionsChanged = onMusicBrainzOptionsChanged,
            onSearch = onSearchMusicBrainz,
            onSelectRelease = onSelectMusicBrainzRelease,
            onSelectDiscOption = onSelectMusicBrainzDiscOption,
            onConfirmDiscSelection = onConfirmMusicBrainzDiscSelection,
            onBackToReleases = onBackToMusicBrainzReleases,
            onDismiss = onDismissMusicBrainzDialog
        )
    }

    if (uiState.commentsDialog.isVisible) {
        CommentsImporterDialog(
            state = uiState.commentsDialog,
            onUrlChanged = onCommentsUrlChanged,
            onSearch = onSearchComments,
            onSelectCandidate = onSelectCommentCandidate,
            onDismiss = onDismissCommentsDialog
        )
    }

    if (uiState.pasteDialog.isVisible) {
        PasteTracklistDialog(
            state = uiState.pasteDialog,
            onTextChanged = onPasteTextChanged,
            onPasteFromClipboard = onPasteFromClipboard,
            onConfirm = onConfirmPasteTracklist,
            onDismiss = onDismissPasteDialog
        )
    }

    if (uiState.descriptionCandidatesDialog.isVisible) {
        DescriptionCandidatesDialog(
            state = uiState.descriptionCandidatesDialog,
            onSelect = onSelectDescriptionCandidate,
            onDismiss = onDismissDescriptionCandidatesDialog
        )
    }

    if (uiState.segmentEditorDialog.isVisible) {
        SegmentEditorDialog(
            state = uiState.segmentEditorDialog,
            onChanged = onSegmentEditorChanged,
            onCascadeChanged = onSegmentEditorCascadeChanged,
            onUseCursorForStart = onUseCursorForSegmentEditorStart,
            onUseCursorForEnd = onUseCursorForSegmentEditorEnd,
            onConfirm = onConfirmSegmentEditor,
            onDismiss = onDismissSegmentEditorDialog
        )
    }

    if (uiState.metadataDialog.isVisible) {
        DraftMetadataDialog(
            state = uiState.metadataDialog,
            onChanged = onUpdateMetadataDraft,
            onConfirm = onSaveMetadataDialog,
            onDismiss = onDismissMetadataDialog
        )
    }

    if (uiState.exportDialog.isVisible) {
        SliceExportDialog(
            state = uiState.exportDialog,
            trackCount = uiState.timeline.segments.size,
            folders = uiState.availableFolders,
            playlists = uiState.availablePlaylists,
            isLinkedLibraryItem = uiState.isLinkedLibraryItem,
            folderManagement = uiState.folderManagement,
            stagedFolders = uiState.stagedFolders,
            suggestedFolderPath = uiState.suggestedExportFolderPath,
            canManageFolders = !uiState.primaryRootUri.isNullOrBlank(),
            onUpdate = onUpdateExportOptions,
            onCreateSubfolder = onCreateSubfolderForExport,
            onApplySuggestedFolder = onApplySuggestedExportFolder,
            onRenameFolder = onRenameFolder,
            onRequestDeleteFolder = onRequestDeleteFolder,
            onConfirmDeleteFolder = onConfirmDeleteFolder,
            onDismissDeleteFolderPrompt = onDismissDeleteFolderPrompt,
            onClearFolderError = onClearFolderError,
            onConfirm = onConfirmSliceAlbum,
            onDismiss = onDismissExportDialog
        )
    }

    draftToDelete?.let { draft ->
        AlertDialog(
            onDismissRequest = { draftToDelete = null },
            title = { Text("Excluir rascunho?") },
            text = { Text("Remover o projeto \"${draft.albumTitle}\" da lista do Estúdio?") },
            confirmButton = {
                Button(
                    onClick = {
                        draftToDelete = null
                        onDeleteDraft(draft.id)
                    }
                ) {
                    Text("Excluir")
                }
            },
            dismissButton = {
                TextButton(onClick = { draftToDelete = null }) {
                    Text("Cancelar")
                }
            }
        )
    }
}

// ============================================================================
// HUB (Projects/Drafts + Open Any Local Library Media)
// ============================================================================

@Composable
private fun StudioHubContent(
    uiState: SlicingStudioUiState,
    supportsTwoPane: Boolean,
    onOpenDraft: (Long) -> Unit,
    onRequestDeleteDraft: (SlicingDraft) -> Unit,
    onOpenLibraryMedia: (Long) -> Unit,
    onOpenLibraryPicker: () -> Unit,
    onOpenSettings: () -> Unit,
    onDismissError: () -> Unit
) {
    if (supportsTwoPane) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(TuneVaultSpacing.Large),
            horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Large)
        ) {
            Column(
                modifier = Modifier
                    .weight(0.52f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Medium)
            ) {
                StudioHubHeader(onOpenLibraryPicker = onOpenLibraryPicker)
                uiState.errorMessage?.let { err ->
                    TuneVaultStatusBanner(message = err, tone = BannerTone.ERROR, onDismiss = onDismissError)
                }
                if (uiState.primaryRootUri.isNullOrBlank()) {
                    MissingSafBanner(onOpenSettings = onOpenSettings)
                }
                DraftsList(
                    drafts = uiState.drafts,
                    onOpenDraft = onOpenDraft,
                    onRequestDeleteDraft = onRequestDeleteDraft,
                    modifier = Modifier.weight(1f)
                )
            }
            VerticalDivider()
            Column(
                modifier = Modifier
                    .weight(0.48f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Medium)
            ) {
                Text(
                    text = "Abrir Mídia da Biblioteca",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                )
                Text(
                    text = "Selecione qualquer áudio ou vídeo offline para fatiar em faixas ou gerar índice clicável.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                QuickLibraryMediaList(
                    items = uiState.libraryMedia,
                    onOpenLibraryMedia = onOpenLibraryMedia,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = TuneVaultSpacing.Large, vertical = TuneVaultSpacing.Medium),
            verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Medium)
        ) {
            StudioHubHeader(onOpenLibraryPicker = onOpenLibraryPicker)
            uiState.errorMessage?.let { err ->
                TuneVaultStatusBanner(message = err, tone = BannerTone.ERROR, onDismiss = onDismissError)
            }
            if (uiState.primaryRootUri.isNullOrBlank()) {
                MissingSafBanner(onOpenSettings = onOpenSettings)
            }
            DraftsList(
                drafts = uiState.drafts,
                onOpenDraft = onOpenDraft,
                onRequestDeleteDraft = onRequestDeleteDraft,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun StudioHubHeader(onOpenLibraryPicker: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)) {
        Text(
            text = "Estúdio de Fatiamento",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        Text(
            text = "Fatie álbuns com pré-escuta de transição (-3s/+4s), silêncios FFmpeg e importação do MusicBrainz, ou gere índices clicáveis.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        FilledTonalButton(
            onClick = onOpenLibraryPicker,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Outlined.LibraryMusic, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(TuneVaultSpacing.Small))
            Text("Abrir Mídia da Biblioteca")
        }
    }
}

@Composable
private fun MissingSafBanner(onOpenSettings: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        TuneVaultStatusBanner(
            message = "Configure sua pasta raiz SAF antes de exportar faixas fatiadas.",
            tone = BannerTone.INFO
        )
        TextButton(onClick = onOpenSettings) {
            Text("Abrir Ajustes")
        }
    }
}

@Composable
private fun DraftsList(
    drafts: List<SlicingDraft>,
    onOpenDraft: (Long) -> Unit,
    onRequestDeleteDraft: (SlicingDraft) -> Unit,
    modifier: Modifier = Modifier
) {
    if (drafts.isEmpty()) {
        Box(
            modifier = modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(TuneVaultSpacing.ExtraLarge),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ContentCut,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(36.dp)
                    )
                    Text(
                        text = "Nenhum projeto em andamento",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Baixe um vídeo no modo \"Álbum para Fatiar\" ou abra qualquer mídia local da biblioteca acima.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        return
    }

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small),
        contentPadding = PaddingValues(bottom = TuneVaultSpacing.Large)
    ) {
        items(drafts, key = { it.id }) { draft ->
            ElevatedCard(
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenDraft(draft.id) }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(TuneVaultSpacing.Medium),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Medium)
                ) {
                    MediaArtworkImage(
                        thumbnailPath = draft.coverArtPath,
                        mediaType = MediaType.AUDIO,
                        contentDescription = draft.albumTitle,
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(10.dp)),
                        iconSize = 24.dp
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = draft.albumTitle.ifBlank { "Álbum sem título" },
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val meta = buildList {
                            draft.artistName?.takeIf { it.isNotBlank() }?.let(::add)
                            add(
                                if (draft.segments.size == 1) "1 faixa" else "${draft.segments.size} faixas"
                            )
                        }.joinToString(" • ")
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Folder,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = draft.targetRelativePath.ifBlank { "Pasta Geral" },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(onClick = { onRequestDeleteDraft(draft) }) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = "Excluir rascunho",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickLibraryMediaList(
    items: List<MediaItem>,
    onOpenLibraryMedia: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    if (items.isEmpty()) {
        Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text(
                text = "Nenhuma mídia offline indexada ainda.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
    ) {
        items(items, key = { it.id }) { item ->
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onOpenLibraryMedia(item.id) }
            ) {
                Row(
                    modifier = Modifier.padding(TuneVaultSpacing.Small + 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
                ) {
                    MediaArtworkImage(
                        thumbnailPath = item.thumbnailPath,
                        mediaType = item.mediaType,
                        contentDescription = item.title,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(8.dp)),
                        iconSize = 20.dp
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val info = buildList {
                            item.artist?.takeIf { it.isNotBlank() }?.let(::add)
                            if (item.durationMs > 0L) add(TimeFormatters.formatDisplay(item.durationMs))
                            if (item.chapterCount > 0) add("📑 ${item.chapterCount}")
                        }.joinToString(" • ")
                        if (info.isNotEmpty()) {
                            Text(
                                text = info,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                    Icon(
                        imageVector = Icons.Outlined.ContentCut,
                        contentDescription = "Abrir no Estúdio",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

// ============================================================================
// EDITOR — TABLET 11" TWO-PANE (Wireframe 3.3-B)
// ============================================================================

@Composable
private fun StudioEditorTwoPane(
    draft: SlicingDraft,
    uiState: SlicingStudioUiState,
    onCloseDraft: () -> Unit,
    onOpenMetadataDialog: () -> Unit,
    onToggleCascade: (Boolean) -> Unit,
    onUndo: () -> Unit,
    onAlignToSilences: () -> Unit,
    onTogglePreviewPlayPause: () -> Unit,
    onPreviewSeekTo: (Long) -> Unit,
    onPreviewSeekBy: (Long) -> Unit,
    onAdjustSegmentStart: (Int, Long) -> Unit,
    onAdjustSegmentEnd: (Int, Long) -> Unit,
    onAnchorSegmentStartAtPlayhead: (Int) -> Unit,
    onToggleCalibrationExpanded: () -> Unit,
    onCalibrationInputsChanged: (String, String) -> Unit,
    onUsePlayheadAsCalibrationIntro: () -> Unit,
    onApplyReferenceCalibration: () -> Unit,
    onScaleTimelineToAudio: () -> Unit,
    onPreviewSegmentStart: (Int) -> Unit,
    onPreviewSegmentEnd: (Int) -> Unit,
    onPreviewTransition: (Int) -> Unit,
    onSplitSegment: (Int) -> Unit,
    onMergeWithNext: (Int) -> Unit,
    onRemoveSegment: (Int) -> Unit,
    onOpenAddSegmentDialog: () -> Unit,
    onOpenEditSegmentDialog: (Int) -> Unit,
    onImportYoutubeDescription: () -> Unit,
    onOpenCommentsDialog: () -> Unit,
    onOpenMusicBrainzDialog: () -> Unit,
    onOpenPasteDialog: () -> Unit,
    onOpenExportDialog: () -> Unit,
    onCancelSliceJob: () -> Unit,
    onSaveAsClickableChapters: () -> Unit,
    onDismissError: () -> Unit
) {
    Row(modifier = Modifier.fillMaxSize()) {
        // Left Pane: Preview Player + Global Controls + Conclusion Actions
        Column(
            modifier = Modifier
                .weight(0.43f)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                .padding(TuneVaultSpacing.Large),
            verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Medium)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
            ) {
                IconButton(onClick = onCloseDraft) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Voltar para projetos")
                }
                MediaArtworkImage(
                    thumbnailPath = draft.coverArtPath,
                    mediaType = MediaType.AUDIO,
                    contentDescription = draft.albumTitle,
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(10.dp)),
                    iconSize = 24.dp
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = draft.albumTitle.ifBlank { "Estúdio" },
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    draft.artistName?.takeIf { it.isNotBlank() }?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    uiState.sourceDetailedQualityLabel?.let { qualityLabel ->
                        Spacer(Modifier.height(2.dp))
                        TuneVaultBadgePill(
                            text = qualityLabel,
                            isWarning = uiState.sourceAudioQualityTier == AudioQualityTier.LOW
                        )
                    }
                }
                IconButton(onClick = onOpenMetadataDialog) {
                    Icon(Icons.Outlined.Edit, contentDescription = "Editar metadados")
                }
            }

            uiState.errorMessage?.let { err ->
                TuneVaultStatusBanner(message = err, tone = BannerTone.ERROR, onDismiss = onDismissError)
            }

            SliceProgressBanner(
                workState = uiState.sliceWorkState,
                onCancel = onCancelSliceJob
            )

            // Preview Audio Card
            TuneVaultSectionCard(
                title = "Prévia Áudio Local",
                subtitle = "Busca instantânea sem perda de qualidade"
            ) {
                StudioTimelineSeekBar(
                    positionMs = uiState.previewState.positionMs,
                    durationMs = uiState.effectiveDurationMs,
                    timeline = uiState.timeline,
                    activeMode = uiState.previewState.activeMode,
                    onSeekTo = onPreviewSeekTo
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { onPreviewSeekBy(-5_000L) }) {
                        Icon(Icons.Rounded.FastRewind, contentDescription = "Voltar 5 segundos")
                    }
                    Spacer(Modifier.width(TuneVaultSpacing.Small))
                    FilledIconButton(
                        onClick = onTogglePreviewPlayPause,
                        modifier = Modifier.size(52.dp)
                    ) {
                        Icon(
                            imageVector = if (uiState.previewState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (uiState.previewState.isPlaying) "Pausar" else "Tocar",
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Spacer(Modifier.width(TuneVaultSpacing.Small))
                    IconButton(onClick = { onPreviewSeekBy(5_000L) }) {
                        Icon(Icons.Rounded.FastForward, contentDescription = "Avançar 5 segundos")
                    }
                }

                if (uiState.hasMultipleSegments) {
                    val idx = uiState.safeFocusedTransitionIndex
                    val from = uiState.timeline.segments[idx]
                    val to = uiState.timeline.segments[idx + 1]
                    FilledTonalButton(
                        onClick = { onPreviewTransition(idx) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.SwapHoriz, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(TuneVaultSpacing.Small))
                        Text("Ouvir Transição #${from.trackNumber}→#${to.trackNumber} (-3s/+4s)")
                    }
                }
            }

            // Global Slicing Controls Card
            TuneVaultSectionCard(title = "Controles Globais") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Propagar em Cascata",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                        )
                        Text(
                            text = "Desloca todas as faixas seguintes juntas.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = uiState.cascadeEnabled,
                        onCheckedChange = onToggleCascade
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
                ) {
                    FilledTonalButton(
                        onClick = onAlignToSilences,
                        enabled = !uiState.isDetectingSilences && uiState.timeline.segments.isNotEmpty(),
                        modifier = Modifier.weight(1f)
                    ) {
                        if (uiState.isDetectingSilences) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Outlined.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                        Spacer(Modifier.width(6.dp))
                        Text("🪄 Silêncios", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onUndo,
                        enabled = uiState.canUndo,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("↩ Desfazer", maxLines = 1)
                    }
                }
            }

            // Conclusion Card
            TuneVaultSectionCard(
                title = "Conclusão",
                subtitle = "Destino: ${draft.targetRelativePath.ifBlank { "Pasta Geral" }}"
            ) {
                Button(
                    onClick = onOpenExportDialog,
                    enabled = uiState.timeline.segments.isNotEmpty() && !uiState.isSlicing && !uiState.isSavingChapters,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Outlined.ContentCut, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(TuneVaultSpacing.Small))
                    Text("✂ Fatiar em Arquivos (${uiState.timeline.segments.size})")
                }
                OutlinedButton(
                    onClick = onSaveAsClickableChapters,
                    enabled = uiState.timeline.segments.isNotEmpty() && !uiState.isSlicing && !uiState.isSavingChapters,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (uiState.isSavingChapters) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Outlined.Bookmarks, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(TuneVaultSpacing.Small))
                    Text("📑 Salvar apenas como Índice Clicável")
                }
            }
        }

        VerticalDivider()

        // Right Pane: Importers + Tracklist
        Column(
            modifier = Modifier
                .weight(0.57f)
                .fillMaxHeight()
                .padding(horizontal = TuneVaultSpacing.Large, vertical = TuneVaultSpacing.Medium),
            verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Tracklist (${uiState.timeline.segments.size} faixas)",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                )
                TuneVaultBadgePill(text = "Auto-save ativo")
            }

            TracklistImporterBar(
                isImportingDescription = uiState.isImportingDescription,
                onImportDescription = onImportYoutubeDescription,
                onOpenComments = onOpenCommentsDialog,
                onOpenMusicBrainz = onOpenMusicBrainzDialog,
                onOpenPasteText = onOpenPasteDialog,
                onAddManualSegment = onOpenAddSegmentDialog
            )

            StudioTracklistList(
                uiState = uiState,
                onAdjustSegmentStart = onAdjustSegmentStart,
                onAdjustSegmentEnd = onAdjustSegmentEnd,
                onAnchorSegmentStartAtPlayhead = onAnchorSegmentStartAtPlayhead,
                onToggleCalibrationExpanded = onToggleCalibrationExpanded,
                onCalibrationInputsChanged = onCalibrationInputsChanged,
                onUsePlayheadAsCalibrationIntro = onUsePlayheadAsCalibrationIntro,
                onApplyReferenceCalibration = onApplyReferenceCalibration,
                onScaleTimelineToAudio = onScaleTimelineToAudio,
                onPreviewSegmentStart = onPreviewSegmentStart,
                onPreviewSegmentEnd = onPreviewSegmentEnd,
                onPreviewTransition = onPreviewTransition,
                onSplitSegment = onSplitSegment,
                onMergeWithNext = onMergeWithNext,
                onRemoveSegment = onRemoveSegment,
                onOpenEditSegmentDialog = onOpenEditSegmentDialog,
                onImportYoutubeDescription = onImportYoutubeDescription,
                onOpenMusicBrainzDialog = onOpenMusicBrainzDialog,
                onOpenAddSegmentDialog = onOpenAddSegmentDialog,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

// ============================================================================
// EDITOR — SMARTPHONE COMPACT (Pinned Header + Scrollable Tracklist)
// ============================================================================

@Composable
private fun StudioEditorCompact(
    draft: SlicingDraft,
    uiState: SlicingStudioUiState,
    onCloseDraft: () -> Unit,
    onOpenMetadataDialog: () -> Unit,
    onToggleCascade: (Boolean) -> Unit,
    onUndo: () -> Unit,
    onAlignToSilences: () -> Unit,
    onTogglePreviewPlayPause: () -> Unit,
    onPreviewSeekTo: (Long) -> Unit,
    onAdjustSegmentStart: (Int, Long) -> Unit,
    onAdjustSegmentEnd: (Int, Long) -> Unit,
    onAnchorSegmentStartAtPlayhead: (Int) -> Unit,
    onToggleCalibrationExpanded: () -> Unit,
    onCalibrationInputsChanged: (String, String) -> Unit,
    onUsePlayheadAsCalibrationIntro: () -> Unit,
    onApplyReferenceCalibration: () -> Unit,
    onScaleTimelineToAudio: () -> Unit,
    onPreviewSegmentStart: (Int) -> Unit,
    onPreviewSegmentEnd: (Int) -> Unit,
    onPreviewTransition: (Int) -> Unit,
    onSplitSegment: (Int) -> Unit,
    onMergeWithNext: (Int) -> Unit,
    onRemoveSegment: (Int) -> Unit,
    onOpenAddSegmentDialog: () -> Unit,
    onOpenEditSegmentDialog: (Int) -> Unit,
    onImportYoutubeDescription: () -> Unit,
    onOpenCommentsDialog: () -> Unit,
    onOpenMusicBrainzDialog: () -> Unit,
    onOpenPasteDialog: () -> Unit,
    onOpenExportDialog: () -> Unit,
    onCancelSliceJob: () -> Unit,
    onSaveAsClickableChapters: () -> Unit,
    onDismissError: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        // Pinned Compact Header
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = TuneVaultSpacing.Medium, vertical = TuneVaultSpacing.Small),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IconButton(onClick = onCloseDraft, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Voltar")
                    }
                    MediaArtworkImage(
                        thumbnailPath = draft.coverArtPath,
                        mediaType = MediaType.AUDIO,
                        contentDescription = draft.albumTitle,
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(8.dp)),
                        iconSize = 18.dp
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 6.dp)
                    ) {
                        Text(
                            text = draft.albumTitle.ifBlank { "Estúdio" },
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${uiState.timeline.segments.size} faixas • auto-save",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        uiState.sourceDetailedQualityLabel?.let { qualityLabel ->
                            Spacer(Modifier.height(2.dp))
                            TuneVaultBadgePill(
                                text = qualityLabel,
                                isWarning = uiState.sourceAudioQualityTier == AudioQualityTier.LOW
                            )
                        }
                    }
                    IconButton(onClick = onOpenMetadataDialog, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Outlined.Edit, contentDescription = "Metadados", modifier = Modifier.size(18.dp))
                    }
                    IconButton(
                        onClick = onUndo,
                        enabled = uiState.canUndo,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "Desfazer", modifier = Modifier.size(20.dp))
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
                ) {
                    FilledIconButton(
                        onClick = onTogglePreviewPlayPause,
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(
                            imageVector = if (uiState.previewState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (uiState.previewState.isPlaying) "Pausar" else "Tocar",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    StudioTimelineSeekBar(
                        positionMs = uiState.previewState.positionMs,
                        durationMs = uiState.effectiveDurationMs,
                        timeline = uiState.timeline,
                        activeMode = uiState.previewState.activeMode,
                        onSeekTo = onPreviewSeekTo,
                        compact = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Switch(
                            checked = uiState.cascadeEnabled,
                            onCheckedChange = onToggleCascade
                        )
                        Text(
                            text = "Propagar em Cascata",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                    FilledTonalButton(
                        onClick = onAlignToSilences,
                        enabled = !uiState.isDetectingSilences && uiState.timeline.segments.isNotEmpty(),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.height(34.dp)
                    ) {
                        if (uiState.isDetectingSilences) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Outlined.AutoFixHigh, contentDescription = null, modifier = Modifier.size(15.dp))
                        }
                        Spacer(Modifier.width(4.dp))
                        Text("🪄 Silêncios", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }

        // Scrollable Body
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = TuneVaultSpacing.Medium, vertical = TuneVaultSpacing.Small),
            verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
        ) {
            uiState.errorMessage?.let { err ->
                TuneVaultStatusBanner(message = err, tone = BannerTone.ERROR, onDismiss = onDismissError)
            }
            SliceProgressBanner(
                workState = uiState.sliceWorkState,
                onCancel = onCancelSliceJob
            )
            TracklistImporterBar(
                isImportingDescription = uiState.isImportingDescription,
                onImportDescription = onImportYoutubeDescription,
                onOpenComments = onOpenCommentsDialog,
                onOpenMusicBrainz = onOpenMusicBrainzDialog,
                onOpenPasteText = onOpenPasteDialog,
                onAddManualSegment = onOpenAddSegmentDialog
            )
            StudioTracklistList(
                uiState = uiState,
                onAdjustSegmentStart = onAdjustSegmentStart,
                onAdjustSegmentEnd = onAdjustSegmentEnd,
                onAnchorSegmentStartAtPlayhead = onAnchorSegmentStartAtPlayhead,
                onToggleCalibrationExpanded = onToggleCalibrationExpanded,
                onCalibrationInputsChanged = onCalibrationInputsChanged,
                onUsePlayheadAsCalibrationIntro = onUsePlayheadAsCalibrationIntro,
                onApplyReferenceCalibration = onApplyReferenceCalibration,
                onScaleTimelineToAudio = onScaleTimelineToAudio,
                onPreviewSegmentStart = onPreviewSegmentStart,
                onPreviewSegmentEnd = onPreviewSegmentEnd,
                onPreviewTransition = onPreviewTransition,
                onSplitSegment = onSplitSegment,
                onMergeWithNext = onMergeWithNext,
                onRemoveSegment = onRemoveSegment,
                onOpenEditSegmentDialog = onOpenEditSegmentDialog,
                onImportYoutubeDescription = onImportYoutubeDescription,
                onOpenMusicBrainzDialog = onOpenMusicBrainzDialog,
                onOpenAddSegmentDialog = onOpenAddSegmentDialog,
                modifier = Modifier.weight(1f)
            )
        }

        // Bottom Action Bar
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 3.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = TuneVaultSpacing.Medium, vertical = TuneVaultSpacing.Small),
                horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
            ) {
                OutlinedButton(
                    onClick = onSaveAsClickableChapters,
                    enabled = uiState.timeline.segments.isNotEmpty() && !uiState.isSlicing && !uiState.isSavingChapters,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("📑 Índice Clicável", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Button(
                    onClick = onOpenExportDialog,
                    enabled = uiState.timeline.segments.isNotEmpty() && !uiState.isSlicing && !uiState.isSavingChapters,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("✂ Fatiar (${uiState.timeline.segments.size})", maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun StudioTracklistList(
    uiState: SlicingStudioUiState,
    onAdjustSegmentStart: (Int, Long) -> Unit,
    onAdjustSegmentEnd: (Int, Long) -> Unit,
    onAnchorSegmentStartAtPlayhead: (Int) -> Unit,
    onToggleCalibrationExpanded: () -> Unit,
    onCalibrationInputsChanged: (String, String) -> Unit,
    onUsePlayheadAsCalibrationIntro: () -> Unit,
    onApplyReferenceCalibration: () -> Unit,
    onScaleTimelineToAudio: () -> Unit,
    onPreviewSegmentStart: (Int) -> Unit,
    onPreviewSegmentEnd: (Int) -> Unit,
    onPreviewTransition: (Int) -> Unit,
    onSplitSegment: (Int) -> Unit,
    onMergeWithNext: (Int) -> Unit,
    onRemoveSegment: (Int) -> Unit,
    onOpenEditSegmentDialog: (Int) -> Unit,
    onImportYoutubeDescription: () -> Unit,
    onOpenMusicBrainzDialog: () -> Unit,
    onOpenAddSegmentDialog: () -> Unit,
    modifier: Modifier = Modifier
) {
    val segments = uiState.timeline.segments
    if (segments.isEmpty()) {
        Box(modifier = modifier.fillMaxWidth()) {
            StudioEmptyTracklistCard(
                onImportDescription = onImportYoutubeDescription,
                onOpenMusicBrainz = onOpenMusicBrainzDialog,
                onAddManualSegment = onOpenAddSegmentDialog
            )
        }
        return
    }

    val activeMode = uiState.previewState.activeMode
    val isPreviewPlaying = uiState.previewState.isPlaying

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small),
        contentPadding = PaddingValues(bottom = TuneVaultSpacing.Large)
    ) {
        val officialTotalMs = uiState.officialTotalDurationMs
        if (uiState.showCalibrationCard && officialTotalMs != null) {
            item(key = "musicbrainz_calibration") {
                MusicBrainzCalibrationCard(
                    audioDurationMs = uiState.effectiveDurationMs,
                    officialTotalDurationMs = officialTotalMs,
                    hasEstimatedDurations = uiState.timeline.hasEstimatedDurations,
                    controls = uiState.calibrationControls,
                    onToggleExpanded = onToggleCalibrationExpanded,
                    onInputsChanged = onCalibrationInputsChanged,
                    onUsePlayheadAsIntro = onUsePlayheadAsCalibrationIntro,
                    onApplyCalibration = onApplyReferenceCalibration,
                    onScaleToAudio = onScaleTimelineToAudio
                )
            }
        }

        itemsIndexed(
            items = segments,
            key = { _, seg -> seg.id }
        ) { index, segment ->
            val isStartActive = isPreviewPlaying &&
                activeMode is PreviewMode.SegmentStart &&
                activeMode.segmentId == segment.id
            val isEndActive = isPreviewPlaying &&
                activeMode is PreviewMode.SegmentEnd &&
                activeMode.segmentId == segment.id

            SliceSegmentCard(
                segment = segment,
                index = index,
                canMergeWithNext = index < segments.lastIndex,
                isStartPreviewActive = isStartActive,
                isEndPreviewActive = isEndActive,
                onEdit = { onOpenEditSegmentDialog(index) },
                onAdjustStart = { delta -> onAdjustSegmentStart(index, delta) },
                onAdjustEnd = { delta -> onAdjustSegmentEnd(index, delta) },
                onAnchorStartAtPlayhead = { onAnchorSegmentStartAtPlayhead(index) },
                onPreviewStart = { onPreviewSegmentStart(index) },
                onPreviewEnd = { onPreviewSegmentEnd(index) },
                onSplit = { onSplitSegment(index) },
                onMergeWithNext = { onMergeWithNext(index) },
                onRemove = { onRemoveSegment(index) }
            )

            if (index < segments.lastIndex) {
                val next = segments[index + 1]
                val isTransitionActive = isPreviewPlaying &&
                    activeMode is PreviewMode.Transition &&
                    activeMode.fromSegmentId == segment.id &&
                    activeMode.toSegmentId == next.id

                TransitionBridgeRow(
                    fromSegment = segment,
                    toSegment = next,
                    isActive = isTransitionActive,
                    onTestTransition = { onPreviewTransition(index) }
                )
            }
        }
    }
}

@Composable
private fun SliceProgressBanner(
    workState: AlbumSliceWorkState,
    onCancel: () -> Unit
) {
    if (workState !is AlbumSliceWorkState.Running) return
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(TuneVaultSpacing.Medium),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = if (workState.totalTracks > 0 && workState.currentTrack > 0) {
                        "Fatiando faixa ${workState.currentTrack}/${workState.totalTracks}"
                    } else {
                        "Preparando fatiamento..."
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
                IconButton(onClick = onCancel, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Cancelar fatiamento",
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            if (!workState.trackTitle.isNullOrBlank()) {
                Text(
                    text = workState.trackTitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (workState.totalTracks > 0 && workState.currentTrack > 0) {
                LinearProgressIndicator(
                    progress = { (workState.currentTrack.toFloat() / workState.totalTracks.toFloat()).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
    }
}
