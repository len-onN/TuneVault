package com.personal.tunevault.data.local.db.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "monitored_roots",
    indices = [
        Index(value = ["treeUri"], unique = true)
    ]
)
data class MonitoredRootEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val treeUri: String,
    val displayName: String,
    val isPrimaryRoot: Boolean,
    val addedAtEpochMs: Long
)
