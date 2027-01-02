package app.cineark.tv.feature.player

import app.cineark.tv.core.ui.theme.TvCinemaFocusGlassBrush
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerBentoOsdTest {

    @Test
    fun bentoTileFocusBrushStaysAlignedToUnifiedWarmObsidianFocusToken() {
        assertSame(TvCinemaFocusGlassBrush, BentoTileFocusBrush)
        assertSame(TvCinemaFocusGlassBrush, BentoTileActiveFocusBrush)
    }

    @Test
    fun bentoPanelWidthStaysCompact() {
        assertTrue(
            "TV Bento panel should stay compact (<= 364dp), got $BENTO_TV_PANEL_WIDTH_DP",
            BENTO_TV_PANEL_WIDTH_DP <= 364,
        )
    }

    @Test
    fun stepBentoOpacityClampsAndStepsCleanly() {
        assertEquals(0.2f, stepBentoOpacity(0.2f, -1), 1e-4f)
        assertEquals(0.4f, stepBentoOpacity(0.2f, +1), 1e-4f)
        assertEquals(0.8f, stepBentoOpacity(1.0f, -1), 1e-4f)
        assertEquals(1.0f, stepBentoOpacity(1.0f, +1), 1e-4f)
        assertEquals(0.6f, stepBentoOpacity(0.79f, -1), 1e-4f)
    }

    @Test
    fun danmakuAreaHelpersMapAllSteps() {
        assertEquals(0.25f, danmakuAreaFillFraction("1/4 屏"), 1e-4f)
        assertEquals(0.50f, danmakuAreaFillFraction("半屏"), 1e-4f)
        assertEquals(0.75f, danmakuAreaFillFraction("3/4 屏"), 1e-4f)
        assertEquals(1.00f, danmakuAreaFillFraction("全屏"), 1e-4f)

        assertEquals("1/4", danmakuAreaShortLabel("1/4 屏"))
        assertEquals("半屏", danmakuAreaShortLabel("半屏"))
        assertEquals("3/4", danmakuAreaShortLabel("3/4 屏"))
        assertEquals("全屏", danmakuAreaShortLabel("全屏"))
    }

    @Test
    fun formatDanmakuTileStatusDistinguishesLoadingLoadedAndWarning() {
        val (loadingText, loadingWarn) = formatDanmakuTileStatus(loading = true, count = 0, message = null)
        assertEquals("搜索中…", loadingText)
        assertFalse(loadingWarn)

        val (okText, okWarn) = formatDanmakuTileStatus(loading = false, count = 1284, message = null)
        assertEquals("已加载 1284 条", okText)
        assertFalse(okWarn)

        val (missText, missWarn) = formatDanmakuTileStatus(loading = false, count = 0, message = "未找到第58集弹幕")
        assertTrue(missText.contains("未命中"))
        assertTrue(missWarn)

        val (credText, credWarn) = formatDanmakuTileStatus(
            loading = false,
            count = 0,
            message = "弹弹play 需配置 AppId/Secret 或启用自定义源",
        )
        assertEquals("需配置凭据/自定义源", credText)
        assertTrue(credWarn)

        val (authText, authWarn) = formatDanmakuTileStatus(
            loading = false,
            count = 0,
            message = "弹幕源鉴权失败（401/403），请检查配置",
        )
        assertEquals("需配置凭据/自定义源", authText)
        assertTrue(authWarn)
    }

    @Test
    fun stepPlaybackSpeedClampsAndStepsCleanly() {
        assertEquals(0.5f, stepPlaybackSpeed(0.5f, -1), 1e-4f)
        assertEquals(0.75f, stepPlaybackSpeed(0.5f, +1), 1e-4f)
        assertEquals(1.25f, stepPlaybackSpeed(1.0f, +1), 1e-4f)
        assertEquals(0.75f, stepPlaybackSpeed(1.0f, -1), 1e-4f)
        assertEquals(2.0f, stepPlaybackSpeed(2.0f, +1), 1e-4f)
        assertEquals(1.5f, stepPlaybackSpeed(2.0f, -1), 1e-4f)
    }

    @Test
    fun resolveBentoStepIndexPreservesZeroAndFallsBackWhenMissing() {
        val steps = listOf("小", "标准", "大", "特大")
        assertEquals(0, resolveBentoStepIndex(steps, "小", defaultIndex = 1))
        assertEquals(1, resolveBentoStepIndex(steps, "标准", defaultIndex = 1))
        assertEquals(3, resolveBentoStepIndex(steps, "特大", defaultIndex = 1))
        assertEquals(1, resolveBentoStepIndex(steps, "未知", defaultIndex = 1))
        assertEquals(3, resolveBentoStepIndex(steps, "未知", defaultIndex = 99))
    }

    @Test
    fun resolveBentoRouteFocusTargetHandlesIntraTabAndCrossTabTransitions() {
        // 同 Tab 进入二级子页面（弹幕搜片/倍速/视频版本/片头片尾）均应聚焦子页首项
        assertEquals(
            BentoRouteFocusTarget.FIRST_CONTENT,
            resolveBentoRouteFocusTarget(
                prevTab = OsdPanel.DANMAKU,
                prevSubRoute = null,
                activeTab = OsdPanel.DANMAKU,
                subRoute = PlaybackSubPanel.DANMAKU_PICKER,
                hasMultipleVersions = true,
            ),
        )
        assertEquals(
            BentoRouteFocusTarget.FIRST_CONTENT,
            resolveBentoRouteFocusTarget(
                prevTab = OsdPanel.PLAYBACK,
                prevSubRoute = null,
                activeTab = OsdPanel.PLAYBACK,
                subRoute = PlaybackSubPanel.SPEED,
                hasMultipleVersions = true,
            ),
        )
        assertEquals(
            BentoRouteFocusTarget.FIRST_CONTENT,
            resolveBentoRouteFocusTarget(
                prevTab = OsdPanel.PLAYBACK,
                prevSubRoute = null,
                activeTab = OsdPanel.PLAYBACK,
                subRoute = PlaybackSubPanel.VERSION,
                hasMultipleVersions = true,
            ),
        )
        assertEquals(
            BentoRouteFocusTarget.FIRST_CONTENT,
            resolveBentoRouteFocusTarget(
                prevTab = OsdPanel.PLAYBACK,
                prevSubRoute = null,
                activeTab = OsdPanel.PLAYBACK,
                subRoute = PlaybackSubPanel.INTRO_MARKS,
                hasMultipleVersions = true,
            ),
        )

        // 从子页面返回根页时，精准回到原入口磁贴
        assertEquals(
            BentoRouteFocusTarget.VERSION_ROW,
            resolveBentoRouteFocusTarget(
                prevTab = OsdPanel.PLAYBACK,
                prevSubRoute = PlaybackSubPanel.VERSION,
                activeTab = OsdPanel.PLAYBACK,
                subRoute = null,
                hasMultipleVersions = true,
            ),
        )
        assertEquals(
            BentoRouteFocusTarget.FIRST_CONTENT,
            resolveBentoRouteFocusTarget(
                prevTab = OsdPanel.PLAYBACK,
                prevSubRoute = PlaybackSubPanel.VERSION,
                activeTab = OsdPanel.PLAYBACK,
                subRoute = null,
                hasMultipleVersions = false,
            ),
        )
        assertEquals(
            BentoRouteFocusTarget.INTRO_MARKS_ROW,
            resolveBentoRouteFocusTarget(
                prevTab = OsdPanel.PLAYBACK,
                prevSubRoute = PlaybackSubPanel.INTRO_MARKS,
                activeTab = OsdPanel.PLAYBACK,
                subRoute = null,
                hasMultipleVersions = true,
            ),
        )
        assertEquals(
            BentoRouteFocusTarget.DANMAKU_PICKER_TILE,
            resolveBentoRouteFocusTarget(
                prevTab = OsdPanel.DANMAKU,
                prevSubRoute = PlaybackSubPanel.DANMAKU_PICKER,
                activeTab = OsdPanel.DANMAKU,
                subRoute = null,
                hasMultipleVersions = false,
            ),
        )
        assertEquals(
            BentoRouteFocusTarget.FIRST_CONTENT,
            resolveBentoRouteFocusTarget(
                prevTab = OsdPanel.PLAYBACK,
                prevSubRoute = PlaybackSubPanel.SPEED,
                activeTab = OsdPanel.PLAYBACK,
                subRoute = null,
                hasMultipleVersions = true,
            ),
        )

        // 跨 Tab 切换（即使附带清空 subRoute）返回 NONE，不抢走顶部 Tab 栏焦点
        assertEquals(
            BentoRouteFocusTarget.NONE,
            resolveBentoRouteFocusTarget(
                prevTab = OsdPanel.PLAYBACK,
                prevSubRoute = PlaybackSubPanel.SPEED,
                activeTab = OsdPanel.DANMAKU,
                subRoute = null,
                hasMultipleVersions = true,
            ),
        )
        // 无变化返回 NONE
        assertEquals(
            BentoRouteFocusTarget.NONE,
            resolveBentoRouteFocusTarget(
                prevTab = OsdPanel.SUBTITLE,
                prevSubRoute = null,
                activeTab = OsdPanel.SUBTITLE,
                subRoute = null,
                hasMultipleVersions = false,
            ),
        )
    }

    @Test
    fun stepBentoTabIndexClampsAtBoundaries() {
        assertEquals(null, stepBentoTabIndex(4, 0, -1))
        assertEquals(1, stepBentoTabIndex(4, 0, +1))
        assertEquals(2, stepBentoTabIndex(4, 3, -1))
        assertEquals(null, stepBentoTabIndex(4, 3, +1))
        assertEquals(null, stepBentoTabIndex(0, 0, +1))
    }

    @Test
    fun chaptersPillCapabilitiesRouteCleanly() {
        val caps = resolvePlayerOsdCapabilities(
            hasEpisodes = false,
            subtitleTrackCount = 1,
            audioTrackCount = 1,
            danmakuSourceSetting = "仅本地",
            danmakuLoadedCount = 0,
            mediaVersionCount = 1,
            hasChapters = true,
        )
        assertEquals(true, caps.showChapters)
        assertEquals(
            OsdPillTarget.CHAPTERS,
            resolveOsdInitialPillTarget(
                initialFocusTarget = OsdPillTarget.CHAPTERS,
                hasActiveIntroPrompt = false,
                hasEpisodes = false,
                hasMultipleVersions = false,
                hasChapters = true,
            ),
        )
    }

    @Test
    fun tvInfoHudShowsImmediatelyWheneverEnabledWithoutModalSuppression() {
        assertTrue(shouldShowTvInfoHud(showInfoHud = true, hasController = true, hasError = false))
        assertFalse(shouldShowTvInfoHud(showInfoHud = false, hasController = true, hasError = false))
        assertFalse(shouldShowTvInfoHud(showInfoHud = true, hasController = false, hasError = false))
        assertFalse(shouldShowTvInfoHud(showInfoHud = true, hasController = true, hasError = true))
    }
}
