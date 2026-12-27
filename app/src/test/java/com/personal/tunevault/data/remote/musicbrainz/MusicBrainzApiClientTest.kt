package com.personal.tunevault.data.remote.musicbrainz

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.data.local.db.mapper.SliceSegmentsSerializer
import com.personal.tunevault.domain.model.DiagnosticCategory
import com.personal.tunevault.domain.model.DiagnosticLogEntry
import com.personal.tunevault.domain.service.DiagnosticLogger
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngineBase
import io.ktor.client.engine.HttpClientEngineConfig
import io.ktor.client.plugins.UserAgent
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpProtocolVersion
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import io.ktor.util.date.GMTDate
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.InternalAPI
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicBrainzApiClientTest {

    @Test
    fun `searchReleases sends mandatory User-Agent, Lucene query, limit, and parses realistic JSON`() = runTest {
        val capturedRequests = mutableListOf<HttpRequestData>()
        val client = createHttpClient(followRedirects = true) { request ->
            capturedRequests += request
            jsonResponse(SEARCH_RELEASES_JSON)
        }
        val api = MusicBrainzApiClient(client, clock = { 1_000L }, delayFn = {})

        val result = api.searchReleases(artist = "Open Archive", album = "Open Session Suite", limit = 5)

        assertTrue("Expected Success but got $result", result is AppResult.Success)
        val releases = (result as AppResult.Success).data
        assertEquals(2, releases.size)
        assertEquals("f5093c06-23e3-404f-aeaa-40f72885ee3a", releases[0].id)
        assertEquals("Open Session Suite", releases[0].title)
        assertEquals("GB", releases[0].country)
        assertEquals("1973-03-01", releases[0].date)
        assertEquals(10, releases[0].trackCount)
        assertEquals("Vinyl", releases[0].media.first().format)

        assertEquals(1, capturedRequests.size)
        val req = capturedRequests.single()
        assertEquals(listOf(MusicBrainzApiClient.USER_AGENT), req.headers.getAll(HttpHeaders.UserAgent))
        assertEquals("application/json", req.headers[HttpHeaders.Accept])
        assertEquals("json", req.url.parameters["fmt"])
        assertEquals("5", req.url.parameters["limit"])
        assertEquals(
            """artist:"Open Archive" AND release:"Open Session Suite"""",
            req.url.parameters["query"]
        )
        assertEquals("/ws/2/release", req.url.encodedPath)
    }

    @Test
    fun `getReleaseDetails hits recordings endpoint and parses track lengths and cover art info`() = runTest {
        val capturedRequests = mutableListOf<HttpRequestData>()
        val client = createHttpClient(followRedirects = true) { request ->
            capturedRequests += request
            jsonResponse(DARK_SIDE_RELEASE_DETAIL_JSON)
        }
        val api = MusicBrainzApiClient(client, clock = { 5_000L }, delayFn = {})

        val result = api.getReleaseDetails("f5093c06-23e3-404f-aeaa-40f72885ee3a")

        assertTrue("Expected Success but got $result", result is AppResult.Success)
        val detail = (result as AppResult.Success).data
        assertEquals("f5093c06-23e3-404f-aeaa-40f72885ee3a", detail.id)
        assertEquals("GB", detail.country)
        assertEquals(true, detail.coverArtArchive?.front)
        assertEquals(1, detail.media.size)
        assertEquals("CD", detail.media[0].format)
        assertEquals(10, detail.media[0].tracks.size)
        assertEquals("Opening Theme", detail.media[0].tracks[0].title)
        assertEquals(65_000L, detail.media[0].tracks[0].length)

        val req = capturedRequests.single()
        assertEquals(MusicBrainzApiClient.USER_AGENT, req.headers[HttpHeaders.UserAgent])
        assertEquals("recordings", req.url.parameters["inc"])
        assertEquals("json", req.url.parameters["fmt"])
        assertEquals("/ws/2/release/f5093c06-23e3-404f-aeaa-40f72885ee3a", req.url.encodedPath)
    }

    @Test
    fun `rate limiter enforces minimum 1250ms interval between sequential and concurrent calls`() = runTest {
        var nowMs = 10_000L
        val recordedDelays = mutableListOf<Long>()
        val callTimestamps = mutableListOf<Long>()
        val client = createHttpClient(followRedirects = true) {
            callTimestamps += nowMs
            nowMs += 100L // simulate 100ms request latency
            jsonResponse(SEARCH_RELEASES_JSON)
        }
        val api = MusicBrainzApiClient(
            httpClient = client,
            clock = { nowMs },
            delayFn = { ms ->
                recordedDelays += ms
                nowMs += ms
            }
        )

        val first = async { api.searchReleases(artist = "Open Archive", album = null) }
        val second = async { api.searchReleases(artist = "Acoustic Commons", album = null) }
        val third = async { api.searchReleases(artist = "Indie Archive", album = null) }
        first.await()
        second.await()
        third.await()

        assertEquals(listOf(1_250L, 1_250L), recordedDelays)
        assertEquals(3, callTimestamps.size)
        assertTrue(callTimestamps[1] - callTimestamps[0] >= MusicBrainzApiClient.MIN_REQUEST_INTERVAL_MS)
        assertTrue(callTimestamps[2] - callTimestamps[1] >= MusicBrainzApiClient.MIN_REQUEST_INTERVAL_MS)

        // Advance clock by 500ms after completion -> should wait only 750ms
        nowMs += 500L
        api.searchReleases(artist = "Synth Commons", album = null)
        assertEquals(750L, recordedDelays.last())

        // Advance clock by 1500ms after completion -> should wait 0ms (no delay recorded)
        val countBefore = recordedDelays.size
        nowMs += 1_500L
        api.searchReleases(artist = "Opeth", album = null)
        assertEquals(countBefore, recordedDelays.size)
    }

    @Test
    fun `searchReleases retries on HTTP 503 with exponential backoff and succeeds`() = runTest {
        var nowMs = 1_000L
        var attempt = 0
        val recordedDelays = mutableListOf<Long>()
        val loggedEntries = mutableListOf<DiagnosticLogEntry>()
        val logger = object : DiagnosticLogger {
            override suspend fun record(entry: DiagnosticLogEntry) {
                loggedEntries += entry
            }
        }
        val client = createHttpClient(followRedirects = true) {
            attempt += 1
            if (attempt <= 2) {
                errorJsonResponse(
                    status = HttpStatusCode.ServiceUnavailable,
                    body = """{"error":"Service busy"}""",
                    extraHeaders = arrayOf(MusicBrainzApiClient.HEADER_RATE_LIMIT_ZONE to "global")
                )
            } else {
                jsonResponse(SEARCH_RELEASES_JSON)
            }
        }
        val api = MusicBrainzApiClient(
            httpClient = client,
            clock = { nowMs },
            delayFn = { ms ->
                recordedDelays += ms
                nowMs += ms
            },
            jitterFn = { 0L },
            diagnosticLogger = logger
        )

        val result = api.searchReleases(artist = "Open Archive", album = "Field Notes")

        assertTrue("Expected Success after retry but got $result", result is AppResult.Success)
        assertEquals(3, attempt)
        assertEquals(listOf(1_500L, 3_000L), recordedDelays)
        assertTrue("Transient retries that eventually succeed must not log errors", loggedEntries.isEmpty())
    }

    @Test
    fun `retry honors Retry-After header on HTTP 429 and enforces minimum spacing floor`() = runTest {
        var nowMs = 1_000L
        var attempt = 0
        val recordedDelays = mutableListOf<Long>()
        val client = createHttpClient(followRedirects = true) {
            attempt += 1
            when (attempt) {
                1 -> errorJsonResponse(
                    status = HttpStatusCode.TooManyRequests,
                    body = """{"error":"Rate limit exceeded"}""",
                    extraHeaders = arrayOf(
                        HttpHeaders.RetryAfter to "4",
                        MusicBrainzApiClient.HEADER_RATE_LIMIT_ZONE to "per-ip"
                    )
                )
                2 -> errorJsonResponse(
                    status = HttpStatusCode.ServiceUnavailable,
                    body = """{"error":"Try again soon"}""",
                    extraHeaders = arrayOf(HttpHeaders.RetryAfter to "0")
                )
                else -> jsonResponse(DARK_SIDE_RELEASE_DETAIL_JSON)
            }
        }
        val api = MusicBrainzApiClient(
            httpClient = client,
            clock = { nowMs },
            delayFn = { ms ->
                recordedDelays += ms
                nowMs += ms
            },
            jitterFn = { 250L }
        )

        val result = api.getReleaseDetails("f5093c06-23e3-404f-aeaa-40f72885ee3a")

        assertTrue("Expected Success after Retry-After retries but got $result", result is AppResult.Success)
        assertEquals(3, attempt)
        assertEquals(listOf(4_000L, MusicBrainzApiClient.MIN_REQUEST_INTERVAL_MS), recordedDelays)
    }

    @Test
    fun `computeRetryDelayMs parses HTTP-date Retry-After headers`() = runTest {
        val nowMs = java.time.ZonedDateTime.parse(
            "Mon, 21 Dec 2026 22:00:00 GMT",
            java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME
        ).toInstant().toEpochMilli()
        val client = createHttpClient(followRedirects = true) { jsonResponse(SEARCH_RELEASES_JSON) }
        val api = MusicBrainzApiClient(client, clock = { nowMs }, delayFn = {}, jitterFn = { 0L })

        val delay = api.computeRetryDelayMs("Mon, 21 Dec 2026 22:00:05 GMT", attempt = 1)
        assertEquals(5_000L, delay)
    }

    @Test
    fun `exhausted 503 retries return diagnostic message with JSON error and X-RateLimit-Zone`() = runTest {
        var nowMs = 0L
        var globalAttempts = 0
        val recordedDelays = mutableListOf<Long>()
        val globalClient = createHttpClient(followRedirects = true) {
            globalAttempts += 1
            errorJsonResponse(
                status = HttpStatusCode.ServiceUnavailable,
                body = """{"error":"Global server overload, please try again"}""",
                extraHeaders = arrayOf(MusicBrainzApiClient.HEADER_RATE_LIMIT_ZONE to "global")
            )
        }
        val globalApi = MusicBrainzApiClient(
            httpClient = globalClient,
            clock = { nowMs },
            delayFn = { ms ->
                recordedDelays += ms
                nowMs += ms
            },
            jitterFn = { 0L }
        )

        val globalErr = globalApi.searchReleases(artist = "Artist", album = "Album")
        assertTrue(globalErr is AppResult.Failure)
        val globalNet = (globalErr as AppResult.Failure).error as DomainError.Network
        assertEquals(503, globalNet.httpCode)
        assertEquals(MusicBrainzApiClient.MAX_ATTEMPTS, globalAttempts)
        assertEquals(listOf(1_500L, 3_000L, 6_000L), recordedDelays)
        assertTrue(globalNet.message.contains("503"))
        assertTrue(globalNet.message.contains("4 tentativas"))
        assertTrue(globalNet.message.contains("global"))
        assertTrue(globalNet.message.contains("Global server overload"))

        var ipAttempts = 0
        val ipClient = createHttpClient(followRedirects = true) {
            ipAttempts += 1
            errorJsonResponse(
                status = HttpStatusCode.ServiceUnavailable,
                body = """{"error":"Your requests are exceeding the allowable rate limit."}""",
                extraHeaders = arrayOf(MusicBrainzApiClient.HEADER_RATE_LIMIT_ZONE to "per-ip")
            )
        }
        val ipLogs = mutableListOf<DiagnosticLogEntry>()
        val ipApi = MusicBrainzApiClient(
            httpClient = ipClient,
            clock = { nowMs },
            delayFn = { ms -> nowMs += ms },
            jitterFn = { 0L },
            diagnosticLogger = object : DiagnosticLogger {
                override suspend fun record(entry: DiagnosticLogEntry) {
                    ipLogs += entry
                }
            }
        )

        val ipErr = ipApi.searchReleases(artist = "Artist", album = "Other")
        assertTrue(ipErr is AppResult.Failure)
        val ipNet = (ipErr as AppResult.Failure).error as DomainError.Network
        assertEquals(MusicBrainzApiClient.MAX_ATTEMPTS, ipAttempts)
        assertTrue(ipNet.message.contains("per-ip"))
        assertTrue(ipNet.message.contains("CGNAT"))
        assertTrue(ipNet.message.contains("allowable rate limit"))
        assertEquals(1, ipLogs.size)
        assertEquals(DiagnosticCategory.MUSICBRAINZ, ipLogs.single().category)
        assertTrue(ipLogs.single().stageOrAttempt.orEmpty().contains("attempt=4/4"))
        assertTrue(ipLogs.single().stageOrAttempt.orEmpty().contains("zone=per-ip"))
        assertTrue(ipLogs.single().technicalDetails.contains("X-RateLimit-Zone=per-ip"))
    }

    @Test
    fun `in-memory TTL cache avoids duplicate calls, expires after TTL, and never caches failures`() = runTest {
        var nowMs = 1_000L
        var networkCalls = 0
        var failNext = false
        val delays = mutableListOf<Long>()
        val client = createHttpClient(followRedirects = true) { request ->
            networkCalls += 1
            if (failNext) {
                failNext = false
                emptyResponse(HttpStatusCode.ServiceUnavailable)
            } else if (request.url.encodedPath == "/ws/2/release") {
                jsonResponse(SEARCH_RELEASES_JSON)
            } else {
                jsonResponse(DARK_SIDE_RELEASE_DETAIL_JSON)
            }
        }
        val api = MusicBrainzApiClient(
            httpClient = client,
            clock = { nowMs },
            delayFn = { ms ->
                delays += ms
                nowMs += ms
            },
            jitterFn = { 0L },
            cacheTtlMs = 10L * 60L * 1_000L
        )

        // First search hits network
        assertTrue(api.searchReleases("Open Archive", "Open Session") is AppResult.Success)
        assertEquals(1, networkCalls)

        // Second search with different case/spacing hits cache immediately (no network, no delay)
        assertTrue(api.searchReleases("  open archive ", "open  session") is AppResult.Success)
        assertEquals(1, networkCalls)
        assertTrue(delays.isEmpty())

        // Release detail cache hit (case-insensitive MBID)
        assertTrue(api.getReleaseDetails("f5093c06-23e3-404f-aeaa-40f72885ee3a") is AppResult.Success)
        assertEquals(2, networkCalls)
        assertTrue(api.getReleaseDetails("F5093C06-23E3-404F-AEAA-40F72885EE3A") is AppResult.Success)
        assertEquals(2, networkCalls)

        // Advance clock by TTL (10 minutes) -> cache expired, hits network again
        nowMs += MusicBrainzApiClient.CACHE_TTL_MS
        assertTrue(api.searchReleases("Open Archive", "Open Session") is AppResult.Success)
        assertEquals(3, networkCalls)
        assertTrue(api.getReleaseDetails("f5093c06-23e3-404f-aeaa-40f72885ee3a") is AppResult.Success)
        assertEquals(4, networkCalls)

        // Failures are never cached (exhausted 503 followed by success)
        val failClient = createHttpClient(followRedirects = true) {
            networkCalls += 1
            if (failNext) {
                emptyResponse(HttpStatusCode.ServiceUnavailable)
            } else {
                jsonResponse(SEARCH_RELEASES_JSON)
            }
        }
        val failApi = MusicBrainzApiClient(
            httpClient = failClient,
            clock = { nowMs },
            delayFn = { ms -> nowMs += ms },
            jitterFn = { 0L }
        )
        failNext = true
        val callsBeforeFail = networkCalls
        assertTrue(failApi.searchReleases("Synth Commons", "Signals") is AppResult.Failure)
        assertEquals(callsBeforeFail + MusicBrainzApiClient.MAX_ATTEMPTS, networkCalls)

        failNext = false
        assertTrue(failApi.searchReleases("Synth Commons", "Signals") is AppResult.Success)
        assertEquals(callsBeforeFail + MusicBrainzApiClient.MAX_ATTEMPTS + 1, networkCalls)
    }

    @Test
    fun `resolveCoverArtUrl follows 307 redirect from Cover Art Archive`() = runTest {
        val mbid = "f5093c06-23e3-404f-aeaa-40f72885ee3a"
        val redirectedUrl = "https://ia800100.us.archive.org/12/items/mbid-$mbid/front-500.jpg"
        val requests = mutableListOf<HttpRequestData>()

        val client = createHttpClient(followRedirects = true) { request ->
            requests += request
            if (request.url.host == "coverartarchive.org") {
                HttpResponseData(
                    statusCode = HttpStatusCode.TemporaryRedirect,
                    requestTime = GMTDate(),
                    headers = headersOf(HttpHeaders.Location, redirectedUrl),
                    version = HttpProtocolVersion.HTTP_1_1,
                    body = ByteReadChannel.Empty,
                    callContext = Dispatchers.Unconfined + Job()
                )
            } else {
                HttpResponseData(
                    statusCode = HttpStatusCode.OK,
                    requestTime = GMTDate(),
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Image.JPEG.toString()),
                    version = HttpProtocolVersion.HTTP_1_1,
                    body = ByteReadChannel.Empty,
                    callContext = Dispatchers.Unconfined + Job()
                )
            }
        }
        val api = MusicBrainzApiClient(client, clock = { 0L }, delayFn = {})

        val result = api.resolveCoverArtUrl(mbid)

        assertTrue("Expected Success but got $result", result is AppResult.Success)
        assertEquals(redirectedUrl, (result as AppResult.Success).data)
        assertEquals(2, requests.size)
        assertEquals(HttpMethod.Head, requests[0].method)
        assertEquals(MusicBrainzApiClient.USER_AGENT, requests[0].headers[HttpHeaders.UserAgent])
        assertEquals(redirectedUrl, requests[1].url.toString())
    }

    @Test
    fun `resolveCoverArtUrl falls back to GET on 405 and returns null on 404`() = runTest {
        val mbid = "a1b2c3d4-e5f6-4789-8012-3456789abcde"
        val methods = mutableListOf<HttpMethod>()
        val client405 = createHttpClient(followRedirects = true) { request ->
            methods += request.method
            if (request.method == HttpMethod.Head) {
                emptyResponse(HttpStatusCode.MethodNotAllowed)
            } else {
                emptyResponse(HttpStatusCode.OK)
            }
        }
        val api405 = MusicBrainzApiClient(client405, clock = { 0L }, delayFn = {})
        val res405 = api405.resolveCoverArtUrl(mbid)
        assertTrue("Expected Success for 405 fallback but got $res405", res405 is AppResult.Success)
        assertEquals(api405.buildCoverArtUrl(mbid), (res405 as AppResult.Success).data)
        assertEquals(listOf(HttpMethod.Head, HttpMethod.Get), methods)

        val client404 = createHttpClient(followRedirects = true) {
            emptyResponse(HttpStatusCode.NotFound)
        }
        val api404 = MusicBrainzApiClient(client404, clock = { 0L }, delayFn = {})
        val res404 = api404.resolveCoverArtUrl(mbid)
        assertTrue("Expected Success(null) for 404 but got $res404", res404 is AppResult.Success)
        assertNull((res404 as AppResult.Success).data)
    }

    @Test
    fun `HTTP errors, blank queries, invalid MBID, and IOException map to typed DomainErrors`() = runTest {
        val client503 = createHttpClient(followRedirects = true) {
            emptyResponse(HttpStatusCode.ServiceUnavailable)
        }
        val api503 = MusicBrainzApiClient(client503, clock = { 0L }, delayFn = {})
        val err503 = api503.searchReleases(artist = "Artist", album = "Album")
        assertTrue("Expected Failure but got $err503", err503 is AppResult.Failure)
        val net503 = (err503 as AppResult.Failure).error as DomainError.Network
        assertEquals("Unexpected 503 error: $net503", 503, net503.httpCode)

        val blankErr = api503.searchReleases(artist = "  ", album = "")
        assertTrue(blankErr is AppResult.Failure)
        assertTrue((blankErr as AppResult.Failure).error is DomainError.InvalidInput)

        val badMbid = api503.getReleaseDetails("../evil")
        assertTrue(badMbid is AppResult.Failure)
        assertTrue((badMbid as AppResult.Failure).error is DomainError.InvalidInput)

        var requests404 = 0

        val client404 = createHttpClient(followRedirects = true) {
            requests404 += 1
            emptyResponse(HttpStatusCode.NotFound)
        }
        val api404 = MusicBrainzApiClient(client404, clock = { 0L }, delayFn = {})
        val err404 = api404.getReleaseDetails("00000000-0000-0000-0000-000000000000")
        assertTrue(err404 is AppResult.Failure)
        assertTrue((err404 as AppResult.Failure).error is DomainError.NotFound)
        assertEquals(1, requests404)

        val clientIo = createHttpClient(followRedirects = true) {
            throw IOException("Network unreachable")
        }
        val apiIo = MusicBrainzApiClient(clientIo, clock = { 0L }, delayFn = {})
        val errIo = apiIo.searchReleases(artist = "Open Archive", album = null)
        assertTrue(errIo is AppResult.Failure)
        assertTrue((errIo as AppResult.Failure).error is DomainError.Network)

        val clientBadJson = createHttpClient(followRedirects = true) {
            jsonResponse("{ invalid json")
        }
        val apiBadJson = MusicBrainzApiClient(clientBadJson, clock = { 0L }, delayFn = {})
        val errBadJson = apiBadJson.searchReleases(artist = "Open Archive", album = null)
        assertTrue(errBadJson is AppResult.Failure)
        assertTrue((errBadJson as AppResult.Failure).error is DomainError.Network)
    }

    @Test
    fun `buildLuceneQuery escapes Lucene special characters`() = runTest {
        val client = createHttpClient(followRedirects = true) { jsonResponse(SEARCH_RELEASES_JSON) }
        val api = MusicBrainzApiClient(client, clock = { 0L }, delayFn = {})

        assertEquals(
            """artist:"LO\/FI" AND release:"Night Session \(Remaster\)"""",
            api.buildLuceneQuery("LO/FI", "Night Session (Remaster)")
        )
        assertEquals("""release:"Field Notes"""", api.buildLuceneQuery(null, "  Field Notes  "))
        assertNull(api.buildLuceneQuery(" ", null))
    }

    private fun createHttpClient(
        followRedirects: Boolean,
        handler: suspend (HttpRequestData) -> HttpResponseData
    ): HttpClient = HttpClient(FakeHttpClientEngine(handler)) {
        expectSuccess = false
        this.followRedirects = followRedirects
        install(UserAgent) {
            agent = MusicBrainzApiClient.USER_AGENT
        }
        install(ContentNegotiation) {
            json(SliceSegmentsSerializer.defaultJson)
        }
    }

    private fun errorJsonResponse(
        status: HttpStatusCode,
        body: String,
        extraHeaders: Array<Pair<String, String>> = emptyArray()
    ): HttpResponseData = HttpResponseData(
        statusCode = status,
        requestTime = GMTDate(),
        headers = headersOf(
            HttpHeaders.ContentType to listOf(ContentType.Application.Json.toString()),
            *extraHeaders.map { (k, v) -> k to listOf(v) }.toTypedArray()
        ),
        version = HttpProtocolVersion.HTTP_1_1,
        body = ByteReadChannel(body),
        callContext = Dispatchers.Unconfined + Job()
    )

    private fun jsonResponse(body: String): HttpResponseData = HttpResponseData(
        statusCode = HttpStatusCode.OK,
        requestTime = GMTDate(),
        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
        version = HttpProtocolVersion.HTTP_1_1,
        body = ByteReadChannel(body),
        callContext = Dispatchers.Unconfined + Job()
    )

    private fun emptyResponse(status: HttpStatusCode): HttpResponseData = HttpResponseData(
        statusCode = status,
        requestTime = GMTDate(),
        headers = headersOf(),
        version = HttpProtocolVersion.HTTP_1_1,
        body = ByteReadChannel.Empty,
        callContext = Dispatchers.Unconfined + Job()
    )

    private class FakeHttpClientEngine(
        private val handler: suspend (HttpRequestData) -> HttpResponseData
    ) : HttpClientEngineBase("fake") {
        override val config: HttpClientEngineConfig = HttpClientEngineConfig()
        @OptIn(InternalAPI::class)
        override suspend fun execute(data: HttpRequestData): HttpResponseData = handler(data)
    }

    companion object {
        val SEARCH_RELEASES_JSON = """
            {
              "created": "2026-12-21T16:00:00.000Z",
              "count": 2,
              "offset": 0,
              "releases": [
                {
                  "id": "f5093c06-23e3-404f-aeaa-40f72885ee3a",
                  "score": 100,
                  "status": "Official",
                  "title": "Open Session Suite",
                  "date": "1973-03-01",
                  "country": "GB",
                  "track-count": 10,
                  "artist-credit": [
                    {
                      "name": "Open Archive",
                      "artist": {
                        "id": "83d91898-7763-47d7-b03b-b92132375c47",
                        "name": "Open Archive",
                        "sort-name": "Open Archive"
                      }
                    }
                  ],
                  "release-group": {
                    "id": "f5093c06-23e3-404f-aeaa-40f72885ee3a",
                    "primary-type": "Album",
                    "first-release-date": "1973-03-01"
                  },
                  "media": [
                    {
                      "format": "Vinyl",
                      "track-count": 10
                    }
                  ]
                },
                {
                  "id": "b84ee12a-09ef-421b-82de-0441a926375b",
                  "score": 96,
                  "status": "Official",
                  "title": "Open Session Suite",
                  "date": "1994",
                  "country": "US",
                  "track-count": 10,
                  "media": [
                    {
                      "format": "CD",
                      "track-count": 10
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val DARK_SIDE_RELEASE_DETAIL_JSON = """
            {
              "id": "f5093c06-23e3-404f-aeaa-40f72885ee3a",
              "title": "Open Session Suite",
              "status": "Official",
              "date": "1973-03-01",
              "country": "GB",
              "cover-art-archive": {
                "artwork": true,
                "count": 4,
                "front": true,
                "back": true
              },
              "media": [
                {
                  "position": 1,
                  "format": "CD",
                  "track-count": 10,
                  "tracks": [
                    { "id": "t1", "number": "1", "position": 1, "title": "Opening Theme", "length": 65000, "recording": { "id": "r1", "title": "Opening Theme", "length": 65000 } },
                    { "id": "t2", "number": "2", "position": 2, "title": "Horizon (Extended)", "length": 169000, "recording": { "id": "r2", "title": "Horizon (Extended)", "length": 169000 } },
                    { "id": "t3", "number": "3", "position": 3, "title": "Drift", "length": 215000 },
                    { "id": "t4", "number": "4", "position": 4, "title": "Nocturne", "length": 413000 },
                    { "id": "t5", "number": "5", "position": 5, "title": "Interlude II", "length": 284000 },
                    { "id": "t6", "number": "6", "position": 6, "title": "Pulse", "length": 382000 },
                    { "id": "t7", "number": "7", "position": 7, "title": "Bridge", "length": 469000 },
                    { "id": "t8", "number": "8", "position": 8, "title": "Variation", "length": 206000 },
                    { "id": "t9", "number": "9", "position": 9, "title": "Coda Part I", "length": 226000 },
                    { "id": "t10", "number": "10", "position": 10, "title": "Closing Theme", "length": null, "recording": { "id": "r10", "title": "Closing Theme", "length": 124000 } }
                  ]
                }
              ]
            }
        """.trimIndent()
    }
}
