package app.cineark.tv.core.ui.adaptive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArkLayoutPoliciesTest {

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
    fun dashboardNavChromeSwitchesToBottomBarOnPhoneAndCompactNonTv() {
        assertEquals(ArkDashboardNavChrome.TOP_DOCK, resolveDashboardNavChrome(tvProfile))
        assertEquals(ArkDashboardNavChrome.COMPACT_TOP_AND_BOTTOM, resolveDashboardNavChrome(phonePortrait))
        assertEquals(ArkDashboardNavChrome.COMPACT_TOP_AND_BOTTOM, resolveDashboardNavChrome(phoneLandscape))
        assertEquals(ArkDashboardNavChrome.COMPACT_TOP_AND_BOTTOM, resolveDashboardNavChrome(tabletPortrait))
        assertEquals(ArkDashboardNavChrome.COMPACT_TOP_AND_BOTTOM, resolveDashboardNavChrome(tabletLandscape))
        assertEquals(ArkDashboardNavChrome.TOP_DOCK, resolveDashboardNavChrome(desktopWide))
        assertEquals(ArkDashboardNavChrome.COMPACT_TOP_AND_BOTTOM, resolveDashboardNavChrome(desktopNarrow))
    }

    @Test
    fun settingsLayoutModeAdaptsAcrossThreeTwoAndSinglePane() {
        assertEquals(ArkSettingsLayoutMode.THREE_PANE, resolveSettingsLayoutMode(tvProfile))
        assertEquals(ArkSettingsLayoutMode.SINGLE_PANE_DRILLDOWN, resolveSettingsLayoutMode(phonePortrait))
        assertEquals(ArkSettingsLayoutMode.SINGLE_PANE_DRILLDOWN, resolveSettingsLayoutMode(phoneLandscape))
        assertEquals(ArkSettingsLayoutMode.TWO_PANE, resolveSettingsLayoutMode(tabletPortrait))
        assertEquals(ArkSettingsLayoutMode.TWO_PANE, resolveSettingsLayoutMode(tabletLandscape))
        assertEquals(ArkSettingsLayoutMode.THREE_PANE, resolveSettingsLayoutMode(desktopWide))
        assertEquals(ArkSettingsLayoutMode.SINGLE_PANE_DRILLDOWN, resolveSettingsLayoutMode(desktopNarrow))
    }

    @Test
    fun settingsBackActionHandlesDrilldownAndMultiPaneStacks() {
        // Single pane drilldown
        assertEquals(
            SettingsBackAction.CLOSE_SUB_PAGE,
            resolveSettingsBackAction(
                mode = ArkSettingsLayoutMode.SINGLE_PANE_DRILLDOWN,
                hasSubPage = true,
                compactDetailOpen = true,
                middlePaneFocused = true,
            ),
        )
        assertEquals(
            SettingsBackAction.BACK_TO_CATEGORY_LIST,
            resolveSettingsBackAction(
                mode = ArkSettingsLayoutMode.SINGLE_PANE_DRILLDOWN,
                hasSubPage = false,
                compactDetailOpen = true,
                middlePaneFocused = false,
            ),
        )
        assertEquals(
            SettingsBackAction.EXIT_SCREEN,
            resolveSettingsBackAction(
                mode = ArkSettingsLayoutMode.SINGLE_PANE_DRILLDOWN,
                hasSubPage = false,
                compactDetailOpen = false,
                middlePaneFocused = false,
            ),
        )

        // Multi pane (THREE_PANE / TWO_PANE)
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
            SettingsBackAction.FOCUS_RAIL,
            resolveSettingsBackAction(
                mode = ArkSettingsLayoutMode.TWO_PANE,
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

    @Test
    fun gridColumnsAndFeatureGatesMatchPlatformExpectations() {
        // Library poster grid
        assertEquals(5, resolveLibraryGridColumns(tvProfile))
        assertEquals(3, resolveLibraryGridColumns(phonePortrait))
        assertEquals(3, resolveLibraryGridColumns(desktopNarrow))
        assertNull(resolveLibraryGridColumns(tabletPortrait))
        assertNull(resolveLibraryGridColumns(phoneLandscape))
        assertNull(resolveLibraryGridColumns(desktopWide))

        // Library directory grid
        assertEquals(4, resolveLibraryDirectoryColumns(tvProfile))
        assertEquals(2, resolveLibraryDirectoryColumns(phonePortrait))
        assertEquals(3, resolveLibraryDirectoryColumns(tabletPortrait))
        assertEquals(4, resolveLibraryDirectoryColumns(desktopWide))

        // Who is watching
        assertEquals(2, resolveWhoIsWatchingColumns(phonePortrait))
        assertNull(resolveWhoIsWatchingColumns(tvProfile))
        assertNull(resolveWhoIsWatchingColumns(desktopWide))

        // Auto trailer
        assertTrue(resolveShouldAutoPlayHeroTrailer(tvProfile))
        assertFalse(resolveShouldAutoPlayHeroTrailer(phonePortrait))
        assertFalse(resolveShouldAutoPlayHeroTrailer(phoneLandscape))
        assertTrue(resolveShouldAutoPlayHeroTrailer(desktopWide))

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

    @Test
    fun episodeGridColumnsAdaptByWindowSizeAndPlatform() {
        assertEquals(10, resolveEpisodeGridColumns(tvProfile))
        assertEquals(5, resolveEpisodeGridColumns(phonePortrait))
        assertEquals(8, resolveEpisodeGridColumns(tabletPortrait))
        assertEquals(10, resolveEpisodeGridColumns(phoneLandscape))
        assertEquals(10, resolveEpisodeGridColumns(desktopWide))
        assertEquals(5, resolveEpisodeGridColumns(desktopNarrow))
    }

    @Test
    fun heroThumbClickActionUsesTwoStepPreviewOnNonTvAndDirectOpenOnTv() {
        assertEquals(HeroThumbClickAction.OPEN_DETAILS, resolveHeroThumbClickAction(tvProfile, tappedIndex = 2, activeIndex = 0))
        assertEquals(HeroThumbClickAction.OPEN_DETAILS, resolveHeroThumbClickAction(tvProfile, tappedIndex = 0, activeIndex = 0))

        assertEquals(HeroThumbClickAction.SELECT_HERO, resolveHeroThumbClickAction(phonePortrait, tappedIndex = 2, activeIndex = 0))
        assertEquals(HeroThumbClickAction.OPEN_DETAILS, resolveHeroThumbClickAction(phonePortrait, tappedIndex = 2, activeIndex = 2))

        assertEquals(HeroThumbClickAction.SELECT_HERO, resolveHeroThumbClickAction(desktopWide, tappedIndex = 1, activeIndex = 0))
        assertEquals(HeroThumbClickAction.OPEN_DETAILS, resolveHeroThumbClickAction(desktopWide, tappedIndex = 1, activeIndex = 1))
    }

    @Test
    fun heroThumbStripHiddenOnPhoneAndCompactNonTv() {
        assertTrue(resolveShouldShowHeroThumbStrip(tvProfile))
        assertFalse(resolveShouldShowHeroThumbStrip(phonePortrait))
        assertFalse(resolveShouldShowHeroThumbStrip(phoneLandscape))
        assertFalse(resolveShouldShowHeroThumbStrip(desktopNarrow))
        assertTrue(resolveShouldShowHeroThumbStrip(tabletPortrait))
        assertTrue(resolveShouldShowHeroThumbStrip(desktopWide))
    }

    @Test
    fun pageBackButtonShownOnlyOnDesktop() {
        assertFalse(resolveShouldShowPageBackButton(tvProfile))
        assertFalse(resolveShouldShowPageBackButton(phonePortrait))
        assertFalse(resolveShouldShowPageBackButton(phoneLandscape))
        assertFalse(resolveShouldShowPageBackButton(tabletPortrait))
        assertTrue(resolveShouldShowPageBackButton(desktopWide))
        assertTrue(resolveShouldShowPageBackButton(desktopNarrow))
    }
}
