package com.personal.tunevault.domain.util

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError

data class SanitizedYoutubeUrl(
    val videoId: String,
    val canonicalUrl: String
)

/**
 * Pure Kotlin sanitizer that extracts and normalizes YouTube URLs from raw user input
 * or mixed Firefox mobile share payloads (`EXTRA_TEXT` containing page title + URL + tracking params).
 *
 * Per ADR-03 item 0, strips tracking parameters (`pp`, `si`, `feature`) and auto-generated
 * mixes (`list=RD...`), normalizing every match to `https://www.youtube.com/watch?v=<11_CHAR_ID>`.
 */
object YoutubeUrlSanitizer {

    private const val CANONICAL_WATCH_PREFIX = "https://www.youtube.com/watch?v="

    private val CANDIDATE_URL_REGEX = Regex(
        pattern = """(?i)(?:(?<![A-Za-z0-9._\-/])https?://|(?<![A-Za-z0-9._\-/:]))((?:(?:www|m|music)\.)?youtube\.com|youtu\.be)(?=[/?#\s]|$)(/[^\s<>"')\]]*)?"""
    )

    private val VIDEO_ID_EXACT_REGEX = Regex("""^[A-Za-z0-9_-]{11}$""")
    private val SHORT_HOST_ID_REGEX = Regex("""^/([A-Za-z0-9_-]{11})(?:[/?#&]|$)""")
    private val PATH_VIDEO_ID_REGEX = Regex("""^/(?:shorts|live|embed)/([A-Za-z0-9_-]{11})(?:[/?#&]|$)""")
    private val TRAILING_PUNCTUATION = charArrayOf('.', ',', ';', ':', '!', '?')

    fun sanitize(rawInput: String): SanitizedYoutubeUrl? {
        if (rawInput.isBlank()) return null

        for (match in CANDIDATE_URL_REGEX.findAll(rawInput)) {
            val host = match.groupValues[1].lowercase()
            val rawPathAndQuery = match.groupValues[2].trimEnd(*TRAILING_PUNCTUATION)
            val videoId = extractIdFromComponents(host, rawPathAndQuery)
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

    private fun extractIdFromComponents(host: String, pathAndQuery: String): String? {
        if (pathAndQuery.isEmpty()) return null

        if (host == "youtu.be") {
            return SHORT_HOST_ID_REGEX.find(pathAndQuery)?.groupValues?.get(1)
        }

        val pathOnly = pathAndQuery.substringBefore('?').substringBefore('#')
        val lowerPath = pathOnly.lowercase()

        if (lowerPath.startsWith("/shorts/") ||
            lowerPath.startsWith("/live/") ||
            lowerPath.startsWith("/embed/")
        ) {
            return PATH_VIDEO_ID_REGEX.find(pathAndQuery)?.groupValues?.get(1)
        }

        if (lowerPath == "/watch" || lowerPath == "/watch/") {
            val query = pathAndQuery
                .substringAfter('?', missingDelimiterValue = "")
                .substringBefore('#')
            if (query.isEmpty()) return null

            for (pair in query.split('&')) {
                val eqIndex = pair.indexOf('=')
                if (eqIndex <= 0) continue
                val key = pair.substring(0, eqIndex)
                val value = pair.substring(eqIndex + 1)
                if (key == "v" && VIDEO_ID_EXACT_REGEX.matches(value)) {
                    return value
                }
            }
        }

        return null
    }
}
