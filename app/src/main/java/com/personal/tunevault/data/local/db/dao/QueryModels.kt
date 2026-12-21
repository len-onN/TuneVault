package com.personal.tunevault.data.local.db.dao

import androidx.room.ColumnInfo
import androidx.room.Embedded
import com.personal.tunevault.data.local.db.entity.MediaItemEntity
import com.personal.tunevault.data.local.db.entity.PlaylistEntity

data class MediaItemWithChapterCount(
    @Embedded val mediaItem: MediaItemEntity,
    @ColumnInfo(name = "chapterCount") val chapterCount: Int
)

data class PlaylistWithItemCount(
    @Embedded val playlist: PlaylistEntity,
    @ColumnInfo(name = "itemCount") val itemCount: Int
)
