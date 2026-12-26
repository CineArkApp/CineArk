package app.cineark.tv.feature.intro

import app.cineark.tv.core.data.cache.db.MetadataCache
import app.cineark.tv.core.data.cache.db.MetadataCacheDao
import app.cineark.tv.core.player.db.IntroManualMark
import app.cineark.tv.core.player.db.buildIntroMarkScopeKey
import app.cineark.tv.feature.intro.providers.AniSkipProvider
import app.cineark.tv.feature.intro.providers.IntroDbProvider
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaChapter
import app.cineark.tv.feature.server.jellyfin.parseJellyfinMediaSegments
import app.cineark.tv.feature.server.jellyfin.parseLegacyIntroSkipper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import app.cineark.tv.feature.server.IntroKind
import app.cineark.tv.feature.server.IntroSegment
import app.cineark.tv.feature.server.IntroLookupRequest

class IntroRepositoryTest {

    private fun mockHttp(onRequest: (Request) -> Pair<Int, String>): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val (code, body) = onRequest(req)
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

    @Test
    fun buildOnlyQueriesSelectedProvidersAndOrdersByPriority() = runBlocking {
        val hitHosts = java.util.concurrent.CopyOnWriteArrayList<String>()
        val http = mockHttp { req ->
            val host = req.url.host
            hitHosts.add(host)
            when {
                host.contains("theotherdb") -> {
                    val isOp = req.url.queryParameter("type") == "op"
                    if (isOp) 200 to """{"segments":[{"start":10000,"end":95000,"label":"Other OP"}]}"""
                    else 200 to """{"segments":[]}"""
                }
                host.contains("introdb") -> {
                    val isOp = req.url.queryParameter("type") == "0"
                    if (isOp) 200 to """{"intros":[{"type":0,"start":10000,"end":90000,"display":"IntroDB OP","confidence":0.9}]}"""
                    else 200 to """{"intros":[]}"""
                }
                host.contains("seekr") -> {
                    200 to """{"points":[{"type":"ed","start":1200000,"end":1290000,"votes":0.85}]}"""
                }
                else -> 404 to "{}"
            }
        }
        val repo = IntroRepository(http)

        // 仅启用 IntroDB 与 Seekr（不请求 TheOtherDB）
        val res = repo.build(
            itemId = "item1",
            anilistId = "ani1",
            fileHash = "hash1",
            durationMs = 1_400_000L,
            preferredSource = "IntroDB,Seekr",
        )
        assertFalse(hitHosts.any { it.contains("theotherdb") })
        assertTrue(hitHosts.any { it.contains("introdb") })
        assertTrue(hitHosts.any { it.contains("seekr") })
        assertEquals(2, res.segments.size)
        assertEquals("introdb", res.segments[0].source)
        assertEquals("seekr", res.segments[1].source)

        // 同起始位置冲突时，优先保留列表靠前的来源
        hitHosts.clear()
        val prioritized = repo.build(
            itemId = "item1",
            anilistId = "ani1",
            fileHash = "hash1",
            durationMs = 1_400_000L,
            preferredSource = "IntroDB,TheOtherDB",
        )
        val op = prioritized.segments.first { it.kind == IntroKind.OP }
        assertEquals("introdb", op.source)
    }

    @Test
    fun buildWithExplicitBlankPreferredSourceSkipsAllRequests() = runBlocking {
        val hitHosts = java.util.concurrent.CopyOnWriteArrayList<String>()
        val http = mockHttp { req ->
            hitHosts.add(req.url.host)
            200 to """{"segments":[{"start":1000,"end":2000}]}"""
        }
        val repo = IntroRepository(http)
        val res = repo.build(itemId = "item1", anilistId = "ani1", fileHash = "h", durationMs = 100_000L, preferredSource = "")
        assertTrue(hitHosts.isEmpty())
        assertTrue(res.segments.isEmpty())
        assertFalse(res.autoSkip)
    }

    @Test
    fun theIntroDbV4ParsesIntroRecapCreditsWithNullEndAndPreview() = runBlocking {
        var capturedUrl = ""
        val http = mockHttp { req ->
            capturedUrl = req.url.toString()
            200 to """
                {
                  "tvdb_id": 81189,
                  "type": "tv",
                  "season": 1,
                  "episode": 1,
                  "intro": [{"start_ms": 228643, "end_ms": 246648}],
                  "recap": [{"start_ms": 10000, "end_ms": 35000}],
                  "credits": [{"start_ms": 3433060, "end_ms": null}],
                  "preview": [{"start_ms": 3500000, "end_ms": 3540000}]
                }
            """.trimIndent()
        }
        val provider = IntroDbProvider(http)
        val segs = provider.mediaSegments(tvdbId = "81189", tmdbId = "1396", season = 1, episode = 1, durationMs = 3_600_000L)
        assertTrue(capturedUrl.contains("/v4/media?tvdb_id=81189&season=1&episode=1"))
        assertEquals(4, segs.size)
        val intro = segs.first { it.label == "片头" }
        assertEquals(228_643L, intro.startMs)
        assertEquals(246_648L, intro.endMs)
        val credits = segs.first { it.label == "片尾" }
        assertEquals(3_433_060L, credits.startMs)
        assertEquals(3_600_000L, credits.endMs)
    }

    @Test
    fun aniSkipResolvesMalIdViaAniListAndParsesSkipTimes() = runBlocking {
        val hitUrls = mutableListOf<String>()
        val http = mockHttp { req ->
            hitUrls += req.url.toString()
            when {
                req.url.host.contains("anilist") -> 200 to """{"data":{"Media":{"idMal":9253}}}"""
                req.url.host.contains("aniskip") -> 200 to """
                    {
                      "found": true,
                      "results": [
                        {"interval":{"startTime":80.054,"endTime":170.054},"skipType":"op"},
                        {"interval":{"startTime":1330.444,"endTime":1420.444},"skipType":"ed"}
                      ]
                    }
                """.trimIndent()
                else -> 404 to "{}"
            }
        }
        val provider = AniSkipProvider(http)
        val segs = provider.skipTimes(title = "Steins;Gate", episode = 2, durationMs = 1_444_000L)
        assertTrue(hitUrls.any { it.contains("graphql.anilist.co") })
        assertTrue(hitUrls.any { it.contains("/v2/skip-times/9253/2") })
        assertEquals(2, segs.size)
        assertEquals(IntroKind.OP, segs[0].kind)
        assertEquals(80_054L, segs[0].startMs)
        assertEquals(170_054L, segs[0].endMs)
        assertEquals(IntroKind.ED, segs[1].kind)
        assertEquals("aniskip", segs[1].source)
    }

    @Test
    fun chapterAndJellyfinParsersExtractMarkersAndKeywords() {
        val chapters = listOf(
            MediaChapter(name = "Cold Open", startMs = 0L),
            MediaChapter(name = "Intro", startMs = 60_000L, markerType = "IntroStart"),
            MediaChapter(name = "Main", startMs = 150_000L, markerType = "IntroEnd"),
            MediaChapter(name = "片尾曲", startMs = 1_300_000L),
        )
        val markerSegs = ChapterIntroParser.parseServerMarkerChapters(chapters, 1_420_000L)
        assertEquals(1, markerSegs.size)
        assertEquals(60_000L, markerSegs[0].startMs)
        assertEquals(150_000L, markerSegs[0].endMs)
        assertEquals("server", markerSegs[0].source)

        val kwSegs = ChapterIntroParser.parseKeywordChapters(chapters, 1_420_000L)
        assertEquals(1, kwSegs.size)
        assertEquals(IntroKind.ED, kwSegs[0].kind)
        assertEquals(1_300_000L, kwSegs[0].startMs)
        assertEquals(1_420_000L, kwSegs[0].endMs)
        assertEquals("chapter", kwSegs[0].source)

        val jfJson = """
            {"Items":[
              {"Type":"Intro","StartTicks":900000000,"EndTicks":1800000000},
              {"Type":"Outro","StartTicks":13200000000,"EndTicks":14400000000}
            ]}
        """.trimIndent()
        val jfSegs = parseJellyfinMediaSegments(jfJson, 1_440_000L)
        assertEquals(2, jfSegs.size)
        assertEquals(90_000L, jfSegs[0].startMs)
        assertEquals(180_000L, jfSegs[0].endMs)
        assertEquals(1_320_000L, jfSegs[1].startMs)

        val legacyJson = """{"Introduction":{"IntroStart":45.5,"IntroEnd":135.5}}"""
        val legacySegs = parseLegacyIntroSkipper(legacyJson, 1_440_000L)
        assertEquals(1, legacySegs.size)
        assertEquals(45_500L, legacySegs[0].startMs)
        assertEquals(135_500L, legacySegs[0].endMs)
    }

    @Test
    fun manualMarkAlignsOutroByEndOffsetAndOverridesAutoSources() = runBlocking {
        val ep = LibraryItem(id = "ep1", name = "第1集", type = ItemType.EPISODE, seriesId = "sr1", parentIndexNumber = 2, indexNumber = 1)
        val scope = buildIntroMarkScopeKey("srvA", ep)
        assertEquals("series:srvA:sr1:s2", scope)

        val mark = IntroManualMark(
            scopeKey = scope,
            title = "测试国产剧",
            introStartMs = 0L,
            introEndMs = 105_000L,
            outroOffsetFromEndMs = 120_000L, // 片尾固定 2 分钟
            outroStartMs = 2_400_000L,
        )
        // 换到一集更长（45 分钟 = 2,700,000ms）时，片尾自动对齐到 2,580,000ms
        val segs = mark.toIntroSegments(durationMs = 2_700_000L)
        assertEquals(2, segs.size)
        assertEquals(105_000L, segs[0].endMs)
        assertEquals(2_580_000L, segs[1].startMs)
        assertEquals(2_700_000L, segs[1].endMs)

        // 手动标记完全覆盖自动源，且不发起公网请求
        var networkCalled = false
        val http = mockHttp {
            networkCalled = true
            200 to "{}"
        }
        val repo = IntroRepository(http)
        val res = repo.build(
            IntroLookupRequest(
                itemId = "ep1",
                tvdbId = "123",
                seasonNumber = 2,
                episodeNumber = 1,
                durationMs = 2_700_000L,
                preferredSource = "本地手动,服务器标记,TheIntroDB",
                manualSegments = segs,
                serverSegments = listOf(IntroSegment(IntroKind.OP, 5_000L, 95_000L, "srv", "server", 0.98f)),
            ),
        )
        assertFalse(networkCalled)
        assertTrue(res.segments.all { it.source == "manual" })
        assertEquals(2, res.segments.size)
    }

    @Test
    fun cloudIntroHitsAndMalIdPersistAndMissesAreNegativeCached() = runBlocking {
        val store = ConcurrentHashMap<Pair<String, String>, MetadataCache>()
        val dao = object : MetadataCacheDao {
            override suspend fun get(p: String, k: String): MetadataCache? = store[p to k]
            override suspend fun put(entry: MetadataCache) { store[entry.provider to entry.key] = entry }
            override suspend fun prune(cutoff: Long) { store.entries.removeIf { it.value.cachedAt < cutoff } }
            override suspend fun pruneExpired(nowMs: Long) { store.entries.removeIf { it.value.expireAt < nowMs } }
            override suspend fun clearProvider(p: String) { store.entries.removeIf { it.key.first == p } }
            override suspend fun clearAllTables() { store.clear() }
        }
        var nowMs = 1_767_225_600_000L
        var networkCalls = 0
        val http = mockHttp { req ->
            networkCalls++
            when {
                req.url.host.contains("anilist") -> 200 to """{"data":{"Media":{"idMal":9253}}}"""
                req.url.host.contains("aniskip") -> 200 to """
                    {"found":true,"results":[{"interval":{"startTime":80.0,"endTime":170.0},"skipType":"op"}]}
                """.trimIndent()
                req.url.host.contains("introdb") && req.url.queryParameter("tvdb_id") == "999" -> 200 to """{}"""
                else -> 404 to "{}"
            }
        }
        val repo1 = IntroRepository(http = http, cache = dao, clockMs = { nowMs })
        val req = IntroLookupRequest(
            itemId = "ep1",
            title = "Steins;Gate",
            episodeNumber = 1,
            durationMs = 1_440_000L,
            isAnimeHint = true,
            preferredSource = "AniSkip",
        )
        val first = repo1.build(req)
        assertEquals(1, first.segments.size)
        assertEquals(2, networkCalls) // AniList + AniSkip

        // 新建仓库实例仍能复用持久化缓存（零网络）
        val repo2 = IntroRepository(http = http, cache = dao, clockMs = { nowMs })
        val second = repo2.build(req)
        assertEquals(first.segments, second.segments)
        assertEquals(2, networkCalls)

        // 空结果写入负缓存：第二次查询零网络
        val missReq = IntroLookupRequest(itemId = "ep2", tvdbId = "999", seasonNumber = 1, episodeNumber = 1, preferredSource = "TheIntroDB")
        assertTrue(repo2.build(missReq).segments.isEmpty())
        val callsAfterMiss = networkCalls
        assertTrue(repo2.build(missReq).segments.isEmpty())
        assertEquals(callsAfterMiss, networkCalls)

        // 超过 24h 后负缓存失效允许重试
        nowMs += 25L * 3_600_000L
        repo2.build(missReq)
        assertTrue(networkCalls > callsAfterMiss)
    }

    @Test
    fun transientNetworkAnd5xxErrorsDoNotPoisonIntroNegativeCache() = runBlocking {
        val store = ConcurrentHashMap<Pair<String, String>, MetadataCache>()
        val dao = object : MetadataCacheDao {
            override suspend fun get(p: String, k: String): MetadataCache? = store[p to k]
            override suspend fun put(entry: MetadataCache) { store[entry.provider to entry.key] = entry }
            override suspend fun prune(cutoff: Long) { store.entries.removeIf { it.value.cachedAt < cutoff } }
            override suspend fun pruneExpired(nowMs: Long) { store.entries.removeIf { it.value.expireAt < nowMs } }
            override suspend fun clearProvider(p: String) { store.entries.removeIf { it.key.first == p } }
            override suspend fun clearAllTables() { store.clear() }
        }
        val anilistMode = AtomicInteger(0) // 0=IOException, 1=503, 2=200
        val aniskipMode = AtomicInteger(0) // 0=503, 1=200
        val introDbMode = AtomicInteger(0) // 0=IOException, 1=500, 2=200
        val anilistCalls = AtomicInteger(0)
        val aniskipCalls = AtomicInteger(0)

        val http = mockHttp { req ->
            when {
                req.url.host.contains("anilist") -> {
                    anilistCalls.incrementAndGet()
                    when (anilistMode.get()) {
                        0 -> throw IOException("anilist timeout")
                        1 -> 503 to """{"error":"busy"}"""
                        else -> 200 to """{"data":{"Media":{"idMal":9253}}}"""
                    }
                }
                req.url.host.contains("aniskip") -> {
                    aniskipCalls.incrementAndGet()
                    when (aniskipMode.get()) {
                        0 -> 503 to """{"error":"down"}"""
                        else -> 200 to """{"found":true,"results":[{"interval":{"startTime":80.0,"endTime":170.0},"skipType":"op"}]}"""
                    }
                }
                req.url.host.contains("introdb") -> {
                    when (introDbMode.get()) {
                        0 -> throw IOException("introdb network drop")
                        1 -> 500 to """{"error":"boom"}"""
                        2 -> 200 to "<html>Bad gateway</html>"
                        else -> 200 to """{"intro":[{"start_ms":15000,"end_ms":95000}]}"""
                    }
                }
                else -> 404 to "{}"
            }
        }
        val repo = IntroRepository(http = http, cache = dao)

        val introReq = IntroLookupRequest(
            itemId = "ep_intro",
            tvdbId = "81189",
            seasonNumber = 1,
            episodeNumber = 1,
            durationMs = 2_400_000L,
            preferredSource = "TheIntroDB",
        )
        // IntroDB IOException 与 500 均不得写入负缓存
        assertTrue(repo.build(introReq).segments.isEmpty())
        assertTrue(store.values.none { it.isNegative })
        introDbMode.set(1)
        assertTrue(repo.build(introReq).segments.isEmpty())
        assertTrue(store.values.none { it.isNegative })
        introDbMode.set(2)
        assertTrue(repo.build(introReq).segments.isEmpty())
        assertTrue(store.values.none { it.isNegative })
        introDbMode.set(3)
        val introOk = repo.build(introReq)
        assertEquals(1, introOk.segments.size)
        assertEquals(15_000L, introOk.segments[0].startMs)

        // AniSkip：AniList IOException / 503 不得污染 malId 或 aniskip 负缓存
        val aniReq = IntroLookupRequest(
            itemId = "ep_ani",
            title = "Steins;Gate",
            episodeNumber = 3,
            durationMs = 1_440_000L,
            isAnimeHint = true,
            preferredSource = "AniSkip",
        )
        assertTrue(repo.build(aniReq).segments.isEmpty())
        assertTrue(store.values.none { it.isNegative })
        anilistMode.set(1)
        assertTrue(repo.build(aniReq).segments.isEmpty())
        assertTrue(store.values.none { it.isNegative })

        // AniList 恢复但 AniSkip 返回 503：malId 正向命中可落盘，但 aniskip 不写负缓存
        anilistMode.set(2)
        assertTrue(repo.build(aniReq).segments.isEmpty())
        assertTrue(store.values.none { it.provider == IntroRepository.PROVIDER_ANISKIP && it.isNegative })
        val anilistCallsBeforeRecovery = anilistCalls.get()

        // AniSkip 恢复后重试直接复用 malId 缓存并拿到 OP
        aniskipMode.set(1)
        val aniOk = repo.build(aniReq)
        assertEquals(1, aniOk.segments.size)
        assertEquals(80_000L, aniOk.segments[0].startMs)
        assertEquals(anilistCallsBeforeRecovery, anilistCalls.get())
        assertEquals(2, aniskipCalls.get())
    }

    @Test
    fun authoritative404AndEmptyMissesWriteNegativeCacheWithZeroRepeatCalls() = runBlocking {
        val store = ConcurrentHashMap<Pair<String, String>, MetadataCache>()
        val dao = object : MetadataCacheDao {
            override suspend fun get(p: String, k: String): MetadataCache? = store[p to k]
            override suspend fun put(entry: MetadataCache) { store[entry.provider to entry.key] = entry }
            override suspend fun prune(cutoff: Long) { store.entries.removeIf { it.value.cachedAt < cutoff } }
            override suspend fun pruneExpired(nowMs: Long) { store.entries.removeIf { it.value.expireAt < nowMs } }
            override suspend fun clearProvider(p: String) { store.entries.removeIf { it.key.first == p } }
            override suspend fun clearAllTables() { store.clear() }
        }
        val calls = AtomicInteger(0)
        val http = mockHttp { req ->
            calls.incrementAndGet()
            when {
                req.url.host.contains("introdb") -> 404 to "{}"
                req.url.host.contains("aniskip") -> 200 to """{"found":false,"results":[]}"""
                else -> 404 to "{}"
            }
        }
        val repo = IntroRepository(http = http, cache = dao)
        val req = IntroLookupRequest(
            itemId = "ep_miss",
            tvdbId = "55555",
            malId = "12345",
            seasonNumber = 1,
            episodeNumber = 9,
            durationMs = 1_440_000L,
            preferredSource = "TheIntroDB,AniSkip",
        )
        assertTrue(repo.build(req).segments.isEmpty())
        assertEquals(2, calls.get())
        assertTrue(store.values.any { it.provider == IntroRepository.PROVIDER_INTRODB && it.isNegative })
        assertTrue(store.values.any { it.provider == IntroRepository.PROVIDER_ANISKIP && it.isNegative })

        assertTrue(repo.build(req).segments.isEmpty())
        assertEquals(2, calls.get())
    }

    @Test
    fun concurrentColdMissesCoalesceIntoSingleNetworkCallPerProvider() = runBlocking {
        val store = ConcurrentHashMap<Pair<String, String>, MetadataCache>()
        val dao = object : MetadataCacheDao {
            override suspend fun get(p: String, k: String): MetadataCache? = store[p to k]
            override suspend fun put(entry: MetadataCache) { store[entry.provider to entry.key] = entry }
            override suspend fun prune(cutoff: Long) { store.entries.removeIf { it.value.cachedAt < cutoff } }
            override suspend fun pruneExpired(nowMs: Long) { store.entries.removeIf { it.value.expireAt < nowMs } }
            override suspend fun clearProvider(p: String) { store.entries.removeIf { it.key.first == p } }
            override suspend fun clearAllTables() { store.clear() }
        }
        val introDbStarted = CountDownLatch(1)
        val aniSkipStarted = CountDownLatch(1)
        val release = CountDownLatch(1)
        val introDbCalls = AtomicInteger(0)
        val aniSkipCalls = AtomicInteger(0)

        val http = mockHttp { req ->
            when {
                req.url.host.contains("introdb") -> {
                    introDbCalls.incrementAndGet()
                    introDbStarted.countDown()
                    release.await(5, TimeUnit.SECONDS)
                    200 to """{"intro":[{"start_ms":10000,"end_ms":90000}]}"""
                }
                req.url.host.contains("aniskip") -> {
                    aniSkipCalls.incrementAndGet()
                    aniSkipStarted.countDown()
                    release.await(5, TimeUnit.SECONDS)
                    200 to """{"found":true,"results":[{"interval":{"startTime":1320.0,"endTime":1410.0},"skipType":"ed"}]}"""
                }
                else -> 404 to "{}"
            }
        }
        val repo = IntroRepository(http = http, cache = dao)
        val req = IntroLookupRequest(
            itemId = "ep_concurrent",
            tvdbId = "81189",
            malId = "9253",
            seasonNumber = 1,
            episodeNumber = 1,
            durationMs = 1_440_000L,
            preferredSource = "TheIntroDB,AniSkip",
        )

        try {
            val d1 = async(Dispatchers.IO) { repo.build(req) }
            assertTrue(introDbStarted.await(5, TimeUnit.SECONDS))
            assertTrue(aniSkipStarted.await(5, TimeUnit.SECONDS))
            val d2 = async(Dispatchers.IO) { repo.build(req) }
            val d3 = async(Dispatchers.IO) { repo.build(req) }
            delay(100)
            d3.cancelAndJoin()
            release.countDown()

            val r1 = d1.await()
            val r2 = d2.await()
            assertEquals(2, r1.segments.size)
            assertEquals(r1.segments, r2.segments)
            assertEquals(1, introDbCalls.get())
            assertEquals(1, aniSkipCalls.get())
        } finally {
            release.countDown()
        }
    }

    @Test
    fun cancellingOnlyWaiterDoesNotWriteIntroNegativeCache() = runBlocking {
        val store = ConcurrentHashMap<Pair<String, String>, MetadataCache>()
        val dao = object : MetadataCacheDao {
            override suspend fun get(p: String, k: String): MetadataCache? = store[p to k]
            override suspend fun put(entry: MetadataCache) { store[entry.provider to entry.key] = entry }
            override suspend fun prune(cutoff: Long) { store.entries.removeIf { it.value.cachedAt < cutoff } }
            override suspend fun pruneExpired(nowMs: Long) { store.entries.removeIf { it.value.expireAt < nowMs } }
            override suspend fun clearProvider(p: String) { store.entries.removeIf { it.key.first == p } }
            override suspend fun clearAllTables() { store.clear() }
        }
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val calls = AtomicInteger(0)
        val http = mockHttp { req ->
            if (req.url.host.contains("introdb")) {
                if (calls.incrementAndGet() == 1) {
                    started.countDown()
                    release.await(5, TimeUnit.SECONDS)
                }
                200 to """{"intro":[{"start_ms":5000,"end_ms":85000}]}"""
            } else {
                404 to "{}"
            }
        }
        val repo = IntroRepository(http = http, cache = dao)
        val req = IntroLookupRequest(
            itemId = "ep_cancel",
            tvdbId = "77777",
            seasonNumber = 1,
            episodeNumber = 1,
            preferredSource = "TheIntroDB",
        )
        try {
            val job = async(Dispatchers.IO) { repo.build(req) }
            assertTrue(started.await(5, TimeUnit.SECONDS))
            job.cancelAndJoin()
        } finally {
            release.countDown()
        }
        delay(50)
        assertTrue(store.values.none { it.isNegative })

        val retry = repo.build(req)
        assertEquals(1, retry.segments.size)
        assertEquals(5_000L, retry.segments[0].startMs)
    }

    @Test
    fun malformedJsonErrorEnvelopesAcrossAllProvidersDoNotPoison24HourNegativeCache() = runBlocking {
        val store = ConcurrentHashMap<Pair<String, String>, MetadataCache>()
        val dao = object : MetadataCacheDao {
            override suspend fun get(p: String, k: String): MetadataCache? = store[p to k]
            override suspend fun put(entry: MetadataCache) { store[entry.provider to entry.key] = entry }
            override suspend fun prune(cutoff: Long) { store.entries.removeIf { it.value.cachedAt < cutoff } }
            override suspend fun pruneExpired(nowMs: Long) { store.entries.removeIf { it.value.expireAt < nowMs } }
            override suspend fun clearProvider(p: String) { store.entries.removeIf { it.key.first == p } }
            override suspend fun clearAllTables() { store.clear() }
        }
        val mode = AtomicInteger(0) // 0=200 error JSON, 1=200 HTML, 2=200 valid data
        val http = mockHttp { req ->
            when (mode.get()) {
                0 -> 200 to """{"error":"upstream gateway error","statusCode":502}"""
                1 -> 200 to "<html><body>502 Bad Gateway</body></html>"
                else -> when {
                    req.url.host.contains("introdb") -> 200 to """{"intro":[{"start_ms":10000,"end_ms":90000}]}"""
                    req.url.host.contains("aniskip") -> 200 to """{"found":true,"results":[{"interval":{"startTime":12.0,"endTime":92.0},"skipType":"op"}]}"""
                    req.url.host.contains("seekr") -> 200 to """{"points":[{"type":"ed","start":1200000,"end":1290000,"votes":0.9}]}"""
                    req.url.host.contains("theotherdb") -> 200 to """{"segments":[{"start":15000,"end":95000,"label":"Other OP"}]}"""
                    else -> 404 to "{}"
                }
            }
        }
        val repo = IntroRepository(http = http, cache = dao)
        val req = IntroLookupRequest(
            itemId = "ep_err_json",
            tvdbId = "81189",
            malId = "9253",
            fileHash = "hash-err",
            seasonNumber = 1,
            episodeNumber = 1,
            durationMs = 1_440_000L,
            preferredSource = "TheIntroDB,AniSkip,TheOtherDB,Seekr",
        )

        // 200 错误 JSON 与 200 HTML 均不得污染 24h 负缓存
        assertTrue(repo.build(req).segments.isEmpty())
        assertTrue("200 error JSON 不得写入负缓存: ${store.values}", store.values.none { it.isNegative })

        mode.set(1)
        assertTrue(repo.build(req).segments.isEmpty())
        assertTrue("200 HTML 不得写入负缓存: ${store.values}", store.values.none { it.isNegative })

        // 服务恢复后立即命中真实片头片尾
        mode.set(2)
        val recovered = repo.build(req)
        assertTrue(recovered.segments.any { it.kind == IntroKind.OP && it.source == "introdb" })
        assertTrue(recovered.segments.any { it.kind == IntroKind.ED && it.source == "seekr" })
    }
}
