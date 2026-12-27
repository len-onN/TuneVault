package com.personal.tunevault.data.local.db.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "diagnostic_logs",
    indices = [
        Index(value = ["timestampEpochMs"]),
        Index(value = ["taskId"]),
        Index(value = ["batchId"])
    ]
)
data class DiagnosticLogEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val timestampEpochMs: Long,
    val severity: String,
    val category: String,
    val operation: String,
    val summaryMessage: String,
    val technicalDetails: String,
    val targetUrlOrPath: String? = null,
    val contextTitle: String? = null,
    val taskId: String? = null,
    val batchId: String? = null,
    val stageOrAttempt: String? = null,
    val extractorVersion: String? = null,
    val appVersion: String
)
