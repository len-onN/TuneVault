package com.personal.tunevault.data.local.db

import androidx.room.Database
import androidx.room.RoomDatabase
import com.personal.tunevault.data.local.db.dao.DownloadTaskDao
import com.personal.tunevault.data.local.db.dao.MediaChapterDao
import com.personal.tunevault.data.local.db.dao.MediaItemDao
import com.personal.tunevault.data.local.db.dao.MonitoredRootDao
import com.personal.tunevault.data.local.db.dao.PlaylistDao
import com.personal.tunevault.data.local.db.dao.SlicingDraftDao
import com.personal.tunevault.data.local.db.entity.DownloadTaskEntity
import com.personal.tunevault.data.local.db.entity.MediaChapterEntity
import com.personal.tunevault.data.local.db.entity.MediaItemEntity
import com.personal.tunevault.data.local.db.entity.MonitoredRootEntity
import com.personal.tunevault.data.local.db.entity.PlaylistEntity
import com.personal.tunevault.data.local.db.entity.PlaylistEntryEntity
import com.personal.tunevault.data.local.db.entity.SlicingDraftEntity

@Database(
    entities = [
        MonitoredRootEntity::class,
        MediaItemEntity::class,
        MediaChapterEntity::class,
        PlaylistEntity::class,
        PlaylistEntryEntity::class,
        DownloadTaskEntity::class,
        SlicingDraftEntity::class
    ],
    version = 1,
    exportSchema = true
)
abstract class TuneVaultDatabase : RoomDatabase() {
    abstract fun monitoredRootDao(): MonitoredRootDao
    abstract fun mediaItemDao(): MediaItemDao
    abstract fun mediaChapterDao(): MediaChapterDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun downloadTaskDao(): DownloadTaskDao
    abstract fun slicingDraftDao(): SlicingDraftDao

    companion object {
        const val DATABASE_NAME = "tunevault.db"
    }
}
