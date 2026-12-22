package com.personal.tunevault.domain.util

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError

/**
 * Pure Kotlin helpers for normalizing, validating, rewriting, and suggesting hierarchical
 * SAF folder paths (`""` for Pasta Geral, `"Artist/Album"` for nested subfolders).
 *
 * Zero Android framework imports.
 */
object FolderPathUtils {

    val INVALID_SEGMENT_CHARS: Set<Char> = setOf('/', '\\', ':', '*', '?', '"', '<', '>', '|')

    private val NOISE_REGEX = Regex(
        """\s*[\(\[]\s*(?:full\s+album|album\s+completo|official\s+(?:music\s+)?video|official\s+audio|official\s+lyric\s+video|lyric\s+video|lyrics|audio|video|remaster(?:ed)?(?:\s+\d{4})?|hd|hq|4k|1080p|720p|full\s+hd|explicit|deluxe\s+edition|bonus\s+tracks?)\s*[\)\]]""",
        RegexOption.IGNORE_CASE
    )
    private val MULTI_SPACE_REGEX = Regex("""\s{2,}""")
    private val ARTIST_ALBUM_SEPARATORS = listOf(" - ", " – ", " — ")

    fun normalizeRelativePath(rawPath: String): String =
        rawPath
            .replace('\\', '/')
            .split('/')
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != "." && it != ".." }
            .joinToString(separator = "/")

    fun parentPathOf(relativePath: String): String {
        val normalized = normalizeRelativePath(relativePath)
        val lastSlash = normalized.lastIndexOf('/')
        return if (lastSlash <= 0) "" else normalized.substring(0, lastSlash)
    }

    fun leafNameOf(relativePath: String): String {
        val normalized = normalizeRelativePath(relativePath)
        val lastSlash = normalized.lastIndexOf('/')
        return if (lastSlash < 0) normalized else normalized.substring(lastSlash + 1)
    }

    fun joinPath(parentPath: String, childRelativePath: String): String {
        val parent = normalizeRelativePath(parentPath)
        val child = normalizeRelativePath(childRelativePath)
        return when {
            parent.isEmpty() -> child
            child.isEmpty() -> parent
            else -> "$parent/$child"
        }
    }

    fun isSameOrDescendant(path: String, ancestor: String): Boolean {
        val normalizedPath = normalizeRelativePath(path)
        val normalizedAncestor = normalizeRelativePath(ancestor)
        if (normalizedAncestor.isEmpty()) return true
        return normalizedPath.equals(normalizedAncestor, ignoreCase = true) ||
            normalizedPath.startsWith("$normalizedAncestor/", ignoreCase = true)
    }

    fun validateSingleFolderName(rawName: String): AppResult<String, DomainError.InvalidInput> {
        val trimmed = rawName.trim()
        if (trimmed.isEmpty()) {
            return AppResult.Failure(
                DomainError.InvalidInput("Informe um nome para a pasta.")
            )
        }
        if (trimmed == "." || trimmed == "..") {
            return AppResult.Failure(
                DomainError.InvalidInput("Nome de pasta inválido.")
            )
        }
        if (trimmed.startsWith(".")) {
            return AppResult.Failure(
                DomainError.InvalidInput("O nome da pasta não pode começar com ponto (\".\").")
            )
        }
        if (trimmed.any { it.code < 32 }) {
            return AppResult.Failure(
                DomainError.InvalidInput("O nome da pasta contém caracteres de controle inválidos.")
            )
        }
        val invalidFound = trimmed.firstOrNull { it in INVALID_SEGMENT_CHARS }
        if (invalidFound != null) {
            return AppResult.Failure(
                DomainError.InvalidInput(
                    "O nome da pasta não pode conter o caractere \"$invalidFound\"."
                )
            )
        }
        return AppResult.Success(trimmed)
    }

    /**
     * Rewrites [path] if it matches [oldPrefix] or descends from [oldPrefix], replacing that
     * prefix with [newPrefix]. Returns `null` when [oldPrefix] is blank or [path] is unrelated.
     */
    fun rewritePathPrefix(
        path: String,
        oldPrefix: String,
        newPrefix: String
    ): String? {
        val normalizedOld = normalizeRelativePath(oldPrefix)
        if (normalizedOld.isEmpty()) return null

        val normalizedPath = normalizeRelativePath(path)
        val normalizedNew = normalizeRelativePath(newPrefix)

        return when {
            normalizedPath.equals(normalizedOld, ignoreCase = true) -> normalizedNew
            normalizedPath.startsWith("$normalizedOld/", ignoreCase = true) -> {
                val suffix = normalizedPath.substring(normalizedOld.length + 1)
                if (normalizedNew.isEmpty()) suffix else "$normalizedNew/$suffix"
            }
            else -> null
        }
    }

    fun sanitizeFolderSegment(raw: String): String {
        val cleaned = buildString(raw.length) {
            for (ch in raw) {
                if (ch.code >= 32 && ch !in INVALID_SEGMENT_CHARS) {
                    append(ch)
                } else {
                    append(' ')
                }
            }
        }
        return cleaned
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
            .trim('.')
            .trim()
    }

    fun suggestArtistAlbumPath(artist: String?, albumOrTitle: String?): String? {
        val rawArtist = artist?.let(::stripTitleNoise)?.takeIf { it.isNotEmpty() }
        val rawAlbum = albumOrTitle?.let(::stripTitleNoise)?.takeIf { it.isNotEmpty() }

        if (rawArtist != null && rawAlbum != null) {
            val cleanArtist = sanitizeFolderSegment(rawArtist)
            val cleanAlbum = sanitizeFolderSegment(rawAlbum)
            return when {
                cleanArtist.isEmpty() && cleanAlbum.isEmpty() -> null
                cleanArtist.isEmpty() -> cleanAlbum
                cleanAlbum.isEmpty() -> cleanArtist
                cleanArtist.equals(cleanAlbum, ignoreCase = true) -> cleanArtist
                else -> "$cleanArtist/$cleanAlbum"
            }
        }

        val source = rawAlbum ?: rawArtist ?: return null
        for (sep in ARTIST_ALBUM_SEPARATORS) {
            if (source.contains(sep)) {
                val parts = source.split(sep, limit = 2)
                val cleanArtist = sanitizeFolderSegment(parts[0])
                val cleanAlbum = sanitizeFolderSegment(parts[1])
                if (cleanArtist.isNotEmpty() && cleanAlbum.isNotEmpty()) {
                    return if (cleanArtist.equals(cleanAlbum, ignoreCase = true)) {
                        cleanArtist
                    } else {
                        "$cleanArtist/$cleanAlbum"
                    }
                }
            }
        }

        return sanitizeFolderSegment(source).takeIf { it.isNotEmpty() }
    }

    /**
     * Suggests a hierarchical folder path from video metadata.
     * Prefers parsing `Artist - Album/Title` directly from [title] when present, falling back to
     * `uploader / title`.
     */
    fun suggestFromVideoMetadata(title: String?, uploader: String?): String? {
        val cleanedTitle = title?.let(::stripTitleNoise)?.takeIf { it.isNotEmpty() }
        if (cleanedTitle != null && ARTIST_ALBUM_SEPARATORS.any { cleanedTitle.contains(it) }) {
            return suggestArtistAlbumPath(artist = null, albumOrTitle = cleanedTitle)
        }
        return suggestArtistAlbumPath(artist = uploader, albumOrTitle = cleanedTitle)
    }

    private fun stripTitleNoise(raw: String): String =
        raw.replace(NOISE_REGEX, "")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
}
