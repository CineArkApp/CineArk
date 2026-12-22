package app.cineark.tv.feature.server

import app.cineark.tv.core.auth.model.AccountAvatar
import app.cineark.tv.core.auth.store.db.ServerAccount
import app.cineark.tv.core.auth.store.db.ServerAccountDao
import app.cineark.tv.core.auth.store.db.ServerType
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ServerRepository 单元测试：内存 fake DAO + mock HTTP，验证登录分发 / 服务器列表映射。
 */
class ServerRepositoryTest {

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
}
