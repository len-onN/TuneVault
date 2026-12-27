package com.personal.tunevault.domain.util

import com.personal.tunevault.domain.model.DiagnosticLogEntry

/**
 * Pure Kotlin sanitizer and `Head + Tail` truncator for diagnostic logs (ADR-06 Part A.2).
 *
 * Preserves the top command/version context and the trailing `ERROR:` / Python traceback / muxer
 * reason so Android's `CursorWindow` never overflows and root causes are never clipped away.
 */
object DiagnosticPayloadSanitizer {

    const val MAX_TECHNICAL_CHARS = 8_192
    const val HEAD_CHARS = 1_536
    const val TAIL_CHARS = 6_400
    const val MAX_SUMMARY_CHARS = 600
    const val MAX_SINGLE_LINE_META_CHARS = 512

    private val SENSITIVE_QUERY_PARAM_REGEX = Regex(
        pattern = """([?&])((?:api_)?key|(?:access_)?token|auth)=([^&#\s"'<>)]+)""",
        option = RegexOption.IGNORE_CASE
    )
    private val CRLF_REGEX = Regex("""\r\n?""")

    fun sanitizeEntry(entry: DiagnosticLogEntry): DiagnosticLogEntry = entry.copy(
        operation = sanitizeMeta(entry.operation),
        summaryMessage = sanitizeSummary(entry.summaryMessage),
        technicalDetails = sanitizeTechnicalDetails(entry.technicalDetails),
        targetUrlOrPath = entry.targetUrlOrPath?.let(::sanitizeUrlOrPath),
        contextTitle = entry.contextTitle?.let(::sanitizeMeta)?.takeIf { it.isNotEmpty() },
        stageOrAttempt = entry.stageOrAttempt?.let(::sanitizeMeta)?.takeIf { it.isNotEmpty() },
        extractorVersion = entry.extractorVersion?.trim()?.takeIf { it.isNotEmpty() },
        appVersion = entry.appVersion.trim()
    )

    fun sanitizeTechnicalDetails(raw: String): String {
        val normalized = maskSensitiveQueryParams(
            raw.replace(CRLF_REGEX, "\n").trim()
        )
        if (normalized.length <= MAX_TECHNICAL_CHARS) {
            return normalized
        }
        val omitted = normalized.length - HEAD_CHARS - TAIL_CHARS
        return buildString(MAX_TECHNICAL_CHARS) {
            append(normalized, 0, HEAD_CHARS)
            append("\n... [truncados ")
            append(omitted)
            append(" caracteres] ...\n")
            append(normalized, normalized.length - TAIL_CHARS, normalized.length)
        }
    }

    fun sanitizeUrlOrPath(raw: String?): String? {
        val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return maskSensitiveQueryParams(trimmed)
    }

    fun sanitizeSummary(raw: String): String {
        val normalized = maskSensitiveQueryParams(
            raw.replace(CRLF_REGEX, "\n").trim()
        )
        if (normalized.length <= MAX_SUMMARY_CHARS) {
            return normalized
        }
        return normalized.take(MAX_SUMMARY_CHARS - 1).trimEnd() + "…"
    }

    fun maskSensitiveQueryParams(input: String): String =
        SENSITIVE_QUERY_PARAM_REGEX.replace(input) { match ->
            val separator = match.groupValues[1]
            val key = match.groupValues[2]
            "$separator$key=***"
        }

    private fun sanitizeMeta(raw: String): String {
        val normalized = maskSensitiveQueryParams(raw.replace(CRLF_REGEX, " ").trim())
        if (normalized.length <= MAX_SINGLE_LINE_META_CHARS) {
            return normalized
        }
        return normalized.take(MAX_SINGLE_LINE_META_CHARS - 1).trimEnd() + "…"
    }
}
