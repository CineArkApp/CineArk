package app.cineark.tv.core.ui.adaptive

import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.theme.ArkCardMetrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TvArkDimensTest {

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
    fun tvUsesDefaultDimensions() {
        val tv = resolveArkUiProfile(isTvDevice = true, windowWidthDp = 960, windowHeightDp = 540)
        assertEquals(TvDefaultArkDimens, resolveArkDimens(tv))
    }
}
