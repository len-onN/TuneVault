package com.personal.tunevault.domain.service

import com.personal.tunevault.domain.model.DiagnosticLogEntry

/**
 * Pure domain contract for non-blocking, never-throwing structured diagnostics (RN-F03, ADR-06).
 */
interface DiagnosticLogger {
    suspend fun record(entry: DiagnosticLogEntry)
}

object NoOpDiagnosticLogger : DiagnosticLogger {
    override suspend fun record(entry: DiagnosticLogEntry) = Unit
}
