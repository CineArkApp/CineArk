package app.cineark.tv.feature.player

import app.cineark.tv.core.data.home.ChartMediaType
import app.cineark.tv.core.data.home.ChartSource
import app.cineark.tv.core.data.home.ChartWork
import app.cineark.tv.feature.server.HomeLibrarySection
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaLibraryView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DashboardItemsTest {
    private val films = List(18) { LibraryItem("m$it", "Movie $it", ItemType.MOVIE) }
    private fun section(id: String, items: List<LibraryItem>) = HomeLibrarySection(MediaLibraryView(id, id), items)

    @Test
    fun sectionOnlyHomeCanShowOneFilmAndSkipsEmptySections() {
        val sections = listOf(section("empty", emptyList()), section("movies", films.take(1)))
        assertEquals(films.take(1), dashboardItems(DashboardTab.HOME, emptyList(), sections))
        assertTrue(dashboardItems(DashboardTab.HOME, emptyList(), sections.take(1)).isEmpty())
    }

    @Test
    fun sectionFallbackPreservesOrderAndStopsAtTwelve() {
        val sections = listOf(section("one", films.take(5)), section("two", films.drop(5)))
        assertEquals(films.take(12), dashboardItems(DashboardTab.HOME, emptyList(), sections))
    }

    @Test
    fun existingHomeAndFavoritesKeepTheirOwnItems() {
        val sections = listOf(section("movies", films.takeLast(2)))
        assertSame(films, dashboardItems(DashboardTab.HOME, films, sections))
        assertTrue(dashboardItems(DashboardTab.FAVORITES, emptyList(), sections).isEmpty())
    }

    @Test
    fun filterHeroCandidatesSupportsTypeAndExclusionTokens() {
        val pool = listOf(
            LibraryItem("1", "Dune", ItemType.MOVIE, year = 2021, officialRating = "PG-13", genres = listOf("科幻")),
            LibraryItem("2", "Frieren", ItemType.SERIES, year = 2023, officialRating = "TV-14", genres = listOf("动画", "奇幻")),
            LibraryItem("3", "Alien", ItemType.MOVIE, year = 1979, officialRating = "R", genres = listOf("恐怖", "科幻")),
        )
        assertEquals(3, MainViewModel.filterHeroCandidates(pool, "未设置").size)
        assertEquals(listOf("1", "3"), MainViewModel.filterHeroCandidates(pool, "仅电影").map { it.id })
        assertEquals(listOf("2"), MainViewModel.filterHeroCandidates(pool, "仅剧集").map { it.id })
        assertEquals(listOf("2"), MainViewModel.filterHeroCandidates(pool, "PG-13,恐怖").map { it.id })

        val sections = listOf(
            HomeLibrarySection(MediaLibraryView("v_4k", "4K精选"), listOf(pool[0])),
            HomeLibrarySection(MediaLibraryView("v_anime", "日番"), listOf(pool[1])),
        )
        val excludedIds = MainViewModel.computeExcludedViewItemIds(sections, "4K精选")
        assertEquals(setOf("1"), excludedIds)
        assertEquals(listOf("2", "3"), MainViewModel.filterHeroCandidates(pool, "4K精选", excludedIds).map { it.id })
    }

    @Test
    fun matchServerItemForChartWorkMatchesByTmdbIdOrTitleAndYear() {
        val candidates = listOf(
            LibraryItem("m1", "沙丘", ItemType.MOVIE, year = 2021, tmdbId = "438631"),
            LibraryItem("m2", "沙丘 2", ItemType.MOVIE, year = 2024, tmdbId = "693134"),
            LibraryItem("s1", "人生切割术", ItemType.SERIES, year = 2022),
        )
        val byId = ChartWork(
            source = ChartSource.TMDB,
            mediaType = ChartMediaType.MOVIE,
            id = "t1",
            title = "Dune: Part Two",
            year = 2024,
            tmdbId = 693134L,
        )
        assertEquals("m2", MainViewModel.matchServerItemForChartWork(byId, candidates)?.id)

        val byTitle = ChartWork(
            source = ChartSource.DOUBAN,
            mediaType = ChartMediaType.SERIES,
            id = "d1",
            title = "人生切割术",
            year = 2022,
        )
        assertEquals("s1", MainViewModel.matchServerItemForChartWork(byTitle, candidates)?.id)

        val wrongYear = byTitle.copy(year = 2010)
        assertNull(MainViewModel.matchServerItemForChartWork(wrongYear, candidates))
    }

    @Test
    fun cardTitleAndSubtitleFormatMoviesSeriesAndEpisodes() {
        val movie = LibraryItem("m1", "梦想照相馆", ItemType.MOVIE, year = 2025, communityRating = 5.0)
        assertEquals("梦想照相馆", movie.cardTitleText())
        assertEquals("2025", movie.cardSubtitleText())

        val continuingSeries = LibraryItem(
            "s1",
            "国产剧A",
            ItemType.SERIES,
            year = 2024,
            status = "Continuing",
            unplayedItemCount = 80,
        )
        assertEquals("国产剧A", continuingSeries.cardTitleText())
        assertEquals("2024 - 现在", continuingSeries.cardSubtitleText())

        val endedSeries = LibraryItem(
            "s2",
            "国产剧B",
            ItemType.SERIES,
            year = 2020,
            endYear = 2023,
            unplayedItemCount = 15,
        )
        assertEquals("2020 - 2023", endedSeries.cardSubtitleText())

        val episode = LibraryItem(
            "e1",
            "第 1 集",
            ItemType.EPISODE,
            seriesName = "恶魔纹章",
            parentIndexNumber = 1,
            indexNumber = 1,
        )
        assertEquals("恶魔纹章", episode.cardTitleText())
        assertEquals("S1:E1 - 第 1 集", episode.cardSubtitleText())
    }

    @Test
    fun resolveLibraryViewTypesMapsKnownAndDirectDirectories() {
        assertEquals(listOf(ItemType.MOVIE), MainViewModel.resolveLibraryViewTypes("movies"))
        assertEquals(listOf(ItemType.SERIES), MainViewModel.resolveLibraryViewTypes("tvshows"))
        assertEquals(listOf(ItemType.MUSIC), MainViewModel.resolveLibraryViewTypes("music"))
        assertTrue(MainViewModel.resolveLibraryViewTypes("boxsets").isEmpty())
        assertTrue(MainViewModel.resolveLibraryViewTypes("homevideos").isEmpty())
        assertTrue(MainViewModel.resolveLibraryViewTypes("playlists").isEmpty())
        assertEquals(listOf(ItemType.MOVIE, ItemType.SERIES), MainViewModel.resolveLibraryViewTypes(null))
    }

    @Test
    fun formatHomeLibrarySourceLabelUsesServerNameOrGenericFallback() {
        assertEquals("数据来源：家庭媒体库", formatHomeLibrarySourceLabel("家庭媒体库"))
        assertEquals("数据来源：Emby NAS", formatHomeLibrarySourceLabel("  Emby NAS  "))
        assertEquals("数据来源：媒体库", formatHomeLibrarySourceLabel(null))
        assertEquals("数据来源：媒体库", formatHomeLibrarySourceLabel("   "))
    }
}
