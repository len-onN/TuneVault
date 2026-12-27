package com.personal.tunevault.presentation.download

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FormatListNumbered
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import com.personal.tunevault.core.common.TimeFormatters
import com.personal.tunevault.core.designsystem.BannerTone
import com.personal.tunevault.core.designsystem.TuneVaultBadgePill
import com.personal.tunevault.core.designsystem.TuneVaultSpacing
import com.personal.tunevault.core.designsystem.TuneVaultStatusBanner
import com.personal.tunevault.domain.model.AudioFormat
import com.personal.tunevault.domain.model.AudioTrackOption
import com.personal.tunevault.domain.model.DownloadMode
import com.personal.tunevault.domain.model.PlaylistEntryInfo
import com.personal.tunevault.domain.model.VideoQuality
import com.personal.tunevault.domain.util.AudioLanguageFormatter
import com.personal.tunevault.presentation.common.FolderBrowserDialog
import com.personal.tunevault.presentation.common.FolderSelectionField
import com.personal.tunevault.presentation.common.RemoteThumbnailImage

/**
 * Reusable stateless configuration UI for queuing a YouTube download or playlist batch
 * (RN-A01..A03, RN-A05).
 *
 * Embedded inside:
 * - `DownloadScreen` (ModalBottomSheet on phones, left pane on tablets 11")
 * - `ShareReceiverActivity` (translucent overlay directly above Firefox)
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DownloadConfigSheetContent(
    state: DownloadConfigState,
    onModeSelected: (DownloadMode) -> Unit,
    onVideoQualitySelected: (VideoQuality) -> Unit,
    onAudioFormatSelected: (AudioFormat) -> Unit,
    onTrimEnabledChanged: (Boolean) -> Unit,
    onTrimStartChanged: (String) -> Unit,
    onTrimEndChanged: (String) -> Unit,
    onFolderSelected: (String) -> Unit,
    onCreateSubfolder: (String) -> Unit,
    onApplySuggestedFolder: (String) -> Unit = onCreateSubfolder,
    onRenameFolder: (oldRelativePath: String, newFolderName: String) -> Unit = { _, _ -> },
    onRequestDeleteFolder: (relativePath: String) -> Unit = {},
    onConfirmDeleteFolder: (relativePath: String, moveContentsToParent: Boolean) -> Unit = { _, _ -> },
    onDismissDeleteFolderPrompt: () -> Unit = {},
    onClearFolderError: () -> Unit = {},
    onPlaylistSelected: (Long?) -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onRetryInspection: () -> Unit,
    onConfirmDownload: () -> Unit,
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
    onAudioTrackToggled: (String) -> Unit = {},
    onResetExtraAudioTracks: () -> Unit = {},
    onToggleShowAllAudioTracks: () -> Unit = {},
    headerLabel: String? = null,
    onPasteFromClipboard: (() -> Unit)? = null,
    onOpenSettingsForStorage: (() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
    scrollable: Boolean = true
) {
    var showFolderBrowser by remember { mutableStateOf(false) }
    var showNewPlaylistDialog by remember { mutableStateOf(false) }
    var playlistExpanded by remember { mutableStateOf(false) }

    val columnModifier = modifier
        .fillMaxWidth()
        .then(if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier)
        .padding(horizontal = TuneVaultSpacing.Large, vertical = TuneVaultSpacing.Medium)

    Column(
        modifier = columnModifier,
        verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Medium)
    ) {
        if (!headerLabel.isNullOrBlank() || onPasteFromClipboard != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = headerLabel ?: "Configurar Download",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    val displayUrl = if (state.isPlaylistMode) state.playlistUrl else state.canonicalUrl
                    if (displayUrl.isNotBlank()) {
                        Text(
                            text = displayUrl,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (onPasteFromClipboard != null) {
                    TextButton(onClick = onPasteFromClipboard) {
                        Icon(
                            imageVector = Icons.Outlined.ContentPaste,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Colar link")
                    }
                }
            }
        }

        // Toggle between single track and full playlist when link is `watch?v=...&list=...`
        if (state.isVideoInPlaylist) {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                val options = listOf(
                    TargetInspectionScope.SINGLE_VIDEO to "Apenas esta faixa",
                    TargetInspectionScope.PLAYLIST to "Playlist / Álbum"
                )
                options.forEachIndexed { index, (scopeOption, label) ->
                    SegmentedButton(
                        selected = state.inspectionScope == scopeOption,
                        onClick = { onInspectionScopeSelected(scopeOption) },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                        label = {
                            Text(
                                text = label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    )
                }
            }
        }

        // Metadata Preview Card
        if (state.isPlaylistMode) {
            PlaylistPreviewCard(
                state = state,
                onRetryInspection = onRetryInspection
            )
        } else {
            VideoPreviewCard(
                state = state,
                onRetryInspection = onRetryInspection
            )
        }

        if (state.needsStorageSetup && (state.isPlaylistMode || state.selectedMode != DownloadMode.ALBUM_TO_SLICE)) {
            TuneVaultStatusBanner(
                title = "Pasta principal pendente",
                message = "Configure uma pasta pública (SAF) no TuneVault para salvar seus downloads.",
                tone = BannerTone.ERROR
            )
            if (onOpenSettingsForStorage != null) {
                OutlinedButton(
                    onClick = onOpenSettingsForStorage,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Abrir TuneVault para configurar pasta")
                }
            }
        }

        // Playlist metadata overrides & track checklist (RN-A02 item 4)
        if (state.isPlaylistMode && state.playlistInfo != null) {
            Column(verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)) {
                OutlinedTextField(
                    value = state.playlistAlbumTitleInput,
                    onValueChange = onPlaylistAlbumTitleChanged,
                    label = { Text("Álbum / Playlist") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = state.playlistArtistInput,
                    onValueChange = onPlaylistArtistChanged,
                    label = { Text("Artista / Canal") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            PlaylistChecklistSection(
                entries = state.playlistInfo.entries,
                selectedIds = state.selectedPlaylistEntryIds,
                selectedCount = state.selectedPlaylistCount,
                onToggleEntry = onTogglePlaylistEntry,
                onSelectAll = onSelectAllPlaylistEntries,
                onSelectOnlyNew = onSelectOnlyNewPlaylistEntries,
                onClearSelection = onClearPlaylistSelection
            )
        }

        // Mode selector (Vídeo / Música / Álbum — album slice hidden for multi-track playlists)
        Column(verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)) {
            Text(
                text = "Modo de download",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                val modes = if (state.isPlaylistMode) {
                    listOf(
                        Triple(DownloadMode.VIDEO, "Vídeo", Icons.Outlined.Videocam),
                        Triple(DownloadMode.SINGLE_AUDIO, "Música", Icons.Outlined.MusicNote)
                    )
                } else {
                    listOf(
                        Triple(DownloadMode.VIDEO, "Vídeo", Icons.Outlined.Videocam),
                        Triple(DownloadMode.SINGLE_AUDIO, "Música", Icons.Outlined.MusicNote),
                        Triple(DownloadMode.ALBUM_TO_SLICE, "Álbum", Icons.Outlined.Album)
                    )
                }
                modes.forEachIndexed { index, (mode, label, icon) ->
                    SegmentedButton(
                        selected = state.selectedMode == mode,
                        onClick = { onModeSelected(mode) },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = modes.size),
                        icon = {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = {
                            Text(
                                text = label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    )
                }
            }
        }

        // Mode-specific options
        when (state.selectedMode) {
            DownloadMode.VIDEO -> {
                Column(verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)) {
                    Text(
                        text = "Resolução do vídeo (.mp4)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small),
                        verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.ExtraSmall)
                    ) {
                        val availableHeights = state.videoInfo?.availableHeights.orEmpty()
                        VideoQuality.entries.forEach { quality ->
                            val isListed = state.isPlaylistMode ||
                                availableHeights.isEmpty() ||
                                availableHeights.any { it >= quality.heightPx }
                            FilterChip(
                                selected = state.selectedVideoQuality == quality,
                                onClick = { onVideoQualitySelected(quality) },
                                label = {
                                    Text(if (isListed) quality.label else "${quality.label}*")
                                }
                            )
                        }
                    }
                }
            }

            DownloadMode.SINGLE_AUDIO -> {
                Column(verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)) {
                    Text(
                        text = "Formato de áudio",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small),
                        verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.ExtraSmall)
                    ) {
                        AudioFormat.entries.forEach { format ->
                            FilterChip(
                                selected = state.selectedAudioFormat == format,
                                onClick = { onAudioFormatSelected(format) },
                                label = { Text(format.label) }
                            )
                        }
                    }
                    Text(
                        text = state.selectedAudioFormat.shortHint,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (!state.isPlaylistMode) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = TuneVaultSpacing.Medium, vertical = TuneVaultSpacing.Small),
                                verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.ContentCut,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Column {
                                            Text(
                                                text = "Recorte rápido",
                                                style = MaterialTheme.typography.bodyLarge.copy(
                                                    fontWeight = FontWeight.Medium
                                                )
                                            )
                                            Text(
                                                text = "Baixar apenas um trecho (opcional)",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    Switch(
                                        checked = state.trimEnabled,
                                        onCheckedChange = onTrimEnabledChanged
                                    )
                                }

                                AnimatedVisibility(visible = state.trimEnabled) {
                                    Column(verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.ExtraSmall)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
                                        ) {
                                            OutlinedTextField(
                                                value = state.trimStartText,
                                                onValueChange = onTrimStartChanged,
                                                label = { Text("Início") },
                                                placeholder = { Text("00:00") },
                                                singleLine = true,
                                                isError = state.trimError != null,
                                                modifier = Modifier.weight(1f)
                                            )
                                            OutlinedTextField(
                                                value = state.trimEndText,
                                                onValueChange = onTrimEndChanged,
                                                label = { Text("Fim") },
                                                placeholder = {
                                                    val hint = state.videoInfo?.durationMs
                                                        ?.takeIf { it > 0L }
                                                        ?.let(TimeFormatters::formatDisplay)
                                                        ?: "03:45"
                                                    Text(hint)
                                                },
                                                singleLine = true,
                                                isError = state.trimError != null,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        if (!state.trimError.isNullOrBlank()) {
                                            Text(
                                                text = state.trimError,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.error
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            DownloadMode.ALBUM_TO_SLICE -> {
                Column(verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)) {
                    Text(
                        text = "Formato do áudio base",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small),
                        verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.ExtraSmall)
                    ) {
                        AudioFormat.entries.forEach { format ->
                            FilterChip(
                                selected = state.selectedAudioFormat == format,
                                onClick = { onAudioFormatSelected(format) },
                                label = { Text(format.label) }
                            )
                        }
                    }
                    Text(
                        text = state.selectedAudioFormat.shortHint,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TuneVaultStatusBanner(
                        message = "O áudio completo será baixado e salvo como rascunho no Estúdio de Fatiamento (com capítulos/descrição pré-carregados quando disponíveis).",
                        tone = BannerTone.INFO
                    )
                }
            }
        }

        // Conditional curated audio track / dubbing selector (RN-A02.5 / ADR-08)
        val availableAudioTracks = state.videoInfo?.availableAudioTracks.orEmpty()
        AnimatedVisibility(
            visible = !state.isPlaylistMode && state.videoInfo?.hasMultipleAudioTracks == true
        ) {
            AudioTrackSelectorSection(
                availableTracks = availableAudioTracks,
                selectedTrackKeys = state.selectedAudioTrackKeys,
                mode = state.selectedMode,
                showAllTracks = state.showAllAudioTracks,
                onTrackToggled = onAudioTrackToggled,
                onResetExtraTracks = onResetExtraAudioTracks,
                onToggleShowAll = onToggleShowAllAudioTracks
            )
        }

        // Batch-only toggles: numbering/tags & create 1 local playlist for the whole batch
        if (state.isPlaylistMode) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = TuneVaultSpacing.Medium, vertical = TuneVaultSpacing.Small),
                    verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.FormatListNumbered,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Column {
                                Text(
                                    text = "Numerar faixas (01 - Título)",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
                                )
                                Text(
                                    text = "Aplica tags de álbum, artista e número da faixa",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Switch(
                            checked = state.applyBatchNumberingAndMetadata,
                            onCheckedChange = onApplyBatchNumberingChanged
                        )
                    }
                    HorizontalDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.LibraryMusic,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Column {
                                Text(
                                    text = "Criar playlist local com nome do álbum",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
                                )
                                Text(
                                    text = "Cria 1 única playlist para todas as faixas do lote",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Switch(
                            checked = state.createLocalPlaylistForBatch,
                            onCheckedChange = onCreateLocalPlaylistForBatchChanged
                        )
                    }
                }
            }
        }

        // Hierarchical Destination Folder Picker + "Sugerir: Artista / Álbum" (RN-A03, RN-D02)
        Column(verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.ExtraSmall)) {
            FolderSelectionField(
                selectedRelativePath = state.selectedRelativePath,
                label = "Pasta de destino",
                enabled = !state.folderManagement.isBusy,
                suggestedPath = if (!state.needsStorageSetup) state.suggestedFolderPath else null,
                isApplyingSuggestion = state.isCreatingFolder,
                onOpenBrowser = { showFolderBrowser = true },
                onApplySuggestedPath = onApplySuggestedFolder
            )
            if (!state.folderError.isNullOrBlank()) {
                Text(
                    text = state.folderError,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }

        // Optional Playlist Picker + "+ Nova Playlist"
        val showExistingPlaylistDropdown = if (state.isPlaylistMode) {
            !state.createLocalPlaylistForBatch
        } else {
            state.selectedMode != DownloadMode.ALBUM_TO_SLICE
        }
        if (showExistingPlaylistDropdown) {
            Column(verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.ExtraSmall)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
                ) {
                    ExposedDropdownMenuBox(
                        expanded = playlistExpanded,
                        onExpandedChange = { playlistExpanded = it },
                        modifier = Modifier.weight(1f)
                    ) {
                        OutlinedTextField(
                            value = state.selectedPlaylistName ?: "Nenhuma playlist",
                            onValueChange = {},
                            readOnly = true,
                            singleLine = true,
                            label = { Text("Adicionar à playlist (opcional)") },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.QueueMusic,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            trailingIcon = {
                                ExposedDropdownMenuDefaults.TrailingIcon(expanded = playlistExpanded)
                            },
                            modifier = Modifier
                                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                                .fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = playlistExpanded,
                            onDismissRequest = { playlistExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Nenhuma playlist") },
                                onClick = {
                                    onPlaylistSelected(null)
                                    playlistExpanded = false
                                }
                            )
                            state.availablePlaylists.forEach { playlist ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = playlist.name,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(Icons.AutoMirrored.Outlined.QueueMusic, contentDescription = null)
                                    },
                                    onClick = {
                                        onPlaylistSelected(playlist.id)
                                        playlistExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    FilledTonalIconButton(
                        onClick = { showNewPlaylistDialog = true },
                        enabled = !state.isCreatingPlaylist,
                        modifier = Modifier
                            .padding(top = 6.dp)
                            .size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.PlaylistAdd,
                            contentDescription = "Nova playlist"
                        )
                    }
                }
                if (!state.playlistError.isNullOrBlank()) {
                    Text(
                        text = state.playlistError,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        if (!state.enqueueError.isNullOrBlank()) {
            TuneVaultStatusBanner(
                message = state.enqueueError,
                tone = BannerTone.ERROR
            )
        }

        // Actions
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
        ) {
            if (onDismiss != null) {
                OutlinedButton(
                    onClick = onDismiss,
                    enabled = !state.isEnqueuing,
                    modifier = Modifier.weight(0.4f)
                ) {
                    Text("Fechar")
                }
            }
            Button(
                onClick = onConfirmDownload,
                enabled = state.canConfirm,
                modifier = Modifier.weight(if (onDismiss != null) 0.6f else 1f)
            ) {
                if (state.isEnqueuing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(modifier = Modifier.width(TuneVaultSpacing.Small))
                    Text("Enfileirando...")
                } else {
                    Icon(
                        imageVector = Icons.Outlined.Download,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(TuneVaultSpacing.Small))
                    val confirmLabel = if (state.isPlaylistMode) {
                        val count = state.selectedPlaylistCount
                        if (state.selectedMode == DownloadMode.VIDEO) {
                            if (count == 1) "Baixar 1 vídeo" else "Baixar $count vídeos"
                        } else {
                            if (count == 1) "Baixar 1 faixa" else "Baixar $count faixas"
                        }
                    } else {
                        when (state.selectedMode) {
                            DownloadMode.VIDEO -> "Baixar Vídeo"
                            DownloadMode.SINGLE_AUDIO -> "Baixar Música"
                            DownloadMode.ALBUM_TO_SLICE -> "Baixar para Fatiar"
                        }
                    }
                    Text(
                        text = confirmLabel,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(TuneVaultSpacing.ExtraSmall))
    }

    if (showFolderBrowser) {
        FolderBrowserDialog(
            initialSelectedPath = state.selectedRelativePath,
            availableFolders = state.availableFolders,
            managementState = state.folderManagement,
            stagedFolders = state.stagedFolders,
            suggestedPath = if (!state.needsStorageSetup) state.suggestedFolderPath else null,
            canManageFolders = !state.needsStorageSetup,
            onCreateSubfolder = onCreateSubfolder,
            onRenameFolder = onRenameFolder,
            onRequestDeleteFolder = onRequestDeleteFolder,
            onConfirmDeleteFolder = onConfirmDeleteFolder,
            onDismissDeleteFolderPrompt = onDismissDeleteFolderPrompt,
            onClearError = onClearFolderError,
            onApplySuggestedPath = onApplySuggestedFolder,
            onConfirmSelection = { path ->
                onFolderSelected(path)
                showFolderBrowser = false
            },
            onDismiss = {
                onClearFolderError()
                showFolderBrowser = false
            }
        )
    }

    if (showNewPlaylistDialog) {
        CreateNameDialog(
            title = "Nova playlist",
            label = "Nome da playlist",
            placeholder = "Ex: Para ouvir na rua",
            confirmText = "Criar",
            onConfirm = { name ->
                onCreatePlaylist(name)
                showNewPlaylistDialog = false
            },
            onDismiss = { showNewPlaylistDialog = false }
        )
    }
}

@Composable
private fun PlaylistPreviewCard(
    state: DownloadConfigState,
    onRetryInspection: () -> Unit
) {
    val info = state.playlistInfo
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (state.isInspectingPlaylist) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(TuneVaultSpacing.Medium),
                horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Medium),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RemoteThumbnailImage(
                    imageUrl = info?.thumbnailUrl,
                    contentDescription = state.displayTitle,
                    isVideoFallback = state.selectedMode == DownloadMode.VIDEO,
                    modifier = Modifier
                        .size(72.dp)
                        .clip(RoundedCornerShape(12.dp))
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = state.displayTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val uploader = state.playlistArtistInput.ifBlank { info?.uploader.orEmpty() }
                    if (uploader.isNotBlank()) {
                        Text(
                            text = uploader,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else if (state.isInspectingPlaylist) {
                        Text(
                            text = "Analisando faixas da playlist…",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (info != null) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.ExtraSmall),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TuneVaultBadgePill(
                                text = "${info.availableEntries.size} faixa(s)",
                                emphasized = true
                            )
                            if (info.totalDurationMs > 0L) {
                                TuneVaultBadgePill(text = TimeFormatters.formatDisplay(info.totalDurationMs))
                            }
                            if (info.unavailableCount > 0) {
                                TuneVaultBadgePill(text = "${info.unavailableCount} indisp.")
                            }
                        }
                    }
                }
            }
            if (info?.isTruncated == true) {
                Box(
                    modifier = Modifier.padding(
                        start = TuneVaultSpacing.Medium,
                        end = TuneVaultSpacing.Medium,
                        bottom = TuneVaultSpacing.Small
                    )
                ) {
                    TuneVaultStatusBanner(
                        message = "Playlist muito longa: exibindo apenas as primeiras ${info.availableEntries.size} faixas disponíveis.",
                        tone = BannerTone.INFO
                    )
                }
            }
            if (!state.playlistInspectError.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = TuneVaultSpacing.Medium,
                            end = TuneVaultSpacing.Small,
                            bottom = TuneVaultSpacing.Small
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
                ) {
                    Text(
                        text = "Falha ao ler playlist: ${state.playlistInspectError}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    FilledTonalButton(onClick = onRetryInspection) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Tentar")
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistChecklistSection(
    entries: List<PlaylistEntryInfo>,
    selectedIds: Set<String>,
    selectedCount: Int,
    onToggleEntry: (String) -> Unit,
    onSelectAll: () -> Unit,
    onSelectOnlyNew: () -> Unit,
    onClearSelection: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(TuneVaultSpacing.Small),
            verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.ExtraSmall)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = TuneVaultSpacing.ExtraSmall),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Faixas ($selectedCount/${entries.count { it.isAvailable }})",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    TextButton(onClick = onSelectAll) {
                        Text("Todas", style = MaterialTheme.typography.labelMedium)
                    }
                    if (entries.any { it.alreadyInLibrary }) {
                        TextButton(onClick = onSelectOnlyNew) {
                            Text("Só novas", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    TextButton(onClick = onClearSelection) {
                        Text("Limpar", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 260.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                items(
                    items = entries,
                    key = { "${it.index}_${it.youtubeId}" }
                ) { entry ->
                    val isChecked = entry.isAvailable && entry.youtubeId in selectedIds
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = entry.isAvailable) {
                                onToggleEntry(entry.youtubeId)
                            }
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
                    ) {
                        Checkbox(
                            checked = isChecked,
                            enabled = entry.isAvailable,
                            onCheckedChange = {
                                if (entry.isAvailable) onToggleEntry(entry.youtubeId)
                            }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${entry.index.toString().padStart(2, '0')}. ${entry.title}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (entry.isAvailable) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (entry.durationMs > 0L) {
                                    Text(
                                        text = TimeFormatters.formatDisplay(entry.durationMs),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (entry.alreadyInLibrary) {
                                    TuneVaultBadgePill(text = "Já na biblioteca")
                                } else if (!entry.isAvailable) {
                                    TuneVaultBadgePill(text = "Indisponível")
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
private fun VideoPreviewCard(
    state: DownloadConfigState,
    onRetryInspection: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (state.isInspecting) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            } else if (state.isRefiningMetadata) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp),
                    color = MaterialTheme.colorScheme.secondary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(TuneVaultSpacing.Medium),
                horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Medium),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RemoteThumbnailImage(
                    imageUrl = state.videoInfo?.thumbnailUrl,
                    contentDescription = state.displayTitle,
                    isVideoFallback = state.selectedMode == DownloadMode.VIDEO,
                    modifier = Modifier
                        .width(104.dp)
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(10.dp))
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = state.displayTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val uploader = state.videoInfo?.uploader
                    if (!uploader.isNullOrBlank()) {
                        Text(
                            text = uploader,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else if (state.isInspecting) {
                        Text(
                            text = "Buscando metadados do YouTube...",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.ExtraSmall),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val durationMs = state.videoInfo?.durationMs ?: 0L
                        if (durationMs > 0L) {
                            TuneVaultBadgePill(text = TimeFormatters.formatDisplay(durationMs))
                        }
                        val chaptersCount = state.videoInfo?.chapters?.size ?: 0
                        if (chaptersCount > 0) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Bookmarks,
                                        contentDescription = null,
                                        modifier = Modifier.size(12.dp),
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                    Text(
                                        text = "$chaptersCount cap.",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                            }
                        }
                        if (state.isRefiningMetadata) {
                            TuneVaultBadgePill(text = "Detalhando formatos e capítulos…")
                        }
                    }
                }
            }
            if (!state.inspectError.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = TuneVaultSpacing.Medium,
                            end = TuneVaultSpacing.Small,
                            bottom = TuneVaultSpacing.Small
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
                ) {
                    Text(
                        text = "Prévia indisponível: ${state.inspectError}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    FilledTonalButton(onClick = onRetryInspection) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Tentar")
                    }
                }
            }
        }
    }
}

@Composable
private fun CreateNameDialog(
    title: String,
    label: String,
    placeholder: String,
    confirmText: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text(label) },
                placeholder = { Text(placeholder) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(text) },
                enabled = text.trim().isNotEmpty()
            ) {
                Text(confirmText)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        }
    )
}

private const val INITIAL_VISIBLE_AUDIO_TRACKS = 6

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AudioTrackSelectorSection(
    availableTracks: List<AudioTrackOption>,
    selectedTrackKeys: List<String>,
    mode: DownloadMode,
    showAllTracks: Boolean,
    onTrackToggled: (String) -> Unit,
    onResetExtraTracks: () -> Unit,
    onToggleShowAll: () -> Unit
) {
    if (availableTracks.size <= 1) return

    val selectedSet = remember(selectedTrackKeys) { selectedTrackKeys.toSet() }
    val selectedCount = availableTracks.count { it.selectionKey in selectedSet }

    val visibleTracks = remember(availableTracks, selectedSet, showAllTracks) {
        if (showAllTracks || availableTracks.size <= INITIAL_VISIBLE_AUDIO_TRACKS) {
            availableTracks
        } else {
            val priorityKeys = buildSet {
                addAll(selectedSet)
                availableTracks.forEach { track ->
                    val isPortuguese = AudioLanguageFormatter.canonicalBaseLanguage(track.languageCode) == "pt"
                    if (track.isOriginal || isPortuguese) {
                        add(track.selectionKey)
                    }
                }
            }
            val chosenKeys = linkedSetOf<String>()
            availableTracks.forEach { track ->
                if (track.selectionKey in priorityKeys) {
                    chosenKeys += track.selectionKey
                }
            }
            for (track in availableTracks) {
                if (chosenKeys.size >= INITIAL_VISIBLE_AUDIO_TRACKS) break
                chosenKeys += track.selectionKey
            }
            availableTracks.filter { it.selectionKey in chosenKeys }
        }
    }
    val hiddenCount = (availableTracks.size - visibleTracks.size).coerceAtLeast(0)

    val subtitle = when {
        mode != DownloadMode.VIDEO -> "Escolha 1 faixa de áudio para baixar"
        selectedCount >= 2 -> "$selectedCount faixas selecionadas • Multi-áudio no mesmo vídeo"
        else -> "1 faixa selecionada • Toque em outros idiomas para vídeo multi-áudio"
    }

    Column(verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.ExtraSmall)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Language,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "Idioma do áudio",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (mode == DownloadMode.VIDEO && selectedCount >= 2) {
                TextButton(onClick = onResetExtraTracks) {
                    Text("Manter só 1")
                }
            }
        }

        Text(
            text = subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small),
            verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.ExtraSmall)
        ) {
            visibleTracks.forEach { track ->
                FilterChip(
                    selected = track.selectionKey in selectedSet,
                    onClick = { onTrackToggled(track.selectionKey) },
                    label = { Text(track.shortChipLabel) }
                )
            }
            if (availableTracks.size > INITIAL_VISIBLE_AUDIO_TRACKS) {
                if (!showAllTracks && hiddenCount > 0) {
                    FilterChip(
                        selected = false,
                        onClick = onToggleShowAll,
                        label = { Text("+$hiddenCount idiomas") }
                    )
                } else if (showAllTracks) {
                    FilterChip(
                        selected = false,
                        onClick = onToggleShowAll,
                        label = { Text("Recolher") }
                    )
                }
            }
        }
    }
}
