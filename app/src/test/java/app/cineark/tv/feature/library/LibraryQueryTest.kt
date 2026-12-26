package app.cineark.tv.feature.library

import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import app.cineark.tv.feature.settings.cycleNext
import app.cineark.tv.feature.player.formatSpeedLabel

/**
 * 媒体库排序/筛选与播放器/设置页辅助函数单测。
 */
class LibraryQueryTest {

    private val sample = listOf(
        LibraryItem(
            id = "1", name = "Zootopia", type = ItemType.MOVIE, year = 2016,
            runTicks = 64_800_000_000L, imageTag = "http://img/1",
            userDataPlayed = true, playbackPositionTicks = 0L,
        ),
        LibraryItem(
            id = "2", name = "Avatar", type = ItemType.MOVIE, year = 2022,
            runTicks = 115_200_000_000L, imageTag = null,
            userDataPlayed = false, playbackPositionTicks = 12_000_000_000L,
        ),
        LibraryItem(
            id = "3", name = "Breaking Bad", type = ItemType.SERIES, year = 2008,
            runTicks = 30_000_000_000L, imageTag = "http://img/3",
            userDataPlayed = false, playbackPositionTicks = 0L,
        ),
    )

    @Test
    fun defaultOrderReusesInputAndReverseLeavesItUntouched() {
        assertSame(sample, LibraryQuery.apply(sample))
        assertEquals(listOf("3", "2", "1"), LibraryQuery.apply(sample, descending = false).map { it.id })
        assertEquals(listOf("1", "2", "3"), sample.map { it.id })
    }

    @Test
    fun sortsByNameYearAndDuration() {
        val byNameAsc = LibraryQuery.apply(sample, sortBy = LibrarySortBy.NAME, descending = false)
        assertEquals(listOf("2", "3", "1"), byNameAsc.map { it.id })

        val byYearDesc = LibraryQuery.apply(sample, sortBy = LibrarySortBy.PREMIERE, descending = true)
        assertEquals(listOf("2", "1", "3"), byYearDesc.map { it.id })

        val byDurationDesc = LibraryQuery.apply(sample, sortBy = LibrarySortBy.DURATION, descending = true)
        assertEquals(listOf("2", "1", "3"), byDurationDesc.map { it.id })
    }

    @Test
    fun filtersByStatusTypeAndPoster() {
        val played = LibraryQuery.apply(sample, status = LibraryStatusFilter.PLAYED)
        assertEquals(listOf("1"), played.map { it.id })

        val resumable = LibraryQuery.apply(sample, status = LibraryStatusFilter.RESUMABLE)
        assertEquals(listOf("2"), resumable.map { it.id })

        val seriesOnly = LibraryQuery.apply(sample, typeFilter = ItemType.SERIES)
        assertEquals(listOf("3"), seriesOnly.map { it.id })

        val posterMovies = LibraryQuery.apply(sample, typeFilter = ItemType.MOVIE, onlyWithPoster = true)
        assertEquals(listOf("1"), posterMovies.map { it.id })
    }

    @Test
    fun cycleNextAndSpeedFormatBehaveAsExpected() {
        val opts = listOf("小", "标准", "大")
        assertEquals("标准", cycleNext("小", opts))
        assertEquals("小", cycleNext("大", opts))
        assertEquals("小", cycleNext("未知", opts))

        assertEquals("1x", formatSpeedLabel(1.0f))
        assertEquals("2x", formatSpeedLabel(2.0f))
        assertEquals("1.25x", formatSpeedLabel(1.25f))
    }

    @Test
    fun librarySortByFromSettingMapsAllSupportedOptions() {
        assertEquals(LibrarySortBy.ADDED to true, LibrarySortBy.fromSetting("添加日期"))
        assertEquals(LibrarySortBy.NAME to false, LibrarySortBy.fromSetting("名称"))
        assertEquals(LibrarySortBy.PREMIERE to true, LibrarySortBy.fromSetting("年份"))
        assertEquals(LibrarySortBy.PREMIERE to true, LibrarySortBy.fromSetting("首播日期"))
        assertEquals(LibrarySortBy.DURATION to true, LibrarySortBy.fromSetting("时长"))
        assertEquals(LibrarySortBy.ADDED to true, LibrarySortBy.fromSetting("未知"))
    }
}
