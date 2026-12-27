package com.personal.tunevault.domain.util

import com.personal.tunevault.domain.model.DiagnosticCategory
import com.personal.tunevault.domain.model.DiagnosticLogEntry
import com.personal.tunevault.domain.model.DiagnosticSeverity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticPayloadSanitizerTest {

    @Test
    fun `payload below limit stays intact with normalized newlines`() {
        val raw = "  [youtube] Extracting URL\r\nERROR: Video unavailable\r\n  "

        val result = DiagnosticPayloadSanitizer.sanitizeTechnicalDetails(raw)

        assertEquals("[youtube] Extracting URL\nERROR: Video unavailable", result)
    }

    @Test
    fun `long payload of 25000 chars preserves head context and trailing ERROR line`() {
        val header = "CMD: yt-dlp --version 2026.03.21\nTARGET: https://www.youtube.com/watch?v=abc123def45\n"
        val middle = "x".repeat(25_000)
        val tailError = "\nERROR: Sign in to confirm you're not a bot. Use --cookies-from-browser or --cookies."
        val raw = header + middle + tailError
        assertTrue(raw.length >= 25_000)

        val result = DiagnosticPayloadSanitizer.sanitizeTechnicalDetails(raw)

        assertTrue("Expected <= ${DiagnosticPayloadSanitizer.MAX_TECHNICAL_CHARS} but was ${result.length}",
            result.length <= DiagnosticPayloadSanitizer.MAX_TECHNICAL_CHARS
        )
        assertTrue("Header must be preserved", result.startsWith(header))
        assertTrue("Truncation marker must be present", result.contains("... [truncados "))
        assertTrue("Trailing ERROR must be preserved", result.endsWith(tailError))
    }

    @Test
    fun `masks sensitive query params while preserving canonical YouTube URLs and diagnostics`() {
        val raw = buildString {
            appendLine("URL: https://www.youtube.com/watch?v=abc123def45&list=OLAK5uy_test&token=SECRET123&key=AIzaFakeKey")
            appendLine("Mirror: https://example.com/dl?auth=BearerTopSecret&api_key=XYZ&access_token=TOK&author=pink&monkey=bananas")
            append("HTTP 503 X-RateLimit-Zone: per-ip player_client=android_vr,web_safari")
        }

        val result = DiagnosticPayloadSanitizer.sanitizeTechnicalDetails(raw)

        assertTrue(result.contains("v=abc123def45"))
        assertTrue(result.contains("list=OLAK5uy_test"))
        assertTrue(result.contains("token=***"))
        assertTrue(result.contains("key=***"))
        assertTrue(result.contains("auth=***"))
        assertTrue(result.contains("api_key=***"))
        assertTrue(result.contains("access_token=***"))
        assertTrue(result.contains("author=pink"))
        assertTrue(result.contains("monkey=bananas"))
        assertTrue(result.contains("X-RateLimit-Zone: per-ip"))
        assertTrue(result.contains("player_client=android_vr,web_safari"))
        assertFalse(result.contains("SECRET123"))
        assertFalse(result.contains("AIzaFakeKey"))
        assertFalse(result.contains("BearerTopSecret"))
    }

    @Test
    fun `report formatter renders metadata, entries and empty state`() {
        val emptyReport = DiagnosticReportFormatter.formatReport(
            entries = emptyList(),
            appVersion = "0.1.0",
            sdkInt = 35,
            extractorVersion = "2026.03.21",
            hasPrimaryRoot = true,
            generatedAtEpochMs = 0L
        )
        assertTrue(emptyReport.contains("1970-01-01 00:00:00 UTC"))
        assertTrue(emptyReport.contains("Android SDK: API 35"))
        assertTrue(emptyReport.contains("Nenhum erro ou aviso registrado."))

        val entry = DiagnosticLogEntry(
            id = 1L,
            timestampEpochMs = 1_767_225_600_000L, // 2026-01-01 00:00:00 UTC
            severity = DiagnosticSeverity.ERROR,
            category = DiagnosticCategory.DOWNLOAD_EXTRACTOR,
            operation = "download(VIDEO)",
            summaryMessage = "HTTP 403",
            technicalDetails = "ERROR: HTTP Error 403: Forbidden",
            targetUrlOrPath = "https://www.youtube.com/watch?v=abc123def45&token=LEAK",
            contextTitle = "Live Show",
            taskId = "task-1",
            batchId = "batch-1",
            stageOrAttempt = "Stage0(default): HTTP 403 -> StageB(android_vr): HTTP 403",
            extractorVersion = "2026.03.21",
            appVersion = "0.1.0"
        )
        val report = DiagnosticReportFormatter.formatReport(
            entries = listOf(entry),
            appVersion = "0.1.0",
            sdkInt = 36,
            extractorVersion = "2026.03.21",
            hasPrimaryRoot = false,
            generatedAtEpochMs = 1_767_225_600_000L
        )

        assertTrue(report.contains("2026-01-01 00:00:00 UTC"))
        assertTrue(report.contains("Pasta principal SAF configurada: Não"))
        assertTrue(report.contains("Live Show"))
        assertTrue(report.contains("Stage0(default): HTTP 403 -> StageB(android_vr): HTTP 403"))
        assertTrue(report.contains("ERROR: HTTP Error 403: Forbidden"))
        assertTrue(report.contains("token=***"))
        assertFalse(report.contains("LEAK"))
    }

    @Test
    fun `formatUtcTimestamp converts known dates accurately including leap day`() {
        assertEquals("1970-01-01 00:00:00 UTC", DiagnosticReportFormatter.formatUtcTimestamp(0L))
        assertEquals("2024-02-29 12:34:56 UTC", DiagnosticReportFormatter.formatUtcTimestamp(1_709_210_096_000L))
    }
}
