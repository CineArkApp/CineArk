package app.cineark.tv.core.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
}
