package app.cineark.tv.feature.settings

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.ArkCompactBackButton
import app.cineark.tv.core.ui.adaptive.ArkFormFactor
import app.cineark.tv.core.ui.adaptive.ArkSettingsLayoutMode
import app.cineark.tv.core.ui.adaptive.ArkUiProfile
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.resolveShouldShowPageBackButton
import app.cineark.tv.core.ui.theme.CineArkPalette
import app.cineark.tv.feature.server.MediaLibraryView

@Composable
internal fun SettingsCategoryMiddleContent(
    selected: SettingsCategory,
    subPage: SettingsSubPage?,
    settings: AppSettingsStore.Settings,
    store: AppSettingsStore?,
    libraryViews: List<MediaLibraryView>,
    activeServerId: String? = null,
    onOpenServerLibraryLayout: () -> Unit = {},
    middleScrollState: ScrollState,
    railTarget: FocusRequester,
    subParentFocusRequesters: Map<SettingsSubPage, FocusRequester>,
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
            s = settings, store = store, accent = selected.accent, railFocus = railTarget,
            recFilterFocus = subParentFocusRequesters.getValue(SettingsSubPage.HOME_REC_FILTER),
            ratingSourcesFocus = subParentFocusRequesters.getValue(SettingsSubPage.RATING_SOURCES),
            activeServerId = activeServerId,
            libraryViewsCount = libraryViews.size,
            onInspect = onInspect,
            onOpenRecFilter = { onOpenSubPage(SettingsSubPage.HOME_REC_FILTER) },
            onOpenRatingSources = { onOpenSubPage(SettingsSubPage.RATING_SOURCES) },
            onOpenServerLibraryLayout = onOpenServerLibraryLayout,
        )
        SettingsCategory.PlaybackDecode -> PlaybackDecodeContent(
            s = settings, store = store, accent = selected.accent, railFocus = railTarget,
            videoVersionFocus = subParentFocusRequesters.getValue(SettingsSubPage.VIDEO_VERSION_POLICY),
            preferredSubtitlesFocus = subParentFocusRequesters.getValue(SettingsSubPage.PREFERRED_SUBTITLES),
            onInspect = onInspect,
            onOpenVideoVersionPolicy = { onOpenSubPage(SettingsSubPage.VIDEO_VERSION_POLICY) },
            onOpenPreferredSubtitles = { onOpenSubPage(SettingsSubPage.PREFERRED_SUBTITLES) },
        )
        SettingsCategory.ControlsSkip -> ControlsSkipContent(
            s = settings, store = store, accent = selected.accent, railFocus = railTarget,
            introSourcesFocus = subParentFocusRequesters.getValue(SettingsSubPage.INTRO_SOURCES),
            onInspect = onInspect,
            onOpenIntroSources = { onOpenSubPage(SettingsSubPage.INTRO_SOURCES) },
        )
        SettingsCategory.Danmaku -> DanmakuContent(
            s = settings, store = store, accent = selected.accent, railFocus = railTarget,
            danmakuSourcesFocus = subParentFocusRequesters.getValue(SettingsSubPage.DANMAKU_SOURCES),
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
    onSwitchServerClick: (() -> Unit)? = null,
    onBack: () -> Unit,
    onRailFocus: (SettingsCategory) -> Unit,
    onRailClick: (SettingsCategory) -> Unit,
    onMiddlePaneFocusChanged: (Boolean) -> Unit,
    middlePaneBody: @Composable () -> Unit,
    preview: @Composable () -> Unit = {},
) {
    val hPad = if (layoutMode == ArkSettingsLayoutMode.THREE_PANE) 36.dp else 24.dp
    val vPad = if (layoutMode == ArkSettingsLayoutMode.THREE_PANE) 16.dp else 14.dp
    val showBackButton = resolveShouldShowPageBackButton(profile) || profile.formFactor == ArkFormFactor.TABLET || subPage != null
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .horizontalDisplayCutoutPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = hPad, vertical = vPad),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (showBackButton) ArkCompactBackButton(onClick = onBack)
            Box(modifier = Modifier.weight(1f)) {
                SettingsDeckHeader(
                    selected = selected,
                    subPage = subPage,
                    activeAccountLabel = activeAccountLabel,
                    activeServerLabel = activeServerLabel,
                    onSwitchServerClick = onSwitchServerClick,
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
                    .width(if (layoutMode == ArkSettingsLayoutMode.THREE_PANE) 216.dp else 204.dp)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val srvLabel = activeServerLabel?.takeIf { it.isNotBlank() }
                val accLabel = activeAccountLabel?.takeIf { it.isNotBlank() }
                if (onSwitchServerClick != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 4.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(SettingsDeckPalette.CardBg)
                            .border(1.dp, SettingsDeckPalette.CardBorder, RoundedCornerShape(14.dp))
                            .arkInteractive(onClick = onSwitchServerClick)
                            .padding(horizontal = 11.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(9.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(CineArkPalette.SettingsCategories.DisplayVisual.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(SettingsDeckPalette.StatusGreen),
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(1.dp),
                        ) {
                            Text(
                                text = srvLabel ?: accLabel ?: "服务器与账号",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = SettingsDeckPalette.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = if (srvLabel != null && accLabel != null) {
                                    "$accLabel · 切换服务器"
                                } else {
                                    "切换服务器或管理账号"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = SettingsDeckPalette.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = "切换服务器",
                            tint = SettingsDeckPalette.TextMuted,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                SettingsCategory.entries.forEach { category ->
                    CategoryRailItem(
                        category = category,
                        selected = category == selected,
                        enabled = railFocusEnabled,
                        subtitle = category.subtitleFor(profile),
                        modifier = Modifier.focusRequester(railFocusRequesters.getValue(category)),
                        onFocus = { onRailFocus(category) },
                        onClick = {
                            onRailClick(category)
                        },
                    )
                }
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .onFocusChanged { onMiddlePaneFocusChanged(it.hasFocus) }
                    .verticalScroll(middleScrollState)
                    .padding(end = 2.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                middlePaneBody()
            }
            preview()
        }
    }
}
