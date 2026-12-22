package app.cineark.tv.core.data.cache

import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.feature.player.SeekThumbnailSession
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaServer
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
}
