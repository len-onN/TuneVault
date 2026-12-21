package com.personal.tunevault.data.remote.youtube

import com.personal.tunevault.domain.model.VideoChapterInfo
import com.personal.tunevault.domain.model.VideoComment
import com.personal.tunevault.domain.model.VideoInfo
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
    val formats: List<YtDlpFormatDto> = emptyList(),
    val chapters: List<YtDlpChapterDto>? = null,
    val comments: List<YtDlpCommentDto>? = null
)

@Serializable
data class YtDlpFormatDto(
    val height: Int? = null,
    val vcodec: String? = null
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

        return VideoInfo(
            youtubeId = youtubeId,
            canonicalUrl = canonicalUrl,
            title = title,
            uploader = uploader,
            durationMs = durationMs,
            thumbnailUrl = dto.thumbnail?.trim()?.takeIf { it.isNotEmpty() },
            description = dto.description?.takeIf { it.isNotBlank() },
            availableHeights = availableHeights,
            chapters = chapters
        )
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
}
