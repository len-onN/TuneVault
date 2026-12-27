package com.personal.tunevault.data.local.db

import com.personal.tunevault.BuildConfig
import com.personal.tunevault.core.common.DispatcherProvider
import com.personal.tunevault.data.local.db.dao.DiagnosticLogDao
import com.personal.tunevault.data.local.db.mapper.toEntity
import com.personal.tunevault.domain.model.DiagnosticLogEntry
import com.personal.tunevault.domain.service.DiagnosticLogger
import com.personal.tunevault.domain.util.DiagnosticPayloadSanitizer
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * Room-backed [DiagnosticLogger] persisting sanitized entries inside a `NonCancellable`
 * IO context and swallowing storage errors so logging never breaks business flows (ADR-06 Part A.3).
 */
@Singleton
class RoomDiagnosticLogger internal constructor(
    private val diagnosticLogDao: DiagnosticLogDao,
    private val dispatchers: DispatcherProvider,
    private val appVersion: String,
    private val maxEntries: Int = DiagnosticLogDao.MAX_LOG_ENTRIES
) : DiagnosticLogger {

    @Inject
    constructor(
        diagnosticLogDao: DiagnosticLogDao,
        dispatchers: DispatcherProvider
    ) : this(
        diagnosticLogDao = diagnosticLogDao,
        dispatchers = dispatchers,
        appVersion = BuildConfig.VERSION_NAME,
        maxEntries = DiagnosticLogDao.MAX_LOG_ENTRIES
    )

    override suspend fun record(entry: DiagnosticLogEntry) {
        withContext(NonCancellable + dispatchers.io) {
            runCatching {
                val normalized = if (entry.appVersion.isBlank()) {
                    entry.copy(appVersion = appVersion)
                } else {
                    entry
                }
                val sanitized = DiagnosticPayloadSanitizer.sanitizeEntry(normalized)
                diagnosticLogDao.insertAndPrune(
                    entity = sanitized.toEntity(),
                    maxEntries = maxEntries
                )
            }
        }
    }
}
