package com.personal.tunevault.presentation.settings

import com.personal.tunevault.domain.model.AudioFormat
import com.personal.tunevault.domain.model.ExtractorUpdateStatus
import com.personal.tunevault.domain.model.MonitoredRoot
import com.personal.tunevault.domain.model.ReconciliationReport
import com.personal.tunevault.domain.model.VideoQuality

data class SettingsUiState(
    val monitoredRoots: List<MonitoredRoot> = emptyList(),
    val primaryRootUri: String? = null,
    val defaultVideoQuality: VideoQuality = VideoQuality.P720,
    val defaultAudioFormat: AudioFormat = AudioFormat.M4A,
    val ytDlpVersion: String? = null,
    val isScanning: Boolean = false,
    val lastReconciliationReport: ReconciliationReport? = null,
    val scanErrorMessage: String? = null,
    val isUpdatingExtractor: Boolean = false,
    val extractorUpdateStatus: ExtractorUpdateStatus? = null,
    val extractorErrorMessage: String? = null,
    val isUpdatingRoots: Boolean = false,
    val storageErrorMessage: String? = null,
    val storageInfoMessage: String? = null
) {
    val primaryRoot: MonitoredRoot?
        get() = monitoredRoots.firstOrNull { it.isPrimaryRoot }
            ?: monitoredRoots.firstOrNull { it.treeUri == primaryRootUri }

    val extraRoots: List<MonitoredRoot>
        get() {
            val primary = primaryRoot
            return if (primary == null) monitoredRoots else monitoredRoots.filterNot { it.id == primary.id }
        }
}
