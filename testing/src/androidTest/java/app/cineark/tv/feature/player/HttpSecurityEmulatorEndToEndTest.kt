package app.cineark.tv.feature.player

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import android.util.Base64
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import app.cineark.tv.app.CineArkApplication
import app.cineark.tv.core.auth.store.db.ServerAccount
import app.cineark.tv.core.auth.store.db.ServerAccountDao
import app.cineark.tv.core.auth.store.db.ServerProfileUpdate
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.data.net.ImageRequest
import app.cineark.tv.core.player.db.IntroManualMark
import app.cineark.tv.core.player.db.IntroManualMarkDao
import app.cineark.tv.core.player.db.PlaybackPosition
import app.cineark.tv.core.player.db.PlaybackPositionDao
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaChapter
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.ServerRepository
import app.cineark.tv.feature.server.emby.EmbyClient
import app.cineark.tv.feature.state.MainStateStore
import app.cineark.tv.feature.state.MainUiState
import app.cineark.tv.feature.state.applyItemProgressLocally
import app.cineark.tv.feature.state.applyRouteFailover
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ProtocolException
import java.net.Proxy
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyStore
import java.security.SecureRandom
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * 真实 Android 模拟器端到端网络安全与 302 播放验证套件（手机与 TV 双端共享）：
 * 1. Android Conscrypt 真 TLS 自签/未授信证书阻断与 HTTPS→HTTP API 降级拦截、跨主域密码重发阻断；
 * 2. 裸公网域名禁静默降级（零明文包泄露 + 显式 http:// 引导），显式 http:// 登录、海报与 SeekThumbnail 跨源 302 剥离凭据并正常解码 Bitmap；
 * 3. Media3 ExoPlayer 真实播放 HTTPS Emby → HTTP 反代 → HTTP 网盘多级跨协议 302 直链，验证剥离 X-Emby-* / 误拼接 api_key 且零重编码保留 %2B / %3D 网盘签名。
 */
class HttpSecurityEmulatorEndToEndTest {

    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val app get() = context.applicationContext as Application
    private val graph get() = (context.applicationContext as CineArkApplication).graph

    private class InMemoryAccountDao(initial: List<ServerAccount> = emptyList()) : ServerAccountDao {
        private val rows = CopyOnWriteArrayList(initial)
        private var nextId = (rows.maxOfOrNull { it.id } ?: 0L) + 1L
        override suspend fun all(): List<ServerAccount> = rows.sortedByDescending { it.lastUsed }
        override suspend fun byServerId(serverId: String): ServerAccount? = rows.firstOrNull { it.serverId == serverId }
        override suspend fun active(): ServerAccount? = all().firstOrNull()
        override suspend fun upsert(account: ServerAccount): Long {
            val assigned = if (account.id == 0L) account.copy(id = nextId++) else account
            rows.removeAll { it.id == assigned.id || it.serverId == assigned.serverId }
            rows += assigned
            return assigned.id
        }
        override suspend fun updateProfileFields(profile: ServerProfileUpdate): Int = 0
        override suspend fun delete(id: Long) { rows.removeAll { it.id == id } }
        override suspend fun deleteByServerId(serverId: String) { rows.removeAll { it.serverId == serverId } }
        override suspend fun touch(id: Long, ts: Long) {}
    }

    private object NoopPositionDao : PlaybackPositionDao {
        override suspend fun get(serverId: String, itemId: String): PlaybackPosition? = null
        override suspend fun getByIds(serverId: String, itemIds: List<String>): List<PlaybackPosition> = emptyList()
        override suspend fun latestPlayedByServer(): List<app.cineark.tv.core.player.db.ServerLastPlayedSummary> = emptyList()
        override suspend fun upsert(pos: PlaybackPosition) {}
        override suspend fun markWatched(serverId: String, itemId: String) {}
        override suspend fun delete(serverId: String, itemId: String) {}
        override suspend fun prune(cutoff: Long) {}
    }

    private object NoopIntroMarkDao : IntroManualMarkDao {
        override suspend fun get(scopeKey: String): IntroManualMark? = null
        override suspend fun upsert(mark: IntroManualMark) {}
        override suspend fun delete(scopeKey: String) {}
        override suspend fun listAll(): List<IntroManualMark> = emptyList()
        override suspend fun clearAll() {}
    }

    private data class LoopbackTlsMaterial(
        val serverSslContext: SSLContext,
        val clientSslContext: SSLContext,
        val trustManager: X509TrustManager,
    )

    private fun loadLoopbackTlsMaterial(): LoopbackTlsMaterial {
        val pass = "changeit".toCharArray()
        val p12Bytes = Base64.decode(TEST_LOOPBACK_PKCS12_BASE64, Base64.DEFAULT)
        val keyStore = KeyStore.getInstance("PKCS12").apply {
            load(ByteArrayInputStream(p12Bytes), pass)
        }
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
            init(keyStore, pass)
        }
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
            init(keyStore)
        }
        val x509Tm = tmf.trustManagers.filterIsInstance<X509TrustManager>().single()
        val serverCtx = SSLContext.getInstance("TLS").apply {
            init(kmf.keyManagers, null, SecureRandom())
        }
        val clientCtx = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf(x509Tm), SecureRandom())
        }
        return LoopbackTlsMaterial(serverCtx, clientCtx, x509Tm)
    }

    private fun buildWav(durationSamples: Int = 8000): ByteArray {
        val dataSize = durationSamples * 2
        return ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()).putInt(36 + dataSize).put("WAVEfmt ".toByteArray()).putInt(16)
            putShort(1).putShort(1).putInt(8000).putInt(16000).putShort(2).putShort(16)
            put("data".toByteArray()).putInt(dataSize)
        }.array()
    }

    private fun buildTinyPngBytes(): ByteArray {
        val bmp = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.CYAN)
        }
        return ByteArrayOutputStream().also { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            bmp.recycle()
        }.toByteArray()
    }

    @Test
    fun realConscryptRejectsUntrustedTlsCertAndTrustedHttpsBlocksApiDowngradeAndCrossDomainAuth() = runBlocking {
        val tls = loadLoopbackTlsMaterial()
        MockWebServer().use { httpsServer ->
            MockWebServer().use { httpDowngradeTarget ->
                httpsServer.useHttps(tls.serverSslContext.socketFactory, false)
                httpsServer.start(InetAddress.getByName("127.0.0.1"), 0)
                httpDowngradeTarget.start(InetAddress.getByName("127.0.0.1"), 0)

                val httpsBase = "https://127.0.0.1:${httpsServer.port}"
                val httpTargetUrl = "http://127.0.0.1:${httpDowngradeTarget.port}/emby/Items"

                // 1. 系统默认 CA 的真实 AppGraph.httpClient 连接自签 TLS 服务端：Conscrypt 握手失败并准确提示证书校验失败
                val untrustedRepo = ServerRepository(dao = InMemoryAccountDao(), http = graph.httpClient)
                val certErr = runCatching {
                    untrustedRepo.login(
                        server = MediaServer("s-untrusted", "SelfSigned", httpsBase, ServerType.EMBY),
                        username = "alice",
                        password = "top-secret-password",
                        rawInputUrl = "127.0.0.1:${httpsServer.port}",
                    )
                }.exceptionOrNull()
                assertTrue(
                    "Android Conscrypt 自签证书异常应准确映射为证书校验失败提示，实际: $certErr",
                    certErr is IllegalStateException && certErr.message.orEmpty().contains("HTTPS 证书校验失败"),
                )

                // 2. 派生信任测试根证书但完整继承 AppGraph.httpClient 网络拦截器（MediaNetworkPolicy）的 HTTPS 客户端
                val trustedHttpsClient = graph.httpClient.newBuilder()
                    .sslSocketFactory(tls.clientSslContext.socketFactory, tls.trustManager)
                    .build()

                // 2a. HTTPS 服务器 API 返回 302 Location: http://... 时必须立即抛出 ProtocolException，严禁向明文端口转发 Token
                httpsServer.enqueue(
                    MockResponse()
                        .setResponseCode(302)
                        .setHeader("Location", httpTargetUrl),
                )
                val embyApi = EmbyClient(
                    server = MediaServer("s-https", "SecureEmby", httpsBase, ServerType.EMBY, accessToken = "tok-https-1", userId = "u1"),
                    http = trustedHttpsClient,
                )
                val downgradeErr = runCatching { embyApi.browseLibrary(limit = 5) }.exceptionOrNull()
                assertTrue(
                    "HTTPS API 302 降级到明文 HTTP 必须被 MediaNetworkPolicy 拦截，实际: $downgradeErr",
                    downgradeErr is ProtocolException,
                )
                assertEquals("明文降级目标不得收到任何请求", 0, httpDowngradeTarget.requestCount)

                // 2b. 登录 POST 遇到跨无关外部主域的 307 重定向时，必须立即拒绝重发密码体
                httpsServer.enqueue(
                    MockResponse()
                        .setResponseCode(307)
                        .setHeader("Location", "https://evil.attacker.org/emby/Users/AuthenticateByName"),
                )
                val trustedRepo = ServerRepository(dao = InMemoryAccountDao(), http = trustedHttpsClient)
                val phishingErr = runCatching {
                    trustedRepo.login(
                        server = MediaServer("s-phish", "Phish", httpsBase, ServerType.EMBY),
                        username = "alice",
                        password = "top-secret-password",
                    )
                }.exceptionOrNull()
                assertTrue(
                    "跨外部域名登录重定向必须被阻断，实际: $phishingErr",
                    phishingErr is IllegalStateException && phishingErr.message.orEmpty().contains("不受信任的外部域名"),
                )
            }
        }
    }

    @Test
    fun schemelessPublicDomainBlocksSilentDowngradeWhileExplicitHttpLogsInAndStripsPosterAndThumbnail302Auth() = runBlocking {
        val pngBytes = buildTinyPngBytes()
        val seenProxyRequests = CopyOnWriteArrayList<String>()
        val cdnImageHeaders = AtomicReference<Map<String, String?>>(emptyMap())
        val cdnImagePath = AtomicReference<String>("")

        MockWebServer().use { proxyBackend ->
            proxyBackend.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val line = request.requestLine
                    seenProxyRequests += line
                    if (request.method == "CONNECT") {
                        // 模拟纯 HTTP 公网服务器未开放 443 HTTPS 端口
                        return MockResponse().setResponseCode(502).setBody("HTTPS connect failed")
                    }
                    val rawTarget = request.requestLine.split(' ').getOrNull(1).orEmpty()
                    val parsedProxyUrl = rawTarget.toHttpUrlOrNull() ?: request.requestUrl
                    val host = parsedProxyUrl?.host.orEmpty().ifBlank { request.getHeader("Host").orEmpty() }
                    val path = parsedProxyUrl?.encodedPath ?: rawTarget.substringBefore('?')
                    val query = parsedProxyUrl?.encodedQuery ?: rawTarget.substringAfter('?', "")
                    return when {
                        host.startsWith("img-cdn.thirdparty.example") -> {
                            cdnImageHeaders.set(
                                mapOf(
                                    "X-Emby-Token" to request.getHeader("X-Emby-Token"),
                                    "X-Emby-Authorization" to request.getHeader("X-Emby-Authorization"),
                                    "Authorization" to request.getHeader("Authorization"),
                                    "Cookie" to request.getHeader("Cookie"),
                                ),
                            )
                            cdnImagePath.set("$path?$query")
                            MockResponse()
                                .setResponseCode(200)
                                .setHeader("Content-Type", "image/png")
                                .setBody(Buffer().write(pngBytes))
                        }
                        rawTarget.contains("/emby/System/Info/Public", ignoreCase = true) ->
                            MockResponse()
                                .setResponseCode(200)
                                .setHeader("Content-Type", "application/json")
                                .setBody("""{"Id":"phys-pub-1","ProductName":"Emby Server","ServerName":"PublicHTTP","Version":"4.8.10"}""")
                        rawTarget.contains("/System/Info/Public", ignoreCase = true) ->
                            MockResponse().setResponseCode(404).setBody("Not Found")
                        rawTarget.contains("/Users/AuthenticateByName", ignoreCase = true) ->
                            MockResponse()
                                .setResponseCode(200)
                                .setHeader("Content-Type", "application/json")
                                .setBody("""{"AccessToken":"tok-pub-http-777","ServerId":"phys-pub-1","User":{"Id":"u-pub-1","Name":"Alice"}}""")
                        rawTarget.contains("/Images/Chapter/0", ignoreCase = true) ||
                            rawTarget.contains("/Images/Primary", ignoreCase = true) ->
                            MockResponse()
                                .setResponseCode(302)
                                .setHeader("Location", "http://img-cdn.thirdparty.example:8080/poster.png?api_key=tok-pub-http-777&ver=7")
                        else -> MockResponse()
                            .setResponseCode(200)
                            .setHeader("Content-Type", "application/json")
                            .setBody("""{"Id":"u-pub-1","Name":"Alice"}""")
                    }
                }
            }
            proxyBackend.start(InetAddress.getByName("127.0.0.1"), 0)
            val proxy = Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", proxyBackend.port))
            val proxiedApiHttp = graph.httpClient.newBuilder().proxy(proxy).build()
            val proxiedImageHttp = graph.imageHttpClient.newBuilder().proxy(proxy).build()
            val proxiedPreviewHttp = graph.previewHttpClient.newBuilder().proxy(proxy).build()
            val dao = InMemoryAccountDao()
            val repo = ServerRepository(dao = dao, http = proxiedApiHttp)

            try {
                // 1. 用户输入未带协议的裸公网域名：不得向 80 明文回退，全程零明文请求且给出显式填写 http:// 提示
                val bareProbe = repo.resolveServerEndpoint("pub-only-http.example", ServerType.JELLYFIN)
                assertEquals("https://pub-only-http.example", bareProbe.resolvedBaseUrl)
                val bareErr = runCatching {
                    repo.login(
                        server = MediaServer("s-bare", "Bare", bareProbe.resolvedBaseUrl, bareProbe.type),
                        username = "alice",
                        password = "secret-password",
                        allowTypeFallback = true,
                        rawInputUrl = "pub-only-http.example",
                    )
                }.exceptionOrNull()
                assertTrue(
                    "裸公网域名 HTTPS 不可达时应提示显式填写 http://，实际: $bareErr",
                    bareErr is IllegalStateException && bareErr.message.orEmpty().contains("显式填写 http://"),
                )
                assertTrue(
                    "裸公网域名失败全程只能发起 HTTPS CONNECT，绝不能发出任何明文 HTTP 请求: $seenProxyRequests",
                    seenProxyRequests.all { it.startsWith("CONNECT ") },
                )

                // 2. 用户显式填写 http://pub-only-http.example:8096：零弹窗顺畅登录并自动同步 HTTP Origin 放行
                val explicitProbe = repo.resolveServerEndpoint("http://pub-only-http.example:8096", ServerType.JELLYFIN)
                assertEquals(ServerType.EMBY, explicitProbe.type)
                val logged = repo.login(
                    server = MediaServer("s-http", "ExplicitHttp", explicitProbe.resolvedBaseUrl, explicitProbe.type),
                    username = "alice",
                    password = "secret-password",
                    rawInputUrl = "http://pub-only-http.example:8096",
                )
                assertEquals("tok-pub-http-777", logged.accessToken)

                // 3. 海报客户端（imageHttpClient）遇到 302 跳转至第三方 HTTP 图床：自动剥离 X-Emby-* 与同值 api_key 后正常拉图
                val posterReq = Request.Builder()
                    .url("http://pub-only-http.example:8096/emby/Items/m1/Images/Primary?api_key=tok-pub-http-777")
                    .tag(ImageRequest::class.java, ImageRequest)
                    .header("X-Emby-Token", "tok-pub-http-777")
                    .header("X-Emby-Authorization", """MediaBrowser Client="CineArk", Token="tok-pub-http-777"""")
                    .header("Cookie", "emby_sid=1")
                    .build()
                proxiedImageHttp.newCall(posterReq).execute().use { resp ->
                    assertEquals(200, resp.code)
                    assertEquals(pngBytes.size, resp.body?.bytes()?.size)
                }
                assertNull(cdnImageHeaders.get()["X-Emby-Token"])
                assertNull(cdnImageHeaders.get()["X-Emby-Authorization"])
                assertNull(cdnImageHeaders.get()["Cookie"])
                assertFalse("第三方图床不得收到泄露的 Emby api_key: ${cdnImagePath.get()}", cdnImagePath.get().contains("tok-pub-http-777"))
                assertTrue(cdnImagePath.get().contains("ver=7"))

                // 4. 进度条缩略图（SeekThumbnailSession + previewHttpClient）跨源 302 图床跳转同样剥离凭据并成功解码真实 Bitmap
                cdnImagePath.set("")
                val seekSession = SeekThumbnailSession(
                    server = logged,
                    item = LibraryItem(
                        id = "m1",
                        name = "Test Movie",
                        type = ItemType.MOVIE,
                        chapters = listOf(MediaChapter(name = "Ch1", startMs = 0L, imageTag = "chtag1")),
                    ),
                    mediaSourceId = "ms1",
                    http = proxiedPreviewHttp,
                )
                try {
                    val bmp = seekSession.thumbnailAt(500L)
                    assertNotNull("302 外部图床的章节预览图应正常解码出 Bitmap", bmp)
                    assertEquals(2, bmp?.width)
                    assertFalse(cdnImagePath.get().contains("tok-pub-http-777"))
                } finally {
                    seekSession.release()
                }
            } finally {
                dao.deleteByServerId("s-http")
                repo.servers()
            }
        }
    }

    @Test
    fun exoPlayerPlaysRealHttpsToHttpMultiHop302CloudDriveStreamStrippingAuthAndPreservingSignedQuery() {
        val tls = loadLoopbackTlsMaterial()
        val wav = buildWav(durationSamples = 8000)
        val expectedRawCloudQuery = "token=pan_115_temp_tok&sign=a%2Bb%3Dc/9&expires=1999999"
        val bridgeLeakError = AtomicReference<String?>(null)
        val cdnVerifyError = AtomicReference<String?>(null)
        val embyStreamHits = AtomicInteger(0)
        val bridgeHits = AtomicInteger(0)
        val cdnServedCount = AtomicInteger(0)

        MockWebServer().use { httpCloudCdn ->
            MockWebServer().use { httpBridge ->
                MockWebServer().use { httpsEmby ->
                    httpCloudCdn.dispatcher = object : Dispatcher() {
                        override fun dispatch(request: RecordedRequest): MockResponse {
                            val leakedHeader = listOf("X-Emby-Token", "X-Emby-Authorization", "Authorization", "Cookie")
                                .firstOrNull { request.getHeader(it) != null }
                            if (leakedHeader != null) {
                                cdnVerifyError.set("CDN 收到泄露请求头: $leakedHeader")
                                return MockResponse().setResponseCode(400).setBody("Leaked auth header")
                            }
                            val rawQuery = request.requestUrl?.encodedQuery.orEmpty()
                            if (rawQuery != expectedRawCloudQuery) {
                                cdnVerifyError.set("网盘签名查询串被破坏或含泄露令牌: $rawQuery")
                                return MockResponse().setResponseCode(403).setBody("SignatureDoesNotMatch: $rawQuery")
                            }
                            cdnServedCount.incrementAndGet()
                            return MockResponse()
                                .setResponseCode(200)
                                .addHeader("Content-Type", "audio/wav")
                                .addHeader("Accept-Ranges", "bytes")
                                .addHeader("Content-Length", wav.size.toString())
                                .setBody(Buffer().write(wav))
                        }
                    }
                    httpCloudCdn.start(InetAddress.getByName("127.0.0.1"), 0)

                    httpBridge.dispatcher = object : Dispatcher() {
                        override fun dispatch(request: RecordedRequest): MockResponse {
                            bridgeHits.incrementAndGet()
                            val leakedHeader = listOf("X-Emby-Token", "X-Emby-Authorization", "Authorization", "Cookie")
                                .firstOrNull { request.getHeader(it) != null }
                            val rawQuery = request.requestUrl?.encodedQuery.orEmpty()
                            if (leakedHeader != null || rawQuery.contains("tok-302-secret") || rawQuery != expectedRawCloudQuery) {
                                bridgeLeakError.set("中转节点校验失败: header=$leakedHeader query=$rawQuery")
                                return MockResponse().setResponseCode(403).setBody("Bridge check failed")
                            }
                            return MockResponse()
                                .setResponseCode(302)
                                .setHeader("Location", "http://127.0.0.1:${httpCloudCdn.port}/pan/movie.wav?$expectedRawCloudQuery")
                        }
                    }
                    httpBridge.start(InetAddress.getByName("127.0.0.1"), 0)

                    httpsEmby.useHttps(tls.serverSslContext.socketFactory, false)
                    httpsEmby.dispatcher = object : Dispatcher() {
                        override fun dispatch(request: RecordedRequest): MockResponse {
                            val path = request.requestUrl?.encodedPath.orEmpty()
                            return when {
                                path.endsWith("/Items/m-302") ->
                                    MockResponse()
                                        .setResponseCode(200)
                                        .setHeader("Content-Type", "application/json")
                                        .setBody("""{"Id":"m-302","Name":"302 Direct Link Movie","Type":"Movie","RunTimeTicks":10000000}""")
                                path.contains("/PlaybackInfo") -> {
                                    if (request.getHeader("X-Emby-Token") != "tok-302-secret") {
                                        return MockResponse().setResponseCode(401).setBody("Missing Emby token")
                                    }
                                    MockResponse()
                                        .setResponseCode(200)
                                        .setHeader("Content-Type", "application/json")
                                        .setBody(
                                            """{"PlaySessionId":"ps-302","MediaSources":[{"Id":"ms-302","Container":"wav","Protocol":"Http","DirectStreamUrl":"/Videos/m-302/stream.wav?Static=true"}]}""",
                                        )
                                }
                                path.contains("/Videos/m-302/stream.wav") -> {
                                    embyStreamHits.incrementAndGet()
                                    if (request.getHeader("X-Emby-Token") != "tok-302-secret") {
                                        return MockResponse().setResponseCode(401).setBody("Missing stream Emby token")
                                    }
                                    // 模拟 HTTPS 公益服 302 跳转至明文 HTTP 反代中转，且反代误把 api_key=tok-302-secret 拼入了跨源 Location
                                    MockResponse()
                                        .setResponseCode(302)
                                        .setHeader(
                                            "Location",
                                            "http://127.0.0.1:${httpBridge.port}/alist/bridge.wav?api_key=tok-302-secret&$expectedRawCloudQuery",
                                        )
                                }
                                path.contains("/Sessions/Playing") -> MockResponse().setResponseCode(204)
                                else -> MockResponse().setResponseCode(200).setBody("{}")
                            }
                        }
                    }
                    httpsEmby.start(InetAddress.getByName("127.0.0.1"), 0)

                    val httpsBase = "https://127.0.0.1:${httpsEmby.port}"
                    val trustedBaseClient = graph.httpClient.newBuilder()
                        .sslSocketFactory(tls.clientSslContext.socketFactory, tls.trustManager)
                        .build()
                    val srv = MediaServer(
                        id = "srv-https-302",
                        name = "HTTPS公益服",
                        baseUrl = httpsBase,
                        type = ServerType.EMBY,
                        accessToken = "tok-302-secret",
                        userId = "u-302",
                    )
                    val repo = ServerRepository(
                        dao = InMemoryAccountDao(
                            listOf(
                                ServerAccount(
                                    id = 1L,
                                    serverId = srv.id,
                                    userId = "u-302",
                                    name = srv.name,
                                    baseUrl = httpsBase,
                                    defaultBaseUrl = httpsBase,
                                    accessToken = "tok-302-secret",
                                    type = ServerType.EMBY,
                                ),
                            ),
                        ),
                        http = trustedBaseClient,
                        syncStore = { graph.playbackDb.playbackPositionDao() },
                    )
                    val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
                    val store = MainStateStore(MainUiState(activeServer = srv, servers = listOf(srv)))
                    val coordinator = PlaybackSessionCoordinator(
                        appContext = app,
                        httpClient = { trustedBaseClient },
                        danmakuRepository = { graph.danmakuRepository },
                        introRepository = { graph.introRepository },
                        serverRepository = { repo },
                        playbackPositionDao = { NoopPositionDao },
                        introManualMarkDao = { NoopIntroMarkDao },
                        settingsState = { AppSettingsStore.Settings(danmakuEnabled = false, skipIntro = false) },
                        onEnableFfmpegAudioDecode = {},
                        scope = mainScope,
                        readAccount = { store.accountState.value },
                        readDetails = { store.detailsState.value },
                        updateDetails = store::updateDetails,
                        applyRouteFailover = { s, srvs -> store.applyRouteFailover(s, srvs, syncDetailServer = true) },
                        applyItemProgressLocally = store::applyItemProgressLocally,
                        currentEpoch = { 1L },
                        detailServer = { srv },
                        onEnsureEpisodesLoaded = { _, _ -> },
                        onRefreshResumeFromServer = {},
                        onRefreshSeriesEpisodesAfterPlayback = { _, _ -> },
                        startupBackgroundDeferMs = 0L,
                    )
                    try {
                        val movie = LibraryItem("m-302", "302 Direct Link Movie", ItemType.MOVIE, runTicks = 10_000_000L)
                        instrumentation.runOnMainSync { coordinator.playOnServer(srv, movie) }

                        val deadline = System.currentTimeMillis() + 15_000L
                        while (System.currentTimeMillis() < deadline &&
                            coordinator.playbackCompleted.value < 1 &&
                            coordinator.controller.value?.playerError == null &&
                            coordinator.currentSession.value?.setupError == null
                        ) {
                            Thread.sleep(50L)
                        }
                        var finalState = -1
                        var finalError: String? = null
                        instrumentation.runOnMainSync {
                            finalState = coordinator.controller.value?.player?.playbackState ?: -1
                            finalError = coordinator.controller.value?.playerError
                        }
                        assertNull(
                            "起播准备阶段不应报错: ${coordinator.currentSession.value?.setupError}",
                            coordinator.currentSession.value?.setupError,
                        )
                        assertNull("中转节点不得检测到凭据泄露或签名改动", bridgeLeakError.get())
                        assertNull("网盘节点不得检测到凭据泄露或签名重编码破坏", cdnVerifyError.get())
                        assertNull(
                            "ExoPlayer 播放 HTTPS→HTTP 多级 302 直链不应报错 (embyHits=${embyStreamHits.get()}, bridgeHits=${bridgeHits.get()}, cdnHits=${cdnServedCount.get()}): $finalError",
                            finalError,
                        )
                        assertTrue(
                            "ExoPlayer 必须已通过多级跨协议 302 从网盘节点拉流 (embyHits=${embyStreamHits.get()}, bridgeHits=${bridgeHits.get()}, cdnHits=${cdnServedCount.get()}, completed=${coordinator.playbackCompleted.value}, state=$finalState)",
                            cdnServedCount.get() >= 1,
                        )
                        assertTrue(
                            "ExoPlayer 应完整播完多级 302 跨协议音频流",
                            coordinator.playbackCompleted.value >= 1,
                        )
                    } finally {
                        instrumentation.runOnMainSync { coordinator.stopPlayback() }
                        mainScope.cancel()
                    }
                }
            }
        }
    }

    companion object {
        private const val TEST_LOOPBACK_PKCS12_BASE64 =
            "MIIJjQIBAzCCCUYGCSqGSIb3DQEHAaCCCTcEggkzMIIJLzCCBWsGCSqGSIb3DQEHAaCCBVwEggVYMIIFVDCCBVAGCyqGSIb3DQEMCgECoIIE+zCCBPcwKQYKKoZIhvcNAQwBAzAbBBQoznTMqThgf150tv4369FF3fTgnAIDAMNQBIIEyCywDYq9pO9XHRHLWvRXZIM/HUITbCoUYTGeTmHax8Tw7/Q1DAKcKYyolVvOk8KNIZHHTQsWyZaslI6iY2JmEEH2boQQOp0lUNavPQB9U9iTmyg9ij5KmFptzO2apzkMdowLxZqZ9DYJ8eA4gSQwsii07e7gDnxOXJJW+PrifWULFHEcrM/Zp+OmnNSt6Q5Hh1E3v3qAADdtPfw5aK1dNbtlcxZLCvkDap08dG7/dGJCOKUQ02GFEdrqyqI9mhtX87ePNzksKVQQYLMeX1y84QqoazCXbMV6ZJbO/2alfaitH43zOd3/SZAh7j6R1RPb7vVe5lCp+fLoTW92e/0dB2b2R95Q6W56x9iltocmMGSKv31jyoRxXboBEcPOWzvSkfHKlZMKRfQ+6MyThFtS+aRXHvYU1t4VTOv+ZHhdeb76WczSp0NplquFCCU9O3R8tnewGntuNmumF/l4aP48HmwpmKTukirNiSZvl6KkXJvDQJKw5kkPzIK1lzgcsJYkThHF37Sa3qeAo1xELs/m4Zhjo3vtnSVntFrS2wq3wmk5QXqWGuRfbPS6uA0Yu4gFIxssJ4x3IiRAzIzI7f3uvrLhzkDZp2RkF5Pk7SgxmGyPZuFQa9XwQOtouWuqQibrqc6oZZAusSHugIdHlrwxBHr4yE3NGyBUksXCgvhBcD2NJm/ahiBrf7MVJKg7VTHVEC4nHH4daGC85kv1v/YqTzbHBSZcG7CaXuvCEJRb2TF5pSZlsVTtoHqkHFmJKL6TVlD2QSnFdW4QnL6mH3mGmlKxlCTWx4QDLsD42dMdzpBzS+CwliV5LgNYEmX9kcy3/redBSvu88rdlDw7jMhzdEtYxkc6outXCs7Bv8i1d245ss5KHm1crXeS8bG26pNmrkK3G3ch88u0ysztKNiLgFSeajTyi/PAvumbr4ap5J+ACuytiJuHWwuu6+iPt5lqZ4IjsPrz0NnonfOBSDOJCB2Es/+FTKAQtbxPSpGxIjGnv/57DxXWLydeuKBQRBMOmvHW1NCygSgcrjVheMKQTsIJ4GVGrJmutJx0pwhGeJy79j7TvQBH5iZwEzmH+4S6IonXkq42lydnKbHZN6V0OTe3m4XJxju7iuc436/7fExLqat7b3lQdZCbJFxBaoEw8Bb48udAzKxhzCnBGHi+o8lcy5SC90HFM8SJDRrEBPy51ZSNK+8pGOb7r11fVc5s45NRgMPsJnDWHSjpDIteLEw03L3hSt/NfyXDjX+5nDzyMGj72Vzift74/rOgRDc/nnblHBhsbIKMr3RwvvjYgLISqo2N9anptr/QiO7hFGdKA6Kry9AA6tmMWfo/n3628czE/5Td7nY3qoCW7VO+HFsNMSnUv+u15ojbNPLZ0Q8k/8ia2VmZe0QFMrcvHphgaJ56E4kQDGEYlJD3ZUH+Wvk8KqOs2ra9NK2NNYGhuWEwlqzqiUt/qwDYIZzUsTUmd+obzNm1fyvdP9aQnfzaMJHJm2mlREOerQRYAo6QdoEghDYweRUP1+4+sn8qmvoOd1e9o6kKymmdHkaiZTukoxXwCo6VKIkEie8jEGaYyLMZuH8zTpT0JIaa+JP/zJ6eupj3NASObK/MH1/moo77RG3n84jUZNWW8jFCMB0GCSqGSIb3DQEJFDEQHg4AdABlAHMAdAB0AGwAczAhBgkqhkiG9w0BCRUxFAQSVGltZSAxNzk4NzIwMDAxMDU4MIIDvAYJKoZIhvcNAQcGoIIDrTCCA6kCAQAwggOiBgkqhkiG9w0BBwEwKQYKKoZIhvcNAQwBBjAbBBQce6w/3idwUb847ZH6LlCcTT8AQgIDAMNQgIIDaA2DC+MKbYD7+vlU7qUeaQXWYifANv/FoF01qDFRBuF1v8QGUfynQF2igOVsNyEX9FFeG1hHaPhaxUJwEeu562XopZ4kRXNB52lYm4+33MGjctbeycxJ/0AcIsubcjkCrYwFITcWhvYhvDukarDfAoW7551XkZdBGwb/WIT3BSLlzkn2zuNLmflyhO5eEjDbTX+GEWg4+Ydhdx5lTMICBvwF+rARqCAguKEgJZrnOAy49tIAIRRVLs16RUJQ9P9rj0uqJecPj7x9mLBpTK0D9wQLOaBcfWrgVgXeE9kRfHubxNQNz6rcNNua7GlAM1g6o0mUnqzlSBWEyLzZO9mjOJnx5JsWDwUgfXri2NW3aZLAKYyZZxdFzwVnfeo5fb8BIdrEYIuEIv14CiNziiBbxS+gWqVO+JYNmnpHhgxvYwuIT7+wVIvTSonZ26xTcqU54Hwuu96WkN9+yfJFbd5uizZGYy4HrTKsfGy8+C7u/t438gb8UKkbtssuG5p1Z+fUGcO3WOIiBErLLPGSslP2fMuH7eSFMdBVL4adcVvOAyKxq/a3G5E9CnVTlGGYrbZ9/swaD7ZZoKukKabz2wt+AV7OgGZI0k8dM3ydnzOf8nwlKU8RMV5CwaEWnQlTTJ4QuLYBt1zfoxXla1M7tK/Nhd5FTfWnQJuYR8sUIeyxxHxmf51Rg8ZZ/NNGDFD822GWRzPkj2SQNf+WQr+qx7tDs/JsvaBoFOcdN3RSZUA2R+lBP3hXfhBvOCrT6F9uX9ITwLLk44t6A7SFb8szRXt73BHxWGqtsSUKe4C6I8FF80z3k89K3HIj5vOonFcp0fvVSwBCZtJbfN8Vd34bIpjvGtYf0gMBnMMq+usvDHYbIHk8bkuzKEdUQjv5aXcVAW6lovp9o/rbIhneUVdbWlaDOjtYtF8FrED4DUdGtXV/ym9cGhrShDNsuuXNGvBFrsPlLGwBcxgl+0pIg9PQ28TO08/mAvaNy9gMNvl139DTv4TnwTZtNpLHGWD3YvZy+KAj0bmS+PSYndXml4Z8KX+OO5UTAlS/bp0tDBrF0DUu47P1DzDYfz7/iNM+CxAhEeeG41ppFiy4M3QWiL2cUrASsd06fnojAfffkDmDm7SiDl4vgyHnB1bGQn1cRd3x+aVuzUxm7Wvn0SGoMD4wITAJBgUrDgMCGgUABBRFfZi0dj3htOjS3AXDkIyH0yywjQQUcc1dcW1w5XfHqvfPZnWyU83kxaUCAwGGoA=="
    }
}
