package com.personal.tunevault.core.di

import com.personal.tunevault.domain.repository.DownloadTaskRepository
import com.personal.tunevault.domain.repository.PlaylistRepository
import com.personal.tunevault.domain.service.DownloadScheduler
import com.personal.tunevault.domain.usecase.download.EnqueueDownloadUseCase
import com.personal.tunevault.domain.usecase.download.EnqueuePlaylistBatchUseCase
import com.personal.tunevault.worker.WorkManagerDownloadScheduler
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class DownloadBindingsModule {

    @Binds
    @Singleton
    abstract fun bindDownloadScheduler(
        impl: WorkManagerDownloadScheduler
    ): DownloadScheduler
}

@Module
@InstallIn(SingletonComponent::class)
object DownloadUseCasesModule {

    @Provides
    fun provideEnqueueDownloadUseCase(
        downloadTaskRepository: DownloadTaskRepository,
        downloadScheduler: DownloadScheduler
    ): EnqueueDownloadUseCase = EnqueueDownloadUseCase(
        downloadTaskRepository = downloadTaskRepository,
        downloadScheduler = downloadScheduler
    )

    @Provides
    fun provideEnqueuePlaylistBatchUseCase(
        downloadTaskRepository: DownloadTaskRepository,
        playlistRepository: PlaylistRepository,
        downloadScheduler: DownloadScheduler
    ): EnqueuePlaylistBatchUseCase = EnqueuePlaylistBatchUseCase(
        downloadTaskRepository = downloadTaskRepository,
        playlistRepository = playlistRepository,
        downloadScheduler = downloadScheduler
    )
}
