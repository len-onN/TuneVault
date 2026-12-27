package com.personal.tunevault.data.remote.youtube

/**
 * Thread-safe sticky cache holding the last working fallback `youtube:player_client` override
 * for [DEFAULT_TTL_MS] (30 min) so tracks 2..N in a playlist avoid repeating 5-8s HTTP 403
 * failures on the default client (ADR-06 Part B.4).
 */
class WorkingPlayerClientCache(
    private val ttlMs: Long = DEFAULT_TTL_MS,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private var cachedClients: String? = null
    private var cachedAtMs: Long = Long.MIN_VALUE

    @Synchronized
    fun getValidClient(): String? {
        val current = cachedClients ?: return null
        if ((clock() - cachedAtMs) >= ttlMs) {
            cachedClients = null
            cachedAtMs = Long.MIN_VALUE
            return null
        }
        return current
    }

    @Synchronized
    fun recordSuccess(clientsOverride: String) {
        val normalized = clientsOverride.trim()
        if (normalized.isEmpty()) return
        cachedClients = normalized
        cachedAtMs = clock()
    }

    @Synchronized
    fun clear() {
        cachedClients = null
        cachedAtMs = Long.MIN_VALUE
    }

    companion object {
        const val DEFAULT_TTL_MS = 30L * 60L * 1_000L
    }
}
