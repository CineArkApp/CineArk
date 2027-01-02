package app.cineark.tv.feature.server

import app.cineark.tv.core.auth.model.ServerRoute
import app.cineark.tv.core.auth.store.db.ServerAccount
import app.cineark.tv.core.auth.store.db.ServerAccountDao
import app.cineark.tv.core.auth.store.db.ServerProfileUpdate
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.crash.CrashHandler
import app.cineark.tv.core.data.backup.BackupAccount
import app.cineark.tv.core.data.net.MediaNetworkPolicy
import app.cineark.tv.core.data.net.allowServerCleartextIf
import app.cineark.tv.core.data.net.restrictCleartextToLan
import app.cineark.tv.core.player.db.SeriesPlaybackPreference
import app.cineark.tv.feature.danmaku.Danmaku
import app.cineark.tv.feature.danmaku.DanmakuMode
import app.cineark.tv.feature.danmaku.ak.DanmakuConfig
import app.cineark.tv.feature.danmaku.ak.DanmakuContext
import app.cineark.tv.feature.danmaku.ak.isDanmakuBlocked
import app.cineark.tv.feature.player.AudioTrackMatchCandidate
import app.cineark.tv.feature.player.MEDIA3_RENDERER_TIMESTAMP_OFFSET_US
import app.cineark.tv.feature.player.PlayerBackAction
import app.cineark.tv.feature.player.PreferredSubtitleSpec
import app.cineark.tv.feature.player.resolvePlayerBackAction
import app.cineark.tv.feature.player.SUBTITLE_OFFSET_MAX_MS
import app.cineark.tv.feature.player.SUBTITLE_OFFSET_MIN_MS
import app.cineark.tv.feature.player.SubtitleTrackCandidate
import app.cineark.tv.feature.player.buildDisplayChapters
import app.cineark.tv.feature.player.clampSubtitleOffsetMs
import app.cineark.tv.feature.player.computeSubtitleEffectivePositionMs
import app.cineark.tv.feature.player.computeSubtitleEffectiveRendererPositionUs
import app.cineark.tv.feature.player.createStreamingHttpClient
import app.cineark.tv.feature.player.formatChapterTimestamp
import app.cineark.tv.feature.player.formatSubtitleOffsetLabel
import app.cineark.tv.feature.player.hasNavigableChapters
import app.cineark.tv.feature.player.matchExoAudioTrackIndex
import app.cineark.tv.feature.player.matchPreferredSubtitleTrackIndex
import app.cineark.tv.feature.player.resolveActiveChapterIndex
import app.cineark.tv.feature.player.resolveSeriesPreferenceKey
import app.cineark.tv.feature.player.toPreferredAudioSpec
import app.cineark.tv.feature.player.toPreferredSubtitleSpec
import app.cineark.tv.feature.server.emby.EmbyClient
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.net.ProtocolException
import java.net.Proxy
import java.util.concurrent.CopyOnWriteArrayList

class PublicEmbyEnhancementsCoreTest {

    @After
    fun tearDown() {
        MediaNetworkPolicy.updateAllowedCleartextOrigins(emptySet())
    }

    private fun mockHttp(handler: (Request) -> Pair<Int, String>): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val (code, body) = handler(req)
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code in 200..299) "OK" else "ERR")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

    // [B1] 合集 / 播放列表 / 文件夹可浏览容器识别
    @Test
    fun browsableContainerDetectionCoversBoxSetPlaylistAndFoldersWithoutCapturingPlayableTypes() {
        val boxSet = LibraryItem("b1", "漫威宇宙合集", ItemType.OTHER, year = 2019, isFolder = true, serverItemType = "BoxSet", unplayedItemCount = 12)
        val playlist = LibraryItem("p1", "周末精选歌单", ItemType.OTHER, isFolder = true, serverItemType = "Playlist")
        val folder = LibraryItem("f1", "生肉原盘目录", ItemType.OTHER, isFolder = true, serverItemType = "Folder")
        val series = LibraryItem("s1", "葬送的芙莉莲", ItemType.SERIES, isFolder = true, serverItemType = "Series")
        val season = LibraryItem("sn1", "第 1 季", ItemType.SEASON, isFolder = true, serverItemType = "Season")
        val movie = LibraryItem("m1", "沙丘2", ItemType.MOVIE, isFolder = false, serverItemType = "Movie")

        assertTrue(boxSet.isBrowsableContainer())
        assertTrue(playlist.isBrowsableContainer())
        assertTrue(folder.isBrowsableContainer())
        assertFalse(series.isBrowsableContainer())
        assertFalse(season.isBrowsableContainer())
        assertFalse(movie.isBrowsableContainer())
        assertEquals("2019 · 合集", boxSet.cardSubtitleText())
        assertEquals("播放列表", playlist.cardSubtitleText())
    }

    // [B2] 多季番剧与「特别篇 (Season 0)」智能默认选季
    @Test
    fun selectPreferredInitialSeasonSkipsSpecialsFollowsUnwatchedAndHonorsNextUpHint() {
        val s0 = LibraryItem("s0", "特别篇", ItemType.SEASON, indexNumber = 0, userDataPlayed = false)
        val s1Played = LibraryItem("s1", "Season 1", ItemType.SEASON, indexNumber = 1, userDataPlayed = true)
        val s2Unwatched = LibraryItem("s2", "Season 2", ItemType.SEASON, indexNumber = 2, userDataPlayed = false)
        val s3Unwatched = LibraryItem("s3", "Season 3", ItemType.SEASON, indexNumber = 3, userDataPlayed = false)

        // 默认跳过排在第 0 位的特别篇，且跳过已看完的第 1 季，直达在追的第 2 季
        assertEquals("s2", selectPreferredInitialSeason(listOf(s0, s1Played, s2Unwatched, s3Unwatched))?.id)

        // 若所有正片季均已看完，回到第 1 个正片季而非特别篇
        val s2Played = s2Unwatched.copy(userDataPlayed = true)
        val s3Played = s3Unwatched.copy(userDataPlayed = true)
        assertEquals("s1", selectPreferredInitialSeason(listOf(s0, s1Played, s2Played, s3Played))?.id)

        // 若服务端 NextUp 明确指向特别篇或第 3 季单集，优先遵循 NextUp
        val nextUpSpecial = LibraryItem("ep-ova", "OVA", ItemType.EPISODE, seasonId = "s0", parentIndexNumber = 0)
        assertEquals("s0", selectPreferredInitialSeason(listOf(s0, s1Played, s2Unwatched), nextUpSpecial)?.id)

        // 仅含 OVA/特别篇时安全回退
        assertEquals("s0", selectPreferredInitialSeason(listOf(s0))?.id)
    }

    // [B3] 跨源 .strm / 302 直链的外挂字幕鉴权隔离与 PlaybackInfo 同步
    @Test
    fun crossOriginStrmAttachesAuthToEmbySubtitlesWithoutLeakingTokenToExternalVideoCdn() = runBlocking {
        MockWebServer().use { cdnServer ->
            MockWebServer().use { embyServer ->
                cdnServer.enqueue(MockResponse().setBody("MKV_DATA"))
                embyServer.enqueue(MockResponse().setBody("WEBVTT"))

                val cdnVideoUrl = cdnServer.url("/raw/movie.mkv").toString()
                val embyOrigin = embyServer.url("/").toString().trimEnd('/')
                val embySubUrl = "$embyOrigin/emby/Videos/99/ms1/Subtitles/3/Stream.vtt"

                val streaming = createStreamingHttpClient(
                    baseClient = OkHttpClient.Builder().proxy(Proxy.NO_PROXY).build(),
                    primaryUrl = cdnVideoUrl,
                    primaryHostHeaders = emptyMap(),
                    requiredHttpHeaders = mapOf("User-Agent" to "CustomMediaUA/1.0"),
                    activePlayback = true,
                    serverOriginUrl = embyOrigin,
                    serverAuthHeaders = mapOf("X-Emby-Token" to "secret-emby-tok"),
                )

                // 1) 请求跨源直链视频流：绝不泄漏 X-Emby-Token，同时透传 RequiredHttpHeaders 的 UA
                streaming.newCall(Request.Builder().url(cdnVideoUrl).build()).execute().close()
                // 2) 请求公益服源站托管的外挂字幕：自动补齐 X-Emby-Token
                streaming.newCall(Request.Builder().url(embySubUrl).build()).execute().close()

                val videoReq = cdnServer.takeRequest()
                val subReq = embyServer.takeRequest()
                assertNull("跨源 CDN 视频流严禁携带 Emby Token", videoReq.getHeader("X-Emby-Token"))
                assertEquals("CustomMediaUA/1.0", videoReq.getHeader("User-Agent"))
                assertEquals("secret-emby-tok", subReq.getHeader("X-Emby-Token"))
            }
        }

        // 3) 验证 PlaybackInfo 动态外挂字幕合并与源站信息携带
        val repo = ServerRepository(
            object : ServerAccountDao {
                override suspend fun all(): List<ServerAccount> = emptyList()
                override suspend fun byServerId(serverId: String): ServerAccount? = null
                override suspend fun active(): ServerAccount? = null
                override suspend fun upsert(account: ServerAccount): Long = 1L
                override suspend fun delete(id: Long) = Unit
                override suspend fun deleteByServerId(serverId: String) = Unit
                override suspend fun updateProfileFields(profile: ServerProfileUpdate) = 0
                override suspend fun touch(id: Long, ts: Long) = Unit
            },
            mockHttp {
                200 to """{
                    "PlaySessionId": "ps-1",
                    "MediaSources": [{
                        "Id": "ms-strm",
                        "Container": "mkv",
                        "Path": "https://cdn-115.storage.example/raw/movie.mkv",
                        "IsRemote": true,
                        "SupportsDirectPlay": true,
                        "MediaStreams": [
                            {"Type": "Subtitle", "Index": 4, "Codec": "ass", "Language": "chi", "DisplayTitle": "简日双语", "IsExternal": true, "DeliveryUrl": "/Videos/99/ms-strm/Subtitles/4/Stream.ass"}
                        ]
                    }]
                }"""
            },
        )
        val srv = MediaServer("srv-1", "公益服", "https://emby.pub.example:8443", ServerType.EMBY, "secret-emby-tok", "u1")
        val playSource = repo.playSource(srv, "99", "ms-strm", forPlaybackSetup = true)
        assertEquals("https://cdn-115.storage.example/raw/movie.mkv", playSource.streamUrl)
        assertEquals("https://emby.pub.example:8443", playSource.serverOriginUrl)
        assertEquals("secret-emby-tok", playSource.serverAuthHeaders["X-Emby-Token"])
        assertEquals(1, playSource.externalSubtitles.size)
        assertEquals(
            "https://emby.pub.example:8443/Videos/99/ms-strm/Subtitles/4/Stream.ass",
            playSource.externalSubtitles.single().url,
        )
    }

    @Test
    fun playbackFollows302ToSignedDirectLinkKeepingRangeButRemovingCredentials() {
        MockWebServer().use { origin ->
            MockWebServer().use { cdn ->
                val direct = cdn.url("/direct/movie.mkv?sign=cdn-sign")
                origin.enqueue(MockResponse().setResponseCode(302).setHeader("Location", direct))
                cdn.enqueue(MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes 4-7/8").setBody("DATA"))
                val video = origin.url("/emby/Videos/99/stream.mkv?Static=true&api_key=origin-key")
                val client = createStreamingHttpClient(
                    baseClient = OkHttpClient.Builder().proxy(Proxy.NO_PROXY).build(),
                    primaryUrl = video.toString(),
                    primaryHostHeaders = mapOf("X-Emby-Token" to "origin-key"),
                    activePlayback = true,
                )
                val request = Request.Builder().url(video).header("Range", "bytes=4-7").build()
                client.newCall(request).execute().use {
                    assertEquals(206, it.code)
                    assertEquals("DATA", it.body?.string())
                }
                assertEquals("origin-key", origin.takeRequest().getHeader("X-Emby-Token"))
                val received = cdn.takeRequest()
                assertEquals("/direct/movie.mkv?sign=cdn-sign", received.path)
                assertEquals("bytes=4-7", received.getHeader("Range"))
                assertNull(received.getHeader("X-Emby-Token"))
            }
        }
    }

    // [B4] & [F4] 屏蔽 /System/Info/Public 的防测绘公益服鉴权降级探测与并发测速
    @Test
    fun antiFofaRouteFailoverFallsBackToAuthedEndpointAndConcurrentSpeedtestFormatsBadges() = runBlocking {
        val http = mockHttp { req ->
            val host = req.url.host
            val path = req.url.encodedPath
            val token = req.header("X-Emby-Token") ?: req.url.queryParameter("api_key")
            when {
                // 所有线路均被反测绘 WAF 拦截 /System/Info/Public
                path.endsWith("/System/Info/Public") -> 403 to "<html>WAF Blocked</html>"
                host == "dead.pub.test" -> 502 to "{}"
                host == "backup.pub.test" && path.endsWith("/emby/System/Info") && token == "tok-ok" ->
                    200 to """{"Id":"phys-888","ServerName":"公益主服","Version":"4.8.10.0"}"""
                host == "wrong.pub.test" && path.endsWith("/emby/System/Info") && token == "tok-ok" ->
                    200 to """{"Id":"phys-other","ServerName":"串号服","Version":"4.8.10.0"}"""
                else -> 404 to "{}"
            }
        }
        val srv = MediaServer(
            id = "acc-1",
            name = "防测绘服",
            baseUrl = "https://dead.pub.test",
            defaultBaseUrl = "https://dead.pub.test",
            type = ServerType.EMBY,
            accessToken = "tok-ok",
            userId = "u-1",
            routes = listOf(
                ServerRoute("r-wrong", "误配线路", "https://wrong.pub.test"),
                ServerRoute("r-bak", "香港CN2", "https://backup.pub.test"),
            ),
        )
        val tracker = ServerRouteHealthTracker()
        val speedMap = ServerRouteFailover.probeAllServerRoutes(
            server = srv,
            expectedPhysicalServerId = "phys-888",
            http = http,
            tracker = tracker,
            deviceId = "dev-1",
        )
        assertFalse(speedMap["https://dead.pub.test"]!!.reachable)
        assertTrue(speedMap["https://wrong.pub.test"]!!.identityMismatch)
        assertTrue(speedMap["https://backup.pub.test"]!!.reachable)
        assertFalse(speedMap["https://backup.pub.test"]!!.identityMismatch)

        val failoverWinner = ServerRouteFailover.findHealthyBackupRoute(
            server = srv,
            failedUrl = "https://dead.pub.test",
            expectedPhysicalServerId = "phys-888",
            http = http,
            tracker = tracker,
            deviceId = "dev-1",
        )
        assertNotNull(failoverWinner)
        assertEquals("https://backup.pub.test", failoverWinner?.url)

        assertEquals("18 ms · ✓", formatRouteProbeTrailing(isSelected = true, probe = RouteProbeResult("u", true, latencyMs = 18L), testing = false))
        assertEquals("不可达", formatRouteProbeTrailing(isSelected = false, probe = RouteProbeResult("u", false), testing = false))
        assertEquals("身份不符", formatRouteProbeTrailing(isSelected = false, probe = RouteProbeResult("u", true, identityMismatch = true), testing = false))
        assertEquals("测速中… · ✓", formatRouteProbeTrailing(isSelected = true, probe = null, testing = true))
    }

    @Test
    fun savedRouteRequiresKnownPhysicalIdButCanVerifyViaUserWhenSystemIdIsMissing() = runBlocking {
        val server = MediaServer(
            "account", "公益服", "https://primary.test", ServerType.EMBY, "token", "u1",
            routes = listOf(ServerRoute("r1", "备用", "https://backup.test")),
        )
        suspend fun select(expected: String?, system: String?, user: String?): String? {
            val http = mockHttp { req ->
                val path = req.url.encodedPath
                when {
                    path.endsWith("/System/Info/Public") -> 403 to "blocked"
                    path.endsWith("/System/Info") && system != null -> 200 to system
                    path.endsWith("/Users/u1") && user != null -> 200 to user
                    else -> 403 to "{}"
                }
            }
            return ServerRouteFailover.findHealthyBackupRoute(
                server, server.baseUrl, expected, http, ServerRouteHealthTracker(), "dev",
            )?.url
        }
        val noId = """{"ServerName":"公益服","Version":"4.8"}"""
        val userOnly = """{"Id":"u1"}"""
        val verified = """{"Id":"u1","ServerId":"PHYS"}"""
        assertNull(select("phys", null, userOnly))
        assertNull(select("phys", noId, null))
        assertNull(select("phys", noId, userOnly))
        assertNull(select("phys", """{"Id":"other"}""", verified))
        assertNull(select("phys", noId, """{"Id":"other","ServerId":"phys"}"""))
        assertEquals("https://backup.test", select("phys", noId, verified))
        assertEquals("https://backup.test", select(null, null, userOnly))
        val masked = mockHttp { req ->
            when {
                req.url.encodedPath.endsWith("/System/Info/Public") -> 200 to noId
                req.url.encodedPath.endsWith("/Users/u1") -> 200 to userOnly
                else -> 403 to "{}"
            }
        }
        val result = ServerRouteFailover.probeSavedRouteHealth(masked, server, "https://backup.test", "phys", "dev")
        assertTrue(result.reachable)
        assertFalse(result.identityMismatch)
        assertFalse(result.eligibleForFailover)
        assertEquals("身份待确认", formatRouteProbeTrailing(false, result, false))
    }

    // [B5] Emby browse api_key 参数与常见非 443 HTTPS 反代端口探测优先级
    @Test
    fun embyBrowseAppendsApiKeyAndTlsPortsProbeHttpsBeforeHttp() = runBlocking {
        val capturedUrls = CopyOnWriteArrayList<String>()
        val client = EmbyClient(
            server = MediaServer(
                id = "s-emby",
                name = "Emby",
                baseUrl = "https://emby.example.com:8443",
                type = ServerType.EMBY,
                accessToken = "tok-123",
                userId = "uid-9",
            ),
            http = mockHttp { req ->
                capturedUrls += req.url.toString()
                200 to """{"Items":[],"TotalRecordCount":0}"""
            },
            deviceId = "dev-1",
        )
        client.browseLibrary(parentId = "lib-1", limit = 10)
        assertTrue(capturedUrls.single().contains("api_key=tok-123"))

        assertEquals(
            listOf("https://cf.example.com:2096"),
            ServerAuthService.probeBaseUrlCandidates("cf.example.com:2096"),
        )
        assertEquals(
            listOf("https://nas.example.com:8443"),
            ServerAuthService.probeBaseUrlCandidates("nas.example.com:8443"),
        )
        assertEquals(
            listOf("https://100.64.10.20:8443", "http://100.64.10.20:8443"),
            ServerAuthService.probeBaseUrlCandidates("100.64.10.20:8443"),
        )
        assertEquals(
            listOf("http://emby.example.com:8096"),
            ServerAuthService.probeBaseUrlCandidates("emby.example.com:8096"),
        )
        // 中文输入法全角标点自动归一化为半角 ASCII URL，避免校验失败
        assertEquals(
            "http://127.0.0.1:8096",
            MediaBrowserAuthPolicy.normalizeScheme("HTTP：／／127．0．0．1：8096／web"),
        )
        assertEquals(
            listOf("https://emby.example.com:8443"),
            ServerAuthService.probeBaseUrlCandidates("emby．example．com：8443"),
        )
    }

    // [F3] 按服明文 HTTP / 代理放行开关与备份序列化保留默认安全红线
    @Test
    fun perServerAllowInsecureHttpPermitsTaggedAndAllowlistedRequestsWhileKeepingDefaultStrict() {
        MockWebServer().use { proxy ->
            proxy.enqueue(MockResponse().setBody("proxied-ok"))
            val proxyAddr = InetSocketAddress(proxy.hostName, proxy.port)
            val client = OkHttpClient.Builder()
                .proxy(Proxy(Proxy.Type.HTTP, proxyAddr))
                .restrictCleartextToLan()
                .build()

            // 未开启开关的默认请求经过 HTTP 代理访问明文地址必须被拦截
            val untagged = Request.Builder().url("http://pub.emby.invalid/emby/System/Info").build()
            assertThrows(ProtocolException::class.java) { client.newCall(untagged).execute().close() }

            // 显式开启按服 allowServerCleartextIf(true) 时允许通过
            val tagged = Request.Builder()
                .url("http://pub.emby.invalid/emby/System/Info")
                .allowServerCleartextIf(true)
                .build()
            client.newCall(tagged).execute().use { resp ->
                assertEquals("proxied-ok", resp.body?.string())
            }
        }

        val json = Json { ignoreUnknownKeys = true }
        val backup = BackupAccount(
            serverId = "s1",
            name = "HTTP公益服",
            baseUrl = "http://pub.example.com:8096",
            serverType = "EMBY",
            allowInsecureHttp = true,
        )
        val roundTrip = json.decodeFromString(BackupAccount.serializer(), json.encodeToString(BackupAccount.serializer(), backup))
        assertTrue(roundTrip.allowInsecureHttp)

        // 新增/修改明文 HTTP 线路后必须立即同步至 MediaNetworkPolicy（无需等待下次 servers() 重载，保证 Coil 海报不断图）
        runBlocking {
            val rows = mutableListOf(
                ServerAccount(
                    id = 1L,
                    serverId = "s-http",
                    userId = "u1",
                    accessToken = "tok-1",
                    name = "明文多线服",
                    baseUrl = "http://line1.example.com:8096",
                    defaultBaseUrl = "http://line1.example.com:8096",
                    type = ServerType.EMBY,
                    allowInsecureHttp = false,
                ),
            )
            val memDao = object : ServerAccountDao {
                override suspend fun all(): List<ServerAccount> = rows.toList()
                override suspend fun byServerId(serverId: String): ServerAccount? = rows.firstOrNull { it.serverId == serverId }
                override suspend fun active(): ServerAccount? = rows.firstOrNull()
                override suspend fun upsert(account: ServerAccount): Long {
                    val idx = rows.indexOfFirst { it.serverId == account.serverId }
                    if (idx >= 0) rows[idx] = account else rows += account
                    return 1L
                }
                override suspend fun replaceExisting(previous: ServerAccount, updated: ServerAccount): Boolean {
                    val idx = rows.indexOfFirst { it.serverId == previous.serverId }
                    if (idx < 0) return false
                    rows[idx] = updated
                    return true
                }
                override suspend fun delete(id: Long) = Unit
                override suspend fun deleteByServerId(serverId: String) {
                    rows.removeAll { it.serverId == serverId }
                }
                override suspend fun updateProfileFields(profile: ServerProfileUpdate) = 0
                override suspend fun touch(id: Long, ts: Long) = Unit
            }
            val repo = ServerRepository(memDao, mockHttp { 200 to "{}" })
            // 无需手动开关：用户主动配置的服务器及其新增 HTTP 线路会自动登记放行，保证代理/公网 HTTP 与海报加载畅通
            repo.addServerRoute("s-http", "二号线", "http://line2.example.com:8097", select = true)
            assertTrue(
                MediaNetworkPolicy.isOriginAllowedCleartext(
                    okhttp3.HttpUrl.Builder().scheme("http").host("line1.example.com").port(8096).build(),
                ),
            )
            assertTrue(
                MediaNetworkPolicy.isOriginAllowedCleartext(
                    okhttp3.HttpUrl.Builder().scheme("http").host("line2.example.com").port(8097).build(),
                ),
            )
        }

        // 流媒体 302 跨源网盘直链：剥离 Emby 凭据头与误拼接的服务器 Token，且绝不重编码网盘签名参数（如 %2B / %3D）
        val panUrlPreserved = app.cineark.tv.feature.player.stripLeakedServerTokensFromRawUrl(
            rawUrl = "http://pan-cdn.example.net:8088/movie.mkv?token=pan_temp_tok&sign=a%2Bb%3Dc/1&expires=1999999",
            serverTokens = setOf("emby-secret-999"),
        )
        assertNull("正常网盘签名 URL 不含服务器令牌时必须返回 null 以维持零重编码原对象", panUrlPreserved)

        val panUrlLeakedCleaned = app.cineark.tv.feature.player.stripLeakedServerTokensFromRawUrl(
            rawUrl = "http://pan-cdn.example.net:8088/movie.mkv?api_key=emby-secret-999&token=pan_temp_tok&sign=a%2Bb%3Dc/1",
            serverTokens = setOf("emby-secret-999"),
        )
        assertEquals(
            "http://pan-cdn.example.net:8088/movie.mkv?token=pan_temp_tok&sign=a%2Bb%3Dc/1",
            panUrlLeakedCleaned,
        )

        // 崩溃日志脱敏需覆盖网盘/Alist 常用的 ?sign= 与 ?auth_key=
        val redactedCrash = CrashHandler.sanitizeCrashText(
            "GET https://cdn.example.com/d/film.mkv?sign=alistSignAbc:0&auth_key=1700-0-0-md5&expires=999",
        )
        assertFalse(redactedCrash.contains("alistSignAbc"))
        assertFalse(redactedCrash.contains("1700-0-0-md5"))
        assertTrue(redactedCrash.contains("sign=[REDACTED]"))
        assertTrue(redactedCrash.contains("auth_key=[REDACTED]"))
        assertTrue(redactedCrash.contains("expires=999"))
    }

    // [F5] & [F6] NextUp 过滤缓存序列化与「谁在看」保号天数预警分级
    @Test
    fun filterNextUpDeduplicatesResumeAndKeepAliveWatchStatusGradesDaysAccurately() {
        val resumeEp = LibraryItem("ep-2", "第2集", ItemType.EPISODE, seriesId = "show-1", parentIndexNumber = 1, indexNumber = 2, playbackPositionTicks = 500L, runTicks = 1000L)
        val earlierStaleEp = LibraryItem("ep-1-stale", "第1集", ItemType.EPISODE, seriesId = "show-1", parentIndexNumber = 1, indexNumber = 1)
        val playedEp = LibraryItem("ep-1", "第1集", ItemType.EPISODE, userDataPlayed = true)
        val movie = LibraryItem("m-1", "剧场版", ItemType.MOVIE)
        val nextEp = LibraryItem("ep-3", "第3集", ItemType.EPISODE, seriesId = "show-1", parentIndexNumber = 1, indexNumber = 3)

        val filtered = filterNextUpItems(listOf(resumeEp, earlierStaleEp, playedEp, movie, nextEp, nextEp), listOf(resumeEp))
        assertEquals(listOf("ep-3"), filtered.map { it.id })

        val home = CachedHome(
            accountScope = "s1:u1",
            cachedAtMs = 100L,
            nextUpItems = listOf(nextEp.copy(imageTag = "https://emby.test/Items/ep-3/Images/Primary?api_key=secret")),
        )
        val sanitized = home.sanitizedForDisk()
        assertFalse(sanitized.nextUpItems.single().imageTag!!.contains("secret"))
        val hydrated = sanitized.hydratedForServer("https://emby.test", "secret", isEmby = true)
        assertTrue(hydrated.nextUpItems.single().imageTag!!.contains("api_key=secret"))

        val dayMs = 86_400_000L
        val now = 100L * dayMs
        assertNull(formatKeepAliveWatchStatus(null, now))
        assertEquals("今日已看" to 0, formatKeepAliveWatchStatus(now - 3_600_000L, now))
        assertEquals("6 天前观看" to 0, formatKeepAliveWatchStatus(now - 6L * dayMs, now))
        assertEquals("距上次 16 天 · 注意保号" to 1, formatKeepAliveWatchStatus(now - 16L * dayMs, now))
        assertEquals("距上次 27 天 · 亟需保号" to 2, formatKeepAliveWatchStatus(now - 27L * dayMs, now))
    }

    // [F9] 字幕时间轴实时偏移计算与格式化
    @Test
    fun subtitleTimingOffsetClampsShiftsRendererTimestampsAndFormatsLabels() {
        assertEquals(SUBTITLE_OFFSET_MAX_MS, clampSubtitleOffsetMs(999_000L))
        assertEquals(SUBTITLE_OFFSET_MIN_MS, clampSubtitleOffsetMs(-999_000L))
        assertEquals(9_500L, computeSubtitleEffectivePositionMs(videoPositionMs = 10_000L, offsetMs = +500L))
        assertEquals(10_100L, computeSubtitleEffectivePositionMs(videoPositionMs = 10_000L, offsetMs = -100L))
        assertEquals(0L, computeSubtitleEffectivePositionMs(videoPositionMs = 200L, offsetMs = +500L))

        val baseRendererUs = MEDIA3_RENDERER_TIMESTAMP_OFFSET_US + 10_000_000L // 10.0s
        assertEquals(
            MEDIA3_RENDERER_TIMESTAMP_OFFSET_US + 9_500_000L,
            computeSubtitleEffectiveRendererPositionUs(baseRendererUs, +500L),
        )
        assertEquals(
            MEDIA3_RENDERER_TIMESTAMP_OFFSET_US + 10_100_000L,
            computeSubtitleEffectiveRendererPositionUs(baseRendererUs, -100L),
        )
        assertEquals(
            MEDIA3_RENDERER_TIMESTAMP_OFFSET_US,
            computeSubtitleEffectiveRendererPositionUs(MEDIA3_RENDERER_TIMESTAMP_OFFSET_US + 100_000L, +500L),
        )

        assertEquals("0.0s（同步）", formatSubtitleOffsetLabel(0L))
        assertEquals("+0.5s（延后）", formatSubtitleOffsetLabel(500L))
        assertEquals("-0.1s（提前）", formatSubtitleOffsetLabel(-100L))
    }

    // [F11] 按剧集记忆音轨 / 字幕轨 / 倍速 / 画幅键解析与跨集字幕组签名匹配
    @Test
    fun seriesPreferenceKeyAndCrossEpisodeSubtitleMatcherPreserveFansubAndVariantChoice() {
        val ep1 = LibraryItem("e1", "第1集", ItemType.EPISODE, seriesId = "show-42", parentIndexNumber = 1, indexNumber = 1)
        val ep2Season2 = LibraryItem("e25", "第1集", ItemType.EPISODE, seriesId = "show-42", parentIndexNumber = 2, indexNumber = 1)
        val movie = LibraryItem("m9", "铃芽之旅", ItemType.MOVIE)

        assertEquals("series:show-42", resolveSeriesPreferenceKey(ep1))
        assertEquals(resolveSeriesPreferenceKey(ep1), resolveSeriesPreferenceKey(ep2Season2))
        assertEquals("item:m9", resolveSeriesPreferenceKey(movie))

        val ep2SubCandidates = listOf(
            SubtitleTrackCandidate(index = 0, language = "chi", label = "Sakurato.Frieren.S01E02.CHS.ass", isExternal = false),
            SubtitleTrackCandidate(index = 1, language = "chi", label = "Sakurato.Frieren.S01E02.CHT.ass", isExternal = false),
            SubtitleTrackCandidate(index = 2, language = "chi", label = "Nekomoe.Frieren.02.JPSC.ass", isExternal = true),
        )
        // 第 1 集选了内封繁体 CHT -> 第 2 集精准命中 index 1（绝不误选简体 index 0）
        val rememberedCht = PreferredSubtitleSpec(
            disabled = false,
            language = "chi",
            label = "Sakurato.Frieren.S01E01.CHT.ass",
            isExternal = false,
        )
        assertEquals(1, matchPreferredSubtitleTrackIndex(ep2SubCandidates, rememberedCht))

        // 第 1 集选了外挂猫萌简日 -> 第 2 集剥离集号后精准命中 index 2
        val rememberedExtFansub = PreferredSubtitleSpec(
            disabled = false,
            language = "chi",
            label = "Nekomoe.Frieren.01.JPSC.ass",
            isExternal = true,
        )
        assertEquals(2, matchPreferredSubtitleTrackIndex(ep2SubCandidates, rememberedExtFansub))

        val row = SeriesPlaybackPreference(
            serverId = "s1",
            seriesKey = "series:show-42",
            audioLanguage = "jpn",
            audioCodec = "FLAC",
            audioChannels = 2,
            audioOrderIndex = 1,
            subtitleDisabled = true,
            playbackSpeed = 1.25f,
            aspectMode = "ZOOM",
        )
        assertEquals("jpn", row.toPreferredAudioSpec()?.language)
        assertTrue(row.toPreferredSubtitleSpec()?.disabled == true)
    }

    // [F15] 章节列表规范化、当前所处章节判定与时间格式化
    @Test
    fun chapterHelpersSortComputeBoundsMapMarkersAndResolveActiveIndex() {
        assertFalse(hasNavigableChapters(emptyList()))
        assertFalse(hasNavigableChapters(listOf(MediaChapter(name = "Part 1", startMs = 0L))))
        assertTrue(hasNavigableChapters(listOf(MediaChapter(name = "Intro", startMs = 85_000L))))
        assertTrue(
            hasNavigableChapters(
                listOf(
                    MediaChapter(name = "A", startMs = 0L),
                    MediaChapter(name = "B", startMs = 90_000L),
                ),
            ),
        )

        val rawChapters = listOf(
            MediaChapter(name = "  ", startMs = 90_000L, markerType = "IntroStart"),
            MediaChapter(name = "冷开场", startMs = 0L, markerType = "RecapStart"),
            MediaChapter(name = "ED & 预告", startMs = 1_320_000L, markerType = "CreditsStart"),
            MediaChapter(name = "正片 A Part", startMs = 180_000L, markerType = null),
        )
        val display = buildDisplayChapters(rawChapters, durationMs = 1_440_000L)
        assertEquals(4, display.size)

        assertEquals(0, display[0].index)
        assertEquals("冷开场", display[0].title)
        assertEquals(0L, display[0].startMs)
        assertEquals(90_000L, display[0].endMs)
        assertEquals("前情", display[0].markerBadge)

        assertEquals(1, display[1].index)
        assertEquals("章节 2", display[1].title)
        assertEquals(90_000L, display[1].startMs)
        assertEquals(180_000L, display[1].endMs)
        assertEquals("片头", display[1].markerBadge)

        assertEquals(2, display[2].index)
        assertEquals("正片 A Part", display[2].title)
        assertEquals(180_000L, display[2].startMs)
        assertEquals(1_320_000L, display[2].endMs)
        assertNull(display[2].markerBadge)

        assertEquals(3, display[3].index)
        assertEquals("ED & 预告", display[3].title)
        assertEquals(1_320_000L, display[3].startMs)
        assertEquals(1_440_000L, display[3].endMs)
        assertEquals("片尾", display[3].markerBadge)

        assertEquals(0, resolveActiveChapterIndex(display, 0L))
        assertEquals(0, resolveActiveChapterIndex(display, 89_999L))
        assertEquals(1, resolveActiveChapterIndex(display, 90_000L))
        assertEquals(2, resolveActiveChapterIndex(display, 600_000L))
        assertEquals(3, resolveActiveChapterIndex(display, 1_500_000L))
        assertEquals(-1, resolveActiveChapterIndex(emptyList(), 10_000L))

        val delayedStart = buildDisplayChapters(listOf(MediaChapter(name = "OP", startMs = 30_000L)))
        assertEquals(-1, resolveActiveChapterIndex(delayedStart, 12_000L))
        assertEquals(0, resolveActiveChapterIndex(delayedStart, 30_000L))

        assertEquals("00:00", formatChapterTimestamp(0L))
        assertEquals("01:30", formatChapterTimestamp(90_000L))
        assertEquals("1:02:15", formatChapterTimestamp(3_735_000L))
    }

    @Test
    fun distinctEpisodeTitleAndCoilLogRedactionEliminateDuplicateEpisodeEyebrowAndApiKeys() {
        val dupCn = LibraryItem("e34", "第 34 集", ItemType.EPISODE, seriesName = "趣趣知知鸟", parentIndexNumber = 1, indexNumber = 34)
        assertNull(dupCn.distinctEpisodeTitle())
        assertEquals("第 1 季 · 第 34 集", dupCn.formatEpisodeEyebrowText())

        val dupSeriesSe = LibraryItem("e34b", "趣趣知知鸟 S01E34", ItemType.EPISODE, seriesName = "趣趣知知鸟", parentIndexNumber = 1, indexNumber = 34)
        assertNull(dupSeriesSe.distinctEpisodeTitle())
        assertEquals("第 1 季 · 第 34 集", dupSeriesSe.formatEpisodeEyebrowText())

        val prefixedRealTitle = LibraryItem("e34c", "趣趣知知鸟 S01E34 红色气球", ItemType.EPISODE, seriesName = "趣趣知知鸟", parentIndexNumber = 1, indexNumber = 34)
        assertEquals("红色气球", prefixedRealTitle.distinctEpisodeTitle())
        assertEquals("第 1 季 · 第 34 集 · 红色气球", prefixedRealTitle.formatEpisodeEyebrowText())

        val normalTitle = LibraryItem("e58", "西都", ItemType.EPISODE, seriesName = "药屋少女的呢喃", parentIndexNumber = 1, indexNumber = 58)
        assertEquals("西都", normalTitle.distinctEpisodeTitle())
        assertEquals("第 1 季 · 第 58 集 · 西都", normalTitle.formatEpisodeEyebrowText())

        val numericRealTitle = LibraryItem("e5", "2049", ItemType.EPISODE, seriesName = "科幻剧", parentIndexNumber = 1, indexNumber = 5)
        assertEquals("2049", numericRealTitle.distinctEpisodeTitle())
        assertEquals("第 1 季 · 第 5 集 · 2049", numericRealTitle.formatEpisodeEyebrowText())

        val noisyReleaseOnly = LibraryItem(
            id = "e38",
            name = "庆余年 S01E38 1080p WEB-DL H265.mkv",
            type = ItemType.EPISODE,
            seriesName = "庆余年",
            parentIndexNumber = 1,
            indexNumber = 38,
        )
        assertNull(noisyReleaseOnly.distinctEpisodeTitle())
        assertEquals("S1:E38", noisyReleaseOnly.cardSubtitleText())

        val noisyWithRealTitle = LibraryItem(
            id = "e38b",
            name = "庆余年.S01E38.大东山之战.2160p.HDR.WEB-DL.mkv",
            type = ItemType.EPISODE,
            seriesName = "庆余年",
            parentIndexNumber = 1,
            indexNumber = 38,
        )
        assertEquals("大东山之战", noisyWithRealTitle.distinctEpisodeTitle())
        assertEquals("S1:E38 - 大东山之战", noisyWithRealTitle.cardSubtitleText())

        val rawCoilLog = "RealImageLoader: 🚨 Failed - https://emby.example/emby/Users/u1/Images/Primary?maxWidth=128&quality=85&api_key=secret999"
        val sanitized = app.cineark.tv.core.crash.CrashHandler.sanitizeCrashText(rawCoilLog)
        assertFalse(sanitized.contains("secret999"))
        assertTrue(sanitized.contains("api_key=[REDACTED]"))
    }

    @Test
    fun userDocRouteProbeVerifiesPhysicalServerIdAndCrossEpisodeAudioAvoidsWrongForeignDub() = runBlocking {
        // 1) 非管理员账号：/System/Info/Public 被 WAF 403 且 /System/Info 返回 403，回退 /Users/{uid} 时仍须校验 ServerId
        val http = mockHttp { req ->
            val host = req.url.host
            val path = req.url.encodedPath
            when {
                path.endsWith("/System/Info/Public") -> 403 to "<html>WAF</html>"
                path.endsWith("/System/Info") -> 403 to """{"Error":"AdminRequired"}"""
                host == "ok.pub.test" && path.endsWith("/emby/Users/u-1") ->
                    200 to """{"Id":"u-1","Name":"tester","ServerId":"phys-888"}"""
                host == "spoof.pub.test" && path.endsWith("/emby/Users/u-1") ->
                    200 to """{"Id":"u-1","Name":"tester","ServerId":"phys-spoofed"}"""
                else -> 404 to "{}"
            }
        }
        val srv = MediaServer(
            id = "acc-nonadmin",
            name = "非管公益服",
            baseUrl = "https://ok.pub.test",
            defaultBaseUrl = "https://ok.pub.test",
            type = ServerType.EMBY,
            accessToken = "tok-user",
            userId = "u-1",
        )
        val okProbe = ServerRouteFailover.probeSavedRouteHealth(http, srv, "https://ok.pub.test", "phys-888", "dev-1")
        assertTrue(okProbe.reachable)
        assertFalse(okProbe.identityMismatch)

        val spoofProbe = ServerRouteFailover.probeSavedRouteHealth(http, srv, "https://spoof.pub.test", "phys-888", "dev-1")
        assertTrue(spoofProbe.reachable)
        assertTrue("回退 /Users/{uid} 时必须拦截物理 ServerId 不匹配的串号线路", spoofProbe.identityMismatch)

        // 2) 跨集音轨记忆：第 1 集记忆了国语配音（zh + AAC 2ch, idx 1），第 2 集仅有日语 FLAC 2ch 与英语 AAC 2ch 时绝不能误切英语
        val rememberedZhPref = SeriesPlaybackPreference(
            serverId = "s1",
            seriesKey = "series:anime-1",
            audioLanguage = "chi",
            audioCodec = "AAC",
            audioChannels = 2,
            audioOrderIndex = 1,
        ).toPreferredAudioSpec()!!
        val ep2NoZhTracks = listOf(
            AudioTrackMatchCandidate(flatIndex = 0, language = "jpn", channels = 2, codecLabel = "FLAC"),
            AudioTrackMatchCandidate(flatIndex = 1, language = "eng", channels = 2, codecLabel = "AAC"),
        )
        assertNull(
            "下一集缺失所记忆语种时应回退默认原声而非误选同编码外语配音",
            matchExoAudioTrackIndex(ep2NoZhTracks, rememberedZhPref),
        )
        val ep3WithZhTracks = ep2NoZhTracks + AudioTrackMatchCandidate(flatIndex = 2, language = "zh-CN", channels = 2, codecLabel = "FLAC")
        assertEquals(2, matchExoAudioTrackIndex(ep3WithZhTracks, rememberedZhPref))
    }

    @Test
    fun overviewMediaSpecChapterBackActionAndDanmakuFiltersBehaveCleanly() {
        val rawJson = Json.parseToJsonElement(
            """
            {
              "Id": "m-spec-1",
              "Name": "葬送的芙莉莲",
              "Type": "Movie",
              "MediaSources": [
                {
                  "Id": "ms-1",
                  "Name": "",
                  "Path": "/mnt/media/anime/Frieren.2023.2160p.DV.P81.HEVC.mkv",
                  "Container": "mkv",
                  "Size": 4512345678,
                  "Bitrate": 38600000,
                  "MediaStreams": [
                    {
                      "Type": "Video",
                      "Index": 0,
                      "Codec": "hevc",
                      "Profile": "Main 10",
                      "Level": 153,
                      "Width": 3840,
                      "Height": 2160,
                      "RealFrameRate": 23.976,
                      "BitDepth": 10,
                      "BitRate": 34200000,
                      "VideoRange": "HDR",
                      "VideoRangeType": "DOVIWithHDR10",
                      "DvProfile": 8,
                      "ColorSpace": "bt2020nc"
                    },
                    {
                      "Type": "Audio",
                      "Index": 1,
                      "Language": "jpn",
                      "DisplayTitle": "日语 FLAC 5.1",
                      "Codec": "flac",
                      "Channels": 6,
                      "ChannelLayout": "5.1",
                      "SampleRate": 48000,
                      "BitRate": 1850000,
                      "IsDefault": true
                    },
                    {
                      "Type": "Subtitle",
                      "Index": 2,
                      "Language": "chi",
                      "Title": "简日双语",
                      "Codec": "ass",
                      "IsExternal": false,
                      "IsDefault": true
                    },
                    {
                      "Type": "Subtitle",
                      "Index": 3,
                      "Language": "chi",
                      "Title": "繁日双语",
                      "Codec": "srt",
                      "IsExternal": true,
                      "IsForced": false
                    }
                  ]
                }
              ]
            }
            """.trimIndent(),
        ).jsonObject
        val parser = LibraryItemParser("https://emby.example.com", "tok123", emby = true)
        val parsed = parser.mapItem(rawJson)
        val ver = parsed.mediaVersions.single()
        assertEquals("4K", ver.name)
        assertEquals("Frieren.2023.2160p.DV.P81.HEVC.mkv", ver.fileName)
        assertEquals(3840, ver.videoWidth)
        assertEquals(2160, ver.videoHeight)
        assertEquals(10, ver.videoBitDepth)
        assertEquals(34_200_000L, ver.videoBitrate)
        assertEquals(1_850_000L, ver.audioTracks.single().bitrate)
        assertEquals(2, ver.subtitleTracks.size)

        val namelessParsed = parser.mapItem(
            Json.parseToJsonElement("""{"Id":"m-empty","Name":"无名片源","Type":"Movie","MediaSources":[{"Id":"ms-0","Name":""}]}""").jsonObject,
        )
        assertEquals("默认片源", namelessParsed.mediaVersions.single().name)

        val spec = formatDetailsMediaInfo(parsed, ver)
        assertNotNull(spec)
        assertEquals("Frieren.2023.2160p.DV.P81.HEVC.mkv", spec!!.fileName)
        assertTrue(spec.filePath?.contains("/mnt/media/anime/") == true)
        assertTrue(spec.summaryPill?.contains("MKV") == true)
        assertTrue(spec.videoTiles.any { it.label == "分辨率" && it.value.contains("3840×2160") })
        assertTrue(spec.videoTiles.any { it.label == "帧率 / 色深" && it.value.contains("10-bit") })
        assertEquals(1, spec.audioTracks.size)
        assertTrue(spec.audioTracks.single().subtitleLine.contains("48 kHz"))
        assertEquals(2, spec.subtitleTracks.size)
        assertFalse(spec.subtitleTracks[0].isExternal)
        assertTrue(spec.subtitleTracks[1].isExternal)

        // 章节下拉抽屉返回键分层
        assertEquals(
            PlayerBackAction.CLOSE_CHAPTERS,
            resolvePlayerBackAction(
                hasPanelSub = false,
                hasPanel = false,
                episodeDrawerVisible = false,
                infoHudVisible = false,
                seekPreviewActive = false,
                osdVisible = false,
                chapterDrawerVisible = true,
            ),
        )

        // 弹幕位置/彩色屏蔽与同屏密度上限
        val topDm = Danmaku(id = "d-top", text = "顶部弹幕", timeMs = 100L, durationMs = 5_000L, mode = DanmakuMode.TOP, color = 0xFFFFFF)
        val bottomDm = Danmaku(id = "d-bot", text = "底部弹幕", timeMs = 100L, durationMs = 5_000L, mode = DanmakuMode.BOTTOM, color = 0xFFFFFF)
        val colorDm = Danmaku(id = "d-col", text = "彩色弹幕", timeMs = 100L, durationMs = 5_000L, mode = DanmakuMode.ROLLING, color = 0xFF3366)
        val whiteDm = Danmaku(id = "d-wht", text = "白色弹幕", timeMs = 100L, durationMs = 5_000L, mode = DanmakuMode.ROLLING, color = 0xFFFFFF)
        val filterCfg = DanmakuConfig(blockTop = true, blockBottom = true, blockColor = true, maxScreenCount = 5)
        assertTrue(isDanmakuBlocked(topDm, filterCfg))
        assertTrue(isDanmakuBlocked(bottomDm, filterCfg))
        assertTrue(isDanmakuBlocked(colorDm, filterCfg))
        assertFalse(isDanmakuBlocked(whiteDm, filterCfg))

        val ctx = DanmakuContext(filterCfg)
        ctx.loadDanmaku(
            (1..20).map { idx ->
                Danmaku(id = "d-$idx", text = "滚动$idx", timeMs = idx * 10L, durationMs = 5_000L, mode = DanmakuMode.ROLLING, color = 0xFFFFFF)
            } + listOf(topDm, bottomDm, colorDm),
        )
        ctx.update(500L, 16L, 1920, 1080)
        assertTrue("清爽密度上限应限制在屏弹幕条数 <= 5", ctx.pendingDrawOps.size in 1..5)
    }

    @Test
    fun distinctMediaInfoVersionLabelsDisambiguateSameResolutionVersions() {
        val sameResDiffRange = formatDistinctMediaInfoVersionLabels(
            listOf(
                MediaVersion(id = "v1", name = "Demo.2160p.DV.mkv", resolution = "4K", videoRange = "DOVI", dvProfile = "8.1", bitrate = 24_000_000L),
                MediaVersion(id = "v2", name = "Demo.2160p.HDR.mkv", resolution = "4K", videoRange = "HDR10", bitrate = 18_000_000L),
            ),
        )
        assertEquals(2, sameResDiffRange.distinct().size)
        assertTrue(sameResDiffRange[0].contains("DV") || sameResDiffRange[0].contains("杜比"))
        assertTrue(sameResDiffRange[1].contains("HDR10"))

        val sameResDiffBitrate = formatDistinctMediaInfoVersionLabels(
            listOf(
                MediaVersion(id = "v1", name = "Movie.2024.4K.mkv", resolution = "4K", bitrate = 32_000_000L, sizeBytes = 25L * 1024 * 1024 * 1024),
                MediaVersion(id = "v2", name = "Movie.2024.4K.mkv", resolution = "4K", bitrate = 12_000_000L, sizeBytes = 9L * 1024 * 1024 * 1024),
            ),
        )
        assertEquals(2, sameResDiffBitrate.distinct().size)
        assertTrue(sameResDiffBitrate[0].contains("32.0 Mbps"))
        assertTrue(sameResDiffBitrate[1].contains("12.0 Mbps"))

        val twinVersions = formatDistinctMediaInfoVersionLabels(
            listOf(
                MediaVersion(id = "v1", name = "Same", resolution = "1080p"),
                MediaVersion(id = "v2", name = "Same", resolution = "1080p"),
            ),
        )
        assertEquals(listOf("1080p #1", "1080p #2"), twinVersions)
    }

    @Test
    fun streamingHttpClientStripsLeakedTokenWithoutServerOriginAndHonorsAllowInsecureHttp() {
        MockWebServer().use { origin ->
            MockWebServer().use { cdn ->
                // 即使 serverOriginUrl 为 null（如背景预告片场景），也应从 primaryUrl/primaryHostHeaders 提取令牌并在跨源 302 时剥离
                val leakedDirect = cdn.url("/trailer.mp4?api_key=origin-secret-tok&sign=a%2Bb%3Dc")
                origin.enqueue(MockResponse().setResponseCode(302).setHeader("Location", leakedDirect))
                cdn.enqueue(MockResponse().setResponseCode(200).setBody("MP4"))
                val trailerOriginUrl = origin.url("/emby/Videos/12/stream.mp4?Static=true&api_key=origin-secret-tok")
                val client = createStreamingHttpClient(
                    baseClient = OkHttpClient.Builder().proxy(Proxy.NO_PROXY).build(),
                    primaryUrl = trailerOriginUrl.toString(),
                    primaryHostHeaders = mapOf("X-Emby-Token" to "origin-secret-tok"),
                    activePlayback = false,
                    serverOriginUrl = null,
                    serverAuthHeaders = emptyMap(),
                )
                client.newCall(Request.Builder().url(trailerOriginUrl).build()).execute().use { resp ->
                    assertEquals(200, resp.code)
                }
                origin.takeRequest()
                val cdnReq = cdn.takeRequest()
                assertNull("跨源 302 不得携带 X-Emby-Token 请求头", cdnReq.getHeader("X-Emby-Token"))
                assertFalse("跨源 302 URL 不得泄露原服 api_key", cdnReq.path.orEmpty().contains("origin-secret-tok"))
                assertTrue("跨源网盘签名参数必须保留零重编码", cdnReq.path.orEmpty().contains("sign=a%2Bb%3Dc"))
            }
        }

        // allowInsecureHttp = false 时经代理访问非白名单公网明文必须被拦下
        MockWebServer().use { proxy ->
            val strictClient = createStreamingHttpClient(
                baseClient = OkHttpClient.Builder()
                    .proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress(proxy.hostName, proxy.port)))
                    .restrictCleartextToLan()
                    .build(),
                primaryUrl = "http://pub-unlisted.example.invalid/stream.mkv",
                primaryHostHeaders = emptyMap(),
                activePlayback = true,
                allowInsecureHttp = false,
            )
            assertThrows(ProtocolException::class.java) {
                strictClient.newCall(Request.Builder().url("http://pub-unlisted.example.invalid/stream.mkv").build()).execute().close()
            }
        }
    }

    @Test
    fun parseExternalSubtitlesIgnoresExternalAudioStreams() {
        val sourceJson = Json.parseToJsonElement(
            """{
                "Id":"src-1",
                "MediaStreams":[
                    {"Type":"Audio","IsExternal":true,"Index":1,"Codec":"aac","Language":"jpn","DisplayTitle":"外挂日语评论音轨","DeliveryUrl":"/Videos/m1/src-1/Audio/1/Stream.aac"},
                    {"Type":"Subtitle","IsExternal":true,"Index":2,"Codec":"srt","Language":"chi","DisplayTitle":"简体中文外挂","DeliveryUrl":"/Videos/m1/src-1/Subtitles/2/Stream.srt"},
                    {"Type":"Subtitle","IsExternal":false,"Index":3,"Codec":"ass","Language":"chi","DisplayTitle":"内封特效字幕"}
                ]
            }""",
        ).jsonObject
        val parsed = parseExternalSubtitlesFromMediaSource(
            source = sourceJson,
            itemId = "m1",
            srcId = "src-1",
            baseUrl = "https://emby.test",
            apiRoot = "https://emby.test/emby",
            token = "tok",
        )
        assertEquals(listOf(2), parsed.map { it.index })
        assertEquals("简体中文外挂", parsed.single().title)
        assertEquals("srt", parsed.single().codec)
    }

    @Test
    fun probeRouteIdentityMarksHiddenPublicIdAsUnverifiedAndMalformedUrlAsInvalid() = runBlocking {
        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                when (req.url.host) {
                    "privacy.pub.test" -> Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body("""{"ServerName":"PrivacyEmby","ProductName":"Emby Server","Version":"4.8.0"}""".toResponseBody("application/json".toMediaType()))
                        .build()
                    "wrong-id.pub.test" -> Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body("""{"Id":"other-srv-id","ServerName":"Other","ProductName":"Emby Server"}""".toResponseBody("application/json".toMediaType()))
                        .build()
                    else -> Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(404)
                        .message("Not Found")
                        .body("".toResponseBody("text/plain".toMediaType()))
                        .build()
                }
            }
            .build()

        val hiddenProbe = ServerRouteFailover.probeRouteIdentity(
            http = http,
            rawUrl = "https://privacy.pub.test",
            expectedType = ServerType.EMBY,
            expectedPhysicalServerId = "phys-expected",
            deviceId = "dev-1",
        )
        assertTrue(hiddenProbe.reachable)
        assertFalse("隐藏 Id 不应误判为硬性 identityMismatch", hiddenProbe.identityMismatch)
        assertTrue("隐藏 Id 应标记为 identityUnverified 供二次确认", hiddenProbe.identityUnverified)
        assertFalse("未核验线路不得直接用于自动容灾", hiddenProbe.eligibleForFailover)

        val mismatchProbe = ServerRouteFailover.probeRouteIdentity(
            http = http,
            rawUrl = "https://wrong-id.pub.test",
            expectedType = ServerType.EMBY,
            expectedPhysicalServerId = "phys-expected",
            deviceId = "dev-1",
        )
        assertTrue("明确不匹配的物理 Id 仍须硬拦截", mismatchProbe.identityMismatch)
        assertFalse(mismatchProbe.identityUnverified)

        for (badUrl in listOf("http://", "https://", "ftp://bad.pub.test", "my nas:abc")) {
            val invalidProbe = ServerRouteFailover.probeRouteIdentity(
                http = http,
                rawUrl = badUrl,
                expectedType = ServerType.EMBY,
                expectedPhysicalServerId = "phys-expected",
                deviceId = "dev-1",
            )
            assertTrue("语法非法 URL ($badUrl) 必须标记 invalidUrl", invalidProbe.invalidUrl)
            assertFalse(invalidProbe.reachable)
            assertFalse(invalidProbe.eligibleForFailover)
        }
    }
}
