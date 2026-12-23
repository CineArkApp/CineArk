package app.cineark.tv.feature.danmaku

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
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * DanmakuRepository 单元测试：mock HTTP 验证 #16 标题匹配链路
 * （fetchForTitle 先 searchAnime 取最佳命中名 → fetchEpisode；无命中回退原名）。
 */
class DanmakuRepositoryTest {

    private fun mockHttp(handler: (Request) -> Pair<Int, String>): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val (code, body) = handler(req)
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code in 200..299) "OK" else "ERR")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

    @Test
    fun fetchForTitleUsesBestAnimeMatchName() = runBlocking {
        val episodeUrls = java.util.concurrent.CopyOnWriteArrayList<String>()
        val http = mockHttp { req ->
            val url = req.url.toString()
            when {
                url.contains("/search/animetitle") -> 200 to """
                    {"animas":[
                      {"anid":"a1","animeName":"进击的巨人 最终季","episodeCount":12},
                      {"anid":"a2","animeName":"进击的巨人","episodeCount":25}
                    ]}
                """.trimIndent()
                url.contains("/danmuInfo") -> {
                    episodeUrls.add(url)
                    200 to """
                        {"danmakuInfo":[
                          {"mid":"m1","text":"前方高能","time":1200,"duration":4000,"mode":0,"color":16777215,"author":"u1"},
                          {"mid":"m2","custom":"自定义","time":3000,"duration":5000,"mode":1}
                        ]}
                    """.trimIndent()
                }
                else -> 404 to "{}"
            }
        }
        val repo = DanmakuRepository(http)

        val ep = repo.fetchForTitle(
            keyword = "进击的巨人",
            episode = 3,
            durationMs = 1_400_000,
            sourceSetting = "弹弹play",
        )

        assertTrue("应请求 dandanplay danmuInfo：$episodeUrls", episodeUrls.isNotEmpty())
        assertTrue(
            "应优先选用精确匹配名而非排首位的最终季：${episodeUrls[0]}",
            episodeUrls[0].contains("aniname=${java.net.URLEncoder.encode("进击的巨人", "UTF-8")}&")
        )
        assertEquals(3, ep.episode)
        assertEquals(2, ep.items.size)
        assertEquals("前方高能", ep.items[0].text)
        assertEquals(1200L, ep.items[0].timeMs)
        assertEquals(DanmakuMode.ROLLING, ep.items[0].mode)
        assertEquals("custom 字段应回退为文本", "自定义", ep.items[1].text)
        assertEquals(DanmakuMode.TOP, ep.items[1].mode)
    }

    @Test
    fun fetchForTitleFallsBackToRawKeywordWhenNoMatch() = runBlocking {
        val episodeUrls = java.util.concurrent.CopyOnWriteArrayList<String>()
        val http = mockHttp { req ->
            val url = req.url.toString()
            when {
                url.contains("/search/animetitle") -> 200 to """{"animas":[]}"""
                url.contains("/danmuInfo") -> {
                    episodeUrls.add(url)
                    200 to """{"danmakuInfo":[]}"""
                }
                else -> 404 to "{}"
            }
        }
        val repo = DanmakuRepository(http)

        val ep = repo.fetchForTitle(
            keyword = "未知番剧名 XYZ",
            episode = 1,
            durationMs = 0,
            sourceSetting = "弹弹play",
        )

        assertTrue(
            "无命中应回退原始关键词：${episodeUrls[0]}",
            episodeUrls.isNotEmpty() &&
                episodeUrls[0].contains(java.net.URLEncoder.encode("未知番剧名 XYZ", "UTF-8"))
        )
        assertTrue(ep.items.isEmpty())
    }

    @Test
    fun searchAnimeParsesAndHttpFailureYieldsEmpty() = runBlocking {
        val okHttp = mockHttp {
            200 to """{"animas":[{"anid":"x","animeName":"测试番","episodeCount":1}]}"""
        }
        val errHttp = mockHttp { 500 to "boom" }

        val matched = DanmakuRepository(okHttp).searchAnime("测试")
        val failed = DanmakuRepository(errHttp).searchAnime("测试")

        assertEquals(1, matched.size)
        assertEquals("x", matched[0].animeId)
        assertEquals("测试番", matched[0].animeName)
        assertTrue("HTTP 失败应返回空列表而非抛异常", failed.isEmpty())
    }

    @Test
    fun fetchForTitlePrioritizesCustomOverDandanWithFallbackAndRespectsLocalOnly() = runBlocking {
        val hitUrls = java.util.concurrent.CopyOnWriteArrayList<String>()
        var customAvailable = true
        val http = mockHttp { req ->
            val url = req.url.toString()
            hitUrls.add(url)
            when {
                url.startsWith("https://api.dandanplay.net") && url.contains("/search/animetitle") ->
                    200 to """{"animas":[{"anid":"a1","animeName":"测试番","episodeCount":12}]}"""
                url.startsWith("https://api.dandanplay.net") && url.contains("/danmuInfo") ->
                    200 to """{"danmakuInfo":[{"mid":"d1","text":"官方弹幕","time":1000},{"mid":"d2","text":"重复弹幕","time":2000}]}"""
                url.startsWith("https://custom.danmaku.test/api/v3/search/animetitle") && customAvailable ->
                    200 to """{"animas":[{"anid":"c1","animeName":"测试番自定义","episodeCount":12}]}"""
                url.startsWith("https://custom.danmaku.test/api/v3/danmuInfo") && customAvailable ->
                    200 to """{"danmakuInfo":[{"mid":"c1","text":"重复弹幕","time":2000},{"mid":"c2","text":"自定义弹幕","time":3000}]}"""
                else -> 404 to "{}"
            }
        }
        val repo = DanmakuRepository(http)

        // 1. 同时勾选「弹弹play,自定义」：自定义命中时直接短路采用自定义源，不请求也不混拼官方弹弹play
        val customWin = repo.fetchForTitle(
            keyword = "测试番",
            episode = 1,
            durationMs = 1_400_000L,
            sourceSetting = "弹弹play,自定义",
            customBaseUrl = "https://custom.danmaku.test/",
        )
        assertEquals(listOf("重复弹幕", "自定义弹幕"), customWin.items.map { it.text })
        assertEquals("自定义", customWin.sourceLabel)
        assertTrue(
            "自定义源命中后不应再请求官方弹弹play：$hitUrls",
            hitUrls.none { it.startsWith("https://api.dandanplay.net") },
        )

        // 2. 自定义源未命中时，自动按优先级回退到官方弹弹play
        customAvailable = false
        hitUrls.clear()
        val fallbackToDandan = repo.fetchForTitle(
            keyword = "测试番",
            episode = 1,
            durationMs = 1_400_000L,
            sourceSetting = "弹弹play,自定义",
            customBaseUrl = "https://custom.danmaku.test/",
            forceRefresh = true,
        )
        assertEquals(listOf("官方弹幕", "重复弹幕"), fallbackToDandan.items.map { it.text })
        assertEquals("弹弹play", fallbackToDandan.sourceLabel)

        // 3. 仅本地时零网络请求
        hitUrls.clear()
        val localOnly = repo.fetchForTitle(
            keyword = "测试番",
            episode = 1,
            durationMs = 1_400_000L,
            sourceSetting = "仅本地",
            customBaseUrl = "https://custom.danmaku.test/",
        )
        assertTrue("仅本地时不应触发网络请求", hitUrls.isEmpty())
        assertTrue(localOnly.items.isEmpty())
    }

    @Test
    fun parseDanmakuXmlHandlesModesColorsEntitiesAndSorting() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <i>
              <d p="12.5,4,25,16711680,1700000000,0,userA,id2">底部&amp;红字&lt;测试&gt;</d>
              <d p="2.0,5,25,65280,1700000000,0,userB,id1">顶部绿字</d>
              <d p="5.25,1,25,16777215,1700000000,0,,">   </d>
              <d p="8.0,6,25,255,1700000000,0,userC,id3">逆向蓝字</d>
            </i>
        """.trimIndent()

        val items = DanmakuRepository.parseDanmakuXml(xml)
        assertEquals(3, items.size)
        assertEquals(2000L, items[0].timeMs)
        assertEquals(DanmakuMode.TOP, items[0].mode)
        assertEquals("顶部绿字", items[0].text)
        assertEquals(0xFF00FF00.toInt(), items[0].color)

        assertEquals(8000L, items[1].timeMs)
        assertEquals(DanmakuMode.REVERSE, items[1].mode)
        assertEquals(0xFF0000FF.toInt(), items[1].color)

        assertEquals(12500L, items[2].timeMs)
        assertEquals(DanmakuMode.BOTTOM, items[2].mode)
        assertEquals("底部&红字<测试>", items[2].text)
        assertEquals(0xFFFF0000.toInt(), items[2].color)
        assertEquals("userA", items[2].author)
        assertEquals("id2", items[2].id)

        // GZIP 与 raw deflate 自动解压
        val gzipOut = java.io.ByteArrayOutputStream()
        java.util.zip.GZIPOutputStream(gzipOut).use { it.write(xml.toByteArray(Charsets.UTF_8)) }
        assertEquals(xml, DanmakuRepository.decodeXmlResponseBytes(gzipOut.toByteArray(), "gzip"))

        val deflater = java.util.zip.Deflater(java.util.zip.Deflater.DEFAULT_COMPRESSION, true)
        val rawDeflated = try {
            deflater.setInput(xml.toByteArray(Charsets.UTF_8))
            deflater.finish()
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(256)
            while (!deflater.finished()) {
                val n = deflater.deflate(buf)
                if (n > 0) out.write(buf, 0, n)
            }
            out.toByteArray()
        } finally {
            deflater.end()
        }
        assertEquals(xml, DanmakuRepository.decodeXmlResponseBytes(rawDeflated, "deflate"))
    }

    @Test
    fun fetchForTitlePrioritizesLocalOverOnlineAndFallsBackWhenLocalMissing() = runBlocking {
        val tempDir = java.nio.file.Files.createTempDirectory("danmaku-test").toFile()
        try {
            val videoFile = java.io.File(tempDir, "ep01.mkv").apply { writeText("stub") }
            java.io.File(tempDir, "ep01.xml").writeText(
                """<i><d p="1.5,1,25,16777215">同目录弹幕</d></i>""",
            )
            val dmDir = java.io.File(tempDir, "dm").apply { mkdirs() }
            java.io.File(dmDir, "测试番_1.xml").writeText(
                """<i><d p="2.5,1,25,16777215">本地库弹幕</d></i>""",
            )

            val hitUrls = java.util.concurrent.CopyOnWriteArrayList<String>()
            val http = mockHttp { req ->
                val url = req.url.toString()
                hitUrls.add(url)
                when {
                    url.startsWith("https://server.local/sidecar.xml") ->
                        200 to """<i><d p="3.5,1,25,16777215">服务端外挂弹幕</d></i>"""
                    url.startsWith("https://api.dandanplay.net") && url.contains("/search/animetitle") ->
                        200 to """{"animas":[{"anid":"a1","animeName":"测试番","episodeCount":12}]}"""
                    url.startsWith("https://api.dandanplay.net") && url.contains("/danmuInfo") ->
                        200 to """{"danmakuInfo":[{"mid":"d1","text":"同目录弹幕","time":1500},{"mid":"d2","text":"在线弹幕","time":4500}]}"""
                    else -> 404 to "{}"
                }
            }
            val repo = DanmakuRepository(http)

            // 1. 仅本地文件：零网络请求
            val fileOnly = repo.fetchForTitle(
                keyword = "测试番",
                episode = 1,
                durationMs = 1_400_000L,
                sourceSetting = "仅本地",
                streamUrl = videoFile.toURI().toString(),
                localDanmakuDir = dmDir,
            )
            assertTrue("仅读取本地文件不应发 HTTP：$hitUrls", hitUrls.isEmpty())
            assertEquals(listOf("同目录弹幕", "本地库弹幕"), fileOnly.items.map { it.text })
            assertEquals("本地", fileOnly.sourceLabel)

            // 2. 同时开启「仅本地,弹弹play」且本地/外挂命中：最高优先级短路，不混入在线弹幕、不发在线请求
            val localWins = repo.fetchForTitle(
                keyword = "测试番",
                episode = 1,
                durationMs = 1_400_000L,
                sourceSetting = "仅本地,弹弹play",
                localDanmakuUrls = listOf("https://server.local/sidecar.xml"),
                streamUrl = videoFile.toURI().toString(),
                localDanmakuDir = dmDir,
            )
            assertEquals(
                listOf("同目录弹幕", "本地库弹幕", "服务端外挂弹幕"),
                localWins.items.map { it.text },
            )
            assertEquals("本地", localWins.sourceLabel)
            assertTrue(
                "本地命中时不应请求在线弹弹play：$hitUrls",
                hitUrls.none { it.startsWith("https://api.dandanplay.net") },
            )

            // 3. 本地未命中（例如第 2 集无本地 XML）时，自动回退在线弹弹play
            hitUrls.clear()
            val fallbackOnline = repo.fetchForTitle(
                keyword = "测试番",
                episode = 2,
                durationMs = 1_400_000L,
                sourceSetting = "仅本地,弹弹play",
                localDanmakuDir = dmDir,
            )
            assertEquals(listOf("同目录弹幕", "在线弹幕"), fallbackOnline.items.map { it.text })
            assertEquals("弹弹play", fallbackOnline.sourceLabel)
            assertTrue(hitUrls.any { it.startsWith("https://api.dandanplay.net") })
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun dandanV2SignatureParsingAndCustomFallbackWork() = runBlocking {
        // 标准 Base64 与 SHA256 签名验证
        assertEquals("Zm9vYmFy", DanmakuRepository.encodeBase64("foobar".toByteArray(Charsets.UTF_8)))
        val headers = DanmakuRepository.buildDandanV2Headers(
            appId = "myApp",
            appSecret = "mySec",
            apiPath = "/api/v2/comment/101",
            timestampSec = 1_700_000_000L,
        )
        assertEquals("myApp", headers["X-AppId"])
        assertEquals("1700000000", headers["X-Timestamp"])
        assertTrue(headers["X-Signature"]?.length == 44) // SHA256 (32B) Base64 固定 44 字符

        val v2Comments = DanmakuRepository.parseDandanV2Comments(
            """{"count":2,"comments":[{"cid":10,"p":"3.5,5,65280,userX","m":"顶部绿字"},{"cid":11,"p":"1.0,1,16777215,userY","m":"滚动白字"}]}""",
        )
        assertEquals(2, v2Comments.size)
        assertEquals("滚动白字", v2Comments[0].text)
        assertEquals(DanmakuMode.ROLLING, v2Comments[0].mode)
        assertEquals("顶部绿字", v2Comments[1].text)
        assertEquals(DanmakuMode.TOP, v2Comments[1].mode)
        assertEquals(0xFF00FF00.toInt(), v2Comments[1].color)

        // 自定义源优先走弹弹play v2（并支持多季检索变体）
        val hitUrls = mutableListOf<String>()
        val http = mockHttp { req ->
            val u = req.url.toString()
            hitUrls += u
            when {
                u.startsWith("https://my-dm.test/api/v2/search/episodes") ->
                    200 to """{"animes":[{"animeId":1,"animeTitle":"测试剧第二季","episodes":[{"episodeId":1001,"episodeTitle":"第1话"}]}]}"""
                u.startsWith("https://my-dm.test/api/v2/comment/1001") ->
                    200 to """{"count":1,"comments":[{"cid":99,"p":"2.0,1,16777215,u","m":"v2弹幕"}]}"""
                else -> 404 to "{}"
            }
        }
        val ep = DanmakuRepository(http).fetchForTitle(
            keyword = "测试剧",
            episode = 1,
            durationMs = 1_200_000L,
            sourceSetting = "自定义",
            customBaseUrl = "https://my-dm.test",
            seasonNumber = 2,
        )
        assertEquals(listOf("v2弹幕"), ep.items.map { it.text })
        assertTrue(hitUrls.none { "/api/v3/" in it })
        assertTrue(
            "第 2 季应优先使用多季检索词",
            hitUrls.first().contains(java.net.URLEncoder.encode("测试剧第二季", "UTF-8")),
        )
    }

    @Test
    fun legacyRemovedSourceTokensNeverTriggerThirdPartyRequests() = runBlocking {
        val hitUrls = mutableListOf<String>()
        val http = mockHttp { req ->
            hitUrls += req.url.toString()
            403 to "{}"
        }
        val repo = DanmakuRepository(http)

        // 历史遗留第三方源标识必须被忽略，零网络请求
        val legacyOnly = repo.fetchForTitle(
            keyword = "狂飙",
            episode = 1,
            durationMs = 2_400_000L,
            sourceSetting = "B站弹幕",
        )
        assertTrue(legacyOnly.items.isEmpty())
        assertTrue("已移除的第三方源不得发起任何 HTTP 请求：$hitUrls", hitUrls.isEmpty())

        // 弹弹play 返回 403 时，绝不回退 B站 / 腾讯 / 爱奇艺
        val dandanFailed = repo.fetchForTitle(
            keyword = "狂飙",
            episode = 1,
            durationMs = 2_400_000L,
            sourceSetting = "弹弹play",
        )
        assertTrue(dandanFailed.items.isEmpty())
        assertTrue("只允许访问 api.dandanplay.net，实际：$hitUrls", hitUrls.isNotEmpty() && hitUrls.all { it.startsWith("https://api.dandanplay.net") })

        // 仅本地零网络请求
        hitUrls.clear()
        val onlyLocal = repo.fetchForTitle(
            keyword = "狂飙",
            episode = 1,
            durationMs = 2_400_000L,
            sourceSetting = "仅本地",
        )
        assertTrue(onlyLocal.items.isEmpty())
        assertTrue("仅本地不应触发任何网络请求", hitUrls.isEmpty())
    }

    @Test
    fun diskCachePersistsGzippedDanmakuAndHonorsForceRefresh() = runBlocking {
        val dir = java.nio.file.Files.createTempDirectory("danmaku-disk-cache").toFile()
        try {
            var calls = 0
            var empty = false
            val http = mockHttp { req ->
                calls++
                if (empty) return@mockHttp 200 to """{"animas":[]}"""
                val url = req.url.toString()
                when {
                    url.contains("/search/animetitle") -> 200 to """{"animas":[{"anid":"a1","animeName":"缓存测试番","episodeCount":12}]}"""
                    url.contains("/danmuInfo") -> 200 to """{"danmakuInfo":[{"mid":"m1","text":"第${calls}次抓取","time":1000}]}"""
                    else -> 404 to "{}"
                }
            }
            val disk = app.cineark.tv.core.data.cache.DiskLruFileCache(dir, maxBytes = 1024 * 1024, fileExt = "dm.gz")
            val repo = DanmakuRepository(http = http, diskCache = disk)

            val first = repo.fetchForTitle("缓存测试番", episode = 1, durationMs = 1_400_000L, sourceSetting = "弹弹play", releaseYear = 2018)
            assertEquals(1, first.items.size)
            val callsAfterFirst = calls

            // 第二次命中 GZIP 磁盘缓存（零网络）
            val cached = repo.fetchForTitle("缓存测试番", episode = 1, durationMs = 1_400_000L, sourceSetting = "弹弹play", releaseYear = 2018)
            assertEquals(first.items, cached.items)
            assertEquals(callsAfterFirst, calls)

            val longer = repo.fetchForTitle("缓存测试番", episode = 1, durationMs = 1_800_000L,
                sourceSetting = "弹弹play", releaseYear = 2018)
            assertTrue(longer.items.first().text != first.items.first().text)
            val callsAfterLonger = calls

            // forceRefresh=true 跳过缓存重新拉取并覆盖旧缓存
            val refreshed = repo.fetchForTitle("缓存测试番", episode = 1, durationMs = 1_400_000L, sourceSetting = "弹弹play", releaseYear = 2018, forceRefresh = true)
            assertTrue(calls > callsAfterLonger)
            assertTrue(refreshed.items.first().text != first.items.first().text)

            empty = true
            assertTrue(repo.fetchForTitle("缓存测试番", episode = 1, durationMs = 1_400_000L,
                sourceSetting = "弹弹play", releaseYear = 2018, forceRefresh = true).items.isEmpty())
            val afterEmpty = calls
            assertTrue(repo.fetchForTitle("缓存测试番", episode = 1, durationMs = 1_400_000L,
                sourceSetting = "弹弹play", releaseYear = 2018).items.isEmpty())
            assertEquals(afterEmpty, calls)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun authoritativeEmptyOnlineResultIsNegativeCachedAndHonorsTtlForceRefreshAndClear() = runBlocking {
        var nowMs = 1_767_225_600_000L
        val calls = AtomicInteger(0)
        val http = mockHttp { req ->
            calls.incrementAndGet()
            val url = req.url.toString()
            when {
                url.contains("/search/animetitle") -> 200 to """{"animas":[]}"""
                url.contains("/danmuInfo") -> 200 to """{"danmakuInfo":[]}"""
                url.contains("/api/v2/search/episodes") -> 200 to """{"animes":[]}"""
                else -> 404 to "{}"
            }
        }
        val repo = DanmakuRepository(http = http, clockMs = { nowMs })

        // 1. 首次干净空结果：写入 15 分钟内存负缓存
        val first = repo.fetchForTitle("无弹幕冷门片", episode = 1, durationMs = 1_400_000L, sourceSetting = "弹弹play")
        assertTrue(first.items.isEmpty())
        val callsAfterFirst = calls.get()
        assertTrue(callsAfterFirst > 0)

        // 2. 二次请求直接命中负缓存：零新增 HTTP
        val second = repo.fetchForTitle("无弹幕冷门片", episode = 1, durationMs = 1_400_000L, sourceSetting = "弹弹play")
        assertTrue(second.items.isEmpty())
        assertEquals(callsAfterFirst, calls.get())

        // 3. forceRefresh=true 绕过负缓存重新搜索
        repo.fetchForTitle("无弹幕冷门片", episode = 1, durationMs = 1_400_000L, sourceSetting = "弹弹play", forceRefresh = true)
        val callsAfterRefresh = calls.get()
        assertTrue(callsAfterRefresh > callsAfterFirst)

        // 4. clearMemoryCache() 清空负缓存，后续请求重新拉取
        repo.clearMemoryCache()
        repo.fetchForTitle("无弹幕冷门片", episode = 1, durationMs = 1_400_000L, sourceSetting = "弹弹play")
        val callsAfterClear = calls.get()
        assertTrue(callsAfterClear > callsAfterRefresh)

        // 5. 推进 16 分钟后负缓存过期，允许重新查询
        nowMs += 16L * 60_000L
        repo.fetchForTitle("无弹幕冷门片", episode = 1, durationMs = 1_400_000L, sourceSetting = "弹弹play")
        assertTrue(calls.get() > callsAfterClear)
    }

    @Test
    fun rateLimitedCustomDanmakuDoesNotFanOutAcrossSeasonNamesOrApiVersions() = runBlocking {
        var now = 10_000L
        val hits = AtomicInteger()
        val repo = DanmakuRepository(http = mockHttp {
            hits.incrementAndGet()
            429 to "{}"
        }, clockMs = { now })
        suspend fun fetch() = repo.fetchForTitle("测试番", episode = 1, durationMs = 1_400_000L,
            sourceSetting = "自定义", customBaseUrl = "https://custom.test", seasonNumber = 2)
        assertTrue(fetch().items.isEmpty())
        assertTrue(fetch().items.isEmpty())
        assertEquals(1, hits.get())
        now += 60_000L
        assertTrue(fetch().items.isEmpty())
        assertEquals(2, hits.get())
    }

    @Test
    fun transientNetworkAnd5xxErrorsDoNotWriteOnlineNegativeCache() = runBlocking {
        val mode = AtomicInteger(0) // 0=IOException, 1=503, 2=200 OK
        val calls = AtomicInteger(0)
        val http = mockHttp { req ->
            calls.incrementAndGet()
            val url = req.url.toString()
            when (mode.get()) {
                0 -> throw IOException("danmaku timeout")
                1 -> 503 to """{"error":"service unavailable"}"""
                else -> when {
                    url.contains("/search/animetitle") -> 200 to """{"animas":[{"anid":"a1","animeName":"恢复测试番","episodeCount":12}]}"""
                    url.contains("/danmuInfo") -> 200 to """{"danmakuInfo":[{"mid":"m1","text":"恢复后弹幕","time":2000}]}"""
                    else -> 404 to "{}"
                }
            }
        }
        var nowMs = 10_000L
        val repo = DanmakuRepository(http = http, clockMs = { nowMs })

        // 1. IOException 不写负缓存
        assertTrue(repo.fetchForTitle("恢复测试番", episode = 1, durationMs = 1_400_000L, sourceSetting = "弹弹play").items.isEmpty())
        val callsAfterIo = calls.get()
        assertTrue(callsAfterIo > 0)

        // 2. HTTP 503 重试发起了真实请求且同样不写负缓存
        mode.set(1)
        nowMs += 2_999L
        assertTrue(repo.fetchForTitle("恢复测试番", episode = 1, durationMs = 1_400_000L, sourceSetting = "弹弹play").items.isEmpty())
        assertEquals(callsAfterIo, calls.get())
        nowMs++
        assertTrue(repo.fetchForTitle("恢复测试番", episode = 1, durationMs = 1_400_000L, sourceSetting = "弹弹play").items.isEmpty())
        val callsAfter503 = calls.get()
        assertTrue(callsAfter503 > callsAfterIo)

        // 3. 服务恢复后重试立即拿到真实弹幕
        mode.set(2)
        nowMs += 3_000L
        val recovered = repo.fetchForTitle("恢复测试番", episode = 1, durationMs = 1_400_000L, sourceSetting = "弹弹play")
        assertEquals(listOf("恢复后弹幕"), recovered.items.map { it.text })
    }

    @Test
    fun concurrentColdMissesCoalesceIntoSingleUpstreamSearch() = runBlocking {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val searchCalls = AtomicInteger(0)
        val epCalls = AtomicInteger(0)

        val http = mockHttp { req ->
            val url = req.url.toString()
            when {
                url.contains("/search/animetitle") -> {
                    searchCalls.incrementAndGet()
                    started.countDown()
                    release.await(5, TimeUnit.SECONDS)
                    200 to """{"animas":[{"anid":"a1","animeName":"并发合并番","episodeCount":12}]}"""
                }
                url.contains("/danmuInfo") -> {
                    epCalls.incrementAndGet()
                    200 to """{"danmakuInfo":[{"mid":"m1","text":"合并弹幕","time":1000}]}"""
                }
                else -> 404 to "{}"
            }
        }
        val repo = DanmakuRepository(http = http)

        try {
            val d1 = async(Dispatchers.IO) {
                repo.fetchForTitle("并发合并番", episode = 1, durationMs = 1_400_000L, sourceSetting = "弹弹play")
            }
            assertTrue(started.await(5, TimeUnit.SECONDS))
            val d2 = async(Dispatchers.IO) {
                repo.fetchForTitle("并发合并番", episode = 1, durationMs = 1_400_000L, sourceSetting = "弹弹play")
            }
            val d3 = async(Dispatchers.IO) {
                repo.fetchForTitle("并发合并番", episode = 1, durationMs = 1_400_000L, sourceSetting = "弹弹play")
            }
            delay(100)
            d3.cancelAndJoin()
            release.countDown()

            val r1 = d1.await()
            val r2 = d2.await()
            assertEquals(listOf("合并弹幕"), r1.items.map { it.text })
            assertEquals(r1.items, r2.items)
            assertEquals(1, searchCalls.get())
            assertEquals(1, epCalls.get())
        } finally {
            release.countDown()
        }
    }

    @Test
    fun cancellingOnlyWaiterDoesNotWriteDanmakuNegativeCache() = runBlocking {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val searchCalls = AtomicInteger(0)

        val http = mockHttp { req ->
            val url = req.url.toString()
            when {
                url.contains("/search/animetitle") -> {
                    if (searchCalls.incrementAndGet() == 1) {
                        started.countDown()
                        release.await(5, TimeUnit.SECONDS)
                    }
                    200 to """{"animas":[{"anid":"a1","animeName":"取消测试番","episodeCount":12}]}"""
                }
                url.contains("/danmuInfo") ->
                    200 to """{"danmakuInfo":[{"mid":"m1","text":"取消后重试成功","time":1500}]}"""
                else -> 404 to "{}"
            }
        }
        val repo = DanmakuRepository(http = http)

        try {
            val job = async(Dispatchers.IO) {
                repo.fetchForTitle("取消测试番", episode = 1, durationMs = 1_400_000L, sourceSetting = "弹弹play")
            }
            assertTrue(started.await(5, TimeUnit.SECONDS))
            job.cancelAndJoin()
        } finally {
            release.countDown()
        }
        delay(50)

        val retry = repo.fetchForTitle("取消测试番", episode = 1, durationMs = 1_400_000L, sourceSetting = "弹弹play")
        assertEquals(listOf("取消后重试成功"), retry.items.map { it.text })
    }

    @Test
    fun customDanmakuShortCircuitsOn500And401And200ErrorPayloadWithoutNegativeCaching() = runBlocking {
        var now = 20_000L
        val mode = AtomicInteger(0) // 0=500, 1=401, 2=200 error JSON, 3=200 OK
        val hits = AtomicInteger()
        val repo = DanmakuRepository(
            http = mockHttp { req ->
                hits.incrementAndGet()
                val url = req.url.toString()
                when (mode.get()) {
                    0 -> 500 to "Internal Error"
                    1 -> 401 to """{"error":"unauthorized"}"""
                    2 -> 200 to """{"success":false,"errorCode":500,"errorMessage":"busy"}"""
                    else -> when {
                        url.contains("/api/v2/search/episodes") ->
                            200 to """{"animes":[{"animeId":1,"animeTitle":"测试番第二季","episodes":[{"episodeId":101,"episodeTitle":"第1话"}]}]}"""
                        url.contains("/api/v2/comment/101") ->
                            200 to """{"count":1,"comments":[{"cid":1,"p":"1.0,1,16777215,u","m":"恢复成功"}]}"""
                        else -> 404 to "{}"
                    }
                }
            },
            clockMs = { now },
        )

        // 500 时立即短路：仅发 1 次请求，不遍历其余季名也不回退 v3
        assertTrue(
            repo.fetchForTitle("测试番", episode = 1, durationMs = 1_400_000L, sourceSetting = "自定义", customBaseUrl = "https://custom.err.test", seasonNumber = 2).items.isEmpty(),
        )
        assertEquals(1, hits.get())

        // 401 时立即短路：仅新增 1 次请求
        mode.set(1)
        assertTrue(
            repo.fetchForTitle("测试番", episode = 1, durationMs = 1_400_000L, sourceSetting = "自定义", customBaseUrl = "https://custom.err.test", seasonNumber = 2).items.isEmpty(),
        )
        assertEquals(2, hits.get())

        // 跳过 401 退避后，HTTP 200 错误 JSON（搜索接口）同样立即短路且不写负缓存
        now += 11_000L
        mode.set(2)
        assertTrue(
            repo.fetchForTitle("测试番", episode = 1, durationMs = 1_400_000L, sourceSetting = "自定义", customBaseUrl = "https://custom.err.test", seasonNumber = 2).items.isEmpty(),
        )
        assertEquals(3, hits.get())

        // 评论接口返回 HTTP 200 错误 JSON 也不得污染负缓存
        val commentErrMode = AtomicInteger(0)
        val commentRepo = DanmakuRepository(
            http = mockHttp { req ->
                val url = req.url.toString()
                when {
                    url.contains("/api/v2/search/episodes") ->
                        200 to """{"animes":[{"animeId":1,"animeTitle":"评论错包番","episodes":[{"episodeId":202,"episodeTitle":"第1话"}]}]}"""
                    url.contains("/api/v2/comment/202") && commentErrMode.get() == 0 ->
                        200 to """{"success":false,"errorCode":500,"errorMessage":"comment busy"}"""
                    url.contains("/api/v2/comment/202") ->
                        200 to """{"count":1,"comments":[{"cid":2,"p":"2.0,1,16777215,u","m":"评论恢复"}]}"""
                    else -> 404 to "{}"
                }
            },
            clockMs = { now },
        )
        assertTrue(
            commentRepo.fetchForTitle("评论错包番", episode = 1, durationMs = 1_400_000L, sourceSetting = "自定义", customBaseUrl = "https://custom.comment.test").items.isEmpty(),
        )
        commentErrMode.set(1)
        val commentRecovered = commentRepo.fetchForTitle("评论错包番", episode = 1, durationMs = 1_400_000L, sourceSetting = "自定义", customBaseUrl = "https://custom.comment.test")
        assertEquals(listOf("评论恢复"), commentRecovered.items.map { it.text })

        // 恢复后无需强制刷新即可直接命中真实弹幕
        mode.set(3)
        val recovered = repo.fetchForTitle("测试番", episode = 1, durationMs = 1_400_000L, sourceSetting = "自定义", customBaseUrl = "https://custom.err.test", seasonNumber = 2)
        assertEquals(listOf("恢复成功"), recovered.items.map { it.text })
    }

    @Test
    fun extractEpisodeNumberAndPickEpisodeRejectsSpecialsFractionalAndOutOfRange() {
        // 明确集号提取：跳过季号、年份、小数半集和正文数字
        assertEquals(1, DanmakuRepository.extractEpisodeNumber("第2季 第1话 兽之巨人"))
        assertEquals(5, DanmakuRepository.extractEpisodeNumber("S02E05 标题"))
        assertEquals(8, DanmakuRepository.extractEpisodeNumber("EP08. 标题"))
        assertEquals(1, DanmakuRepository.extractEpisodeNumber("1. 序幕"))
        assertEquals(12, DanmakuRepository.extractEpisodeNumber("第十二话 终章"))
        assertEquals(3, DanmakuRepository.extractEpisodeNumber("#03 冲突"))
        assertEquals(12, DanmakuRepository.extractEpisodeNumber("第12话 100%的勇气"))
        assertEquals(null, DanmakuRepository.extractEpisodeNumber("第1.5话 回顾"))
        assertEquals(null, DanmakuRepository.extractEpisodeNumber("EP12.5"))
        assertEquals(null, DanmakuRepository.extractEpisodeNumber("100万次的勇气"))
        assertEquals(null, DanmakuRepository.extractEpisodeNumber("2024特别版"))
        assertEquals(null, DanmakuRepository.extractEpisodeNumber("全12集"))

        // 跳过 SP / OVA / 预告 / 总集篇 / 小数半集，命中正片第 1 话
        val mixed = listOf(
            DanmakuRepository.DandanV2Episode("sp1", "SP1 番外"),
            DanmakuRepository.DandanV2Episode("ova1", "OVA 1"),
            DanmakuRepository.DandanV2Episode("pv1", "PV1 预告"),
            DanmakuRepository.DandanV2Episode("half", "第1.5话 总集篇"),
            DanmakuRepository.DandanV2Episode("ep1", "第2季 第1话 正片"),
            DanmakuRepository.DandanV2Episode("ep3", "第2季 第3话 正片"),
        )
        assertEquals("ep1", DanmakuRepository.pickDandanV2Episode(mixed, episode = 1)?.episodeId)
        // 缺失第 2 集：禁止回退到数组下标 1（ep3）或第 1 集
        assertEquals(null, DanmakuRepository.pickDandanV2Episode(mixed, episode = 2))
        // 越界第 15 集：严格返回 null，禁止回退到 episodes.firstOrNull()
        assertEquals(null, DanmakuRepository.pickDandanV2Episode(mixed, episode = 15))
        // 仅含小数半集时不得误当电影唯一正片匹配第 1 集
        assertEquals(
            null,
            DanmakuRepository.pickDandanV2Episode(
                listOf(DanmakuRepository.DandanV2Episode("h1", "第1.5话 回顾")),
                episode = 1,
            ),
        )

        // 电影唯一无编号正片：仅 episode == 1 允许命中，episode == 2 必须返回 null
        val movieEps = listOf(
            DanmakuRepository.DandanV2Episode("pv", "预告片"),
            DanmakuRepository.DandanV2Episode("main", "千与千寻"),
        )
        assertEquals("main", DanmakuRepository.pickDandanV2Episode(movieEps, episode = 1, isMovie = true)?.episodeId)
        assertEquals(null, DanmakuRepository.pickDandanV2Episode(movieEps, episode = 2, isMovie = true))

        // Season 0（特别篇）：只匹配特别篇序号，不串正片
        val withSpecials = listOf(
            DanmakuRepository.DandanV2Episode("reg2", "第2话 正片"),
            DanmakuRepository.DandanV2Episode("sp1", "SP1 番外"),
            DanmakuRepository.DandanV2Episode("sp2", "SP2 温泉回"),
        )
        assertEquals("sp2", DanmakuRepository.pickDandanV2Episode(withSpecials, episode = 2, seasonNumber = 0)?.episodeId)
        assertEquals(null, DanmakuRepository.pickDandanV2Episode(withSpecials, episode = 3, seasonNumber = 0))

        // 续季高起始连续绝对集号（13~15 话）：仅第 2 季及以上允许按季内偏移换算，第 1 季禁止误配
        val absSeason2 = listOf(
            DanmakuRepository.DandanV2Episode("e13", "第13话"),
            DanmakuRepository.DandanV2Episode("e14", "第14话"),
            DanmakuRepository.DandanV2Episode("e15", "第15话"),
        )
        assertEquals("e13", DanmakuRepository.pickDandanV2Episode(absSeason2, episode = 1, seasonNumber = 2)?.episodeId)
        assertEquals(null, DanmakuRepository.pickDandanV2Episode(absSeason2, episode = 1, seasonNumber = 1))
        // 仅缺第 1 话（从第 2 话起）：禁止把第 2 话错当第 1 话
        val missingEp1 = listOf(
            DanmakuRepository.DandanV2Episode("e2", "第2话"),
            DanmakuRepository.DandanV2Episode("e3", "第3话"),
        )
        assertEquals(null, DanmakuRepository.pickDandanV2Episode(missingEp1, episode = 1, seasonNumber = 2))
    }

    @Test
    fun v2RejectsIrrelevantCandidatesAndFallsBackAcrossRankedAnimes() = runBlocking {
        // 1. 仅返回完全不相关候选时必须拒绝，绝不硬选拉取弹幕
        val commentHits = AtomicInteger(0)
        val irrelevantRepo = DanmakuRepository(
            http = mockHttp { req ->
                val u = req.url.toString()
                when {
                    u.contains("/api/v2/search/episodes") ->
                        200 to """{"animes":[{"animeId":9,"animeTitle":"毫不相干的作品","episodes":[{"episodeId":901,"episodeTitle":"第1话"}]}]}"""
                    u.contains("/api/v2/comment/") -> {
                        commentHits.incrementAndGet()
                        200 to """{"count":1,"comments":[{"cid":1,"p":"1.0,1,16777215,u","m":"错剧弹幕"}]}"""
                    }
                    else -> 404 to "{}"
                }
            },
        )
        val noMatch = irrelevantRepo.fetchForTitle(
            keyword = "葬送的芙莉莲",
            episode = 1,
            durationMs = 1_400_000L,
            sourceSetting = "自定义",
            customBaseUrl = "https://dm.test",
        )
        assertTrue("无关候选必须被门槛过滤", noMatch.items.isEmpty())
        assertEquals("被过滤后不应发起评论拉取", 0, commentHits.get())

        // 2. 排序第 1 的达标作品缺第 15 集时，应顺延尝试第 2 个达标作品而非回退第 1 集
        val pickedCommentIds = mutableListOf<String>()
        val fallbackRepo = DanmakuRepository(
            http = mockHttp { req ->
                val u = req.url.toString()
                when {
                    u.contains("/api/v2/search/episodes") ->
                        200 to """
                            {"animes":[
                              {"animeId":1,"animeTitle":"测试物语","type":"tvseries","episodes":[
                                {"episodeId":101,"episodeTitle":"第1话"},
                                {"episodeId":102,"episodeTitle":"第2话"}
                              ]},
                              {"animeId":2,"animeTitle":"测试物语 完整版","type":"tvseries","episodes":[
                                {"episodeId":201,"episodeTitle":"第1话"},
                                {"episodeId":215,"episodeTitle":"第15话"}
                              ]}
                            ]}
                        """.trimIndent()
                    u.contains("/api/v2/comment/215") -> {
                        pickedCommentIds += "215"
                        200 to """{"count":1,"comments":[{"cid":15,"p":"5.0,1,16777215,u","m":"第15话正确弹幕"}]}"""
                    }
                    u.contains("/api/v2/comment/") -> {
                        pickedCommentIds += u
                        200 to """{"count":1,"comments":[{"cid":1,"p":"1.0,1,16777215,u","m":"错误集弹幕"}]}"""
                    }
                    else -> 404 to "{}"
                }
            },
        )
        val ep15 = fallbackRepo.fetchForTitle(
            keyword = "测试物语",
            episode = 15,
            durationMs = 1_400_000L,
            sourceSetting = "自定义",
            customBaseUrl = "https://dm.test",
            isMovie = false,
        )
        assertEquals(listOf("215"), pickedCommentIds)
        assertEquals(listOf("第15话正确弹幕"), ep15.items.map { it.text })
    }

    @Test
    fun v2MultiSeasonNeverFallsBackToSeason1AndMatchesSeasonVariants() = runBlocking {
        // 1. 库里只有第 1 季时，请求第 2 季回退裸剧名搜索也不得误用第 1 季
        val onlySeason1Repo = DanmakuRepository(
            http = mockHttp { req ->
                val u = req.url.toString()
                when {
                    u.contains("/api/v2/search/episodes") && u.endsWith("anime=${java.net.URLEncoder.encode("进击的巨人", "UTF-8")}") ->
                        200 to """{"animes":[{"animeId":1,"animeTitle":"进击的巨人","type":"tvseries","episodes":[{"episodeId":101,"episodeTitle":"第1话"}]}]}"""
                    u.contains("/api/v2/search/episodes") -> 200 to """{"animes":[]}"""
                    u.contains("/api/v2/comment/101") ->
                        200 to """{"count":1,"comments":[{"cid":1,"p":"1.0,1,16777215,u","m":"第一季弹幕"}]}"""
                    else -> 404 to "{}"
                }
            },
        )
        val s2Miss = onlySeason1Repo.fetchForTitle(
            keyword = "进击的巨人",
            episode = 1,
            durationMs = 1_400_000L,
            sourceSetting = "自定义",
            customBaseUrl = "https://dm.test",
            seasonNumber = 2,
            isMovie = false,
        )
        assertTrue("第 2 季找不到时绝不能串到第 1 季", s2Miss.items.isEmpty())

        // 2. 裸剧名返回全系列列表时，保留 seasonNumber 上下文精准选中 Season 2 / II
        val multiSeasonRepo = DanmakuRepository(
            http = mockHttp { req ->
                val u = req.url.toString()
                when {
                    u.contains("/api/v2/search/episodes") && u.endsWith("anime=${java.net.URLEncoder.encode("进击的巨人", "UTF-8")}") ->
                        200 to """
                            {"animes":[
                              {"animeId":1,"animeTitle":"进击的巨人","type":"tvseries","episodes":[{"episodeId":101,"episodeTitle":"第1话"}]},
                              {"animeId":3,"animeTitle":"进击的巨人 第三季","type":"tvseries","episodes":[{"episodeId":301,"episodeTitle":"第1话"}]},
                              {"animeId":2,"animeTitle":"进击的巨人 II","type":"tvseries","episodes":[{"episodeId":201,"episodeTitle":"第1话"}]}
                            ]}
                        """.trimIndent()
                    u.contains("/api/v2/search/episodes") -> 200 to """{"animes":[]}"""
                    u.contains("/api/v2/comment/201") ->
                        200 to """{"count":1,"comments":[{"cid":2,"p":"2.0,1,16777215,u","m":"第二季正确弹幕"}]}"""
                    else -> 404 to "{}"
                }
            },
        )
        val s2Hit = multiSeasonRepo.fetchForTitle(
            keyword = "进击的巨人",
            episode = 1,
            durationMs = 1_400_000L,
            sourceSetting = "自定义",
            customBaseUrl = "https://dm.test",
            seasonNumber = 2,
            isMovie = false,
        )
        assertEquals(listOf("第二季正确弹幕"), s2Hit.items.map { it.text })
    }

    @Test
    fun movieVsSeriesReleaseYearAndSequelNumberDisambiguation() = runBlocking {
        // 1. 电影区分同名剧集与不同年代老版重拍
        val movieRepo = DanmakuRepository(
            http = mockHttp { req ->
                val u = req.url.toString()
                when {
                    u.contains("/api/v2/search/episodes") ->
                        200 to """
                            {"animes":[
                              {"animeId":1,"animeTitle":"沙丘 (1984)","type":"movie","episodes":[{"episodeId":1984,"episodeTitle":"正片"}]},
                              {"animeId":2,"animeTitle":"沙丘","type":"tvseries","episodes":[
                                {"episodeId":301,"episodeTitle":"第1集"},{"episodeId":302,"episodeTitle":"第2集"},
                                {"episodeId":303,"episodeTitle":"第3集"},{"episodeId":304,"episodeTitle":"第4集"}
                              ]},
                              {"animeId":3,"animeTitle":"沙丘 (2021)","type":"movie","episodes":[{"episodeId":2021,"episodeTitle":"沙丘"}]}
                            ]}
                        """.trimIndent()
                    u.contains("/api/v2/comment/2021") ->
                        200 to """{"count":1,"comments":[{"cid":21,"p":"3.0,1,16777215,u","m":"2021电影弹幕"}]}"""
                    else -> 404 to "{}"
                }
            },
        )
        val dune2021 = movieRepo.fetchForTitle(
            keyword = "沙丘",
            episode = 1,
            durationMs = 9_000_000L,
            sourceSetting = "自定义",
            customBaseUrl = "https://dm.test",
            releaseYear = 2021,
            isMovie = true,
        )
        assertEquals(listOf("2021电影弹幕"), dune2021.items.map { it.text })

        // 2. 只有 1984 老版电影时，观看 2021 新版应直接拒绝且不拉取评论
        val oldCommentHits = AtomicInteger(0)
        val oldOnlyRepo = DanmakuRepository(
            http = mockHttp { req ->
                val u = req.url.toString()
                when {
                    u.contains("/api/v2/search/episodes") ->
                        200 to """{"animes":[{"animeId":1,"animeTitle":"沙丘 (1984)","type":"movie","episodes":[{"episodeId":1984,"episodeTitle":"正片"}]}]}"""
                    u.contains("/api/v2/comment/1984") -> {
                        oldCommentHits.incrementAndGet()
                        200 to """{"count":1,"comments":[{"cid":84,"p":"1.0,1,16777215,u","m":"1984老版弹幕"}]}"""
                    }
                    else -> 404 to "{}"
                }
            },
        )
        val oldRejected = oldOnlyRepo.fetchForTitle(
            keyword = "沙丘",
            episode = 1,
            durationMs = 9_000_000L,
            sourceSetting = "自定义",
            customBaseUrl = "https://dm.test",
            releaseYear = 2021,
            isMovie = true,
        )
        assertTrue("年代悬殊的重拍旧片不应被误匹配", oldRejected.items.isEmpty())
        assertEquals("被年份门槛拦截后不应发起评论拉取", 0, oldCommentHits.get())

        // 3. 播电影但库里只有多集同名剧集时拒绝错配；播续集「流浪地球2」但库里只有首部「流浪地球」时拒绝错配
        assertTrue(
            DanmakuRepository.scoreDanmakuTitle("流浪地球2", "流浪地球", isMovie = true) < DanmakuRepository.MIN_ANIME_MATCH_SCORE,
        )
        assertTrue(
            DanmakuRepository.scoreDanmakuTitle(
                query = "三体",
                candidateTitle = "三体",
                candidateType = "tvseries",
                isMovie = true,
                candidateEpisodeCount = 30,
            ) < DanmakuRepository.MIN_ANIME_MATCH_SCORE,
        )
    }

    @Test
    fun v3RejectsUnqualifiedAndOutOfRangeCandidatesWithoutBlindFallback() = runBlocking {
        val danmuHits = AtomicInteger(0)
        val http = mockHttp { req ->
            val u = req.url.toString()
            when {
                u.contains("/search/animetitle") && u.contains(java.net.URLEncoder.encode("越界测试番", "UTF-8")) ->
                    200 to """{"animas":[{"anid":"a1","animeName":"越界测试番","episodeCount":12}]}"""
                u.contains("/search/animetitle") && u.contains(java.net.URLEncoder.encode("无关测试番", "UTF-8")) ->
                    200 to """{"animas":[{"anid":"a2","animeName":"完全不同的剧","episodeCount":24}]}"""
                u.contains("/search/animetitle") && u.contains(java.net.URLEncoder.encode("多季测试番", "UTF-8")) ->
                    200 to """{"animas":[{"anid":"a3","animeName":"多季测试番","episodeCount":12}]}"""
                u.contains("/danmuInfo") -> {
                    danmuHits.incrementAndGet()
                    200 to """{"danmakuInfo":[{"mid":"m1","text":"错误弹幕","time":1000}]}"""
                }
                else -> 404 to "{}"
            }
        }
        val repo = DanmakuRepository(http)

        // 集数越界（共 12 集请求第 15 集）
        assertTrue(repo.fetchForTitle("越界测试番", episode = 15, durationMs = 1_400_000L, sourceSetting = "弹弹play").items.isEmpty())
        // 候选全部不相关
        assertTrue(repo.fetchForTitle("无关测试番", episode = 1, durationMs = 1_400_000L, sourceSetting = "弹弹play").items.isEmpty())
        // 第 2 季仅搜到第 1 季，禁止回退裸剧名
        assertTrue(repo.fetchForTitle("多季测试番", episode = 1, durationMs = 1_400_000L, sourceSetting = "弹弹play", seasonNumber = 2).items.isEmpty())
        assertEquals("不达标/越界/错季时不得盲目拉取 v3 danmuInfo", 0, danmuHits.get())
    }

    @Test
    fun findLocalXmlFilesRespectsSeasonAndStrictEpisodeNumber() {
        val dmDir = java.nio.file.Files.createTempDirectory("danmaku-local-strict").toFile()
        try {
            java.io.File(dmDir, "三体_S01E01.xml").writeText("<i/>")
            java.io.File(dmDir, "三体_S02E01.xml").writeText("<i/>")
            java.io.File(dmDir, "三体_第2季_第5集.xml").writeText("<i/>")
            java.io.File(dmDir, "三体_SP1.xml").writeText("<i/>")
            java.io.File(dmDir, "三体.xml").writeText("<i/>")

            val s1e1 = DanmakuRepository.findLocalXmlFiles(null, dmDir, null, "三体", episode = 1, seasonNumber = 1)
                .map { it.name }.toSet()
            assertEquals(setOf("三体_S01E01.xml", "三体.xml"), s1e1)

            val s2e1 = DanmakuRepository.findLocalXmlFiles(null, dmDir, null, "三体", episode = 1, seasonNumber = 2)
                .map { it.name }.toSet()
            assertEquals(setOf("三体_S02E01.xml"), s2e1)

            // 第 2 季第 2 集：不得把「第2季_第5集」里的季号 2 误认成第 2 集，也不得加载无集号「三体.xml」
            val s2e2 = DanmakuRepository.findLocalXmlFiles(null, dmDir, null, "三体", episode = 2, seasonNumber = 2)
                .map { it.name }.toSet()
            assertTrue("不应误匹配第 2 季第 5 集或无集号文件：$s2e2", s2e2.isEmpty())

            val s2e5 = DanmakuRepository.findLocalXmlFiles(null, dmDir, null, "三体", episode = 5, seasonNumber = 2)
                .map { it.name }.toSet()
            assertEquals(setOf("三体_第2季_第5集.xml"), s2e5)

            val sp1 = DanmakuRepository.findLocalXmlFiles(null, dmDir, null, "三体", episode = 1, seasonNumber = 0)
                .map { it.name }.toSet()
            assertEquals(setOf("三体_SP1.xml"), sp1)
        } finally {
            dmDir.deleteRecursively()
        }
    }

    @Test
    fun seasonNameSubtitlePrioritizesArcMatchAndPreventsWrongArc() = runBlocking {
        assertEquals("游郭篇", DanmakuRepository.extractSeasonSubtitle("鬼灭之刃", "游郭篇"))
        assertEquals("游郭篇", DanmakuRepository.extractSeasonSubtitle("鬼灭之刃", "第 2 季：游郭篇"))
        assertEquals("游郭篇", DanmakuRepository.extractSeasonSubtitle("鬼灭之刃", "鬼灭之刃 游郭篇"))
        assertEquals("最终季", DanmakuRepository.extractSeasonSubtitle("进击的巨人", "进击的巨人 最终季"))
        assertEquals(null, DanmakuRepository.extractSeasonSubtitle("鬼灭之刃", "第 2 季"))
        assertEquals(null, DanmakuRepository.extractSeasonSubtitle("鬼灭之刃", "Season 2"))
        assertEquals(null, DanmakuRepository.extractSeasonSubtitle("鬼灭之刃", "Specials"))

        val queries = mutableListOf<String>()
        val arcRepo = DanmakuRepository(
            http = mockHttp { req ->
                val u = req.url.toString()
                queries += u
                when {
                    u.contains("/api/v2/search/episodes") &&
                        u.contains(java.net.URLEncoder.encode("鬼灭之刃 游郭篇", "UTF-8")) ->
                        200 to """
                            {"animes":[
                              {"animeId":1,"animeTitle":"鬼灭之刃","type":"tvseries","episodes":[{"episodeId":101,"episodeTitle":"第1话"}]},
                              {"animeId":2,"animeTitle":"鬼灭之刃 无限列车篇","type":"tvseries","episodes":[{"episodeId":201,"episodeTitle":"第1话"}]},
                              {"animeId":3,"animeTitle":"鬼灭之刃 游郭篇","type":"tvseries","episodes":[{"episodeId":301,"episodeTitle":"第1话 音柱"}]}
                            ]}
                        """.trimIndent()
                    u.contains("/api/v2/comment/301") ->
                        200 to """{"count":1,"comments":[{"cid":31,"p":"2.0,1,16777215,u","m":"游郭篇弹幕"}]}"""
                    else -> 404 to "{}"
                }
            },
        )
        val hit = arcRepo.fetchForTitle(
            keyword = "鬼灭之刃",
            episode = 1,
            durationMs = 1_400_000L,
            sourceSetting = "自定义",
            customBaseUrl = "https://dm.test",
            seasonNumber = 2,
            isMovie = false,
            seasonName = "第 2 季：游郭篇",
        )
        assertEquals(listOf("游郭篇弹幕"), hit.items.map { it.text })
        assertEquals("鬼灭之刃 游郭篇", hit.matchedTitle)
        assertEquals("自定义", hit.sourceLabel)
        assertTrue(
            "有副标题的季名应排在检索首位：${queries.first()}",
            queries.first().contains(java.net.URLEncoder.encode("鬼灭之刃 游郭篇", "UTF-8")),
        )

        // 若库里仅有「无限列车篇」和第 1 季「鬼灭之刃」，查「游郭篇」必须拒绝，绝不串篇
        val wrongArcRepo = DanmakuRepository(
            http = mockHttp { req ->
                val u = req.url.toString()
                when {
                    u.contains("/api/v2/search/episodes") ->
                        200 to """
                            {"animes":[
                              {"animeId":1,"animeTitle":"鬼灭之刃","type":"tvseries","episodes":[{"episodeId":101,"episodeTitle":"第1话"}]},
                              {"animeId":2,"animeTitle":"鬼灭之刃 无限列车篇","type":"tvseries","episodes":[{"episodeId":201,"episodeTitle":"第1话"}]}
                            ]}
                        """.trimIndent()
                    u.contains("/api/v2/comment/") ->
                        200 to """{"count":1,"comments":[{"cid":1,"p":"1.0,1,16777215,u","m":"串篇弹幕"}]}"""
                    else -> 404 to "{}"
                }
            },
        )
        val wrongArcRes = wrongArcRepo.fetchForTitle(
            keyword = "鬼灭之刃",
            episode = 1,
            durationMs = 1_400_000L,
            sourceSetting = "自定义",
            customBaseUrl = "https://dm.test",
            seasonNumber = 2,
            isMovie = false,
            seasonName = "游郭篇",
        )
        assertTrue("未命中指定季副标题且无对应季号时不得串到其他篇章", wrongArcRes.items.isEmpty())
    }

    @Test
    fun originalTitleFallbackMatchesForeignCatalogAndRespectsRateLimitAndSeasonGuard() = runBlocking {
        // 1. 主标题搜不到时，自动用 OriginalTitle 回退搜索并精准命中
        val searchUrls = mutableListOf<String>()
        val origRepo = DanmakuRepository(
            http = mockHttp { req ->
                val u = req.url.toString()
                if (u.contains("/api/v2/search/episodes")) searchUrls += u
                when {
                    u.contains("/api/v2/search/episodes") &&
                        u.contains(java.net.URLEncoder.encode("葬送のフリーレン", "UTF-8")) ->
                        200 to """{"animes":[{"animeId":88,"animeTitle":"葬送のフリーレン","type":"tvseries","episodes":[{"episodeId":8801,"episodeTitle":"第1话"}]}]}"""
                    u.contains("/api/v2/search/episodes") -> 200 to """{"animes":[]}"""
                    u.contains("/api/v2/comment/8801") ->
                        200 to """{"count":1,"comments":[{"cid":8,"p":"1.0,1,16777215,u","m":"原名命中弹幕"}]}"""
                    else -> 404 to "{}"
                }
            },
        )
        val byOrig = origRepo.fetchForTitle(
            keyword = "葬送的芙莉莲",
            episode = 1,
            durationMs = 1_400_000L,
            sourceSetting = "自定义",
            customBaseUrl = "https://dm.test",
            isMovie = false,
            originalTitle = "葬送のフリーレン",
        )
        assertEquals(listOf("原名命中弹幕"), byOrig.items.map { it.text })
        assertEquals("葬送のフリーレン", byOrig.matchedTitle)
        assertEquals(2, searchUrls.size)

        // 2. 主标题直接命中时，不额外发 OriginalTitle 请求
        val primaryOnlyHits = AtomicInteger(0)
        val primaryHitRepo = DanmakuRepository(
            http = mockHttp { req ->
                val u = req.url.toString()
                when {
                    u.contains("/api/v2/search/episodes") -> {
                        primaryOnlyHits.incrementAndGet()
                        200 to """{"animes":[{"animeId":7,"animeTitle":"千と千尋の神隠し","type":"movie","episodes":[{"episodeId":701,"episodeTitle":"正片"}]}]}"""
                    }
                    u.contains("/api/v2/comment/701") ->
                        200 to """{"count":1,"comments":[{"cid":7,"p":"2.0,1,16777215,u","m":"千寻弹幕"}]}"""
                    else -> 404 to "{}"
                }
            },
        )
        val scoredByOrig = primaryHitRepo.fetchForTitle(
            keyword = "千与千寻",
            episode = 1,
            durationMs = 7_500_000L,
            sourceSetting = "自定义",
            customBaseUrl = "https://dm.test",
            isMovie = true,
            originalTitle = "千と千尋の神隠し",
        )
        assertEquals(listOf("千寻弹幕"), scoredByOrig.items.map { it.text })
        assertEquals("凭借 OriginalTitle 评分在首次搜索即命中，无需二次查询", 1, primaryOnlyHits.get())

        // 3. 遇 429 限流立即短路，绝不继续拿 OriginalTitle 放大请求
        val rateLimitedHits = AtomicInteger(0)
        val limitedRepo = DanmakuRepository(
            http = mockHttp {
                rateLimitedHits.incrementAndGet()
                429 to "{}"
            },
        )
        assertTrue(
            limitedRepo.fetchForTitle(
                keyword = "葬送的芙莉莲",
                episode = 1,
                durationMs = 1_400_000L,
                sourceSetting = "自定义",
                customBaseUrl = "https://limited.test",
                originalTitle = "葬送のフリーレン",
            ).items.isEmpty(),
        )
        assertEquals(1, rateLimitedHits.get())

        // 4. 第 2 季使用 OriginalTitle 评分时依然禁止误中第 1 季原名
        assertTrue(
            DanmakuRepository.scoreDanmakuTitle(
                query = "进击的巨人",
                candidateTitle = "進撃の巨人",
                seasonNumber = 2,
                isMovie = false,
                originalTitle = "進撃の巨人",
            ) < DanmakuRepository.MIN_ANIME_MATCH_SCORE,
        )
    }
}
