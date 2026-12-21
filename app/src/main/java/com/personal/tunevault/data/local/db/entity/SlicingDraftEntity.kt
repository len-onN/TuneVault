package com.personal.tunevault.data.local.db.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "slicing_drafts",
    indices = [
        Index(value = ["sourceFilePath"])
    ]
)
data class SlicingDraftEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val sourceFilePath: String,
    val sourceYoutubeUrl: String?,
    val albumTitle: String,
    val artistName: String?,
    val coverArtPath: String?,
    val targetRelativePath: String,
    val createPlaylist: Boolean,
    val segmentsJson: String,
    val updatedAtEpochMs: Long
)
