package com.personal.tunevault.data.remote.youtube

import com.personal.tunevault.domain.model.PlaylistInfo
import com.personal.tunevault.domain.model.VideoInfo
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Thread-safe in-memory LRU + TTL cache for complete `yt-dlp` video and playlist metadata
 * inspections (ADR-06 Part B.2). Never stores partial oEmbed previews.
 */
class InspectionMetadataCache(
    private val ttlMs: Long = DEFAULT_TTL_MS,
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private val mutex = Mutex()

    private val videoEntries = object : LinkedHashMap<String, CacheEntry<VideoInfo>>(
        maxEntries,
        0.75f,
        true
    ) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, CacheEntry<VideoInfo>>?
        ): Boolean = size > maxEntries
    }

    private val playlistEntries = object : LinkedHashMap<String, CacheEntry<PlaylistInfo>>(
        maxEntries,
        0.75f,
        true
    ) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, CacheEntry<PlaylistInfo>>?
        ): Boolean = size > maxEntries
    }

    suspend fun getVideo(key: String): VideoInfo? = mutex.withLock {
        val entry = videoEntries[key] ?: return@withLock null
        if (isExpired(entry.cachedAtMs)) {
            videoEntries.remove(key)
            null
        } else {
            entry.value
        }
    }

    suspend fun putVideo(key: String, value: VideoInfo) {
        if (value.isPartialPreview) return
        mutex.withLock {
            videoEntries[key] = CacheEntry(value = value, cachedAtMs = clock())
        }
    }

    suspend fun getPlaylist(key: String): PlaylistInfo? = mutex.withLock {
        val entry = playlistEntries[key] ?: return@withLock null
        if (isExpired(entry.cachedAtMs)) {
            playlistEntries.remove(key)
            null
        } else {
            entry.value
        }
    }

    suspend fun putPlaylist(key: String, value: PlaylistInfo) {
        mutex.withLock {
            playlistEntries[key] = CacheEntry(value = value, cachedAtMs = clock())
        }
    }

    suspend fun clear() = mutex.withLock {
        videoEntries.clear()
        playlistEntries.clear()
    }

    private fun isExpired(cachedAtMs: Long): Boolean = (clock() - cachedAtMs) >= ttlMs

    private data class CacheEntry<T>(
        val value: T,
        val cachedAtMs: Long
    )

    companion object {
        const val DEFAULT_TTL_MS = 10L * 60L * 1_000L
        const val DEFAULT_MAX_ENTRIES = 50
    }
}
