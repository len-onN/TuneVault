package com.personal.tunevault.domain.util

import com.personal.tunevault.domain.model.AudioFormat
import com.personal.tunevault.domain.model.AudioQualityTier
import com.personal.tunevault.domain.model.AudioStreamProbe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioQualityClassifierTest {

    @Test
    fun `classifies OPUS psychoacoustic boundaries accurately`() {
        assertEquals(AudioQualityTier.HIGH, AudioQualityClassifier.classify("OPUS", 160))
        assertEquals(AudioQualityTier.HIGH, AudioQualityClassifier.classify("OPUS", 128))
        assertEquals(AudioQualityTier.STANDARD, AudioQualityClassifier.classify("OPUS", 127))
        assertEquals(AudioQualityTier.STANDARD, AudioQualityClassifier.classify("OPUS", 112))
        assertEquals(AudioQualityTier.STANDARD, AudioQualityClassifier.classify("OPUS", 96))
        assertEquals(AudioQualityTier.LOW, AudioQualityClassifier.classify("OPUS", 95))
        assertEquals(AudioQualityTier.LOW, AudioQualityClassifier.classify("OPUS", 64))
    }

    @Test
    fun `classifies AAC MP3 and VORBIS boundaries accurately`() {
        assertEquals(AudioQualityTier.HIGH, AudioQualityClassifier.classify("AAC", 256))
        assertEquals(AudioQualityTier.HIGH, AudioQualityClassifier.classify("AAC", 192))
        assertEquals(AudioQualityTier.STANDARD, AudioQualityClassifier.classify("AAC", 191))
        assertEquals(AudioQualityTier.STANDARD, AudioQualityClassifier.classify("AAC", 128))
        assertEquals(AudioQualityTier.STANDARD, AudioQualityClassifier.classify("AAC", 96))
        assertEquals(AudioQualityTier.LOW, AudioQualityClassifier.classify("AAC", 80))

        assertEquals(AudioQualityTier.HIGH, AudioQualityClassifier.classify("MP3", 245))
        assertEquals(AudioQualityTier.HIGH, AudioQualityClassifier.classify("MP3", 192))
        assertEquals(AudioQualityTier.STANDARD, AudioQualityClassifier.classify("MP3", 128))
        assertEquals(AudioQualityTier.LOW, AudioQualityClassifier.classify("MP3", 64))

        assertEquals(AudioQualityTier.HIGH, AudioQualityClassifier.classify("VORBIS", 192))
        assertEquals(AudioQualityTier.STANDARD, AudioQualityClassifier.classify("VORBIS", 128))
    }

    @Test
    fun `classifies HE-AAC as LOW and lossless codecs as HIGH`() {
        assertEquals(AudioQualityTier.LOW, AudioQualityClassifier.classify("HE-AAC", 48))
        assertEquals(AudioQualityTier.LOW, AudioQualityClassifier.classify("mp4a.40.5", 128))
        assertEquals(AudioQualityTier.LOW, AudioQualityClassifier.classify("mp4a.40.29", null))

        assertEquals(AudioQualityTier.HIGH, AudioQualityClassifier.classify("FLAC", 920))
        assertEquals(AudioQualityTier.HIGH, AudioQualityClassifier.classify("FLAC", null))
        assertEquals(AudioQualityTier.HIGH, AudioQualityClassifier.classify("PCM", null))
        assertEquals(AudioQualityTier.HIGH, AudioQualityClassifier.classify("WAV", 1411))
        assertEquals(AudioQualityTier.HIGH, AudioQualityClassifier.classify("ALAC", 850))
    }

    @Test
    fun `returns UNKNOWN when codec and bitrate are absent or bitrate is missing for lossy codec`() {
        assertEquals(AudioQualityTier.UNKNOWN, AudioQualityClassifier.classify(null, null))
        assertEquals(AudioQualityTier.UNKNOWN, AudioQualityClassifier.classify("", 0))
        assertEquals(AudioQualityTier.UNKNOWN, AudioQualityClassifier.classify("OPUS", null))
        assertEquals(AudioQualityTier.UNKNOWN, AudioQualityClassifier.classify("AAC", null))
        assertEquals(AudioQualityTier.UNKNOWN, AudioQualityClassifier.classify("UNKNOWN", null))
        assertNull(AudioQualityClassifier.normalizeCodec("UNKNOWN"))
        assertNull(AudioQualityClassifier.formatBadge("UNKNOWN", null))
        assertNull(AudioQualityClassifier.formatDetailedLabel("UNKNOWN", null))
    }

    @Test
    fun `detects degraded YouTube format IDs without false positives`() {
        assertTrue(AudioQualityClassifier.isDegradedSourceFormatId("139"))
        assertTrue(AudioQualityClassifier.isDegradedSourceFormatId("139-drc"))
        assertTrue(AudioQualityClassifier.isDegradedSourceFormatId("233"))
        assertTrue(AudioQualityClassifier.isDegradedSourceFormatId("233-0"))
        assertTrue(AudioQualityClassifier.isDegradedSourceFormatId("18"))
        assertTrue(AudioQualityClassifier.isDegradedSourceFormatId("137+139"))
        assertTrue(AudioQualityClassifier.isDegradedSourceFormatId("251-drc"))
        assertTrue(AudioQualityClassifier.isDegradedSourceFormatId("248+140-drc"))

        assertFalse(AudioQualityClassifier.isDegradedSourceFormatId("251"))
        assertFalse(AudioQualityClassifier.isDegradedSourceFormatId("140"))
        assertFalse(AudioQualityClassifier.isDegradedSourceFormatId("234"))
        assertFalse(AudioQualityClassifier.isDegradedSourceFormatId("137+140"))
        assertFalse(AudioQualityClassifier.isDegradedSourceFormatId("180"))
        assertFalse(AudioQualityClassifier.isDegradedSourceFormatId("2139"))
        assertFalse(AudioQualityClassifier.isDegradedSourceFormatId(null))

        assertTrue(
            AudioQualityClassifier.isDegradedDownload(
                AudioStreamProbe(audioCodec = "OPUS", audioBitrateKbps = 156, sourceFormatId = "251-drc")
            )
        )
        assertFalse(
            AudioQualityClassifier.isDegradedDownload(
                AudioStreamProbe(audioCodec = "OPUS", audioBitrateKbps = 156, sourceFormatId = "251")
            )
        )
    }

    @Test
    fun `formats compact badges and detailed labels according to ADR-07`() {
        assertEquals("OPUS 156k", AudioQualityClassifier.formatBadge("opus", 156))
        assertEquals("AAC 128k", AudioQualityClassifier.formatBadge("mp4a.40.2", 128))
        assertEquals("FLAC 920k", AudioQualityClassifier.formatBadge("FLAC", 920))
        assertEquals("⚠️ HE-AAC 48k", AudioQualityClassifier.formatBadge("HE-AAC", 48))
        assertEquals("⚠️ AAC 64k", AudioQualityClassifier.formatBadge("AAC", 64))
        assertNull(AudioQualityClassifier.formatBadge(null, null))

        assertEquals("OPUS • 156 kbps", AudioQualityClassifier.formatDetailedLabel("OPUS", 156))
        assertEquals(
            "⚠️ Qualidade baixa • HE-AAC • 48 kbps",
            AudioQualityClassifier.formatDetailedLabel("HE-AAC", 48)
        )
    }

    @Test
    fun `AudioFormat explicitFormats excludes AUTO to prevent duplicate lossless chip`() {
        assertEquals(listOf(AudioFormat.OPUS, AudioFormat.M4A, AudioFormat.MP3), AudioFormat.explicitFormats)
        assertFalse(AudioFormat.AUTO.isExplicitTargetContainer)
        assertEquals("Melhor Nativo", AudioFormat.AUTO.label)
    }
}
