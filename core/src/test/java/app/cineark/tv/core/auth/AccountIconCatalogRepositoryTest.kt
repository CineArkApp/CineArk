package app.cineark.tv.core.auth

import app.cineark.tv.core.auth.model.AccountAvatar
import app.cineark.tv.core.auth.model.AccountAvatarPresets
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class AccountIconCatalogRepositoryTest {

    @Test
    fun avatarBurstSharesDownloadsAndHonorsImageDispatcherLimit() = runBlocking {
        val dir = Files.createTempDirectory("avatar_burst").toFile()
        val gate = CountDownLatch(1)
        val saturated = CompletableDeferred<Unit>()
        val active = AtomicInteger()
        val peak = AtomicInteger()
        val calls = AtomicInteger()
        val images = OkHttpClient.Builder()
            .dispatcher(okhttp3.Dispatcher().apply { maxRequestsPerHost = 2 })
            .addInterceptor { chain ->
                calls.incrementAndGet()
                val count = active.incrementAndGet()
                peak.updateAndGet { maxOf(it, count) }
                if (count == 2) saturated.complete(Unit)
                try {
                    gate.await(5, TimeUnit.SECONDS)
                    Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                        .code(200).message("OK").body("png".toResponseBody()).build()
                } finally {
                    active.decrementAndGet()
                }
            }.build()
        val api = OkHttpClient.Builder().addInterceptor { error("Unexpected API request") }.build()
        val repo = AccountIconCatalogRepository(api, dir, avatarHttp = images)
        try {
            val requests = List(64) { i ->
                async(start = CoroutineStart.UNDISPATCHED) {
                    repo.cacheLibraryAvatar(AccountAvatar.Library(imageUrl = "https://cdn.test/${i % 8}.png", name = "A$i"))
                }
            }
            withTimeout(5_000) { saturated.await() }
            requests.first().cancelAndJoin()
            gate.countDown()
            val saved = requests.drop(1).awaitAll()
            assertEquals(8, calls.get())
            assertEquals(2, peak.get())
            assertEquals(8, saved.map { it.fileName }.distinct().size)
            assertEquals((1..63).map { "A$it" }, saved.map { it.name })
            assertTrue(saved.all { File(dir, "account-avatars/${it.fileName}").isFile })
        } finally {
            gate.countDown()
            dir.deleteRecursively()
        }
    }

    @Test
    fun loadCatalogParsesDeduplicatesAndCachesLocally() = runBlocking {
        val dir = Files.createTempDirectory("icon_cat_test").toFile()
        try {
            val catalogJson = """
                {
                  "icons": [
                    { "name": "Emby", "url": "https://cdn.test/a.png" },
                    { "name": "Emby Dup", "url": "https://cdn.test/a.png" },
                    { "name": "Jellyfin", "url": "https://cdn.test/b.png" },
                    { "name": "", "url": "https://cdn.test/bad.png" }
                  ]
                }
            """.trimIndent()
            var networkCalls = 0
            val http = OkHttpClient.Builder()
                .addInterceptor(Interceptor { chain ->
                    networkCalls++
                    val req = chain.request()
                    val body = if (req.url.toString().endsWith(".png")) {
                        byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47).toResponseBody("image/png".toMediaType())
                    } else {
                        catalogJson.toResponseBody("application/json".toMediaType())
                    }
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(body)
                        .build()
                })
                .build()

            val repo = AccountIconCatalogRepository(
                http = http,
                filesDir = dir,
                catalogUrls = listOf("https://cdn.test/catalog.json"),
            )
            val list = repo.loadCatalog()
            assertEquals(2, list.size)
            assertEquals("Emby", list[0].name)
            assertEquals("Jellyfin", list[1].name)

            // 二次加载走内存/磁盘缓存，不重打网络
            val cached = repo.loadCatalog()
            assertEquals(2, cached.size)
            assertEquals(1, networkCalls)

            // 下载并缓存图标到本地 account-avatars/
            val saved = repo.cacheLibraryAvatar(
                AccountAvatar.Library(
                    imageUrl = "https://cdn.test/a.png",
                    name = "Emby",
                ),
            )
            assertTrue(saved.fileName.startsWith("icon_"))
            assertTrue(File(File(dir, "account-avatars"), saved.fileName).isFile)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun defaultCatalogMakesNoNetworkCallsAndReturnsEmpty() = runBlocking {
        assertTrue(AccountAvatarPresets.DEFAULT_AVATAR_CATALOG_URL.isEmpty())
        assertTrue(AccountAvatarPresets.CATALOG_MIRROR_URLS.isEmpty())

        val dir = Files.createTempDirectory("icon_cat_empty_test").toFile()
        try {
            var networkCalls = 0
            val http = OkHttpClient.Builder()
                .addInterceptor(Interceptor {
                    networkCalls++
                    throw AssertionError("Should not call network when no catalog URLs configured")
                })
                .build()

            val repo = AccountIconCatalogRepository(http = http, filesDir = dir)
            val result = repo.loadCatalog()
            assertTrue(result.isEmpty())
            assertEquals(0, networkCalls)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun catalogRefreshesAfterTtlAndFallsBackToStaleOnError() = runBlocking {
        val dir = Files.createTempDirectory("icon_cat_ttl_test").toFile()
        try {
            var nowMs = 1_767_225_600_000L
            var shouldFail = false
            var calls = 0
            val http = OkHttpClient.Builder()
                .addInterceptor(Interceptor { chain ->
                    calls++
                    val code = if (shouldFail) 500 else 200
                    val body = """{"icons":[{"name":"V$calls","url":"https://cdn.test/$calls.png"}]}"""
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(code)
                        .message("OK")
                        .body(body.toResponseBody("application/json".toMediaType()))
                        .build()
                })
                .build()
            val repo = AccountIconCatalogRepository(
                http = http,
                filesDir = dir,
                catalogUrls = listOf("https://cdn.test/catalog.json"),
                clockMs = { nowMs },
            )
            assertEquals("V1", repo.loadCatalog().first().name)
            // 3 天内命中缓存
            nowMs += 3L * 86_400_000L
            assertEquals("V1", repo.loadCatalog().first().name)
            assertEquals(1, calls)
            // 8 天后软过期触发网络刷新，若失败回退旧缓存
            nowMs += 5L * 86_400_000L
            shouldFail = true
            assertEquals("V1", repo.loadCatalog().first().name)
            assertEquals(2, calls)
            // 网络恢复后更新到新版本
            shouldFail = false
            assertEquals("V3", repo.loadCatalog().first().name)
            nowMs += 30L * 86_400_000L
            shouldFail = true
            assertTrue(runCatching { repo.loadCatalog() }.isFailure)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun atomicCacheWriteOverwritesCleanlyAndLeavesNoTmpFiles() = runBlocking {
        val dir = Files.createTempDirectory("icon_cat_atomic_test").toFile()
        try {
            var version = 1
            val http = OkHttpClient.Builder()
                .addInterceptor(Interceptor { chain ->
                    val req = chain.request()
                    val body = if (req.url.toString().endsWith(".png")) {
                        byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47).toResponseBody("image/png".toMediaType())
                    } else {
                        """{"icons":[{"name":"IconV$version","url":"https://cdn.test/v$version.png"}]}"""
                            .toResponseBody("application/json".toMediaType())
                    }
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(body)
                        .build()
                })
                .build()
            val repo = AccountIconCatalogRepository(
                http = http,
                filesDir = dir,
                catalogUrls = listOf("https://cdn.test/catalog.json"),
            )
            assertEquals("IconV1", repo.loadCatalog().first().name)
            assertTrue(File(dir, "account-icon-catalog.json").isFile)
            assertTrue(dir.listFiles().orEmpty().none { ".tmp" in it.name })

            // 强刷覆盖旧缓存文件，无残留 .tmp 文件且新实例可读回最新版本
            version = 2
            assertEquals("IconV2", repo.loadCatalog(forceRefresh = true).first().name)
            assertTrue(dir.listFiles().orEmpty().none { ".tmp" in it.name })

            val reader = AccountIconCatalogRepository(
                http = http,
                filesDir = dir,
                catalogUrls = emptyList(),
            )
            assertEquals("IconV2", reader.loadCatalog().first().name)

            val saved = repo.cacheLibraryAvatar(
                AccountAvatar.Library(imageUrl = "https://cdn.test/v2.png", name = "IconV2"),
            )
            val avatarDir = File(dir, "account-avatars")
            assertTrue(File(avatarDir, saved.fileName).isFile)
            assertTrue(avatarDir.listFiles().orEmpty().none { ".tmp" in it.name })
        } finally {
            dir.deleteRecursively()
        }
    }
}
