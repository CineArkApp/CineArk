package app.cineark.tv.feature.metadata

import app.cineark.tv.core.data.cache.CachePolicy
import app.cineark.tv.feature.metadata.providers.BangumiProvider
import app.cineark.tv.feature.metadata.providers.DoubanProvider
import app.cineark.tv.feature.metadata.providers.ImdbProvider
import app.cineark.tv.feature.metadata.providers.RottenTomatoesProvider
import app.cineark.tv.feature.metadata.providers.TmdbProvider
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal class MetadataAggregationEngine(
    private val json: Json,
    private val swrCache: MetadataSwrCache,
    private val tmdb: TmdbProvider,
    private val imdb: ImdbProvider,
    private val douban: DoubanProvider,
    private val rt: RottenTomatoesProvider,
    private val bangumi: BangumiProvider,
    private val clockMs: () -> Long,
    private val encode: (AggregatedMetadata) -> String,
    private val decode: (String) -> AggregatedMetadata?,
) {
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


    internal suspend fun fetchAndStoreBase(
        baseKey: String,
        cleanTitle: String,
        year: Int?,
        isTv: Boolean?,
        tmdbId: Long?,
        lang: String,
        hasTmdbKey: Boolean,
    ): AggregatedMetadata? {
        val (tmdbBase, tmdbTransientFailure) = if (hasTmdbKey) {
            swrCache.trackHttpAttempt {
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
            swrCache.storeHit(MetadataRepository.PROVIDER_BASE, baseKey, encode(tmdbBase), softTtl, hardTtl)
            return tmdbBase
        }
        // TMDB 瞬态异常（网络/超时/5xx/429/401/403）时不写负缓存，也不把降级结果写入 tmdb 缓存键。
        if (tmdbTransientFailure) {
            return null
        }
        val (wikiBase, wikiTransientFailure) = swrCache.trackHttpAttempt {
            tmdb.wikipediaSummary(cleanTitle)
        }
        if (wikiBase != null) {
            swrCache.storeHit(
                MetadataRepository.PROVIDER_BASE,
                baseKey,
                encode(wikiBase),
                CachePolicy.WIKI_BASE_SOFT_TTL_MS,
                CachePolicy.WIKI_BASE_HARD_TTL_MS,
            )
            return wikiBase
        }
        if (!wikiTransientFailure) {
            swrCache.storeNegative(MetadataRepository.PROVIDER_BASE, baseKey, CachePolicy.METADATA_MISS_TTL_MS)
        }
        return null
    }


    internal suspend fun enrichWithPublicRatings(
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

        val imdbKey = "v2|$kindTag|${knownImdbId.orEmpty()}|${originalTitle.orEmpty()}|$searchTitle|${year ?: ""}"
        val doubanKey = "v2|$kindTag|${knownDoubanId.orEmpty()}|${knownImdbId.orEmpty()}|$title|$searchTitle|${year ?: ""}"
        val bangumiKey = "$searchTitle|${year ?: ""}"

        val skipFuzzyImdbForCjkVariety = knownImdbId.isNullOrBlank() &&
            isLikelyCjkVarietyShow(genres = genres, title = searchTitle, originalTitle = originalTitle)
        val (imdbTitle, doubanMovie, bangumiSubject) = coroutineScope {
            val imdbDef = async {
                if ((!wantImdb && !needImdbForRtSlug) || skipFuzzyImdbForCjkVariety) return@async null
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
                    val ttKey = "v2|$kindTag||$resolvedTt|$title|$searchTitle|${year ?: ""}"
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
        val hasAnyIdentity = doubanMovie != null || imdbTitle != null || bangumiSubject != null

        if (base == null && !hasAnyRating && !hasAnyIdentity) return null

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
    ): ImdbProvider.ImdbTitle? = swrCache.fetchCached(
        provider = MetadataRepository.PROVIDER_RATING_IMDB,
        key = key,
        decodeFn = { raw ->
            runCatching { json.decodeFromString(CachedImdbEntry.serializer(), raw).toImdbTitle() }.getOrNull()
        },
    ) {
        val (fetched, hadTransientFailure) = swrCache.trackHttpAttempt {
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
            val (soft, hard) = swrCache.ratingTtlPair(fetched.year ?: year)
            val dto = CachedImdbEntry(fetched.tt, fetched.name, fetched.originalTitle, fetched.rating, fetched.year, fetched.posterUrl, fetched.genres)
            swrCache.storeHit(MetadataRepository.PROVIDER_RATING_IMDB, key, json.encodeToString(CachedImdbEntry.serializer(), dto), soft, hard)
        } else if (!hadTransientFailure) {
            swrCache.storeNegative(MetadataRepository.PROVIDER_RATING_IMDB, key, CachePolicy.RATING_MISS_TTL_MS)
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
    ): DoubanProvider.DoubanMovie? = swrCache.fetchCached(
        provider = MetadataRepository.PROVIDER_RATING_DOUBAN,
        key = key,
        decodeFn = { raw ->
            runCatching { json.decodeFromString(CachedDoubanEntry.serializer(), raw).toDoubanMovie() }.getOrNull()
        },
    ) {
        val (fetched, hadTransientFailure) = swrCache.trackHttpAttempt {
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
            val (soft, hard) = swrCache.ratingTtlPair(fetched.year ?: year)
            val dto = CachedDoubanEntry(fetched.id, fetched.title, fetched.rating, fetched.year, fetched.poster, fetched.genres)
            swrCache.storeHit(MetadataRepository.PROVIDER_RATING_DOUBAN, key, json.encodeToString(CachedDoubanEntry.serializer(), dto), soft, hard)
        } else if (!hadTransientFailure) {
            swrCache.storeNegative(MetadataRepository.PROVIDER_RATING_DOUBAN, key, CachePolicy.RATING_MISS_TTL_MS)
        }
        fetched
    }

    private suspend fun fetchCachedDoubanByTt(
        key: String,
        tt: String,
        year: Int?,
        isTv: Boolean?,
    ): DoubanProvider.DoubanMovie? = swrCache.fetchCached(
        provider = MetadataRepository.PROVIDER_RATING_DOUBAN,
        key = key,
        decodeFn = { raw ->
            runCatching { json.decodeFromString(CachedDoubanEntry.serializer(), raw).toDoubanMovie() }.getOrNull()
        },
    ) {
        val (fetched, hadTransientFailure) = swrCache.trackHttpAttempt {
            douban.searchByImdbId(tt, year = year, isTv = isTv)
        }
        if (fetched != null) {
            val (soft, hard) = swrCache.ratingTtlPair(fetched.year ?: year)
            val dto = CachedDoubanEntry(fetched.id, fetched.title, fetched.rating, fetched.year, fetched.poster, fetched.genres)
            swrCache.storeHit(MetadataRepository.PROVIDER_RATING_DOUBAN, key, json.encodeToString(CachedDoubanEntry.serializer(), dto), soft, hard)
        } else if (!hadTransientFailure) {
            swrCache.storeNegative(MetadataRepository.PROVIDER_RATING_DOUBAN, key, CachePolicy.RATING_MISS_TTL_MS)
        }
        fetched
    }

    private suspend fun fetchCachedBangumi(
        key: String,
        searchTitle: String,
        year: Int?,
    ): BangumiProvider.BangumiSubject? = swrCache.fetchCached(
        provider = MetadataRepository.PROVIDER_RATING_BANGUMI,
        key = key,
        decodeFn = { raw ->
            runCatching { json.decodeFromString(CachedBangumiEntry.serializer(), raw).toBangumiSubject() }.getOrNull()
        },
    ) {
        val (fetched, hadTransientFailure) = swrCache.trackHttpAttempt {
            bangumi.search(searchTitle, year)
        }
        if (fetched != null) {
            val (soft, hard) = swrCache.ratingTtlPair(fetched.year ?: year)
            val dto = CachedBangumiEntry(fetched.id, fetched.title, fetched.rating, fetched.year)
            swrCache.storeHit(MetadataRepository.PROVIDER_RATING_BANGUMI, key, json.encodeToString(CachedBangumiEntry.serializer(), dto), soft, hard)
        } else if (!hadTransientFailure) {
            swrCache.storeNegative(MetadataRepository.PROVIDER_RATING_BANGUMI, key, CachePolicy.RATING_MISS_TTL_MS)
        }
        fetched
    }

    private suspend fun fetchCachedRt(
        key: String,
        englishTitle: String,
        year: Int?,
        isTv: Boolean,
    ): Int? = swrCache.fetchCached(
        provider = MetadataRepository.PROVIDER_RATING_RT,
        key = key,
        decodeFn = { raw ->
            runCatching { json.decodeFromString(CachedRtEntry.serializer(), raw).score }.getOrNull()
        },
    ) {
        val (score, hadTransientFailure) = swrCache.trackHttpAttempt {
            rt.fetchScore(englishTitle, year, isTv = isTv)
        }
        if (score != null) {
            val (soft, hard) = swrCache.ratingTtlPair(year)
            swrCache.storeHit(MetadataRepository.PROVIDER_RATING_RT, key, json.encodeToString(CachedRtEntry.serializer(), CachedRtEntry(score)), soft, hard)
        } else if (!hadTransientFailure) {
            swrCache.storeNegative(MetadataRepository.PROVIDER_RATING_RT, key, CachePolicy.RATING_MISS_TTL_MS)
        }
        score
    }

    private fun isLikelyCjkVarietyShow(
        genres: List<String>,
        title: String,
        originalTitle: String?,
    ): Boolean {
        val hasCjkTitle = CJK_CHAR_REGEX.containsMatchIn(title)
        val hasLatinOriginal = !originalTitle.isNullOrBlank() && !CJK_CHAR_REGEX.containsMatchIn(originalTitle)
        if (!hasCjkTitle || hasLatinOriginal) return false
        return genres.any { g ->
            val lower = g.trim().lowercase()
            VARIETY_GENRE_KEYWORDS.any { kw -> kw in lower }
        }
    }

    private companion object {
        val CJK_CHAR_REGEX = Regex("[\\u4E00-\\u9FFF]")
        val VARIETY_GENRE_KEYWORDS = listOf("综艺", "真人秀", "脱口秀", "访谈", "选秀", "reality", "talk", "variety", "game show")
    }

}
