package app.cineark.tv.core.ui.theme

import org.junit.Assert.assertEquals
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
}
