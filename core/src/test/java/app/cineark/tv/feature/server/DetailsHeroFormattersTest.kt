package app.cineark.tv.feature.server

import app.cineark.tv.feature.metadata.CastMember
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DetailsHeroFormattersTest {

    @Test
    fun liveVersionSpecKeepsBitrateWhenPresentAndOmitsThirdSegmentWhenMissing() {
        val withBitrate = MediaVersion(
            id = "v1",
            name = "Top.Gun.Maverick.2022.2160p.REMUX.mkv",
            resolution = "4K",
            videoRange = "DV+HDR10",
            dvProfile = "7.6",
            bitrate = 68_400_000L,
            sizeBytes = 64L * 1024 * 1024 * 1024,
        )
        val spec1 = buildHeroLiveVersionSpec(withBitrate, listOf("Top Gun Maverick"), 2022)
        assertEquals("4K", spec1.resolution)
        assertEquals("DV+HDR10", spec1.videoRange)
        assertEquals("7.6", spec1.dvProfile)
        assertEquals("68.4 Mbps", spec1.bitrateText)

        // 缺少码率时直接省略第三段，不回填体积或文件名
        val noBitrate = MediaVersion(
            id = "v2",
            name = "Sample.2024.1080p.WEB-DL.strm",
            resolution = "1080p",
            videoRange = "SDR",
            bitrate = null,
            sizeBytes = 12L * 1024 * 1024 * 1024,
        )
        val spec2 = buildHeroLiveVersionSpec(noBitrate, listOf("Sample"), 2024)
        assertEquals("1080p", spec2.resolution)
        assertEquals("SDR", spec2.videoRange)
        assertNull(spec2.dvProfile)
        assertNull(spec2.bitrateText)
    }

    @Test
    fun movieCreditsShowDirectorAndSingleStudioWithoutRepeatingActors() {
        val movie = LibraryItem(
            id = "m1",
            name = "壮志凌云：独行侠",
            type = ItemType.MOVIE,
            studios = listOf("Skydance Media", "Don Simpson/Jerry Bruckheimer Films"),
            people = listOf("汤姆·克鲁斯", "迈尔斯·特勒", "詹妮弗·康纳利"),
            castMembers = listOf(
                CastMember(name = "约瑟夫·科辛斯基", character = "Director"),
                CastMember(name = "汤姆·克鲁斯", character = "Pete Mitchell"),
                CastMember(name = "迈尔斯·特勒", character = "Bradley Bradshaw"),
            ),
        )
        val lines = buildHeroCreditsLines(movie, md = null)
        assertEquals(
            listOf(
                HeroCreditLine("导演", "约瑟夫·科辛斯基"),
                HeroCreditLine("制作", "Skydance Media"),
            ),
            lines,
        )
    }

    @Test
    fun movieWithoutDirectorShowsOnlySingleStudioLine() {
        val movie = LibraryItem(
            id = "m2",
            name = "无导演元数据电影",
            type = ItemType.MOVIE,
            studios = listOf("A24", "Plan B"),
            people = listOf("演员甲", "演员乙"),
        )
        val lines = buildHeroCreditsLines(movie, md = null)
        assertEquals(listOf(HeroCreditLine("制作", "A24")), lines)
    }

    @Test
    fun seriesCreditsFitCompleteItemsWithoutMidWordEllipsis() {
        val series = LibraryItem(
            id = "s1",
            name = "Victorious",
            type = ItemType.SERIES,
            studios = listOf("Nickelodeon Productions", "Schneider's Bakery"),
            castMembers = listOf(
                CastMember(name = "Dan Schneider", character = "Producer"),
                CastMember(name = "Victoria Justice", character = "Tori Vega"),
                CastMember(name = "Leon Thomas III", character = "Andre Harris"),
                CastMember(name = "Matt Bennett", character = "Robbie Shapiro"),
            ),
        )
        val lines = buildHeroCreditsLines(series, md = null, maxUnitsPerLine = 34)
        assertEquals(
            listOf(
                HeroCreditLine("制作", "Nickelodeon Productions"),
                HeroCreditLine("主演", "Victoria Justice、Leon Thomas III"),
            ),
            lines,
        )
    }
}
