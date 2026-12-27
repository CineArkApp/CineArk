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
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.BuildConfig
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.ArkCompactBackButton
import app.cineark.tv.core.ui.adaptive.ArkSettingsLayoutMode
import app.cineark.tv.core.ui.adaptive.ArkUiProfile
import app.cineark.tv.core.ui.adaptive.SettingsBackAction
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.adaptive.resolveShouldShowPageBackButton
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkPalette
import app.cineark.tv.feature.server.MediaLibraryView

@Composable
internal fun SettingsCategoryMiddleContent(
    selected: SettingsCategory,
    subPage: SettingsSubPage?,
    settings: AppSettingsStore.Settings,
    store: AppSettingsStore?,
    libraryViews: List<MediaLibraryView>,
    middleScrollState: ScrollState,
    railTarget: FocusRequester,
    subParentFocusRequesters: Map<SettingsSubPage, FocusRequester>,
    mobileBackup: MobileBackupActions?,
    tmdbStatus: String?,
    backupStatus: String?,
    localBackupExists: Boolean,
    cacheStatus: String?,
    updateStatus: String?,
    onInspect: (SettingInspectorInfo) -> Unit,
    onOpenSubPage: (SettingsSubPage) -> Unit,
    onCloseSubPage: () -> Unit,
    onTestTmdb: () -> Unit,
    onQrDownloadBackup: () -> Unit,
    onQrRestoreBackup: () -> Unit,
    onExportBackup: () -> Unit,
    onRestoreBackup: () -> Unit,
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
            onInspect = onInspect,
            onOpenRecFilter = { onOpenSubPage(SettingsSubPage.HOME_REC_FILTER) },
            onOpenRatingSources = { onOpenSubPage(SettingsSubPage.RATING_SOURCES) },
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
            mobileBackup = mobileBackup, settings = settings, store = store, accent = selected.accent,
            railFocus = railTarget, backupStatus = backupStatus, localBackupExists = localBackupExists,
            cacheStatus = cacheStatus, updateStatus = updateStatus,
            licensesFocus = subParentFocusRequesters.getValue(SettingsSubPage.OPEN_SOURCE_LICENSES),
            onOpenLicenses = { onOpenSubPage(SettingsSubPage.OPEN_SOURCE_LICENSES) },
            onQrDownloadBackup = onQrDownloadBackup, onQrRestoreBackup = onQrRestoreBackup,
            onExportBackup = onExportBackup, onRestoreBackup = onRestoreBackup,
            onClearCache = onClearCache, onCheckUpdate = onCheckUpdate, onInspect = onInspect,
        )
    }
}

@Composable
internal fun SettingsSinglePaneLayout(
    profile: ArkUiProfile,
    selected: SettingsCategory,
    subPage: SettingsSubPage?,
    compactDetailOpen: Boolean,
    backAction: SettingsBackAction,
    activeAccountLabel: String?,
    activeServerLabel: String?,
    middleScrollState: ScrollState,
    onSelectCategory: (SettingsCategory) -> Unit,
    onCloseSubPage: () -> Unit,
    onBackToCategoryList: () -> Unit,
    onBack: () -> Unit,
    middlePaneBody: @Composable () -> Unit,
) {
    val showBackBtn = resolveShouldShowPageBackButton(profile)
    val compactTopSafe = rememberCompactTopSafePadding(extra = 6.dp)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .horizontalDisplayCutoutPadding()
            .padding(start = 16.dp, end = 16.dp, top = compactTopSafe),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (showBackBtn) {
                ArkCompactBackButton(
                    onClick = {
                        when (backAction) {
                            SettingsBackAction.CLOSE_SUB_PAGE -> onCloseSubPage()
                            SettingsBackAction.BACK_TO_CATEGORY_LIST -> onBackToCategoryList()
                            else -> onBack()
                        }
                    },
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = subPage?.title ?: if (compactDetailOpen) selected.label else "设置",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = SettingsDeckPalette.TextPrimary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                val crumb = when {
                    subPage != null -> "设置 › ${selected.label}"
                    compactDetailOpen -> "设置"
                    else -> "CineArk v${BuildConfig.VERSION_NAME}"
                }
                Text(
                    text = crumb, style = MaterialTheme.typography.labelSmall,
                    color = SettingsDeckPalette.TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!compactDetailOpen && subPage == null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val srvLabel = activeServerLabel?.takeIf { it.isNotBlank() }
                val accLabel = activeAccountLabel?.takeIf { it.isNotBlank() }
                if (srvLabel != null || accLabel != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(SettingsDeckPalette.CardBg)
                            .border(1.dp, SettingsDeckPalette.CardBorder, RoundedCornerShape(18.dp))
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier.size(38.dp).clip(CircleShape)
                                .background(CineArkPalette.SettingsCategories.DisplayVisual.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(Modifier.size(10.dp).clip(CircleShape).background(SettingsDeckPalette.StatusGreen))
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = srvLabel ?: accLabel.orEmpty(), style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold, color = SettingsDeckPalette.TextPrimary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            if (srvLabel != null && accLabel != null) {
                                Text(
                                    text = "当前账号：$accLabel", style = MaterialTheme.typography.labelSmall,
                                    color = SettingsDeckPalette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(SettingsDeckPalette.CardBg)
                        .border(1.dp, SettingsDeckPalette.CardBorder, RoundedCornerShape(18.dp)),
                ) {
                    SettingsCategory.entries.forEachIndexed { idx, category ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .arkInteractive(onClick = { onSelectCategory(category) })
                                .padding(horizontal = 14.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                modifier = Modifier.size(40.dp).clip(RoundedCornerShape(12.dp))
                                    .background(category.accent.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(imageVector = category.icon, contentDescription = null, tint = category.accent, modifier = Modifier.size(20.dp))
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = category.label, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                                    fontWeight = FontWeight.SemiBold, color = SettingsDeckPalette.TextPrimary, maxLines = 1,
                                )
                                Text(
                                    text = category.subtitleFor(profile), style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                                    color = SettingsDeckPalette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null,
                                tint = SettingsDeckPalette.TextMuted, modifier = Modifier.size(20.dp),
                            )
                        }
                        if (idx < SettingsCategory.entries.lastIndex) {
                            Box(Modifier.fillMaxWidth().padding(start = 66.dp, end = 14.dp).height(1.dp).background(CineArkGlassHighlight))
                        }
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .imePadding()
                    .navigationBarsPadding()
                    .verticalScroll(middleScrollState)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                middlePaneBody()
            }
        }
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
    settings: AppSettingsStore.Settings,
    inspector: SettingInspectorInfo,
    activeAccountLabel: String?,
    activeServerLabel: String?,
    tmdbStatus: String?,
    cacheStatus: String?,
    backupStatus: String?,
    updateStatus: String?,
    localBackupExists: Boolean,
    onBack: () -> Unit,
    onRailFocus: (SettingsCategory) -> Unit,
    onRailClick: (SettingsCategory) -> Unit,
    onMiddlePaneFocusChanged: (Boolean) -> Unit,
    middlePaneBody: @Composable () -> Unit,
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
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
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
                            if (profile.isTv) focusManager.moveFocus(FocusDirection.Right)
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
            if (layoutMode == ArkSettingsLayoutMode.THREE_PANE) {
                SettingsRightStage(
                    category = selected, settings = settings, inspector = inspector,
                    tmdbStatus = tmdbStatus, cacheStatus = cacheStatus,
                    backupStatus = backupStatus, updateStatus = updateStatus,
                    localBackupExists = localBackupExists, modifier = Modifier.width(244.dp),
                )
            }
        }
    }
}
