package com.personal.tunevault.domain.util

import com.personal.tunevault.domain.model.AudioTrackOption
import com.personal.tunevault.domain.model.AudioTrackRole
import com.personal.tunevault.domain.model.PlaybackAudioTrack

data class ParsedAudioTrackToken(
    val selectionKey: String,
    val role: AudioTrackRole,
    val languageCode: String?,
    val baseLanguage: String?
)

data class RawPlaybackAudioTrackInput(
    val id: String,
    val rawLanguage: String? = null,
    val rawLabel: String? = null,
    val codec: String? = null,
    val channelCount: Int? = null,
    val bitrateKbps: Int? = null,
    val isSelected: Boolean = false,
    val isDefault: Boolean = false,
    val isDescriptive: Boolean = false
)

/**
 * 100% pure-Kotlin deterministic language formatter, canonical `selectionKey` codec, and
 * playback track disambiguator (ADR-08).
 *
 * Intentionally avoids `Locale.getDefault()` so Portuguese labels are deterministic across
 * any JVM/OS locale.
 */
object AudioLanguageFormatter {

    private data class LanguageNames(
        val fullName: String,
        val shortName: String,
        val badge: String
    )

    private val INVALID_LANGUAGE_TOKENS = setOf(
        "und",
        "none",
        "unknown",
        "null",
        "mul",
        "zxx"
    )

    /**
     * Maps ISO-639-2/T & ISO-639-2/B 3-letter codes (written by FFmpeg in MP4/MKV `mdhd` boxes)
     * to canonical ISO-639-1 2-letter base codes.
     */
    private val ISO3_TO_ISO2 = mapOf(
        "por" to "pt",
        "eng" to "en",
        "spa" to "es",
        "jpn" to "ja",
        "fra" to "fr",
        "fre" to "fr",
        "deu" to "de",
        "ger" to "de",
        "ita" to "it",
        "kor" to "ko",
        "zho" to "zh",
        "chi" to "zh",
        "rus" to "ru",
        "ara" to "ar",
        "hin" to "hi",
        "ind" to "id",
        "tur" to "tr",
        "pol" to "pl",
        "nld" to "nl",
        "dut" to "nl",
        "vie" to "vi",
        "tha" to "th",
        "ukr" to "uk",
        "swe" to "sv"
    )

    private val BASE_LANGUAGE_NAMES = mapOf(
        "pt" to LanguageNames("Português", "Português", "PT"),
        "en" to LanguageNames("Inglês", "Inglês", "EN"),
        "es" to LanguageNames("Espanhol", "Espanhol", "ES"),
        "ja" to LanguageNames("Japonês", "Japonês", "JA"),
        "fr" to LanguageNames("Francês", "Francês", "FR"),
        "de" to LanguageNames("Alemão", "Alemão", "DE"),
        "it" to LanguageNames("Italiano", "Italiano", "IT"),
        "ko" to LanguageNames("Coreano", "Coreano", "KO"),
        "zh" to LanguageNames("Chinês", "Chinês", "ZH"),
        "ru" to LanguageNames("Russo", "Russo", "RU"),
        "ar" to LanguageNames("Árabe", "Árabe", "AR"),
        "hi" to LanguageNames("Hindi", "Hindi", "HI"),
        "id" to LanguageNames("Indonésio", "Indonésio", "ID"),
        "tr" to LanguageNames("Turco", "Turco", "TR"),
        "pl" to LanguageNames("Polonês", "Polonês", "PL"),
        "nl" to LanguageNames("Holandês", "Holandês", "NL"),
        "vi" to LanguageNames("Vietnamita", "Vietnamita", "VI"),
        "th" to LanguageNames("Tailandês", "Tailandês", "TH"),
        "uk" to LanguageNames("Ucraniano", "Ucraniano", "UK"),
        "sv" to LanguageNames("Sueco", "Sueco", "SV")
    )

    private val REGIONAL_LANGUAGE_NAMES = mapOf(
        "pt-BR" to LanguageNames("Português (Brasil)", "Português (BR)", "PT-BR"),
        "pt-PT" to LanguageNames("Português (Portugal)", "Português (PT)", "PT-PT"),
        "en-US" to LanguageNames("Inglês (EUA)", "Inglês (EUA)", "EN-US"),
        "en-GB" to LanguageNames("Inglês (Reino Unido)", "Inglês (UK)", "EN-GB"),
        "es-419" to LanguageNames("Espanhol (América Latina)", "Espanhol (LA)", "ES-LA"),
        "es-ES" to LanguageNames("Espanhol (Espanha)", "Espanhol (ES)", "ES-ES"),
        "zh-Hans" to LanguageNames("Chinês (Simplificado)", "Chinês (CN)", "ZH-CN"),
        "zh-CN" to LanguageNames("Chinês (Simplificado)", "Chinês (CN)", "ZH-CN"),
        "zh-Hant" to LanguageNames("Chinês (Tradicional)", "Chinês (TW)", "ZH-TW"),
        "zh-TW" to LanguageNames("Chinês (Tradicional)", "Chinês (TW)", "ZH-TW")
    )

    private val IGNORED_EXACT_CONTAINER_LABELS = setOf(
        "soundhandler",
        "audiohandler",
        "videolan",
        "iso media",
        "core media audio",
        "gpac",
        "lavf",
        "handler",
        "audio",
        "track",
        "und"
    )

    private val IGNORED_CONTAINER_LABEL_PREFIXES = listOf(
        "soundhandler",
        "audiohandler",
        "videolan",
        "iso media",
        "core media audio",
        "gpac",
        "lavf"
    )

    private const val MAX_BADGE_LENGTH = 8

    /**
     * Normalizes BCP-47 / ISO-639 language codes:
     * - Replaces `_` with `-` and trims whitespace.
     * - Returns `null` for blank or sentinel tokens (`und`, `none`, `unknown`, `null`, `mul`, `zxx`).
     * - Normalizes casing: base in lowercase, 4-letter script in TitleCase (`Hans`), 2-letter region
     *   in UPPERCASE (`BR`, `US`), and 3-digit UN M.49 region (`419`).
     */
    fun normalizeLanguageCode(raw: String?): String? {
        val cleaned = raw?.trim()?.replace('_', '-') ?: return null
        if (cleaned.isEmpty()) return null
        if (cleaned.lowercase() in INVALID_LANGUAGE_TOKENS) return null

        val parts = cleaned.split('-').map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty()) return null

        val primary = parts.first().lowercase()
        if (primary in INVALID_LANGUAGE_TOKENS) return null

        val normalizedParts = buildList(parts.size) {
            add(primary)
            for (index in 1 until parts.size) {
                val subtag = parts[index]
                val formatted = when {
                    subtag.length == 4 && subtag.all { it.isLetter() } ->
                        subtag.lowercase().replaceFirstChar { it.uppercaseChar() }
                    subtag.length == 2 && subtag.all { it.isLetter() } ->
                        subtag.uppercase()
                    subtag.length == 3 && subtag.all { it.isDigit() } ->
                        subtag
                    else -> subtag.lowercase()
                }
                add(formatted)
            }
        }
        return normalizedParts.joinToString("-")
    }

    /**
     * Extracts canonical lowercase base language (mapping ISO-639-2/B/T 3-letter codes to 2-letter
     * when known, e.g. `"por"` -> `"pt"`, `"ger"` -> `"de"`).
     */
    fun canonicalBaseLanguage(languageCode: String?): String? {
        val normalized = normalizeLanguageCode(languageCode) ?: return null
        val rawBase = normalized.substringBefore('-').lowercase()
        return ISO3_TO_ISO2[rawBase] ?: rawBase
    }

    fun buildSelectionKey(role: AudioTrackRole, languageCode: String?): String {
        val rolePrefix = when (role) {
            AudioTrackRole.ORIGINAL -> "orig"
            AudioTrackRole.DUBBED -> "dub"
            AudioTrackRole.AUTO_DUBBED -> "autodub"
            AudioTrackRole.DESCRIPTIVE -> "desc"
        }
        val normalizedLang = normalizeLanguageCode(languageCode)
        return if (normalizedLang != null) "$rolePrefix:$normalizedLang" else rolePrefix
    }

    fun parseSelectionKey(rawKey: String): ParsedAudioTrackToken? {
        val trimmed = rawKey.trim()
        if (trimmed.isEmpty()) return null

        val colonIndex = trimmed.indexOf(':')
        val rolePart = if (colonIndex >= 0) trimmed.substring(0, colonIndex).trim().lowercase() else trimmed.lowercase()
        val langPart = if (colonIndex >= 0) trimmed.substring(colonIndex + 1).trim() else null

        val parsedRole = when (rolePart) {
            "orig" -> AudioTrackRole.ORIGINAL
            "dub" -> AudioTrackRole.DUBBED
            "autodub" -> AudioTrackRole.AUTO_DUBBED
            "desc" -> AudioTrackRole.DESCRIPTIVE
            else -> null
        }

        return if (parsedRole != null) {
            val normalizedLang = normalizeLanguageCode(langPart)
            val canonicalKey = buildSelectionKey(parsedRole, normalizedLang)
            ParsedAudioTrackToken(
                selectionKey = canonicalKey,
                role = parsedRole,
                languageCode = normalizedLang,
                baseLanguage = canonicalBaseLanguage(normalizedLang)
            )
        } else {
            val normalizedLang = normalizeLanguageCode(trimmed) ?: return null
            val canonicalKey = buildSelectionKey(AudioTrackRole.DUBBED, normalizedLang)
            ParsedAudioTrackToken(
                selectionKey = canonicalKey,
                role = AudioTrackRole.DUBBED,
                languageCode = normalizedLang,
                baseLanguage = canonicalBaseLanguage(normalizedLang)
            )
        }
    }

    fun encodeTrackKeysCsv(keys: List<String>): String? =
        keys
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .takeIf { it.isNotEmpty() }
            ?.joinToString(separator = ",")

    fun decodeTrackKeysCsv(raw: String?): List<String> =
        raw
            ?.split(',')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.distinct()
            .orEmpty()

    /**
     * Returns the full Portuguese display name for a normalized BCP-47 / ISO-639-2 code,
     * falling back to the uppercased normalized code for rare languages outside the dictionary.
     */
    fun formatLanguageDisplayName(languageCode: String?): String? {
        val resolved = resolveLanguageNames(languageCode) ?: return null
        return resolved.fullName
    }

    /**
     * Returns the short Portuguese chip name (e.g. `"Português (BR)"`, `"Inglês"`).
     */
    fun formatLanguageShortName(languageCode: String?): String? {
        val resolved = resolveLanguageNames(languageCode) ?: return null
        return resolved.shortName
    }

    /**
     * Returns the compact uppercase badge for player controls (e.g. `"PT-BR"`, `"EN"`, `"ES-LA"`).
     */
    fun formatLanguageBadge(languageCode: String?): String? {
        val resolved = resolveLanguageNames(languageCode) ?: return null
        return resolved.badge
    }

    /**
     * Builds a user-facing [AudioTrackOption] with canonical `selectionKey`, full `displayLabel`,
     * and compact `shortChipLabel` following ADR-08 Parte A.
     */
    fun buildAudioTrackOption(
        role: AudioTrackRole,
        languageCode: String?,
        bestBitrateKbps: Int? = null
    ): AudioTrackOption {
        val normalizedLang = normalizeLanguageCode(languageCode)
        val selectionKey = buildSelectionKey(role, normalizedLang)
        val fullLang = formatLanguageDisplayName(normalizedLang)
        val shortLang = formatLanguageShortName(normalizedLang)
        val baseLangName = resolveBaseLanguageOnlyName(normalizedLang) ?: shortLang

        val displayLabel = when (role) {
            AudioTrackRole.ORIGINAL ->
                if (fullLang != null) "$fullLang • Original" else "Áudio original"
            AudioTrackRole.DUBBED ->
                fullLang ?: "Áudio dublado"
            AudioTrackRole.AUTO_DUBBED ->
                if (fullLang != null) "$fullLang • Auto-dublado (IA)" else "Auto-dublado (IA)"
            AudioTrackRole.DESCRIPTIVE ->
                if (fullLang != null) "$fullLang • Descritivo" else "Áudio descritivo"
        }

        val shortChipLabel = when (role) {
            AudioTrackRole.ORIGINAL ->
                if (baseLangName != null) "$baseLangName (Original)" else "Original"
            AudioTrackRole.DUBBED ->
                shortLang ?: "Dublado"
            AudioTrackRole.AUTO_DUBBED ->
                if (baseLangName != null) "$baseLangName (IA)" else "Auto (IA)"
            AudioTrackRole.DESCRIPTIVE ->
                if (baseLangName != null) "$baseLangName (Descritivo)" else "Descritivo"
        }

        return AudioTrackOption(
            selectionKey = selectionKey,
            languageCode = normalizedLang,
            displayLabel = displayLabel,
            shortChipLabel = shortChipLabel,
            role = role,
            bestBitrateKbps = bestBitrateKbps
        )
    }

    /**
     * Formats raw container audio tracks (Media3 / MP4 / MKV) into clean, disambiguated
     * [PlaybackAudioTrack] items, filtering technical muxer labels like `"SoundHandler"` (ADR-08 Parte B.2).
     */
    fun formatPlaybackTracks(
        rawTracks: List<RawPlaybackAudioTrackInput>
    ): List<PlaybackAudioTrack> {
        if (rawTracks.isEmpty()) return emptyList()

        data class PreliminaryTrack(
            val index: Int,
            val input: RawPlaybackAudioTrackInput,
            val normalizedLanguage: String?,
            val label: String,
            val shortBadge: String
        )

        val preliminary = rawTracks.mapIndexed { index, input ->
            val normalizedLang = normalizeLanguageCode(input.rawLanguage)
            val langName = formatLanguageDisplayName(normalizedLang)
            val cleanLabel = sanitizeContainerLabel(
                rawLabel = input.rawLabel,
                normalizedLanguage = normalizedLang,
                resolvedLangName = langName
            )
            val isDescriptive = input.isDescriptive ||
                (cleanLabel?.contains("descriptive", ignoreCase = true) == true) ||
                (cleanLabel?.contains("descritivo", ignoreCase = true) == true)

            val label = buildPlaybackLabel(
                index = index,
                langName = langName,
                cleanLabel = cleanLabel,
                isDescriptive = isDescriptive
            )
            val badge = (formatLanguageBadge(normalizedLang) ?: "ÁUDIO ${index + 1}")
                .take(MAX_BADGE_LENGTH)

            PreliminaryTrack(
                index = index,
                input = input,
                normalizedLanguage = normalizedLang,
                label = label,
                shortBadge = badge
            )
        }

        val labelGroups = preliminary.groupBy { it.label }
        val defaultIndexByCollidingLabel = labelGroups
            .filterValues { it.size > 1 }
            .mapValues { (_, group) ->
                group.firstOrNull { it.input.isDefault }?.index ?: group.first().index
            }

        return preliminary.map { item ->
            val finalLabel = if (labelGroups[item.label].orEmpty().size > 1) {
                if (defaultIndexByCollidingLabel[item.label] == item.index) {
                    "${item.label} (Padrão)"
                } else {
                    "${item.label} (Faixa ${item.index + 1})"
                }
            } else {
                item.label
            }
            PlaybackAudioTrack(
                id = item.input.id,
                label = finalLabel,
                shortBadge = item.shortBadge,
                languageCode = item.normalizedLanguage,
                codec = item.input.codec,
                channelCount = item.input.channelCount,
                bitrateKbps = item.input.bitrateKbps,
                isSelected = item.input.isSelected,
                isDefault = item.input.isDefault
            )
        }
    }

    private fun buildPlaybackLabel(
        index: Int,
        langName: String?,
        cleanLabel: String?,
        isDescriptive: Boolean
    ): String {
        if (langName == null) {
            val fallback = cleanLabel ?: "Faixa ${index + 1}"
            return if (isDescriptive && !fallback.contains("descritivo", ignoreCase = true) &&
                !fallback.contains("descriptive", ignoreCase = true)
            ) {
                "$fallback (Descritivo)"
            } else {
                fallback
            }
        }

        if (cleanLabel == null) {
            return if (isDescriptive) "$langName (Descritivo)" else langName
        }

        val lowerClean = cleanLabel.lowercase()
        if (lowerClean == "descriptive" || lowerClean == "descritivo" || lowerClean == "audio description") {
            return "$langName (Descritivo)"
        }

        val extraLabel = if (isDescriptive && !lowerClean.contains("descritivo") && !lowerClean.contains("descriptive")) {
            "$cleanLabel • Descritivo"
        } else {
            cleanLabel
        }
        return "$langName ($extraLabel)"
    }

    private fun sanitizeContainerLabel(
        rawLabel: String?,
        normalizedLanguage: String?,
        resolvedLangName: String?
    ): String? {
        val trimmed = rawLabel?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val lower = trimmed.lowercase()

        if (lower in IGNORED_EXACT_CONTAINER_LABELS) return null
        if (IGNORED_CONTAINER_LABEL_PREFIXES.any { prefix -> lower.startsWith(prefix) }) return null

        if (normalizedLanguage != null) {
            val base = canonicalBaseLanguage(normalizedLanguage)
            if (lower == normalizedLanguage.lowercase() || (base != null && lower == base)) {
                return null
            }
        }
        if (resolvedLangName != null && lower == resolvedLangName.lowercase()) {
            return null
        }

        return trimmed
    }

    private fun resolveLanguageNames(languageCode: String?): LanguageNames? {
        val normalized = normalizeLanguageCode(languageCode) ?: return null
        val parts = normalized.split('-')
        val rawBase = parts.first().lowercase()
        val mappedBase = ISO3_TO_ISO2[rawBase] ?: rawBase
        val canonicalKey = if (parts.size > 1) {
            "$mappedBase-${parts.drop(1).joinToString("-")}"
        } else {
            mappedBase
        }

        REGIONAL_LANGUAGE_NAMES[canonicalKey]?.let { return it }

        val baseNames = BASE_LANGUAGE_NAMES[mappedBase]
        if (baseNames != null) {
            if (parts.size > 1) {
                val suffix = parts.drop(1).joinToString("-")
                val badge = "${baseNames.badge}-${suffix.uppercase()}".take(MAX_BADGE_LENGTH)
                return LanguageNames(
                    fullName = "${baseNames.fullName} ($suffix)",
                    shortName = "${baseNames.shortName} ($suffix)",
                    badge = badge
                )
            }
            return baseNames
        }

        val upperCode = normalized.uppercase()
        return LanguageNames(
            fullName = upperCode,
            shortName = upperCode,
            badge = upperCode.take(MAX_BADGE_LENGTH)
        )
    }

    private fun resolveBaseLanguageOnlyName(languageCode: String?): String? {
        val base = canonicalBaseLanguage(languageCode) ?: return null
        return BASE_LANGUAGE_NAMES[base]?.shortName
    }
}
