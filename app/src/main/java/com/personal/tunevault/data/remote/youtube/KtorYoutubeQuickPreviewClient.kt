package com.personal.tunevault.data.remote.youtube

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DispatcherProvider
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.data.remote.musicbrainz.MusicBrainzHttpClient
import com.personal.tunevault.domain.model.VideoQuickPreview
import com.personal.tunevault.domain.service.YoutubeQuickPreviewGateway
import com.personal.tunevault.domain.util.YoutubeUrlSanitizer
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.timeout
import io.ktor.client.request.accept
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.isSuccess
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Fast HTTP YouTube oEmbed client returning video title, author and thumbnail in ~150-350 ms
 * without spawning a Python/`yt-dlp` process (RN-A02 / ADR-06 Part B.2).
 */
@Singleton
class KtorYoutubeQuickPreviewClient @Inject constructor(
    @param:MusicBrainzHttpClient private val httpClient: HttpClient,
    private val json: Json,
    private val dispatchers: DispatcherProvider
) : YoutubeQuickPreviewGateway {

    override suspend fun fetchQuickPreview(
        canonicalVideoUrl: String
    ): AppResult<VideoQuickPreview, DomainError> {
        val sanitized = when (val result = YoutubeUrlSanitizer.sanitizeOrError(canonicalVideoUrl)) {
            is AppResult.Success -> result.data
            is AppResult.Failure -> return result
        }

        return withContext(dispatchers.io) {
            try {
                val response = httpClient.get(OEMBED_ENDPOINT) {
                    parameter("url", sanitized.canonicalUrl)
                    parameter("format", "json")
                    accept(ContentType.Application.Json)
                    timeout {
                        connectTimeoutMillis = CONNECT_TIMEOUT_MS
                        requestTimeoutMillis = REQUEST_TIMEOUT_MS
                        socketTimeoutMillis = REQUEST_TIMEOUT_MS
                    }
                }

                if (!response.status.isSuccess()) {
                    val code = response.status.value
                    return@withContext if (code == 401 || code == 403 || code == 404) {
                        AppResult.Failure(
                            DomainError.NotFound(
                                "Prévia oEmbed indisponível para este vídeo (HTTP $code)."
                            )
                        )
                    } else {
                        AppResult.Failure(
                            DomainError.Network("Falha na prévia rápida oEmbed (HTTP $code).")
                        )
                    }
                }

                val rawBody = response.bodyAsText()
                val dto = json.decodeFromString<YoutubeOEmbedDto>(rawBody)
                val title = dto.title?.trim().orEmpty()
                if (title.isEmpty()) {
                    return@withContext AppResult.Failure(
                        DomainError.NotFound("Resposta oEmbed sem título.")
                    )
                }

                AppResult.Success(
                    VideoQuickPreview(
                        youtubeId = sanitized.videoId,
                        canonicalUrl = sanitized.canonicalUrl,
                        title = title,
                        uploader = dto.authorName?.trim()?.takeIf { it.isNotEmpty() },
                        thumbnailUrl = dto.thumbnailUrl?.trim()?.takeIf { it.isNotEmpty() }
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpRequestTimeoutException) {
                AppResult.Failure(
                    DomainError.Network(
                        message = "Tempo esgotado na prévia rápida oEmbed.",
                        cause = e
                    )
                )
            } catch (e: Exception) {
                AppResult.Failure(
                    DomainError.Network(
                        message = "Não foi possível obter a prévia rápida oEmbed: ${e.message}",
                        cause = e
                    )
                )
            }
        }
    }

    @Serializable
    private data class YoutubeOEmbedDto(
        val title: String? = null,
        @SerialName("author_name") val authorName: String? = null,
        @SerialName("thumbnail_url") val thumbnailUrl: String? = null
    )

    companion object {
        const val OEMBED_ENDPOINT = "https://www.youtube.com/oembed"
        const val CONNECT_TIMEOUT_MS = 2_000L
        const val REQUEST_TIMEOUT_MS = 2_500L
    }
}
