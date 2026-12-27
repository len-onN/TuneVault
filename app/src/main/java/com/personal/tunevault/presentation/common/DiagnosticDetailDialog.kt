package com.personal.tunevault.presentation.common

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.personal.tunevault.BuildConfig
import com.personal.tunevault.core.designsystem.TuneVaultBadgePill
import com.personal.tunevault.core.designsystem.TuneVaultSpacing
import com.personal.tunevault.domain.model.DiagnosticCategory
import com.personal.tunevault.domain.model.DiagnosticLogEntry
import com.personal.tunevault.domain.model.DiagnosticSeverity
import com.personal.tunevault.domain.util.DiagnosticReportFormatter
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val LOCAL_DIAGNOSTIC_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss", Locale.ROOT)

fun DiagnosticCategory.displayLabel(): String = when (this) {
    DiagnosticCategory.INSPECT_VIDEO -> "Inspeção Vídeo"
    DiagnosticCategory.INSPECT_PLAYLIST -> "Inspeção Playlist"
    DiagnosticCategory.DOWNLOAD_EXTRACTOR -> "YouTube / Download"
    DiagnosticCategory.FFMPEG_PROCESSING -> "FFmpeg / Estúdio"
    DiagnosticCategory.SAF_STORAGE -> "Armazenamento SAF"
    DiagnosticCategory.LIBRARY_SCAN -> "Varredura SAF"
    DiagnosticCategory.MUSICBRAINZ -> "MusicBrainz"
}

fun DiagnosticSeverity.displayLabel(): String = when (this) {
    DiagnosticSeverity.WARNING -> "Aviso"
    DiagnosticSeverity.ERROR -> "Erro"
}

fun formatDiagnosticLocalTimestamp(epochMs: Long): String = runCatching {
    LOCAL_DIAGNOSTIC_FORMATTER.format(
        Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault())
    )
}.getOrElse { DiagnosticReportFormatter.formatUtcTimestamp(epochMs) }

fun copyDiagnosticTextToClipboard(
    context: Context,
    label: String,
    text: String
): Boolean {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        ?: return false
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
    return true
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DiagnosticDetailDialog(
    entry: DiagnosticLogEntry,
    onDismiss: () -> Unit,
    onCopied: () -> Unit = {},
    relatedEntries: List<DiagnosticLogEntry> = emptyList(),
    onSelectEntry: ((DiagnosticLogEntry) -> Unit)? = null
) {
    val context = LocalContext.current
    val titleText = entry.contextTitle?.takeIf { it.isNotBlank() } ?: entry.operation

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Outlined.BugReport,
                contentDescription = null,
                tint = if (entry.severity == DiagnosticSeverity.ERROR) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.tertiary
                }
            )
        },
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = titleText,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (!entry.contextTitle.isNullOrBlank()) {
                    Text(
                        text = entry.operation,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
            ) {
                if (relatedEntries.size > 1 && onSelectEntry != null) {
                    Text(
                        text = "Falhas relacionadas (${relatedEntries.size})",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.ExtraSmall)
                    ) {
                        relatedEntries.forEachIndexed { index, candidate ->
                            val chipLabel = candidate.contextTitle
                                ?.takeIf { it.isNotBlank() }
                                ?: "Evento ${index + 1}"
                            FilterChip(
                                selected = candidate == entry || (candidate.id > 0L && candidate.id == entry.id),
                                onClick = { onSelectEntry(candidate) },
                                label = {
                                    Text(
                                        text = chipLabel,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            )
                        }
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.ExtraSmall),
                    verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.ExtraSmall)
                ) {
                    TuneVaultBadgePill(
                        text = entry.category.displayLabel(),
                        emphasized = true
                    )
                    TuneVaultBadgePill(
                        text = entry.severity.displayLabel(),
                        emphasized = entry.severity == DiagnosticSeverity.ERROR
                    )
                    TuneVaultBadgePill(text = formatDiagnosticLocalTimestamp(entry.timestampEpochMs))
                    entry.extractorVersion?.takeIf { it.isNotBlank() }?.let { version ->
                        TuneVaultBadgePill(text = "yt-dlp $version")
                    }
                }

                entry.stageOrAttempt?.takeIf { it.isNotBlank() }?.let { stage ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "Estágios / tentativa",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            SelectionContainer {
                                Text(
                                    text = stage,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                        }
                    }
                }

                entry.targetUrlOrPath?.takeIf { it.isNotBlank() }?.let { target ->
                    SelectionContainer {
                        Text(
                            text = "Alvo: $target",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                SelectionContainer {
                    Text(
                        text = entry.summaryMessage,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Text(
                    text = "Saída técnica completa",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 96.dp, max = 260.dp)
                ) {
                    val vScroll = rememberScrollState()
                    val hScroll = rememberScrollState()
                    SelectionContainer {
                        Text(
                            text = entry.technicalDetails.ifBlank { entry.summaryMessage },
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = FontFamily.Monospace
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(vScroll)
                                .horizontalScroll(hScroll)
                                .padding(TuneVaultSpacing.Small + 2.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            FilledTonalButton(
                onClick = {
                    val report = DiagnosticReportFormatter.formatEntry(
                        entry = entry,
                        appVersion = entry.appVersion.ifBlank { BuildConfig.VERSION_NAME },
                        sdkInt = Build.VERSION.SDK_INT,
                        extractorVersion = entry.extractorVersion,
                        timestampFormatter = ::formatDiagnosticLocalTimestamp
                    )
                    if (copyDiagnosticTextToClipboard(context, "TuneVault Diagnóstico", report)) {
                        onCopied()
                    }
                }
            ) {
                Icon(
                    imageVector = Icons.Outlined.ContentCopy,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Copiar diagnóstico")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Fechar")
            }
        }
    )
}
