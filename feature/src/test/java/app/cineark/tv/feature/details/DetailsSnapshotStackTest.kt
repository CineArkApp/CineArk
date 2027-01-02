package app.cineark.tv.feature.details

import app.cineark.tv.core.auth.store.db.ServerAccount
import app.cineark.tv.core.auth.store.db.ServerAccountDao
import app.cineark.tv.core.auth.store.db.ServerProfileUpdate
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.data.home.ChartMediaType
import app.cineark.tv.core.data.home.ChartSource
import app.cineark.tv.core.data.home.ChartWork
import app.cineark.tv.core.data.home.HomeChartRow
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.metadata.AggregatedMetadata
import app.cineark.tv.feature.metadata.CastMember
import app.cineark.tv.feature.metadata.providers.ExternalVideoProvider
import app.cineark.tv.feature.server.HomeLibrarySection
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.ServerRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import app.cineark.tv.feature.server.CrossServerVersionCandidate
import app.cineark.tv.feature.state.DetailsUiState
import app.cineark.tv.feature.state.MainStateStore
import app.cineark.tv.feature.state.MainUiState
import app.cineark.tv.feature.state.PersonDetailsState
import app.cineark.tv.feature.state.applyItemFavoriteLocally
import app.cineark.tv.feature.state.applyItemPlayedLocally
import app.cineark.tv.feature.state.applyResumeRemovedLocally
import app.cineark.tv.feature.state.toDetailsState

class DetailsSnapshotStackTest {

    private val serverA = MediaServer(
        id = "srv-a",
        name = "主服 A",
        baseUrl = "http://a.test:8096",
        type = ServerType.JELLYFIN,
        accessToken = "tok-a",
        userId = "u-a",
    )

    private val serverB = MediaServer(
        id = "srv-b",
        name = "跨服 B",
        baseUrl = "http://b.test:8096",
        type = ServerType.EMBY,
        accessToken = "tok-b",
        userId = "u-b",
    )

    private fun sampleItem(id: String, type: ItemType = ItemType.MOVIE, seriesId: String? = null) =
        LibraryItem(id = id, name = "Title-$id", type = type, seriesId = seriesId)

    private fun samplePerson(name: String, server: MediaServer? = serverA) =
        PersonDetailsState(
            member = CastMember(name = name, character = "角色"),
            biography = "Bio-$name",
            works = listOf(sampleItem("w-$name")),
            loading = false,
            server = server,
        )

    @Test
    fun emptyStackIgnoresBlankPushesAndReturnsNullOnPop() {
        val stack = DetailsSnapshotStack()

        assertNull(stack.popDetail())
        assertNull(stack.popPerson())
        assertFalse(stack.pushDetail(DetailsUiState(), serverA))
        assertFalse(stack.pushPerson(DetailsUiState()))
        assertNull(stack.popDetail())
        assertNull(stack.popPerson())

        // 仅有元数据（如搜索命中/榜单条目）仍允许入栈
        val metadataOnly = DetailsUiState(metadata = AggregatedMetadata(title = "纯元数据作品"))
        assertTrue(stack.pushDetail(metadataOnly, null))
        val restored = stack.popDetail()
        assertEquals("纯元数据作品", restored?.metadata?.title)
        assertNull(restored?.currentItem)
        assertNull(restored?.detailServer)
        assertNull(stack.popDetail())
    }

    @Test
    fun multiLevelLifoPreservesAllDetailFieldsInOrder() {
        val stack = DetailsSnapshotStack()
        val video1 = ExternalVideoProvider.ExternalVideo(title = "预告1", url = "https://v.test/1", source = "imdb")
        val video2 = ExternalVideoProvider.ExternalVideo(title = "预告2", url = "https://v.test/2", source = "douban")

        val state1 = DetailsUiState(
            currentItem = sampleItem("s1", ItemType.SERIES),
            currentItemFavoriteOverride = true,
            metadata = AggregatedMetadata(title = "剧集一"),
            similarItems = listOf(sampleItem("sim-1")),
            seasons = listOf(sampleItem("sea-1", ItemType.SEASON, seriesId = "s1")),
            episodes = listOf(sampleItem("ep-1", ItemType.EPISODE, seriesId = "s1")),
            selectedSeasonId = "sea-1",
            lastPlayedEpisodeId = "ep-1",
            detailsPreviewEpisode = sampleItem("ep-1", ItemType.EPISODE, seriesId = "s1"),
            externalVideos = listOf(video1),
        )
        val state2 = DetailsUiState(
            currentItem = sampleItem("m2", ItemType.MOVIE),
            currentItemFavoriteOverride = false,
            metadata = AggregatedMetadata(title = "电影二"),
            similarItems = listOf(sampleItem("sim-2")),
            seasons = emptyList(),
            episodes = emptyList(),
            selectedSeasonId = null,
            lastPlayedEpisodeId = null,
            detailsPreviewEpisode = null,
            externalVideos = listOf(video2),
        )
        val state3 = DetailsUiState(
            currentItem = sampleItem("m3", ItemType.MOVIE),
            metadata = AggregatedMetadata(title = "电影三"),
        )

        assertTrue(stack.pushDetail(state1, serverA))
        assertTrue(stack.pushDetail(state2, serverB))
        assertTrue(stack.pushDetail(state3, null))

        val pop3 = stack.popDetail()!!
        assertEquals("m3", pop3.currentItem?.id)
        assertNull(pop3.detailServer)

        val pop2 = stack.popDetail()!!
        assertEquals(serverB, pop2.detailServer)
        assertEquals("m2", pop2.currentItem?.id)
        assertEquals(false, pop2.currentItemFavoriteOverride)
        assertEquals("电影二", pop2.metadata?.title)
        assertEquals(listOf("sim-2"), pop2.similarItems.map { it.id })
        assertEquals(listOf(video2), pop2.externalVideos)

        val pop1 = stack.popDetail()!!
        assertEquals(serverA, pop1.detailServer)
        assertEquals("s1", pop1.currentItem?.id)
        assertEquals(true, pop1.currentItemFavoriteOverride)
        assertEquals("剧集一", pop1.metadata?.title)
        assertEquals(listOf("sim-1"), pop1.similarItems.map { it.id })
        assertEquals(listOf("sea-1"), pop1.seasons.map { it.id })
        assertEquals(listOf("ep-1"), pop1.episodes.map { it.id })
        assertEquals("sea-1", pop1.selectedSeasonId)
        assertEquals("ep-1", pop1.lastPlayedEpisodeId)
        assertEquals("ep-1", pop1.detailsPreviewEpisode?.id)
        assertEquals(listOf(video1), pop1.externalVideos)

        assertNull(stack.popDetail())
    }

    @Test
    fun detailAndPersonStacksOperateIndependentlyWhenInterleaved() {
        val stack = DetailsSnapshotStack()
        val person1 = samplePerson("演员甲", serverA)
        val person2 = samplePerson("演员乙", serverB)

        assertTrue(stack.pushDetail(DetailsUiState(currentItem = sampleItem("d1")), serverA))
        assertTrue(stack.pushPerson(DetailsUiState(personDetails = person1)))
        assertTrue(stack.pushDetail(DetailsUiState(currentItem = sampleItem("d2")), serverB))
        assertTrue(stack.pushPerson(DetailsUiState(personDetails = person2)))

        var ui = DetailsUiState(
            currentItem = sampleItem("d3"),
            personDetails = samplePerson("演员丙", serverB),
        )

        // 仅恢复人物栈不影响详情条目
        val p2 = stack.popPerson()!!
        ui = DetailsSnapshotStack.restorePersonState(ui, p2)
        assertEquals("演员乙", ui.personDetails?.member?.name)
        assertEquals("d3", ui.currentItem?.id)

        // 仅恢复详情栈不影响人物状态
        val d2 = stack.popDetail()!!
        ui = DetailsSnapshotStack.restoreDetailState(ui, d2)
        assertEquals("d2", ui.currentItem?.id)
        assertEquals("演员乙", ui.personDetails?.member?.name)

        val p1 = stack.popPerson()!!
        ui = DetailsSnapshotStack.restorePersonState(ui, p1)
        assertEquals("演员甲", ui.personDetails?.member?.name)
        assertEquals("d2", ui.currentItem?.id)

        val d1 = stack.popDetail()!!
        ui = DetailsSnapshotStack.restoreDetailState(ui, d1)
        assertEquals("d1", ui.currentItem?.id)
        assertEquals("演员甲", ui.personDetails?.member?.name)

        assertNull(stack.popDetail())
        assertNull(stack.popPerson())
    }

    @Test
    fun restoreDetailStatePreservesUpdatedHomeDataAndResetsTransientFields() {
        val stack = DetailsSnapshotStack()
        val snapItem = sampleItem("orig-series", ItemType.SERIES)
        val snapState = DetailsUiState(
            currentItem = snapItem,
            currentItemFavoriteOverride = true,
            metadata = AggregatedMetadata(title = "原剧集"),
            similarItems = listOf(sampleItem("orig-sim")),
            seasons = listOf(sampleItem("sea-1", ItemType.SEASON, seriesId = "orig-series")),
            episodes = listOf(sampleItem("ep-1", ItemType.EPISODE, seriesId = "orig-series")),
            selectedSeasonId = "sea-1",
            lastPlayedEpisodeId = "ep-1",
            detailsPreviewEpisode = sampleItem("ep-1", ItemType.EPISODE, seriesId = "orig-series"),
        )
        assertTrue(stack.pushDetail(snapState, serverB))

        val freshView = MediaLibraryView(id = "v-movies", name = "电影", collectionType = "movies")
        val freshChart = HomeChartRow(
            key = "chart-1",
            title = "热门",
            isLandscape = false,
            works = listOf(ChartWork(id = "cw-1", title = "热片", mediaType = ChartMediaType.MOVIE, source = ChartSource.TMDB)),
        )
        val store = MainStateStore(
            MainUiState(
                activeServer = serverA,
                items = listOf(sampleItem("new-home-1"), sampleItem("new-home-2")),
                resumeItems = listOf(sampleItem("new-resume")),
                heroItems = listOf(sampleItem("new-hero")),
                favorites = listOf(sampleItem("new-fav")),
                libraryViews = listOf(freshView),
                librarySections = listOf(HomeLibrarySection(freshView, listOf(sampleItem("sec-1")))),
                homeCharts = listOf(freshChart),
                itemFavoriteOverrides = mapOf((serverA.id to "new-fav") to true),
                currentItem = sampleItem("nested-movie"),
                metadata = AggregatedMetadata(title = "二级详情"),
                crossServerVersions = listOf(
                    CrossServerVersionCandidate(
                        key = "k1",
                        server = serverB,
                        item = sampleItem("nested-movie"),
                        serverLabel = "跨服 B",
                        displayName = "4K",
                        resolutionSpec = "4K",
                        detailSpec = "HEVC",
                    ),
                ),
                crossServerSearching = true,
                crossServerServerCount = 2,
                loading = true,
                error = "首页旧错误",
                libraryLoading = true,
                libraryError = "库旧错误",
                detailsLoading = true,
                detailsError = "加载失败",
            ),
        )

        val popped = stack.popDetail()!!
        store.updateDetails { DetailsSnapshotStack.restoreDetailState(it, popped) }
        val restored = store.value

        // 恢复原快照详情字段与跨服标识
        assertEquals(serverB, popped.detailServer)
        assertEquals("orig-series", restored.currentItem?.id)
        assertEquals(true, restored.currentItemFavoriteOverride)
        assertEquals("原剧集", restored.metadata?.title)
        assertEquals(listOf("orig-sim"), restored.similarItems.map { it.id })
        assertEquals("sea-1", restored.selectedSeasonId)
        assertEquals("ep-1", restored.lastPlayedEpisodeId)
        assertEquals("ep-1", restored.detailsPreviewEpisode?.id)

        // 清理跨服搜索结果与详情加载/错误，绝不影响首页和媒体库的加载/错误
        assertTrue(restored.crossServerVersions.isEmpty())
        assertFalse(restored.crossServerSearching)
        assertEquals(0, restored.crossServerServerCount)
        assertFalse(restored.detailsLoading)
        assertNull(restored.detailsError)
        assertTrue(restored.loading)
        assertEquals("首页旧错误", restored.error)
        assertTrue(restored.libraryLoading)
        assertEquals("库旧错误", restored.libraryError)

        // 保留当前账号的新首页数据
        assertEquals(serverA, restored.activeServer)
        assertEquals(listOf("new-home-1", "new-home-2"), restored.items.map { it.id })
        assertEquals(listOf("new-resume"), restored.resumeItems.map { it.id })
        assertEquals(listOf("new-hero"), restored.heroItems.map { it.id })
        assertEquals(listOf("new-fav"), restored.favorites.map { it.id })
        assertEquals(listOf(freshView), restored.libraryViews)
        assertEquals(1, restored.librarySections.size)
        assertEquals(listOf(freshChart), restored.homeCharts)
        assertEquals(mapOf((serverA.id to "new-fav") to true), restored.itemFavoriteOverrides)
    }

    @Test
    fun clearEmptiesBothDetailAndPersonStacks() {
        val stack = DetailsSnapshotStack()
        assertTrue(stack.pushDetail(DetailsUiState(currentItem = sampleItem("d1")), serverA))
        assertTrue(stack.pushPerson(DetailsUiState(personDetails = samplePerson("演员"))))

        stack.clear()

        assertNull(stack.popDetail())
        assertNull(stack.popPerson())
    }

    @Test
    fun candidatePlaybackRestoresOriginalServerAndSeasonWithoutPoppingNestedDetails() {
        val original = sampleItem("same", ItemType.SERIES)
        val ep = sampleItem("same-ep", ItemType.EPISODE, original.id)
        val store = MainStateStore(MainUiState(activeServer = serverA, currentItem = sampleItem("parent")))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val coordinator = DetailsNavigationCoordinator(
            serverRepository = { error("unused") }, metadataRepository = { error("unused") },
            playbackPositionDao = { error("unused") }, externalVideoProvider = { error("unused") },
            settingsState = { AppSettingsStore.Settings() }, scope = scope,
            readAccount = { store.accountState.value }, readDetails = { store.detailsState.value },
            readPersonal = { store.personalState.value }, readResumeItems = { store.homeState.value.resumeItems },
            updateDetails = store::updateDetails,
            applyFavoriteLocally = { serverId, item, nextFav, sameServer, isActive ->
                store.applyItemFavoriteLocally(serverId, item, nextFav, sameServer, isActive, insertIfMissingInPersonal = true)
            },
            applyPlayedLocally = store::applyItemPlayedLocally,
            applyResumeRemovedLocally = store::applyResumeRemovedLocally,
            currentEpoch = { 1L },
            currentSessionItemSeriesId = { null }, onLoadFavorites = {},
            onRefreshResumeFromServer = {}, onSchedulePrefetch = { _, _ -> },
        )
        try {
            coordinator.pushDetailSnapshot()
            coordinator.prepareItem(serverB, original)
            store.updateDetails { it.copy(episodes = listOf(ep), selectedSeasonId = "B-season", loading = false) }
            coordinator.beginCandidatePlayback(serverA, original.copy(name = "A 版本"))
            assertEquals(serverA, coordinator.detailServer())
            assertTrue(store.value.episodes.isEmpty())
            assertNull(store.value.selectedSeasonId)
            store.updateDetails { it.copy(episodes = listOf(ep.copy(name = "A 集")), selectedSeasonId = "A-season") }
            coordinator.finishCandidatePlayback()
            coordinator.finishCandidatePlayback()
            assertEquals(serverB, coordinator.detailServer())
            assertEquals(original, store.value.currentItem)
            assertEquals(listOf(ep), store.value.episodes)
            assertEquals("B-season", store.value.selectedSeasonId)
            assertTrue(coordinator.popDetailSnapshot())
            assertEquals("parent", store.value.currentItem?.id)
            assertEquals(serverA, coordinator.detailServer())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun coordinatorPreservesNullableDetailServerAndCancelsOnEmptyPop() {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val http = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                started.countDown()
                release.await(5, TimeUnit.SECONDS)
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("""{"Items":[{"Id":"late-ep","Name":"晚到分集","Type":"Episode"}]}""".toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()
        val fakeDao = object : ServerAccountDao {
            override suspend fun all(): List<ServerAccount> = emptyList()
            override suspend fun byServerId(serverId: String): ServerAccount? = null
            override suspend fun active(): ServerAccount? = null
            override suspend fun upsert(account: ServerAccount): Long = 1L
            override suspend fun delete(id: Long) = Unit
            override suspend fun deleteByServerId(serverId: String) = Unit
            override suspend fun updateProfileFields(profile: ServerProfileUpdate) = 0
            override suspend fun touch(id: Long, ts: Long) = Unit
        }
        val repo = ServerRepository(fakeDao, http)
        val store = MainStateStore(
            MainUiState(
                activeServer = serverA,
                currentItem = sampleItem("first", ItemType.SERIES),
            ),
        )
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val coordinator = DetailsNavigationCoordinator(
                serverRepository = { repo },
                metadataRepository = { error("unused") },
                playbackPositionDao = { error("unused") },
                externalVideoProvider = { error("unused") },
                settingsState = { AppSettingsStore.Settings() },
                scope = scope,
                readAccount = { store.accountState.value },
                readDetails = { store.detailsState.value },
                readPersonal = { store.personalState.value },
                readResumeItems = { store.homeState.value.resumeItems },
                updateDetails = store::updateDetails,
                applyFavoriteLocally = { serverId, item, nextFav, sameServer, isActive ->
                    store.applyItemFavoriteLocally(serverId, item, nextFav, sameServer, isActive, insertIfMissingInPersonal = true)
                },
                applyPlayedLocally = store::applyItemPlayedLocally,
                applyResumeRemovedLocally = store::applyResumeRemovedLocally,
                currentEpoch = { 1L },
                currentSessionItemSeriesId = { null },
                onLoadFavorites = {},
                onRefreshResumeFromServer = {},
                onSchedulePrefetch = { _, _ -> },
            )

            // 初始 currentDetailServer 为 null，入栈不应固化为回退后的 activeServer
            assertEquals(serverA, coordinator.detailServer())
            coordinator.pushDetailSnapshot()

            // 切入跨服详情
            coordinator.prepareItem(serverB, sampleItem("remote", ItemType.MOVIE))
            assertEquals(serverB, coordinator.detailServer())

            // 出栈恢复原可空 currentDetailServer，从而随 activeServer 动态回退
            assertTrue(coordinator.popDetailSnapshot())
            assertEquals("first", store.value.currentItem?.id)
            assertEquals(serverA, coordinator.detailServer())
            store.updateAccount { it.copy(activeServer = serverB) }
            assertEquals(serverB, coordinator.detailServer())

            // 空栈出栈仍须先取消进行中的分集任务
            val parentJob = scope.coroutineContext[Job]!!
            val before = parentJob.children.toSet()
            coordinator.selectSeason("season-1")
            val episodeJob = parentJob.children.single { it !in before }
            assertTrue(started.await(5, TimeUnit.SECONDS))
            assertFalse(coordinator.popDetailSnapshot())
            release.countDown()
            runBlocking { withTimeout(5_000) { episodeJob.join() } }
            assertTrue(episodeJob.isCancelled)
            assertTrue(store.value.episodes.isEmpty())
        } finally {
            release.countDown()
            scope.cancel()
        }
    }

    @Test
    fun loadItemOnServerSchedulesPrefetchBeforeSlowExternalMetadataCompletes() {
        val metadataGate = CountDownLatch(1)
        val prefetchTriggered = CountDownLatch(1)
        val detailHttp = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val body = if (req.url.encodedPath.contains("/Similar")) {
                    """{"Items":[]}"""
                } else {
                    """{"Id":"titanic-1","Name":"泰坦尼克号","Type":"Movie","ProductionYear":1997,"MediaSources":[{"Id":"src-1","Name":"4K","Container":"mkv"}]}"""
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()
        val fakeServerDao = object : ServerAccountDao {
            override suspend fun all(): List<ServerAccount> = emptyList()
            override suspend fun byServerId(serverId: String): ServerAccount? = null
            override suspend fun active(): ServerAccount? = null
            override suspend fun upsert(account: ServerAccount): Long = 1L
            override suspend fun delete(id: Long) = Unit
            override suspend fun deleteByServerId(serverId: String) = Unit
            override suspend fun updateProfileFields(profile: ServerProfileUpdate) = 0
            override suspend fun touch(id: Long, ts: Long) = Unit
        }
        val blockingMetaDao = object : app.cineark.tv.core.data.cache.db.MetadataCacheDao {
            override suspend fun get(p: String, k: String): app.cineark.tv.core.data.cache.db.MetadataCache? {
                metadataGate.await(5, TimeUnit.SECONDS)
                return null
            }
            override suspend fun put(entry: app.cineark.tv.core.data.cache.db.MetadataCache) = Unit
            override suspend fun prune(cutoff: Long) = Unit
            override suspend fun pruneExpired(nowMs: Long) = Unit
            override suspend fun clearProvider(p: String) = Unit
            override suspend fun clearAllTables() = Unit
        }
        val noopPosDao = object : app.cineark.tv.core.player.db.PlaybackPositionDao {
            override suspend fun get(serverId: String, itemId: String) = null
            override suspend fun getByIds(serverId: String, itemIds: List<String>) = emptyList<app.cineark.tv.core.player.db.PlaybackPosition>()
            override suspend fun latestPlayedByServer() = emptyList<app.cineark.tv.core.player.db.ServerLastPlayedSummary>()
            override suspend fun upsert(pos: app.cineark.tv.core.player.db.PlaybackPosition) = Unit
            override suspend fun markWatched(serverId: String, itemId: String) = Unit
            override suspend fun delete(serverId: String, itemId: String) = Unit
            override suspend fun prune(cutoff: Long) = Unit
        }
        val repo = ServerRepository(fakeServerDao, detailHttp)
        val metaRepo = app.cineark.tv.feature.metadata.MetadataRepository(cache = blockingMetaDao, http = detailHttp)
        val store = MainStateStore(MainUiState(activeServer = serverA))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val prefetchedIds = mutableListOf<String>()
        try {
            val coordinator = DetailsNavigationCoordinator(
                serverRepository = { repo },
                metadataRepository = { metaRepo },
                playbackPositionDao = { noopPosDao },
                externalVideoProvider = { error("unused") },
                settingsState = { AppSettingsStore.Settings(mediaPrefetch = true) },
                scope = scope,
                readAccount = { store.accountState.value },
                readDetails = { store.detailsState.value },
                readPersonal = { store.personalState.value },
                readResumeItems = { store.homeState.value.resumeItems },
                updateDetails = store::updateDetails,
                applyFavoriteLocally = { _, _, _, _, _ -> },
                applyPlayedLocally = store::applyItemPlayedLocally,
                applyResumeRemovedLocally = store::applyResumeRemovedLocally,
                currentEpoch = { 1L },
                currentSessionItemSeriesId = { null },
                onLoadFavorites = {},
                onRefreshResumeFromServer = {},
                onSchedulePrefetch = { _, item ->
                    prefetchedIds += item.id
                    prefetchTriggered.countDown()
                },
            )
            coordinator.loadItemOnServer(serverA, sampleItem("titanic-1", ItemType.MOVIE), fromCrossServer = false)
            // 外部评分 metadataGate 仍阻塞期间，媒体预取必须已立刻触发，不得被豆瓣/IMDb/TMDB 拖住
            assertTrue("详情主数据就绪后必须立刻触发预取，不得等待外部评分抓取完成", prefetchTriggered.await(3, TimeUnit.SECONDS))
            assertEquals(listOf("titanic-1"), prefetchedIds)
        } finally {
            metadataGate.countDown()
            scope.cancel()
        }
    }
}
