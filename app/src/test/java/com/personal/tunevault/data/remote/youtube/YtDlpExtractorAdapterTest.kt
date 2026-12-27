package com.personal.tunevault.data.remote.youtube

import android.content.Context
import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DispatcherProvider
import com.personal.tunevault.data.local.db.mapper.SliceSegmentsSerializer
import com.personal.tunevault.data.media.NativeBinaryEnvironment
import com.personal.tunevault.data.media.NativeBinaryInitializer
import com.personal.tunevault.domain.model.DiagnosticCategory
import com.personal.tunevault.domain.model.DiagnosticLogEntry
import com.personal.tunevault.domain.model.DiagnosticSeverity
import com.personal.tunevault.domain.model.DownloadMode
import com.personal.tunevault.domain.model.DownloadProgress
import com.personal.tunevault.domain.model.DownloadRequest
import com.personal.tunevault.domain.model.VideoQuality
import com.personal.tunevault.domain.service.DiagnosticLogger
import com.personal.tunevault.domain.service.NoOpDiagnosticLogger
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
        val logger = RecordingDiagnosticLogger()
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
        adapter = createAdapter(engine, prefsRepo, Dispatchers.Unconfined, logger)

        val events = adapter.download(sampleVideoRequest(outputDir)).toList()

        assertEquals(1, engine.executedRequests.size)
        assertEquals(listOf("proc_test_1"), engine.destroyedProcessIds)
        assertTrue(engine.updateChannels.isEmpty())
        assertTrue(events.last() is DownloadProgress.Cancelled)
        assertTrue("User cancellation must record zero diagnostic logs", logger.entries.isEmpty())
    }

    @Test(timeout = 15_000L)
    fun `exhausted 403 download records single consolidated entry with Stage0 StageB StageC trail`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val prefsRepo = InMemoryPreferencesRepository()
        val logger = RecordingDiagnosticLogger()
        val outputDir = File(tempDir, "dl_403_exhaust").apply { mkdirs() }

        var attempt = 0
        val engine = FakeYtDlpEngine(
            onlineUpdateCompleted = true,
            installedVersion = "2026.03.21",
            updateHandler = { _ ->
                YtDlpRawUpdateStatus.ALREADY_UP_TO_DATE to "2026.03.21"
            },
            executeHandler = { _, _, _ ->
                attempt++
                if (attempt <= 2) {
                    throw YoutubeDLException("ERROR: unable to download video data: HTTP Error 403: Forbidden")
                }
                throw YoutubeDLException("ERROR: Requested format is not available. Use --list-formats for a list of available formats")
            }
        )
        val adapter = createAdapter(engine, prefsRepo, dispatcher, logger)

        val events = adapter.download(sampleVideoRequest(outputDir)).toList()

        assertEquals(3, attempt)
        assertTrue(events.last() is DownloadProgress.Failed)
        assertEquals(1, logger.entries.size)
        val log = logger.entries.single()
        assertEquals(DiagnosticSeverity.ERROR, log.severity)
        assertEquals(DiagnosticCategory.DOWNLOAD_EXTRACTOR, log.category)
        assertEquals("proc_test_1", log.taskId)
        assertEquals("2026.03.21", log.extractorVersion)
        assertEquals(
            "Stage0(default): HTTP 403 -> " +
                "StageB(${YtDlpExtractorAdapter.FALLBACK_CLIENTS_PRIMARY}): HTTP 403 -> " +
                "StageC(${YtDlpExtractorAdapter.FALLBACK_CLIENTS_SECONDARY}): Requested format not available",
            log.stageOrAttempt
        )
        assertTrue(log.technicalDetails.contains("HTTP Error 403: Forbidden"))
        assertTrue(log.technicalDetails.contains("Requested format is not available"))
    }

    @Test(timeout = 15_000L)
    fun `fetchVideoInfo and fetchPlaylistInfo log failures with matching diagnostic categories`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val prefsRepo = InMemoryPreferencesRepository()
        val logger = RecordingDiagnosticLogger()
        val engine = FakeYtDlpEngine(
            onlineUpdateCompleted = true,
            installedVersion = "2026.03.21",
            executeHandler = { _, _, _ ->
                throw YoutubeDLException("ERROR: Video unavailable")
            }
        )
        val adapter = createAdapter(engine, prefsRepo, dispatcher, logger)

        val videoRes = adapter.fetchVideoInfo("https://www.youtube.com/watch?v=abc123def45")
        val playlistRes = adapter.fetchPlaylistInfo("https://www.youtube.com/playlist?list=PL1234567890")

        assertTrue(videoRes is AppResult.Failure)
        assertTrue(playlistRes is AppResult.Failure)
        assertEquals(2, logger.entries.size)
        assertEquals(DiagnosticCategory.INSPECT_VIDEO, logger.entries[0].category)
        assertEquals("fetchVideoInfo", logger.entries[0].operation)
        assertEquals(DiagnosticCategory.INSPECT_PLAYLIST, logger.entries[1].category)
        assertEquals("fetchPlaylistInfo", logger.entries[1].operation)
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

    @Test(timeout = 15_000L)
    fun `fetchVideoInfo and fetchPlaylistInfo hit in-memory TTL cache and expire after 10 minutes`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val prefsRepo = InMemoryPreferencesRepository()
        var nowMs = 1_000_000L
        val engine = FakeYtDlpEngine(
            onlineUpdateCompleted = true,
            installedVersion = "2026.03.21",
            executeHandler = { request, _, _ ->
                if (request.hasOption("--flat-playlist")) {
                    YtDlpRawResponse(
                        out = """
                            {
                              "id": "PL1234567890",
                              "title": "Album Cache",
                              "entries": [
                                { "id": "trk00000001", "title": "Faixa 1", "duration": 120.0 }
                              ]
                            }
                        """.trimIndent(),
                        err = "",
                        exitCode = 0
                    )
                } else {
                    YtDlpRawResponse(
                        out = """
                            {
                              "id": "abc123def45",
                              "title": "Cached Video",
                              "uploader": "Artist",
                              "duration": 200.0
                            }
                        """.trimIndent(),
                        err = "",
                        exitCode = 0
                    )
                }
            }
        )
        val adapter = createAdapter(engine, prefsRepo, dispatcher).also { it.clock = { nowMs } }

        val v1 = adapter.fetchVideoInfo("https://www.youtube.com/watch?v=abc123def45")
        val v2 = adapter.fetchVideoInfo("https://m.youtube.com/watch?v=abc123def45&pp=track")
        assertTrue(v1 is AppResult.Success)
        assertTrue(v2 is AppResult.Success)
        assertEquals(1, engine.executedRequests.size)

        val p1 = adapter.fetchPlaylistInfo("https://www.youtube.com/playlist?list=PL1234567890", maxEntries = 100)
        val p2 = adapter.fetchPlaylistInfo("https://www.youtube.com/playlist?list=PL1234567890", maxEntries = 100)
        assertTrue(p1 is AppResult.Success)
        assertTrue(p2 is AppResult.Success)
        assertEquals(2, engine.executedRequests.size)

        // Advance clock by 11 minutes -> TTL (10 min) expired.
        nowMs += 11L * 60L * 1_000L
        val v3 = adapter.fetchVideoInfo("https://www.youtube.com/watch?v=abc123def45")
        val p3 = adapter.fetchPlaylistInfo("https://www.youtube.com/playlist?list=PL1234567890", maxEntries = 100)
        assertTrue(v3 is AppResult.Success)
        assertTrue(p3 is AppResult.Success)
        assertEquals(4, engine.executedRequests.size)
    }

    @Test(timeout = 15_000L)
    fun `sticky player_client promotes winning fallback so track 2 succeeds on first attempt`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val prefsRepo = InMemoryPreferencesRepository()
        val dir1 = File(tempDir, "sticky_t1").apply { mkdirs() }
        val dir2 = File(tempDir, "sticky_t2").apply { mkdirs() }

        val engine = FakeYtDlpEngine(
            onlineUpdateCompleted = true,
            installedVersion = "2026.03.21",
            updateHandler = { YtDlpRawUpdateStatus.ALREADY_UP_TO_DATE to "2026.03.21" },
            executeHandler = { request, _, _ ->
                val extractorArgs = request.getOption("--extractor-args")
                if (extractorArgs == null) {
                    throw YoutubeDLException("ERROR: unable to download video data: HTTP Error 403: Forbidden")
                }
                writeFakeDownloadedMp4(request)
                YtDlpRawResponse(out = "", err = "", exitCode = 0)
            }
        )
        val adapter = createAdapter(engine, prefsRepo, dispatcher)

        // Track 1: default fails (403), FALLBACK_CLIENTS_PRIMARY succeeds and is promoted.
        val track1Events = adapter.download(
            DownloadRequest("t1", "https://www.youtube.com/watch?v=abc123def45", DownloadMode.VIDEO, dir1.absolutePath, VideoQuality.P720)
        ).toList()
        assertTrue(track1Events.last() is DownloadProgress.Completed)
        assertEquals(2, engine.executedRequests.size)
        assertEquals(null, engine.executedRequests[0].getOption("--extractor-args"))
        assertEquals(
            "youtube:player_client=${YtDlpExtractorAdapter.FALLBACK_CLIENTS_PRIMARY}",
            engine.executedRequests[1].getOption("--extractor-args")
        )

        // Track 2: starts directly with promoted sticky client -> 1 single Python execution!
        val track2Events = adapter.download(
            DownloadRequest("t2", "https://www.youtube.com/watch?v=xyz98765432", DownloadMode.VIDEO, dir2.absolutePath, VideoQuality.P720)
        ).toList()
        assertTrue(track2Events.last() is DownloadProgress.Completed)
        assertEquals(3, engine.executedRequests.size)
        assertEquals(
            "youtube:player_client=${YtDlpExtractorAdapter.FALLBACK_CLIENTS_PRIMARY}",
            engine.executedRequests[2].getOption("--extractor-args")
        )
    }

    @Test(timeout = 15_000L)
    fun `sticky player_client self-heals by clearing cache and recovering when sticky client gets 403`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val prefsRepo = InMemoryPreferencesRepository()
        val dir = File(tempDir, "sticky_heal").apply { mkdirs() }

        val engine = FakeYtDlpEngine(
            onlineUpdateCompleted = true,
            installedVersion = "2026.03.21",
            updateHandler = { YtDlpRawUpdateStatus.ALREADY_UP_TO_DATE to "2026.03.21" },
            executeHandler = { request, _, _ ->
                val args = request.getOption("--extractor-args")
                if (args == "youtube:player_client=${YtDlpExtractorAdapter.FALLBACK_CLIENTS_PRIMARY}") {
                    throw YoutubeDLException("ERROR: HTTP Error 403: Forbidden")
                }
                writeFakeDownloadedMp4(request)
                YtDlpRawResponse(out = "", err = "", exitCode = 0)
            }
        )
        val adapter = createAdapter(engine, prefsRepo, dispatcher)
        adapter.workingClientCache.recordSuccess(YtDlpExtractorAdapter.FALLBACK_CLIENTS_PRIMARY)

        val events = adapter.download(sampleVideoRequest(dir)).toList()

        assertTrue(events.last() is DownloadProgress.Completed)
        assertEquals(2, engine.executedRequests.size)
        assertEquals(
            "youtube:player_client=${YtDlpExtractorAdapter.FALLBACK_CLIENTS_PRIMARY}",
            engine.executedRequests[0].getOption("--extractor-args")
        )
        assertEquals(null, engine.executedRequests[1].getOption("--extractor-args"))
        assertEquals(null, adapter.workingClientCache.getValidClient())
    }

    @Test(timeout = 15_000L)
    fun `expanded recoverable markers like nsig extraction failed trigger fallback recovery`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val prefsRepo = InMemoryPreferencesRepository()
        val dir = File(tempDir, "nsig_recovery").apply { mkdirs() }

        var calls = 0
        val engine = FakeYtDlpEngine(
            onlineUpdateCompleted = true,
            installedVersion = "2026.03.21",
            updateHandler = { YtDlpRawUpdateStatus.ALREADY_UP_TO_DATE to "2026.03.21" },
            executeHandler = { request, _, _ ->
                calls++
                if (calls == 1) {
                    throw YoutubeDLException("ERROR: [youtube] nsig extraction failed: some formats may be missing")
                }
                writeFakeDownloadedMp4(request)
                YtDlpRawResponse(out = "", err = "", exitCode = 0)
            }
        )
        val adapter = createAdapter(engine, prefsRepo, dispatcher)

        val events = adapter.download(sampleVideoRequest(dir)).toList()

        assertTrue(events.last() is DownloadProgress.Completed)
        assertEquals(2, calls)
        assertEquals(
            "youtube:player_client=${YtDlpExtractorAdapter.FALLBACK_CLIENTS_PRIMARY}",
            engine.executedRequests[1].getOption("--extractor-args")
        )
        assertTrue(YtDlpExtractorAdapter.isRecoverableYoutubeBlock(YoutubeDLException("Sign in to confirm you're not a bot")))
        assertTrue(YtDlpExtractorAdapter.isRecoverableYoutubeBlock(YoutubeDLException("HTTP Error 429: Too Many Requests")))
        assertTrue(YtDlpExtractorAdapter.isRecoverableYoutubeBlock(YoutubeDLException("signature extraction failed")))
    }

    @Test(timeout = 15_000L)
    fun `updateExtractor DONE clears both inspectionCache and workingClientCache`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val prefsRepo = InMemoryPreferencesRepository()
        val engine = FakeYtDlpEngine(
            onlineUpdateCompleted = true,
            installedVersion = "2026.03.20",
            updateHandler = { YtDlpRawUpdateStatus.DONE to "2026.03.25" },
            executeHandler = { _, _, _ ->
                YtDlpRawResponse(
                    out = """{"id":"abc123def45","title":"Cached","duration":60.0}""",
                    err = "",
                    exitCode = 0
                )
            }
        )
        val adapter = createAdapter(engine, prefsRepo, dispatcher)
        adapter.workingClientCache.recordSuccess(YtDlpExtractorAdapter.FALLBACK_CLIENTS_PRIMARY)
        adapter.fetchVideoInfo("https://www.youtube.com/watch?v=abc123def45")
        assertEquals(1, engine.executedRequests.size)

        val updateRes = adapter.updateExtractor()
        assertTrue(updateRes is AppResult.Success && updateRes.data.updated)
        assertEquals(null, adapter.workingClientCache.getValidClient())

        // Cache was cleared -> next fetch hits engine again with default client.
        adapter.fetchVideoInfo("https://www.youtube.com/watch?v=abc123def45")
        assertEquals(2, engine.executedRequests.size)
        assertEquals(null, engine.executedRequests[1].getOption("--extractor-args"))
    }

    @Test(timeout = 15_000L)
    fun `download parses acodec abr and format_id from companion info json into audioProbe`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val prefsRepo = InMemoryPreferencesRepository()
        val dir = File(tempDir, "probe_opus").apply { mkdirs() }
        val engine = FakeYtDlpEngine(
            onlineUpdateCompleted = true,
            installedVersion = "2026.03.21",
            executeHandler = { request, _, _ ->
                val outDir = File(request.getOption("-o")!!).parentFile!!.apply { mkdirs() }
                File(outDir, "Song [abc123def45].opus").writeBytes(ByteArray(4096) { 2 })
                File(outDir, "Song [abc123def45].info.json").writeText(
                    """
                    {
                      "id": "abc123def45",
                      "title": "High Fidelity Song",
                      "duration": 180.0,
                      "acodec": "opus",
                      "vcodec": "none",
                      "abr": 156.2,
                      "format_id": "251"
                    }
                    """.trimIndent()
                )
                YtDlpRawResponse(out = "", err = "", exitCode = 0)
            }
        )
        val adapter = createAdapter(engine, prefsRepo, dispatcher).also {
            it.localMediaProber = { YtDlpExtractorAdapter.LocalFileProbe(durationMs = 180_000L, bitrateKbps = null) }
        }

        val events = adapter.download(
            DownloadRequest("p_opus", "https://www.youtube.com/watch?v=abc123def45", DownloadMode.SINGLE_AUDIO, dir.absolutePath)
        ).toList()

        val completed = events.last() as DownloadProgress.Completed
        assertEquals("OPUS", completed.result.audioProbe.audioCodec)
        assertEquals(156, completed.result.audioProbe.audioBitrateKbps)
        assertEquals("251", completed.result.audioProbe.sourceFormatId)
        assertFalse(completed.result.audioProbe.wasReencoded)
    }

    @Test(timeout = 15_000L)
    fun `degraded itag 139 fallback emits WARNING and is NOT promoted to WorkingPlayerClientCache`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val prefsRepo = InMemoryPreferencesRepository()
        val logger = RecordingDiagnosticLogger()
        val dir = File(tempDir, "degraded_139").apply { mkdirs() }

        var calls = 0
        val engine = FakeYtDlpEngine(
            onlineUpdateCompleted = true,
            installedVersion = "2026.03.21",
            updateHandler = { YtDlpRawUpdateStatus.ALREADY_UP_TO_DATE to "2026.03.21" },
            executeHandler = { request, _, _ ->
                calls++
                if (calls == 1) {
                    throw YoutubeDLException("ERROR: HTTP Error 403: Forbidden")
                }
                val outDir = File(request.getOption("-o")!!).parentFile!!.apply { mkdirs() }
                File(outDir, "Low Song [abc123def45].m4a").writeBytes(ByteArray(1024) { 1 })
                File(outDir, "Low Song [abc123def45].info.json").writeText(
                    """
                    {
                      "id": "abc123def45",
                      "title": "Low Quality Fallback",
                      "duration": 180.0,
                      "acodec": "mp4a.40.5",
                      "vcodec": "none",
                      "abr": 48.0,
                      "format_id": "139"
                    }
                    """.trimIndent()
                )
                YtDlpRawResponse(out = "", err = "", exitCode = 0)
            }
        )
        val adapter = createAdapter(engine, prefsRepo, dispatcher, logger).also {
            it.localMediaProber = { YtDlpExtractorAdapter.LocalFileProbe(durationMs = 180_000L, bitrateKbps = 48) }
        }

        val events = adapter.download(
            DownloadRequest("p_low", "https://www.youtube.com/watch?v=abc123def45", DownloadMode.SINGLE_AUDIO, dir.absolutePath)
        ).toList()

        val completed = events.last() as DownloadProgress.Completed
        assertEquals("HE-AAC", completed.result.audioProbe.audioCodec)
        assertEquals(48, completed.result.audioProbe.audioBitrateKbps)
        assertEquals("139", completed.result.audioProbe.sourceFormatId)
        assertEquals(
            "Degraded fallback client must NOT be promoted to sticky cache",
            null,
            adapter.workingClientCache.getValidClient()
        )
        assertEquals(1, logger.entries.size)
        val warning = logger.entries.single()
        assertEquals(DiagnosticSeverity.WARNING, warning.severity)
        assertEquals(DiagnosticCategory.DOWNLOAD_EXTRACTOR, warning.category)
        assertEquals("download_low_quality_fallback", warning.operation)
        assertTrue(warning.technicalDetails.contains("139"))
        assertTrue(warning.technicalDetails.contains("48"))
    }

    @Test(timeout = 15_000L)
    fun `sticky client delivering degraded quality is cleared from WorkingPlayerClientCache`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val prefsRepo = InMemoryPreferencesRepository()
        val logger = RecordingDiagnosticLogger()
        val dir = File(tempDir, "sticky_degraded").apply { mkdirs() }

        val engine = FakeYtDlpEngine(
            onlineUpdateCompleted = true,
            installedVersion = "2026.03.21",
            executeHandler = { request, _, _ ->
                val outDir = File(request.getOption("-o")!!).parentFile!!.apply { mkdirs() }
                File(outDir, "Muxed [abc123def45].mp4").writeBytes(ByteArray(1024) { 1 })
                File(outDir, "Muxed [abc123def45].info.json").writeText(
                    """
                    {
                      "id": "abc123def45",
                      "title": "Degraded Muxed",
                      "duration": 180.0,
                      "acodec": "mp4a.40.2",
                      "vcodec": "avc1",
                      "abr": 96.0,
                      "format_id": "18"
                    }
                    """.trimIndent()
                )
                YtDlpRawResponse(out = "", err = "", exitCode = 0)
            }
        )
        val adapter = createAdapter(engine, prefsRepo, dispatcher, logger).also {
            it.workingClientCache.recordSuccess(YtDlpExtractorAdapter.FALLBACK_CLIENTS_PRIMARY)
            // Simulated combined video+audio bitrate of 2500 kbps must NOT be reported as audioBitrateKbps!
            it.localMediaProber = { YtDlpExtractorAdapter.LocalFileProbe(durationMs = 180_000L, bitrateKbps = 2500) }
        }

        val events = adapter.download(sampleVideoRequest(dir)).toList()

        val completed = events.last() as DownloadProgress.Completed
        assertEquals(96, completed.result.audioProbe.audioBitrateKbps)
        assertEquals("18", completed.result.audioProbe.sourceFormatId)
        assertEquals(null, adapter.workingClientCache.getValidClient())
        assertEquals(1, logger.entries.size)
        assertEquals(DiagnosticSeverity.WARNING, logger.entries.single().severity)
    }

    @Test
    fun `resolveAudioStreamProbe avoids cover inflation on m4a and uses math fallback only on coverless containers`() {
        // M4A with no retriever bitrate and no info.json abr -> must NOT use fileSize*8/duration (could include cover art).
        val m4aProbe = YtDlpExtractorAdapter.resolveAudioStreamProbe(
            downloadedFileName = "track.m4a",
            mediaType = com.personal.tunevault.domain.model.MediaType.AUDIO,
            durationMs = 10_000L,
            fileSizeBytes = 600_000L,
            localBitrateKbps = null,
            videoInfo = null
        )
        assertEquals("AAC", m4aProbe.audioCodec)
        assertEquals(null, m4aProbe.audioBitrateKbps)

        // Opus (coverless) with no retriever bitrate and no info.json abr -> safe math fallback: 200_000 * 8 / 10_000 = 160 kbps.
        val opusProbe = YtDlpExtractorAdapter.resolveAudioStreamProbe(
            downloadedFileName = "track.opus",
            mediaType = com.personal.tunevault.domain.model.MediaType.AUDIO,
            durationMs = 10_000L,
            fileSizeBytes = 200_000L,
            localBitrateKbps = null,
            videoInfo = null
        )
        assertEquals("OPUS", opusProbe.audioCodec)
        assertEquals(160, opusProbe.audioBitrateKbps)
    }

    @Test(timeout = 15_000L)
    fun `sticky client missing dub track fails with Requested format not available, clears sticky cache and recovers`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val prefsRepo = InMemoryPreferencesRepository()
        val dir = File(tempDir, "sticky_dub_recover").apply { mkdirs() }

        val engine = FakeYtDlpEngine(
            onlineUpdateCompleted = true,
            installedVersion = "2026.03.21",
            updateHandler = { YtDlpRawUpdateStatus.ALREADY_UP_TO_DATE to "2026.03.21" },
            executeHandler = { request, _, _ ->
                val args = request.getOption("--extractor-args")
                if (args == "youtube:player_client=${YtDlpExtractorAdapter.FALLBACK_CLIENTS_PRIMARY}") {
                    throw YoutubeDLException(
                        "ERROR: [youtube] abc123def45: Requested format is not available. Use --list-formats for a list of available formats"
                    )
                }
                writeFakeDownloadedMp4(request)
                YtDlpRawResponse(out = "", err = "", exitCode = 0)
            }
        )
        val adapter = createAdapter(engine, prefsRepo, dispatcher)
        adapter.workingClientCache.recordSuccess(YtDlpExtractorAdapter.FALLBACK_CLIENTS_PRIMARY)

        val events = adapter.download(
            DownloadRequest(
                processId = "proc_dub_1",
                url = "https://www.youtube.com/watch?v=abc123def45",
                mode = DownloadMode.VIDEO,
                outputDirectoryPath = dir.absolutePath,
                videoQuality = VideoQuality.P720,
                selectedAudioTrackKeys = listOf("dub:pt-BR")
            )
        ).toList()

        assertTrue(events.last() is DownloadProgress.Completed)
        assertEquals(2, engine.executedRequests.size)
        assertEquals(
            "youtube:player_client=${YtDlpExtractorAdapter.FALLBACK_CLIENTS_PRIMARY}",
            engine.executedRequests[0].getOption("--extractor-args")
        )
        assertEquals(null, engine.executedRequests[1].getOption("--extractor-args"))
        assertEquals(null, adapter.workingClientCache.getValidClient())
    }

    private fun createAdapter(
        engine: FakeYtDlpEngine,
        prefsRepo: InMemoryPreferencesRepository,
        dispatcher: CoroutineDispatcher,
        diagnosticLogger: DiagnosticLogger = NoOpDiagnosticLogger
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
            dispatchers = dispatchers,
            diagnosticLogger = diagnosticLogger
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

private class RecordingDiagnosticLogger : DiagnosticLogger {
    val entries = mutableListOf<DiagnosticLogEntry>()

    override suspend fun record(entry: DiagnosticLogEntry) {
        entries += entry
    }
}
