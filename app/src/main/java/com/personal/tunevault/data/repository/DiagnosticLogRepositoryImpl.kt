package com.personal.tunevault.data.repository

import com.personal.tunevault.data.local.db.dao.DiagnosticLogDao
import com.personal.tunevault.data.local.db.entity.DiagnosticLogEntity
import com.personal.tunevault.data.local.db.mapper.toDomain
import com.personal.tunevault.domain.model.DiagnosticCategory
import com.personal.tunevault.domain.model.DiagnosticLogEntry
import com.personal.tunevault.domain.repository.DiagnosticLogRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

@Singleton
class DiagnosticLogRepositoryImpl @Inject constructor(
    private val diagnosticLogDao: DiagnosticLogDao
) : DiagnosticLogRepository {

    override fun observeLogs(category: DiagnosticCategory?): Flow<List<DiagnosticLogEntry>> {
        val source = if (category == null) {
            diagnosticLogDao.observeAll()
        } else {
            diagnosticLogDao.observeByCategory(category.name)
        }
        return source.map { rows -> rows.map(DiagnosticLogEntity::toDomain) }
    }

    override suspend fun getLatestForTask(taskId: String): DiagnosticLogEntry? =
        diagnosticLogDao.getLatestForTask(taskId)?.toDomain()

    override suspend fun getLogsForBatch(batchId: String): List<DiagnosticLogEntry> =
        diagnosticLogDao.getLogsForBatch(batchId).map(DiagnosticLogEntity::toDomain)

    override suspend fun getAllSnapshot(): List<DiagnosticLogEntry> =
        diagnosticLogDao.getAllSnapshot().map(DiagnosticLogEntity::toDomain)

    override suspend fun clearAll() {
        diagnosticLogDao.clearAll()
    }
}
