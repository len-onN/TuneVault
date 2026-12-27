package com.personal.tunevault.data.local.db.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "media_items",
    indices = [
        Index(value = ["fileSizeBytes", "partialHashHex"]),
        Index(value = ["relativePath"]),
        Index(value = ["documentUri"], unique = true)
    ]
)
data class MediaItemEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val documentUri: String,
    val relativePath: String,
    val fileName: String,
    val title: String,
    val artist: String?,
    val album: String?,
    val trackNumber: Int?,
    val mediaType: String,
    val durationMs: Long,
    val fileSizeBytes: Long,
    val partialHashHex: String,
    val thumbnailPath: String?,
    val sourceYoutubeId: String?,
    val rawDescription: String?,
    val lastPlayedPositionMs: Long,
    val isMissing: Boolean,
    val createdAtEpochMs: Long,
    val audioCodec: String? = null,
    val audioBitrateKbps: Int? = null
)
