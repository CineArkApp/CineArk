package app.cineark.tv.feature.home

import app.cineark.tv.core.ui.theme.resolvePrioritySubtitleLayout
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonalHistorySubtitlePolicyTest {

    private fun ticksFromMinutes(min: Long): Long = min * 60L * 10_000_000L

    @Test
    fun decomposesEpisodeMovieSeasonAndNextUpIntoPrioritySegments() {
        val harryPotter = LibraryItem(
            id = "ep-1",
            name = "大难不死的男孩",
            seriesName = "哈利·波特",
            type = ItemType.EPISODE,
            parentIndexNumber = 1,
            indexNumber = 1,
            runTicks = ticksFromMinutes(55),
            playbackPositionTicks = ticksFromMinutes(14),
        )
        val epParts = resolveHistoryResumeSubtitleParts(harryPotter)!!
        assertEquals("S1:E1", epParts.leading)
        assertEquals("大难不死的男孩", epParts.middle)
        assertEquals("剩余 41分钟", epParts.trailing)
        assertEquals("S1:E1 · 大难不死的男孩 · 剩余 41分钟", formatHistoryResumeSubtitle(harryPotter))

        val movie = LibraryItem(
            id = "m-1",
            name = "疾速追杀3",
            type = ItemType.MOVIE,
            year = 2019,
            runTicks = ticksFromMinutes(131),
            playbackPositionTicks = ticksFromMinutes(25),
        )
        val movieParts = resolveHistoryResumeSubtitleParts(movie)!!
        assertEquals("2019", movieParts.leading)
        assertNull(movieParts.middle)
        assertEquals("剩余 1小时46分", movieParts.trailing)
        assertEquals("2019 · 剩余 1小时46分", formatHistoryResumeSubtitle(movie))

        val nextUp = LibraryItem(
            id = "ep-2",
            name = "消失的密室",
            seriesName = "哈利·波特",
            type = ItemType.EPISODE,
            parentIndexNumber = 1,
            indexNumber = 2,
            userDataPlayed = false,
        )
        val nextParts = resolveHistoryResumeSubtitleParts(nextUp)!!
        assertEquals("S1:E2", nextParts.leading)
        assertEquals("消失的密室", nextParts.middle)
        assertEquals("接下来观看", nextParts.trailing)

        val noCodeEp = LibraryItem(
            id = "ep-3",
            name = "特别篇：超长剧场版前篇导演剪辑版",
            seriesName = "某番剧",
            type = ItemType.EPISODE,
            runTicks = ticksFromMinutes(60),
            playbackPositionTicks = ticksFromMinutes(19),
        )
        val noCodeParts = resolveHistoryResumeSubtitleParts(noCodeEp)!!
        assertNull(noCodeParts.leading)
        assertEquals("特别篇：超长剧场版前篇导演剪辑版", noCodeParts.middle)
        assertEquals("剩余 41分钟", noCodeParts.trailing)
    }

    @Test
    fun priorityLayoutTruncatesMiddleFirstAndDropsMiddleBeforeTouchingRemainingTime() {
        // 1. 宽度充足：三段完整展示，无需截断
        val full = resolvePrioritySubtitleLayout(
            maxWidth = 395,
            leadingWidth = 66,
            hasLeading = true,
            leadingSepWidth = 20,
            middleNaturalWidth = 60,
            hasMiddle = true,
            trailingSepWidth = 20,
            trailingWidth = 120,
            hasTrailing = true,
            minTruncatedMiddleWidth = 56,
        )
        assertTrue(full.showLeading && full.showMiddle && full.showTrailing)
        assertFalse(full.middleNeedsTruncation)
        assertFalse(full.leadingNeedsEllipsis)
        assertFalse(full.trailingNeedsEllipsis)

        // 2. 标准 4 列卡宽（197.5dp = 395px@1080p）+ 超长集名：集数与剩余时间保持完整，仅中间集名截断/聚焦滚动
        val truncatedMiddle = resolvePrioritySubtitleLayout(
            maxWidth = 395,
            leadingWidth = 66,
            hasLeading = true,
            leadingSepWidth = 20,
            middleNaturalWidth = 240,
            hasMiddle = true,
            trailingSepWidth = 20,
            trailingWidth = 120,
            hasTrailing = true,
            minTruncatedMiddleWidth = 56,
        )
        assertTrue(truncatedMiddle.showLeading && truncatedMiddle.showMiddle && truncatedMiddle.showTrailing)
        assertTrue(truncatedMiddle.middleNeedsTruncation)
        assertFalse(truncatedMiddle.leadingNeedsEllipsis)
        assertFalse(truncatedMiddle.trailingNeedsEllipsis)

        // 3. 极窄空间（如 S12:E108 + 剩余 12小时45分 + 1.15x 字体）：自动隐藏集名，退回「S12:E108 · 剩余 12小时45分」
        val droppedMiddle = resolvePrioritySubtitleLayout(
            maxWidth = 395,
            leadingWidth = 124,
            hasLeading = true,
            leadingSepWidth = 22,
            middleNaturalWidth = 240,
            hasMiddle = true,
            trailingSepWidth = 22,
            trailingWidth = 200,
            hasTrailing = true,
            minTruncatedMiddleWidth = 64,
        )
        assertTrue(droppedMiddle.showLeading)
        assertFalse(droppedMiddle.showLeadingSeparator)
        assertFalse(droppedMiddle.showMiddle)
        assertTrue(droppedMiddle.showTrailingSeparator)
        assertTrue(droppedMiddle.showTrailing)
        assertFalse(droppedMiddle.leadingNeedsEllipsis)
        assertFalse(droppedMiddle.trailingNeedsEllipsis)

        // 4. 无集号仅有超长集名与剩余时间，极窄时保剩余时间
        val onlyTrailing = resolvePrioritySubtitleLayout(
            maxWidth = 220,
            leadingWidth = 0,
            hasLeading = false,
            leadingSepWidth = 20,
            middleNaturalWidth = 240,
            hasMiddle = true,
            trailingSepWidth = 20,
            trailingWidth = 170,
            hasTrailing = true,
            minTruncatedMiddleWidth = 56,
        )
        assertFalse(onlyTrailing.showMiddle)
        assertFalse(onlyTrailing.showTrailingSeparator)
        assertTrue(onlyTrailing.showTrailing)
        assertFalse(onlyTrailing.trailingNeedsEllipsis)
    }
}
