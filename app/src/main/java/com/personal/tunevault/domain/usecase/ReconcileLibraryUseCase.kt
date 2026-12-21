package com.personal.tunevault.domain.usecase

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.ReconciliationReport
import com.personal.tunevault.domain.service.LibraryScannerGateway

/**
 * Coordinates a full SAF library scan and O(1) fast-hash auto-healing reconciliation (ADR-02, RN-D04).
 *
 * Pure Kotlin domain use case with zero Android framework imports.
 */
class ReconcileLibraryUseCase(
    private val libraryScannerGateway: LibraryScannerGateway
) {
    suspend operator fun invoke(): AppResult<ReconciliationReport, DomainError> =
        libraryScannerGateway.scanAndReconcile()
}
