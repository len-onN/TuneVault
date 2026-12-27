package com.personal.tunevault.presentation.studio

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.automirrored.outlined.Comment
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.CallMerge
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.personal.tunevault.core.common.TimeFormatters
import com.personal.tunevault.core.designsystem.BannerTone
import com.personal.tunevault.core.designsystem.TuneVaultBadgePill
import com.personal.tunevault.core.designsystem.TuneVaultSpacing
import com.personal.tunevault.core.designsystem.TuneVaultStatusBanner
import com.personal.tunevault.domain.model.AlbumReleaseSummary
import com.personal.tunevault.domain.model.AudioFormat
import com.personal.tunevault.domain.model.MediaItem
import com.personal.tunevault.domain.model.MediaType
import com.personal.tunevault.domain.model.Playlist
import com.personal.tunevault.domain.model.SliceSegment
import com.personal.tunevault.domain.model.SlicingTimeline
import com.personal.tunevault.domain.model.TracklistCandidate
import com.personal.tunevault.playback.controller.PreviewMode
import com.personal.tunevault.playback.controller.TransitionPhase
import com.personal.tunevault.presentation.common.FolderBrowserDialog
import com.personal.tunevault.presentation.common.FolderManagementUiState
import com.personal.tunevault.presentation.common.FolderSelectionField
import com.personal.tunevault.presentation.common.MediaArtworkImage
import com.personal.tunevault.presentation.common.RemoteThumbnailImage
import java.util.Locale
import kotlin.math.abs

/**
 * Interactive timeline scrubber showing segment boundary ticks and shaded discarded gaps
 * between tracks (`segments[i].endMs < segments[i+1].startMs`) per RN-C03 & Wireframe 3.3-B.
 */
@Composable
fun StudioTimelineSeekBar(
    positionMs: Long,
    durationMs: Long,
    timeline: SlicingTimeline,
    activeMode: PreviewMode,
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    var draggingMs by remember { mutableStateOf<Float?>(null) }
    val safeDuration = durationMs.coerceAtLeast(1L)
    val effectivePos = draggingMs?.toLong() ?: positionMs.coerceIn(0L, safeDuration)
    val tickColor = MaterialTheme.colorScheme.primary
    val gapColor = MaterialTheme.colorScheme.error.copy(alpha = 0.28f)

    Column(modifier = modifier.fillMaxWidth()) {
        val statusLabel = when (activeMode) {
            is PreviewMode.SegmentStart -> "Ouvindo início (4s)"
            is PreviewMode.SegmentEnd -> "Ouvindo fim (4s)"
            is PreviewMode.Transition -> when (activeMode.phase) {
                TransitionPhase.PRE_BOUNDARY -> "Virada • Pré-corte (-3s)"
                TransitionPhase.POST_BOUNDARY -> "Virada • Pós-corte (+4s)"
            }
            PreviewMode.FreePlayback,
            PreviewMode.Idle -> null
        }

        if (statusLabel != null) {
            TuneVaultBadgePill(
                text = statusLabel,
                emphasized = true,
                modifier = Modifier.padding(bottom = 2.dp)
            )
        }

        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            if (durationMs > 0L && timeline.segments.isNotEmpty()) {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (compact) 16.dp else 22.dp)
                        .padding(horizontal = 10.dp)
                ) {
                    val h = size.height
                    val segments = timeline.segments
                    for (i in 0 until segments.lastIndex) {
                        val gapStart = segments[i].endMs
                        val gapEnd = segments[i + 1].startMs
                        if (gapEnd > gapStart) {
                            val left = (gapStart.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f) * size.width
                            val right = (gapEnd.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f) * size.width
                            drawRect(
                                color = gapColor,
                                topLeft = Offset(left, h * 0.2f),
                                size = Size((right - left).coerceAtLeast(2f), h * 0.6f)
                            )
                        }
                    }
                    segments.forEach { seg ->
                        val startX = (seg.startMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f) * size.width
                        drawLine(
                            color = tickColor.copy(alpha = 0.85f),
                            start = Offset(startX, h * 0.1f),
                            end = Offset(startX, h * 0.9f),
                            strokeWidth = 2.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }
                }
            }

            Slider(
                value = effectivePos.toFloat().coerceIn(0f, safeDuration.toFloat()),
                onValueChange = { draggingMs = it },
                onValueChangeFinished = {
                    val target = draggingMs?.toLong()
                    draggingMs = null
                    if (target != null) onSeekTo(target)
                },
                valueRange = 0f..safeDuration.toFloat(),
                enabled = durationMs > 0L,
                modifier = Modifier.fillMaxWidth()
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = TimeFormatters.formatPrecise(effectivePos),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = TimeFormatters.formatPrecise(durationMs),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * Row providing the 4 tracklist discovery sources (Módulo B) plus manual track creation.
 */
@Composable
fun TracklistImporterBar(
    isImportingDescription: Boolean,
    onImportDescription: () -> Unit,
    onOpenComments: () -> Unit,
    onOpenMusicBrainz: () -> Unit,
    onOpenPasteText: () -> Unit,
    onAddManualSegment: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FilterChip(
            selected = false,
            onClick = onImportDescription,
            enabled = !isImportingDescription,
            leadingIcon = {
                if (isImportingDescription) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Outlined.Description, contentDescription = null, modifier = Modifier.size(16.dp))
                }
            },
            label = { Text("YT Descrição") }
        )
        FilterChip(
            selected = false,
            onClick = onOpenComments,
            leadingIcon = {
                Icon(Icons.AutoMirrored.Outlined.Comment, contentDescription = null, modifier = Modifier.size(16.dp))
            },
            label = { Text("💬 Comentários") }
        )
        FilterChip(
            selected = false,
            onClick = onOpenMusicBrainz,
            leadingIcon = {
                Icon(Icons.Outlined.Album, contentDescription = null, modifier = Modifier.size(16.dp))
            },
            label = { Text("🎵 MusicBrainz") }
        )
        FilterChip(
            selected = false,
            onClick = onOpenPasteText,
            leadingIcon = {
                Icon(Icons.Outlined.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
            },
            label = { Text("Colar Texto") }
        )
        FilterChip(
            selected = false,
            onClick = onAddManualSegment,
            leadingIcon = {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
            },
            label = { Text("Faixa") }
        )
    }
}

/**
 * Calibration card shown when the active timeline holds MusicBrainz reference durations
 * (RN-B03, RN-C04). Summarizes `Áudio vs Oficial (Δ)` and exposes quick batch calibration tools.
 */
@Composable
fun MusicBrainzCalibrationCard(
    audioDurationMs: Long,
    officialTotalDurationMs: Long,
    hasEstimatedDurations: Boolean,
    controls: CalibrationControlsState,
    onToggleExpanded: () -> Unit,
    onInputsChanged: (introSecondsText: String, gapSecondsText: String) -> Unit,
    onUsePlayheadAsIntro: () -> Unit,
    onApplyCalibration: () -> Unit,
    onScaleToAudio: () -> Unit,
    modifier: Modifier = Modifier
) {
    val deltaMs = if (audioDurationMs > 0L) audioDurationMs - officialTotalDurationMs else null
    val exceedsAudio = deltaMs != null && deltaMs < 0L

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
        border = BorderStroke(
            width = 1.dp,
            color = if (exceedsAudio) {
                MaterialTheme.colorScheme.error.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
            }
        ),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(TuneVaultSpacing.Medium),
            verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Album,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Calibração MusicBrainz",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                deltaMs?.let { delta ->
                    TuneVaultBadgePill(
                        text = "Δ ${formatSignedDeltaSeconds(delta)}",
                        emphasized = true
                    )
                }
            }

            val audioLabel = if (audioDurationMs > 0L) TimeFormatters.formatDisplay(audioDurationMs) else "--:--"
            Text(
                text = "Áudio: $audioLabel vs Oficial: ${TimeFormatters.formatDisplay(officialTotalDurationMs)}",
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (exceedsAudio) {
                TuneVaultStatusBanner(
                    message = "Soma oficial excede o áudio em +${formatSignedDeltaSeconds(abs(deltaMs)).removePrefix("+")} (faixas encaixadas sem ultrapassar o fim).",
                    tone = BannerTone.ERROR
                )
            }

            if (hasEstimatedDurations) {
                Text(
                    text = "~ Contém faixa(s) com duração estimada pela diferença do áudio local.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
            ) {
                OutlinedButton(
                    onClick = onScaleToAudio,
                    enabled = audioDurationMs > 0L,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = "Ajuste Proporcional",
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = onToggleExpanded,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = if (controls.isExpanded) "Ocultar Offset" else "Offset / Pausa",
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1
                    )
                }
            }

            if (controls.isExpanded) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = controls.introOffsetSecondsText,
                        onValueChange = { onInputsChanged(it, controls.interTrackGapSecondsText) },
                        label = { Text("Offset inicial (s)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = controls.interTrackGapSecondsText,
                        onValueChange = { onInputsChanged(controls.introOffsetSecondsText, it) },
                        label = { Text("Pausa faixas (s)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = false,
                        onClick = onUsePlayheadAsIntro,
                        label = { Text("📍 Usar cursor") }
                    )
                    listOf("0.0" to "0s", "1.0" to "1s", "2.0" to "2s").forEach { (value, label) ->
                        FilterChip(
                            selected = controls.interTrackGapSecondsText.trim().replace(',', '.') == value,
                            onClick = { onInputsChanged(controls.introOffsetSecondsText, value) },
                            label = { Text("Pausa $label") }
                        )
                    }
                }

                Button(
                    onClick = onApplyCalibration,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Recalcular por Durações Oficiais")
                }
            }
        }
    }
}

/**
 * Surgical track slicing card with `[-1s] [-.1s] [+.1s] [+1s]`, `[▶ Início]`, `[📍 Início aqui]`, and `[▶ Fim]`.
 */
@Composable
fun SliceSegmentCard(
    segment: SliceSegment,
    index: Int,
    canMergeWithNext: Boolean,
    isStartPreviewActive: Boolean,
    isEndPreviewActive: Boolean,
    onEdit: () -> Unit,
    onAdjustStart: (Long) -> Unit,
    onAdjustEnd: (Long) -> Unit,
    onAnchorStartAtPlayhead: () -> Unit = {},
    onPreviewStart: () -> Unit,
    onPreviewEnd: () -> Unit,
    onSplit: () -> Unit,
    onMergeWithNext: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier
) {
    ElevatedCard(
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(TuneVaultSpacing.Medium),
            verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
            ) {
                TuneVaultBadgePill(
                    text = String.format(Locale.US, "#%02d", segment.trackNumber),
                    emphasized = isStartPreviewActive || isEndPreviewActive
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(onClick = onEdit)
                ) {
                    Text(
                        text = segment.title.ifBlank { "Faixa ${index + 1}" },
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val durationText = buildString {
                        append("Duração: ")
                        append(TimeFormatters.formatDisplay(segment.durationMs))
                        segment.referenceDurationMs?.let { refMs ->
                            append(" • Oficial: ")
                            if (segment.isDurationEstimated) append("~")
                            append(TimeFormatters.formatDisplay(refMs))
                        }
                    }
                    Text(
                        text = durationText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onEdit, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Outlined.Edit, contentDescription = "Editar faixa", modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onSplit, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.CallSplit, contentDescription = "Dividir faixa", modifier = Modifier.size(18.dp))
                }
                if (canMergeWithNext) {
                    IconButton(onClick = onMergeWithNext, modifier = Modifier.size(32.dp)) {
                        Icon(
                            Icons.AutoMirrored.Rounded.CallMerge,
                            contentDescription = "Unir com próxima faixa",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                IconButton(onClick = onRemove, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Icons.Outlined.DeleteOutline,
                        contentDescription = "Remover faixa",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            BoundaryAdjustmentRow(
                label = "Início",
                timeMs = segment.startMs,
                isPreviewActive = isStartPreviewActive,
                previewButtonLabel = "▶ Início",
                onTimestampClick = onEdit,
                onAdjust = onAdjustStart,
                onPreviewClick = onPreviewStart,
                onAnchorClick = onAnchorStartAtPlayhead
            )

            BoundaryAdjustmentRow(
                label = "Fim",
                timeMs = segment.endMs,
                isPreviewActive = isEndPreviewActive,
                previewButtonLabel = "▶ Fim",
                onTimestampClick = onEdit,
                onAdjust = onAdjustEnd,
                onPreviewClick = onPreviewEnd
            )
        }
    }
}

@Composable
private fun BoundaryAdjustmentRow(
    label: String,
    timeMs: Long,
    isPreviewActive: Boolean,
    previewButtonLabel: String,
    onTimestampClick: () -> Unit,
    onAdjust: (Long) -> Unit,
    onPreviewClick: () -> Unit,
    onAnchorClick: (() -> Unit)? = null
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small),
                modifier = Modifier.clickable(onClick = onTimestampClick)
            ) {
                Text(
                    text = "$label:",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.width(38.dp)
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest
                ) {
                    Text(
                        text = TimeFormatters.formatPrecise(timeMs),
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold
                        ),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (onAnchorClick != null) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(onClick = onAnchorClick)
                    ) {
                        Text(
                            text = "📍 Início aqui",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (isPreviewActive) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.secondaryContainer
                    },
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onPreviewClick)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (isPreviewActive) {
                            Icon(
                                imageVector = Icons.Rounded.Stop,
                                contentDescription = "Parar prévia",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Parar",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        } else {
                            Text(
                                text = previewButtonLabel,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            NudgeChip(label = "-1s", onClick = { onAdjust(-1_000L) }, modifier = Modifier.weight(1f))
            NudgeChip(label = "-.1s", onClick = { onAdjust(-100L) }, modifier = Modifier.weight(1f))
            NudgeChip(label = "+.1s", onClick = { onAdjust(100L) }, modifier = Modifier.weight(1f))
            NudgeChip(label = "+1s", onClick = { onAdjust(1_000L) }, modifier = Modifier.weight(1f))
        }
    }
}

private fun formatSignedDeltaSeconds(deltaMs: Long): String {
    val sign = when {
        deltaMs > 0L -> "+"
        deltaMs < 0L -> "-"
        else -> ""
    }
    val absMs = abs(deltaMs)
    return if (absMs >= 60_000L) {
        "$sign${TimeFormatters.formatDisplay(absMs)}"
    } else {
        String.format(Locale.US, "%s%.1fs", sign, absMs / 1_000.0)
    }
}

@Composable
private fun NudgeChip(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(vertical = 6.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium,
                    fontSize = 11.sp
                ),
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

/**
 * Bridge row between Track `i` and Track `i + 1` exposing `[⇄ Testar Transição (-3s/+4s)]`
 * and highlighting any discarded gap (`next.startMs > prev.endMs`).
 */
@Composable
fun TransitionBridgeRow(
    fromSegment: SliceSegment,
    toSegment: SliceSegment,
    isActive: Boolean,
    onTestTransition: () -> Unit,
    modifier: Modifier = Modifier
) {
    val gapMs = (toSegment.startMs - fromSegment.endMs).coerceAtLeast(0L)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp, horizontal = TuneVaultSpacing.Small),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
    ) {
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        )
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = if (isActive) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.tertiaryContainer
            },
            modifier = Modifier
                .clip(RoundedCornerShape(20.dp))
                .clickable(onClick = onTestTransition)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = if (isActive) Icons.Rounded.Stop else Icons.Rounded.SwapHoriz,
                    contentDescription = null,
                    tint = if (isActive) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onTertiaryContainer
                    },
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = if (isActive) {
                        "Parar virada #${fromSegment.trackNumber}→#${toSegment.trackNumber}"
                    } else {
                        "⇄ Testar Transição (-3s/+4s)"
                    },
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = if (isActive) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onTertiaryContainer
                    }
                )
            }
        }
        if (gapMs > 0L) {
            TuneVaultBadgePill(
                text = String.format(Locale.US, "Hiato %.1fs", gapMs / 1_000.0)
            )
        }
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        )
    }
}

@Composable
fun MusicBrainzImporterDialog(
    state: MusicBrainzDialogState,
    onQueryChanged: (artist: String, album: String) -> Unit,
    onOptionsChanged: (applyCover: Boolean, updateMetadata: Boolean) -> Unit,
    onSearch: () -> Unit,
    onSelectRelease: (AlbumReleaseSummary) -> Unit,
    onSelectDiscOption: (Int) -> Unit = {},
    onConfirmDiscSelection: () -> Unit = {},
    onBackToReleases: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val inspection = state.pendingInspection
    val showDiscPicker = inspection != null && inspection.isMultiDisc

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (showDiscPicker) "💿 Escolher Disco / Escopo" else "🎵 Importar do MusicBrainz")
        },
        text = {
            if (showDiscPicker) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp),
                    verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
                ) {
                    TextButton(
                        onClick = onBackToReleases,
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Outra edição")
                    }

                    Text(
                        text = inspection.releaseTitle,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    inspection.artistName?.takeIf { it.isNotBlank() }?.let { artist ->
                        Text(
                            text = artist,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    inspection.targetAudioDurationMs?.takeIf { it > 0L }?.let { targetMs ->
                        Text(
                            text = "Áudio local: ${TimeFormatters.formatDisplay(targetMs)}",
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (inspection.ignoredVideoOrDataTrackCount > 0) {
                        TuneVaultStatusBanner(
                            message = "${inspection.ignoredVideoOrDataTrackCount} faixa(s) de vídeo/dados ignorada(s) automaticamente.",
                            tone = BannerTone.INFO
                        )
                    }

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp),
                        verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
                    ) {
                        items(inspection.candidates.size) { idx ->
                            val candidate = inspection.candidates[idx]
                            val isSelected = idx == state.selectedCandidateIndex
                            val isRecommended = idx == inspection.recommendedIndex &&
                                (inspection.targetAudioDurationMs ?: 0L) > 0L
                            val sumMs = candidate.resolvedOfficialDurationMs
                            val deltaMs = inspection.targetAudioDurationMs
                                ?.takeIf { it > 0L }
                                ?.let { it - sumMs }

                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                                border = if (isSelected) {
                                    BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                                } else {
                                    null
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onSelectDiscOption(idx) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(TuneVaultSpacing.Medium),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = candidate.discLabel ?: candidate.providerLabel,
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                                        )
                                        val tracksLabel = if (candidate.segments.size == 1) {
                                            "1 faixa"
                                        } else {
                                            "${candidate.segments.size} faixas"
                                        }
                                        val deltaLabel = deltaMs?.let { " • Δ ${formatSignedDeltaSeconds(it)}" }.orEmpty()
                                        Text(
                                            text = "$tracksLabel • Soma: ${TimeFormatters.formatDisplay(sumMs)}$deltaLabel",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        if (isRecommended || candidate.hasEstimatedDurations) {
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                if (isRecommended) {
                                                    TuneVaultBadgePill(
                                                        text = "★ Melhor encaixe",
                                                        emphasized = true
                                                    )
                                                }
                                                if (candidate.hasEstimatedDurations) {
                                                    val estCount = candidate.estimatedTrackCount
                                                    TuneVaultBadgePill(
                                                        text = if (estCount == 1) "~ 1 faixa estimada" else "~ $estCount estimadas"
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = "Selecionado",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp),
                    verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
                ) {
                    OutlinedTextField(
                        value = state.artistQuery,
                        onValueChange = { onQueryChanged(it, state.albumQuery) },
                        label = { Text("Artista") },
                        singleLine = true,
                        enabled = !state.isBusy,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = state.albumQuery,
                        onValueChange = { onQueryChanged(state.artistQuery, it) },
                        label = { Text("Álbum") },
                        singleLine = true,
                        enabled = !state.isBusy,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { if (!state.isBusy) onSearch() }),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
                    ) {
                        Checkbox(
                            checked = state.applyOfficialCover,
                            onCheckedChange = { onOptionsChanged(it, state.updateAlbumMetadata) }
                        )
                        Text(
                            text = "Usar capa quadrada oficial (Cover Art Archive)",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.clickable {
                                onOptionsChanged(!state.applyOfficialCover, state.updateAlbumMetadata)
                            }
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
                    ) {
                        Checkbox(
                            checked = state.updateAlbumMetadata,
                            onCheckedChange = { onOptionsChanged(state.applyOfficialCover, it) }
                        )
                        Text(
                            text = "Atualizar artista e álbum do projeto",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.clickable {
                                onOptionsChanged(state.applyOfficialCover, !state.updateAlbumMetadata)
                            }
                        )
                    }
                    Button(
                        onClick = onSearch,
                        enabled = !state.isBusy,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (state.isLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Buscando edições...")
                        } else {
                            Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Buscar Releases Oficiais")
                        }
                    }

                    state.errorMessage?.let { err ->
                        TuneVaultStatusBanner(message = err, tone = BannerTone.ERROR)
                    }

                    if (state.hasSearched && state.releases.isEmpty() && !state.isLoading && state.errorMessage == null) {
                        Text(
                            text = "Nenhuma edição oficial encontrada para esta busca.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (state.releases.isNotEmpty()) {
                        Text(
                            text = if (state.loadingReleaseId != null) {
                                "Carregando faixas e durações da edição selecionada..."
                            } else {
                                "Toque na edição desejada para carregar as faixas:"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 220.dp),
                            verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
                        ) {
                            items(state.releases, key = { it.releaseId }) { release ->
                                val isItemLoading = state.loadingReleaseId == release.releaseId
                                val isAnotherLoading = state.loadingReleaseId != null && !isItemLoading
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .alpha(if (isAnotherLoading) 0.55f else 1f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable(enabled = !state.isBusy) { onSelectRelease(release) }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(TuneVaultSpacing.Small),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
                                    ) {
                                        RemoteThumbnailImage(
                                            imageUrl = release.coverArtUrl,
                                            contentDescription = release.title,
                                            isVideoFallback = false,
                                            modifier = Modifier
                                                .size(56.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = release.title,
                                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            release.artistName?.takeIf { it.isNotBlank() }?.let { artist ->
                                                Text(
                                                    text = artist,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            val tracksLabel = release.trackCount?.let { count ->
                                                if (count == 1) "1 faixa" else "$count faixas"
                                            }
                                            val details = listOfNotNull(
                                                release.releaseYear,
                                                release.country,
                                                release.mediaFormat,
                                                tracksLabel
                                            ).joinToString(" • ")
                                            if (details.isNotEmpty()) {
                                                Text(
                                                    text = details,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        if (isItemLoading) {
                                            CircularProgressIndicator(
                                                modifier = Modifier
                                                    .padding(horizontal = 4.dp)
                                                    .size(20.dp),
                                                strokeWidth = 2.dp
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (showDiscPicker) {
                Button(onClick = onConfirmDiscSelection) {
                    Text("Importar Seleção")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Fechar") }
        }
    )
}

@Composable
fun CommentsImporterDialog(
    state: CommentsDialogState,
    onUrlChanged: (String) -> Unit,
    onSearch: () -> Unit,
    onSelectCandidate: (TracklistCandidate) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("💬 Importar dos Comentários") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
            ) {
                OutlinedTextField(
                    value = state.youtubeUrlInput,
                    onValueChange = onUrlChanged,
                    label = { Text("URL do YouTube") },
                    placeholder = { Text("https://youtu.be/...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = onSearch,
                    enabled = !state.isLoading,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (state.isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Lendo top comentários...")
                    } else {
                        Text("Buscar comentários c/ tracklist")
                    }
                }

                state.errorMessage?.let { err ->
                    TuneVaultStatusBanner(message = err, tone = BannerTone.ERROR)
                }

                if (state.hasSearched && state.candidates.isEmpty() && !state.isLoading && state.errorMessage == null) {
                    Text(
                        text = "Nenhum comentário com 2 ou mais timestamps em ordem crescente foi encontrado.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (state.candidates.isNotEmpty()) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 220.dp),
                        verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
                    ) {
                        items(state.candidates) { candidate ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onSelectCandidate(candidate) }
                            ) {
                                Column(
                                    modifier = Modifier.padding(TuneVaultSpacing.Medium),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = candidate.providerLabel,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                                    )
                                    val previewLines = candidate.segments.take(3).joinToString("\n") {
                                        "${TimeFormatters.formatDisplay(it.startMs)}  ${it.title}"
                                    }
                                    Text(
                                        text = previewLines,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Fechar") }
        }
    )
}

@Composable
fun PasteTracklistDialog(
    state: PasteTracklistDialogState,
    onTextChanged: (String) -> Unit,
    onPasteFromClipboard: () -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Colar Texto com Minutagens") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)) {
                Text(
                    text = "Cole de sites externos (Wikipedia, Discogs, Setlist.fm ou descrição). Formatos aceitos: 00:00 Faixa, 1:02:15 - Faixa, [03:45] Faixa.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = state.rawText,
                    onValueChange = onTextChanged,
                    placeholder = { Text("00:00 Speak to Me\n01:08 Breathe\n03:57 On the Run") },
                    minLines = 5,
                    maxLines = 10,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    onClick = onPasteFromClipboard,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Outlined.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Colar da área de transferência")
                }
                state.errorMessage?.let { err ->
                    TuneVaultStatusBanner(message = err, tone = BannerTone.ERROR)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = !state.isLoading
            ) {
                Text("Importar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        }
    )
}

@Composable
fun DescriptionCandidatesDialog(
    state: DescriptionCandidatesDialogState,
    onSelect: (TracklistCandidate) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Escolha a Fonte do YouTube") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)) {
                state.candidates.forEach { candidate ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelect(candidate) }
                    ) {
                        Column(modifier = Modifier.padding(TuneVaultSpacing.Medium)) {
                            Text(
                                text = candidate.providerLabel,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                            )
                            Text(
                                text = candidate.segments.take(3).joinToString(" • ") { it.title },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Fechar") }
        }
    )
}

@Composable
fun SegmentEditorDialog(
    state: SegmentEditorDialogState,
    onChanged: (title: String, startText: String, endText: String) -> Unit,
    onCascadeChanged: (Boolean) -> Unit = {},
    onUseCursorForStart: () -> Unit = {},
    onUseCursorForEnd: () -> Unit = {},
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val showNeighborContext = state.isEditing || state.audioDurationMs > 0L

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (state.isEditing) "Editar Faixa / Tópico" else "Nova Faixa / Tópico") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
            ) {
                OutlinedTextField(
                    value = state.title,
                    onValueChange = { onChanged(it, state.startText, state.endText) },
                    label = { Text("Título") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedTextField(
                        value = state.startText,
                        onValueChange = { onChanged(state.title, it, state.endText) },
                        label = { Text("Início (HH:MM:SS.d)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        FilterChip(
                            selected = false,
                            onClick = onUseCursorForStart,
                            label = { Text("📍 Usar cursor") }
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedTextField(
                        value = state.endText,
                        onValueChange = { onChanged(state.title, state.startText, it) },
                        label = { Text("Fim (HH:MM:SS.d)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        FilterChip(
                            selected = false,
                            onClick = onUseCursorForEnd,
                            label = { Text("📍 Usar cursor") }
                        )
                    }
                }

                if (showNeighborContext) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            if (state.isEditing) {
                                val prevLabel = state.prevSegmentEndMs?.let(TimeFormatters::formatPrecise) ?: "Início (00:00:00.0)"
                                val nextLabel = state.nextSegmentStartMs?.let(TimeFormatters::formatPrecise) ?: "Fim do áudio"
                                Text(
                                    text = "Faixa anterior termina: $prevLabel",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "Próxima faixa inicia: $nextLabel",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (state.audioDurationMs > 0L) {
                                Text(
                                    text = "Duração do áudio: ${TimeFormatters.formatPrecise(state.audioDurationMs)}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                if (state.isEditing) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onCascadeChanged(!state.cascadeFollowing) },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Propagar fim para faixas seguintes",
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold)
                            )
                            Text(
                                text = if (state.cascadeFollowing) {
                                    "Desloca as faixas seguintes pelo mesmo ajuste do fim."
                                } else {
                                    "Ajusta a fronteira vizinha se avançar; mantém hiato ao encurtar."
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = state.cascadeFollowing,
                            onCheckedChange = onCascadeChanged
                        )
                    }
                }

                state.validationError?.let { err ->
                    TuneVaultStatusBanner(message = err, tone = BannerTone.ERROR)
                }
            }
        },
        confirmButton = {
            Button(onClick = onConfirm) { Text("Salvar") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        }
    )
}

@Composable
fun DraftMetadataDialog(
    state: DraftMetadataDialogState,
    onChanged: (albumTitle: String, artistName: String, coverArtPath: String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Metadados do Projeto") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)) {
                OutlinedTextField(
                    value = state.albumTitle,
                    onValueChange = { onChanged(it, state.artistName, state.coverArtPath) },
                    label = { Text("Álbum / Projeto") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = state.artistName,
                    onValueChange = { onChanged(state.albumTitle, it, state.coverArtPath) },
                    label = { Text("Artista") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = state.coverArtPath,
                    onValueChange = { onChanged(state.albumTitle, state.artistName, it) },
                    label = { Text("Capa (URL ou caminho local)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = onConfirm) { Text("Salvar") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        }
    )
}

@Composable
fun SliceExportDialog(
    state: SliceExportDialogState,
    trackCount: Int,
    folders: List<String>,
    playlists: List<Playlist>,
    isLinkedLibraryItem: Boolean,
    folderManagement: FolderManagementUiState = FolderManagementUiState(),
    stagedFolders: Set<String> = emptySet(),
    suggestedFolderPath: String? = null,
    canManageFolders: Boolean = true,
    onUpdate: (
        targetRelativePath: String?,
        createPlaylist: Boolean?,
        playlistName: String?,
        existingPlaylistId: Long?,
        clearExistingPlaylist: Boolean,
        outputFormat: AudioFormat?,
        clearOutputFormat: Boolean,
        deleteSourceAfterSlice: Boolean?
    ) -> Unit,
    onCreateSubfolder: (String) -> Unit,
    onApplySuggestedFolder: (String) -> Unit = onCreateSubfolder,
    onRenameFolder: (oldRelativePath: String, newFolderName: String) -> Unit = { _, _ -> },
    onRequestDeleteFolder: (relativePath: String) -> Unit = {},
    onConfirmDeleteFolder: (relativePath: String, moveContentsToParent: Boolean) -> Unit = { _, _ -> },
    onDismissDeleteFolderPrompt: () -> Unit = {},
    onClearFolderError: () -> Unit = {},
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    var showFolderBrowser by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.ContentCut, contentDescription = null) },
        title = { Text("Fatiar em $trackCount Arquivos") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Medium)
            ) {
                FolderSelectionField(
                    selectedRelativePath = state.targetRelativePath,
                    label = "Pasta de destino (SAF)",
                    enabled = !folderManagement.isBusy,
                    suggestedPath = if (canManageFolders) suggestedFolderPath else null,
                    isApplyingSuggestion = state.isCreatingSubfolder,
                    onOpenBrowser = { showFolderBrowser = true },
                    onApplySuggestedPath = onApplySuggestedFolder
                )

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Formato de saída",
                        style = MaterialTheme.typography.labelLarge
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = state.outputFormat == null,
                            onClick = { onUpdate(null, null, null, null, false, null, true, null) },
                            label = { Text("Sem perda (Copy)") }
                        )
                        AudioFormat.explicitFormats.forEach { fmt ->
                            FilterChip(
                                selected = state.outputFormat == fmt,
                                onClick = { onUpdate(null, null, null, null, false, fmt, false, null) },
                                label = { Text(fmt.label) }
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Criar nova playlist com o álbum",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = state.createPlaylist && state.existingPlaylistId == null,
                            onCheckedChange = { checked ->
                                onUpdate(null, checked, null, null, true, null, false, null)
                            }
                        )
                    }
                    if (state.createPlaylist && state.existingPlaylistId == null) {
                        OutlinedTextField(
                            value = state.playlistName,
                            onValueChange = {
                                onUpdate(null, null, it, null, false, null, false, null)
                            },
                            label = { Text("Nome da playlist") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (playlists.isNotEmpty()) {
                        Text(
                            text = "Ou adicionar a uma playlist existente:",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            playlists.forEach { pl ->
                                val selected = state.existingPlaylistId == pl.id
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        if (selected) {
                                            onUpdate(null, null, null, null, true, null, false, null)
                                        } else {
                                            onUpdate(null, false, null, pl.id, false, null, false, null)
                                        }
                                    },
                                    label = { Text(pl.name) }
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            onUpdate(null, null, null, null, false, null, false, !state.deleteSourceAfterSlice)
                        },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = state.deleteSourceAfterSlice,
                        onCheckedChange = { checked ->
                            onUpdate(null, null, null, null, false, null, false, checked)
                        }
                    )
                    Text(
                        text = if (isLinkedLibraryItem) {
                            "Excluir também o arquivo original da biblioteca ao concluir"
                        } else {
                            "Excluir o áudio bruto temporário ao concluir"
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = onConfirm) {
                Icon(Icons.Outlined.ContentCut, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Iniciar Fatiamento")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        }
    )

    if (showFolderBrowser) {
        FolderBrowserDialog(
            initialSelectedPath = state.targetRelativePath,
            availableFolders = folders,
            managementState = folderManagement,
            stagedFolders = stagedFolders,
            suggestedPath = if (canManageFolders) suggestedFolderPath else null,
            canManageFolders = canManageFolders,
            onCreateSubfolder = onCreateSubfolder,
            onRenameFolder = onRenameFolder,
            onRequestDeleteFolder = onRequestDeleteFolder,
            onConfirmDeleteFolder = onConfirmDeleteFolder,
            onDismissDeleteFolderPrompt = onDismissDeleteFolderPrompt,
            onClearError = onClearFolderError,
            onApplySuggestedPath = onApplySuggestedFolder,
            onConfirmSelection = { path ->
                onUpdate(path, null, null, null, false, null, false, null)
                showFolderBrowser = false
            },
            onDismiss = {
                onClearFolderError()
                showFolderBrowser = false
            }
        )
    }
}

@Composable
fun LibraryMediaPickerDialog(
    state: LibraryMediaPickerDialogState,
    libraryMedia: List<MediaItem>,
    onQueryChanged: (String) -> Unit,
    onSelectMedia: (MediaItem) -> Unit,
    onDismiss: () -> Unit
) {
    val filtered = remember(libraryMedia, state.searchQuery) {
        val q = state.searchQuery.trim()
        if (q.isEmpty()) {
            libraryMedia
        } else {
            libraryMedia.filter {
                it.title.contains(q, ignoreCase = true) ||
                    (it.artist?.contains(q, ignoreCase = true) == true) ||
                    (it.album?.contains(q, ignoreCase = true) == true)
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.LibraryMusic, contentDescription = null) },
        title = { Text("Abrir Mídia da Biblioteca") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
            ) {
                OutlinedTextField(
                    value = state.searchQuery,
                    onValueChange = onQueryChanged,
                    placeholder = { Text("Buscar áudio ou vídeo offline...") },
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    modifier = Modifier.fillMaxWidth()
                )
                if (filtered.isEmpty()) {
                    Text(
                        text = "Nenhuma mídia offline encontrada.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = TuneVaultSpacing.Medium)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(filtered, key = { it.id }) { item ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onSelectMedia(item) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(TuneVaultSpacing.Small),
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
                                        val sub = buildList {
                                            item.artist?.takeIf { it.isNotBlank() }?.let(::add)
                                            if (item.durationMs > 0L) add(TimeFormatters.formatDisplay(item.durationMs))
                                            if (item.chapterCount > 0) add("📑 ${item.chapterCount}")
                                        }.joinToString(" • ")
                                        if (sub.isNotEmpty()) {
                                            Text(
                                                text = sub,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Fechar") }
        }
    )
}

@Composable
fun StudioEmptyTracklistCard(
    onImportDescription: () -> Unit,
    onOpenMusicBrainz: () -> Unit,
    onAddManualSegment: () -> Unit
) {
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
                imageVector = Icons.Outlined.ContentCut,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(36.dp)
            )
            Text(
                text = "Nenhuma faixa na timeline",
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = "Importe de uma das 4 fontes acima (YT Descrição, Comentários, MusicBrainz ou Colar Texto) ou adicione faixas manualmente.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)) {
                OutlinedButton(onClick = onImportDescription) {
                    Text("YT Descrição")
                }
                OutlinedButton(onClick = onOpenMusicBrainz) {
                    Text("MusicBrainz")
                }
                Button(onClick = onAddManualSegment) {
                    Text("+ Faixa")
                }
            }
        }
    }
}
