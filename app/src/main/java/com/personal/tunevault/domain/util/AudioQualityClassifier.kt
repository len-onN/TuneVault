package com.personal.tunevault.domain.util

import com.personal.tunevault.domain.model.AudioQualityTier
import com.personal.tunevault.domain.model.AudioStreamProbe

/**
 * Pure Kotlin psychoacoustic classifier and badge formatter for audio stream fidelity
 * (RN-F04 / ADR-07 Part C.1).
 */
object AudioQualityClassifier {

    const val LOW_BITRATE_THRESHOLD_KBPS = 96
    const val OPUS_HIGH_BITRATE_THRESHOLD_KBPS = 128
    const val LEGACY_HIGH_BITRATE_THRESHOLD_KBPS = 192

    private val LOSSLESS_CODECS = setOf("FLAC", "PCM", "WAV", "ALAC")
    private val LEGACY_LOSSY_CODECS = setOf("AAC", "MP3", "VORBIS")
    private val DEGRADED_ITAG_IDS = setOf("139", "233", "18")

    /**
     * Normalizes raw codec strings (from `.info.json`, `MediaMetadataRetriever` MIME types, or
     * container extensions) into canonical domain labels: `OPUS`, `AAC`, `HE-AAC`, `MP3`,
     * `VORBIS`, `FLAC`, `PCM`, `ALAC`.
     */
    fun normalizeCodec(rawCodec: String?): String? {
        val cleaned = rawCodec?.trim()?.lowercase()?.takeIf {
            it.isNotEmpty() && it != "none" && it != "unknown"
        }
            ?: return null
        return when {
            cleaned == "he-aac" ||
                cleaned == "heaac" ||
                cleaned == "aac-he" ||
                cleaned.startsWith("mp4a.40.5") ||
                cleaned.startsWith("mp4a.40.29") -> "HE-AAC"
            cleaned.contains("opus") -> "OPUS"
            cleaned.contains("flac") -> "FLAC"
            cleaned.contains("alac") -> "ALAC"
            cleaned.contains("vorbis") -> "VORBIS"
            cleaned == "pcm" ||
                cleaned == "wav" ||
                cleaned.startsWith("pcm_") ||
                cleaned.contains("audio/wav") ||
                cleaned.contains("audio/x-wav") -> "PCM"
            cleaned == "mp3" ||
                cleaned.contains("mpeg") ||
                cleaned.startsWith("mp4a.69") ||
                cleaned.startsWith("mp4a.6b") ||
                cleaned.contains("lame") -> "MP3"
            cleaned == "aac" ||
                cleaned == "m4a" ||
                cleaned.startsWith("mp4a") ||
                cleaned.contains("audio/mp4") ||
                cleaned.contains("audio/aac") -> "AAC"
            else -> cleaned.uppercase()
        }
    }

    /**
     * Derives canonical audio codec from a file extension when stream-level codec metadata is absent.
     */
    fun codecFromExtension(extensionOrFileName: String?): String? {
        val raw = extensionOrFileName?.trim()?.lowercase().orEmpty()
        if (raw.isEmpty()) return null
        val ext = if ('.' in raw) raw.substringAfterLast('.') else raw
        return when (ext) {
            "opus", "ogg" -> "OPUS"
            "m4a", "aac" -> "AAC"
            "mp3" -> "MP3"
            "flac" -> "FLAC"
            "wav" -> "PCM"
            else -> null
        }
    }

    fun classify(audioCodec: String?, audioBitrateKbps: Int?): AudioQualityTier {
        val codec = normalizeCodec(audioCodec)
        val bitrate = audioBitrateKbps?.takeIf { it > 0 }

        if (codec == null && bitrate == null) {
            return AudioQualityTier.UNKNOWN
        }
        if (codec == "HE-AAC" || (bitrate != null && bitrate < LOW_BITRATE_THRESHOLD_KBPS)) {
            return AudioQualityTier.LOW
        }
        if (codec in LOSSLESS_CODECS) {
            return AudioQualityTier.HIGH
        }
        if (codec == "OPUS" && bitrate != null && bitrate >= OPUS_HIGH_BITRATE_THRESHOLD_KBPS) {
            return AudioQualityTier.HIGH
        }
        if (codec in LEGACY_LOSSY_CODECS && bitrate != null && bitrate >= LEGACY_HIGH_BITRATE_THRESHOLD_KBPS) {
            return AudioQualityTier.HIGH
        }
        if (bitrate != null && bitrate >= LOW_BITRATE_THRESHOLD_KBPS) {
            return AudioQualityTier.STANDARD
        }
        return AudioQualityTier.UNKNOWN
    }

    fun classify(probe: AudioStreamProbe): AudioQualityTier =
        classify(probe.audioCodec, probe.audioBitrateKbps)

    /**
     * Detects known degraded YouTube stream IDs (`itag 139` 48k, `itag 233` 48k HLS,
     * `itag 18` 96k muxed fallback, or `-drc` dynamic range compressed streams).
     */
    fun isDegradedSourceFormatId(sourceFormatId: String?): Boolean {
        val raw = sourceFormatId?.trim()?.lowercase().orEmpty()
        if (raw.isEmpty()) return false
        return raw.split('+').any { token ->
            val clean = token.trim()
            clean.contains("-drc") ||
                DEGRADED_ITAG_IDS.any { id -> clean == id || clean.startsWith("$id-") }
        }
    }

    /**
     * Returns true when a completed download yielded low/degraded quality and must NOT be promoted
     * to sticky `WorkingPlayerClientCache` (ADR-07 Part A.4).
     */
    fun isDegradedDownload(probe: AudioStreamProbe): Boolean =
        classify(probe) == AudioQualityTier.LOW || isDegradedSourceFormatId(probe.sourceFormatId)

    /**
     * Compact badge label for list rows and metadata chips (e.g., `"OPUS 156k"`, `"AAC 128k"`,
     * `"FLAC 920k"`, `"⚠️ HE-AAC 48k"`, `"⚠️ AAC 64k"`).
     */
    fun formatBadge(
        audioCodec: String?,
        audioBitrateKbps: Int?,
        tier: AudioQualityTier = classify(audioCodec, audioBitrateKbps)
    ): String? {
        val codec = normalizeCodec(audioCodec)
        val bitrate = audioBitrateKbps?.takeIf { it > 0 }
        val core = when {
            codec != null && bitrate != null -> "$codec ${bitrate}k"
            codec != null -> codec
            bitrate != null -> "${bitrate}k"
            else -> return null
        }
        return if (tier == AudioQualityTier.LOW) "⚠️ $core" else core
    }

    /**
     * Detailed technical label for Expanded Player and Studio headers (e.g., `"OPUS • 156 kbps"`
     * or `"⚠️ Qualidade baixa • HE-AAC • 48 kbps"`).
     */
    fun formatDetailedLabel(
        audioCodec: String?,
        audioBitrateKbps: Int?,
        tier: AudioQualityTier = classify(audioCodec, audioBitrateKbps)
    ): String? {
        val codec = normalizeCodec(audioCodec)
        val bitrate = audioBitrateKbps?.takeIf { it > 0 }
        val parts = buildList {
            codec?.let(::add)
            bitrate?.let { add("$it kbps") }
        }
        if (parts.isEmpty()) return null
        val joined = parts.joinToString(" • ")
        return if (tier == AudioQualityTier.LOW) {
            "⚠️ Qualidade baixa • $joined"
        } else {
            joined
        }
    }
}
