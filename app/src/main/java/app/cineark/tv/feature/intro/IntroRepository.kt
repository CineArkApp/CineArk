package app.cineark.tv.feature.intro

import app.cineark.tv.core.data.cache.CachePolicy
import app.cineark.tv.core.data.cache.db.MetadataCache
import app.cineark.tv.core.data.cache.db.MetadataCacheDao
import app.cineark.tv.feature.intro.providers.AniSkipProvider
import app.cineark.tv.feature.intro.providers.IntroDbProvider
import app.cineark.tv.feature.intro.providers.SeekrProvider
import app.cineark.tv.feature.intro.providers.TheOtherDbProvider
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient

/**
 * 片头片尾统一聚合仓库：
 * 优先级（高 → 低）：本地手动(manual) > 服务器标记(server) > 内嵌章节(chapter) > ASS歌词样式(ass_style)
 *                    > TheIntroDB v4(introdb) > AniSkip v2(aniskip) > TheOtherDB(theotherdb) > Seekr(seekr)。
 */
class IntroRepository(
    private val http: OkHttpClient = OkHttpClient(),
    private val cache: MetadataCacheDao? = null,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val introDb: IntroDbProvider = IntroDbProvider(http),
    private val aniSkip: AniSkipProvider = AniSkipProvider(http, cache = cache, clockMs = clockMs),
    private val otherDb: TheOtherDbProvider = TheOtherDbProvider(http),
    private val seekr: SeekrProvider = SeekrProvider(http),
) {
    private val json = Json { ignoreUnknownKeys = true }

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
                            val key = "v4|${req.tvdbId.orEmpty()}|${req.tmdbId.orEmpty()}|${req.imdbId.orEmpty()}|s${req.seasonNumber ?: ""}|e${req.episodeNumber ?: ""}"
                            add(
                                async {
                                    cachedCloudSegments(PROVIDER_INTRODB, key) {
                                        introDb.mediaSegments(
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
                        if (!req.anilistId.isNullOrBlank()) {
                            add(async { cachedCloudSegments(PROVIDER_INTRODB, "ani|${req.anilistId}|0") { introDb.intros(req.anilistId, 0) } })
                            add(async { cachedCloudSegments(PROVIDER_INTRODB, "ani|${req.anilistId}|1") { introDb.intros(req.anilistId, 1) } })
                        }
                    }
                    if (isEnabled("aniskip") && req.episodeNumber != null && req.episodeNumber > 0) {
                        val canQueryAniSkip = !req.malId.isNullOrBlank() ||
                            !req.anilistId.isNullOrBlank() ||
                            (req.isAnimeHint && !req.title.isNullOrBlank())
                        if (canQueryAniSkip) {
                            val key = "as|${req.malId.orEmpty()}|${req.anilistId.orEmpty()}|${req.title.orEmpty().trim().lowercase()}|e${req.episodeNumber}"
                            add(
                                async {
                                    cachedCloudSegments(PROVIDER_ANISKIP, key) {
                                        aniSkip.skipTimes(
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
                        add(async { cachedCloudSegments(PROVIDER_OTHERDB, "op|${req.itemId}") { otherDb.introMap(req.itemId, IntroKind.OP) } })
                        add(async { cachedCloudSegments(PROVIDER_OTHERDB, "ed|${req.itemId}") { otherDb.introMap(req.itemId, IntroKind.ED) } })
                    }
                    if (isEnabled("seekr") && !req.fileHash.isNullOrBlank() && req.durationMs > 0L) {
                        val key = "sk|${req.fileHash}|${req.durationMs}"
                        add(async { cachedCloudSegments(PROVIDER_SEEKR, key) { seekr.skipPoints(req.fileHash, req.durationMs) } })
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
        val dao = cache
        if (dao != null) {
            val now = clockMs()
            val entry = runCatching { dao.get(provider, key) }.getOrNull()
            if (entry != null && now < entry.expireAt) {
                if (entry.isNegative) return emptyList()
                val decoded = runCatching {
                    json.decodeFromString(CachedIntroPayload.serializer(), entry.payload).segments
                }.getOrNull()
                if (decoded != null) return decoded
            }
        }
        val fetched = fetcher()
        if (dao != null) {
            val writeNow = clockMs()
            val entry = if (fetched.isNotEmpty()) {
                MetadataCache(
                    provider = provider,
                    key = key,
                    payload = json.encodeToString(CachedIntroPayload.serializer(), CachedIntroPayload(fetched)),
                    cachedAt = writeNow,
                    ttlMs = CachePolicy.INTRO_HIT_SOFT_TTL_MS,
                    staleAt = writeNow + CachePolicy.INTRO_HIT_SOFT_TTL_MS,
                    expireAt = writeNow + CachePolicy.INTRO_HIT_HARD_TTL_MS,
                    isNegative = false,
                )
            } else {
                MetadataCache(
                    provider = provider,
                    key = key,
                    payload = "",
                    cachedAt = writeNow,
                    ttlMs = CachePolicy.INTRO_MISS_TTL_MS,
                    staleAt = writeNow + CachePolicy.INTRO_MISS_TTL_MS,
                    expireAt = writeNow + CachePolicy.INTRO_MISS_TTL_MS,
                    isNegative = true,
                )
            }
            runCatching { dao.put(entry) }
        }
        return fetched
    }

    companion object {
        internal const val PROVIDER_INTRODB = "intro_introdb_v1"
        internal const val PROVIDER_ANISKIP = "intro_aniskip_v1"
        internal const val PROVIDER_OTHERDB = "intro_otherdb_v1"
        internal const val PROVIDER_SEEKR = "intro_seekr_v1"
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
