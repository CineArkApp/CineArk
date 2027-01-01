package app.cineark.tv.core.ui.adaptive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArkLayoutPoliciesTest {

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
        assertEquals(ArkDashboardNavChrome.COMPACT_TOP_AND_BOTTOM, resolveDashboardNavChrome(phonePortrait))
        assertEquals(ArkDashboardNavChrome.COMPACT_TOP_AND_BOTTOM, resolveDashboardNavChrome(phoneLandscape))
        assertEquals(ArkDashboardNavChrome.COMPACT_TOP_AND_BOTTOM, resolveDashboardNavChrome(tabletPortrait))
        assertEquals(ArkDashboardNavChrome.COMPACT_TOP_AND_BOTTOM, resolveDashboardNavChrome(tabletLandscape))
        assertEquals(ArkDashboardNavChrome.TOP_DOCK, resolveDashboardNavChrome(desktopWide))
        assertEquals(ArkDashboardNavChrome.COMPACT_TOP_AND_BOTTOM, resolveDashboardNavChrome(desktopNarrow))
    }

    @Test
    fun settingsLayoutModeAdaptsAcrossThreeTwoAndSinglePane() {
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
        assertEquals(3, resolveLibraryGridColumns(phonePortrait))
        assertEquals(3, resolveLibraryGridColumns(desktopNarrow))
        assertNull(resolveLibraryGridColumns(tabletPortrait))
        assertNull(resolveLibraryGridColumns(phoneLandscape))
        assertNull(resolveLibraryGridColumns(desktopWide))

        // Library directory grid
        assertEquals(2, resolveLibraryDirectoryColumns(phonePortrait))
        assertEquals(3, resolveLibraryDirectoryColumns(tabletPortrait))
        assertEquals(4, resolveLibraryDirectoryColumns(desktopWide))

        // Who is watching
        assertEquals(1, resolveWhoIsWatchingColumns(phonePortrait))
        assertEquals(2, resolveWhoIsWatchingColumns(phoneLandscape))
        assertNull(resolveWhoIsWatchingColumns(tabletPortrait))
        assertNull(resolveWhoIsWatchingColumns(desktopWide))

        // Auto trailer
        assertFalse(resolveShouldAutoPlayHeroTrailer(phonePortrait))
        assertFalse(resolveShouldAutoPlayHeroTrailer(phoneLandscape))
        assertTrue(resolveShouldAutoPlayHeroTrailer(desktopWide))

    }

    @Test
    fun episodeGridColumnsAdaptByWindowSizeAndPlatform() {
        assertEquals(5, resolveEpisodeGridColumns(phonePortrait))
        assertEquals(8, resolveEpisodeGridColumns(tabletPortrait))
        assertEquals(10, resolveEpisodeGridColumns(phoneLandscape))
        assertEquals(10, resolveEpisodeGridColumns(desktopWide))
        assertEquals(5, resolveEpisodeGridColumns(desktopNarrow))
    }

    @Test
    fun heroThumbClickActionUsesTwoStepPreviewOnNonTv() {

        assertEquals(HeroThumbClickAction.SELECT_HERO, resolveHeroThumbClickAction(phonePortrait, tappedIndex = 2, activeIndex = 0))
        assertEquals(HeroThumbClickAction.OPEN_DETAILS, resolveHeroThumbClickAction(phonePortrait, tappedIndex = 2, activeIndex = 2))

        assertEquals(HeroThumbClickAction.SELECT_HERO, resolveHeroThumbClickAction(desktopWide, tappedIndex = 1, activeIndex = 0))
        assertEquals(HeroThumbClickAction.OPEN_DETAILS, resolveHeroThumbClickAction(desktopWide, tappedIndex = 1, activeIndex = 1))
    }

    @Test
    fun heroThumbStripHiddenOnPhoneAndCompactNonTv() {
        assertFalse(resolveShouldShowHeroThumbStrip(phonePortrait))
        assertFalse(resolveShouldShowHeroThumbStrip(phoneLandscape))
        assertFalse(resolveShouldShowHeroThumbStrip(desktopNarrow))
        assertTrue(resolveShouldShowHeroThumbStrip(tabletPortrait))
        assertTrue(resolveShouldShowHeroThumbStrip(desktopWide))
    }

    @Test
    fun pageBackButtonShownOnlyOnDesktop() {
        assertFalse(resolveShouldShowPageBackButton(phonePortrait))
        assertFalse(resolveShouldShowPageBackButton(phoneLandscape))
        assertFalse(resolveShouldShowPageBackButton(tabletPortrait))
        assertTrue(resolveShouldShowPageBackButton(desktopWide))
        assertTrue(resolveShouldShowPageBackButton(desktopNarrow))
    }
}
