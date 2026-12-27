package com.personal.tunevault.domain.util

import com.personal.tunevault.domain.model.AudioTrackRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioLanguageFormatterTest {

    @Test
    fun `normalizeLanguageCode cleans casing separators and rejects undefined sentinels`() {
        assertEquals("pt-BR", AudioLanguageFormatter.normalizeLanguageCode("PT_br"))
        assertEquals("en-US", AudioLanguageFormatter.normalizeLanguageCode("  EN-us  "))
        assertEquals("zh-Hans", AudioLanguageFormatter.normalizeLanguageCode("zh_HANS"))
        assertEquals("es-419", AudioLanguageFormatter.normalizeLanguageCode("ES_419"))
        assertEquals("por", AudioLanguageFormatter.normalizeLanguageCode("POR"))

        assertNull(AudioLanguageFormatter.normalizeLanguageCode(null))
        assertNull(AudioLanguageFormatter.normalizeLanguageCode("   "))
        assertNull(AudioLanguageFormatter.normalizeLanguageCode("und"))
        assertNull(AudioLanguageFormatter.normalizeLanguageCode("UND"))
        assertNull(AudioLanguageFormatter.normalizeLanguageCode("none"))
        assertNull(AudioLanguageFormatter.normalizeLanguageCode("unknown"))
        assertNull(AudioLanguageFormatter.normalizeLanguageCode("null"))
        assertNull(AudioLanguageFormatter.normalizeLanguageCode("mul"))
        assertNull(AudioLanguageFormatter.normalizeLanguageCode("zxx"))
    }

    @Test
    fun `translates BCP-47 and ISO-639-2 B and T codes deterministically to Portuguese`() {
        assertEquals("Português (Brasil)", AudioLanguageFormatter.formatLanguageDisplayName("pt-BR"))
        assertEquals("Português (BR)", AudioLanguageFormatter.formatLanguageShortName("pt-BR"))
        assertEquals("PT-BR", AudioLanguageFormatter.formatLanguageBadge("pt-BR"))

        assertEquals("Português (Portugal)", AudioLanguageFormatter.formatLanguageDisplayName("pt-PT"))
        assertEquals("Inglês (EUA)", AudioLanguageFormatter.formatLanguageDisplayName("en-US"))
        assertEquals("Inglês (Reino Unido)", AudioLanguageFormatter.formatLanguageDisplayName("en-GB"))
        assertEquals("Espanhol (América Latina)", AudioLanguageFormatter.formatLanguageDisplayName("es-419"))
        assertEquals("ES-LA", AudioLanguageFormatter.formatLanguageBadge("es-419"))
        assertEquals("Chinês (Simplificado)", AudioLanguageFormatter.formatLanguageDisplayName("zh-Hans"))
        assertEquals("ZH-CN", AudioLanguageFormatter.formatLanguageBadge("zh-Hans"))
        assertEquals("Chinês (Tradicional)", AudioLanguageFormatter.formatLanguageDisplayName("zh-Hant"))

        // ISO-639-2/T & ISO-639-2/B 3-letter codes from MP4/MKV containers
        assertEquals("Português", AudioLanguageFormatter.formatLanguageDisplayName("por"))
        assertEquals("PT", AudioLanguageFormatter.formatLanguageBadge("por"))
        assertEquals("Inglês", AudioLanguageFormatter.formatLanguageDisplayName("eng"))
        assertEquals("EN", AudioLanguageFormatter.formatLanguageBadge("eng"))
        assertEquals("Espanhol", AudioLanguageFormatter.formatLanguageDisplayName("spa"))
        assertEquals("Alemão", AudioLanguageFormatter.formatLanguageDisplayName("ger"))
        assertEquals("Alemão", AudioLanguageFormatter.formatLanguageDisplayName("deu"))
        assertEquals("DE", AudioLanguageFormatter.formatLanguageBadge("ger"))
        assertEquals("Francês", AudioLanguageFormatter.formatLanguageDisplayName("fre"))
        assertEquals("Francês", AudioLanguageFormatter.formatLanguageDisplayName("fra"))
        assertEquals("Japonês", AudioLanguageFormatter.formatLanguageDisplayName("jpn"))
        assertEquals("JA", AudioLanguageFormatter.formatLanguageBadge("jpn"))

        // Rare unknown language codes fall back to uppercased normalized code
        assertEquals("FI", AudioLanguageFormatter.formatLanguageDisplayName("fi"))
        assertEquals("CS", AudioLanguageFormatter.formatLanguageDisplayName("cs"))
        assertEquals("FI", AudioLanguageFormatter.formatLanguageBadge("fi"))
    }

    @Test
    fun `selectionKey grammar and CSV round-trip preserve role and normalized language`() {
        val keys = listOf(
            AudioLanguageFormatter.buildSelectionKey(AudioTrackRole.ORIGINAL, "EN_us"),
            AudioLanguageFormatter.buildSelectionKey(AudioTrackRole.ORIGINAL, null),
            AudioLanguageFormatter.buildSelectionKey(AudioTrackRole.DUBBED, "pt_BR"),
            AudioLanguageFormatter.buildSelectionKey(AudioTrackRole.AUTO_DUBBED, "es"),
            AudioLanguageFormatter.buildSelectionKey(AudioTrackRole.DESCRIPTIVE, "en-US"),
            AudioLanguageFormatter.buildSelectionKey(AudioTrackRole.DESCRIPTIVE, null)
        )
        assertEquals(
            listOf("orig:en-US", "orig", "dub:pt-BR", "autodub:es", "desc:en-US", "desc"),
            keys
        )

        val csv = AudioLanguageFormatter.encodeTrackKeysCsv(keys + "dub:pt-BR" + "   ")
        assertEquals("orig:en-US,orig,dub:pt-BR,autodub:es,desc:en-US,desc", csv)
        assertEquals(keys, AudioLanguageFormatter.decodeTrackKeysCsv(csv))
        assertNull(AudioLanguageFormatter.encodeTrackKeysCsv(listOf(" ", "")))
        assertEquals(emptyList<String>(), AudioLanguageFormatter.decodeTrackKeysCsv(null))

        val parsedOrig = AudioLanguageFormatter.parseSelectionKey("orig:en-US")!!
        assertEquals(AudioTrackRole.ORIGINAL, parsedOrig.role)
        assertEquals("en-US", parsedOrig.languageCode)
        assertEquals("en", parsedOrig.baseLanguage)

        val parsedNoLang = AudioLanguageFormatter.parseSelectionKey("orig")!!
        assertEquals(AudioTrackRole.ORIGINAL, parsedNoLang.role)
        assertNull(parsedNoLang.languageCode)
        assertNull(parsedNoLang.baseLanguage)

        val parsedAuto = AudioLanguageFormatter.parseSelectionKey("autodub:pt-BR")!!
        assertEquals(AudioTrackRole.AUTO_DUBBED, parsedAuto.role)
        assertEquals("pt-BR", parsedAuto.languageCode)
        assertEquals("pt", parsedAuto.baseLanguage)
    }

    @Test
    fun `formatPlaybackTracks strips SoundHandler labels and disambiguates duplicate languages`() {
        val formatted = AudioLanguageFormatter.formatPlaybackTracks(
            listOf(
                RawPlaybackAudioTrackInput(
                    id = "g0_t0",
                    rawLanguage = "eng",
                    rawLabel = "SoundHandler",
                    codec = "AAC",
                    channelCount = 2,
                    bitrateKbps = 128,
                    isSelected = true,
                    isDefault = true
                ),
                RawPlaybackAudioTrackInput(
                    id = "g1_t0",
                    rawLanguage = "eng",
                    rawLabel = "ISO Media file produced by Google Inc.",
                    codec = "AAC",
                    channelCount = 2,
                    bitrateKbps = 128,
                    isSelected = false,
                    isDefault = false
                ),
                RawPlaybackAudioTrackInput(
                    id = "g2_t0",
                    rawLanguage = "por",
                    rawLabel = "SoundHandler",
                    codec = "AAC",
                    channelCount = 2,
                    bitrateKbps = 128,
                    isSelected = false,
                    isDefault = false
                ),
                RawPlaybackAudioTrackInput(
                    id = "g3_t0",
                    rawLanguage = "en-US",
                    rawLabel = "Commentary",
                    codec = "OPUS",
                    channelCount = 2,
                    bitrateKbps = 160,
                    isSelected = false,
                    isDefault = false
                ),
                RawPlaybackAudioTrackInput(
                    id = "g4_t0",
                    rawLanguage = "und",
                    rawLabel = "AudioHandler",
                    codec = "AAC",
                    channelCount = 2,
                    bitrateKbps = 128,
                    isSelected = false,
                    isDefault = false
                )
            )
        )

        assertEquals(5, formatted.size)
        // Duplicate "Inglês" tracks disambiguated deterministically without leaking "SoundHandler" or "ISO Media..."
        assertEquals("Inglês (Padrão)", formatted[0].label)
        assertEquals("EN", formatted[0].shortBadge)
        assertTrue(formatted[0].isSelected)
        assertFalse(formatted[0].label.contains("SoundHandler", ignoreCase = true))

        assertEquals("Inglês (Faixa 2)", formatted[1].label)
        assertEquals("EN", formatted[1].shortBadge)
        assertFalse(formatted[1].label.contains("ISO Media", ignoreCase = true))

        // Unique Portuguese track keeps clean label
        assertEquals("Português", formatted[2].label)
        assertEquals("PT", formatted[2].shortBadge)

        // Meaningful non-technical label is preserved
        assertEquals("Inglês (EUA) (Commentary)", formatted[3].label)
        assertEquals("EN-US", formatted[3].shortBadge)

        // Undefined language with technical handler falls back to track index
        assertEquals("Faixa 5", formatted[4].label)
        assertEquals("ÁUDIO 5", formatted[4].shortBadge)
    }
}
