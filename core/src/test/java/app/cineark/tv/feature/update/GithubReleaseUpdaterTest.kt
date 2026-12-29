package app.cineark.tv.feature.update

import android.app.Application
import app.cineark.tv.core.data.net.withRequestBackoff
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.TimeUnit

class GithubReleaseUpdaterTest {

    @Test
    fun updateCleanupPreservesMediaCaches() {
        val root = Files.createTempDirectory("update_cleanup").toFile()
        val app = object : Application() { override fun getCacheDir() = root }
        try {
            val apk = File(root, "update/cineark-v1.apk")
            val snapshot = File(root, "bif_cache/preview.bif")
            val other = File(root, "update/other.txt")
            for (file in listOf(apk, snapshot, other)) {
                file.parentFile!!.mkdirs()
                file.writeText("test")
            }
            UpdateCoordinator.onUpdated(app)
            assertFalse(apk.exists())
            assertTrue(snapshot.isFile)
            assertTrue(other.isFile)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun cancelledDownloadStopsCallAndRemovesPartialFile() = runBlocking {
        val root = Files.createTempDirectory("update_cancel").toFile()
        val app = object : Application() { override fun getCacheDir() = root }
        val started = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Boolean>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            started.complete(Unit)
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (!chain.call().isCanceled() && System.nanoTime() < deadline) Thread.sleep(5)
            stopped.complete(chain.call().isCanceled())
            throw IOException("cancelled")
        }.build()
        val release = GithubReleaseUpdater.Release("v1", "https://cdn.test/app.apk", "", 100, sha256 = "0".repeat(64))
        try {
            val job = launch { UpdateCoordinator.downloadAndInstall(app, release, client) }
            withTimeout(5_000) { started.await() }
            job.cancelAndJoin()
            assertTrue(withTimeout(5_000) { stopped.await() })
            assertTrue(File(root, "update").listFiles().orEmpty().isEmpty())
        } finally {
            root.deleteRecursively()
        }
    }

    private fun mockHttp(handler: (Request) -> Pair<Int, String>): OkHttpClient =
        mockHttpResponse { req ->
            val (code, body) = handler(req)
            Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message(if (code in 200..299) "OK" else "ERR")
                .body(body.toResponseBody("application/json".toMediaType()))
                .build()
        }

    private fun mockHttpResponse(handler: (Request) -> Response): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain -> handler(chain.request()) })
            .build()

    private fun jsonResponse(req: Request, code: Int, body: String, headers: Map<String, String> = emptyMap()): Response =
        Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "ERR")
            .apply { headers.forEach { (k, v) -> header(k, v) } }
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()

    @Test
    fun isConfiguredPointsToCineArkGithubReleases() {
        assertTrue(GithubReleaseUpdater.isConfigured())
        assertEquals(
            "https://api.github.com/repos/CineArkApp/CineArk/releases?per_page=100",
            GithubReleaseUpdater.UPDATE_FEED_URL_PLACEHOLDER,
        )
    }

    @Test
    fun compareSemVerHandlesPrefixesSegmentsAndPrereleases() {
        assertEquals(0, GithubReleaseUpdater.compareSemVer("v0.1.0", "0.1.0"))
        assertTrue(GithubReleaseUpdater.isNewerVersion("v0.2.0", "0.1.0"))
        assertTrue(GithubReleaseUpdater.isNewerVersion("v0.1.10", "0.1.2"))
        assertFalse(GithubReleaseUpdater.isNewerVersion("v0.1.0", "0.1.0"))
        assertFalse(GithubReleaseUpdater.isNewerVersion("v0.0.9", "0.1.0"))
        assertTrue(GithubReleaseUpdater.isNewerVersion("v0.1.0", "0.1.0-beta.1"))
        assertFalse(GithubReleaseUpdater.isNewerVersion("v0.1.0-beta.1", "0.1.0"))
        assertTrue(GithubReleaseUpdater.isNewerVersion("v0.1.0-beta.2", "0.1.0-beta.1"))
    }

    @Test
    fun selectApkAssetPicksMatchingAbiThenUniversal() {
        val assets = listOf(
            GithubReleaseUpdater.ReleaseAsset("CineArk-v0.2.0-armeabi-v7a.apk", "https://dl/v7a.apk", 100L),
            GithubReleaseUpdater.ReleaseAsset("CineArk-v0.2.0-arm64-v8a.apk", "https://dl/arm64.apk", 200L),
            GithubReleaseUpdater.ReleaseAsset("SHA256SUMS.txt", "https://dl/sums.txt", 10L),
        )
        assertEquals(
            "CineArk-v0.2.0-arm64-v8a.apk",
            GithubReleaseUpdater.selectApkAsset(assets, listOf("arm64-v8a", "armeabi-v7a"), flavorTag = "tv")?.name,
        )
        assertEquals(
            "CineArk-v0.2.0-armeabi-v7a.apk",
            GithubReleaseUpdater.selectApkAsset(assets, listOf("armeabi-v7a"), flavorTag = "tv")?.name,
        )
        val withUniversal = assets + GithubReleaseUpdater.ReleaseAsset("CineArk-v0.2.0.apk", "https://dl/uni.apk", 300L)
        assertEquals(
            "CineArk-v0.2.0.apk",
            GithubReleaseUpdater.selectApkAsset(withUniversal, listOf("x86_64"), flavorTag = "tv")?.name,
        )
        assertNull(GithubReleaseUpdater.selectApkAsset(listOf(assets[2]), listOf("arm64-v8a")))
    }

    @Test
    fun parseSha256SumsAndReleaseJsonExtractHashAndSkipDrafts() {
        val hash = "a".repeat(64)
        val sums = """
            # generated by CI
            $hash  CineArk-v0.2.0-arm64-v8a.apk
            ${"b".repeat(64)} *dist/CineArk-v0.2.0-armeabi-v7a.apk
        """.trimIndent()
        assertEquals(hash, GithubReleaseUpdater.parseSha256Sums(sums, "CineArk-v0.2.0-arm64-v8a.apk"))
        assertEquals("b".repeat(64), GithubReleaseUpdater.parseSha256Sums(sums, "CineArk-v0.2.0-armeabi-v7a.apk"))
        assertNull(GithubReleaseUpdater.parseSha256Sums(sums, "missing.apk"))

        val json = """
            {
              "tag_name": "v0.2.0",
              "draft": false,
              "body": "Bug fixes",
              "assets": [
                {"name": "CineArk-v0.2.0-arm64-v8a.apk", "browser_download_url": "https://dl/arm64.apk", "size": 12345},
                {"name": "SHA256SUMS.txt", "browser_download_url": "https://dl/sums.txt", "size": 120}
              ]
            }
        """.trimIndent()
        val parsed = GithubReleaseUpdater.parseReleaseJson(json, listOf("arm64-v8a"), sums, flavorTag = "tv")
        assertNotNull(parsed)
        assertEquals("v0.2.0", parsed?.tag)
        assertEquals("https://dl/arm64.apk", parsed?.apkUrl)
        assertEquals(hash, parsed?.sha256)
        assertEquals("Bug fixes", parsed?.notes)

        val draftJson = json.replace("\"draft\": false", "\"draft\": true")
        assertNull(GithubReleaseUpdater.parseReleaseJson(draftJson, listOf("arm64-v8a"), sums, flavorTag = "tv"))
    }

    @Test
    fun independentChannelsChooseTheirOwnStableVersionAndChecksum() = runBlocking {
        fun entry(tag: String, device: String, prerelease: Boolean = false) = """
            {"tag_name":"$tag","prerelease":$prerelease,"assets":[
                {"name":"CineArk-$device-arm64-v8a.apk","browser_download_url":"https://dl.test/$tag.apk"},
                {"name":"SHA256SUMS.txt","browser_download_url":"https://dl.test/$tag.txt"}
            ]}
        """
        val feed = listOf(
            entry("mobile-v3.0.0", "mobile"), entry("tv-v2.0.0", "tv"),
            entry("tv-v9.0.0", "mobile"), entry("tv-v4.0.0", "tv", true),
            entry("mobile-v2.0.0", "mobile"), entry("tv-v2.1.0", "tv"),
        ).joinToString(prefix = "[", postfix = "]")
        val hash = "d".repeat(64)
        val client = mockHttp { req ->
            when (req.url.encodedPath) {
                "/releases" -> 200 to feed
                "/tv-v2.1.0.txt" -> 200 to "$hash  CineArk-tv-arm64-v8a.apk"
                "/mobile-v3.0.0.txt" -> 200 to "$hash  CineArk-mobile-arm64-v8a.apk"
                else -> 404 to "{}"
            }
        }
        for ((device, tag) in listOf("tv" to "tv-v2.1.0", "mobile" to "mobile-v3.0.0")) {
            val result = GithubReleaseUpdater.latestRelease(client, listOf("arm64-v8a"), "https://api.test/releases", device)
            assertEquals(tag, result?.tag)
            assertEquals(hash, result?.sha256)
            assertTrue(GithubReleaseUpdater.isNewerVersion(tag, "2.0.0"))
        }
        assertNull(GithubReleaseUpdater.parseReleaseJson(entry("tv-v9.0.0", "mobile"), listOf("arm64-v8a"), flavorTag = "mobile"))
    }

    @Test
    fun latestReleaseFetchesJsonAndChecksumViaOkHttp() = runBlocking {
        val hash = "c".repeat(64)
        val http = mockHttp { req ->
            when (req.url.toString()) {
                "https://api.example.test/latest" -> 200 to """
                    {
                      "tag_name": "v1.0.0",
                      "draft": false,
                      "body": "Initial stable",
                      "assets": [
                        {"name": "CineArk-v1.0.0-arm64-v8a.apk", "browser_download_url": "https://dl.example.test/arm64.apk", "size": 555},
                        {"name": "SHA256SUMS.txt", "browser_download_url": "https://dl.example.test/SHA256SUMS.txt", "size": 90}
                      ]
                    }
                """.trimIndent()
                "https://dl.example.test/SHA256SUMS.txt" -> 200 to "$hash  CineArk-v1.0.0-arm64-v8a.apk"
                else -> 404 to "{}"
            }
        }
        val rel = GithubReleaseUpdater.latestRelease(
            http = http,
            supportedAbis = listOf("arm64-v8a"),
            apiUrl = "https://api.example.test/latest",
            flavorTag = "tv",
        )
        assertNotNull(rel)
        assertEquals("v1.0.0", rel?.tag)
        assertEquals("CineArk-v1.0.0-arm64-v8a.apk", rel?.assetName)
        assertEquals(hash, rel?.sha256)
    }

    @Test
    fun failureClassificationAndMessagesAreDistinct() = runBlocking {
        val networkErr = GithubReleaseUpdater.checkLatestRelease(
            http = mockHttpResponse { throw IOException("offline") },
            apiUrl = "https://api.example.test/releases",
        ) as GithubReleaseUpdater.CheckResult.Failure
        assertEquals(GithubReleaseUpdater.FailureReason.NETWORK_ERROR, networkErr.reason)
        assertEquals("无法连接 GitHub，请检查网络", GithubReleaseUpdater.formatFailureMessage(networkErr))

        val rateLimited = GithubReleaseUpdater.checkLatestRelease(
            http = mockHttpResponse { req ->
                jsonResponse(req, 403, "", headers = mapOf("X-RateLimit-Remaining" to "0"))
            },
            apiUrl = "https://api.example.test/releases",
        ) as GithubReleaseUpdater.CheckResult.Failure
        assertEquals(GithubReleaseUpdater.FailureReason.RATE_LIMITED, rateLimited.reason)
        assertEquals("GitHub 限流，请稍后重试或切换网络", GithubReleaseUpdater.formatFailureMessage(rateLimited))

        val rate429 = GithubReleaseUpdater.checkLatestRelease(
            http = mockHttpResponse { req ->
                jsonResponse(req, 429, "", headers = mapOf("Retry-After" to "60"))
            },
            apiUrl = "https://api.example.test/releases",
        ) as GithubReleaseUpdater.CheckResult.Failure
        assertEquals(GithubReleaseUpdater.FailureReason.RATE_LIMITED, rate429.reason)

        val httpError = GithubReleaseUpdater.checkLatestRelease(
            http = mockHttpResponse { req -> jsonResponse(req, 503, "") },
            apiUrl = "https://api.example.test/releases",
        ) as GithubReleaseUpdater.CheckResult.Failure
        assertEquals(GithubReleaseUpdater.FailureReason.HTTP_ERROR, httpError.reason)
        assertEquals("HTTP 503", httpError.detail)
        assertEquals("更新服务异常 (HTTP 503)", GithubReleaseUpdater.formatFailureMessage(httpError))

        val noAsset = GithubReleaseUpdater.checkLatestRelease(
            http = mockHttpResponse { req ->
                jsonResponse(
                    req,
                    200,
                    """{"tag_name":"tv-v0.1.11","draft":false,"assets":[{"name":"CineArk-v0.1.11-tv-arm64-v8a.apk","browser_download_url":"https://dl/tv.apk","size":100}]}""",
                )
            },
            supportedAbis = listOf("x86_64"),
            apiUrl = "https://api.example.test/releases",
            flavorTag = "tv",
        ) as GithubReleaseUpdater.CheckResult.Failure
        assertEquals(GithubReleaseUpdater.FailureReason.NO_COMPATIBLE_ASSET, noAsset.reason)
        assertEquals("暂无适配当前设备的安装包", GithubReleaseUpdater.formatFailureMessage(noAsset))

        assertEquals(
            "校验文件缺失，请稍后重试",
            GithubReleaseUpdater.formatFailureMessage(GithubReleaseUpdater.CheckResult.Failure(GithubReleaseUpdater.FailureReason.MISSING_CHECKSUM)),
        )
        assertEquals(
            "未获取到有效版本信息",
            GithubReleaseUpdater.formatFailureMessage(GithubReleaseUpdater.CheckResult.Failure(GithubReleaseUpdater.FailureReason.INVALID_RESPONSE)),
        )

        val notConfigured = GithubReleaseUpdater.checkLatestRelease(
            http = mockHttpResponse { error("should not be called") },
            apiUrl = "",
        ) as GithubReleaseUpdater.CheckResult.Failure
        assertEquals(GithubReleaseUpdater.FailureReason.NOT_CONFIGURED, notConfigured.reason)
        assertEquals("未配置更新", GithubReleaseUpdater.formatFailureMessage(notConfigured))
    }

    @Test
    fun requestBackoffCooldownAfter403AvoidsHammeringApi() = runBlocking {
        var apiCalls = 0
        var nowMs = 1_000_000L
        val http = mockHttpResponse { req ->
            apiCalls += 1
            jsonResponse(req, 403, "", headers = mapOf("X-RateLimit-Remaining" to "0"))
        }.withRequestBackoff { nowMs }

        val first = GithubReleaseUpdater.checkLatestRelease(
            http = http,
            supportedAbis = listOf("arm64-v8a"),
            apiUrl = "https://api.example.test/releases",
            flavorTag = "mobile",
        )
        nowMs += 1_000L
        val second = GithubReleaseUpdater.checkLatestRelease(
            http = http,
            supportedAbis = listOf("arm64-v8a"),
            apiUrl = "https://api.example.test/releases",
            flavorTag = "mobile",
        )

        assertTrue(first is GithubReleaseUpdater.CheckResult.Failure)
        assertTrue(second is GithubReleaseUpdater.CheckResult.Failure)
        assertEquals(1, apiCalls)
    }

    @Test
    fun publishedAssetsAreUnambiguousForLegacyTvAndBothCurrentFlavors() {
        fun apk(name: String) = GithubReleaseUpdater.ReleaseAsset("CineArk-v0.1.5-$name.apk", "https://dl/$name", 1)
        val assets = listOf(apk("mobile-aarch64"), apk("mobile-armv7"), apk("tv-armeabi-v7a"), apk("tv-arm64-v8a"))
        for ((abi, alias) in listOf("arm64-v8a" to "aarch64", "armeabi-v7a" to "armv7")) {
            assertEquals(apk("tv-$abi"), assets.first { it.name.contains(abi) })
            assertEquals(apk("tv-$abi"), GithubReleaseUpdater.selectApkAsset(assets, listOf(abi), "tv"))
            assertEquals(apk("mobile-$alias"), GithubReleaseUpdater.selectApkAsset(assets, listOf(abi), "mobile"))
        }
        assertNull(GithubReleaseUpdater.selectApkAsset(listOf(apk("arm64-v8a")), listOf("arm64-v8a"), "mobile"))
        assertNull(GithubReleaseUpdater.selectApkAsset(assets, listOf("x86_64"), "tv"))
        assertNull(GithubReleaseUpdater.selectApkAsset(listOf(apk("tv-x86_64")), listOf("x86"), "tv"))
    }

    @Test
    fun selectApkAssetMatchesFlavorTagAndRefusesCrossFlavorApk() {
        assertEquals("tv", GithubReleaseUpdater.detectAssetFlavorTag("CineArk-v0.2.0-tv-arm64-v8a.apk"))
        assertEquals("mobile", GithubReleaseUpdater.detectAssetFlavorTag("CineArk-v0.2.0-mobile-arm64-v8a.apk"))
        assertEquals("mobile", GithubReleaseUpdater.detectAssetFlavorTag("CineArk-v0.2.0-app-armeabi-v7a.apk"))
        assertNull(GithubReleaseUpdater.detectAssetFlavorTag("CineArk-v0.2.0-arm64-v8a.apk"))

        val assets = listOf(
            GithubReleaseUpdater.ReleaseAsset("CineArk-v0.2.0-tv-arm64-v8a.apk", "https://dl/tv-arm64.apk", 100L),
            GithubReleaseUpdater.ReleaseAsset("CineArk-v0.2.0-tv-armeabi-v7a.apk", "https://dl/tv-v7a.apk", 90L),
            GithubReleaseUpdater.ReleaseAsset("CineArk-v0.2.0-mobile-arm64-v8a.apk", "https://dl/m-arm64.apk", 100L),
            GithubReleaseUpdater.ReleaseAsset("CineArk-v0.2.0-mobile-armeabi-v7a.apk", "https://dl/m-v7a.apk", 90L),
        )
        assertEquals(
            "CineArk-v0.2.0-tv-arm64-v8a.apk",
            GithubReleaseUpdater.selectApkAsset(assets, listOf("arm64-v8a"), flavorTag = "tv")?.name,
        )
        assertEquals(
            "CineArk-v0.2.0-tv-armeabi-v7a.apk",
            GithubReleaseUpdater.selectApkAsset(assets, listOf("armeabi-v7a"), flavorTag = "tv")?.name,
        )
        assertEquals(
            "CineArk-v0.2.0-mobile-arm64-v8a.apk",
            GithubReleaseUpdater.selectApkAsset(assets, listOf("arm64-v8a"), flavorTag = "mobile")?.name,
        )
        assertEquals(
            "CineArk-v0.2.0-mobile-armeabi-v7a.apk",
            GithubReleaseUpdater.selectApkAsset(assets, listOf("armeabi-v7a"), flavorTag = "mobile")?.name,
        )

        val tvOnly = assets.filter { it.name.contains("-tv-") }
        val mobileOnly = assets.filter { it.name.contains("-mobile-") }
        assertNull(GithubReleaseUpdater.selectApkAsset(tvOnly, listOf("arm64-v8a"), flavorTag = "mobile"))
        assertNull(GithubReleaseUpdater.selectApkAsset(mobileOnly, listOf("arm64-v8a"), flavorTag = "tv"))
    }

    @Test
    fun pruneStaleApksCleansExpiredDownloadsAndInstallRegistryRemovesFailedSessions() {
        val root = java.nio.file.Files.createTempDirectory("update_prune_test").toFile()
        try {
            val ctx = object : android.content.ContextWrapper(null) {
                override fun getCacheDir(): java.io.File = root
            }
            val updateDir = java.io.File(root, "update").apply { mkdirs() }
            val nowMs = 10_000_000_000L
            val staleApk = java.io.File(updateDir, "cineark-v0.1.0.apk").apply {
                writeText("old")
                setLastModified(nowMs - 25L * 3_600_000L)
            }
            val staleTmp = java.io.File(updateDir, "cineark-v0.2.0-123.apk.tmp").apply {
                writeText("tmp")
                setLastModified(nowMs - 20L * 60_000L)
            }
            val freshApk = java.io.File(updateDir, "cineark-v0.3.0.apk").apply {
                writeText("new")
                setLastModified(nowMs - 60_000L)
            }

            UpdateCoordinator.pruneStaleApks(ctx, nowMs = nowMs)
            assertFalse("超过 24 小时的历史安装包应被自动清理", staleApk.exists())
            assertFalse("残留的临时下载文件应被自动清理", staleTmp.exists())
            assertTrue("刚下载完成的安装包应保留供用户安装", freshApk.exists())

            val received = mutableListOf<app.cineark.tv.core.data.update.InstallResult>()
            app.cineark.tv.core.data.update.InstallSessionRegistry.put(
                99,
                object : app.cineark.tv.core.data.update.SessionCallback {
                    override fun onResult(result: app.cineark.tv.core.data.update.InstallResult) {
                        received += result
                    }
                },
            )
            app.cineark.tv.core.data.update.InstallSessionRegistry.fail(99, "boom")
            assertEquals(1, received.size)
            assertNull("失败回执后应移除会话防止内存泄漏", app.cineark.tv.core.data.update.InstallSessionRegistry.get(99))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    @Suppress("DEPRECATION")
    fun android9ArchiveSignatureQueryFlagsIncludeLegacySignaturesAndFallbackWhenSigningInfoIsNull() {
        val flags28 = UpdateCoordinator.packageSignersQueryFlags(28)
        assertTrue((flags28 and android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES) != 0)
        assertTrue((flags28 and android.content.pm.PackageManager.GET_SIGNATURES) != 0)
        assertEquals(android.content.pm.PackageManager.GET_SIGNATURES, UpdateCoordinator.packageSignersQueryFlags(27))

        val sig = android.content.pm.Signature(byteArrayOf(0x30, 0x03, 0x02, 0x01, 0x01))
        val archiveInfo = android.content.pm.PackageInfo().apply {
            signingInfo = null
            signatures = arrayOf(sig)
        }
        val extracted = UpdateCoordinator.extractPackageSigners(archiveInfo, sdkInt = 28)
        assertEquals(1, extracted.size)
        assertTrue(extracted.single() === sig)
        assertTrue(UpdateCoordinator.extractPackageSigners(android.content.pm.PackageInfo(), sdkInt = 28).isEmpty())
    }
}
