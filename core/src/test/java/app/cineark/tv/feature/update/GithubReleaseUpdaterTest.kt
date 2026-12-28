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

    private fun redirectResponse(req: Request, code: Int, location: String): Response =
        Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("Found")
            .header("Location", location)
            .body("".toResponseBody("text/html".toMediaType()))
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
    fun api403RateLimitFallsBackToWebRedirectAndSha256SumsWithoutFetchingReleaseHtml() = runBlocking {
        val mobileHash = "1".repeat(64)
        val tvHash = "2".repeat(64)
        val sums = """
            $tvHash  CineArk-v0.1.8-tv-arm64-v8a.apk
            $mobileHash  CineArk-v0.1.8-mobile-aarch64.apk
            ${"3".repeat(64)}  CineArk-v0.1.8-mobile-armv7.apk
            ${"4".repeat(64)}  CineArk-v0.1.8-tv-armeabi-v7a.apk
        """.trimIndent()
        val visited = mutableListOf<String>()
        val http = mockHttpResponse { req ->
            val url = req.url.toString()
            visited += url
            when (url) {
                "https://api.example.test/releases/latest" -> jsonResponse(
                    req,
                    403,
                    "",
                    headers = mapOf("X-RateLimit-Remaining" to "0"),
                )
                "https://github.example.test/CineArkApp/CineArk/releases/latest" -> redirectResponse(
                    req,
                    302,
                    "https://github.example.test/CineArkApp/CineArk/releases/tag/v0.1.8",
                )
                "https://github.example.test/CineArkApp/CineArk/releases/download/v0.1.8/SHA256SUMS.txt" ->
                    jsonResponse(req, 200, sums)
                else -> error("Unexpected request: $url")
            }
        }

        val mobileResult = GithubReleaseUpdater.checkLatestRelease(
            http = http,
            supportedAbis = listOf("arm64-v8a"),
            apiUrl = "https://api.example.test/releases/latest",
            flavorTag = "mobile",
            webLatestUrl = "https://github.example.test/CineArkApp/CineArk/releases/latest",
        )
        assertTrue(mobileResult is GithubReleaseUpdater.CheckResult.Success)
        val mobileRelease = (mobileResult as GithubReleaseUpdater.CheckResult.Success).release
        assertEquals("v0.1.8", mobileRelease.tag)
        assertEquals("CineArk-v0.1.8-mobile-aarch64.apk", mobileRelease.assetName)
        assertEquals(
            "https://github.example.test/CineArkApp/CineArk/releases/download/v0.1.8/CineArk-v0.1.8-mobile-aarch64.apk",
            mobileRelease.apkUrl,
        )
        assertEquals(mobileHash, mobileRelease.sha256)
        assertFalse(visited.any { it.contains("/releases/tag/") })

        val tvResult = GithubReleaseUpdater.checkLatestRelease(
            http = http,
            supportedAbis = listOf("arm64-v8a"),
            apiUrl = "https://api.example.test/releases/latest",
            flavorTag = "tv",
            webLatestUrl = "https://github.example.test/CineArkApp/CineArk/releases/latest",
        )
        assertTrue(tvResult is GithubReleaseUpdater.CheckResult.Success)
        val tvRelease = (tvResult as GithubReleaseUpdater.CheckResult.Success).release
        assertEquals("CineArk-v0.1.8-tv-arm64-v8a.apk", tvRelease.assetName)
        assertEquals(
            "https://github.example.test/CineArkApp/CineArk/releases/download/v0.1.8/CineArk-v0.1.8-tv-arm64-v8a.apk",
            tvRelease.apkUrl,
        )
        assertEquals(tvHash, tvRelease.sha256)
    }

    @Test
    fun apiIoErrorAnd429FallBackToWebWithRelativeLocation() = runBlocking {
        val hash = "d".repeat(64)
        val ioHttp = mockHttpResponse { req ->
            when (req.url.toString()) {
                "https://api.example.test/releases/latest" -> throw IOException("timeout")
                "https://github.example.test/CineArkApp/CineArk/releases/latest" -> redirectResponse(
                    req,
                    302,
                    "/CineArkApp/CineArk/releases/tag/v0.2.0",
                )
                "https://github.example.test/CineArkApp/CineArk/releases/download/v0.2.0/SHA256SUMS.txt" ->
                    jsonResponse(req, 200, "$hash  CineArk-v0.2.0-mobile-aarch64.apk")
                else -> jsonResponse(req, 404, "")
            }
        }
        val ioResult = GithubReleaseUpdater.checkLatestRelease(
            http = ioHttp,
            supportedAbis = listOf("arm64-v8a"),
            apiUrl = "https://api.example.test/releases/latest",
            flavorTag = "mobile",
            webLatestUrl = "https://github.example.test/CineArkApp/CineArk/releases/latest",
        )
        assertTrue(ioResult is GithubReleaseUpdater.CheckResult.Success)
        assertEquals("v0.2.0", (ioResult as GithubReleaseUpdater.CheckResult.Success).release.tag)

        val rate429Http = mockHttpResponse { req ->
            when (req.url.toString()) {
                "https://api.example.test/releases/latest" -> jsonResponse(
                    req,
                    429,
                    "",
                    headers = mapOf("Retry-After" to "60"),
                )
                "https://github.example.test/CineArkApp/CineArk/releases/latest" -> redirectResponse(
                    req,
                    302,
                    "/CineArkApp/CineArk/releases/tag/v0.2.0",
                )
                "https://github.example.test/CineArkApp/CineArk/releases/download/v0.2.0/SHA256SUMS.txt" ->
                    jsonResponse(req, 200, "$hash  CineArk-v0.2.0-mobile-aarch64.apk")
                else -> jsonResponse(req, 404, "")
            }
        }
        val rateResult = GithubReleaseUpdater.checkLatestRelease(
            http = rate429Http,
            supportedAbis = listOf("arm64-v8a"),
            apiUrl = "https://api.example.test/releases/latest",
            flavorTag = "mobile",
            webLatestUrl = "https://github.example.test/CineArkApp/CineArk/releases/latest",
        )
        assertTrue(rateResult is GithubReleaseUpdater.CheckResult.Success)
        assertEquals(hash, (rateResult as GithubReleaseUpdater.CheckResult.Success).release.sha256)
    }

    @Test
    fun requestBackoffCooldownAfter403StillSucceedsViaWebFallback() = runBlocking {
        var apiCalls = 0
        var nowMs = 1_000_000L
        val hash = "e".repeat(64)
        val http = mockHttpResponse { req ->
            when (req.url.toString()) {
                "https://api.example.test/releases/latest" -> {
                    apiCalls += 1
                    jsonResponse(
                        req,
                        403,
                        "",
                        headers = mapOf("X-RateLimit-Remaining" to "0"),
                    )
                }
                "https://github.example.test/CineArkApp/CineArk/releases/latest" -> redirectResponse(
                    req,
                    302,
                    "https://github.example.test/CineArkApp/CineArk/releases/tag/v0.1.9",
                )
                "https://github.example.test/CineArkApp/CineArk/releases/download/v0.1.9/SHA256SUMS.txt" ->
                    jsonResponse(req, 200, "$hash  CineArk-v0.1.9-mobile-aarch64.apk")
                else -> jsonResponse(req, 404, "")
            }
        }.withRequestBackoff { nowMs }

        val first = GithubReleaseUpdater.checkLatestRelease(
            http = http,
            supportedAbis = listOf("arm64-v8a"),
            apiUrl = "https://api.example.test/releases/latest",
            flavorTag = "mobile",
            webLatestUrl = "https://github.example.test/CineArkApp/CineArk/releases/latest",
        )
        nowMs += 1_000L
        val second = GithubReleaseUpdater.checkLatestRelease(
            http = http,
            supportedAbis = listOf("arm64-v8a"),
            apiUrl = "https://api.example.test/releases/latest",
            flavorTag = "mobile",
            webLatestUrl = "https://github.example.test/CineArkApp/CineArk/releases/latest",
        )

        assertTrue(first is GithubReleaseUpdater.CheckResult.Success)
        assertTrue(second is GithubReleaseUpdater.CheckResult.Success)
        assertEquals(1, apiCalls)
    }

    @Test
    fun api200WithNoCompatibleAssetDoesNotTriggerWebFallback() = runBlocking {
        var webCalls = 0
        val http = mockHttpResponse { req ->
            when (req.url.toString()) {
                "https://api.example.test/releases/latest" -> jsonResponse(
                    req,
                    200,
                    """
                        {
                          "tag_name": "v0.1.8",
                          "draft": false,
                          "assets": [
                            {"name": "CineArk-v0.1.8-tv-arm64-v8a.apk", "browser_download_url": "https://dl/tv.apk", "size": 100}
                          ]
                        }
                    """.trimIndent(),
                )
                else -> {
                    webCalls += 1
                    redirectResponse(req, 302, "https://github.example.test/CineArkApp/CineArk/releases/tag/v0.1.8")
                }
            }
        }

        val x86Result = GithubReleaseUpdater.checkLatestRelease(
            http = http,
            supportedAbis = listOf("x86_64"),
            apiUrl = "https://api.example.test/releases/latest",
            flavorTag = "tv",
            webLatestUrl = "https://github.example.test/CineArkApp/CineArk/releases/latest",
        )
        val mobileResult = GithubReleaseUpdater.checkLatestRelease(
            http = http,
            supportedAbis = listOf("arm64-v8a"),
            apiUrl = "https://api.example.test/releases/latest",
            flavorTag = "mobile",
            webLatestUrl = "https://github.example.test/CineArkApp/CineArk/releases/latest",
        )

        assertEquals(
            GithubReleaseUpdater.CheckResult.Failure(GithubReleaseUpdater.FailureReason.NO_COMPATIBLE_ASSET, "v0.1.8"),
            x86Result,
        )
        assertEquals(
            GithubReleaseUpdater.CheckResult.Failure(GithubReleaseUpdater.FailureReason.NO_COMPATIBLE_ASSET, "v0.1.8"),
            mobileResult,
        )
        assertEquals(0, webCalls)
    }

    @Test
    fun webFallbackRespectsFlavorIsolationAndIncompatibleAbi() = runBlocking {
        val http = mockHttpResponse { req ->
            when (req.url.toString()) {
                "https://api.example.test/releases/latest" -> jsonResponse(
                    req,
                    403,
                    "",
                    headers = mapOf("X-RateLimit-Remaining" to "0"),
                )
                "https://github.example.test/CineArkApp/CineArk/releases/latest" -> redirectResponse(
                    req,
                    302,
                    "https://github.example.test/CineArkApp/CineArk/releases/tag/v0.1.8",
                )
                "https://github.example.test/CineArkApp/CineArk/releases/download/v0.1.8/SHA256SUMS.txt" ->
                    jsonResponse(req, 200, "${"f".repeat(64)}  CineArk-v0.1.8-tv-arm64-v8a.apk")
                else -> jsonResponse(req, 404, "")
            }
        }

        val mobileResult = GithubReleaseUpdater.checkLatestRelease(
            http = http,
            supportedAbis = listOf("arm64-v8a"),
            apiUrl = "https://api.example.test/releases/latest",
            flavorTag = "mobile",
            webLatestUrl = "https://github.example.test/CineArkApp/CineArk/releases/latest",
        )
        val x86Result = GithubReleaseUpdater.checkLatestRelease(
            http = http,
            supportedAbis = listOf("x86_64"),
            apiUrl = "https://api.example.test/releases/latest",
            flavorTag = "tv",
            webLatestUrl = "https://github.example.test/CineArkApp/CineArk/releases/latest",
        )

        assertEquals(GithubReleaseUpdater.FailureReason.NO_COMPATIBLE_ASSET, (mobileResult as GithubReleaseUpdater.CheckResult.Failure).reason)
        assertEquals(GithubReleaseUpdater.FailureReason.NO_COMPATIBLE_ASSET, (x86Result as GithubReleaseUpdater.CheckResult.Failure).reason)
        assertEquals("暂无适配当前设备的安装包", GithubReleaseUpdater.formatFailureMessage(mobileResult))
    }

    @Test
    fun failureClassificationAndMessagesAreDistinct() = runBlocking {
        val networkBoth = GithubReleaseUpdater.checkLatestRelease(
            http = mockHttpResponse { throw IOException("offline") },
            apiUrl = "https://api.example.test/releases/latest",
            webLatestUrl = "https://github.example.test/CineArkApp/CineArk/releases/latest",
        ) as GithubReleaseUpdater.CheckResult.Failure
        assertEquals(GithubReleaseUpdater.FailureReason.NETWORK_ERROR, networkBoth.reason)
        assertEquals("无法连接 GitHub，请检查网络", GithubReleaseUpdater.formatFailureMessage(networkBoth))

        val rateLimited = GithubReleaseUpdater.checkLatestRelease(
            http = mockHttpResponse { req ->
                if (req.url.host == "api.example.test") {
                    jsonResponse(req, 403, "", headers = mapOf("X-RateLimit-Remaining" to "0"))
                } else {
                    throw IOException("reset")
                }
            },
            apiUrl = "https://api.example.test/releases/latest",
            webLatestUrl = "https://github.example.test/CineArkApp/CineArk/releases/latest",
        ) as GithubReleaseUpdater.CheckResult.Failure
        assertEquals(GithubReleaseUpdater.FailureReason.RATE_LIMITED, rateLimited.reason)
        assertEquals("GitHub 限流，请稍后重试或切换网络", GithubReleaseUpdater.formatFailureMessage(rateLimited))

        val httpError = GithubReleaseUpdater.checkLatestRelease(
            http = mockHttpResponse { req ->
                if (req.url.host == "api.example.test") jsonResponse(req, 502, "") else jsonResponse(req, 503, "")
            },
            apiUrl = "https://api.example.test/releases/latest",
            webLatestUrl = "https://github.example.test/CineArkApp/CineArk/releases/latest",
        ) as GithubReleaseUpdater.CheckResult.Failure
        assertEquals(GithubReleaseUpdater.FailureReason.HTTP_ERROR, httpError.reason)
        assertEquals("HTTP 503", httpError.detail)
        assertEquals("更新服务异常 (HTTP 503)", GithubReleaseUpdater.formatFailureMessage(httpError))

        val missingChecksum = GithubReleaseUpdater.checkLatestRelease(
            http = mockHttpResponse { req ->
                when (req.url.toString()) {
                    "https://api.example.test/releases/latest" ->
                        jsonResponse(req, 403, "", headers = mapOf("X-RateLimit-Remaining" to "0"))
                    "https://github.example.test/CineArkApp/CineArk/releases/latest" ->
                        redirectResponse(req, 302, "https://github.example.test/CineArkApp/CineArk/releases/tag/v0.1.8")
                    else -> jsonResponse(req, 404, "")
                }
            },
            apiUrl = "https://api.example.test/releases/latest",
            webLatestUrl = "https://github.example.test/CineArkApp/CineArk/releases/latest",
        ) as GithubReleaseUpdater.CheckResult.Failure
        assertEquals(GithubReleaseUpdater.FailureReason.MISSING_CHECKSUM, missingChecksum.reason)
        assertEquals("校验文件缺失，请稍后重试", GithubReleaseUpdater.formatFailureMessage(missingChecksum))

        val noPublishedRelease = GithubReleaseUpdater.checkLatestRelease(
            http = mockHttpResponse { req ->
                when (req.url.toString()) {
                    "https://api.example.test/releases/latest" -> jsonResponse(req, 404, "")
                    else -> redirectResponse(req, 302, "https://github.example.test/CineArkApp/CineArk/releases")
                }
            },
            apiUrl = "https://api.example.test/releases/latest",
            webLatestUrl = "https://github.example.test/CineArkApp/CineArk/releases/latest",
        ) as GithubReleaseUpdater.CheckResult.Failure
        assertEquals(GithubReleaseUpdater.FailureReason.INVALID_RESPONSE, noPublishedRelease.reason)
        assertEquals("未获取到有效版本信息", GithubReleaseUpdater.formatFailureMessage(noPublishedRelease))

        val notConfigured = GithubReleaseUpdater.checkLatestRelease(
            http = mockHttpResponse { error("should not be called") },
            apiUrl = "",
            webLatestUrl = "",
        ) as GithubReleaseUpdater.CheckResult.Failure
        assertEquals(GithubReleaseUpdater.FailureReason.NOT_CONFIGURED, notConfigured.reason)
        assertEquals("未配置更新", GithubReleaseUpdater.formatFailureMessage(notConfigured))
    }

    @Test
    fun webFallbackRejectsCrossHostAndHttpsDowngradeRedirects() = runBlocking {
        var evilHits = 0
        val crossHostHttp = mockHttpResponse { req ->
            when (req.url.toString()) {
                "https://api.example.test/releases/latest" -> throw IOException("timeout")
                "https://github.example.test/CineArkApp/CineArk/releases/latest" ->
                    redirectResponse(req, 302, "https://evil.example.test/CineArkApp/CineArk/releases/tag/v9.9.9")
                else -> {
                    evilHits += 1
                    jsonResponse(req, 200, "${"a".repeat(64)}  CineArk-v9.9.9-mobile-aarch64.apk")
                }
            }
        }
        val crossHostResult = GithubReleaseUpdater.checkLatestRelease(
            http = crossHostHttp,
            supportedAbis = listOf("arm64-v8a"),
            apiUrl = "https://api.example.test/releases/latest",
            flavorTag = "mobile",
            webLatestUrl = "https://github.example.test/CineArkApp/CineArk/releases/latest",
        ) as GithubReleaseUpdater.CheckResult.Failure
        assertEquals(GithubReleaseUpdater.FailureReason.INVALID_RESPONSE, crossHostResult.reason)
        assertEquals(0, evilHits)

        var httpDowngradeHits = 0
        val downgradeHttp = mockHttpResponse { req ->
            when (req.url.toString()) {
                "https://api.example.test/releases/latest" -> throw IOException("timeout")
                "https://github.example.test/CineArkApp/CineArk/releases/latest" ->
                    redirectResponse(req, 302, "http://github.example.test/CineArkApp/CineArk/releases/tag/v9.9.9")
                else -> {
                    httpDowngradeHits += 1
                    jsonResponse(req, 200, "${"b".repeat(64)}  CineArk-v9.9.9-mobile-aarch64.apk")
                }
            }
        }
        val downgradeResult = GithubReleaseUpdater.checkLatestRelease(
            http = downgradeHttp,
            supportedAbis = listOf("arm64-v8a"),
            apiUrl = "https://api.example.test/releases/latest",
            flavorTag = "mobile",
            webLatestUrl = "https://github.example.test/CineArkApp/CineArk/releases/latest",
        ) as GithubReleaseUpdater.CheckResult.Failure
        assertEquals(GithubReleaseUpdater.FailureReason.INVALID_RESPONSE, downgradeResult.reason)
        assertEquals(0, httpDowngradeHits)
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
}
