package app.cineark.tv.core.ui.adaptive

import app.cineark.tv.core.ui.theme.computeTvNormalizedDensity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArkUiProfileTest {

    @Test
    fun tv1080pAnd4kResolveToExpandedDpadProfile() {
        val tv1080 = resolveArkUiProfile(
            isTvDevice = true,
            windowWidthDp = 960,
            windowHeightDp = 540,
        )
        assertEquals(ArkFormFactor.TV, tv1080.formFactor)
        assertEquals(ArkWindowSize.EXPANDED, tv1080.windowSize)
        assertEquals(ArkInputMode.DPAD, tv1080.inputMode)
        assertTrue(tv1080.isTv)
        assertTrue(tv1080.isLandscape)
        assertTrue(tv1080.useFocusZoom)
        assertTrue(tv1080.usePivotScroll)
        assertTrue(tv1080.useDeferredTextInput)
        assertFalse(tv1080.useBottomSheetForPanels)
        assertFalse(tv1080.useTouchRipple)
        assertFalse(tv1080.useHoverEffects)

        val tv4k = resolveArkUiProfile(
            isTvDevice = true,
            windowWidthDp = 1280,
            windowHeightDp = 720,
        )
        assertEquals(ArkFormFactor.TV, tv4k.formFactor)
        assertEquals(ArkWindowSize.EXPANDED, tv4k.windowSize)
        assertEquals(ArkInputMode.DPAD, tv4k.inputMode)
    }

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
        assertFalse(portrait.useDeferredTextInput)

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
        assertFalse(desktopWide.useDeferredTextInput)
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
    fun effectiveDensityNormalizesOnlyOnTv() {
        val tvDensity = resolveEffectiveDensity(
            formFactor = ArkFormFactor.TV,
            widthPx = 1920,
            heightPx = 1080,
            systemDensity = 1.5f,
            tvNormalizer = ::computeTvNormalizedDensity,
        )
        assertEquals(2.0f, tvDensity, 0.001f)

        val phoneLandscapeDensity = resolveEffectiveDensity(
            formFactor = ArkFormFactor.PHONE,
            widthPx = 2400,
            heightPx = 1080,
            systemDensity = 2.75f,
            tvNormalizer = ::computeTvNormalizedDensity,
        )
        assertEquals(2.75f, phoneLandscapeDensity, 0.001f)

        val desktopDensity = resolveEffectiveDensity(
            formFactor = ArkFormFactor.DESKTOP,
            widthPx = 1920,
            heightPx = 1080,
            systemDensity = 1.25f,
            tvNormalizer = ::computeTvNormalizedDensity,
        )
        assertEquals(1.25f, desktopDensity, 0.001f)
    }

    @Test
    fun inputModeTransitionsRespectFormFactor() {
        // TV: DPAD stays DPAD on keyboard/dpad keys, switches on touch/mouse
        assertEquals(
            ArkInputMode.DPAD,
            resolveInputModeTransition(ArkFormFactor.TV, ArkInputMode.DPAD, ArkRawInputEvent.KEYBOARD_KEY),
        )
        assertEquals(
            ArkInputMode.POINTER_KEYBOARD,
            resolveInputModeTransition(ArkFormFactor.TV, ArkInputMode.DPAD, ArkRawInputEvent.MOUSE_POINTER),
        )
        assertEquals(
            ArkInputMode.TOUCH,
            resolveInputModeTransition(ArkFormFactor.TV, ArkInputMode.DPAD, ArkRawInputEvent.TOUCH),
        )

        // Phone: switches seamlessly across touch, Bluetooth keyboard, and D-pad controller
        assertEquals(
            ArkInputMode.POINTER_KEYBOARD,
            resolveInputModeTransition(ArkFormFactor.PHONE, ArkInputMode.TOUCH, ArkRawInputEvent.KEYBOARD_KEY),
        )
        assertEquals(
            ArkInputMode.DPAD,
            resolveInputModeTransition(ArkFormFactor.PHONE, ArkInputMode.TOUCH, ArkRawInputEvent.DPAD_KEY),
        )
        assertEquals(
            ArkInputMode.TOUCH,
            resolveInputModeTransition(ArkFormFactor.PHONE, ArkInputMode.POINTER_KEYBOARD, ArkRawInputEvent.TOUCH),
        )

        // Desktop: arrow/enter keys keep POINTER_KEYBOARD mode instead of flipping into TV D-pad zoom
        assertEquals(
            ArkInputMode.POINTER_KEYBOARD,
            resolveInputModeTransition(ArkFormFactor.DESKTOP, ArkInputMode.POINTER_KEYBOARD, ArkRawInputEvent.DPAD_KEY),
        )
        assertEquals(
            ArkInputMode.TOUCH,
            resolveInputModeTransition(ArkFormFactor.DESKTOP, ArkInputMode.POINTER_KEYBOARD, ArkRawInputEvent.TOUCH),
        )
    }

    @Test
    fun debugOverridesTakePrecedenceWhenPassed() {
        val forced = resolveArkUiProfile(
            isTvDevice = true,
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
