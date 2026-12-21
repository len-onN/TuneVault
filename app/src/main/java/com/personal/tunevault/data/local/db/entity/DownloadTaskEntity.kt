package com.personal.tunevault.data.local.db.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "download_tasks")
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
    val createdAtEpochMs: Long
)
