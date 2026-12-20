package app.cineark.tv.core.auth

import app.cineark.tv.core.auth.model.AccountAvatar
import kotlinx.coroutines.runBlocking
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

class AccountIconCatalogRepositoryTest {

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

            val repo = AccountIconCatalogRepository(http = http, filesDir = dir)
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
}
