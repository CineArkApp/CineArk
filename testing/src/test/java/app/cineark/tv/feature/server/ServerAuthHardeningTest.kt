package app.cineark.tv.feature.server

import app.cineark.tv.BuildConfig
import app.cineark.tv.core.clientPlatform
import app.cineark.tv.core.auth.DeviceIdentityStore
import app.cineark.tv.core.auth.store.db.ServerAccount
import app.cineark.tv.core.auth.store.db.ServerAccountDao
import app.cineark.tv.core.auth.store.db.ServerProfileUpdate
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.feature.server.emby.EmbyClient
import app.cineark.tv.feature.server.jellyfin.JellyfinClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.cert.CertificateException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLHandshakeException

class ServerAuthHardeningTest {

    private class InMemoryServerDao : ServerAccountDao {
        val rows = mutableListOf<ServerAccount>()
        private var nextId = 1L

        override suspend fun all(): List<ServerAccount> = rows.sortedByDescending { it.lastUsed }
        override suspend fun byServerId(serverId: String): ServerAccount? = rows.firstOrNull { it.serverId == serverId }
        override suspend fun active(): ServerAccount? = rows.maxByOrNull { it.lastUsed }
        override suspend fun upsert(account: ServerAccount): Long {
            val idx = rows.indexOfFirst {
                (account.id != 0L && it.id == account.id) || it.serverId == account.serverId
            }
            val saved = if (idx >= 0) {
                account.copy(id = rows[idx].id).also { rows[idx] = it }
            } else {
                account.copy(id = nextId++).also { rows += it }
            }
            return saved.id
        }

        override suspend fun updateProfileFields(profile: ServerProfileUpdate): Int = 0
        override suspend fun delete(id: Long) { rows.removeAll { it.id == id } }
        override suspend fun deleteByServerId(serverId: String) { rows.removeAll { it.serverId == serverId } }
        override suspend fun touch(id: Long, ts: Long) {
            val idx = rows.indexOfFirst { it.id == id }
            if (idx >= 0) rows[idx] = rows[idx].copy(lastUsed = ts)
        }
    }

    private fun fakeHttp(handler: (Request) -> Response): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor { chain -> handler(chain.request()) }
            .build()

    private fun jsonResponse(
        req: Request,
        code: Int = 200,
        body: String = "{}",
        headers: Map<String, String> = emptyMap(),
    ): Response = Response.Builder()
        .request(req)
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message("HTTP $code")
        .apply { headers.forEach { (k, v) -> header(k, v) } }
        .body(body.toResponseBody("application/json".toMediaType()))
        .build()

    private fun textResponse(
        req: Request,
        code: Int,
        body: String,
        contentType: String = "text/html",
        headers: Map<String, String> = emptyMap(),
    ): Response = Response.Builder()
        .request(req)
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message("HTTP $code")
        .apply { headers.forEach { (k, v) -> header(k, v) } }
        .body(body.toResponseBody(contentType.toMediaType()))
        .build()

    private fun readBodyText(req: Request): String {
        val body = req.body ?: return ""
        val buf = Buffer()
        body.writeTo(buf)
        return buf.readUtf8()
    }

    @Test
    fun deviceIdentityGeneratesUniqueFlavorPrefixedUuidIds() {
        val first = DeviceIdentityStore.generateNewDeviceId()
        val second = DeviceIdentityStore.generateNewDeviceId()
        assertNotEquals(first, second)
        assertNotEquals(BuildConfig.EMBY_DEVICE_ID, first)
        assertTrue(first.startsWith("cineark-${clientPlatform.flavorTag}-"))
        assertTrue(MediaBrowserApiClient.isSafeHeaderValue(first))
    }

    @Test
    fun normalizeBaseUrlStripsWebAndTrailingEmbyWhilePreservingReverseProxySubpaths() {
        assertEquals(
            "https://emby.example.com",
            ServerRepository.normalizeBaseUrl("https://emby.example.com/emby/"),
        )
        assertEquals(
            "https://emby.example.com",
            ServerRepository.normalizeBaseUrl("HTTPS://emby.example.com/emby/web/index.html#!/home"),
        )
        assertEquals(
            "https://emby.example.com/sub",
            ServerRepository.normalizeBaseUrl("https://emby.example.com/sub/emby"),
        )
        assertEquals(
            "https://jf.example.com/jellyfin",
            ServerRepository.normalizeBaseUrl("https://jf.example.com/jellyfin/web/index.html?foo=1"),
        )
        assertTrue(MediaBrowserApiClient.hasExplicitEmbySuffix("https://emby.example.com/emby"))
        assertTrue(MediaBrowserApiClient.hasExplicitEmbySuffix("https://emby.example.com/emby/web/index.html#!/login"))
        assertFalse(MediaBrowserApiClient.hasExplicitEmbySuffix("https://jf.example.com/jellyfin"))
    }

    @Test
    fun embyAndJellyfinEmitCompleteStandardXEmbyHeadersAndUniqueDeviceId() = runBlocking {
        val uniqueDeviceId = "cineark-${clientPlatform.flavorTag}-11111111-2222-3333-4444-555555555555"
        var embyReq: Request? = null
        val embyClient = EmbyClient(
            server = MediaServer("e1", "Emby", "https://emby.example.com/emby", ServerType.EMBY),
            http = fakeHttp { req ->
                embyReq = req
                jsonResponse(req, 200, """{"AccessToken":"tok-e","User":{"Id":"u-e"}}""")
            },
            deviceId = uniqueDeviceId,
        )
        embyClient.authenticate("alice", "pw")

        val eReq = requireNotNull(embyReq)
        assertEquals("https://emby.example.com/emby/Users/AuthenticateByName", eReq.url.toString())
        assertNull("Emby 不应发送标准 Authorization 头以免与反代网关 Basic/Bearer 冲突", eReq.header("Authorization"))
        assertTrue(eReq.header("X-Emby-Authorization").orEmpty().contains("""DeviceId="$uniqueDeviceId""""))
        assertEquals("CineArk", eReq.header("X-Emby-Client"))
        assertEquals(BuildConfig.EMBY_DEVICE_NAME, eReq.header("X-Emby-Device-Name"))
        assertEquals(uniqueDeviceId, eReq.header("X-Emby-Device-Id"))
        assertEquals(BuildConfig.VERSION_NAME, eReq.header("X-Emby-Client-Version"))
        assertEquals("application/json", eReq.header("Accept"))
        assertEquals("CineArk/${BuildConfig.VERSION_NAME}", eReq.header("User-Agent"))

        var jfReq: Request? = null
        val jfClient = JellyfinClient(
            server = MediaServer("j1", "JF", "https://jf.example.com/web/index.html", ServerType.JELLYFIN),
            http = fakeHttp { req ->
                jfReq = req
                jsonResponse(req, 200, """{"AccessToken":"tok-j","ServerId":"s-j","User":{"Id":"u-j"}}""")
            },
            deviceId = uniqueDeviceId,
        )
        jfClient.authenticate("alice", "pw")

        val jReq = requireNotNull(jfReq)
        assertEquals("https://jf.example.com/Users/AuthenticateByName", jReq.url.toString())
        assertTrue(jReq.header("Authorization").orEmpty().contains("""DeviceId="$uniqueDeviceId""""))
        assertEquals(jReq.header("Authorization"), jReq.header("X-Emby-Authorization"))
        assertEquals("CineArk", jReq.header("X-Emby-Client"))
        assertEquals(BuildConfig.EMBY_DEVICE_NAME, jReq.header("X-Emby-Device-Name"))
        assertEquals(uniqueDeviceId, jReq.header("X-Emby-Device-Id"))
        assertEquals(BuildConfig.VERSION_NAME, jReq.header("X-Emby-Client-Version"))
        assertEquals("application/json", jReq.header("Accept"))
        assertEquals("CineArk/${BuildConfig.VERSION_NAME}", jReq.header("User-Agent"))
    }

    @Test
    fun blockedPublicInfoFallsBackBidirectionallyToEmbyAndHonorsExplicitEmbySuffixHint() = runBlocking {
        val dao = InMemoryServerDao()
        val seenPaths = mutableListOf<String>()
        val http = fakeHttp { req ->
            seenPaths += "${req.method} ${req.url.encodedPath}"
            when (req.url.encodedPath) {
                "/System/Info/Public", "/emby/System/Info/Public" ->
                    textResponse(req, 403, "Public info disabled", contentType = "text/plain")
                "/Users/AuthenticateByName" ->
                    textResponse(req, 403, "Only /emby allowed", contentType = "text/plain")
                "/emby/Users/AuthenticateByName" ->
                    jsonResponse(req, 200, """{"AccessToken":"emby-tok","User":{"Id":"u-1"}}""")
                else -> textResponse(req, 404, "not found")
            }
        }
        val repo = ServerRepository(dao = dao, http = http, deviceIdProvider = { "cineark-test-uuid" })

        // 1. 地址显式带 /emby 时，即使公共探测被 403 屏蔽，也优先按 Emby 识别并清理重复 /emby 后缀。
        val hintedProbe = repo.resolveServerEndpoint("https://proxy.example.com/emby", ServerType.JELLYFIN)
        assertEquals(ServerType.EMBY, hintedProbe.type)
        assertEquals("https://proxy.example.com", hintedProbe.resolvedBaseUrl)
        assertFalse(hintedProbe.definitive)

        // 2. 地址无 /emby 提示且公共探测被 403 屏蔽时，自动登录兜底从 Jellyfin 切换到 Emby 并落库为 EMBY。
        seenPaths.clear()
        val unhintedProbe = repo.resolveServerEndpoint("https://proxy.example.com", ServerType.JELLYFIN)
        assertEquals(ServerType.JELLYFIN, unhintedProbe.type)
        assertFalse(unhintedProbe.definitive)

        val logged = repo.login(
            server = MediaServer("srv-auto", "Proxy", unhintedProbe.resolvedBaseUrl, unhintedProbe.type),
            username = "alice",
            password = "pw",
            allowTypeFallback = !unhintedProbe.definitive,
        )
        assertEquals(ServerType.EMBY, logged.type)
        assertEquals(ServerType.EMBY, dao.byServerId(logged.id)?.type)
        assertEquals("emby-tok", logged.accessToken)
        assertTrue(seenPaths.contains("POST /Users/AuthenticateByName"))
        assertTrue(seenPaths.contains("POST /emby/Users/AuthenticateByName"))
    }

    @Test
    fun embyLoginFollows301CrossHostRedirectKeepingPostBodyAuthHeadersAndPersistsResolvedBaseUrl() = runBlocking {
        val dao = InMemoryServerDao()
        val uniqueDeviceId = "cineark-tv-redirect-uuid"
        val seenRequests = mutableListOf<Triple<String, String, String>>()
        var redirectedAuth: String? = null
        var redirectedDeviceIdHeader: String? = null

        val http = fakeHttp { req ->
            seenRequests += Triple(req.method, req.url.toString(), readBodyText(req))
            when (req.url.toString()) {
                "http://entry.example.com/emby/Users/AuthenticateByName" ->
                    textResponse(
                        req = req,
                        code = 301,
                        body = "",
                        headers = mapOf("Location" to "https://node1.example.com:8443/sub/emby/Users/AuthenticateByName"),
                    )
                "https://node1.example.com:8443/sub/emby/Users/AuthenticateByName" -> {
                    redirectedAuth = req.header("X-Emby-Authorization")
                    redirectedDeviceIdHeader = req.header("X-Emby-Device-Id")
                    jsonResponse(req, 200, """{"AccessToken":"emby-tok-9","User":{"Id":"u-emby-9"}}""")
                }
                else -> textResponse(req, 404, "not found")
            }
        }

        val repo = ServerRepository(
            dao = dao,
            http = http,
            deviceIdProvider = { uniqueDeviceId },
        )
        val logged = repo.login(
            MediaServer("srv-1", "Entry", "http://entry.example.com", ServerType.EMBY),
            "alice",
            "p@ss",
        )

        assertEquals(2, seenRequests.size)
        assertEquals("POST", seenRequests[1].first)
        assertTrue("重定向后必须保留登录 JSON 体", seenRequests[1].third.contains("\"Username\":\"alice\""))
        assertTrue("重定向后必须保留密码字段", seenRequests[1].third.contains("\"Pw\":\"p@ss\""))
        assertEquals(uniqueDeviceId, redirectedDeviceIdHeader)
        assertTrue("重定向后必须保留设备鉴权头", redirectedAuth.orEmpty().contains("""DeviceId="$uniqueDeviceId""""))
        assertEquals("https://node1.example.com:8443/sub", logged.baseUrl)
        assertEquals("https://node1.example.com:8443/sub", dao.byServerId(logged.id)?.baseUrl)
        assertEquals("https://node1.example.com:8443/sub", dao.byServerId(logged.id)?.defaultBaseUrl)
    }

    @Test
    fun resolveServerEndpointKeepsHttpsForSchemelessPublicDomainWithoutSilentDowngradeAndHintsExplicitHttp() = runBlocking {
        val requestedUrls = mutableListOf<String>()
        val http = fakeHttp { req ->
            requestedUrls += req.url.toString()
            if (req.url.scheme == "https") {
                throw IOException("Connection refused on 443")
            }
            jsonResponse(req, 200, """{"ServerName":"MyMedia","ProductName":"Emby Server"}""")
        }
        val repo = ServerRepository(dao = InMemoryServerDao(), http = http)

        val probe = repo.resolveServerEndpoint("emby.example.com", ServerType.JELLYFIN)
        assertEquals("https://emby.example.com", probe.resolvedBaseUrl)
        assertFalse(probe.definitive)
        assertEquals(
            "裸公网域名不得静默回退探测明文 HTTP",
            listOf("https://emby.example.com/System/Info/Public"),
            requestedUrls,
        )

        val loginErr = runCatching {
            repo.login(
                server = MediaServer("srv-pub", "Pub", probe.resolvedBaseUrl, probe.type),
                username = "alice",
                password = "secret",
                allowTypeFallback = true,
                rawInputUrl = "emby.example.com",
            )
        }.exceptionOrNull()
        assertTrue(
            "应提示用户显式填写 http:// 而非静默明文发送密码，实际: $loginErr",
            loginErr is IllegalStateException && loginErr.message.orEmpty().contains("显式填写 http://"),
        )
        assertTrue("全程不得发出任何 http:// 请求", requestedUrls.none { it.startsWith("http://") })

        // 显式填写 http:// 时零阻断直接放行
        val explicitHttpProbe = repo.resolveServerEndpoint("http://emby.example.com", ServerType.JELLYFIN)
        assertEquals(ServerType.EMBY, explicitHttpProbe.type)
        assertEquals("http://emby.example.com", explicitHttpProbe.resolvedBaseUrl)
        assertTrue(explicitHttpProbe.definitive)

        assertFalse(ServerRepository.shouldPreferHttps("192.168.1.100:8096"))
        assertFalse(ServerRepository.shouldPreferHttps("localhost"))
        assertTrue(ServerRepository.shouldPreferHttps("emby.example.com"))
        assertTrue(ServerRepository.shouldPreferHttps("192.168.1.100:8920"))
    }

    @Test
    fun loginSurfacesClearErrorOnTlsCertificateFailureAndBlocksUntrustedCrossDomainPostRedirect() = runBlocking {
        val certHttp = fakeHttp {
            throw SSLHandshakeException("Chain validation failed").apply {
                initCause(CertificateException("Untrusted self-signed certificate"))
            }
        }
        val certRepo = ServerRepository(dao = InMemoryServerDao(), http = certHttp)
        val certErr = runCatching {
            certRepo.login(
                server = MediaServer("srv-cert", "Cert", "https://emby.example.com", ServerType.EMBY),
                username = "alice",
                password = "pw",
                rawInputUrl = "emby.example.com",
            )
        }.exceptionOrNull()
        assertTrue(
            "真 TLS 证书异常必须明确报证书校验失败而非引导降级 HTTP，实际: $certErr",
            certErr is IllegalStateException && certErr.message.orEmpty().contains("证书校验失败"),
        )

        val seenUrls = mutableListOf<String>()
        val phishingHttp = fakeHttp { req ->
            seenUrls += req.url.toString()
            textResponse(
                req = req,
                code = 307,
                body = "",
                headers = mapOf("Location" to "https://evil.attacker.org/emby/Users/AuthenticateByName"),
            )
        }
        val phishingRepo = ServerRepository(dao = InMemoryServerDao(), http = phishingHttp)
        val phishingErr = runCatching {
            phishingRepo.login(
                server = MediaServer("srv-phish", "Phish", "https://entry.example.com", ServerType.EMBY),
                username = "alice",
                password = "pw",
            )
        }.exceptionOrNull()
        assertTrue(
            "跨无关主域名重定向应立即阻断密码发送，实际: $phishingErr",
            phishingErr is IllegalStateException && phishingErr.message.orEmpty().contains("不受信任的外部域名"),
        )
        assertEquals(listOf("https://entry.example.com/emby/Users/AuthenticateByName"), seenUrls)
    }

    @Test
    fun jellyfinAndEmbyAuthFailuresExposeGatewayCluesAndCleanBodySnippet() = runBlocking {
        val jfHttp = fakeHttp { req ->
            textResponse(
                req = req,
                code = 403,
                body = "<!DOCTYPE html><html><head><title>Access denied | Cloudflare</title></head><body>Blocked by WAF</body></html>",
                headers = mapOf("Server" to "cloudflare", "CF-Ray" to "8f123456-SIN"),
            )
        }
        val jf = JellyfinClient(
            MediaServer("s1", "JF", "https://jf.example.com", ServerType.JELLYFIN),
            jfHttp,
        )
        val jfErr = runCatching { jf.authenticate("alice", "pw") }.exceptionOrNull()?.message.orEmpty()
        assertTrue("应包含 403 与 Cloudflare 提示: $jfErr", jfErr.contains("403") && jfErr.contains("[Cloudflare]"))
        assertTrue("应清洗 HTML 保留摘要: $jfErr", jfErr.contains("Access denied") && !jfErr.contains("<html"))

        val embyHttp = fakeHttp { req ->
            textResponse(
                req = req,
                code = 403,
                body = "Forbidden by reverse proxy",
                contentType = "text/plain",
                headers = mapOf("Server" to "openresty/1.25.3"),
            )
        }
        val emby = EmbyClient(
            MediaServer("s2", "Emby", "https://emby.example.com", ServerType.EMBY),
            embyHttp,
        )
        val embyErr = runCatching { emby.authenticate("alice", "pw") }.exceptionOrNull()?.message.orEmpty()
        assertTrue("应包含 Server 网关线索: $embyErr", embyErr.contains("403") && embyErr.contains("[Server: openresty/1.25.3]"))
        assertTrue("应包含响应体文本: $embyErr", embyErr.contains("Forbidden by reverse proxy"))
    }

    @Test
    fun resolveServerEndpointRejectsHtml200OnEmbyPublicInfoAndKeepsTypeFallback() = runBlocking {
        val dao = InMemoryServerDao()
        val http = fakeHttp { req ->
            when (req.url.encodedPath) {
                "/System/Info/Public" -> textResponse(req, 403, "Forbidden", contentType = "text/plain")
                "/emby/System/Info/Public" -> textResponse(req, 200, "<html><body>SPA</body></html>", contentType = "text/html")
                "/Users/AuthenticateByName" -> textResponse(req, 403, "Only /emby allowed", contentType = "text/plain")
                "/emby/Users/AuthenticateByName" ->
                    jsonResponse(req, 200, """{"AccessToken":"tok-html-fallback","User":{"Id":"u-html"}}""")
                else -> textResponse(req, 404, "not found")
            }
        }
        val repo = ServerRepository(dao = dao, http = http, deviceIdProvider = { "cineark-test-html" })
        val probe = repo.resolveServerEndpoint("https://waf.example.com", ServerType.JELLYFIN)
        assertFalse("200 HTML 不得误判为确定 Emby", probe.definitive)
        assertEquals(ServerType.JELLYFIN, probe.type)

        val logged = repo.login(
            server = MediaServer("srv-html", "WAF", probe.resolvedBaseUrl, probe.type),
            username = "alice",
            password = "pw",
            allowTypeFallback = !probe.definitive,
        )
        assertEquals(ServerType.EMBY, logged.type)
        assertEquals("tok-html-fallback", logged.accessToken)
    }

    @Test
    fun authPostBlocksHttpsToHttpDowngradeRedirect() = runBlocking {
        val requestedUrls = mutableListOf<String>()
        val http = fakeHttp { req ->
            requestedUrls += req.url.toString()
            textResponse(
                req = req,
                code = 301,
                body = "",
                headers = mapOf("Location" to "http://insecure.example.com/emby/Users/AuthenticateByName"),
            )
        }
        val repo = ServerRepository(dao = InMemoryServerDao(), http = http, deviceIdProvider = { "cineark-test-downgrade" })
        val err = runCatching {
            repo.login(MediaServer("srv-sec", "Sec", "https://entry.example.com", ServerType.EMBY), "alice", "pw")
        }.exceptionOrNull()
        assertTrue("应抛出包含 301 的 IllegalStateException，实际: $err", err is IllegalStateException && err.message.orEmpty().contains("301"))
        assertEquals("不得向降级后的 HTTP 地址发第二次请求", listOf("https://entry.example.com/emby/Users/AuthenticateByName"), requestedUrls)
    }

    @Test
    fun loginTypeFallbackRethrowsCancellationException() = runBlocking {
        val enteredFallback = CountDownLatch(1)
        val releaseFallback = CountDownLatch(1)
        val http = fakeHttp { req ->
            when (req.url.encodedPath) {
                "/Users/AuthenticateByName" -> textResponse(req, 403, "Use /emby", contentType = "text/plain")
                "/emby/Users/AuthenticateByName" -> {
                    enteredFallback.countDown()
                    releaseFallback.await(3, TimeUnit.SECONDS)
                    throw IOException("canceled")
                }
                else -> textResponse(req, 404, "not found")
            }
        }
        val repo = ServerRepository(dao = InMemoryServerDao(), http = http, deviceIdProvider = { "cineark-test-cancel" })
        var caught: Throwable? = null
        try {
            val job = launch(Dispatchers.IO) {
                try {
                    repo.login(
                        server = MediaServer("srv-cancel", "Cancel", "https://cancel.example.com", ServerType.JELLYFIN),
                        username = "alice",
                        password = "pw",
                        allowTypeFallback = true,
                    )
                } catch (t: Throwable) {
                    caught = t
                    if (t is CancellationException) throw t
                }
            }
            assertTrue("应进入备选协议认证分支", enteredFallback.await(3, TimeUnit.SECONDS))
            job.cancel()
            job.join()
            assertTrue("任务应已取消", job.isCancelled)
            assertTrue("CancellationException 不得被吞并改抛 primaryError，实际: $caught", caught is CancellationException)
        } finally {
            releaseFallback.countDown()
        }
    }

    @Test
    fun probeBaseUrlCandidatesTriesHttpsOnlyForPublicTlsPortWhileKeepingLanFallbackAnd8096Direct() {
        assertEquals(
            listOf("https://emby.example.com:8443"),
            ServerRepository.probeBaseUrlCandidates("emby.example.com:8443"),
        )
        assertEquals(
            listOf("https://192.168.1.100:8443", "http://192.168.1.100:8443"),
            ServerRepository.probeBaseUrlCandidates("192.168.1.100:8443"),
        )
        assertEquals(
            listOf("https://100.64.1.2:8443", "http://100.64.1.2:8443"),
            ServerRepository.probeBaseUrlCandidates("100.64.1.2:8443"),
        )
        assertEquals(
            listOf("http://emby.example.com:8096"),
            ServerRepository.probeBaseUrlCandidates("emby.example.com:8096"),
        )
        assertEquals("http://nas.example.com:8443", ServerRepository.normalizeRouteUrl("nas.example.com:8443"))
    }

    @Test
    fun normalizeBaseUrlPreservesBareEmbyAndWebHostnames() {
        assertEquals("http://emby", ServerRepository.normalizeBaseUrl("http://emby"))
        assertEquals("https://emby", ServerRepository.normalizeBaseUrl("https://emby/"))
        assertEquals("http://web", ServerRepository.normalizeBaseUrl("http://web"))
        assertEquals("emby", ServerRepository.normalizeBaseUrl("emby"))
        assertFalse(MediaBrowserApiClient.hasExplicitEmbySuffix("http://emby"))
        assertFalse(MediaBrowserApiClient.hasExplicitEmbySuffix("https://emby/"))
        assertTrue(MediaBrowserApiClient.hasExplicitEmbySuffix("http://emby/emby"))
    }

    @Test
    fun resolveServerEndpointRejectsHtml200OnRootPublicInfoAndAllowsTypeFallback() = runBlocking {
        val dao = InMemoryServerDao()
        val http = fakeHttp { req ->
            when (req.url.encodedPath) {
                "/System/Info/Public" ->
                    textResponse(req, 200, "<html><head><title>Emby Portal</title></head><body>Jellyfin proxy</body></html>", contentType = "text/html")
                "/emby/System/Info/Public" ->
                    textResponse(req, 403, "Blocked", contentType = "text/plain")
                "/Users/AuthenticateByName" ->
                    textResponse(req, 403, "Use /emby", contentType = "text/plain")
                "/emby/Users/AuthenticateByName" ->
                    jsonResponse(req, 200, """{"AccessToken":"tok-root-html","User":{"Id":"u-rh"}}""")
                else -> textResponse(req, 404, "not found")
            }
        }
        val repo = ServerRepository(dao = dao, http = http, deviceIdProvider = { "cineark-test-root-html" })
        val probe = repo.resolveServerEndpoint("https://portal.example.com", ServerType.JELLYFIN)
        assertFalse("根路径 200 HTML 不得误判为确定服务器类型", probe.definitive)
        assertEquals(ServerType.JELLYFIN, probe.type)

        val logged = repo.login(
            server = MediaServer("srv-rh", "Portal", probe.resolvedBaseUrl, probe.type),
            username = "alice",
            password = "pw",
            allowTypeFallback = !probe.definitive,
        )
        assertEquals(ServerType.EMBY, logged.type)
        assertEquals("tok-root-html", logged.accessToken)
    }

    @Test
    fun loginDoesNotRetryAlternateProtocolOn401Containing404InBody() = runBlocking {
        val seenPaths = mutableListOf<String>()
        val http = fakeHttp { req ->
            seenPaths += req.url.encodedPath
            textResponse(req, 401, """{"error":"resource 404 or invalid password"}""", contentType = "application/json")
        }
        val repo = ServerRepository(dao = InMemoryServerDao(), http = http, deviceIdProvider = { "cineark-test-401" })
        val err = runCatching {
            repo.login(
                server = MediaServer("srv-401", "Auth", "https://auth.example.com", ServerType.JELLYFIN),
                username = "alice",
                password = "wrong",
                allowTypeFallback = true,
            )
        }.exceptionOrNull()
        assertTrue("应直接抛出 401 认证失败，实际: $err", err is IllegalStateException && err.message.orEmpty().startsWith("认证失败 401"))
        assertEquals("401 不得因响应体含 404 而向备选协议重放凭据", listOf("/Users/AuthenticateByName"), seenPaths)
    }

    @Test
    fun probeRouteIdentityRejectsGenericJsonAndMissingPhysicalServerId() = runBlocking {
        val emptyObjHttp = fakeHttp { req -> jsonResponse(req, 200, "{}") }
        assertFalse(
            ServerRouteFailover.probeRouteIdentity(
                http = emptyObjHttp,
                rawUrl = "https://generic.test",
                expectedType = ServerType.JELLYFIN,
                expectedPhysicalServerId = "srv-1",
                deviceId = "dev-1",
            ).reachable,
        )

        val statusOkHttp = fakeHttp { req -> jsonResponse(req, 200, """{"status":"ok"}""") }
        assertFalse(
            ServerRouteFailover.probeRouteIdentity(
                http = statusOkHttp,
                rawUrl = "https://health.test",
                expectedType = ServerType.JELLYFIN,
                expectedPhysicalServerId = "srv-1",
                deviceId = "dev-1",
            ).reachable,
        )

        val missingIdHttp = fakeHttp { req -> jsonResponse(req, 200, """{"ProductName":"Jellyfin Server"}""") }
        val missingIdRes = ServerRouteFailover.probeRouteIdentity(
            http = missingIdHttp,
            rawUrl = "https://noid.test",
            expectedType = ServerType.JELLYFIN,
            expectedPhysicalServerId = "srv-1",
            deviceId = "dev-1",
        )
        assertTrue(missingIdRes.reachable)
        assertFalse(missingIdRes.identityMismatch)
        assertTrue(missingIdRes.identityUnverified)
        assertFalse(missingIdRes.eligibleForFailover)

        val validHttp = fakeHttp { req -> jsonResponse(req, 200, """{"Id":"srv-1","ProductName":"Jellyfin Server"}""") }
        val validRes = ServerRouteFailover.probeRouteIdentity(
            http = validHttp,
            rawUrl = "https://ok.test",
            expectedType = ServerType.JELLYFIN,
            expectedPhysicalServerId = "srv-1",
            deviceId = "dev-1",
        )
        assertTrue(validRes.reachable)
        assertFalse(validRes.identityMismatch)
        assertEquals("srv-1", validRes.physicalServerId)
    }
}
