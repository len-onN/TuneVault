package com.personal.tunevault.presentation.download

import com.personal.tunevault.domain.model.AudioFormat
import com.personal.tunevault.domain.model.DiagnosticLogEntry
import com.personal.tunevault.domain.model.DownloadMode
import com.personal.tunevault.domain.model.DownloadStatus
import com.personal.tunevault.domain.model.DownloadTask
import com.personal.tunevault.domain.model.Playlist
import com.personal.tunevault.domain.model.PlaylistInfo
import com.personal.tunevault.domain.model.VideoInfo
import com.personal.tunevault.domain.model.VideoQuality
import com.personal.tunevault.domain.usecase.download.EnqueuePlaylistBatchResult
import com.personal.tunevault.domain.util.FolderPathUtils
import com.personal.tunevault.domain.util.SanitizedYoutubeTarget
import com.personal.tunevault.presentation.common.FolderManagementUiState

enum class TargetInspectionScope {
    SINGLE_VIDEO,
    PLAYLIST
}

sealed interface EnqueueActionResult {
    data class Single(val task: DownloadTask) : EnqueueActionResult
    data class Batch(val result: EnqueuePlaylistBatchResult) : EnqueueActionResult
}

sealed interface DownloadQueueItem {
    val itemKey: String

    data class SingleTask(val task: DownloadTask) : DownloadQueueItem {
        override val itemKey: String = "task_${task.id}"
    }

    data class BatchGroup(
        val batchId: String,
        val batchTitle: String,
        val tasks: List<DownloadTask>
    ) : DownloadQueueItem {
        override val itemKey: String = "batch_$batchId"

        val totalCount: Int
            get() = tasks.size

        val completedCount: Int
            get() = tasks.count { it.status == DownloadStatus.COMPLETED }

        val failedCount: Int
            get() = tasks.count { it.status == DownloadStatus.FAILED }

        val failedTasks: List<DownloadTask>
            get() = tasks.filter { it.status == DownloadStatus.FAILED }

        val aggregatedFailureSummary: String?
            get() {
                val failed = failedTasks
                if (failed.isEmpty()) return null
                val sampleReason = failed
                    .firstNotNullOfOrNull { it.errorMessage?.trim()?.takeIf(String::isNotEmpty) }
                return when {
                    failed.size == 1 && sampleReason != null -> sampleReason
                    failed.size == 1 -> "1 faixa falhou. Toque em \"Ver diagnóstico\" para detalhes."
                    sampleReason != null -> "${failed.size} faixas falharam: $sampleReason"
                    else -> "${failed.size} faixas falharam. Toque em \"Ver diagnóstico\" para detalhes."
                }
            }

        val cancelledCount: Int
            get() = tasks.count { it.status == DownloadStatus.CANCELLED }

        val cancelledTasks: List<DownloadTask>
            get() = tasks.filter { it.status == DownloadStatus.CANCELLED }

        val isAllCancelled: Boolean
            get() = tasks.isNotEmpty() && cancelledCount == totalCount

        val canEditCancelled: Boolean
            get() = cancelledCount > 0 && activeCount == 0

        val activeCount: Int
            get() = tasks.count { !it.isTerminal }

        val currentRunningTask: DownloadTask?
            get() = tasks.firstOrNull {
                it.status == DownloadStatus.DOWNLOADING ||
                    it.status == DownloadStatus.PROCESSING ||
                    it.status == DownloadStatus.FETCHING_INFO
            } ?: tasks.firstOrNull { it.status == DownloadStatus.QUEUED }

        val isTerminal: Boolean
            get() = tasks.all { it.isTerminal }

        val overallProgressFraction: Float
            get() {
                if (tasks.isEmpty()) return 0f
                val accumulated = tasks.sumOf { task ->
                    when (task.status) {
                        DownloadStatus.COMPLETED -> 100
                        DownloadStatus.DOWNLOADING -> task.progressPercent.coerceIn(0, 100)
                        DownloadStatus.PROCESSING -> 100
                        else -> 0
                    }
                }
                return (accumulated / (tasks.size * 100f)).coerceIn(0f, 1f)
            }

        val targetRelativePath: String
            get() = tasks.firstOrNull()?.targetRelativePath.orEmpty()

        val mode: DownloadMode
            get() = tasks.firstOrNull()?.mode ?: DownloadMode.SINGLE_AUDIO

        val requestedQuality: String?
            get() = tasks.firstOrNull()?.requestedQuality
    }
}

/**
 * Shared immutable state for [DownloadConfigSheetContent], used both by the main Download tab
 * and by the translucent `ShareReceiverActivity` overlay invoked from Firefox.
 */
data class DownloadConfigState(
    val rawInput: String = "",
    val canonicalUrl: String = "",
    val youtubeId: String = "",
    val isInspecting: Boolean = false,
    val isRefiningMetadata: Boolean = false,
    val videoInfo: VideoInfo? = null,
    val inspectError: String? = null,
    val detectedTarget: SanitizedYoutubeTarget? = null,
    val inspectionScope: TargetInspectionScope = TargetInspectionScope.SINGLE_VIDEO,
    val playlistUrl: String = "",
    val playlistId: String = "",
    val isInspectingPlaylist: Boolean = false,
    val playlistInfo: PlaylistInfo? = null,
    val playlistInspectError: String? = null,
    val selectedPlaylistEntryIds: Set<String> = emptySet(),
    val playlistAlbumTitleInput: String = "",
    val playlistArtistInput: String = "",
    val createLocalPlaylistForBatch: Boolean = true,
    val applyBatchNumberingAndMetadata: Boolean = true,
    val selectedMode: DownloadMode = DownloadMode.SINGLE_AUDIO,
    val selectedVideoQuality: VideoQuality = VideoQuality.P720,
    val selectedAudioFormat: AudioFormat = AudioFormat.AUTO,
    val selectedAudioTrackKeys: List<String> = emptyList(),
    val showAllAudioTracks: Boolean = false,
    val trimEnabled: Boolean = false,
    val trimStartText: String = "",
    val trimEndText: String = "",
    val trimError: String? = null,
    val primaryRootUri: String? = null,
    val availableFolders: List<String> = emptyList(),
    val stagedFolders: Set<String> = emptySet(),
    val selectedRelativePath: String = "",
    val availablePlaylists: List<Playlist> = emptyList(),
    val selectedPlaylistId: Long? = null,
    val isCreatingFolder: Boolean = false,
    val folderError: String? = null,
    val folderManagement: FolderManagementUiState = FolderManagementUiState(),
    val isCreatingPlaylist: Boolean = false,
    val playlistError: String? = null,
    val isEnqueuing: Boolean = false,
    val enqueueError: String? = null,
    val reconfiguringTaskIds: Set<String> = emptySet()
) {
    val isReconfiguring: Boolean
        get() = reconfiguringTaskIds.isNotEmpty()

    val isPlaylistMode: Boolean
        get() = inspectionScope == TargetInspectionScope.PLAYLIST

    val isVideoInPlaylist: Boolean
        get() = detectedTarget is SanitizedYoutubeTarget.VideoInPlaylist

    val hasValidUrl: Boolean
        get() = if (isPlaylistMode) playlistUrl.isNotBlank() else canonicalUrl.isNotBlank()

    val selectedPlaylistCount: Int
        get() = playlistInfo?.availableEntries?.count { it.youtubeId in selectedPlaylistEntryIds } ?: 0

    val needsStorageSetup: Boolean
        get() = primaryRootUri.isNullOrBlank()

    val suggestedFolderPath: String?
        get() = if (isPlaylistMode) {
            FolderPathUtils.suggestArtistAlbumPath(
                artist = playlistArtistInput.takeIf { it.isNotBlank() } ?: playlistInfo?.uploader,
                albumOrTitle = playlistAlbumTitleInput.takeIf { it.isNotBlank() } ?: playlistInfo?.title
            )
        } else {
            FolderPathUtils.suggestFromVideoMetadata(
                title = videoInfo?.title,
                uploader = videoInfo?.uploader
            )
        }

    val displayTitle: String
        get() = if (isPlaylistMode) {
            playlistAlbumTitleInput.takeIf { it.isNotBlank() }
                ?: playlistInfo?.title?.takeIf { it.isNotBlank() }
                ?: if (playlistId.isNotBlank()) "Playlist ($playlistId)" else "Nova playlist"
        } else {
            videoInfo?.title?.takeIf { it.isNotBlank() }
                ?: if (youtubeId.isNotBlank()) "YouTube ($youtubeId)" else "Novo download"
        }

    val selectedPlaylistName: String?
        get() = selectedPlaylistId?.let { id ->
            availablePlaylists.firstOrNull { it.id == id }?.name
        }

    val canConfirm: Boolean
        get() = if (isPlaylistMode) {
            hasValidUrl &&
                !isEnqueuing &&
                !isInspectingPlaylist &&
                !needsStorageSetup &&
                selectedMode != DownloadMode.ALBUM_TO_SLICE &&
                selectedPlaylistCount > 0
        } else {
            hasValidUrl &&
                !isEnqueuing &&
                !(selectedMode == DownloadMode.SINGLE_AUDIO && trimEnabled && trimError != null) &&
                !(selectedMode != DownloadMode.ALBUM_TO_SLICE && needsStorageSetup)
        }
}

data class DiagnosticDialogState(
    val selectedEntry: DiagnosticLogEntry,
    val relatedEntries: List<DiagnosticLogEntry> = listOf(selectedEntry)
)

data class DownloadScreenUiState(
    val urlInput: String = "",
    val urlInputError: String? = null,
    val configState: DownloadConfigState = DownloadConfigState(),
    val showConfigSheet: Boolean = false,
    val tasks: List<DownloadTask> = emptyList(),
    val activeDiagnostic: DiagnosticDialogState? = null,
    val snackbarMessage: String? = null,
    val errorMessage: String? = null
) {
    val hasCompletedTasks: Boolean
        get() = tasks.any { it.status == DownloadStatus.COMPLETED }

    val activeTasksCount: Int
        get() = tasks.count { !it.isTerminal }

    val queueItems: List<DownloadQueueItem>
        get() {
            if (tasks.isEmpty()) return emptyList()
            val groupedByBatch = tasks
                .filter { it.isPartOfBatch }
                .groupBy { requireNotNull(it.batchId) }
            val emittedBatches = mutableSetOf<String>()

            return buildList {
                for (task in tasks) {
                    val batchId = task.batchId
                    if (batchId.isNullOrBlank()) {
                        add(DownloadQueueItem.SingleTask(task))
                    } else if (emittedBatches.add(batchId)) {
                        val orderedBatchTasks = groupedByBatch[batchId].orEmpty().sortedWith(
                            compareBy<DownloadTask> { it.trackNumber ?: Int.MAX_VALUE }
                                .thenBy { it.createdAtEpochMs }
                                .thenBy { it.id }
                        )
                        val title = orderedBatchTasks
                            .firstNotNullOfOrNull { it.batchTitle?.takeIf(String::isNotBlank) }
                            ?: "Playlist"
                        add(
                            DownloadQueueItem.BatchGroup(
                                batchId = batchId,
                                batchTitle = title,
                                tasks = orderedBatchTasks
                            )
                        )
                    }
                }
            }
        }
}

data class ShareReceiverUiState(
    val sourceRawText: String = "",
    val invalidUrlMessage: String? = null,
    val configState: DownloadConfigState = DownloadConfigState()
)
