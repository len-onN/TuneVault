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
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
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
import com.personal.tunevault.core.common.TimeFormatters
import com.personal.tunevault.core.designsystem.BannerTone
import com.personal.tunevault.core.designsystem.TuneVaultBadgePill
import com.personal.tunevault.core.designsystem.TuneVaultSpacing
import com.personal.tunevault.core.designsystem.TuneVaultStatusBanner
import com.personal.tunevault.domain.model.AudioFormat
import com.personal.tunevault.domain.model.DownloadMode
import com.personal.tunevault.domain.model.VideoQuality
import com.personal.tunevault.presentation.common.RemoteThumbnailImage

/**
 * Reusable stateless configuration UI for queuing a YouTube download (RN-A01..A03, RN-A05).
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
    onPlaylistSelected: (Long?) -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onRetryInspection: () -> Unit,
    onConfirmDownload: () -> Unit,
    modifier: Modifier = Modifier,
    headerLabel: String? = null,
    onPasteFromClipboard: (() -> Unit)? = null,
    onOpenSettingsForStorage: (() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
    scrollable: Boolean = true
) {
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var showNewPlaylistDialog by remember { mutableStateOf(false) }
    var folderExpanded by remember { mutableStateOf(false) }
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
                    if (state.canonicalUrl.isNotBlank()) {
                        Text(
                            text = state.canonicalUrl,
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

        // Metadata Preview Card
        VideoPreviewCard(
            state = state,
            onRetryInspection = onRetryInspection
        )

        if (state.needsStorageSetup && state.selectedMode != DownloadMode.ALBUM_TO_SLICE) {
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

        // Mode selector (Vídeo / Música / Álbum)
        Column(verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)) {
            Text(
                text = "Modo de download",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                val modes = listOf(
                    Triple(DownloadMode.VIDEO, "Vídeo", Icons.Outlined.Videocam),
                    Triple(DownloadMode.SINGLE_AUDIO, "Música", Icons.Outlined.MusicNote),
                    Triple(DownloadMode.ALBUM_TO_SLICE, "Álbum", Icons.Outlined.Album)
                )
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
                            val isListed = availableHeights.isEmpty() ||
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
                    TuneVaultStatusBanner(
                        message = "O áudio completo será baixado e salvo como rascunho no Estúdio de Fatiamento (com capítulos/descrição pré-carregados quando disponíveis).",
                        tone = BannerTone.INFO
                    )
                }
            }
        }

        // Destination Folder Picker + "+ Nova Subpasta"
        Column(verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.ExtraSmall)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
            ) {
                ExposedDropdownMenuBox(
                    expanded = folderExpanded,
                    onExpandedChange = { folderExpanded = it },
                    modifier = Modifier.weight(1f)
                ) {
                    val folderLabel = if (state.selectedRelativePath.isEmpty()) {
                        "Pasta Geral (raiz)"
                    } else {
                        state.selectedRelativePath
                    }
                    OutlinedTextField(
                        value = folderLabel,
                        onValueChange = {},
                        readOnly = true,
                        singleLine = true,
                        label = { Text("Pasta de destino") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.Folder,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        trailingIcon = {
                            ExposedDropdownMenuDefaults.TrailingIcon(expanded = folderExpanded)
                        },
                        modifier = Modifier
                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = folderExpanded,
                        onDismissRequest = { folderExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Pasta Geral (raiz)") },
                            leadingIcon = {
                                Icon(Icons.Outlined.Folder, contentDescription = null)
                            },
                            onClick = {
                                onFolderSelected("")
                                folderExpanded = false
                            }
                        )
                        state.availableFolders.forEach { folder ->
                            DropdownMenuItem(
                                text = { Text(folder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                leadingIcon = {
                                    Icon(Icons.Outlined.Folder, contentDescription = null)
                                },
                                onClick = {
                                    onFolderSelected(folder)
                                    folderExpanded = false
                                }
                            )
                        }
                    }
                }

                FilledTonalIconButton(
                    onClick = { showNewFolderDialog = true },
                    enabled = !state.isCreatingFolder && !state.needsStorageSetup,
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CreateNewFolder,
                        contentDescription = "Nova subpasta"
                    )
                }
            }
            if (!state.folderError.isNullOrBlank()) {
                Text(
                    text = state.folderError,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }

        // Optional Playlist Picker + "+ Nova Playlist" (for Video and Single Audio)
        if (state.selectedMode != DownloadMode.ALBUM_TO_SLICE) {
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
                    Text(
                        when (state.selectedMode) {
                            DownloadMode.VIDEO -> "Baixar Vídeo"
                            DownloadMode.SINGLE_AUDIO -> "Baixar Música"
                            DownloadMode.ALBUM_TO_SLICE -> "Baixar para Fatiar"
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(TuneVaultSpacing.ExtraSmall))
    }

    if (showNewFolderDialog) {
        CreateNameDialog(
            title = "Nova subpasta",
            label = "Nome ou caminho (ex: Rock/Anos 90)",
            placeholder = "Ex: Podcasts",
            confirmText = "Criar",
            onConfirm = { name ->
                onCreateSubfolder(name)
                showNewFolderDialog = false
            },
            onDismiss = { showNewFolderDialog = false }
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
