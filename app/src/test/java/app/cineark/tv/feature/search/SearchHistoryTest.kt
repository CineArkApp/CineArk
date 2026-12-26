package app.cineark.tv.feature.search

import app.cineark.tv.core.auth.store.db.ServerAccount
import app.cineark.tv.core.auth.store.db.ServerAccountDao
import app.cineark.tv.core.auth.store.db.ServerProfileUpdate
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.ServerRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import app.cineark.tv.feature.state.MainStateStore
import app.cineark.tv.feature.state.MainUiState
import app.cineark.tv.feature.state.forAccount

class SearchHistoryTest {

    private class FakeSearchHistoryStorage(initial: List<String> = emptyList()) : SearchHistoryStorage {
        var stored: List<String> = initial
        override fun load(): List<String> = stored
        override fun save(entries: List<String>) {
            stored = entries
        }
    }

    private class EmptyServerDao : ServerAccountDao {
        override suspend fun all(): List<ServerAccount> = emptyList()
        override suspend fun byServerId(serverId: String): ServerAccount? = null
        override suspend fun active(): ServerAccount? = null
        override suspend fun upsert(account: ServerAccount): Long = 0L
        override suspend fun updateProfileFields(profile: ServerProfileUpdate): Int = 0
        override suspend fun delete(id: Long) = Unit
        override suspend fun deleteByServerId(serverId: String) = Unit
        override suspend fun touch(id: Long, ts: Long) = Unit
    }

    private fun mockHttp(handler: () -> Pair<Int, String>): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val (code, body) = handler()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

    @Test
    fun encodeDecodeAndNormalizePreserveSpecialCharactersDeduplicateAndCap() {
        val encoded = SearchHistoryStore.encodeSearchHistory(
            listOf("  你好，李焕英  ", "Dune: Part Two", "dune: part two", "", "   ", "\"Fast, Furious\""),
        )
        val decoded = SearchHistoryStore.decodeSearchHistory(encoded)
        assertEquals(listOf("你好，李焕英", "Dune: Part Two", "\"Fast, Furious\""), decoded)

        assertEquals(emptyList<String>(), SearchHistoryStore.decodeSearchHistory("{broken-json"))
        assertEquals(emptyList<String>(), SearchHistoryStore.decodeSearchHistory(null))

        var history = emptyList<String>()
        for (i in 1..20) {
            history = SearchHistoryStore.recordSearchHistoryEntry(history, "关键词$i", maxEntries = 16)
        }
        assertEquals(16, history.size)
        assertEquals("关键词20", history.first())
        assertEquals("关键词5", history.last())

        val promoted = SearchHistoryStore.recordSearchHistoryEntry(listOf("三体", "Dune", "流浪地球"), "dune")
        assertEquals(listOf("dune", "三体", "流浪地球"), promoted)

        val removed = SearchHistoryStore.removeSearchHistoryEntry(promoted, "DUNE")
        assertEquals(listOf("三体", "流浪地球"), removed)
    }

    @Test
    fun onlyConfirmedSearchRecordsHistoryEvenWhenDebouncedSearchIsInFlight() = runBlocking {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val http = mockHttp {
            started.countDown()
            release.await(5, TimeUnit.SECONDS)
            200 to """{"Items":[]}"""
        }
        val repo = ServerRepository(EmptyServerDao(), http)
        val server = MediaServer("s1", "Emby", "https://srv.test", ServerType.EMBY, "token", "u1")
        val storage = FakeSearchHistoryStorage()
        val store = MainStateStore(MainUiState(servers = listOf(server), activeServer = server))
        val coordinator = CrossServerAndSearchCoordinator(
            serverRepository = { repo },
            metadataRepository = { error("tmdb disabled") },
            settingsState = { AppSettingsStore.Settings(searchSource = "媒体库") },
            scope = this,
            readAccount = { store.accountState.value },
            readSearch = { store.searchState.value },
            readDetails = { store.detailsState.value },
            updateSearch = store::updateSearch,
            updateDetails = store::updateDetails,
            currentEpoch = { 1L },
            searchHistoryStorage = storage,
        )
        try {
            // 输入防抖触发实时搜索，不应写入历史记录
            coordinator.scheduleSearch("沙丘")
            kotlinx.coroutines.withTimeout(4_000L) {
                while (started.count != 0L) delay(10)
            }
            assertEquals(emptyList<String>(), store.value.searchHistory)
            assertEquals(emptyList<String>(), storage.stored)

            // 在防抖搜索仍在途时用户按确认搜索，仍应记录历史
            coordinator.search("沙丘", recordHistory = true)
            assertEquals(listOf("沙丘"), store.value.searchHistory)
            assertEquals(listOf("沙丘"), storage.stored)
        } finally {
            release.countDown()
            coordinator.cancelSearch()
            coroutineContext.job.children.toList().joinAll()
        }
    }

    @Test
    fun sharedHistoryPersistsAcrossAccountSwitchRemovalAndSupportsDeleteAndClear() = runBlocking {
        val http = mockHttp { 200 to """{"Items":[]}""" }
        val repo = ServerRepository(EmptyServerDao(), http)
        val serverA = MediaServer("s1", "SrvA", "https://a.test", ServerType.JELLYFIN, "t1", "u1")
        val serverB = MediaServer("s2", "SrvB", "https://b.test", ServerType.JELLYFIN, "t2", "u2")
        val storage = FakeSearchHistoryStorage(listOf("星际穿越", "盗梦空间"))
        val store = MainStateStore(MainUiState(servers = listOf(serverA, serverB), activeServer = serverA))
        val coordinator = CrossServerAndSearchCoordinator(
            serverRepository = { repo },
            metadataRepository = { error("tmdb disabled") },
            settingsState = { AppSettingsStore.Settings(searchSource = "媒体库") },
            scope = this,
            readAccount = { store.accountState.value },
            readSearch = { store.searchState.value },
            readDetails = { store.detailsState.value },
            updateSearch = store::updateSearch,
            updateDetails = store::updateDetails,
            currentEpoch = { 1L },
            searchHistoryStorage = storage,
        )
        try {
            coordinator.hydrateSearchHistory()
            assertEquals(listOf("星际穿越", "盗梦空间"), store.value.searchHistory)

            coordinator.search("黑客帝国", recordHistory = true)
            delay(50)
            assertEquals(listOf("黑客帝国", "星际穿越", "盗梦空间"), store.value.searchHistory)

            // 切换账号与移除服务器都不清空共享搜索历史
            coordinator.onAccountSwitched()
            store.replace(store.value.forAccount(serverB))
            assertEquals(listOf("黑客帝国", "星际穿越", "盗梦空间"), store.value.searchHistory)

            coordinator.onServerRemoved(serverA.id)
            assertEquals(listOf("黑客帝国", "星际穿越", "盗梦空间"), store.value.searchHistory)

            // 删除单条与清空全部
            coordinator.removeSearchHistory("星际穿越")
            assertEquals(listOf("黑客帝国", "盗梦空间"), store.value.searchHistory)
            assertEquals(listOf("黑客帝国", "盗梦空间"), storage.stored)

            coordinator.clearSearchHistory()
            assertEquals(emptyList<String>(), store.value.searchHistory)
            assertEquals(emptyList<String>(), storage.stored)
        } finally {
            coordinator.cancelSearch()
            coroutineContext.job.children.toList().joinAll()
        }
    }

    @Test
    fun clearBeforeDelayedHydrateIsNotOverwrittenByStaleDiskData() = runBlocking {
        val storage = FakeSearchHistoryStorage(listOf("旧记录"))
        val store = MainStateStore(MainUiState())
        val coordinator = CrossServerAndSearchCoordinator(
            serverRepository = { error("unused") },
            metadataRepository = { error("unused") },
            settingsState = { AppSettingsStore.Settings() },
            scope = this,
            readAccount = { store.accountState.value },
            readSearch = { store.searchState.value },
            readDetails = { store.detailsState.value },
            updateSearch = store::updateSearch,
            updateDetails = store::updateDetails,
            currentEpoch = { 1L },
            searchHistoryStorage = storage,
        )

        coordinator.clearSearchHistory()
        coordinator.hydrateSearchHistory()

        assertEquals(emptyList<String>(), store.value.searchHistory)
        assertEquals(emptyList<String>(), storage.stored)
    }
}
