package com.personal.tunevault.data.local.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.personal.tunevault.data.local.db.entity.MonitoredRootEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MonitoredRootDao {

    @Query(
        """
        SELECT * FROM monitored_roots
        ORDER BY isPrimaryRoot DESC, addedAtEpochMs ASC, id ASC
        """
    )
    fun observeAll(): Flow<List<MonitoredRootEntity>>

    @Query(
        """
        SELECT * FROM monitored_roots
        ORDER BY isPrimaryRoot DESC, addedAtEpochMs ASC, id ASC
        """
    )
    suspend fun getAll(): List<MonitoredRootEntity>

    @Query("SELECT * FROM monitored_roots WHERE treeUri = :treeUri LIMIT 1")
    suspend fun getByTreeUri(treeUri: String): MonitoredRootEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: MonitoredRootEntity): Long

    @Update
    suspend fun update(entity: MonitoredRootEntity)

    @Query("DELETE FROM monitored_roots WHERE id = :rootId")
    suspend fun deleteById(rootId: Long)

    @Query("UPDATE monitored_roots SET isPrimaryRoot = 0")
    suspend fun clearPrimaryRoot()

    @Query("UPDATE monitored_roots SET isPrimaryRoot = 1 WHERE id = :rootId")
    suspend fun markPrimaryRoot(rootId: Long)
}
