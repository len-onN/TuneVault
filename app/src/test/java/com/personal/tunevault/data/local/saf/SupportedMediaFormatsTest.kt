package com.personal.tunevault.data.local.saf

import com.personal.tunevault.domain.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SupportedMediaFormatsTest {

    @Test
    fun `classifies all ADR-02 supported audio and video extensions case-insensitively`() {
        listOf("song.mp3", "track.M4A", "clip.aac", "podcast.opus", "audio.ogg", "master.FLAC", "raw.wav")
            .forEach { fileName ->
                assertEquals("Expected AUDIO for $fileName", MediaType.AUDIO, SupportedMediaFormats.mediaTypeForFileName(fileName))
            }

        listOf("concert.mp4", "lecture.MKV", "clip.WebM")
            .forEach { fileName ->
                assertEquals("Expected VIDEO for $fileName", MediaType.VIDEO, SupportedMediaFormats.mediaTypeForFileName(fileName))
            }
    }

    @Test
    fun `ignores unsupported extensions and dot-prefixed hidden or trashed files`() {
        listOf(
            "cover.jpg",
            "notes.txt",
            ".nomedia",
            ".trashed-170000000-song.mp3",
            "no_extension",
            "trailingdot.",
            "   "
        ).forEach { fileName ->
            assertNull("Expected null for $fileName", SupportedMediaFormats.mediaTypeForFileName(fileName))
        }
    }

    @Test
    fun `defaultTitleFromFileName strips extension cleanly`() {
        assertEquals("01 - Nocturne", SupportedMediaFormats.defaultTitleFromFileName("01 - Nocturne.m4a"))
        assertEquals("album.v2.remaster", SupportedMediaFormats.defaultTitleFromFileName("album.v2.remaster.flac"))
        assertEquals("untitled", SupportedMediaFormats.defaultTitleFromFileName("untitled"))
    }

    @Test
    fun `parseTrackNumber handles plain numbers and slash formats`() {
        assertEquals(3, SupportedMediaFormats.parseTrackNumber("3"))
        assertEquals(3, SupportedMediaFormats.parseTrackNumber("03/12"))
        assertEquals(11, SupportedMediaFormats.parseTrackNumber("11 of 14"))
        assertNull(SupportedMediaFormats.parseTrackNumber("0"))
        assertNull(SupportedMediaFormats.parseTrackNumber("unknown"))
        assertNull(SupportedMediaFormats.parseTrackNumber(null))
    }

    @Test
    fun `normalizeRelativePath strips slashes backslashes and traversal segments`() {
        assertEquals("", SupportedMediaFormats.normalizeRelativePath(""))
        assertEquals("", SupportedMediaFormats.normalizeRelativePath(" / "))
        assertEquals("Rock/Open Archive", SupportedMediaFormats.normalizeRelativePath("/Rock\\Open Archive/"))
        assertEquals("Rock/Archive", SupportedMediaFormats.normalizeRelativePath("../Rock/./Archive/.."))
    }
}
