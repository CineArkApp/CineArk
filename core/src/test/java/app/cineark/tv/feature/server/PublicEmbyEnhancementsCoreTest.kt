package app.cineark.tv.feature.server

import app.cineark.tv.core.auth.model.ServerRoute
import app.cineark.tv.core.auth.store.db.ServerAccount
import app.cineark.tv.core.auth.store.db.ServerAccountDao
import app.cineark.tv.core.auth.store.db.ServerProfileUpdate
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.data.backup.BackupAccount
import app.cineark.tv.core.data.net.MediaNetworkPolicy
import app.cineark.tv.core.data.net.allowServerCleartextIf
import app.cineark.tv.core.data.net.restrictCleartextToLan
import app.cineark.tv.core.player.db.SeriesPlaybackPreference
import app.cineark.tv.feature.player.AudioTrackMatchCandidate
import app.cineark.tv.feature.player.MEDIA3_RENDERER_TIMESTAMP_OFFSET_US
import app.cineark.tv.feature.player.PreferredSubtitleSpec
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
            listOf("https://cf.example.com:2096", "http://cf.example.com:2096"),
            ServerAuthService.probeBaseUrlCandidates("cf.example.com:2096"),
        )
        assertEquals(
            listOf("https://nas.example.com:8443", "http://nas.example.com:8443"),
            ServerAuthService.probeBaseUrlCandidates("nas.example.com:8443"),
        )
        assertEquals(
            listOf("http://emby.example.com:8096"),
            ServerAuthService.probeBaseUrlCandidates("emby.example.com:8096"),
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
                    allowInsecureHttp = true,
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
            repo.addServerRoute("s-http", "二号线", "http://line2.example.com:8097", select = true)
            assertTrue(
                MediaNetworkPolicy.isOriginAllowedCleartext(
                    okhttp3.HttpUrl.Builder().scheme("http").host("line2.example.com").port(8097).build(),
                ),
            )
        }
    }

    // [F5] & [F6] NextUp 过滤缓存序列化与「谁在看」保号天数预警分级
    @Test
    fun filterNextUpDeduplicatesResumeAndKeepAliveWatchStatusGradesDaysAccurately() {
        val resumeEp = LibraryItem("ep-2", "第2集", ItemType.EPISODE, playbackPositionTicks = 500L, runTicks = 1000L)
        val playedEp = LibraryItem("ep-1", "第1集", ItemType.EPISODE, userDataPlayed = true)
        val movie = LibraryItem("m-1", "剧场版", ItemType.MOVIE)
        val nextEp = LibraryItem("ep-3", "第3集", ItemType.EPISODE)

        val filtered = filterNextUpItems(listOf(resumeEp, playedEp, movie, nextEp, nextEp), listOf(resumeEp))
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
}
