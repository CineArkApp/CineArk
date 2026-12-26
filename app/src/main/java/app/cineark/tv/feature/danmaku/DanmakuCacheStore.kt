package app.cineark.tv.feature.danmaku

import app.cineark.tv.core.data.cache.BoundedLruMap
import app.cineark.tv.core.data.cache.CachePolicy
import app.cineark.tv.core.data.cache.CoalescingTtlCache
import app.cineark.tv.core.data.cache.DiskLruFileCache
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

@Serializable
internal data class CachedDanmakuPayload(
    val items: List<Danmaku>,
    val animeId: String = "",
    val matchedTitle: String? = null,
    val matchedEpisodeTitle: String? = null,
    val sourceLabel: String? = null,
)

internal data class OnlineFetchResult(
    val items: List<Danmaku>,
    val hadTransientFailure: Boolean = false,
    val hadAuthFailure: Boolean = false,
    val statusMessage: String? = null,
    val animeId: String = "",
    val matchedTitle: String? = null,
    val matchedEpisodeTitle: String? = null,
    val sourceLabel: String? = null,
)

internal class DanmakuCacheStore(
    private val diskCache: DiskLruFileCache? = null,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val onlineNegativeCache = BoundedLruMap<String, Long>(ONLINE_NEGATIVE_CACHE_MAX_ENTRIES)
    private val onlineInFlight = CoalescingTtlCache.inFlightOnly<OnlineFetchResult>()
    private val cacheLock = Any()

    fun clearMemoryCache() {
        synchronized(cacheLock) {
            onlineInFlight.clear()
            onlineNegativeCache.clear()
        }
    }

    suspend fun getOrLoad(
        onlineKey: String,
        forceRefresh: Boolean,
        releaseYear: Int?,
        loader: suspend () -> Pair<OnlineFetchResult, Boolean>,
    ): OnlineFetchResult = onlineInFlight.getOrLoad(onlineKey, forceRefresh = forceRefresh) { isStale ->
        if (forceRefresh) {
            onlineNegativeCache.remove(onlineKey)
        } else {
            if (isNegativeCached(onlineKey)) return@getOrLoad OnlineFetchResult(emptyList())
            readOnlineCache(onlineKey)?.let { return@getOrLoad it }
        }
        val (result, anyTransientFailure) = loader()
        if (result.items.isNotEmpty()) {
            if (!isStale()) {
                val ttlMs = if (CachePolicy.isRecentOrOngoing(releaseYear, nowMs = clockMs())) {
                    CachePolicy.DANMAKU_RECENT_TTL_MS
                } else {
                    CachePolicy.DANMAKU_OLD_TTL_MS
                }
                val gzBytes = if (!anyTransientFailure && diskCache != null) encodeOnlineCacheBytes(result) else null
                synchronized(cacheLock) {
                    if (!isStale()) {
                        onlineNegativeCache.remove(onlineKey)
                        if (gzBytes != null) {
                            runCatching { diskCache?.put(onlineKey, gzBytes, ttlMs) }
                        }
                    }
                }
            }
        } else if (!anyTransientFailure && !isStale()) {
            synchronized(cacheLock) {
                if (!isStale()) {
                    diskCache?.remove(onlineKey)
                    onlineNegativeCache[onlineKey] = clockMs()
                }
            }
        }
        result
    }

    private fun isNegativeCached(key: String): Boolean {
        val storedAt = onlineNegativeCache[key] ?: return false
        val age = clockMs() - storedAt
        return if (age in 0L until ONLINE_NEGATIVE_CACHE_TTL_MS) {
            true
        } else {
            onlineNegativeCache.remove(key)
            false
        }
    }

    private fun readOnlineCache(key: String): OnlineFetchResult? {
        val gzBytes = diskCache?.get(key) ?: return null
        return runCatching {
            val raw = GZIPInputStream(ByteArrayInputStream(gzBytes)).use { it.readBytes().toString(Charsets.UTF_8) }
            val payload = json.decodeFromString(CachedDanmakuPayload.serializer(), raw)
            payload.items.takeIf { it.isNotEmpty() }?.let { items ->
                OnlineFetchResult(
                    items = items,
                    animeId = payload.animeId,
                    matchedTitle = payload.matchedTitle,
                    matchedEpisodeTitle = payload.matchedEpisodeTitle,
                    sourceLabel = payload.sourceLabel,
                )
            }
        }.getOrNull()
    }

    private fun encodeOnlineCacheBytes(result: OnlineFetchResult): ByteArray? = runCatching {
        val payload = CachedDanmakuPayload(
            items = result.items,
            animeId = result.animeId,
            matchedTitle = result.matchedTitle,
            matchedEpisodeTitle = result.matchedEpisodeTitle,
            sourceLabel = result.sourceLabel,
        )
        val raw = json.encodeToString(CachedDanmakuPayload.serializer(), payload)
            .toByteArray(Charsets.UTF_8)
        val bos = ByteArrayOutputStream()
        GZIPOutputStream(bos).use { it.write(raw) }
        bos.toByteArray()
    }.getOrNull()

    companion object {
        private const val ONLINE_NEGATIVE_CACHE_MAX_ENTRIES = 64
        private const val ONLINE_NEGATIVE_CACHE_TTL_MS = 15L * CachePolicy.MINUTE_MS
    }
}
