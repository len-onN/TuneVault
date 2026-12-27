package com.personal.tunevault.data.local.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.personal.tunevault.data.local.db.dao.DiagnosticLogDao
import com.personal.tunevault.data.local.db.dao.DownloadTaskDao
import com.personal.tunevault.data.local.db.dao.MediaChapterDao
import com.personal.tunevault.data.local.db.dao.MediaItemDao
import com.personal.tunevault.data.local.db.dao.MonitoredRootDao
import com.personal.tunevault.data.local.db.dao.PlaylistDao
import com.personal.tunevault.data.local.db.dao.SlicingDraftDao
import com.personal.tunevault.data.local.db.entity.DiagnosticLogEntity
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
        SlicingDraftEntity::class,
        DiagnosticLogEntity::class
    ],
    version = 5,
    exportSchema = true
)
abstract class TuneVaultDatabase : RoomDatabase() {
    abstract fun monitoredRootDao(): MonitoredRootDao
    abstract fun mediaItemDao(): MediaItemDao
    abstract fun mediaChapterDao(): MediaChapterDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun downloadTaskDao(): DownloadTaskDao
    abstract fun slicingDraftDao(): SlicingDraftDao
    abstract fun diagnosticLogDao(): DiagnosticLogDao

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

        /**
         * Non-destructive migration adding the `diagnostic_logs` ring-buffer table and its
         * lookup indices for timestamp ordering and task/batch correlation (Session 18, ADR-06).
         */
        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `diagnostic_logs` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `timestampEpochMs` INTEGER NOT NULL,
                        `severity` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `operation` TEXT NOT NULL,
                        `summaryMessage` TEXT NOT NULL,
                        `technicalDetails` TEXT NOT NULL,
                        `targetUrlOrPath` TEXT,
                        `contextTitle` TEXT,
                        `taskId` TEXT,
                        `batchId` TEXT,
                        `stageOrAttempt` TEXT,
                        `extractorVersion` TEXT,
                        `appVersion` TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_diagnostic_logs_timestampEpochMs` ON `diagnostic_logs` (`timestampEpochMs`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_diagnostic_logs_taskId` ON `diagnostic_logs` (`taskId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_diagnostic_logs_batchId` ON `diagnostic_logs` (`batchId`)"
                )
            }
        }

        /**
         * Non-destructive migration adding nullable `audioCodec` and `audioBitrateKbps` columns
         * to `media_items` for audio fidelity telemetry and backlog auditing (Session 21, ADR-07).
         */
        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `media_items` ADD COLUMN `audioCodec` TEXT")
                db.execSQL("ALTER TABLE `media_items` ADD COLUMN `audioBitrateKbps` INTEGER")
            }
        }

        /**
         * Non-destructive migration adding nullable `requestedAudioTracks` CSV column
         * to `download_tasks` for curated multi-audio selection and cancellation reconfiguration
         * (Session 22, ADR-08).
         */
        val MIGRATION_4_5: Migration = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `download_tasks` ADD COLUMN `requestedAudioTracks` TEXT")
            }
        }
    }
}
