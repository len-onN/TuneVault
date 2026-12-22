package com.personal.tunevault.data.media.ffmpeg

import com.personal.tunevault.domain.model.AudioFormat
import com.personal.tunevault.domain.model.SliceSegment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FfmpegCommandBuilderTest {

    private val builder = FfmpegCommandBuilder()

    @Test
    fun `buildSilenceDetectArgs matches ADR-04 silencedetect contract`() {
        val args = builder.buildSilenceDetectArgs(
            inputFilePath = "/data/files/album.m4a",
            noiseDb = -35,
            minDurationSec = 0.4
        )

        assertEquals(
            listOf(
                "-hide_banner",
                "-nostats",
                "-i", "/data/files/album.m4a",
                "-vn",
                "-af", "silencedetect=noise=-35dB:d=0.4",
                "-f", "null",
                "-"
            ),
            args
        )
    }

    @Test
    fun `buildTrackSliceArgs uses lossless stream copy, faststart, cover art and full metadata for M4A`() {
        val segment = SliceSegment(
            id = "seg_1",
            trackNumber = 1,
            title = "Speak to Me",
            startMs = 3_500L,
            endMs = 71_000L
        )

        val args = builder.buildTrackSliceArgs(
            sourceFilePath = "/files/album_sources/raw.m4a",
            tempOutputFilePath = "/cache/slices/slice_1.m4a",
            segment = segment,
            totalTracks = 10,
            albumTitle = "The Dark Side of the Moon",
            artistName = "Pink Floyd",
            coverArtPath = "/cache/slices/cover.jpg",
            requestedFormat = null
        )

        // -ss and -to must appear before -i for fast seeking.
        val ssIndex = args.indexOf("-ss")
        val toIndex = args.indexOf("-to")
        val firstInputIndex = args.indexOf("-i")
        assertTrue(ssIndex in 0 until firstInputIndex)
        assertTrue(toIndex in 0 until firstInputIndex)
        assertEquals("3.500", args[ssIndex + 1])
        assertEquals("71.000", args[toIndex + 1])

        // Lossless audio copy + cover stream copy + faststart.
        assertEquals("copy", args[args.indexOf("-c:a") + 1])
        assertEquals("0:a:0", args[args.indexOf("-map") + 1])
        assertTrue(args.contains("1:v:0"))
        assertEquals("copy", args[args.indexOf("-c:v") + 1])
        assertEquals("attached_pic", args[args.indexOf("-disposition:v:0") + 1])
        assertEquals("+faststart", args[args.indexOf("-movflags") + 1])

        // Tags.
        assertTrue(args.contains("title=Speak to Me"))
        assertTrue(args.contains("artist=Pink Floyd"))
        assertTrue(args.contains("album_artist=Pink Floyd"))
        assertTrue(args.contains("album=The Dark Side of the Moon"))
        assertTrue(args.contains("track=1/10"))
        assertEquals("/cache/slices/slice_1.m4a", args.last())
    }

    @Test
    fun `buildTrackSliceArgs re-encodes to MP3 with id3v2_version 3 when requested from M4A source`() {
        val segment = SliceSegment("seg_2", 2, "Breathe", 71_000L, 234_000L)

        val args = builder.buildTrackSliceArgs(
            sourceFilePath = "/files/album_sources/raw.m4a",
            tempOutputFilePath = "/cache/slices/slice_2.mp3",
            segment = segment,
            totalTracks = 10,
            albumTitle = "Dark Side",
            artistName = "Pink Floyd",
            coverArtPath = "/cache/slices/cover.jpg",
            requestedFormat = AudioFormat.MP3
        )

        assertEquals("libmp3lame", args[args.indexOf("-c:a") + 1])
        assertEquals("3", args[args.indexOf("-id3v2_version") + 1])
        assertFalse(args.contains("-movflags"))
    }

    @Test
    fun `buildTrackSliceArgs skips attached_pic video map for Opus container`() {
        val segment = SliceSegment("seg_1", 1, "Intro", 0L, 60_000L)

        val args = builder.buildTrackSliceArgs(
            sourceFilePath = "/files/album_sources/raw.opus",
            tempOutputFilePath = "/cache/slices/slice_1.opus",
            segment = segment,
            totalTracks = 5,
            albumTitle = "Live",
            coverArtPath = "/cache/slices/cover.jpg",
            requestedFormat = null
        )

        assertEquals("copy", args[args.indexOf("-c:a") + 1])
        assertTrue(args.contains("-vn"))
        assertFalse(args.contains("1:v:0"))
        assertFalse(args.contains("-disposition:v:0"))
    }

    @Test
    fun `buildTrackSliceArgs forces re-encode when requested despite matching source extension`() {
        val segment = SliceSegment("seg_1", 1, "Intro", 0L, 60_000L)

        val args = builder.buildTrackSliceArgs(
            sourceFilePath = "/files/album_sources/raw.m4a",
            tempOutputFilePath = "/cache/slices/slice_1.m4a",
            segment = segment,
            totalTracks = 2,
            albumTitle = "Album",
            forceReencode = true
        )

        assertEquals("aac", args[args.indexOf("-c:a") + 1])
        assertEquals("192k", args[args.indexOf("-b:a") + 1])
    }

    @Test
    fun `resolveOutputSpec handles webm and mkv sources cleanly`() {
        val webmSpec = builder.resolveOutputSpec("/tmp/set.webm", requestedFormat = null)
        assertEquals("opus", webmSpec.extension)
        assertTrue(webmSpec.streamCopy)
        assertFalse(webmSpec.supportsEmbeddedCoverStream)

        val mkvSpec = builder.resolveOutputSpec("/tmp/concert.mkv", requestedFormat = null)
        assertEquals("m4a", mkvSpec.extension)
        assertFalse(mkvSpec.streamCopy)
        assertTrue(mkvSpec.supportsEmbeddedCoverStream)
    }

    @Test
    fun `buildTargetSafFileName zero-pads track numbers and sanitizes illegal characters`() {
        assertEquals(
            "01 - Time_ Breathe (Live).m4a",
            builder.buildTargetSafFileName(1, 10, "Time: Breathe (Live)", "m4a")
        )
        assertEquals(
            "005 - Track _Five_.mp3",
            builder.buildTargetSafFileName(5, 120, "Track /Five?", "MP3")
        )
    }

    @Test
    fun `buildMetadataRemuxArgs uses stream copy and writes full album tags for m4a and mp3`() {
        val m4aArgs = builder.buildMetadataRemuxArgs(
            inputFilePath = "/cache/dl/track.m4a",
            tempOutputFilePath = "/cache/dl/track.tagged.m4a",
            title = "Time",
            artist = "Pink Floyd",
            album = "Dark Side",
            trackNumber = 4,
            trackTotal = 10
        )
        assertTrue(m4aArgs.containsAll(listOf("-map", "0", "-c", "copy", "-movflags", "+faststart")))
        assertTrue(m4aArgs.contains("title=Time"))
        assertTrue(m4aArgs.contains("artist=Pink Floyd"))
        assertTrue(m4aArgs.contains("album_artist=Pink Floyd"))
        assertTrue(m4aArgs.contains("album=Dark Side"))
        assertTrue(m4aArgs.contains("track=4/10"))
        assertFalse(m4aArgs.contains("-id3v2_version"))

        val mp3Args = builder.buildMetadataRemuxArgs(
            inputFilePath = "/cache/dl/track.mp3",
            tempOutputFilePath = "/cache/dl/track.tagged.mp3",
            title = "Echoes",
            artist = "Pink Floyd",
            album = "Meddle",
            trackNumber = 6,
            trackTotal = null
        )
        assertTrue(mp3Args.containsAll(listOf("-c", "copy", "-id3v2_version", "3")))
        assertTrue(mp3Args.contains("track=6"))
        assertFalse(mp3Args.contains("-movflags"))
    }
}
