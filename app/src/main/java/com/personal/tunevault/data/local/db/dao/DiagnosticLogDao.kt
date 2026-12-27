package com.personal.tunevault.data.local.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import com.personal.tunevault.data.local.db.entity.DiagnosticLogEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DiagnosticLogDao {

    @Query("SELECT * FROM diagnostic_logs ORDER BY timestampEpochMs DESC, id DESC")
    fun observeAll(): Flow<List<DiagnosticLogEntity>>

    @Query(
        """
        SELECT * FROM diagnostic_logs
        WHERE category = :category
        ORDER BY timestampEpochMs DESC, id DESC
        """
    )
    fun observeByCategory(category: String): Flow<List<DiagnosticLogEntity>>

    @Query(
        """
        SELECT * FROM diagnostic_logs
        WHERE taskId = :taskId
        ORDER BY timestampEpochMs DESC, id DESC
        LIMIT 1
        """
    )
    suspend fun getLatestForTask(taskId: String): DiagnosticLogEntity?

    @Query(
        """
        SELECT * FROM diagnostic_logs
        WHERE batchId = :batchId
        ORDER BY timestampEpochMs DESC, id DESC
        """
    )
    suspend fun getLogsForBatch(batchId: String): List<DiagnosticLogEntity>

    @Query("SELECT * FROM diagnostic_logs ORDER BY timestampEpochMs DESC, id DESC")
    suspend fun getAllSnapshot(): List<DiagnosticLogEntity>

    @Insert
    suspend fun insert(entity: DiagnosticLogEntity): Long

    @Query(
        """
        DELETE FROM diagnostic_logs
        WHERE id NOT IN (
            SELECT id FROM diagnostic_logs
            ORDER BY timestampEpochMs DESC, id DESC
            LIMIT :maxEntries
        )
        """
    )
    suspend fun pruneOldEntries(maxEntries: Int)

    @Transaction
    suspend fun insertAndPrune(
        entity: DiagnosticLogEntity,
        maxEntries: Int = MAX_LOG_ENTRIES
    ) {
        insert(entity)
        pruneOldEntries(maxEntries.coerceAtLeast(1))
    }

    @Query("DELETE FROM diagnostic_logs")
    suspend fun clearAll()

    companion object {
        const val MAX_LOG_ENTRIES = 200
    }
}
