package com.personal.tunevault.data.remote.youtube

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DispatcherProvider
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.data.local.db.mapper.SliceSegmentsSerializer
import com.personal.tunevault.domain.model.toPartialVideoInfo
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngineBase
import io.ktor.client.engine.HttpClientEngineCapability
import io.ktor.client.engine.HttpClientEngineConfig
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.HttpTimeoutCapability
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpProtocolVersion
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.util.date.GMTDate
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.InternalAPI
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KtorYoutubeQuickPreviewClientTest {

    private val testDispatchers = object : DispatcherProvider {
        override val main: CoroutineDispatcher = Dispatchers.Unconfined
        override val io: CoroutineDispatcher = Dispatchers.Unconfined
        override val default: CoroutineDispatcher = Dispatchers.Unconfined
        override val unconfined: CoroutineDispatcher = Dispatchers.Unconfined
    }

    @Test
    fun `fetchQuickPreview parses valid YouTube oEmbed JSON and maps partial VideoInfo`() = runTest {
        val capturedRequests = mutableListOf<HttpRequestData>()
        val client = createHttpClient { request ->
            capturedRequests += request
            jsonResponse(
                """
                {
                  "title": "Open Archive - Nocturne (Official Audio)",
                  "author_name": "Open Archive",
                  "thumbnail_url": "https://i.ytimg.com/vi/abc123def45/hqdefault.jpg"
                }
                """.trimIndent()
            )
        }
        val gateway = KtorYoutubeQuickPreviewClient(
            httpClient = client,
            json = SliceSegmentsSerializer.defaultJson,
            dispatchers = testDispatchers
        )

        val result = gateway.fetchQuickPreview("https://m.youtube.com/watch?v=abc123def45&pp=track")

        assertTrue("Expected Success but got $result", result is AppResult.Success)
        val preview = (result as AppResult.Success).data
        assertEquals("abc123def45", preview.youtubeId)
        assertEquals("https://www.youtube.com/watch?v=abc123def45", preview.canonicalUrl)
        assertEquals("Open Archive - Nocturne (Official Audio)", preview.title)
        assertEquals("Open Archive", preview.uploader)
        assertEquals("https://i.ytimg.com/vi/abc123def45/hqdefault.jpg", preview.thumbnailUrl)

        val partialInfo = preview.toPartialVideoInfo()
        assertTrue(partialInfo.isPartialPreview)
        assertEquals(0L, partialInfo.durationMs)
        assertTrue(partialInfo.chapters.isEmpty())
        assertTrue(partialInfo.availableHeights.isEmpty())
        assertNull(partialInfo.description)

        val req = capturedRequests.single()
        assertEquals("/oembed", req.url.encodedPath)
        assertEquals("https://www.youtube.com/watch?v=abc123def45", req.url.parameters["url"])
        assertEquals("json", req.url.parameters["format"])
        val timeoutConfig = req.getCapabilityOrNull(HttpTimeoutCapability)
        assertEquals(KtorYoutubeQuickPreviewClient.CONNECT_TIMEOUT_MS, timeoutConfig?.connectTimeoutMillis)
        assertEquals(KtorYoutubeQuickPreviewClient.REQUEST_TIMEOUT_MS, timeoutConfig?.requestTimeoutMillis)
    }

    @Test
    fun `fetchQuickPreview handles HTTP 404 and 401 as NotFound without throwing`() = runTest {
        for (status in listOf(HttpStatusCode.NotFound, HttpStatusCode.Unauthorized)) {
            val client = createHttpClient {
                HttpResponseData(
                    statusCode = status,
                    requestTime = GMTDate(),
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Text.Plain.toString()),
                    version = HttpProtocolVersion.HTTP_1_1,
                    body = ByteReadChannel("Unavailable"),
                    callContext = Dispatchers.Unconfined + Job()
                )
            }
            val gateway = KtorYoutubeQuickPreviewClient(
                httpClient = client,
                json = SliceSegmentsSerializer.defaultJson,
                dispatchers = testDispatchers
            )

            val result = gateway.fetchQuickPreview("https://www.youtube.com/watch?v=abc123def45")

            assertTrue("Expected Failure for HTTP ${status.value}", result is AppResult.Failure)
            assertTrue((result as AppResult.Failure).error is DomainError.NotFound)
        }
    }

    @Test
    fun `fetchQuickPreview returns Network failure cleanly on short timeout`() = runTest {
        val client = createHttpClient { request ->
            throw HttpRequestTimeoutException(request)
        }
        val gateway = KtorYoutubeQuickPreviewClient(
            httpClient = client,
            json = SliceSegmentsSerializer.defaultJson,
            dispatchers = testDispatchers
        )

        val result = gateway.fetchQuickPreview("https://www.youtube.com/watch?v=abc123def45")

        assertTrue("Expected Failure on timeout", result is AppResult.Failure)
        assertTrue((result as AppResult.Failure).error is DomainError.Network)
    }

    private fun jsonResponse(body: String): HttpResponseData = HttpResponseData(
        statusCode = HttpStatusCode.OK,
        requestTime = GMTDate(),
        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
        version = HttpProtocolVersion.HTTP_1_1,
        body = ByteReadChannel(body),
        callContext = Dispatchers.Unconfined + Job()
    )

    @OptIn(InternalAPI::class)
    private fun createHttpClient(
        handler: suspend (HttpRequestData) -> HttpResponseData
    ): HttpClient {
        val engine = object : HttpClientEngineBase("test-oembed-engine") {
            override val config: HttpClientEngineConfig = HttpClientEngineConfig()
            override val supportedCapabilities: Set<HttpClientEngineCapability<*>> =
                setOf(HttpTimeoutCapability)

            override suspend fun execute(data: HttpRequestData): HttpResponseData = handler(data)
        }
        return HttpClient(engine) {
            expectSuccess = false
            install(HttpTimeout)
        }
    }
}
