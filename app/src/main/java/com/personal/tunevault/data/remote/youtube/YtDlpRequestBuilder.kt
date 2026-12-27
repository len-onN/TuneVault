package com.personal.tunevault.data.remote.youtube

import com.personal.tunevault.domain.model.AudioFormat
import com.personal.tunevault.domain.model.AudioTrackRole
import com.personal.tunevault.domain.model.DownloadMode
import com.personal.tunevault.domain.model.DownloadRequest
import com.personal.tunevault.domain.model.VideoQuality
import com.personal.tunevault.domain.service.VideoExtractorGateway
import com.personal.tunevault.domain.util.AudioLanguageFormatter
import com.personal.tunevault.domain.util.ParsedAudioTrackToken
import com.personal.tunevault.domain.util.YoutubeUrlSanitizer
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Builds deterministic [YoutubeDLRequest] commands for metadata inspection, bounded top-comments
 * fetching, and video/audio/album downloads (ADR-01, ADR-03).
 */
@Singleton
class YtDlpRequestBuilder @Inject constructor() {

    fun buildVideoInfoRequest(
        canonicalUrl: String,
        flatPlaylist: Boolean = false,
        youtubePlayerClientsOverride: String? = null
    ): YoutubeDLRequest {
        val normalizedUrl = sanitizeUrl(canonicalUrl)
        return YoutubeDLRequest(normalizedUrl).apply {
            addOption("--dump-single-json")
            addOption("--no-playlist")
            addOption("--skip-download")
            addOption("--no-warnings")
            if (flatPlaylist) {
                addOption("--flat-playlist")
            }
            applyPlayerClientsOverride(youtubePlayerClientsOverride)
        }
    }

    fun buildPlaylistInfoRequest(
        canonicalPlaylistUrl: String,
        maxEntries: Int = VideoExtractorGateway.DEFAULT_MAX_PLAYLIST_ENTRIES,
        youtubePlayerClientsOverride: String? = null
    ): YoutubeDLRequest {
        val trimmed = canonicalPlaylistUrl.trim()
        require(trimmed.isNotEmpty()) { "URL da playlist não pode estar vazia." }
        val normalizedUrl = YoutubeUrlSanitizer.normalizePlaylistUrl(trimmed) ?: trimmed
        val safeMax = maxEntries.coerceIn(1, MAX_ALLOWED_PLAYLIST_ENTRIES)
        return YoutubeDLRequest(normalizedUrl).apply {
            addOption("--dump-single-json")
            addOption("--flat-playlist")
            addOption("--yes-playlist")
            addOption("--skip-download")
            addOption("--no-warnings")
            // Request one extra entry to accurately detect truncation beyond maxEntries.
            addOption("--playlist-end", (safeMax + 1).toString())
            applyPlayerClientsOverride(youtubePlayerClientsOverride)
        }
    }

    fun buildTopCommentsRequest(
        canonicalUrl: String,
        maxComments: Int = DEFAULT_MAX_COMMENTS
    ): YoutubeDLRequest {
        val normalizedUrl = sanitizeUrl(canonicalUrl)
        val safeMax = maxComments.coerceIn(1, MAX_ALLOWED_COMMENTS)
        val maxParents = maxOf(1, safeMax / 2)
        return YoutubeDLRequest(normalizedUrl).apply {
            addOption("--dump-single-json")
            addOption("--skip-download")
            addOption("--no-playlist")
            addOption("--no-warnings")
            addOption("--write-comments")
            addOption(
                "--extractor-args",
                "youtube:comment_sort=top;max_comments=$safeMax,$maxParents,0,0"
            )
        }
    }

    fun buildDownloadRequest(
        request: DownloadRequest,
        youtubePlayerClientsOverride: String? = null
    ): YoutubeDLRequest {
        val trimStartMs = request.trimStartMs
        val trimEndMs = request.trimEndMs
        require(trimStartMs == null || trimStartMs >= 0L) {
            "trimStartMs não pode ser negativo: $trimStartMs"
        }
        require(trimEndMs == null || trimEndMs > (trimStartMs ?: 0L)) {
            "trimEndMs ($trimEndMs) deve ser maior que trimStartMs (${trimStartMs ?: 0L})"
        }

        val normalizedUrl = sanitizeUrl(request.url)
        val cleanOutputDir = request.outputDirectoryPath.trimEnd('/', '\\')
        require(cleanOutputDir.isNotEmpty()) {
            "outputDirectoryPath não pode estar vazio."
        }

        return YoutubeDLRequest(normalizedUrl).apply {
            addOption("--no-playlist")
            addOption("--newline")
            addOption("--no-mtime")
            addOption("--no-warnings")
            addOption("--retries", "3")
            addOption("--fragment-retries", "3")
            addOption("--concurrent-fragments", CONCURRENT_FRAGMENTS.toString())
            addOption("--write-info-json")
            addOption("-o", "$cleanOutputDir/$OUTPUT_TEMPLATE")
            applyPlayerClientsOverride(youtubePlayerClientsOverride)

            val distinctAudioTokens = request.selectedAudioTrackKeys
                .mapNotNull { AudioLanguageFormatter.parseSelectionKey(it) }
                .distinctBy { it.selectionKey }

            when (request.mode) {
                DownloadMode.VIDEO -> configureVideoOptions(
                    quality = request.videoQuality ?: VideoQuality.P720,
                    audioTokens = distinctAudioTokens
                )
                DownloadMode.SINGLE_AUDIO -> configureSingleAudioOptions(
                    format = request.audioFormat,
                    audioToken = distinctAudioTokens.firstOrNull()
                )
                DownloadMode.ALBUM_TO_SLICE -> configureAlbumAudioOptions(
                    format = request.audioFormat,
                    audioToken = distinctAudioTokens.firstOrNull()
                )
            }

            if ((trimStartMs != null && trimStartMs > 0L) || trimEndMs != null) {
                val startSec = formatSeconds(trimStartMs ?: 0L)
                val endSec = trimEndMs?.let(::formatSeconds) ?: "inf"
                addOption("--download-sections", "*$startSec-$endSec")
            }
        }
    }

    private fun YoutubeDLRequest.applyPlayerClientsOverride(overrideClients: String?) {
        val trimmed = overrideClients?.trim().orEmpty()
        if (trimmed.isNotEmpty()) {
            addOption("--extractor-args", "youtube:player_client=$trimmed")
        }
    }

    private fun YoutubeDLRequest.configureVideoOptions(
        quality: VideoQuality,
        audioTokens: List<ParsedAudioTrackToken>
    ) {
        val height = quality.heightPx
        when {
            audioTokens.isEmpty() -> {
                addOption(
                    "-f",
                    "bestvideo[height<=$height][ext=mp4]+bestaudio[ext=m4a][abr>=96][format_id!*=-drc]/" +
                        "bestvideo[height<=$height][ext=mp4]+bestaudio[ext=m4a]$NO_LOW_OR_DRC/" +
                        "bestvideo[height<=$height]+bestaudio$NO_LOW_OR_DRC/" +
                        "bestvideo[height<=$height]+bestaudio/" +
                        "best[height<=$height]/best"
                )
                addOption("--merge-output-format", "mp4")
            }
            audioTokens.size == 1 -> {
                val videoGroup = "(bestvideo[height<=$height][ext=mp4]/bestvideo[height<=$height])"
                val audioGroup = "(${buildTokenAudioSelector(audioTokens.first(), preferM4a = true)})"
                addOption("-f", "$videoGroup+$audioGroup")
                addOption("--merge-output-format", "mp4")
            }
            else -> {
                val videoGroup = "(bestvideo[height<=$height][ext=mp4]/bestvideo[height<=$height])"
                val audioGroups = audioTokens.map { token ->
                    "(${buildTokenAudioSelector(token, preferM4a = true)})"
                }
                addOption("-f", "$videoGroup+${audioGroups.joinToString("+")}")
                addOption("--audio-multistreams")
                addOption("--merge-output-format", "mp4/mkv")
            }
        }
        addOption("--embed-metadata")
        addOption("--write-thumbnail")
        addOption("--convert-thumbnails", "jpg")
    }

    private fun YoutubeDLRequest.configureSingleAudioOptions(
        format: AudioFormat,
        audioToken: ParsedAudioTrackToken?
    ) {
        configureAudioExtractionOptions(format, audioToken)
        addOption("--embed-metadata")
        addOption("--embed-thumbnail")
        addOption("--write-thumbnail")
        addOption("--convert-thumbnails", "jpg")
    }

    private fun YoutubeDLRequest.configureAlbumAudioOptions(
        format: AudioFormat,
        audioToken: ParsedAudioTrackToken?
    ) {
        configureAudioExtractionOptions(format, audioToken)
        addOption("--embed-metadata")
        addOption("--write-thumbnail")
        addOption("--convert-thumbnails", "jpg")
    }

    private fun YoutubeDLRequest.configureAudioExtractionOptions(
        format: AudioFormat,
        audioToken: ParsedAudioTrackToken?
    ) {
        val selector = if (audioToken == null) {
            if (format == AudioFormat.M4A) AUDIO_M4A_SELECTOR else AUDIO_BEST_NATIVE_SELECTOR
        } else {
            buildTokenAudioSelector(audioToken, preferM4a = format == AudioFormat.M4A)
        }

        val audioFormatArg = when (format) {
            AudioFormat.AUTO -> "best"
            AudioFormat.OPUS -> "opus"
            AudioFormat.M4A -> "m4a"
            AudioFormat.MP3 -> "mp3"
        }

        addOption("-f", selector)
        addOption("-x")
        addOption("--audio-format", audioFormatArg)
        addOption("--audio-quality", "0")
    }

    internal fun buildTokenAudioSelector(
        token: ParsedAudioTrackToken,
        preferM4a: Boolean
    ): String {
        val clauses = mutableListOf<String>()
        val roleFilter = when (token.role) {
            AudioTrackRole.DESCRIPTIVE -> "[format_note*=descriptive]"
            AudioTrackRole.AUTO_DUBBED -> "[format_note*=auto]"
            AudioTrackRole.ORIGINAL,
            AudioTrackRole.DUBBED -> "[format_note!*=descriptive]"
        }

        val lang = token.languageCode
        val base = token.baseLanguage
        if (lang != null) {
            val hasRegionalSubtag = base != null && base != lang.lowercase()
            val exactPred = "[language=$lang]$roleFilter"
            appendQualityTiers(clauses, exactPred, preferM4a)

            if (hasRegionalSubtag) {
                val basePred = "[language^=$base]$roleFilter"
                appendRegionalFallbackTiers(clauses, basePred, preferM4a)
            }

            if (token.role == AudioTrackRole.AUTO_DUBBED) {
                clauses += "bestaudio[language=$lang]$NO_LOW_OR_DRC"
                if (hasRegionalSubtag) {
                    clauses += "bestaudio[language^=$base]$NO_LOW_OR_DRC"
                }
            }

            if (token.role == AudioTrackRole.DESCRIPTIVE) {
                clauses += "bestaudio[language=$lang][format_note*=descriptive]"
                if (hasRegionalSubtag) {
                    clauses += "bestaudio[language^=$base][format_note*=descriptive]"
                }
            } else {
                clauses += "bestaudio[language=$lang]"
                if (hasRegionalSubtag) {
                    clauses += "bestaudio[language^=$base]"
                }
            }
        } else if (token.role == AudioTrackRole.DESCRIPTIVE) {
            clauses += "bestaudio[format_note*=descriptive]$NO_LOW_OR_DRC"
            clauses += "bestaudio[format_note*=descriptive]"
        }

        // Only ORIGINAL tracks may fall back to language-agnostic selectors (ADR-08 Parte A.3).
        // Explicit dubs/auto-dubs/descriptive tracks intentionally fail with "Requested format is not available"
        // when a sticky player_client omits dubs so YtDlpExtractorAdapter clears cache and recovers.
        if (token.role == AudioTrackRole.ORIGINAL) {
            if (preferM4a) {
                clauses += "bestaudio[language_preference>=10][ext=m4a][abr>=96][format_id!*=-drc]"
                clauses += "bestaudio[language_preference>=10][ext=m4a]$NO_LOW_OR_DRC"
                clauses += "bestaudio[language_preference>=10]$NO_LOW_OR_DRC"
                clauses += "bestaudio[format_note*=original]$NO_LOW_OR_DRC"
                clauses += "bestaudio[ext=m4a]$NO_LOW_OR_DRC"
                clauses += "bestaudio$NO_LOW_OR_DRC"
            } else {
                clauses += "bestaudio[language_preference>=10][acodec=opus][abr>=96][format_id!*=-drc]"
                clauses += "bestaudio[language_preference>=10][ext=m4a][abr>=96][format_id!*=-drc]"
                clauses += "bestaudio[language_preference>=10]$NO_LOW_OR_DRC"
                clauses += "bestaudio[format_note*=original]$NO_LOW_OR_DRC"
                clauses += "bestaudio[acodec=opus]$NO_LOW_OR_DRC"
                clauses += "bestaudio[ext=m4a]$NO_LOW_OR_DRC"
                clauses += "bestaudio$NO_LOW_OR_DRC"
            }
        }

        return clauses.distinct().joinToString("/")
    }

    private fun appendQualityTiers(
        clauses: MutableList<String>,
        predicate: String,
        preferM4a: Boolean
    ) {
        if (preferM4a) {
            clauses += "bestaudio$predicate[ext=m4a][abr>=96][format_id!*=-drc]"
            clauses += "bestaudio$predicate[ext=m4a]$NO_LOW_OR_DRC"
            clauses += "bestaudio$predicate[acodec=opus][abr>=96][format_id!*=-drc]"
            clauses += "bestaudio$predicate$NO_LOW_OR_DRC"
        } else {
            clauses += "bestaudio$predicate[acodec=opus][abr>=96][format_id!*=-drc]"
            clauses += "bestaudio$predicate[ext=m4a][abr>=96][format_id!*=-drc]"
            clauses += "bestaudio$predicate[acodec=opus]$NO_LOW_OR_DRC"
            clauses += "bestaudio$predicate[ext=m4a]$NO_LOW_OR_DRC"
            clauses += "bestaudio$predicate$NO_LOW_OR_DRC"
        }
    }

    private fun appendRegionalFallbackTiers(
        clauses: MutableList<String>,
        predicate: String,
        preferM4a: Boolean
    ) {
        if (preferM4a) {
            clauses += "bestaudio$predicate[ext=m4a][abr>=96][format_id!*=-drc]"
            clauses += "bestaudio$predicate[ext=m4a]$NO_LOW_OR_DRC"
            clauses += "bestaudio$predicate$NO_LOW_OR_DRC"
        } else {
            clauses += "bestaudio$predicate[acodec=opus][abr>=96][format_id!*=-drc]"
            clauses += "bestaudio$predicate[ext=m4a][abr>=96][format_id!*=-drc]"
            clauses += "bestaudio$predicate$NO_LOW_OR_DRC"
        }
    }

    private fun sanitizeUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        require(trimmed.isNotEmpty()) { "URL não pode estar vazia." }
        return YoutubeUrlSanitizer.normalizeUrl(trimmed) ?: trimmed
    }

    companion object {
        const val DEFAULT_MAX_COMMENTS = 30
        const val MAX_ALLOWED_COMMENTS = 100
        const val MAX_ALLOWED_PLAYLIST_ENTRIES = 500
        const val CONCURRENT_FRAGMENTS = 4
        const val OUTPUT_TEMPLATE = "%(title).120B [%(id)s].%(ext)s"
        internal const val NO_LOW_OR_DRC =
            "[format_id!=139][format_id!*=139-][format_id!=233][format_id!*=233-][format_id!*=-drc]"
        internal const val AUDIO_BEST_NATIVE_SELECTOR =
            "bestaudio[acodec=opus][abr>=96][format_id!*=-drc]/" +
                "bestaudio[ext=m4a][abr>=96][format_id!*=-drc]/" +
                "bestaudio[acodec=opus]$NO_LOW_OR_DRC/" +
                "bestaudio[ext=m4a]$NO_LOW_OR_DRC/" +
                "bestaudio$NO_LOW_OR_DRC/" +
                "bestaudio/best"
        internal const val AUDIO_M4A_SELECTOR =
            "bestaudio[ext=m4a][abr>=96][format_id!*=-drc]/" +
                "bestaudio[ext=m4a]$NO_LOW_OR_DRC/" +
                "bestaudio[acodec=opus][abr>=96][format_id!*=-drc]/" +
                "bestaudio$NO_LOW_OR_DRC/" +
                "bestaudio/best"

        internal fun formatSeconds(millis: Long): String {
            val safeMs = millis.coerceAtLeast(0L)
            return if (safeMs % 1_000L == 0L) {
                (safeMs / 1_000L).toString()
            } else {
                String.format(Locale.US, "%.3f", safeMs / 1_000.0)
                    .trimEnd('0')
                    .trimEnd('.')
            }
        }
    }
}
