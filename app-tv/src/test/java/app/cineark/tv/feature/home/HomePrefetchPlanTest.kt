package app.cineark.tv.feature.home

import app.cineark.tv.core.ui.theme.ArkCardMetrics
import app.cineark.tv.core.ui.theme.optimizeCardImageUrl
import app.cineark.tv.feature.server.HomeLibrarySection
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaLibraryView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomePrefetchPlanTest {

    private fun fakeItem(id: String, poster: String? = null, backdrop: String? = null) = LibraryItem(
        id = id,
        name = "Title $id",
        type = ItemType.MOVIE,
        imageTag = poster,
        backdropUrl = backdrop,
    )

    private fun fakeView(id: String, imageUrl: String?) = MediaLibraryView(
        id = id,
        name = "Lib $id",
        collectionType = "movies",
        imageUrl = imageUrl,
    )

    @Test
    fun collectsUpToTwelveDistinctOptimizedUrlsAcrossLibraryAndFirstRow() {
        val views = listOf(
            fakeView("v0", null),
            fakeView("v1", "https://emby.test/Items/v1/Images/Primary?maxWidth=1200"),
            fakeView("v2", "https://emby.test/Items/v2/Images/Primary?maxWidth=1200"),
            fakeView("v3", "https://emby.test/Items/v3/Images/Primary?maxWidth=1200"),
            fakeView("v4", "https://emby.test/Items/v4/Images/Primary?maxWidth=1200"),
            fakeView("v5", "https://emby.test/Items/v5/Images/Primary?maxWidth=1200"),
            fakeView("v6", "https://emby.test/Items/v6/Images/Primary?maxWidth=1200"),
        )
        val rowItems = (1..10).map { i ->
            fakeItem("m$i", poster = "https://emby.test/Items/m$i/Images/Primary?maxWidth=1200")
        }
        val sections = listOf(HomeLibrarySection(view = views[1], items = rowItems))

        val urls = collectHomeInitialPrefetchUrls(
            resumeItems = emptyList(),
            nextUpItems = emptyList(),
            libraryViews = views,
            librarySections = sections,
            orderedTypes = emptyList(),
            groups = emptyMap(),
            landscapePoster = false,
        )

        assertEquals(HOME_INITIAL_PREFETCH_LIBRARY_LIMIT + HOME_INITIAL_PREFETCH_ROW_LIMIT, urls.size)
        assertTrue(urls.size <= 12)
        assertEquals(
            optimizeCardImageUrl("https://emby.test/Items/v1/Images/Primary?maxWidth=1200", ArkCardMetrics.LandscapeImageMaxWidth),
            urls.first(),
        )
        assertEquals(
            optimizeCardImageUrl("https://emby.test/Items/m1/Images/Primary?maxWidth=1200", ArkCardMetrics.PortraitImageMaxWidth),
            urls[5],
        )
    }

    @Test
    fun prioritizesResumeRowAndDeduplicatesSharedUrls() {
        val shared = "https://emby.test/Items/shared/Images/Backdrop?maxWidth=1280"
        val resume = listOf(
            fakeItem("r1", backdrop = shared),
            fakeItem("r2", backdrop = shared),
        )
        val views = listOf(
            fakeView("v1", shared),
            fakeView("v2", "https://emby.test/Items/v2/Images/Primary?maxWidth=1200"),
        )
        val urls = collectHomeInitialPrefetchUrls(
            resumeItems = resume,
            nextUpItems = emptyList(),
            libraryViews = views,
            librarySections = emptyList(),
            orderedTypes = emptyList(),
            groups = emptyMap(),
            landscapePoster = true,
        )

        assertEquals(2, urls.size)
        assertEquals(urls.distinct(), urls)
    }
}
