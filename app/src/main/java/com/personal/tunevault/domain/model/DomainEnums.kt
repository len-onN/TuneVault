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

enum class AudioFormat(val extension: String, val label: String) {
    M4A("m4a", "M4A / AAC"),
    OPUS("opus", "Opus"),
    MP3("mp3", "MP3")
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
