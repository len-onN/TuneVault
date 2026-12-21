package com.personal.tunevault.domain.util

import com.personal.tunevault.core.common.AppResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YoutubeUrlSanitizerTest {

    private val expectedId = "dQw4w9WgXcQ"
    private val expectedCanonical = "https://www.youtube.com/watch?v=$expectedId"

    @Test
    fun `sanitizes Firefox mobile share payload with title newline radio mix and tracking params`() {
        val firefoxShareText =
            "Pink Floyd - Full Album - YouTube\n" +
                "https://m.youtube.com/watch?v=$expectedId&list=RD$expectedId&start_radio=1&pp=ygULcGluayBmbG95ZA%3D%3D"

        val sanitized = YoutubeUrlSanitizer.sanitize(firefoxShareText)
        assertEquals(expectedId, sanitized?.videoId)
        assertEquals(expectedCanonical, sanitized?.canonicalUrl)
    }

    @Test
    fun `sanitizes all supported subdomains and path formats`() {
        val variants = listOf(
            "https://www.youtube.com/watch?v=$expectedId",
            "https://youtube.com/watch?v=$expectedId&feature=share",
            "https://m.youtube.com/watch?v=$expectedId&si=abc123",
            "https://music.youtube.com/watch?v=$expectedId&list=RDAMVM$expectedId",
            "https://youtu.be/$expectedId?si=trackingToken123&t=45",
            "https://www.youtube.com/shorts/$expectedId?feature=share",
            "https://m.youtube.com/live/$expectedId?si=liveToken",
            "https://www.youtube.com/embed/$expectedId",
            "youtu.be/$expectedId",
            "m.youtube.com/watch?v=$expectedId&pp=xyz"
        )

        variants.forEach { raw ->
            assertEquals("Failed for input: $raw", expectedCanonical, YoutubeUrlSanitizer.normalizeUrl(raw))
            assertEquals("Failed ID for input: $raw", expectedId, YoutubeUrlSanitizer.extractVideoId(raw))
        }
    }

    @Test
    fun `extracts v param regardless of query parameter order without confusing other params`() {
        val raw = "https://www.youtube.com/watch?app=desktop&prev=XXXXXXXXXXX&v=$expectedId&list=PL12345"
        assertEquals(expectedCanonical, YoutubeUrlSanitizer.normalizeUrl(raw))
    }

    @Test
    fun `handles surrounding prose parentheses and trailing punctuation`() {
        val raw = "Ouça esse show completo (https://youtu.be/$expectedId?si=xyz)."
        assertEquals(expectedCanonical, YoutubeUrlSanitizer.normalizeUrl(raw))
    }

    @Test
    fun `skips playlist-only url and extracts following valid video url`() {
        val raw = """
            Playlist: https://www.youtube.com/playlist?list=PL1234567890
            Vídeo: https://m.youtube.com/watch?v=$expectedId&list=RD$expectedId
        """.trimIndent()
        assertEquals(expectedCanonical, YoutubeUrlSanitizer.normalizeUrl(raw))
    }

    @Test
    fun `rejects non-youtube spoofed domains invalid ids and playlist-only links`() {
        val invalidInputs = listOf(
            "",
            "   ",
            "apenas um texto qualquer",
            "https://notyoutube.com/watch?v=$expectedId",
            "https://youtube.com.evil.com/watch?v=$expectedId",
            "https://evil.com/youtube.com/watch?v=$expectedId",
            "https://myyoutu.be/$expectedId",
            "https://www.youtube.com/playlist?list=PL1234567890",
            "https://www.youtube.com/watch?v=shortId",
            "https://youtu.be/${expectedId}ExtraChar",
            "https://www.youtube.com/watch?v=${expectedId}1"
        )

        invalidInputs.forEach { raw ->
            assertNull("Expected null for invalid input: $raw", YoutubeUrlSanitizer.sanitize(raw))
        }
    }

    @Test
    fun `sanitizeOrError returns Failure with InvalidInput when url is missing`() {
        val result = YoutubeUrlSanitizer.sanitizeOrError("sem link aqui")
        assertTrue(result is AppResult.Failure)
    }

    @Test
    fun `accepts video ids with underscores and hyphens`() {
        val idWithSymbols = "aB3_-9xY0-_"
        val raw = "Confira:\nhttps://m.youtube.com/watch?v=$idWithSymbols&si=123"
        assertEquals("https://www.youtube.com/watch?v=$idWithSymbols", YoutubeUrlSanitizer.normalizeUrl(raw))
    }
}
