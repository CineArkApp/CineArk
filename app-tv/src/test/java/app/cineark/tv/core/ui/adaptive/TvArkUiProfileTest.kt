package app.cineark.tv.core.ui.adaptive

import app.cineark.tv.core.ui.theme.computeTvNormalizedDensity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TvArkUiProfileTest {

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
    fun tvModuleRejectsNonTvProfiles() {
        assertThrows(IllegalArgumentException::class.java) {
            resolveArkUiProfile(isTvDevice = false, windowWidthDp = 390, windowHeightDp = 844)
        }
        assertThrows(IllegalArgumentException::class.java) {
            resolveArkUiProfile(isTvDevice = true, isDesktopDevice = true, windowWidthDp = 1440, windowHeightDp = 900)
        }
    }

    @Test
    fun effectiveDensityNormalizesOnTv() {
        val tvDensity = resolveEffectiveDensity(
            formFactor = ArkFormFactor.TV,
            widthPx = 1920,
            heightPx = 1080,
            systemDensity = 1.5f,
            tvNormalizer = ::computeTvNormalizedDensity,
        )
        assertEquals(2.0f, tvDensity, 0.001f)
    }

    @Test
    fun inputModeTransitionsRespectTvFormFactor() {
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
    }
}
