package com.personal.tunevault.domain.util

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError

data class SanitizedYoutubeUrl(
    val videoId: String,
    val canonicalUrl: String
)

/**
 * Classified YouTube link target returned by [YoutubeUrlSanitizer.sanitizeTarget].
 * Distinguishes single videos, pure playlists/albums, and videos opened inside a valid playlist.
 */
sealed interface SanitizedYoutubeTarget {
    val canonicalUrl: String

    data class SingleVideo(
        val videoId: String,
        override val canonicalUrl: String
    ) : SanitizedYoutubeTarget

    data class PlaylistOnly(
        val playlistId: String,
        override val canonicalUrl: String
    ) : SanitizedYoutubeTarget {
        val canonicalPlaylistUrl: String
            get() = canonicalUrl
    }

    data class VideoInPlaylist(
        val videoId: String,
        val canonicalVideoUrl: String,
        val playlistId: String,
        val canonicalPlaylistUrl: String
    ) : SanitizedYoutubeTarget {
        override val canonicalUrl: String
            get() = canonicalVideoUrl
    }
}

/**
 * Pure Kotlin sanitizer that extracts and normalizes YouTube URLs from raw user input
 * or mixed Firefox mobile share payloads (`EXTRA_TEXT` containing page title + URL + tracking params).
 *
 * Per ADR-03 item 0, strips tracking parameters (`pp`, `si`, `feature`) and auto-generated
 * mixes (`list=RD...` on watch URLs, `WL`, `LL`, `LM`), preserving valid playlist/album links
 * via [sanitizeTarget] while keeping [sanitize] strictly video-only for backwards compatibility.
 */
object YoutubeUrlSanitizer {

    private const val CANONICAL_WATCH_PREFIX = "https://www.youtube.com/watch?v="
    private const val CANONICAL_PLAYLIST_PREFIX = "https://www.youtube.com/playlist?list="

    private val CANDIDATE_URL_REGEX = Regex(
        pattern = """(?i)(?:(?<![A-Za-z0-9._\-/])https?://|(?<![A-Za-z0-9._\-/:]))((?:(?:www|m|music)\.)?youtube\.com|youtu\.be)(?=[/?#\s]|$)(/[^\s<>"')\]]*)?"""
    )

    private val VIDEO_ID_EXACT_REGEX = Regex("""^[A-Za-z0-9_-]{11}$""")
    private val PLAYLIST_ID_REGEX = Regex("""^[A-Za-z0-9_-]{4,128}$""")
    private val SHORT_HOST_ID_REGEX = Regex("""^/([A-Za-z0-9_-]{11})(?:[/?#&]|$)""")
    private val PATH_VIDEO_ID_REGEX = Regex("""^/(?:shorts|live|embed)/([A-Za-z0-9_-]{11})(?:[/?#&]|$)""")
    private val TRAILING_PUNCTUATION = charArrayOf('.', ',', ';', ':', '!', '?')

    private val EPHEMERAL_LIST_IDS = setOf("WL", "LL", "LM")
    private val STANDALONE_PLAYLIST_PREFIXES = listOf("OLAK5uy_", "RDCLAK5uy_", "PL", "UU", "FL")
    private val VIDEO_CONTEXT_PLAYLIST_PREFIXES = listOf("OLAK5uy_", "PL", "UU", "FL")

    fun sanitizeTarget(rawInput: String): SanitizedYoutubeTarget? {
        if (rawInput.isBlank()) return null

        for (match in CANDIDATE_URL_REGEX.findAll(rawInput)) {
            val host = match.groupValues[1].lowercase()
            val rawPathAndQuery = match.groupValues[2].trimEnd(*TRAILING_PUNCTUATION)
            val target = extractTargetFromComponents(host, rawPathAndQuery)
            if (target != null) {
                return target
            }
        }
        return null
    }

    fun sanitizeTargetOrError(
        rawInput: String
    ): AppResult<SanitizedYoutubeTarget, DomainError.InvalidInput> {
        val target = sanitizeTarget(rawInput)
        return if (target != null) {
            AppResult.Success(target)
        } else {
            AppResult.Failure(
                DomainError.InvalidInput(
                    "Não foi possível encontrar um link válido de vídeo ou playlist do YouTube no texto informado."
                )
            )
        }
    }

    fun normalizePlaylistUrl(rawInput: String): String? = when (val target = sanitizeTarget(rawInput)) {
        is SanitizedYoutubeTarget.PlaylistOnly -> target.canonicalPlaylistUrl
        is SanitizedYoutubeTarget.VideoInPlaylist -> target.canonicalPlaylistUrl
        is SanitizedYoutubeTarget.SingleVideo, null -> null
    }

    fun sanitize(rawInput: String): SanitizedYoutubeUrl? {
        if (rawInput.isBlank()) return null

        for (match in CANDIDATE_URL_REGEX.findAll(rawInput)) {
            val host = match.groupValues[1].lowercase()
            val rawPathAndQuery = match.groupValues[2].trimEnd(*TRAILING_PUNCTUATION)
            val videoId = extractVideoIdFromComponents(host, rawPathAndQuery)
            if (videoId != null) {
                return SanitizedYoutubeUrl(
                    videoId = videoId,
                    canonicalUrl = "$CANONICAL_WATCH_PREFIX$videoId"
                )
            }
        }
        return null
    }

    fun extractVideoId(rawInput: String): String? = sanitize(rawInput)?.videoId

    fun normalizeUrl(rawInput: String): String? = sanitize(rawInput)?.canonicalUrl

    fun sanitizeOrError(rawInput: String): AppResult<SanitizedYoutubeUrl, DomainError.InvalidInput> {
        val sanitized = sanitize(rawInput)
        return if (sanitized != null) {
            AppResult.Success(sanitized)
        } else {
            AppResult.Failure(
                DomainError.InvalidInput("Não foi possível encontrar um link válido do YouTube no texto informado.")
            )
        }
    }

    private fun extractTargetFromComponents(host: String, pathAndQuery: String): SanitizedYoutubeTarget? {
        if (pathAndQuery.isEmpty()) return null

        val pathOnly = pathAndQuery.substringBefore('?').substringBefore('#')
        val lowerPath = pathOnly.lowercase()
        val queryParams = parseQueryParams(pathAndQuery)

        if (host == "youtu.be") {
            val videoId = SHORT_HOST_ID_REGEX.find(pathAndQuery)?.groupValues?.get(1) ?: return null
            val listId = sanitizePlaylistId(queryParams["list"], allowStandaloneRadio = false)
            return buildVideoTarget(videoId, listId)
        }

        if (lowerPath == "/playlist" || lowerPath == "/playlist/") {
            val listId = sanitizePlaylistId(queryParams["list"], allowStandaloneRadio = true) ?: return null
            return SanitizedYoutubeTarget.PlaylistOnly(
                playlistId = listId,
                canonicalUrl = "$CANONICAL_PLAYLIST_PREFIX$listId"
            )
        }

        if (lowerPath.startsWith("/shorts/") ||
            lowerPath.startsWith("/live/") ||
            lowerPath.startsWith("/embed/")
        ) {
            val videoId = PATH_VIDEO_ID_REGEX.find(pathAndQuery)?.groupValues?.get(1) ?: return null
            val listId = sanitizePlaylistId(queryParams["list"], allowStandaloneRadio = false)
            return buildVideoTarget(videoId, listId)
        }

        if (lowerPath == "/watch" || lowerPath == "/watch/") {
            val videoId = queryParams["v"]?.takeIf { VIDEO_ID_EXACT_REGEX.matches(it) } ?: return null
            val listId = sanitizePlaylistId(queryParams["list"], allowStandaloneRadio = false)
            return buildVideoTarget(videoId, listId)
        }

        return null
    }

    private fun extractVideoIdFromComponents(host: String, pathAndQuery: String): String? {
        return when (val target = extractTargetFromComponents(host, pathAndQuery)) {
            is SanitizedYoutubeTarget.SingleVideo -> target.videoId
            is SanitizedYoutubeTarget.VideoInPlaylist -> target.videoId
            is SanitizedYoutubeTarget.PlaylistOnly, null -> null
        }
    }

    private fun buildVideoTarget(videoId: String, playlistId: String?): SanitizedYoutubeTarget {
        val canonicalVideoUrl = "$CANONICAL_WATCH_PREFIX$videoId"
        return if (playlistId != null) {
            SanitizedYoutubeTarget.VideoInPlaylist(
                videoId = videoId,
                canonicalVideoUrl = canonicalVideoUrl,
                playlistId = playlistId,
                canonicalPlaylistUrl = "$CANONICAL_PLAYLIST_PREFIX$playlistId"
            )
        } else {
            SanitizedYoutubeTarget.SingleVideo(
                videoId = videoId,
                canonicalUrl = canonicalVideoUrl
            )
        }
    }

    private fun sanitizePlaylistId(rawListId: String?, allowStandaloneRadio: Boolean): String? {
        val trimmed = rawListId?.trim().orEmpty()
        if (trimmed.isEmpty() || !PLAYLIST_ID_REGEX.matches(trimmed)) return null

        val upper = trimmed.uppercase()
        if (upper in EPHEMERAL_LIST_IDS) return null

        if (!allowStandaloneRadio && upper.startsWith("RD")) {
            return null
        }

        val allowedPrefixes = if (allowStandaloneRadio) {
            STANDALONE_PLAYLIST_PREFIXES
        } else {
            VIDEO_CONTEXT_PLAYLIST_PREFIXES
        }
        val matchedPrefix = allowedPrefixes.firstOrNull { prefix ->
            upper.startsWith(prefix.uppercase())
        } ?: return null

        return if (trimmed.length >= matchedPrefix.length + 2) trimmed else null
    }

    private fun parseQueryParams(pathAndQuery: String): Map<String, String> {
        val query = pathAndQuery
            .substringAfter('?', missingDelimiterValue = "")
            .substringBefore('#')
        if (query.isEmpty()) return emptyMap()

        val result = linkedMapOf<String, String>()
        for (pair in query.split('&')) {
            val eqIndex = pair.indexOf('=')
            if (eqIndex <= 0) continue
            val key = pair.substring(0, eqIndex)
            val value = pair.substring(eqIndex + 1)
            result.putIfAbsent(key, value)
        }
        return result
    }
}
