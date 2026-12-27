package com.personal.tunevault.domain.util

import com.personal.tunevault.domain.model.DiagnosticLogEntry

/**
 * Pure Kotlin formatter generating readable Markdown/text diagnostic reports for clipboard export
 * (RN-F03, ADR-06 Part A).
 */
object DiagnosticReportFormatter {

    fun formatReport(
        entries: List<DiagnosticLogEntry>,
        appVersion: String,
        sdkInt: Int,
        extractorVersion: String?,
        hasPrimaryRoot: Boolean,
        generatedAtEpochMs: Long = System.currentTimeMillis(),
        timestampFormatter: (Long) -> String = ::formatUtcTimestamp
    ): String = buildString {
        appendLine("# Relatório de Diagnóstico — TuneVault")
        appendLine("- Gerado em: ${timestampFormatter(generatedAtEpochMs)}")
        appendLine("- Versão do app: ${appVersion.ifBlank { "desconhecida" }}")
        appendLine("- Android SDK: API $sdkInt")
        appendLine("- Versão yt-dlp: ${extractorVersion?.takeIf { it.isNotBlank() } ?: "não verificada"}")
        appendLine("- Pasta principal SAF configurada: ${if (hasPrimaryRoot) "Sim" else "Não"}")
        appendLine("- Eventos registrados: ${entries.size}")

        if (entries.isEmpty()) {
            appendLine()
            appendLine("Nenhum erro ou aviso registrado.")
            return@buildString
        }

        entries.forEachIndexed { index, entry ->
            appendLine()
            appendLine("---")
            appendLine("## Evento ${index + 1}/${entries.size}")
            append(
                formatEntry(
                    entry = entry,
                    appVersion = entry.appVersion.ifBlank { appVersion },
                    sdkInt = null,
                    extractorVersion = entry.extractorVersion ?: extractorVersion,
                    timestampFormatter = timestampFormatter
                )
            )
            appendLine()
        }
    }.trimEnd()

    fun formatEntry(
        entry: DiagnosticLogEntry,
        appVersion: String = entry.appVersion,
        sdkInt: Int? = null,
        extractorVersion: String? = entry.extractorVersion,
        timestampFormatter: (Long) -> String = ::formatUtcTimestamp
    ): String = buildString {
        appendLine("- Data/Hora: ${timestampFormatter(entry.timestampEpochMs)}")
        appendLine("- Severidade: ${entry.severity.name}")
        appendLine("- Categoria: ${entry.category.name}")
        appendLine("- Operação: ${entry.operation}")
        if (!entry.contextTitle.isNullOrBlank()) {
            appendLine("- Contexto: ${entry.contextTitle}")
        }
        if (!entry.stageOrAttempt.isNullOrBlank()) {
            appendLine("- Estágios/Tentativa: ${entry.stageOrAttempt}")
        }
        if (!entry.targetUrlOrPath.isNullOrBlank()) {
            appendLine("- Alvo: ${DiagnosticPayloadSanitizer.sanitizeUrlOrPath(entry.targetUrlOrPath)}")
        }
        if (!entry.taskId.isNullOrBlank()) {
            appendLine("- Task ID: ${entry.taskId}")
        }
        if (!entry.batchId.isNullOrBlank()) {
            appendLine("- Batch ID: ${entry.batchId}")
        }
        if (appVersion.isNotBlank()) {
            appendLine("- App: $appVersion")
        }
        if (sdkInt != null) {
            appendLine("- Android SDK: API $sdkInt")
        }
        if (!extractorVersion.isNullOrBlank()) {
            appendLine("- yt-dlp: $extractorVersion")
        }
        appendLine("- Resumo: ${entry.summaryMessage}")
        appendLine()
        appendLine("```text")
        appendLine(entry.technicalDetails.ifBlank { entry.summaryMessage })
        append("```")
    }

    /**
     * Converts epoch milliseconds to `YYYY-MM-DD HH:MM:SS UTC` using Howard Hinnant's
     * Gregorian civil-date algorithm so `domain/` needs zero Android or `java.time` imports.
     */
    fun formatUtcTimestamp(epochMs: Long): String {
        val totalSeconds = Math.floorDiv(epochMs, 1_000L)
        val daysSinceEpoch = Math.floorDiv(totalSeconds, 86_400L)
        val secondsOfDay = Math.floorMod(totalSeconds, 86_400L)

        val z = daysSinceEpoch + 719_468L
        val era = if (z >= 0L) z / 146_097L else (z - 146_096L) / 146_097L
        val dayOfEra = z - era * 146_097L
        val yearOfEra = (dayOfEra - dayOfEra / 1_460L + dayOfEra / 36_524L - dayOfEra / 146_096L) / 365L
        var year = yearOfEra + era * 400L
        val dayOfYear = dayOfEra - (365L * yearOfEra + yearOfEra / 4L - yearOfEra / 100L)
        val mp = (5L * dayOfYear + 2L) / 153L
        val day = dayOfYear - (153L * mp + 2L) / 5L + 1L
        val month = if (mp < 10L) mp + 3L else mp - 9L
        if (month <= 2L) {
            year += 1L
        }

        val hour = secondsOfDay / 3_600L
        val minute = (secondsOfDay % 3_600L) / 60L
        val second = secondsOfDay % 60L

        return buildString(23) {
            append(year.toString().padStart(4, '0'))
            append('-')
            append(month.toString().padStart(2, '0'))
            append('-')
            append(day.toString().padStart(2, '0'))
            append(' ')
            append(hour.toString().padStart(2, '0'))
            append(':')
            append(minute.toString().padStart(2, '0'))
            append(':')
            append(second.toString().padStart(2, '0'))
            append(" UTC")
        }
    }
}
