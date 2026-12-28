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

    @Test fun validManifestFromDowngradedResponseIsRejectedOnBothEndpoints() = runBlocking {
        val hosts = mutableListOf<String>()
        val http = OkHttpClient.Builder().followSslRedirects(true).addInterceptor { chain ->
            val req = chain.request()
            hosts.add(req.url.host)
            val insecure = req.newBuilder().url(req.url.newBuilder().scheme("http").build()).build()
            Response.Builder().request(insecure).protocol(Protocol.HTTP_1_1).code(200).message("test")
                .body(manifest("tv").toResponseBody("application/json".toMediaType())).build()
        }.build()
        assertEquals(CheckResult.Failure(FailureReason.INVALID_RESPONSE),
            DeviceUpdateFeed.check(http, "tv", listOf(arm64)))
        assertEquals(listOf("raw.githubusercontent.com", "api.github.com"), hosts)
    }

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

    @Test fun outageReadsOnlyTheCommittedChannelEvenWithMoreThanOnePageOfReleases() = runBlocking {
        for (channel in listOf("tv", "mobile")) {
            val calls = mutableListOf<String>()
            val http = client { req ->
                calls += req.url.toString()
                when (req.url.host) {
                    "raw.githubusercontent.com" -> 503 to ""
                    else -> {
                        assertEquals("application/vnd.github.raw+json", req.header("Accept"))
                        assertEquals("/repos/CineArkApp/CineArk/contents/updates/$channel.json", req.url.encodedPath)
                        assertEquals("updates-$channel", req.url.queryParameter("ref"))
                        200 to manifest(channel).replace("1.2.3", "1.2.4").replace(":21", ":22")
                    }
                }
            }
            val result = DeviceUpdateFeed.check(http, channel, listOf(arm64)) as CheckResult.Success
            assertEquals(22L, result.release.versionCode)
            assertEquals(2, calls.size)
            assertFalse(calls.any { "/releases" in it || "/latest" in it })
        }
    }

    @Test fun interruptedPublicationAndRollbackCannotBeOverriddenByAVisibleRelease() = runBlocking {
        // Tag 1.2.4 is visible, but the channel still points to (or was reverted to) 1.2.3.
        for (outage in listOf(false, true)) {
            val http = client { req ->
                when {
                    req.url.host == "raw.githubusercontent.com" && outage -> 503 to ""
                    "/releases" in req.url.encodedPath -> error("uncommitted release queried")
                    else -> 200 to manifest("mobile")
                }
            }
            val result = DeviceUpdateFeed.check(http, "mobile", listOf(arm32)) as CheckResult.Success
            assertEquals("mobile-v1.2.3", result.release.tag)
        }
    }

    @Test fun failedOrInvalidMirrorIsNeverReportedAsUpToDate() = runBlocking {
        for ((status, body, reason) in listOf(
            Triple(429, "", FailureReason.RATE_LIMITED),
            Triple(403, "", FailureReason.RATE_LIMITED),
            Triple(404, "", FailureReason.HTTP_ERROR),
            Triple(200, "[]", FailureReason.INVALID_RESPONSE),
            Triple(200, manifest("mobile"), FailureReason.INVALID_RESPONSE),
            Triple(200, manifest("tv").replaceFirst("{", """{"paused":true,"""), FailureReason.INVALID_RESPONSE),
        )) {
            var calls = 0
            val http = client { if (++calls == 1) 503 to "" else status to body }
            assertEquals(CheckResult.Failure(reason), DeviceUpdateFeed.check(http, "tv", listOf(arm64)))
            assertEquals(2, calls)
        }
    }

    @Test fun onlyNewerSameClientAndSameSignerCanReachInstaller() {
        for ((channel, pkg) in listOf("tv" to "app.cineark.tv", "mobile" to "app.cineark.app")) {
            val release = (DeviceUpdateFeed.parse(manifest(channel), channel, listOf(arm64)) as CheckResult.Success).release
            fun verify(
                installed: Long = 20, archive: Long = 21, name: String? = "1.2.3", id: String = pkg,
                old: Set<String> = setOf("first"), new: Set<String> = old, target: String = channel,
            ) = UpdateCoordinator.verifyIdentity(release, pkg, installed, old, id, archive, name, new, target)

            verify()
            verify(installed = 12)
            for (invalid in listOf<() -> Unit>(
                { verify(installed = 21) }, { verify(installed = 22) }, { verify(archive = 22) },
                { verify(name = "1.2.4") }, { verify(name = null) }, { verify(id = "$pkg.debug") },
                { verify(new = setOf("other")) }, { verify(new = setOf("first", "other")) },
                { verify(old = emptySet()) }, { verify(new = emptySet()) },
                { verify(target = if (channel == "tv") "mobile" else "tv") },
            )) {
                assertTrue(runCatching(invalid).exceptionOrNull() is IllegalArgumentException)
            }
        }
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
