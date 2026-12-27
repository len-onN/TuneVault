package com.personal.tunevault.data.media.ffmpeg

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ImageFormatSnifferTest {

    private lateinit var tempDir: File

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("tunevault_sniffer_test").toFile()
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun `detects JPEG PNG and WebP strictly from magic bytes`() {
        val jpegBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00, 0x10)
        val pngBytes = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00, 0x00, 0x0D
        )
        val webpBytes = byteArrayOf(
            0x52, 0x49, 0x46, 0x46, // RIFF
            0x24, 0x00, 0x00, 0x00, // size
            0x57, 0x45, 0x42, 0x50, // WEBP
            0x56, 0x50, 0x38, 0x20
        )

        assertEquals("jpg", ImageFormatSniffer.detectExtension(jpegBytes, "https://img/thumb.webp"))
        assertEquals("png", ImageFormatSniffer.detectExtension(pngBytes, "https://img/thumb.jpg"))
        assertEquals("webp", ImageFormatSniffer.detectExtension(webpBytes, "https://img/cover.jpg"))
        assertTrue(ImageFormatSniffer.isStreamCopySafeImage("jpg"))
        assertTrue(ImageFormatSniffer.isStreamCopySafeImage("png"))
        assertFalse(ImageFormatSniffer.isStreamCopySafeImage("webp"))
    }

    @Test
    fun `detects WebP payload on disk even when file is misnamed cover jpg`() {
        val fakeJpgWithWebpBytes = File(tempDir, "cover.jpg").apply {
            writeBytes(
                byteArrayOf(
                    0x52, 0x49, 0x46, 0x46,
                    0x10, 0x00, 0x00, 0x00,
                    0x57, 0x45, 0x42, 0x50
                )
            )
        }

        assertEquals("webp", ImageFormatSniffer.detectExtension(fakeJpgWithWebpBytes))
        assertEquals("webp", ImageFormatSniffer.detectExtensionForPath(fakeJpgWithWebpBytes.absolutePath))
    }

    @Test
    fun `handles empty short or unrecognized bytes with safe path fallback`() {
        assertEquals("jpg", ImageFormatSniffer.detectExtension(ByteArray(0)))
        assertEquals("png", ImageFormatSniffer.detectExtension(byteArrayOf(0x01, 0x02), "https://cdn/art.png?w=500"))
        assertEquals("jpg", ImageFormatSniffer.detectExtension(byteArrayOf(0x00, 0x11, 0x22, 0x33), "https://cdn/noext"))
        assertEquals("webp", ImageFormatSniffer.detectExtensionForPath("/nonexistent/cover.webp"))
        assertEquals("jpg", ImageFormatSniffer.detectExtensionForPath("/nonexistent/cover.jpeg"))
    }
}
