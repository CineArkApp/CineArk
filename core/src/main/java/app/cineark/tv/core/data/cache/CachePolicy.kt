package app.cineark.tv.core.data.cache

import java.util.Calendar
import java.util.TimeZone

/**
 * 分级缓存策略常量与通用工具（纯 Kotlin，可直接运行 JVM 单元测试）。
 *
 * - L1 长期缓存（30–90 天 / 图片按容量 LRU 淘汰）：老片静态资料、演员档案、已命中片头片尾、外部 ID 映射、带 tag 图片。
 * - L2 中周期 SWR（1–14 天）：新片/连载资料、动态评分、在线弹幕、Emby BIF 缩略图、图标库目录。
 * - L3 短周期 SWR（6–48 小时）：首页公共榜单、首页/视图快照、外部预告片直链、启动自动检查更新。
 */
object CachePolicy {
    const val MINUTE_MS: Long = 60_000L
    const val HOUR_MS: Long = 3_600_000L
    const val DAY_MS: Long = 86_400_000L

    // —— L1：长期本地缓存 ——
    const val OLD_MEDIA_BASE_SOFT_TTL_MS: Long = 30L * DAY_MS
    const val OLD_MEDIA_BASE_HARD_TTL_MS: Long = 90L * DAY_MS
    const val PERSON_DETAIL_SOFT_TTL_MS: Long = 30L * DAY_MS
    const val PERSON_DETAIL_HARD_TTL_MS: Long = 90L * DAY_MS
    const val INTRO_HIT_SOFT_TTL_MS: Long = 30L * DAY_MS
    const val INTRO_HIT_HARD_TTL_MS: Long = 90L * DAY_MS
    const val ID_MAP_SOFT_TTL_MS: Long = 30L * DAY_MS
    const val ID_MAP_HARD_TTL_MS: Long = 90L * DAY_MS

    // —— L2：中周期按时间失效（天级 TTL + SWR） ——
    const val RECENT_MEDIA_BASE_SOFT_TTL_MS: Long = 3L * DAY_MS
    const val RECENT_MEDIA_BASE_HARD_TTL_MS: Long = 14L * DAY_MS
    const val WIKI_BASE_SOFT_TTL_MS: Long = 7L * DAY_MS
    const val WIKI_BASE_HARD_TTL_MS: Long = 30L * DAY_MS
    const val RATING_RECENT_SOFT_TTL_MS: Long = 1L * DAY_MS
    const val RATING_RECENT_HARD_TTL_MS: Long = 7L * DAY_MS
    const val RATING_OLD_SOFT_TTL_MS: Long = 7L * DAY_MS
    const val RATING_OLD_HARD_TTL_MS: Long = 30L * DAY_MS
    const val DANMAKU_RECENT_TTL_MS: Long = 1L * DAY_MS
    const val DANMAKU_OLD_TTL_MS: Long = 10L * DAY_MS
    const val BIF_TTL_MS: Long = 7L * DAY_MS
    const val ICON_CATALOG_SOFT_TTL_MS: Long = 7L * DAY_MS
    const val ICON_CATALOG_HARD_TTL_MS: Long = 30L * DAY_MS

    // —— 负缓存（避免冷门片重复并发请求空结果） ——
    const val METADATA_MISS_TTL_MS: Long = 12L * HOUR_MS
    const val RATING_MISS_TTL_MS: Long = 12L * HOUR_MS
    const val INTRO_MISS_TTL_MS: Long = 24L * HOUR_MS
    const val PERSON_MISS_TTL_MS: Long = 24L * HOUR_MS

    // —— L3：短周期（小时级 TTL + SWR） ——
    const val CHART_HOT_SOFT_TTL_MS: Long = 6L * HOUR_MS
    const val CHART_HOT_HARD_TTL_MS: Long = 72L * HOUR_MS
    const val CHART_TOP_SOFT_TTL_MS: Long = 48L * HOUR_MS
    const val CHART_TOP_HARD_TTL_MS: Long = 7L * DAY_MS
    const val LIBRARY_CACHE_MAX_AGE_MS: Long = 7L * DAY_MS
    const val HOME_CACHE_HARD_TTL_MS: Long = LIBRARY_CACHE_MAX_AGE_MS
    const val TRAILER_MEMORY_TTL_MS: Long = 30L * MINUTE_MS
    const val TRAILER_MISS_MEMORY_TTL_MS: Long = 15L * MINUTE_MS
    const val AUTO_UPDATE_CHECK_INTERVAL_MS: Long = 12L * HOUR_MS

    // —— 服务端只读接口短周期缓存与节流（减少同服重复与高并发请求） ——
    const val SERVER_HOME_SOFT_TTL_MS: Long = 3L * MINUTE_MS
    const val SERVER_ACCOUNT_SYNC_COOLDOWN_MS: Long = 10L * MINUTE_MS
    const val SERVER_ITEM_DETAIL_TTL_MS: Long = 2L * MINUTE_MS
    const val SERVER_SEASONS_TTL_MS: Long = 3L * MINUTE_MS
    const val SERVER_EPISODES_TTL_MS: Long = 90_000L
    const val SERVER_VIEWS_TTL_MS: Long = 5L * MINUTE_MS
    const val SERVER_FAVORITES_TTL_MS: Long = 60_000L
    const val SERVER_SIMILAR_TTL_MS: Long = 5L * MINUTE_MS
    const val SERVER_LOCAL_TRAILERS_TTL_MS: Long = 15L * MINUTE_MS
    const val SERVER_MEDIA_SEGMENTS_TTL_MS: Long = 10L * MINUTE_MS
    const val SERVER_CAPABILITY_NEGATIVE_TTL_MS: Long = 30L * MINUTE_MS
    const val LIBRARY_VIEW_MEMORY_TTL_MS: Long = 2L * MINUTE_MS

    // —— 磁盘缓存容量上限 ——
    const val COIL_DISK_CACHE_MAX_BYTES: Long = 256L * 1024L * 1024L
    const val DANMAKU_DISK_CACHE_MAX_BYTES: Long = 32L * 1024L * 1024L
    const val BIF_DISK_CACHE_MAX_BYTES: Long = 64L * 1024L * 1024L

    /** 判断作品是否为近一年发行、年份未知或正在连载（用于区分短/长 TTL）。 */
    fun isRecentOrOngoing(
        year: Int?,
        isOngoing: Boolean = false,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        if (isOngoing || year == null) return true
        val currentYear = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = nowMs
        }.get(Calendar.YEAR)
        return year >= currentYear - 1
    }
}

/** 带写入时间戳的内存缓存值。 */
data class TimedValue<T>(
    val value: T,
    val storedAtMs: Long,
)

/** 线程安全的有界内存 LRU 映射（纯 Kotlin，避免内存缓存无限增长）。 */
class BoundedLruMap<K : Any, V : Any>(
    private val maxEntries: Int,
) {
    init {
        require(maxEntries > 0) { "maxEntries must be > 0" }
    }

    private val lock = Any()
    private val map = object : LinkedHashMap<K, V>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean =
            size > maxEntries
    }

    operator fun get(key: K): V? = synchronized(lock) { map[key] }

    operator fun set(key: K, value: V) {
        synchronized(lock) { map[key] = value }
    }

    fun put(key: K, value: V): V? = synchronized(lock) { map.put(key, value) }

    fun remove(key: K): V? = synchronized(lock) { map.remove(key) }

    fun removeIf(predicate: (K) -> Boolean) {
        synchronized(lock) {
            val it = map.keys.iterator()
            while (it.hasNext()) {
                if (predicate(it.next())) it.remove()
            }
        }
    }

    fun clear() = synchronized(lock) { map.clear() }

    val size: Int get() = synchronized(lock) { map.size }
}
