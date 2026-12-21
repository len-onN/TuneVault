package com.personal.tunevault.core.di

import android.content.Context
import com.personal.tunevault.core.common.DispatcherProvider
import com.personal.tunevault.domain.repository.MediaRepository
import com.personal.tunevault.domain.service.PlaybackController
import com.personal.tunevault.domain.usecase.playback.PlayScopeUseCase
import com.personal.tunevault.playback.controller.ExoPlayerPreviewFactory
import com.personal.tunevault.playback.controller.LocalPreviewPlayerFactory
import com.personal.tunevault.playback.controller.Media3MediaControllerConnector
import com.personal.tunevault.playback.controller.Media3PlayerProvider
import com.personal.tunevault.playback.controller.MediaControllerConnector
import com.personal.tunevault.playback.controller.PlaybackControllerImpl
import com.personal.tunevault.playback.controller.PreviewTransitionController
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class PlaybackBindingsModule {

    @Binds
    @Singleton
    abstract fun bindPlaybackController(
        impl: PlaybackControllerImpl
    ): PlaybackController

    @Binds
    @Singleton
    abstract fun bindMedia3PlayerProvider(
        impl: PlaybackControllerImpl
    ): Media3PlayerProvider
}

@Module
@InstallIn(SingletonComponent::class)
object PlaybackProvidersModule {

    @Provides
    @Singleton
    fun provideMediaControllerConnector(
        @ApplicationContext context: Context
    ): MediaControllerConnector = Media3MediaControllerConnector(context)

    @Provides
    @Singleton
    fun provideLocalPreviewPlayerFactory(
        @ApplicationContext context: Context
    ): LocalPreviewPlayerFactory = ExoPlayerPreviewFactory(context)

    /**
     * Unscoped so each Slicing Studio session owns and releases its dedicated local ExoPlayer.
     */
    @Provides
    fun providePreviewTransitionController(
        playerFactory: LocalPreviewPlayerFactory,
        dispatcherProvider: DispatcherProvider
    ): PreviewTransitionController = PreviewTransitionController(
        playerFactory = playerFactory,
        dispatcherProvider = dispatcherProvider
    )

    @Provides
    fun providePlayScopeUseCase(
        mediaRepository: MediaRepository,
        playbackController: PlaybackController
    ): PlayScopeUseCase = PlayScopeUseCase(
        mediaRepository = mediaRepository,
        playbackController = playbackController
    )
}
