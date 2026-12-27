package com.personal.tunevault.data.local.db

import com.personal.tunevault.core.common.DispatcherProvider
import com.personal.tunevault.data.local.db.dao.DiagnosticLogDao
import com.personal.tunevault.data.local.db.entity.DiagnosticLogEntity
import com.personal.tunevault.domain.model.DiagnosticCategory
import com.personal.tunevault.domain.model.DiagnosticLogEntry
import com.personal.tunevault.domain.model.DiagnosticSeverity
import com.personal.tunevault.domain.util.DiagnosticPayloadSanitizer
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RoomDiagnosticLoggerTest {

    @Test
    fun `ring buffer keeps exactly the 200 most recent entries after 205 inserts`() = runTest {
        val dao = FakeDiagnosticLogDao()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val logger = RoomDiagnosticLogger(
            diagnosticLogDao = dao,
            dispatchers = testDispatchers(dispatcher),
            appVersion = "0.1.0",
            maxEntries = 200
        )

        repeat(205) { idx ->
            logger.record(
                DiagnosticLogEntry(
                    timestampEpochMs = 1_000L + idx,
                    severity = DiagnosticSeverity.ERROR,
                    category = DiagnosticCategory.DOWNLOAD_EXTRACTOR,
                    operation = "op_$idx",
                    summaryMessage = "msg_$idx",
                    technicalDetails = "details_$idx"
                )
            )
        }

        val remaining = dao.getAllSnapshot()
        assertEquals(200, remaining.size)
        assertEquals("op_204", remaining.first().operation)
        assertEquals("op_5", remaining.last().operation)
        assertEquals("0.1.0", remaining.first().appVersion)
    }

    @Test
    fun `record sanitizes oversized payloads and swallows dao exceptions`() = runTest {
        val dao = FakeDiagnosticLogDao()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val logger = RoomDiagnosticLogger(
            diagnosticLogDao = dao,
            dispatchers = testDispatchers(dispatcher),
            appVersion = "0.2.0"
        )

        val hugeDetails = "HEADER\n" + "a".repeat(20_000) + "\nERROR: final root cause"
        logger.record(
            DiagnosticLogEntry(
                timestampEpochMs = 5_000L,
                category = DiagnosticCategory.FFMPEG_PROCESSING,
                operation = "sliceAlbum",
                summaryMessage = "Falha",
                technicalDetails = hugeDetails,
                targetUrlOrPath = "https://example.com/file?token=SECRET&v=123"
            )
        )

        val saved = dao.getAllSnapshot().single()
        assertTrue(saved.technicalDetails.length <= DiagnosticPayloadSanitizer.MAX_TECHNICAL_CHARS)
        assertTrue(saved.technicalDetails.contains("ERROR: final root cause"))
        assertEquals("https://example.com/file?token=***&v=123", saved.targetUrlOrPath)

        // Never throws even if SQLite insert fails.
        dao.throwOnInsert = true
        logger.record(
            DiagnosticLogEntry(
                timestampEpochMs = 6_000L,
                category = DiagnosticCategory.SAF_STORAGE,
                operation = "copyLocalFileToSaf",
                summaryMessage = "IO Error",
                technicalDetails = "Disk full"
            )
        )
        assertEquals(1, dao.getAllSnapshot().size)
    }

    @Test
    fun `record survives already cancelled coroutine via NonCancellable`() = runTest {
        val dao = FakeDiagnosticLogDao()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val logger = RoomDiagnosticLogger(
            diagnosticLogDao = dao,
            dispatchers = testDispatchers(dispatcher),
            appVersion = "0.1.0"
        )

        val job = launch(dispatcher) {
            kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]?.cancel()
            logger.record(
                DiagnosticLogEntry(
                    timestampEpochMs = 9_999L,
                    category = DiagnosticCategory.DOWNLOAD_EXTRACTOR,
                    operation = "download(VIDEO)",
                    summaryMessage = "Recorded after cancel",
                    technicalDetails = "ERROR: Worker timeout"
                )
            )
        }
        job.join()

        val saved = dao.getAllSnapshot()
        assertEquals(1, saved.size)
        assertEquals("Recorded after cancel", saved.single().summaryMessage)
    }

    private fun testDispatchers(dispatcher: CoroutineDispatcher) = object : DispatcherProvider {
        override val main: CoroutineDispatcher = dispatcher
        override val io: CoroutineDispatcher = dispatcher
        override val default: CoroutineDispatcher = dispatcher
        override val unconfined: CoroutineDispatcher = dispatcher
    }
}

private class FakeDiagnosticLogDao : DiagnosticLogDao {
    private val rows = MutableStateFlow<List<DiagnosticLogEntity>>(emptyList())
    private var nextId = 1L
    var throwOnInsert: Boolean = false

    override fun observeAll(): Flow<List<DiagnosticLogEntity>> =
        rows.map { list -> sorted(list) }

    override fun observeByCategory(category: String): Flow<List<DiagnosticLogEntity>> =
        rows.map { list -> sorted(list.filter { it.category == category }) }

    override suspend fun getLatestForTask(taskId: String): DiagnosticLogEntity? =
        sorted(rows.value).firstOrNull { it.taskId == taskId }

    override suspend fun getLogsForBatch(batchId: String): List<DiagnosticLogEntity> =
        sorted(rows.value.filter { it.batchId == batchId })

    override suspend fun getAllSnapshot(): List<DiagnosticLogEntity> =
        sorted(rows.value)

    override suspend fun insert(entity: DiagnosticLogEntity): Long {
        if (throwOnInsert) error("Simulated SQLite full")
        val id = nextId++
        rows.value = rows.value + entity.copy(id = id)
        return id
    }

    override suspend fun pruneOldEntries(maxEntries: Int) {
        val kept = sorted(rows.value).take(maxEntries)
        rows.value = kept
    }

    override suspend fun clearAll() {
        rows.value = emptyList()
    }

    private fun sorted(list: List<DiagnosticLogEntity>): List<DiagnosticLogEntity> =
        list.sortedWith(
            compareByDescending<DiagnosticLogEntity> { it.timestampEpochMs }
                .thenByDescending { it.id }
        )
}
