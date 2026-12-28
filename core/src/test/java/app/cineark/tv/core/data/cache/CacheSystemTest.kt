package app.cineark.tv.core.data.cache

import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.feature.player.SeekThumbnailSession
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaServer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class CacheSystemTest {

    @Test
    fun mediaImageCacheKeyStripsTokenAndHostForTaggedUrls() {
        val urlLan = "http://192.168.1.10:8096/emby/Items/abc/Images/Primary?api_key=tok1&tag=v1&maxWidth=400&quality=80"
        val urlWan = "https://emby.example.com/emby/Items/abc/Images/Primary?quality=80&maxWidth=400&tag=v1&api_key=tok2"
        val urlUpdatedTag = "https://emby.example.com/emby/Items/abc/Images/Primary?api_key=tok2&tag=v2&maxWidth=400&quality=80"

        val kLan = MediaImageCacheKey.normalize(urlLan)
        val kWan = MediaImageCacheKey.normalize(urlWan)
        val kUpdated = MediaImageCacheKey.normalize(urlUpdatedTag)

        assertEquals(kLan, kWan)
        assertNotEquals(kLan, kUpdated)
        assertTrue(kLan!!.startsWith("mbimg:/Items/abc/Images/Primary?"))
        assertFalse("api_key" in kLan)

        // 无 tag 图片保留 host:port 防止跨服冲突，但仍剥离 api_key
        val noTagA = MediaImageCacheKey.normalize("http://srv-a:8096/Items/1/Images/Primary?api_key=t1&maxWidth=400")
        val noTagB = MediaImageCacheKey.normalize("http://srv-b:8096/Items/1/Images/Primary?api_key=t1&maxWidth=400")
        assertNotEquals(noTagA, noTagB)
        assertFalse("api_key" in noTagA!!)

        // 非 MediaBrowser 图片 URL（TMDB/豆瓣）返回 null 走 Coil 默认逻辑
        assertNull(MediaImageCacheKey.normalize("https://image.tmdb.org/t/p/w500/abc.jpg"))
    }

    @Test
    fun mediaImagePaletteKeyCollapsesSizeQualityAuthAndHost() {
        val poster400Lan =
            "http://192.168.1.10:8096/emby/Items/abc/Images/Primary?api_key=tok1&tag=v1&maxWidth=400&quality=80"
        val poster640Wan =
            "https://emby.example.com/Items/abc/Images/Primary?quality=85&maxWidth=640&tag=v1&api_key=tok2"
        val poster1920Token =
            "https://emby.example.com/emby/Items/abc/Images/Primary?tag=v1&maxWidth=1920&quality=90&token=t3&X-Emby-Token=t4"
        val posterOriginal =
            "https://emby.example.com/Items/abc/Images/Primary?tag=v1"
        val posterAllSizeParams =
            "http://192.168.1.10:8096/emby/Items/abc/Images/Primary?tag=v1&width=400&height=600&maxHeight=600&fillWidth=400&fillHeight=600&quality=75"

        val k400 = MediaImageCacheKey.paletteKey(poster400Lan)
        val k640 = MediaImageCacheKey.paletteKey(poster640Wan)
        val k1920 = MediaImageCacheKey.paletteKey(poster1920Token)
        val kOrig = MediaImageCacheKey.paletteKey(posterOriginal)
        val kAll = MediaImageCacheKey.paletteKey(posterAllSizeParams)

        assertEquals("mbimg:/Items/abc/Images/Primary?tag=v1", k400)
        assertEquals(k400, k640)
        assertEquals(k400, k1920)
        assertEquals(k400, kOrig)
        assertEquals(k400, kAll)

        // 不同 tag 必须区分
        val kUpdatedTag = MediaImageCacheKey.paletteKey(
            "https://emby.example.com/emby/Items/abc/Images/Primary?tag=v2&maxWidth=400&quality=80",
        )
        assertNotEquals(k400, kUpdatedTag)

        // 同条目的 Backdrop 与 Primary 必须区分
        val kBackdrop = MediaImageCacheKey.paletteKey(
            "https://emby.example.com/emby/Items/abc/Images/Backdrop/0?tag=v1&maxWidth=1920&quality=85",
        )
        assertNotEquals(k400, kBackdrop)

        // 无 tag 图片保留 host:port 防止跨服冲突，但同服不同尺寸/画质/token 仍归一为同一键
        val noTagA400 = MediaImageCacheKey.paletteKey("http://srv-a:8096/Items/1/Images/Primary?api_key=t1&maxWidth=400&quality=80")
        val noTagA640 = MediaImageCacheKey.paletteKey("http://srv-a:8096/Items/1/Images/Primary?api_key=t2&maxWidth=640&quality=90")
        val noTagB400 = MediaImageCacheKey.paletteKey("http://srv-b:8096/Items/1/Images/Primary?api_key=t1&maxWidth=400&quality=80")
        assertEquals("mbimg:srv-a:8096/Items/1/Images/Primary", noTagA400)
        assertEquals(noTagA400, noTagA640)
        assertNotEquals(noTagA400, noTagB400)

        // 非 MediaBrowser URL（TMDB / 豆瓣 / Emoji）返回去空白原串；空串返回 null
        assertEquals(
            "https://image.tmdb.org/t/p/w500/abc.jpg",
            MediaImageCacheKey.paletteKey("  https://image.tmdb.org/t/p/w500/abc.jpg  "),
        )
        assertEquals(
            "https://img1.doubanio.com/view/photo/s_ratio_poster/public/p123.jpg",
            MediaImageCacheKey.paletteKey("https://img1.doubanio.com/view/photo/s_ratio_poster/public/p123.jpg"),
        )
        assertNull(MediaImageCacheKey.paletteKey(null))
        assertNull(MediaImageCacheKey.paletteKey(""))
        assertNull(MediaImageCacheKey.paletteKey("   "))
    }

    @Test
    fun diskIndexTracksOverwritesRemovalAndEvictionWithoutRescans() {
        val root = Files.createTempDirectory("disk_index").toFile()
        try {
            var scans = 0
            val dir = object : java.io.File(root.path) {
                override fun listFiles(): Array<java.io.File>? {
                    scans++
                    return super.listFiles()
                }
            }
            var now = 10_000L
            val cache = DiskLruFileCache(dir, 120L, clockMs = { now++ })
            repeat(50) { cache.put("k$it", ByteArray(10), 1000L) }
            assertEquals(1, scans)
            assertNull(cache.get("k45"))
            assertEquals(10, cache.get("k46")?.size)
            cache.put("k47", ByteArray(40), 1000L)
            assertNull(cache.get("k48"))
            cache.remove("k47")
            cache.put("extra", ByteArray(40), 1000L)
            assertNull(cache.get("extra", 30))
            assertEquals(40, cache.get("extra")?.size)
            assertEquals(10, cache.get("k49")?.size)
            assertEquals(1, scans)
            assertEquals(120L, cache.totalBytes())
            val reopened = DiskLruFileCache(dir, 120L, clockMs = { now++ })
            reopened.put("last", ByteArray(10), 1000L)
            assertNull(reopened.get("k46"))
            assertEquals(120L, reopened.totalBytes())
            reopened.clear()
            reopened.put("fresh", ByteArray(10), 1000L)
            assertEquals(30L, reopened.totalBytes())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun diskCacheRejectsOversizedEntriesAndClockRollback() {
        val dir = Files.createTempDirectory("disk_cache_bounds").toFile()
        try {
            var now = 100_000L
            val cache = DiskLruFileCache(dir, maxBytes = 64L, clockMs = { now })
            cache.put("bif", ByteArray(44), ttlMs = 500L)
            assertEquals(44, cache.get("bif")?.size)
            dir.listFiles()!!.single().appendBytes(byteArrayOf(1))
            assertNull(cache.get("bif"))
            cache.put("bif", ByteArray(0), ttlMs = 500L)
            assertEquals(0, cache.get("bif")?.size)
            now--
            assertNull(cache.get("bif"))
            assertEquals(0L, cache.totalBytes())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun diskLruFileCacheHandlesTtlLruEvictionAndPrune() {
        val dir = Files.createTempDirectory("disk_lru_test").toFile()
        try {
            var nowMs = 1_000_000L
            // HEADER_BYTES = 20; 单条 10B payload 共 30B，maxBytes=70 最多容纳 2 条
            val cache = DiskLruFileCache(dir, maxBytes = 70L, fileExt = "bin", clockMs = { nowMs })
            val p1 = ByteArray(10) { 1 }
            val p2 = ByteArray(10) { 2 }
            val p3 = ByteArray(10) { 3 }

            cache.put("k1", p1, ttlMs = 10_000L)
            nowMs += 1_000L
            cache.put("k2", p2, ttlMs = 10_000L)
            nowMs += 1_000L
            // 访问 k1 使其比 k2 更新
            assertArrayEquals(p1, cache.get("k1"))
            nowMs += 1_000L
            // 写入 k3 应淘汰最久未访问的 k2
            cache.put("k3", p3, ttlMs = 10_000L)

            assertArrayEquals(p1, cache.get("k1"))
            assertNull(cache.get("k2"))
            assertArrayEquals(p3, cache.get("k3"))

            // 过期后读取返回 null 且 prune 清理磁盘文件
            nowMs += 20_000L
            cache.prune()
            assertEquals(0L, cache.totalBytes())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun boundedLruMapEvictsLeastRecentlyUsedAndCachePolicyChecksYear() {
        val lru = BoundedLruMap<String, Int>(2)
        lru["a"] = 1
        lru["b"] = 2
        assertEquals(1, lru["a"])
        lru["c"] = 3
        assertEquals(2, lru.size)
        assertNull(lru["b"])
        assertEquals(1, lru["a"])
        assertEquals(3, lru["c"])

        val jan2026 = 1_767_225_600_000L // 2026-01-01 UTC
        assertFalse(CachePolicy.isRecentOrOngoing(year = 2020, nowMs = jan2026))
        assertTrue(CachePolicy.isRecentOrOngoing(year = 2025, nowMs = jan2026))
        assertTrue(CachePolicy.isRecentOrOngoing(year = 2026, nowMs = jan2026))
        assertTrue(CachePolicy.isRecentOrOngoing(year = null, nowMs = jan2026))
        assertTrue(CachePolicy.isRecentOrOngoing(year = 2000, isOngoing = true, nowMs = jan2026))
    }

    @Test
    fun bifDiskCachePersistsAcrossSeekThumbnailSessions() = runBlocking {
        val dir = Files.createTempDirectory("bif_cache_test").toFile()
        try {
            fun writeIntLE(out: ByteArrayOutputStream, value: Int) {
                out.write(value and 0xFF)
                out.write((value ushr 8) and 0xFF)
                out.write((value ushr 16) and 0xFF)
                out.write((value ushr 24) and 0xFF)
            }
            val fakeBif = ByteArrayOutputStream().apply {
                write(byteArrayOf(0x89.toByte(), 0x42, 0x49, 0x46, 0x0D, 0x0A, 0x1A, 0x0A))
                writeIntLE(this, 0)
                writeIntLE(this, 1)
                writeIntLE(this, 1000)
                repeat(44) { write(0) }
                writeIntLE(this, 0)
                writeIntLE(this, 80)
                writeIntLE(this, -1)
                writeIntLE(this, 84)
                write(byteArrayOf(1, 2, 3, 4))
            }.toByteArray()

            var hits = 0
            val http = OkHttpClient.Builder()
                .addInterceptor(Interceptor { chain ->
                    hits++
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(fakeBif.toResponseBody("application/octet-stream".toMediaType()))
                        .build()
                })
                .build()

            val bifCache = DiskLruFileCache(dir, maxBytes = 1024 * 1024, fileExt = "bif")
            val srv = MediaServer(id = "s1", name = "Emby", baseUrl = "https://emby.test", type = ServerType.EMBY, accessToken = "tok")
            val item = LibraryItem(id = "m1", name = "Movie", type = ItemType.MOVIE)

            // 第一次会话拉取 BIF 并写入磁盘缓存
            val s1 = SeekThumbnailSession(srv, item, "src1", http, bifCache = bifCache)
            s1.thumbnailAt(0L)
            assertTrue(hits >= 1)
            val hitsAfterFirst = hits
            s1.release()

            // 第二次新建会话命中 BIF 磁盘缓存，不再发 HTTP
            val s2 = SeekThumbnailSession(srv, item, "src1", http, bifCache = bifCache)
            s2.thumbnailAt(0L)
            assertEquals(hitsAfterFirst, hits)
            s2.release()
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun coalescingTtlCacheDeduplicatesConcurrentLoadsRespectsTtlAndDoesNotCacheErrors() = runBlocking {
        var nowMs = 1_000L
        val cache = CoalescingTtlCache<String>(maxEntries = 8, ttlMs = 10_000L, clockMs = { nowMs })
        val calls = AtomicInteger(0)
        val gate = CompletableDeferred<Unit>()

        val jobs = List(4) {
            async {
                cache.getOrLoad("k1") {
                    calls.incrementAndGet()
                    gate.await()
                    "v1"
                }
            }
        }
        gate.complete(Unit)
        assertEquals(listOf("v1", "v1", "v1", "v1"), jobs.awaitAll())
        assertEquals("并发请求应合并为 1 次", 1, calls.get())

        // TTL 内再次访问命中缓存
        assertEquals("v1", cache.getOrLoad("k1") { calls.incrementAndGet(); "v2" })
        assertEquals(1, calls.get())

        // 过期后重新加载
        nowMs += 10_001L
        assertEquals("v2", cache.getOrLoad("k1") { calls.incrementAndGet(); "v2" })
        assertEquals(2, calls.get())

        // 失败不写缓存
        val err = runCatching {
            cache.getOrLoad("err") {
                calls.incrementAndGet()
                error("boom")
            }
        }.exceptionOrNull()
        assertEquals("boom", err?.message)
        assertEquals("ok", cache.getOrLoad("err") { calls.incrementAndGet(); "ok" })
        assertEquals(4, calls.get())
    }

    @Test
    fun coalescingTtlCacheCancelsLoaderOnlyWhenAllWaitersCancel() = runBlocking {
        val cache = CoalescingTtlCache<String>(maxEntries = 8, ttlMs = 10_000L)

        // 场景 1：双等待方仅取消其一，剩余等待方仍正常拿到结果
        val started1 = CompletableDeferred<Unit>()
        val gate1 = CompletableDeferred<Unit>()
        val waiterA = async {
            cache.getOrLoad("shared") {
                started1.complete(Unit)
                gate1.await()
                "shared-val"
            }
        }
        started1.await()
        val waiterB = async { cache.getOrLoad("shared") { "never" } }
        // 等待 B 挂接到同一 in-flight 任务后再取消 A
        kotlinx.coroutines.yield()
        waiterA.cancelAndJoin()
        gate1.complete(Unit)
        assertEquals("shared-val", waiterB.await())

        // 场景 2：唯一等待方取消时，底层 loader 必须收到取消信号
        val started2 = CompletableDeferred<Unit>()
        val loaderCancelled = AtomicBoolean(false)
        val done2 = CompletableDeferred<Unit>()
        val soleWaiter = launch {
            cache.getOrLoad("solo") {
                try {
                    started2.complete(Unit)
                    CompletableDeferred<String>().await()
                } catch (ce: CancellationException) {
                    loaderCancelled.set(true)
                    throw ce
                } finally {
                    done2.complete(Unit)
                }
            }
        }
        started2.await()
        soleWaiter.cancelAndJoin()
        done2.await()
        assertTrue("唯一等待方取消后应立即取消底层 loader", loaderCancelled.get())
    }

    @Test
    fun coalescingTtlCacheInvalidateAndClearDetachInFlightAndPreventCachePoisoning() = runBlocking {
        val cache = CoalescingTtlCache<String>(maxEntries = 8, ttlMs = 10_000L)

        // 场景 1：invalidate(key) 剥离在途请求；旧请求早于新请求完成也不得污染缓存，且新请求不合并到旧请求
        val started1 = CompletableDeferred<Unit>()
        val gate1 = CompletableDeferred<Unit>()
        val started2 = CompletableDeferred<Unit>()
        val gate2 = CompletableDeferred<Unit>()
        val staleWaiter = async {
            cache.getOrLoad("k1") {
                started1.complete(Unit)
                gate1.await()
                "stale-1"
            }
        }
        started1.await()
        cache.invalidate("k1")

        val freshWaiter = async {
            cache.getOrLoad("k1") {
                started2.complete(Unit)
                gate2.await()
                "fresh-2"
            }
        }
        started2.await()
        gate1.complete(Unit)
        assertEquals("stale-1", staleWaiter.await())
        assertNull("失效前的在途旧请求完成时不得回写缓存", cache.getIfFresh("k1"))

        gate2.complete(Unit)
        assertEquals("fresh-2", freshWaiter.await())
        assertEquals("fresh-2", cache.getIfFresh("k1"))

        // 场景 2：旧请求晚于新请求完成，也不得覆盖新请求写入的缓存
        val lateStaleStarted = CompletableDeferred<Unit>()
        val lateStaleGate = CompletableDeferred<Unit>()
        val lateStaleWaiter = async {
            cache.getOrLoad("k2") {
                lateStaleStarted.complete(Unit)
                lateStaleGate.await()
                "stale-k2"
            }
        }
        lateStaleStarted.await()
        cache.invalidate("k2")
        assertEquals("fresh-k2", cache.getOrLoad("k2") { "fresh-k2" })
        assertEquals("fresh-k2", cache.getIfFresh("k2"))
        lateStaleGate.complete(Unit)
        assertEquals("stale-k2", lateStaleWaiter.await())
        assertEquals("晚完成的旧在途请求不得覆盖新缓存", "fresh-k2", cache.getIfFresh("k2"))

        // 场景 3：invalidateIf 仅剥离匹配前缀的在途请求，不影响其他 key
        val srv1Started = CompletableDeferred<Unit>()
        val srv1Gate = CompletableDeferred<Unit>()
        val srv2Started = CompletableDeferred<Unit>()
        val srv2Gate = CompletableDeferred<Unit>()
        val srv1Stale = async {
            cache.getOrLoad("srv1|a") {
                srv1Started.complete(Unit)
                srv1Gate.await()
                "srv1-old"
            }
        }
        val srv2Ok = async {
            cache.getOrLoad("srv2|a") {
                srv2Started.complete(Unit)
                srv2Gate.await()
                "srv2-ok"
            }
        }
        srv1Started.await()
        srv2Started.await()
        cache.invalidateIf { it.startsWith("srv1|") }
        val srv1FreshStarted = CompletableDeferred<Unit>()
        val srv1FreshGate = CompletableDeferred<Unit>()
        val srv1Fresh = async {
            cache.getOrLoad("srv1|a") {
                srv1FreshStarted.complete(Unit)
                srv1FreshGate.await()
                "srv1-new"
            }
        }
        srv1FreshStarted.await()
        srv1Gate.complete(Unit)
        assertEquals("srv1-old", srv1Stale.await())
        assertNull(cache.getIfFresh("srv1|a"))
        srv1FreshGate.complete(Unit)
        assertEquals("srv1-new", srv1Fresh.await())
        assertEquals("srv1-new", cache.getIfFresh("srv1|a"))
        srv2Gate.complete(Unit)
        assertEquals("srv2-ok", srv2Ok.await())
        assertEquals("srv2-ok", cache.getIfFresh("srv2|a"))

        // 场景 4：clear() 剥离在途请求且被剥离的唯一等待方取消时仍能正常取消底层 loader
        val clearStarted = CompletableDeferred<Unit>()
        val clearCancelled = AtomicBoolean(false)
        val clearDone = CompletableDeferred<Unit>()
        val detachedWaiter = launch {
            cache.getOrLoad("c1") {
                try {
                    clearStarted.complete(Unit)
                    CompletableDeferred<String>().await()
                } catch (ce: CancellationException) {
                    clearCancelled.set(true)
                    throw ce
                } finally {
                    clearDone.complete(Unit)
                }
            }
        }
        clearStarted.await()
        cache.clear()
        assertEquals("c1-fresh", cache.getOrLoad("c1") { "c1-fresh" })
        detachedWaiter.cancelAndJoin()
        clearDone.await()
        assertTrue("clear 剥离后的在途请求在等待方取消时仍应取消底层 loader", clearCancelled.get())
        assertEquals("c1-fresh", cache.getIfFresh("c1"))
    }

    @Test
    fun concurrentRefreshesShareOneLoadAndReadersWaitForTheNewValue() = runBlocking {
        val cache = CoalescingTtlCache<String>(maxEntries = 2, ttlMs = 60_000L)
        cache.getOrLoad("k") { "old" }
        val gate = CompletableDeferred<Unit>()
        val calls = AtomicInteger()
        val results = List(64) { i ->
            async(start = CoroutineStart.UNDISPATCHED) {
                cache.getOrLoad("k", forceRefresh = i % 2 == 0) {
                    calls.incrementAndGet()
                    gate.await()
                    "new"
                }
            }
        }
        gate.complete(Unit)
        assertEquals(List(64) { "new" }, results.awaitAll())
        assertEquals(1, calls.get())
        assertEquals("new", cache.getIfFresh("k"))
    }

    @Test
    fun coalescingTtlCacheForceRefreshStartsNewLoadInsteadOfJoiningInFlight() = runBlocking {
        val cache = CoalescingTtlCache<String>(maxEntries = 8, ttlMs = 10_000L)
        val loads = AtomicInteger(0)
        val started1 = CompletableDeferred<Unit>()
        val gate1 = CompletableDeferred<Unit>()
        val started2 = CompletableDeferred<Unit>()
        val gate2 = CompletableDeferred<Unit>()

        val original = async {
            cache.getOrLoad("k") {
                loads.incrementAndGet()
                started1.complete(Unit)
                gate1.await()
                "old-in-flight"
            }
        }
        started1.await()

        val forced = async {
            cache.getOrLoad("k", forceRefresh = true) {
                loads.incrementAndGet()
                started2.complete(Unit)
                gate2.await()
                "forced-fresh"
            }
        }
        started2.await()
        assertEquals("forceRefresh 必须启动新请求而非合并到旧在途请求", 2, loads.get())

        // 新请求完成后，后续普通请求命中新缓存；旧请求晚到也不得覆盖缓存
        gate2.complete(Unit)
        assertEquals("forced-fresh", forced.await())
        assertEquals("forced-fresh", cache.getIfFresh("k"))

        gate1.complete(Unit)
        assertEquals("old-in-flight", original.await())
        assertEquals("旧在途请求完成后不得覆盖 forceRefresh 写入的新值", "forced-fresh", cache.getIfFresh("k"))

        // 旧请求先于 forceRefresh 完成时也不得污染缓存，且期间普通调用应合并到新的 forceRefresh 请求
        cache.clear()
        val started3 = CompletableDeferred<Unit>()
        val gate3 = CompletableDeferred<Unit>()
        val started4 = CompletableDeferred<Unit>()
        val gate4 = CompletableDeferred<Unit>()
        val w3 = async {
            cache.getOrLoad("k2") {
                started3.complete(Unit)
                gate3.await()
                "old-k2"
            }
        }
        started3.await()
        val w4 = async {
            cache.getOrLoad("k2", forceRefresh = true) {
                started4.complete(Unit)
                gate4.await()
                "new-k2"
            }
        }
        started4.await()
        val w5 = async { cache.getOrLoad("k2") { "should-coalesce-onto-w4" } }
        kotlinx.coroutines.yield()
        gate3.complete(Unit)
        assertEquals("old-k2", w3.await())
        assertNull("被 forceRefresh 剥离的旧请求先完成时不得写缓存", cache.getIfFresh("k2"))
        gate4.complete(Unit)
        assertEquals("new-k2", w4.await())
        assertEquals("new-k2", w5.await())
        assertEquals("new-k2", cache.getIfFresh("k2"))
    }
}
