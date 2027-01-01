package app.cineark.tv.feature.details

import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import org.junit.Assert.assertEquals
import org.junit.Test

class MobileDetailsTopBarAndSeasonPickerTest {

    @Test
    fun `top bar progress ramps smoothly and clamps to 0 and 1`() {
        assertEquals(0f, computeMobileDetailsTopBarProgress(scrollPx = 0f, startPx = 24f, endPx = 132f), 0.001f)
        assertEquals(0f, computeMobileDetailsTopBarProgress(scrollPx = 24f, startPx = 24f, endPx = 132f), 0.001f)
        assertEquals(0.5f, computeMobileDetailsTopBarProgress(scrollPx = 78f, startPx = 24f, endPx = 132f), 0.001f)
        assertEquals(1f, computeMobileDetailsTopBarProgress(scrollPx = 132f, startPx = 24f, endPx = 132f), 0.001f)
        assertEquals(1f, computeMobileDetailsTopBarProgress(scrollPx = 400f, startPx = 24f, endPx = 132f), 0.001f)
    }

    @Test
    fun `season picker label prefers parentIndexNumber and falls back to name`() {
        val numbered = LibraryItem(id = "s1", name = "Season 1", type = ItemType.SEASON, parentIndexNumber = 1)
        val special = LibraryItem(id = "s0", name = "特别篇", type = ItemType.SEASON, parentIndexNumber = null)
        assertEquals("第 1 季", formatSeasonPickerLabel(numbered))
        assertEquals("特别篇", formatSeasonPickerLabel(special))
    }

    @Test
    fun `season picker secondary formats year episode count and watch state`() {
        val currentSeason = LibraryItem(
            id = "s1",
            name = "第 1 季",
            type = ItemType.SEASON,
            year = 2015,
            unplayedItemCount = 6,
        )
        assertEquals(
            "2015年 · 共 12 集",
            formatSeasonPickerSecondary(currentSeason, isSelected = true, currentSeasonEpisodeCount = 12),
        )

        val watchedSeason = LibraryItem(
            id = "s2",
            name = "第 2 季",
            type = ItemType.SEASON,
            year = 2019,
            userDataPlayed = true,
        )
        assertEquals(
            "2019年 · 已看完",
            formatSeasonPickerSecondary(watchedSeason, isSelected = false, currentSeasonEpisodeCount = 12),
        )

        val unwatchedSeason = LibraryItem(
            id = "s3",
            name = "第 3 季",
            type = ItemType.SEASON,
            unplayedItemCount = 10,
        )
        assertEquals(
            "余 10 集未看",
            formatSeasonPickerSecondary(unwatchedSeason, isSelected = false, currentSeasonEpisodeCount = 12),
        )

        val bareSeason = LibraryItem(id = "s0", name = "特别篇", type = ItemType.SEASON)
        assertEquals(
            "",
            formatSeasonPickerSecondary(bareSeason, isSelected = false, currentSeasonEpisodeCount = 12),
        )
    }
}
