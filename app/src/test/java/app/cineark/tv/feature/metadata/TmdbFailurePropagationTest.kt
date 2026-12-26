package app.cineark.tv.feature.metadata

import android.app.Application
import app.cineark.tv.core.auth.store.db.ServerAccount
import app.cineark.tv.core.auth.store.db.ServerAccountDao
import app.cineark.tv.core.auth.store.db.ServerProfileUpdate
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.data.cache.db.MetadataCache
import app.cineark.tv.core.data.cache.db.MetadataCacheDao
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.main.AppMaintenanceCoordinator
import app.cineark.tv.feature.metadata.providers.TmdbSearchException
import app.cineark.tv.feature.metadata.providers.TmdbSearchFailureReason
import app.cineark.tv.feature.search.CrossServerAndSearchCoordinator
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.ServerRepository
import app.cineark.tv.feature.state.MainStateStore
import app.cineark.tv.feature.state.MainUiState
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * TMDB 双路失败向上传递回归测试：覆盖 MetadataRepository、AppMaintenanceCoordinator.testTmdbConnection、
 * 与 CrossServerAndSearchCoordinator.search 的错误文案、脱敏、单路成功保留、媒体库保留与无 Key 维基回退。
 */
class TmdbFailurePropagationTest {

    private class FakeMetadataCacheDao : MetadataCacheDao {
        private val store = ConcurrentHashMap<Pair<String, String>, MetadataCache>()
        override suspend fun get(p: String, k: String): MetadataCache? = store[p to k]
        override suspend fun put(entry: MetadataCache) { store[entry.provider to entry.key] = entry }
        override suspend fun prune(cutoff: Long) { store.entries.removeIf { it.value.cachedAt < cutoff } }
        override suspend fun pruneExpired(nowMs: Long) { store.entries.removeIf { it.value.expireAt < nowMs } }
        override suspend fun clearProvider(p: String) { store.entries.removeIf { it.key.first == p } }
        override suspend fun clearAllTables() { store.clear() }
    }

    private class EmptyServerAccountDao : ServerAccountDao {
        override suspend fun all(): List<ServerAccount> = emptyList()
        override suspend fun byServerId(serverId: String): ServerAccount? = null
        override suspend fun active(): ServerAccount? = null
        override suspend fun upsert(account: ServerAccount): Long = 0L
        override suspend fun updateProfileFields(profile: ServerProfileUpdate): Int = 0
        override suspend fun delete(id: Long) {}
        override suspend fun deleteByServerId(serverId: String) {}
        override suspend fun touch(id: Long, ts: Long) {}
    }

    private fun mockHttp(handler: (Request) -> Response): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor { chain -> handler(chain.request()) }
            .build()

    private fun jsonResponse(req: Request, code: Int, body: String): Response =
        Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "ERR")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()

    private fun assertNoSensitiveLeak(text: String, secrets: List<String>) {
        assertFalse("文案不得泄露 URL: $text", "https://" in text || "themoviedb.org" in text)
        assertFalse("文案不得泄露 api_key 参数: $text", "api_key" in text)
        assertFalse("文案不得泄露 Authorization 头: $text", "Authorization" in text)
        assertFalse("文案不得泄露 Bearer 头: $text", "Bearer" in text)
        for (secret in secrets) {
            if (secret.isNotBlank()) {
                assertFalse("文案不得泄露敏感信息: $text", secret in text)
            }
        }
    }

    @Test
    fun metadataRepositorySearchPropagatesTmdbFailureAndPreservesWikiFallback() = runBlocking {
        val requests = ConcurrentLinkedQueue<Request>()
        var apiKey = "demo-key"
        val http = mockHttp { req ->
            requests.add(req)
            when {
                req.url.host == "zh.wikipedia.org" ->
                    jsonResponse(req, 200, """{"query":{"search":[{"title":"盗梦空间","snippet":"2010年科幻电影"}]}}""")
                req.url.host == "api.themoviedb.org" ->
                    jsonResponse(req, 503, """{"status_message":"secret-upstream-down"}""")
                else -> jsonResponse(req, 404, "{}")
            }
        }
        val repo = MetadataRepository(FakeMetadataCacheDao(), http, tmdbKeyProvider = { apiKey })

        val ex = runCatching { repo.search("Inception") }.exceptionOrNull() as? TmdbSearchException
        assertNotNull("配置 Key 且双路 503 时 MetadataRepository.search 必须向上抛出 TmdbSearchException", ex)
        assertEquals(TmdbSearchFailureReason.SERVICE_UNAVAILABLE, ex!!.reason)
        assertEquals(503, ex.statusCode)
        assertNull(ex.cause)
        assertNoSensitiveLeak(ex.message, listOf(apiKey, "secret-upstream-down"))

        requests.clear()
        apiKey = "   "
        val wikiHits = repo.search("盗梦空间")
        assertEquals(1, wikiHits.size)
        assertEquals("wiki", wikiHits.single().mediaType)
        assertEquals(listOf("zh.wikipedia.org"), requests.map { it.url.host })
        assertTrue(requests.none { "themoviedb.org" in it.url.host })
    }

    @Test
    fun maintenanceTestTmdbConnectionDistinguishesFailuresSingleSuccessAndEmpty200() = runBlocking {
        val syntheticBearer = "test.only." + "m".repeat(45)
        val rawNetworkSecret = "raw-secret-network-msg"
        val rawHtmlSecret = "secret-html-body"

        suspend fun runCase(
            apiKey: String = syntheticBearer,
            handler: (Request) -> Response,
        ): String? {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val store = MainStateStore(MainUiState())
                val metaRepo = MetadataRepository(FakeMetadataCacheDao(), mockHttp(handler), tmdbKeyProvider = { apiKey })
                val coordinator = AppMaintenanceCoordinator(
                    appContext = Application(),
                    httpClient = { error("unused") },
                    serverRepository = { error("unused") },
                    serverAccountDao = { error("unused") },
                    metadataCacheDao = { error("unused") },
                    homeChartsRepository = { error("unused") },
                    metadataRepository = { metaRepo },
                    danmakuDiskCache = { error("unused") },
                    bifDiskCache = { error("unused") },
                    settingsState = { AppSettingsStore.Settings(tmdbApiKey = apiKey) },
                    scope = scope,
                    readMaintenance = { store.maintenanceState.value },
                    updateMaintenance = store::updateMaintenance,
                )
                coordinator.testTmdbConnection()
                withTimeout(3_000L) {
                    scope.coroutineContext.job.children.toList().joinAll()
                }
                return store.maintenanceState.value.tmdbTestStatus
            } finally {
                scope.cancel()
            }
        }

        val status401 = runCase { req -> jsonResponse(req, 401, """{"status_message":"secret-401-body"}""") }!!
        assertTrue(status401.startsWith("连接失败："))
        assertTrue(status401, "认证失败" in status401 && "401" in status401)
        assertFalse(status401, "无匹配结果" in status401)
        assertNoSensitiveLeak(status401, listOf(syntheticBearer, "secret-401-body"))

        val status429 = runCase { req -> jsonResponse(req, 429, """{"status_message":"secret-429-body"}""") }!!
        assertTrue(status429.startsWith("连接失败："))
        assertTrue(status429, "过于频繁" in status429 && "429" in status429)
        assertFalse(status429, "无匹配结果" in status429)
        assertNoSensitiveLeak(status429, listOf(syntheticBearer, "secret-429-body"))

        val status503 = runCase { req -> jsonResponse(req, 503, """{"status_message":"secret-503-body"}""") }!!
        assertTrue(status503.startsWith("连接失败："))
        assertTrue(status503, "暂时不可用" in status503 && "503" in status503)
        assertFalse(status503, "无匹配结果" in status503)
        assertNoSensitiveLeak(status503, listOf(syntheticBearer, "secret-503-body"))

        val statusOffline = runCase { throw IOException(rawNetworkSecret) }!!
        assertTrue(statusOffline.startsWith("连接失败："))
        assertTrue(statusOffline, "网络错误" in statusOffline)
        assertFalse(statusOffline, "无匹配结果" in statusOffline)
        assertNoSensitiveLeak(statusOffline, listOf(syntheticBearer, rawNetworkSecret))

        val statusInvalid = runCase { req -> jsonResponse(req, 200, "<html>$rawHtmlSecret</html>") }!!
        assertTrue(statusInvalid.startsWith("连接失败："))
        assertTrue(statusInvalid, "响应数据异常" in statusInvalid)
        assertFalse(statusInvalid, "无匹配结果" in statusInvalid)
        assertNoSensitiveLeak(statusInvalid, listOf(syntheticBearer, rawHtmlSecret))

        val statusPartial = runCase { req ->
            if (req.url.encodedPath.endsWith("/movie")) {
                jsonResponse(req, 200, """{"results":[{"id":1,"title":"Inception"}]}""")
            } else {
                jsonResponse(req, 503, "{}")
            }
        }
        assertEquals("连接成功（1 条）", statusPartial)

        val statusEmpty200 = runCase { req -> jsonResponse(req, 200, """{"results":[]}""") }
        assertEquals("已连接（无匹配结果）", statusEmpty200)
    }

    @Test
    fun searchCoordinatorSurfacesTmdbFailuresAndKeepsLibraryResultsAndWikiFallback() = runBlocking {
        val syntheticBearer = "test.only." + "s".repeat(45)
        val server = MediaServer("srv-1", "JF", "https://jf.test", ServerType.JELLYFIN, "tok-1", "u1")

        suspend fun runSearch(
            query: String = "Inception",
            searchSource: String = "TMDB",
            tmdbKey: String = syntheticBearer,
            handler: (Request) -> Response,
        ): MainUiState {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val store = MainStateStore(MainUiState(activeServer = server, servers = listOf(server)))
                val http = mockHttp(handler)
                val serverRepo = ServerRepository(EmptyServerAccountDao(), http)
                val metaRepo = MetadataRepository(FakeMetadataCacheDao(), http, tmdbKeyProvider = { tmdbKey })
                val coordinator = CrossServerAndSearchCoordinator(
                    serverRepository = { serverRepo },
                    metadataRepository = { metaRepo },
                    settingsState = { AppSettingsStore.Settings(searchSource = searchSource, crossServerSearch = false) },
                    scope = scope,
                    readAccount = { store.accountState.value },
                    readSearch = { store.searchState.value },
                    readDetails = { store.detailsState.value },
                    updateSearch = store::updateSearch,
                    updateDetails = store::updateDetails,
                    currentEpoch = { 1L },
                )
                coordinator.search(query)
                withTimeout(3_000L) {
                    scope.coroutineContext.job.children.toList().joinAll()
                }
                return store.value
            } finally {
                scope.cancel()
            }
        }

        // 仅 TMDB 搜索：各类双路全失败必须进入 searchError 且脱敏
        val failureCases = listOf(
            Triple("认证失败", "401", { req: Request -> jsonResponse(req, 401, """{"status_message":"secret-401"}""") }),
            Triple("过于频繁", "429", { req: Request -> jsonResponse(req, 429, """{"status_message":"secret-429"}""") }),
            Triple("暂时不可用", "503", { req: Request -> jsonResponse(req, 503, """{"status_message":"secret-503"}""") }),
            Triple("网络错误", "", { _: Request -> throw IOException("secret-offline-host") }),
            Triple("响应数据异常", "", { req: Request -> jsonResponse(req, 200, "<html>secret-bad-json</html>") }),
        )
        for ((expectedSnippet, expectedCode, responder) in failureCases) {
            val state = runSearch(searchSource = "TMDB", handler = responder)
            assertFalse(state.searchLoading)
            assertTrue(state.searchResults.isEmpty())
            assertNotNull("TMDB 失败 [$expectedSnippet] 必须写入 searchError", state.searchError)
            assertTrue(state.searchError!!, expectedSnippet in state.searchError!!)
            if (expectedCode.isNotEmpty()) {
                assertTrue(state.searchError!!, expectedCode in state.searchError!!)
            }
            assertNoSensitiveLeak(
                state.searchError!!,
                listOf(syntheticBearer, "secret-401", "secret-429", "secret-503", "secret-offline-host", "secret-bad-json"),
            )
        }

        // 仅 TMDB 搜索：HTTP 200 空结果不报错
        val emptyTmdb = runSearch(searchSource = "TMDB") { req ->
            jsonResponse(req, 200, """{"results":[]}""")
        }
        assertNull(emptyTmdb.searchError)
        assertTrue(emptyTmdb.searchResults.isEmpty())

        // 联合搜索：媒体库空 + TMDB 全失败（503/401）必须显示 TMDB 错误
        for (code in listOf(503, 401)) {
            val combinedFail = runSearch(searchSource = "全部") { req ->
                if (req.url.host == "jf.test") jsonResponse(req, 200, """{"Items":[]}""")
                else jsonResponse(req, code, """{"status_message":"secret-combined-$code"}""")
            }
            assertTrue(combinedFail.serverSearchResults.isEmpty())
            assertTrue(combinedFail.searchResults.isEmpty())
            assertNotNull("联合搜索中媒体库为空且 TMDB $code 时必须展示 searchError", combinedFail.searchError)
            assertTrue(combinedFail.searchError!!, code.toString() in combinedFail.searchError!!)
            assertNoSensitiveLeak(combinedFail.searchError!!, listOf(syntheticBearer, "secret-combined-$code"))
        }

        // 联合搜索：媒体库有结果 + TMDB 全失败（503/401）保留媒体库结果且不置 searchError
        for (code in listOf(503, 401)) {
            val libSaved = runSearch(searchSource = "全部") { req ->
                if (req.url.host == "jf.test") {
                    jsonResponse(req, 200, """{"Items":[{"Id":"lib-1","Name":"Inception","Type":"Movie"}]}""")
                } else {
                    jsonResponse(req, code, """{"status_message":"secret-lib-saved"}""")
                }
            }
            assertEquals(listOf("lib-1"), libSaved.serverSearchResults.map { it.id })
            assertTrue(libSaved.searchResults.isEmpty())
            assertNull("媒体库已有结果时不得因 TMDB 失败覆盖为错误态", libSaved.searchError)
        }

        // 联合搜索：媒体库为空 + TMDB 单分支成功（movie 200 / tv 503）正常展示 TMDB 命中且不报错
        val partialTmdb = runSearch(searchSource = "全部") { req ->
            when {
                req.url.host == "jf.test" -> jsonResponse(req, 200, """{"Items":[]}""")
                req.url.encodedPath.endsWith("/movie") -> jsonResponse(req, 200, """{"results":[{"id":27205,"title":"Inception"}]}""")
                else -> jsonResponse(req, 503, "{}")
            }
        }
        assertNull(partialTmdb.searchError)
        assertEquals(listOf("Inception"), partialTmdb.searchResults.map { it.title })

        // 无 TMDB Key：保持维基回退且不访问 themoviedb.org
        val wikiRequests = ConcurrentLinkedQueue<Request>()
        val wikiState = runSearch(query = "盗梦空间", searchSource = "TMDB", tmdbKey = "") { req ->
            wikiRequests.add(req)
            if (req.url.host == "zh.wikipedia.org") {
                jsonResponse(req, 200, """{"query":{"search":[{"title":"盗梦空间","snippet":"科幻电影"}]}}""")
            } else {
                jsonResponse(req, 404, "{}")
            }
        }
        assertNull(wikiState.searchError)
        assertEquals(listOf("wiki"), wikiState.searchResults.map { it.mediaType })
        assertTrue(wikiRequests.none { "themoviedb.org" in it.url.host })
        assertEquals(listOf("zh.wikipedia.org"), wikiRequests.map { it.url.host })
    }
}
