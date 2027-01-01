package app.cineark.tv.feature.player

import android.content.Context
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import app.cineark.tv.app.CineArkApplication
import app.cineark.tv.core.auth.store.db.AuthDatabase
import app.cineark.tv.core.auth.store.db.ServerAccount
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.feature.server.CachedHome
import app.cineark.tv.feature.server.LibraryCache
import app.cineark.tv.feature.search.SearchHistoryStore
import app.cineark.tv.core.player.db.IntroManualMark
import app.cineark.tv.core.player.db.PlaybackPosition
import app.cineark.tv.core.player.db.PlaybackStateDatabase
import app.cineark.tv.feature.server.ServerRepository
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import app.cineark.tv.feature.server.resetResume

class PlaybackUpgradeTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun upgradeLegacyAccountsKeepsCredentialsAndQuarantinesDuplicateKeys() = runBlocking {
        val name = "auth-${UUID.randomUUID()}.db"
        try {
            context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { db ->
                db.execSQL("""CREATE TABLE server_account (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, server_id TEXT NOT NULL, user_id TEXT NOT NULL,
                    name TEXT NOT NULL, base_url TEXT NOT NULL, access_token TEXT NOT NULL,
                    type TEXT NOT NULL, last_used INTEGER NOT NULL)""")
                for ((id, user) in listOf("unique" to "a", "ambiguous" to "b", "ambiguous" to "c")) {
                    db.execSQL("""INSERT INTO server_account (server_id,user_id,name,base_url,access_token,type,last_used)
                        VALUES (?,?,'Home','https://one.test','old-token','JELLYFIN',17)""", arrayOf(id, user))
                }
                db.version = 1
            }
            val auth = Room.databaseBuilder(context, AuthDatabase::class.java, name)
                .addMigrations(
                    AuthDatabase.MIGRATION_1_2, AuthDatabase.MIGRATION_2_3,
                    AuthDatabase.MIGRATION_3_4, AuthDatabase.MIGRATION_4_5,
                    AuthDatabase.MIGRATION_5_6,
                ).build()
            try {
                val dao = auth.serverAccountDao()
                val rows = dao.all()
                assertEquals(3, rows.map { it.serverId }.distinct().size)
                assertEquals("a", dao.byServerId("unique")!!.userId)
                assertNull(dao.byServerId("ambiguous"))
                assertTrue(rows.all { it.accessToken == "old-token" && it.lastUsed == 17L })
                val imported = rows.first { it.userId == "b" }.copy(serverId = "unique", accessToken = "new-token")
                dao.restoreAccounts(listOf(imported)) {}
                assertEquals("old-token", dao.byServerId("unique")!!.accessToken)
                assertEquals("new-token", dao.all().single { it.userId == "b" }.accessToken)
            } finally { auth.close() }
        } finally { context.deleteDatabase(name) }
    }

    @Test
    fun upgradeV3RetainsSeparateProgressAndMarksWithoutReplayingHistory() = runBlocking {
        val name = "progress-${UUID.randomUUID()}.db"
        try {
            context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { db ->
                db.execSQL("""CREATE TABLE playback_position (
                    item_id TEXT NOT NULL, server_id TEXT NOT NULL, position_ms INTEGER NOT NULL,
                    duration_ms INTEGER NOT NULL, last_played INTEGER NOT NULL, watched INTEGER NOT NULL,
                    PRIMARY KEY(server_id, item_id))""")
                db.execSQL("""CREATE TABLE intro_manual_mark (
                    scope_key TEXT NOT NULL PRIMARY KEY, title TEXT NOT NULL, intro_start_ms INTEGER,
                    intro_end_ms INTEGER, outro_offset_from_end_ms INTEGER, outro_start_ms INTEGER,
                    updated_at INTEGER NOT NULL)""")
                db.execSQL("INSERT INTO playback_position VALUES ('42','a',48123,90000,101,0),('42','b',0,90000,102,1)")
                db.execSQL("""INSERT INTO intro_manual_mark VALUES
                    ('series:a:show:s1','A',100,6000,7000,NULL,103),
                    ('series:b:show:s1','B',NULL,8000,NULL,84000,104)""")
                db.version = 3
            }
            val db = Room.databaseBuilder(context, PlaybackStateDatabase::class.java, name)
                .addMigrations(
                    PlaybackStateDatabase.MIGRATION_3_4,
                    PlaybackStateDatabase.MIGRATION_4_5,
                ).build()
            try {
                val dao = db.playbackPositionDao()
                assertEquals(PlaybackPosition("42", "a", 48123, 90000, 101), dao.get("a", "42"))
                assertEquals(PlaybackPosition("42", "b", 0, 90000, 102, true), dao.get("b", "42"))
                assertTrue(dao.pending().isEmpty())
                val marks = db.introManualMarkDao()
                assertEquals(IntroManualMark("series:a:show:s1", "A", 100, 6000, 7000, null, 103),
                    marks.get("series:a:show:s1"))
                assertEquals(IntroManualMark("series:b:show:s1", "B", null, 8000, null, 84000, 104),
                    marks.get("series:b:show:s1"))
            } finally { db.close() }
        } finally { context.deleteDatabase(name) }
    }

    @Test
    fun failedStopSurvivesDatabaseReopenAndStaleAcknowledgements() = runBlocking {
        val name = "sync-${UUID.randomUUID()}.db"
        val auth = Room.inMemoryDatabaseBuilder(context, AuthDatabase::class.java).build()
        fun open() = Room.databaseBuilder(context, PlaybackStateDatabase::class.java, name).build()
        var db = open()
        try {
            MockWebServer().use { host ->
                host.start(java.net.InetAddress.getByName("127.0.0.1"), 0)
                val accounts = auth.serverAccountDao()
                accounts.upsert(ServerAccount(serverId = "a", userId = "u", name = "server", accessToken = "fake",
                    type = ServerType.JELLYFIN, baseUrl = "http://127.0.0.1:${host.port}"))
                val repo = ServerRepository(accounts, syncStore = { db.playbackPositionDao() })
                host.enqueue(MockResponse().setResponseCode(204))
                host.enqueue(MockResponse().setResponseCode(503))
                val sync = repo.progressSync
                sync.start("a", "movie", "src", "session", 0)
                sync.report("a", "movie", "src", "session", 48000, 100000, true, true, false)!!.join()
                assertTrue(host.takeRequest(2, TimeUnit.SECONDS)!!.path!!.endsWith("/Playing"))
                assertTrue(host.takeRequest(2, TimeUnit.SECONDS)!!.path!!.endsWith("/Stopped"))
                db.close()
                db = open()
                val dao = db.playbackPositionDao()
                val row = dao.pending().single()
                assertEquals(48000L, row.positionMs)
                assertEquals(0, dao.acknowledge("a", "movie", "older"))
                assertEquals("session", row.playSession)
                host.enqueue(MockResponse().setBody("""{"Id":"movie","Type":"Movie","Name":"movie","UserData":{"PlaybackPositionTicks":150000000}}"""))
                host.enqueue(MockResponse().setResponseCode(204))
                val restarted = ServerRepository(accounts, syncStore = { dao })
                assertTrue(restarted.progressSync.replayPending())
                assertNotNull(host.takeRequest(2, TimeUnit.SECONDS))
                val stopped = host.takeRequest(2, TimeUnit.SECONDS)!!
                assertTrue(stopped.path!!.endsWith("/Stopped"))
                assertTrue(stopped.body.readUtf8().contains("480000000"))
                assertNull(dao.get("a", "movie")!!.pendingId)
                assertTrue(restarted.progressSync.replayPending())
                assertEquals(4, host.requestCount)
                host.enqueue(MockResponse().setResponseCode(204))
                host.enqueue(MockResponse().setResponseCode(503))
                assertTrue(resetResume(restarted, dao, restarted.account("a")!!, "movie", 100000L))
                assertEquals("POST", host.takeRequest(2, TimeUnit.SECONDS)!!.method)
                assertEquals("DELETE", host.takeRequest(2, TimeUnit.SECONDS)!!.method)
                assertTrue(dao.pending().single().playedChangePending)
                host.enqueue(MockResponse().setBody("""{"Id":"movie","Type":"Movie","UserData":{"Played":true}}"""))
                host.enqueue(MockResponse().setResponseCode(204))
                assertTrue(restarted.progressSync.replayPending())
                assertEquals("GET", host.takeRequest(2, TimeUnit.SECONDS)!!.method)
                assertEquals("DELETE", host.takeRequest(2, TimeUnit.SECONDS)!!.method)
                assertTrue(dao.pending().isEmpty())

                host.enqueue(MockResponse().setResponseCode(204))
                host.enqueue(MockResponse().setResponseCode(204))
                host.enqueue(MockResponse().setResponseCode(503))
                val progress = restarted.progressSync
                progress.start("a", "movie", "src", "last", 0)
                assertNull(progress.report("a", "movie", "src", "stale", 3000, 100000, true, true, false))
                progress.report("a", "movie", "src", "last", 99000, 100000, true, true, true)!!.join()
                assertTrue(host.takeRequest(2, TimeUnit.SECONDS)!!.path!!.endsWith("/Playing"))
                assertTrue(host.takeRequest(2, TimeUnit.SECONDS)!!.path!!.endsWith("/Stopped"))
                assertTrue(host.takeRequest(2, TimeUnit.SECONDS)!!.path!!.endsWith("/PlayedItems/movie"))
                val completed = dao.pending().single()
                assertTrue(completed.watched && completed.playedChangePending)
                host.enqueue(MockResponse().setBody("""{"Id":"movie","Type":"Movie","UserData":{"Played":false}}"""))
                host.enqueue(MockResponse().setResponseCode(204))
                assertTrue(progress.replayPending())
                assertEquals("GET", host.takeRequest(2, TimeUnit.SECONDS)!!.method)
                val retry = host.takeRequest(2, TimeUnit.SECONDS)!!
                assertEquals("POST", retry.method)
                assertTrue(retry.path!!.endsWith("/PlayedItems/movie"))
                assertTrue(dao.pending().isEmpty())
            }
        } finally {
            db.close()
            auth.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun explicitRemovalCleansOnlyItsOwnData() = runBlocking {
        val graph = (context.applicationContext as CineArkApplication).graph
        val history = SearchHistoryStore(context)
        val a = UUID.randomUUID().toString()
        val b = UUID.randomUUID().toString()
        try {
            for (id in listOf(a, b)) {
                graph.serverAccountDao.upsert(ServerAccount(serverId = id, userId = id, name = "test",
                    accessToken = "fake", type = ServerType.JELLYFIN, baseUrl = "https://one.test"))
                graph.playbackPositionDao.upsert(PlaybackPosition("42", id, 7000L, 90000L))
                history.save(id, listOf("search-$id"))
                graph.introManualMarkDao.upsert(IntroManualMark("series:$id:show:s1", introEndMs = 6000L))
                LibraryCache.write(context, id, CachedHome(accountScope = id))
                LibraryCache.writeView(context, id, "v", id, emptyList())
            }
            graph.serverRepository.removeByServerId(a)
            val reloaded = SearchHistoryStore(context)
            assertTrue(reloaded.load(a).isEmpty())
            assertEquals(listOf("search-$b"), reloaded.load(b))
            LibraryCache.write(context, a, CachedHome(accountScope = a))
            assertNull(graph.playbackPositionDao.get(a, "42"))
            assertNull(graph.introManualMarkDao.get("series:$a:show:s1"))
            assertNull(LibraryCache.read(context, a, a))
            assertNull(LibraryCache.readView(context, a, "v", a))
            assertNotNull(graph.playbackPositionDao.get(b, "42"))
            assertNotNull(graph.introManualMarkDao.get("series:$b:show:s1"))
            assertNotNull(LibraryCache.read(context, b, b))
            assertNotNull(LibraryCache.readView(context, b, "v", b))
        } finally {
            for (id in listOf(a, b)) graph.serverRepository.removeByServerId(id)
        }
    }

    @Test
    fun redirectChangesPortStripsSecretsAndBlocksTranscodingBeforeRequest() {
        MockWebServer().use { origin ->
            MockWebServer().use { target ->
                val local = java.net.InetAddress.getByName("127.0.0.1")
                origin.start(local, 0)
                target.start(local, 0)
                val base = "http://127.0.0.1:${origin.port}"
                val other = "http://127.0.0.1:${target.port}"
                val client = createStreamingHttpClient(OkHttpClient(), base,
                    mapOf("X-Emby-Token" to "secret"), mapOf("Cookie" to "test", "Authorization" to "Bearer test"))
                val req = Request.Builder().url("$base/Videos/m/stream?static=true").build()
                origin.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "$other/movie.mkv"))
                target.enqueue(MockResponse().setBody("ok"))
                client.newCall(req).execute().use { assertEquals(200, it.code) }
                assertEquals("secret", origin.takeRequest().getHeader("X-Emby-Token"))
                val redirected = target.takeRequest()
                for (key in listOf("X-Emby-Token", "Authorization", "Cookie")) assertNull(redirected.getHeader(key))
                origin.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "$other/emby/Videos/m/master.m3u8"))
                target.enqueue(MockResponse().setBody("unexpected"))
                assertTrue(runCatching { client.newCall(req).execute().close() }.isFailure)
                assertEquals(1, target.requestCount)
            }
        }
    }
}
