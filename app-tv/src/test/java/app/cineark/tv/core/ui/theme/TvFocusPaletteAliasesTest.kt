package app.cineark.tv.core.ui.theme

import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TvFocusPaletteAliasesTest {
    @Test
    fun tvFocusAliasesStayBoundToCineArkTheme() {
        assertEquals(CineArkPrimary, TvFocusAccent)
        assertEquals(CineArkPrimary, TvFocusRing)
        assertEquals(CineArkPrimary, TvSelectedBg)
        assertEquals(CineArkPrimary, CardFocusRing)
        assertEquals(CineArkBg, CardFocusGap)
    }

    @Test
    fun tvUnifiedWarmObsidianFocusLanguageInvariantsHold() {
        assertEquals(CineArkFocusSurfaceStrong, ArkFocusBg)
        assertEquals(CineArkFocusText, ArkFocusText)
        assertEquals(CineArkGoldLight, ArkFocusBorder)
        assertEquals(CineArkTextOnFocus, ArkTextOnGold)
        assertTrue(
            "Focus surface must stay dark-elevated (non-glaring), luminance=${CineArkFocusSurface.luminance()}",
            CineArkFocusSurface.luminance() < 0.12f,
        )
        assertTrue(
            "Strong focus surface must stay dark-elevated (non-glaring), luminance=${CineArkFocusSurfaceStrong.luminance()}",
            CineArkFocusSurfaceStrong.luminance() < 0.12f,
        )
        assertTrue(
            "Idle glass border must remain subtle to avoid competing with focus ring",
            CineArkGlassBorder.alpha <= 0.10f,
        )
        assertEquals(CineArkFocusSurface.copy(alpha = 0.98f), CineArkPalette.SidePanelFocus.GradientStart)
        assertEquals(CineArkFocusSurfaceEnd.copy(alpha = 0.96f), CineArkPalette.SidePanelFocus.GradientEnd)
        assertEquals(CineArkFocusSubText, CineArkPalette.SidePanelFocus.SubtitleText)
    }

    @Test
    fun formInputAndGlassDividerTokensStayWarmObsidianAndSubtle() {
        assertTrue(
            "Input focus fill must stay dark-elevated warm obsidian, luminance=${CinemaInputFieldFocusedBg.luminance()}",
            CinemaInputFieldFocusedBg.luminance() < 0.12f,
        )
        assertTrue(
            "Input focus fill must stay warm obsidian (red >= blue), got $CinemaInputFieldFocusedBg",
            CinemaInputFieldFocusedBg.red >= CinemaInputFieldFocusedBg.blue,
        )
        assertTrue(
            "Glass divider must stay subtle (<= 0.08 alpha), got ${CineArkGlassDivider.alpha}",
            CineArkGlassDivider.alpha <= 0.08f,
        )
    }
}
