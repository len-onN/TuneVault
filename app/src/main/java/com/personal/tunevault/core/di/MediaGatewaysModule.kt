package com.personal.tunevault.core.di

import com.personal.tunevault.data.media.ffmpeg.FfmpegAudioSlicerAdapter
import com.personal.tunevault.data.remote.youtube.AndroidYtDlpEngine
import com.personal.tunevault.data.remote.youtube.KtorYoutubeQuickPreviewClient
import com.personal.tunevault.data.remote.youtube.YtDlpEngine
import com.personal.tunevault.data.remote.youtube.YtDlpExtractorAdapter
import com.personal.tunevault.domain.repository.ChapterRepository
import com.personal.tunevault.domain.repository.DownloadTaskRepository
import com.personal.tunevault.domain.repository.MediaRepository
import com.personal.tunevault.domain.repository.PlaylistRepository
import com.personal.tunevault.domain.repository.PreferencesRepository
import com.personal.tunevault.domain.repository.SlicingDraftRepository
import com.personal.tunevault.domain.service.AlbumSliceScheduler
import com.personal.tunevault.domain.service.AudioSlicerGateway
import com.personal.tunevault.domain.service.DiagnosticLogger
import com.personal.tunevault.domain.service.StorageGateway
import com.personal.tunevault.domain.service.VideoExtractorGateway
import com.personal.tunevault.domain.service.YoutubeQuickPreviewGateway
import com.personal.tunevault.domain.usecase.download.DrainDownloadQueueUseCase
import com.personal.tunevault.domain.usecase.download.InspectYoutubePlaylistUseCase
import com.personal.tunevault.domain.usecase.download.InspectYoutubeUrlUseCase
import com.personal.tunevault.domain.usecase.download.RunDownloadTaskUseCase
import com.personal.tunevault.domain.usecase.download.UpdateExtractorUseCase
import com.personal.tunevault.domain.usecase.slice.DetectAudioSilencesUseCase
import com.personal.tunevault.domain.usecase.slice.SaveTimelineAsChaptersUseCase
import com.personal.tunevault.domain.usecase.slice.SliceAlbumUseCase
import com.personal.tunevault.worker.WorkManagerAlbumSliceScheduler
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Binds concrete `yt-dlp` and `FFmpeg` gateways into `SingletonComponent`.
 * Automatically satisfies `Optional<VideoExtractorGateway>` declared in `TracklistModule`.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class MediaGatewaysBindingsModule {

    @Binds
    @Singleton
    abstract fun bindYtDlpEngine(
        impl: AndroidYtDlpEngine
    ): YtDlpEngine

    @Binds
    @Singleton
    abstract fun bindVideoExtractorGateway(
        impl: YtDlpExtractorAdapter
    ): VideoExtractorGateway

    @Binds
    @Singleton
    abstract fun bindYoutubeQuickPreviewGateway(
        impl: KtorYoutubeQuickPreviewClient
    ): YoutubeQuickPreviewGateway

    @Binds
    @Singleton
    abstract fun bindAudioSlicerGateway(
        impl: FfmpegAudioSlicerAdapter
    ): AudioSlicerGateway

    @Binds
    @Singleton
    abstract fun bindAlbumSliceScheduler(
        impl: WorkManagerAlbumSliceScheduler
    ): AlbumSliceScheduler
}

@Module
@InstallIn(SingletonComponent::class)
object MediaWorkflowUseCasesModule {

    @Provides
    fun provideInspectYoutubeUrlUseCase(
        videoExtractorGateway: VideoExtractorGateway
    ): InspectYoutubeUrlUseCase = InspectYoutubeUrlUseCase(videoExtractorGateway)

    @Provides
    fun provideInspectYoutubePlaylistUseCase(
        videoExtractorGateway: VideoExtractorGateway,
        mediaRepository: MediaRepository
    ): InspectYoutubePlaylistUseCase = InspectYoutubePlaylistUseCase(
        videoExtractorGateway = videoExtractorGateway,
        mediaRepository = mediaRepository
    )

    @Provides
    fun provideUpdateExtractorUseCase(
        videoExtractorGateway: VideoExtractorGateway,
        preferencesRepository: PreferencesRepository
    ): UpdateExtractorUseCase = UpdateExtractorUseCase(
        videoExtractorGateway = videoExtractorGateway,
        preferencesRepository = preferencesRepository
    )

    @Provides
    fun provideRunDownloadTaskUseCase(
        videoExtractorGateway: VideoExtractorGateway,
        storageGateway: StorageGateway,
        downloadTaskRepository: DownloadTaskRepository,
        mediaRepository: MediaRepository,
        chapterRepository: ChapterRepository,
        playlistRepository: PlaylistRepository,
        slicingDraftRepository: SlicingDraftRepository,
        preferencesRepository: PreferencesRepository,
        audioSlicerGateway: AudioSlicerGateway,
        diagnosticLogger: DiagnosticLogger
    ): RunDownloadTaskUseCase = RunDownloadTaskUseCase(
        videoExtractorGateway = videoExtractorGateway,
        storageGateway = storageGateway,
        downloadTaskRepository = downloadTaskRepository,
        mediaRepository = mediaRepository,
        chapterRepository = chapterRepository,
        playlistRepository = playlistRepository,
        slicingDraftRepository = slicingDraftRepository,
        preferencesRepository = preferencesRepository,
        audioSlicerGateway = audioSlicerGateway,
        diagnosticLogger = diagnosticLogger
    )

    @Provides
    fun provideDrainDownloadQueueUseCase(
        downloadTaskRepository: DownloadTaskRepository,
        runDownloadTaskUseCase: RunDownloadTaskUseCase
    ): DrainDownloadQueueUseCase = DrainDownloadQueueUseCase(
        downloadTaskRepository = downloadTaskRepository,
        runDownloadTaskUseCase = runDownloadTaskUseCase
    )

    @Provides
    fun provideDetectAudioSilencesUseCase(
        audioSlicerGateway: AudioSlicerGateway
    ): DetectAudioSilencesUseCase = DetectAudioSilencesUseCase(audioSlicerGateway)

    @Provides
    fun provideSliceAlbumUseCase(
        audioSlicerGateway: AudioSlicerGateway,
        mediaRepository: MediaRepository,
        playlistRepository: PlaylistRepository,
        slicingDraftRepository: SlicingDraftRepository,
        storageGateway: StorageGateway
    ): SliceAlbumUseCase = SliceAlbumUseCase(
        audioSlicerGateway = audioSlicerGateway,
        mediaRepository = mediaRepository,
        playlistRepository = playlistRepository,
        slicingDraftRepository = slicingDraftRepository,
        storageGateway = storageGateway
    )

    @Provides
    fun provideSaveTimelineAsChaptersUseCase(
        mediaRepository: MediaRepository,
        chapterRepository: ChapterRepository,
        slicingDraftRepository: SlicingDraftRepository,
        preferencesRepository: PreferencesRepository,
        storageGateway: StorageGateway
    ): SaveTimelineAsChaptersUseCase = SaveTimelineAsChaptersUseCase(
        mediaRepository = mediaRepository,
        chapterRepository = chapterRepository,
        slicingDraftRepository = slicingDraftRepository,
        preferencesRepository = preferencesRepository,
        storageGateway = storageGateway
    )
}
