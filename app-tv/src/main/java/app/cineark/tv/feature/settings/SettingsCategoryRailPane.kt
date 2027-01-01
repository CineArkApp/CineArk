package app.cineark.tv.feature.settings

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.ArkCompactBackButton
import app.cineark.tv.core.ui.adaptive.ArkSettingsLayoutMode
import app.cineark.tv.core.ui.adaptive.ArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveShouldShowPageBackButton
import app.cineark.tv.core.ui.theme.TrackedFocusRequester
import app.cineark.tv.core.ui.theme.arkVerticalEdgeFade
import app.cineark.tv.core.ui.theme.rememberTrackedFocusRequester
import app.cineark.tv.feature.server.MediaLibraryView

@Composable
internal fun SettingsCategoryMiddleContent(
    selected: SettingsCategory,
    subPage: SettingsSubPage?,
    settings: AppSettingsStore.Settings,
    tvSettings: TvSettings,
    store: AppSettingsStore?,
    libraryViews: List<MediaLibraryView>,
    middleScrollState: ScrollState,
    railTarget: FocusRequester,
    subParentFocusRequesters: Map<SettingsSubPage, TrackedFocusRequester>,
    backup: DeviceBackup,
    tmdbStatus: String?,
    backupStatus: String?,
    localBackupExists: Boolean,
    cacheStatus: String?,
    updateStatus: String?,
    onInspect: (SettingInspectorInfo) -> Unit,
    onOpenSubPage: (SettingsSubPage) -> Unit,
    onCloseSubPage: () -> Unit,
    onTestTmdb: () -> Unit,
    onClearCache: () -> Unit,
    onCheckUpdate: () -> Unit,
    activeServerId: String? = null,
    libraryLayoutFocus: TrackedFocusRequester = rememberTrackedFocusRequester(),
    middleFirstFocus: TrackedFocusRequester? = null,
    onOpenLibraryLayout: (() -> Unit)? = null,
) {
    if (subPage == SettingsSubPage.OPEN_SOURCE_LICENSES) {
        OpenSourceLicensesSubPage(
            category = selected,
            scrollState = middleScrollState,
            onInspect = onInspect,
            onBackToParent = onCloseSubPage,
        )
        return
    }
    if (subPage != null) {
        SettingsMultiSelectSubPage(
            subPage = subPage,
            category = selected,
            s = settings,
            store = store,
            libraryViews = libraryViews,
            onInspect = onInspect,
            onBackToParent = onCloseSubPage,
        )
        return
    }
    when (selected) {
        SettingsCategory.DisplayVisual -> DisplayVisualContent(
            s = settings, tv = tvSettings, store = store, accent = selected.accent, railFocus = railTarget,
            recFilterFocus = subParentFocusRequesters.getValue(SettingsSubPage.HOME_REC_FILTER),
            ratingSourcesFocus = subParentFocusRequesters.getValue(SettingsSubPage.RATING_SOURCES),
            libraryLayoutFocus = libraryLayoutFocus,
            activeServerId = activeServerId,
            libraryViewsCount = libraryViews.size,
            firstRowFocus = middleFirstFocus,
            onInspect = onInspect,
            onOpenRecFilter = { onOpenSubPage(SettingsSubPage.HOME_REC_FILTER) },
            onOpenRatingSources = { onOpenSubPage(SettingsSubPage.RATING_SOURCES) },
            onOpenLibraryLayout = onOpenLibraryLayout,
        )
        SettingsCategory.PlaybackDecode -> PlaybackDecodeContent(
            s = settings, tv = tvSettings, store = store, accent = selected.accent, railFocus = railTarget,
            videoVersionFocus = subParentFocusRequesters.getValue(SettingsSubPage.VIDEO_VERSION_POLICY),
            preferredSubtitlesFocus = subParentFocusRequesters.getValue(SettingsSubPage.PREFERRED_SUBTITLES),
            firstRowFocus = middleFirstFocus,
            onInspect = onInspect,
            onOpenVideoVersionPolicy = { onOpenSubPage(SettingsSubPage.VIDEO_VERSION_POLICY) },
            onOpenPreferredSubtitles = { onOpenSubPage(SettingsSubPage.PREFERRED_SUBTITLES) },
        )
        SettingsCategory.ControlsSkip -> ControlsSkipContent(
            s = settings, tv = tvSettings, store = store, accent = selected.accent, railFocus = railTarget,
            introSourcesFocus = subParentFocusRequesters.getValue(SettingsSubPage.INTRO_SOURCES),
            firstRowFocus = middleFirstFocus,
            onInspect = onInspect,
            onOpenIntroSources = { onOpenSubPage(SettingsSubPage.INTRO_SOURCES) },
        )
        SettingsCategory.Danmaku -> DanmakuContent(
            s = settings, store = store, accent = selected.accent, railFocus = railTarget,
            danmakuSourcesFocus = subParentFocusRequesters.getValue(SettingsSubPage.DANMAKU_SOURCES),
            firstRowFocus = middleFirstFocus,
            onInspect = onInspect,
            onOpenDanmakuSources = { onOpenSubPage(SettingsSubPage.DANMAKU_SOURCES) },
        )
        SettingsCategory.LibraryServices -> LibraryServicesContent(
            s = settings, store = store, accent = selected.accent, railFocus = railTarget,
            searchSourceFocus = subParentFocusRequesters.getValue(SettingsSubPage.SEARCH_SOURCE),
            homeChartLayoutsFocus = subParentFocusRequesters.getValue(SettingsSubPage.HOME_CHART_LAYOUTS),
            tmdbStatus = tmdbStatus, onTestTmdb = onTestTmdb, onInspect = onInspect,
            onOpenSearchSource = { onOpenSubPage(SettingsSubPage.SEARCH_SOURCE) },
            onOpenHomeChartLayouts = { onOpenSubPage(SettingsSubPage.HOME_CHART_LAYOUTS) },
            firstRowFocus = middleFirstFocus,
        )
        SettingsCategory.DataAbout -> DataAboutContent(
            backup = backup, settings = settings, store = store, accent = selected.accent,
            railFocus = railTarget, backupStatus = backupStatus, localBackupExists = localBackupExists,
            cacheStatus = cacheStatus, updateStatus = updateStatus,
            licensesFocus = subParentFocusRequesters.getValue(SettingsSubPage.OPEN_SOURCE_LICENSES),
            onOpenLicenses = { onOpenSubPage(SettingsSubPage.OPEN_SOURCE_LICENSES) },
            onClearCache = onClearCache, onCheckUpdate = onCheckUpdate, onInspect = onInspect,
        )
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun SettingsMultiPaneLayout(
    profile: ArkUiProfile,
    layoutMode: ArkSettingsLayoutMode,
    selected: SettingsCategory,
    subPage: SettingsSubPage?,
    railFocusEnabled: Boolean,
    railFocusRequesters: Map<SettingsCategory, FocusRequester>,
    middleScrollState: ScrollState,
    activeAccountLabel: String?,
    activeServerLabel: String?,
    onBack: () -> Unit,
    onRailFocus: (SettingsCategory) -> Unit,
    onRailClick: (SettingsCategory) -> Unit,
    onMiddlePaneFocusChanged: (Boolean) -> Unit,
    middlePaneBody: @Composable () -> Unit,
    middleFirstFocus: TrackedFocusRequester? = null,
    preview: @Composable () -> Unit = {},
) {
    val focusManager = LocalFocusManager.current
    val hPad = if (layoutMode == ArkSettingsLayoutMode.THREE_PANE) 36.dp else 24.dp
    val vPad = if (layoutMode == ArkSettingsLayoutMode.THREE_PANE) 16.dp else 14.dp
    Column(modifier = Modifier.fillMaxSize().padding(horizontal = hPad, vertical = vPad)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (resolveShouldShowPageBackButton(profile)) ArkCompactBackButton(onClick = onBack)
            Box(modifier = Modifier.weight(1f)) {
                SettingsDeckHeader(
                    selected = selected, subPage = subPage,
                    activeAccountLabel = activeAccountLabel, activeServerLabel = activeServerLabel,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(
                modifier = Modifier
                    .width(if (layoutMode == ArkSettingsLayoutMode.THREE_PANE) 204.dp else 188.dp)
                    .fillMaxHeight()
                    .focusProperties {
                        exit = { dir ->
                            if (dir == FocusDirection.Up || dir == FocusDirection.Down || dir == FocusDirection.Left) {
                                FocusRequester.Cancel
                            } else {
                                FocusRequester.Default
                            }
                        }
                    }
                    .focusGroup(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SettingsCategory.entries.forEach { category ->
                    val isSelected = category == selected
                    CategoryRailItem(
                        category = category,
                        selected = isSelected,
                        enabled = railFocusEnabled,
                        subtitle = category.subtitleFor(profile),
                        modifier = Modifier
                            .focusRequester(railFocusRequesters.getValue(category))
                            .focusProperties {
                                if (isSelected && middleFirstFocus != null && middleFirstFocus.isAttached) {
                                    right = middleFirstFocus.requester
                                }
                            },
                        onFocus = { onRailFocus(category) },
                        onClick = {
                            onRailClick(category)
                            if (profile.isTv) {
                                val landed = middleFirstFocus?.requestFocusSafely() == true
                                if (!landed) focusManager.moveFocus(FocusDirection.Right)
                            }
                        },
                    )
                }
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .arkVerticalEdgeFade(
                        topFadeHeight = 18.dp,
                        bottomFadeHeight = 18.dp,
                        showTopFade = middleScrollState.canScrollBackward,
                        showBottomFade = middleScrollState.canScrollForward,
                    ),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .focusProperties {
                            exit = { dir ->
                                if (dir == FocusDirection.Up || dir == FocusDirection.Down || dir == FocusDirection.Right) {
                                    FocusRequester.Cancel
                                } else {
                                    FocusRequester.Default
                                }
                            }
                        }
                        .focusGroup()
                        .onFocusChanged { onMiddlePaneFocusChanged(it.hasFocus) }
                        .verticalScroll(middleScrollState)
                        .padding(end = 2.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    middlePaneBody()
                }
            }
            preview()
        }
    }
}
