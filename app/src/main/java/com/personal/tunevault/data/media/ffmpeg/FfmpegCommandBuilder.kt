package com.personal.tunevault.data.media.ffmpeg

import com.personal.tunevault.domain.model.AudioFormat
import com.personal.tunevault.domain.model.SliceSegment
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Resolved container/codec strategy for slicing a single album track.
 */
data class SliceOutputSpec(
    val extension: String,
    val streamCopy: Boolean,
    val supportsEmbeddedCoverStream: Boolean
)

/**
 * Pure JVM builder for FFmpeg `silencedetect` and lossless/metadata-tagged slicing arguments (ADR-04).
 */
@Singleton
class FfmpegCommandBuilder @Inject constructor() {

    fun buildSilenceDetectArgs(
        inputFilePath: String,
        noiseDb: Int = DEFAULT_NOISE_DB,
        minDurationSec: Double = DEFAULT_MIN_SILENCE_DURATION_SEC
    ): List<String> {
        require(inputFilePath.isNotBlank()) { "inputFilePath não pode estar vazio." }
        require(minDurationSec > 0.0) { "minDurationSec deve ser positivo: $minDurationSec" }
        return listOf(
            "-hide_banner",
            "-nostats",
            "-i", inputFilePath,
            "-vn",
            "-af", "silencedetect=noise=${noiseDb}dB:d=${formatDecimal(minDurationSec)}",
            "-f", "null",
            "-"
        )
    }

    fun resolveOutputSpec(
        sourceFilePath: String,
        requestedFormat: AudioFormat?
    ): SliceOutputSpec {
        val sourceExt = sourceFilePath
            .substringAfterLast('/', sourceFilePath)
            .substringAfterLast('\\')
            .substringAfterLast('.', missingDelimiterValue = "")
            .lowercase()

        val isLosslessAuto = requestedFormat == null || requestedFormat == AudioFormat.AUTO
        if (isLosslessAuto) {
            return when (sourceExt) {
                "m4a", "mp4", "aac" -> SliceOutputSpec(
                    extension = "m4a",
                    streamCopy = true,
                    supportsEmbeddedCoverStream = true
                )
                "opus", "webm" -> SliceOutputSpec(
                    extension = "opus",
                    streamCopy = true,
                    supportsEmbeddedCoverStream = false
                )
                "ogg" -> SliceOutputSpec(
                    extension = "ogg",
                    streamCopy = true,
                    supportsEmbeddedCoverStream = false
                )
                "mp3" -> SliceOutputSpec(
                    extension = "mp3",
                    streamCopy = true,
                    supportsEmbeddedCoverStream = true
                )
                "flac" -> SliceOutputSpec(
                    extension = "flac",
                    streamCopy = true,
                    supportsEmbeddedCoverStream = true
                )
                "wav" -> SliceOutputSpec(
                    extension = "wav",
                    streamCopy = true,
                    supportsEmbeddedCoverStream = false
                )
                else -> SliceOutputSpec(
                    extension = "m4a",
                    streamCopy = false,
                    supportsEmbeddedCoverStream = true
                )
            }
        }

        return when (requestedFormat) {
            AudioFormat.AUTO -> error("Handled by lossless auto branch above")
            AudioFormat.M4A -> SliceOutputSpec(
                extension = "m4a",
                streamCopy = sourceExt in setOf("m4a", "aac", "mp4"),
                supportsEmbeddedCoverStream = true
            )
            AudioFormat.OPUS -> SliceOutputSpec(
                extension = "opus",
                streamCopy = sourceExt in setOf("opus", "webm"),
                supportsEmbeddedCoverStream = false
            )
            AudioFormat.MP3 -> SliceOutputSpec(
                extension = "mp3",
                streamCopy = sourceExt == "mp3",
                supportsEmbeddedCoverStream = true
            )
        }
    }

    fun buildTrackSliceArgs(
        sourceFilePath: String,
        tempOutputFilePath: String,
        segment: SliceSegment,
        totalTracks: Int,
        albumTitle: String,
        artistName: String? = null,
        coverArtPath: String? = null,
        requestedFormat: AudioFormat? = null,
        forceReencode: Boolean = false
    ): List<String> {
        require(sourceFilePath.isNotBlank()) { "sourceFilePath não pode estar vazio." }
        require(tempOutputFilePath.isNotBlank()) { "tempOutputFilePath não pode estar vazio." }
        require(totalTracks >= 1) { "totalTracks deve ser >= 1: $totalTracks" }

        val spec = resolveOutputSpec(sourceFilePath, requestedFormat)
        val effectiveStreamCopy = spec.streamCopy && !forceReencode
        val embedCover = !coverArtPath.isNullOrBlank() && spec.supportsEmbeddedCoverStream

        return buildList {
            add("-y")
            add("-hide_banner")
            add("-loglevel")
            add("error")
            add("-ss")
            add(formatSeconds(segment.startMs))
            add("-to")
            add(formatSeconds(segment.endMs))
            add("-i")
            add(sourceFilePath)

            if (embedCover) {
                add("-i")
                add(coverArtPath)
                add("-map")
                add("0:a:0")
                add("-map")
                add("1:v:0")
            } else {
                add("-vn")
                add("-map")
                add("0:a:0")
            }

            if (effectiveStreamCopy) {
                add("-c:a")
                add("copy")
                add("-avoid_negative_ts")
                add("make_zero")
            } else {
                when (spec.extension) {
                    "mp3" -> {
                        add("-c:a")
                        add("libmp3lame")
                        add("-q:a")
                        add("0")
                    }
                    "opus", "ogg" -> {
                        add("-c:a")
                        add("libopus")
                        add("-b:a")
                        add("160k")
                    }
                    else -> {
                        add("-c:a")
                        add("aac")
                        add("-b:a")
                        add("256k")
                    }
                }
            }

            if (embedCover) {
                val realCoverFormat = ImageFormatSniffer.detectExtensionForPath(coverArtPath)
                add("-c:v")
                add(if (ImageFormatSniffer.isStreamCopySafeImage(realCoverFormat)) "copy" else "mjpeg")
                add("-disposition:v:0")
                add("attached_pic")
                if (spec.extension == "mp3") {
                    add("-id3v2_version")
                    add("3")
                }
            }

            val writeVorbisStreamMetadata = spec.extension == "opus" || spec.extension == "ogg"
            addTrackMetadata("title", segment.title.trim(), writeVorbisStreamMetadata)
            if (!artistName.isNullOrBlank()) {
                val cleanArtist = artistName.trim()
                addTrackMetadata("artist", cleanArtist, writeVorbisStreamMetadata)
                addTrackMetadata("album_artist", cleanArtist, writeVorbisStreamMetadata)
            }
            if (albumTitle.isNotBlank()) {
                addTrackMetadata("album", albumTitle.trim(), writeVorbisStreamMetadata)
            }
            addTrackMetadata("track", "${segment.trackNumber}/$totalTracks", writeVorbisStreamMetadata)

            if (spec.extension == "m4a") {
                add("-movflags")
                add("+faststart")
            }

            add(tempOutputFilePath)
        }
    }

    fun buildMetadataRemuxArgs(
        inputFilePath: String,
        tempOutputFilePath: String,
        title: String,
        artist: String? = null,
        album: String? = null,
        trackNumber: Int? = null,
        trackTotal: Int? = null
    ): List<String> {
        require(inputFilePath.isNotBlank()) { "inputFilePath não pode estar vazio." }
        require(tempOutputFilePath.isNotBlank()) { "tempOutputFilePath não pode estar vazio." }

        val ext = tempOutputFilePath
            .substringAfterLast('/', tempOutputFilePath)
            .substringAfterLast('\\')
            .substringAfterLast('.', missingDelimiterValue = "")
            .lowercase()
        val writeVorbisStreamMetadata = ext == "opus" || ext == "ogg"

        return buildList {
            add("-y")
            add("-hide_banner")
            add("-loglevel")
            add("error")
            add("-i")
            add(inputFilePath)
            add("-map")
            add("0")
            add("-c")
            add("copy")

            if (title.isNotBlank()) {
                addTrackMetadata("title", title.trim(), writeVorbisStreamMetadata)
            }
            if (!artist.isNullOrBlank()) {
                val cleanArtist = artist.trim()
                addTrackMetadata("artist", cleanArtist, writeVorbisStreamMetadata)
                addTrackMetadata("album_artist", cleanArtist, writeVorbisStreamMetadata)
            }
            if (!album.isNullOrBlank()) {
                addTrackMetadata("album", album.trim(), writeVorbisStreamMetadata)
            }
            if (trackNumber != null && trackNumber >= 1) {
                val trackValue = if (trackTotal != null && trackTotal >= trackNumber) {
                    "$trackNumber/$trackTotal"
                } else {
                    trackNumber.toString()
                }
                addTrackMetadata("track", trackValue, writeVorbisStreamMetadata)
            }
            if (ext == "m4a" || ext == "mp4") {
                add("-movflags")
                add("+faststart")
            }
            if (ext == "mp3") {
                add("-id3v2_version")
                add("3")
            }
            add(tempOutputFilePath)
        }
    }

    private fun MutableList<String>.addTrackMetadata(
        key: String,
        value: String,
        includeVorbisAudioStreamTag: Boolean
    ) {
        add("-metadata")
        add("$key=$value")
        if (includeVorbisAudioStreamTag) {
            add("-metadata:s:a:0")
            add("$key=$value")
        }
    }

    fun buildTargetSafFileName(
        trackNumber: Int,
        totalTracks: Int,
        title: String,
        extension: String
    ): String {
        val width = maxOf(2, totalTracks.toString().length)
        val paddedTrack = trackNumber.toString().padStart(width, '0')
        val cleanTitle = sanitizeFileNameStem(title).ifEmpty { "Faixa $paddedTrack" }
        val cleanExt = extension.trim().trimStart('.').lowercase().ifEmpty { "m4a" }
        val stem = "$paddedTrack - $cleanTitle".take(MAX_FILE_STEM_LENGTH).trimEnd('.', ' ')
        return "$stem.$cleanExt"
    }

    private fun sanitizeFileNameStem(raw: String): String =
        raw
            .replace(ILLEGAL_FILENAME_CHARS, "_")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
            .trimEnd('.', ' ')

    companion object {
        const val DEFAULT_NOISE_DB = -35
        const val DEFAULT_MIN_SILENCE_DURATION_SEC = 0.4
        private const val MAX_FILE_STEM_LENGTH = 120

        private val ILLEGAL_FILENAME_CHARS = Regex("""[\\/:*?"<>|\u0000-\u001F]""")
        private val MULTI_SPACE_REGEX = Regex("""\s+""")

        internal fun formatSeconds(millis: Long): String {
            val safeMs = millis.coerceAtLeast(0L)
            return String.format(Locale.US, "%.3f", safeMs / 1_000.0)
        }

        internal fun formatDecimal(value: Double): String =
            String.format(Locale.US, "%.2f", value)
                .trimEnd('0')
                .trimEnd('.')
    }
}
