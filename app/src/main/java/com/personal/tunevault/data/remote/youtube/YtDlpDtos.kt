package com.personal.tunevault.data.remote.youtube

import com.personal.tunevault.domain.model.AudioTrackOption
import com.personal.tunevault.domain.model.AudioTrackRole
import com.personal.tunevault.domain.model.PlaylistEntryInfo
import com.personal.tunevault.domain.model.PlaylistInfo
import com.personal.tunevault.domain.model.VideoChapterInfo
import com.personal.tunevault.domain.model.VideoComment
import com.personal.tunevault.domain.model.VideoInfo
import com.personal.tunevault.domain.service.VideoExtractorGateway
import com.personal.tunevault.domain.util.AudioLanguageFormatter
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class YtDlpVideoInfoDto(
    val id: String? = null,
    @SerialName("webpage_url") val webpageUrl: String? = null,
    @SerialName("original_url") val originalUrl: String? = null,
    val title: String? = null,
    val fulltitle: String? = null,
    val uploader: String? = null,
    val channel: String? = null,
    val artist: String? = null,
    val duration: Double? = null,
    val thumbnail: String? = null,
    val description: String? = null,
    val acodec: String? = null,
    val vcodec: String? = null,
    val abr: Double? = null,
    val tbr: Double? = null,
    val asr: Int? = null,
    @SerialName("format_id") val formatId: String? = null,
    @SerialName("requested_formats") val requestedFormats: List<YtDlpFormatDto>? = null,
    val formats: List<YtDlpFormatDto> = emptyList(),
    val chapters: List<YtDlpChapterDto>? = null,
    val comments: List<YtDlpCommentDto>? = null
)

@Serializable
data class YtDlpFormatDto(
    val height: Int? = null,
    val ext: String? = null,
    val vcodec: String? = null,
    val acodec: String? = null,
    val abr: Double? = null,
    val tbr: Double? = null,
    val asr: Int? = null,
    @SerialName("format_id") val formatId: String? = null,
    val language: String? = null,
    @SerialName("language_preference") val languagePreference: Int? = null,
    @SerialName("format_note") val formatNote: String? = null
)

@Serializable
data class YtDlpChapterDto(
    val title: String? = null,
    @SerialName("start_time") val startTime: Double? = null,
    @SerialName("end_time") val endTime: Double? = null
)

@Serializable
data class YtDlpCommentDto(
    val id: String? = null,
    val author: String? = null,
    val text: String? = null,
    @SerialName("like_count") val likeCount: Int? = null,
    @SerialName("is_pinned") val isPinned: Boolean? = null
)

@Serializable
data class YtDlpThumbnailDto(
    val url: String? = null,
    val width: Int? = null,
    val height: Int? = null
)

@Serializable
data class YtDlpPlaylistEntryDto(
    val id: String? = null,
    val url: String? = null,
    val title: String? = null,
    val uploader: String? = null,
    val channel: String? = null,
    val duration: Double? = null,
    val availability: String? = null,
    val thumbnails: List<YtDlpThumbnailDto>? = null,
    val thumbnail: String? = null
)

@Serializable
data class YtDlpPlaylistInfoDto(
    val id: String? = null,
    @SerialName("webpage_url") val webpageUrl: String? = null,
    @SerialName("original_url") val originalUrl: String? = null,
    val title: String? = null,
    val uploader: String? = null,
    val channel: String? = null,
    val thumbnail: String? = null,
    val thumbnails: List<YtDlpThumbnailDto>? = null,
    @SerialName("playlist_count") val playlistCount: Int? = null,
    val entries: List<YtDlpPlaylistEntryDto?>? = null
)

/**
 * Parses `yt-dlp --dump-single-json` output (including `chapters` and `comments`,
 * which `youtubedl-android`'s built-in `VideoInfo` mapper omits).
 */
object YtDlpJsonParser {

    fun extractJsonObject(rawOutput: String): String {
        val start = rawOutput.indexOf('{')
        val end = rawOutput.lastIndexOf('}')
        require(start >= 0 && end > start) {
            "Nenhum objeto JSON válido encontrado na saída do yt-dlp."
        }
        return rawOutput.substring(start, end + 1)
    }

    fun parseVideoInfo(
        rawJson: String,
        fallbackCanonicalUrl: String,
        fallbackYoutubeId: String,
        json: Json
    ): VideoInfo {
        val payload = extractJsonObject(rawJson)
        val dto = json.decodeFromString<YtDlpVideoInfoDto>(payload)

        val youtubeId = dto.id?.trim()?.takeIf { it.isNotEmpty() } ?: fallbackYoutubeId
        val canonicalUrl = fallbackCanonicalUrl.ifBlank {
            dto.webpageUrl?.trim()?.takeIf { it.isNotEmpty() }
                ?: dto.originalUrl?.trim()?.takeIf { it.isNotEmpty() }
                ?: ""
        }
        val title = dto.title?.trim()?.takeIf { it.isNotEmpty() }
            ?: dto.fulltitle?.trim()?.takeIf { it.isNotEmpty() }
            ?: youtubeId
        val uploader = dto.artist?.trim()?.takeIf { it.isNotEmpty() }
            ?: dto.uploader?.trim()?.takeIf { it.isNotEmpty() }
            ?: dto.channel?.trim()?.takeIf { it.isNotEmpty() }
        val durationMs = ((dto.duration ?: 0.0) * 1_000.0).roundToLong().coerceAtLeast(0L)
        val availableHeights = dto.formats
            .asSequence()
            .filter { format ->
                val height = format.height
                height != null && height > 0 && !format.vcodec.equals("none", ignoreCase = true)
            }
            .mapNotNull { it.height }
            .distinct()
            .sortedDescending()
            .toList()
        val chapters = dto.chapters
            .orEmpty()
            .mapIndexedNotNull { idx, chapter ->
                val startMs = ((chapter.startTime ?: 0.0) * 1_000.0)
                    .roundToLong()
                    .coerceAtLeast(0L)
                val endMs = chapter.endTime
                    ?.let { (it * 1_000.0).roundToLong() }
                    ?.takeIf { it > startMs }
                val chapterTitle = chapter.title?.trim().orEmpty()
                    .ifEmpty { "Capítulo ${idx + 1}" }
                VideoChapterInfo(
                    title = chapterTitle,
                    startMs = startMs,
                    endMs = endMs
                )
            }
            .sortedBy { it.startMs }

        val requestedAudioFormats = dto.requestedFormats
            .orEmpty()
            .filter { format ->
                val codec = format.acodec?.trim()
                !codec.isNullOrEmpty() && !codec.equals("none", ignoreCase = true)
            }
        val requestedAudioFormat = requestedAudioFormats.firstOrNull()
        val isMultiAudioRequested = requestedAudioFormats.size > 1
        val selectedAudioCodec = if (isMultiAudioRequested) {
            requestedAudioFormat?.acodec?.trim()?.takeIf { it.isNotEmpty() && !it.equals("none", ignoreCase = true) }
                ?: dto.acodec?.trim()?.takeIf { it.isNotEmpty() && !it.equals("none", ignoreCase = true) }
        } else {
            dto.acodec?.trim()?.takeIf { it.isNotEmpty() && !it.equals("none", ignoreCase = true) }
                ?: requestedAudioFormat?.acodec?.trim()?.takeIf { it.isNotEmpty() && !it.equals("none", ignoreCase = true) }
        }
        val requestedAudioAbr = requestedAudioFormat?.abr?.takeIf { it > 0.0 }
            ?: requestedAudioFormat?.takeIf { it.vcodec.equals("none", ignoreCase = true) }?.tbr?.takeIf { it > 0.0 }
            ?: requestedAudioFormats.mapNotNull { it.abr?.takeIf { br -> br > 0.0 } }.maxOrNull()
        val selectedAudioBitrateKbps = if (isMultiAudioRequested) {
            requestedAudioAbr ?: dto.abr?.takeIf { it > 0.0 }
        } else {
            dto.abr?.takeIf { it > 0.0 } ?: requestedAudioAbr
        }
        val selectedTotalBitrateKbps = dto.tbr?.takeIf { it > 0.0 }
        val selectedAudioSampleRateHz = if (isMultiAudioRequested) {
            requestedAudioFormat?.asr?.takeIf { it > 0 } ?: dto.asr?.takeIf { it > 0 }
        } else {
            dto.asr?.takeIf { it > 0 } ?: requestedAudioFormat?.asr?.takeIf { it > 0 }
        }
        val selectedFormatId = dto.formatId?.trim()?.takeIf { it.isNotEmpty() }
            ?: requestedAudioFormat?.formatId?.trim()?.takeIf { it.isNotEmpty() }
        val selectedVideoCodec = dto.vcodec?.trim()?.takeIf { it.isNotEmpty() }
        val availableAudioTracks = extractAvailableAudioTracks(dto.formats)

        return VideoInfo(
            youtubeId = youtubeId,
            canonicalUrl = canonicalUrl,
            title = title,
            uploader = uploader,
            durationMs = durationMs,
            thumbnailUrl = dto.thumbnail?.trim()?.takeIf { it.isNotEmpty() },
            description = dto.description?.takeIf { it.isNotBlank() },
            availableHeights = availableHeights,
            chapters = chapters,
            selectedAudioCodec = selectedAudioCodec,
            selectedAudioBitrateKbps = selectedAudioBitrateKbps,
            selectedTotalBitrateKbps = selectedTotalBitrateKbps,
            selectedAudioSampleRateHz = selectedAudioSampleRateHz,
            selectedFormatId = selectedFormatId,
            selectedVideoCodec = selectedVideoCodec,
            availableAudioTracks = availableAudioTracks
        )
    }

    private enum class AudioTrackBucket {
        HUMAN,
        AUTO_DUBBED,
        DESCRIPTIVE
    }

    private data class AggregatedAudioGroup(
        val normalizedLanguage: String?,
        val bucket: AudioTrackBucket,
        var role: AudioTrackRole,
        var maxLanguagePreference: Int?,
        var bestBitrateKbps: Int?
    )

    internal fun extractAvailableAudioTracks(formats: List<YtDlpFormatDto>): List<AudioTrackOption> {
        val allWithAudio = formats.filter { format ->
            val codec = format.acodec?.trim()
            !codec.isNullOrEmpty() && !codec.equals("none", ignoreCase = true)
        }
        if (allWithAudio.isEmpty()) return emptyList()

        val audioOnly = allWithAudio.filter { format ->
            val vcodec = format.vcodec?.trim()
            vcodec.isNullOrEmpty() || vcodec.equals("none", ignoreCase = true)
        }
        val candidates = audioOnly.ifEmpty { allWithAudio }

        val grouped = linkedMapOf<Pair<String?, AudioTrackBucket>, AggregatedAudioGroup>()
        for (format in candidates) {
            val streamRole = classifyStreamRole(format)
            val bucket = when (streamRole) {
                AudioTrackRole.DESCRIPTIVE -> AudioTrackBucket.DESCRIPTIVE
                AudioTrackRole.AUTO_DUBBED -> AudioTrackBucket.AUTO_DUBBED
                AudioTrackRole.ORIGINAL,
                AudioTrackRole.DUBBED -> AudioTrackBucket.HUMAN
            }
            val normalizedLang = AudioLanguageFormatter.normalizeLanguageCode(format.language)
            val key = normalizedLang to bucket
            val bitrateKbps = (format.abr ?: format.tbr)
                ?.takeIf { it > 0.0 }
                ?.roundToInt()

            val existing = grouped[key]
            if (existing == null) {
                grouped[key] = AggregatedAudioGroup(
                    normalizedLanguage = normalizedLang,
                    bucket = bucket,
                    role = streamRole,
                    maxLanguagePreference = format.languagePreference,
                    bestBitrateKbps = bitrateKbps
                )
            } else {
                if (bucket == AudioTrackBucket.HUMAN && streamRole == AudioTrackRole.ORIGINAL) {
                    existing.role = AudioTrackRole.ORIGINAL
                }
                if (format.languagePreference != null) {
                    val prev = existing.maxLanguagePreference
                    if (prev == null || format.languagePreference > prev) {
                        existing.maxLanguagePreference = format.languagePreference
                    }
                }
                if (bitrateKbps != null) {
                    val prev = existing.bestBitrateKbps
                    if (prev == null || bitrateKbps > prev) {
                        existing.bestBitrateKbps = bitrateKbps
                    }
                }
            }
        }

        val groups = grouped.values.toMutableList()
        val hasExplicitOriginal = groups.any {
            it.normalizedLanguage != null && it.role == AudioTrackRole.ORIGINAL
        }
        if (hasExplicitOriginal) {
            groups.removeAll { group ->
                group.normalizedLanguage == null &&
                    (group.role == AudioTrackRole.ORIGINAL || group.role == AudioTrackRole.DUBBED)
            }
        }

        if (groups.none { it.role == AudioTrackRole.ORIGINAL }) {
            val nonDescriptive = groups.filter { it.role != AudioTrackRole.DESCRIPTIVE }
            val maxPref = nonDescriptive.mapNotNull { it.maxLanguagePreference }.maxOrNull()
            if (maxPref != null) {
                val leaders = nonDescriptive.filter { it.maxLanguagePreference == maxPref }
                if (leaders.size == 1 && nonDescriptive.size > 1) {
                    leaders.first().role = AudioTrackRole.ORIGINAL
                }
            }
        }

        val hasAnyExplicitLanguage = groups.any { it.normalizedLanguage != null }
        if (hasAnyExplicitLanguage) {
            groups.removeAll { group ->
                group.normalizedLanguage == null &&
                    group.role != AudioTrackRole.ORIGINAL &&
                    group.role != AudioTrackRole.DESCRIPTIVE
            }
        }

        // Zero-noise gate: single-language videos return emptyList() so UI stays clean.
        if (groups.size <= 1) return emptyList()

        return groups
            .map { group ->
                AudioLanguageFormatter.buildAudioTrackOption(
                    role = group.role,
                    languageCode = group.normalizedLanguage,
                    bestBitrateKbps = group.bestBitrateKbps
                )
            }
            .sortedWith(
                compareBy<AudioTrackOption>(
                    { audioTrackSortRank(it) },
                    { it.displayLabel.lowercase() }
                )
            )
    }

    private fun classifyStreamRole(format: YtDlpFormatDto): AudioTrackRole {
        val note = format.formatNote?.lowercase().orEmpty()
        val fid = format.formatId?.lowercase().orEmpty()
        return when {
            note.contains("descriptive") || fid.contains("desc") -> AudioTrackRole.DESCRIPTIVE
            note.contains("auto-dubbed") || note.contains("auto dubbed") -> AudioTrackRole.AUTO_DUBBED
            (format.languagePreference != null && format.languagePreference >= 10) ||
                note.contains("original") ||
                note.contains("default") -> AudioTrackRole.ORIGINAL
            else -> AudioTrackRole.DUBBED
        }
    }

    private fun audioTrackSortRank(option: AudioTrackOption): Int {
        val isPortuguese = AudioLanguageFormatter.canonicalBaseLanguage(option.languageCode) == "pt"
        return when {
            option.role == AudioTrackRole.ORIGINAL -> 0
            isPortuguese && option.role == AudioTrackRole.DUBBED -> 1
            isPortuguese && option.role == AudioTrackRole.AUTO_DUBBED -> 2
            option.role == AudioTrackRole.DUBBED -> 3
            option.role == AudioTrackRole.AUTO_DUBBED -> 4
            else -> 5
        }
    }

    fun parseComments(
        rawJson: String,
        json: Json
    ): List<VideoComment> {
        val payload = extractJsonObject(rawJson)
        val dto = json.decodeFromString<YtDlpVideoInfoDto>(payload)

        return dto.comments
            .orEmpty()
            .mapIndexedNotNull { index, comment ->
                val text = comment.text?.takeIf { it.isNotBlank() } ?: return@mapIndexedNotNull null
                VideoComment(
                    id = comment.id?.trim()?.takeIf { it.isNotEmpty() } ?: "comment_$index",
                    author = comment.author?.trim()?.takeIf { it.isNotEmpty() } ?: "Usuário",
                    text = text,
                    likeCount = (comment.likeCount ?: 0).coerceAtLeast(0),
                    isPinned = comment.isPinned ?: false
                )
            }
    }

    private val VIDEO_ID_REGEX = Regex("""^[A-Za-z0-9_-]{11}$""")
    private val UNAVAILABLE_TITLE_MARKERS = setOf(
        "[private video]",
        "[deleted video]",
        "[unavailable video]"
    )
    private val UNAVAILABLE_AVAILABILITIES = setOf(
        "private",
        "needs_auth",
        "unavailable"
    )

    fun parsePlaylistInfo(
        rawJson: String,
        fallbackCanonicalUrl: String,
        fallbackPlaylistId: String,
        maxEntries: Int = VideoExtractorGateway.DEFAULT_MAX_PLAYLIST_ENTRIES,
        json: Json
    ): PlaylistInfo {
        val payload = extractJsonObject(rawJson)
        val dto = json.decodeFromString<YtDlpPlaylistInfoDto>(payload)
        val safeMax = maxEntries.coerceAtLeast(1)

        val playlistId = dto.id?.trim()?.takeIf { it.isNotEmpty() } ?: fallbackPlaylistId
        val canonicalUrl = fallbackCanonicalUrl.ifBlank {
            dto.webpageUrl?.trim()?.takeIf { it.isNotEmpty() }
                ?: dto.originalUrl?.trim()?.takeIf { it.isNotEmpty() }
                ?: "https://www.youtube.com/playlist?list=$playlistId"
        }
        val title = dto.title?.trim()?.takeIf { it.isNotEmpty() } ?: "Playlist $playlistId"
        val uploader = dto.uploader?.trim()?.takeIf { it.isNotEmpty() }
            ?: dto.channel?.trim()?.takeIf { it.isNotEmpty() }

        val rawEntries = dto.entries.orEmpty()
        val isTruncated = rawEntries.size > safeMax || (dto.playlistCount ?: 0) > safeMax
        var unavailableCount = 0
        val parsedEntries = mutableListOf<PlaylistEntryInfo>()

        for (entry in rawEntries.take(safeMax)) {
            if (entry == null) {
                unavailableCount++
                continue
            }
            val entryId = entry.id?.trim().orEmpty()
            val entryTitle = entry.title?.trim().orEmpty()
            val lowerTitle = entryTitle.lowercase()
            val lowerAvailability = entry.availability?.trim()?.lowercase().orEmpty()

            val isUnavailable = !VIDEO_ID_REGEX.matches(entryId) ||
                lowerTitle in UNAVAILABLE_TITLE_MARKERS ||
                lowerAvailability in UNAVAILABLE_AVAILABILITIES

            if (isUnavailable) {
                unavailableCount++
                continue
            }

            val entryThumb = pickBestThumbnail(entry.thumbnail, entry.thumbnails)
                ?: "https://i.ytimg.com/vi/$entryId/hqdefault.jpg"
            val entryUploader = entry.uploader?.trim()?.takeIf { it.isNotEmpty() }
                ?: entry.channel?.trim()?.takeIf { it.isNotEmpty() }
                ?: uploader
            val durationMs = ((entry.duration ?: 0.0) * 1_000.0).roundToLong().coerceAtLeast(0L)

            parsedEntries += PlaylistEntryInfo(
                index = parsedEntries.size + 1,
                youtubeId = entryId,
                canonicalUrl = "https://www.youtube.com/watch?v=$entryId",
                title = entryTitle.ifEmpty { "Vídeo $entryId" },
                uploader = entryUploader,
                durationMs = durationMs,
                thumbnailUrl = entryThumb,
                isAvailable = true
            )
        }

        val resolvedThumbnail = pickBestThumbnail(dto.thumbnail, dto.thumbnails)
            ?: parsedEntries.firstOrNull()?.thumbnailUrl

        return PlaylistInfo(
            playlistId = playlistId,
            canonicalUrl = canonicalUrl,
            title = title,
            uploader = uploader,
            thumbnailUrl = resolvedThumbnail,
            entries = parsedEntries,
            isTruncated = isTruncated,
            unavailableCount = unavailableCount
        )
    }

    private fun pickBestThumbnail(
        directUrl: String?,
        candidates: List<YtDlpThumbnailDto>?
    ): String? {
        val direct = directUrl?.trim()?.takeIf { it.isNotEmpty() }
        if (direct != null) return direct
        return candidates
            .orEmpty()
            .filter { !it.url.isNullOrBlank() }
            .maxByOrNull { (it.width ?: 0) * (it.height ?: 0) }
            ?.url
            ?.trim()
    }
}
