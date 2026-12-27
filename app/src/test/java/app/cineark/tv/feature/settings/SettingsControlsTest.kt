package app.cineark.tv.feature.settings

import app.cineark.tv.core.data.home.HomeChartLayoutPolicy
import app.cineark.tv.core.data.home.HomeChartLayoutPreset
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.resolveArkUiProfile
import app.cineark.tv.feature.server.ExternalSubtitle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import app.cineark.tv.feature.player.isExternalDanmakuTrack

class SettingsControlsTest {

    @Test
    fun cycleNextAdvancesWrapsAndHandlesEmptyOrUnknown() {
        val opts = listOf("小", "标准", "大")
        assertEquals("标准", cycleNext("小", opts))
        assertEquals("小", cycleNext("大", opts))
        assertEquals("小", cycleNext("未知", opts))
        assertEquals("唯一", cycleNext("唯一", emptyList()))
    }

    @Test
    fun stepOptionHandlesBoundsAndLeftRailEscape() {
        val opts = listOf("首页推荐", "谁在看", "收藏")

        // 左移在首项时不消费事件，使焦点可返回左侧分类栏
        assertEquals("首页推荐" to false, stepOption("首页推荐", opts, -1))
        // 左移非首项时回退并消费事件
        assertEquals("首页推荐" to true, stepOption("谁在看", opts, -1))
        // 右移正常步进并消费事件
        assertEquals("谁在看" to true, stepOption("首页推荐", opts, +1))
        // 右移到达末项仍消费事件，防止焦点跑入预览舞台
        assertEquals("收藏" to true, stepOption("收藏", opts, +1))
        // delta = 0 或空列表不消费
        assertEquals("谁在看" to false, stepOption("谁在看", opts, 0))
        assertEquals("x" to false, stepOption("x", emptyList(), +1))
        // 未知当前值按 index 0 处理
        assertEquals("谁在看" to true, stepOption("未知", opts, +1))
        assertEquals("首页推荐" to false, stepOption("未知", opts, -1))
    }

    @Test
    fun summaryAndLabelFormattersProduceExpectedText() {
        assertEquals("未设置", formatHomeRecSummary("未设置"))
        assertEquals("仅电影", formatHomeRecSummary("仅电影"))
        assertEquals("仅剧集 · 已屏蔽 3 项：恐怖、R…", formatHomeRecSummary("仅剧集,恐怖,R,TV-MA"))

        assertEquals("媒体库 · TMDB", formatSearchSourceSummary("全部"))
        assertEquals("仅媒体库", formatSearchSourceSummary("媒体库"))
        assertEquals("仅 TMDB", formatSearchSourceSummary("TMDB"))

        assertEquals("自动", formatSubtitlePrefSummary(""))
        assertEquals("简体中文", formatSubtitlePrefSummary("简体中文"))
        assertEquals("多选 2 项：简体中文 · 英文", formatSubtitlePrefSummary("简体中文,英文"))

        assertEquals("已全部关闭", formatIntroSourceSummary(""))
        assertEquals("已启用 5/7：本地手动、服务器标记、内嵌章节…", formatIntroSourceSummary(AppSettingsStore.DEFAULT_INTRO_SOURCES))
        assertEquals("已启用全部 7 项", formatIntroSourceSummary(AppSettingsStore.ALL_INTRO_SOURCES.joinToString(",")))
        assertEquals("已启用 2/7：TheIntroDB、AniSkip", formatIntroSourceSummary("TheIntroDB,AniSkip"))

        assertEquals("0/3 启用", formatDanmakuSourceSummary(""))
        assertEquals("2/3 启用 · 弹弹play、自定义（未填地址）", formatDanmakuSourceSummary("弹弹play,自定义", ""))
        assertEquals("2/3 启用 · 弹弹play、自定义", formatDanmakuSourceSummary("弹弹play,自定义", "https://dm.example.com"))
        assertEquals("2/3 启用 · 弹弹play、仅本地", formatDanmakuSourceSummary(AppSettingsStore.DEFAULT_DANMAKU_SOURCES, ""))
        assertEquals("1/3 启用 · 弹弹play", formatDanmakuSourceSummary("B站弹幕,弹弹play", ""))

        assertEquals("简体中文", formatMetadataLangLabel("zh"))
        assertEquals("English", formatMetadataLangLabel("en"))
        assertEquals("日本語", formatMetadataLangLabel("ja"))
        assertEquals("ko", formatMetadataLangLabel("ko"))

        assertEquals("即时", formatSeekDelayLabel(0))
        assertEquals("1 秒", formatSeekDelayLabel(1))
        assertEquals("5 秒", formatSeekDelayLabel(5))

        assertEquals("智能混排（默认）", formatHomeChartLayoutsSummary(""))
        assertEquals("横竖交替", formatHomeChartLayoutsSummary(HomeChartLayoutPolicy.presetConfig(HomeChartLayoutPreset.ALTERNATING)))
        assertEquals("全部横版 16:9", formatHomeChartLayoutsSummary(HomeChartLayoutPolicy.presetConfig(HomeChartLayoutPreset.ALL_LANDSCAPE)))
        assertEquals("全部竖版 2:3", formatHomeChartLayoutsSummary(HomeChartLayoutPolicy.presetConfig(HomeChartLayoutPreset.ALL_PORTRAIT)))
        assertEquals("自定义 · 1 横 1 竖 4 自动", formatHomeChartLayoutsSummary("DOMESTIC_SERIES:landscape,TOP_RATED_MOVIES:portrait"))
        assertEquals("自定义 · 2 横 4 自动", formatHomeChartLayoutsSummary("DOMESTIC_SERIES:landscape,ANIMATION:landscape"))

        assertEquals("未开启", formatHomeChartLayoutsBadge("", homeRankingsEnabled = false))
        assertEquals("智能", formatHomeChartLayoutsBadge("", homeRankingsEnabled = true))
        assertEquals("交替", formatHomeChartLayoutsBadge(HomeChartLayoutPolicy.presetConfig(HomeChartLayoutPreset.ALTERNATING), true))
        assertEquals("16:9", formatHomeChartLayoutsBadge(HomeChartLayoutPolicy.presetConfig(HomeChartLayoutPreset.ALL_LANDSCAPE), true))
        assertEquals("2:3", formatHomeChartLayoutsBadge(HomeChartLayoutPolicy.presetConfig(HomeChartLayoutPreset.ALL_PORTRAIT), true))
        assertEquals("自定义", formatHomeChartLayoutsBadge("DOMESTIC_SERIES:landscape", true))
    }

    @Test
    fun deferredInputPhaseMaintainsZeroFocusVacuumInvariants() {
        assertTrue(deferredContainerCanFocus(DeferredInputPhase.BROWSING))
        assertTrue(deferredContainerCanFocus(DeferredInputPhase.ENTERING_EDIT))
        assertFalse(deferredContainerCanFocus(DeferredInputPhase.EDITING))
        assertTrue(deferredContainerCanFocus(DeferredInputPhase.EXITING_EDIT))

        assertTrue(deferredContainerUsesLeftRail(DeferredInputPhase.BROWSING))
        assertFalse(deferredContainerUsesLeftRail(DeferredInputPhase.ENTERING_EDIT))
        assertFalse(deferredContainerUsesLeftRail(DeferredInputPhase.EDITING))
        assertFalse(deferredContainerUsesLeftRail(DeferredInputPhase.EXITING_EDIT))
    }

    @Test
    fun settingsCategoriesAreConsolidatedToSix() {
        assertEquals(6, SettingsCategory.entries.size)
        assertTrue(SettingsCategory.entries.all { it.label.isNotBlank() && it.subtitle.isNotBlank() })
    }

    @Test
    fun mobileCopyHidesTvOnlyTermsWhileKeepingTvSemantics() {
        val compatSettings = AppSettingsStore.Settings(defaultVideoVersion = "电视兼容优先")
        assertEquals("电视兼容优先", formatVideoVersionRuleSummary(compatSettings, isTv = true))
        assertEquals("兼容优先", formatVideoVersionRuleSummary(compatSettings, isTv = false))

        val phoneProfile = resolveArkUiProfile(isTvDevice = false, windowWidthDp = 390, windowHeightDp = 844)
        val tvProfile = resolveArkUiProfile(isTvDevice = true, windowWidthDp = 960, windowHeightDp = 540)

        assertFalse(SettingsCategory.DisplayVisual.subtitleFor(phoneProfile).contains("焦点"))
        assertFalse(SettingsCategory.ControlsSkip.subtitleFor(phoneProfile).contains("快进"))
        assertTrue(SettingsCategory.DisplayVisual.subtitleFor(tvProfile).contains("焦点"))
        assertTrue(SettingsCategory.ControlsSkip.subtitleFor(tvProfile).contains("快进"))
    }

    @Test
    fun isExternalDanmakuTrackDistinguishesXmlDanmakuFromSubtitles() {
        assertTrue(isExternalDanmakuTrack(ExternalSubtitle(1, null, "外挂弹幕", "xml", "https://srv/ep1.xml")))
        assertTrue(isExternalDanmakuTrack(ExternalSubtitle(2, null, "track", "bin", "https://srv/ep1.xml?api_key=x")))
        assertTrue(isExternalDanmakuTrack(ExternalSubtitle(3, null, "Danmaku Track", "txt", "https://srv/dm")))
        assertFalse(isExternalDanmakuTrack(ExternalSubtitle(4, "zh", "简体中文", "srt", "https://srv/sub.srt")))
        assertFalse(isExternalDanmakuTrack(ExternalSubtitle(5, "en", "English ASS", "ass", "https://srv/sub.ass")))
    }
}
