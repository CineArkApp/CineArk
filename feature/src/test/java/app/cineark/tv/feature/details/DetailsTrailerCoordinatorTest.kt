package app.cineark.tv.feature.details

import app.cineark.tv.core.auth.store.db.ServerAccount
import app.cineark.tv.core.auth.store.db.ServerAccountDao
import app.cineark.tv.core.auth.store.db.ServerProfileUpdate
import app.cineark.tv.feature.metadata.providers.ExternalVideoProvider
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.ServerRepository
import app.cineark.tv.feature.state.DetailsUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DetailsTrailerCoordinatorTest {

    private fun stubServerRepo(): ServerRepository {
        val dao = object : ServerAccountDao {
            override suspend fun all(): List<ServerAccount> = emptyList()
            override suspend fun byServerId(serverId: String): ServerAccount? = null
            override suspend fun active(): ServerAccount? = null
            override suspend fun upsert(account: ServerAccount): Long = 1L
            override suspend fun delete(id: Long) = Unit
            override suspend fun deleteByServerId(serverId: String) = Unit
            override suspend fun updateProfileFields(profile: ServerProfileUpdate) = 0
            override suspend fun touch(id: Long, ts: Long) = Unit
        }
        return ServerRepository(dao, OkHttpClient())
    }

    @Test
    fun sameContentRefreshesChangedLinksAndDoesNotReplayFailedCandidates() = runBlocking {
        val old = "https://cdn.example.test/old.mp4"
        val fresh = "https://cdn.example.test/new.mp4"
        val item = LibraryItem("movie", "Demo", ItemType.MOVIE, remoteTrailerUrl = old)
        var state = DetailsUiState(currentItem = item)
        val coordinator = DetailsTrailerCoordinator(
            serverRepository = { error("unused") }, externalVideoProvider = { error("unused") },
            scope = this, readDetails = { state }, detailServer = { null }, currentEpoch = { 1L },
        )
        suspend fun request(expected: String?) {
            coordinator.requestTrailer()
            kotlinx.coroutines.yield()
            assertEquals(expected, coordinator.detailsTrailerUrl.value)
        }
        request(old)
        coordinator.onPlaybackError(old)
        request(null)
        state = state.copy(currentItem = item.copy(remoteTrailerUrl = fresh))
        request(fresh)
        coordinator.cancelAndClear()
        fun external(url: String) = ExternalVideoProvider.ExternalVideo("video", url, "imdb")
        state = state.copy(currentItem = item.copy(remoteTrailerUrl = null), externalVideos = listOf(external(old)))
        request(old)
        state = state.copy(externalVideos = listOf(external(fresh)))
        request(fresh)
        state = state.copy(externalVideos = listOf(external(old), external(fresh)))
        request(old)
        coordinator.onPlaybackError(old)
        assertEquals(fresh, coordinator.detailsTrailerUrl.value)
        coordinator.cancelAndClear()
        request(fresh)
    }

    @Test
    fun resolvesDirectTrailerSkipsWebPagesAndFailsOverCandidates() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            var state = DetailsUiState(
                currentItem = LibraryItem(
                    id = "m-1",
                    name = "Demo Movie",
                    type = ItemType.MOVIE,
                    remoteTrailerUrl = "https://www.youtube.com/watch?v=abc123",
                ),
                externalVideos = listOf(
                    ExternalVideoProvider.ExternalVideo("B站链接", "https://www.bilibili.com/video/BV1xx", "web"),
                    ExternalVideoProvider.ExternalVideo("豆瓣预告", "https://cdn.example.test/douban.mp4", "douban"),
                    ExternalVideoProvider.ExternalVideo("IMDb预告", "https://cdn.example.test/imdb.mp4", "imdb"),
                ),
            )
            val coordinator = DetailsTrailerCoordinator(
                serverRepository = { stubServerRepo() },
                externalVideoProvider = { ExternalVideoProvider(OkHttpClient()) },
                scope = scope,
                readDetails = { state },
                detailServer = { null },
                currentEpoch = { 1L },
            )

            coordinator.requestTrailer()
            repeat(40) {
                if (coordinator.detailsTrailerUrl.value != null) return@repeat
                delay(15)
            }
            assertEquals("https://cdn.example.test/douban.mp4", coordinator.detailsTrailerUrl.value)

            // 播放失败后自动回退到下一条直链候选
            coordinator.onPlaybackError("https://cdn.example.test/douban.mp4")
            assertEquals("https://cdn.example.test/imdb.mp4", coordinator.detailsTrailerUrl.value)

            // 所有候选均失败后置空
            coordinator.onPlaybackError("https://cdn.example.test/imdb.mp4")
            assertNull(coordinator.detailsTrailerUrl.value)

            // 直接远程 MP4 优先命中，cancelAndClear 立即复位
            state = DetailsUiState(
                currentItem = LibraryItem(
                    id = "m-2",
                    name = "Direct MP4 Movie",
                    type = ItemType.MOVIE,
                    remoteTrailerUrl = "https://cdn.example.test/direct.mp4",
                ),
            )
            coordinator.requestTrailer()
            repeat(40) {
                if (coordinator.detailsTrailerUrl.value != null) return@repeat
                delay(15)
            }
            assertEquals("https://cdn.example.test/direct.mp4", coordinator.detailsTrailerUrl.value)
            coordinator.cancelAndClear()
            assertNull(coordinator.detailsTrailerUrl.value)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun collectsMultipleTrailersInOrderAndPrunesFailedItemWithoutDroppingQueue() = runBlocking {
        val t1 = "https://cdn.example.test/trailer-1.mp4"
        val t2 = "https://cdn.example.test/trailer-2.mp4"
        val t3 = "https://cdn.example.test/trailer-3.mp4"
        val state = DetailsUiState(
            currentItem = LibraryItem(id = "multi-1", name = "Multi Trailer Show", type = ItemType.SERIES),
            externalVideos = listOf(
                ExternalVideoProvider.ExternalVideo("预告1", t1, "douban"),
                ExternalVideoProvider.ExternalVideo("预告2", t2, "douban"),
                ExternalVideoProvider.ExternalVideo("预告3", t3, "imdb"),
            ),
        )
        val coordinator = DetailsTrailerCoordinator(
            serverRepository = { stubServerRepo() },
            externalVideoProvider = { ExternalVideoProvider(OkHttpClient()) },
            scope = this,
            readDetails = { state },
            detailServer = { null },
            currentEpoch = { 1L },
        )

        coordinator.requestTrailer()
        kotlinx.coroutines.yield()
        assertEquals(listOf(t1, t2, t3), coordinator.detailsTrailerUrls.value)
        assertEquals(t1, coordinator.detailsTrailerUrl.value)

        // 队列中间第 2 条失败时，只剔除第 2 条并保留 1、3 顺序循环
        coordinator.onPlaybackError(t2)
        assertEquals(listOf(t1, t3), coordinator.detailsTrailerUrls.value)
        assertEquals(t1, coordinator.detailsTrailerUrl.value)

        // 第 1 条失败后继续保留第 3 条
        coordinator.onPlaybackError(t1)
        assertEquals(listOf(t3), coordinator.detailsTrailerUrls.value)
        assertEquals(t3, coordinator.detailsTrailerUrl.value)
    }
}
