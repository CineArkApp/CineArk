package app.cineark.tv.core.data.cache

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/**
 * 有界短周期内存缓存 + 并发 In-Flight 请求合并器：
 * - 命中未过期缓存时直接返回，零网络开销。
 * - 同一 Key 的多个并发调用共享同一个底层请求。
 * - 当某个调用方取消时仅递减等待计数；若全部等待方均取消，立刻取消底层协程以中断 HTTP 请求。
 * - 强刷替换普通加载，并发强刷共享同一次请求。失效或清空后，旧加载不可再写回。
 * - 异常不会写入缓存。
 */
internal class CoalescingTtlCache<V : Any>(
    maxEntries: Int,
    private val ttlMs: Long,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private class InFlightEntry<V>(
        val deferred: CompletableDeferred<V>,
        val job: Job,
        val forced: Boolean,
        var waiters: Int = 1,
        @Volatile var stale: Boolean = false,
    )

    private val lock = Any()
    private val cache = BoundedLruMap<String, TimedValue<V>>(maxEntries)
    private val inFlight = HashMap<String, InFlightEntry<V>>()
    private val loaderScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun getIfFresh(key: String): V? = synchronized(lock) {
        getIfFreshLocked(key)
    }

    private fun getIfFreshLocked(key: String): V? {
        val hit = cache[key] ?: return null
        val age = clockMs() - hit.storedAtMs
        return if (age in 0L until ttlMs) {
            hit.value
        } else {
            cache.remove(key)
            null
        }
    }

    /** loader 在 IO 线程执行。持有独立磁盘缓存的调用方应在写入前检查 isStale。 */
    suspend fun getOrLoad(
        key: String,
        forceRefresh: Boolean = false,
        shouldCache: (V) -> Boolean = { true },
        loader: suspend (isStale: () -> Boolean) -> V,
    ): V {
        currentCoroutineContext().ensureActive()
        var jobToStart: Job? = null
        val entry = synchronized(lock) {
            val existing = inFlight[key]
            if (existing != null && (!forceRefresh || existing.forced)) {
                existing.waiters++
                existing
            } else {
                if (forceRefresh) {
                    cache.remove(key)
                    existing?.stale = true
                } else {
                    getIfFreshLocked(key)?.let { return it }
                }
                startEntryLocked(key, forceRefresh, shouldCache, loader).also { jobToStart = it.job }
            }
        }
        return try {
            jobToStart?.start()
            entry.deferred.await()
        } finally {
            val jobToCancel = synchronized(lock) {
                entry.waiters--
                if (entry.waiters == 0) {
                    if (inFlight[key] === entry) {
                        inFlight.remove(key)
                    }
                    entry.stale = true
                    entry.job
                } else {
                    null
                }
            }
            jobToCancel?.cancel()
        }
    }

    private fun startEntryLocked(
        key: String,
        forceRefresh: Boolean,
        shouldCache: (V) -> Boolean,
        loader: suspend (isStale: () -> Boolean) -> V,
    ): InFlightEntry<V> {
        val deferred = CompletableDeferred<V>()
        lateinit var created: InFlightEntry<V>
        val job = loaderScope.launch(start = CoroutineStart.LAZY) {
            try {
                val value = loader { created.stale }
                val cacheable = ttlMs > 0 && shouldCache(value)
                synchronized(lock) {
                    if (!created.stale && cacheable) {
                        cache[key] = TimedValue(value, clockMs())
                    }
                    if (inFlight[key] === created) {
                        inFlight.remove(key)
                    }
                }
                deferred.complete(value)
            } catch (ce: CancellationException) {
                synchronized(lock) {
                    if (inFlight[key] === created) {
                        inFlight.remove(key)
                    }
                }
                deferred.cancel(ce)
            } catch (t: Throwable) {
                synchronized(lock) {
                    if (inFlight[key] === created) {
                        inFlight.remove(key)
                    }
                }
                deferred.completeExceptionally(t)
            }
        }
        created = InFlightEntry(deferred, job, forceRefresh)
        inFlight[key] = created
        return created
    }

    fun invalidate(key: String) {
        synchronized(lock) {
            cache.remove(key)
            inFlight.remove(key)?.stale = true
        }
    }

    fun invalidateIf(predicate: (String) -> Boolean) {
        synchronized(lock) {
            cache.removeIf(predicate)
            val it = inFlight.entries.iterator()
            while (it.hasNext()) {
                val (k, entry) = it.next()
                if (predicate(k)) {
                    entry.stale = true
                    it.remove()
                }
            }
        }
    }

    fun clear() {
        synchronized(lock) {
            cache.clear()
            inFlight.values.forEach { it.stale = true }
            inFlight.clear()
        }
    }

    companion object {
        /** 只合并在途请求，结果的存储与过期由调用方负责。 */
        fun <V : Any> inFlightOnly() = CoalescingTtlCache<V>(maxEntries = 1, ttlMs = 0L)
    }
}
