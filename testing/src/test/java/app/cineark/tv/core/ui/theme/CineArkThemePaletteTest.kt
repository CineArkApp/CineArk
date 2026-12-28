package app.cineark.tv.core.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CineArkThemePaletteTest {

    @Test
    fun tvFocusAliasesStayBoundToCineArkTheme() {
        assertEquals(CineArkPrimary, TvFocusAccent)
        assertEquals(CineArkPrimary, TvFocusRing)
        assertEquals(CineArkPrimary, TvSelectedBg)
        assertEquals(CineArkPrimary, CardFocusRing)
        assertEquals(CineArkPrimary, ArkAccentGold)
        assertEquals(CineArkPrimary, ArkAccentPrimary)

        assertEquals(CineArkBg, ArkBgDeep)
        assertEquals(CineArkBg, CardFocusGap)
        assertEquals(CineArkOnDark, ArkTextPrimary)
        assertEquals(CineArkOnDark, ArkFocusBg)
        assertEquals(CineArkOnDark, FocusFillBg)
        assertEquals(CineArkTextMuted, ArkTextSecondary)
        assertEquals(CineArkTextOnFocus, ArkFocusText)
        assertEquals(CineArkTextOnFocus, FocusFillText)
        assertEquals(CineArkSurface, CardIdleBg)
        assertEquals(CineArkSurface, PanelBg)
    }

    @Test
    fun domainPalettesAreOpaqueAndBrandAligned() {
        val ratingColors = listOf(
            CineArkPalette.Ratings.DoubanBg,
            CineArkPalette.Ratings.DoubanFg,
            CineArkPalette.Ratings.ImdbBg,
            CineArkPalette.Ratings.ImdbFg,
            CineArkPalette.Ratings.TmdbBg,
            CineArkPalette.Ratings.TmdbFg,
            CineArkPalette.Ratings.RottenTomatoesBg,
            CineArkPalette.Ratings.RottenTomatoesFg,
            CineArkPalette.Ratings.BangumiBg,
            CineArkPalette.Ratings.BangumiFg,
            CineArkPalette.Ratings.CriticBg,
            CineArkPalette.Ratings.CriticFg,
            CineArkPalette.Ratings.ServerBg,
            CineArkPalette.Ratings.ServerFg,
        )
        assertTrue(ratingColors.all { it.alpha > 0.9f })

        val categoryColors = listOf(
            CineArkPalette.SettingsCategories.DisplayVisual,
            CineArkPalette.SettingsCategories.PlaybackDecode,
            CineArkPalette.SettingsCategories.ControlsSkip,
            CineArkPalette.SettingsCategories.Danmaku,
            CineArkPalette.SettingsCategories.LibraryServices,
            CineArkPalette.SettingsCategories.DataAbout,
        )
        assertTrue(categoryColors.all { it.alpha > 0.9f })
        assertEquals(CineArkPrimary, CineArkPalette.SettingsCategories.DisplayVisual)

        val placeholders = listOf(
            CineArkPalette.MediaPlaceholders.Movie,
            CineArkPalette.MediaPlaceholders.Series,
            CineArkPalette.MediaPlaceholders.Episode,
            CineArkPalette.MediaPlaceholders.Season,
            CineArkPalette.MediaPlaceholders.Music,
            CineArkPalette.MediaPlaceholders.Other,
        )
        assertTrue(placeholders.all { it.alpha > 0.9f })
    }
}
