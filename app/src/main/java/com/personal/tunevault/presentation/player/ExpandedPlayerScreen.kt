package com.personal.tunevault.presentation.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import com.personal.tunevault.core.common.TimeFormatters
import com.personal.tunevault.core.designsystem.BannerTone
import com.personal.tunevault.core.designsystem.TuneVaultBadgePill
import com.personal.tunevault.core.designsystem.TuneVaultSpacing
import com.personal.tunevault.core.designsystem.TuneVaultStatusBanner
import com.personal.tunevault.core.designsystem.rememberAdaptivePaneTier
import com.personal.tunevault.domain.model.AudioQualityTier
import com.personal.tunevault.domain.model.MediaChapter
import com.personal.tunevault.domain.model.MediaItem
import com.personal.tunevault.domain.model.MediaType
import com.personal.tunevault.domain.model.PlaybackAudioTrack
import com.personal.tunevault.domain.model.PlaybackState
import com.personal.tunevault.domain.model.RepeatMode
import com.personal.tunevault.domain.model.SleepTimerOption
import com.personal.tunevault.presentation.common.MediaArtworkImage

private const val SKIP_STEP_MS = 15_000L

@Composable
fun ExpandedPlayerRoute(
    isInPictureInPictureMode: Boolean,
    onCollapse: () -> Unit,
    onEnterPictureInPicture: (() -> Unit)?,
    modifier: Modifier = Modifier,
    viewModel: PlayerViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val activePlayer by viewModel.activePlayer.collectAsStateWithLifecycle()

    ExpandedPlayerScreen(
        uiState = uiState,
        activePlayer = activePlayer,
        isInPictureInPictureMode = isInPictureInPictureMode,
        onCollapse = onCollapse,
        onEnterPictureInPicture = onEnterPictureInPicture,
        onPlayPause = viewModel::onPlayPause,
        onSeekTo = viewModel::onSeekTo,
        onSeekBy = viewModel::onSeekBy,
        onSkipPrevious = viewModel::onSkipPrevious,
        onSkipNext = viewModel::onSkipNext,
        onSkipToQueueIndex = viewModel::onSkipToQueueIndex,
        onToggleShuffle = viewModel::onToggleShuffle,
        onCycleRepeatMode = viewModel::onCycleRepeatMode,
        onSelectPlaybackSpeed = viewModel::onSelectPlaybackSpeed,
        onSelectSleepTimer = viewModel::onSelectSleepTimer,
        onSelectAudioTrack = viewModel::onSelectAudioTrack,
        onRemoveFromQueue = viewModel::onRemoveFromQueue,
        onMoveQueueItem = viewModel::onMoveQueueItem,
        onSelectTab = viewModel::onSelectTab,
        onToggleSpeedSheet = viewModel::onToggleSpeedSheet,
        onToggleSleepTimerSheet = viewModel::onToggleSleepTimerSheet,
        onToggleAudioTrackSheet = viewModel::onToggleAudioTrackSheet,
        onSeekToChapter = viewModel::onSeekToChapter,
        onMarkCurrentMoment = viewModel::onOpenMarkCurrentMoment,
        onEditChapter = viewModel::onOpenEditChapter,
        onDeleteChapter = viewModel::onDeleteChapter,
        onExtractFromDescription = viewModel::onExtractChaptersFromDescription,
        onChapterEditorTitleChanged = viewModel::onChapterEditorTitleChanged,
        onChapterEditorTimeChanged = viewModel::onChapterEditorTimeChanged,
        onDismissChapterEditor = viewModel::onDismissChapterEditor,
        onSaveChapter = viewModel::onSaveChapter,
        onDismissSnackbar = viewModel::onDismissSnackbar,
        onDismissError = viewModel::onDismissError,
        modifier = modifier
    )
}

@Composable
fun ExpandedPlayerScreen(
    uiState: PlayerUiState,
    activePlayer: Player?,
    isInPictureInPictureMode: Boolean,
    onCollapse: () -> Unit,
    onEnterPictureInPicture: (() -> Unit)?,
    onPlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekBy: (Long) -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipToQueueIndex: (Int) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeatMode: () -> Unit,
    onSelectPlaybackSpeed: (Float) -> Unit,
    onSelectSleepTimer: (SleepTimerOption) -> Unit,
    onSelectAudioTrack: (PlaybackAudioTrack) -> Unit,
    onRemoveFromQueue: (Int) -> Unit,
    onMoveQueueItem: (Int, Int) -> Unit,
    onSelectTab: (PlayerBottomTab) -> Unit,
    onToggleSpeedSheet: (Boolean) -> Unit,
    onToggleSleepTimerSheet: (Boolean) -> Unit,
    onToggleAudioTrackSheet: (Boolean) -> Unit,
    onSeekToChapter: (MediaChapter) -> Unit,
    onMarkCurrentMoment: () -> Unit,
    onEditChapter: (MediaChapter) -> Unit,
    onDeleteChapter: (MediaChapter) -> Unit,
    onExtractFromDescription: () -> Unit,
    onChapterEditorTitleChanged: (String) -> Unit,
    onChapterEditorTimeChanged: (String) -> Unit,
    onDismissChapterEditor: () -> Unit,
    onSaveChapter: () -> Unit,
    onDismissSnackbar: () -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier
) {
    val playback = uiState.playbackState
    val item = playback.currentItem

    // Picture-in-Picture renders only the clean media surface with zero chrome.
    if (isInPictureInPictureMode) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            if (item?.mediaType == MediaType.VIDEO) {
                VideoPlayerSurface(
                    player = activePlayer,
                    isInPipMode = true,
                    modifier = Modifier.fillMaxSize()
                )
            } else if (item != null) {
                MediaArtworkImage(
                    thumbnailPath = item.thumbnailPath,
                    mediaType = item.mediaType,
                    contentDescription = item.title,
                    modifier = Modifier.fillMaxSize(),
                    iconSize = 48.dp
                )
            }
        }
        return
    }

    val twoPane = rememberAdaptivePaneTier().supportsTwoPane
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.snackbarMessage) {
        uiState.snackbarMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            onDismissSnackbar()
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.surface
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = TuneVaultSpacing.Small, vertical = TuneVaultSpacing.ExtraSmall),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onCollapse) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Minimizar player"
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = if (item?.mediaType == MediaType.VIDEO) "Reproduzindo Vídeo" else "Reproduzindo",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (item != null) {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (item?.mediaType == MediaType.VIDEO && onEnterPictureInPicture != null) {
                    IconButton(onClick = onEnterPictureInPicture) {
                        Icon(
                            imageVector = Icons.Rounded.PictureInPictureAlt,
                            contentDescription = "Picture-in-Picture"
                        )
                    }
                } else {
                    Spacer(Modifier.size(48.dp))
                }
            }

            if (item == null) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Nenhuma mídia em reprodução.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                return@Column
            }

            uiState.errorMessage?.let { errorMsg ->
                TuneVaultStatusBanner(
                    message = errorMsg,
                    tone = BannerTone.ERROR,
                    onDismiss = onDismissError,
                    modifier = Modifier.padding(
                        horizontal = TuneVaultSpacing.Large,
                        vertical = TuneVaultSpacing.ExtraSmall
                    )
                )
            }

            if (twoPane) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    PlayerControlsPane(
                        item = item,
                        playback = playback,
                        activePlayer = activePlayer,
                        isTwoPane = true,
                        onPlayPause = onPlayPause,
                        onSeekTo = onSeekTo,
                        onSeekBy = onSeekBy,
                        onSkipPrevious = onSkipPrevious,
                        onSkipNext = onSkipNext,
                        onToggleShuffle = onToggleShuffle,
                        onCycleRepeatMode = onCycleRepeatMode,
                        onOpenSpeedSheet = { onToggleSpeedSheet(true) },
                        onOpenSleepTimerSheet = { onToggleSleepTimerSheet(true) },
                        onOpenAudioTrackSheet = { onToggleAudioTrackSheet(true) },
                        modifier = Modifier
                            .weight(0.52f)
                            .fillMaxHeight()
                    )
                    VerticalDivider()
                    PlayerQueueAndChaptersPane(
                        playback = playback,
                        selectedTab = uiState.selectedTab,
                        isExtractingChapters = uiState.isExtractingChapters,
                        onSelectTab = onSelectTab,
                        onSkipToQueueIndex = onSkipToQueueIndex,
                        onMoveQueueItem = onMoveQueueItem,
                        onRemoveFromQueue = onRemoveFromQueue,
                        onSeekToChapter = onSeekToChapter,
                        onMarkCurrentMoment = onMarkCurrentMoment,
                        onEditChapter = onEditChapter,
                        onDeleteChapter = onDeleteChapter,
                        onExtractFromDescription = onExtractFromDescription,
                        modifier = Modifier
                            .weight(0.48f)
                            .fillMaxHeight()
                    )
                }
            } else {
                PlayerControlsPane(
                    item = item,
                    playback = playback,
                    activePlayer = activePlayer,
                    isTwoPane = false,
                    onPlayPause = onPlayPause,
                    onSeekTo = onSeekTo,
                    onSeekBy = onSeekBy,
                    onSkipPrevious = onSkipPrevious,
                    onSkipNext = onSkipNext,
                    onToggleShuffle = onToggleShuffle,
                    onCycleRepeatMode = onCycleRepeatMode,
                    onOpenSpeedSheet = { onToggleSpeedSheet(true) },
                    onOpenSleepTimerSheet = { onToggleSleepTimerSheet(true) },
                    onOpenAudioTrackSheet = { onToggleAudioTrackSheet(true) },
                    modifier = Modifier.fillMaxWidth()
                )
                HorizontalDivider(modifier = Modifier.padding(top = TuneVaultSpacing.Small))
                PlayerQueueAndChaptersPane(
                    playback = playback,
                    selectedTab = uiState.selectedTab,
                    isExtractingChapters = uiState.isExtractingChapters,
                    onSelectTab = onSelectTab,
                    onSkipToQueueIndex = onSkipToQueueIndex,
                    onMoveQueueItem = onMoveQueueItem,
                    onRemoveFromQueue = onRemoveFromQueue,
                    onSeekToChapter = onSeekToChapter,
                    onMarkCurrentMoment = onMarkCurrentMoment,
                    onEditChapter = onEditChapter,
                    onDeleteChapter = onDeleteChapter,
                    onExtractFromDescription = onExtractFromDescription,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )
            }
        }
    }

    uiState.chapterEditor?.let { editorState ->
        ChapterEditorDialog(
            state = editorState,
            onTitleChanged = onChapterEditorTitleChanged,
            onTimeChanged = onChapterEditorTimeChanged,
            onDismiss = onDismissChapterEditor,
            onSave = onSaveChapter
        )
    }

    if (uiState.showSpeedSheet) {
        PlaybackSpeedSheet(
            currentSpeed = playback.playbackSpeed,
            onSelectSpeed = onSelectPlaybackSpeed,
            onDismiss = { onToggleSpeedSheet(false) }
        )
    }

    if (uiState.showSleepTimerSheet) {
        SleepTimerSheet(
            currentOption = playback.sleepTimer,
            onSelectOption = onSelectSleepTimer,
            onDismiss = { onToggleSleepTimerSheet(false) }
        )
    }

    if (uiState.showAudioTrackSheet && playback.hasMultipleAudioTracks) {
        AudioTrackSelectorSheet(
            tracks = playback.audioTracks,
            onSelectTrack = onSelectAudioTrack,
            onDismiss = { onToggleAudioTrackSheet(false) }
        )
    }
}

@Composable
private fun PlayerControlsPane(
    item: MediaItem,
    playback: PlaybackState,
    activePlayer: Player?,
    isTwoPane: Boolean,
    onPlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekBy: (Long) -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeatMode: () -> Unit,
    onOpenSpeedSheet: () -> Unit,
    onOpenSleepTimerSheet: () -> Unit,
    onOpenAudioTrackSheet: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(horizontal = TuneVaultSpacing.Large),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = if (isTwoPane) Arrangement.Center else Arrangement.Top
    ) {
        if (item.mediaType == MediaType.VIDEO) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                VideoPlayerSurface(
                    player = activePlayer,
                    isInPipMode = false,
                    modifier = Modifier.fillMaxSize()
                )
            }
        } else {
            val artworkSize = if (isTwoPane) 240.dp else 188.dp
            MediaArtworkImage(
                thumbnailPath = item.thumbnailPath,
                mediaType = item.mediaType,
                contentDescription = item.title,
                modifier = Modifier
                    .size(artworkSize)
                    .clip(RoundedCornerShape(20.dp)),
                iconSize = 64.dp
            )
        }

        Spacer(Modifier.height(TuneVaultSpacing.Medium))

        Text(
            text = item.title,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )

        val subtitle = item.artist?.takeIf { it.isNotBlank() }
            ?: item.album?.takeIf { it.isNotBlank() }
            ?: if (item.isInGeneralFolder) "Pasta Geral" else item.relativePath
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        item.detailedQualityLabel?.let { qualityLabel ->
            Spacer(Modifier.height(4.dp))
            TuneVaultBadgePill(
                text = qualityLabel,
                isWarning = item.audioQualityTier == AudioQualityTier.LOW
            )
        }

        playback.activeChapter?.let { chapter ->
            Spacer(Modifier.height(6.dp))
            TuneVaultBadgePill(
                text = "📑 Tema atual: ${chapter.title}",
                emphasized = true
            )
        }

        Spacer(Modifier.height(TuneVaultSpacing.Small))

        ChapterSeekBar(
            positionMs = playback.positionMs,
            durationMs = playback.durationMs,
            chapters = playback.chapters,
            onSeekTo = onSeekTo
        )

        Spacer(Modifier.height(TuneVaultSpacing.ExtraSmall))

        // Main transport controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onSkipPrevious) {
                Icon(
                    imageVector = Icons.Rounded.SkipPrevious,
                    contentDescription = "Faixa anterior",
                    modifier = Modifier.size(30.dp)
                )
            }
            IconButton(onClick = { onSeekBy(-SKIP_STEP_MS) }) {
                Icon(
                    imageVector = Icons.Rounded.Replay10,
                    contentDescription = "Voltar 15 segundos",
                    modifier = Modifier.size(28.dp)
                )
            }
            FilledIconButton(
                onClick = onPlayPause,
                modifier = Modifier.size(64.dp),
                shape = CircleShape,
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Icon(
                    imageVector = if (playback.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (playback.isPlaying) "Pausar" else "Reproduzir",
                    modifier = Modifier.size(34.dp)
                )
            }
            IconButton(onClick = { onSeekBy(SKIP_STEP_MS) }) {
                Icon(
                    imageVector = Icons.Rounded.Forward10,
                    contentDescription = "Avançar 15 segundos",
                    modifier = Modifier.size(28.dp)
                )
            }
            IconButton(onClick = onSkipNext) {
                Icon(
                    imageVector = Icons.Rounded.SkipNext,
                    contentDescription = "Próxima faixa",
                    modifier = Modifier.size(30.dp)
                )
            }
        }

        // Secondary controls: speed, audio track (when multi-audio), shuffle, repeat, sleep timer
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onOpenSpeedSheet) {
                Icon(Icons.Rounded.Speed, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(formatSpeedLabel(playback.playbackSpeed))
            }
            if (playback.hasMultipleAudioTracks) {
                TextButton(
                    onClick = onOpenAudioTrackSheet,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Translate,
                        contentDescription = "Faixa de áudio",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = playback.activeAudioTrack?.shortBadge ?: "Áudio",
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            IconButton(onClick = onToggleShuffle) {
                Icon(
                    imageVector = Icons.Rounded.Shuffle,
                    contentDescription = "Aleatório",
                    tint = if (playback.shuffleEnabled) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
            IconButton(onClick = onCycleRepeatMode) {
                Icon(
                    imageVector = if (playback.repeatMode == RepeatMode.ONE) {
                        Icons.Rounded.RepeatOne
                    } else {
                        Icons.Rounded.Repeat
                    },
                    contentDescription = "Repetição",
                    tint = if (playback.repeatMode != RepeatMode.OFF) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
            TextButton(onClick = onOpenSleepTimerSheet) {
                Icon(
                    imageVector = Icons.Rounded.Bedtime,
                    contentDescription = "Sleep Timer",
                    tint = if (playback.sleepTimer != SleepTimerOption.Off) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(18.dp)
                )
                if (playback.sleepTimer != SleepTimerOption.Off) {
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = when (val opt = playback.sleepTimer) {
                            SleepTimerOption.EndOfTrack -> "Fim"
                            is SleepTimerOption.Minutes -> "${opt.minutes}m"
                            SleepTimerOption.Off -> ""
                        },
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }
    }
}

@Composable
private fun PlayerQueueAndChaptersPane(
    playback: PlaybackState,
    selectedTab: PlayerBottomTab,
    isExtractingChapters: Boolean,
    onSelectTab: (PlayerBottomTab) -> Unit,
    onSkipToQueueIndex: (Int) -> Unit,
    onMoveQueueItem: (Int, Int) -> Unit,
    onRemoveFromQueue: (Int) -> Unit,
    onSeekToChapter: (MediaChapter) -> Unit,
    onMarkCurrentMoment: () -> Unit,
    onEditChapter: (MediaChapter) -> Unit,
    onDeleteChapter: (MediaChapter) -> Unit,
    onExtractFromDescription: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        PrimaryTabRow(selectedTabIndex = selectedTab.ordinal) {
            Tab(
                selected = selectedTab == PlayerBottomTab.QUEUE,
                onClick = { onSelectTab(PlayerBottomTab.QUEUE) },
                text = {
                    Text(
                        text = "Fila (${playback.queue.size})",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            )
            Tab(
                selected = selectedTab == PlayerBottomTab.CHAPTERS,
                onClick = { onSelectTab(PlayerBottomTab.CHAPTERS) },
                text = {
                    Text(
                        text = "📑 Índice (${playback.chapters.size})",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            )
        }

        when (selectedTab) {
            PlayerBottomTab.QUEUE -> {
                if (playback.queue.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(TuneVaultSpacing.ExtraLarge),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "A fila está vazia.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentPadding = PaddingValues(bottom = TuneVaultSpacing.Large)
                    ) {
                        itemsIndexed(
                            items = playback.queue,
                            key = { index, qItem -> "q:${index}:${qItem.id}" }
                        ) { index, qItem ->
                            QueueItemRow(
                                item = qItem,
                                isCurrent = index == playback.currentIndex,
                                canMoveUp = index > 0,
                                canMoveDown = index < playback.queue.lastIndex,
                                onClick = { onSkipToQueueIndex(index) },
                                onMoveUp = { onMoveQueueItem(index, index - 1) },
                                onMoveDown = { onMoveQueueItem(index, index + 1) },
                                onRemove = { onRemoveFromQueue(index) }
                            )
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                            )
                        }
                    }
                }
            }

            PlayerBottomTab.CHAPTERS -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = TuneVaultSpacing.Large, vertical = TuneVaultSpacing.Small),
                    horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
                ) {
                    FilledTonalButton(
                        onClick = onMarkCurrentMoment,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "Marcar ${TimeFormatters.formatDisplay(playback.positionMs)}",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                    OutlinedButton(
                        onClick = onExtractFromDescription,
                        enabled = !isExtractingChapters,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        if (isExtractingChapters) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "Da Descrição",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                if (playback.chapters.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(TuneVaultSpacing.ExtraLarge),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
                        ) {
                            Text(
                                text = "Nenhum tópico salvo ainda",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "Use \"Marcar\" para salvar o segundo atual ou \"Da Descrição\" para extrair minutagens offline.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                } else {
                    val activeChapterId = playback.activeChapter?.id
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentPadding = PaddingValues(bottom = TuneVaultSpacing.Large)
                    ) {
                        items(
                            items = playback.chapters,
                            key = { chapter -> "ch:${chapter.id}:${chapter.startMs}:${chapter.orderIndex}" }
                        ) { chapter ->
                            ChapterItemRow(
                                chapter = chapter,
                                isActive = chapter.id == activeChapterId,
                                onClick = { onSeekToChapter(chapter) },
                                onEdit = { onEditChapter(chapter) },
                                onDelete = { onDeleteChapter(chapter) }
                            )
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                            )
                        }
                    }
                }
            }
        }
    }
}
