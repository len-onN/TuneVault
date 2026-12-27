package com.personal.tunevault.domain.model

enum class DiagnosticSeverity {
    WARNING,
    ERROR
}

enum class DiagnosticCategory {
    INSPECT_VIDEO,
    INSPECT_PLAYLIST,
    DOWNLOAD_EXTRACTOR,
    FFMPEG_PROCESSING,
    SAF_STORAGE,
    LIBRARY_SCAN,
    MUSICBRAINZ
}

data class DiagnosticLogEntry(
    val id: Long = 0L,
    val timestampEpochMs: Long,
    val severity: DiagnosticSeverity = DiagnosticSeverity.ERROR,
    val category: DiagnosticCategory,
    val operation: String,
    val summaryMessage: String,
    val technicalDetails: String,
    val targetUrlOrPath: String? = null,
    val contextTitle: String? = null,
    val taskId: String? = null,
    val batchId: String? = null,
    val stageOrAttempt: String? = null,
    val extractorVersion: String? = null,
    val appVersion: String = ""
)
