package com.personal.tunevault.data.remote.musicbrainz

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.head
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.HttpResponse
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import java.io.IOException
import javax.inject.Inject
import javax.inject.Qualifier
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerializationException

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class MusicBrainzHttpClient

/**
 * HTTP client for MusicBrainz WS/2 and Cover Art Archive (ADR-03 item 3).
 *
 * Enforces:
 * - Mandatory descriptive `User-Agent` header on every request.
 * - Strict rate limiting of at least 1,100 ms between MusicBrainz API requests via [Mutex].
 * - Cover Art Archive `front-500` URL construction and redirect-aware resolution (`307`).
 */
@Singleton
class MusicBrainzApiClient internal constructor(
    private val httpClient: HttpClient,
    private val clock: () -> Long,
    private val delayFn: suspend (Long) -> Unit
) {
    @Inject
    constructor(
        @MusicBrainzHttpClient httpClient: HttpClient
    ) : this(
        httpClient = httpClient,
        clock = { System.currentTimeMillis() },
        delayFn = { ms -> delay(ms) }
    )

    private val rateLimitMutex = Mutex()
    private var lastRequestCompletedAtMs: Long? = null

    suspend fun searchReleases(
        artist: String?,
        album: String?,
        limit: Int = DEFAULT_SEARCH_LIMIT
    ): AppResult<List<MusicBrainzReleaseSummaryDto>, DomainError> {
        val luceneQuery = buildLuceneQuery(artist = artist, album = album)
            ?: return AppResult.Failure(
                DomainError.InvalidInput("Informe ao menos o artista ou o álbum para buscar no MusicBrainz.")
            )

        val safeLimit = limit.coerceIn(1, MAX_SEARCH_LIMIT)
        return executeRateLimited {
            val response = httpClient.get("$MUSICBRAINZ_BASE_URL/release/") {
                header(HttpHeaders.UserAgent, USER_AGENT)
                header(HttpHeaders.Accept, JSON_MIME_TYPE)
                parameter("query", luceneQuery)
                parameter("limit", safeLimit)
                parameter("fmt", "json")
            }
            handleJsonResponse(response) {
                response.body<MusicBrainzReleaseSearchResponseDto>().releases
            }
        }
    }

    suspend fun getReleaseDetails(
        mbid: String
    ): AppResult<MusicBrainzReleaseDetailDto, DomainError> {
        val cleanMbid = sanitizeMbid(mbid)
            ?: return AppResult.Failure(
                DomainError.InvalidInput("Identificador MusicBrainz (MBID) inválido.")
            )

        return executeRateLimited {
            val response = httpClient.get("$MUSICBRAINZ_BASE_URL/release/$cleanMbid") {
                header(HttpHeaders.UserAgent, USER_AGENT)
                header(HttpHeaders.Accept, JSON_MIME_TYPE)
                parameter("inc", "recordings")
                parameter("fmt", "json")
            }
            if (response.status == HttpStatusCode.NotFound) {
                return@executeRateLimited AppResult.Failure(
                    DomainError.NotFound("Edição não encontrada no MusicBrainz ($cleanMbid).")
                )
            }
            handleJsonResponse(response) {
                response.body<MusicBrainzReleaseDetailDto>()
            }
        }
    }

    fun buildCoverArtUrl(mbid: String): String {
        val cleanMbid = mbid.trim()
        return "$COVER_ART_BASE_URL/$cleanMbid/front-500"
    }

    /**
     * Checks Cover Art Archive for a square `front-500` cover, following `307` redirects.
     * Returns `Success(null)` when no cover exists (`404`).
     * Not gated by the MusicBrainz 1,100 ms host rate limiter.
     */
    suspend fun resolveCoverArtUrl(mbid: String): AppResult<String?, DomainError> {
        val cleanMbid = sanitizeMbid(mbid)
            ?: return AppResult.Failure(
                DomainError.InvalidInput("Identificador MusicBrainz (MBID) inválido.")
            )

        val initialUrl = buildCoverArtUrl(cleanMbid)
        return try {
            val headResponse = httpClient.head(initialUrl) {
                header(HttpHeaders.UserAgent, USER_AGENT)
            }
            if (headResponse.status == HttpStatusCode.MethodNotAllowed) {
                httpClient.prepareGet(initialUrl) {
                    header(HttpHeaders.UserAgent, USER_AGENT)
                }.execute { getResponse ->
                    mapCoverArtResponse(getResponse, initialUrl)
                }
            } else {
                mapCoverArtResponse(headResponse, initialUrl)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            AppResult.Failure(
                DomainError.Network(
                    message = "Falha de rede ao consultar capa no Cover Art Archive.",
                    cause = e
                )
            )
        } catch (e: Exception) {
            AppResult.Failure(
                DomainError.Network(
                    message = "Erro ao consultar capa no Cover Art Archive: ${e.message ?: "desconhecido"}.",
                    cause = e
                )
            )
        }
    }

    private fun mapCoverArtResponse(
        response: HttpResponse,
        fallbackUrl: String
    ): AppResult<String?, DomainError> {
        val status = response.status
        return when {
            status.isSuccess() -> {
                val resolvedUrl = response.call.request.url.toString().ifBlank { fallbackUrl }
                AppResult.Success(resolvedUrl)
            }
            status == HttpStatusCode.NotFound -> AppResult.Success(null)
            status.value in REDIRECT_STATUS_CODES -> {
                val location = response.headers[HttpHeaders.Location]?.takeIf { it.isNotBlank() }
                AppResult.Success(location ?: fallbackUrl)
            }
            else -> AppResult.Failure(
                DomainError.Network(
                    message = "Erro HTTP ${status.value} ao consultar Cover Art Archive.",
                    httpCode = status.value
                )
            )
        }
    }

    private suspend fun <T> executeRateLimited(
        block: suspend () -> AppResult<T, DomainError>
    ): AppResult<T, DomainError> = rateLimitMutex.withLock {
        val lastAt = lastRequestCompletedAtMs
        if (lastAt != null) {
            val elapsedMs = clock() - lastAt
            val waitMs = (MIN_REQUEST_INTERVAL_MS - elapsedMs).coerceIn(0L, MIN_REQUEST_INTERVAL_MS)
            if (waitMs > 0L) {
                delayFn(waitMs)
            }
        }
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: SerializationException) {
            AppResult.Failure(
                DomainError.Network(
                    message = "Resposta JSON inválida do MusicBrainz.",
                    cause = e
                )
            )
        } catch (e: IOException) {
            AppResult.Failure(
                DomainError.Network(
                    message = "Sem conexão ou tempo esgotado ao consultar MusicBrainz.",
                    cause = e
                )
            )
        } catch (e: Exception) {
            AppResult.Failure(
                DomainError.Network(
                    message = "Erro ao consultar MusicBrainz: ${e.message ?: "desconhecido"}.",
                    cause = e
                )
            )
        } finally {
            lastRequestCompletedAtMs = clock()
        }
    }

    private suspend inline fun <T> handleJsonResponse(
        response: HttpResponse,
        parse: suspend () -> T
    ): AppResult<T, DomainError> {
        if (!response.status.isSuccess()) {
            return AppResult.Failure(
                DomainError.Network(
                    message = "Erro HTTP ${response.status.value} ao consultar MusicBrainz.",
                    httpCode = response.status.value
                )
            )
        }
        return AppResult.Success(parse())
    }

    internal fun buildLuceneQuery(artist: String?, album: String?): String? {
        val cleanArtist = artist?.trim()?.takeIf { it.isNotEmpty() }?.let(::escapeLucenePhrase)
        val cleanAlbum = album?.trim()?.takeIf { it.isNotEmpty() }?.let(::escapeLucenePhrase)
        return when {
            cleanArtist != null && cleanAlbum != null -> "artist:\"$cleanArtist\" AND release:\"$cleanAlbum\""
            cleanAlbum != null -> "release:\"$cleanAlbum\""
            cleanArtist != null -> "artist:\"$cleanArtist\""
            else -> null
        }
    }

    private fun escapeLucenePhrase(input: String): String =
        input
            .replace(WHITESPACE_REGEX, " ")
            .replace(LUCENE_ESCAPE_REGEX) { match -> "\\${match.value}" }

    private fun sanitizeMbid(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.any { it == '/' || it == '\\' || it == '?' || it == '#' || it.isWhitespace() }) {
            return null
        }
        return trimmed
    }

    companion object {
        const val MUSICBRAINZ_BASE_URL = "https://musicbrainz.org/ws/2"
        const val COVER_ART_BASE_URL = "https://coverartarchive.org/release"
        const val USER_AGENT = "TuneVaultPersonalAndroid/1.0 ( https://local.personal.app )"
        const val MIN_REQUEST_INTERVAL_MS = 1_100L
        const val DEFAULT_SEARCH_LIMIT = 5
        const val MAX_SEARCH_LIMIT = 25

        private const val JSON_MIME_TYPE = "application/json"
        private val REDIRECT_STATUS_CODES = setOf(301, 302, 303, 307, 308)
        private val WHITESPACE_REGEX = Regex("""\s+""")
        private val LUCENE_ESCAPE_REGEX = Regex("""[+\-&|!(){}\[\]^"~*?:\\/]""")
    }
}
