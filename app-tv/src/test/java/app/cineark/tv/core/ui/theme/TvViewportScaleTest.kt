package app.cineark.tv.core.ui.theme

import androidx.compose.animation.core.SpringSpec
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.adaptive.ArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveArkDimens
import app.cineark.tv.core.ui.adaptive.resolveEpisodeGridColumns
import app.cineark.tv.core.ui.adaptive.resolveLibraryGridColumns
import app.cineark.tv.feature.details.resolveTvDetailsHeroMinHeight
import app.cineark.tv.feature.player.BENTO_TV_PANEL_END_PADDING_DP
import app.cineark.tv.feature.player.BENTO_TV_PANEL_WIDTH_DP
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TvViewportScaleTest {

    @Test
    fun systemDpiDoesNotChangeCardSizesGridFocusMarginsOrHeroPlacement() {
        val screens = listOf(640 to 360, 1280 to 720, 1920 to 1080, 3840 to 2160, 7680 to 4320)
        for ((w, h) in screens) {
            for (dpi in listOf(160, 213, 240, 320, 480, 640)) {
                val system = Density(dpi / 160f)
                val raw = ArkUiProfile(windowWidthDp = (w / system.density).toInt(), windowHeightDp = (h / system.density).toInt())
                val (density, profile) = resolveTvViewport(w, h, system, raw)
                val dims = resolveArkDimens(profile)
                val label = "${w}x$h @ $dpi"
                assertEquals(label, 960, profile.windowWidthDp)
                assertEquals(label, 540, profile.windowHeightDp)
                assertEquals(label, 5, resolveLibraryGridColumns(profile))
                assertEquals(label, 10, resolveEpisodeGridColumns(profile))
                with(density) {
                    assertEquals(label, w * 138f / 960, dims.portraitCardWidth.toPx(), 0.01f)
                    assertEquals(label, w * 222f / 960, dims.landscapeCardWidth.toPx(), 0.01f)
                    val gridWidth = (w - 2 * dims.pageMarginHorizontal.toPx() - 4 * dims.portraitSpacing.toPx()) / 5
                    assertEquals(label, w * 148f / 960, gridWidth, 0.01f)
                    assertTrue(label, gridWidth * (dims.defaultCardScale - 1) < dims.portraitSpacing.toPx())
                    val movieHero = resolveTvDetailsHeroMinHeight(profile.windowHeightDp.dp, splitBucketsToSecondRow = false, hasEpisodes = false)
                    assertEquals(label, h * 446f / 540, movieHero.toPx(), 0.01f)
                    val seriesHero = resolveTvDetailsHeroMinHeight(profile.windowHeightDp.dp, splitBucketsToSecondRow = false, hasEpisodes = true)
                    assertEquals(label, h * 440f / 540, seriesHero.toPx(), 0.01f)
                    val splitHero = resolveTvDetailsHeroMinHeight(profile.windowHeightDp.dp, splitBucketsToSecondRow = true, hasEpisodes = true)
                    assertEquals(label, h * 392f / 540, splitHero.toPx(), 0.01f)
                    val panelWidth = (BENTO_TV_PANEL_WIDTH_DP + BENTO_TV_PANEL_END_PADDING_DP).dp.toPx()
                    assertEquals(label, w * 382f / 960, panelWidth, 0.01f)
                }
            }
        }
    }

    @Test
    fun extraSpaceAndFontScaleAreIndependentOfSystemDensity() {
        for (dpi in listOf(160, 240, 320, 480)) {
            val tall = resolveTvViewport(1920, 1200, Density(dpi / 160f, 1.4f))
            assertEquals(960, tall.profile.windowWidthDp)
            assertEquals(600, tall.profile.windowHeightDp)
            assertEquals(1.15f, tall.density.fontScale, 0.001f)
            val wide = resolveTvViewport(2560, 1080, Density(dpi / 160f, 0.75f))
            assertEquals(1280, wide.profile.windowWidthDp)
            assertEquals(540, wide.profile.windowHeightDp)
            assertEquals(0.90f, wide.density.fontScale, 0.001f)
        }
    }

    @Test
    fun `1080p screen reporting 1_5x normalizes to 2_0x`() {
        assertEquals(2.0f, computeTvNormalizedDensity(1920, 1080, 1.5f), 0.001f)
    }

    @Test
    fun `1080p screen reporting 2_0x stays 2_0x`() {
        assertEquals(2.0f, computeTvNormalizedDensity(1920, 1080, 2.0f), 0.001f)
    }

    @Test
    fun `4k screen reporting 3_0x normalizes to 4_0x`() {
        assertEquals(4.0f, computeTvNormalizedDensity(3840, 2160, 3.0f), 0.001f)
    }

    @Test
    fun `720p landscape normalizes proportionally`() {
        assertEquals(1.3333f, computeTvNormalizedDensity(1280, 720, 1.0f), 0.001f)
    }

    @Test
    fun `16_10 landscape clamps by limiting dimension`() {
        assertEquals(2.0f, computeTvNormalizedDensity(1920, 1200, 1.5f), 0.001f)
    }

    @Test
    fun `portrait window keeps fallback density`() {
        assertEquals(2.75f, computeTvNormalizedDensity(1080, 1920, 2.75f), 0.001f)
    }

    @Test
    fun `invalid or narrow dimensions keep fallback density`() {
        assertEquals(1.5f, computeTvNormalizedDensity(0, 0, 1.5f), 0.001f)
        assertEquals(1.5f, computeTvNormalizedDensity(400, 300, 1.5f), 0.001f)
    }

    @Test
    fun `pivot scroll animation spec must be spring not tween`() {
        assertTrue(
            "Compose 1.7 UpdatableAnimationState 传入单帧 delta，必须使用 SpringSpec",
            ArkPivotScrollAnimationSpec is SpringSpec<Float>,
        )
    }
}
