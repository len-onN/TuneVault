package com.personal.tunevault.data.local.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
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
    version = 2,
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

        /**
         * Non-destructive migration adding nullable playlist-batch and metadata override columns
         * plus the `batchId` index on `download_tasks` (Session 15).
         */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE download_tasks ADD COLUMN batchId TEXT")
                db.execSQL("ALTER TABLE download_tasks ADD COLUMN batchTitle TEXT")
                db.execSQL("ALTER TABLE download_tasks ADD COLUMN sourcePlaylistUrl TEXT")
                db.execSQL("ALTER TABLE download_tasks ADD COLUMN albumOverride TEXT")
                db.execSQL("ALTER TABLE download_tasks ADD COLUMN artistOverride TEXT")
                db.execSQL("ALTER TABLE download_tasks ADD COLUMN trackNumber INTEGER")
                db.execSQL("ALTER TABLE download_tasks ADD COLUMN trackTotal INTEGER")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_download_tasks_batchId` ON `download_tasks` (`batchId`)"
                )
            }
        }
    }
}
