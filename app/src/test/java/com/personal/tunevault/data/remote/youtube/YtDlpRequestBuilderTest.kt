package com.personal.tunevault.data.remote.youtube

import com.personal.tunevault.data.local.db.mapper.SliceSegmentsSerializer
import com.personal.tunevault.domain.model.AudioFormat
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
            canonicalUrl = "Pink Floyd\nhttps://m.youtube.com/watch?v=dQw4w9WgXcQ&list=RDdQw4w9WgXcQ&pp=abc",
            flatPlaylist = true
        )

        assertTrue(request.hasOption("--dump-single-json"))
        assertTrue(request.hasOption("--no-playlist"))
        assertTrue(request.hasOption("--skip-download"))
        assertTrue(request.hasOption("--no-warnings"))
        assertTrue(request.hasOption("--flat-playlist"))

        val command = request.buildCommand()
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", command.last())
    }

    @Test
    fun `buildVideoInfoRequest omits flat-playlist when false`() {
        val request = builder.buildVideoInfoRequest(
            canonicalUrl = "https://youtu.be/dQw4w9WgXcQ?si=tracking",
            flatPlaylist = false
        )

        assertFalse(request.hasOption("--flat-playlist"))
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", request.buildCommand().last())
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
              "title": "Dark Side Full Album",
              "uploader": "Floyd Archive",
              "duration": 2553.5,
              "thumbnail": "https://i.ytimg.com/vi/abc123def45/hqdefault.jpg",
              "description": "00:00 Speak to Me\n01:05 Breathe",
              "formats": [
                { "height": null, "vcodec": "none" },
                { "height": 360, "vcodec": "avc1" },
                { "height": 1080, "vcodec": "vp9" },
                { "height": 720, "vcodec": "none" },
                { "height": 1080, "vcodec": "av01" }
              ],
              "chapters": [
                { "title": "Breathe", "start_time": 65.0, "end_time": 234.0 },
                { "title": "Speak to Me", "start_time": 0.0, "end_time": 65.0 }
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
        assertEquals("Dark Side Full Album", info.title)
        assertEquals("Floyd Archive", info.uploader)
        assertEquals(2_553_500L, info.durationMs)
        assertEquals(listOf(1080, 360), info.availableHeights)
        assertEquals(2, info.chapters.size)
        assertEquals("Speak to Me", info.chapters[0].title)
        assertEquals(0L, info.chapters[0].startMs)
        assertEquals(65_000L, info.chapters[0].endMs)
        assertEquals("00:00 Speak to Me\n01:05 Breathe", info.description)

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
              "title": "Album - Dark Side",
              "uploader": "Pink Floyd - Topic",
              "playlist_count": 5,
              "thumbnails": [
                { "url": "https://img/small.jpg", "width": 120, "height": 90 },
                { "url": "https://img/large.jpg", "width": 640, "height": 480 }
              ],
              "entries": [
                { "id": "vid00000001", "title": "Speak to Me", "duration": 65.0 },
                { "id": "vid00000002", "title": "[Private video]", "duration": 100.0 },
                { "id": "vid00000003", "title": "[Deleted video]" },
                { "id": "invalid_short", "title": "Broken entry" },
                { "id": "vid00000004", "title": "Breathe", "duration": 169.5, "availability": "public" },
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
        assertEquals("Album - Dark Side", parsed.title)
        assertEquals("Pink Floyd - Topic", parsed.uploader)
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
}
