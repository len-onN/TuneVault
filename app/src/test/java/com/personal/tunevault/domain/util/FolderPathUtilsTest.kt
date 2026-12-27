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
        assertEquals("Rock/Open Archive/Open Session", FolderPathUtils.normalizeRelativePath("/Rock\\Open Archive//Open Session/"))
        assertEquals("Shows/2026", FolderPathUtils.normalizeRelativePath("Shows/.././2026"))
    }

    @Test
    fun `parentPathOf leafNameOf and joinPath handle root and nested paths`() {
        assertEquals("", FolderPathUtils.parentPathOf(""))
        assertEquals("", FolderPathUtils.parentPathOf("Rock"))
        assertEquals("Rock", FolderPathUtils.parentPathOf("Rock/Open Archive"))
        assertEquals("Rock/Open Archive", FolderPathUtils.parentPathOf("Rock/Open Archive/Open Session"))

        assertEquals("", FolderPathUtils.leafNameOf(""))
        assertEquals("Rock", FolderPathUtils.leafNameOf("Rock"))
        assertEquals("Open Session", FolderPathUtils.leafNameOf("Rock/Open Archive/Open Session"))

        assertEquals("Rock", FolderPathUtils.joinPath("", "Rock"))
        assertEquals("Rock/Open Archive", FolderPathUtils.joinPath("Rock", "Open Archive"))
        assertEquals("Rock/Open Archive/Open Session", FolderPathUtils.joinPath("Rock", "Open Archive/Open Session"))
        assertEquals("Rock", FolderPathUtils.joinPath("Rock", ""))
    }

    @Test
    fun `isSameOrDescendant respects segment boundaries and root`() {
        assertTrue(FolderPathUtils.isSameOrDescendant("Rock", ""))
        assertTrue(FolderPathUtils.isSameOrDescendant("Rock", "rock"))
        assertTrue(FolderPathUtils.isSameOrDescendant("Rock/Open Archive", "Rock"))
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
        val valid = FolderPathUtils.validateSingleFolderName("  Open Archive (1973)  ")
        assertTrue(valid is AppResult.Success)
        assertEquals("Open Archive (1973)", (valid as AppResult.Success).data)
    }

    @Test
    fun `rewritePathPrefix rewrites exact match and descendants without touching similar prefixes`() {
        assertNull(FolderPathUtils.rewritePathPrefix("Rock/Album", "", "Pop"))
        assertNull(FolderPathUtils.rewritePathPrefix("Rockabilly/Album", "Rock", "Classic Rock"))
        assertEquals("Classic Rock", FolderPathUtils.rewritePathPrefix("Rock", "Rock", "Classic Rock"))
        assertEquals(
            "Classic Rock/Open Archive/Field Notes",
            FolderPathUtils.rewritePathPrefix("Rock/Open Archive/Field Notes", "Rock", "Classic Rock")
        )
        // Moving subfolder contents up to root ("")
        assertEquals("", FolderPathUtils.rewritePathPrefix("Rock", "Rock", ""))
        assertEquals("Open Archive", FolderPathUtils.rewritePathPrefix("Rock/Open Archive", "Rock", ""))
        // Moving nested folder contents up to parent
        assertEquals("Rock/Open Session", FolderPathUtils.rewritePathPrefix("Rock/Open Archive/Open Session", "Rock/Open Archive", "Rock"))
    }

    @Test
    fun `suggestArtistAlbumPath and suggestFromVideoMetadata strip noise and sanitize segments`() {
        assertEquals(
            "Open Archive/Open Session Suite",
            FolderPathUtils.suggestArtistAlbumPath("Open Archive", "Open Session Suite (Full Album)")
        )
        assertEquals(
            "Acoustic Commons/IV",
            FolderPathUtils.suggestArtistAlbumPath(null, "Acoustic Commons - IV [Remastered 2014]")
        )
        assertEquals(
            "LO FI/Night Session",
            FolderPathUtils.suggestFromVideoMetadata("LO/FI - Night Session (Official Audio)", "SomeChannel")
        )
        assertEquals(
            "Canal Tech/Podcast #142",
            FolderPathUtils.suggestFromVideoMetadata("Podcast #142 (Official Video)", "Canal Tech")
        )
        assertNull(FolderPathUtils.suggestArtistAlbumPath("   ", "///"))
    }
}
