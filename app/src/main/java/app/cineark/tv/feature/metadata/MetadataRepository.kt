package app.cineark.tv.feature.metadata

import app.cineark.tv.core.data.cache.CachePolicy
import app.cineark.tv.core.data.cache.db.MetadataCache
import app.cineark.tv.core.data.cache.db.MetadataCacheDao
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.metadata.providers.BangumiProvider
import app.cineark.tv.feature.metadata.providers.DoubanProvider
import app.cineark.tv.feature.metadata.providers.ImdbProvider
import app.cineark.tv.feature.metadata.providers.RottenTomatoesProvider
import app.cineark.tv.feature.metadata.providers.TmdbProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asContextElement
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * 元数据仓库：分级拆表缓存 + SWR 后台刷新 + 负缓存（ContentCacheDatabase）。
 *
 * 缓存结构（互不耦合，切换评分源不会作废 TMDB 资料，切换语言自动隔离）：
 * - 基础资料 `meta_base_v4`：按语言 + 源模式（TMDB / Wikipedia）+ 类型 + ID/片名/年份建键。
 *   老片（>1年）30天软/90天硬，新片/年份未知 3天软/14天硬，维基兜底 7天软/30天硬。
 * - 单源评分 `rating_imdb_v1` / `rating_douban_v1` / `rating_rt_v1` / `rating_bgm_v1`：
 *   新片 24h软/7天硬，老片 7天软/30天硬。
 * - 演员档案 `person_tmdb_v1`：按语言 + personId/姓名建键，30天软/90天硬。
 * - 未命中负缓存：12h（基础/评分）/ 24h（演员）。
 */
class MetadataRepository(
    private val cache: MetadataCacheDao,
    private val http: OkHttpClient = OkHttpClient(),
    private val tmdbKeyProvider: () -> String = { "" },
    private val languageProvider: () -> String = { "zh-CN" },
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val swrScope: CoroutineScope? = null,
) {
    constructor(cache: MetadataCacheDao, tmdbKey: String) : this(cache, OkHttpClient(), { tmdbKey })
    constructor(cache: MetadataCacheDao, http: OkHttpClient, tmdbKey: String) : this(cache, http, { tmdbKey })
    constructor(
        cache: MetadataCacheDao,
        http: OkHttpClient,
        tmdbKeyProvider: () -> String,
    ) : this(cache, http, tmdbKeyProvider, { "zh-CN" })

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val currentTracker = ThreadLocal<HttpAttemptTracker?>()
    private val callTrackers = ConcurrentHashMap<Call, HttpAttemptTracker>()
    private val trackedHttp: OkHttpClient = buildTrackedHttp(http)

    private val tmdb = TmdbProvider(trackedHttp, tmdbKeyProvider)
    private val imdb = ImdbProvider(trackedHttp)
    private val douban = DoubanProvider(trackedHttp)
    private val rt = RottenTomatoesProvider(trackedHttp)
    private val bangumi = BangumiProvider(trackedHttp)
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

    private sealed interface CacheLookup<out T> {
        data class Fresh<T>(val value: T) : CacheLookup<T>
        data class Stale<T>(val value: T) : CacheLookup<T>
        data object NegativeHit : CacheLookup<Nothing>
        data object Miss : CacheLookup<Nothing>
    }

    @Serializable
    private data class CachedImdbEntry(
        val tt: String,
        val name: String,
        val originalTitle: String? = null,
        val rating: Double? = null,
        val year: Int? = null,
        val posterUrl: String? = null,
        val genres: List<String> = emptyList(),
    ) {
        fun toImdbTitle() = ImdbProvider.ImdbTitle(
            tt = tt,
            name = name,
            rating = rating,
            posterUrl = posterUrl,
            genres = genres,
            year = year,
            originalTitle = originalTitle,
        )
    }

    @Serializable
    private data class CachedDoubanEntry(
        val id: String,
        val title: String,
        val rating: Double? = null,
        val year: Int? = null,
        val poster: String? = null,
        val genres: List<String> = emptyList(),
    ) {
        fun toDoubanMovie() = DoubanProvider.DoubanMovie(id, title, rating, year, poster, genres)
    }

    @Serializable
    private data class CachedRtEntry(val score: Int)

    @Serializable
    private data class CachedBangumiEntry(
        val id: String,
        val name: String,
        val rating: Double? = null,
        val year: Int? = null,
    ) {
        fun toBangumiSubject() = BangumiProvider.BangumiSubject(
            id = id,
            title = name,
            rating = rating ?: 0.0,
            year = year,
        )
    }

    internal fun currentTmdbKey(): String = tmdbKeyProvider().trim()

    /** 关键词搜索候选（TMDB，无 Key 走 Wikipedia）。供搜索页使用。 */
    suspend fun search(query: String): List<TmdbProvider.SearchHit> {
        val hits = tmdb.searchMovies(query)
        currentCoroutineContext().ensureActive()
        return hits
    }

    /** 详情页与 Hero 主入口：基础资料与单源评分独立缓存，按用户勾选并发聚合。 */
    suspend fun fetchForItem(
        title: String,
        year: Int? = null,
        isTv: Boolean? = null,
        imdbId: String? = null,
        tmdbId: Long? = null,
        doubanId: String? = null,
        genres: List<String> = emptyList(),
        originalTitle: String? = null,
        enabledRatingSources: Set<String>? = DEFAULT_ENABLED_RATING_SOURCES,
    ): AggregatedMetadata? {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) return null
        val kindTag = when (isTv) {
            true -> "tv"
            false -> "movie"
            null -> "any"
        }
        val lang = languageProvider()
        val hasTmdbKey = currentTmdbKey().isNotBlank()
        val sourceMode = if (hasTmdbKey) "tmdb" else "wiki"
        val wantTmdb = enabledRatingSources == null || "TMDB" in enabledRatingSources
        val baseKey = "$lang|$sourceMode|$kindTag|${tmdbId ?: ""}|${imdbId ?: ""}|${doubanId ?: ""}|$cleanTitle|${year ?: ""}"

        val base = fetchCached(
            provider = PROVIDER_BASE,
            key = baseKey,
            decodeFn = ::decode,
        ) {
            fetchAndStoreBase(baseKey, cleanTitle, year, isTv, tmdbId, lang, hasTmdbKey)
        }

        return enrichWithPublicRatings(
            base = base,
            title = cleanTitle,
            year = year,
            isTv = isTv,
            kindTag = kindTag,
            knownTmdbId = tmdbId?.toString() ?: base?.externalIds?.tmdb,
            knownImdbId = imdbId ?: base?.externalIds?.imdb,
            knownDoubanId = doubanId ?: base?.externalIds?.douban,
            genres = genres + base?.genres.orEmpty(),
            originalTitle = originalTitle ?: base?.originalTitle,
            enabledRatingSources = enabledRatingSources,
            keepTmdbRating = wantTmdb,
        )
    }

    private suspend fun fetchAndStoreBase(
        baseKey: String,
        cleanTitle: String,
        year: Int?,
        isTv: Boolean?,
        tmdbId: Long?,
        lang: String,
        hasTmdbKey: Boolean,
    ): AggregatedMetadata? {
        val (tmdbBase, tmdbTransientFailure) = if (hasTmdbKey) {
            trackHttpAttempt {
                when {
                    tmdbId != null -> tmdb.detail(tmdbId, isTv = isTv == true, language = lang)
                    isTv == true -> {
                        val id = tmdb.search(cleanTitle, year, isTv = true, language = lang)
                        currentCoroutineContext().ensureActive()
                        if (id != null) tmdb.detail(id, isTv = true, language = lang) else null
                    }
                    isTv == false -> {
                        val id = tmdb.search(cleanTitle, year, isTv = false, language = lang)
                        currentCoroutineContext().ensureActive()
                        if (id != null) tmdb.detail(id, isTv = false, language = lang) else null
                    }
                    else -> {
                        val movieId = tmdb.search(cleanTitle, year, isTv = false, language = lang)
                        currentCoroutineContext().ensureActive()
                        if (movieId != null) {
                            tmdb.detail(movieId, isTv = false, language = lang)
                        } else {
                            val tvId = tmdb.search(cleanTitle, year, isTv = true, language = lang)
                            currentCoroutineContext().ensureActive()
                            if (tvId != null) tmdb.detail(tvId, isTv = true, language = lang) else null
                        }
                    }
                }
            }
        } else {
            null to false
        }
        if (tmdbBase != null) {
            val (softTtl, hardTtl) = if (CachePolicy.isRecentOrOngoing(tmdbBase.year ?: year, nowMs = clockMs())) {
                CachePolicy.RECENT_MEDIA_BASE_SOFT_TTL_MS to CachePolicy.RECENT_MEDIA_BASE_HARD_TTL_MS
            } else {
                CachePolicy.OLD_MEDIA_BASE_SOFT_TTL_MS to CachePolicy.OLD_MEDIA_BASE_HARD_TTL_MS
            }
            storeHit(PROVIDER_BASE, baseKey, encode(tmdbBase), softTtl, hardTtl)
            return tmdbBase
        }
        // TMDB 瞬态异常（网络/超时/5xx/429/401/403）时不写负缓存，也不把降级结果写入 tmdb 缓存键。
        if (tmdbTransientFailure) {
            return null
        }
        val (wikiBase, wikiTransientFailure) = trackHttpAttempt {
            tmdb.wikipediaSummary(cleanTitle)
        }
        if (wikiBase != null) {
            storeHit(
                PROVIDER_BASE,
                baseKey,
                encode(wikiBase),
                CachePolicy.WIKI_BASE_SOFT_TTL_MS,
                CachePolicy.WIKI_BASE_HARD_TTL_MS,
            )
            return wikiBase
        }
        if (!wikiTransientFailure) {
            storeNegative(PROVIDER_BASE, baseKey, CachePolicy.METADATA_MISS_TTL_MS)
        }
        return null
    }

    /** 按名称/年份聚合；命中缓存直接返回（评分来源默认遵循 `AppSettingsStore.DEFAULT_RATING_SOURCES`）。 */
    suspend fun fetch(
        title: String,
        year: Int?,
        enabledRatingSources: Set<String>? = DEFAULT_ENABLED_RATING_SOURCES,
    ): AggregatedMetadata? = fetchForItem(
        title = title,
        year = year,
        isTv = null,
        enabledRatingSources = enabledRatingSources,
    )

    /** 按 TMDB ID 与类型精确拉取详情（供公共榜单与剧集搜索直达）。 */
    suspend fun fetchByTmdbId(
        tmdbId: Long,
        isTv: Boolean,
        fallbackTitle: String,
        year: Int?,
        imdbId: String? = null,
        doubanId: String? = null,
        genres: List<String> = emptyList(),
        enabledRatingSources: Set<String>? = DEFAULT_ENABLED_RATING_SOURCES,
    ): AggregatedMetadata? = fetchForItem(
        title = fallbackTitle,
        year = year,
        isTv = isTv,
        imdbId = imdbId,
        tmdbId = tmdbId,
        doubanId = doubanId,
        genres = genres,
        enabledRatingSources = enabledRatingSources,
    )

    private suspend fun enrichWithPublicRatings(
        base: AggregatedMetadata?,
        title: String,
        year: Int?,
        isTv: Boolean?,
        kindTag: String,
        knownTmdbId: String?,
        knownImdbId: String?,
        knownDoubanId: String?,
        genres: List<String>,
        originalTitle: String?,
        enabledRatingSources: Set<String>? = null,
        keepTmdbRating: Boolean = true,
    ): AggregatedMetadata? {
        val searchTitle = base?.title?.takeIf { it.isNotBlank() } ?: title
        val wantImdb = enabledRatingSources == null || "IMDb" in enabledRatingSources
        val wantDouban = enabledRatingSources == null || "豆瓣" in enabledRatingSources
        val wantRt = enabledRatingSources == null || "烂番茄" in enabledRatingSources
        val wantBangumi = (enabledRatingSources == null || "Bangumi" in enabledRatingSources) &&
            BangumiProvider.isLikelyAnime(genres, searchTitle, originalTitle)
        val needImdbForRtSlug = wantRt && !wantImdb &&
            originalTitle.isNullOrBlank() && base?.originalTitle.isNullOrBlank() &&
            RottenTomatoesProvider.toSlug(searchTitle) == null

        val imdbKey = "$kindTag|${knownImdbId.orEmpty()}|${originalTitle.orEmpty()}|$searchTitle|${year ?: ""}"
        val doubanKey = "$kindTag|${knownDoubanId.orEmpty()}|${knownImdbId.orEmpty()}|$title|$searchTitle|${year ?: ""}"
        val bangumiKey = "$searchTitle|${year ?: ""}"

        val (imdbTitle, doubanMovie, bangumiSubject) = coroutineScope {
            val imdbDef = async {
                if (!wantImdb && !needImdbForRtSlug) return@async null
                fetchCachedImdb(imdbKey, knownImdbId, originalTitle, searchTitle, title, year, isTv)
            }
            val doubanDef = async {
                if (!wantDouban) return@async null
                fetchCachedDouban(doubanKey, knownDoubanId, knownImdbId, title, searchTitle, originalTitle, year, isTv)
            }
            val bgmDef = async {
                if (!wantBangumi) return@async null
                fetchCachedBangumi(bangumiKey, searchTitle, year)
            }
            val imdbTitleRes = imdbDef.await()
            var doubanRes = doubanDef.await()
            // 初始无 IMDb ID 且标题未命中豆瓣时，若 IMDb 搜索已解析出 tt ID，再用精确 tt ID 二次匹配豆瓣。
            if (wantDouban && doubanRes == null && knownDoubanId.isNullOrBlank() && knownImdbId.isNullOrBlank()) {
                val resolvedTt = imdbTitleRes?.tt?.takeIf { it.startsWith("tt", ignoreCase = true) }
                if (resolvedTt != null) {
                    val ttKey = "$kindTag||$resolvedTt|$title|$searchTitle|${year ?: ""}"
                    doubanRes = fetchCachedDoubanByTt(ttKey, resolvedTt, year, isTv)
                }
            }
            Triple(imdbTitleRes, doubanRes, bgmDef.await())
        }

        // 仅当启用「烂番茄」时，利用 IMDb 英文片名（或原片名）拉取番茄新鲜度。
        val rtScore = if (wantRt) {
            val englishTitle = imdbTitle?.name?.takeIf { it.isNotBlank() }
                ?: originalTitle?.takeIf { it.isNotBlank() }
                ?: base?.originalTitle?.takeIf { it.isNotBlank() }
                ?: searchTitle
            val rtYear = year ?: imdbTitle?.year
            val rtKey = "$kindTag|${englishTitle.lowercase()}|${rtYear ?: ""}"
            fetchCachedRt(rtKey, englishTitle, rtYear, isTv == true)
        } else null

        val ratings = Ratings(
            tmdb = if (keepTmdbRating) base?.ratings?.tmdb else null,
            imdb = if (wantImdb) (imdbTitle?.rating ?: base?.ratings?.imdb) else null,
            douban = if (wantDouban) (doubanMovie?.rating ?: base?.ratings?.douban) else null,
            RT = if (wantRt) (rtScore ?: base?.ratings?.RT) else null,
            bangumi = if (wantBangumi) (bangumiSubject?.rating ?: base?.ratings?.bangumi) else null,
        )
        val hasAnyRating = ratings.tmdb != null || ratings.imdb != null ||
            ratings.douban != null || ratings.RT != null || ratings.bangumi != null

        if (base == null && !hasAnyRating) return null

        val mergedBase = base ?: AggregatedMetadata(
            title = doubanMovie?.title?.takeIf { it.isNotBlank() } ?: searchTitle,
            originalTitle = imdbTitle?.originalTitle ?: imdbTitle?.name,
            year = year ?: doubanMovie?.year ?: imdbTitle?.year ?: bangumiSubject?.year,
            posterUrl = doubanMovie?.poster ?: imdbTitle?.posterUrl,
            genres = doubanMovie?.genres?.ifEmpty { imdbTitle?.genres.orEmpty() }.orEmpty(),
        )
        return mergedBase.copy(
            ratings = ratings,
            externalIds = ExternalIds(
                tmdb = knownTmdbId ?: mergedBase.externalIds.tmdb,
                imdb = knownImdbId ?: imdbTitle?.tt ?: mergedBase.externalIds.imdb,
                douban = knownDoubanId ?: doubanMovie?.id ?: mergedBase.externalIds.douban,
                bangumi = bangumiSubject?.id ?: mergedBase.externalIds.bangumi,
            ),
        )
    }

    private suspend fun fetchCachedImdb(
        key: String,
        knownImdbId: String?,
        originalTitle: String?,
        searchTitle: String,
        title: String,
        year: Int?,
        isTv: Boolean?,
    ): ImdbProvider.ImdbTitle? = fetchCached(
        provider = PROVIDER_RATING_IMDB,
        key = key,
        decodeFn = { raw ->
            runCatching { json.decodeFromString(CachedImdbEntry.serializer(), raw).toImdbTitle() }.getOrNull()
        },
    ) {
        val (fetched, hadTransientFailure) = trackHttpAttempt {
            var tt = knownImdbId?.takeIf { it.startsWith("tt") }
            if (tt == null && !originalTitle.isNullOrBlank()) {
                tt = imdb.searchId(originalTitle, year, isTv)
                currentCoroutineContext().ensureActive()
            }
            if (tt == null) {
                tt = imdb.searchId(searchTitle, year, isTv)
                currentCoroutineContext().ensureActive()
            }
            if (tt == null && searchTitle != title) {
                tt = imdb.searchId(title, year, isTv)
                currentCoroutineContext().ensureActive()
            }
            tt?.let { imdb.byId(it) }
        }
        if (fetched != null) {
            val (soft, hard) = ratingTtlPair(fetched.year ?: year)
            val dto = CachedImdbEntry(fetched.tt, fetched.name, fetched.originalTitle, fetched.rating, fetched.year, fetched.posterUrl, fetched.genres)
            storeHit(PROVIDER_RATING_IMDB, key, json.encodeToString(CachedImdbEntry.serializer(), dto), soft, hard)
        } else if (!hadTransientFailure) {
            storeNegative(PROVIDER_RATING_IMDB, key, CachePolicy.RATING_MISS_TTL_MS)
        }
        fetched
    }

    private suspend fun fetchCachedDouban(
        key: String,
        knownDoubanId: String?,
        knownImdbId: String?,
        title: String,
        searchTitle: String,
        originalTitle: String?,
        year: Int?,
        isTv: Boolean?,
    ): DoubanProvider.DoubanMovie? = fetchCached(
        provider = PROVIDER_RATING_DOUBAN,
        key = key,
        decodeFn = { raw ->
            runCatching { json.decodeFromString(CachedDoubanEntry.serializer(), raw).toDoubanMovie() }.getOrNull()
        },
    ) {
        val (fetched, hadTransientFailure) = trackHttpAttempt {
            when {
                !knownDoubanId.isNullOrBlank() ->
                    douban.detail(knownDoubanId, isTv = isTv == true)
                !knownImdbId.isNullOrBlank() && knownImdbId.startsWith("tt", ignoreCase = true) -> {
                    var res = douban.searchByImdbId(knownImdbId, year = year, isTv = isTv)
                    currentCoroutineContext().ensureActive()
                    if (res == null) {
                        res = douban.search(title, year = year, isTv = isTv)
                        currentCoroutineContext().ensureActive()
                    }
                    if (res == null && searchTitle != title) {
                        res = douban.search(searchTitle, year = year, isTv = isTv)
                    }
                    res
                }
                else -> {
                    var res = douban.search(title, year = year, isTv = isTv)
                    currentCoroutineContext().ensureActive()
                    if (res == null && searchTitle != title) {
                        res = douban.search(searchTitle, year = year, isTv = isTv)
                        currentCoroutineContext().ensureActive()
                    }
                    if (res == null && !originalTitle.isNullOrBlank() && originalTitle != title && originalTitle != searchTitle) {
                        res = douban.search(originalTitle, year = year, isTv = isTv)
                    }
                    res
                }
            }
        }
        if (fetched != null) {
            val (soft, hard) = ratingTtlPair(fetched.year ?: year)
            val dto = CachedDoubanEntry(fetched.id, fetched.title, fetched.rating, fetched.year, fetched.poster, fetched.genres)
            storeHit(PROVIDER_RATING_DOUBAN, key, json.encodeToString(CachedDoubanEntry.serializer(), dto), soft, hard)
        } else if (!hadTransientFailure) {
            storeNegative(PROVIDER_RATING_DOUBAN, key, CachePolicy.RATING_MISS_TTL_MS)
        }
        fetched
    }

    private suspend fun fetchCachedDoubanByTt(
        key: String,
        tt: String,
        year: Int?,
        isTv: Boolean?,
    ): DoubanProvider.DoubanMovie? = fetchCached(
        provider = PROVIDER_RATING_DOUBAN,
        key = key,
        decodeFn = { raw ->
            runCatching { json.decodeFromString(CachedDoubanEntry.serializer(), raw).toDoubanMovie() }.getOrNull()
        },
    ) {
        val (fetched, hadTransientFailure) = trackHttpAttempt {
            douban.searchByImdbId(tt, year = year, isTv = isTv)
        }
        if (fetched != null) {
            val (soft, hard) = ratingTtlPair(fetched.year ?: year)
            val dto = CachedDoubanEntry(fetched.id, fetched.title, fetched.rating, fetched.year, fetched.poster, fetched.genres)
            storeHit(PROVIDER_RATING_DOUBAN, key, json.encodeToString(CachedDoubanEntry.serializer(), dto), soft, hard)
        } else if (!hadTransientFailure) {
            storeNegative(PROVIDER_RATING_DOUBAN, key, CachePolicy.RATING_MISS_TTL_MS)
        }
        fetched
    }

    private suspend fun fetchCachedBangumi(
        key: String,
        searchTitle: String,
        year: Int?,
    ): BangumiProvider.BangumiSubject? = fetchCached(
        provider = PROVIDER_RATING_BANGUMI,
        key = key,
        decodeFn = { raw ->
            runCatching { json.decodeFromString(CachedBangumiEntry.serializer(), raw).toBangumiSubject() }.getOrNull()
        },
    ) {
        val (fetched, hadTransientFailure) = trackHttpAttempt {
            bangumi.search(searchTitle, year)
        }
        if (fetched != null) {
            val (soft, hard) = ratingTtlPair(fetched.year ?: year)
            val dto = CachedBangumiEntry(fetched.id, fetched.title, fetched.rating, fetched.year)
            storeHit(PROVIDER_RATING_BANGUMI, key, json.encodeToString(CachedBangumiEntry.serializer(), dto), soft, hard)
        } else if (!hadTransientFailure) {
            storeNegative(PROVIDER_RATING_BANGUMI, key, CachePolicy.RATING_MISS_TTL_MS)
        }
        fetched
    }

    private suspend fun fetchCachedRt(
        key: String,
        englishTitle: String,
        year: Int?,
        isTv: Boolean,
    ): Int? = fetchCached(
        provider = PROVIDER_RATING_RT,
        key = key,
        decodeFn = { raw ->
            runCatching { json.decodeFromString(CachedRtEntry.serializer(), raw).score }.getOrNull()
        },
    ) {
        val (score, hadTransientFailure) = trackHttpAttempt {
            rt.fetchScore(englishTitle, year, isTv = isTv)
        }
        if (score != null) {
            val (soft, hard) = ratingTtlPair(year)
            storeHit(PROVIDER_RATING_RT, key, json.encodeToString(CachedRtEntry.serializer(), CachedRtEntry(score)), soft, hard)
        } else if (!hadTransientFailure) {
            storeNegative(PROVIDER_RATING_RT, key, CachePolicy.RATING_MISS_TTL_MS)
        }
        score
    }

    /** 搜索结果直开详情（搜索页命中 → 详情页）：优先精确 TMDB ID，miss 走标题/Wikipedia+公开评分兜底。 */
    suspend fun fetchHit(
        hit: TmdbProvider.SearchHit,
        enabledRatingSources: Set<String>? = DEFAULT_ENABLED_RATING_SOURCES,
    ): AggregatedMetadata? {
        if (hit.mediaType == "wiki") {
            return fetchForItem(
                title = hit.title,
                year = hit.year,
                isTv = null,
                enabledRatingSources = enabledRatingSources,
            )
        }
        if (hit.id > 0L) {
            return fetchByTmdbId(
                tmdbId = hit.id,
                isTv = hit.mediaType == "tv",
                fallbackTitle = hit.title,
                year = hit.year,
                enabledRatingSources = enabledRatingSources,
            )
        }
        return fetch(hit.title, hit.year, enabledRatingSources = enabledRatingSources)
    }

    /** 拉取演员/导演详情与代表作（TMDB 长期缓存 30d/90d + 24h 负缓存）。 */
    suspend fun fetchPersonDetail(tmdbPersonId: Long?, name: String): TmdbProvider.PersonTmdbDetail? {
        val cleanName = name.trim()
        if (tmdbPersonId == null && cleanName.isEmpty()) return null
        val hasKey = currentTmdbKey().isNotBlank()
        val lang = languageProvider()
        val personKey = "$lang|${tmdbPersonId ?: ""}|${cleanName.lowercase()}"
        return fetchCached(
            provider = PROVIDER_PERSON,
            key = personKey,
            decodeFn = { raw ->
                runCatching { json.decodeFromString(TmdbProvider.PersonTmdbDetail.serializer(), raw) }.getOrNull()
            },
        ) {
            if (!hasKey) return@fetchCached null
            val (detail, hadTransientFailure) = trackHttpAttempt {
                val id = tmdbPersonId ?: tmdb.searchPersonId(cleanName, lang)
                currentCoroutineContext().ensureActive()
                id?.let { tmdb.personDetail(it, lang) }
            }
            if (detail != null) {
                storeHit(
                    PROVIDER_PERSON,
                    personKey,
                    json.encodeToString(TmdbProvider.PersonTmdbDetail.serializer(), detail),
                    CachePolicy.PERSON_DETAIL_SOFT_TTL_MS,
                    CachePolicy.PERSON_DETAIL_HARD_TTL_MS,
                )
            } else if (!hadTransientFailure) {
                storeNegative(PROVIDER_PERSON, personKey, CachePolicy.PERSON_MISS_TTL_MS)
            }
            detail
        }
    }

    private suspend fun <T> fetchCached(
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

    private fun ratingTtlPair(year: Int?): Pair<Long, Long> =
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

    private suspend fun storeHit(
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

    private suspend fun storeNegative(provider: String, key: String, ttlMs: Long) {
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

    internal fun encode(m: AggregatedMetadata): String =
        json.encodeToString(AggregatedMetadata.serializer(), m)

    internal fun decode(s: String): AggregatedMetadata? = runCatching {
        val obj = json.parseToJsonElement(s).jsonObject
        val decoded = json.decodeFromJsonElement(AggregatedMetadata.serializer(), obj)
        // 兼容旧版精简缓存格式：{"title":"...","year":...,"tmdb":...,"imdb":...}
        if (obj["ratings"] == null && (obj["tmdb"] != null || obj["imdb"] != null)) {
            decoded.copy(
                ratings = decoded.ratings.copy(
                    tmdb = (obj["tmdb"] as? JsonPrimitive)?.doubleOrNull ?: decoded.ratings.tmdb,
                    imdb = (obj["imdb"] as? JsonPrimitive)?.doubleOrNull ?: decoded.ratings.imdb,
                ),
            )
        } else {
            decoded
        }
    }.getOrNull()

    companion object {
        internal const val PROVIDER_BASE = "meta_base_v4"
        internal const val PROVIDER_RATING_IMDB = "rating_imdb_v1"
        internal const val PROVIDER_RATING_DOUBAN = "rating_douban_v1"
        internal const val PROVIDER_RATING_RT = "rating_rt_v1"
        internal const val PROVIDER_RATING_BANGUMI = "rating_bgm_v1"
        internal const val PROVIDER_PERSON = "person_tmdb_v1"
        internal const val CACHE_PROVIDER_V3 = PROVIDER_BASE
        internal const val CACHE_PROVIDER_V2 = PROVIDER_BASE
        internal val DEFAULT_ENABLED_RATING_SOURCES: Set<String> =
            AppSettingsStore.parseRatingSources(AppSettingsStore.DEFAULT_RATING_SOURCES)

        private fun isTransientHttpStatus(code: Int): Boolean =
            code == 401 || code == 403 || code == 408 || code == 429 || code >= 500
    }
}
