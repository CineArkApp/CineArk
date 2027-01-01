package app.cineark.tv.feature.metadata

import app.cineark.tv.core.data.net.restrictCleartextToLan
import app.cineark.tv.core.data.cache.CachePolicy
import app.cineark.tv.core.data.cache.db.MetadataCacheDao
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.metadata.providers.BangumiProvider
import app.cineark.tv.feature.metadata.providers.DoubanProvider
import app.cineark.tv.feature.metadata.providers.ImdbProvider
import app.cineark.tv.feature.metadata.providers.RottenTomatoesProvider
import app.cineark.tv.feature.metadata.providers.TmdbProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient

/**
 * 元数据仓库门面：协调 [MetadataSwrCache] 与 [MetadataAggregationEngine] 实现分级缓存、SWR 后台刷新与多源评分聚合。
 */
class MetadataRepository(
    private val cache: MetadataCacheDao,
    private val http: OkHttpClient = OkHttpClient.Builder().restrictCleartextToLan().build(),
    private val tmdbKeyProvider: () -> String = { "" },
    private val languageProvider: () -> String = { "zh-CN" },
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val swrScope: CoroutineScope? = null,
) {
    constructor(cache: MetadataCacheDao, tmdbKey: String) : this(cache = cache, tmdbKeyProvider = { tmdbKey })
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

    private val swrCache = MetadataSwrCache(cache = cache, clockMs = clockMs, swrScope = swrScope)
    private val trackedHttp: OkHttpClient = swrCache.buildTrackedHttp(http)

    private val tmdb = TmdbProvider(trackedHttp, tmdbKeyProvider)
    private val imdb = ImdbProvider(trackedHttp)
    private val douban = DoubanProvider(trackedHttp)
    private val rt = RottenTomatoesProvider(trackedHttp)
    private val bangumi = BangumiProvider(trackedHttp)

    private val engine = MetadataAggregationEngine(
        json = json,
        swrCache = swrCache,
        tmdb = tmdb,
        imdb = imdb,
        douban = douban,
        rt = rt,
        bangumi = bangumi,
        clockMs = clockMs,
        encode = ::encode,
        decode = ::decode,
    )

    internal fun currentTmdbKey(): String = tmdbKeyProvider().trim()

    suspend fun search(query: String): List<TmdbProvider.SearchHit> {
        val hits = tmdb.searchMovies(query)
        currentCoroutineContext().ensureActive()
        return hits
    }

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
        val baseKey = "v2|$lang|$sourceMode|$kindTag|${tmdbId ?: ""}|${imdbId ?: ""}|${doubanId ?: ""}|$cleanTitle|${year ?: ""}"

        val base = swrCache.fetchCached(
            provider = PROVIDER_BASE,
            key = baseKey,
            decodeFn = ::decode,
        ) {
            engine.fetchAndStoreBase(baseKey, cleanTitle, year, isTv, tmdbId, lang, hasTmdbKey)
        }

        return engine.enrichWithPublicRatings(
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

    suspend fun fetch(
        title: String,
        year: Int?,
        enabledRatingSources: Set<String>? = DEFAULT_ENABLED_RATING_SOURCES,
    ): AggregatedMetadata? = fetchForItem(title = title, year = year, isTv = null, enabledRatingSources = enabledRatingSources)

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
        title = fallbackTitle, year = year, isTv = isTv, imdbId = imdbId, tmdbId = tmdbId,
        doubanId = doubanId, genres = genres, enabledRatingSources = enabledRatingSources,
    )

    suspend fun fetchHit(
        hit: TmdbProvider.SearchHit,
        enabledRatingSources: Set<String>? = DEFAULT_ENABLED_RATING_SOURCES,
    ): AggregatedMetadata? {
        if (hit.mediaType == "wiki") {
            return fetchForItem(title = hit.title, year = hit.year, isTv = null, enabledRatingSources = enabledRatingSources)
        }
        if (hit.id > 0L) {
            return fetchByTmdbId(tmdbId = hit.id, isTv = hit.mediaType == "tv", fallbackTitle = hit.title, year = hit.year, enabledRatingSources = enabledRatingSources)
        }
        return fetch(hit.title, hit.year, enabledRatingSources = enabledRatingSources)
    }

    suspend fun fetchPersonDetail(tmdbPersonId: Long?, name: String): TmdbProvider.PersonTmdbDetail? {
        val cleanName = name.trim()
        if (tmdbPersonId == null && cleanName.isEmpty()) return null
        val hasKey = currentTmdbKey().isNotBlank()
        val lang = languageProvider()
        val personKey = "$lang|${tmdbPersonId ?: ""}|${cleanName.lowercase()}"
        return swrCache.fetchCached(
            provider = PROVIDER_PERSON,
            key = personKey,
            decodeFn = { raw ->
                runCatching { json.decodeFromString(TmdbProvider.PersonTmdbDetail.serializer(), raw) }.getOrNull()
            },
        ) {
            if (!hasKey) return@fetchCached null
            val (detail, hadTransientFailure) = swrCache.trackHttpAttempt {
                val id = tmdbPersonId ?: tmdb.searchPersonId(cleanName, lang)
                currentCoroutineContext().ensureActive()
                id?.let { tmdb.personDetail(it, lang) }
            }
            if (detail != null) {
                swrCache.storeHit(
                    PROVIDER_PERSON,
                    personKey,
                    json.encodeToString(TmdbProvider.PersonTmdbDetail.serializer(), detail),
                    CachePolicy.PERSON_DETAIL_SOFT_TTL_MS,
                    CachePolicy.PERSON_DETAIL_HARD_TTL_MS,
                )
            } else if (!hadTransientFailure) {
                swrCache.storeNegative(PROVIDER_PERSON, personKey, CachePolicy.PERSON_MISS_TTL_MS)
            }
            detail
        }
    }

    /** 取消所有进行中的 SWR 后台刷新任务。 */
    fun cancelInFlightSwr() = swrCache.cancelInFlightSwr()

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
