package app.cineark.tv.feature.intro

import app.cineark.tv.core.data.cache.BoundedLruMap
import app.cineark.tv.core.data.cache.CachePolicy
import app.cineark.tv.core.data.cache.db.MetadataCache
import app.cineark.tv.core.data.cache.db.MetadataCacheDao
import app.cineark.tv.feature.intro.providers.AniSkipProvider
import app.cineark.tv.feature.intro.providers.IntroDbProvider
import app.cineark.tv.feature.intro.providers.SeekrProvider
import app.cineark.tv.feature.intro.providers.TheOtherDbProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asContextElement
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * 片头片尾统一聚合仓库：
 * 优先级（高 → 低）：本地手动(manual) > 服务器标记(server) > 内嵌章节(chapter) > ASS歌词样式(ass_style)
 *                    > TheIntroDB v4(introdb) > AniSkip v2(aniskip) > TheOtherDB(theotherdb) > Seekr(seekr)。
 */
class IntroRepository(
    private val http: OkHttpClient = OkHttpClient(),
    private val cache: MetadataCacheDao? = null,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    introDb: IntroDbProvider? = null,
    aniSkip: AniSkipProvider? = null,
    otherDb: TheOtherDbProvider? = null,
    seekr: SeekrProvider? = null,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val currentTracker = ThreadLocal<HttpAttemptTracker?>()
    private val callTrackers = ConcurrentHashMap<Call, HttpAttemptTracker>()
    private val trackedHttp: OkHttpClient = buildTrackedHttp(http)
    private val inFlight = InFlightCoalescer()
    private val inMemoryMalCache = BoundedLruMap<String, MetadataCache>(128)

    private val introDbProvider: IntroDbProvider = introDb ?: IntroDbProvider(trackedHttp)
    private val customAniSkipProvider: AniSkipProvider? = aniSkip
    private val otherDbProvider: TheOtherDbProvider = otherDb ?: TheOtherDbProvider(trackedHttp)
    private val seekrProvider: SeekrProvider = seekr ?: SeekrProvider(trackedHttp)

    private val guardedAniSkipDao: MetadataCacheDao = object : MetadataCacheDao {
        override suspend fun get(p: String, k: String): MetadataCache? =
            if (cache != null) {
                try {
                    cache.get(p, k)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    null
                }
            } else {
                inMemoryMalCache["$p|$k"]
            }

        override suspend fun put(entry: MetadataCache) {
            val tracker = currentTracker.get()
            if (entry.isNegative && (tracker?.hadTransientFailure == true || !currentCoroutineContext().isActive)) {
                return
            }
            if (cache != null) {
                try {
                    cache.put(entry)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    // 缓存写入异常不阻断主流程
                }
            } else {
                inMemoryMalCache["${entry.provider}|${entry.key}"] = entry
            }
        }

        override suspend fun prune(cutoff: Long) {
            cache?.prune(cutoff)
        }

        override suspend fun pruneExpired(nowMs: Long) {
            cache?.pruneExpired(nowMs)
        }

        override suspend fun clearProvider(p: String) {
            cache?.clearProvider(p)
            inMemoryMalCache.removeIf { it.startsWith("$p|") }
        }

        override suspend fun clearAllTables() {
            cache?.clearAllTables()
            inMemoryMalCache.clear()
        }
    }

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

    private fun buildTrackedHttp(baseHttp: OkHttpClient): OkHttpClient {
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

    private suspend fun <T> trackHttpAttempt(block: suspend () -> T): Pair<T?, Boolean> {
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

    @Serializable
    private data class CachedIntroPayload(val segments: List<IntroSegment>)

    /** 兼容旧 5 参数签名。 */
    suspend fun build(
        itemId: String,
        anilistId: String? = null,
        fileHash: String? = null,
        durationMs: Long = 0,
        preferredSource: String? = null,
    ): IntroMap = build(
        IntroLookupRequest(
            itemId = itemId,
            anilistId = anilistId,
            fileHash = fileHash,
            durationMs = durationMs,
            preferredSource = preferredSource,
        ),
    )

    suspend fun build(req: IntroLookupRequest): IntroMap {
        // preferredSource == null 表示调用方未指定，默认全源聚合；非 null 且为空串表示用户手动关闭了全部来源。
        if (req.preferredSource != null && req.preferredSource.trim().isEmpty()) {
            return IntroMap(req.itemId, emptyList(), autoSkip = false)
        }
        val normalizedTokens = req.preferredSource.orEmpty()
            .split(',', '，')
            .mapNotNull(::normalizeSourceKey)
        val allMode = req.preferredSource == null || normalizedTokens.isEmpty()
        fun isEnabled(canonical: String) = allMode || normalizedTokens.contains(canonical)

        val collected = mutableListOf<IntroSegment>()
        if (isEnabled("manual")) collected += req.manualSegments
        if (isEnabled("server")) collected += req.serverSegments
        if (isEnabled("chapter")) {
            collected += req.chapterSegments
            collected += req.assSegments
        }

        // 若手动标记已同时覆盖 OP 与 ED，则无需再浪费公网请求
        val manualHasOp = isEnabled("manual") && req.manualSegments.any { it.kind == IntroKind.OP && it.endMs > it.startMs }
        val manualHasEd = isEnabled("manual") && req.manualSegments.any { it.kind == IntroKind.ED && it.endMs > it.startMs }
        val needCloud = !(manualHasOp && manualHasEd)

        if (needCloud) {
            val remote = coroutineScope {
                val jobs = buildList {
                    if (isEnabled("introdb")) {
                        val hasExtId = !req.tvdbId.isNullOrBlank() || !req.tmdbId.isNullOrBlank() || !req.imdbId.isNullOrBlank()
                        if (hasExtId) {
                            val key = "v4|${req.tvdbId.orEmpty().trim()}|${req.tmdbId.orEmpty().trim()}|${req.imdbId.orEmpty().trim()}|s${req.seasonNumber ?: ""}|e${req.episodeNumber ?: ""}|${req.durationMs}"
                            add(
                                async {
                                    cachedCloudSegments(PROVIDER_INTRODB, key) {
                                        introDbProvider.mediaSegments(
                                            tvdbId = req.tvdbId,
                                            tmdbId = req.tmdbId,
                                            imdbId = req.imdbId,
                                            season = req.seasonNumber,
                                            episode = req.episodeNumber,
                                            durationMs = req.durationMs,
                                        )
                                    }
                                },
                            )
                        }
                        val cleanAnilist = req.anilistId?.trim()?.takeIf { it.isNotEmpty() }
                        if (cleanAnilist != null) {
                            add(async { cachedCloudSegments(PROVIDER_INTRODB, "ani|$cleanAnilist|0") { introDbProvider.intros(cleanAnilist, 0) } })
                            add(async { cachedCloudSegments(PROVIDER_INTRODB, "ani|$cleanAnilist|1") { introDbProvider.intros(cleanAnilist, 1) } })
                        }
                    }
                    if (isEnabled("aniskip") && req.episodeNumber != null && req.episodeNumber > 0) {
                        val canQueryAniSkip = !req.malId.isNullOrBlank() ||
                            !req.anilistId.isNullOrBlank() ||
                            (req.isAnimeHint && !req.title.isNullOrBlank())
                        if (canQueryAniSkip) {
                            val key = "as|${req.malId.orEmpty().trim()}|${req.anilistId.orEmpty().trim()}|${req.title.orEmpty().trim().lowercase()}|e${req.episodeNumber}|${req.durationMs}"
                            add(
                                async {
                                    cachedCloudSegments(PROVIDER_ANISKIP, key) {
                                        val provider = customAniSkipProvider
                                            ?: AniSkipProvider(trackedHttp, cache = guardedAniSkipDao, clockMs = clockMs)
                                        provider.skipTimes(
                                            malId = req.malId,
                                            anilistId = req.anilistId,
                                            title = if (req.isAnimeHint) req.title else null,
                                            episode = req.episodeNumber,
                                            durationMs = req.durationMs,
                                        )
                                    }
                                },
                            )
                        }
                    }
                    if (isEnabled("theotherdb")) {
                        val cleanItemId = req.itemId.trim()
                        add(async { cachedCloudSegments(PROVIDER_OTHERDB, "op|$cleanItemId") { otherDbProvider.introMap(req.itemId, IntroKind.OP) } })
                        add(async { cachedCloudSegments(PROVIDER_OTHERDB, "ed|$cleanItemId") { otherDbProvider.introMap(req.itemId, IntroKind.ED) } })
                    }
                    val cleanHash = req.fileHash?.trim()?.takeIf { it.isNotEmpty() }
                    if (isEnabled("seekr") && cleanHash != null && req.durationMs > 0L) {
                        val key = "sk|$cleanHash|${req.durationMs}"
                        add(async { cachedCloudSegments(PROVIDER_SEEKR, key) { seekrProvider.skipPoints(cleanHash, req.durationMs) } })
                    }
                }
                jobs.flatMap { it.await() }
            }
            collected += remote
        }

        val merged = mergeIntroSegments(collected, normalizedTokens)
        return IntroMap(
            itemId = req.itemId,
            segments = merged,
            autoSkip = merged.any { it.confidence >= 0.7f },
        )
    }

    private suspend fun cachedCloudSegments(
        provider: String,
        key: String,
        fetcher: suspend () -> List<IntroSegment>,
    ): List<IntroSegment> {
        readCachedSegments(provider, key)?.let { return it }
        return inFlight.coalesce("$provider|$key") {
            readCachedSegments(provider, key)?.let { return@coalesce it }
            val (fetched, hadTransientFailure) = trackHttpAttempt { fetcher() }
            val segments = fetched.orEmpty()
            if (segments.isNotEmpty()) {
                storeCachedSegments(provider, key, segments)
            } else if (!hadTransientFailure) {
                storeNegativeSegments(provider, key)
            }
            segments
        }
    }

    private suspend fun readCachedSegments(provider: String, key: String): List<IntroSegment>? {
        val dao = cache ?: return null
        val now = clockMs()
        val entry = try {
            dao.get(provider, key)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        } ?: return null
        if (now >= entry.expireAt) return null
        if (entry.isNegative) return emptyList()
        return runCatching {
            json.decodeFromString(CachedIntroPayload.serializer(), entry.payload).segments
        }.getOrNull()
    }

    private suspend fun storeCachedSegments(
        provider: String,
        key: String,
        segments: List<IntroSegment>,
    ) {
        val dao = cache ?: return
        val writeNow = clockMs()
        val entry = MetadataCache(
            provider = provider,
            key = key,
            payload = json.encodeToString(CachedIntroPayload.serializer(), CachedIntroPayload(segments)),
            cachedAt = writeNow,
            ttlMs = CachePolicy.INTRO_HIT_SOFT_TTL_MS,
            staleAt = writeNow + CachePolicy.INTRO_HIT_SOFT_TTL_MS,
            expireAt = writeNow + CachePolicy.INTRO_HIT_HARD_TTL_MS,
            isNegative = false,
        )
        try {
            dao.put(entry)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            // 缓存写入异常不阻断主流程
        }
    }

    private suspend fun storeNegativeSegments(provider: String, key: String) {
        val dao = cache ?: return
        val writeNow = clockMs()
        val entry = MetadataCache(
            provider = provider,
            key = key,
            payload = "",
            cachedAt = writeNow,
            ttlMs = CachePolicy.INTRO_MISS_TTL_MS,
            staleAt = writeNow + CachePolicy.INTRO_MISS_TTL_MS,
            expireAt = writeNow + CachePolicy.INTRO_MISS_TTL_MS,
            isNegative = true,
        )
        try {
            dao.put(entry)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            // 缓存写入异常不阻断主流程
        }
    }

    companion object {
        internal const val PROVIDER_INTRODB = "intro_introdb_v1"
        internal const val PROVIDER_ANISKIP = "intro_aniskip_v1"
        internal const val PROVIDER_OTHERDB = "intro_otherdb_v1"
        internal const val PROVIDER_SEEKR = "intro_seekr_v1"
        private fun isTransientHttpStatus(code: Int): Boolean =
            code !in 200..299 && code !in setOf(404, 405, 410)
        private val SOURCE_TIERS = mapOf(
            "manual" to 0,
            "server" to 1,
            "chapter" to 2,
            "ass_style" to 3,
            "introdb" to 4,
            "aniskip" to 5,
            "theotherdb" to 6,
            "seekr" to 7,
        )

        /** 将设置项中文名或旧英文键归一化为内部来源键。 */
        fun normalizeSourceKey(raw: String): String? = when (raw.trim().lowercase()) {
            "本地手动", "manual" -> "manual"
            "服务器标记", "server", "mediasegments", "emby", "jellyfin" -> "server"
            "内嵌章节", "chapter", "chapters", "ass_style", "ass" -> "chapter"
            "theintrodb", "introdb" -> "introdb"
            "aniskip" -> "aniskip"
            "theotherdb" -> "theotherdb"
            "seekr" -> "seekr"
            "" -> null
            else -> raw.trim().lowercase()
        }

        /** 合并并按优先级去重片头片尾区间（手动标记绝对优先于自动源，同类型重叠保留高优先）。 */
        fun mergeIntroSegments(
            raw: List<IntroSegment>,
            preferredOrder: List<String> = emptyList(),
        ): List<IntroSegment> {
            val valid = raw.filter { it.endMs > it.startMs && it.startMs >= 0L }
            if (valid.isEmpty()) return emptyList()

            val manualOp = valid.any { it.source.equals("manual", true) && it.kind == IntroKind.OP }
            val manualEd = valid.any { it.source.equals("manual", true) && it.kind == IntroKind.ED }
            val filtered = valid.filter { seg ->
                when {
                    seg.kind == IntroKind.OP && manualOp -> seg.source.equals("manual", true)
                    seg.kind == IntroKind.ED && manualEd -> seg.source.equals("manual", true)
                    else -> true
                }
            }

            fun rank(seg: IntroSegment): Long {
                val src = seg.source.lowercase()
                val baseKey = if (src == "ass_style") "chapter" else src
                val prefIdx = preferredOrder.indexOf(baseKey)
                val tier = SOURCE_TIERS[src] ?: 99
                // 同等级来源若用户显式排序，则按用户顺序优先；否则按权威层级 + 置信度。
                val userBias = if (prefIdx >= 0 && tier >= 4) prefIdx else 50
                return (if (tier <= 3) tier * 100L else (tier + userBias * 0.01).toLong() * 100L + userBias) -
                    (seg.confidence * 10).toLong()
            }

            val sortedByPriority = filtered.sortedWith(
                compareBy<IntroSegment> {
                    val src = it.source.lowercase()
                    val tier = SOURCE_TIERS[src] ?: 99
                    if (tier <= 3) tier else 10
                }.thenBy {
                    val src = it.source.lowercase()
                    val baseKey = if (src == "ass_style") "chapter" else src
                    val idx = preferredOrder.indexOf(baseKey)
                    if (idx >= 0) idx else Int.MAX_VALUE
                }.thenBy { SOURCE_TIERS[it.source.lowercase()] ?: 99 }
                    .thenByDescending { it.confidence }
                    .thenBy { it.startMs },
            )

            val kept = mutableListOf<IntroSegment>()
            for (cand in sortedByPriority) {
                val overlaps = kept.any { existing ->
                    existing.kind == cand.kind &&
                        maxOf(existing.startMs, cand.startMs) < minOf(existing.endMs, cand.endMs)
                }
                if (!overlaps) kept += cand
            }
            return kept.sortedBy { it.startMs }
        }
    }
}
