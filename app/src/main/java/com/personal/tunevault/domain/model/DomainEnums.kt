package com.personal.tunevault.domain.model

enum class MediaType {
    AUDIO,
    VIDEO
}

enum class SegmentSource {
    YOUTUBE_NATIVE,
    YOUTUBE_DESCRIPTION,
    YOUTUBE_COMMENT,
    MUSICBRAINZ,
    USER_MANUAL
}

enum class DownloadMode {
    VIDEO,
    SINGLE_AUDIO,
    ALBUM_TO_SLICE
}

enum class DownloadStatus {
    QUEUED,
    FETCHING_INFO,
    DOWNLOADING,
    PROCESSING,
    COMPLETED,
    FAILED,
    CANCELLED
}

enum class VideoQuality(val heightPx: Int, val label: String) {
    P1080(1080, "1080p"),
    P720(720, "720p"),
    P480(480, "480p"),
    P360(360, "360p")
}

enum class AudioFormat(
    val extension: String,
    val label: String,
    val shortHint: String,
    val isExplicitTargetContainer: Boolean = true
) {
    AUTO(
        extension = "auto",
        label = "Melhor Nativo",
        shortHint = "Opus ~160k / AAC 128k • Sem re-encode",
        isExplicitTargetContainer = false
    ),
    OPUS(
        extension = "opus",
        label = "Opus",
        shortHint = "~160 kbps VBR • Alta eficiência"
    ),
    M4A(
        extension = "m4a",
        label = "M4A / AAC",
        shortHint = "128 kbps AAC • Alta compatibilidade"
    ),
    MP3(
        extension = "mp3",
        label = "MP3",
        shortHint = "VBR V0 (~245 kbps) • Convertido"
    );

    companion object {
        val explicitFormats: List<AudioFormat> = entries.filter { it.isExplicitTargetContainer }
    }
}

enum class AudioQualityTier {
    HIGH,
    STANDARD,
    LOW,
    UNKNOWN
}

enum class AudioTrackRole {
    ORIGINAL,
    DUBBED,
    AUTO_DUBBED,
    DESCRIPTIVE
}

enum class RepeatMode {
    OFF,
    ALL,
    ONE
}

sealed interface SleepTimerOption {
    data object Off : SleepTimerOption
    data object EndOfTrack : SleepTimerOption
    data class Minutes(val minutes: Int) : SleepTimerOption {
        init {
            require(minutes > 0) { "minutes must be positive: $minutes" }
        }
    }
}
