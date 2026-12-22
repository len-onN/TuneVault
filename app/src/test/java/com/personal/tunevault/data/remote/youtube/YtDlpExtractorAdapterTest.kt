package com.personal.tunevault.data.remote.youtube

import android.content.Context
import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DispatcherProvider
import com.personal.tunevault.data.local.db.mapper.SliceSegmentsSerializer
import com.personal.tunevault.data.media.NativeBinaryEnvironment
import com.personal.tunevault.data.media.NativeBinaryInitializer
import com.personal.tunevault.domain.model.DownloadMode
import com.personal.tunevault.domain.model.DownloadProgress
import com.personal.tunevault.domain.model.DownloadRequest
import com.personal.tunevault.domain.model.VideoQuality
import com.personal.tunevault.domain.usecase.storage.InMemoryPreferencesRepository
import com.yausername.youtubedl_android.YoutubeDLException
import com.yausername.youtubedl_android.YoutubeDLRequest
import io.mockk.coEvery
import io.mockk.mockk
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class YtDlpExtractorAdapterTest {

    private lateinit var tempDir: File
    private lateinit var nativeInitializer: NativeBinaryInitializer
    private lateinit var context: Context

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("tunevault_ytdlp_test").toFile()
        context = mockk(relaxed = true)
        nativeInitializer = mockk()
        coEvery { nativeInitializer.ensureInitialized() } returns AppResult.Success(
            NativeBinaryEnvironment(
                ffmpegExecutablePath = "/native/libffmpeg.so",
                nativeLibraryDir = "/native",
                ldLibraryPath = "/lib",
                tmpDirPath = tempDir.absolutePath
            )
        )
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test(timeout = 15_000L)
    fun `fresh install bootstraps nightly update before first download and persists version`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val prefsRepo = InMemoryPreferencesRepository()
        val engine = FakeYtDlpEngine(
            onlineUpdateCompleted = false,
            installedVersion = "2025.11.12",
            updateHandler = { channel ->
                assertEquals(YtDlpUpdateChannel.NIGHTLY, channel)
                YtDlpRawUpdateStatus.DONE to "2026.03.20"
            },
            executeHandler = { request, _, _ ->
                writeFakeDownloadedMp4(request)
                YtDlpRawResponse(out = "", err = "", exitCode = 0)
            }
        )
        val adapter = createAdapter(engine, prefsRepo, dispatcher)

        val events = adapter.download(sampleVideoRequest(tempDir)).toList()

        assertEquals(listOf(YtDlpUpdateChannel.NIGHTLY), engine.updateChannels)
        assertEquals(1, engine.executedRequests.size)
        assertEquals("2026.03.20", prefsRepo.getPreferences().ytDlpVersion)
        assertTrue(events.last() is DownloadProgress.Completed)
    }

    @Test(timeout = 15_000L)
    fun `http 403 cleans partial files updates yt-dlp and retries default client to succeed`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val prefsRepo = InMemoryPreferencesRepository()
        val outputDir = File(tempDir, "dl_403_ota").apply { mkdirs() }
        val stalePartFile = File(outputDir, "video.mp4.part")
        val staleYtdlFile = File(outputDir, "video.mp4.ytdl")

        var attempt = 0
        val engine = FakeYtDlpEngine(
            onlineUpdateCompleted = true,
            installedVersion = "2025.11.12",
            updateHandler = { _ ->
                YtDlpRawUpdateStatus.DONE to "2026.03.21"
            },
            executeHandler = { request, _, _ ->
                attempt++
                if (attempt == 1) {
                    stalePartFile.writeText("partial")
                    staleYtdlFile.writeText("state")
                    throw YoutubeDLException(
                        "WARNING: [youtube] Some client formats skipped.\n" +
                            "ERROR: unable to download video data: HTTP Error 403: Forbidden"
                    )
                }
                assertFalse("stale .part must be removed before retry", stalePartFile.exists())
                assertFalse("stale .ytdl must be removed before retry", staleYtdlFile.exists())
                writeFakeDownloadedMp4(request)
                YtDlpRawResponse(out = "", err = "", exitCode = 0)
            }
        )
        val adapter = createAdapter(engine, prefsRepo, dispatcher)

        val events = adapter.download(sampleVideoRequest(outputDir)).toList()

        assertEquals(2, attempt)
        assertEquals(listOf(YtDlpUpdateChannel.NIGHTLY), engine.updateChannels)
        assertEquals(null, engine.executedRequests[0].getOption("--extractor-args"))
        assertEquals(null, engine.executedRequests[1].getOption("--extractor-args"))
        assertEquals("2026.03.21", prefsRepo.getPreferences().ytDlpVersion)
        assertTrue(events.last() is DownloadProgress.Completed)
    }

    @Test(timeout = 15_000L)
    fun `http 403 falls back across primary and secondary player clients when already up to date`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val prefsRepo = InMemoryPreferencesRepository()
        val outputDir = File(tempDir, "dl_403_clients").apply { mkdirs() }

        var attempt = 0
        val engine = FakeYtDlpEngine(
            onlineUpdateCompleted = true,
            installedVersion = "2026.03.21",
            updateHandler = { _ ->
                YtDlpRawUpdateStatus.ALREADY_UP_TO_DATE to "2026.03.21"
            },
            executeHandler = { request, _, _ ->
                attempt++
                if (attempt <= 2) {
                    File(outputDir, "attempt_$attempt.part").writeText("partial")
                    throw YoutubeDLException("ERROR: unable to download video data: HTTP Error 403: Forbidden")
                }
                assertTrue(
                    "output directory must be cleaned before fallback attempt",
                    outputDir.listFiles().isNullOrEmpty()
                )
                writeFakeDownloadedMp4(request)
                YtDlpRawResponse(out = "", err = "", exitCode = 0)
            }
        )
        val adapter = createAdapter(engine, prefsRepo, dispatcher)

        val events = adapter.download(sampleVideoRequest(outputDir)).toList()

        assertEquals(3, attempt)
        assertEquals(null, engine.executedRequests[0].getOption("--extractor-args"))
        assertEquals(
            "youtube:player_client=${YtDlpExtractorAdapter.FALLBACK_CLIENTS_PRIMARY}",
            engine.executedRequests[1].getOption("--extractor-args")
        )
        assertEquals(
            "youtube:player_client=${YtDlpExtractorAdapter.FALLBACK_CLIENTS_SECONDARY}",
            engine.executedRequests[2].getOption("--extractor-args")
        )
        assertTrue(events.last() is DownloadProgress.Completed)
    }

    @Test(timeout = 15_000L)
    fun `cancelProcess stops retry pipeline after recoverable 403 and emits Cancelled`() = runTest {
        val prefsRepo = InMemoryPreferencesRepository()
        val outputDir = File(tempDir, "dl_cancel").apply { mkdirs() }
        lateinit var adapter: YtDlpExtractorAdapter

        val engine = FakeYtDlpEngine(
            onlineUpdateCompleted = true,
            installedVersion = "2026.03.21",
            updateHandler = { _ ->
                YtDlpRawUpdateStatus.ALREADY_UP_TO_DATE to "2026.03.21"
            },
            executeHandler = { _, processId, _ ->
                if (processId != null) {
                    // Use UNDISPATCHED + Dispatchers.Unconfined so cancelProcess runs synchronously before throwing.
                    CoroutineScope(Dispatchers.Unconfined).launch(start = CoroutineStart.UNDISPATCHED) {
                        adapter.cancelProcess(processId)
                    }
                }
                throw YoutubeDLException("ERROR: unable to download video data: HTTP Error 403: Forbidden")
            }
        )
        adapter = createAdapter(engine, prefsRepo, Dispatchers.Unconfined)

        val events = adapter.download(sampleVideoRequest(outputDir)).toList()

        assertEquals(1, engine.executedRequests.size)
        assertEquals(listOf("proc_test_1"), engine.destroyedProcessIds)
        assertTrue(engine.updateChannels.isEmpty())
        assertTrue(events.last() is DownloadProgress.Cancelled)
    }

    @Test(timeout = 15_000L)
    fun `updateExtractor falls back to STABLE channel when NIGHTLY fails`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val prefsRepo = InMemoryPreferencesRepository()
        val engine = FakeYtDlpEngine(
            onlineUpdateCompleted = true,
            installedVersion = "2025.11.12",
            updateHandler = { channel ->
                if (channel == YtDlpUpdateChannel.NIGHTLY) {
                    throw YoutubeDLException("GitHub nightly unavailable")
                }
                YtDlpRawUpdateStatus.DONE to "2026.03.01"
            }
        )
        val adapter = createAdapter(engine, prefsRepo, dispatcher)

        val result = adapter.updateExtractor()

        assertTrue(result is AppResult.Success)
        val status = (result as AppResult.Success).data
        assertTrue(status.updated)
        assertEquals("2026.03.01", status.version)
        assertTrue(status.message.contains("Stable"))
        assertEquals(
            listOf(YtDlpUpdateChannel.NIGHTLY, YtDlpUpdateChannel.STABLE),
            engine.updateChannels
        )
        assertEquals("2026.03.01", prefsRepo.getPreferences().ytDlpVersion)
    }

    @Test(timeout = 15_000L)
    fun `fetchPlaylistInfo parses flat-playlist response and omits unavailable items`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val prefsRepo = InMemoryPreferencesRepository()
        val engine = FakeYtDlpEngine(
            onlineUpdateCompleted = true,
            installedVersion = "2026.03.21",
            executeHandler = { request, _, _ ->
                assertTrue(request.hasOption("--flat-playlist"))
                assertTrue(request.hasOption("--yes-playlist"))
                assertEquals("101", request.getOption("--playlist-end"))
                YtDlpRawResponse(
                    out = """
                        {
                          "id": "PL1234567890",
                          "title": "Show Completo",
                          "uploader": "Banda X",
                          "entries": [
                            { "id": "trk00000001", "title": "Faixa 1", "duration": 180.0 },
                            { "id": "trk00000002", "title": "[Unavailable video]" },
                            { "id": "trk00000003", "title": "Faixa 2", "duration": 210.0 }
                          ]
                        }
                    """.trimIndent(),
                    err = "",
                    exitCode = 0
                )
            }
        )
        val adapter = createAdapter(engine, prefsRepo, dispatcher)

        val result = adapter.fetchPlaylistInfo(
            url = "https://www.youtube.com/playlist?list=PL1234567890",
            maxEntries = 100
        )

        assertTrue(result is AppResult.Success)
        val info = (result as AppResult.Success).data
        assertEquals("Show Completo", info.title)
        assertEquals(2, info.entries.size)
        assertEquals(1, info.unavailableCount)
        assertEquals(390_000L, info.totalDurationMs)
    }

    private fun createAdapter(
        engine: FakeYtDlpEngine,
        prefsRepo: InMemoryPreferencesRepository,
        dispatcher: CoroutineDispatcher
    ): YtDlpExtractorAdapter {
        val dispatchers = object : DispatcherProvider {
            override val main: CoroutineDispatcher = dispatcher
            override val io: CoroutineDispatcher = dispatcher
            override val default: CoroutineDispatcher = dispatcher
            override val unconfined: CoroutineDispatcher = dispatcher
        }
        return YtDlpExtractorAdapter(
            context = context,
            nativeInitializer = nativeInitializer,
            engine = engine,
            requestBuilder = YtDlpRequestBuilder(),
            preferencesRepository = prefsRepo,
            json = SliceSegmentsSerializer.defaultJson,
            dispatchers = dispatchers
        ).also { it.clock = { 1_000_000L } }
    }

    private fun sampleVideoRequest(outputDir: File): DownloadRequest = DownloadRequest(
        processId = "proc_test_1",
        url = "https://www.youtube.com/watch?v=abc123def45",
        mode = DownloadMode.VIDEO,
        outputDirectoryPath = outputDir.absolutePath,
        videoQuality = VideoQuality.P720
    )

    private fun writeFakeDownloadedMp4(request: YoutubeDLRequest) {
        val outputTemplate = request.getOption("-o") ?: error("Missing -o option")
        val targetDir = File(outputTemplate).parentFile ?: error("Missing output dir")
        targetDir.mkdirs()
        File(targetDir, "Sample Video [abc123def45].mp4").writeBytes(ByteArray(32) { 1 })
    }
}

private class FakeYtDlpEngine(
    private var onlineUpdateCompleted: Boolean,
    private var installedVersion: String?,
    private val updateHandler: (YtDlpUpdateChannel) -> Pair<YtDlpRawUpdateStatus?, String?> = {
        YtDlpRawUpdateStatus.ALREADY_UP_TO_DATE to installedVersion
    },
    private val executeHandler: (YoutubeDLRequest, String?, ((Float, Long, String) -> Unit)?) -> YtDlpRawResponse = { _, _, _ ->
        YtDlpRawResponse(out = "", err = "", exitCode = 0)
    }
) : YtDlpEngine {
    val executedRequests = mutableListOf<YoutubeDLRequest>()
    val updateChannels = mutableListOf<YtDlpUpdateChannel>()
    val destroyedProcessIds = mutableListOf<String>()

    override fun execute(
        request: YoutubeDLRequest,
        processId: String?,
        onProgress: ((Float, Long, String) -> Unit)?
    ): YtDlpRawResponse {
        executedRequests += request
        return executeHandler(request, processId, onProgress)
    }

    override fun destroyProcessById(processId: String): Boolean {
        destroyedProcessIds += processId
        return true
    }

    override fun updateYoutubeDL(channel: YtDlpUpdateChannel): YtDlpRawUpdateStatus? {
        updateChannels += channel
        val (status, newVersion) = updateHandler(channel)
        if (status == YtDlpRawUpdateStatus.DONE) {
            onlineUpdateCompleted = true
        }
        if (newVersion != null) {
            installedVersion = newVersion
        }
        return status
    }

    override fun hasCompletedOnlineUpdate(): Boolean = onlineUpdateCompleted

    override fun readInstalledVersion(): String? = installedVersion
}
