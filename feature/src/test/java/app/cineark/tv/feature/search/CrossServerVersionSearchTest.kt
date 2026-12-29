package app.cineark.tv.feature.search

import app.cineark.tv.core.auth.store.db.ServerAccount
import app.cineark.tv.core.auth.store.db.ServerAccountDao
import app.cineark.tv.core.auth.store.db.ServerProfileUpdate
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.data.cache.db.MetadataCache
import app.cineark.tv.core.data.cache.db.MetadataCacheDao
import app.cineark.tv.core.player.db.PlaybackPosition
import app.cineark.tv.core.player.db.PlaybackPositionDao
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.details.DetailsNavigationCoordinator
import app.cineark.tv.feature.metadata.AggregatedMetadata
import app.cineark.tv.feature.metadata.ExternalIds
import app.cineark.tv.feature.metadata.MetadataRepository
import app.cineark.tv.feature.metadata.providers.ExternalVideoProvider
import app.cineark.tv.feature.metadata.providers.TmdbProvider
import app.cineark.tv.feature.server.CrossServerVersionCandidate
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.ServerRepository
import app.cineark.tv.feature.state.MainStateStore
import app.cineark.tv.feature.state.MainUiState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CrossServerVersionSearchTest {

    private val srvA = MediaServer("srv-a", "A", "https://a.test", ServerType.JELLYFIN, "tok-a", "u1")

    private val fakeServerDao = object : ServerAccountDao {
        override suspend fun all(): List<ServerAccount> = emptyList()
        override suspend fun byServerId(serverId: String): ServerAccount? = null
        override suspend fun active(): ServerAccount? = null
        override suspend fun upsert(account: ServerAccount): Long = 1L
        override suspend fun delete(id: Long) = Unit
        override suspend fun deleteByServerId(serverId: String) = Unit
        override suspend fun updateProfileFields(profile: ServerProfileUpdate): Int = 0
        override suspend fun touch(id: Long, ts: Long) = Unit
    }

    private val fakeMetaDao = object : MetadataCacheDao {
        override suspend fun get(p: String, k: String): MetadataCache? = null
        override suspend fun put(entry: MetadataCache) = Unit
        override suspend fun prune(cutoff: Long) = Unit
        override suspend fun pruneExpired(nowMs: Long) = Unit
        override suspend fun clearProvider(p: String) = Unit
        override suspend fun clearAllTables() = Unit
    }

    private val fakePosDao = object : PlaybackPositionDao {
        override suspend fun get(serverId: String, itemId: String): PlaybackPosition? = null
        override suspend fun getByIds(serverId: String, itemIds: List<String>): List<PlaybackPosition> = emptyList()
        override suspend fun latestPlayedByServer(): List<app.cineark.tv.core.player.db.ServerLastPlayedSummary> = emptyList()
        override suspend fun upsert(pos: PlaybackPosition) = Unit
        override suspend fun markWatched(serverId: String, itemId: String) = Unit
        override suspend fun delete(serverId: String, itemId: String) = Unit
        override suspend fun prune(cutoff: Long) = Unit
    }

    @Test
    fun metadataOnlySearchMatchesSeriesEvenWhenMovieCandidateAlsoReturned() = runBlocking {
        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                val body = when {
                    path.endsWith("/Items/tv-1") ->
                        """{"Id":"tv-1","Name":"Three Body","Type":"Series","ProductionYear":2024,"ProviderIds":{"Tmdb":"12345"},"MediaSources":[{"Id":"vs-1","Name":"4K"}]}"""
                    path.endsWith("/Items") ->
                        """{"Items":[
                            {"Id":"mov-other","Name":"Three Body Documentary","Type":"Movie","ProductionYear":2019,"ProviderIds":{"Tmdb":"99999"}},
                            {"Id":"tv-1","Name":"Three Body","Type":"Series","ProductionYear":2024,"ProviderIds":{"Tmdb":"12345"}}
                        ]}"""
                    else -> """{"Items":[]}"""
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val repo = ServerRepository(fakeServerDao, http)
        val metaRepo = MetadataRepository(fakeMetaDao, http)
        val store = MainStateStore(
            MainUiState(
                servers = listOf(srvA),
                activeServer = srvA,
                detailServer = srvA,
                currentItem = null,
                metadata = AggregatedMetadata(
                    title = "Three Body",
                    year = 2024,
                    externalIds = ExternalIds(tmdb = "12345"),
                ),
            ),
        )
        val coordinator = CrossServerAndSearchCoordinator(
            serverRepository = { repo },
            metadataRepository = { metaRepo },
            settingsState = { AppSettingsStore.Settings() },
            scope = this,
            readAccount = { store.accountState.value },
            readSearch = { store.searchState.value },
            readDetails = { store.detailsState.value },
            updateSearch = store::updateSearch,
            updateDetails = store::updateDetails,
            currentEpoch = { 1L },
        )

        coordinator.searchCrossServerVersions(srvA)
        coroutineContext.job.children.toList().joinAll()

        val matched = store.detailsState.value.crossServerVersions
        assertEquals("应命中 SERIES 而非因 queryTypes.firstOrNull() 锁死 MOVIE", listOf("tv-1"), matched.map { it.item.id })
    }

    @Test
    fun loadSearchHitClearsStaleDetailsSynchronouslyAndRejectsStaleVersionSearchResults() = runBlocking {
        val searchEntered = CompletableDeferred<Unit>()
        val releaseSearch = CompletableDeferred<Unit>()
        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                if (path.endsWith("/Items") && req.url.queryParameter("SearchTerm") == "Hit A") {
                    searchEntered.complete(Unit)
                    runBlocking { releaseSearch.await() }
                    return@addInterceptor Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body("""{"Items":[{"Id":"late-a","Name":"Hit A","Type":"Movie"}]}""".toResponseBody("application/json".toMediaType()))
                        .build()
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("""{"Items":[]}""".toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val repo = ServerRepository(fakeServerDao, http)
        val metaRepo = MetadataRepository(fakeMetaDao, http)
        val mdA = AggregatedMetadata(title = "Hit A", year = 2024)
        val mdB = AggregatedMetadata(title = "Hit B", year = 2025)
        val staleVersion = CrossServerVersionCandidate(
            key = "stale-1",
            server = srvA,
            item = LibraryItem("stale", "Stale", ItemType.MOVIE),
            version = null,
            serverLabel = "A",
            displayName = "4K",
            resolutionSpec = "4K",
            detailSpec = "",
        )
        val store = MainStateStore(
            MainUiState(
                servers = listOf(srvA),
                activeServer = srvA,
                detailServer = srvA,
                currentItem = null,
                metadata = mdA,
                lastPlayedEpisodeId = "ep-old",
                detailsPreviewEpisode = LibraryItem("ep-old", "Old Ep", ItemType.EPISODE),
                crossServerVersions = listOf(staleVersion),
            ),
        )
        val searchCoord = CrossServerAndSearchCoordinator(
            serverRepository = { repo },
            metadataRepository = { metaRepo },
            settingsState = { AppSettingsStore.Settings() },
            scope = this,
            readAccount = { store.accountState.value },
            readSearch = { store.searchState.value },
            readDetails = { store.detailsState.value },
            updateSearch = store::updateSearch,
            updateDetails = store::updateDetails,
            currentEpoch = { 1L },
        )
        val detailsCoord = DetailsNavigationCoordinator(
            serverRepository = { repo },
            metadataRepository = { metaRepo },
            playbackPositionDao = { fakePosDao },
            externalVideoProvider = { ExternalVideoProvider(http) },
            settingsState = { AppSettingsStore.Settings() },
            scope = this,
            readAccount = { store.accountState.value },
            readDetails = { store.detailsState.value },
            readPersonal = { store.personalState.value },
            readResumeItems = { store.homeState.value.resumeItems },
            updateDetails = store::updateDetails,
            applyFavoriteLocally = { _, _, _, _, _ -> },
            applyPlayedLocally = { _, _, _, _, _, _ -> },
            applyResumeRemovedLocally = { _, _, _, _, _, _ -> },
            currentEpoch = { 1L },
            currentSessionItemSeriesId = { null },
            onLoadFavorites = {},
            onRefreshResumeFromServer = {},
            onSchedulePrefetch = { _, _ -> },
        )

        // 先发起针对 Hit A (mdA) 的跨服版本搜索并挂起在 HTTP
        searchCoord.searchCrossServerVersions(srvA)
        withTimeout(3_000L) { searchEntered.await() }

        // 切换到 Hit B：loadSearchHit 必须同步清零残留状态
        detailsCoord.loadSearchHit(
            TmdbProvider.SearchHit(
                id = 0L,
                title = "Hit B",
                year = 2025,
                tmdbRating = null,
                posterUrl = null,
                overview = null,
                mediaType = "movie",
            ),
        )
        assertTrue(store.detailsState.value.crossServerVersions.isEmpty())
        assertNull(store.detailsState.value.lastPlayedEpisodeId)
        assertNull(store.detailsState.value.detailsPreviewEpisode)

        // 模拟 mdB 已落地，再放行 Hit A 的晚到响应：stillCurrent() 因 metadata 引用不等必须丢弃
        store.updateDetails { it.copy(metadata = mdB, currentItem = null) }
        releaseSearch.complete(Unit)
        delay(80)
        coroutineContext.job.children.toList().joinAll()

        assertTrue(
            "Hit A 晚到的跨服版本结果不得串入 Hit B：${store.detailsState.value.crossServerVersions}",
            store.detailsState.value.crossServerVersions.isEmpty(),
        )
    }
}
