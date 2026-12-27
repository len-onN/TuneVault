package com.personal.tunevault.presentation.download

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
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
import com.personal.tunevault.domain.model.AudioFormat
import com.personal.tunevault.domain.model.DiagnosticLogEntry
import com.personal.tunevault.domain.model.DownloadMode
import com.personal.tunevault.domain.model.DownloadStatus
import com.personal.tunevault.domain.model.DownloadTask
import com.personal.tunevault.domain.model.VideoQuality
import com.personal.tunevault.presentation.common.DiagnosticDetailDialog

@Composable
fun DownloadRoute(
    onOpenSettings: () -> Unit,
    onOpenInStudio: (draftId: Long?) -> Unit,
    viewModel: DownloadViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is DownloadScreenEvent.OpenInStudio -> onOpenInStudio(event.draftId)
            }
        }
    }

    val readClipboard: () -> String? = remember(context) {
        { readPrimaryClipboardText(context) }
    }

    DownloadScreen(
        uiState = uiState,
        onUrlInputChanged = viewModel::onUrlInputChanged,
        onSubmitUrl = { viewModel.onSubmitUrl() },
        onPasteFromClipboard = { viewModel.onPasteText(readClipboard()) },
        onDismissConfigSheet = viewModel::onDismissConfigSheet,
        onCancelReconfiguration = viewModel::onCancelReconfiguration,
        onEditCancelledTask = viewModel::onEditCancelledTask,
        onEditCancelledBatch = viewModel::onEditCancelledBatch,
        onInspectionScopeSelected = viewModel::onInspectionScopeSelected,
        onTogglePlaylistEntry = viewModel::onTogglePlaylistEntry,
        onSelectAllPlaylistEntries = viewModel::onSelectAllPlaylistEntries,
        onSelectOnlyNewPlaylistEntries = viewModel::onSelectOnlyNewPlaylistEntries,
        onClearPlaylistSelection = viewModel::onClearPlaylistSelection,
        onPlaylistAlbumTitleChanged = viewModel::onPlaylistAlbumTitleChanged,
        onPlaylistArtistChanged = viewModel::onPlaylistArtistChanged,
        onCreateLocalPlaylistForBatchChanged = viewModel::onCreateLocalPlaylistForBatchChanged,
        onApplyBatchNumberingChanged = viewModel::onApplyBatchNumberingChanged,
        onModeSelected = viewModel::onModeSelected,
        onVideoQualitySelected = viewModel::onVideoQualitySelected,
        onAudioFormatSelected = viewModel::onAudioFormatSelected,
        onAudioTrackToggled = viewModel::onAudioTrackToggled,
        onResetExtraAudioTracks = viewModel::onResetExtraAudioTracks,
        onToggleShowAllAudioTracks = viewModel::onToggleShowAllAudioTracks,
        onTrimEnabledChanged = viewModel::onTrimEnabledChanged,
        onTrimStartChanged = viewModel::onTrimStartChanged,
        onTrimEndChanged = viewModel::onTrimEndChanged,
        onFolderSelected = viewModel::onFolderSelected,
        onCreateSubfolder = viewModel::onCreateSubfolder,
        onApplySuggestedFolder = viewModel::onApplySuggestedFolder,
        onRenameFolder = viewModel::onRenameFolder,
        onRequestDeleteFolder = viewModel::onRequestDeleteFolder,
        onConfirmDeleteFolder = viewModel::onConfirmDeleteFolder,
        onDismissDeleteFolderPrompt = viewModel::onDismissDeleteFolderPrompt,
        onClearFolderError = viewModel::onClearFolderError,
        onPlaylistSelected = viewModel::onPlaylistSelected,
        onCreatePlaylist = viewModel::onCreatePlaylist,
        onRetryInspection = viewModel::onRetryInspection,
        onConfirmDownload = viewModel::onConfirmDownload,
        onCancelTask = viewModel::onCancelTask,
        onCancelBatch = viewModel::onCancelBatch,
        onRetryTask = viewModel::onRetryTask,
        onRetryFailedInBatch = viewModel::onRetryFailedInBatch,
        onRemoveTask = viewModel::onRemoveTask,
        onRemoveBatch = viewModel::onRemoveBatch,
        onClearCompleted = viewModel::onClearCompleted,
        onOpenAlbumInStudio = viewModel::onOpenAlbumInStudio,
        onOpenSettings = onOpenSettings,
        onViewTaskDiagnostic = viewModel::onViewTaskDiagnostic,
        onViewBatchDiagnostic = viewModel::onViewBatchDiagnostic,
        onSelectDiagnosticEntry = viewModel::onSelectDiagnosticEntry,
        onDismissDiagnosticDialog = viewModel::onDismissDiagnosticDialog,
        onDiagnosticCopied = viewModel::onDiagnosticCopied,
        onDismissSnackbar = viewModel::onDismissSnackbar,
        onDismissError = viewModel::onDismissError
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadScreen(
    uiState: DownloadScreenUiState,
    onUrlInputChanged: (String) -> Unit,
    onSubmitUrl: () -> Unit,
    onPasteFromClipboard: () -> Unit,
    onDismissConfigSheet: () -> Unit,
    onModeSelected: (DownloadMode) -> Unit,
    onVideoQualitySelected: (VideoQuality) -> Unit,
    onAudioFormatSelected: (AudioFormat) -> Unit,
    onTrimEnabledChanged: (Boolean) -> Unit,
    onTrimStartChanged: (String) -> Unit,
    onTrimEndChanged: (String) -> Unit,
    onFolderSelected: (String) -> Unit,
    onCreateSubfolder: (String) -> Unit,
    onApplySuggestedFolder: (String) -> Unit = onCreateSubfolder,
    onRenameFolder: (String, String) -> Unit = { _, _ -> },
    onRequestDeleteFolder: (String) -> Unit = {},
    onConfirmDeleteFolder: (String, Boolean) -> Unit = { _, _ -> },
    onDismissDeleteFolderPrompt: () -> Unit = {},
    onClearFolderError: () -> Unit = {},
    onPlaylistSelected: (Long?) -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onRetryInspection: () -> Unit,
    onConfirmDownload: () -> Unit,
    onCancelTask: (String) -> Unit,
    onRetryTask: (DownloadTask) -> Unit,
    onRemoveTask: (DownloadTask) -> Unit,
    onClearCompleted: () -> Unit,
    onOpenAlbumInStudio: (DownloadTask) -> Unit,
    onOpenSettings: () -> Unit,
    onDismissSnackbar: () -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier,
    onInspectionScopeSelected: (TargetInspectionScope) -> Unit = {},
    onTogglePlaylistEntry: (String) -> Unit = {},
    onSelectAllPlaylistEntries: () -> Unit = {},
    onSelectOnlyNewPlaylistEntries: () -> Unit = {},
    onClearPlaylistSelection: () -> Unit = {},
    onPlaylistAlbumTitleChanged: (String) -> Unit = {},
    onPlaylistArtistChanged: (String) -> Unit = {},
    onCreateLocalPlaylistForBatchChanged: (Boolean) -> Unit = {},
    onApplyBatchNumberingChanged: (Boolean) -> Unit = {},
    onCancelBatch: (String) -> Unit = {},
    onRetryFailedInBatch: (String) -> Unit = {},
    onRemoveBatch: (String) -> Unit = {},
    onCancelReconfiguration: () -> Unit = onDismissConfigSheet,
    onEditCancelledTask: (DownloadTask) -> Unit = {},
    onEditCancelledBatch: (DownloadQueueItem.BatchGroup) -> Unit = {},
    onViewTaskDiagnostic: (DownloadTask) -> Unit = {},
    onViewBatchDiagnostic: (DownloadQueueItem.BatchGroup) -> Unit = {},
    onSelectDiagnosticEntry: (DiagnosticLogEntry) -> Unit = {},
    onDismissDiagnosticDialog: () -> Unit = {},
    onDiagnosticCopied: () -> Unit = {},
    onAudioTrackToggled: (String) -> Unit = {},
    onResetExtraAudioTracks: () -> Unit = {},
    onToggleShowAllAudioTracks: () -> Unit = {},
    supportsTwoPane: Boolean = rememberAdaptivePaneTier().supportsTwoPane
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val configHeaderLabel = if (uiState.configState.isReconfiguring) {
        "Editar download cancelado"
    } else {
        "Configurar Download"
    }

    LaunchedEffect(uiState.snackbarMessage) {
        val message = uiState.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        onDismissSnackbar()
    }

    Box(modifier = modifier.fillMaxSize()) {
        if (supportsTwoPane) {
            val leftPaneScrollState = rememberScrollState()
            LaunchedEffect(uiState.configState.reconfiguringTaskIds) {
                if (uiState.configState.isReconfiguring) {
                    leftPaneScrollState.animateScrollTo(0)
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = TuneVaultSpacing.Large, vertical = TuneVaultSpacing.Large),
                horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Large)
            ) {
                Column(
                    modifier = Modifier
                        .weight(0.46f)
                        .fillMaxHeight()
                        .verticalScroll(leftPaneScrollState),
                    verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Large)
                ) {
                    DownloadHeader()
                    UrlCaptureCard(
                        urlInput = uiState.urlInput,
                        urlInputError = uiState.urlInputError,
                        onUrlInputChanged = onUrlInputChanged,
                        onPasteFromClipboard = onPasteFromClipboard,
                        onSubmitUrl = onSubmitUrl
                    )
                    if (!uiState.errorMessage.isNullOrBlank()) {
                        TuneVaultStatusBanner(
                            message = uiState.errorMessage,
                            tone = BannerTone.ERROR,
                            onDismiss = onDismissError
                        )
                    }
                    if (uiState.configState.hasValidUrl) {
                        ElevatedCard(
                            shape = RoundedCornerShape(20.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            DownloadConfigSheetContent(
                                state = uiState.configState,
                                headerLabel = configHeaderLabel,
                                onInspectionScopeSelected = onInspectionScopeSelected,
                                onTogglePlaylistEntry = onTogglePlaylistEntry,
                                onSelectAllPlaylistEntries = onSelectAllPlaylistEntries,
                                onSelectOnlyNewPlaylistEntries = onSelectOnlyNewPlaylistEntries,
                                onClearPlaylistSelection = onClearPlaylistSelection,
                                onPlaylistAlbumTitleChanged = onPlaylistAlbumTitleChanged,
                                onPlaylistArtistChanged = onPlaylistArtistChanged,
                                onCreateLocalPlaylistForBatchChanged = onCreateLocalPlaylistForBatchChanged,
                                onApplyBatchNumberingChanged = onApplyBatchNumberingChanged,
                                onModeSelected = onModeSelected,
                                onVideoQualitySelected = onVideoQualitySelected,
                                onAudioFormatSelected = onAudioFormatSelected,
                                onAudioTrackToggled = onAudioTrackToggled,
                                onResetExtraAudioTracks = onResetExtraAudioTracks,
                                onToggleShowAllAudioTracks = onToggleShowAllAudioTracks,
                                onTrimEnabledChanged = onTrimEnabledChanged,
                                onTrimStartChanged = onTrimStartChanged,
                                onTrimEndChanged = onTrimEndChanged,
                                onFolderSelected = onFolderSelected,
                                onCreateSubfolder = onCreateSubfolder,
                                onApplySuggestedFolder = onApplySuggestedFolder,
                                onRenameFolder = onRenameFolder,
                                onRequestDeleteFolder = onRequestDeleteFolder,
                                onConfirmDeleteFolder = onConfirmDeleteFolder,
                                onDismissDeleteFolderPrompt = onDismissDeleteFolderPrompt,
                                onClearFolderError = onClearFolderError,
                                onPlaylistSelected = onPlaylistSelected,
                                onCreatePlaylist = onCreatePlaylist,
                                onRetryInspection = onRetryInspection,
                                onConfirmDownload = onConfirmDownload,
                                onPasteFromClipboard = onPasteFromClipboard,
                                onOpenSettingsForStorage = onOpenSettings,
                                onDismiss = if (uiState.configState.isReconfiguring) {
                                    onCancelReconfiguration
                                } else {
                                    null
                                },
                                scrollable = false
                            )
                        }
                    } else {
                        FirefoxShareHintCard()
                    }
                }

                DownloadQueuePane(
                    uiState = uiState,
                    onCancelTask = onCancelTask,
                    onCancelBatch = onCancelBatch,
                    onRetryTask = onRetryTask,
                    onRetryFailedInBatch = onRetryFailedInBatch,
                    onRemoveTask = onRemoveTask,
                    onRemoveBatch = onRemoveBatch,
                    onClearCompleted = onClearCompleted,
                    onOpenAlbumInStudio = onOpenAlbumInStudio,
                    onEditCancelledTask = onEditCancelledTask,
                    onEditCancelledBatch = onEditCancelledBatch,
                    onViewTaskDiagnostic = onViewTaskDiagnostic,
                    onViewBatchDiagnostic = onViewBatchDiagnostic,
                    modifier = Modifier
                        .weight(0.54f)
                        .fillMaxHeight()
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    horizontal = TuneVaultSpacing.Large,
                    vertical = TuneVaultSpacing.Large
                ),
                verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Medium)
            ) {
                item(key = "header") {
                    DownloadHeader()
                }
                item(key = "capture") {
                    UrlCaptureCard(
                        urlInput = uiState.urlInput,
                        urlInputError = uiState.urlInputError,
                        onUrlInputChanged = onUrlInputChanged,
                        onPasteFromClipboard = onPasteFromClipboard,
                        onSubmitUrl = onSubmitUrl
                    )
                }
                if (!uiState.errorMessage.isNullOrBlank()) {
                    item(key = "error") {
                        TuneVaultStatusBanner(
                            message = uiState.errorMessage,
                            tone = BannerTone.ERROR,
                            onDismiss = onDismissError
                        )
                    }
                }
                item(key = "queue_header") {
                    QueueHeaderRow(
                        totalCount = uiState.tasks.size,
                        activeCount = uiState.activeTasksCount,
                        hasCompleted = uiState.hasCompletedTasks,
                        onClearCompleted = onClearCompleted
                    )
                }
                if (uiState.queueItems.isEmpty()) {
                    item(key = "empty_queue") {
                        EmptyQueueCard()
                    }
                    item(key = "firefox_hint") {
                        FirefoxShareHintCard()
                    }
                } else {
                    items(
                        items = uiState.queueItems,
                        key = { it.itemKey }
                    ) { queueItem ->
                        when (queueItem) {
                            is DownloadQueueItem.SingleTask -> {
                                DownloadTaskCard(
                                    task = queueItem.task,
                                    onCancel = { onCancelTask(queueItem.task.id) },
                                    onRetry = { onRetryTask(queueItem.task) },
                                    onRemove = { onRemoveTask(queueItem.task) },
                                    onOpenInStudio = { onOpenAlbumInStudio(queueItem.task) },
                                    onEditAndDownload = { onEditCancelledTask(queueItem.task) },
                                    onViewDiagnostic = { onViewTaskDiagnostic(queueItem.task) }
                                )
                            }
                            is DownloadQueueItem.BatchGroup -> {
                                BatchDownloadCard(
                                    batch = queueItem,
                                    onCancelBatch = { onCancelBatch(queueItem.batchId) },
                                    onRetryFailed = { onRetryFailedInBatch(queueItem.batchId) },
                                    onRemoveBatch = { onRemoveBatch(queueItem.batchId) },
                                    onEditCancelledBatch = { onEditCancelledBatch(queueItem) },
                                    onEditCancelledTask = onEditCancelledTask,
                                    onViewBatchDiagnostic = { onViewBatchDiagnostic(queueItem) },
                                    onViewTaskDiagnostic = onViewTaskDiagnostic,
                                    onCancelTask = onCancelTask,
                                    onRetryTask = onRetryTask,
                                    onRemoveTask = onRemoveTask
                                )
                            }
                        }
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(TuneVaultSpacing.Medium)
        )
    }

    if (!supportsTwoPane && uiState.showConfigSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = onDismissConfigSheet,
            sheetState = sheetState
        ) {
            DownloadConfigSheetContent(
                state = uiState.configState,
                headerLabel = configHeaderLabel,
                onInspectionScopeSelected = onInspectionScopeSelected,
                onTogglePlaylistEntry = onTogglePlaylistEntry,
                onSelectAllPlaylistEntries = onSelectAllPlaylistEntries,
                onSelectOnlyNewPlaylistEntries = onSelectOnlyNewPlaylistEntries,
                onClearPlaylistSelection = onClearPlaylistSelection,
                onPlaylistAlbumTitleChanged = onPlaylistAlbumTitleChanged,
                onPlaylistArtistChanged = onPlaylistArtistChanged,
                onCreateLocalPlaylistForBatchChanged = onCreateLocalPlaylistForBatchChanged,
                onApplyBatchNumberingChanged = onApplyBatchNumberingChanged,
                onModeSelected = onModeSelected,
                onVideoQualitySelected = onVideoQualitySelected,
                onAudioFormatSelected = onAudioFormatSelected,
                onAudioTrackToggled = onAudioTrackToggled,
                onResetExtraAudioTracks = onResetExtraAudioTracks,
                onToggleShowAllAudioTracks = onToggleShowAllAudioTracks,
                onTrimEnabledChanged = onTrimEnabledChanged,
                onTrimStartChanged = onTrimStartChanged,
                onTrimEndChanged = onTrimEndChanged,
                onFolderSelected = onFolderSelected,
                onCreateSubfolder = onCreateSubfolder,
                onApplySuggestedFolder = onApplySuggestedFolder,
                onRenameFolder = onRenameFolder,
                onRequestDeleteFolder = onRequestDeleteFolder,
                onConfirmDeleteFolder = onConfirmDeleteFolder,
                onDismissDeleteFolderPrompt = onDismissDeleteFolderPrompt,
                onClearFolderError = onClearFolderError,
                onPlaylistSelected = onPlaylistSelected,
                onCreatePlaylist = onCreatePlaylist,
                onRetryInspection = onRetryInspection,
                onConfirmDownload = onConfirmDownload,
                onPasteFromClipboard = onPasteFromClipboard,
                onOpenSettingsForStorage = {
                    onDismissConfigSheet()
                    onOpenSettings()
                },
                onDismiss = onDismissConfigSheet
            )
        }
    }

    val activeDiagnostic = uiState.activeDiagnostic
    if (activeDiagnostic != null) {
        DiagnosticDetailDialog(
            entry = activeDiagnostic.selectedEntry,
            relatedEntries = activeDiagnostic.relatedEntries,
            onSelectEntry = onSelectDiagnosticEntry,
            onCopied = onDiagnosticCopied,
            onDismiss = onDismissDiagnosticDialog
        )
    }
}

@Composable
private fun DownloadHeader() {
    Column(verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.ExtraSmall)) {
        Text(
            text = "Baixar",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        Text(
            text = "Cole um link do YouTube ou compartilhe direto pelo Firefox para baixar em segundo plano.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun UrlCaptureCard(
    urlInput: String,
    urlInputError: String?,
    onUrlInputChanged: (String) -> Unit,
    onPasteFromClipboard: () -> Unit,
    onSubmitUrl: () -> Unit
) {
    TuneVaultSectionCard(
        title = "Capturar link",
        subtitle = "Aceita vídeos, Shorts e playlists/álbuns do YouTube e YouTube Music.",
        icon = Icons.Outlined.Link
    ) {
        OutlinedTextField(
            value = urlInput,
            onValueChange = onUrlInputChanged,
            label = { Text("Link do YouTube") },
            placeholder = { Text("https://youtu.be/...") },
            singleLine = true,
            isError = urlInputError != null,
            supportingText = urlInputError?.let { msg -> { Text(msg) } },
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Search
            ),
            keyboardActions = KeyboardActions(onSearch = { onSubmitUrl() }),
            trailingIcon = {
                if (urlInput.isNotEmpty()) {
                    IconButton(onClick = { onUrlInputChanged("") }) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Limpar link"
                        )
                    }
                }
            },
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
        ) {
            FilledTonalButton(
                onClick = onPasteFromClipboard,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Outlined.ContentPaste,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Colar", maxLines = 1)
            }
            Button(
                onClick = onSubmitUrl,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Download,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Analisar", maxLines = 1)
            }
        }
    }
}

@Composable
private fun DownloadQueuePane(
    uiState: DownloadScreenUiState,
    onCancelTask: (String) -> Unit,
    onCancelBatch: (String) -> Unit,
    onRetryTask: (DownloadTask) -> Unit,
    onRetryFailedInBatch: (String) -> Unit,
    onRemoveTask: (DownloadTask) -> Unit,
    onRemoveBatch: (String) -> Unit,
    onClearCompleted: () -> Unit,
    onOpenAlbumInStudio: (DownloadTask) -> Unit,
    onEditCancelledTask: (DownloadTask) -> Unit,
    onEditCancelledBatch: (DownloadQueueItem.BatchGroup) -> Unit,
    onViewTaskDiagnostic: (DownloadTask) -> Unit,
    onViewBatchDiagnostic: (DownloadQueueItem.BatchGroup) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Medium)
    ) {
        QueueHeaderRow(
            totalCount = uiState.tasks.size,
            activeCount = uiState.activeTasksCount,
            hasCompleted = uiState.hasCompletedTasks,
            onClearCompleted = onClearCompleted
        )
        if (uiState.queueItems.isEmpty()) {
            EmptyQueueCard()
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
            ) {
                items(
                    items = uiState.queueItems,
                    key = { it.itemKey }
                ) { queueItem ->
                    when (queueItem) {
                        is DownloadQueueItem.SingleTask -> {
                            DownloadTaskCard(
                                task = queueItem.task,
                                onCancel = { onCancelTask(queueItem.task.id) },
                                onRetry = { onRetryTask(queueItem.task) },
                                onRemove = { onRemoveTask(queueItem.task) },
                                onOpenInStudio = { onOpenAlbumInStudio(queueItem.task) },
                                onEditAndDownload = { onEditCancelledTask(queueItem.task) },
                                onViewDiagnostic = { onViewTaskDiagnostic(queueItem.task) }
                            )
                        }
                        is DownloadQueueItem.BatchGroup -> {
                            BatchDownloadCard(
                                batch = queueItem,
                                onCancelBatch = { onCancelBatch(queueItem.batchId) },
                                onRetryFailed = { onRetryFailedInBatch(queueItem.batchId) },
                                onRemoveBatch = { onRemoveBatch(queueItem.batchId) },
                                onEditCancelledBatch = { onEditCancelledBatch(queueItem) },
                                onEditCancelledTask = onEditCancelledTask,
                                onViewBatchDiagnostic = { onViewBatchDiagnostic(queueItem) },
                                onViewTaskDiagnostic = onViewTaskDiagnostic,
                                onCancelTask = onCancelTask,
                                onRetryTask = onRetryTask,
                                onRemoveTask = onRemoveTask
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BatchDownloadCard(
    batch: DownloadQueueItem.BatchGroup,
    onCancelBatch: () -> Unit,
    onRetryFailed: () -> Unit,
    onRemoveBatch: () -> Unit,
    onEditCancelledBatch: () -> Unit,
    onEditCancelledTask: (DownloadTask) -> Unit,
    onViewBatchDiagnostic: () -> Unit,
    onViewTaskDiagnostic: (DownloadTask) -> Unit,
    onCancelTask: (String) -> Unit,
    onRetryTask: (DownloadTask) -> Unit,
    onRemoveTask: (DownloadTask) -> Unit
) {
    var expanded by rememberSaveable(batch.batchId) { mutableStateOf(false) }

    ElevatedCard(
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(TuneVaultSpacing.Medium),
            verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        if (batch.isAllCancelled) {
                            onEditCancelledBatch()
                        } else {
                            expanded = !expanded
                        }
                    },
                horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Medium),
                verticalAlignment = Alignment.Top
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.LibraryMusic,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = batch.batchTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TuneVaultBadgePill(
                            text = "${batch.completedCount}/${batch.totalCount} concluídas",
                            emphasized = batch.activeCount > 0 || batch.completedCount == batch.totalCount
                        )
                        if (batch.failedCount > 0) {
                            TuneVaultBadgePill(text = "${batch.failedCount} falha(s)")
                        }
                        if (batch.cancelledCount > 0) {
                            TuneVaultBadgePill(text = "${batch.cancelledCount} cancelada(s)")
                        }
                        val qualityBadge = batch.requestedQuality?.takeIf { it.isNotBlank() }
                        if (qualityBadge != null) {
                            TuneVaultBadgePill(text = formatQualityLabel(batch.mode, qualityBadge))
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Folder,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = batch.targetRelativePath.ifBlank { "Pasta Geral" },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                IconButton(onClick = { expanded = !expanded }) {
                    Icon(
                        imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        contentDescription = if (expanded) "Recolher lote" else "Expandir lote"
                    )
                }
            }

            if (batch.activeCount > 0) {
                LinearProgressIndicator(
                    progress = { batch.overallProgressFraction },
                    modifier = Modifier.fillMaxWidth()
                )
                val running = batch.currentRunningTask
                if (running != null) {
                    Text(
                        text = "${statusLabel(running)}: ${running.title}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // RN-A04 / ADR-06: surface failure reason even while the batch card is collapsed.
            val batchFailureSummary = batch.aggregatedFailureSummary
            if (batchFailureSummary != null) {
                TuneVaultStatusBanner(
                    title = if (batch.failedCount == 1) {
                        "1 faixa com falha"
                    } else {
                        "${batch.failedCount} faixas com falha"
                    },
                    message = batchFailureSummary,
                    tone = BannerTone.ERROR,
                    messageMaxLines = 2
                )
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.ExtraSmall, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.ExtraSmall)
            ) {
                if (batch.activeCount > 0) {
                    TextButton(onClick = onCancelBatch) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Cancelar lote")
                    }
                }
                if (batch.isTerminal) {
                    IconButton(onClick = onRemoveBatch) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = "Remover lote",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (batch.failedCount > 0) {
                    TextButton(onClick = onViewBatchDiagnostic) {
                        Icon(
                            imageVector = Icons.Outlined.BugReport,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Ver diagnóstico")
                    }
                    FilledTonalButton(onClick = onRetryFailed) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Tentar falhas novamente")
                    }
                }
                if (batch.canEditCancelled) {
                    FilledTonalButton(onClick = onEditCancelledBatch) {
                        Icon(
                            imageVector = Icons.Outlined.Edit,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Editar e baixar")
                    }
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.ExtraSmall)
                ) {
                    HorizontalDivider()
                    batch.tasks.forEach { task ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(
                                    enabled = task.status == DownloadStatus.CANCELLED ||
                                        task.status == DownloadStatus.FAILED
                                ) {
                                    when (task.status) {
                                        DownloadStatus.CANCELLED -> onEditCancelledTask(task)
                                        DownloadStatus.FAILED -> onViewTaskDiagnostic(task)
                                        else -> Unit
                                    }
                                }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                val prefix = task.trackNumber?.let { "${it.toString().padStart(2, '0')}. " }.orEmpty()
                                Text(
                                    text = "$prefix${task.title}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (task.status == DownloadStatus.FAILED && !task.errorMessage.isNullOrBlank()) {
                                        "${statusLabel(task)} • ${task.errorMessage}"
                                    } else {
                                        statusLabel(task)
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (task.status == DownloadStatus.FAILED) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = if (task.status == DownloadStatus.FAILED) 2 else 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            when (task.status) {
                                DownloadStatus.QUEUED,
                                DownloadStatus.FETCHING_INFO,
                                DownloadStatus.DOWNLOADING,
                                DownloadStatus.PROCESSING -> {
                                    IconButton(onClick = { onCancelTask(task.id) }) {
                                        Icon(
                                            imageVector = Icons.Outlined.Close,
                                            contentDescription = "Cancelar faixa",
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                DownloadStatus.FAILED -> {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(onClick = { onViewTaskDiagnostic(task) }) {
                                            Icon(
                                                imageVector = Icons.Outlined.BugReport,
                                                contentDescription = "Ver diagnóstico da faixa",
                                                modifier = Modifier.size(18.dp),
                                                tint = MaterialTheme.colorScheme.error
                                            )
                                        }
                                        IconButton(onClick = { onRetryTask(task) }) {
                                            Icon(
                                                imageVector = Icons.Outlined.Refresh,
                                                contentDescription = "Tentar faixa novamente",
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                                DownloadStatus.CANCELLED -> {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(onClick = { onEditCancelledTask(task) }) {
                                            Icon(
                                                imageVector = Icons.Outlined.Edit,
                                                contentDescription = "Editar e baixar faixa",
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                        IconButton(onClick = { onRetryTask(task) }) {
                                            Icon(
                                                imageVector = Icons.Outlined.Refresh,
                                                contentDescription = "Tentar faixa novamente",
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                                DownloadStatus.COMPLETED -> {
                                    IconButton(onClick = { onRemoveTask(task) }) {
                                        Icon(
                                            imageVector = Icons.Outlined.DeleteOutline,
                                            contentDescription = "Remover faixa",
                                            modifier = Modifier.size(18.dp),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QueueHeaderRow(
    totalCount: Int,
    activeCount: Int,
    hasCompleted: Boolean,
    onClearCompleted: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
        ) {
            Text(
                text = "Fila de Downloads",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            if (totalCount > 0) {
                TuneVaultBadgePill(
                    text = if (activeCount > 0) "$activeCount ativo(s)" else "$totalCount",
                    emphasized = activeCount > 0
                )
            }
        }
        if (hasCompleted) {
            TextButton(onClick = onClearCompleted) {
                Icon(
                    imageVector = Icons.Outlined.DeleteSweep,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text("Limpar concluídos")
            }
        }
    }
}

@Composable
private fun EmptyQueueCard() {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(TuneVaultSpacing.ExtraLarge),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
        ) {
            Icon(
                imageVector = Icons.Outlined.Download,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(36.dp)
            )
            Text(
                text = "Nenhum download na fila",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Cole um link acima para escolher formato, pasta ou recorte rápido.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun FirefoxShareHintCard() {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(TuneVaultSpacing.Medium),
            horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Medium),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = Icons.Outlined.Share,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(22.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Atalho rápido direto do Firefox",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Text(
                    text = "Toque em Compartilhar no Firefox e escolha TuneVault: o painel rápido abre por cima do navegador e fecha assim que o download entrar na fila.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DownloadTaskCard(
    task: DownloadTask,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onRemove: () -> Unit,
    onOpenInStudio: () -> Unit,
    onEditAndDownload: () -> Unit,
    onViewDiagnostic: () -> Unit
) {
    val isCancelled = task.status == DownloadStatus.CANCELLED
    ElevatedCard(
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isCancelled) {
                    Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(onClick = onEditAndDownload)
                } else {
                    Modifier
                }
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(TuneVaultSpacing.Medium),
            verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Medium),
                verticalAlignment = Alignment.Top
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = when (task.mode) {
                        DownloadMode.VIDEO -> MaterialTheme.colorScheme.primaryContainer
                        DownloadMode.SINGLE_AUDIO -> MaterialTheme.colorScheme.secondaryContainer
                        DownloadMode.ALBUM_TO_SLICE -> MaterialTheme.colorScheme.tertiaryContainer
                    },
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = when (task.mode) {
                                DownloadMode.VIDEO -> Icons.Outlined.Videocam
                                DownloadMode.SINGLE_AUDIO -> Icons.Outlined.MusicNote
                                DownloadMode.ALBUM_TO_SLICE -> Icons.Outlined.Album
                            },
                            contentDescription = null,
                            tint = when (task.mode) {
                                DownloadMode.VIDEO -> MaterialTheme.colorScheme.onPrimaryContainer
                                DownloadMode.SINGLE_AUDIO -> MaterialTheme.colorScheme.onSecondaryContainer
                                DownloadMode.ALBUM_TO_SLICE -> MaterialTheme.colorScheme.onTertiaryContainer
                            },
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = task.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TuneVaultBadgePill(
                            text = statusLabel(task),
                            emphasized = !task.isTerminal || task.status == DownloadStatus.COMPLETED
                        )
                        val qualityBadge = task.requestedQuality?.takeIf { it.isNotBlank() }
                        if (qualityBadge != null) {
                            TuneVaultBadgePill(text = formatQualityLabel(task.mode, qualityBadge))
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Folder,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = task.targetRelativePath.ifBlank { "Pasta Geral" },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (task.trimStartMs != null || task.trimEndMs != null) {
                            val start = TimeFormatters.formatDisplay(task.trimStartMs ?: 0L)
                            val end = task.trimEndMs?.let(TimeFormatters::formatDisplay) ?: "fim"
                            Text(
                                text = "• Recorte $start–$end",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            when (task.status) {
                DownloadStatus.QUEUED,
                DownloadStatus.FETCHING_INFO,
                DownloadStatus.PROCESSING -> {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                DownloadStatus.DOWNLOADING -> {
                    LinearProgressIndicator(
                        progress = { task.progressPercent.coerceIn(0, 100) / 100f },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                DownloadStatus.FAILED -> {
                    if (!task.errorMessage.isNullOrBlank()) {
                        TuneVaultStatusBanner(
                            message = task.errorMessage,
                            tone = BannerTone.ERROR,
                            messageMaxLines = 3
                        )
                    }
                }
                DownloadStatus.COMPLETED,
                DownloadStatus.CANCELLED -> Unit
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.ExtraSmall, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.ExtraSmall)
            ) {
                when (task.status) {
                    DownloadStatus.QUEUED,
                    DownloadStatus.FETCHING_INFO,
                    DownloadStatus.DOWNLOADING,
                    DownloadStatus.PROCESSING -> {
                        TextButton(onClick = onCancel) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Cancelar")
                        }
                    }

                    DownloadStatus.FAILED -> {
                        TextButton(onClick = onRemove) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Remover")
                        }
                        TextButton(onClick = onViewDiagnostic) {
                            Icon(
                                imageVector = Icons.Outlined.BugReport,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Ver diagnóstico")
                        }
                        FilledTonalButton(onClick = onRetry) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Tentar novamente")
                        }
                    }

                    DownloadStatus.CANCELLED -> {
                        TextButton(onClick = onRemove) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Remover")
                        }
                        TextButton(onClick = onRetry) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Reenviar")
                        }
                        FilledTonalButton(onClick = onEditAndDownload) {
                            Icon(
                                imageVector = Icons.Outlined.Edit,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Editar e baixar")
                        }
                    }

                    DownloadStatus.COMPLETED -> {
                        IconButton(onClick = onRemove) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = "Remover da lista",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (task.mode == DownloadMode.ALBUM_TO_SLICE) {
                            Button(onClick = onOpenInStudio) {
                                Icon(
                                    imageVector = Icons.Outlined.ContentCut,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Abrir no Estúdio")
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun statusLabel(task: DownloadTask): String = when (task.status) {
    DownloadStatus.QUEUED -> "Na fila"
    DownloadStatus.FETCHING_INFO -> "Analisando"
    DownloadStatus.DOWNLOADING -> "Baixando ${task.progressPercent}%"
    DownloadStatus.PROCESSING -> "Salvando..."
    DownloadStatus.COMPLETED -> if (task.mode == DownloadMode.ALBUM_TO_SLICE) {
        "Pronto p/ fatiar"
    } else {
        "Concluído"
    }
    DownloadStatus.FAILED -> "Falhou"
    DownloadStatus.CANCELLED -> "Cancelado"
}

private fun formatQualityLabel(mode: DownloadMode, token: String): String = when (mode) {
    DownloadMode.VIDEO -> VideoQuality.entries.firstOrNull { it.name.equals(token, ignoreCase = true) }?.label ?: token
    DownloadMode.SINGLE_AUDIO,
    DownloadMode.ALBUM_TO_SLICE -> AudioFormat.entries.firstOrNull { it.name.equals(token, ignoreCase = true) }?.label ?: token
}

private fun readPrimaryClipboardText(context: Context): String? {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        ?: return null
    val clip = clipboard.primaryClip ?: return null
    if (clip.itemCount <= 0) return null
    return clip.getItemAt(0)?.coerceToText(context)?.toString()
}
