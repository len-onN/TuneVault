package com.personal.tunevault.presentation.settings

import com.personal.tunevault.domain.model.AudioFormat
import com.personal.tunevault.domain.model.AudioQualityAuditReport
import com.personal.tunevault.domain.model.DiagnosticCategory
import com.personal.tunevault.domain.model.DiagnosticLogEntry
import com.personal.tunevault.domain.model.DiagnosticSeverity
import com.personal.tunevault.domain.model.ExtractorUpdateStatus
import com.personal.tunevault.domain.model.MonitoredRoot
import com.personal.tunevault.domain.model.ReconciliationReport
import com.personal.tunevault.domain.model.VideoQuality

enum class DiagnosticFilter(
    val label: String,
    val categories: Set<DiagnosticCategory>?
) {
    ALL("Todos", null),
    YOUTUBE_DOWNLOADS(
        "YouTube / Downloads",
        setOf(
            DiagnosticCategory.INSPECT_VIDEO,
            DiagnosticCategory.INSPECT_PLAYLIST,
            DiagnosticCategory.DOWNLOAD_EXTRACTOR
        )
    ),
    FFMPEG_STUDIO(
        "FFmpeg / Estúdio",
        setOf(DiagnosticCategory.FFMPEG_PROCESSING)
    ),
    SAF_STORAGE(
        "Armazenamento SAF",
        setOf(
            DiagnosticCategory.SAF_STORAGE,
            DiagnosticCategory.LIBRARY_SCAN
        )
    ),
    MUSICBRAINZ(
        "MusicBrainz",
        setOf(DiagnosticCategory.MUSICBRAINZ)
    );

    fun matches(entry: DiagnosticLogEntry): Boolean =
        categories == null || entry.category in categories
}

data class SettingsUiState(
    val monitoredRoots: List<MonitoredRoot> = emptyList(),
    val primaryRootUri: String? = null,
    val defaultVideoQuality: VideoQuality = VideoQuality.P720,
    val defaultAudioFormat: AudioFormat = AudioFormat.AUTO,
    val ytDlpVersion: String? = null,
    val isScanning: Boolean = false,
    val lastReconciliationReport: ReconciliationReport? = null,
    val scanErrorMessage: String? = null,
    val isUpdatingExtractor: Boolean = false,
    val extractorUpdateStatus: ExtractorUpdateStatus? = null,
    val extractorErrorMessage: String? = null,
    val isUpdatingRoots: Boolean = false,
    val storageErrorMessage: String? = null,
    val storageInfoMessage: String? = null,
    val diagnosticLogs: List<DiagnosticLogEntry> = emptyList(),
    val selectedDiagnosticFilter: DiagnosticFilter = DiagnosticFilter.ALL,
    val pendingAudioAuditCount: Int = 0,
    val isAuditingAudioQuality: Boolean = false,
    val audioAuditProgressCurrent: Int = 0,
    val audioAuditProgressTotal: Int = 0,
    val audioAuditCurrentTitle: String? = null,
    val lastAudioAuditReport: AudioQualityAuditReport? = null,
    val audioAuditErrorMessage: String? = null,
    val selectedDiagnosticEntry: DiagnosticLogEntry? = null,
    val diagnosticInfoMessage: String? = null
) {
    val primaryRoot: MonitoredRoot?
        get() = monitoredRoots.firstOrNull { it.isPrimaryRoot }
            ?: monitoredRoots.firstOrNull { it.treeUri == primaryRootUri }

    val extraRoots: List<MonitoredRoot>
        get() {
            val primary = primaryRoot
            return if (primary == null) monitoredRoots else monitoredRoots.filterNot { it.id == primary.id }
        }

    val filteredDiagnosticLogs: List<DiagnosticLogEntry>
        get() = diagnosticLogs.filter { selectedDiagnosticFilter.matches(it) }

    val diagnosticErrorCount: Int
        get() = diagnosticLogs.count { it.severity == DiagnosticSeverity.ERROR }

    val diagnosticWarningCount: Int
        get() = diagnosticLogs.count { it.severity == DiagnosticSeverity.WARNING }
}
