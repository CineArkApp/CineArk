package app.cineark.tv.core.ui.adaptive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArkUiProfileTest {

    @Test
    fun phonePortraitAndLandscapeResolveCorrectly() {
        val portrait = resolveArkUiProfile(
            isTvDevice = false,
            windowWidthDp = 390,
            windowHeightDp = 844,
        )
        assertEquals(ArkFormFactor.PHONE, portrait.formFactor)
        assertEquals(ArkWindowSize.COMPACT, portrait.windowSize)
        assertEquals(ArkInputMode.TOUCH, portrait.inputMode)
        assertFalse(portrait.isTv)
        assertFalse(portrait.isLandscape)
        assertTrue(portrait.isCompact)
        assertTrue(portrait.useBottomSheetForPanels)
        assertTrue(portrait.useTouchRipple)
        assertFalse(portrait.useFocusZoom)
        assertFalse(portrait.usePivotScroll)

        val landscape = resolveArkUiProfile(
            isTvDevice = false,
            windowWidthDp = 844,
            windowHeightDp = 390,
        )
        assertEquals(ArkFormFactor.PHONE, landscape.formFactor)
        assertEquals(ArkWindowSize.EXPANDED, landscape.windowSize)
        assertEquals(ArkInputMode.TOUCH, landscape.inputMode)
        assertTrue(landscape.isLandscape)
        assertFalse(landscape.useBottomSheetForPanels)
    }

    @Test
    fun tabletAndDesktopWindowsResolveCorrectly() {
        val tablet = resolveArkUiProfile(
            isTvDevice = false,
            windowWidthDp = 800,
            windowHeightDp = 1280,
        )
        assertEquals(ArkFormFactor.TABLET, tablet.formFactor)
        assertEquals(ArkWindowSize.MEDIUM, tablet.windowSize)
        assertEquals(ArkInputMode.TOUCH, tablet.inputMode)
        assertFalse(tablet.useBottomSheetForPanels)

        val desktopWide = resolveArkUiProfile(
            isTvDevice = false,
            isDesktopDevice = true,
            windowWidthDp = 1440,
            windowHeightDp = 900,
        )
        assertEquals(ArkFormFactor.DESKTOP, desktopWide.formFactor)
        assertEquals(ArkWindowSize.EXPANDED, desktopWide.windowSize)
        assertEquals(ArkInputMode.POINTER_KEYBOARD, desktopWide.inputMode)
        assertTrue(desktopWide.useHoverEffects)
        assertFalse(desktopWide.useFocusZoom)
        assertFalse(desktopWide.useBottomSheetForPanels)

        val desktopNarrow = resolveArkUiProfile(
            isTvDevice = false,
            isDesktopDevice = true,
            windowWidthDp = 500,
            windowHeightDp = 700,
        )
        assertEquals(ArkFormFactor.DESKTOP, desktopNarrow.formFactor)
        assertEquals(ArkWindowSize.COMPACT, desktopNarrow.windowSize)
        assertTrue(desktopNarrow.useBottomSheetForPanels)
    }

    @Test
    fun debugOverridesTakePrecedenceWhenPassed() {
        val forced = resolveArkUiProfile(
            isTvDevice = false,
            windowWidthDp = 412,
            windowHeightDp = 915,
            forcedFormFactor = ArkFormFactor.PHONE,
            forcedInputMode = ArkInputMode.TOUCH,
        )
        assertEquals(ArkFormFactor.PHONE, forced.formFactor)
        assertEquals(ArkWindowSize.COMPACT, forced.windowSize)
        assertEquals(ArkInputMode.TOUCH, forced.inputMode)
        assertTrue(forced.useBottomSheetForPanels)
    }
}
