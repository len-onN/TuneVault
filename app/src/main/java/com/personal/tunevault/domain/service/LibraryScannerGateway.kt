package com.personal.tunevault.domain.service

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.ReconciliationReport

/**
 * Coordinates SAF directory scanning and fast content-hash auto-healing (ADR-02).
 */
interface LibraryScannerGateway {
    suspend fun scanAndReconcile(): AppResult<ReconciliationReport, DomainError>
}
