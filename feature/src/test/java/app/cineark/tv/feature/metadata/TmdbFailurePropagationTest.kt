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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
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

    private fun newMaintenanceCoordinator(
        store: MainStateStore,
        metaRepo: MetadataRepository,
        scope: CoroutineScope,
        settingsState: () -> AppSettingsStore.Settings,
        buildTmdbApiKey: () -> String = { "" },
    ): AppMaintenanceCoordinator = AppMaintenanceCoordinator(
        appContext = Application(),
        httpClient = { error("unused") },
        serverRepository = { error("unused") },
        serverAccountDao = { error("unused") },
        metadataCacheDao = { error("unused") },
        homeChartsRepository = { error("unused") },
        metadataRepository = { metaRepo },
        danmakuDiskCache = { error("unused") },
        bifDiskCache = { error("unused") },
        settingsState = settingsState,
        scope = scope,
        readMaintenance = { store.maintenanceState.value },
        updateMaintenance = store::updateMaintenance,
        buildTmdbApiKey = buildTmdbApiKey,
    )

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
                val coordinator = newMaintenanceCoordinator(
                    store = store,
                    metaRepo = metaRepo,
                    scope = scope,
                    settingsState = { AppSettingsStore.Settings(tmdbApiKey = apiKey) },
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

    @Test
    fun nonObjectResultsArrayPropagatesAsInvalidResponseAcrossLayers() = runBlocking {
        val payload = """{"results":[null,42,"bad"]}"""
        val http = mockHttp { req -> jsonResponse(req, 200, payload) }
        val repo = MetadataRepository(FakeMetadataCacheDao(), http, tmdbKeyProvider = { "demo-key" })

        val repoEx = runCatching { repo.search("Inception") }.exceptionOrNull() as? TmdbSearchException
        assertNotNull("非对象 results 数组不得视为成功空列表", repoEx)
        assertEquals(TmdbSearchFailureReason.INVALID_RESPONSE, repoEx!!.reason)
        assertNoSensitiveLeak(repoEx.message, listOf("demo-key", payload))

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val store = MainStateStore(MainUiState())
            val maintenance = newMaintenanceCoordinator(
                store = store,
                metaRepo = repo,
                scope = scope,
                settingsState = { AppSettingsStore.Settings(tmdbApiKey = "demo-key") },
            )
            maintenance.testTmdbConnection()
            withTimeout(4_000L) { scope.coroutineContext.job.children.toList().joinAll() }
            assertEquals("连接失败：TMDB 响应数据异常，请稍后重试", store.maintenanceState.value.tmdbTestStatus)

            val server = MediaServer("srv-1", "JF", "https://jf.test", ServerType.JELLYFIN, "tok-1", "u1")
            val searchHttp = mockHttp { req -> jsonResponse(req, 200, payload) }
            val searchRepo = MetadataRepository(FakeMetadataCacheDao(), searchHttp, tmdbKeyProvider = { "demo-key" })
            val searchCoordinator = CrossServerAndSearchCoordinator(
                serverRepository = { ServerRepository(EmptyServerAccountDao(), searchHttp) },
                metadataRepository = { searchRepo },
                settingsState = { AppSettingsStore.Settings(searchSource = "TMDB", crossServerSearch = false) },
                scope = scope,
                readAccount = { store.accountState.value },
                readSearch = { store.searchState.value },
                readDetails = { store.detailsState.value },
                updateSearch = store::updateSearch,
                updateDetails = store::updateDetails,
                currentEpoch = { 1L },
            )
            store.updateAccount { it.copy(activeServer = server, servers = listOf(server)) }
            searchCoordinator.search("Inception")
            withTimeout(4_000L) { scope.coroutineContext.job.children.toList().joinAll() }
            val searchError = store.searchState.value.searchError
            assertNotNull("搜索协调器必须暴露非对象数组导致的响应异常", searchError)
            assertTrue(searchError!!, "响应数据异常" in searchError)
            assertNoSensitiveLeak(searchError, listOf("demo-key", payload))
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun testTmdbConnectionEnforcesLatestCallAcrossRacesAndCancellation() = runBlocking {
        val syntheticBearer = "test.only." + "r".repeat(45)

        // 1. 旧失败晚于新成功：不得覆盖新成功
        run {
            val key = AtomicReference("old-demo")
            val oldStarted = CountDownLatch(2)
            val oldExited = CountDownLatch(2)
            val releaseOld = CountDownLatch(1)
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val store = MainStateStore(MainUiState())
                val http = mockHttp { req ->
                    if (req.url.queryParameter("api_key") == "old-demo") {
                        oldStarted.countDown()
                        try {
                            releaseOld.await(10, TimeUnit.SECONDS)
                            jsonResponse(req, 401, """{"status_message":"secret-old-401"}""")
                        } finally {
                            oldExited.countDown()
                        }
                    } else {
                        jsonResponse(req, 200, """{"results":[{"id":8,"title":"Demo"}]}""")
                    }
                }
                val metaRepo = MetadataRepository(FakeMetadataCacheDao(), http, tmdbKeyProvider = { key.get() })
                val coordinator = newMaintenanceCoordinator(
                    store = store,
                    metaRepo = metaRepo,
                    scope = scope,
                    settingsState = { AppSettingsStore.Settings(tmdbApiKey = key.get()) },
                )
                coordinator.testTmdbConnection()
                assertTrue(oldStarted.await(4, TimeUnit.SECONDS))
                val oldJobs = scope.coroutineContext.job.children.toList()
                key.set("new-demo")
                coordinator.testTmdbConnection()
                withTimeout(4_000L) { scope.coroutineContext.job.children.filter { it !in oldJobs }.toList().joinAll() }
                assertEquals("连接成功（2 条）", store.maintenanceState.value.tmdbTestStatus)
                releaseOld.countDown()
                assertTrue(oldExited.await(4, TimeUnit.SECONDS))
                withTimeout(4_000L) { oldJobs.joinAll() }
                assertEquals("连接成功（2 条）", store.maintenanceState.value.tmdbTestStatus)
                assertTrue(oldJobs.all { it.isCancelled })
            } finally {
                releaseOld.countDown()
                scope.cancel()
            }
        }

        // 2. 旧成功晚于新失败：不得覆盖新失败，且新失败文案脱敏
        run {
            val key = AtomicReference("old-demo")
            val oldStarted = CountDownLatch(2)
            val oldExited = CountDownLatch(2)
            val releaseOld = CountDownLatch(1)
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val store = MainStateStore(MainUiState())
                val http = mockHttp { req ->
                    if (req.url.queryParameter("api_key") == "old-demo") {
                        oldStarted.countDown()
                        try {
                            releaseOld.await(10, TimeUnit.SECONDS)
                            jsonResponse(req, 200, """{"results":[{"id":8,"title":"Demo"}]}""")
                        } finally {
                            oldExited.countDown()
                        }
                    } else {
                        jsonResponse(req, 401, """{"status_message":"secret-new-401"}""")
                    }
                }
                val metaRepo = MetadataRepository(FakeMetadataCacheDao(), http, tmdbKeyProvider = { key.get() })
                val coordinator = newMaintenanceCoordinator(
                    store = store,
                    metaRepo = metaRepo,
                    scope = scope,
                    settingsState = { AppSettingsStore.Settings(tmdbApiKey = key.get()) },
                )
                coordinator.testTmdbConnection()
                assertTrue(oldStarted.await(4, TimeUnit.SECONDS))
                val oldJobs = scope.coroutineContext.job.children.toList()
                key.set(syntheticBearer)
                coordinator.testTmdbConnection()
                withTimeout(4_000L) { scope.coroutineContext.job.children.filter { it !in oldJobs }.toList().joinAll() }
                val newFailure = store.maintenanceState.value.tmdbTestStatus!!
                assertTrue(newFailure, "认证失败" in newFailure && "401" in newFailure)
                assertNoSensitiveLeak(newFailure, listOf(syntheticBearer, "secret-new-401"))
                releaseOld.countDown()
                assertTrue(oldExited.await(4, TimeUnit.SECONDS))
                withTimeout(4_000L) { oldJobs.joinAll() }
                assertEquals(newFailure, store.maintenanceState.value.tmdbTestStatus)
            } finally {
                releaseOld.countDown()
                scope.cancel()
            }
        }

        // 3. 同一密钥连续重测：覆盖延迟失败+快速成功、延迟成功+快速失败
        for (firstFails in listOf(true, false)) {
            val movieFirstClaimed = AtomicBoolean(false)
            val tvFirstClaimed = AtomicBoolean(false)
            val firstStarted = CountDownLatch(2)
            val firstExited = CountDownLatch(2)
            val releaseFirst = CountDownLatch(1)
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val store = MainStateStore(MainUiState())
                val http = mockHttp { req ->
                    val isFirst = if (req.url.encodedPath.endsWith("/movie")) {
                        movieFirstClaimed.compareAndSet(false, true)
                    } else {
                        tvFirstClaimed.compareAndSet(false, true)
                    }
                    if (isFirst) {
                        firstStarted.countDown()
                        try {
                            releaseFirst.await(10, TimeUnit.SECONDS)
                            if (firstFails) jsonResponse(req, 401, """{"status_message":"secret-first-401"}""")
                            else jsonResponse(req, 200, """{"results":[{"id":1,"title":"Old"}]}""")
                        } finally {
                            firstExited.countDown()
                        }
                    } else {
                        if (firstFails) jsonResponse(req, 200, """{"results":[{"id":2,"title":"Fresh"}]}""")
                        else jsonResponse(req, 503, """{"status_message":"secret-second-503"}""")
                    }
                }
                val metaRepo = MetadataRepository(FakeMetadataCacheDao(), http, tmdbKeyProvider = { "same-demo" })
                val coordinator = newMaintenanceCoordinator(
                    store = store,
                    metaRepo = metaRepo,
                    scope = scope,
                    settingsState = { AppSettingsStore.Settings(tmdbApiKey = "same-demo") },
                )
                coordinator.testTmdbConnection()
                assertTrue(firstStarted.await(4, TimeUnit.SECONDS))
                val oldJobs = scope.coroutineContext.job.children.toList()
                coordinator.testTmdbConnection()
                withTimeout(4_000L) { scope.coroutineContext.job.children.filter { it !in oldJobs }.toList().joinAll() }
                val expected = store.maintenanceState.value.tmdbTestStatus!!
                if (firstFails) {
                    assertEquals("连接成功（2 条）", expected)
                } else {
                    assertTrue(expected, "暂时不可用" in expected && "503" in expected)
                    assertNoSensitiveLeak(expected, listOf("same-demo", "secret-second-503"))
                }
                releaseFirst.countDown()
                assertTrue(firstExited.await(4, TimeUnit.SECONDS))
                withTimeout(4_000L) { oldJobs.joinAll() }
                assertEquals(expected, store.maintenanceState.value.tmdbTestStatus)
            } finally {
                releaseFirst.countDown()
                scope.cancel()
            }
        }

        // 4. 切换到空密钥：立即显示未配置且无新增请求，旧在途成功/失败均不得回写
        for (oldCode in listOf(401, 200)) {
            val key = AtomicReference("old-demo")
            val oldStarted = CountDownLatch(2)
            val oldExited = CountDownLatch(2)
            val releaseOld = CountDownLatch(1)
            val totalHttpCalls = AtomicInteger(0)
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val store = MainStateStore(MainUiState())
                val http = mockHttp { req ->
                    totalHttpCalls.incrementAndGet()
                    oldStarted.countDown()
                    try {
                        releaseOld.await(10, TimeUnit.SECONDS)
                        if (oldCode == 200) jsonResponse(req, 200, """{"results":[{"id":8,"title":"Old"}]}""")
                        else jsonResponse(req, 401, """{"status_message":"secret-old-401"}""")
                    } finally {
                        oldExited.countDown()
                    }
                }
                val metaRepo = MetadataRepository(FakeMetadataCacheDao(), http, tmdbKeyProvider = { key.get() })
                val coordinator = newMaintenanceCoordinator(
                    store = store,
                    metaRepo = metaRepo,
                    scope = scope,
                    settingsState = { AppSettingsStore.Settings(tmdbApiKey = key.get()) },
                )
                coordinator.testTmdbConnection()
                assertTrue(oldStarted.await(4, TimeUnit.SECONDS))
                val oldJobs = scope.coroutineContext.job.children.toList()
                val callsBeforeBlank = totalHttpCalls.get()
                key.set("")
                coordinator.testTmdbConnection()
                withTimeout(4_000L) { scope.coroutineContext.job.children.filter { it !in oldJobs }.toList().joinAll() }
                assertEquals("未配置 Key（使用维基）", store.maintenanceState.value.tmdbTestStatus)
                assertEquals(callsBeforeBlank, totalHttpCalls.get())
                releaseOld.countDown()
                assertTrue(oldExited.await(4, TimeUnit.SECONDS))
                withTimeout(4_000L) { oldJobs.joinAll() }
                assertEquals("未配置 Key（使用维基）", store.maintenanceState.value.tmdbTestStatus)
                assertEquals(callsBeforeBlank, totalHttpCalls.get())
            } finally {
                releaseOld.countDown()
                scope.cancel()
            }
        }

        // 5. 取消测试任务：CancellationException 向上传播且不得回写成功或失败
        for (delayedCode in listOf(200, 401)) {
            val started = CountDownLatch(2)
            val exited = CountDownLatch(2)
            val release = CountDownLatch(1)
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val store = MainStateStore(MainUiState())
                val http = mockHttp { req ->
                    started.countDown()
                    try {
                        release.await(10, TimeUnit.SECONDS)
                        if (delayedCode == 200) jsonResponse(req, 200, """{"results":[{"id":9,"title":"Late"}]}""")
                        else jsonResponse(req, 401, """{"status_message":"secret-late-401"}""")
                    } finally {
                        exited.countDown()
                    }
                }
                val metaRepo = MetadataRepository(FakeMetadataCacheDao(), http, tmdbKeyProvider = { "old-demo" })
                val coordinator = newMaintenanceCoordinator(
                    store = store,
                    metaRepo = metaRepo,
                    scope = scope,
                    settingsState = { AppSettingsStore.Settings(tmdbApiKey = "old-demo") },
                )
                coordinator.testTmdbConnection()
                assertTrue(started.await(4, TimeUnit.SECONDS))
                withTimeout(4_000L) { store.maintenanceState.first { it.tmdbTestStatus == "测试中…" } }
                val activeJob = scope.coroutineContext.job.children.single()
                val completionCause = kotlinx.coroutines.CompletableDeferred<Throwable?>()
                activeJob.invokeOnCompletion { cause -> completionCause.complete(cause) }
                activeJob.cancel()
                release.countDown()
                withTimeout(4_000L) { activeJob.join() }
                assertTrue(exited.await(4, TimeUnit.SECONDS))
                assertTrue("取消必须向上传播 CancellationException", withTimeout(4_000L) { completionCause.await() } is CancellationException)
                assertEquals("测试中…", store.maintenanceState.value.tmdbTestStatus)
            } finally {
                release.countDown()
                scope.cancel()
            }
        }
    }

    @Test
    fun observeTmdbSettingsClearsStaleStatusAndPreservesImmediateRetest() = runBlocking {
        val syntheticBearer = "test.only." + "o".repeat(45)
        val settingsFlow = MutableStateFlow(AppSettingsStore.Settings(tmdbApiKey = "key-a"))
        val buildKeyReads = MutableStateFlow(0)
        val cStarted = CountDownLatch(2)
        val cExited = CountDownLatch(2)
        val releaseC = CountDownLatch(1)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val store = MainStateStore(MainUiState())
            val http = mockHttp { req ->
                val isKeyC = req.url.queryParameter("api_key") == "key-c"
                if (isKeyC) {
                    cStarted.countDown()
                    try {
                        releaseC.await(10, TimeUnit.SECONDS)
                        jsonResponse(req, 401, """{"status_message":"secret-c-401"}""")
                    } finally {
                        cExited.countDown()
                    }
                } else {
                    jsonResponse(req, 200, """{"results":[{"id":1,"title":"Hit"}]}""")
                }
            }
            val metaRepo = MetadataRepository(FakeMetadataCacheDao(), http, tmdbKeyProvider = { settingsFlow.value.tmdbApiKey })
            val coordinator = newMaintenanceCoordinator(
                store = store,
                metaRepo = metaRepo,
                scope = scope,
                settingsState = { settingsFlow.value },
                buildTmdbApiKey = {
                    buildKeyReads.value += 1
                    ""
                },
            )
            val observerJob = coordinator.observeTmdbSettings(settingsFlow)

            // 1. 测试 key-a 成功 -> 仅保存 key-b 不重测 -> 清除旧状态
            coordinator.testTmdbConnection()
            withTimeout(4_000L) { scope.coroutineContext.job.children.filter { it !== observerJob }.toList().joinAll() }
            assertEquals("连接成功（2 条）", store.maintenanceState.value.tmdbTestStatus)
            settingsFlow.value = AppSettingsStore.Settings(tmdbApiKey = "key-b")
            withTimeout(4_000L) { store.maintenanceState.first { it.tmdbTestStatus == null } }

            // 2. 测试 key-b 成功 -> 仅清空不重测 -> 清除旧状态
            coordinator.testTmdbConnection()
            withTimeout(4_000L) { scope.coroutineContext.job.children.filter { it !== observerJob }.toList().joinAll() }
            assertEquals("连接成功（2 条）", store.maintenanceState.value.tmdbTestStatus)
            settingsFlow.value = AppSettingsStore.Settings(tmdbApiKey = "")
            withTimeout(4_000L) { store.maintenanceState.first { it.tmdbTestStatus == null } }

            // 3. 测试空 Key -> 仅保存 key-c 不重测 -> 清除“未配置 Key”状态
            coordinator.testTmdbConnection()
            withTimeout(4_000L) { scope.coroutineContext.job.children.filter { it !== observerJob }.toList().joinAll() }
            assertEquals("未配置 Key（使用维基）", store.maintenanceState.value.tmdbTestStatus)
            settingsFlow.value = AppSettingsStore.Settings(tmdbApiKey = "key-c")
            withTimeout(4_000L) { store.maintenanceState.first { it.tmdbTestStatus == null } }

            // 4. key-c 在途测试中仅保存 key-d -> 取消旧在途测试、清除状态，且旧延迟失败不得回写
            coordinator.testTmdbConnection()
            assertTrue(cStarted.await(4, TimeUnit.SECONDS))
            withTimeout(4_000L) { store.maintenanceState.first { it.tmdbTestStatus == "测试中…" } }
            val inFlightC = scope.coroutineContext.job.children.filter { it !== observerJob }.toList()
            settingsFlow.value = AppSettingsStore.Settings(tmdbApiKey = "key-d")
            withTimeout(4_000L) { store.maintenanceState.first { it.tmdbTestStatus == null } }
            assertTrue(inFlightC.all { it.isCancelled })
            releaseC.countDown()
            assertTrue(cExited.await(4, TimeUnit.SECONDS))
            withTimeout(4_000L) { inFlightC.joinAll() }
            assertNull(store.maintenanceState.value.tmdbTestStatus)

            // 5. 测试 key-d 成功 -> 仅修改首尾空白或无关设置 -> 状态保留不误清
            coordinator.testTmdbConnection()
            withTimeout(4_000L) { scope.coroutineContext.job.children.filter { it !== observerJob }.toList().joinAll() }
            assertEquals("连接成功（2 条）", store.maintenanceState.value.tmdbTestStatus)
            val readsBeforeTrim = buildKeyReads.value
            settingsFlow.value = AppSettingsStore.Settings(tmdbApiKey = "  key-d  ")
            withTimeout(4_000L) { buildKeyReads.first { it > readsBeforeTrim } }
            assertEquals("连接成功（2 条）", store.maintenanceState.value.tmdbTestStatus)
            val readsBeforeUnrelated = buildKeyReads.value
            settingsFlow.value = AppSettingsStore.Settings(tmdbApiKey = "  key-d  ", skipIntro = false)
            withTimeout(4_000L) { buildKeyReads.first { it > readsBeforeUnrelated } }
            assertEquals("连接成功（2 条）", store.maintenanceState.value.tmdbTestStatus)

            // 6. 模拟 SettingsServiceSections“测试连接”顺序：先更新设置再立即测试，观察者不得误取消或清掉新结果
            settingsFlow.value = AppSettingsStore.Settings(tmdbApiKey = syntheticBearer)
            coordinator.testTmdbConnection()
            withTimeout(4_000L) { scope.coroutineContext.job.children.filter { it !== observerJob }.toList().joinAll() }
            val readsAfterImmediate = buildKeyReads.value
            settingsFlow.value = AppSettingsStore.Settings(tmdbApiKey = syntheticBearer, skipIntro = false)
            withTimeout(4_000L) { buildKeyReads.first { it > readsAfterImmediate } }
            val immediateStatus = store.maintenanceState.value.tmdbTestStatus
            assertEquals("连接成功（2 条）", immediateStatus)
            assertNoSensitiveLeak(immediateStatus!!, listOf(syntheticBearer))
        } finally {
            releaseC.countDown()
            scope.cancel()
        }
    }
}
