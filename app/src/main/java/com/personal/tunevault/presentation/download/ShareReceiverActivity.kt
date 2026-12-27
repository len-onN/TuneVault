package com.personal.tunevault.presentation.download

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personal.tunevault.MainActivity
import com.personal.tunevault.core.designsystem.BannerTone
import com.personal.tunevault.core.designsystem.TuneVaultSpacing
import com.personal.tunevault.core.designsystem.TuneVaultStatusBanner
import com.personal.tunevault.core.designsystem.TuneVaultTheme
import dagger.hilt.android.AndroidEntryPoint

/**
 * Translucent overlay Activity receiving `Intent.ACTION_SEND` (`text/plain`) directly from Firefox
 * or other browsers/apps (RN-A01, ADR-03 item 0).
 *
 * Sanitizes mixed payloads via `YoutubeUrlSanitizer`, presents [DownloadConfigSheetContent] inside
 * a `ModalBottomSheet` floating over the caller app, and finishes immediately after queuing so the
 * user stays on their open Firefox tab.
 */
@AndroidEntryPoint
class ShareReceiverActivity : ComponentActivity() {

    private val viewModel: ShareReceiverViewModel by viewModels()

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        if (savedInstanceState == null) {
            viewModel.handleSharedText(extractSharedPayload(intent))
        }

        setContent {
            TuneVaultTheme {
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()
                val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

                LaunchedEffect(viewModel) {
                    viewModel.events.collect { event ->
                        when (event) {
                            is ShareReceiverEvent.QueuedAndClose -> {
                                Toast.makeText(
                                    this@ShareReceiverActivity,
                                    event.message,
                                    Toast.LENGTH_SHORT
                                ).show()
                                finish()
                            }
                        }
                    }
                }

                ModalBottomSheet(
                    onDismissRequest = {
                        viewModel.onDismiss()
                        finish()
                    },
                    sheetState = sheetState
                ) {
                    val invalidMessage = uiState.invalidUrlMessage
                    if (!invalidMessage.isNullOrBlank()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(TuneVaultSpacing.Large),
                            verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Medium)
                        ) {
                            Text(
                                text = "Link não reconhecido",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            TuneVaultStatusBanner(
                                message = invalidMessage,
                                tone = BannerTone.ERROR
                            )
                            Button(
                                onClick = { finish() },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Voltar ao navegador")
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                    } else {
                        DownloadConfigSheetContent(
                            state = uiState.configState,
                            headerLabel = "Salvar com TuneVault",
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
                            onOpenSettingsForStorage = {
                                viewModel.onDismiss()
                                val launchIntent = Intent(
                                    this@ShareReceiverActivity,
                                    MainActivity::class.java
                                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                                startActivity(launchIntent)
                                finish()
                            },
                            onDismiss = {
                                viewModel.onDismiss()
                                finish()
                            }
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        viewModel.handleSharedText(extractSharedPayload(intent))
    }

    private fun extractSharedPayload(incoming: Intent?): String? {
        if (incoming?.action != Intent.ACTION_SEND) return null
        val text = incoming.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() }
        val subject = incoming.getStringExtra(Intent.EXTRA_SUBJECT)?.takeIf { it.isNotBlank() }
        return listOfNotNull(text, subject)
            .joinToString(separator = "\n")
            .takeIf { it.isNotBlank() }
    }
}
