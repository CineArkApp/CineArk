package app.cineark.tv.feature.player

import app.cineark.tv.core.ui.adaptive.resolveArkUiProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerTouchGestureLogicTest {

    @Test
    fun resolvePlayerChromeModeSelectsExpectedShell() {
        val tv = resolveArkUiProfile(isTvDevice = true, windowWidthDp = 960, windowHeightDp = 540)
        val phonePortrait = resolveArkUiProfile(isTvDevice = false, windowWidthDp = 390, windowHeightDp = 844)
        val phoneLandscape = resolveArkUiProfile(isTvDevice = false, windowWidthDp = 844, windowHeightDp = 390)
        val tablet = resolveArkUiProfile(isTvDevice = false, windowWidthDp = 800, windowHeightDp = 1280)
        val desktop = resolveArkUiProfile(isTvDevice = false, isDesktopDevice = true, windowWidthDp = 1440, windowHeightDp = 900)

        assertEquals(PlayerChromeMode.TV_DPAD, resolvePlayerChromeMode(tv))
        assertEquals(PlayerChromeMode.MOBILE_TOUCH, resolvePlayerChromeMode(phonePortrait))
        assertEquals(PlayerChromeMode.MOBILE_TOUCH, resolvePlayerChromeMode(phoneLandscape))
        assertEquals(PlayerChromeMode.MOBILE_TOUCH, resolvePlayerChromeMode(tablet))
        assertEquals(PlayerChromeMode.DESKTOP_POINTER, resolvePlayerChromeMode(desktop))
    }

    @Test
    fun resolveDoubleTapZoneSplitsLeftCenterRight() {
        assertEquals(TouchDoubleTapZone.REWIND, resolveDoubleTapZone(tapX = 100f, widthPx = 1000f))
        assertEquals(TouchDoubleTapZone.REWIND, resolveDoubleTapZone(tapX = 299f, widthPx = 1000f))
        assertEquals(TouchDoubleTapZone.PLAY_PAUSE, resolveDoubleTapZone(tapX = 300f, widthPx = 1000f))
        assertEquals(TouchDoubleTapZone.PLAY_PAUSE, resolveDoubleTapZone(tapX = 500f, widthPx = 1000f))
        assertEquals(TouchDoubleTapZone.PLAY_PAUSE, resolveDoubleTapZone(tapX = 700f, widthPx = 1000f))
        assertEquals(TouchDoubleTapZone.FORWARD, resolveDoubleTapZone(tapX = 701f, widthPx = 1000f))
        assertEquals(TouchDoubleTapZone.FORWARD, resolveDoubleTapZone(tapX = 990f, widthPx = 1000f))
        assertEquals(TouchDoubleTapZone.PLAY_PAUSE, resolveDoubleTapZone(tapX = 100f, widthPx = 0f))
    }

    @Test
    fun classifyTouchDragGestureRespectsEdgeGuardSlopAndHalves() {
        // 顶部/底部边缘防误触
        assertEquals(
            TouchDragAxis.NONE,
            classifyTouchDragGesture(100f, 10f, 50f, 0f, 1000f, 500f, 16f, 28f),
        )
        assertEquals(
            TouchDragAxis.NONE,
            classifyTouchDragGesture(100f, 490f, 0f, -50f, 1000f, 500f, 16f, 28f),
        )
        // 小于 touchSlop
        assertEquals(
            TouchDragAxis.NONE,
            classifyTouchDragGesture(200f, 250f, 10f, 8f, 1000f, 500f, 16f, 28f),
        )
        // 横向调进度
        assertEquals(
            TouchDragAxis.SEEK,
            classifyTouchDragGesture(200f, 250f, 60f, 20f, 1000f, 500f, 16f, 28f),
        )
        // 左半竖滑亮度
        assertEquals(
            TouchDragAxis.BRIGHTNESS,
            classifyTouchDragGesture(250f, 250f, 10f, -50f, 1000f, 500f, 16f, 28f),
        )
        // 右半竖滑音量
        assertEquals(
            TouchDragAxis.VOLUME,
            classifyTouchDragGesture(750f, 250f, 10f, -50f, 1000f, 500f, 16f, 28f),
        )
    }

    @Test
    fun computeTouchSeekTargetMsScalesAndClampsProperly() {
        val oneHour = 3_600_000L
        // 1 小时视频全屏横滑跨度封顶 180_000ms，滑半屏 = +90_000ms
        assertEquals(
            190_000L,
            computeTouchSeekTargetMs(originMs = 100_000L, durationMs = oneHour, deltaX = 500f, widthPx = 1000f),
        )
        // 向左滑超过起点夹紧为 0
        assertEquals(
            0L,
            computeTouchSeekTargetMs(originMs = 20_000L, durationMs = oneHour, deltaX = -500f, widthPx = 1000f),
        )
        // 向右滑超过终点夹紧为总时长
        assertEquals(
            oneHour,
            computeTouchSeekTargetMs(originMs = oneHour - 10_000L, durationMs = oneHour, deltaX = 500f, widthPx = 1000f),
        )
        // 短视频（40s）全屏横滑跨度不超过视频总长
        assertEquals(
            20_000L,
            computeTouchSeekTargetMs(originMs = 0L, durationMs = 40_000L, deltaX = 500f, widthPx = 1000f),
        )
        // 无效总时长安全返回原位置
        assertEquals(
            5_000L,
            computeTouchSeekTargetMs(originMs = 5_000L, durationMs = 0L, deltaX = 300f, widthPx = 1000f),
        )
    }

    @Test
    fun verticalDeltaAndLevelClampingWork() {
        val upDelta = computeTouchVerticalNormalizedDelta(deltaY = -325f, heightPx = 1000f)
        assertEquals(0.5f, upDelta, 0.001f)
        assertEquals(1.0f, applyClampedNormalizedLevel(0.8f, upDelta, minLevel = 0.01f, maxLevel = 1f), 0.001f)
        assertEquals(0.01f, applyClampedNormalizedLevel(0.1f, -0.5f, minLevel = 0.01f, maxLevel = 1f), 0.001f)
        assertEquals(0.0f, applyClampedNormalizedLevel(0.1f, -0.5f, minLevel = 0f, maxLevel = 1f), 0.001f)
        assertEquals(0f, computeTouchVerticalNormalizedDelta(deltaY = -100f, heightPx = 0f), 0.001f)
    }

    @Test
    fun boostSpeedScrubAndOrientationHelpersWork() {
        assertEquals(2.0f, resolveTouchLongPressBoostSpeed(1.0f), 0.001f)
        assertEquals(2.0f, resolveTouchLongPressBoostSpeed(1.5f), 0.001f)
        assertEquals(2.5f, resolveTouchLongPressBoostSpeed(2.5f), 0.001f)

        assertEquals(0L, resolveTouchScrubTargetMs(touchX = -50f, trackWidthPx = 500f, durationMs = 100_000L))
        assertEquals(50_000L, resolveTouchScrubTargetMs(touchX = 250f, trackWidthPx = 500f, durationMs = 100_000L))
        assertEquals(100_000L, resolveTouchScrubTargetMs(touchX = 600f, trackWidthPx = 500f, durationMs = 100_000L))
        assertEquals(0L, resolveTouchScrubTargetMs(touchX = 250f, trackWidthPx = 0f, durationMs = 100_000L))

        assertFalse(resolveNextPlayerLandscapeTarget(currentlyLandscape = true))
        assertTrue(resolveNextPlayerLandscapeTarget(currentlyLandscape = false))
    }

    @Test
    fun resolvePlayerBackActionBlocksWhenScreenLocked() {
        assertEquals(
            PlayerBackAction.BLOCKED_BY_LOCK,
            resolvePlayerBackAction(
                hasPanelSub = true,
                hasPanel = true,
                episodeDrawerVisible = true,
                infoHudVisible = true,
                seekPreviewActive = true,
                osdVisible = true,
                screenLocked = true,
            ),
        )
        assertEquals(
            PlayerBackAction.POP_PANEL_SUB,
            resolvePlayerBackAction(
                hasPanelSub = true,
                hasPanel = true,
                episodeDrawerVisible = true,
                infoHudVisible = true,
                seekPreviewActive = true,
                osdVisible = true,
                screenLocked = false,
            ),
        )
    }

    @Test
    fun parseSubtitleTrackDisplayDeduplicatesAssAndExternalBadges() {
        assertEquals("简体中文" to listOf("ASS"), parseSubtitleTrackDisplay("简体中文 · ASS"))
        assertEquals("简体中文" to listOf("ASS", "外挂"), parseSubtitleTrackDisplay("简体中文 · 外挂/ASS"))
        assertEquals("简体中文 #2" to listOf("ASS"), parseSubtitleTrackDisplay("简体中文 (ASS) #2"))
        assertEquals("字幕" to listOf("ASS"), parseSubtitleTrackDisplay("ASS"))
        assertEquals("英文" to emptyList<String>(), parseSubtitleTrackDisplay("英文"))
    }

    @Test
    fun resolveMobileSheetTabMapsDanmakuSpeedAndMoreCleanly() {
        assertEquals(MobileSheetTab.SUBTITLE, resolveMobileSheetTab(OsdPanel.SUBTITLE, null))
        assertEquals(MobileSheetTab.AUDIO, resolveMobileSheetTab(OsdPanel.AUDIO, null))
        assertEquals(MobileSheetTab.DANMAKU, resolveMobileSheetTab(OsdPanel.DANMAKU, null))
        assertEquals(MobileSheetTab.DANMAKU, resolveMobileSheetTab(OsdPanel.DANMAKU, PlaybackSubPanel.DANMAKU_PICKER))
        assertEquals(MobileSheetTab.SPEED, resolveMobileSheetTab(OsdPanel.PLAYBACK, PlaybackSubPanel.SPEED))
        assertEquals(MobileSheetTab.MORE, resolveMobileSheetTab(OsdPanel.PLAYBACK, null))
        assertEquals(MobileSheetTab.MORE, resolveMobileSheetTab(OsdPanel.PLAYBACK, PlaybackSubPanel.VERSION))
        assertEquals(MobileSheetTab.MORE, resolveMobileSheetTab(OsdPanel.PLAYBACK, PlaybackSubPanel.INTRO_MARKS))
    }

    @Test
    fun resolveMobilePortraitFeatureLayoutAdaptsWithoutStretching() {
        assertEquals(MobilePortraitFeatureLayout.SINGLE_ROW, resolveMobilePortraitFeatureLayout(0))
        assertEquals(MobilePortraitFeatureLayout.SINGLE_ROW, resolveMobilePortraitFeatureLayout(1))
        assertEquals(MobilePortraitFeatureLayout.CAPPED_ROW, resolveMobilePortraitFeatureLayout(2))
        assertEquals(MobilePortraitFeatureLayout.CAPPED_ROW, resolveMobilePortraitFeatureLayout(3))
        assertEquals(MobilePortraitFeatureLayout.GRID, resolveMobilePortraitFeatureLayout(4))
        assertEquals(MobilePortraitFeatureLayout.GRID, resolveMobilePortraitFeatureLayout(5))
    }

    @Test
    fun mobileScrubGestureControllerUsesLiveProvidersAndHandlesDragLifecycle() {
        var durationMs = 0L
        var trackWidthPx = 0f
        val seeks = mutableListOf<Long>()
        val scrubStates = mutableListOf<Boolean>()
        var scrubbingPosMs: Long? = null
        var scrubLastPosMs = -1L
        var interactions = 0
        val controller = MobileScrubGestureController(
            durationProvider = { durationMs },
            trackWidthPxProvider = { trackWidthPx },
            seekTo = { seeks += it },
            onUserInteraction = { interactions++ },
            onScrubStateChange = { scrubStates += it },
            onSetScrubbingPosMs = { scrubbingPosMs = it },
            onSetScrubLastPosMs = { scrubLastPosMs = it },
        )

        // 初始 duration=0 / width=0 时忽略点击与拖拽
        controller.onTap(200f)
        controller.onDragStart(200f)
        assertTrue(seeks.isEmpty())
        assertTrue(scrubStates.isEmpty())

        // 后续尺寸与时长就绪：读取最新值而不是构造时快照
        durationMs = 100_000L
        trackWidthPx = 400f
        controller.onTap(200f)
        assertEquals(listOf(50_000L), seeks)
        assertEquals(1, interactions)

        // trackWidthPxProvider 返回 0 时使用 fallbackWidthPx
        trackWidthPx = 0f
        controller.onTap(100f, fallbackWidthPx = 400f)
        assertEquals(listOf(50_000L, 25_000L), seeks)

        // 拖拽 start -> move -> end 提交最终位置并清理状态
        trackWidthPx = 400f
        controller.onDragStart(80f)
        assertEquals(20_000L, scrubbingPosMs)
        assertEquals(20_000L, scrubLastPosMs)
        assertEquals(listOf(true), scrubStates)
        assertTrue(controller.onDrag(300f))
        assertEquals(75_000L, scrubbingPosMs)
        assertEquals(75_000L, scrubLastPosMs)
        controller.onDragEnd()
        assertEquals(listOf(50_000L, 25_000L, 75_000L), seeks)
        assertEquals(null, scrubbingPosMs)
        assertEquals(listOf(true, false), scrubStates)

        // 拖拽 cancel 重置状态且不调用 seekTo
        controller.onDragStart(160f)
        assertEquals(40_000L, scrubbingPosMs)
        controller.onDragCancel()
        assertEquals(null, scrubbingPosMs)
        assertEquals(listOf(50_000L, 25_000L, 75_000L), seeks)
        assertEquals(listOf(true, false, true, false), scrubStates)
    }
}
