package app.cineark.tv.feature.player

import androidx.media3.common.MimeTypes
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.player.ass.ASS_MAX_RENDER_PIXELS
import app.cineark.tv.feature.player.ass.createCineArkAssHandler
import app.cineark.tv.feature.player.ass.normalizeAssBytesToUtf8
import app.cineark.tv.feature.server.LibraryItemParser
import app.cineark.tv.feature.server.MediaVersion
import app.cineark.tv.feature.server.VideoVersionRule
import app.cineark.tv.feature.server.resolveVersionRangeTag
import app.cineark.tv.feature.server.selectDefaultVideoVersion
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset
import app.cineark.tv.feature.settings.formatRatingSourcesSummary
import app.cineark.tv.feature.settings.formatVideoVersionRuleSummary

class VideoVersionAndSubtitleTest {

    private val versions = listOf(
        MediaVersion(
            id = "v-4k-dv-truehd",
            name = "4K DV Remux",
            resolution = "4K",
            videoRange = "DV",
            audioCodecs = listOf("TrueHD Atmos"),
            maxAudioChannels = 8,
            audioSummary = "TrueHD Atmos 7.1",
            bitrate = 68_000_000L,
        ),
        MediaVersion(
            id = "v-4k-hdr10-ddp",
            name = "4K HDR10 WEB-DL",
            resolution = "4K",
            videoRange = "HDR10",
            audioCodecs = listOf("DD+"),
            maxAudioChannels = 6,
            audioSummary = "DD+ 5.1",
            bitrate = 22_000_000L,
        ),
        MediaVersion(
            id = "v-1080-sdr-aac",
            name = "1080p SDR",
            resolution = "1080p",
            videoRange = "SDR",
            audioCodecs = listOf("AAC"),
            maxAudioChannels = 2,
            audioSummary = "AAC 2.0",
            bitrate = 6_000_000L,
        ),
        MediaVersion(
            id = "v-4k-dts-71",
            name = "4K HDR10 DTS-HD",
            resolution = "4K",
            videoRange = "HDR10",
            audioCodecs = listOf("DTS-HD MA"),
            maxAudioChannels = 8,
            audioSummary = "DTS-HD MA 7.2",
            bitrate = 48_000_000L,
        ),
    )

    @Test
    fun videoVersionRuleSelectsByPresetAndDimensions() {
        // 影院发烧：4K DV + TrueHD Atmos 7.1 + 最高码率
        val cinemaRule = VideoVersionRule(
            resolution = "优先 4K",
            dynamicRange = "DV 优先",
            audioCodec = "无损源码优先",
            audioChannels = "7.1/多声道优先",
            bitrate = "最高码率",
            priority = "画质优先",
        )
        assertEquals("v-4k-dv-truehd", selectDefaultVideoVersion(versions, cinemaRule)?.id)

        // 避开 DV（电视兼容优先）：选 4K HDR10 DD+ 5.1 (≤30M)
        val compatRule = VideoVersionRule(
            resolution = "不限",
            dynamicRange = "避开 DV",
            audioCodec = "兼容优先",
            audioChannels = "5.1 优先",
            bitrate = "均衡 ≤30M",
            priority = "动态范围优先",
        )
        assertEquals("v-4k-hdr10-ddp", selectDefaultVideoVersion(versions, compatRule)?.id)

        // DTS 优先 + 7.1/多声道（含 7.2）
        val dtsRule = VideoVersionRule(
            resolution = "优先 4K",
            dynamicRange = "不限",
            audioCodec = "DTS 优先",
            audioChannels = "7.1/多声道优先",
            bitrate = "最高码率",
            priority = "音质优先",
        )
        assertEquals("v-4k-dts-71", selectDefaultVideoVersion(versions, dtsRule)?.id)

        // 省流封顶 1080p + ≤8M
        val saverRule = VideoVersionRule(
            resolution = "封顶 1080p",
            dynamicRange = "SDR 优先",
            audioCodec = "兼容优先",
            audioChannels = "不限",
            bitrate = "省流 ≤8M",
            priority = "带宽优先",
        )
        assertEquals("v-1080-sdr-aac", selectDefaultVideoVersion(versions, saverRule)?.id)

        // 单版本片源不受规则影响，直接返回该版本
        assertEquals("only", selectDefaultVideoVersion(listOf(MediaVersion("only", "Default")), cinemaRule)?.id)
    }

    @Test
    fun presetsRespectBothLimitsBeforeRankingAndFallBackOnlyIfNecessary() {
        val uhd = MediaVersion("uhd", "4K", resolution = "4K", videoRange = "HDR10", bitrate = 7_000_000L)
        val hd = MediaVersion("hd", "1080p", resolution = "1080p", videoRange = "SDR", bitrate = 4_000_000L)
        val unknown = MediaVersion("unknown", "unprobed")
        val saver = VideoVersionRule("封顶 1080p", "SDR 优先", "兼容优先", "不限", "省流 ≤8M", "带宽优先")
        val balanced = VideoVersionRule("优先 4K", "不限", "杜比优先", "5.1 优先", "均衡 ≤30M", "画质优先")
        assertEquals(hd, selectDefaultVideoVersion(listOf(unknown, uhd, hd), saver))
        val large = uhd.copy(bitrate = 65_000_000L)
        val medium = hd.copy(bitrate = 20_000_000L)
        assertEquals(medium, selectDefaultVideoVersion(listOf(large, medium), balanced))
        assertEquals(unknown, selectDefaultVideoVersion(listOf(large, unknown), saver))
        assertEquals(medium, selectDefaultVideoVersion(listOf(large, medium), saver))
        val low = hd.copy(resolution = "720p", bitrate = 8_000_000L)
        assertEquals(low, selectDefaultVideoVersion(listOf(hd, low), saver.copy(resolution = "封顶 720p")))
    }

    @Test
    fun explicitBitrateRankingKeepsAutomaticOrderSeparateAndNeverComparesBytesToBitsPerSecond() {
        val low = MediaVersion("low", "1080p", resolution = "1080p", bitrate = 4_000_000L)
        val high = low.copy(id = "high", bitrate = 16_000_000L, sizeBytes = 8_000_000_000L)
        val unknown = low.copy(id = "unknown", bitrate = null, sizeBytes = 1_200_000_000L)
        val bandwidth = VideoVersionRule(priority = "带宽优先")
        assertEquals(high, selectDefaultVideoVersion(listOf(low, high), bandwidth))
        assertEquals(high, selectDefaultVideoVersion(listOf(unknown, high), bandwidth.copy(resolution = "封顶 1080p")))
        assertEquals(low, selectDefaultVideoVersion(listOf(unknown, low), bandwidth.copy(bitrate = "最低码率")))
        val automatic = AppSettingsStore.Settings()
        assertEquals(low, selectDefaultVideoVersion(listOf(low, high), VideoVersionRule.fromSettings(automatic)))
        val custom = automatic.copy(defaultVideoVersion = "自定义", videoPrefPriority = "带宽优先")
        assertEquals(high, selectDefaultVideoVersion(listOf(low, high), VideoVersionRule.fromSettings(custom)))
    }

    @Test
    fun ratingSourceHelpersFormatAndParseAccurately() {
        assertEquals(
            setOf("TMDB", "Bangumi", "媒体库"),
            AppSettingsStore.parseRatingSources(AppSettingsStore.DEFAULT_RATING_SOURCES),
        )
        assertTrue(AppSettingsStore.parseRatingSources("").isEmpty())
        assertEquals("已全部关闭", formatRatingSourcesSummary(""))
        assertEquals("豆瓣 · IMDb", formatRatingSourcesSummary("IMDb,豆瓣"))
        assertEquals("TMDB · Bangumi · 媒体库", formatRatingSourcesSummary(AppSettingsStore.DEFAULT_RATING_SOURCES))
        assertEquals("全部 6 项", formatRatingSourcesSummary(AppSettingsStore.ALL_RATING_SOURCES.joinToString(",")))

        val s = AppSettingsStore.Settings(
            defaultVideoVersion = "自定义",
            videoPrefResolution = "优先 4K",
            videoPrefDynamicRange = "避开 DV",
            videoPrefBitrate = "均衡 ≤30M",
        )
        val summary = formatVideoVersionRuleSummary(s)
        assertTrue(summary.contains("优先 4K"))
        assertTrue(summary.contains("避开 DV"))
        assertFalse(summary.isBlank())
    }

    @Test
    fun subtitle4kSizingAndAssNormalizationWork() {
        assertEquals(0.046f, subtitleFractionalTextSize("小"), 1e-4f)
        assertEquals(0.055f, subtitleFractionalTextSize("标准"), 1e-4f)
        assertEquals(0.066f, subtitleFractionalTextSize("大"), 1e-4f)
        assertEquals(0.080f, subtitleFractionalTextSize("特大"), 1e-4f)
        assertTrue(subtitleFractionalTextSize("小") < subtitleFractionalTextSize("标准"))
        assertTrue(subtitleFractionalTextSize("大") > subtitleFractionalTextSize("标准"))
        assertTrue(subtitleFractionalTextSize("特大") > subtitleFractionalTextSize("大"))

        // 4K 渲染画布上限 2560x1440 (3,686,400 px)
        val renderSize = createCineArkAssHandler().computeRenderSize(3840, 2160)
        assertTrue(renderSize.width.toLong() * renderSize.height.toLong() <= ASS_MAX_RENDER_PIXELS.toLong())
        assertTrue(renderSize.width in 2400..2560)
        assertTrue(renderSize.height in 1350..1440)

        // UTF-8 BOM 剥离
        val utf8Bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "Dialogue: 测试".toByteArray(Charsets.UTF_8)
        assertEquals("Dialogue: 测试", String(normalizeAssBytesToUtf8(utf8Bom, 0, utf8Bom.size), Charsets.UTF_8))

        // UTF-16LE BOM 转换
        val utf16 = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + "测试字幕".toByteArray(Charsets.UTF_16LE)
        assertEquals("测试字幕", String(normalizeAssBytesToUtf8(utf16, 0, utf16.size), Charsets.UTF_8))

        // GB18030 中文外挂 ASS 自动转换
        val gbk = "特效字幕".toByteArray(Charset.forName("GB18030"))
        assertEquals("特效字幕", String(normalizeAssBytesToUtf8(gbk, 0, gbk.size), Charsets.UTF_8))

        // 外挂图形字幕 MIME 映射（直测生产实现 resolveSubtitleMimeType）
        assertEquals(MimeTypes.APPLICATION_PGS, resolveSubtitleMimeType("sup"))
        assertEquals(MimeTypes.APPLICATION_PGS, resolveSubtitleMimeType("hdmv_pgs_subtitle"))
        assertEquals(MimeTypes.APPLICATION_VOBSUB, resolveSubtitleMimeType("sub"))
        assertEquals(MimeTypes.APPLICATION_TX3G, resolveSubtitleMimeType("tx3g"))
        assertEquals(MimeTypes.TEXT_SSA, resolveSubtitleMimeType("ass"))
    }

    @Test
    fun dolbyVisionDetectionIgnoresAtmosTrueHdDvdAndAdventureSubstrings() {
        val parser = LibraryItemParser("https://emby.test", "tok", emby = true)
        fun parsedRange(title: String, videoRange: String = ""): String? {
            val raw = """
                {
                  "Id": "m-1",
                  "Name": "Test",
                  "Type": "Movie",
                  "MediaSources": [{
                    "Id": "v-1",
                    "Name": "$title",
                    "MediaStreams": [{
                      "Type": "Video",
                      "Codec": "hevc",
                      "VideoRange": "$videoRange",
                      "DisplayTitle": "$title"
                    }]
                  }]
                }
            """.trimIndent()
            return parser.mapItem(Json.parseToJsonElement(raw).jsonObject).mediaVersions.first().videoRange
        }

        // 假阳性词必须排除
        for (name in listOf(
            "Film.2025.2160p.Dolby.Atmos.SDR",
            "Film.2025.1080p.Dolby.TrueHD",
            "Classic.1999.DVDRip.x264",
            "Classic.1999.DVD.REMUX",
            "Grand.Adventure.2024.1080p",
        )) {
            val ver = MediaVersion(id = "v", name = name, videoRange = null)
            val tag = resolveVersionRangeTag(ver)
            assertFalse("$name 不得误判为 DV ($tag)", tag.contains("DV"))
            assertFalse("$name 解析 videoRange 不得误判为 DV", parsedRange(name).orEmpty().contains("DV"))
        }

        // 真实杜比视界标记必须命中
        for (name in listOf(
            "Film.2025.2160p.Dolby.Vision.HEVC",
            "Movie_DV_2160p",
            "Movie.2025.DoVi.HDR10",
            "Movie.2025.dvhe.07.06",
        )) {
            val ver = MediaVersion(id = "v", name = name, videoRange = null)
            val tag = resolveVersionRangeTag(ver)
            assertTrue("$name 应识别为 DV ($tag)", tag.contains("DV"))
            assertTrue("$name 解析 videoRange 应识别为 DV", parsedRange(name).orEmpty().contains("DV"))
        }
    }

    @Test
    fun dtsProfilesAndBadgesDistinguishDtsHdFromCoreDtsWithoutSubstringFalsePositives() {
        val parser = LibraryItemParser("https://emby.test", "tok", emby = true)
        val raw = """
            {
              "Id": "m-dts",
              "Name": "DTS Test",
              "Type": "Movie",
              "MediaSources": [{
                "Id": "v-1",
                "Name": "Remux",
                "MediaStreams": [
                  {"Type": "Audio", "Index": 1, "Codec": "dts", "Profile": "DTS-HD MA", "Language": "eng", "Channels": 8, "ChannelLayout": "7.1", "DisplayTitle": "English DTS-HD MA 7.1"},
                  {"Type": "Audio", "Index": 2, "Codec": "dts", "Profile": "DTS-HD HRA", "Language": "eng", "Channels": 8, "ChannelLayout": "7.1", "DisplayTitle": "English DTS-HD HRA 7.1"},
                  {"Type": "Audio", "Index": 3, "Codec": "dts", "Profile": "DTS-HD MA + DTS:X", "Language": "eng", "Channels": 8, "ChannelLayout": "7.1", "DisplayTitle": "English DTS:X 7.1"},
                  {"Type": "Audio", "Index": 4, "Codec": "dts", "Profile": "DTS", "Language": "ger", "Channels": 6, "ChannelLayout": "5.1", "DisplayTitle": "German DTS 5.1"},
                  {"Type": "Audio", "Index": 5, "Codec": "dts", "Profile": "DTS", "Language": "chi", "Channels": 6, "ChannelLayout": "5.1", "DisplayTitle": "Mandarin DTS 5.1"}
                ]
              }]
            }
        """.trimIndent()
        val item = parser.mapItem(Json.parseToJsonElement(raw).jsonObject)
        assertEquals("DTS-HD | 7.1", item.audioSummary)
        val codecs = item.mediaVersions.first().audioTracks.map { it.codec }
        assertEquals(listOf("DTS-HD MA", "DTS-HD HRA", "DTS:X", "DTS", "DTS"), codecs)
    }
}
