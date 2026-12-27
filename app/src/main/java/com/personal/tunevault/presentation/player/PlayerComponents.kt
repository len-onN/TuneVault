package com.personal.tunevault.presentation.player

import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.personal.tunevault.core.common.TimeFormatters
import com.personal.tunevault.core.designsystem.TuneVaultSpacing
import com.personal.tunevault.domain.model.MediaChapter
import com.personal.tunevault.domain.model.MediaItem
import com.personal.tunevault.domain.model.PlaybackAudioTrack
import com.personal.tunevault.domain.model.SleepTimerOption
import com.personal.tunevault.presentation.common.MediaArtworkImage
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import java.util.Locale
import kotlin.math.abs

/**
 * Hosts a Media3 [PlayerView] that cleanly detaches its rendering surface when the Activity stops
 * (unless running in Picture-in-Picture mode) or when disposed, guaranteeing seamless background
 * audio playback for videos (RN-E02, ADR-05).
 */
@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerSurface(
    player: Player?,
    isInPipMode: Boolean,
    modifier: Modifier = Modifier
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var playerViewRef by remember { mutableStateOf<PlayerView?>(null) }

    AndroidView(
        modifier = modifier,
        factory = { context ->
            PlayerView(context).apply {
                useController = false
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                this.player = player
                playerViewRef = this
            }
        },
        update = { view ->
            playerViewRef = view
            val isResumedOrStarted = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            val shouldAttach = isResumedOrStarted || isInPipMode
            val target = if (shouldAttach) player else null
            if (view.player !== target) {
                view.player = target
            }
        }
    )

    DisposableEffect(lifecycleOwner, isInPipMode, player) {
        val observer = LifecycleEventObserver { _, event ->
            val view = playerViewRef ?: return@LifecycleEventObserver
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    if (!isInPipMode) {
                        view.player = null
                    }
                }
                Lifecycle.Event.ON_START -> {
                    if (view.player !== player) {
                        view.player = player
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            playerViewRef?.player = null
        }
    }
}

/**
 * Seekbar with visual vertical markers for clickable chapters (Wireframe 3.4, RN-E04).
 */
@Composable
fun ChapterSeekBar(
    positionMs: Long,
    durationMs: Long,
    chapters: List<MediaChapter>,
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    var draggingValue by remember { mutableStateOf<Float?>(null) }
    val safeDuration = durationMs.coerceAtLeast(1L)
    val effectivePositionMs = draggingValue?.toLong() ?: positionMs.coerceIn(0L, safeDuration)
    val markerColor = MaterialTheme.colorScheme.onPrimaryContainer

    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            Slider(
                value = effectivePositionMs.toFloat().coerceIn(0f, safeDuration.toFloat()),
                onValueChange = { draggingValue = it },
                onValueChangeFinished = {
                    val target = draggingValue?.toLong()
                    draggingValue = null
                    if (target != null) {
                        onSeekTo(target)
                    }
                },
                valueRange = 0f..safeDuration.toFloat(),
                enabled = durationMs > 0L,
                modifier = Modifier.fillMaxWidth()
            )
            if (durationMs > 0L && chapters.isNotEmpty()) {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(18.dp)
                        .padding(horizontal = 10.dp)
                ) {
                    val halfHeight = size.height / 2f
                    chapters.forEach { chapter ->
                        val fraction = (chapter.startMs.toFloat() / safeDuration.toFloat())
                            .coerceIn(0f, 1f)
                        val x = fraction * size.width
                        drawLine(
                            color = markerColor.copy(alpha = 0.85f),
                            start = Offset(x, halfHeight - 5.dp.toPx()),
                            end = Offset(x, halfHeight + 5.dp.toPx()),
                            strokeWidth = 2.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }
                }
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = TuneVaultSpacing.ExtraSmall),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = TimeFormatters.formatDisplay(effectivePositionMs),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = TimeFormatters.formatDisplay(durationMs),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun ChapterItemRow(
    chapter: MediaChapter,
    isActive: Boolean,
    onClick: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val containerColor = if (isActive) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
    } else {
        MaterialTheme.colorScheme.surface
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        color = containerColor
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = TuneVaultSpacing.Large,
                    end = TuneVaultSpacing.Small,
                    top = TuneVaultSpacing.Small,
                    bottom = TuneVaultSpacing.Small
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
        ) {
            Text(
                text = TimeFormatters.formatDisplay(chapter.startMs),
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = if (isActive) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.width(60.dp)
            )

            if (isActive) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                    contentDescription = "Tópico atual",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
            }

            Text(
                text = chapter.title,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal
                ),
                color = if (isActive) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )

            IconButton(
                onClick = onEdit,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Edit,
                    contentDescription = "Editar tópico",
                    modifier = Modifier.size(18.dp)
                )
            }
            IconButton(
                onClick = onDelete,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = "Excluir tópico",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
fun QueueItemRow(
    item: MediaItem,
    isCurrent: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onClick: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier
) {
    val containerColor = if (isCurrent) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
    } else {
        MaterialTheme.colorScheme.surface
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        color = containerColor
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = TuneVaultSpacing.Large,
                    end = TuneVaultSpacing.ExtraSmall,
                    top = TuneVaultSpacing.Small,
                    bottom = TuneVaultSpacing.Small
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
        ) {
            MediaArtworkImage(
                thumbnailPath = item.thumbnailPath,
                mediaType = item.mediaType,
                contentDescription = item.title,
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(8.dp)),
                iconSize = 18.dp
            )
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (isCurrent) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                            contentDescription = "Tocando agora",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal
                        ),
                        color = if (isCurrent) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                val subtitle = buildList {
                    item.artist?.takeIf { it.isNotBlank() }?.let(::add)
                    if (item.durationMs > 0L) add(TimeFormatters.formatDisplay(item.durationMs))
                }.joinToString(" • ")
                if (subtitle.isNotEmpty()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            IconButton(
                onClick = onMoveUp,
                enabled = canMoveUp,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.ArrowUpward,
                    contentDescription = "Subir na fila",
                    modifier = Modifier.size(16.dp)
                )
            }
            IconButton(
                onClick = onMoveDown,
                enabled = canMoveDown,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.ArrowDownward,
                    contentDescription = "Descer na fila",
                    modifier = Modifier.size(16.dp)
                )
            }
            IconButton(
                onClick = onRemove,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Remover da fila",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
fun ChapterEditorDialog(
    state: ChapterEditorState,
    onTitleChanged: (String) -> Unit,
    onTimeChanged: (String) -> Unit,
    onDismiss: () -> Unit,
    onSave: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (state.isEditing) "Editar Tópico" else "Marcar Momento Atual") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Medium)) {
                OutlinedTextField(
                    value = state.title,
                    onValueChange = onTitleChanged,
                    label = {
                        Text(if (state.isEditing) "Título" else "Título (opcional)")
                    },
                    placeholder = { Text("Ex: Clean Architecture") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = state.timeText,
                    onValueChange = onTimeChanged,
                    label = { Text("Minutagem (MM:SS ou H:MM:SS)") },
                    singleLine = true,
                    isError = state.validationError != null,
                    supportingText = state.validationError?.let { err -> { Text(err) } },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = onSave) {
                Text("Salvar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        }
    )
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaybackSpeedSheet(
    currentSpeed: Float,
    onSelectSpeed: (Float) -> Unit,
    onDismiss: () -> Unit
) {
    val options = remember { listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = TuneVaultSpacing.ExtraLarge)
        ) {
            Text(
                text = "Velocidade de Reprodução",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                modifier = Modifier.padding(horizontal = TuneVaultSpacing.Large, vertical = TuneVaultSpacing.Small)
            )
            options.forEach { speed ->
                val isSelected = abs(currentSpeed - speed) < 0.01f
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectSpeed(speed) }
                        .padding(horizontal = TuneVaultSpacing.Large, vertical = TuneVaultSpacing.Medium),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = formatSpeedLabel(speed),
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                        ),
                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = "Selecionado",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SleepTimerSheet(
    currentOption: SleepTimerOption,
    onSelectOption: (SleepTimerOption) -> Unit,
    onDismiss: () -> Unit
) {
    val options = remember {
        listOf(
            SleepTimerOption.Off to "Desligado",
            SleepTimerOption.Minutes(15) to "15 minutos",
            SleepTimerOption.Minutes(30) to "30 minutos",
            SleepTimerOption.Minutes(45) to "45 minutos",
            SleepTimerOption.Minutes(60) to "60 minutos",
            SleepTimerOption.EndOfTrack to "Ao fim da faixa atual"
        )
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = TuneVaultSpacing.ExtraLarge)
        ) {
            Text(
                text = "Sleep Timer",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                modifier = Modifier.padding(horizontal = TuneVaultSpacing.Large, vertical = TuneVaultSpacing.Small)
            )
            options.forEach { (option, label) ->
                val isSelected = currentOption == option
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectOption(option) }
                        .padding(horizontal = TuneVaultSpacing.Large, vertical = TuneVaultSpacing.Medium),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                        ),
                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = "Selecionado",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioTrackSelectorSheet(
    tracks: List<PlaybackAudioTrack>,
    onSelectTrack: (PlaybackAudioTrack) -> Unit,
    onDismiss: () -> Unit
) {
    val activeTrackId = tracks.firstOrNull { it.isSelected }?.id ?: tracks.firstOrNull()?.id

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = TuneVaultSpacing.ExtraLarge)
        ) {
            Text(
                text = "Faixa de áudio",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                modifier = Modifier.padding(horizontal = TuneVaultSpacing.Large, vertical = TuneVaultSpacing.Small)
            )
            tracks.forEach { track ->
                val isSelected = track.id == activeTrackId
                val techSubtitle = formatAudioTrackTechnicalSubtitle(track)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectTrack(track) }
                        .padding(horizontal = TuneVaultSpacing.Large, vertical = TuneVaultSpacing.Medium),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = isSelected,
                        onClick = null
                    )
                    Spacer(Modifier.width(TuneVaultSpacing.Medium))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = track.label,
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                            ),
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (techSubtitle.isNotEmpty()) {
                            Text(
                                text = techSubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

internal fun formatAudioTrackTechnicalSubtitle(track: PlaybackAudioTrack): String =
    listOfNotNull(
        track.codec?.takeIf { it.isNotBlank() },
        track.bitrateKbps?.takeIf { it > 0 }?.let { "$it kbps" },
        track.channelCount?.takeIf { it > 0 }?.let {
            when (it) {
                1 -> "Mono"
                2 -> "Estéreo"
                else -> "$it canais"
            }
        }
    ).joinToString(" • ")

fun formatSpeedLabel(speed: Float): String =
    String.format(Locale.US, "%.2fx", speed).replace(".00x", ".0x")
