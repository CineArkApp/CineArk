package app.cineark.tv.feature.player

import app.cineark.tv.core.auth.store.db.ServerType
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

class SeekThumbnailProviderTest {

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
}
