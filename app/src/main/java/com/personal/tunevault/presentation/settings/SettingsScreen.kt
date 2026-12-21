package com.personal.tunevault.presentation.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.rounded.DriveFolderUpload
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personal.tunevault.BuildConfig
import com.personal.tunevault.core.designsystem.BannerTone
import com.personal.tunevault.core.designsystem.TuneVaultBadgePill
import com.personal.tunevault.core.designsystem.TuneVaultSectionCard
import com.personal.tunevault.core.designsystem.TuneVaultSpacing
import com.personal.tunevault.core.designsystem.TuneVaultStatusBanner
import com.personal.tunevault.core.designsystem.rememberAdaptivePaneTier
import com.personal.tunevault.domain.model.AudioFormat
import com.personal.tunevault.domain.model.MonitoredRoot
import com.personal.tunevault.domain.model.ReconciliationReport
import com.personal.tunevault.domain.model.VideoQuality
import com.personal.tunevault.presentation.common.StorageUriFormatter
import java.util.Locale

@Composable
fun SettingsRoute(
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    val primaryFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        viewModel.onPrimaryRootPicked(uri?.toString())
    }

    val extraFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        viewModel.onExtraRootPicked(uri?.toString())
    }

    SettingsScreen(
        uiState = uiState,
        onChangePrimaryRoot = { primaryFolderLauncher.launch(null) },
        onAddExtraRoot = { extraFolderLauncher.launch(null) },
        onPromoteToPrimaryRoot = viewModel::onPromoteToPrimaryRoot,
        onRemoveMonitoredRoot = viewModel::onRemoveMonitoredRoot,
        onScanAndReconcile = viewModel::onScanAndReconcile,
        onSelectDefaultVideoQuality = viewModel::onSelectDefaultVideoQuality,
        onSelectDefaultAudioFormat = viewModel::onSelectDefaultAudioFormat,
        onUpdateExtractor = viewModel::onUpdateExtractor,
        onDismissStorageError = viewModel::onDismissStorageError,
        onDismissStorageInfo = viewModel::onDismissStorageInfo,
        onDismissScanError = viewModel::onDismissScanError,
        onDismissExtractorFeedback = viewModel::onDismissExtractorFeedback
    )
}

@Composable
fun SettingsScreen(
    uiState: SettingsUiState,
    onChangePrimaryRoot: () -> Unit,
    onAddExtraRoot: () -> Unit,
    onPromoteToPrimaryRoot: (Long) -> Unit,
    onRemoveMonitoredRoot: (Long) -> Unit,
    onScanAndReconcile: () -> Unit,
    onSelectDefaultVideoQuality: (VideoQuality) -> Unit,
    onSelectDefaultAudioFormat: (AudioFormat) -> Unit,
    onUpdateExtractor: () -> Unit,
    onDismissStorageError: () -> Unit,
    onDismissStorageInfo: () -> Unit,
    onDismissScanError: () -> Unit,
    onDismissExtractorFeedback: () -> Unit,
    modifier: Modifier = Modifier,
    supportsTwoPane: Boolean = rememberAdaptivePaneTier().supportsTwoPane
) {
    var rootPendingRemoval by remember { mutableStateOf<MonitoredRoot?>(null) }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 1120.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = TuneVaultSpacing.Large, vertical = TuneVaultSpacing.Large)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Large)
        ) {
            SettingsHeader()

            if (supportsTwoPane) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Large),
                    verticalAlignment = Alignment.Top
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Large)
                    ) {
                        StorageSectionCard(
                            uiState = uiState,
                            onChangePrimaryRoot = onChangePrimaryRoot,
                            onAddExtraRoot = onAddExtraRoot,
                            onPromoteToPrimaryRoot = onPromoteToPrimaryRoot,
                            onRequestRemoveRoot = { rootPendingRemoval = it },
                            onDismissError = onDismissStorageError,
                            onDismissInfo = onDismissStorageInfo
                        )
                        ReconciliationSectionCard(
                            uiState = uiState,
                            onScanAndReconcile = onScanAndReconcile,
                            onDismissError = onDismissScanError
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Large)
                    ) {
                        DefaultQualitySectionCard(
                            defaultVideoQuality = uiState.defaultVideoQuality,
                            defaultAudioFormat = uiState.defaultAudioFormat,
                            onSelectVideoQuality = onSelectDefaultVideoQuality,
                            onSelectAudioFormat = onSelectDefaultAudioFormat
                        )
                        ExtractorUpdateSectionCard(
                            uiState = uiState,
                            onUpdateExtractor = onUpdateExtractor,
                            onDismissFeedback = onDismissExtractorFeedback
                        )
                        AboutSectionCard()
                    }
                }
            } else {
                StorageSectionCard(
                    uiState = uiState,
                    onChangePrimaryRoot = onChangePrimaryRoot,
                    onAddExtraRoot = onAddExtraRoot,
                    onPromoteToPrimaryRoot = onPromoteToPrimaryRoot,
                    onRequestRemoveRoot = { rootPendingRemoval = it },
                    onDismissError = onDismissStorageError,
                    onDismissInfo = onDismissStorageInfo
                )
                ReconciliationSectionCard(
                    uiState = uiState,
                    onScanAndReconcile = onScanAndReconcile,
                    onDismissError = onDismissScanError
                )
                DefaultQualitySectionCard(
                    defaultVideoQuality = uiState.defaultVideoQuality,
                    defaultAudioFormat = uiState.defaultAudioFormat,
                    onSelectVideoQuality = onSelectDefaultVideoQuality,
                    onSelectAudioFormat = onSelectDefaultAudioFormat
                )
                ExtractorUpdateSectionCard(
                    uiState = uiState,
                    onUpdateExtractor = onUpdateExtractor,
                    onDismissFeedback = onDismissExtractorFeedback
                )
                AboutSectionCard()
            }

            Spacer(modifier = Modifier.height(TuneVaultSpacing.Small))
        }
    }

    val target = rootPendingRemoval
    if (target != null) {
        AlertDialog(
            onDismissRequest = { rootPendingRemoval = null },
            title = { Text("Remover pasta monitorada?") },
            text = {
                Text(
                    "A pasta \"${target.displayName}\" deixará de ser escaneada pelo TuneVault. Seus arquivos físicos continuarão intactos no aparelho."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onRemoveMonitoredRoot(target.id)
                        rootPendingRemoval = null
                    }
                ) {
                    Text("Remover")
                }
            },
            dismissButton = {
                TextButton(onClick = { rootPendingRemoval = null }) {
                    Text("Cancelar")
                }
            }
        )
    }
}

@Composable
private fun SettingsHeader() {
    Column(verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.ExtraSmall)) {
        Text(
            text = "Ajustes",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        Text(
            text = "Pastas públicas SAF, reconciliação Auto-Healing, qualidades padrão e manutenção do motor yt-dlp.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun StorageSectionCard(
    uiState: SettingsUiState,
    onChangePrimaryRoot: () -> Unit,
    onAddExtraRoot: () -> Unit,
    onPromoteToPrimaryRoot: (Long) -> Unit,
    onRequestRemoveRoot: (MonitoredRoot) -> Unit,
    onDismissError: () -> Unit,
    onDismissInfo: () -> Unit
) {
    TuneVaultSectionCard(
        title = "Armazenamento e Pastas (SAF)",
        subtitle = "Pastas públicas acessíveis no gerenciador de arquivos e via USB.",
        icon = Icons.Outlined.FolderOpen
    ) {
        if (!uiState.storageErrorMessage.isNullOrBlank()) {
            TuneVaultStatusBanner(
                message = uiState.storageErrorMessage,
                tone = BannerTone.ERROR,
                onDismiss = onDismissError
            )
        }
        if (!uiState.storageInfoMessage.isNullOrBlank()) {
            TuneVaultStatusBanner(
                message = uiState.storageInfoMessage,
                tone = BannerTone.SUCCESS,
                onDismiss = onDismissInfo
            )
        }

        val primary = uiState.primaryRoot
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(TuneVaultSpacing.Medium),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Medium)
            ) {
                Icon(
                    imageVector = Icons.Rounded.DriveFolderUpload,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
                    ) {
                        Text(
                            text = primary?.displayName ?: "Pasta raiz",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        TuneVaultBadgePill(text = "Principal", emphasized = true)
                    }
                    Text(
                        text = StorageUriFormatter.formatReadablePath(
                            primary?.treeUri ?: uiState.primaryRootUri
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = onChangePrimaryRoot,
                    enabled = !uiState.isUpdatingRoots
                ) {
                    Text("Trocar")
                }
            }
        }

        if (uiState.extraRoots.isNotEmpty()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Text(
                text = "Pastas monitoradas extras (${uiState.extraRoots.size})",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Column(verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)) {
                uiState.extraRoots.forEach { root ->
                    ExtraMonitoredRootRow(
                        root = root,
                        enabled = !uiState.isUpdatingRoots,
                        onPromote = { onPromoteToPrimaryRoot(root.id) },
                        onRemove = { onRequestRemoveRoot(root) }
                    )
                }
            }
        }

        FilledTonalButton(
            onClick = onAddExtraRoot,
            enabled = !uiState.isUpdatingRoots,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                imageVector = Icons.Outlined.Add,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(TuneVaultSpacing.Small))
            Text("Adicionar Pasta Monitorada")
        }
    }
}

@Composable
private fun ExtraMonitoredRootRow(
    root: MonitoredRoot,
    enabled: Boolean,
    onPromote: () -> Unit,
    onRemove: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = TuneVaultSpacing.Medium, top = 8.dp, bottom = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
        ) {
            Icon(
                imageVector = Icons.Outlined.Folder,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = root.displayName,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = StorageUriFormatter.formatReadablePath(root.treeUri),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onPromote, enabled = enabled) {
                Icon(
                    imageVector = Icons.Rounded.StarOutline,
                    contentDescription = "Tornar pasta principal"
                )
            }
            IconButton(onClick = onRemove, enabled = enabled) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = "Remover pasta monitorada",
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
private fun ReconciliationSectionCard(
    uiState: SettingsUiState,
    onScanAndReconcile: () -> Unit,
    onDismissError: () -> Unit
) {
    TuneVaultSectionCard(
        title = "Diagnóstico e Auto-Healing",
        subtitle = "Detecta arquivos novos, movidos ou renomeados fora do app preservando suas playlists.",
        icon = Icons.Outlined.Sync
    ) {
        Button(
            onClick = onScanAndReconcile,
            enabled = !uiState.isScanning,
            modifier = Modifier.fillMaxWidth()
        ) {
            if (uiState.isScanning) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary
                )
                Spacer(modifier = Modifier.width(TuneVaultSpacing.Small))
                Text("Escaneando pastas...")
            } else {
                Icon(
                    imageVector = Icons.Outlined.Sync,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(TuneVaultSpacing.Small))
                Text("Escanear e Reconciliar Agora")
            }
        }

        if (!uiState.scanErrorMessage.isNullOrBlank()) {
            TuneVaultStatusBanner(
                title = "Falha na reconciliação",
                message = uiState.scanErrorMessage,
                tone = BannerTone.ERROR,
                onDismiss = onDismissError
            )
        }

        val report = uiState.lastReconciliationReport
        if (report != null) {
            ReconciliationReportCard(report = report)
        }
    }
}

@Composable
private fun ReconciliationReportCard(report: ReconciliationReport) {
    val summary = "${report.newlyImportedCount} novos importados, " +
        "${report.healedCount} movidos e reconciliados nas playlists, " +
        "${report.missingCount} ausentes."
    val durationLabel = if (report.durationMs >= 1_000L) {
        String.format(Locale.US, "%.1f s", report.durationMs / 1000.0)
    } else {
        "${report.durationMs} ms"
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(TuneVaultSpacing.Medium),
            verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Medium)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Relatório da última varredura",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
            ) {
                MetricTile(
                    label = "Analisados",
                    value = report.scannedFilesCount.toString(),
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    label = "Inalterados",
                    value = report.unchangedCount.toString(),
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    label = "Tempo",
                    value = durationLabel,
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
            ) {
                MetricTile(
                    label = "Novos",
                    value = report.newlyImportedCount.toString(),
                    highlighted = report.newlyImportedCount > 0,
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    label = "Reconciliados",
                    value = report.healedCount.toString(),
                    highlighted = report.healedCount > 0,
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    label = "Ausentes",
                    value = report.missingCount.toString(),
                    isError = report.missingCount > 0,
                    modifier = Modifier.weight(1f)
                )
            }

            if (report.missingCount > 0) {
                TuneVaultStatusBanner(
                    message = "Alguns itens não foram encontrados nas pastas monitoradas. Eles seguem preservados nas playlists caso você os mova de volta.",
                    tone = BannerTone.INFO
                )
            }
        }
    }
}

@Composable
private fun MetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    isError: Boolean = false
) {
    val bg = when {
        isError -> MaterialTheme.colorScheme.errorContainer
        highlighted -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainer
    }
    val fg = when {
        isError -> MaterialTheme.colorScheme.onErrorContainer
        highlighted -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = bg
    ) {
        Column(
            modifier = Modifier.padding(horizontal = TuneVaultSpacing.Small, vertical = TuneVaultSpacing.Small),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = fg,
                maxLines = 1
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = fg.copy(alpha = 0.85f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DefaultQualitySectionCard(
    defaultVideoQuality: VideoQuality,
    defaultAudioFormat: AudioFormat,
    onSelectVideoQuality: (VideoQuality) -> Unit,
    onSelectAudioFormat: (AudioFormat) -> Unit
) {
    TuneVaultSectionCard(
        title = "Qualidades Padrão",
        subtitle = "Pré-selecionadas em novos downloads e no compartilhamento rápido do Firefox.",
        icon = Icons.Outlined.HighQuality
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)) {
            Text(
                text = "Resolução de vídeo",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small),
                verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.ExtraSmall)
            ) {
                VideoQuality.entries.forEach { quality ->
                    FilterChip(
                        selected = quality == defaultVideoQuality,
                        onClick = { onSelectVideoQuality(quality) },
                        label = { Text(quality.label) }
                    )
                }
            }
        }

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
                        selected = format == defaultAudioFormat,
                        onClick = { onSelectAudioFormat(format) },
                        label = { Text(format.label) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ExtractorUpdateSectionCard(
    uiState: SettingsUiState,
    onUpdateExtractor: () -> Unit,
    onDismissFeedback: () -> Unit
) {
    TuneVaultSectionCard(
        title = "Motor yt-dlp",
        subtitle = "Atualize o binário interno via Wi-Fi sem precisar recompilar o APK.",
        icon = Icons.Outlined.SystemUpdate
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Versão instalada",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            TuneVaultBadgePill(
                text = uiState.ytDlpVersion?.takeIf { it.isNotBlank() } ?: "Não verificada",
                emphasized = !uiState.ytDlpVersion.isNullOrBlank()
            )
        }

        FilledTonalButton(
            onClick = onUpdateExtractor,
            enabled = !uiState.isUpdatingExtractor,
            modifier = Modifier.fillMaxWidth()
        ) {
            if (uiState.isUpdatingExtractor) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp
                )
                Spacer(modifier = Modifier.width(TuneVaultSpacing.Small))
                Text("Verificando atualização...")
            } else {
                Icon(
                    imageVector = Icons.Outlined.SystemUpdate,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(TuneVaultSpacing.Small))
                Text("Atualizar yt-dlp")
            }
        }

        val status = uiState.extractorUpdateStatus
        if (status != null) {
            TuneVaultStatusBanner(
                title = if (status.updated) "Motor atualizado" else "Tudo em dia",
                message = status.message,
                tone = if (status.updated) BannerTone.SUCCESS else BannerTone.INFO,
                onDismiss = onDismissFeedback
            )
        }

        if (!uiState.extractorErrorMessage.isNullOrBlank()) {
            TuneVaultStatusBanner(
                title = "Falha ao atualizar yt-dlp",
                message = uiState.extractorErrorMessage,
                tone = BannerTone.ERROR,
                onDismiss = onDismissFeedback
            )
        }
    }
}

@Composable
private fun AboutSectionCard() {
    TuneVaultSectionCard(
        title = "Sobre o TuneVault",
        icon = Icons.Outlined.Info
    ) {
        InfoKeyValueRow(label = "Versão do app", value = BuildConfig.VERSION_NAME)
        InfoKeyValueRow(label = "Arquitetura nativa", value = "arm64-v8a (16 KB)")
        InfoKeyValueRow(label = "Compatibilidade", value = "Android 10–16 (API 29–36)")
    }
}

@Composable
private fun InfoKeyValueRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
