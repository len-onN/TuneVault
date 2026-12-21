package com.personal.tunevault.core.di

import com.personal.tunevault.data.remote.musicbrainz.MusicBrainzHttpClient
import com.personal.tunevault.data.tracklist.MusicBrainzTracklistProvider
import com.personal.tunevault.data.tracklist.RawTextTracklistProvider
import com.personal.tunevault.data.tracklist.YoutubeCommentsTracklistProvider
import com.personal.tunevault.data.tracklist.YoutubeMetadataTracklistProvider
import com.personal.tunevault.domain.repository.ChapterRepository
import com.personal.tunevault.domain.repository.MediaRepository
import com.personal.tunevault.domain.service.ReleaseCatalogGateway
import com.personal.tunevault.domain.service.TracklistProvider
import com.personal.tunevault.domain.service.VideoExtractorGateway
import com.personal.tunevault.domain.usecase.tracklist.DiscoverTracklistsUseCase
import com.personal.tunevault.domain.usecase.tracklist.ExtractOfflineChaptersFromDescriptionUseCase
import dagger.Binds
import dagger.BindsOptionalOf
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.UserAgent
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import com.personal.tunevault.data.remote.musicbrainz.MusicBrainzApiClient
import java.util.Optional
import javax.inject.Singleton
import kotlinx.serialization.json.Json

@Module
@InstallIn(SingletonComponent::class)
object TracklistNetworkModule {

    private const val CONNECT_TIMEOUT_MS = 10_000L
    private const val REQUEST_TIMEOUT_MS = 15_000L
    private const val SOCKET_TIMEOUT_MS = 15_000L

    @Provides
    @Singleton
    @MusicBrainzHttpClient
    fun provideMusicBrainzHttpClient(json: Json): HttpClient = HttpClient(CIO) {
        expectSuccess = false
        followRedirects = true
        install(UserAgent) {
            agent = MusicBrainzApiClient.USER_AGENT
        }
        install(ContentNegotiation) {
            json(json)
        }
        install(HttpTimeout) {
            connectTimeoutMillis = CONNECT_TIMEOUT_MS
            requestTimeoutMillis = REQUEST_TIMEOUT_MS
            socketTimeoutMillis = SOCKET_TIMEOUT_MS
        }
    }
}

/**
 * Declares [VideoExtractorGateway] as optional so Session 05 builds cleanly before
 * Session 06 binds `YtDlpExtractorAdapter` into `SingletonComponent`.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class TracklistOptionalBindingsModule {

    @BindsOptionalOf
    abstract fun bindOptionalVideoExtractorGateway(): VideoExtractorGateway
}

@Module
@InstallIn(SingletonComponent::class)
abstract class TracklistBindingsModule {

    @Binds
    @IntoSet
    abstract fun bindMusicBrainzTracklistProvider(
        impl: MusicBrainzTracklistProvider
    ): TracklistProvider

    @Binds
    abstract fun bindReleaseCatalogGateway(
        impl: MusicBrainzTracklistProvider
    ): ReleaseCatalogGateway

    @Binds
    @IntoSet
    abstract fun bindRawTextTracklistProvider(
        impl: RawTextTracklistProvider
    ): TracklistProvider
}

@Module
@InstallIn(SingletonComponent::class)
object TracklistProvidersModule {

    @Provides
    @IntoSet
    fun provideYoutubeMetadataTracklistProvider(
        optionalExtractor: Optional<VideoExtractorGateway>
    ): TracklistProvider = YoutubeMetadataTracklistProvider(
        videoExtractorGateway = optionalExtractor.orElse(null)
    )

    @Provides
    @IntoSet
    fun provideYoutubeCommentsTracklistProvider(
        optionalExtractor: Optional<VideoExtractorGateway>
    ): TracklistProvider = YoutubeCommentsTracklistProvider(
        videoExtractorGateway = optionalExtractor.orElse(null)
    )

    @Provides
    fun provideDiscoverTracklistsUseCase(
        providers: Set<@JvmSuppressWildcards TracklistProvider>
    ): DiscoverTracklistsUseCase = DiscoverTracklistsUseCase(providers)

    @Provides
    fun provideExtractOfflineChaptersFromDescriptionUseCase(
        mediaRepository: MediaRepository,
        chapterRepository: ChapterRepository
    ): ExtractOfflineChaptersFromDescriptionUseCase =
        ExtractOfflineChaptersFromDescriptionUseCase(
            mediaRepository = mediaRepository,
            chapterRepository = chapterRepository
        )
}
