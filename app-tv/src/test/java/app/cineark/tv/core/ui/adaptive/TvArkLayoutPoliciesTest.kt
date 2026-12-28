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
    private val phonePortrait = resolveArkUiProfile(
        isTvDevice = false,
        windowWidthDp = 390,
        windowHeightDp = 844,
    )
    private val phoneLandscape = resolveArkUiProfile(
        isTvDevice = false,
        windowWidthDp = 844,
        windowHeightDp = 390,
    )
    private val tabletPortrait = resolveArkUiProfile(
        isTvDevice = false,
        windowWidthDp = 800,
        windowHeightDp = 1280,
    )
    private val tabletLandscape = resolveArkUiProfile(
        isTvDevice = false,
        windowWidthDp = 1280,
        windowHeightDp = 800,
    )
    private val desktopWide = resolveArkUiProfile(
        isTvDevice = false,
        isDesktopDevice = true,
        windowWidthDp = 1440,
        windowHeightDp = 900,
    )
    private val desktopNarrow = resolveArkUiProfile(
        isTvDevice = false,
        isDesktopDevice = true,
        windowWidthDp = 500,
        windowHeightDp = 700,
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
    fun deviceCapabilities() {
        // QR login
        assertTrue(resolveShouldShowQrLogin(tvProfile))
        assertTrue(resolveShouldShowQrLogin(desktopWide))
        assertFalse(resolveShouldShowQrLogin(desktopNarrow))
        assertFalse(resolveShouldShowQrLogin(phonePortrait))
        assertFalse(resolveShouldShowQrLogin(tabletPortrait))
        assertFalse(resolveShouldShowQrLogin(tabletLandscape))

        // TV hints
        assertTrue(resolveShouldShowTvHints(tvProfile))
        assertFalse(resolveShouldShowTvHints(phonePortrait))
        assertFalse(resolveShouldShowTvHints(desktopWide))

        // Display refresh rate matching (TV only)
        assertTrue(resolveShouldShowDisplayRefreshRate(tvProfile))
        assertFalse(resolveShouldShowDisplayRefreshRate(phonePortrait))
        assertFalse(resolveShouldShowDisplayRefreshRate(phoneLandscape))
        assertFalse(resolveShouldShowDisplayRefreshRate(tabletPortrait))
        assertFalse(resolveShouldShowDisplayRefreshRate(tabletLandscape))
        assertFalse(resolveShouldShowDisplayRefreshRate(desktopWide))
        assertFalse(resolveShouldShowDisplayRefreshRate(desktopNarrow))

        // TV focus, D-Pad seek & IEC passthrough settings (TV only)
        listOf(
            phonePortrait,
            phoneLandscape,
            tabletPortrait,
            tabletLandscape,
            desktopWide,
            desktopNarrow,
        ).forEach { nonTv ->
            assertFalse(resolveShouldShowTvFocusSettings(nonTv))
            assertFalse(resolveShouldShowDpadSeekSettings(nonTv))
            assertFalse(resolveShouldShowIecPassthrough(nonTv))
        }
        assertTrue(resolveShouldShowTvFocusSettings(tvProfile))
        assertTrue(resolveShouldShowDpadSeekSettings(tvProfile))
        assertTrue(resolveShouldShowIecPassthrough(tvProfile))
    }

}
