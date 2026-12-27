package com.personal.tunevault.domain.repository

import com.personal.tunevault.domain.model.DiagnosticCategory
import com.personal.tunevault.domain.model.DiagnosticLogEntry
import kotlinx.coroutines.flow.Flow

interface DiagnosticLogRepository {
    fun observeLogs(category: DiagnosticCategory? = null): Flow<List<DiagnosticLogEntry>>
    suspend fun getLatestForTask(taskId: String): DiagnosticLogEntry?
    suspend fun getLogsForBatch(batchId: String): List<DiagnosticLogEntry>
    suspend fun getAllSnapshot(): List<DiagnosticLogEntry>
    suspend fun clearAll()
}
