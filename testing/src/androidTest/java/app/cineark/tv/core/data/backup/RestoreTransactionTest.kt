package app.cineark.tv.core.data.backup

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import app.cineark.tv.core.clientPlatform
import app.cineark.tv.core.auth.store.db.AuthDatabase
import app.cineark.tv.core.auth.store.db.ServerAccount
import app.cineark.tv.core.auth.store.db.ServerProfileUpdate
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.data.net.allowServerCleartextIf
import app.cineark.tv.core.data.net.restrictCleartextToLan
import app.cineark.tv.feature.home.resolveServerLibraryLayout
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.*
import org.junit.Test
import java.net.InetSocketAddress
import java.net.ProtocolException
import java.net.Proxy
import java.util.UUID

class RestoreTransactionTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val original = ServerAccount(
        id = 7, serverId = "server", userId = "u", name = "Local", accessToken = "original",
        baseUrl = "https://one.test", type = ServerType.JELLYFIN, lastUsed = 123L,
        selectedUrl = "https://one.test", defaultBaseUrl = "https://default.test",
    )

    @Test
    fun failedPreferencesCommitRollsBackBothStoresAndAllowsRetry() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, AuthDatabase::class.java).build()
        val dao = db.serverAccountDao()
        val file = "restore-test-${UUID.randomUUID()}"
        val prefs = context.getSharedPreferences(file, Context.MODE_PRIVATE)
        var failNext = true
        val wrapped = object : SharedPreferences by prefs {
            override fun edit(): SharedPreferences.Editor {
                val editor = prefs.edit()
                return object : SharedPreferences.Editor by editor {
                    override fun commit(): Boolean {
                        val saved = editor.commit()
                        if (!failNext) return saved
                        failNext = false
                        return false
                    }
                }
            }
        }
        val isolated = object : ContextWrapper(context) {
            override fun getSharedPreferences(name: String, mode: Int) = wrapped
        }
        try {
            dao.upsert(original)
            prefs.edit().putBoolean("skip_intro", true).putString("keep", "original").commit()
            val layoutKey = if (clientPlatform.isTv) "tv_server_library_layouts" else "mobile_server_library_layouts"
            val data = BackupManager.RestoreData(
                listOf(original.copy(accessToken = "new"), original.copy(serverId = "second", userId = "another-user")),
                mapOf("skip_intro" to false, "seek_delay_sec" to 4,
                    layoutKey to """{"second":{"hiddenIds":["private"],"orderedIds":["b","a"]}}"""),
            )
            val damaged = data.copy(accounts = data.accounts + original.copy(serverId = "third", baseUrl = " "))
            assertTrue(runCatching { BackupManager.applyRestoreData(isolated, dao, damaged, "test") }
                .exceptionOrNull() is IllegalArgumentException)
            assertEquals(listOf(original), dao.all())
            assertTrue(prefs.getBoolean("skip_intro", false))
            assertTrue(failNext)
            val invalid = data.copy(settings = mapOf("skip_intro" to "false"))
            assertTrue(runCatching { BackupManager.applyRestoreData(isolated, dao, invalid, "test") }
                .exceptionOrNull() is IllegalArgumentException)
            assertEquals(listOf(original), dao.all())
            assertTrue(failNext)
            assertTrue(runCatching { BackupManager.applyRestoreData(isolated, dao, data, "test") }
                .exceptionOrNull() is IllegalStateException)
            assertFalse(failNext)
            assertEquals(listOf(original), dao.all())
            assertTrue(prefs.getBoolean("skip_intro", false))
            assertFalse(prefs.contains("seek_delay_sec"))
            assertEquals("original", prefs.getString("keep", null))
            assertFalse(prefs.contains(layoutKey))

            BackupManager.applyRestoreData(isolated, dao, data, "test")
            assertEquals(2, dao.all().size)
            assertEquals("new", dao.byServerId("server")?.accessToken)
            val localId = dao.all().single { it.userId == "another-user" }.serverId
            val layout = resolveServerLibraryLayout(prefs.getString(layoutKey, null).orEmpty(), localId)
            assertEquals(setOf("private"), layout.hiddenIds)
            assertEquals(listOf("b", "a"), layout.orderedIds)
            assertFalse(prefs.getBoolean("skip_intro", true))
            if (clientPlatform.isTv) {
                assertEquals(4, prefs.getInt("seek_delay_sec", 0))
            } else {
                assertFalse(prefs.contains("seek_delay_sec"))
            }
        } finally {
            db.close()
            context.deleteSharedPreferences(file)
        }
    }

    @Test
    fun profileUpdatePreservesAllOtherAccountColumns() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, AuthDatabase::class.java).build()
        try {
            val dao = db.serverAccountDao()
            dao.upsert(original)
            dao.mergeProfile(original.serverId) { ServerProfileUpdate(it.id, "Updated", "User", "Tag") }
            assertEquals(original.copy(name = "Updated", username = "User", avatarTag = "Tag"), dao.all().single())
        } finally {
            db.close()
        }
    }

    @Test
    fun applyRestoreDataPreservesExistingLocalHttpAccountCleartextPolicy() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, AuthDatabase::class.java).build()
        val file = "restore-cleartext-${UUID.randomUUID()}"
        val prefs = context.getSharedPreferences(file, Context.MODE_PRIVATE)
        val isolated = object : ContextWrapper(context) {
            override fun getSharedPreferences(name: String, mode: Int) = prefs
        }
        val existingHttpAccount = ServerAccount(
            id = 0,
            serverId = "existing-http",
            userId = "u-http",
            name = "Legacy HTTP",
            accessToken = "tok-http",
            baseUrl = "http://legacy-http.example.invalid:8096",
            defaultBaseUrl = "http://legacy-http.example.invalid:8096",
            type = ServerType.EMBY,
            lastUsed = 100L,
            allowInsecureHttp = true,
        )
        val importedHttpsAccount = ServerAccount(
            id = 0,
            serverId = "imported-https",
            userId = "u-https",
            name = "Imported HTTPS",
            accessToken = "tok-https",
            baseUrl = "https://imported.example.invalid",
            defaultBaseUrl = "https://imported.example.invalid",
            type = ServerType.JELLYFIN,
            lastUsed = 200L,
        )
        try {
            val dao = db.serverAccountDao()
            dao.upsert(existingHttpAccount)
            BackupManager.applyRestoreData(
                ctx = isolated,
                dao = dao,
                data = BackupManager.RestoreData(accounts = listOf(importedHttpsAccount), settings = emptyMap()),
                sourceLabel = "test",
            )
            assertEquals(2, dao.all().size)
            val probeClient = OkHttpClient.Builder()
                .proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", 1)))
                .restrictCleartextToLan()
                .build()
            val req = Request.Builder()
                .url("http://legacy-http.example.invalid:8096/System/Info/Public")
                .allowServerCleartextIf(true)
                .build()
            val err = runCatching { probeClient.newCall(req).execute().close() }.exceptionOrNull()
            assertFalse(
                "恢复仅含 HTTPS 账号的备份后，原有本地 HTTP 账号的明文白名单不得被覆盖清空（收到 $err）",
                err is ProtocolException,
            )
        } finally {
            db.close()
            context.deleteSharedPreferences(file)
        }
    }
}
