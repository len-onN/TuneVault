package com.personal.tunevault.presentation.library

import com.personal.tunevault.domain.model.MediaItem
import com.personal.tunevault.domain.model.MediaType

/**
 * Builds a sorted, hierarchical list of [LibraryFolderSummary] nodes by merging indexed media
 * paths and real SAF subfolders (including synthesized intermediate parent folders).
 */
object LibraryFolderBuilder {

    const val GENERAL_FOLDER_DISPLAY_NAME = "Pasta Geral"

    fun normalizePath(raw: String): String =
        raw
            .replace('\\', '/')
            .split('/')
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != "." && it != ".." }
            .joinToString(separator = "/")

    fun build(
        mediaItems: List<MediaItem>,
        safSubfolders: List<String>,
        searchQuery: String = ""
    ): List<LibraryFolderSummary> {
        val allPaths = sortedSetOf(String.CASE_INSENSITIVE_ORDER)

        fun registerPathAndAncestors(rawPath: String) {
            val normalized = normalizePath(rawPath)
            if (normalized.isEmpty()) return
            val parts = normalized.split('/')
            var accumulated = ""
            for (part in parts) {
                accumulated = if (accumulated.isEmpty()) part else "$accumulated/$part"
                allPaths.add(accumulated)
            }
        }

        safSubfolders.forEach(::registerPathAndAncestors)
        mediaItems.forEach { item ->
            if (!item.isMissing) {
                registerPathAndAncestors(item.relativePath)
            }
        }

        val activeItems = mediaItems.filterNot { it.isMissing }
        val normalizedItemPaths = activeItems.map { item ->
            normalizePath(item.relativePath) to item.mediaType
        }

        val result = mutableListOf<LibraryFolderSummary>()
        val trimmedQuery = searchQuery.trim()

        val generalDirect = normalizedItemPaths.filter { (path, _) -> path.isEmpty() }
        val generalSummary = LibraryFolderSummary(
            relativePath = "",
            displayName = GENERAL_FOLDER_DISPLAY_NAME,
            depth = 0,
            directCount = generalDirect.size,
            recursiveCount = normalizedItemPaths.size,
            audioCount = generalDirect.count { it.second == MediaType.AUDIO },
            videoCount = generalDirect.count { it.second == MediaType.VIDEO },
            hasChildFolders = allPaths.isNotEmpty()
        )
        if (trimmedQuery.isEmpty() || GENERAL_FOLDER_DISPLAY_NAME.contains(trimmedQuery, ignoreCase = true)) {
            result += generalSummary
        }

        val orderedPaths = allPaths.sortedWith { a, b ->
            val partsA = a.split('/')
            val partsB = b.split('/')
            val minSize = minOf(partsA.size, partsB.size)
            for (i in 0 until minSize) {
                val cmp = partsA[i].compareTo(partsB[i], ignoreCase = true)
                if (cmp != 0) return@sortedWith cmp
            }
            partsA.size.compareTo(partsB.size)
        }

        for (path in orderedPaths) {
            val childPrefix = "$path/"
            val displayName = path.substringAfterLast('/')
            if (trimmedQuery.isNotEmpty() &&
                !path.contains(trimmedQuery, ignoreCase = true) &&
                !displayName.contains(trimmedQuery, ignoreCase = true)
            ) {
                continue
            }

            val directItems = normalizedItemPaths.filter { (itemPath, _) -> itemPath == path }
            val recursiveItems = normalizedItemPaths.filter { (itemPath, _) ->
                itemPath == path || itemPath.startsWith(childPrefix)
            }
            val hasChildren = allPaths.any { candidate -> candidate.startsWith(childPrefix) }
            val depth = path.count { it == '/' }

            result += LibraryFolderSummary(
                relativePath = path,
                displayName = displayName,
                depth = depth,
                directCount = directItems.size,
                recursiveCount = recursiveItems.size,
                audioCount = directItems.count { it.second == MediaType.AUDIO },
                videoCount = directItems.count { it.second == MediaType.VIDEO },
                hasChildFolders = hasChildren
            )
        }

        return result
    }
}
