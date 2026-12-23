package app.cineark.tv.core.data.cache

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 有界短周期内存缓存 + 并发 In-Flight 请求合并器：
 * - 命中未过期缓存时直接返回，零网络开销。
 * - 同一 Key 的多个并发调用共享同一个底层请求。
 * - 当某个调用方取消时仅递减等待计数；若全部等待方均取消，立刻取消底层协程以中断 HTTP 请求。
 * - 失效/清空或 forceRefresh 时立刻剥离并标记在途请求为陈旧，防止后续调用合并到旧请求或旧结果回写污染缓存。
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
        var waiters: Int = 1,
        var stale: Boolean = false,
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

    suspend fun getOrLoad(
        key: String,
        forceRefresh: Boolean = false,
        shouldCache: (V) -> Boolean = { true },
        loader: suspend () -> V,
    ): V {
        var cachedHit: V? = null
        var jobToStart: Job? = null
        val entry: InFlightEntry<V>? = synchronized(lock) {
            if (!forceRefresh) {
                val hit = getIfFreshLocked(key)
                if (hit != null) {
                    cachedHit = hit
                    null
                } else {
                    val existing = inFlight[key]
                    if (existing != null && !existing.stale && existing.waiters > 0) {
                        existing.waiters++
                        existing
                    } else {
                        startEntryLocked(key, shouldCache, loader).also { jobToStart = it.job }
                    }
                }
            } else {
                inFlight.remove(key)?.stale = true
                startEntryLocked(key, shouldCache, loader).also { jobToStart = it.job }
            }
        }
        if (entry == null) return cachedHit!!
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
        shouldCache: (V) -> Boolean,
        loader: suspend () -> V,
    ): InFlightEntry<V> {
        val deferred = CompletableDeferred<V>()
        lateinit var created: InFlightEntry<V>
        val job = loaderScope.launch(start = CoroutineStart.LAZY) {
            try {
                val value = loader()
                val cacheable = shouldCache(value)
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
            } finally {
                synchronized(lock) {
                    if (inFlight[key] === created) {
                        inFlight.remove(key)
                    }
                }
            }
        }
        created = InFlightEntry(deferred, job)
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
}
