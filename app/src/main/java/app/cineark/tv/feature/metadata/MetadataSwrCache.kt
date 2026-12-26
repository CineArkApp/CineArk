package app.cineark.tv.feature.metadata

import app.cineark.tv.core.data.cache.CachePolicy
import app.cineark.tv.core.data.cache.db.MetadataCache
import app.cineark.tv.core.data.cache.db.MetadataCacheDao
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asContextElement
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

internal class MetadataSwrCache(
    private val cache: MetadataCacheDao,
    private val clockMs: () -> Long,
    private val swrScope: CoroutineScope?,
) {
    private val currentTracker = ThreadLocal<HttpAttemptTracker?>()
    private val callTrackers = ConcurrentHashMap<Call, HttpAttemptTracker>()
    private val inFlightSwr = ConcurrentHashMap.newKeySet<String>()
    private val inFlight = InFlightCoalescer()

    private class HttpAttemptTracker {
        @Volatile
        var hadTransientFailure: Boolean = false
            private set

        fun recordTransientFailure() {
            hadTransientFailure = true
        }
    }

    private class TrackingEventListener(
        private val delegate: EventListener,
        private val tracker: HttpAttemptTracker,
        private val callTrackers: ConcurrentHashMap<Call, HttpAttemptTracker>,
    ) : EventListener() {
        override fun callStart(call: Call) {
            delegate.callStart(call)
        }

        override fun callEnd(call: Call) {
            callTrackers.remove(call)
            delegate.callEnd(call)
        }

        override fun callFailed(call: Call, ioe: IOException) {
            callTrackers.remove(call)
            tracker.recordTransientFailure()
            delegate.callFailed(call, ioe)
        }

        override fun canceled(call: Call) {
            callTrackers.remove(call)
            delegate.canceled(call)
        }
    }

    private class InFlightCoalescer {
        private class Entry(
            val deferred: CompletableDeferred<Any?>,
            val job: Job,
            var waiters: Int = 1,
            var stale: Boolean = false,
        )

        private val lock = Any()
        private val entries = HashMap<String, Entry>()
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        @Suppress("UNCHECKED_CAST")
        suspend fun <T> coalesce(key: String, loader: suspend () -> T): T {
            currentCoroutineContext().ensureActive()
            var jobToStart: Job? = null
            val entry = synchronized(lock) {
                val existing = entries[key]
                if (existing != null && !existing.stale && existing.waiters > 0) {
                    existing.waiters++
                    existing
                } else {
                    startLocked(key, loader).also { jobToStart = it.job }
                }
            }
            return try {
                jobToStart?.start()
                entry.deferred.await() as T
            } finally {
                val jobToCancel = synchronized(lock) {
                    entry.waiters--
                    if (entry.waiters == 0) {
                        if (entries[key] === entry) {
                            entries.remove(key)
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

        private fun <T> startLocked(key: String, loader: suspend () -> T): Entry {
            val deferred = CompletableDeferred<Any?>()
            lateinit var created: Entry
            val job = scope.launch(start = CoroutineStart.LAZY) {
                try {
                    val result = loader()
                    synchronized(lock) {
                        if (entries[key] === created) {
                            entries.remove(key)
                        }
                    }
                    deferred.complete(result)
                } catch (ce: CancellationException) {
                    synchronized(lock) {
                        if (entries[key] === created) {
                            entries.remove(key)
                        }
                    }
                    deferred.cancel(ce)
                } catch (t: Throwable) {
                    synchronized(lock) {
                        if (entries[key] === created) {
                            entries.remove(key)
                        }
                    }
                    deferred.completeExceptionally(t)
                } finally {
                    synchronized(lock) {
                        if (entries[key] === created) {
                            entries.remove(key)
                        }
                    }
                }
            }
            created = Entry(deferred, job)
            entries[key] = created
            return created
        }
    }

    internal fun buildTrackedHttp(baseHttp: OkHttpClient): OkHttpClient {
        val delegateFactory = baseHttp.eventListenerFactory
        return baseHttp.newBuilder()
            .eventListenerFactory(
                object : EventListener.Factory {
                    override fun create(call: Call): EventListener {
                        val tracker = currentTracker.get()
                        if (tracker != null) {
                            callTrackers[call] = tracker
                        }
                        val delegate = delegateFactory.create(call)
                        return if (tracker == null) {
                            delegate
                        } else {
                            TrackingEventListener(delegate, tracker, callTrackers)
                        }
                    }
                },
            )
            .apply {
                interceptors().add(
                    0,
                    Interceptor { chain ->
                        val tracker = callTrackers.remove(chain.call())
                        try {
                            val response = chain.proceed(chain.request())
                            if (tracker != null && isTransientHttpStatus(response.code)) {
                                tracker.recordTransientFailure()
                            }
                            response
                        } catch (t: Throwable) {
                            if (t !is CancellationException) {
                                tracker?.recordTransientFailure()
                            }
                            throw t
                        }
                    },
                )
            }
            .build()
    }

    internal suspend fun <T> trackHttpAttempt(block: suspend () -> T): Pair<T?, Boolean> {
        currentCoroutineContext().ensureActive()
        val tracker = HttpAttemptTracker()
        return withContext(currentTracker.asContextElement(tracker)) {
            try {
                val value = block()
                currentCoroutineContext().ensureActive()
                value to tracker.hadTransientFailure
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                tracker.recordTransientFailure()
                null to true
            }
        }
    }

    private sealed interface CacheLookup<out T> {
        data class Fresh<T>(val value: T) : CacheLookup<T>
        data class Stale<T>(val value: T) : CacheLookup<T>
        data object NegativeHit : CacheLookup<Nothing>
        data object Miss : CacheLookup<Nothing>
    }
    internal suspend fun <T> fetchCached(
        provider: String,
        key: String,
        decodeFn: (String) -> T?,
        loadAndStore: suspend () -> T?,
    ): T? {
        val flightKey = "$provider|$key"
        return when (val hit = lookupCache(provider, key, decodeFn)) {
            is CacheLookup.Fresh -> hit.value
            is CacheLookup.Stale -> {
                triggerSwr(flightKey) {
                    inFlight.coalesce(flightKey) { loadAndStore() }
                }
                hit.value
            }
            CacheLookup.NegativeHit -> null
            CacheLookup.Miss -> inFlight.coalesce(flightKey) {
                when (val recheck = lookupCache(provider, key, decodeFn)) {
                    is CacheLookup.Fresh -> recheck.value
                    is CacheLookup.Stale -> recheck.value
                    CacheLookup.NegativeHit -> null
                    CacheLookup.Miss -> loadAndStore()
                }
            }
        }
    }

    internal fun ratingTtlPair(year: Int?): Pair<Long, Long> =
        if (CachePolicy.isRecentOrOngoing(year, nowMs = clockMs())) {
            CachePolicy.RATING_RECENT_SOFT_TTL_MS to CachePolicy.RATING_RECENT_HARD_TTL_MS
        } else {
            CachePolicy.RATING_OLD_SOFT_TTL_MS to CachePolicy.RATING_OLD_HARD_TTL_MS
        }

    private suspend fun <T> lookupCache(
        provider: String,
        key: String,
        decodeFn: (String) -> T?,
    ): CacheLookup<T> {
        val e = cache.get(provider, key) ?: return CacheLookup.Miss
        val now = clockMs()
        if (now >= e.expireAt) return CacheLookup.Miss
        if (e.isNegative) return CacheLookup.NegativeHit
        val decoded = decodeFn(e.payload) ?: return CacheLookup.Miss
        return if (now >= e.staleAt) CacheLookup.Stale(decoded) else CacheLookup.Fresh(decoded)
    }

    internal suspend fun storeHit(
        provider: String,
        key: String,
        payload: String,
        softTtlMs: Long,
        hardTtlMs: Long,
    ) {
        val now = clockMs()
        cache.put(
            MetadataCache(
                provider = provider,
                key = key,
                payload = payload,
                cachedAt = now,
                ttlMs = softTtlMs,
                staleAt = now + softTtlMs,
                expireAt = now + hardTtlMs,
                isNegative = false,
            ),
        )
    }

    internal suspend fun storeNegative(provider: String, key: String, ttlMs: Long) {
        val now = clockMs()
        cache.put(
            MetadataCache(
                provider = provider,
                key = key,
                payload = "",
                cachedAt = now,
                ttlMs = ttlMs,
                staleAt = now + ttlMs,
                expireAt = now + ttlMs,
                isNegative = true,
            ),
        )
    }

    /** 取消所有进行中的 SWR 后台刷新任务（用于清除缓存时防止刚清完即被旧请求回写）。 */
    fun cancelInFlightSwr() {
        swrScope?.coroutineContext?.cancelChildren()
        inFlightSwr.clear()
    }

    private fun triggerSwr(swrKey: String, block: suspend () -> Unit) {
        val scope = swrScope ?: return
        if (!inFlightSwr.add(swrKey)) return
        scope.launch {
            try {
                block()
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // SWR 后台刷新失败不影响已返回给调用方的陈旧数据
            } finally {
                inFlightSwr.remove(swrKey)
            }
        }
    }


    companion object {
        private fun isTransientHttpStatus(code: Int): Boolean =
            code == 401 || code == 403 || code == 408 || code == 429 || code >= 500
    }
}
