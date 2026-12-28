package app.cineark.tv.feature.update

import app.cineark.tv.feature.update.GithubReleaseUpdater.CheckResult
import app.cineark.tv.feature.update.GithubReleaseUpdater.FailureReason
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class DeviceUpdateFeedTest {
    private val arm64 = "arm64-v8a"
    private val arm32 = "armeabi-v7a"

    private fun manifest(channel: String): String {
        val id = if (channel == "tv") "tv" else "app"
        val assets = listOf(arm64, arm32).joinToString { abi ->
            val suffix = if (channel == "tv") abi else if (abi == arm64) "aarch64" else "armv7"
            val file = "CineArk-v1.2.3-$channel-$suffix.apk"
            val url = "https://github.com/CineArkApp/CineArk/releases/download/$channel-v1.2.3/$file"
            """"$abi":{"file":"$file","url":"$url","size":1234,"sha256":"${"b".repeat(64)}"}"""
        }
        return """{"schemaVersion":1,"channel":"$channel","packageName":"app.cineark.$id",
            "versionName":"1.2.3","versionCode":21,"tag":"$channel-v1.2.3","assets":{$assets}}"""
    }

    private fun client(handler: (Request) -> Pair<Int, String>) = OkHttpClient.Builder()
        .addInterceptor { chain ->
            val req = chain.request()
            val (code, text) = handler(req)
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(code).message("test")
                .body(text.toResponseBody("application/json".toMediaType())).build()
        }.build()

    @Test fun bothChannelsRequireExactIdentityAndRespectDeviceAbiOrder() {
        for (channel in listOf("tv", "mobile")) {
            val doc = manifest(channel)
            val result = DeviceUpdateFeed.parse(doc, channel, listOf("x86", arm32, arm64)) as CheckResult.Success
            assertEquals(21L, result.release.versionCode)
            assertTrue(result.release.assetName.endsWith(if (channel == "tv") "$arm32.apk" else "armv7.apk"))
            val other = if (channel == "tv") "mobile" else "tv"
            assertTrue(DeviceUpdateFeed.parse(doc, other, listOf(arm64)) is CheckResult.Failure)
            assertEquals(CheckResult.Failure(FailureReason.NO_COMPATIBLE_ASSET),
                DeviceUpdateFeed.parse(doc, channel, listOf("x86")))
        }
    }

    @Test fun wrongIdentityPrereleaseSizeAndHashAreRejected() {
        val raw = manifest("tv")
        for (bad in listOf(raw.replace("app.cineark.tv", "app.cineark.app"),
            raw.replace("1.2.3", "1.2.3-beta"), raw.replace("github.com", "invalid.test"),
            raw.replace("1234", "0"), raw.replace("b".repeat(64), "bad"), raw.replace(":21", ":0"),
            raw.replace("tv-v1.2.3", "mobile-v1.2.3"), "{}")) {
            assertTrue(DeviceUpdateFeed.parse(bad, "tv", listOf(arm64)) is CheckResult.Failure)
        }
    }

    @Test fun mismatchedPrimaryDoesNotFallBack() = runBlocking {
        val calls = mutableListOf<String>()
        val client = client { req -> calls += req.url.toString(); 200 to manifest("tv") }
        val result = GithubReleaseUpdater.checkLatestRelease(client, listOf(arm64), flavorTag = "mobile")
        assertTrue(result is CheckResult.Failure)
        assertTrue(calls.single().endsWith("/updates-mobile/updates/mobile.json"))
    }

    @Test fun outageSkipsAnotherPlatformsReleasesAndPaginates() = runBlocking {
        val paths = mutableListOf<String>()
        val client = client { req ->
            paths += req.url.encodedPath
            fun item(name: String) = """{"tag_name":"$name","draft":false,"prerelease":false}"""
            when {
                req.url.host == "raw.githubusercontent.com" -> 503 to ""
                req.url.queryParameter("page") == "1" -> 200 to List(100) { item("tv-v3.0.0") }.joinToString(",", "[", "]")
                req.url.queryParameter("page") == "2" -> 200 to "[${item("mobile-v1.2.3")}]"
                req.url.encodedPath.endsWith("/mobile-v1.2.3/mobile.json") -> 200 to manifest("mobile")
                else -> 404 to ""
            }
        }
        val result = DeviceUpdateFeed.check(client, "mobile", listOf(arm64)) as CheckResult.Success
        assertEquals("mobile-v1.2.3", result.release.tag)
        assertEquals(4, paths.size)
        assertFalse(paths.any { it.contains("/latest") || it.contains("/tv-v") })
    }

    @Test fun rateLimitIsNotReportedAsIncompatibleDevice() = runBlocking {
        val result = DeviceUpdateFeed.check(client { 429 to "" }, "tv", listOf(arm64))
        assertEquals(CheckResult.Failure(FailureReason.RATE_LIMITED), result)
    }

    @Test fun incompletePaginationAndOtherPlatformOnlyFallbackReturnFailureNotUpToDate() = runBlocking {
        fun item(name: String, draft: Boolean = false, prerelease: Boolean = false) =
            """{"tag_name":"$name","draft":$draft,"prerelease":$prerelease}"""
        // Incomplete pagination (20 full pages of other-client releases): must fail, never succeed.
        var pagesFetched = 0
        val paginatedClient = client { req ->
            when {
                req.url.host == "raw.githubusercontent.com" -> 503 to ""
                else -> {
                    pagesFetched++
                    200 to List(100) { item("tv-v9.9.9") }.joinToString(",", "[", "]")
                }
            }
        }
        assertEquals(
            CheckResult.Failure(FailureReason.HTTP_ERROR),
            DeviceUpdateFeed.check(paginatedClient, "mobile", listOf(arm64)),
        )
        assertEquals(20, pagesFetched)

        // Single partial page containing only opposite-client releases or prereleases: must fail (not NO_COMPATIBLE_ASSET).
        val onlyOtherClient = client { req ->
            if (req.url.host == "raw.githubusercontent.com") 503 to ""
            else 200 to "[${item("tv-v2.0.0")},${item("mobile-v1.3.0-beta.1", prerelease = true)},${item("mobile-v1.3.0", draft = true)}]"
        }
        assertEquals(
            CheckResult.Failure(FailureReason.HTTP_ERROR),
            DeviceUpdateFeed.check(onlyOtherClient, "mobile", listOf(arm64)),
        )
    }

    @Test fun fallbackPicksHighestSemVerStableTagOnPage() = runBlocking {
        val manifestV2 = manifest("tv").replace("1.2.3", "1.2.4").replace(":21", ":22")
        val client = client { req ->
            when {
                req.url.host == "raw.githubusercontent.com" -> 503 to ""
                req.url.queryParameter("page") == "1" -> 200 to """[
                    {"tag_name":"tv-v1.2.3","draft":false,"prerelease":false},
                    {"tag_name":"tv-v1.2.5-rc.1","draft":false,"prerelease":true},
                    {"tag_name":"tv-v1.2.4","draft":false,"prerelease":false}
                ]"""
                req.url.encodedPath.endsWith("/tv-v1.2.4/tv.json") -> 200 to manifestV2
                else -> 404 to ""
            }
        }
        val res = DeviceUpdateFeed.check(client, "tv", listOf(arm64)) as CheckResult.Success
        assertEquals("tv-v1.2.4", res.release.tag)
        assertEquals(22L, res.release.versionCode)
    }

    @Test fun updateCoordinatorRejectsInvalidMetadataTruncatedOversizedAndWrongHash() = runBlocking {
        val root = java.nio.file.Files.createTempDirectory("update_verify").toFile()
        val app = object : android.app.Application() { override fun getCacheDir() = root }
        var networkCalls = 0
        val payload = "simulated-apk-content".toByteArray()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            networkCalls++
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(payload.toResponseBody("application/octet-stream".toMediaType()))
                .build()
        }.build()
        try {
            // Invalid metadata rejected BEFORE any network request
            for (bad in listOf(
                GithubReleaseUpdater.Release("tv-v1.2.3", "https://github.com/a.apk", "", 100, sha256 = "short"),
                GithubReleaseUpdater.Release("tv-v1.2.3", "http://github.com/a.apk", "", 100, sha256 = "a".repeat(64)),
                GithubReleaseUpdater.Release("tv-v1.2.3", "https://github.com/a.apk", "", 0, sha256 = "a".repeat(64)),
            )) {
                assertTrue(runCatching { UpdateCoordinator.downloadAndInstall(app, bad, http) }.isFailure)
            }
            assertEquals("Metadata flaws must never trigger download", 0, networkCalls)

            // Truncated stream (size > actual), oversized stream (size < actual), wrong SHA-256 -> rejected & temp deleted
            val wrongSha = "0".repeat(64)
            for (badStream in listOf(
                GithubReleaseUpdater.Release("tv-v1.2.3", "https://github.com/a.apk", "", payload.size + 10L, sha256 = wrongSha),
                GithubReleaseUpdater.Release("tv-v1.2.3", "https://github.com/a.apk", "", payload.size - 5L, sha256 = wrongSha),
                GithubReleaseUpdater.Release("tv-v1.2.3", "https://github.com/a.apk", "", payload.size.toLong(), sha256 = wrongSha),
            )) {
                assertTrue(runCatching { UpdateCoordinator.downloadAndInstall(app, badStream, http) }.isFailure)
                assertTrue(java.io.File(root, "update").listFiles().orEmpty().isEmpty())
            }
        } finally {
            root.deleteRecursively()
        }
    }
}
