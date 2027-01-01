package app.cineark.tv.feature.player

import android.graphics.Bitmap
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.data.cache.CachePolicy
import app.cineark.tv.core.data.cache.DiskLruFileCache
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaChapter
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.TrickplayInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.ResponseBody.Companion.asResponseBody
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import app.cineark.tv.feature.server.cacheScope

class SeekThumbnailProviderTest {
    @Test
    fun previewInputHonorsLimitEvenWhenLengthIsUnknown() {
        val bytes = byteArrayOf(1, 2, 3)
        assertNull(bytes.toResponseBody().readPreviewBytes(2))
        assertArrayEquals(bytes, bytes.toResponseBody().readPreviewBytes(3))
        assertNull(okio.Buffer().write(bytes).asResponseBody(null, -1L).readPreviewBytes(2))
        assertArrayEquals(bytes, okio.Buffer().write(bytes).asResponseBody(null, -1L).readPreviewBytes(3))
    }

    @Test
    fun bifDiskAndMissingEntriesAreScopedToRouteUserAndToken() = runBlocking {
        val dir = java.nio.file.Files.createTempDirectory("bif_scope").toFile()
        try {
            val disk = app.cineark.tv.core.data.cache.DiskLruFileCache(dir, 100_000L)
            val server = MediaServer("s", "S", "https://a.test", ServerType.JELLYFIN, "tok", "u")
            val item = LibraryItem("movie", "Movie", ItemType.MOVIE)
            val hits = AtomicInteger()
            val bytes = buildSampleBif(listOf(0 to byteArrayOf(1, 2, 3)))
            val http = OkHttpClient.Builder().addInterceptor { chain ->
                hits.incrementAndGet()
                if (chain.request().url.host == "a.test") okHttpResponse(chain, 200, bytes)
                else okHttpResponse(chain, 404)
            }.build()
            suspend fun load(srv: MediaServer) {
                val session = SeekThumbnailSession(srv, item, "src", http, disk)
                try { session.thumbnailAt(0L) } finally { session.release() }
            }
            load(server)
            load(server)
            assertEquals(1, hits.get())
            load(server.copy(userId = "new"))
            load(server.copy(accessToken = "new"))
            val alternate = server.copy(baseUrl = "https://b.test")
            load(alternate)
            load(alternate)
            assertEquals(4, hits.get())
            load(alternate.copy(accessToken = "new"))
            load(alternate.copy(userId = "new"))
            assertEquals(6, hits.get())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun transientBifFailureRetriesInSameSessionWithoutBlockingApi() = runBlocking {
        var now = 1_000_000L
        SeekThumbnailSession.bifClockMs = { now }
        val hits = AtomicInteger()
        val http = OkHttpClient.Builder()
            .addInterceptor(app.cineark.tv.core.data.net.RequestBackoff { now })
            .addInterceptor { chain ->
                if (chain.request().url.encodedPath.endsWith("index.bif")) {
                    hits.incrementAndGet()
                    okHttpResponse(chain, 503)
                } else okHttpResponse(chain, 200)
            }.build()
        val server = MediaServer("s", "S", "https://a.test", ServerType.JELLYFIN, "tok", "u")
        val session = SeekThumbnailSession(server, LibraryItem("m", "M", ItemType.MOVIE), "src", http)
        try {
            session.thumbnailAt(0L)
            http.newCall(okhttp3.Request.Builder().url("https://a.test/api").build()).execute().use {
                assertEquals(200, it.code)
            }
            now += 4000L
            session.thumbnailAt(0L)
            assertEquals(1, hits.get())
            now += 6000L
            session.thumbnailAt(0L)
            assertEquals(2, hits.get())
        } finally {
            session.release()
        }
    }

    @Before
    fun setUp() {
        SeekThumbnailSession.clearBifNegativeCache()
        SeekThumbnailSession.bifClockMs = { System.currentTimeMillis() }
    }

    @After
    fun tearDown() {
        SeekThumbnailSession.clearBifNegativeCache()
        SeekThumbnailSession.bifClockMs = { System.currentTimeMillis() }
    }

    private fun writeIntLE(out: ByteArrayOutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value ushr 8) and 0xFF)
        out.write((value ushr 16) and 0xFF)
        out.write((value ushr 24) and 0xFF)
    }

    private fun buildSampleBif(frames: List<Pair<Int, ByteArray>>, multiplierMs: Int = 1000): ByteArray {
        val out = ByteArrayOutputStream()
        // 8-byte Roku/Emby BIF magic
        out.write(byteArrayOf(0x89.toByte(), 0x42, 0x49, 0x46, 0x0D, 0x0A, 0x1A, 0x0A))
        writeIntLE(out, 0) // version
        writeIntLE(out, frames.size) // count
        writeIntLE(out, multiplierMs) // timestamp multiplier
        repeat(64 - 20) { out.write(0) } // reserved padding to byte 64

        val indexSize = (frames.size + 1) * 8
        var dataOffset = 64 + indexSize
        for ((ts, payload) in frames) {
            writeIntLE(out, ts)
            writeIntLE(out, dataOffset)
            dataOffset += payload.size
        }
        // Sentinel entry
        writeIntLE(out, -1)
        writeIntLE(out, dataOffset)
        for ((_, payload) in frames) {
            out.write(payload)
        }
        return out.toByteArray()
    }

    @Test
    fun bifIndexParsesAndFindsNearestFrameByBinarySearch() {
        val f0 = byteArrayOf(0x01, 0x02, 0x03)
        val f1 = byteArrayOf(0x0A, 0x0B)
        val f2 = byteArrayOf(0x11, 0x12, 0x13, 0x14)
        val raw = buildSampleBif(listOf(0 to f0, 10 to f1, 20 to f2), multiplierMs = 1000)

        val idx = BifIndex.parse(raw)
        assertNotNull(idx)
        assertEquals(3, idx!!.frameCount)
        assertArrayEquals(f0, idx.frameBytesAt(0L))
        assertArrayEquals(f0, idx.frameBytesAt(9_999L))
        assertArrayEquals(f1, idx.frameBytesAt(10_000L))
        assertArrayEquals(f1, idx.frameBytesAt(18_500L))
        assertArrayEquals(f2, idx.frameBytesAt(25_000L))
        assertNull(BifIndex.parse(byteArrayOf(1, 2, 3, 4)))
    }

    @Test
    fun trickplayTileCoordMapsAcrossMultipleSheets() {
        val info = TrickplayInfo(
            width = 320,
            height = 180,
            tileWidth = 10,
            tileHeight = 10,
            thumbnailCount = 250,
            intervalMs = 10_000,
        )
        assertEquals(TrickplayTileCoord(tileIndex = 0, col = 0, row = 0), info.tileCoordFor(0L))
        assertEquals(TrickplayTileCoord(tileIndex = 0, col = 5, row = 2), info.tileCoordFor(250_000L))
        assertEquals(TrickplayTileCoord(tileIndex = 1, col = 3, row = 0), info.tileCoordFor(1_030_000L))
        // 超出总时长应限幅到最后一帧（index 249）
        assertEquals(TrickplayTileCoord(tileIndex = 2, col = 9, row = 4), info.tileCoordFor(9_999_000L))
    }

    @Test
    fun findChapterImageIndexSkipsTaglessChaptersAndPicksNearest() {
        val chapters = listOf(
            MediaChapter(name = "Intro", startMs = 0L, imageTag = "tag0"),
            MediaChapter(name = "NoImg", startMs = 60_000L, imageTag = null),
            MediaChapter(name = "Act 2", startMs = 300_000L, imageTag = "tag2"),
        )
        assertEquals(0 to "tag0", findChapterImageIndex(chapters, 120_000L))
        assertEquals(2 to "tag2", findChapterImageIndex(chapters, 310_000L))
        assertNull(findChapterImageIndex(listOf(MediaChapter("x", 0L, null)), 10_000L))
    }

    @Test
    fun findChapterImageIndexHandlesUnsortedAndExplicitChapterIndex() {
        val unsorted = listOf(
            MediaChapter(name = "Act 2", startMs = 300_000L, imageTag = "tag5", chapterIndex = 5),
            MediaChapter(name = "Act 1", startMs = 60_000L, imageTag = "tag2", chapterIndex = 2),
        )
        assertEquals(2 to "tag2", findChapterImageIndex(unsorted, 120_000L))
        assertEquals(5 to "tag5", findChapterImageIndex(unsorted, 350_000L))
    }

    private fun okHttpResponse(
        chain: Interceptor.Chain,
        code: Int,
        bytes: ByteArray = ByteArray(0),
        contentType: String = "application/octet-stream",
    ): Response = Response.Builder()
        .request(chain.request())
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message(if (code in 200..299) "OK" else "ERR")
        .body(bytes.toResponseBody(contentType.toMediaType()))
        .build()

    @Test
    fun concurrentTrickplayRequestsForSameTileIssueSingleHttpCall() = runBlocking {
        val trickplayHits = AtomicInteger(0)
        val firstStarted = CountDownLatch(1)
        val releaseGate = CountDownLatch(1)

        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val path = chain.request().url.encodedPath
                if (path.contains("/Trickplay/")) {
                    trickplayHits.incrementAndGet()
                    firstStarted.countDown()
                    releaseGate.await(3, TimeUnit.SECONDS)
                    okHttpResponse(chain, 200, byteArrayOf(1, 2, 3, 4), "image/jpeg")
                } else {
                    okHttpResponse(chain, 404)
                }
            }
            .build()

        val trickplay = TrickplayInfo(
            width = 320,
            height = 180,
            tileWidth = 10,
            tileHeight = 10,
            thumbnailCount = 200,
            intervalMs = 10_000,
        )
        val server = MediaServer(
            id = "jf-1",
            name = "Jellyfin",
            baseUrl = "https://jf.test",
            type = ServerType.JELLYFIN,
            accessToken = "tok-1",
        )
        val item = LibraryItem(
            id = "movie-1",
            name = "Demo",
            type = ItemType.MOVIE,
            trickplay = mapOf("src-1" to trickplay),
        )
        val session = SeekThumbnailSession(server, item, "src-1", http)
        try {
            val first = async(Dispatchers.Default) { session.thumbnailAt(0L) }
            assertTrue("首条瓦片请求应进入网络层", firstStarted.await(3, TimeUnit.SECONDS))

            val rest = listOf(10_000L, 20_000L, 30_000L).map { pos ->
                async(Dispatchers.Default) { session.thumbnailAt(pos) }
            }
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
            while (session.inFlightTileWaiterCount() < 4 && System.nanoTime() < deadline) {
                delay(5)
            }
            assertEquals("同瓦片并发请求应全部合并到同一在途下载", 4, session.inFlightTileWaiterCount())

            releaseGate.countDown()
            (listOf(first) + rest).awaitAll()

            assertEquals("同一雪碧图瓦片的 4 次并发请求只应发出 1 次 HTTP 下载", 1, trickplayHits.get())
            assertEquals(0, session.inFlightTileWaiterCount())
        } finally {
            releaseGate.countDown()
            session.release()
        }
    }

    @Test
    fun repeatedSeeksInMissingTileMakeOneRequest() = runBlocking {
        val hits = AtomicInteger()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            if (chain.request().url.encodedPath.endsWith("/0.jpg") &&
                chain.request().url.queryParameter("api_key") == null &&
                chain.request().header("Authorization").orEmpty().contains("Token=\"token\"")
            ) hits.incrementAndGet()
            okHttpResponse(chain, 404)
        }.build()
        val server = MediaServer("jf", "JF", "https://jf.test", ServerType.JELLYFIN, "token")
        val info = TrickplayInfo(width = 320, height = 180, tileWidth = 10, tileHeight = 10,
            thumbnailCount = 200, intervalMs = 10_000)
        val item = LibraryItem("m", "Demo", ItemType.MOVIE, trickplay = mapOf("src" to info))
        val session = SeekThumbnailSession(server, item, "src", http)
        try {
            repeat(6) { session.thumbnailAt(it * 10_000L) }
            assertEquals(1, hits.get())
        } finally {
            session.release()
        }
    }

    @Test
    fun cancellingTrickplayWaiterPreservesSharedDownloadUntilLastWaiterCancels() = runBlocking {
        val trickplayHits = AtomicInteger(0)
        val sharedStarted = CountDownLatch(1)
        val sharedGate = CountDownLatch(1)
        val sharedCallCanceled = AtomicBoolean(false)

        val soloStarted = CountDownLatch(1)
        val soloCallCanceled = AtomicBoolean(false)
        val soloFinished = CountDownLatch(1)

        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val path = chain.request().url.encodedPath
                when {
                    path.endsWith("/0.jpg") -> {
                        trickplayHits.incrementAndGet()
                        sharedStarted.countDown()
                        sharedGate.await(3, TimeUnit.SECONDS)
                        sharedCallCanceled.set(chain.call().isCanceled())
                        okHttpResponse(chain, 200, byteArrayOf(9, 8, 7), "image/jpeg")
                    }
                    path.endsWith("/1.jpg") -> {
                        soloStarted.countDown()
                        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
                        while (!chain.call().isCanceled() && System.nanoTime() < deadline) {
                            Thread.sleep(10)
                        }
                        soloCallCanceled.set(chain.call().isCanceled())
                        soloFinished.countDown()
                        throw IOException("Canceled")
                    }
                    else -> okHttpResponse(chain, 404)
                }
            }
            .build()

        val trickplay = TrickplayInfo(
            width = 320,
            height = 180,
            tileWidth = 10,
            tileHeight = 10,
            thumbnailCount = 200,
            intervalMs = 10_000,
        )
        val server = MediaServer(
            id = "jf-2",
            name = "Jellyfin",
            baseUrl = "https://jf.test",
            type = ServerType.JELLYFIN,
            accessToken = "tok-2",
        )
        val item = LibraryItem(
            id = "movie-2",
            name = "Demo2",
            type = ItemType.MOVIE,
            trickplay = mapOf("src-1" to trickplay),
        )
        val session = SeekThumbnailSession(server, item, "src-1", http)
        try {
            // 场景 1：双等待方仅取消其一，底层 HTTP 下载不应被取消
            val w1 = async(Dispatchers.Default) { session.thumbnailAt(0L) }
            assertTrue(sharedStarted.await(3, TimeUnit.SECONDS))
            val w2 = async(Dispatchers.Default) { session.thumbnailAt(10_000L) }
            val d1 = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
            while (session.inFlightTileWaiterCount() < 2 && System.nanoTime() < d1) delay(5)
            assertEquals(2, session.inFlightTileWaiterCount())

            w1.cancelAndJoin()
            val d2 = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
            while (session.inFlightTileWaiterCount() != 1 && System.nanoTime() < d2) delay(5)
            assertEquals(1, session.inFlightTileWaiterCount())

            w2.cancelAndJoin()
            // 同一瓦片上连续拖动，上一等待方被取消后新等待方仍可复用下载。
            val next = async(Dispatchers.Default) { session.thumbnailAt(20_000L) }
            while (session.inFlightTileWaiterCount() == 0 && System.nanoTime() < d2) delay(5)
            sharedGate.countDown()
            next.await()
            assertFalse("仍有其他等待方时不得取消共享瓦片 HTTP 请求", sharedCallCanceled.get())
            assertEquals(1, trickplayHits.get())

            // 场景 2：唯一等待方取消时，宽限期结束后取消底层请求
            val solo = launch(Dispatchers.Default) { session.thumbnailAt(1_000_000L) }
            assertTrue(soloStarted.await(3, TimeUnit.SECONDS))
            solo.cancelAndJoin()
            assertTrue(soloFinished.await(3, TimeUnit.SECONDS))
            assertTrue("唯一等待方取消时应在宽限期后取消底层 OkHttp Call", soloCallCanceled.get())
        } finally {
            sharedGate.countDown()
            session.release()
        }
    }

    @Test
    fun embyBif404IsNegativeCachedAcrossSessionsUntilTtlExpires() = runBlocking {
        var nowMs = 1_000_000L
        SeekThumbnailSession.bifClockMs = { nowMs }

        val bifHits = AtomicInteger(0)
        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                if (chain.request().url.encodedPath.endsWith("/index.bif")) {
                    bifHits.incrementAndGet()
                }
                okHttpResponse(chain, 404)
            }
            .build()

        val server = MediaServer(
            id = "emby-1",
            name = "Emby",
            baseUrl = "https://emby.test",
            type = ServerType.EMBY,
            accessToken = "tok-emby",
        )
        val item = LibraryItem(id = "ep-1", name = "Episode 1", type = ItemType.EPISODE)

        // 首次会话：尝试 Emby 的两个候选 BIF URL，均返回 404 → 写入跨会话负缓存
        val s1 = SeekThumbnailSession(server, item, "src-a", http)
        assertNull(s1.thumbnailAt(10_000L))
        assertEquals(2, bifHits.get())
        s1.release()

        // 第二次新建会话（同 server/item/mediaSourceId）：命中跨会话负缓存，零网络请求
        val s2 = SeekThumbnailSession(server, item, "src-a", http)
        assertNull(s2.thumbnailAt(20_000L))
        assertEquals("Emby BIF 404 应跨会话命中负缓存，不再重复请求", 2, bifHits.get())
        s2.release()

        // 不同 mediaSourceId 独立隔离，不受 src-a 负缓存影响
        val sOtherSrc = SeekThumbnailSession(server, item, "src-b", http)
        assertNull(sOtherSrc.thumbnailAt(20_000L))
        assertEquals(4, bifHits.get())
        sOtherSrc.release()

        // 超过 30 分钟 TTL 后负缓存失效，重新探测
        nowMs += SeekThumbnailSession.BIF_NEGATIVE_CACHE_TTL_MS + 1L
        val s3 = SeekThumbnailSession(server, item, "src-a", http)
        assertNull(s3.thumbnailAt(30_000L))
        assertEquals("TTL 过期后应允许重新探测 BIF", 6, bifHits.get())
        s3.release()

        // clearBifNegativeCache() 立即清空负缓存
        SeekThumbnailSession.clearBifNegativeCache()
        val s4 = SeekThumbnailSession(server, item, "src-a", http)
        assertNull(s4.thumbnailAt(40_000L))
        assertEquals(8, bifHits.get())
        s4.release()
    }

    @Test
    fun embyBif500AndNetworkErrorsAreNotNegativeCachedWhile405And410Are() = runBlocking {
        val server = MediaServer(
            id = "emby-err",
            name = "Emby",
            baseUrl = "https://emby.test",
            type = ServerType.EMBY,
            accessToken = "tok-emby",
        )
        val item = LibraryItem(id = "movie-err", name = "Movie", type = ItemType.MOVIE)

        // 1. 两个候选 URL 均返回 500：绝不写入负缓存
        val hits500 = AtomicInteger(0)
        val http500 = OkHttpClient.Builder()
            .addInterceptor { chain ->
                hits500.incrementAndGet()
                okHttpResponse(chain, 500)
            }
            .build()
        SeekThumbnailSession(server, item, "src-500", http500).also {
            it.thumbnailAt(5_000L)
            it.release()
        }
        assertEquals(2, hits500.get())
        SeekThumbnailSession(server, item, "src-500", http500).also {
            it.thumbnailAt(5_000L)
            it.release()
        }
        assertEquals("HTTP 500 不得写入负缓存，下次会话应重试", 4, hits500.get())

        // 2. 混合 404 + 500：未全部返回确定 404/405/410，也不得写入负缓存
        val hitsMixed = AtomicInteger(0)
        val httpMixed = OkHttpClient.Builder()
            .addInterceptor { chain ->
                hitsMixed.incrementAndGet()
                val path = chain.request().url.encodedPath
                if (path.startsWith("/emby/")) okHttpResponse(chain, 404) else okHttpResponse(chain, 500)
            }
            .build()
        SeekThumbnailSession(server, item, "src-mixed", httpMixed).also {
            it.thumbnailAt(5_000L)
            it.release()
        }
        assertEquals(2, hitsMixed.get())
        SeekThumbnailSession(server, item, "src-mixed", httpMixed).also {
            it.thumbnailAt(5_000L)
            it.release()
        }
        assertEquals("部分 404 + 部分 500 不得写入负缓存", 4, hitsMixed.get())

        // 3. 网络异常（IOException）：绝不写入负缓存
        val hitsIo = AtomicInteger(0)
        val httpIo = OkHttpClient.Builder()
            .addInterceptor {
                hitsIo.incrementAndGet()
                throw IOException("Simulated timeout")
            }
            .build()
        SeekThumbnailSession(server, item, "src-io", httpIo).also {
            it.thumbnailAt(5_000L)
            it.release()
        }
        assertEquals(2, hitsIo.get())
        SeekThumbnailSession(server, item, "src-io", httpIo).also {
            it.thumbnailAt(5_000L)
            it.release()
        }
        assertEquals("网络异常不得写入负缓存", 4, hitsIo.get())

        // 4. 全部返回 405 / 410：属于确定无资源响应，应跨会话负缓存
        val hits410 = AtomicInteger(0)
        val http410 = OkHttpClient.Builder()
            .addInterceptor { chain ->
                hits410.incrementAndGet()
                val path = chain.request().url.encodedPath
                if (path.startsWith("/emby/")) okHttpResponse(chain, 405) else okHttpResponse(chain, 410)
            }
            .build()
        SeekThumbnailSession(server, item, "src-410", http410).also {
            it.thumbnailAt(5_000L)
            it.release()
        }
        assertEquals(2, hits410.get())
        SeekThumbnailSession(server, item, "src-410", http410).also {
            it.thumbnailAt(5_000L)
            it.release()
        }
        assertEquals("405/410 应与 404 一样写入跨会话负缓存", 2, hits410.get())
    }

    @Test
    fun sixRapidCancelledPreviewLoadsOnSameTileReuseSingleDownload() = runBlocking {
        val tileHits = AtomicInteger(0)
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                if (chain.request().url.encodedPath.endsWith("/0.jpg")) {
                    tileHits.incrementAndGet()
                    started.countDown()
                    release.await(3, TimeUnit.SECONDS)
                    okHttpResponse(chain, 200, byteArrayOf(1, 2, 3), "image/jpeg")
                } else {
                    okHttpResponse(chain, 404)
                }
            }
            .build()
        val info = TrickplayInfo(width = 320, height = 180, tileWidth = 10, tileHeight = 10, thumbnailCount = 200, intervalMs = 10_000)
        val server = MediaServer("jf-drag", "JF", "https://jf.test", ServerType.JELLYFIN, "tok")
        val item = LibraryItem("m-drag", "Demo", ItemType.MOVIE, trickplay = mapOf("src" to info))
        val session = SeekThumbnailSession(server, item, "src", http)
        try {
            repeat(6) { idx ->
                val job = launch(Dispatchers.Default) { session.thumbnailAt(idx * 10_000L) }
                if (idx == 0) assertTrue(started.await(3, TimeUnit.SECONDS))
                delay(15)
                job.cancelAndJoin()
            }
            assertEquals("同一张缩略图连续取消重发 6 次应复用同一在途下载", 1, tileHits.get())
        } finally {
            release.countDown()
            session.release()
        }
    }

    private fun fakeBitmap(): Bitmap =
        Bitmap::class.java.getDeclaredConstructor().apply { isAccessible = true }.newInstance()

    @Test
    fun bifIndexRejectsTruncatedAndMalformedOffsets() {
        val valid = buildSampleBif(
            listOf(
                0 to byteArrayOf(0x01, 0x02, 0x03, 0x04),
                10 to byteArrayOf(0x05, 0x06, 0x07, 0x08),
            ),
        )
        assertNotNull(BifIndex.parse(valid))

        // 1. 索引表之后被截断（sentinelEnd 超过实际长度）必须拒绝
        val truncated = valid.copyOf(valid.size - 2)
        assertNull("截断的 BIF 不得通过解析", BifIndex.parse(truncated))

        // 2. 偏移量倒挂 / 非严格递增必须拒绝
        val reversedOffsets = valid.copyOf()
        // Frame 1 offset 在 64 + 8 + 4 = 76，改为与 Frame 0 相同导致零长度帧
        reversedOffsets[76] = reversedOffsets[68]
        reversedOffsets[77] = reversedOffsets[69]
        reversedOffsets[78] = reversedOffsets[70]
        reversedOffsets[79] = reversedOffsets[71]
        assertNull("非单调递增偏移量必须被拒绝", BifIndex.parse(reversedOffsets))

        // 3. 偏移量指向头部/索引表内部必须拒绝
        val headerOverlap = valid.copyOf()
        headerOverlap[68] = 16
        headerOverlap[69] = 0
        headerOverlap[70] = 0
        headerOverlap[71] = 0
        assertNull("偏移量落入索引表之前必须被拒绝", BifIndex.parse(headerOverlap))

        // 4. 时间戳乱序必须拒绝
        val unsortedTs = buildSampleBif(
            listOf(
                20 to byteArrayOf(0x01, 0x02),
                10 to byteArrayOf(0x03, 0x04),
            ),
        )
        assertNull("乱序时间戳必须被拒绝", BifIndex.parse(unsortedTs))
    }

    @Test
    fun corruptCachedBifSelfHealsImmediatelyAndNeverPoisonsSevenDayCache() = runBlocking {
        val dir = java.nio.file.Files.createTempDirectory("bif_self_heal").toFile()
        try {
            val disk = DiskLruFileCache(dir, maxBytes = 1_000_000L, fileExt = "bif")
            val server = MediaServer("emby-heal", "Emby", "https://emby.test", ServerType.EMBY, "tok", "u1")
            val item = LibraryItem("m-heal", "Movie", ItemType.MOVIE)
            val goodFrame = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x11, 0x22)
            val badFrame = byteArrayOf(0x00, 0x00, 0x00, 0x00)
            val validBif = buildSampleBif(listOf(0 to goodFrame, 10 to goodFrame))
            val corruptFirstFrameBif = buildSampleBif(listOf(0 to badFrame, 10 to goodFrame))
            val corruptSecondFrameBif = buildSampleBif(listOf(0 to goodFrame, 10 to badFrame))
            val truncatedBif = validBif.copyOf(validBif.size - 2)

            val decoder: (ByteArray, Int, Int, Long) -> BifFrameDecodeResult = { bytes, offset, length, _ ->
                if (length >= 2 && bytes[offset] == 0xFF.toByte() && bytes[offset + 1] == 0xD8.toByte()) {
                    BifFrameDecodeResult.Ok(fakeBitmap())
                } else {
                    BifFrameDecodeResult.Corrupt
                }
            }

            val hits = AtomicInteger(0)
            var responseBytes = corruptFirstFrameBif
            val http = OkHttpClient.Builder().addInterceptor { chain ->
                hits.incrementAndGet()
                okHttpResponse(chain, 200, responseBytes)
            }.build()

            fun newSession() = SeekThumbnailSession(server, item, "src-1", http, disk, decoder)

            // 1. 服务端首次下发首帧损坏的 BIF：不得写入 7 天磁盘缓存，恢复后下次会话立刻成功
            val s1 = newSession()
            try {
                assertNull(s1.thumbnailAt(0L))
                assertEquals("首帧不可解码的 BIF 不得写入磁盘缓存", 0L, disk.totalBytes())
            } finally {
                s1.release()
            }

            responseBytes = validBif
            val hitsBeforeHeal1 = hits.get()
            val s2 = newSession()
            try {
                assertNotNull("服务端恢复后下次会话应立即拉取并恢复预览", s2.thumbnailAt(0L))
                assertTrue(hits.get() > hitsBeforeHeal1)
                assertTrue("正常 BIF 应写入磁盘缓存", disk.totalBytes() > 0L)
            } finally {
                s2.release()
            }

            // 2. 模拟磁盘中已有截断 BIF 缓存：读取即清理坏缓存并自动重拉自愈
            val bifKey = "bif_v2|${server.cacheScope()}|${item.id.length}:${item.id}|src-1|w320"
            disk.put(bifKey, truncatedBif, CachePolicy.BIF_TTL_MS)
            val hitsBeforeTruncated = hits.get()
            val s3 = newSession()
            try {
                assertNotNull("磁盘截断 BIF 应自动删除并重拉自愈", s3.thumbnailAt(0L))
                assertEquals(hitsBeforeTruncated + 1, hits.get())
            } finally {
                s3.release()
            }
            // 自愈后再次新建会话应直接命中修复后的磁盘缓存（0 次网络请求）
            val hitsAfterTruncatedHeal = hits.get()
            val s3Cached = newSession()
            try {
                assertNotNull(s3Cached.thumbnailAt(10_000L))
                assertEquals(hitsAfterTruncatedHeal, hits.get())
            } finally {
                s3Cached.release()
            }

            // 3. 模拟磁盘中首帧正常但后续帧（10s）损坏的 BIF：拖动到坏帧时同会话自动淘汰坏缓存并重拉自愈
            disk.put(bifKey, corruptSecondFrameBif, CachePolicy.BIF_TTL_MS)
            val hitsBeforeMidCorrupt = hits.get()
            val s4 = newSession()
            try {
                assertNotNull("首帧先命中磁盘缓存", s4.thumbnailAt(0L))
                assertEquals(hitsBeforeMidCorrupt, hits.get())
                assertNotNull("命中坏帧时应在同会话清除坏缓存并重拉恢复", s4.thumbnailAt(10_000L))
                assertEquals(hitsBeforeMidCorrupt + 1, hits.get())
            } finally {
                s4.release()
            }
            // 自愈写回健康缓存后，重新播放不再发网络请求且全帧正常
            val hitsAfterMidHeal = hits.get()
            val s5 = newSession()
            try {
                assertNotNull(s5.thumbnailAt(10_000L))
                assertEquals(hitsAfterMidHeal, hits.get())
            } finally {
                s5.release()
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun embyChapterRequestSendsAuthHeadersAndCachesTaglessMissingProbe() = runBlocking {
        SeekThumbnailSession.clearBifNegativeCache()
        val seenHeaders = mutableListOf<Pair<String?, String?>>()
        val chapterCalls = AtomicInteger(0)
        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                if (path.contains("/Images/Chapter/")) {
                    chapterCalls.incrementAndGet()
                    seenHeaders += req.header("X-Emby-Token") to req.header("X-Emby-Authorization")
                }
                okHttpResponse(chain, 404)
            }
            .build()
        val server = MediaServer(
            id = "emby-ch-1",
            name = "Emby",
            baseUrl = "https://emby.test",
            type = ServerType.EMBY,
            userId = "u1",
            accessToken = "tok-abc",
        )
        val item = LibraryItem(
            id = "m-ch-1",
            name = "Movie",
            type = ItemType.MOVIE,
            chapters = listOf(
                MediaChapter(name = "Ch 1", startMs = 0L, imageTag = null, chapterIndex = 0),
                MediaChapter(name = "Ch 2", startMs = 60_000L, imageTag = null, chapterIndex = 1),
            ),
        )
        val session = SeekThumbnailSession(server = server, item = item, mediaSourceId = "src-1", http = http)
        try {
            assertNull(session.chapterThumbnailAt(0, null, 0L))
            val callsAfterFirst = chapterCalls.get()
            assertTrue("应发过 Emby /emby 与无前缀回退探测", callsAfterFirst >= 1)
            assertTrue(
                "Emby 缩略图请求必须附带 X-Emby-Token 与 X-Emby-Authorization",
                seenHeaders.all { (tok, auth) -> tok == "tok-abc" && !auth.isNullOrBlank() },
            )
            // 二次拉取另一无 tag 章节时不应重复发 404 探测
            assertNull(session.chapterThumbnailAt(1, null, 60_000L))
            assertEquals("无 tag 章节 404 后应负缓存短路，不再发重复请求", callsAfterFirst, chapterCalls.get())
        } finally {
            session.release()
        }
    }

    @Test
    fun chapterThumbnailAtDoesNotFallBackToEarlierTaggedChapterWhenUntagged() = runBlocking {
        SeekThumbnailSession.clearBifNegativeCache()
        val requestedPaths = mutableListOf<String>()
        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val url = chain.request().url
                requestedPaths += url.encodedPath + (url.encodedQuery?.let { "?$it" }.orEmpty())
                okHttpResponse(chain, 404)
            }
            .build()
        val server = MediaServer(
            id = "jf-ch-mixed",
            name = "Jellyfin",
            baseUrl = "https://jf.test",
            type = ServerType.JELLYFIN,
            userId = "u1",
            accessToken = "tok-jf",
        )
        val item = LibraryItem(
            id = "m-ch-mixed",
            name = "Movie",
            type = ItemType.MOVIE,
            chapters = listOf(
                MediaChapter(name = "Ch 0", startMs = 0L, imageTag = "tag0", chapterIndex = 0),
                MediaChapter(name = "Ch 1", startMs = 60_000L, imageTag = null, chapterIndex = 1),
            ),
        )
        val session = SeekThumbnailSession(server = server, item = item, mediaSourceId = "src-1", http = http)
        try {
            assertNull(session.chapterThumbnailAt(1, null, 60_000L))
            assertFalse(
                "无 tag 的章节 1 绝不能错拿前序章节 0 的封面图",
                requestedPaths.any { it.contains("/Images/Chapter/0") },
            )
            assertTrue(
                "无 tag 的章节 1 应直接尝试探测自身的 /Images/Chapter/1",
                requestedPaths.any { it.contains("/Images/Chapter/1") },
            )
        } finally {
            session.release()
        }
    }
}
