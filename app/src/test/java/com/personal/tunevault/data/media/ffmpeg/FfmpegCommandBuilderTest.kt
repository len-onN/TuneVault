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
            title = "Opening Theme",
            startMs = 3_500L,
            endMs = 71_000L
        )

        val args = builder.buildTrackSliceArgs(
            sourceFilePath = "/files/album_sources/raw.m4a",
            tempOutputFilePath = "/cache/slices/slice_1.m4a",
            segment = segment,
            totalTracks = 10,
            albumTitle = "Open Session Suite",
            artistName = "Open Archive",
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

        // Lossless audio copy + avoid_negative_ts + cover stream copy + faststart.
        assertEquals("copy", args[args.indexOf("-c:a") + 1])
        assertEquals("make_zero", args[args.indexOf("-avoid_negative_ts") + 1])
        assertEquals("0:a:0", args[args.indexOf("-map") + 1])
        assertTrue(args.contains("1:v:0"))
        assertEquals("copy", args[args.indexOf("-c:v") + 1])
        assertEquals("attached_pic", args[args.indexOf("-disposition:v:0") + 1])
        assertEquals("+faststart", args[args.indexOf("-movflags") + 1])

        // Tags.
        assertTrue(args.contains("title=Opening Theme"))
        assertTrue(args.contains("artist=Open Archive"))
        assertTrue(args.contains("album_artist=Open Archive"))
        assertTrue(args.contains("album=Open Session Suite"))
        assertTrue(args.contains("track=1/10"))
        assertEquals("/cache/slices/slice_1.m4a", args.last())
    }

    @Test
    fun `buildTrackSliceArgs re-encodes to MP3 with id3v2_version 3 when requested from M4A source`() {
        val segment = SliceSegment("seg_2", 2, "Horizon", 71_000L, 234_000L)

        val args = builder.buildTrackSliceArgs(
            sourceFilePath = "/files/album_sources/raw.m4a",
            tempOutputFilePath = "/cache/slices/slice_2.mp3",
            segment = segment,
            totalTracks = 10,
            albumTitle = "Open Session",
            artistName = "Open Archive",
            coverArtPath = "/cache/slices/cover.jpg",
            requestedFormat = AudioFormat.MP3
        )

        assertEquals("libmp3lame", args[args.indexOf("-c:a") + 1])
        assertEquals("0", args[args.indexOf("-q:a") + 1])
        assertEquals("3", args[args.indexOf("-id3v2_version") + 1])
        assertFalse(args.contains("-movflags"))
        assertFalse(args.contains("-avoid_negative_ts"))
    }

    @Test
    fun `buildTrackSliceArgs skips attached_pic video map and emits Vorbis stream-level tags for Opus container`() {
        val segment = SliceSegment("seg_1", 1, "Intro", 0L, 60_000L)

        val args = builder.buildTrackSliceArgs(
            sourceFilePath = "/files/album_sources/raw.opus",
            tempOutputFilePath = "/cache/slices/slice_1.opus",
            segment = segment,
            totalTracks = 5,
            albumTitle = "Live",
            artistName = "Open Archive",
            coverArtPath = "/cache/slices/cover.jpg",
            requestedFormat = null
        )

        assertEquals("copy", args[args.indexOf("-c:a") + 1])
        assertEquals("make_zero", args[args.indexOf("-avoid_negative_ts") + 1])
        assertTrue(args.contains("-vn"))
        assertFalse(args.contains("1:v:0"))
        assertFalse(args.contains("-disposition:v:0"))

        val streamTagPairs = args.windowed(2).filter { it[0] == "-metadata:s:a:0" }.map { it[1] }
        assertEquals(
            listOf(
                "title=Intro",
                "artist=Open Archive",
                "album_artist=Open Archive",
                "album=Live",
                "track=1/5"
            ),
            streamTagPairs
        )
    }

    @Test
    fun `buildTrackSliceArgs forces high-fidelity 256k AAC re-encode when requested despite matching source extension`() {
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
        assertEquals("256k", args[args.indexOf("-b:a") + 1])
        assertFalse(args.contains("-avoid_negative_ts"))
    }

    @Test
    fun `buildTrackSliceArgs transcodes cover via mjpeg when cover jpg on disk actually contains WebP bytes`() {
        val tempDir = java.nio.file.Files.createTempDirectory("tunevault_ffmpeg_webp_cover").toFile()
        try {
            val webpNamedJpg = java.io.File(tempDir, "cover.jpg").apply {
                writeBytes(
                    byteArrayOf(
                        0x52, 0x49, 0x46, 0x46,
                        0x10, 0x00, 0x00, 0x00,
                        0x57, 0x45, 0x42, 0x50
                    )
                )
            }
            val segment = SliceSegment("seg_1", 1, "Time", 0L, 60_000L)
            val args = builder.buildTrackSliceArgs(
                sourceFilePath = "/files/album_sources/raw.m4a",
                tempOutputFilePath = "/cache/slices/slice_1.m4a",
                segment = segment,
                totalTracks = 2,
                albumTitle = "Open Session",
                coverArtPath = webpNamedJpg.absolutePath,
                requestedFormat = AudioFormat.AUTO
            )

            assertEquals("copy", args[args.indexOf("-c:a") + 1])
            assertEquals("mjpeg", args[args.indexOf("-c:v") + 1])
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `resolveOutputSpec treats AUTO identically to null lossless copy and handles webm and mkv sources`() {
        val webmSpec = builder.resolveOutputSpec("/tmp/set.webm", requestedFormat = null)
        assertEquals("opus", webmSpec.extension)
        assertTrue(webmSpec.streamCopy)
        assertFalse(webmSpec.supportsEmbeddedCoverStream)

        val autoOpusSpec = builder.resolveOutputSpec("/tmp/set.opus", requestedFormat = AudioFormat.AUTO)
        assertEquals("opus", autoOpusSpec.extension)
        assertTrue(autoOpusSpec.streamCopy)
        assertFalse(autoOpusSpec.supportsEmbeddedCoverStream)

        val autoM4aSpec = builder.resolveOutputSpec("/tmp/set.m4a", requestedFormat = AudioFormat.AUTO)
        assertEquals("m4a", autoM4aSpec.extension)
        assertTrue(autoM4aSpec.streamCopy)
        assertTrue(autoM4aSpec.supportsEmbeddedCoverStream)

        val mkvSpec = builder.resolveOutputSpec("/tmp/concert.mkv", requestedFormat = null)
        assertEquals("m4a", mkvSpec.extension)
        assertFalse(mkvSpec.streamCopy)
        assertTrue(mkvSpec.supportsEmbeddedCoverStream)
    }

    @Test
    fun `buildTargetSafFileName zero-pads track numbers and sanitizes illegal characters`() {
        assertEquals(
            "01 - Nocturne_ Horizon (Live).m4a",
            builder.buildTargetSafFileName(1, 10, "Nocturne: Horizon (Live)", "m4a")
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
            title = "Nocturne",
            artist = "Open Archive",
            album = "Open Session",
            trackNumber = 4,
            trackTotal = 10
        )
        assertTrue(m4aArgs.containsAll(listOf("-map", "0", "-c", "copy", "-movflags", "+faststart")))
        assertTrue(m4aArgs.contains("title=Nocturne"))
        assertTrue(m4aArgs.contains("artist=Open Archive"))
        assertTrue(m4aArgs.contains("album_artist=Open Archive"))
        assertTrue(m4aArgs.contains("album=Open Session"))
        assertTrue(m4aArgs.contains("track=4/10"))
        assertFalse(m4aArgs.contains("-id3v2_version"))

        val mp3Args = builder.buildMetadataRemuxArgs(
            inputFilePath = "/cache/dl/track.mp3",
            tempOutputFilePath = "/cache/dl/track.tagged.mp3",
            title = "Echoes",
            artist = "Open Archive",
            album = "Echo Suite",
            trackNumber = 6,
            trackTotal = null
        )
        assertTrue(mp3Args.containsAll(listOf("-c", "copy", "-id3v2_version", "3")))
        assertTrue(mp3Args.contains("track=6"))
        assertFalse(mp3Args.contains("-movflags"))

        val opusArgs = builder.buildMetadataRemuxArgs(
            inputFilePath = "/cache/dl/track.opus",
            tempOutputFilePath = "/cache/dl/track.tagged.opus",
            title = "Pulse",
            artist = "Open Archive",
            album = "Open Session",
            trackNumber = 6,
            trackTotal = 10
        )
        val opusStreamTags = opusArgs.windowed(2).filter { it[0] == "-metadata:s:a:0" }.map { it[1] }
        assertEquals(
            listOf(
                "title=Pulse",
                "artist=Open Archive",
                "album_artist=Open Archive",
                "album=Open Session",
                "track=6/10"
            ),
            opusStreamTags
        )
    }
}
