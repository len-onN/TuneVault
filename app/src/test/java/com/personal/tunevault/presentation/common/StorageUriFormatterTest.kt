package com.personal.tunevault.presentation.common

import org.junit.Assert.assertEquals
import org.junit.Test

class StorageUriFormatterTest {

    @Test
    fun `formats primary external storage tree URI`() {
        val uri = "content://com.android.externalstorage.documents/tree/primary%3AMusic%2FTuneVault"
        assertEquals("Armazenamento interno/Music/TuneVault", StorageUriFormatter.formatReadablePath(uri))
    }

    @Test
    fun `formats accented utf8 folder names`() {
        val uri = "content://com.android.externalstorage.documents/tree/primary%3AM%C3%BAsicas%2F%C3%81lbuns"
        assertEquals("Armazenamento interno/Músicas/Álbuns", StorageUriFormatter.formatReadablePath(uri))
    }

    @Test
    fun `formats sd card volume URI`() {
        val uri = "content://com.android.externalstorage.documents/tree/12AB-34CD%3AAudio"
        assertEquals("Volume 12AB-34CD/Audio", StorageUriFormatter.formatReadablePath(uri))
    }

    @Test
    fun `returns fallback for null or blank URI`() {
        assertEquals("Nenhuma pasta selecionada", StorageUriFormatter.formatReadablePath(null))
        assertEquals("Nenhuma pasta selecionada", StorageUriFormatter.formatReadablePath("  "))
    }
}
