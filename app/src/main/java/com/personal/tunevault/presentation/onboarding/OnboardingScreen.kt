package com.personal.tunevault.presentation.onboarding

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personal.tunevault.core.designsystem.BannerTone
import com.personal.tunevault.core.designsystem.TuneVaultBadgePill
import com.personal.tunevault.core.designsystem.TuneVaultSectionCard
import com.personal.tunevault.core.designsystem.TuneVaultSpacing
import com.personal.tunevault.core.designsystem.TuneVaultStatusBanner
import com.personal.tunevault.core.designsystem.rememberAdaptivePaneTier
import com.personal.tunevault.presentation.common.StorageUriFormatter

@Composable
fun OnboardingRoute(
    onCompleted: () -> Unit,
    viewModel: OnboardingViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val requiresRuntimeNotification = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    LaunchedEffect(requiresRuntimeNotification) {
        val granted = if (requiresRuntimeNotification) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        viewModel.syncNotificationEnvironment(
            requiresRuntimePermission = requiresRuntimeNotification,
            isGranted = granted
        )
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        viewModel.onFolderPicked(uri?.toString())
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.onNotificationPermissionResult(granted)
    }

    OnboardingScreen(
        uiState = uiState,
        onPickRootFolder = { folderPickerLauncher.launch(null) },
        onRequestNotificationPermission = {
            if (requiresRuntimeNotification) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        },
        onSkipNotifications = viewModel::onSkipNotifications,
        onComplete = { viewModel.onCompleteOnboarding(onCompleted) },
        onDismissError = viewModel::onDismissError
    )
}

@Composable
fun OnboardingScreen(
    uiState: OnboardingUiState,
    onPickRootFolder: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onSkipNotifications: () -> Unit,
    onComplete: () -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier,
    supportsTwoPane: Boolean = rememberAdaptivePaneTier().supportsTwoPane
) {
    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = TuneVaultSpacing.ExtraLarge, vertical = TuneVaultSpacing.Large),
            contentAlignment = Alignment.Center
        ) {
            if (supportsTwoPane) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = TuneVaultSpacing.MaxReadableWidth),
                    horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Huge),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OnboardingWelcomeHero(modifier = Modifier.weight(0.95f))
                    Column(
                        modifier = Modifier
                            .weight(1.05f)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Large)
                    ) {
                        OnboardingStepsContent(
                            uiState = uiState,
                            onPickRootFolder = onPickRootFolder,
                            onRequestNotificationPermission = onRequestNotificationPermission,
                            onSkipNotifications = onSkipNotifications,
                            onComplete = onComplete,
                            onDismissError = onDismissError
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 560.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Large)
                ) {
                    OnboardingWelcomeHero()
                    OnboardingStepsContent(
                        uiState = uiState,
                        onPickRootFolder = onPickRootFolder,
                        onRequestNotificationPermission = onRequestNotificationPermission,
                        onSkipNotifications = onSkipNotifications,
                        onComplete = onComplete,
                        onDismissError = onDismissError
                    )
                }
            }
        }
    }
}

@Composable
private fun OnboardingWelcomeHero(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Medium)
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.primaryContainer
        ) {
            Icon(
                imageVector = Icons.Rounded.GraphicEq,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier
                    .padding(TuneVaultSpacing.Large)
                    .size(36.dp)
            )
        }
        TuneVaultBadgePill(text = "Offline-First · Pastas Públicas SAF", emphasized = true)
        Text(
            text = "Bem-vindo ao TuneVault",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        Text(
            text = "Suas músicas, vídeos e álbuns fatiados ficam em uma pasta real do aparelho — acessíveis pelo gerenciador de arquivos e por cabo USB, com playlists protegidas por Auto-Healing.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun OnboardingStepsContent(
    uiState: OnboardingUiState,
    onPickRootFolder: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onSkipNotifications: () -> Unit,
    onComplete: () -> Unit,
    onDismissError: () -> Unit
) {
    if (!uiState.errorMessage.isNullOrBlank()) {
        TuneVaultStatusBanner(
            message = uiState.errorMessage,
            tone = BannerTone.ERROR,
            title = "Não foi possível concluir a etapa",
            onDismiss = onDismissError
        )
    }

    // Step 1: Public SAF root directory (RN-D01).
    TuneVaultSectionCard(
        title = "1. Pasta Raiz da Biblioteca",
        subtitle = "Recomendado: crie ou escolha Music/TuneVault.",
        icon = Icons.Outlined.FolderOpen
    ) {
        if (uiState.hasValidRoot) {
            TuneVaultStatusBanner(
                title = uiState.selectedRootName ?: "Pasta configurada",
                message = StorageUriFormatter.formatReadablePath(uiState.selectedRootUri),
                tone = BannerTone.SUCCESS
            )
            OutlinedButton(
                onClick = onPickRootFolder,
                enabled = !uiState.isPersistingRoot && !uiState.isFinishing,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Trocar Pasta Raiz")
            }
        } else {
            Text(
                text = "Seus arquivos nunca ficam presos em Android/data. Você pode mover ou renomear tudo quando quiser sem quebrar playlists.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FilledTonalButton(
                onClick = onPickRootFolder,
                enabled = !uiState.isPersistingRoot,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (uiState.isPersistingRoot) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(TuneVaultSpacing.Small))
                    Text("Salvando permissão...")
                } else {
                    Icon(
                        imageVector = Icons.Outlined.FolderOpen,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(TuneVaultSpacing.Small))
                    Text("Escolher Pasta Pública")
                }
            }
        }
    }

    // Step 2: Android 13+ POST_NOTIFICATIONS runtime permission.
    TuneVaultSectionCard(
        title = "2. Notificações (Opcional)",
        subtitle = if (uiState.requiresNotificationPermission) {
            "Recomendado no Android 13+ para acompanhar downloads, fatiamentos e controles do player."
        } else {
            "Notificações de mídia e progresso já ficam habilitadas nesta versão do Android."
        },
        icon = Icons.Outlined.NotificationsActive
    ) {
        when {
            uiState.notificationPermissionGranted || !uiState.requiresNotificationPermission -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "Notificações permitidas",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
            uiState.notificationPermissionSkipped -> {
                Column(verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)) {
                    TuneVaultStatusBanner(
                        message = "Você pode ativar notificações depois nas configurações do sistema.",
                        tone = BannerTone.INFO
                    )
                    OutlinedButton(
                        onClick = onRequestNotificationPermission,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Permitir Notificações")
                    }
                }
            }
            else -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalButton(
                        onClick = onRequestNotificationPermission,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Permitir")
                    }
                    TextButton(onClick = onSkipNotifications) {
                        Text("Agora não")
                    }
                }
            }
        }
    }

    Button(
        onClick = onComplete,
        enabled = uiState.canFinish,
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp),
        shape = RoundedCornerShape(14.dp)
    ) {
        if (uiState.isFinishing) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.onPrimary
            )
            Spacer(modifier = Modifier.width(TuneVaultSpacing.Small))
            Text("Preparando biblioteca...")
        } else {
            Text("Concluir e Abrir TuneVault")
        }
    }
}
