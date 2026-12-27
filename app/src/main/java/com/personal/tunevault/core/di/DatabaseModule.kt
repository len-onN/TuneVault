package com.personal.tunevault.core.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.Room
import com.personal.tunevault.data.local.datastore.UserPreferencesDataStore
import com.personal.tunevault.data.local.db.RoomDiagnosticLogger
import com.personal.tunevault.data.local.db.TuneVaultDatabase
import com.personal.tunevault.data.local.db.dao.DiagnosticLogDao
import com.personal.tunevault.data.local.db.dao.DownloadTaskDao
import com.personal.tunevault.data.local.db.dao.MediaChapterDao
import com.personal.tunevault.data.local.db.dao.MediaItemDao
import com.personal.tunevault.data.local.db.dao.MonitoredRootDao
import com.personal.tunevault.data.local.db.dao.PlaylistDao
import com.personal.tunevault.data.local.db.dao.SlicingDraftDao
import com.personal.tunevault.data.local.db.mapper.SliceSegmentsSerializer
import com.personal.tunevault.data.repository.ChapterRepositoryImpl
import com.personal.tunevault.data.repository.DiagnosticLogRepositoryImpl
import com.personal.tunevault.data.repository.DownloadTaskRepositoryImpl
import com.personal.tunevault.data.repository.MediaRepositoryImpl
import com.personal.tunevault.data.repository.PlaylistRepositoryImpl
import com.personal.tunevault.data.repository.PreferencesRepositoryImpl
import com.personal.tunevault.data.repository.SlicingDraftRepositoryImpl
import com.personal.tunevault.domain.repository.ChapterRepository
import com.personal.tunevault.domain.repository.DiagnosticLogRepository
import com.personal.tunevault.domain.repository.DownloadTaskRepository
import com.personal.tunevault.domain.repository.MediaRepository
import com.personal.tunevault.domain.repository.PlaylistRepository
import com.personal.tunevault.domain.repository.PreferencesRepository
import com.personal.tunevault.domain.repository.SlicingDraftRepository
import com.personal.tunevault.domain.service.DiagnosticLogger
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import kotlinx.serialization.json.Json

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideTuneVaultDatabase(
        @ApplicationContext context: Context
    ): TuneVaultDatabase = Room.databaseBuilder(
        context,
        TuneVaultDatabase::class.java,
        TuneVaultDatabase.DATABASE_NAME
    )
        .addMigrations(
            TuneVaultDatabase.MIGRATION_1_2,
            TuneVaultDatabase.MIGRATION_2_3,
            TuneVaultDatabase.MIGRATION_3_4,
            TuneVaultDatabase.MIGRATION_4_5
        )
        .build()

    @Provides
    fun provideMonitoredRootDao(database: TuneVaultDatabase): MonitoredRootDao =
        database.monitoredRootDao()

    @Provides
    fun provideMediaItemDao(database: TuneVaultDatabase): MediaItemDao =
        database.mediaItemDao()

    @Provides
    fun provideMediaChapterDao(database: TuneVaultDatabase): MediaChapterDao =
        database.mediaChapterDao()

    @Provides
    fun providePlaylistDao(database: TuneVaultDatabase): PlaylistDao =
        database.playlistDao()

    @Provides
    fun provideDownloadTaskDao(database: TuneVaultDatabase): DownloadTaskDao =
        database.downloadTaskDao()

    @Provides
    fun provideSlicingDraftDao(database: TuneVaultDatabase): SlicingDraftDao =
        database.slicingDraftDao()

    @Provides
    fun provideDiagnosticLogDao(database: TuneVaultDatabase): DiagnosticLogDao =
        database.diagnosticLogDao()

    @Provides
    @Singleton
    fun providePreferencesDataStore(
        @ApplicationContext context: Context
    ): DataStore<Preferences> = PreferenceDataStoreFactory.create(
        produceFile = {
            context.preferencesDataStoreFile(UserPreferencesDataStore.PREFERENCES_FILE_NAME)
        }
    )

    @Provides
    @Singleton
    fun provideJson(): Json = SliceSegmentsSerializer.defaultJson
}

@Module
@InstallIn(SingletonComponent::class)
abstract class PersistenceBindingsModule {

    @Binds
    @Singleton
    abstract fun bindMediaRepository(impl: MediaRepositoryImpl): MediaRepository

    @Binds
    @Singleton
    abstract fun bindChapterRepository(impl: ChapterRepositoryImpl): ChapterRepository

    @Binds
    @Singleton
    abstract fun bindPlaylistRepository(impl: PlaylistRepositoryImpl): PlaylistRepository

    @Binds
    @Singleton
    abstract fun bindDownloadTaskRepository(
        impl: DownloadTaskRepositoryImpl
    ): DownloadTaskRepository

    @Binds
    @Singleton
    abstract fun bindSlicingDraftRepository(
        impl: SlicingDraftRepositoryImpl
    ): SlicingDraftRepository

    @Binds
    @Singleton
    abstract fun bindPreferencesRepository(
        impl: PreferencesRepositoryImpl
    ): PreferencesRepository

    @Binds
    @Singleton
    abstract fun bindDiagnosticLogRepository(
        impl: DiagnosticLogRepositoryImpl
    ): DiagnosticLogRepository

    @Binds
    @Singleton
    abstract fun bindDiagnosticLogger(
        impl: RoomDiagnosticLogger
    ): DiagnosticLogger
}
