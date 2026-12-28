package app.cineark.tv.feature.player

import app.cineark.tv.feature.server.IntroKind
import app.cineark.tv.feature.server.IntroSegment
import app.cineark.tv.feature.server.MediaVersion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import app.cineark.tv.feature.server.selectDefaultVideoVersion

class PlaybackPrefsTest {

    private val versions = listOf(
        MediaVersion(id = "v_1080_low", name = "1080p", resolution = "1080p", bitrate = 6_000_000L),
        MediaVersion(id = "v_4k", name = "4K Remux", resolution = "4K", bitrate = 45_000_000L),
        MediaVersion(id = "v_1080_hi", name = "1080p High", resolution = "1080p", bitrate = 12_000_000L),
        MediaVersion(id = "v_720", name = "720p", resolution = "720p", bitrate = 2_500_000L),
    )

    @Test
    fun selectDefaultVideoVersionHandlesAllModes() {
        assertEquals("v_1080_low", selectDefaultVideoVersion(versions, "自动")?.id)
        assertEquals("v_4k", selectDefaultVideoVersion(versions, "最高画质")?.id)
        assertEquals("v_1080_hi", selectDefaultVideoVersion(versions, "1080p")?.id)
        assertEquals("v_720", selectDefaultVideoVersion(versions, "省流")?.id)

        // 无 1080p 时回退到 <=1080p 的最高画质，再无则回退到最接近 1080p 的高分辨率。
        val no1080 = listOf(
            MediaVersion(id = "v4k", name = "2160p", resolution = "4K", bitrate = 40_000_000L),
            MediaVersion(id = "v720", name = "720p", resolution = "720p", bitrate = 3_000_000L),
        )
        assertEquals("v720", selectDefaultVideoVersion(no1080, "1080p")?.id)

        val above1080Only = listOf(
            MediaVersion(id = "v4k", name = "4K", resolution = "4K", bitrate = 40_000_000L),
            MediaVersion(id = "v1440", name = "2K", resolution = "1440p", bitrate = 20_000_000L),
        )
        assertEquals("v1440", selectDefaultVideoVersion(above1080Only, "1080p")?.id)
        assertNull(selectDefaultVideoVersion(emptyList(), "最高画质"))
    }

    @Test
    fun selectPreferredSubtitlePrioritizesSimplifiedAndExternal() {
        val tracks = listOf(
            SubtitleTrackCandidate(index = 0, language = "eng", label = "English", isExternal = false, isDefault = true),
            SubtitleTrackCandidate(index = 1, language = "zh-TW", label = "繁体中文", isExternal = true),
            SubtitleTrackCandidate(index = 2, language = "zh-CN", label = "内封简体", isExternal = false),
            SubtitleTrackCandidate(index = 3, language = "zh-CN", label = "外挂简体双语", isExternal = true),
        )

        assertEquals(3, selectPreferredSubtitleTrackIndex(tracks, subtitleEnabled = true, preferredVersion = "自动"))
        assertEquals(3, selectPreferredSubtitleTrackIndex(tracks, subtitleEnabled = true, preferredVersion = "简体中文"))
        assertEquals(1, selectPreferredSubtitleTrackIndex(tracks, subtitleEnabled = true, preferredVersion = "繁体中文"))
        assertEquals(0, selectPreferredSubtitleTrackIndex(tracks, subtitleEnabled = true, preferredVersion = "英文"))
        assertNull(selectPreferredSubtitleTrackIndex(tracks, subtitleEnabled = true, preferredVersion = "关闭"))
        assertNull(selectPreferredSubtitleTrackIndex(tracks, subtitleEnabled = false, preferredVersion = "简体中文"))
    }

    @Test
    fun selectPreferredSubtitleMatchesChsTokensWithoutFalsePositives() {
        val tracks = listOf(
            SubtitleTrackCandidate(index = 0, language = "en", label = "Description", isExternal = false),
            SubtitleTrackCandidate(index = 1, language = "chi", label = "CHS.ASS", isExternal = false),
        )
        assertEquals(1, selectPreferredSubtitleTrackIndex(tracks, subtitleEnabled = true, preferredVersion = "自动"))
    }

    @Test
    fun selectPreferredSubtitleSupportsMultiSelectPriorityAndBilingual() {
        val enAndTc = listOf(
            SubtitleTrackCandidate(index = 0, language = "jpn", label = "Japanese", isExternal = false),
            SubtitleTrackCandidate(index = 1, language = "eng", label = "English", isExternal = false),
            SubtitleTrackCandidate(index = 2, language = "zh-TW", label = "繁中字幕", isExternal = false),
        )
        // 无简体中文时，多选「简体中文,英文」回落到第二顺位英文
        assertEquals(1, selectPreferredSubtitleTrackIndex(enAndTc, subtitleEnabled = true, preferredVersion = "简体中文,英文"))
        // 若英文在前，优先英文；若双语/繁体在前，对应命中
        assertEquals(2, selectPreferredSubtitleTrackIndex(enAndTc, subtitleEnabled = true, preferredVersion = "简体中文,繁体中文,英文"))

        val withBilingual = listOf(
            SubtitleTrackCandidate(index = 0, language = "zh-CN", label = "纯简中", isExternal = false),
            SubtitleTrackCandidate(index = 1, language = "zh-CN", label = "简英双语", isExternal = false),
        )
        assertEquals(1, selectPreferredSubtitleTrackIndex(withBilingual, subtitleEnabled = true, preferredVersion = "双语,简体中文"))
    }

    @Test
    fun computeSegmentMarkerRangesClampsAndSkipsInvalidSegments() {
        val segs = listOf(
            IntroSegment(IntroKind.OP, startMs = 10_000L, endMs = 100_000L, source = "theotherdb"),
            IntroSegment(IntroKind.ED, startMs = 900_000L, endMs = 1_100_000L, source = "theotherdb"),
            IntroSegment(IntroKind.OP, startMs = 50_000L, endMs = 50_000L, source = "invalid"),
            IntroSegment(IntroKind.ED, startMs = 1_200_000L, endMs = 1_300_000L, source = "out_of_range"),
        )
        val ranges = computeSegmentMarkerRanges(segs, durationMs = 1_000_000L)
        assertEquals(2, ranges.size)
        assertEquals(IntroKind.OP, ranges[0].kind)
        assertEquals(0.01f, ranges[0].startFrac, 0.001f)
        assertEquals(0.10f, ranges[0].endFrac, 0.001f)
        assertEquals(IntroKind.ED, ranges[1].kind)
        assertEquals(0.90f, ranges[1].startFrac, 0.001f)
        assertEquals(1.00f, ranges[1].endFrac, 0.001f)
    }
}
