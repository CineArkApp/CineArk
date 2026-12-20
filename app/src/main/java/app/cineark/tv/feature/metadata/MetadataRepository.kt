package app.cineark.tv.feature.metadata

import app.cineark.tv.core.data.cache.db.MetadataCache
import app.cineark.tv.core.data.cache.db.MetadataCacheDao
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.metadata.providers.BangumiProvider
import app.cineark.tv.feature.metadata.providers.DoubanProvider
import app.cineark.tv.feature.metadata.providers.ImdbProvider
import app.cineark.tv.feature.metadata.providers.RottenTomatoesProvider
import app.cineark.tv.feature.metadata.providers.TmdbProvider
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient

/**
 * 元数据仓库：多源聚合 + Room 缓存（ContentCacheDatabase）。
 * - 主信息：TMDB（有 Key 时）→ Wikipedia 摘要兜底（无 Key 时）。
 * - 评分来源按 `enabledRatingSources` 并发拉取（默认遵循 `AppSettingsStore.DEFAULT_RATING_SOURCES`）：
 *   默认开启 TMDB / Bangumi / 媒体库；IMDb / 豆瓣 / 烂番茄为可选源，按需开启后拉取。
 */
class MetadataRepository(
    private val cache: MetadataCacheDao,
    private val http: OkHttpClient = OkHttpClient(),
    private val tmdbKeyProvider: () -> String = { "" },
    private val languageProvider: () -> String = { "zh-CN" },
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

    private val tmdb = TmdbProvider(http, tmdbKeyProvider)
    private val imdb = ImdbProvider(http)
    private val douban = DoubanProvider(http)
    private val rt = RottenTomatoesProvider(http)
    private val bangumi = BangumiProvider(http)

    internal fun currentTmdbKey(): String = tmdbKeyProvider().trim()

    /** 关键词搜索候选（TMDB，无 Key 走 Wikipedia）。供搜索页使用。 */
    suspend fun search(query: String): List<TmdbProvider.SearchHit> = tmdb.searchMovies(query)

    /** 详情页与 Hero 主入口：始终按用户勾选的评分来源并发聚合（豆瓣/IMDb/烂番茄/Bangumi/TMDB）。 */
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
        val sourcesTag = enabledRatingSources?.sorted()?.joinToString(",") ?: "ALL"
        val cacheKey = "$kindTag|${tmdbId ?: ""}|${imdbId ?: ""}|${doubanId ?: ""}|$cleanTitle|${year ?: ""}|$sourcesTag"
        cached(CACHE_PROVIDER_V2, cacheKey)?.let(::decode)?.let { return it }

        val wantTmdb = enabledRatingSources == null || "TMDB" in enabledRatingSources
        val lang = languageProvider()
        val tmdbBase = when {
            tmdbId != null -> tmdb.detail(tmdbId, isTv = isTv == true, language = lang)
            isTv == true -> {
                val id = tmdb.search(cleanTitle, year, isTv = true, language = lang)
                if (id != null) tmdb.detail(id, isTv = true, language = lang) else null
            }
            isTv == false -> {
                val id = tmdb.search(cleanTitle, year, isTv = false, language = lang)
                if (id != null) tmdb.detail(id, isTv = false, language = lang) else null
            }
            else -> {
                val movieId = tmdb.search(cleanTitle, year, isTv = false, language = lang)
                if (movieId != null) {
                    tmdb.detail(movieId, isTv = false, language = lang)
                } else {
                    val tvId = tmdb.search(cleanTitle, year, isTv = true, language = lang)
                    if (tvId != null) tmdb.detail(tvId, isTv = true, language = lang) else null
                }
            }
        }
        val base = tmdbBase ?: tmdb.wikipediaSummary(cleanTitle)
        val merged = enrichWithPublicRatings(
            base = base,
            title = cleanTitle,
            year = year,
            isTv = isTv,
            knownTmdbId = tmdbId?.toString() ?: base?.externalIds?.tmdb,
            knownImdbId = imdbId ?: base?.externalIds?.imdb,
            knownDoubanId = doubanId ?: base?.externalIds?.douban,
            genres = genres + base?.genres.orEmpty(),
            originalTitle = originalTitle ?: base?.originalTitle,
            enabledRatingSources = enabledRatingSources,
            keepTmdbRating = wantTmdb,
        )
        if (merged != null) {
            cache.put(MetadataCache(CACHE_PROVIDER_V2, cacheKey, encode(merged)))
        }
        return merged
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
            app.cineark.tv.feature.metadata.providers.RottenTomatoesProvider.toSlug(searchTitle) == null

        val (imdbTitle, doubanMovie, bangumiSubject) = coroutineScope {
            val imdbDef = async {
                if (!wantImdb && !needImdbForRtSlug) return@async null
                runCatching {
                    val tt = knownImdbId?.takeIf { it.startsWith("tt") }
                        ?: originalTitle?.takeIf { it.isNotBlank() }?.let { imdb.searchId(it, year, isTv) }
                        ?: imdb.searchId(searchTitle, year, isTv)
                        ?: if (searchTitle != title) imdb.searchId(title, year, isTv) else null
                    tt?.let { imdb.byId(it) }
                }.getOrNull()
            }
            val doubanDef = async {
                if (!wantDouban) return@async null
                runCatching {
                    when {
                        !knownDoubanId.isNullOrBlank() ->
                            douban.detail(knownDoubanId, isTv = isTv == true)
                        !knownImdbId.isNullOrBlank() && knownImdbId.startsWith("tt", ignoreCase = true) ->
                            douban.searchByImdbId(knownImdbId, year = year, isTv = isTv)
                                ?: douban.search(title, year = year, isTv = isTv)
                                ?: if (searchTitle != title) douban.search(searchTitle, year = year, isTv = isTv) else null
                        else ->
                            douban.search(title, year = year, isTv = isTv)
                                ?: if (searchTitle != title) douban.search(searchTitle, year = year, isTv = isTv) else null
                                ?: originalTitle?.takeIf { it.isNotBlank() && it != title && it != searchTitle }
                                    ?.let { douban.search(it, year = year, isTv = isTv) }
                    }
                }.getOrNull()
            }
            val bgmDef = async {
                if (wantBangumi) {
                    runCatching { bangumi.search(searchTitle, year) }.getOrNull()
                } else null
            }
            val imdbTitleRes = imdbDef.await()
            var doubanRes = doubanDef.await()
            // 初始无 IMDb ID 且标题未命中豆瓣时，若 IMDb 搜索已解析出 tt ID，再用精确 tt ID 二次匹配豆瓣。
            if (wantDouban && doubanRes == null && knownDoubanId.isNullOrBlank() && knownImdbId.isNullOrBlank()) {
                val resolvedTt = imdbTitleRes?.tt?.takeIf { it.startsWith("tt", ignoreCase = true) }
                if (resolvedTt != null) {
                    doubanRes = runCatching {
                        douban.searchByImdbId(resolvedTt, year = year, isTv = isTv)
                    }.getOrNull()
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
            runCatching {
                rt.fetchScore(englishTitle, year ?: imdbTitle?.year, isTv = isTv == true)
            }.getOrNull()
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

    /** 拉取演员/导演详情与代表作（TMDB 兜底）。 */
    suspend fun fetchPersonDetail(tmdbPersonId: Long?, name: String): TmdbProvider.PersonTmdbDetail? {
        val lang = languageProvider()
        val id = tmdbPersonId ?: tmdb.searchPersonId(name, lang) ?: return null
        return tmdb.personDetail(id, lang)
    }

    private suspend fun cached(provider: String, key: String): String? {
        val e = cache.get(provider, key) ?: return null
        return if (System.currentTimeMillis() - e.cachedAt < e.ttlMs) e.payload else null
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
        internal const val CACHE_PROVIDER_V3 = "meta_v3"
        internal const val CACHE_PROVIDER_V2 = CACHE_PROVIDER_V3
        internal val DEFAULT_ENABLED_RATING_SOURCES: Set<String> =
            AppSettingsStore.parseRatingSources(AppSettingsStore.DEFAULT_RATING_SOURCES)
    }
}
