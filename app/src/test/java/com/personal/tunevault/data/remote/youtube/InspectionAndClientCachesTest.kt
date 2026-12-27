package com.personal.tunevault.data.remote.youtube

import com.personal.tunevault.domain.model.VideoInfo
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InspectionAndClientCachesTest {

    @Test
    fun `InspectionMetadataCache ignores partial previews enforces LRU max 50 and expires after TTL`() = runTest {
        var nowMs = 10_000L
        val cache = InspectionMetadataCache(
            ttlMs = InspectionMetadataCache.DEFAULT_TTL_MS,
            maxEntries = InspectionMetadataCache.DEFAULT_MAX_ENTRIES,
            clock = { nowMs }
        )

        val partial = VideoInfo(
            youtubeId = "part0000001",
            canonicalUrl = "https://www.youtube.com/watch?v=part0000001",
            title = "Partial Only",
            durationMs = 0L,
            isPartialPreview = true
        )
        cache.putVideo(partial.canonicalUrl, partial)
        assertNull("Partial previews must never be stored in InspectionMetadataCache", cache.getVideo(partial.canonicalUrl))

        for (i in 1..51) {
            val id = "vid${i.toString().padStart(8, '0')}"
            cache.putVideo(
                id,
                VideoInfo(
                    youtubeId = id,
                    canonicalUrl = "https://www.youtube.com/watch?v=$id",
                    title = "Video $i",
                    durationMs = 60_000L,
                    isPartialPreview = false
                )
            )
        }

        // Entry 1 was evicted when entry 51 was inserted (LRU capacity = 50).
        assertNull(cache.getVideo("vid00000001"))
        assertEquals("Video 2", cache.getVideo("vid00000002")?.title)
        assertEquals("Video 51", cache.getVideo("vid00000051")?.title)

        // Advance past 10 minutes TTL -> entries expire.
        nowMs += InspectionMetadataCache.DEFAULT_TTL_MS
        assertNull(cache.getVideo("vid00000051"))
    }

    @Test
    fun `WorkingPlayerClientCache preserves client for 30 minutes and clears on expiry or manual clear`() {
        var nowMs = 1_000L
        val cache = WorkingPlayerClientCache(
            ttlMs = WorkingPlayerClientCache.DEFAULT_TTL_MS,
            clock = { nowMs }
        )

        assertNull(cache.getValidClient())
        cache.recordSuccess("android_vr,web_safari,web_embedded")
        assertEquals("android_vr,web_safari,web_embedded", cache.getValidClient())

        nowMs += 29L * 60L * 1_000L
        assertEquals("android_vr,web_safari,web_embedded", cache.getValidClient())

        nowMs += 60L * 1_000L
        assertNull("Sticky client must expire after 30 minutes", cache.getValidClient())

        cache.recordSuccess("web_safari,mweb,tv")
        cache.clear()
        assertNull(cache.getValidClient())
    }
}
