package app.cineark.tv.core.ui.adaptive

import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.theme.ArkCardMetrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArkDimensTest {

    @Test
    fun tvDefaultDimensMatchArkCardMetricsVerbatim() {
        assertEquals(ArkCardMetrics.PageMarginHorizontal, TvDefaultArkDimens.pageMarginHorizontal)
        assertEquals(ArkCardMetrics.PortraitWidth, TvDefaultArkDimens.portraitCardWidth)
        assertEquals(ArkCardMetrics.LandscapeWidth, TvDefaultArkDimens.landscapeCardWidth)
        assertEquals(ArkCardMetrics.HeroThumbWidth, TvDefaultArkDimens.heroThumbWidth)
        assertEquals(ArkCardMetrics.PortraitSpacing, TvDefaultArkDimens.portraitSpacing)
        assertEquals(ArkCardMetrics.LandscapeSpacing, TvDefaultArkDimens.landscapeSpacing)
        assertEquals(ArkCardMetrics.HeroThumbSpacing, TvDefaultArkDimens.heroThumbSpacing)
        assertEquals(ArkCardMetrics.RowTopPadding, TvDefaultArkDimens.rowTopPadding)
        assertEquals(ArkCardMetrics.RowBottomPadding, TvDefaultArkDimens.rowBottomPadding)
        assertEquals(ArkCardMetrics.CastAvatarSize, TvDefaultArkDimens.castAvatarSize)
        assertEquals(ArkCardMetrics.CastSpacing, TvDefaultArkDimens.castSpacing)
        assertEquals(ArkCardMetrics.EpisodeSpacing, TvDefaultArkDimens.episodeSpacing)
        assertEquals(ArkCardMetrics.CardCornerRadius, TvDefaultArkDimens.cardCornerRadius)
        assertEquals(ArkCardMetrics.CompactCornerRadius, TvDefaultArkDimens.compactCornerRadius)
        assertEquals(ArkCardMetrics.DockCornerRadius, TvDefaultArkDimens.dockCornerRadius)
        assertEquals(ArkCardMetrics.DockItemCornerRadius, TvDefaultArkDimens.dockItemCornerRadius)
        assertEquals(ArkCardMetrics.DefaultCardScale, TvDefaultArkDimens.defaultCardScale, 0.0001f)
        assertEquals(ArkCardMetrics.WideCardScale, TvDefaultArkDimens.wideCardScale, 0.0001f)
        assertEquals(ArkCardMetrics.CircleCardScale, TvDefaultArkDimens.circleCardScale, 0.0001f)
    }

    @Test
    fun phoneCompactDimensFitThreeColumnsOn360dpPhone() {
        assertEquals(1.0f, PhoneCompactArkDimens.defaultCardScale, 0.0001f)
        assertEquals(1.0f, PhoneCompactArkDimens.wideCardScale, 0.0001f)
        assertEquals(1.0f, PhoneCompactArkDimens.circleCardScale, 0.0001f)
        assertTrue(PhoneCompactArkDimens.pageMarginHorizontal < TvDefaultArkDimens.pageMarginHorizontal)
        assertTrue(PhoneCompactArkDimens.portraitSpacing < TvDefaultArkDimens.portraitSpacing)

        val availableWidth = 360.dp - PhoneCompactArkDimens.pageMarginHorizontal * 2
        val spacing = PhoneCompactArkDimens.portraitSpacing
        val maxColumns = ((availableWidth + spacing) / (PhoneCompactArkDimens.libraryMinCellWidth + spacing)).toInt()
        assertTrue("Expected >= 3 columns on 360dp phone with spacing, got $maxColumns", maxColumns >= 3)
    }

    @Test
    fun desktopDimensUseSubtleHoverScale() {
        assertTrue(DesktopArkDimens.defaultCardScale > 1.0f)
        assertTrue(DesktopArkDimens.defaultCardScale < TvDefaultArkDimens.defaultCardScale)
        assertTrue(DesktopArkDimens.pageMarginHorizontal < TvDefaultArkDimens.pageMarginHorizontal)
    }

    @Test
    fun resolveArkDimensSelectsExpectedPresetPerProfile() {
        val tv = resolveArkUiProfile(isTvDevice = true, windowWidthDp = 960, windowHeightDp = 540)
        assertEquals(TvDefaultArkDimens, resolveArkDimens(tv))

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
