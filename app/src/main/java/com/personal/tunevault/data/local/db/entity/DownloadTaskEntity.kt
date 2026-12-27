package com.personal.tunevault.data.local.db.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "download_tasks",
    indices = [
        Index(value = ["batchId"])
    ]
)
data class DownloadTaskEntity(
    @PrimaryKey
    val id: String,
    val youtubeUrl: String,
    val title: String,
    val mode: String,
    val targetRelativePath: String,
    val targetPlaylistId: Long?,
    val trimStartMs: Long?,
    val trimEndMs: Long?,
    val status: String,
    val progressPercent: Int,
    val rawTempFilePath: String?,
    val errorMessage: String?,
    val requestedQuality: String?,
    val createdAtEpochMs: Long,
    val batchId: String? = null,
    val batchTitle: String? = null,
    val sourcePlaylistUrl: String? = null,
    val albumOverride: String? = null,
    val artistOverride: String? = null,
    val trackNumber: Int? = null,
    val trackTotal: Int? = null,
    val requestedAudioTracks: String? = null
)
