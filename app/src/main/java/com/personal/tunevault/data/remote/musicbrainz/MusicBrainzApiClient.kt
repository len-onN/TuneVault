package com.personal.tunevault.data.remote.musicbrainz

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.DiagnosticCategory
import com.personal.tunevault.domain.model.DiagnosticLogEntry
import com.personal.tunevault.domain.model.DiagnosticSeverity
import com.personal.tunevault.domain.service.DiagnosticLogger
import com.personal.tunevault.domain.service.NoOpDiagnosticLogger
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.head
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import java.io.IOException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import javax.inject.Inject
import javax.inject.Qualifier
import javax.inject.Singleton
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class MusicBrainzHttpClient

/**
 * HTTP client for MusicBrainz WS/2 and Cover Art Archive (ADR-03 item 3).
 *
 * Enforces:
 * - Single descriptive `User-Agent` header configured via Ktor's official `UserAgent` plugin
 *   in `TracklistNetworkModule`.
 * - Canonical `/ws/2/release` endpoint without trailing slash redirects.
 * - Strict rate limiting of at least 1,250 ms between MusicBrainz API requests via [Mutex].
 * - Automatic retry (up to 4 attempts) on HTTP `503`/`429`, honoring `Retry-After` or exponential
 *   backoff with jitter, and diagnostic error parsing (`error` JSON + `X-RateLimit-Zone`).
 * - Lightweight in-memory TTL cache (~10 min) guarded by a separate [Mutex] so cache hits never
 *   wait behind network calls.
 * - Cover Art Archive `front-500` URL construction and redirect-aware resolution (`307`).
 */
@Singleton
class MusicBrainzApiClient internal constructor(
    private val httpClient: HttpClient,
    private val clock: () -> Long,
    private val delayFn: suspend (Long) -> Unit,
    private val jitterFn: (Long) -> Long = { maxJitterMs ->
        if (maxJitterMs <= 0L) 0L else Random.nextLong(0L, maxJitterMs + 1L)
    },
    private val cacheTtlMs: Long = CACHE_TTL_MS,
    private val diagnosticLogger: DiagnosticLogger = NoOpDiagnosticLogger
) {
    @Inject
    constructor(
        @MusicBrainzHttpClient httpClient: HttpClient,
        diagnosticLogger: DiagnosticLogger
    ) : this(
        httpClient = httpClient,
        clock = { System.currentTimeMillis() },
        delayFn = { ms -> delay(ms) },
        diagnosticLogger = diagnosticLogger
    )

    private val rateLimitMutex = Mutex()
    private val cacheMutex = Mutex()
    private var lastRequestCompletedAtMs: Long? = null

    private val searchCache = LinkedHashMap<SearchCacheKey, CacheEntry<List<MusicBrainzReleaseSummaryDto>>>()
    private val releaseDetailCache = LinkedHashMap<String, CacheEntry<MusicBrainzReleaseDetailDto>>()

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
        val cacheKey = SearchCacheKey(
            normalizedQuery = luceneQuery.lowercase(),
            limit = safeLimit
        )

        getCached(searchCache, cacheKey)?.let { cached ->
            return AppResult.Success(cached)
        }

        return executeRateLimited(
            operationName = "searchReleases",
            targetLabel = luceneQuery,
            checkCacheInsideLock = { getCached(searchCache, cacheKey) },
            storeCache = { value -> putCached(searchCache, cacheKey, value) },
            request = {
                httpClient.get("$MUSICBRAINZ_BASE_URL/release") {
                    header(HttpHeaders.Accept, JSON_MIME_TYPE)
                    parameter("query", luceneQuery)
                    parameter("limit", safeLimit)
                    parameter("fmt", "json")
                }
            },
            onSuccess = { response ->
                AppResult.Success(response.body<MusicBrainzReleaseSearchResponseDto>().releases)
            }
        )
    }

    suspend fun getReleaseDetails(
        mbid: String
    ): AppResult<MusicBrainzReleaseDetailDto, DomainError> {
        val cleanMbid = sanitizeMbid(mbid)
            ?: return AppResult.Failure(
                DomainError.InvalidInput("Identificador MusicBrainz (MBID) inválido.")
            )

        val cacheKey = cleanMbid.lowercase()
        getCached(releaseDetailCache, cacheKey)?.let { cached ->
            return AppResult.Success(cached)
        }

        return executeRateLimited(
            operationName = "getReleaseDetails",
            targetLabel = cleanMbid,
            checkCacheInsideLock = { getCached(releaseDetailCache, cacheKey) },
            storeCache = { value -> putCached(releaseDetailCache, cacheKey, value) },
            request = {
                httpClient.get("$MUSICBRAINZ_BASE_URL/release/$cleanMbid") {
                    header(HttpHeaders.Accept, JSON_MIME_TYPE)
                    parameter("inc", "recordings")
                    parameter("fmt", "json")
                }
            },
            onNotFound = {
                AppResult.Failure(
                    DomainError.NotFound("Edição não encontrada no MusicBrainz ($cleanMbid).")
                )
            },
            onSuccess = { response ->
                AppResult.Success(response.body<MusicBrainzReleaseDetailDto>())
            }
        )
    }

    fun buildCoverArtUrl(mbid: String): String {
        val cleanMbid = mbid.trim()
        return "$COVER_ART_BASE_URL/$cleanMbid/front-500"
    }

    /**
     * Checks Cover Art Archive for a square `front-500` cover, following `307` redirects.
     * Returns `Success(null)` when no cover exists (`404`).
     * Not gated by the MusicBrainz 1,250 ms host rate limiter.
     */
    suspend fun resolveCoverArtUrl(mbid: String): AppResult<String?, DomainError> {
        val cleanMbid = sanitizeMbid(mbid)
            ?: return AppResult.Failure(
                DomainError.InvalidInput("Identificador MusicBrainz (MBID) inválido.")
            )

        val initialUrl = buildCoverArtUrl(cleanMbid)
        return try {
            val headResponse = httpClient.head(initialUrl)
            if (headResponse.status == HttpStatusCode.MethodNotAllowed) {
                httpClient.prepareGet(initialUrl).execute { getResponse ->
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
        operationName: String,
        targetLabel: String,
        checkCacheInsideLock: suspend () -> T?,
        storeCache: suspend (T) -> Unit,
        request: suspend () -> HttpResponse,
        onSuccess: suspend (HttpResponse) -> AppResult<T, DomainError>,
        onNotFound: (() -> AppResult<T, DomainError>)? = null
    ): AppResult<T, DomainError> = rateLimitMutex.withLock {
        checkCacheInsideLock()?.let { cached ->
            return@withLock AppResult.Success(cached)
        }

        var attempt = 1
        while (true) {
            awaitRateLimitWindow()

            val response = try {
                request()
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                lastRequestCompletedAtMs = clock()
                val error = DomainError.Network(
                    message = "Sem conexão ou tempo esgotado ao consultar MusicBrainz.",
                    cause = e
                )
                diagnosticLogger.record(
                    DiagnosticLogEntry(
                        timestampEpochMs = clock(),
                        severity = DiagnosticSeverity.ERROR,
                        category = DiagnosticCategory.MUSICBRAINZ,
                        operation = operationName,
                        summaryMessage = error.message,
                        technicalDetails = "${e::class.simpleName}: ${e.message ?: "IOException"}\nquery=$targetLabel\nattempts=$attempt",
                        targetUrlOrPath = targetLabel,
                        stageOrAttempt = "attempt=$attempt/$MAX_ATTEMPTS, exception=${e::class.simpleName}"
                    )
                )
                return@withLock AppResult.Failure(error)
            } catch (e: Exception) {
                lastRequestCompletedAtMs = clock()
                val error = DomainError.Network(
                    message = "Erro ao consultar MusicBrainz: ${e.message ?: "desconhecido"}.",
                    cause = e
                )
                diagnosticLogger.record(
                    DiagnosticLogEntry(
                        timestampEpochMs = clock(),
                        severity = DiagnosticSeverity.ERROR,
                        category = DiagnosticCategory.MUSICBRAINZ,
                        operation = operationName,
                        summaryMessage = error.message,
                        technicalDetails = "${e::class.simpleName}: ${e.message ?: "desconhecido"}\nquery=$targetLabel\nattempts=$attempt",
                        targetUrlOrPath = targetLabel,
                        stageOrAttempt = "attempt=$attempt/$MAX_ATTEMPTS, exception=${e::class.simpleName}"
                    )
                )
                return@withLock AppResult.Failure(error)
            }

            val status = response.status
            if (status.isSuccess()) {
                val result = try {
                    onSuccess(response)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: SerializationException) {
                    val error = DomainError.Network(
                        message = "Resposta JSON inválida do MusicBrainz.",
                        cause = e
                    )
                    diagnosticLogger.record(
                        DiagnosticLogEntry(
                            timestampEpochMs = clock(),
                            severity = DiagnosticSeverity.ERROR,
                            category = DiagnosticCategory.MUSICBRAINZ,
                            operation = operationName,
                            summaryMessage = error.message,
                            technicalDetails = "${e::class.simpleName}: ${e.message ?: "SerializationException"}\nquery=$targetLabel",
                            targetUrlOrPath = targetLabel,
                            stageOrAttempt = "attempt=$attempt/$MAX_ATTEMPTS, json_parse_error"
                        )
                    )
                    AppResult.Failure(error)
                } catch (e: Exception) {
                    val error = DomainError.Network(
                        message = "Erro ao processar resposta do MusicBrainz: ${e.message ?: "desconhecido"}.",
                        cause = e
                    )
                    diagnosticLogger.record(
                        DiagnosticLogEntry(
                            timestampEpochMs = clock(),
                            severity = DiagnosticSeverity.ERROR,
                            category = DiagnosticCategory.MUSICBRAINZ,
                            operation = operationName,
                            summaryMessage = error.message,
                            technicalDetails = "${e::class.simpleName}: ${e.message ?: "desconhecido"}\nquery=$targetLabel",
                            targetUrlOrPath = targetLabel,
                            stageOrAttempt = "attempt=$attempt/$MAX_ATTEMPTS, response_parse_error"
                        )
                    )
                    AppResult.Failure(error)
                } finally {
                    lastRequestCompletedAtMs = clock()
                }
                if (result is AppResult.Success) {
                    storeCache(result.data)
                }
                return@withLock result
            }

            if (status == HttpStatusCode.NotFound && onNotFound != null) {
                safeReadBodyText(response)
                lastRequestCompletedAtMs = clock()
                return@withLock onNotFound()
            }

            val rawBody = safeReadBodyText(response)
            lastRequestCompletedAtMs = clock()

            if (status.value in RETRYABLE_STATUS_CODES && attempt < MAX_ATTEMPTS) {
                val retryDelayMs = computeRetryDelayMs(
                    retryAfterHeader = response.headers[HttpHeaders.RetryAfter],
                    attempt = attempt
                )
                delayFn(retryDelayMs)
                attempt += 1
                continue
            }

            val rateLimitZone = response.headers[HEADER_RATE_LIMIT_ZONE]
            val retryAfterHeader = response.headers[HttpHeaders.RetryAfter]
            val error = buildHttpError(
                statusCode = status.value,
                rateLimitZone = rateLimitZone,
                rawBody = rawBody,
                attemptsMade = attempt
            )
            diagnosticLogger.record(
                DiagnosticLogEntry(
                    timestampEpochMs = clock(),
                    severity = DiagnosticSeverity.ERROR,
                    category = DiagnosticCategory.MUSICBRAINZ,
                    operation = operationName,
                    summaryMessage = error.message,
                    technicalDetails = buildString {
                        appendLine("HTTP ${status.value} (attempts=$attempt/$MAX_ATTEMPTS)")
                        appendLine("query=$targetLabel")
                        appendLine("$HEADER_RATE_LIMIT_ZONE=${rateLimitZone ?: "none"}")
                        if (!retryAfterHeader.isNullOrBlank()) {
                            appendLine("Retry-After=$retryAfterHeader")
                        }
                        if (!rawBody.isNullOrBlank()) {
                            appendLine()
                            append(rawBody.trim())
                        }
                    }.trimEnd(),
                    targetUrlOrPath = targetLabel,
                    stageOrAttempt = "attempt=$attempt/$MAX_ATTEMPTS, HTTP ${status.value}, zone=${rateLimitZone ?: "none"}"
                )
            )
            return@withLock AppResult.Failure(error)
        }
        @Suppress("UNREACHABLE_CODE")
        error("Unreachable")
    }

    private suspend fun awaitRateLimitWindow() {
        val lastAt = lastRequestCompletedAtMs ?: return
        val elapsedMs = clock() - lastAt
        val waitMs = (MIN_REQUEST_INTERVAL_MS - elapsedMs).coerceIn(0L, MIN_REQUEST_INTERVAL_MS)
        if (waitMs > 0L) {
            delayFn(waitMs)
        }
    }

    private suspend fun safeReadBodyText(response: HttpResponse): String? = try {
        response.bodyAsText()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    internal fun computeRetryDelayMs(retryAfterHeader: String?, attempt: Int): Long {
        val headerDelayMs = parseRetryAfterMs(retryAfterHeader)
        if (headerDelayMs != null) {
            return headerDelayMs.coerceIn(MIN_REQUEST_INTERVAL_MS, MAX_RETRY_DELAY_MS)
        }
        val exponent = (attempt - 1).coerceIn(0, 4)
        val baseDelayMs = BASE_RETRY_DELAY_MS * (1L shl exponent)
        val jitterMs = jitterFn(MAX_RETRY_JITTER_MS).coerceIn(0L, MAX_RETRY_JITTER_MS)
        return (baseDelayMs + jitterMs).coerceIn(MIN_REQUEST_INTERVAL_MS, MAX_RETRY_DELAY_MS)
    }

    private fun parseRetryAfterMs(rawHeader: String?): Long? {
        val trimmed = rawHeader?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        trimmed.toDoubleOrNull()?.let { seconds ->
            if (seconds.isFinite() && seconds >= 0.0) {
                return (seconds * 1_000.0).toLong()
            }
        }
        return try {
            val targetMs = ZonedDateTime.parse(trimmed, DateTimeFormatter.RFC_1123_DATE_TIME)
                .toInstant()
                .toEpochMilli()
            (targetMs - clock()).coerceAtLeast(0L)
        } catch (_: DateTimeParseException) {
            null
        }
    }

    private fun buildHttpError(
        statusCode: Int,
        rateLimitZone: String?,
        rawBody: String?,
        attemptsMade: Int
    ): DomainError.Network {
        val detail = extractErrorMessage(rawBody)
        val cleanZone = rateLimitZone?.trim()?.takeIf { it.isNotEmpty() }
        val lowerZone = cleanZone?.lowercase()

        val message = buildString {
            if (statusCode in RETRYABLE_STATUS_CODES) {
                val attemptLabel = if (attemptsMade == 1) "1 tentativa" else "$attemptsMade tentativas"
                val diagnosis = when {
                    lowerZone == "global" || lowerZone?.contains("global") == true ->
                        "Sobrecarga global nos servidores do MusicBrainz (X-RateLimit-Zone: $cleanZone)."
                    lowerZone == "per-ip" || lowerZone?.contains("ip") == true ->
                        "Limite por IP atingido no MusicBrainz (X-RateLimit-Zone: $cleanZone — comum em redes compartilhadas/CGNAT)."
                    cleanZone != null ->
                        "Limite de requisições ou sobrecarga no MusicBrainz (X-RateLimit-Zone: $cleanZone)."
                    else ->
                        "MusicBrainz temporariamente indisponível ou sob limite de requisições."
                }
                append("MusicBrainz indisponível (HTTP ")
                append(statusCode)
                append(" após ")
                append(attemptLabel)
                append("): ")
                append(diagnosis)
            } else {
                append("Erro HTTP ")
                append(statusCode)
                append(" ao consultar MusicBrainz.")
            }
            if (detail != null) {
                append(" Detalhe: ")
                append(detail)
            }
            if (statusCode in RETRYABLE_STATUS_CODES) {
                append(" Aguarde alguns segundos ou use YT Descrição/Comentários.")
            }
        }

        return DomainError.Network(
            message = message,
            httpCode = statusCode
        )
    }

    private fun extractErrorMessage(rawBody: String?): String? {
        val body = rawBody?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val jsonError = runCatching {
            errorJson.decodeFromString<MusicBrainzErrorDto>(body).error
        }.getOrNull()
        val cleaned = jsonError?.trim()?.replace(WHITESPACE_REGEX, " ")?.takeIf { it.isNotEmpty() }
            ?: return null
        return if (cleaned.length > MAX_ERROR_DETAIL_LENGTH) {
            cleaned.take(MAX_ERROR_DETAIL_LENGTH - 1) + "…"
        } else {
            cleaned
        }
    }

    private suspend fun <K, V> getCached(
        cache: LinkedHashMap<K, CacheEntry<V>>,
        key: K
    ): V? = cacheMutex.withLock {
        if (cacheTtlMs <= 0L) return@withLock null
        val now = clock()
        val entry = cache[key] ?: return@withLock null
        if (now < entry.expiresAtMs) {
            entry.value
        } else {
            cache.remove(key)
            null
        }
    }

    private suspend fun <K, V> putCached(
        cache: LinkedHashMap<K, CacheEntry<V>>,
        key: K,
        value: V
    ) {
        if (cacheTtlMs <= 0L) return
        cacheMutex.withLock {
            val now = clock()
            val iterator = cache.entries.iterator()
            while (iterator.hasNext()) {
                if (now >= iterator.next().value.expiresAtMs) {
                    iterator.remove()
                }
            }
            cache.remove(key)
            cache[key] = CacheEntry(value = value, expiresAtMs = now + cacheTtlMs)
            while (cache.size > MAX_CACHE_ENTRIES) {
                val oldestKey = cache.entries.firstOrNull()?.key ?: break
                cache.remove(oldestKey)
            }
        }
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

    private data class SearchCacheKey(
        val normalizedQuery: String,
        val limit: Int
    )

    private data class CacheEntry<T>(
        val value: T,
        val expiresAtMs: Long
    )

    companion object {
        const val MUSICBRAINZ_BASE_URL = "https://musicbrainz.org/ws/2"
        const val COVER_ART_BASE_URL = "https://coverartarchive.org/release"
        const val USER_AGENT = "TuneVaultPersonalAndroid/1.0 ( https://local.personal.app )"
        const val HEADER_RATE_LIMIT_ZONE = "X-RateLimit-Zone"
        const val MIN_REQUEST_INTERVAL_MS = 1_250L
        const val MAX_ATTEMPTS = 4
        const val BASE_RETRY_DELAY_MS = 1_500L
        const val MAX_RETRY_JITTER_MS = 400L
        const val MAX_RETRY_DELAY_MS = 30_000L
        const val CACHE_TTL_MS = 10L * 60L * 1_000L
        const val MAX_CACHE_ENTRIES = 50
        const val DEFAULT_SEARCH_LIMIT = 5
        const val MAX_SEARCH_LIMIT = 25

        private const val JSON_MIME_TYPE = "application/json"
        private const val MAX_ERROR_DETAIL_LENGTH = 200
        private val RETRYABLE_STATUS_CODES = setOf(429, 503)
        private val REDIRECT_STATUS_CODES = setOf(301, 302, 303, 307, 308)
        private val WHITESPACE_REGEX = Regex("""\s+""")
        private val LUCENE_ESCAPE_REGEX = Regex("""[+\-&|!(){}\[\]^"~*?:\\/]""")
        private val errorJson = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }
    }
}
