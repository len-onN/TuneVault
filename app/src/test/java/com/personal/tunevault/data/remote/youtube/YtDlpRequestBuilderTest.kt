package com.personal.tunevault.data.remote.youtube

import com.personal.tunevault.data.local.db.mapper.SliceSegmentsSerializer
import com.personal.tunevault.domain.model.AudioFormat
import com.personal.tunevault.domain.model.AudioTrackRole
import com.personal.tunevault.domain.model.DownloadMode
import com.personal.tunevault.domain.model.DownloadRequest
import com.personal.tunevault.domain.model.VideoQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YtDlpRequestBuilderTest {

    private val builder = YtDlpRequestBuilder()

    @Test
    fun `buildVideoInfoRequest includes dump-single-json, no-playlist, skip-download and optional flat-playlist`() {
        val request = builder.buildVideoInfoRequest(
            canonicalUrl = "Open Archive\nhttps://m.youtube.com/watch?v=cc0TestVid1&list=RDcc0TestVid1&pp=abc",
            flatPlaylist = true
        )

        assertTrue(request.hasOption("--dump-single-json"))
        assertTrue(request.hasOption("--no-playlist"))
        assertTrue(request.hasOption("--skip-download"))
        assertTrue(request.hasOption("--no-warnings"))
        assertTrue(request.hasOption("--flat-playlist"))

        val command = request.buildCommand()
        assertEquals("https://www.youtube.com/watch?v=cc0TestVid1", command.last())
    }

    @Test
    fun `buildVideoInfoRequest omits flat-playlist when false`() {
        val request = builder.buildVideoInfoRequest(
            canonicalUrl = "https://youtu.be/cc0TestVid1?si=tracking",
            flatPlaylist = false
        )

        assertFalse(request.hasOption("--flat-playlist"))
        assertEquals("https://www.youtube.com/watch?v=cc0TestVid1", request.buildCommand().last())
    }

    @Test
    fun `buildTopCommentsRequest uses ADR-03 bounded max_comments extractor args`() {
        val request = builder.buildTopCommentsRequest(
            canonicalUrl = "https://m.youtube.com/watch?v=abc123def45",
            maxComments = 30
        )

        assertTrue(request.hasOption("--dump-single-json"))
        assertTrue(request.hasOption("--skip-download"))
        assertTrue(request.hasOption("--write-comments"))
        assertEquals(
            "youtube:comment_sort=top;max_comments=30,15,0,0",
            request.getOption("--extractor-args")
        )
    }

    @Test
    fun `buildTopCommentsRequest clamps extreme maxComments values`() {
        val tooHigh = builder.buildTopCommentsRequest("https://youtu.be/abc123def45", maxComments = 500)
        assertEquals(
            "youtube:comment_sort=top;max_comments=100,50,0,0",
            tooHigh.getOption("--extractor-args")
        )

        val tooLow = builder.buildTopCommentsRequest("https://youtu.be/abc123def45", maxComments = 0)
        assertEquals(
            "youtube:comment_sort=top;max_comments=1,1,0,0",
            tooLow.getOption("--extractor-args")
        )
    }

    @Test
    fun `buildDownloadRequest configures VIDEO mode with requested height and mp4 merge`() {
        val request = builder.buildDownloadRequest(
            DownloadRequest(
                processId = "dl_1",
                url = "https://m.youtube.com/watch?v=abc123def45&pp=xyz",
                mode = DownloadMode.VIDEO,
                outputDirectoryPath = "/data/cache/downloads/dl_1/",
                videoQuality = VideoQuality.P1080
            )
        )

        assertTrue(request.hasOption("--no-playlist"))
        assertTrue(request.hasOption("--write-info-json"))
        assertEquals("3", request.getOption("--retries"))
        assertEquals("3", request.getOption("--fragment-retries"))
        assertEquals("4", request.getOption("--concurrent-fragments"))
        assertFalse(request.hasOption("--load-info-json"))
        assertNull(request.getOption("--extractor-args"))
        assertEquals("mp4", request.getOption("--merge-output-format"))
        val videoSelector = request.getOption("-f").orEmpty()
        assertTrue(videoSelector.contains("height<=1080"))
        assertTrue(videoSelector.contains("bestaudio[ext=m4a][abr>=96][format_id!*=-drc]"))
        assertTrue(videoSelector.contains("bestaudio[ext=m4a]${YtDlpRequestBuilder.NO_LOW_OR_DRC}"))
        assertTrue(videoSelector.contains("bestaudio${YtDlpRequestBuilder.NO_LOW_OR_DRC}"))
        assertEquals(
            "/data/cache/downloads/dl_1/${YtDlpRequestBuilder.OUTPUT_TEMPLATE}",
            request.getOption("-o")
        )
        assertNull(request.getOption("--download-sections"))
    }

    @Test
    fun `buildDownloadRequest enables concurrent fragments and forbids load-info-json across all modes`() {
        val requests = listOf(
            DownloadRequest("p1", "https://www.youtube.com/watch?v=abc123def45", DownloadMode.VIDEO, "/tmp/d1", VideoQuality.P720),
            DownloadRequest("p2", "https://www.youtube.com/watch?v=abc123def45", DownloadMode.SINGLE_AUDIO, "/tmp/d2", audioFormat = AudioFormat.AUTO),
            DownloadRequest("p3", "https://www.youtube.com/watch?v=abc123def45", DownloadMode.SINGLE_AUDIO, "/tmp/d3", audioFormat = AudioFormat.M4A),
            DownloadRequest("p4", "https://www.youtube.com/watch?v=abc123def45", DownloadMode.ALBUM_TO_SLICE, "/tmp/d4", audioFormat = AudioFormat.OPUS)
        ).map { builder.buildDownloadRequest(it) }

        requests.forEach { ytReq ->
            assertEquals("4", ytReq.getOption("--concurrent-fragments"))
            assertFalse(ytReq.hasOption("--load-info-json"))
        }
    }

    @Test
    fun `buildDownloadRequest applies multi-tier anti-48k anti-DRC selectors and universal audio-quality 0`() {
        val autoRequest = builder.buildDownloadRequest(
            DownloadRequest(
                processId = "dl_auto",
                url = "https://www.youtube.com/watch?v=abc123def45",
                mode = DownloadMode.SINGLE_AUDIO,
                outputDirectoryPath = "/tmp/dl",
                audioFormat = AudioFormat.AUTO
            )
        )
        assertEquals(YtDlpRequestBuilder.AUDIO_BEST_NATIVE_SELECTOR, autoRequest.getOption("-f"))
        assertEquals("best", autoRequest.getOption("--audio-format"))
        assertEquals("0", autoRequest.getOption("--audio-quality"))
        assertTrue(autoRequest.hasOption("-x"))
        assertTrue(autoRequest.getOption("-f").orEmpty().contains("[abr>=96]"))
        assertTrue(autoRequest.getOption("-f").orEmpty().contains(YtDlpRequestBuilder.NO_LOW_OR_DRC))

        val m4aRequest = builder.buildDownloadRequest(
            request = DownloadRequest(
                processId = "dl_m4a",
                url = "https://www.youtube.com/watch?v=abc123def45",
                mode = DownloadMode.SINGLE_AUDIO,
                outputDirectoryPath = "/tmp/dl",
                audioFormat = AudioFormat.M4A
            ),
            youtubePlayerClientsOverride = "android_vr,web_safari,web_embedded"
        )
        assertEquals(YtDlpRequestBuilder.AUDIO_M4A_SELECTOR, m4aRequest.getOption("-f"))
        assertEquals("m4a", m4aRequest.getOption("--audio-format"))
        assertEquals("0", m4aRequest.getOption("--audio-quality"))
        assertEquals(
            "youtube:player_client=android_vr,web_safari,web_embedded",
            m4aRequest.getOption("--extractor-args")
        )

        val opusRequest = builder.buildDownloadRequest(
            DownloadRequest(
                processId = "dl_opus",
                url = "https://www.youtube.com/watch?v=abc123def45",
                mode = DownloadMode.ALBUM_TO_SLICE,
                outputDirectoryPath = "/tmp/dl",
                audioFormat = AudioFormat.OPUS
            )
        )
        assertEquals(YtDlpRequestBuilder.AUDIO_BEST_NATIVE_SELECTOR, opusRequest.getOption("-f"))
        assertEquals("opus", opusRequest.getOption("--audio-format"))
        assertEquals("0", opusRequest.getOption("--audio-quality"))
        assertNull(opusRequest.getOption("--extractor-args"))

        val mp3Request = builder.buildDownloadRequest(
            DownloadRequest(
                processId = "dl_mp3",
                url = "https://www.youtube.com/watch?v=abc123def45",
                mode = DownloadMode.SINGLE_AUDIO,
                outputDirectoryPath = "/tmp/dl",
                audioFormat = AudioFormat.MP3
            )
        )
        assertEquals(YtDlpRequestBuilder.AUDIO_BEST_NATIVE_SELECTOR, mp3Request.getOption("-f"))
        assertEquals("mp3", mp3Request.getOption("--audio-format"))
        assertEquals("0", mp3Request.getOption("--audio-quality"))

        val infoOverride = builder.buildVideoInfoRequest(
            canonicalUrl = "https://www.youtube.com/watch?v=abc123def45",
            youtubePlayerClientsOverride = "web_safari,mweb,tv"
        )
        assertEquals(
            "youtube:player_client=web_safari,mweb,tv",
            infoOverride.getOption("--extractor-args")
        )
    }

    @Test
    fun `buildDownloadRequest configures SINGLE_AUDIO formats and download-sections trimming without force-keyframes`() {
        val opusRequest = builder.buildDownloadRequest(
            DownloadRequest(
                processId = "dl_2",
                url = "https://www.youtube.com/watch?v=abc123def45",
                mode = DownloadMode.SINGLE_AUDIO,
                outputDirectoryPath = "/tmp/dl",
                audioFormat = AudioFormat.OPUS,
                trimStartMs = 65_500L,
                trimEndMs = 180_000L
            )
        )

        assertEquals("opus", opusRequest.getOption("--audio-format"))
        assertEquals("0", opusRequest.getOption("--audio-quality"))
        assertTrue(opusRequest.hasOption("-x"))
        assertTrue(opusRequest.hasOption("--embed-thumbnail"))
        assertEquals("*65.5-180", opusRequest.getOption("--download-sections"))
        assertFalse(opusRequest.hasOption("--force-keyframes-at-cuts"))

        val mp3OpenEnd = builder.buildDownloadRequest(
            DownloadRequest(
                processId = "dl_3",
                url = "https://www.youtube.com/watch?v=abc123def45",
                mode = DownloadMode.SINGLE_AUDIO,
                outputDirectoryPath = "/tmp/dl",
                audioFormat = AudioFormat.MP3,
                trimStartMs = 12_000L,
                trimEndMs = null
            )
        )

        assertEquals("mp3", mp3OpenEnd.getOption("--audio-format"))
        assertEquals("0", mp3OpenEnd.getOption("--audio-quality"))
        assertEquals("*12-inf", mp3OpenEnd.getOption("--download-sections"))
        assertFalse(mp3OpenEnd.hasOption("--force-keyframes-at-cuts"))
    }

    @Test
    fun `buildDownloadRequest configures ALBUM_TO_SLICE without embedding thumbnail twice`() {
        val request = builder.buildDownloadRequest(
            DownloadRequest(
                processId = "alb_1",
                url = "https://www.youtube.com/watch?v=abc123def45",
                mode = DownloadMode.ALBUM_TO_SLICE,
                outputDirectoryPath = "/files/album_sources/alb_1",
                audioFormat = AudioFormat.M4A
            )
        )

        assertEquals("m4a", request.getOption("--audio-format"))
        assertTrue(request.hasOption("--write-thumbnail"))
        assertTrue(request.hasOption("--write-info-json"))
        assertFalse(request.hasOption("--embed-thumbnail"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `buildDownloadRequest rejects invalid trim interval`() {
        builder.buildDownloadRequest(
            DownloadRequest(
                processId = "bad",
                url = "https://www.youtube.com/watch?v=abc123def45",
                mode = DownloadMode.SINGLE_AUDIO,
                outputDirectoryPath = "/tmp/dl",
                trimStartMs = 10_000L,
                trimEndMs = 5_000L
            )
        )
    }

    @Test
    fun `YtDlpJsonParser parses chapters, filtered video heights, description and pinned comments`() {
        val json = SliceSegmentsSerializer.defaultJson
        val rawOutput = """
            [debug] ignoring warning line
            {
              "id": "abc123def45",
              "webpage_url": "https://www.youtube.com/watch?v=abc123def45",
              "title": "Open Session Full Album",
              "uploader": "Archive Archive",
              "duration": 2553.5,
              "thumbnail": "https://i.ytimg.com/vi/abc123def45/hqdefault.jpg",
              "description": "00:00 Opening Theme\n01:05 Horizon",
              "formats": [
                { "height": null, "vcodec": "none" },
                { "height": 360, "vcodec": "avc1" },
                { "height": 1080, "vcodec": "vp9" },
                { "height": 720, "vcodec": "none" },
                { "height": 1080, "vcodec": "av01" }
              ],
              "chapters": [
                { "title": "Horizon", "start_time": 65.0, "end_time": 234.0 },
                { "title": "Opening Theme", "start_time": 0.0, "end_time": 65.0 }
              ],
              "comments": [
                { "id": "c1", "author": "@Owner", "text": "00:00 A\n01:00 B", "like_count": 42, "is_pinned": true },
                { "id": "c2", "author": "@Blank", "text": "   ", "like_count": 9 }
              ]
            }
        """.trimIndent()

        val info = YtDlpJsonParser.parseVideoInfo(
            rawJson = rawOutput,
            fallbackCanonicalUrl = "https://www.youtube.com/watch?v=abc123def45",
            fallbackYoutubeId = "abc123def45",
            json = json
        )
        assertEquals("abc123def45", info.youtubeId)
        assertEquals("Open Session Full Album", info.title)
        assertEquals("Archive Archive", info.uploader)
        assertEquals(2_553_500L, info.durationMs)
        assertEquals(listOf(1080, 360), info.availableHeights)
        assertEquals(2, info.chapters.size)
        assertEquals("Opening Theme", info.chapters[0].title)
        assertEquals(0L, info.chapters[0].startMs)
        assertEquals(65_000L, info.chapters[0].endMs)
        assertEquals("00:00 Opening Theme\n01:05 Horizon", info.description)

        val comments = YtDlpJsonParser.parseComments(rawOutput, json)
        assertEquals(1, comments.size)
        assertEquals("@Owner", comments[0].author)
        assertEquals(42, comments[0].likeCount)
        assertTrue(comments[0].isPinned)
    }

    @Test
    fun `YtDlpJsonParser extracts selected audio stream fields acodec abr tbr asr and format_id`() {
        val json = SliceSegmentsSerializer.defaultJson
        val audioOnlyJson = """
            {
              "id": "abc123def45",
              "title": "High Fidelity Track",
              "duration": 240.0,
              "acodec": "opus",
              "vcodec": "none",
              "abr": 156.4,
              "tbr": 158.0,
              "asr": 48000,
              "format_id": "251"
            }
        """.trimIndent()

        val parsed = YtDlpJsonParser.parseVideoInfo(
            rawJson = audioOnlyJson,
            fallbackCanonicalUrl = "https://www.youtube.com/watch?v=abc123def45",
            fallbackYoutubeId = "abc123def45",
            json = json
        )
        assertEquals("opus", parsed.selectedAudioCodec)
        assertEquals(156.4, parsed.selectedAudioBitrateKbps!!, 0.01)
        assertEquals(158.0, parsed.selectedTotalBitrateKbps!!, 0.01)
        assertEquals(48_000, parsed.selectedAudioSampleRateHz)
        assertEquals("251", parsed.selectedFormatId)
        assertEquals("none", parsed.selectedVideoCodec)
    }

    @Test
    fun `buildPlaylistInfoRequest configures flat-playlist yes-playlist and playlist-end max plus 1`() {
        val request = builder.buildPlaylistInfoRequest(
            canonicalPlaylistUrl = "https://music.youtube.com/playlist?list=OLAK5uy_abc123456&si=track",
            maxEntries = 100
        )

        assertTrue(request.hasOption("--dump-single-json"))
        assertTrue(request.hasOption("--flat-playlist"))
        assertTrue(request.hasOption("--yes-playlist"))
        assertTrue(request.hasOption("--skip-download"))
        assertTrue(request.hasOption("--no-warnings"))
        assertEquals("101", request.getOption("--playlist-end"))
        assertEquals(
            "https://www.youtube.com/playlist?list=OLAK5uy_abc123456",
            request.buildCommand().last()
        )
    }

    @Test
    fun `parsePlaylistInfo filters unavailable entries, tracks truncation and sums durations`() {
        val json = SliceSegmentsSerializer.defaultJson
        val rawOutput = """
            {
              "id": "OLAK5uy_abc123456",
              "title": "Album - Open Session",
              "uploader": "Open Archive - Topic",
              "playlist_count": 5,
              "thumbnails": [
                { "url": "https://img/small.jpg", "width": 120, "height": 90 },
                { "url": "https://img/large.jpg", "width": 640, "height": 480 }
              ],
              "entries": [
                { "id": "vid00000001", "title": "Opening Theme", "duration": 65.0 },
                { "id": "vid00000002", "title": "[Private video]", "duration": 100.0 },
                { "id": "vid00000003", "title": "[Deleted video]" },
                { "id": "invalid_short", "title": "Broken entry" },
                { "id": "vid00000004", "title": "Horizon", "duration": 169.5, "availability": "public" },
                { "id": "vid00000005", "title": "Extra beyond max", "duration": 90.0 }
              ]
            }
        """.trimIndent()

        val parsed = YtDlpJsonParser.parsePlaylistInfo(
            rawJson = rawOutput,
            fallbackCanonicalUrl = "https://www.youtube.com/playlist?list=OLAK5uy_abc123456",
            fallbackPlaylistId = "OLAK5uy_abc123456",
            maxEntries = 5,
            json = json
        )

        assertEquals("OLAK5uy_abc123456", parsed.playlistId)
        assertEquals("Album - Open Session", parsed.title)
        assertEquals("Open Archive - Topic", parsed.uploader)
        assertEquals("https://img/large.jpg", parsed.thumbnailUrl)
        assertTrue(parsed.isTruncated)
        assertEquals(3, parsed.unavailableCount)
        assertEquals(2, parsed.entries.size)
        assertEquals("vid00000001", parsed.entries[0].youtubeId)
        assertEquals(1, parsed.entries[0].index)
        assertEquals("vid00000004", parsed.entries[1].youtubeId)
        assertEquals(2, parsed.entries[1].index)
        assertEquals(234_500L, parsed.totalDurationMs)
    }

    @Test
    fun `parseVideoInfo returns empty availableAudioTracks for single-language video`() {
        val json = SliceSegmentsSerializer.defaultJson
        val rawJson = """
            {
              "id": "single00001",
              "title": "Single Language Video",
              "duration": 180.0,
              "formats": [
                { "format_id": "251", "vcodec": "none", "acodec": "opus", "abr": 155.0, "language": "en", "format_note": "medium" },
                { "format_id": "140", "vcodec": "none", "acodec": "mp4a.40.2", "abr": 129.0, "language": "en", "format_note": "medium" },
                { "format_id": "139", "vcodec": "none", "acodec": "mp4a.40.5", "abr": 48.0, "language": "en", "format_note": "low" },
                { "format_id": "251-drc", "vcodec": "none", "acodec": "opus", "abr": 140.0, "language": "en", "format_note": "medium, DRC" }
              ]
            }
        """.trimIndent()

        val parsed = YtDlpJsonParser.parseVideoInfo(
            rawJson = rawJson,
            fallbackCanonicalUrl = "https://www.youtube.com/watch?v=single00001",
            fallbackYoutubeId = "single00001",
            json = json
        )

        assertTrue(parsed.availableAudioTracks.isEmpty())
        assertFalse(parsed.hasMultipleAudioTracks)
    }

    @Test
    fun `parseVideoInfo deduplicates DASH HLS dubs auto-dubs descriptive and drops orphan original`() {
        val json = SliceSegmentsSerializer.defaultJson
        val rawJson = """
            {
              "id": "multi000001",
              "title": "Multi-Audio Video",
              "duration": 600.0,
              "formats": [
                { "format_id": "251-0", "vcodec": "none", "acodec": "opus", "abr": 152.0, "language": "en-US", "language_preference": 10, "format_note": "English original" },
                { "format_id": "234-0", "vcodec": "none", "acodec": "mp4a.40.2", "tbr": 129.0, "language": "en-US" },
                { "format_id": "140-orphan", "vcodec": "none", "acodec": "mp4a.40.2", "abr": 128.0, "language": null, "format_note": "original" },
                { "format_id": "251-1", "vcodec": "none", "acodec": "opus", "abr": 145.0, "language": "pt-BR", "language_preference": -1, "format_note": "Portuguese (Brazil)" },
                { "format_id": "140-2", "vcodec": "none", "acodec": "mp4a.40.2", "abr": 128.0, "language": "es", "language_preference": -1, "format_note": "Spanish (auto-dubbed)" },
                { "format_id": "140-3", "vcodec": "none", "acodec": "mp4a.40.2", "abr": 128.0, "language": "en-US", "language_preference": -1, "format_note": "English (descriptive)" }
              ]
            }
        """.trimIndent()

        val parsed = YtDlpJsonParser.parseVideoInfo(
            rawJson = rawJson,
            fallbackCanonicalUrl = "https://www.youtube.com/watch?v=multi000001",
            fallbackYoutubeId = "multi000001",
            json = json
        )

        assertTrue(parsed.hasMultipleAudioTracks)
        assertEquals(4, parsed.availableAudioTracks.size)
        assertEquals(
            listOf("Inglês (Original)", "Português (BR)", "Espanhol (IA)", "Inglês (Descritivo)"),
            parsed.availableAudioTracks.map { it.shortChipLabel }
        )
        assertEquals(
            listOf("orig:en-US", "dub:pt-BR", "autodub:es", "desc:en-US"),
            parsed.availableAudioTracks.map { it.selectionKey }
        )
        assertEquals(
            listOf(
                AudioTrackRole.ORIGINAL,
                AudioTrackRole.DUBBED,
                AudioTrackRole.AUTO_DUBBED,
                AudioTrackRole.DESCRIPTIVE
            ),
            parsed.availableAudioTracks.map { it.role }
        )
    }

    @Test
    fun `parseVideoInfo preserves untagged original track as orig when only dubs have language`() {
        val json = SliceSegmentsSerializer.defaultJson
        val rawJson = """
            {
              "id": "origNull001",
              "title": "Untagged Original Video",
              "duration": 300.0,
              "formats": [
                { "format_id": "140-0", "vcodec": "none", "acodec": "mp4a.40.2", "abr": 128.0, "language": null, "language_preference": 10 },
                { "format_id": "140-1", "vcodec": "none", "acodec": "mp4a.40.2", "abr": 128.0, "language": "pt-BR", "language_preference": -1 }
              ]
            }
        """.trimIndent()

        val parsed = YtDlpJsonParser.parseVideoInfo(
            rawJson = rawJson,
            fallbackCanonicalUrl = "https://www.youtube.com/watch?v=origNull001",
            fallbackYoutubeId = "origNull001",
            json = json
        )

        assertTrue(parsed.hasMultipleAudioTracks)
        assertEquals(listOf("orig", "dub:pt-BR"), parsed.availableAudioTracks.map { it.selectionKey })
        assertEquals("Original", parsed.availableAudioTracks[0].shortChipLabel)
        assertTrue(parsed.availableAudioTracks[0].isOriginal)
    }

    @Test
    fun `parseVideoInfo prevents abr summation in multi-audio requested_formats merge`() {
        val json = SliceSegmentsSerializer.defaultJson
        val rawJson = """
            {
              "id": "merge000001",
              "title": "Dual Audio Merge",
              "duration": 420.0,
              "acodec": "mp4a.40.2",
              "vcodec": "avc1.640028",
              "abr": 256.0,
              "format_id": "137+140-0+140-1",
              "requested_formats": [
                { "format_id": "137", "vcodec": "avc1.640028", "acodec": "none", "height": 1080 },
                { "format_id": "140-0", "vcodec": "none", "acodec": "mp4a.40.2", "abr": 128.0, "language": "en-US" },
                { "format_id": "140-1", "vcodec": "none", "acodec": "mp4a.40.2", "abr": 128.0, "language": "pt-BR" }
              ]
            }
        """.trimIndent()

        val parsed = YtDlpJsonParser.parseVideoInfo(
            rawJson = rawJson,
            fallbackCanonicalUrl = "https://www.youtube.com/watch?v=merge000001",
            fallbackYoutubeId = "merge000001",
            json = json
        )

        assertEquals(128.0, parsed.selectedAudioBitrateKbps!!, 0.01)
    }

    @Test
    fun `buildDownloadRequest builds language-locked single-dub selectors without bare bestaudio fallback`() {
        val autoDub = builder.buildDownloadRequest(
            DownloadRequest(
                processId = "dub_auto",
                url = "https://www.youtube.com/watch?v=abc123def45",
                mode = DownloadMode.SINGLE_AUDIO,
                outputDirectoryPath = "/tmp/dl",
                audioFormat = AudioFormat.AUTO,
                selectedAudioTrackKeys = listOf("dub:pt-BR")
            )
        )
        val autoSelector = autoDub.getOption("-f").orEmpty()
        assertFalse(autoDub.hasOption("--audio-multistreams"))
        assertTrue(autoSelector.contains("[language=pt-BR]"))
        assertTrue(autoSelector.contains("[language^=pt]"))
        assertTrue(autoSelector.contains("[format_note!*=descriptive]"))
        assertFalse(
            "Explicit dub selector must NEVER contain language-agnostic /bestaudio fallback",
            autoSelector.split('/').any { clause -> !clause.contains("[language") }
        )

        val m4aDub = builder.buildDownloadRequest(
            DownloadRequest(
                processId = "dub_m4a",
                url = "https://www.youtube.com/watch?v=abc123def45",
                mode = DownloadMode.SINGLE_AUDIO,
                outputDirectoryPath = "/tmp/dl",
                audioFormat = AudioFormat.M4A,
                selectedAudioTrackKeys = listOf("dub:pt-BR")
            )
        )
        val m4aSelector = m4aDub.getOption("-f").orEmpty()
        assertTrue(m4aSelector.startsWith("bestaudio[language=pt-BR][format_note!*=descriptive][ext=m4a]"))
        assertFalse(m4aSelector.split('/').any { clause -> !clause.contains("[language") })

        val singleDubVideo = builder.buildDownloadRequest(
            DownloadRequest(
                processId = "dub_vid",
                url = "https://www.youtube.com/watch?v=abc123def45",
                mode = DownloadMode.VIDEO,
                outputDirectoryPath = "/tmp/dl",
                videoQuality = VideoQuality.P1080,
                selectedAudioTrackKeys = listOf("dub:pt-BR")
            )
        )
        assertFalse(singleDubVideo.hasOption("--audio-multistreams"))
        assertEquals("mp4", singleDubVideo.getOption("--merge-output-format"))
        val videoSelector = singleDubVideo.getOption("-f").orEmpty()
        assertTrue(videoSelector.startsWith("(bestvideo[height<=1080][ext=mp4]/bestvideo[height<=1080])+("))
        val audioGroup = videoSelector.substringAfter("+(").removeSuffix(")")
        assertTrue(audioGroup.contains("[language=pt-BR]"))
        assertTrue(audioGroup.contains("[language^=pt]"))
        assertFalse(audioGroup.split('/').any { clause -> !clause.contains("[language") })
    }

    @Test
    fun `buildDownloadRequest enables audio-multistreams and mp4 mkv merge for multi-audio VIDEO`() {
        val request = builder.buildDownloadRequest(
            DownloadRequest(
                processId = "multi_vid",
                url = "https://www.youtube.com/watch?v=abc123def45",
                mode = DownloadMode.VIDEO,
                outputDirectoryPath = "/tmp/dl",
                videoQuality = VideoQuality.P720,
                selectedAudioTrackKeys = listOf("orig:en-US", "dub:pt-BR")
            )
        )

        assertTrue(request.hasOption("--audio-multistreams"))
        assertEquals("mp4/mkv", request.getOption("--merge-output-format"))
        val selector = request.getOption("-f").orEmpty()
        val parts = selector.split(")+(")
        assertEquals(3, parts.size)
        assertEquals("(bestvideo[height<=720][ext=mp4]/bestvideo[height<=720]", parts[0])
        assertTrue(parts[1].contains("[language=en-US]"))
        assertTrue(parts[1].contains("[language_preference>=10]"))
        assertTrue(parts[2].contains("[language=pt-BR]"))
        assertTrue(parts[2].contains("[language^=pt]"))
        assertFalse(
            "Second (dub) audio group must remain language-locked",
            parts[2].removeSuffix(")").split('/').any { clause -> !clause.contains("[language") }
        )
    }
}
