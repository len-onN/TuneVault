package com.personal.tunevault.data.local.db.mapper

import com.personal.tunevault.domain.model.SliceSegment
import kotlinx.serialization.SerializationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SliceSegmentsSerializerTest {

    private val serializer = SliceSegmentsSerializer()

    @Test
    fun `encode and decode preserves order and special characters`() {
        val segments = listOf(
            SliceSegment(
                id = "seg_1",
                trackNumber = 1,
                title = "Abertura \"Ao Vivo\" — São Paulo (Parte 1/2)",
                startMs = 0L,
                endMs = 183_450L
            ),
            SliceSegment(
                id = "seg_2",
                trackNumber = 2,
                title = "Interlúdio & Eco ♫",
                startMs = 184_000L,
                endMs = 420_900L
            )
        )

        val encoded = serializer.encode(segments)
        val decoded = serializer.decode(encoded)

        assertEquals(segments, decoded)
    }

    @Test
    fun `empty list encodes to empty JSON array and decodes back cleanly`() {
        val encoded = serializer.encode(emptyList())

        assertEquals("[]", encoded)
        assertTrue(serializer.decode(encoded).isEmpty())
    }

    @Test
    fun `blank json decodes to empty list`() {
        assertTrue(serializer.decode("").isEmpty())
        assertTrue(serializer.decode("   ").isEmpty())
    }

    @Test
    fun `decode ignores unknown keys for forward compatibility`() {
        val payload = """
            [
              {
                "id": "seg_1",
                "trackNumber": 1,
                "title": "Intro",
                "startMs": 0,
                "endMs": 60000,
                "futureField": "ignored"
              }
            ]
        """.trimIndent()

        val decoded = serializer.decode(payload)

        assertEquals(
            listOf(SliceSegment(id = "seg_1", trackNumber = 1, title = "Intro", startMs = 0L, endMs = 60_000L)),
            decoded
        )
    }

    @Test
    fun `encode and decode preserves referenceDurationMs and isDurationEstimated`() {
        val segments = listOf(
            SliceSegment(
                id = "seg_1",
                trackNumber = 1,
                title = "Opening Theme",
                startMs = 0L,
                endMs = 60_000L,
                referenceDurationMs = 65_000L,
                isDurationEstimated = false
            ),
            SliceSegment(
                id = "seg_2",
                trackNumber = 2,
                title = "Closing Theme",
                startMs = 60_000L,
                endMs = 180_000L,
                referenceDurationMs = 124_000L,
                isDurationEstimated = true
            )
        )

        val encoded = serializer.encode(segments)
        val decoded = serializer.decode(encoded)

        assertEquals(segments, decoded)
    }

    @Test
    fun `decode legacy segments json without referenceDurationMs defaults cleanly`() {
        val legacyJson = """
            [
              {
                "id": "legacy_1",
                "trackNumber": 1,
                "title": "Legacy Track",
                "startMs": 1000,
                "endMs": 61000
              }
            ]
        """.trimIndent()

        val decoded = serializer.decode(legacyJson)

        assertEquals(1, decoded.size)
        assertEquals(null, decoded[0].referenceDurationMs)
        assertEquals(false, decoded[0].isDurationEstimated)
    }

    @Test(expected = SerializationException::class)
    fun `malformed json throws SerializationException`() {
        serializer.decode("{not-valid-json")
    }

    @Test(expected = IllegalArgumentException::class)
    fun `invalid segment interval throws IllegalArgumentException`() {
        val invalid = """[{"id":"bad","trackNumber":1,"title":"Bad","startMs":5000,"endMs":4000}]"""
        serializer.decode(invalid)
    }
}
