package com.personal.tunevault.data.local.saf

import com.personal.tunevault.domain.model.MediaType

/**
 * Pure JVM helper for supported offline media extensions, MIME types, path normalization,
 * and fallback metadata parsing required by SAF scanning and imports (ADR-02).
 */
object SupportedMediaFormats {

    val AUDIO_EXTENSIONS: Set<String> = setOf(
        "mp3",
        "m4a",
        "aac",
        "opus",
        "ogg",
        "flac",
        "wav"
    )

    val VIDEO_EXTENSIONS: Set<String> = setOf(
        "mp4",
        "mkv",
        "webm"
    )

    val ALL_SUPPORTED_EXTENSIONS: Set<String> = AUDIO_EXTENSIONS + VIDEO_EXTENSIONS

    private val EXTENSION_TO_MIME: Map<String, String> = mapOf(
        "mp3" to "audio/mpeg",
        "m4a" to "audio/mp4",
        "aac" to "audio/aac",
        "opus" to "audio/opus",
        "ogg" to "audio/ogg",
        "flac" to "audio/flac",
        "wav" to "audio/wav",
        "mp4" to "video/mp4",
        "mkv" to "video/x-matroska",
        "webm" to "video/webm"
    )

    /**
     * Classifies [fileName] into [MediaType.AUDIO], [MediaType.VIDEO], or `null` if unsupported
     * or hidden (dot-prefixed files such as `.trashed-*` or `.nomedia`).
     */
    fun mediaTypeForFileName(fileName: String): MediaType? {
        val trimmed = fileName.trim()
        if (trimmed.isEmpty() || trimmed.startsWith(".")) return null
        val extension = extractExtension(trimmed) ?: return null
        return when (extension) {
            in AUDIO_EXTENSIONS -> MediaType.AUDIO
            in VIDEO_EXTENSIONS -> MediaType.VIDEO
            else -> null
        }
    }

    fun isSupportedFileName(fileName: String): Boolean = mediaTypeForFileName(fileName) != null

    fun extractExtension(fileName: String): String? {
        val lastDot = fileName.lastIndexOf('.')
        if (lastDot <= 0 || lastDot == fileName.lastIndex) return null
        return fileName.substring(lastDot + 1).lowercase()
    }

    fun mimeTypeForFileName(
        fileName: String,
        fallback: String = "application/octet-stream"
    ): String {
        val ext = extractExtension(fileName) ?: return fallback
        return EXTENSION_TO_MIME[ext] ?: fallback
    }

    /**
     * Derives a clean display title from a media file name when embedded metadata lacks a title.
     */
    fun defaultTitleFromFileName(fileName: String): String {
        val trimmed = fileName.trim()
        val lastDot = trimmed.lastIndexOf('.')
        val stem = if (lastDot > 0) trimmed.substring(0, lastDot).trim() else trimmed
        return stem.ifEmpty { trimmed }
    }

    /**
     * Parses track numbers stored in ID3/MP4 metadata such as `"3"`, `"03/12"`, or `"7 of 10"`.
     */
    fun parseTrackNumber(rawValue: String?): Int? {
        val trimmed = rawValue?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val leadingDigits = trimmed.takeWhile { it.isDigit() }
        val parsed = leadingDigits.toIntOrNull() ?: return null
        return parsed.takeIf { it > 0 }
    }

    /**
     * Normalizes a relative SAF folder path (`""` for root / Pasta Geral, `"Ambient/Open Session"` for subfolders)
     * and strips traversal segments (`.`, `..`).
     */
    fun normalizeRelativePath(rawPath: String): String =
        rawPath
            .replace('\\', '/')
            .split('/')
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != "." && it != ".." }
            .joinToString(separator = "/")

    /**
     * Sanitizes a single file or directory segment so it cannot escape its parent folder.
     */
    fun sanitizeSegmentName(rawName: String): String =
        rawName
            .replace('/', '_')
            .replace('\\', '_')
            .trim()
}
