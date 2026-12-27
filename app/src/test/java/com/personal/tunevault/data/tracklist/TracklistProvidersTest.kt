package com.personal.tunevault.data.tracklist

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.data.local.db.mapper.SliceSegmentsSerializer
import com.personal.tunevault.data.remote.musicbrainz.MusicBrainzApiClient
import com.personal.tunevault.data.remote.musicbrainz.MusicBrainzApiClientTest
import com.personal.tunevault.domain.model.DownloadProgress
import com.personal.tunevault.domain.model.DownloadRequest
import com.personal.tunevault.domain.model.ExtractorUpdateStatus
import com.personal.tunevault.domain.model.SegmentSource
import com.personal.tunevault.domain.model.TimeSegment
import com.personal.tunevault.domain.model.TracklistQuery
import com.personal.tunevault.domain.model.VideoChapterInfo
import com.personal.tunevault.domain.model.VideoComment
import com.personal.tunevault.domain.model.VideoInfo
import com.personal.tunevault.domain.service.VideoExtractorGateway
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngineBase
import io.ktor.client.engine.HttpClientEngineConfig
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpProtocolVersion
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import io.ktor.util.date.GMTDate
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.InternalAPI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TracklistProvidersTest {

    @Test
    fun `YoutubeMetadataTracklistProvider prioritizes native chapters over description`() = runTest {
        val provider = YoutubeMetadataTracklistProvider()
        val query = TracklistQuery(
            nativeChapters = listOf(
                TimeSegment("Horizon", 65_000L, 234_000L, SegmentSource.YOUTUBE_NATIVE),
                TimeSegment("Opening Theme", 0L, null, SegmentSource.YOUTUBE_NATIVE)
            ),
            rawDescription = "00:00 Wrong A\n02:00 Wrong B",
            totalDurationMs = 300_000L
        )

        val result = provider.discover(query)

        assertTrue(result is AppResult.Success)
        val candidate = (result as AppResult.Success).data.single()
        assertEquals(SegmentSource.YOUTUBE_NATIVE, candidate.source)
        assertEquals(2, candidate.segments.size)
        assertEquals("Opening Theme", candidate.segments[0].title)
        assertEquals(0L, candidate.segments[0].startMs)
        assertEquals(65_000L, candidate.segments[0].endMs)
        assertEquals("Horizon", candidate.segments[1].title)
    }

    @Test
    fun `YoutubeMetadataTracklistProvider falls back to description when native chapters absent`() = runTest {
        val fakeExtractor = FakeVideoExtractorGateway()
        val provider = YoutubeMetadataTracklistProvider(fakeExtractor)
        val query = TracklistQuery(
            youtubeUrl = "https://m.youtube.com/watch?v=abc123def45&list=RDabc123def45",
            rawDescription = """
                Full album upload!
                00:00 Opening Theme
                01:05 Horizon
                03:54 Drift
            """.trimIndent(),
            totalDurationMs = 600_000L
        )

        val result = provider.discover(query)

        assertTrue(result is AppResult.Success)
        val candidate = (result as AppResult.Success).data.single()
        assertEquals(SegmentSource.YOUTUBE_DESCRIPTION, candidate.source)
        assertEquals(3, candidate.segments.size)
        assertEquals(65_000L, candidate.segments[1].startMs)
        assertEquals(234_000L, candidate.segments[1].endMs)
        // Must stay offline when rawDescription was already supplied.
        assertEquals(0, fakeExtractor.fetchInfoCalls)
    }

    @Test
    fun `YoutubeMetadataTracklistProvider fetches remote metadata only when local data is absent`() = runTest {
        val fakeExtractor = FakeVideoExtractorGateway(
            videoInfoResult = AppResult.Success(
                VideoInfo(
                    youtubeId = "cc0TestVid1",
                    canonicalUrl = "https://www.youtube.com/watch?v=cc0TestVid1",
                    title = "Live Set",
                    durationMs = 300_000L,
                    chapters = listOf(
                        VideoChapterInfo("Intro", 0L, 60_000L),
                        VideoChapterInfo("Main", 60_000L, 300_000L)
                    )
                )
            )
        )
        val provider = YoutubeMetadataTracklistProvider(fakeExtractor)

        val result = provider.discover(
            TracklistQuery(youtubeUrl = "Check this\nhttps://m.youtube.com/watch?v=cc0TestVid1&pp=xyz")
        )

        assertTrue(result is AppResult.Success)
        assertEquals("https://www.youtube.com/watch?v=cc0TestVid1", fakeExtractor.lastInfoUrl)
        val candidate = (result as AppResult.Success).data.single()
        assertEquals(SegmentSource.YOUTUBE_NATIVE, candidate.source)
        assertEquals(2, candidate.segments.size)
    }

    @Test
    fun `YoutubeCommentsTracklistProvider filters valid strictly increasing comments and ranks pinned first`() = runTest {
        val fakeExtractor = FakeVideoExtractorGateway(
            commentsResult = AppResult.Success(
                listOf(
                    VideoComment(
                        id = "c1",
                        author = "@PopularGuy",
                        text = "Best moment is 03:45!!",
                        likeCount = 9_999,
                        isPinned = false
                    ),
                    VideoComment(
                        id = "c2",
                        author = "@OutOfOrder",
                        text = "05:00 Song B\n01:00 Song A",
                        likeCount = 500,
                        isPinned = false
                    ),
                    VideoComment(
                        id = "c3",
                        author = "@RockFan",
                        text = "Tracklist:\n00:00 Opening Theme\n01:05 Horizon\n03:54 Drift",
                        likeCount = 420,
                        isPinned = false
                    ),
                    VideoComment(
                        id = "c4",
                        author = "@ChannelOwner",
                        text = "00:00 Intro\n01:00 Track 1\n04:00 Track 2",
                        likeCount = 12,
                        isPinned = true
                    ),
                    VideoComment(
                        id = "c5",
                        author = "@ZeroLikes",
                        text = "00:00 A\n02:00 B",
                        likeCount = 0,
                        isPinned = false
                    )
                )
            )
        )
        val provider = YoutubeCommentsTracklistProvider(fakeExtractor)

        val result = provider.discover(
            TracklistQuery(
                youtubeUrl = "Open Archive\nhttps://youtu.be/abc123def45?si=tracking",
                totalDurationMs = 600_000L
            )
        )

        assertTrue(result is AppResult.Success)
        assertEquals("https://www.youtube.com/watch?v=abc123def45", fakeExtractor.lastCommentsUrl)
        assertEquals(30, fakeExtractor.lastMaxComments)

        val candidates = (result as AppResult.Success).data
        assertEquals(3, candidates.size)
        // Pinned comment first, then descending likes
        assertTrue(candidates[0].providerLabel.startsWith("Comentário fixado de @ChannelOwner"))
        assertTrue(candidates[0].providerLabel.contains("12 likes"))
        assertTrue(candidates[0].providerLabel.contains("3 faixas"))
        assertTrue(candidates[1].providerLabel.startsWith("Comentário de @RockFan"))
        assertTrue(candidates[1].providerLabel.contains("420 likes"))
        assertTrue(candidates[2].providerLabel.startsWith("Comentário de @ZeroLikes (2 faixas)"))
        assertEquals(SegmentSource.YOUTUBE_COMMENT, candidates[1].source)
    }

    @Test
    fun `YoutubeCommentsTracklistProvider returns typed errors when URL missing or extractor absent`() = runTest {
        val noExtractor = YoutubeCommentsTracklistProvider(videoExtractorGateway = null)
        val extractionFailure = noExtractor.discover(TracklistQuery(youtubeId = "abc123def45"))
        assertTrue(extractionFailure is AppResult.Failure)
        assertTrue((extractionFailure as AppResult.Failure).error is DomainError.Extraction)

        val invalidUrl = noExtractor.discover(TracklistQuery(youtubeUrl = "not a youtube link"))
        assertTrue(invalidUrl is AppResult.Failure)
        assertTrue((invalidUrl as AppResult.Failure).error is DomainError.InvalidInput)
    }

    @Test
    fun `MusicBrainzTracklistProvider accumulates track durations across media and skips incomplete releases`() = runTest {
        val releaseGoodId = "f5093c06-23e3-404f-aeaa-40f72885ee3a"
        val releaseIncompleteId = "b84ee12a-09ef-421b-82de-0441a926375b"

        val client = HttpClient(
            FakeEngine { request ->
                val path = request.url.encodedPath
                val body = when {
                    path.endsWith("/ws/2/release") -> MusicBrainzApiClientTest.SEARCH_RELEASES_JSON
                    path.endsWith(releaseGoodId) -> MusicBrainzApiClientTest.DARK_SIDE_RELEASE_DETAIL_JSON
                    path.endsWith(releaseIncompleteId) -> INCOMPLETE_RELEASE_JSON
                    else -> "{}"
                }
                HttpResponseData(
                    statusCode = HttpStatusCode.OK,
                    requestTime = GMTDate(),
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    version = HttpProtocolVersion.HTTP_1_1,
                    body = ByteReadChannel(body),
                    callContext = Dispatchers.Unconfined + Job()
                )
            }
        ) {
            expectSuccess = false
            install(ContentNegotiation) {
                json(SliceSegmentsSerializer.defaultJson)
            }
        }

        val apiClient = MusicBrainzApiClient(client, clock = { 0L }, delayFn = {})
        val provider = MusicBrainzTracklistProvider(apiClient)

        val result = provider.discover(
            TracklistQuery(artistQuery = "Open Archive", albumQuery = "Open Session Suite")
        )

        assertTrue("Expected Success but got $result", result is AppResult.Success)
        val candidates = (result as AppResult.Success).data
        // Second release had a track with null length and no recording length -> skipped cleanly.
        assertEquals(1, candidates.size)

        val candidate = candidates.single()
        assertEquals(releaseGoodId, candidate.releaseId)
        assertEquals("GB", candidate.country)
        assertEquals("1973", candidate.releaseYear)
        assertEquals("CD", candidate.mediaFormat)
        assertEquals("MusicBrainz: GB 1973 CD (10 faixas)", candidate.providerLabel)
        assertEquals("https://coverartarchive.org/release/$releaseGoodId/front-500", candidate.coverArtUrl)
        assertEquals(SegmentSource.MUSICBRAINZ, candidate.source)
        assertEquals(10, candidate.segments.size)

        // Track 0: 0 -> 65_000
        assertEquals(0L, candidate.segments[0].startMs)
        assertEquals(65_000L, candidate.segments[0].endMs)
        // Track 1: 65_000 -> 234_000
        assertEquals(65_000L, candidate.segments[1].startMs)
        assertEquals(234_000L, candidate.segments[1].endMs)
        // Track 9 ("Closing Theme"): uses recording.length fallback (124_000)
        assertEquals("Closing Theme", candidate.segments[9].title)
        assertEquals(124_000L, candidate.segments[9].durationMs)
        assertEquals(2_553_000L, candidate.segments[9].endMs)
    }

    @Test
    fun `MusicBrainzTracklistProvider handles multi-disc releases and omits cover URL when front is false`() = runTest {
        val client = HttpClient(
            FakeEngine {
                HttpResponseData(
                    statusCode = HttpStatusCode.OK,
                    requestTime = GMTDate(),
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    version = HttpProtocolVersion.HTTP_1_1,
                    body = ByteReadChannel(MULTI_DISC_NO_COVER_JSON),
                    callContext = Dispatchers.Unconfined + Job()
                )
            }
        ) {
            expectSuccess = false
            install(ContentNegotiation) {
                json(SliceSegmentsSerializer.defaultJson)
            }
        }
        val provider = MusicBrainzTracklistProvider(MusicBrainzApiClient(client, clock = { 0L }, delayFn = {}))

        val candidate = provider.buildCandidate(
            SliceSegmentsSerializer.defaultJson.decodeFromString(MULTI_DISC_NO_COVER_JSON)
        )

        requireNotNull(candidate)
        assertEquals("2xCD", candidate.mediaFormat)
        assertEquals("MusicBrainz: US 1979 2xCD (3 faixas)", candidate.providerLabel)
        assertNull(candidate.coverArtUrl)
        assertEquals(3, candidate.segments.size)
        // Disc 2 track 1 continues cumulatively from Disc 1 end (300_000L)
        assertEquals(300_000L, candidate.segments[2].startMs)
        assertEquals(480_000L, candidate.segments[2].endMs)
    }

    @Test
    fun `MusicBrainzTracklistProvider searchReleases performs single HTTP request and maps summaries`() = runTest {
        val paths = mutableListOf<String>()
        val client = HttpClient(
            FakeEngine { request ->
                paths += request.url.encodedPath
                HttpResponseData(
                    statusCode = HttpStatusCode.OK,
                    requestTime = GMTDate(),
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    version = HttpProtocolVersion.HTTP_1_1,
                    body = ByteReadChannel(MusicBrainzApiClientTest.SEARCH_RELEASES_JSON),
                    callContext = Dispatchers.Unconfined + Job()
                )
            }
        ) {
            expectSuccess = false
            install(ContentNegotiation) {
                json(SliceSegmentsSerializer.defaultJson)
            }
        }
        val provider = MusicBrainzTracklistProvider(MusicBrainzApiClient(client, clock = { 0L }, delayFn = {}))

        val result = provider.searchReleases(artist = "Open Archive", album = "Open Session")

        assertTrue("Expected Success but got $result", result is AppResult.Success)
        assertEquals(listOf("/ws/2/release"), paths)
        val summaries = (result as AppResult.Success).data
        assertEquals(2, summaries.size)
        assertEquals("f5093c06-23e3-404f-aeaa-40f72885ee3a", summaries[0].releaseId)
        assertEquals("Open Session Suite", summaries[0].title)
        assertEquals("Open Archive", summaries[0].artistName)
        assertEquals("1973", summaries[0].releaseYear)
        assertEquals("GB", summaries[0].country)
        assertEquals("Vinyl", summaries[0].mediaFormat)
        assertEquals(10, summaries[0].trackCount)
        assertEquals(
            "https://coverartarchive.org/release/f5093c06-23e3-404f-aeaa-40f72885ee3a/front-500",
            summaries[0].coverArtUrl
        )
        assertNull(summaries[1].artistName)
        assertEquals("1994", summaries[1].releaseYear)
        assertEquals("CD", summaries[1].mediaFormat)
    }

    @Test
    fun `MusicBrainzTracklistProvider getReleaseTracklist fetches single release and reports incomplete durations`() = runTest {
        val goodId = "f5093c06-23e3-404f-aeaa-40f72885ee3a"
        val incompleteId = "b84ee12a-09ef-421b-82de-0441a926375b"
        val paths = mutableListOf<String>()
        val client = HttpClient(
            FakeEngine { request ->
                paths += request.url.encodedPath
                val body = if (request.url.encodedPath.endsWith(goodId)) {
                    MusicBrainzApiClientTest.DARK_SIDE_RELEASE_DETAIL_JSON
                } else {
                    INCOMPLETE_RELEASE_JSON
                }
                HttpResponseData(
                    statusCode = HttpStatusCode.OK,
                    requestTime = GMTDate(),
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    version = HttpProtocolVersion.HTTP_1_1,
                    body = ByteReadChannel(body),
                    callContext = Dispatchers.Unconfined + Job()
                )
            }
        ) {
            expectSuccess = false
            install(ContentNegotiation) {
                json(SliceSegmentsSerializer.defaultJson)
            }
        }
        val provider = MusicBrainzTracklistProvider(MusicBrainzApiClient(client, clock = { 0L }, delayFn = {}))

        val goodResult = provider.getReleaseTracklist(goodId)
        assertTrue(goodResult is AppResult.Success)
        assertEquals(listOf("/ws/2/release/$goodId"), paths)
        assertEquals(10, (goodResult as AppResult.Success).data.segments.size)

        val incompleteResult = provider.getReleaseTracklist(incompleteId)
        assertTrue(incompleteResult is AppResult.Failure)
        val err = (incompleteResult as AppResult.Failure).error
        assertTrue(err is DomainError.NotFound)
        assertTrue(err.message.contains("durações completas"))
    }

    @Test
    fun `MusicBrainzTracklistProvider filters DVD Blu-ray CD-ROM media and video tracks`() = runTest {
        val comboId = "22222222-3333-4444-5555-666666666666"
        val paths = mutableListOf<String>()
        val client = HttpClient(
            FakeEngine { request ->
                paths += request.url.encodedPath
                HttpResponseData(
                    statusCode = HttpStatusCode.OK,
                    requestTime = GMTDate(),
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    version = HttpProtocolVersion.HTTP_1_1,
                    body = ByteReadChannel(COMBO_CD_DVD_VIDEO_JSON),
                    callContext = Dispatchers.Unconfined + Job()
                )
            }
        ) {
            expectSuccess = false
            install(ContentNegotiation) {
                json(SliceSegmentsSerializer.defaultJson)
            }
        }
        val provider = MusicBrainzTracklistProvider(MusicBrainzApiClient(client, clock = { 0L }, delayFn = {}))

        val result = provider.inspectReleaseTracklists(comboId, targetAudioDurationMs = 300_000L)

        assertTrue("Expected Success but got $result", result is AppResult.Success)
        assertEquals(listOf("/ws/2/release/$comboId"), paths)
        val inspection = (result as AppResult.Success).data
        assertEquals(false, inspection.isMultiDisc)
        assertEquals(3, inspection.ignoredVideoOrDataTrackCount)
        val candidate = inspection.recommendedCandidate
        assertEquals(listOf("Audio Song 1", "Audio Song 2"), candidate.segments.map { it.title })
        assertEquals(listOf(180_000L, 120_000L), candidate.segments.map { it.referenceDurationMs })
        assertEquals(300_000L, candidate.officialTotalDurationMs)
    }

    @Test
    fun `MusicBrainzTracklistProvider multi-disc inspection recommends best duration match in 1 HTTP call`() = runTest {
        val multiId = "33333333-4444-5555-6666-777777777777"
        val paths = mutableListOf<String>()
        val client = HttpClient(
            FakeEngine { request ->
                paths += request.url.encodedPath
                HttpResponseData(
                    statusCode = HttpStatusCode.OK,
                    requestTime = GMTDate(),
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    version = HttpProtocolVersion.HTTP_1_1,
                    body = ByteReadChannel(MULTI_DISC_NO_COVER_JSON),
                    callContext = Dispatchers.Unconfined + Job()
                )
            }
        ) {
            expectSuccess = false
            install(ContentNegotiation) {
                json(SliceSegmentsSerializer.defaultJson)
            }
        }
        val provider = MusicBrainzTracklistProvider(MusicBrainzApiClient(client, clock = { 0L }, delayFn = {}))

        // Disc 1 = 300s, Disc 2 = 180s, Combined = 480s. Local audio = 182s -> recommends Disc 2 (index 1).
        val result = provider.inspectReleaseTracklists(multiId, targetAudioDurationMs = 182_000L)

        assertTrue(result is AppResult.Success)
        assertEquals(listOf("/ws/2/release/$multiId"), paths)
        val inspection = (result as AppResult.Success).data
        assertTrue(inspection.isMultiDisc)
        assertEquals(3, inspection.candidates.size)
        assertEquals("Disco 1", inspection.candidates[0].discLabel)
        assertEquals("Disco 2", inspection.candidates[1].discLabel)
        assertEquals("Todos os discos (2)", inspection.candidates[2].discLabel)
        assertEquals(1, inspection.recommendedIndex)
        assertEquals(listOf("Disc Two Theme"), inspection.recommendedCandidate.segments.map { it.title })
    }

    @Test
    fun `MusicBrainzTracklistProvider infers 1 missing duration when audio duration suffices and rejects 2 missing`() = runTest {
        val oneMissingId = "44444444-5555-6666-7777-888888888888"
        val twoMissingId = "55555555-6666-7777-8888-999999999999"
        val client = HttpClient(
            FakeEngine { request ->
                val body = if (request.url.encodedPath.endsWith(oneMissingId)) {
                    INCOMPLETE_RELEASE_JSON
                } else {
                    TWO_MISSING_DURATIONS_JSON
                }
                HttpResponseData(
                    statusCode = HttpStatusCode.OK,
                    requestTime = GMTDate(),
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    version = HttpProtocolVersion.HTTP_1_1,
                    body = ByteReadChannel(body),
                    callContext = Dispatchers.Unconfined + Job()
                )
            }
        ) {
            expectSuccess = false
            install(ContentNegotiation) {
                json(SliceSegmentsSerializer.defaultJson)
            }
        }
        val provider = MusicBrainzTracklistProvider(MusicBrainzApiClient(client, clock = { 0L }, delayFn = {}))

        // 1 missing track with targetAudioDurationMs = 200_000 (known = 65_000) -> inferred 135_000ms.
        val inferredResult = provider.inspectReleaseTracklists(oneMissingId, targetAudioDurationMs = 200_000L)
        assertTrue("Expected inferred Success but got $inferredResult", inferredResult is AppResult.Success)
        val cand = (inferredResult as AppResult.Success).data.recommendedCandidate
        assertEquals(1, cand.estimatedTrackCount)
        assertEquals(false, cand.segments[0].isDurationEstimated)
        assertEquals(true, cand.segments[1].isDurationEstimated)
        assertEquals(135_000L, cand.segments[1].referenceDurationMs)
        assertEquals(200_000L, cand.officialTotalDurationMs)

        // 1 missing track with insufficient targetAudioDurationMs -> rejected.
        val tooShortResult = provider.inspectReleaseTracklists(oneMissingId, targetAudioDurationMs = 68_000L)
        assertTrue(tooShortResult is AppResult.Failure)

        // 2 missing tracks even with known audio duration -> rejected with count diagnostic.
        val twoMissingResult = provider.inspectReleaseTracklists(twoMissingId, targetAudioDurationMs = 400_000L)
        assertTrue(twoMissingResult is AppResult.Failure)
        val err = (twoMissingResult as AppResult.Failure).error
        assertTrue(err is DomainError.NotFound)
        assertTrue(err.message.contains("2 de 3"))
    }

    @Test
    fun `RawTextTracklistProvider parses pasted text and returns empty list when blank`() = runTest {
        val provider = RawTextTracklistProvider()

        val emptyResult = provider.discover(TracklistQuery(pastedText = "   "))
        assertTrue(emptyResult is AppResult.Success)
        assertTrue((emptyResult as AppResult.Success).data.isEmpty())

        val pasted = """
            01. Opening Prelude? [00:00]
            02. Quiet Harbor [03:19]
            03. Night Crossing, Pt. 1 - 05:48
        """.trimIndent()
        val result = provider.discover(TracklistQuery(pastedText = pasted, totalDurationMs = 540_000L))
        assertTrue(result is AppResult.Success)
        val candidate = (result as AppResult.Success).data.single()
        assertEquals(SegmentSource.USER_MANUAL, candidate.source)
        assertEquals("Texto colado (3 faixas)", candidate.providerLabel)
        assertEquals("Opening Prelude?", candidate.segments[0].title)
        assertEquals(199_000L, candidate.segments[1].startMs)
        assertEquals(540_000L, candidate.segments[2].endMs)
    }

    private class FakeEngine(
        private val handler: suspend (HttpRequestData) -> HttpResponseData
    ) : HttpClientEngineBase("fake-provider") {
        override val config: HttpClientEngineConfig = HttpClientEngineConfig()
        @OptIn(InternalAPI::class)
        override suspend fun execute(data: HttpRequestData): HttpResponseData = handler(data)
    }

    private class FakeVideoExtractorGateway(
        private val videoInfoResult: AppResult<VideoInfo, DomainError> =
            AppResult.Failure(DomainError.NotFound("unused")),
        private val commentsResult: AppResult<List<VideoComment>, DomainError> =
            AppResult.Success(emptyList())
    ) : VideoExtractorGateway {
        var fetchInfoCalls = 0
        var lastInfoUrl: String? = null
        var lastCommentsUrl: String? = null
        var lastMaxComments: Int? = null

        override suspend fun ensureInitialized(): AppResult<Unit, DomainError> = AppResult.Success(Unit)

        override suspend fun fetchVideoInfo(url: String): AppResult<VideoInfo, DomainError> {
            fetchInfoCalls += 1
            lastInfoUrl = url
            return videoInfoResult
        }

        override suspend fun fetchTopComments(
            url: String,
            maxComments: Int
        ): AppResult<List<VideoComment>, DomainError> {
            lastCommentsUrl = url
            lastMaxComments = maxComments
            return commentsResult
        }

        override fun download(request: DownloadRequest): Flow<DownloadProgress> = emptyFlow()
        override suspend fun cancelProcess(processId: String) = Unit
        override suspend fun updateExtractor(): AppResult<ExtractorUpdateStatus, DomainError> =
            AppResult.Success(ExtractorUpdateStatus(false, null, "noop"))
        override suspend fun getExtractorVersion(): String? = null
    }

    companion object {
        private val INCOMPLETE_RELEASE_JSON = """
            {
              "id": "b84ee12a-09ef-421b-82de-0441a926375b",
              "title": "Open Session Suite",
              "country": "US",
              "date": "1994",
              "media": [
                {
                  "position": 1,
                  "format": "CD",
                  "tracks": [
                    { "position": 1, "title": "Opening Theme", "length": 65000 },
                    { "position": 2, "title": "Horizon", "length": null }
                  ]
                }
              ]
            }
        """.trimIndent()

        private val TWO_MISSING_DURATIONS_JSON = """
            {
              "id": "55555555-6666-7777-8888-999999999999",
              "title": "Incomplete Album",
              "country": "US",
              "date": "2001",
              "media": [
                {
                  "position": 1,
                  "format": "CD",
                  "tracks": [
                    { "position": 1, "title": "Known", "length": 60000 },
                    { "position": 2, "title": "Missing 1", "length": null },
                    { "position": 3, "title": "Missing 2", "length": null }
                  ]
                }
              ]
            }
        """.trimIndent()

        private val COMBO_CD_DVD_VIDEO_JSON = """
            {
              "id": "22222222-3333-4444-5555-666666666666",
              "title": "Deluxe Combo",
              "country": "GB",
              "date": "2005",
              "media": [
                {
                  "position": 1,
                  "format": "CD",
                  "tracks": [
                    { "position": 1, "title": "Audio Song 1", "length": 180000 },
                    { "position": 2, "title": "Bonus Clip", "length": 90000, "recording": { "video": true } },
                    { "position": 3, "title": "Audio Song 2", "length": 120000 }
                  ]
                },
                {
                  "position": 2,
                  "format": "DVD-Video",
                  "tracks": [
                    { "position": 1, "title": "Live Concert Film", "length": 3600000 }
                  ]
                },
                {
                  "position": 3,
                  "format": "CD-ROM",
                  "tracks": [
                    { "position": 1, "title": "Screensaver", "length": 10000 }
                  ]
                }
              ]
            }
        """.trimIndent()

        private val MULTI_DISC_NO_COVER_JSON = """
            {
              "id": "11111111-2222-3333-4444-555555555555",
              "title": "The Wall",
              "country": "US",
              "date": "1979-11-30",
              "cover-art-archive": {
                "artwork": false,
                "count": 0,
                "front": false,
                "back": false
              },
              "media": [
                {
                  "position": 2,
                  "format": "CD",
                  "tracks": [
                    { "position": 1, "title": "Disc Two Theme", "length": 180000 }
                  ]
                },
                {
                  "position": 1,
                  "format": "CD",
                  "tracks": [
                    { "position": 2, "title": "Quiet Harbor", "length": 120000 },
                    { "position": 1, "title": "Opening Prelude?", "length": 180000 }
                  ]
                }
              ]
            }
        """.trimIndent()
    }
}
