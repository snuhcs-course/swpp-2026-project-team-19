package com.zerotoone.bottlemap.data

import com.zerotoone.bottlemap.network.ApiClient
import com.zerotoone.bottlemap.network.MapBarsResponseDto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Every active bar (spec 3.19); the map pins all of them and filters areas on the device. */
fun interface AllBarsSource {
    suspend fun listBars(): List<MapBar>
}

/**
 * Spec 3.19 has the same response as map-bars, with no location parameters.
 * Share public bar metadata in memory across nearby/map screens. A short TTL
 * lets newly approved/deactivated bars appear without restarting the app.
 * Neither customer coordinates nor a location-derived result is cached here.
 */
class AllBarsRepository(
    private val fetch: suspend () -> MapBarsResponseDto = {
        ApiClient.call { ApiClient.api.getAllBars() }
    },
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
    private val prefetchScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) : AllBarsSource {
    private val mutex = Mutex()
    private var cached: List<MapBar>? = null
    private var loadedAt = 0L

    override suspend fun listBars(): List<MapBar> = mutex.withLock {
        cached?.let { bars ->
            if (clock() - loadedAt < CACHE_TTL_MS) return@withLock bars
        }
        // Store only a completely decoded/validated success, including [].
        // Failed/cancelled requests must remain retryable and release the lock.
        fetch().toMapBars().also {
            cached = it
            loadedAt = clock()
        }
    }

    /**
     * Warm the cache before the map opens (from Home), so its pins appear at once. Runs in the
     * repository's own scope: leaving Home for the map must not cancel it, and the map's own
     * [listBars] waits on the same lock instead of sending a second request. Failures are
     * ignored here; the map shows its own error and retry.
     */
    fun prefetch() {
        prefetchScope.launch { runCatching { listBars() } }
    }

    internal companion object {
        const val CACHE_TTL_MS = 60_000L
    }
}
