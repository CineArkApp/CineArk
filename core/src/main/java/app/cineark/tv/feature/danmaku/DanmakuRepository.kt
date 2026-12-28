package app.cineark.tv.feature.danmaku

import app.cineark.tv.core.data.net.restrictCleartextToLan
import app.cineark.tv.core.data.cache.DiskLruFileCache
import app.cineark.tv.core.data.net.withRequestBackoff
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 弹幕仓库门面（仅保留官方开放协议与本地源）：
 * 协调 [DandanPlayClient]、[DanmakuCacheStore]、[DanmakuTitleMatcher] 与 [DanmakuXmlParser]。
 */
class DanmakuRepository(
    http: OkHttpClient = defaultHttp(),
    private val dandanAppId: String = "",
    private val dandanAppSecret: String = "",
    diskCache: DiskLruFileCache? = null,
    clockMs: () -> Long = { System.currentTimeMillis() },
    private val dandanAppIdProvider: (() -> String)? = null,
    private val dandanAppSecretProvider: (() -> String)? = null,
) {
    private val httpClient = http.withRequestBackoff(clockMs)
    private val cacheStore = DanmakuCacheStore(diskCache = diskCache, clockMs = clockMs)
    private val client = DandanPlayClient(
        http = httpClient,
        dandanAppIdProvider = ::resolvedDandanAppId,
        dandanAppSecretProvider = ::resolvedDandanAppSecret,
    )

    private fun resolvedDandanAppId(): String =
        (dandanAppIdProvider?.invoke() ?: dandanAppId).trim()

    private fun resolvedDandanAppSecret(): String =
        (dandanAppSecretProvider?.invoke() ?: dandanAppSecret).trim()

    fun hasDandanCredentials(): Boolean =
        resolvedDandanAppId().isNotBlank() && resolvedDandanAppSecret().isNotBlank()

    /** 清空在线弹幕短周期内存负缓存与在途合并表。 */
    fun clearMemoryCache() = cacheStore.clearMemoryCache()

    data class AnimeMatch(val animeId: String, val animeName: String, val episodeCount: Int)

    internal data class DandanV2Episode(
        val episodeId: String,
        val episodeTitle: String,
    )

    internal data class DandanV2Anime(
        val animeId: String,
        val animeTitle: String,
        val episodes: List<DandanV2Episode>,
        val type: String = "",
        val typeDescription: String = "",
    )

    suspend fun searchAnime(keyword: String): List<AnimeMatch> =
        client.searchAnimeInternal(keyword).matches

    suspend fun searchCandidates(
        keyword: String,
        sourceSetting: String = "弹弹play,仅本地",
        customBaseUrl: String = "",
        episodeHint: Int = 1,
    ): List<DanmakuCandidateAnime> = client.searchCandidates(keyword, sourceSetting, customBaseUrl, episodeHint)

    suspend fun fetchCandidateEpisode(
        candidate: DanmakuCandidateAnime,
        episode: DanmakuCandidateEpisode,
        durationMs: Long = 0L,
    ): DanmakuEpisode = client.fetchCandidateEpisode(candidate, episode, durationMs)

    suspend fun fetchEpisode(animeName: String, episode: Int, durationMs: Long): DanmakuEpisode =
        client.fetchEpisodeInternal(animeName, episode, durationMs).episode

    /** 高层入口：严格优先级短路 `仅本地` > `自定义` > `弹弹play`。 */
    suspend fun fetchForTitle(
        keyword: String,
        episode: Int,
        durationMs: Long,
        sourceSetting: String = "弹弹play,仅本地",
        customBaseUrl: String = "",
        localDanmakuUrls: List<String> = emptyList(),
        streamUrl: String? = null,
        localDanmakuDir: File? = null,
        itemId: String? = null,
        seasonNumber: Int? = null,
        forceRefresh: Boolean = false,
        releaseYear: Int? = null,
        isMovie: Boolean? = null,
        originalTitle: String? = null,
        seasonName: String? = null,
    ): DanmakuEpisode {
        val tokens = sourceSetting.split(',', '，').map { it.trim() }.filter { it.isNotEmpty() }
        val useLocal = tokens.any { it == "仅本地" }
        val useDandan = tokens.isEmpty() || tokens.any { it == "弹弹play" }
        val useCustom = tokens.any { it == "自定义" } && customBaseUrl.trim().startsWith("http", ignoreCase = true)
        if (!useLocal && !useDandan && !useCustom) {
            return DanmakuEpisode("", episode, emptyList())
        }

        if (useLocal) {
            val localItems = withContext(Dispatchers.IO) {
                val localFiles = runCatching {
                    DanmakuCacheStore.findLocalXmlFiles(streamUrl, localDanmakuDir, itemId, keyword, episode, seasonNumber)
                }.getOrDefault(emptyList())
                val fileItems = localFiles.flatMap { file ->
                    runCatching { DanmakuXmlParser.parseDanmakuXml(file.readText(Charsets.UTF_8)) }.getOrDefault(emptyList())
                }
                val remoteLocalItems = localDanmakuUrls
                    .map { it.trim() }
                    .filter { it.startsWith("http", ignoreCase = true) }
                    .distinct()
                    .flatMap { url -> client.fetchLocalUrl(url) }
                fileItems + remoteLocalItems
            }
            if (localItems.isNotEmpty()) {
                return DanmakuEpisode(
                    animeId = "",
                    episode = episode,
                    items = localItems.distinctBy { "${it.timeMs}:${it.text}" }.sortedBy { it.timeMs },
                    sourceLabel = "本地",
                )
            }
        }

        if (!useDandan && !useCustom) {
            return DanmakuEpisode("", episode, emptyList())
        }

        val ddTag = when {
            !useDandan -> ""
            hasDandanCredentials() -> "dd2"
            else -> "dd"
        }
        val customTag = if (useCustom) customBaseUrl.trim().trimEnd('/') else ""
        val movieTag = when (isMovie) {
            true -> "m1"
            false -> "m0"
            null -> "mu"
        }
        val normKw = keyword.trim().lowercase()
        val origTag = originalTitle?.trim()?.lowercase().orEmpty()
        val seasonNameTag = seasonName?.trim()?.lowercase().orEmpty()
        val onlineKey = "dm_v4|$ddTag|${customTag.length}:$customTag|${normKw.length}:$normKw|o:${origTag.length}:$origTag|sn:${seasonNameTag.length}:$seasonNameTag|s${seasonNumber ?: -1}|e$episode|y${releaseYear ?: 0}|$movieTag|d$durationMs"

        val online = cacheStore.getOrLoad(onlineKey, forceRefresh, releaseYear) {
            var anyTransientFailure = false
            var anyAuthFailure = false
            var dandanAuthFailed = false
            var winner: OnlineFetchResult? = null
            if (useCustom) {
                val customRes = client.fetchFromCustomBase(
                    customBaseUrl = customBaseUrl,
                    keyword = keyword,
                    episode = episode,
                    durationMs = durationMs,
                    seasonNumber = seasonNumber,
                    releaseYear = releaseYear,
                    isMovie = isMovie,
                    originalTitle = originalTitle,
                    seasonName = seasonName,
                )
                if (customRes.items.isNotEmpty()) {
                    winner = customRes.copy(sourceLabel = "自定义")
                } else {
                    if (customRes.hadTransientFailure) anyTransientFailure = true
                    if (customRes.hadAuthFailure) anyAuthFailure = true
                }
            }
            if (winner == null && useDandan) {
                val dandanRes = client.fetchFromDandanWithCompat(
                    keyword = keyword,
                    episode = episode,
                    durationMs = durationMs,
                    seasonNumber = seasonNumber,
                    releaseYear = releaseYear,
                    isMovie = isMovie,
                    originalTitle = originalTitle,
                    seasonName = seasonName,
                )
                if (dandanRes.items.isNotEmpty()) {
                    winner = dandanRes.copy(sourceLabel = "弹弹play")
                } else {
                    if (dandanRes.hadTransientFailure) anyTransientFailure = true
                    if (dandanRes.hadAuthFailure) {
                        anyAuthFailure = true
                        dandanAuthFailed = true
                    }
                }
            }
            val statusMessage = if (winner == null) {
                when {
                    dandanAuthFailed && !hasDandanCredentials() ->
                        "弹弹play 需配置 AppId/Secret 或启用自定义源"
                    anyAuthFailure ->
                        "弹幕源鉴权失败（401/403），请检查配置"
                    else -> null
                }
            } else null
            val res = winner ?: OnlineFetchResult(
                items = emptyList(),
                hadTransientFailure = anyTransientFailure,
                hadAuthFailure = anyAuthFailure,
                statusMessage = statusMessage,
            )
            res to anyTransientFailure
        }
        return DanmakuEpisode(
            animeId = online.animeId,
            episode = episode,
            items = online.items.distinctBy { "${it.timeMs}:${it.text}" }.sortedBy { it.timeMs },
            matchedTitle = online.matchedTitle,
            matchedEpisodeTitle = online.matchedEpisodeTitle,
            sourceLabel = online.sourceLabel,
            statusMessage = online.statusMessage,
        )
    }

    internal suspend fun fetchFromDandanV2(
        rootUrl: String,
        keyword: String,
        episode: Int,
        appId: String = resolvedDandanAppId(),
        appSecret: String = resolvedDandanAppSecret(),
        seasonNumber: Int? = null,
        releaseYear: Int? = null,
        isMovie: Boolean? = null,
        originalTitle: String? = null,
        seasonName: String? = null,
    ): List<Danmaku> = client.fetchFromDandanV2Internal(
        rootUrl = rootUrl,
        keyword = keyword,
        episode = episode,
        appId = appId,
        appSecret = appSecret,
        matchKeyword = keyword,
        seasonNumber = seasonNumber,
        releaseYear = releaseYear,
        isMovie = isMovie,
        originalTitle = originalTitle,
        seasonName = seasonName,
    ).items

    companion object {
        internal const val MIN_ANIME_MATCH_SCORE = DanmakuTitleMatcher.MIN_ANIME_MATCH_SCORE

        internal fun extractSeasonSubtitle(baseTitle: String, seasonName: String?): String? =
            DanmakuTitleMatcher.extractSeasonSubtitle(baseTitle, seasonName)

        internal fun parseChineseNumber(raw: String): Int? =
            DanmakuTitleMatcher.parseChineseNumber(raw)

        internal fun buildSeasonQueryVariants(rawKeyword: String, seasonNumber: Int?, seasonName: String? = null): List<String> =
            DanmakuTitleMatcher.buildSeasonQueryVariants(rawKeyword, seasonNumber, seasonName)

        internal fun buildOnlineQueryPlan(keyword: String, originalTitle: String? = null, seasonNumber: Int? = null, seasonName: String? = null): List<String> =
            DanmakuTitleMatcher.buildOnlineQueryPlan(keyword, originalTitle, seasonNumber, seasonName)

        internal fun encodeBase64(bytes: ByteArray): String = DanmakuXmlParser.encodeBase64(bytes)

        internal fun buildDandanV2Headers(appId: String, appSecret: String, apiPath: String, timestampSec: Long): Map<String, String> =
            DanmakuXmlParser.buildDandanV2Headers(appId, appSecret, apiPath, timestampSec)

        internal fun parseDandanV2Comments(rawJson: String): List<Danmaku> =
            DanmakuXmlParser.parseDandanV2Comments(rawJson)

        internal fun decodeXmlResponseBytes(bytes: ByteArray, contentEncoding: String?): String =
            DanmakuXmlParser.decodeXmlResponseBytes(bytes, contentEncoding)

        internal fun normalizeCustomApiRoot(raw: String): String =
            DanmakuTitleMatcher.normalizeCustomApiRoot(raw)

        internal fun stripPlatformSourceTags(title: String): String =
            DanmakuTitleMatcher.stripPlatformSourceTags(title)

        internal fun cleanSearchKeyword(raw: String): String =
            DanmakuTitleMatcher.cleanSearchKeyword(raw)

        internal fun extractYear(title: String): Int? =
            DanmakuTitleMatcher.extractYear(title)

        internal fun extractSeasonNumber(title: String, baseTitleHint: String? = null): Int? =
            DanmakuTitleMatcher.extractSeasonNumber(title, baseTitleHint)

        internal fun isPromoExtraEpisode(title: String): Boolean =
            DanmakuTitleMatcher.isPromoExtraEpisode(title)

        internal fun isSpecialOrExtraEpisode(title: String): Boolean =
            DanmakuTitleMatcher.isSpecialOrExtraEpisode(title)

        internal fun extractExplicitEpisodeNumber(title: String): Int? =
            DanmakuTitleMatcher.extractExplicitEpisodeNumber(title)

        internal fun extractEpisodeNumber(title: String): Int? =
            DanmakuTitleMatcher.extractEpisodeNumber(title)

        internal fun extractSpecialEpisodeNumber(title: String): Int? =
            DanmakuTitleMatcher.extractSpecialEpisodeNumber(title)

        internal fun pickDandanV2Episode(
            episodes: List<DandanV2Episode>,
            episode: Int,
            seasonNumber: Int? = null,
            isMovie: Boolean = false,
            isStandaloneSpecialAnime: Boolean = false,
        ): DandanV2Episode? = DanmakuTitleMatcher.pickDandanV2Episode(episodes, episode, seasonNumber, isMovie, isStandaloneSpecialAnime)

        internal fun pickBestV3AnimeMatch(
            matches: List<AnimeMatch>,
            keyword: String,
            episode: Int,
            seasonNumber: Int? = null,
            releaseYear: Int? = null,
            isMovie: Boolean? = null,
            originalTitle: String? = null,
            seasonName: String? = null,
        ): AnimeMatch? = DanmakuTitleMatcher.pickBestV3AnimeMatch(matches, keyword, episode, seasonNumber, releaseYear, isMovie, originalTitle, seasonName)

        internal fun scoreDanmakuTitle(query: String, candidateTitle: String): Int =
            DanmakuTitleMatcher.scoreDanmakuTitle(query, candidateTitle)

        internal fun scoreDanmakuTitle(
            query: String,
            candidateTitle: String,
            seasonNumber: Int? = null,
            releaseYear: Int? = null,
            candidateType: String = "",
            candidateTypeDescription: String = "",
            isMovie: Boolean? = null,
            candidateEpisodeCount: Int? = null,
            originalTitle: String? = null,
            seasonName: String? = null,
        ): Int = DanmakuTitleMatcher.scoreDanmakuTitle(
            query, candidateTitle, seasonNumber, releaseYear, candidateType,
            candidateTypeDescription, isMovie, candidateEpisodeCount, originalTitle, seasonName,
        )

        internal fun parseDanmakuXml(xml: String): List<Danmaku> = DanmakuXmlParser.parseDanmakuXml(xml)

        internal fun findLocalXmlFiles(
            streamUrl: String?,
            localDanmakuDir: File?,
            itemId: String?,
            keyword: String,
            episode: Int,
            seasonNumber: Int? = null,
        ): List<File> = DanmakuCacheStore.findLocalXmlFiles(streamUrl, localDanmakuDir, itemId, keyword, episode, seasonNumber)

        fun defaultHttp() = OkHttpClient.Builder()
            .restrictCleartextToLan()
            .connectTimeout(8, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()
    }
}
