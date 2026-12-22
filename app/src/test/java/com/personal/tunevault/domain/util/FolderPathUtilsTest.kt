package com.personal.tunevault.domain.util

import com.personal.tunevault.core.common.AppResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderPathUtilsTest {

    @Test
    fun `normalizeRelativePath cleans slashes spaces dots and traversal segments`() {
        assertEquals("", FolderPathUtils.normalizeRelativePath(""))
        assertEquals("", FolderPathUtils.normalizeRelativePath(" / \\ . / .. / "))
        assertEquals("Rock/Pink Floyd/Dark Side", FolderPathUtils.normalizeRelativePath("/Rock\\Pink Floyd//Dark Side/"))
        assertEquals("Shows/2026", FolderPathUtils.normalizeRelativePath("Shows/.././2026"))
    }

    @Test
    fun `parentPathOf leafNameOf and joinPath handle root and nested paths`() {
        assertEquals("", FolderPathUtils.parentPathOf(""))
        assertEquals("", FolderPathUtils.parentPathOf("Rock"))
        assertEquals("Rock", FolderPathUtils.parentPathOf("Rock/Pink Floyd"))
        assertEquals("Rock/Pink Floyd", FolderPathUtils.parentPathOf("Rock/Pink Floyd/Dark Side"))

        assertEquals("", FolderPathUtils.leafNameOf(""))
        assertEquals("Rock", FolderPathUtils.leafNameOf("Rock"))
        assertEquals("Dark Side", FolderPathUtils.leafNameOf("Rock/Pink Floyd/Dark Side"))

        assertEquals("Rock", FolderPathUtils.joinPath("", "Rock"))
        assertEquals("Rock/Pink Floyd", FolderPathUtils.joinPath("Rock", "Pink Floyd"))
        assertEquals("Rock/Pink Floyd/Dark Side", FolderPathUtils.joinPath("Rock", "Pink Floyd/Dark Side"))
        assertEquals("Rock", FolderPathUtils.joinPath("Rock", ""))
    }

    @Test
    fun `isSameOrDescendant respects segment boundaries and root`() {
        assertTrue(FolderPathUtils.isSameOrDescendant("Rock", ""))
        assertTrue(FolderPathUtils.isSameOrDescendant("Rock", "rock"))
        assertTrue(FolderPathUtils.isSameOrDescendant("Rock/Pink Floyd", "Rock"))
        assertFalse(FolderPathUtils.isSameOrDescendant("Rockabilly", "Rock"))
        assertFalse(FolderPathUtils.isSameOrDescendant("Jazz", "Rock"))
    }

    @Test
    fun `validateSingleFolderName rejects blank dots hidden and invalid characters`() {
        assertTrue(FolderPathUtils.validateSingleFolderName("") is AppResult.Failure)
        assertTrue(FolderPathUtils.validateSingleFolderName("   ") is AppResult.Failure)
        assertTrue(FolderPathUtils.validateSingleFolderName(".") is AppResult.Failure)
        assertTrue(FolderPathUtils.validateSingleFolderName("..") is AppResult.Failure)
        assertTrue(FolderPathUtils.validateSingleFolderName(".hidden") is AppResult.Failure)
        for (invalid in listOf("A/B", "A\\B", "A:B", "A*B", "A?B", "A\"B", "A<B", "A>B", "A|B", "A\nB")) {
            assertTrue("Should reject $invalid", FolderPathUtils.validateSingleFolderName(invalid) is AppResult.Failure)
        }
        val valid = FolderPathUtils.validateSingleFolderName("  Pink Floyd (1973)  ")
        assertTrue(valid is AppResult.Success)
        assertEquals("Pink Floyd (1973)", (valid as AppResult.Success).data)
    }

    @Test
    fun `rewritePathPrefix rewrites exact match and descendants without touching similar prefixes`() {
        assertNull(FolderPathUtils.rewritePathPrefix("Rock/Album", "", "Pop"))
        assertNull(FolderPathUtils.rewritePathPrefix("Rockabilly/Album", "Rock", "Classic Rock"))
        assertEquals("Classic Rock", FolderPathUtils.rewritePathPrefix("Rock", "Rock", "Classic Rock"))
        assertEquals(
            "Classic Rock/Pink Floyd/Animals",
            FolderPathUtils.rewritePathPrefix("Rock/Pink Floyd/Animals", "Rock", "Classic Rock")
        )
        // Moving subfolder contents up to root ("")
        assertEquals("", FolderPathUtils.rewritePathPrefix("Rock", "Rock", ""))
        assertEquals("Pink Floyd", FolderPathUtils.rewritePathPrefix("Rock/Pink Floyd", "Rock", ""))
        // Moving nested folder contents up to parent
        assertEquals("Rock/Dark Side", FolderPathUtils.rewritePathPrefix("Rock/Pink Floyd/Dark Side", "Rock/Pink Floyd", "Rock"))
    }

    @Test
    fun `suggestArtistAlbumPath and suggestFromVideoMetadata strip noise and sanitize segments`() {
        assertEquals(
            "Pink Floyd/Dark Side of the Moon",
            FolderPathUtils.suggestArtistAlbumPath("Pink Floyd", "Dark Side of the Moon (Full Album)")
        )
        assertEquals(
            "Led Zeppelin/IV",
            FolderPathUtils.suggestArtistAlbumPath(null, "Led Zeppelin - IV [Remastered 2014]")
        )
        assertEquals(
            "AC DC/Back in Black",
            FolderPathUtils.suggestFromVideoMetadata("AC/DC - Back in Black (Official Audio)", "SomeChannel")
        )
        assertEquals(
            "Canal Tech/Podcast #142",
            FolderPathUtils.suggestFromVideoMetadata("Podcast #142 (Official Video)", "Canal Tech")
        )
        assertNull(FolderPathUtils.suggestArtistAlbumPath("   ", "///"))
    }
}
