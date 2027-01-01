package app.cineark.tv.feature.details

import app.cineark.tv.core.auth.store.db.ServerAccount
import app.cineark.tv.core.auth.store.db.ServerAccountDao
import app.cineark.tv.core.auth.store.db.ServerProfileUpdate
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.data.cache.db.MetadataCache
import app.cineark.tv.core.data.cache.db.MetadataCacheDao
import app.cineark.tv.core.data.home.ChartMediaType
import app.cineark.tv.core.data.home.ChartSource
import app.cineark.tv.core.data.home.ChartWork
import app.cineark.tv.core.player.db.PlaybackPosition
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.metadata.MetadataRepository
import app.cineark.tv.feature.state.MainStateStore
import app.cineark.tv.feature.state.MainUiState
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.util.concurrent.CopyOnWriteArrayList
import app.cineark.tv.feature.metadata.CastMember
import app.cineark.tv.feature.metadata.Trailer
import app.cineark.tv.feature.metadata.providers.ExternalVideoProvider
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.LibraryItemParser
import app.cineark.tv.feature.server.MediaAudioTrack
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.MediaVersion
import app.cineark.tv.feature.server.ServerRepository
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import app.cineark.tv.feature.server.resolveSimilarTargetId
import app.cineark.tv.feature.server.resolveSimilarFallbackTypes
import app.cineark.tv.feature.server.shouldEmitDetailsNoticeForItem
import app.cineark.tv.feature.server.resolveCurrentWatchingEpisode
import app.cineark.tv.feature.server.syncCurrentEpisodeMetadata
import app.cineark.tv.feature.server.mergeCastMembers
import app.cineark.tv.feature.server.buildCrossServerCandidates
import app.cineark.tv.feature.server.buildProviderIdQueries
import app.cineark.tv.feature.server.matchCrossServerItem
import app.cineark.tv.feature.server.mergeLocalPlaybackProgress
import app.cineark.tv.feature.server.inferLatestLocalEpisodeId

class DetailsInteractionsTest {

    @Test
    fun libraryItemParserExtractsCastIdsAndProviderIds() {
        val raw = """
            {
              "Id": "item-1",
              "Name": "测试电影",
              "Type": "Movie",
              "ProductionYear": 2025,
              "ProviderIds": {
                "Imdb": "tt1234567",
                "Tmdb": "98765",
                "Tvdb": "55511"
              },
              "People": [
                { "Id": "p1", "Name": "白石晴香", "Role": "角色A", "Type": "Actor", "PrimaryImageTag": "tag1" },
                { "Id": "p2", "Name": "导演甲", "Type": "Director" }
              ]
            }
        """.trimIndent()
        val parser = LibraryItemParser("https://emby.example.com", "tok123", emby = true)
        val item = parser.mapItem(Json.parseToJsonElement(raw).jsonObject)
        assertEquals("tt1234567", item.imdbId)
        assertEquals("98765", item.tmdbId)
        assertEquals("55511", item.tvdbId)
        assertEquals(2, item.castMembers.size)
        assertEquals("p1", item.castMembers[0].serverPersonId)
        assertEquals("白石晴香", item.castMembers[0].name)
        assertEquals("角色A", item.castMembers[0].character)
        assertTrue(item.castMembers[0].profileUrl!!.contains("/emby/Items/p1/Images/Primary"))
        assertEquals("Director", item.castMembers[1].character)
        assertNull(item.castMembers[1].profileUrl)
    }

    @Test
    fun mergeCastMembersAttachesServerPersonIdsAndFallsBackWhenTmdbEmpty() {
        val tmdbCast = listOf(
            CastMember(name = "白石 晴香", character = "主角", profileUrl = "https://tmdb/1.jpg", tmdbPersonId = 101L),
            CastMember(name = "Guest Star", character = "路人", profileUrl = null, tmdbPersonId = 202L),
        )
        val serverCast = listOf(
            CastMember(name = "白石晴香", character = "CV", profileUrl = "https://srv/1.jpg", serverPersonId = "srv-p1"),
        )
        val merged = mergeCastMembers(tmdbCast, serverCast)
        assertEquals("srv-p1", merged[0].serverPersonId)
        assertEquals(101L, merged[0].tmdbPersonId)
        assertEquals("https://tmdb/1.jpg", merged[0].profileUrl)
        assertNull(merged[1].serverPersonId)

        val fallback = mergeCastMembers(emptyList(), serverCast)
        assertEquals(serverCast, fallback)
    }

    @Test
    fun crossServerProviderQueriesAndMatchingPreferIdsThenTitleYear() {
        assertEquals(
            listOf("tmdb.42", "imdb.tt0042", "tvdb.99"),
            buildProviderIdQueries(tmdbId = "42", imdbId = "tt0042", tvdbId = "99"),
        )

        val wrongTitleSameTmdb = LibraryItem(
            id = "m1",
            name = "Localized Title",
            type = ItemType.MOVIE,
            year = 2024,
            tmdbId = "42",
        )
        val titleYearMatch = LibraryItem(
            id = "m2",
            name = "Another Movie",
            type = ItemType.MOVIE,
            year = 2023,
        )
        val pickedById = matchCrossServerItem(
            title = "Different Title",
            year = 2024,
            tmdbId = "42",
            expectedType = ItemType.MOVIE,
            candidates = listOf(titleYearMatch, wrongTitleSameTmdb),
        )
        assertEquals("m1", pickedById?.id)

        val pickedByTitle = matchCrossServerItem(
            title = "Another Movie",
            year = 2024,
            expectedType = ItemType.MOVIE,
            candidates = listOf(titleYearMatch),
        )
        assertEquals("m2", pickedByTitle?.id)
    }

    @Test
    fun buildCrossServerCandidatesExpandsVersionsWithFormattedSpecs() {
        val srv = MediaServer(
            id = "s2",
            name = "NAS-2",
            baseUrl = "https://nas2.local",
            type = ServerType.EMBY,
            username = "alice",
        )
        val item = LibraryItem(
            id = "ep-9",
            name = "第一集",
            type = ItemType.EPISODE,
            mediaVersions = listOf(
                MediaVersion(
                    id = "v1",
                    name = "4K Remux",
                    container = "mkv",
                    bitrate = 24_500_000L,
                    sizeBytes = 12L * 1024L * 1024L * 1024L,
                    resolution = "4K",
                    videoCodec = "HEVC",
                ),
                MediaVersion(
                    id = "v2",
                    name = "1080p",
                    container = "mp4",
                    bitrate = 5_600_000L,
                    sizeBytes = 800L * 1024L * 1024L,
                    resolution = "1080p",
                    videoCodec = "H264",
                ),
            ),
        )
        val candidates = buildCrossServerCandidates(srv, item)
        assertEquals(2, candidates.size)
        assertEquals("NAS-2 · alice", candidates[0].serverLabel)
        assertTrue(candidates[0].resolutionSpec.contains("4K"))
        assertTrue(candidates[0].detailSpec.contains("HEVC"))
        assertTrue(candidates[0].detailSpec.contains("12.0 GB"))
        assertNotNull(candidates[1].version)
    }

    @Test
    fun resolveSimilarTargetAndFallbackTypesMapEpisodesToSeries() {
        val ep = LibraryItem(id = "ep-1", name = "第1集", type = ItemType.EPISODE, seriesId = "ser-99")
        val epNoSeries = LibraryItem(id = "ep-2", name = "单集", type = ItemType.EPISODE, seriesId = null)
        val season = LibraryItem(id = "sea-1", name = "第1季", type = ItemType.SEASON, seriesId = "ser-99")
        val movie = LibraryItem(id = "m-1", name = "电影", type = ItemType.MOVIE)

        assertEquals("ser-99", resolveSimilarTargetId(ep))
        assertEquals("ep-2", resolveSimilarTargetId(epNoSeries))
        assertEquals("ser-99", resolveSimilarTargetId(season))
        assertEquals("m-1", resolveSimilarTargetId(movie))

        assertEquals(listOf(ItemType.MOVIE), resolveSimilarFallbackTypes(ItemType.MOVIE))
        assertEquals(listOf(ItemType.SERIES), resolveSimilarFallbackTypes(ItemType.SERIES))
        assertEquals(listOf(ItemType.SERIES), resolveSimilarFallbackTypes(ItemType.EPISODE))
        assertEquals(listOf(ItemType.SERIES), resolveSimilarFallbackTypes(ItemType.SEASON))
        assertEquals(listOf(ItemType.MOVIE, ItemType.SERIES), resolveSimilarFallbackTypes(null))
    }

    @Test
    fun shouldEmitDetailsNoticeForItemMatchesCurrentOrSameSeriesOnly() {
        val series = LibraryItem(id = "ser-1", name = "剧集A", type = ItemType.SERIES)
        val otherSeries = LibraryItem(id = "ser-2", name = "剧集B", type = ItemType.SERIES)
        val epOfSeries1 = LibraryItem(id = "ep-1", name = "第1集", type = ItemType.EPISODE, seriesId = "ser-1")
        val ep2OfSeries1 = LibraryItem(id = "ep-2", name = "第2集", type = ItemType.EPISODE, seriesId = "ser-1")

        assertTrue(shouldEmitDetailsNoticeForItem(series, series))
        assertTrue(shouldEmitDetailsNoticeForItem(epOfSeries1, series))
        assertTrue(shouldEmitDetailsNoticeForItem(epOfSeries1, ep2OfSeries1))
        assertFalse(shouldEmitDetailsNoticeForItem(series, otherSeries))
        assertFalse(shouldEmitDetailsNoticeForItem(epOfSeries1, otherSeries))
        assertFalse(shouldEmitDetailsNoticeForItem(series, null))
    }

    @Test
    fun buildDetailsSpecBadgesShowsFullSpecsAndSyncsVersionAndAudioSwitches() {
        val trueHd = MediaAudioTrack(
            streamIndex = 1,
            audioOrderIndex = 0,
            codec = "TrueHD",
            channelLayout = "7.1",
            channels = 8,
            isDefault = true,
        )
        val ddPlus = MediaAudioTrack(
            streamIndex = 2,
            audioOrderIndex = 1,
            codec = "DD+",
            channelLayout = null,
            channels = 6,
            isDefault = false,
        )
        val ver4k = MediaVersion(
            id = "v4k",
            name = "4K HDR",
            resolution = "4K",
            videoRange = "DV",
            audioSummary = "TrueHD 7.1",
            audioTracks = listOf(trueHd, ddPlus),
        )
        val ver1080 = MediaVersion(
            id = "v1080",
            name = "1080p",
            resolution = "1080p",
            videoRange = null,
            audioSummary = "DD+ 2.0",
        )
        val item = LibraryItem(
            id = "m1",
            name = "示例影片",
            type = ItemType.MOVIE,
            resolution = "4K",
            videoRange = "DV",
            audioSummary = "TrueHD | 7.1",
            mediaVersions = listOf(ver4k, ver1080),
        )

        // 多版本 + 多音轨下依然完整展示三项规格
        assertEquals(
            listOf("4K", "DV", "TrueHD 7.1"),
            buildDetailsSpecBadges(ver4k, trueHd, item, item, hasMultiVersion = true),
        )
        // 切换音轨后音频徽章实时同步（channels=6 自动映射为 5.1）
        assertEquals(
            listOf("4K", "DV", "DD+ 5.1"),
            buildDetailsSpecBadges(ver4k, ddPlus, item, item, hasMultiVersion = true),
        )
        // 切换到无 videoRange 的 1080p 版本后不串用旧 4K 版本的 DV
        assertEquals(
            listOf("1080p", "DD+ 2.0"),
            buildDetailsSpecBadges(ver1080, null, item, item, hasMultiVersion = true),
        )
        // 无 activeVersion 时回退到 mediaOwner / item 字段
        assertEquals(
            listOf("4K", "DV", "TrueHD 7.1"),
            buildDetailsSpecBadges(null, null, null, item, hasMultiVersion = false),
        )
    }

    @Test
    fun resolveCurrentWatchingEpisodePrioritizesLatestPlayedAndAdvancesWhenWatched() {
        val ep1 = LibraryItem(id = "e1", name = "第1集", type = ItemType.EPISODE, indexNumber = 1, userDataPlayed = true)
        val ep2 = LibraryItem(id = "e2", name = "第2集", type = ItemType.EPISODE, indexNumber = 2, userDataPlayed = false, playbackPositionTicks = 1000L)
        val ep3 = LibraryItem(id = "e3", name = "第3集", type = ItemType.EPISODE, indexNumber = 3, userDataPlayed = false, playbackPositionTicks = 5000L)
        val ep4 = LibraryItem(id = "e4", name = "第4集", type = ItemType.EPISODE, indexNumber = 4, userDataPlayed = false)
        val series = LibraryItem(id = "s1", name = "剧集", type = ItemType.SERIES)

        // 用户最新播的是第3集（有进度），应覆盖更早有进度的第2集
        assertEquals(
            "e3",
            resolveCurrentWatchingEpisode(listOf(ep1, ep2, ep3, ep4), series, lastPlayedEpisodeId = "e3")?.id,
        )
        // 第3集刚刚看完后，自动顺延到下一未看集第4集
        val ep3Watched = ep3.copy(userDataPlayed = true, playbackPositionTicks = null)
        assertEquals(
            "e4",
            resolveCurrentWatchingEpisode(listOf(ep1, ep2, ep3Watched, ep4), ep3Watched, lastPlayedEpisodeId = "e3")?.id,
        )
        // 最后一集看完且前面都已看，停留在最后一集
        val allWatched = listOf(ep1, ep2.copy(userDataPlayed = true), ep3Watched, ep4.copy(userDataPlayed = true))
        assertEquals(
            "e4",
            resolveCurrentWatchingEpisode(allWatched, allWatched.last(), lastPlayedEpisodeId = "e4")?.id,
        )
    }

    @Test
    fun syncCurrentEpisodeMetadataPreservesSeriesLevelPresentationFields() {
        val oldEp = LibraryItem(
            id = "e2",
            name = "第2集",
            type = ItemType.EPISODE,
            seriesId = "s1",
            seriesName = "示例剧集",
            overview = "剧集简介",
            genres = listOf("科幻"),
            communityRating = 8.8,
            studios = listOf("A24"),
            backdropUrl = "https://img/backdrop.jpg",
            logoUrl = "https://img/logo.png",
            year = 2025,
            tmdbId = "12345",
        )
        val newEp = LibraryItem(
            id = "e5",
            name = "第5集",
            type = ItemType.EPISODE,
            indexNumber = 5,
            playbackPositionTicks = 9000L,
        )
        val synced = syncCurrentEpisodeMetadata(oldEp, newEp)
        assertEquals("e5", synced.id)
        assertEquals(9000L, synced.playbackPositionTicks)
        assertEquals("s1", synced.seriesId)
        assertEquals("示例剧集", synced.seriesName)
        assertEquals("https://img/backdrop.jpg", synced.backdropUrl)
        assertEquals("https://img/logo.png", synced.logoUrl)
        assertEquals(2025, synced.year)
        assertEquals("12345", synced.tmdbId)
        assertEquals(listOf("科幻"), synced.genres)
    }

    @Test
    fun resolveDetailsPlayButtonLabelFormatsEpisodeAndResumeTimestamp() {
        val epInProgress = LibraryItem(
            id = "e5",
            name = "第5集",
            type = ItemType.EPISODE,
            indexNumber = 5,
            userDataPlayed = false,
            playbackPositionTicks = 12_000_000L,
        )
        val epWithSeason = epInProgress.copy(
            parentIndexNumber = 2,
            playbackPositionTicks = 37_230_000_000L,
        )
        val movieInProgress = LibraryItem(
            id = "m-resume",
            name = "续播电影",
            type = ItemType.MOVIE,
            userDataPlayed = false,
            playbackPositionTicks = 450_000_000L,
        )
        val series = LibraryItem(id = "s1", name = "示例剧集", type = ItemType.SERIES)
        val unstarted = LibraryItem(id = "m1", name = "新电影", type = ItemType.MOVIE, userDataPlayed = false)

        assertEquals("暂无片源", resolveDetailsPlayButtonLabel(null, null, null))
        assertEquals("继续播放 E5 · 00:01", resolveDetailsPlayButtonLabel(epInProgress, epInProgress, null))
        assertEquals("继续播放 E5 · 00:01", resolveDetailsPlayButtonLabel(series, epInProgress, null))
        assertEquals("继续播放 S2:E5 · 01:02:03", resolveDetailsPlayButtonLabel(series, epWithSeason, null))
        assertEquals("继续播放 · 00:45", resolveDetailsPlayButtonLabel(movieInProgress, null, null))
        assertEquals("立即观看", resolveDetailsPlayButtonLabel(unstarted, null, null))
    }

    @Test
    fun mergeLocalPlaybackProgressPreservesShortResumeAndUpdatesPlayButtonLabel() {
        val srvEpZero = LibraryItem(id = "e3", name = "第3集", type = ItemType.EPISODE, indexNumber = 3)
        val localPos = PlaybackPosition(
            itemId = "e3",
            serverId = "s1",
            positionMs = 19_805L,
            durationMs = 2_748_145L,
            lastPlayed = 2_000L,
            watched = false,
        )
        val merged = mergeLocalPlaybackProgress(srvEpZero, localPos)
        assertEquals(198_050_000L, merged.playbackPositionTicks)
        assertEquals(27_481_450_000L, merged.runTicks)

        val series = LibraryItem(id = "ser1", name = "示例剧集", type = ItemType.SERIES)
        assertEquals("继续播放 E3 · 00:19", resolveDetailsPlayButtonLabel(series, merged, null))

        // 服务端已有非零进度时保留服务端值
        val srvWithProgress = srvEpZero.copy(playbackPositionTicks = 500_000_000L)
        assertEquals(500_000_000L, mergeLocalPlaybackProgress(srvWithProgress, localPos).playbackPositionTicks)

        // 已看或本地标完播时不复活旧进度
        val srvPlayed = srvEpZero.copy(userDataPlayed = true)
        assertNull(mergeLocalPlaybackProgress(srvPlayed, localPos).playbackPositionTicks)
        val localWatched = localPos.copy(watched = true)
        assertNull(mergeLocalPlaybackProgress(srvEpZero, localWatched).playbackPositionTicks)
    }

    @Test
    fun inferLatestLocalEpisodeIdPicksMostRecentlyPlayedInProgressEpisode() {
        val e2 = LibraryItem(id = "e2", name = "第2集", type = ItemType.EPISODE, playbackPositionTicks = 345_410_000L)
        val e3 = LibraryItem(id = "e3", name = "第3集", type = ItemType.EPISODE, playbackPositionTicks = 198_050_000L)
        val e4Watched = LibraryItem(id = "e4", name = "第4集", type = ItemType.EPISODE, userDataPlayed = true, playbackPositionTicks = 100_000L)
        val positions = mapOf(
            "e2" to PlaybackPosition("e2", "s1", 34_541L, 2_748_178L, lastPlayed = 1_000L, watched = false),
            "e3" to PlaybackPosition("e3", "s1", 19_805L, 2_748_145L, lastPlayed = 2_000L, watched = false),
            "e4" to PlaybackPosition("e4", "s1", 10L, 2_748_145L, lastPlayed = 3_000L, watched = true),
        )
        assertEquals("e3", inferLatestLocalEpisodeId(listOf(e2, e3, e4Watched), positions))
    }

    @Test
    fun formatExternalVideoQualityAndBadgeCleanRawImdbDefinitions() {
        assertEquals("720p", formatExternalVideoQuality("DEF_720p"))
        assertEquals("480p", formatExternalVideoQuality("DEF_480p"))
        assertEquals("1080p", formatExternalVideoQuality("DEF_1080p"))
        assertEquals("SD", formatExternalVideoQuality("DEF_SD"))
        assertNull(formatExternalVideoQuality("DEF_AUTO"))
        assertNull(formatExternalVideoQuality("MP4"))
        assertNull(formatExternalVideoQuality(null))

        assertEquals("IMDb · 720p", formatExternalVideoBadge("imdb", "DEF_720p"))
        assertEquals("IMDb · 480p", formatExternalVideoBadge("imdb", "DEF_480p"))
        assertEquals("IMDb", formatExternalVideoBadge("imdb", "DEF_AUTO"))
        assertEquals("豆瓣", formatExternalVideoBadge("douban", null))
    }

    @Test
    fun buildDetailsTrailerItemsMergesExternalVideosAndMetadataTrailersWithFallbackThumb() {
        val ext1 = ExternalVideoProvider.ExternalVideo(
            title = "Official Trailer",
            url = "https://imdb-video.media-imdb.com/t1.mp4",
            source = "imdb",
            quality = "DEF_720p",
            thumbnailUrl = "https://m.media-amazon.com/images/t1.jpg",
        )
        val ext2 = ExternalVideoProvider.ExternalVideo(
            title = " ",
            url = "https://imdb-video.media-imdb.com/t2.mp4",
            source = "imdb",
            quality = "DEF_480p",
            thumbnailUrl = null,
        )
        val extDup = ext1.copy(title = "Duplicate")
        val ytTrailer = Trailer(name = "PV 1", site = "YouTube", key = "abc123XYZ")

        val merged = buildDetailsTrailerItems(
            externalVideos = listOf(ext1, ext2, extDup),
            trailers = listOf(ytTrailer),
            fallbackBackdropUrl = "https://img.local/backdrop.jpg",
        )

        assertEquals(3, merged.size)
        val first = merged[0] as DetailsTrailerItem.External
        assertEquals("Official Trailer", first.title)
        assertEquals("https://m.media-amazon.com/images/t1.jpg", first.thumbnailUrl)
        assertEquals("IMDb · 720p", first.badgeText)

        val second = merged[1] as DetailsTrailerItem.External
        assertEquals("预告片", second.title)
        assertEquals("https://img.local/backdrop.jpg", second.thumbnailUrl)
        assertEquals("IMDb · 480p", second.badgeText)

        val third = merged[2] as DetailsTrailerItem.Metadata
        assertEquals("PV 1", third.title)
        assertEquals("https://i.ytimg.com/vi/abc123XYZ/mqdefault.jpg", third.thumbnailUrl)
        assertEquals("YouTube", third.badgeText)
    }

    @Test
    fun loadChartWorkRespectsAccountIsolatedModeForCrossServerMatching() = runBlocking {
        val srvA = MediaServer("srv-a", "A", "https://a.test", ServerType.JELLYFIN, "tok-a", "u1")
        val srvB = MediaServer("srv-b", "B", "https://b.test", ServerType.EMBY, "tok-b", "u2")
        val queriedHosts = CopyOnWriteArrayList<String>()
        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val host = req.url.host
                queriedHosts += host
                val body = when {
                    host == "b.test" && req.url.encodedPath.endsWith("/Items/b-hit") ->
                        """{"Id":"b-hit","Name":"Dune","Type":"Movie","ProductionYear":2021,"ProviderIds":{"Tmdb":"438631"}}"""
                    host == "b.test" && req.url.encodedPath.endsWith("/Items") && req.url.queryParameter("SearchTerm") != null ->
                        """{"Items":[{"Id":"b-hit","Name":"Dune","Type":"Movie","ProductionYear":2021,"ProviderIds":{"Tmdb":"438631"}}]}"""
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
        val fakeServerDao = object : ServerAccountDao {
            override suspend fun all(): List<ServerAccount> = emptyList()
            override suspend fun byServerId(serverId: String): ServerAccount? = null
            override suspend fun active(): ServerAccount? = null
            override suspend fun upsert(account: ServerAccount): Long = 1L
            override suspend fun delete(id: Long) = Unit
            override suspend fun deleteByServerId(serverId: String) = Unit
            override suspend fun updateProfileFields(profile: ServerProfileUpdate): Int = 0
            override suspend fun touch(id: Long, ts: Long) = Unit
        }
        val fakeMetaDao = object : MetadataCacheDao {
            override suspend fun get(p: String, k: String): MetadataCache? = null
            override suspend fun put(entry: MetadataCache) = Unit
            override suspend fun prune(cutoff: Long) = Unit
            override suspend fun pruneExpired(nowMs: Long) = Unit
            override suspend fun clearProvider(p: String) = Unit
            override suspend fun clearAllTables() = Unit
        }
        val repo = ServerRepository(fakeServerDao, http)
        val metaRepo = MetadataRepository(fakeMetaDao, http)
        val work = ChartWork(
            source = ChartSource.TMDB,
            mediaType = ChartMediaType.MOVIE,
            id = "438631",
            title = "Dune",
            year = 2021,
            tmdbId = 438631L,
        )

        // 1) account.isolatedAccountMode=true（即使 settings.crossServerSearch=true 且 settings.isolatedAccountMode=false）不得查询服务器 B
        val isolatedStore = MainStateStore(
            MainUiState(servers = listOf(srvA, srvB), activeServer = srvA, isolatedAccountMode = true),
        )
        val isolatedLoader = DetailsMetadataLoader(
            serverRepository = { repo },
            metadataRepository = { metaRepo },
            externalVideoProvider = { ExternalVideoProvider(http) },
            settingsState = { AppSettingsStore.Settings(crossServerSearch = true, isolatedAccountMode = false) },
            scope = this,
            readAccount = { isolatedStore.accountState.value },
            readDetails = { isolatedStore.detailsState.value },
            updateDetails = isolatedStore::updateDetails,
            currentEpoch = { 1L },
            playbackReturn = DetailsSnapshotStack(),
            onSchedulePrefetch = { _, _ -> },
            onSetDetailJob = {},
        )
        isolatedLoader.loadChartWork(work)
        coroutineContext.job.children.toList().joinAll()
        assertFalse("隔离模式不得请求服务器 B：$queriedHosts", "b.test" in queriedHosts)
        assertNull(isolatedStore.detailsState.value.currentItem)
        assertEquals(srvA, isolatedStore.detailsState.value.detailServer)

        // 2) 非隔离模式应命中服务器 B 的片源
        queriedHosts.clear()
        val normalStore = MainStateStore(
            MainUiState(servers = listOf(srvA, srvB), activeServer = srvA, isolatedAccountMode = false),
        )
        val normalLoader = DetailsMetadataLoader(
            serverRepository = { repo },
            metadataRepository = { metaRepo },
            externalVideoProvider = { ExternalVideoProvider(http) },
            settingsState = { AppSettingsStore.Settings(crossServerSearch = true, isolatedAccountMode = false) },
            scope = this,
            readAccount = { normalStore.accountState.value },
            readDetails = { normalStore.detailsState.value },
            updateDetails = normalStore::updateDetails,
            currentEpoch = { 1L },
            playbackReturn = DetailsSnapshotStack(),
            onSchedulePrefetch = { _, _ -> },
            onSetDetailJob = {},
        )
        normalLoader.loadChartWork(work)
        coroutineContext.job.children.toList().joinAll()
        assertTrue("非隔离模式应查询服务器 B：$queriedHosts", "b.test" in queriedHosts)
        assertEquals("b-hit", normalStore.detailsState.value.currentItem?.id)
        assertEquals(srvB, normalStore.detailsState.value.detailServer)
    }
}
