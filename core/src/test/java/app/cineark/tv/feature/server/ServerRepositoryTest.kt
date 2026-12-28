package app.cineark.tv.feature.server

import app.cineark.tv.core.auth.model.AccountAvatar
import app.cineark.tv.core.auth.store.db.ServerAccount
import app.cineark.tv.core.auth.store.db.ServerAccountDao
import app.cineark.tv.core.auth.store.db.ServerProfileUpdate
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.data.cache.CachePolicy
import app.cineark.tv.feature.server.jellyfin.JellyfinClient
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * ServerRepository 单元测试：内存 fake DAO + mock HTTP，验证登录分发 / 服务器列表映射。
 */
class ServerRepositoryTest {

    @Test
    fun restoreMatchesIdentityNotImportedForeignKeys() = runBlocking {
        val dao = FakeServerDao()
        val alice = ServerAccount(serverId = "legacy", userId = "a", name = "A", baseUrl = "https://host",
            type = ServerType.JELLYFIN, accessToken = "a", physicalServerId = "box")
        dao.upsert(alice)
        val bob = alice.copy(userId = "b", accessToken = "b", name = "B")
        dao.restoreAccounts(listOf(bob)) {}
        val localB = dao.rows.single { it.userId == "b" }.serverId
        assertTrue(localB != "legacy")
        dao.restoreAccounts(listOf(bob.copy(serverId = "different-device", baseUrl = "https://lan"))) {}
        assertEquals(2, dao.rows.size)
        assertEquals("a", dao.byServerId("legacy")?.accessToken)
        assertEquals("https://lan", dao.byServerId(localB)?.baseUrl)
        dao.restoreAccounts(listOf(alice.copy(physicalServerId = "another-box"))) {}
        assertEquals(3, dao.rows.size)
    }

    @Test
    fun discoveredServerIdIsNeverRecycledAsAccountId() = runBlocking {
        val dao = FakeServerDao()
        var user = "a"
        val repo = ServerRepository(dao, mockHttp {
            200 to """{"User":{"Id":"$user"},"AccessToken":"fake","ServerId":"physical"}"""
        })
        val discovered = MediaServer("physical", "box", "https://host", ServerType.EMBY)
        val a = repo.login(discovered, user, "")
        assertTrue(a.id != discovered.id)
        assertEquals(a.id, repo.login(discovered.copy(baseUrl = "https://other"), user, "").id)
        repo.removeByServerId(a.id)
        user = "b"
        val b = repo.login(discovered, user, "")
        assertTrue(b.id != a.id && b.id != discovered.id)
        assertEquals("physical", dao.rows.single().physicalServerId)
    }

    @Test
    fun rejectsDynamicMediaEndpointsAndAmbiguousStaticParameters() {
        fun allowed(path: String) = MediaBrowserApiClient.allowsOriginalMediaRequest("https://host$path".toHttpUrl())
        for (path in listOf(
            "/Videos/42/stream", "/emby/Videos//42/stream.ts?Static=false",
            "/Videos/42/stream?static=true&Static=false", "/Videos/audio/stream.mp4",
            "/jellyfin/Videos/42/master.m3u8", "/emby/videos%2F42%2Fhls1/main/000.ts",
            "/Audio/42/stream.mp3?TranscodingReasons=AudioCodecNotSupported", "/Videos/42/dash/1",
            "/Videos/42/stream.m3u8?static=true", "/Videos/42/stream?static=true&EnableTranscoding=true",
        )) assertFalse(path, allowed(path))
        assertTrue(allowed("/emby/Videos/42/stream.mkv?Static=True"))
        assertTrue(allowed("/Videos/42/src/Subtitles/1/Stream.srt"))
        assertTrue(allowed("/movie.mkv"))
    }

    @Test
    fun neitherServerEverUsesAReportedTranscodeEvenDuringPrefetch() = runBlocking {
        val bodies = mutableListOf<String>()
        val repo = ServerRepository(FakeServerDao(), mockHttp { request ->
            val buffer = okio.Buffer()
            request.body!!.writeTo(buffer)
            bodies.add(buffer.readUtf8())
            200 to """{"MediaSources":[{"Id":"v","SupportsDirectPlay":false,"SupportsDirectStream":false,
                "DirectStreamUrl":"/Videos/42/master.m3u8","TranscodingUrl":"/Videos/42/master.m3u8"}]}"""
        })
        for (type in ServerType.entries) {
            val server = MediaServer("account", "box", "https://host", type, userId = "user", accessToken = "fake")
            for (setup in listOf(true, false)) {
                val source = repo.playSource(server, "42", "v", forPlaybackSetup = setup)
                assertTrue(source.directPlay)
                assertTrue(source.streamUrl.contains("/Videos/42/stream?"))
                assertTrue(source.streamUrl.contains("static=true"))
            }
        }
        assertEquals(4, bodies.size)
        for (body in bodies) {
            assertTrue(body.contains("\"EnableTranscoding\":false"))
            assertTrue(body.contains("\"EnableDirectStream\":false"))
            assertTrue(body.contains("\"TranscodingProfiles\":[]"))
        }
    }

    /** 内存版 ServerAccountDao。 */
    private class FakeServerDao : ServerAccountDao {
        val rows = mutableListOf<ServerAccount>()
        private var nextId = 1L
        override suspend fun all(): List<ServerAccount> = rows.sortedByDescending { it.lastUsed }
        override suspend fun byServerId(serverId: String): ServerAccount? = rows.firstOrNull { it.serverId == serverId }
        override suspend fun active(): ServerAccount? = rows.maxByOrNull { it.lastUsed }
        override suspend fun upsert(account: ServerAccount): Long {
            val existing = rows.indexOfFirst { it.serverId == account.serverId }
            return if (existing >= 0) {
                rows[existing] = account.copy(id = rows[existing].id)
                rows[existing].id
            } else {
                val id = nextId++
                rows.add(account.copy(id = id))
                id
            }
        }
        override suspend fun delete(id: Long) { rows.removeAll { it.id == id } }
        override suspend fun deleteByServerId(serverId: String) { rows.removeAll { it.serverId == serverId } }
        override suspend fun updateProfileFields(profile: ServerProfileUpdate): Int {
            val i = rows.indexOfFirst { it.id == profile.id }
            if (i < 0) return 0
            rows[i] = rows[i].copy(name = profile.name, username = profile.username, avatarTag = profile.avatarTag)
            return 1
        }
        override suspend fun touch(id: Long, ts: Long) {
            val i = rows.indexOfFirst { it.id == id }
            if (i >= 0) rows[i] = rows[i].copy(lastUsed = ts)
        }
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

    @Test
    fun lateProfileSyncCannotRevertRouteLoginOrDeletion() = runBlocking {
        for (change in listOf("route", "login", "delete", "rename")) {
            val dao = FakeServerDao()
            val entered = CountDownLatch(1)
            val release = CountDownLatch(1)
            val repo = ServerRepository(dao, mockHttp { req ->
                if (req.url.encodedPath.endsWith("/Users/u")) {
                    entered.countDown()
                    release.await(5, TimeUnit.SECONDS)
                    200 to """{"Name":"remote","PrimaryImageTag":"remote-tag"}"""
                } else 200 to """{"ServerName":"Remote"}"""
            })
            repo.addServer(ServerAccount(serverId = "s", userId = "u", name = "https://jf.test",
                baseUrl = "https://jf.test", accessToken = "old", type = ServerType.JELLYFIN))
            val server = repo.servers().single()
            val sync = async(Dispatchers.IO) { repo.syncAccountProfile(server) }
            try {
                assertTrue(entered.await(5, TimeUnit.SECONDS))
                when (change) {
                    "route" -> repo.selectServerRoute("s", "https://route.test")
                    "login" -> dao.upsert(dao.all().single().copy(accessToken = "new"))
                    "delete" -> repo.removeByServerId("s")
                    "rename" -> repo.updateProfile("s", "Custom", "Local")
                }
            } finally {
                release.countDown()
            }
            val result = sync.await()
            val row = dao.byServerId("s")
            if (change == "rename") {
                assertEquals("Custom", result?.name)
                assertEquals("Local", row?.username)
                assertEquals("remote-tag", row?.avatarTag)
            } else {
                assertNull(change, result)
                assertTrue(row?.avatarTag.isNullOrEmpty())
                when (change) {
                    "route" -> assertEquals("https://route.test", row?.baseUrl)
                    "login" -> assertEquals("new", row?.accessToken)
                    "delete" -> assertNull(row)
                }
            }
        }
    }

    @Test
    fun jellyfinLoginPersistsTokenAndUserId() = runBlocking {
        val dao = FakeServerDao()
        val http = mockHttp {
            200 to """{"User":{"Id":"u-77"},"AccessToken":"tok-jf-1","ServerId":"srv-jf"}"""
        }
        val repo = ServerRepository(dao, http)
        val server = MediaServer(
            id = "srv-jf", name = "JF", baseUrl = "http://jf.local:8096",
            type = ServerType.JELLYFIN,
        )

        val logged = repo.login(server, "alice", "pw")

        assertEquals("u-77", logged.userId)
        assertEquals("tok-jf-1", logged.accessToken)
        assertEquals("alice", logged.username)
        assertEquals(1, dao.rows.size)
        assertEquals("tok-jf-1", dao.rows[0].accessToken)
        assertEquals("alice", dao.rows[0].username)
    }

    @Test
    fun embyLoginUsesEmbyAuthEndpoint() = runBlocking {
        val dao = FakeServerDao()
        var capturedUrl = ""
        val http = mockHttp { req ->
            capturedUrl = req.url.toString()
            200 to """{"User":{"Id":"u-emby"},"AccessToken":"tok-emby-1"}"""
        }
        val repo = ServerRepository(dao, http)
        val server = MediaServer(
            id = "srv-emby", name = "Emby", baseUrl = "http://emby.local:8096",
            type = ServerType.EMBY,
        )

        val logged = repo.login(server, "bob", "pw")

        assertTrue("应打到 AuthenticateByName：$capturedUrl", capturedUrl.endsWith("/Users/AuthenticateByName"))
        assertEquals("u-emby", logged.userId)
        assertEquals("tok-emby-1", logged.accessToken)
        assertEquals("bob", logged.username)
    }

    @Test
    fun reLoginUpdatesExistingRowInsteadOfDuplicating() = runBlocking {
        val dao = FakeServerDao()
        dao.upsert(
            ServerAccount(
                serverId = "srv-jf", userId = "new-u", name = "JF",
                baseUrl = "http://jf.local:8096", accessToken = "old-tok", type = ServerType.JELLYFIN,
            )
        )
        val http = mockHttp {
            200 to """{"User":{"Id":"new-u"},"AccessToken":"new-tok","ServerId":"srv-jf"}"""
        }
        val repo = ServerRepository(dao, http)
        val server = MediaServer(
            id = "srv-jf", name = "JF", baseUrl = "http://jf.local:8096",
            type = ServerType.JELLYFIN,
        )

        val logged = repo.login(server, "alice", "pw2")

        assertEquals("同服务器同一用户重登不应新增行", 1, dao.rows.size)
        assertEquals("new-u", logged.userId)
        assertEquals("new-tok", logged.accessToken)
    }

    @Test
    fun differentUsersOnOneDiscoveredServerGetSeparateStableAccountIds() = runBlocking {
        val dao = FakeServerDao()
        var user = "alice"
        val repo = ServerRepository(dao, mockHttp {
            200 to """{"User":{"Id":"$user"},"AccessToken":"token-$user","ServerId":"same"}"""
        })
        val server = MediaServer("same", "JF", "http://jf.local:8096", ServerType.JELLYFIN)
        val first = repo.login(server, user, "")
        user = "bob"
        val second = repo.login(server, user, "")
        assertTrue(first.id != second.id)
        assertEquals(second.id, repo.login(server, user, "").id)
        assertEquals(2, dao.rows.size)
        assertEquals("alice", dao.byServerId(first.id)?.userId)
        assertEquals("bob", dao.byServerId(second.id)?.userId)
    }

    @Test
    fun serversMapsRowsOrderedByLastUsed() = runBlocking {
        val dao = FakeServerDao()
        dao.upsert(
            ServerAccount(
                serverId = "s1", userId = "", name = "Old", baseUrl = "http://a",
                accessToken = "", type = ServerType.JELLYFIN, lastUsed = 100,
            )
        )
        dao.upsert(
            ServerAccount(
                serverId = "s2", userId = "", name = "New", baseUrl = "http://b",
                accessToken = "", type = ServerType.EMBY, lastUsed = 900,
            )
        )
        val repo = ServerRepository(dao, OkHttpClient())

        val servers = repo.servers()
        val active = repo.activeServer()

        assertEquals(2, servers.size)
        assertEquals("最近使用应排前", "New", servers[0].name)
        assertEquals("New", active?.name)
        assertNull(repo.activeServer()?.let { if (it.name == "Old") it else null })
    }

    @Test
    fun updateProfileRouteAndPromotePersistToDao() = runBlocking {
        val dao = FakeServerDao()
        dao.upsert(
            ServerAccount(
                serverId = "s1", userId = "u1", name = "OldName", baseUrl = "http://old:8096",
                accessToken = "t1", type = ServerType.EMBY, lastUsed = 100, username = "oldUser",
            )
        )
        dao.upsert(
            ServerAccount(
                serverId = "s2", userId = "u2", name = "Second", baseUrl = "http://two:8096",
                accessToken = "t2", type = ServerType.JELLYFIN, lastUsed = 500, username = "u2",
            )
        )
        val repo = ServerRepository(dao, OkHttpClient())

        val prof = repo.updateProfile("s1", "家庭媒体库", "demo_user")
        assertEquals("家庭媒体库", prof?.name)
        assertEquals("demo_user", prof?.username)

        val routed = repo.updateBaseUrl("s1", "https://fast.example.com:443/")
        assertEquals("https://fast.example.com:443", routed?.baseUrl)

        repo.promoteToTop("s1")
        assertEquals("s1", repo.servers().first().id)
    }

    @Test
    fun updateProfileWithAvatarAndMultiRouteCrudPersistCorrectly() = runBlocking {
        val dao = FakeServerDao()
        dao.upsert(
            ServerAccount(
                serverId = "s1", userId = "u1", name = "家里服", baseUrl = "http://192.168.1.10:8096",
                accessToken = "t1", type = ServerType.JELLYFIN, lastUsed = 100, username = "alice",
            ),
        )
        val repo = ServerRepository(dao, OkHttpClient())

        // 保存 Emoji 头像覆盖
        val withEmoji = repo.updateProfile(
            serverId = "s1",
            displayName = "客厅电视",
            username = "小王",
            avatarOverride = AccountAvatar.Emoji("🎬", 0xFFF5A623L),
            updateAvatar = true,
        )
        assertEquals("客厅电视", withEmoji?.name)
        assertEquals("小王", withEmoji?.username)
        assertTrue(withEmoji?.avatarUrl?.startsWith("cineark-emoji://avatar") == true)

        // 仅改名字不覆盖已有头像
        val keepAvatar = repo.updateProfile("s1", "卧室", "小王2")
        assertEquals("卧室", keepAvatar?.name)
        assertTrue(keepAvatar?.avatarUrl?.startsWith("cineark-emoji://avatar") == true)

        // 重置为默认头像
        val resetAvatar = repo.updateProfile("s1", "卧室", "小王2", avatarOverride = null, updateAvatar = true)
        assertNull(resetAvatar?.avatarOverride)
        assertTrue(resetAvatar?.avatarUrl?.contains("/Users/u1/Images/Primary") == true)

        // 多线路新增、切换回默认、编辑、删除
        val added = repo.addServerRoute("s1", "公网反代", "nas.example.com:8443", select = true)!!
        assertEquals("http://nas.example.com:8443", added.baseUrl)
        assertEquals("http://192.168.1.10:8096", added.defaultBaseUrl)
        assertEquals(1, added.routes.size)

        val routeId = added.routes.first().id
        val backToDefault = repo.selectServerRoute("s1", null)!!
        assertEquals("http://192.168.1.10:8096", backToDefault.baseUrl)
        assertNull(backToDefault.selectedRouteUrl)

        val selectedCustom = repo.selectServerRoute("s1", "http://nas.example.com:8443")!!
        assertEquals("http://nas.example.com:8443", selectedCustom.baseUrl)

        val edited = repo.updateServerRoute("s1", routeId, "高速专线", "https://fast.example.com")!!
        assertEquals("https://fast.example.com", edited.baseUrl)
        assertEquals("高速专线", edited.routes.first().name)

        val deleted = repo.deleteServerRoute("s1", routeId)!!
        assertTrue(deleted.routes.isEmpty())
        assertEquals("http://192.168.1.10:8096", deleted.baseUrl)
        assertNull(deleted.selectedRouteUrl)
    }

    @Test
    fun detectServerSkipsRedundantRequestsButKeepsFallback() = runBlocking {
        val paths = mutableListOf<String>()
        var product = "Jellyfin Server"
        var prefixStatus = 200
        val repo = ServerRepository(FakeServerDao(), mockHttp { req ->
            paths += req.url.encodedPath
            if (req.url.encodedPath.startsWith("/emby/")) prefixStatus to "{}"
            else 200 to """{"ProductName":"$product"}"""
        })
        val base = "https://server.test"
        assertEquals(ServerType.JELLYFIN, repo.detectServerType(base))
        product = "Emby Server"
        assertEquals(ServerType.EMBY, repo.detectServerType(base))
        assertEquals(listOf("/System/Info/Public", "/System/Info/Public"), paths)
        product = "unknown"
        assertEquals(ServerType.EMBY, repo.detectServerType(base))
        assertEquals("/emby/System/Info/Public", paths.last())
        prefixStatus = 404
        assertEquals(ServerType.JELLYFIN, repo.detectServerType(base))
    }

    @Test
    fun malformedNativeSegmentsDoNotTriggerLegacyProbesOrCacheEmptyResults() = runBlocking {
        val server = MediaServer("s", "JF", "https://jf.test", ServerType.JELLYFIN, "tok", "u")
        val hits = AtomicInteger()
        val repo = ServerRepository(FakeServerDao(), mockHttp {
            when (hits.incrementAndGet()) {
                1 -> 200 to "<html>Proxy error</html>"
                2 -> 200 to """{"error":"unavailable"}"""
                else -> 200 to """{"Items":[{"Type":"Intro","StartTicks":10000000,"EndTicks":900000000}]}"""
            }
        })
        repeat(2) { assertTrue(repo.mediaSegments(server, "episode").isEmpty()) }
        repeat(2) { assertEquals(1, repo.mediaSegments(server, "episode").size) }
        assertEquals(3, hits.get())
    }

    @Test
    fun validEmptySeasonAndEpisodeListsAreReused() = runBlocking {
        val server = MediaServer("s", "JF", "https://jf.test", ServerType.JELLYFIN, "tok", "u")
        val hits = AtomicInteger()
        val repo = ServerRepository(FakeServerDao(), mockHttp {
            hits.incrementAndGet()
            200 to """{"Items":[]}"""
        })
        repeat(2) {
            assertTrue(repo.seasons(server, "show").isEmpty())
            assertTrue(repo.episodes(server, "season", "show").isEmpty())
            assertTrue(repo.userViews(server).isEmpty())
            assertEquals(4, hits.get())
        }
    }

    @Test
    fun concurrentLibraryReadsShareOnlyIdenticalInFlightRequests() = runBlocking {
        val gate = CountDownLatch(1)
        val calls = AtomicInteger()
        val server = MediaServer("s", "JF", "https://jf.test", ServerType.JELLYFIN, "Aa", "u")
        val repo = ServerRepository(FakeServerDao(), mockHttp {
            calls.incrementAndGet()
            gate.await(10, TimeUnit.SECONDS)
            200 to """{"Items":[{"Id":"m","Type":"Movie","Name":"Movie"}],"TotalRecordCount":1}"""
        })
        val batch = List(160) { index ->
            async(start = CoroutineStart.UNDISPATCHED) {
                when (index % 10) {
                    0 -> repo.browse(server, limit = 100)
                    1 -> repo.browsePage(server).items
                    2 -> repo.browsePage(server, start = 100).items
                    3 -> repo.browsePage(server, filters = "IsPlayed").items
                    4 -> repo.browse(server, limit = 100, includeHeroFields = true)
                    5 -> repo.browsePage(server.copy(accessToken = "BB")).items
                    6 -> repo.resumeItems(server)
                    7 -> repo.search(server, "one")
                    8 -> repo.search(server, "two")
                    else -> repo.latestItems(server)
                }
            }
        }
        gate.countDown()
        assertTrue(batch.awaitAll().all { it.single().id == "m" })
        assertEquals(9, calls.get())
        repo.browsePage(server)
        repo.resumeItems(server)
        assertEquals(11, calls.get())
    }

    @Test
    fun credentialsWithMatchingStringHashCodesHaveIndependentCacheAndBackoff() = runBlocking {
        val server = MediaServer("s", "JF", "https://jf.test", ServerType.JELLYFIN, "Aa", "u")
        val other = server.copy(accessToken = "BB")
        val hits = AtomicInteger()
        val repo = ServerRepository(FakeServerDao(), mockHttp { req ->
            hits.incrementAndGet()
            if (req.header("X-Emby-Token") == "Aa" && req.url.encodedPath.endsWith("/Resume")) {
                401 to "{}"
            } else {
                200 to """{"Items":[]}"""
            }
        })
        repo.userViews(server)
        repo.userViews(other)
        assertEquals(2, hits.get())
        assertTrue(runCatching { repo.resumeItems(server) }.isFailure)
        assertTrue(repo.resumeItems(other).isEmpty())
        assertEquals(4, hits.get())
    }

    @Test
    fun expiredCredentialsDoNotBlockAnotherAccount() = runBlocking {
        val server = MediaServer("s", "JF", "https://jf.test", ServerType.JELLYFIN, "old", "u")
        val hits = AtomicInteger()
        val repo = ServerRepository(FakeServerDao(), mockHttp { request ->
            hits.incrementAndGet()
            if (request.header("X-Emby-Token") == "old") 401 to "{}" else 200 to """{"Items":[]}"""
        })
        assertTrue(runCatching { repo.favorites(server) }.isFailure)
        assertTrue(runCatching { repo.resumeItems(server) }.isFailure)
        assertEquals(1, hits.get())
        assertTrue(repo.favorites(server.copy(accessToken = "new")).isEmpty())
        assertEquals(2, hits.get())
    }

    @Test
    fun rateLimitStopsFallbackAndOtherReadsUntilRetryAfter() = runBlocking {
        var now = 10_000L
        val server = MediaServer("s", "JF", "https://jf.test", ServerType.JELLYFIN, "tok", "u")
        val hits = AtomicInteger()
        val http = mockHttp {
            if (hits.incrementAndGet() == 1) 429 to "{}"
            else 200 to """{"Items":[{"Id":"m","Name":"Movie","Type":"Movie"}]}"""
        }.newBuilder().apply {
            interceptors().add(0, Interceptor { chain ->
                chain.proceed(chain.request()).newBuilder().header("Retry-After", "17").build()
            })
        }.build()
        val repo = ServerRepository(FakeServerDao(), http, clockMs = { now })
        assertTrue(repo.similarItemsWithFallback(server, "id", listOf("Action"), listOf(ItemType.MOVIE)).isEmpty())
        now += 16_999L
        assertTrue(runCatching { repo.latestItems(server, "p") }.isFailure)
        assertTrue(runCatching { repo.episodes(server, "season", "series") }.isFailure)
        assertEquals(1, hits.get())
        now++
        assertEquals("m", repo.similarItemsWithFallback(server, "id").single().id)
        assertEquals(2, hits.get())
    }

    @Test
    fun emptyRecommendationChainIsCachedAndDurationChangesInvalidateOutro() = runBlocking {
        val server = MediaServer("s", "JF", "https://jf.test", ServerType.JELLYFIN, "tok", "u")
        val hits = AtomicInteger()
        val repo = ServerRepository(FakeServerDao(), mockHttp {
            hits.incrementAndGet()
            if (it.url.encodedPath.contains("MediaSegments")) 200 to """{"Items":[{"Type":"Outro","StartTicks":100000000}]}"""
            else 200 to """{"Items":[]}"""
        })
        repeat(2) {
            assertTrue(repo.similarItemsWithFallback(server, "m", listOf("Action"), listOf(ItemType.MOVIE)).isEmpty())
            assertEquals(4, hits.get())
        }
        assertTrue(repo.mediaSegments(server, "m", 0L).isEmpty())
        assertEquals(60_000L, repo.mediaSegments(server, "m", 60_000L).single().endMs)
    }

    @Test
    fun failedReadsDoNotPoisonFavoritesOrLocalTrailersAndFailedPostsDoNotFanOut() = runBlocking {
        var now = 100_000L
        val server = MediaServer("s", "JF", "https://jf.test", ServerType.JELLYFIN, "tok", "u")
        val hits = AtomicInteger()
        var fail = true
        val repo = ServerRepository(FakeServerDao(), mockHttp {
            hits.incrementAndGet()
            if (fail) 503 to "{}" else 200 to """{"Items":[{"Id":"m","Name":"Movie","Type":"Movie"}]}"""
        }, clockMs = { now })
        assertFalse(repo.reportPlaybackStart(server, "m"))
        assertEquals(1, hits.get())
        assertTrue(runCatching { repo.favorites(server) }.isFailure)
        now += 3000L
        assertTrue(runCatching { repo.localTrailers(server, "m") }.isFailure)
        assertEquals(3, hits.get())
        now += 3000L
        fail = false
        assertEquals("m", repo.favorites(server).single().id)
        assertEquals("m", repo.localTrailers(server, "m").single().id)
        assertEquals(5, hits.get())
    }

    @Test
    fun similarItemsWithFallbackUsesDirectThenGenreThenSameTypeThenBroad() = runBlocking {
        val server = MediaServer(
            id = "s1",
            name = "Emby",
            baseUrl = "https://emby.test",
            type = ServerType.EMBY,
            accessToken = "tok",
            userId = "u1",
        )
        val calls = mutableListOf<String>()
        var mode = "genre"
        val repo = ServerRepository(FakeServerDao(), mockHttp { req ->
            val url = req.url.toString()
            calls += url
            when {
                url.contains("/Similar") -> 200 to """{"Items":[]}"""
                mode == "genre" && url.contains("Genres=") ->
                    200 to """{"Items":[{"Id":"g-1","Name":"同类型A","Type":"Movie"}]}"""
                mode == "same_type" && !url.contains("Genres=") && url.contains("IncludeItemTypes=Movie") ->
                    200 to """{"Items":[{"Id":"t-1","Name":"高分电影A","Type":"Movie"}]}"""
                mode == "broad" && url.contains("IncludeItemTypes=Movie,Series") ->
                    200 to """{"Items":[{"Id":"b-1","Name":"全库热门A","Type":"Series"}]}"""
                else -> 200 to """{"Items":[]}"""
            }
        })

        val genreHits = repo.similarItemsWithFallback(
            server = server,
            itemId = "m-1",
            genres = listOf("科幻"),
            types = listOf(ItemType.MOVIE),
        )
        assertEquals(listOf("g-1"), genreHits.map { it.id })
        assertTrue(calls.any { it.contains("/Similar") })
        assertTrue(calls.any { it.contains("Genres=") })

        calls.clear()
        mode = "same_type"
        val sameTypeHits = repo.similarItemsWithFallback(
            server = server,
            itemId = "m-1",
            genres = listOf("冷门"),
            types = listOf(ItemType.MOVIE),
        )
        assertEquals(listOf("t-1"), sameTypeHits.map { it.id })

        calls.clear()
        mode = "broad"
        val broadHits = repo.similarItemsWithFallback(
            server = server,
            itemId = "m-1",
            genres = emptyList(),
            types = listOf(ItemType.MOVIE),
        )
        assertEquals(listOf("b-1"), broadHits.map { it.id })
    }

    @Test
    fun readThroughCacheDeduplicatesItemDetailAndInvalidatesOnMutations() = runBlocking {
        var nowMs = 10_000L
        val detailHits = AtomicInteger(0)
        val favHits = AtomicInteger(0)
        val server = MediaServer(
            id = "s-cache",
            name = "JF",
            baseUrl = "https://jf.cache.test",
            type = ServerType.JELLYFIN,
            accessToken = "tok-1",
            userId = "u-1",
        )
        val repo = ServerRepository(
            dao = FakeServerDao(),
            http = mockHttp { req ->
                val url = req.url.toString()
                when {
                    url.contains("/Users/u-1/Items/m-42") -> {
                        val n = detailHits.incrementAndGet()
                        200 to """{"Id":"m-42","Name":"Movie-$n","Type":"Movie","UserData":{"IsFavorite":${n > 1}}}"""
                    }
                    url.contains("Filters=IsFavorite") -> {
                        favHits.incrementAndGet()
                        200 to """{"Items":[{"Id":"m-42","Name":"Fav","Type":"Movie"}]}"""
                    }
                    url.contains("/FavoriteItems/m-42") || url.contains("/PlayedItems/m-42") -> 200 to "{}"
                    url.contains("/Sessions/Playing/Stopped") -> 204 to ""
                    else -> 200 to """{"Items":[]}"""
                }
            },
            clockMs = { nowMs },
        )

        // 并发查同一详情应合并为 1 次 HTTP，短周期再查命中缓存
        val concurrent = List(3) { async { repo.itemDetail(server, "m-42") } }.awaitAll()
        assertEquals(1, detailHits.get())
        assertTrue(concurrent.all { it?.name == "Movie-1" })
        assertEquals("Movie-1", repo.itemDetail(server, "m-42")?.name)
        assertEquals(1, detailHits.get())

        // 收藏列表命中缓存
        assertEquals(1, repo.favorites(server).size)
        assertEquals(1, repo.favorites(server).size)
        assertEquals(1, favHits.get())

        // 写操作（收藏）精准失效对应详情与收藏列表缓存
        assertTrue(repo.setFavorite(server, "m-42", true))
        assertEquals("Movie-2", repo.itemDetail(server, "m-42")?.name)
        assertEquals(2, detailHits.get())
        repo.favorites(server)
        assertEquals(2, favHits.get())

        // 停播上报失效详情缓存
        repo.reportPlaybackStopped(server, "m-42", "src-1", 50_000_000L, "ps-1")
        assertEquals("Movie-3", repo.itemDetail(server, "m-42")?.name)
        assertEquals(3, detailHits.get())
    }

    @Test
    fun jellyfinMediaSegmentsCachesUnsupportedServerAndStopsOnNative200Empty() = runBlocking {
        var nowMs = 10_000L
        val unsupportedCalls = AtomicInteger(0)
        val unsupportedSrv = MediaServer(
            id = "jf-old",
            name = "OldJF",
            baseUrl = "https://old.jf.test",
            type = ServerType.JELLYFIN,
            accessToken = "tok",
            userId = "u1",
        )
        val oldRepo = ServerRepository(
            dao = FakeServerDao(),
            http = mockHttp {
                unsupportedCalls.incrementAndGet()
                404 to "{}"
            },
            clockMs = { nowMs },
        )
        // 首集探测 3 个端点均 404 后记录不支持；后续分集直接 0 请求返回
        assertTrue(oldRepo.mediaSegments(unsupportedSrv, "ep-1", 1_200_000L).isEmpty())
        assertEquals(3, unsupportedCalls.get())
        assertTrue(oldRepo.mediaSegments(unsupportedSrv, "ep-2", 1_200_000L).isEmpty())
        assertEquals("不支持的 Jellyfin 服务端不应再对每集发 404 探测", 3, unsupportedCalls.get())

        // Jellyfin 10.10+ 原生返回 200 空列表时不应继续回落打 2 次旧版插件 404
        val nativePaths = mutableListOf<String>()
        val nativeSrv = unsupportedSrv.copy(id = "jf-new", baseUrl = "https://new.jf.test")
        val nativeRepo = ServerRepository(
            dao = FakeServerDao(),
            http = mockHttp { req ->
                nativePaths += req.url.encodedPath
                if (req.url.encodedPath.startsWith("/MediaSegments/")) {
                    200 to """{"Items":[]}"""
                } else {
                    404 to "{}"
                }
            },
            clockMs = { nowMs },
        )
        assertTrue(nativeRepo.mediaSegments(nativeSrv, "ep-1", 1_200_000L).isEmpty())
        assertTrue(nativeRepo.mediaSegments(nativeSrv, "ep-2", 1_200_000L).isEmpty())
        assertEquals(listOf("/MediaSegments/ep-1", "/MediaSegments/ep-2"), nativePaths)
    }

    @Test
    fun jellyfinMediaSegmentsNative404FallsBackToLegacyWithoutDuplicateNativeRequest() = runBlocking {
        val nowMs = 10_000L
        val paths = mutableListOf<String>()
        var nativeAvailable = true
        val srv = MediaServer(
            id = "jf-fallback",
            name = "JF",
            baseUrl = "https://fallback.jf.test",
            type = ServerType.JELLYFIN,
            accessToken = "tok",
            userId = "u1",
        )
        val repo = ServerRepository(
            dao = FakeServerDao(),
            http = mockHttp { req ->
                val path = req.url.encodedPath
                paths += path
                when {
                    path.startsWith("/MediaSegments/") && nativeAvailable ->
                        200 to """{"Items":[{"Type":"Intro","StartTicks":100000000,"EndTicks":900000000}]}"""
                    path.startsWith("/MediaSegments/") ->
                        404 to "{}"
                    path.endsWith("/IntroTimestamps") ->
                        200 to """{"IntroStart":5.0,"IntroEnd":85.0}"""
                    else -> 404 to "{}"
                }
            },
            clockMs = { nowMs },
        )

        // 先探测命中 NATIVE 并写入能力缓存
        val first = repo.mediaSegments(srv, "ep-1", 1_200_000L)
        assertEquals(1, first.size)
        assertEquals(listOf("/MediaSegments/ep-1"), paths)

        // knownMode == NATIVE 返回 404 时应直接回退探测旧版插件，不得重复请求第二次 /MediaSegments/ep-2
        paths.clear()
        nativeAvailable = false
        val second = repo.mediaSegments(srv, "ep-2", 1_200_000L)
        assertEquals(1, second.size)
        assertEquals(5_000L, second[0].startMs)
        assertEquals(85_000L, second[0].endMs)
        assertEquals(listOf("/MediaSegments/ep-2", "/Episode/ep-2/IntroTimestamps"), paths)

        // 能力缓存已权威切换为 LEGACY_TIMESTAMPS，后续分集直接请求旧版端点
        paths.clear()
        val third = repo.mediaSegments(srv, "ep-3", 1_200_000L)
        assertEquals(1, third.size)
        assertEquals(listOf("/Episode/ep-3/IntroTimestamps"), paths)
    }

    @Test
    fun jellyfinMediaSegmentsTransientErrorsAndLegacy404DoNotWriteOrExtendCapabilityCache() = runBlocking {
        var nowMs = 10_000L
        val paths = mutableListOf<String>()
        var nativeMode = "500" // "200" | "500" | "io" | "404"
        var legacyTimestampsStatus = 404
        val srv = MediaServer(
            id = "jf-transient",
            name = "JF",
            baseUrl = "https://transient.jf.test",
            type = ServerType.JELLYFIN,
            accessToken = "tok",
            userId = "u1",
        )
        val repo = ServerRepository(
            dao = FakeServerDao(),
            http = mockHttp { req ->
                val path = req.url.encodedPath
                paths += path
                when {
                    path.startsWith("/MediaSegments/") -> when (nativeMode) {
                        "200" -> 200 to """{"Items":[{"Type":"Intro","StartTicks":100000000,"EndTicks":900000000}]}"""
                        "500" -> 500 to "{}"
                        "io" -> throw IOException("simulated timeout")
                        else -> 404 to "{}"
                    }
                    path.endsWith("/IntroTimestamps") ->
                        if (legacyTimestampsStatus == 200) 200 to """{"IntroStart":12.0,"IntroEnd":72.0}"""
                        else legacyTimestampsStatus to "{}"
                    else -> 404 to "{}"
                }
            },
            clockMs = { nowMs },
        )

        // 1. 首次遇到瞬态 500 + 旧版 404 不得写入 UNSUPPORTED 能力缓存，也不得缓存空片段
        assertTrue(repo.mediaSegments(srv, "ep-0", 1_200_000L).isEmpty())
        paths.clear()
        nativeMode = "200"
        val recovered = repo.mediaSegments(srv, "ep-0", 1_200_000L)
        assertEquals(1, recovered.size)
        assertEquals(listOf("/MediaSegments/ep-0"), paths)

        // 2. 已缓存 NATIVE（storedAt = 10_000L）后，20m 处 500 与 25m 处网络异常均不得续期 30m TTL
        nowMs = 10_000L + 20L * CachePolicy.MINUTE_MS
        paths.clear()
        nativeMode = "500"
        assertTrue(repo.mediaSegments(srv, "ep-500", 1_200_000L).isEmpty())
        assertEquals(listOf("/MediaSegments/ep-500"), paths)

        nowMs = 10_000L + 25L * CachePolicy.MINUTE_MS
        paths.clear()
        nativeMode = "io"
        assertTrue(repo.mediaSegments(srv, "ep-io", 1_200_000L).isEmpty())
        assertEquals(listOf("/MediaSegments/ep-io"), paths)

        // 到达原 30m 过期点（距上次异常仅 5m）：NATIVE 缓存应已过期并重新走完整探测（命中旧版）
        nowMs = 10_000L + CachePolicy.SERVER_CAPABILITY_NEGATIVE_TTL_MS
        paths.clear()
        nativeMode = "500"
        legacyTimestampsStatus = 200
        val afterExpiry = repo.mediaSegments(srv, "ep-expired", 1_200_000L)
        assertEquals(1, afterExpiry.size)
        assertEquals(listOf("/MediaSegments/ep-expired", "/Episode/ep-expired/IntroTimestamps"), paths)

        // 3. 已缓存 LEGACY_TIMESTAMPS 后，服务端升级到原生（旧版返回 404）：404 不得续期 TTL，满 30m 后自然重探命中 NATIVE
        val legacyStoredAt = nowMs
        nativeMode = "200"
        legacyTimestampsStatus = 404
        nowMs = legacyStoredAt + 20L * CachePolicy.MINUTE_MS
        paths.clear()
        assertTrue(repo.mediaSegments(srv, "ep-leg-404-a", 1_200_000L).isEmpty())
        assertEquals(listOf("/Episode/ep-leg-404-a/IntroTimestamps"), paths)

        nowMs = legacyStoredAt + 29L * CachePolicy.MINUTE_MS
        paths.clear()
        assertTrue(repo.mediaSegments(srv, "ep-leg-404-b", 1_200_000L).isEmpty())
        assertEquals(listOf("/Episode/ep-leg-404-b/IntroTimestamps"), paths)

        nowMs = legacyStoredAt + CachePolicy.SERVER_CAPABILITY_NEGATIVE_TTL_MS
        paths.clear()
        val upgraded = repo.mediaSegments(srv, "ep-upgraded", 1_200_000L)
        assertEquals(1, upgraded.size)
        assertEquals(listOf("/MediaSegments/ep-upgraded"), paths)
    }

    @Test
    fun jellyfinMediaSegmentsPropagatesCancellationInsteadOfSwallowing() = runBlocking {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val requestCount = AtomicInteger(0)
        val returnedNormally = AtomicBoolean(false)
        val http = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                requestCount.incrementAndGet()
                started.countDown()
                release.await(5, TimeUnit.SECONDS)
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("""{"Items":[]}""".toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()
        val srv = MediaServer(
            id = "jf-cancel",
            name = "JF",
            baseUrl = "https://cancel.jf.test",
            type = ServerType.JELLYFIN,
            accessToken = "tok",
            userId = "u1",
        )
        val client = JellyfinClient(srv, http)
        try {
            val job = launch(Dispatchers.IO) {
                client.mediaSegmentsWithProbe("ep-cancel", 1_200_000L)
                returnedNormally.set(true)
            }
            assertTrue("请求应进入网络拦截器", started.await(5, TimeUnit.SECONDS))
            job.cancelAndJoin()
        } finally {
            release.countDown()
        }
        assertFalse("取消协程时不得吞掉 CancellationException 并正常返回", returnedNormally.get())
        assertEquals("取消后不应继续探测后续旧版端点", 1, requestCount.get())
    }

    @Test
    fun removeByRowIdInvalidatesServerCache() = runBlocking {
        val dao = FakeServerDao()
        val detailHits = AtomicInteger(0)
        val repo = ServerRepository(
            dao = dao,
            http = mockHttp {
                val n = detailHits.incrementAndGet()
                200 to """{"Id":"m-1","Name":"Movie-$n","Type":"Movie"}"""
            },
        )
        val rowId = repo.addServer(
            ServerAccount(
                serverId = "s-rm",
                userId = "u-1",
                name = "JF",
                baseUrl = "https://rm.jf.test",
                accessToken = "tok-1",
                type = ServerType.JELLYFIN,
            ),
        )
        val srv = repo.servers().first()
        assertEquals("Movie-1", repo.itemDetail(srv, "m-1")?.name)
        assertEquals("Movie-1", repo.itemDetail(srv, "m-1")?.name)
        assertEquals(1, detailHits.get())

        repo.remove(rowId)
        assertTrue(dao.rows.isEmpty())
        assertEquals("Movie-2", repo.itemDetail(srv, "m-1")?.name)
        assertEquals(2, detailHits.get())
    }

    @Test
    fun embyAndJellyfinRateLimitWithRetryAfterBlocksSimilarLatestAndEpisodes() = runBlocking {
        for (type in listOf(ServerType.JELLYFIN, ServerType.EMBY)) {
            var now = 50_000L
            val hits = AtomicInteger()
            val http = OkHttpClient.Builder().addInterceptor { chain ->
                hits.incrementAndGet()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(429)
                    .message("Too Many Requests")
                    .header("Retry-After", "60")
                    .body("{}".toResponseBody("application/json".toMediaType()))
                    .build()
            }.build()
            val server = MediaServer("s-$type", type.name, "https://${type.name.lowercase()}.test", type, "tok", "u1")
            val repo = ServerRepository(FakeServerDao(), http, clockMs = { now })

            assertTrue(repo.similarItemsWithFallback(server, "m1", listOf("Action"), listOf(ItemType.MOVIE)).isEmpty())
            assertTrue(repo.similarItemsWithFallback(server, "m1", listOf("Action"), listOf(ItemType.MOVIE)).isEmpty())
            assertTrue(runCatching { repo.latestItems(server, "lib1") }.isFailure)
            assertTrue(runCatching { repo.episodes(server, "season1", "series1") }.isFailure)
            assertEquals("$type 收到 429 Retry-After=60 后应仅发 1 次请求", 1, hits.get())

            now += 60_000L
            assertTrue(runCatching { repo.latestItems(server, "lib1") }.isFailure)
            assertEquals("$type 超过 Retry-After 后允许重新尝试一次且不级联", 2, hits.get())
        }
    }

    @Test
    fun jellyfinAvatarOmitsApiKeyWhileEmbyEncodesSpecialTokenCharacters() = runBlocking {
        val dao = FakeServerDao()
        dao.upsert(
            ServerAccount(
                serverId = "jf-av", userId = "u1", name = "JF", baseUrl = "https://jf.test",
                accessToken = "tok+1/2=3&x", type = ServerType.JELLYFIN, avatarTag = "tag1",
            ),
        )
        dao.upsert(
            ServerAccount(
                serverId = "em-av", userId = "u2", name = "EM", baseUrl = "https://em.test",
                accessToken = "tok+1/2=3&x", type = ServerType.EMBY, avatarTag = "tag2",
            ),
        )
        val repo = ServerRepository(dao, OkHttpClient())
        val servers = repo.servers().associateBy { it.id }

        val jfAvatar = servers.getValue("jf-av").defaultAvatarUrl!!
        assertFalse("Jellyfin 头像 URL 不应泄漏 api_key: $jfAvatar", "api_key=" in jfAvatar)
        val emAvatar = servers.getValue("em-av").defaultAvatarUrl!!
        assertTrue("Emby 头像 URL 应对特殊 token 编码: $emAvatar", "api_key=tok%2B1%2F2%3D3%26x" in emAvatar)
    }

    @Test
    fun detectServerTypeShortCircuitsOnTransportFailure() = runBlocking {
        val hits = AtomicInteger()
        val http = OkHttpClient.Builder().addInterceptor {
            hits.incrementAndGet()
            throw java.io.IOException("Connection refused")
        }.build()
        val repo = ServerRepository(FakeServerDao(), http)
        assertEquals(ServerType.JELLYFIN, repo.detectServerType("http://127.0.0.1:1", ServerType.JELLYFIN))
        assertEquals("传输层不可达时不应再发第二次 /emby 探测请求", 1, hits.get())
    }

    @Test
    fun itemDetailAndEpisodesRequestAndParseOriginalTitleAndSeasonName() = runBlocking {
        val seenUrls = mutableListOf<String>()
        val http = mockHttp { req ->
            val u = req.url.toString()
            seenUrls += u
            when {
                u.contains("/Items/m-orig") -> 200 to """
                    {"Id":"m-orig","Name":"千与千寻","OriginalTitle":"千と千尋の神隠し","Type":"Movie","ProductionYear":2001}
                """.trimIndent()
                u.contains("/Shows/s-1/Episodes") -> 200 to """
                    {"Items":[
                      {"Id":"ep-1","Name":"音柱·宇髄天元","OriginalTitle":"Sound Hashira Tengen Uzui","Type":"Episode","SeriesId":"s-1","SeriesName":"鬼灭之刃","SeasonId":"sea-2","SeasonName":"游郭篇","ParentIndexNumber":2,"IndexNumber":1}
                    ]}
                """.trimIndent()
                else -> 404 to "{}"
            }
        }
        val srv = MediaServer(
            id = "jf-orig",
            name = "JF",
            baseUrl = "https://orig.jf.test",
            type = ServerType.JELLYFIN,
            accessToken = "tok",
            userId = "u1",
        )
        val repo = ServerRepository(FakeServerDao(), http)

        val movie = repo.itemDetail(srv, "m-orig")!!
        assertEquals("千と千尋の神隠し", movie.originalTitle)
        assertTrue("DETAIL_FIELDS 应请求 OriginalTitle 与 SeasonName：$seenUrls", seenUrls.any { "OriginalTitle" in it && "SeasonName" in it })

        val eps = repo.episodes(srv, "sea-2", "s-1")
        assertEquals(1, eps.size)
        assertEquals("游郭篇", eps[0].seasonName)
        assertEquals("Sound Hashira Tengen Uzui", eps[0].originalTitle)
    }

    @Test
    fun loginUpdatesBaseUrlAndServerTypeOnExistingAccount() = runBlocking {
        val dao = FakeServerDao()
        // 场景 A：局域网已登录账号，DHCP 换 IP 后重登应更新 baseUrl 与 defaultBaseUrl
        dao.upsert(
            ServerAccount(
                serverId = "lan-1",
                userId = "u1",
                name = "HomeJF",
                baseUrl = "http://192.168.1.10:8096",
                defaultBaseUrl = "http://192.168.1.10:8096",
                accessToken = "old-tok",
                type = ServerType.JELLYFIN,
                username = "alice",
            ),
        )
        // 场景 B：占位账号默认 JELLYFIN，登录探测为 EMBY 时必须同步更新持久化 type
        dao.upsert(
            ServerAccount(
                serverId = "placeholder-emby",
                userId = "",
                name = "MyEmby",
                baseUrl = "http://emby.local:8096",
                defaultBaseUrl = "http://emby.local:8096",
                accessToken = "",
                type = ServerType.JELLYFIN,
            ),
        )
        val http = mockHttp { req ->
            when {
                req.url.encodedPath.endsWith("/Users/AuthenticateByName") ->
                    200 to """{"AccessToken":"fresh-tok","ServerId":"lan-1","User":{"Id":"u1","Name":"alice"}}"""
                else -> 404 to "{}"
            }
        }
        val repo = ServerRepository(dao, http)

        val relogged = repo.login(
            MediaServer("lan-1", "HomeJF", "http://192.168.1.25:8096", ServerType.JELLYFIN),
            "alice",
            "pw",
        )
        assertEquals("http://192.168.1.25:8096", relogged.baseUrl)
        assertEquals("http://192.168.1.25:8096", relogged.defaultBaseUrl)
        assertEquals("http://192.168.1.25:8096", dao.byServerId("lan-1")?.baseUrl)

        val embyLogged = repo.login(
            MediaServer("placeholder-emby", "MyEmby", "http://emby.local:8096", ServerType.EMBY),
            "alice",
            "pw",
        )
        assertEquals(ServerType.EMBY, embyLogged.type)
        assertEquals(ServerType.EMBY, dao.byServerId("placeholder-emby")?.type)
    }

    @Test
    fun detectServerTypeDoesNotPoisonMainRequestBackoffOn503() = runBlocking {
        var now = 50_000L
        val paths = mutableListOf<String>()
        val http = mockHttp { req ->
            paths += req.url.encodedPath
            when (req.url.encodedPath) {
                "/System/Info/Public" -> 503 to "Bad Gateway"
                "/emby/System/Info/Public" -> 200 to """{"ProductName":"Emby Server"}"""
                "/emby/Users/u1/Views" -> 200 to """{"Items":[{"Id":"v1","Name":"电影","CollectionType":"movies"}]}"""
                else -> 404 to "{}"
            }
        }
        val repo = ServerRepository(FakeServerDao(), http, clockMs = { now })

        // 探测 /System/Info/Public 返回 503 不应触发 RequestBackoff 拦截紧随的 /emby 探测和登录后 GET
        assertEquals(ServerType.EMBY, repo.detectServerType("emby.test:8096", ServerType.JELLYFIN))
        assertEquals(listOf("/System/Info/Public", "/emby/System/Info/Public"), paths)

        val views = repo.userViews(
            MediaServer("e1", "Emby", "http://emby.test:8096", ServerType.EMBY, "tok", "u1"),
        )
        assertEquals(1, views.size)
        assertEquals("v1", views.single().id)
    }
}
