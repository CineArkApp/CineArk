package app.cineark.tv.core.ui.theme

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.focus.FocusRequester
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class TvFocusTest {

    @Test
    fun shortPressTriggersClickOnKeyUp() {
        val ctrl = TvOkLongPressController(longPressTimeoutMs = 480L)
        assertEquals(TvLongPressAction.CONSUME, ctrl.onKeyDown(repeatCount = 0, isLongPressFlag = false, nowMs = 100L))
        assertEquals(TvLongPressAction.CLICK, ctrl.onKeyUp())
        assertEquals(TvLongPressAction.NONE, ctrl.onKeyUp())
    }

    @Test
    fun longPressTimerTriggersLongClickAndSuppressesKeyUpClick() {
        val ctrl = TvOkLongPressController(longPressTimeoutMs = 480L)
        assertEquals(TvLongPressAction.CONSUME, ctrl.onKeyDown(repeatCount = 0, isLongPressFlag = false, nowMs = 100L))
        assertTrue(ctrl.onTimerElapsed())
        // 重复触发应被抑制
        assertFalse(ctrl.onTimerElapsed())
        // 松手必须返回 CONSUME，避免误触发短按 onClick
        assertEquals(TvLongPressAction.CONSUME, ctrl.onKeyUp())
    }

    @Test
    fun hardwareLongPressFlagOrRepeatTimeoutTriggersLongClick() {
        val ctrl = TvOkLongPressController(longPressTimeoutMs = 480L)
        assertEquals(TvLongPressAction.CONSUME, ctrl.onKeyDown(repeatCount = 0, isLongPressFlag = false, nowMs = 100L))
        assertEquals(TvLongPressAction.CONSUME, ctrl.onKeyDown(repeatCount = 1, isLongPressFlag = false, nowMs = 300L))
        assertEquals(TvLongPressAction.LONG_CLICK, ctrl.onKeyDown(repeatCount = 2, isLongPressFlag = true, nowMs = 400L))
        assertEquals(TvLongPressAction.CONSUME, ctrl.onKeyUp())

        val ctrl2 = TvOkLongPressController(longPressTimeoutMs = 480L)
        assertEquals(TvLongPressAction.CONSUME, ctrl2.onKeyDown(repeatCount = 0, isLongPressFlag = false, nowMs = 100L))
        assertEquals(TvLongPressAction.LONG_CLICK, ctrl2.onKeyDown(repeatCount = 3, isLongPressFlag = false, nowMs = 600L))
        assertFalse(ctrl2.onTimerElapsed())
        assertEquals(TvLongPressAction.CONSUME, ctrl2.onKeyUp())
    }

    @Test
    fun cancelOnFocusLossPreventsLateLongClickOrClick() {
        val ctrl = TvOkLongPressController(longPressTimeoutMs = 480L)
        assertEquals(TvLongPressAction.CONSUME, ctrl.onKeyDown(repeatCount = 0, isLongPressFlag = false, nowMs = 100L))
        ctrl.onCancel()
        assertFalse(ctrl.onTimerElapsed())
        assertEquals(TvLongPressAction.NONE, ctrl.onKeyUp())
    }

    @Test
    fun longPressKeyGuardSwallowsResidualRepeatsAndReleaseKeyUpOnly() {
        val guard = TvLongPressKeyGuard(safetyTimeoutMs = 10_000L)
        val center = 23 // KeyEvent.KEYCODE_DPAD_CENTER
        val down = 20   // KeyEvent.KEYCODE_DPAD_DOWN

        // 未激活时不拦截
        assertFalse(guard.shouldSwallowKeyEvent(center, isKeyDown = true, isKeyUp = false, repeatCount = 0, nowMs = 100L))

        // 触发长按后抑制同键的 repeat KeyDown 与松手 KeyUp
        guard.suppressUntilKeyUp(center, nowMs = 500L)
        assertTrue(guard.shouldSwallowKeyEvent(center, isKeyDown = true, isKeyUp = false, repeatCount = 1, nowMs = 560L))
        assertTrue(guard.shouldSwallowKeyEvent(center, isKeyDown = true, isKeyUp = false, repeatCount = 2, nowMs = 620L))
        // 不误吞其它方向键
        assertFalse(guard.shouldSwallowKeyEvent(down, isKeyDown = true, isKeyUp = false, repeatCount = 0, nowMs = 640L))
        // 吞掉松手 KeyUp 并自动解除抑制
        assertTrue(guard.shouldSwallowKeyEvent(center, isKeyDown = false, isKeyUp = true, repeatCount = 0, nowMs = 700L))
        // 解除后下一次正常短按放行
        assertFalse(guard.shouldSwallowKeyEvent(center, isKeyDown = true, isKeyUp = false, repeatCount = 0, nowMs = 900L))
        assertFalse(guard.shouldSwallowKeyEvent(center, isKeyDown = false, isKeyUp = true, repeatCount = 0, nowMs = 950L))
    }

    @Test
    fun longPressKeyGuardHandlesTimeoutNewDownAndClear() {
        val guard = TvLongPressKeyGuard(safetyTimeoutMs = 1_000L)
        val center = 23

        // 异常丢 UP 后收到全新 repeatCount=0 的 KeyDown -> 放行并解除
        guard.suppressUntilKeyUp(center, nowMs = 100L)
        assertFalse(guard.shouldSwallowKeyEvent(center, isKeyDown = true, isKeyUp = false, repeatCount = 0, nowMs = 200L))
        assertFalse(guard.shouldSwallowKeyEvent(center, isKeyDown = false, isKeyUp = true, repeatCount = 0, nowMs = 260L))

        // 超时自动失效
        guard.suppressUntilKeyUp(center, nowMs = 100L)
        assertFalse(guard.shouldSwallowKeyEvent(center, isKeyDown = false, isKeyUp = true, repeatCount = 0, nowMs = 1_200L))

        // 失焦 clear() 立即重置
        guard.suppressUntilKeyUp(center, nowMs = 2_000L)
        guard.clear()
        assertFalse(guard.shouldSwallowKeyEvent(center, isKeyDown = false, isKeyUp = true, repeatCount = 0, nowMs = 2_100L))
    }

    @Test
    fun unifiedTvDeferredInputPhaseMaintainsFocusInvariants() {
        assertTrue(tvDeferredContainerCanFocus(TvDeferredInputPhase.BROWSING))
        assertTrue(tvDeferredContainerCanFocus(TvDeferredInputPhase.ENTERING_EDIT))
        assertFalse(tvDeferredContainerCanFocus(TvDeferredInputPhase.EDITING))
        assertTrue(tvDeferredContainerCanFocus(TvDeferredInputPhase.EXITING_EDIT))

        assertTrue(tvDeferredContainerUsesLeftRail(TvDeferredInputPhase.BROWSING))
        assertFalse(tvDeferredContainerUsesLeftRail(TvDeferredInputPhase.ENTERING_EDIT))
        assertFalse(tvDeferredContainerUsesLeftRail(TvDeferredInputPhase.EDITING))
        assertFalse(tvDeferredContainerUsesLeftRail(TvDeferredInputPhase.EXITING_EDIT))
    }

    @Test
    fun asymmetricKeepInBoundsPreservesDetailsHeadersAndBottomCaptions() {
        // 从演职员向上回翻到选集剧照卡：顶部安全区 96dp，一步滚动 -72dp 把上方 62dp 集数/分段栏完整露出。
        assertEquals(
            -72f,
            computeKeepInBoundsScrollDelta(
                offset = 24f,
                size = 155f,
                containerSize = 540f,
                startPadding = 96f,
                endPadding = 112f,
            ),
            0.01f,
        )
        // 向下翻到「更多类似的」卡片图片：底部安全区 112dp，一步滚动 +88dp 把下方片名与年份完整露出。
        assertEquals(
            88f,
            computeKeepInBoundsScrollDelta(
                offset = 391f,
                size = 125f,
                containerSize = 540f,
                startPadding = 96f,
                endPadding = 112f,
            ),
            0.01f,
        )
        // 已在安全区内 [96, 428] 时不触发多余滚动。
        assertEquals(
            0f,
            computeKeepInBoundsScrollDelta(
                offset = 120f,
                size = 155f,
                containerSize = 540f,
                startPadding = 96f,
                endPadding = 112f,
            ),
            0.01f,
        )
        // 超高元素自动按比例压缩留白，不发生上下抖动。
        assertEquals(
            0f,
            computeKeepInBoundsScrollDelta(
                offset = 40f,
                size = 460f,
                containerSize = 540f,
                startPadding = 96f,
                endPadding = 112f,
            ),
            5f,
        )
    }

    @Test
    fun prioritizeEndPaddingPreservesBottomSafeAreaAndTopFocusRingInTightViewports() {
        // 多服搜索 + 告警栏的紧凑视口（317dp，海报 207dp）：优先保留下方 83dp（聚焦字幕+底部安全区），顶部保留 >= 18dp 焦点环余量。
        val delta = computeKeepInBoundsScrollDelta(
            offset = 391f,
            size = 207f,
            containerSize = 317f,
            startPadding = 52f,
            endPadding = 83f,
            prioritizeEndPadding = true,
            minStartPadding = 18f,
        )
        val newPosterTop = 391f - delta
        val newPosterBottom = newPosterTop + 207f
        assertEquals(83f, 317f - newPosterBottom, 0.01f)
        assertTrue("顶部焦点环余量必须 >= 18dp", newPosterTop >= 18f)
    }

    @Test
    fun verticalDpadRepeatThrottlerPacesHoldAndResetsOnKeyUp() {
        val throttler = DpadRepeatThrottler(repeatIntervalMs = 225L)
        val down = 20 // KeyEvent.KEYCODE_DPAD_DOWN

        // 首次点按 0ms 瞬响
        assertFalse(throttler.shouldConsumeRepeat(down, isKeyDown = true, repeatCount = 0, nowMs = 1_000L))
        // 50ms / 100ms / 200ms 硬件连发均被吞掉
        assertTrue(throttler.shouldConsumeRepeat(down, isKeyDown = true, repeatCount = 1, nowMs = 1_050L))
        assertTrue(throttler.shouldConsumeRepeat(down, isKeyDown = true, repeatCount = 2, nowMs = 1_100L))
        assertTrue(throttler.shouldConsumeRepeat(down, isKeyDown = true, repeatCount = 3, nowMs = 1_200L))
        // 达到 225ms 放行一次
        assertFalse(throttler.shouldConsumeRepeat(down, isKeyDown = true, repeatCount = 4, nowMs = 1_225L))
        // 下一次 100ms 内连发再次被节流
        assertTrue(throttler.shouldConsumeRepeat(down, isKeyDown = true, repeatCount = 5, nowMs = 1_325L))
        // 松手重置后，下一次短按立刻放行
        assertFalse(throttler.shouldConsumeRepeat(down, isKeyDown = false, repeatCount = 0, nowMs = 1_350L))
        assertFalse(throttler.shouldConsumeRepeat(down, isKeyDown = true, repeatCount = 0, nowMs = 1_370L))
    }

    @Test
    fun horizontalRowBoundaryKeyTrapConsumesOnlyFirstLeftAndLastRightOnKeyDown() {
        // 单卡行首尾重合：左右均拦截，非 KeyDown 与非左右键放行。
        assertTrue(shouldConsumeHorizontalRowBoundaryKey(isKeyDown = true, isDirectionLeft = true, isDirectionRight = false, isFirst = true, isLast = true))
        assertTrue(shouldConsumeHorizontalRowBoundaryKey(isKeyDown = true, isDirectionLeft = false, isDirectionRight = true, isFirst = true, isLast = true))
        assertFalse(shouldConsumeHorizontalRowBoundaryKey(isKeyDown = false, isDirectionLeft = true, isDirectionRight = false, isFirst = true, isLast = true))
        assertFalse(shouldConsumeHorizontalRowBoundaryKey(isKeyDown = true, isDirectionLeft = false, isDirectionRight = false, isFirst = true, isLast = true))

        // 首卡仅拦向左，向右放行到下一张卡。
        assertTrue(shouldConsumeHorizontalRowBoundaryKey(isKeyDown = true, isDirectionLeft = true, isDirectionRight = false, isFirst = true, isLast = false))
        assertFalse(shouldConsumeHorizontalRowBoundaryKey(isKeyDown = true, isDirectionLeft = false, isDirectionRight = true, isFirst = true, isLast = false))

        // 中间卡左右均放行。
        assertFalse(shouldConsumeHorizontalRowBoundaryKey(isKeyDown = true, isDirectionLeft = true, isDirectionRight = false, isFirst = false, isLast = false))
        assertFalse(shouldConsumeHorizontalRowBoundaryKey(isKeyDown = true, isDirectionLeft = false, isDirectionRight = true, isFirst = false, isLast = false))

        // 末卡仅拦向右，防止短行（如 3 张继续观看卡）按右键跳入顶栏搜索/设置；向左放行。
        assertFalse(shouldConsumeHorizontalRowBoundaryKey(isKeyDown = true, isDirectionLeft = true, isDirectionRight = false, isFirst = false, isLast = true))
        assertTrue(shouldConsumeHorizontalRowBoundaryKey(isKeyDown = true, isDirectionLeft = false, isDirectionRight = true, isFirst = false, isLast = true))
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun overlayReturnFocusGateRedirectsDirectlyToAttachedTargetWithoutFlicker() {
        val gate = OverlayReturnFocusGate()
        val target = TrackedFocusRequester()
        gate.setReturnTargetProvider { target }

        // 正常浏览态：直接放行 Default
        assertFalse(gate.isAwaitingReturn)
        assertSame(FocusRequester.Default, gate.resolveEnter(isOverlayOpen = false))

        // 浮窗打开：拦截底层进入，提交后武装回焦门控
        assertSame(FocusRequester.Cancel, gate.resolveEnter(isOverlayOpen = true))
        gate.onCommittedOverlayState(isOverlayOpen = true)
        assertTrue(gate.isAwaitingReturn)

        // 浮窗关闭当帧（目标已挂载）：直接返回目标 FocusRequester，避免闪到首焦点
        target.attachment.count = 1
        assertSame(target.requester, gate.resolveEnter(isOverlayOpen = false))

        // 目标离屏/已卸载时：返回 Cancel 阻止误落首焦点，待异步滚回或兜底
        target.attachment.count = 0
        assertSame(FocusRequester.Cancel, gate.resolveEnter(isOverlayOpen = false))

        // 恢复完成后按代次解除门控，恢复 Default
        val epoch = gate.currentEpoch()
        gate.onCommittedOverlayState(isOverlayOpen = false)
        gate.disarmReturn(epoch)
        assertFalse(gate.isAwaitingReturn)
        assertSame(FocusRequester.Default, gate.resolveEnter(isOverlayOpen = false))
    }

    @Test
    fun overlayReturnFocusGateEpochPreventsStaleDisarmFromClearingReopenedOverlay() {
        val gate = OverlayReturnFocusGate()
        val target = TrackedFocusRequester().apply { attachment.count = 1 }
        gate.setReturnTargetProvider { target }

        // 第 1 次打开 → 关闭
        gate.onCommittedOverlayState(isOverlayOpen = true)
        val firstEpoch = gate.currentEpoch()
        gate.onCommittedOverlayState(isOverlayOpen = false)

        // 在旧协程 finally 执行前迅速打开第 2 次浮窗
        gate.onCommittedOverlayState(isOverlayOpen = true)
        val secondEpoch = gate.currentEpoch()
        assertTrue(secondEpoch > firstEpoch)

        // 旧协程取消触发 disarmReturn(firstEpoch) 不得误清第 2 次浮窗的武装态
        gate.disarmReturn(firstEpoch)
        assertTrue(gate.isAwaitingReturn)
        assertSame(target.requester, gate.resolveEnter(isOverlayOpen = false))

        // 第 2 次浮窗关闭后按 secondEpoch 正常解除
        gate.onCommittedOverlayState(isOverlayOpen = false)
        gate.disarmReturn(secondEpoch)
        assertFalse(gate.isAwaitingReturn)
        assertSame(FocusRequester.Default, gate.resolveEnter(isOverlayOpen = false))
    }
}
