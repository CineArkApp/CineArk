package app.cineark.tv.core.ui.adaptive

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArkDimensTest {

    @Test
    fun phoneCompactDimensFitThreeColumnsOn360dpPhone() {
        assertEquals(1.0f, PhoneCompactArkDimens.defaultCardScale, 0.0001f)
        assertEquals(1.0f, PhoneCompactArkDimens.wideCardScale, 0.0001f)
        assertEquals(1.0f, PhoneCompactArkDimens.circleCardScale, 0.0001f)

        val availableWidth = 360.dp - PhoneCompactArkDimens.pageMarginHorizontal * 2
        val spacing = PhoneCompactArkDimens.portraitSpacing
        val maxColumns = ((availableWidth + spacing) / (PhoneCompactArkDimens.libraryMinCellWidth + spacing)).toInt()
        assertTrue("Expected >= 3 columns on 360dp phone with spacing, got $maxColumns", maxColumns >= 3)
    }

    @Test
    fun desktopDimensUseSubtleHoverScale() {
        assertTrue(DesktopArkDimens.defaultCardScale > 1.0f)
    }

    @Test
    fun resolveArkDimensSelectsExpectedPresetPerProfile() {

        val phoneCompact = resolveArkUiProfile(isTvDevice = false, windowWidthDp = 390, windowHeightDp = 844)
        assertEquals(PhoneCompactArkDimens, resolveArkDimens(phoneCompact))

        val phoneLandscape = resolveArkUiProfile(isTvDevice = false, windowWidthDp = 844, windowHeightDp = 390)
        assertEquals(TabletMediumArkDimens, resolveArkDimens(phoneLandscape))

        val tablet = resolveArkUiProfile(isTvDevice = false, windowWidthDp = 800, windowHeightDp = 1280)
        assertEquals(TabletMediumArkDimens, resolveArkDimens(tablet))

        val desktopWide = resolveArkUiProfile(isTvDevice = false, isDesktopDevice = true, windowWidthDp = 1440, windowHeightDp = 900)
        assertEquals(DesktopArkDimens, resolveArkDimens(desktopWide))

        val desktopCompact = resolveArkUiProfile(isTvDevice = false, isDesktopDevice = true, windowWidthDp = 500, windowHeightDp = 700)
        assertEquals(PhoneCompactArkDimens, resolveArkDimens(desktopCompact))
    }
}
