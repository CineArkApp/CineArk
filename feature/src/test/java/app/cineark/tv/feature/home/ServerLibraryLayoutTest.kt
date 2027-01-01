package app.cineark.tv.feature.home

import app.cineark.tv.feature.server.HomeLibrarySection
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaLibraryView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerLibraryLayoutTest {

    private val v1 = MediaLibraryView("v1", "电影")
    private val v2 = MediaLibraryView("v2", "剧集")
    private val v3 = MediaLibraryView("v3", "动漫")
    private val v4 = MediaLibraryView("v4", "纪录片")

    @Test
    fun hideMovePinResetAndRoundTripPreservePerServerIsolation() {
        val views = listOf(v1, v2, v3, v4)
        var raw = ""
        raw = toggleServerLibraryHidden(raw, "srv-a", "v2")
        raw = moveServerLibraryInOrder(raw, "srv-a", views, "v3", delta = -2)
        raw = toggleServerLibraryHidden(raw, "srv-b", "v4")

        val cfgA = resolveServerLibraryLayout(raw, "srv-a")
        val cfgB = resolveServerLibraryLayout(raw, "srv-b")
        assertTrue(cfgA.isCustomized)
        assertEquals(setOf("v2"), cfgA.hiddenIds)
        assertEquals(listOf("v3", "v1", "v2", "v4"), cfgA.orderedIds)
        assertEquals(setOf("v4"), cfgB.hiddenIds)
        assertTrue(cfgB.orderedIds.isEmpty())

        assertEquals(listOf("v3", "v1", "v4"), applyServerLibraryLayout(views, cfgA).map { it.id })
        assertEquals(listOf("v1", "v2", "v3"), applyServerLibraryLayout(views, cfgB).map { it.id })

        raw = pinServerLibraryToTop(raw, "srv-a", views, "v4")
        assertEquals(listOf("v4", "v3", "v1"), applyServerLibraryLayout(views, resolveServerLibraryLayout(raw, "srv-a")).map { it.id })

        raw = resetServerLibraryLayout(raw, "srv-a")
        assertFalse(resolveServerLibraryLayout(raw, "srv-a").isCustomized)
        assertEquals(setOf("v4"), resolveServerLibraryLayout(raw, "srv-b").hiddenIds)
    }

    @Test
    fun heroAndFallbackItemsExcludeHiddenSectionsAndFallbackToVisibleBackdrop() {
        val hiddenMovie = LibraryItem("hm-1", "隐藏库片", ItemType.MOVIE, backdropUrl = "https://img/h1.jpg")
        val visibleMovie = LibraryItem("vm-1", "可见库片", ItemType.MOVIE, backdropUrl = "https://img/v1.jpg")
        val rawSections = listOf(
            HomeLibrarySection(v1, listOf(hiddenMovie)),
            HomeLibrarySection(v2, listOf(visibleMovie)),
        )
        val hideV1 = ServerLibraryLayoutConfig(hiddenIds = setOf("v1"))

        // 加载中尚无分段时不提前暴露未归属 Hero/条目
        assertTrue(
            filterHeroItemsExcludingHiddenSections(listOf(hiddenMovie, visibleMovie), emptyList(), hideV1, loading = true).isEmpty(),
        )
        assertTrue(
            filterHomeItemsForLibraryLayout(listOf(hiddenMovie, visibleMovie), emptyList(), hideV1, loading = true).isEmpty(),
        )

        // 原 Hero 仅含隐藏库条目时，自动从可见库补位带剧照条目
        val fallbackHero = filterHeroItemsExcludingHiddenSections(listOf(hiddenMovie), rawSections, hideV1, loading = false)
        assertEquals(listOf("vm-1"), fallbackHero.map { it.id })

        // 回退 items 池排除仅属隐藏库的条目
        val filteredItems = filterHomeItemsForLibraryLayout(listOf(hiddenMovie, visibleMovie), rawSections, hideV1, loading = false)
        assertEquals(listOf("vm-1"), filteredItems.map { it.id })

        // 隐藏全部库时，不回退暴露任何条目
        val hideAll = ServerLibraryLayoutConfig(hiddenIds = setOf("v1", "v2"))
        assertTrue(filterHeroItemsExcludingHiddenSections(listOf(visibleMovie), rawSections, hideAll).isEmpty())
        assertTrue(filterHomeItemsForLibraryLayout(listOf(visibleMovie), rawSections, hideAll).isEmpty())
    }
}
