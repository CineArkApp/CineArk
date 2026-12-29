package app.cineark.tv.core.ui.adaptive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TvArkLayoutPoliciesTest {

    private val tvProfile = resolveArkUiProfile(
        isTvDevice = true,
        windowWidthDp = 960,
        windowHeightDp = 540,
    )

    @Test
    fun tvLayoutAndNavigation() {
        assertEquals(ArkDashboardNavChrome.TOP_DOCK, resolveDashboardNavChrome(tvProfile))
        assertEquals(ArkSettingsLayoutMode.THREE_PANE, resolveSettingsLayoutMode(tvProfile))
        assertEquals(5, resolveLibraryGridColumns(tvProfile))
        assertEquals(4, resolveLibraryDirectoryColumns(tvProfile))
        assertNull(resolveWhoIsWatchingColumns(tvProfile))
        assertTrue(resolveShouldAutoPlayHeroTrailer(tvProfile))
        assertTrue(resolveShouldShowQrLogin(tvProfile))
        assertTrue(resolveShouldShowTvHints(tvProfile))
        assertTrue(resolveShouldShowDisplayRefreshRate(tvProfile))
        assertTrue(resolveShouldShowTvFocusSettings(tvProfile))
        assertTrue(resolveShouldShowDpadSeekSettings(tvProfile))
        assertTrue(resolveShouldShowIecPassthrough(tvProfile))
        assertEquals(10, resolveEpisodeGridColumns(tvProfile))
        assertEquals(HeroThumbClickAction.OPEN_DETAILS, resolveHeroThumbClickAction(tvProfile, tappedIndex = 2, activeIndex = 0))
        assertEquals(HeroThumbClickAction.OPEN_DETAILS, resolveHeroThumbClickAction(tvProfile, tappedIndex = 0, activeIndex = 0))
        assertTrue(resolveShouldShowHeroThumbStrip(tvProfile))
        assertFalse(resolveShouldShowPageBackButton(tvProfile))
    }

    @Test
    fun settingsBackActionHandlesThreePaneStack() {
        assertEquals(
            SettingsBackAction.CLOSE_SUB_PAGE,
            resolveSettingsBackAction(
                mode = ArkSettingsLayoutMode.THREE_PANE,
                hasSubPage = true,
                compactDetailOpen = false,
                middlePaneFocused = true,
            ),
        )
        assertEquals(
            SettingsBackAction.FOCUS_RAIL,
            resolveSettingsBackAction(
                mode = ArkSettingsLayoutMode.THREE_PANE,
                hasSubPage = false,
                compactDetailOpen = false,
                middlePaneFocused = true,
            ),
        )
        assertEquals(
            SettingsBackAction.EXIT_SCREEN,
            resolveSettingsBackAction(
                mode = ArkSettingsLayoutMode.THREE_PANE,
                hasSubPage = false,
                compactDetailOpen = false,
                middlePaneFocused = false,
            ),
        )
    }
}
