package app.cineark.tv.core.ui.adaptive

import android.view.KeyEvent
import app.cineark.tv.core.ui.platform.android.classifyAndroidKeyEvent
import org.junit.Assert.*
import org.junit.Test

class MobileInputModeTest {
    @Test fun externalKeysNeverSwitchToRemoteControlMode() {
        for (key in listOf(KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_TAB, KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_DPAD_LEFT)) {
            val input = requireNotNull(classifyAndroidKeyEvent(key))
            for (factor in listOf(ArkFormFactor.PHONE, ArkFormFactor.TABLET)) {
                val mode = resolveInputModeTransition(factor, ArkInputMode.TOUCH, input)
                assertEquals(ArkInputMode.POINTER_KEYBOARD, mode)
                assertEquals(ArkInputMode.TOUCH, resolveInputModeTransition(factor, mode, ArkRawInputEvent.TOUCH))
            }
        }
        assertNull(classifyAndroidKeyEvent(KeyEvent.KEYCODE_VOLUME_UP))
    }

    @Test fun wideMobileWindowsStayTouchFirst() {
        val profile = resolveArkUiProfile(windowWidthDp = 1920, windowHeightDp = 1080)
        assertEquals(ArkFormFactor.TABLET, profile.formFactor)
        assertEquals(ArkInputMode.TOUCH, profile.inputMode)
        assertFalse(profile.useFocusZoom)
        assertFalse(profile.usePivotScroll)
        assertEquals(ArkSettingsLayoutMode.TWO_PANE, resolveSettingsLayoutMode(profile))
    }
}
