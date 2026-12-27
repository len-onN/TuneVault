package com.personal.tunevault.data.media.ffmpeg

import android.content.Context
import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DispatcherProvider
import com.personal.tunevault.data.local.saf.FastContentHasher
import com.personal.tunevault.data.local.saf.SafStorageManager
import com.personal.tunevault.data.media.NativeBinaryEnvironment
import com.personal.tunevault.data.media.NativeBinaryInitializer
import com.personal.tunevault.domain.model.AudioFormat
import com.personal.tunevault.domain.model.AudioStreamProbe
import com.personal.tunevault.domain.model.DiagnosticCategory
import com.personal.tunevault.domain.model.DiagnosticLogEntry
import com.personal.tunevault.domain.model.DiagnosticSeverity
import com.personal.tunevault.domain.model.MediaType
import com.personal.tunevault.domain.model.SafFileEntry
import com.personal.tunevault.domain.model.SliceProgress
import com.personal.tunevault.domain.model.SliceRequest
import com.personal.tunevault.domain.model.SliceSegment
import com.personal.tunevault.domain.service.DiagnosticLogger
import com.personal.tunevault.domain.service.StorageGateway
import io.ktor.client.HttpClient
import io.mockk.coEvery
import io.mockk.mockk
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FfmpegAudioSlicerAdapterTest {

    private lateinit var tempDir: File
    private lateinit var context: Context
    private lateinit var nativeInitializer: NativeBinaryInitializer
    private lateinit var storageGateway: StorageGateway
    private lateinit var httpClient: HttpClient

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("tunevault_slicer_test").toFile()
        context = mockk(relaxed = true)
        nativeInitializer = mockk()
        storageGateway = mockk()
        httpClient = mockk(relaxed = true)

        coEvery { nativeInitializer.ensureInitialized() } returns AppResult.Success(
            NativeBinaryEnvironment(
                ffmpegExecutablePath = "/native/libffmpeg.so",
                nativeLibraryDir = "/native",
                ldLibraryPath = "/lib",
                tmpDirPath = tempDir.absolutePath
            )
        )
        coEvery {
            storageGateway.copyLocalFileToSaf(any(), any(), any(), any(), any())
        } answers {
            val fileName = arg<String>(3)
            val relativePath = arg<String>(2)
            AppResult.Success(
                SafFileEntry(
                    documentUri = "content://doc/$fileName",
                    relativePath = relativePath,
                    fileName = fileName,
                    fileSizeBytes = 2048L,
                    mediaType = MediaType.AUDIO
                )
            )
        }
        coEvery { storageGateway.computeFastContentHash(any(), any()) } returns AppResult.Success("abcd1234")
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun `stage 1 cover mux failure falls back to stage 2 lossless copy without cover and NEVER invokes re-encode`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val logger = InMemoryDiagnosticLogger()
        val adapter = createAdapter(dispatcher, logger)
        val sourceFile = File(tempDir, "album.m4a").apply { writeBytes(ByteArray(128) { 1 }) }
        val coverFile = File(tempDir, "cover.jpg").apply {
            writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()))
        }
        val workDir = File(tempDir, "work_stage2").apply { mkdirs() }

        val recordedCommands = mutableListOf<List<String>>()
        adapter.processRunner = { _, _, args ->
            recordedCommands += args
            val outputPath = args.last()
            if (recordedCommands.size == 1) {
                // Stage 1 (copy + cover) fails due to cover muxing error.
                FfmpegAudioSlicerAdapter.FfmpegProcessResult(
                    exitCode = 1,
                    output = "Could not write header for output file: muxer does not support codec"
                )
            } else {
                // Stage 2 (copy WITHOUT cover) succeeds.
                File(outputPath).writeBytes(ByteArray(2048) { 7 })
                FfmpegAudioSlicerAdapter.FfmpegProcessResult(exitCode = 0, output = "")
            }
        }
        adapter.localAudioProber = { _, wasReencoded ->
            AudioStreamProbe(audioCodec = "AAC", audioBitrateKbps = 128, wasReencoded = wasReencoded)
        }

        val events = adapter.sliceAlbum(
            SliceRequest(
                processId = "slice_stage2",
                sourceFilePath = sourceFile.absolutePath,
                workDirectoryPath = workDir.absolutePath,
                targetTreeUri = "content://tree/root",
                targetRelativePath = "Rock/Open Archive",
                albumTitle = "Open Session",
                artistName = "Open Archive",
                coverArtPath = coverFile.absolutePath,
                outputFormat = null,
                segments = listOf(SliceSegment("s1", 1, "Time", 0L, 60_000L))
            )
        ).toList()

        assertTrue(events.last() is SliceProgress.Completed)
        val completed = events.last() as SliceProgress.Completed
        assertEquals(1, completed.outputs.size)
        assertEquals("AAC", completed.outputs[0].audioProbe.audioCodec)
        assertEquals(128, completed.outputs[0].audioProbe.audioBitrateKbps)
        assertFalse(completed.outputs[0].audioProbe.wasReencoded)

        // Exactly 2 invocations: Stage 1 (copy+cover) -> Stage 2 (copy without cover). Zero re-encode!
        assertEquals(2, recordedCommands.size)
        val stage1 = recordedCommands[0]
        val stage2 = recordedCommands[1]
        assertEquals("copy", stage1[stage1.indexOf("-c:a") + 1])
        assertTrue(stage1.contains("1:v:0"))
        assertEquals("copy", stage2[stage2.indexOf("-c:a") + 1])
        assertFalse(stage2.contains("1:v:0"))
        assertTrue(stage2.contains("-vn"))
        assertFalse("Must never invoke aac encoder during Stage 2 lossless fallback", stage2.contains("aac"))

        assertEquals(1, logger.entries.size)
        val warning = logger.entries.single()
        assertEquals(DiagnosticSeverity.WARNING, warning.severity)
        assertEquals(DiagnosticCategory.FFMPEG_PROCESSING, warning.category)
        assertEquals("sliceAlbum.losslessCoverFallback", warning.operation)
    }

    @Test
    fun `stage 3 re-encode only triggers after both stage 1 and stage 2 lossless copy fail`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val logger = InMemoryDiagnosticLogger()
        val adapter = createAdapter(dispatcher, logger)
        val sourceFile = File(tempDir, "corrupt_packets.m4a").apply { writeBytes(ByteArray(128) { 1 }) }
        val coverFile = File(tempDir, "cover.jpg").apply {
            writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()))
        }
        val workDir = File(tempDir, "work_stage3").apply { mkdirs() }

        val recordedCommands = mutableListOf<List<String>>()
        adapter.processRunner = { _, _, args ->
            recordedCommands += args
            val outputPath = args.last()
            if (recordedCommands.size <= 2) {
                FfmpegAudioSlicerAdapter.FfmpegProcessResult(
                    exitCode = 1,
                    output = "Non-monotonous DTS in output stream"
                )
            } else {
                File(outputPath).writeBytes(ByteArray(2048) { 9 })
                FfmpegAudioSlicerAdapter.FfmpegProcessResult(exitCode = 0, output = "")
            }
        }
        adapter.localAudioProber = { _, wasReencoded ->
            AudioStreamProbe(audioCodec = "AAC", audioBitrateKbps = 256, wasReencoded = wasReencoded)
        }

        val events = adapter.sliceAlbum(
            SliceRequest(
                processId = "slice_stage3",
                sourceFilePath = sourceFile.absolutePath,
                workDirectoryPath = workDir.absolutePath,
                targetTreeUri = "content://tree/root",
                targetRelativePath = "Rock",
                albumTitle = "Open Session",
                coverArtPath = coverFile.absolutePath,
                outputFormat = null,
                segments = listOf(SliceSegment("s1", 1, "Horizon", 0L, 60_000L))
            )
        ).toList()

        assertTrue(events.last() is SliceProgress.Completed)
        val completed = events.last() as SliceProgress.Completed
        assertTrue(completed.outputs[0].audioProbe.wasReencoded)

        assertEquals(3, recordedCommands.size)
        assertEquals("copy", recordedCommands[0][recordedCommands[0].indexOf("-c:a") + 1])
        assertTrue(recordedCommands[0].contains("1:v:0"))
        assertEquals("copy", recordedCommands[1][recordedCommands[1].indexOf("-c:a") + 1])
        assertFalse(recordedCommands[1].contains("1:v:0"))
        assertEquals("aac", recordedCommands[2][recordedCommands[2].indexOf("-c:a") + 1])
        assertEquals("256k", recordedCommands[2][recordedCommands[2].indexOf("-b:a") + 1])
        assertTrue(recordedCommands[2].contains("1:v:0"))

        assertEquals(1, logger.entries.size)
        assertEquals(DiagnosticSeverity.WARNING, logger.entries.single().severity)
        assertEquals("sliceAlbum.reencodeFallback", logger.entries.single().operation)
    }

    @Test
    fun `explicit format conversion executes stage 3 then stage 4 without running stage 1 copy`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val logger = InMemoryDiagnosticLogger()
        val adapter = createAdapter(dispatcher, logger)
        val sourceFile = File(tempDir, "album.opus").apply { writeBytes(ByteArray(128) { 1 }) }
        val coverFile = File(tempDir, "cover.jpg").apply {
            writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()))
        }
        val workDir = File(tempDir, "work_explicit").apply { mkdirs() }

        val recordedCommands = mutableListOf<List<String>>()
        adapter.processRunner = { _, _, args ->
            recordedCommands += args
            val outputPath = args.last()
            if (recordedCommands.size == 1) {
                FfmpegAudioSlicerAdapter.FfmpegProcessResult(exitCode = 1, output = "Cover error")
            } else {
                File(outputPath).writeBytes(ByteArray(2048) { 5 })
                FfmpegAudioSlicerAdapter.FfmpegProcessResult(exitCode = 0, output = "")
            }
        }
        adapter.localAudioProber = { _, wasReencoded ->
            AudioStreamProbe(audioCodec = "MP3", audioBitrateKbps = 245, wasReencoded = wasReencoded)
        }

        val events = adapter.sliceAlbum(
            SliceRequest(
                processId = "slice_mp3",
                sourceFilePath = sourceFile.absolutePath,
                workDirectoryPath = workDir.absolutePath,
                targetTreeUri = "content://tree/root",
                targetRelativePath = "Rock",
                albumTitle = "Open Session",
                coverArtPath = coverFile.absolutePath,
                outputFormat = AudioFormat.MP3,
                segments = listOf(SliceSegment("s1", 1, "Pulse", 0L, 60_000L))
            )
        ).toList()

        assertTrue(events.last() is SliceProgress.Completed)
        assertEquals(2, recordedCommands.size)
        assertEquals("libmp3lame", recordedCommands[0][recordedCommands[0].indexOf("-c:a") + 1])
        assertEquals("0", recordedCommands[0][recordedCommands[0].indexOf("-q:a") + 1])
        assertTrue(recordedCommands[0].contains("1:v:0"))
        assertEquals("libmp3lame", recordedCommands[1][recordedCommands[1].indexOf("-c:a") + 1])
        assertFalse(recordedCommands[1].contains("1:v:0"))
        assertEquals(1, logger.entries.size)
        assertEquals(DiagnosticSeverity.WARNING, logger.entries.single().severity)
    }

    @Test
    fun `SafStorageManager helpers guard duplicate opus ogg suffix and avoid video bitrate inflation`() {
        assertTrue(SafStorageManager.needsDuplicateExtensionRename("01 - Nocturne.opus", "01 - Nocturne.opus.ogg"))
        assertFalse(SafStorageManager.needsDuplicateExtensionRename("01 - Nocturne.opus", "01 - Nocturne.opus"))
        assertFalse(SafStorageManager.needsDuplicateExtensionRename("01 - Nocturne.opus", "01 - Nocturne (1).opus"))

        // Video file: must NOT report 2500 kbps video+audio total bitrate as audioBitrateKbps!
        val (videoCodec, videoBitrate) = SafStorageManager.resolveExtractedAudioQuality(
            fileName = "concert.mp4",
            mimeType = "video/mp4",
            hasVideo = true,
            retrieverBitrateKbps = 2500,
            durationMs = 180_000L,
            fileSizeBytes = 56_000_000L
        )
        assertEquals("AAC", videoCodec)
        assertNull(videoBitrate)

        // Coverless opus file without retriever bitrate -> safe math fallback (200_000 * 8 / 10_000 = 160 kbps).
        val (opusCodec, opusBitrate) = SafStorageManager.resolveExtractedAudioQuality(
            fileName = "track.opus",
            mimeType = "audio/opus",
            hasVideo = false,
            retrieverBitrateKbps = null,
            durationMs = 10_000L,
            fileSizeBytes = 200_000L
        )
        assertEquals("OPUS", opusCodec)
        assertEquals(160, opusBitrate)

        // M4A audio without retriever bitrate -> must NOT inflate via cover art size.
        val (m4aCodec, m4aBitrate) = SafStorageManager.resolveExtractedAudioQuality(
            fileName = "track.m4a",
            mimeType = "audio/mp4",
            hasVideo = false,
            retrieverBitrateKbps = null,
            durationMs = 10_000L,
            fileSizeBytes = 600_000L
        )
        assertEquals("AAC", m4aCodec)
        assertNull(m4aBitrate)
    }

    private fun createAdapter(
        dispatcher: CoroutineDispatcher,
        diagnosticLogger: DiagnosticLogger
    ): FfmpegAudioSlicerAdapter {
        val dispatchers = object : DispatcherProvider {
            override val main: CoroutineDispatcher = dispatcher
            override val io: CoroutineDispatcher = dispatcher
            override val default: CoroutineDispatcher = dispatcher
            override val unconfined: CoroutineDispatcher = dispatcher
        }
        return FfmpegAudioSlicerAdapter(
            context = context,
            nativeInitializer = nativeInitializer,
            commandBuilder = FfmpegCommandBuilder(),
            storageGateway = storageGateway,
            fastContentHasher = FastContentHasher(dispatchers),
            httpClient = httpClient,
            dispatchers = dispatchers,
            diagnosticLogger = diagnosticLogger
        ).also { it.clock = { 2_000_000L } }
    }

    private class InMemoryDiagnosticLogger : DiagnosticLogger {
        val entries = mutableListOf<DiagnosticLogEntry>()
        override suspend fun record(entry: DiagnosticLogEntry) {
            entries += entry
        }
    }
}
