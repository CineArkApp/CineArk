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
            "应使用最佳命中名（URL 编码）：${episodeUrls[0]}",
            episodeUrls[0].contains(java.net.URLEncoder.encode("进击的巨人 最终季", "UTF-8"))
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
    fun fetchForTitleAggregatesDandanAndCustomSourcesConcurrentlyAndRespectsLocalOnly() = runBlocking {
        val hitUrls = java.util.concurrent.CopyOnWriteArrayList<String>()
        val http = mockHttp { req ->
            val url = req.url.toString()
            hitUrls.add(url)
            when {
                url.startsWith("https://api.dandanplay.net") && url.contains("/search/animetitle") ->
                    200 to """{"animas":[{"anid":"a1","animeName":"测试番","episodeCount":12}]}"""
                url.startsWith("https://api.dandanplay.net") && url.contains("/danmuInfo") ->
                    200 to """{"danmakuInfo":[{"mid":"d1","text":"官方弹幕","time":1000},{"mid":"d2","text":"重复弹幕","time":2000}]}"""
                url.startsWith("https://custom.danmaku.test/api/v3/search/animetitle") ->
                    200 to """{"animas":[{"anid":"c1","animeName":"测试番自定义","episodeCount":12}]}"""
                url.startsWith("https://custom.danmaku.test/api/v3/danmuInfo") ->
                    200 to """{"danmakuInfo":[{"mid":"c1","text":"重复弹幕","time":2000},{"mid":"c2","text":"自定义弹幕","time":3000}]}"""
                else -> 404 to "{}"
            }
        }
        val repo = DanmakuRepository(http)

        val multi = repo.fetchForTitle(
            keyword = "测试番",
            episode = 1,
            durationMs = 1_400_000L,
            sourceSetting = "弹弹play,自定义",
            customBaseUrl = "https://custom.danmaku.test/",
        )
        assertEquals(listOf("官方弹幕", "重复弹幕", "自定义弹幕"), multi.items.map { it.text })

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
    fun fetchForTitleLoadsLocalFilesAndSidecarUrlsAndMergesWithDandan() = runBlocking {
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

            // 仅本地文件：零网络请求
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

            // 本地 + 外挂 URL + 弹弹play 合并去重
            val merged = repo.fetchForTitle(
                keyword = "测试番",
                episode = 1,
                durationMs = 1_400_000L,
                sourceSetting = "仅本地,弹弹play",
                localDanmakuUrls = listOf("https://server.local/sidecar.xml"),
                streamUrl = videoFile.toURI().toString(),
                localDanmakuDir = dmDir,
            )
            assertEquals(
                listOf("同目录弹幕", "本地库弹幕", "服务端外挂弹幕", "在线弹幕"),
                merged.items.map { it.text },
            )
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

            // forceRefresh=true 跳过缓存重新拉取并覆盖旧缓存
            val refreshed = repo.fetchForTitle("缓存测试番", episode = 1, durationMs = 1_400_000L, sourceSetting = "弹弹play", releaseYear = 2018, forceRefresh = true)
            assertTrue(calls > callsAfterFirst)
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
}
