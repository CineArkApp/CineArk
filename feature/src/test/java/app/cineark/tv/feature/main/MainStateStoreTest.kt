package app.cineark.tv.feature.main

import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaServer
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import app.cineark.tv.feature.state.MainUiState
import app.cineark.tv.feature.state.MainStateStore
import app.cineark.tv.feature.state.PersonalServerFeedState
import app.cineark.tv.feature.state.PersonalState
import app.cineark.tv.feature.state.applyItemFavoriteLocally
import app.cineark.tv.feature.state.applyItemPlayedLocally
import app.cineark.tv.feature.state.applyItemProgressLocally
import app.cineark.tv.feature.state.clearItemFavoriteOverride
import app.cineark.tv.feature.state.forAccount

class MainStateStoreTest {

    @Test
    fun updatingSearchSliceOnlyEmitsSearchFlow() = runBlocking {
        val store = MainStateStore()
        var accountEmissions = 0
        var homeEmissions = 0
        var personalEmissions = 0
        var detailsEmissions = 0
        var libraryEmissions = 0
        var searchEmissions = 0
        var maintenanceEmissions = 0

        val jobs = listOf(
            launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) { store.accountState.collect { accountEmissions++ } },
            launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) { store.homeState.collect { homeEmissions++ } },
            launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) { store.personalState.collect { personalEmissions++ } },
            launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) { store.detailsState.collect { detailsEmissions++ } },
            launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) { store.libraryState.collect { libraryEmissions++ } },
            launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) { store.searchState.collect { searchEmissions++ } },
            launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) { store.maintenanceState.collect { maintenanceEmissions++ } },
        )

        try {
            store.update { it.copy(searchHistory = listOf("沙丘", "三体"), lastSearchQuery = "沙丘") }

            assertEquals(2, searchEmissions)
            assertEquals(1, accountEmissions)
            assertEquals(1, homeEmissions)
            assertEquals(1, personalEmissions)
            assertEquals(1, detailsEmissions)
            assertEquals(1, libraryEmissions)
            assertEquals(1, maintenanceEmissions)
            assertEquals(listOf("沙丘", "三体"), store.uiState.value.searchHistory)
        } finally {
            jobs.forEach { it.cancel() }
        }
    }

    @Test
    fun updatingLibrarySliceOnlyEmitsLibraryFlow() = runBlocking {
        val store = MainStateStore()
        var homeEmissions = 0
        var libraryEmissions = 0
        val j1 = launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) { store.homeState.collect { homeEmissions++ } }
        val j2 = launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) { store.libraryState.collect { libraryEmissions++ } }

        try {
            store.update {
                it.copy(
                    libraryViewItems = listOf(LibraryItem("m1", "Movie", ItemType.MOVIE)),
                    libraryTotalCount = 1,
                    libraryHasMore = false,
                )
            }

            assertEquals(2, libraryEmissions)
            assertEquals(1, homeEmissions)
        } finally {
            j1.cancel()
            j2.cancel()
        }
    }

    @Test
    fun isolatedAccountSwitchClearsPreviousHistoryBeforeNewHistoryLoads() {
        val srvA = MediaServer("a", "A", "https://a.test", type = ServerType.JELLYFIN)
        val srvB = MediaServer("b", "B", "https://b.test", type = ServerType.EMBY)
        val store = MainStateStore(
            MainUiState(
                servers = listOf(srvA, srvB),
                activeServer = srvA,
                items = listOf(LibraryItem("m1", "Movie A", ItemType.MOVIE)),
                searchHistory = listOf("星际穿越", "奥本海默"),
                serverSearchResults = listOf(LibraryItem("s1", "Result A", ItemType.MOVIE)),
                isolatedAccountMode = true,
            ),
        )

        store.replace(store.value.forAccount(srvB))

        assertEquals(srvB, store.accountState.value.activeServer)
        assertTrue(store.accountState.value.isolatedAccountMode)
        assertTrue(store.searchState.value.searchHistory.isEmpty())
        assertTrue(store.searchState.value.serverSearchResults.isEmpty())
        assertTrue(store.homeState.value.items.isEmpty())
        assertFalse(store.detailsState.value.currentItem != null)
    }

    @Test
    fun homeDetailsAndLibraryLoadingAndErrorAreIsolatedAcrossFlows() = runBlocking {
        val store = MainStateStore()
        var homeEmissions = 0
        var detailsEmissions = 0
        var libraryEmissions = 0
        val jobs = listOf(
            launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) { store.homeState.collect { homeEmissions++ } },
            launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) { store.detailsState.collect { detailsEmissions++ } },
            launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) { store.libraryState.collect { libraryEmissions++ } },
        )
        try {
            store.updateDetails { it.copy(loading = true, error = "详情失败") }
            assertEquals(1, homeEmissions)
            assertEquals(2, detailsEmissions)
            assertEquals(1, libraryEmissions)
            assertFalse(store.homeState.value.loading)
            assertEquals(null, store.homeState.value.error)
            assertTrue(store.detailsState.value.loading)
            assertEquals("详情失败", store.detailsState.value.error)

            store.updateLibrary { it.copy(loading = true, error = "库失败") }
            assertEquals(1, homeEmissions)
            assertEquals(2, detailsEmissions)
            assertEquals(2, libraryEmissions)
            assertTrue(store.libraryState.value.loading)
            assertEquals("库失败", store.libraryState.value.error)

            store.updateHome { it.copy(loading = true, error = "首页失败") }
            assertEquals(2, homeEmissions)
            assertEquals(2, detailsEmissions)
            assertEquals(2, libraryEmissions)
            assertTrue(store.homeState.value.loading)
            assertEquals("首页失败", store.homeState.value.error)
            assertEquals("详情失败", store.detailsState.value.error)
            assertEquals("库失败", store.libraryState.value.error)
        } finally {
            jobs.forEach { it.cancel() }
        }
    }

    @Test
    fun atomicForAccountPreservesConcurrentUpdatesToUnrelatedSlices() {
        val srvA = MediaServer("a", "A", "https://a.test", type = ServerType.JELLYFIN)
        val srvB = MediaServer("b", "B", "https://b.test", type = ServerType.EMBY)
        val store = MainStateStore(MainUiState(servers = listOf(srvA, srvB), activeServer = srvA))
        store.update { cur ->
            val withConcurrent = cur.copy(
                searchHistory = listOf("沙丘"),
                cacheStatus = "清理完成",
                servers = listOf(srvA, srvB, MediaServer("c", "C", "https://c.test", type = ServerType.EMBY)),
            )
            withConcurrent.forAccount(srvB)
        }
        assertEquals(srvB, store.accountState.value.activeServer)
        assertEquals(listOf("沙丘"), store.searchState.value.searchHistory)
        assertEquals("清理完成", store.maintenanceState.value.cacheStatus)
        assertEquals(3, store.accountState.value.servers.size)
    }

    @Test
    fun clearItemFavoriteOverrideClearsMapAndCurrentOverride() {
        val srvA = MediaServer("a", "A", "https://a.test", type = ServerType.JELLYFIN)
        val srvB = MediaServer("b", "B", "https://b.test", type = ServerType.EMBY)
        val itemA = LibraryItem("m1", "Movie 1", ItemType.MOVIE)
        val store = MainStateStore(
            MainUiState(
                activeServer = srvA,
                detailServer = srvA,
                currentItem = itemA,
                itemFavoriteOverrides = mapOf(("a" to "m1") to true, ("b" to "m2") to false),
                currentItemFavoriteOverride = true,
            ),
        )
        store.clearItemFavoriteOverride("a", "m1")
        assertFalse(("a" to "m1") in store.detailsState.value.itemFavoriteOverrides)
        assertTrue(("b" to "m2") in store.detailsState.value.itemFavoriteOverrides)
        assertEquals(null, store.detailsState.value.currentItemFavoriteOverride)
    }

    @Test
    fun applyItemProgressLocallyDoesNotMatchUnrelatedSeriesWhenEpisodeSeriesIdIsNull() {
        val unrelatedMovie = LibraryItem("mov-1", "Movie", ItemType.MOVIE, seriesId = null)
        val prevEp = LibraryItem("ep-prev", "Prev Ep", ItemType.EPISODE, seriesId = "ser-1")
        val orphanEp = LibraryItem("ep-orphan", "Orphan Ep", ItemType.EPISODE, seriesId = null)
        val store = MainStateStore(
            MainUiState(
                currentItem = unrelatedMovie,
                episodes = listOf(prevEp),
                lastPlayedEpisodeId = "ep-prev",
                detailsPreviewEpisode = prevEp,
            ),
        )
        store.applyItemProgressLocally(
            item = orphanEp,
            positionMs = 12_000L,
            durationMs = 60_000L,
            watched = false,
            updateHome = false,
        )
        assertEquals("ep-prev", store.detailsState.value.lastPlayedEpisodeId)
        assertEquals("ep-prev", store.detailsState.value.detailsPreviewEpisode?.id)
        assertEquals("mov-1", store.detailsState.value.currentItem?.id)
    }

    @Test
    fun applyItemProgressLocallyClearsStaleEarlierEpisodesWhenLaterEpisodeCompletes() {
        val srv = MediaServer("s1", "主服", "https://s1.test", ServerType.JELLYFIN, "tok", "u1")
        val ep1 = LibraryItem(
            id = "ep-1", name = "第1集", type = ItemType.EPISODE, seriesId = "ser-1",
            parentIndexNumber = 1, indexNumber = 1, playbackPositionTicks = 200_000_000L, runTicks = 1_000_000_000L,
        )
        val ep12 = LibraryItem(
            id = "ep-12", name = "第12集", type = ItemType.EPISODE, seriesId = "ser-1",
            parentIndexNumber = 1, indexNumber = 12, playbackPositionTicks = 950_000_000L, runTicks = 1_000_000_000L,
        )
        val special = LibraryItem(
            id = "sp-1", name = "特别篇", type = ItemType.EPISODE, seriesId = "ser-1",
            parentIndexNumber = 0, indexNumber = 1, playbackPositionTicks = 100_000_000L, runTicks = 1_000_000_000L,
        )
        val other = LibraryItem(
            id = "other-1", name = "他剧第1集", type = ItemType.EPISODE, seriesId = "ser-2",
            parentIndexNumber = 1, indexNumber = 1, playbackPositionTicks = 100_000_000L, runTicks = 1_000_000_000L,
        )
        val store = MainStateStore(
            MainUiState(
                servers = listOf(srv),
                activeServer = srv,
                resumeItems = listOf(ep12, ep1, special, other),
                episodes = listOf(ep1, ep12),
                personal = PersonalState(
                    historyByServer = mapOf(
                        srv.id to PersonalServerFeedState(
                            items = listOf(ep12, ep1, special, other),
                            loaded = true,
                        ),
                    ),
                ),
            ),
        )

        store.applyItemProgressLocally(
            item = ep12,
            positionMs = 100_000L,
            durationMs = 100_000L,
            watched = true,
            updateHome = true,
            serverId = srv.id,
        )

        assertEquals(listOf("sp-1", "other-1"), store.homeState.value.resumeItems.map { it.id })
        assertEquals(
            listOf("sp-1", "other-1"),
            store.personalState.value.personal.historyByServer[srv.id]?.items?.map { it.id },
        )
        assertEquals(null, store.detailsState.value.episodes.first { it.id == "ep-1" }.playbackPositionTicks)
        assertTrue(store.detailsState.value.episodes.first { it.id == "ep-12" }.userDataPlayed)
    }

    @Test
    fun autoUpdateThrottleSkipsNetworkErrorsButRecordsSuccessAndServerResponses() {
        val netErr = app.cineark.tv.feature.update.GithubReleaseUpdater.CheckResult.Failure(
            app.cineark.tv.feature.update.GithubReleaseUpdater.FailureReason.NETWORK_ERROR,
        )
        val rateLimited = app.cineark.tv.feature.update.GithubReleaseUpdater.CheckResult.Failure(
            app.cineark.tv.feature.update.GithubReleaseUpdater.FailureReason.RATE_LIMITED,
        )
        val noAsset = app.cineark.tv.feature.update.GithubReleaseUpdater.CheckResult.Failure(
            app.cineark.tv.feature.update.GithubReleaseUpdater.FailureReason.NO_COMPATIBLE_ASSET,
        )
        val ok = app.cineark.tv.feature.update.GithubReleaseUpdater.CheckResult.Success(
            app.cineark.tv.feature.update.GithubReleaseUpdater.Release(
                tag = "tv-v0.1.12",
                apkUrl = "https://github.com/CineArkApp/CineArk/releases/download/tv-v0.1.12/CineArk-v0.1.12-tv-arm64-v8a.apk",
                notes = "",
                size = 1024L,
                versionCode = 13L,
            ),
        )
        assertFalse(AppMaintenanceCoordinator.shouldRecordAutoUpdateThrottle(netErr))
        assertTrue(AppMaintenanceCoordinator.shouldRecordAutoUpdateThrottle(rateLimited))
        assertTrue(AppMaintenanceCoordinator.shouldRecordAutoUpdateThrottle(noAsset))
        assertTrue(AppMaintenanceCoordinator.shouldRecordAutoUpdateThrottle(ok))
    }

    @Test
    fun applyItemPlayedAndFavoriteLocallyKeepPersonalFavoritesByServerInSync() {
        val srv = MediaServer("s1", "主服", "https://s1.test", ServerType.JELLYFIN, "tok", "u1")
        val movie = LibraryItem("m1", "Movie 1", ItemType.MOVIE, userDataFavorite = false, userDataPlayed = false)
        val store = MainStateStore(
            MainUiState(
                servers = listOf(srv),
                activeServer = srv,
                personal = PersonalState(
                    favoritesByServer = mapOf(
                        srv.id to PersonalServerFeedState(items = listOf(movie.copy(userDataFavorite = true)), loaded = true),
                    ),
                ),
            ),
        )

        // 1) 在影库「收藏」页标为已看时，favoritesByServer 必须立即同步 userDataPlayed
        store.applyItemPlayedLocally(
            serverId = srv.id,
            item = movie,
            nextPlayed = true,
            isSeries = false,
            sameDetailServer = false,
            sameSeries = false,
        )
        assertTrue(
            "applyItemPlayedLocally 必须即时同步 personal.favoritesByServer 中的已看标记",
            store.personalState.value.personal.favoritesByServer[srv.id]?.items?.single()?.userDataPlayed == true,
        )

        // 2) 在尚未访问收藏页前点击收藏，活跃服顶层 favorites 也应同步加入
        val movie2 = LibraryItem("m2", "Movie 2", ItemType.MOVIE, userDataFavorite = false)
        store.applyItemFavoriteLocally(
            serverId = srv.id,
            item = movie2,
            nextFav = true,
            sameDetailServer = false,
            isActiveServer = true,
            insertIfMissingInPersonal = true,
        )
        assertTrue(store.personalState.value.favorites.any { it.id == "m2" })
        assertEquals(true, store.detailsState.value.itemFavoriteOverrides[srv.id to "m2"])
    }
}
