package com.personal.tunevault.presentation.library

import com.personal.tunevault.domain.model.MediaItem
import com.personal.tunevault.domain.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryFolderBuilderTest {

    private fun media(id: Long, path: String, type: MediaType = MediaType.AUDIO, isMissing: Boolean = false) =
        MediaItem(
            id = id,
            documentUri = "content://doc/$id",
            relativePath = path,
            fileName = "file_$id.m4a",
            title = "Track $id",
            mediaType = type,
            durationMs = 120_000L,
            fileSizeBytes = 1024L,
            partialHashHex = "hash$id",
            isMissing = isMissing
        )

    @Test
    fun `merges saf folders and media paths synthesizing intermediate parents`() {
        val items = listOf(
            media(1, "", MediaType.AUDIO),
            media(2, "Rock/Open Archive", MediaType.AUDIO),
            media(3, "Rock/Open Archive", MediaType.AUDIO),
            media(4, "Shows/2026", MediaType.VIDEO),
            media(5, "Rock/Acoustic Commons", MediaType.AUDIO, isMissing = true)
        )

        val folders = LibraryFolderBuilder.build(
            mediaItems = items,
            safSubfolders = listOf("Podcasts", "Rock/Anos 90")
        )

        assertEquals(
            listOf("", "Podcasts", "Rock", "Rock/Anos 90", "Rock/Open Archive", "Shows", "Shows/2026"),
            folders.map { it.relativePath }
        )

        val general = folders.first()
        assertEquals("Pasta Geral", general.displayName)
        assertEquals(1, general.directCount)
        assertEquals(4, general.recursiveCount)
        assertTrue(general.hasChildFolders)

        val rock = folders.first { it.relativePath == "Rock" }
        assertEquals(0, rock.depth)
        assertEquals(0, rock.directCount)
        assertEquals(2, rock.recursiveCount)
        assertTrue(rock.hasChildFolders)

        val openArchive = folders.first { it.relativePath == "Rock/Open Archive" }
        assertEquals(1, openArchive.depth)
        assertEquals("Open Archive", openArchive.displayName)
        assertEquals(2, openArchive.directCount)
        assertEquals(2, openArchive.audioCount)
        assertFalse(openArchive.hasChildFolders)

        val podcasts = folders.first { it.relativePath == "Podcasts" }
        assertEquals(0, podcasts.directCount)
        assertFalse(podcasts.hasChildFolders)
    }

    @Test
    fun `filters folders by search query`() {
        val items = listOf(
            media(1, ""),
            media(2, "Rock/Open Archive"),
            media(3, "Jazz/Open Quartet")
        )

        val folders = LibraryFolderBuilder.build(
            mediaItems = items,
            safSubfolders = emptyList(),
            searchQuery = "archive"
        )

        assertEquals(listOf("Rock/Open Archive"), folders.map { it.relativePath })
    }

    @Test
    fun `normalizes backslashes and trims empty segments`() {
        assertEquals("Rock/Anos 90", LibraryFolderBuilder.normalizePath(""" \Rock//Anos 90/ """))
        assertEquals("", LibraryFolderBuilder.normalizePath(" / . / .. "))
    }
}
