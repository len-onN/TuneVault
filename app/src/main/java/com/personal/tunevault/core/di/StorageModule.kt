package com.personal.tunevault.core.di

import com.personal.tunevault.core.common.DispatcherProvider
import com.personal.tunevault.data.local.saf.LibraryAutoHealScanner
import com.personal.tunevault.data.local.saf.SafStorageManager
import com.personal.tunevault.domain.repository.DownloadTaskRepository
import com.personal.tunevault.domain.repository.MediaRepository
import com.personal.tunevault.domain.repository.PreferencesRepository
import com.personal.tunevault.domain.repository.SlicingDraftRepository
import com.personal.tunevault.domain.service.AlbumSliceScheduler
import com.personal.tunevault.domain.service.LibraryScannerGateway
import com.personal.tunevault.domain.service.StorageGateway
import com.personal.tunevault.domain.usecase.ReconcileLibraryUseCase
import com.personal.tunevault.domain.usecase.storage.AuditLibraryAudioQualityUseCase
import com.personal.tunevault.domain.usecase.storage.ConfigureMonitoredRootUseCase
import com.personal.tunevault.domain.usecase.storage.DeleteFolderUseCase
import com.personal.tunevault.domain.usecase.storage.RenameFolderUseCase
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class StorageBindingsModule {

    @Binds
    @Singleton
    abstract fun bindStorageGateway(impl: SafStorageManager): StorageGateway

    @Binds
    @Singleton
    abstract fun bindLibraryScannerGateway(impl: LibraryAutoHealScanner): LibraryScannerGateway
}

@Module
@InstallIn(SingletonComponent::class)
object StorageUseCasesModule {

    @Provides
    fun provideReconcileLibraryUseCase(
        libraryScannerGateway: LibraryScannerGateway
    ): ReconcileLibraryUseCase = ReconcileLibraryUseCase(libraryScannerGateway)

    @Provides
    fun provideAuditLibraryAudioQualityUseCase(
        mediaRepository: MediaRepository,
        storageGateway: StorageGateway,
        dispatchers: DispatcherProvider
    ): AuditLibraryAudioQualityUseCase = AuditLibraryAudioQualityUseCase(
        mediaRepository = mediaRepository,
        storageGateway = storageGateway,
        dispatchers = dispatchers
    )

    @Provides
    fun provideConfigureMonitoredRootUseCase(
        storageGateway: StorageGateway,
        mediaRepository: MediaRepository,
        preferencesRepository: PreferencesRepository
    ): ConfigureMonitoredRootUseCase = ConfigureMonitoredRootUseCase(
        storageGateway = storageGateway,
        mediaRepository = mediaRepository,
        preferencesRepository = preferencesRepository
    )

    @Provides
    fun provideRenameFolderUseCase(
        preferencesRepository: PreferencesRepository,
        storageGateway: StorageGateway,
        mediaRepository: MediaRepository,
        slicingDraftRepository: SlicingDraftRepository,
        downloadTaskRepository: DownloadTaskRepository,
        albumSliceScheduler: AlbumSliceScheduler,
        reconcileLibraryUseCase: ReconcileLibraryUseCase
    ): RenameFolderUseCase = RenameFolderUseCase(
        preferencesRepository = preferencesRepository,
        storageGateway = storageGateway,
        mediaRepository = mediaRepository,
        slicingDraftRepository = slicingDraftRepository,
        downloadTaskRepository = downloadTaskRepository,
        albumSliceScheduler = albumSliceScheduler,
        reconcileLibraryUseCase = reconcileLibraryUseCase
    )

    @Provides
    fun provideDeleteFolderUseCase(
        preferencesRepository: PreferencesRepository,
        storageGateway: StorageGateway,
        mediaRepository: MediaRepository,
        slicingDraftRepository: SlicingDraftRepository,
        downloadTaskRepository: DownloadTaskRepository,
        albumSliceScheduler: AlbumSliceScheduler,
        reconcileLibraryUseCase: ReconcileLibraryUseCase
    ): DeleteFolderUseCase = DeleteFolderUseCase(
        preferencesRepository = preferencesRepository,
        storageGateway = storageGateway,
        mediaRepository = mediaRepository,
        slicingDraftRepository = slicingDraftRepository,
        downloadTaskRepository = downloadTaskRepository,
        albumSliceScheduler = albumSliceScheduler,
        reconcileLibraryUseCase = reconcileLibraryUseCase
    )
}
