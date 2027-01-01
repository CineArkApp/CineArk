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

    @Test
    fun responsiveDimensAndTypographyScaleSmoothlyAcrossPhoneAndTabletSizes() {
        val narrowPhone = resolveArkUiProfile(windowWidthDp = 360, windowHeightDp = 792)
        val stdPhone = resolveArkUiProfile(windowWidthDp = 412, windowHeightDp = 915)
        val tablet = resolveArkUiProfile(windowWidthDp = 800, windowHeightDp = 1280)

        val d360 = resolveResponsiveArkDimens(narrowPhone)
        val d412 = resolveResponsiveArkDimens(stdPhone)
        val d800 = resolveResponsiveArkDimens(tablet)
        assertTrue(d360.portraitCardWidth < d412.portraitCardWidth)
        assertTrue(d360.landscapeCardWidth < d412.landscapeCardWidth)
        assertTrue(d412.landscapeCardWidth < d800.landscapeCardWidth)

        // 360dp 手机 Hero 高度自适应（不超过 360dp），不再硬编码 448dp 占大半屏
        val hero360 = resolveAdaptiveHeroHeight(narrowPhone)
        val hero915 = resolveAdaptiveHeroHeight(stdPhone)
        assertTrue("360x792 Hero 应在 320..360dp 之间，实际=$hero360", hero360 in 320.dp..360.dp)
        assertTrue(hero915 > hero360)

        // 手机字号阶梯收紧 TV 巨型标题并抬升小号标签下限，防止大的大、小的小
        val t360 = app.cineark.tv.core.ui.theme.resolveArkTypography(narrowPhone)
        val t800 = app.cineark.tv.core.ui.theme.resolveArkTypography(tablet)
        assertTrue("手机 headlineLarge 应 <= 23sp，实际=${t360.headlineLarge.fontSize}", t360.headlineLarge.fontSize.value <= 23f)
        assertTrue("手机 labelSmall 下限应 >= 12sp，实际=${t360.labelSmall.fontSize}", t360.labelSmall.fontSize.value >= 12f)
        assertTrue(t800.headlineLarge.fontSize.value > t360.headlineLarge.fontSize.value)
    }
}
