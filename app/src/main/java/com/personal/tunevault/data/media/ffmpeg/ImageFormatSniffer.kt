package com.personal.tunevault.data.media.ffmpeg

import java.io.File

/**
 * Pure JVM magic-byte image format sniffer (ADR-07 Part B.1).
 *
 * Prevents YouTube `image/webp` thumbnails saved with a `.jpg` extension from tricking FFmpeg
 * into passing `-c:v copy` to MP4/M4A (`ipod`) or ID3 muxers, which previously caused silent
 * full-album audio re-encoding.
 */
object ImageFormatSniffer {

    private const val HEADER_SIZE = 12

    private val STREAM_COPY_SAFE_EXTENSIONS = setOf("jpg", "jpeg", "png")

    /**
     * Inspects the first 12 bytes of [bytes] to determine the real image format (`"jpg"`, `"png"`,
     * or `"webp"`), falling back to [fallbackPathOrUrl] extension or `"jpg"` when unrecognized.
     */
    fun detectExtension(bytes: ByteArray, fallbackPathOrUrl: String? = null): String {
        sniffMagicBytes(bytes, bytes.size)?.let { return it }
        return extractFallbackExtension(fallbackPathOrUrl) ?: "jpg"
    }

    /**
     * Inspects up to the first 12 bytes of [file] on disk, falling back to its filename extension
     * when unreadable or unrecognized.
     */
    fun detectExtension(file: File): String {
        if (file.exists() && file.isFile && file.canRead() && file.length() >= 3L) {
            val header = ByteArray(HEADER_SIZE)
            val bytesRead = runCatching {
                file.inputStream().use { input -> input.read(header) }
            }.getOrDefault(0)
            if (bytesRead >= 3) {
                sniffMagicBytes(header, bytesRead)?.let { return it }
            }
        }
        return extractFallbackExtension(file.name) ?: "jpg"
    }

    /**
     * Sniffs magic bytes when [path] points to a readable local file; otherwise derives format
     * from the path extension (useful for unit tests with synthetic paths).
     */
    fun detectExtensionForPath(path: String): String {
        val trimmed = path.trim()
        if (trimmed.isEmpty()) return "jpg"
        return detectExtension(File(trimmed))
    }

    /**
     * Returns `true` only for real JPEG/PNG payloads safe for `-c:v copy` in MP4/M4A/MP3
     * `attached_pic` streams; WebP and unknown payloads must be transcoded via `-c:v mjpeg`.
     */
    fun isStreamCopySafeImage(extension: String): Boolean =
        extension.trim().lowercase() in STREAM_COPY_SAFE_EXTENSIONS

    private fun sniffMagicBytes(bytes: ByteArray, length: Int): String? {
        // JPEG: FF D8 FF
        if (length >= 3 &&
            (bytes[0].toInt() and 0xFF) == 0xFF &&
            (bytes[1].toInt() and 0xFF) == 0xD8 &&
            (bytes[2].toInt() and 0xFF) == 0xFF
        ) {
            return "jpg"
        }

        // PNG: 89 50 4E 47 0D 0A 1A 0A
        if (length >= 8 &&
            (bytes[0].toInt() and 0xFF) == 0x89 &&
            bytes[1].toInt() == 0x50 &&
            bytes[2].toInt() == 0x4E &&
            bytes[3].toInt() == 0x47 &&
            bytes[4].toInt() == 0x0D &&
            bytes[5].toInt() == 0x0A &&
            bytes[6].toInt() == 0x1A &&
            bytes[7].toInt() == 0x0A
        ) {
            return "png"
        }

        // WebP: "RIFF" (0..3) + size (4..7) + "WEBP" (8..11)
        if (length >= 12 &&
            bytes[0].toInt() == 0x52 &&
            bytes[1].toInt() == 0x49 &&
            bytes[2].toInt() == 0x46 &&
            bytes[3].toInt() == 0x46 &&
            bytes[8].toInt() == 0x57 &&
            bytes[9].toInt() == 0x45 &&
            bytes[10].toInt() == 0x42 &&
            bytes[11].toInt() == 0x50
        ) {
            return "webp"
        }

        return null
    }

    private fun extractFallbackExtension(pathOrUrl: String?): String? {
        val raw = pathOrUrl?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val withoutQuery = raw.substringBefore('?').substringBefore('#')
        val lastSegment = withoutQuery.substringAfterLast('/').substringAfterLast('\\')
        val ext = lastSegment.substringAfterLast('.', missingDelimiterValue = "").lowercase()
        return when (ext) {
            "jpg", "jpeg" -> "jpg"
            "png" -> "png"
            "webp" -> "webp"
            else -> null
        }
    }
}
