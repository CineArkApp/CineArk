package app.cineark.tv.feature.player

import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.feature.metadata.CastMember
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.LibraryItemParser
import app.cineark.tv.feature.server.MediaAudioTrack
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.MediaVersion
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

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
        val merged = MainViewModel.mergeCastMembers(tmdbCast, serverCast)
        assertEquals("srv-p1", merged[0].serverPersonId)
        assertEquals(101L, merged[0].tmdbPersonId)
        assertEquals("https://tmdb/1.jpg", merged[0].profileUrl)
        assertNull(merged[1].serverPersonId)

        val fallback = MainViewModel.mergeCastMembers(emptyList(), serverCast)
        assertEquals(serverCast, fallback)
    }

    @Test
    fun crossServerProviderQueriesAndMatchingPreferIdsThenTitleYear() {
        assertEquals(
            listOf("tmdb.42", "imdb.tt0042", "tvdb.99"),
            MainViewModel.buildProviderIdQueries(tmdbId = "42", imdbId = "tt0042", tvdbId = "99"),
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
        val pickedById = MainViewModel.matchCrossServerItem(
            title = "Different Title",
            year = 2024,
            tmdbId = "42",
            expectedType = ItemType.MOVIE,
            candidates = listOf(titleYearMatch, wrongTitleSameTmdb),
        )
        assertEquals("m1", pickedById?.id)

        val pickedByTitle = MainViewModel.matchCrossServerItem(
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
        val candidates = MainViewModel.buildCrossServerCandidates(srv, item)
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

        assertEquals("ser-99", MainViewModel.resolveSimilarTargetId(ep))
        assertEquals("ep-2", MainViewModel.resolveSimilarTargetId(epNoSeries))
        assertEquals("ser-99", MainViewModel.resolveSimilarTargetId(season))
        assertEquals("m-1", MainViewModel.resolveSimilarTargetId(movie))

        assertEquals(listOf(ItemType.MOVIE), MainViewModel.resolveSimilarFallbackTypes(ItemType.MOVIE))
        assertEquals(listOf(ItemType.SERIES), MainViewModel.resolveSimilarFallbackTypes(ItemType.SERIES))
        assertEquals(listOf(ItemType.SERIES), MainViewModel.resolveSimilarFallbackTypes(ItemType.EPISODE))
        assertEquals(listOf(ItemType.SERIES), MainViewModel.resolveSimilarFallbackTypes(ItemType.SEASON))
        assertEquals(listOf(ItemType.MOVIE, ItemType.SERIES), MainViewModel.resolveSimilarFallbackTypes(null))
    }

    @Test
    fun shouldEmitDetailsNoticeForItemMatchesCurrentOrSameSeriesOnly() {
        val series = LibraryItem(id = "ser-1", name = "剧集A", type = ItemType.SERIES)
        val otherSeries = LibraryItem(id = "ser-2", name = "剧集B", type = ItemType.SERIES)
        val epOfSeries1 = LibraryItem(id = "ep-1", name = "第1集", type = ItemType.EPISODE, seriesId = "ser-1")
        val ep2OfSeries1 = LibraryItem(id = "ep-2", name = "第2集", type = ItemType.EPISODE, seriesId = "ser-1")

        assertTrue(MainViewModel.shouldEmitDetailsNoticeForItem(series, series))
        assertTrue(MainViewModel.shouldEmitDetailsNoticeForItem(epOfSeries1, series))
        assertTrue(MainViewModel.shouldEmitDetailsNoticeForItem(epOfSeries1, ep2OfSeries1))
        assertFalse(MainViewModel.shouldEmitDetailsNoticeForItem(series, otherSeries))
        assertFalse(MainViewModel.shouldEmitDetailsNoticeForItem(epOfSeries1, otherSeries))
        assertFalse(MainViewModel.shouldEmitDetailsNoticeForItem(series, null))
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
}
