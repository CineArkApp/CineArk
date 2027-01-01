package app.cineark.tv.feature.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import app.cineark.tv.core.data.backup.BackupManager
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.ArkInputMode
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.SettingsBackAction
import app.cineark.tv.core.ui.adaptive.resolveSettingsBackAction
import app.cineark.tv.core.ui.adaptive.resolveSettingsLayoutMode
import app.cineark.tv.feature.server.MediaLibraryView
import kotlinx.coroutines.flow.MutableStateFlow

/** 保留公共设置状态，由各端提供导航布局与备份操作。 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SettingsScreenV2(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    store: AppSettingsStore? = null,
    updateStatus: String? = null,
    onCheckUpdate: () -> Unit = {},
    cacheStatus: String? = null,
    onClearCache: () -> Unit = {},
    tmdbStatus: String? = null,
    onTestTmdb: () -> Unit = {},
    backupStatus: String? = null,
    onExportBackup: () -> Unit = {},
    onRestoreBackup: () -> Unit = {},
    onProvideExportSnapshot: (suspend () -> String)? = null,
    onConfirmRestoreData: (suspend (BackupManager.RestoreData) -> Result<BackupManager.BackupResult>)? = null,
    localBackupExists: Boolean = false,
    libraryViews: List<MediaLibraryView> = emptyList(),
    activeServerId: String? = null,
    activeAccountLabel: String? = null,
    activeServerLabel: String? = null,
    onSwitchServerClick: (() -> Unit)? = null,
    showBottomDock: Boolean = false,
    hubTargetTab: app.cineark.tv.feature.state.DashboardTab = app.cineark.tv.feature.state.DashboardTab.HISTORY,
    onTabSelected: ((app.cineark.tv.feature.state.DashboardTab) -> Unit)? = null,
    onSearchClick: (() -> Unit)? = null,
) {
    val profile = LocalArkUiProfile.current
    val layoutMode = resolveSettingsLayoutMode(profile)
    val mobileSettings = rememberMobileSettings(store)
    var showLibraryLayoutSheet by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(SettingsCategory.DisplayVisual) }
    var activeSubPage by remember { mutableStateOf<SettingsSubPage?>(null) }
    var lastSubPage by remember { mutableStateOf<SettingsSubPage?>(null) }
    var savedScrollBeforeSubPage by remember { mutableIntStateOf(0) }
    var middlePaneFocused by remember { mutableStateOf(false) }
    val latestMiddlePaneFocused by rememberUpdatedState(middlePaneFocused)
    var compactDetailOpen by remember { mutableStateOf(false) }
    val backup = rememberDeviceBackup(
        onExportBackup, onRestoreBackup, onProvideExportSnapshot, onConfirmRestoreData, localBackupExists,
    )
    var inspector by remember { mutableStateOf(defaultInspectorFor(SettingsCategory.DisplayVisual, profile)) }

    val railFocusRequesters = remember { SettingsCategory.entries.associateWith { FocusRequester() } }
    val subParentFocusRequesters = remember { SettingsSubPage.entries.associateWith { FocusRequester() } }
    val middleScrollState = rememberScrollState()
    val fallbackFlow = remember { MutableStateFlow(AppSettingsStore.Settings()) }
    val settings by (store?.state ?: fallbackFlow).collectAsState()

    LaunchedEffect(selected) { middleScrollState.scrollTo(0) }
    LaunchedEffect(activeSubPage) {
        if (activeSubPage != null) middleScrollState.scrollTo(0)
    }
    LaunchedEffect(selected) {
        if (activeSubPage == null) inspector = defaultInspectorFor(selected, profile)
    }
    LaunchedEffect(activeSubPage) {
        if (activeSubPage == null && lastSubPage != null) {
            withFrameNanos { }
            if (savedScrollBeforeSubPage > 0) {
                middleScrollState.scrollTo(savedScrollBeforeSubPage.coerceIn(0, middleScrollState.maxValue))
            }
            lastSubPage = null
        }
    }

    val backAction = resolveSettingsBackAction(
        mode = layoutMode,
        hasSubPage = activeSubPage != null,
        compactDetailOpen = compactDetailOpen,
        middlePaneFocused = middlePaneFocused && profile.inputMode != ArkInputMode.TOUCH,
    )
    ArkBackHandler(enabled = !backup.modalOpen && !showLibraryLayoutSheet && backAction != SettingsBackAction.EXIT_SCREEN) {
        when (backAction) {
            SettingsBackAction.CLOSE_SUB_PAGE -> activeSubPage = null
            SettingsBackAction.BACK_TO_CATEGORY_LIST -> compactDetailOpen = false
            SettingsBackAction.FOCUS_RAIL -> runCatching { railFocusRequesters[selected]?.requestFocus() }
            SettingsBackAction.EXIT_SCREEN -> Unit
        }
    }

    val openSubPage: (SettingsSubPage) -> Unit = { page ->
        savedScrollBeforeSubPage = middleScrollState.value
        lastSubPage = page
        activeSubPage = page
        inspector = SettingInspectorInfo(
            section = selected.label,
            title = page.title,
            description = page.subtitle,
            hint = when (page) {
                SettingsSubPage.OPEN_SOURCE_LICENSES -> "上下滑动阅读"
                SettingsSubPage.HOME_CHART_LAYOUTS,
                SettingsSubPage.VIDEO_VERSION_POLICY,
                -> "点击切换"
                else -> "点击勾选"
            },
        )
    }

    val ambientTintState = animateColorAsState(
        targetValue = selected.accent.copy(alpha = 0.14f),
        animationSpec = tween(280),
        label = "settingsAmbientTint",
    )
    val subPage = activeSubPage
    val railFocusEnabled = activeSubPage == null && lastSubPage == null

    Box(modifier = modifier.fillMaxSize().background(SettingsDeckPalette.CanvasBg)) {
        Box(
            modifier = Modifier.fillMaxSize().drawBehind {
                drawRect(brush = Brush.radialGradient(colors = listOf(ambientTintState.value, Color.Transparent), radius = 900f))
            },
        )
        val middlePaneBody: @Composable () -> Unit = {
            SettingsCategoryMiddleContent(
                selected = selected, subPage = subPage, settings = settings, store = store,
                libraryViews = libraryViews, activeServerId = activeServerId,
                onOpenServerLibraryLayout = { showLibraryLayoutSheet = true },
                middleScrollState = middleScrollState,
                railTarget = railFocusRequesters.getValue(selected),
                subParentFocusRequesters = subParentFocusRequesters,
                backup = backup, tmdbStatus = tmdbStatus, backupStatus = backupStatus,
                localBackupExists = localBackupExists, cacheStatus = cacheStatus, updateStatus = updateStatus,
                onInspect = { inspector = it }, onOpenSubPage = openSubPage,
                onCloseSubPage = { activeSubPage = null }, onTestTmdb = onTestTmdb,
                onClearCache = onClearCache, onCheckUpdate = onCheckUpdate,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .focusProperties {
                    enter = { if (backup.modalOpen) FocusRequester.Cancel else FocusRequester.Default }
                }
                .focusGroup(),
        ) {
            DeviceSettingsLayout(
                compactDetailOpen = compactDetailOpen, backAction = backAction,
                onSelectCategory = { category ->
                    selected = category; inspector = defaultInspectorFor(category, profile); compactDetailOpen = true
                },
                onCloseSubPage = { activeSubPage = null },
                onBackToCategoryList = { compactDetailOpen = false },
                profile = profile, layoutMode = layoutMode, selected = selected, subPage = subPage,
                railFocusEnabled = railFocusEnabled, railFocusRequesters = railFocusRequesters,
                middleScrollState = middleScrollState, settings = settings, inspector = inspector,
                activeAccountLabel = activeAccountLabel, activeServerLabel = activeServerLabel,
                onSwitchServerClick = onSwitchServerClick,
                showRootBottomDock = showBottomDock && layoutMode == app.cineark.tv.core.ui.adaptive.ArkSettingsLayoutMode.SINGLE_PANE_DRILLDOWN && !compactDetailOpen && subPage == null,
                tmdbStatus = tmdbStatus, cacheStatus = cacheStatus, backupStatus = backupStatus,
                updateStatus = updateStatus, localBackupExists = localBackupExists, onBack = onBack,
                onRailFocus = { category ->
                    if (activeSubPage == null && lastSubPage == null) {
                        if (selected != category) selected = category
                        inspector = defaultInspectorFor(category, profile)
                    }
                },
                onRailClick = { category ->
                    if (activeSubPage == null && lastSubPage == null) {
                        selected = category; inspector = defaultInspectorFor(category, profile)
                    }
                },
                onMiddlePaneFocusChanged = { middlePaneFocused = it },
                middlePaneBody = middlePaneBody,
            )
        }
        val showSettingsBottomBar = showBottomDock &&
            layoutMode == app.cineark.tv.core.ui.adaptive.ArkSettingsLayoutMode.SINGLE_PANE_DRILLDOWN &&
            !compactDetailOpen &&
            subPage == null &&
            !backup.modalOpen &&
            !showLibraryLayoutSheet &&
            onTabSelected != null &&
            onSearchClick != null
        if (showSettingsBottomBar) {
            app.cineark.tv.feature.home.DashboardMobileBottomBar(
                selectedTab = null,
                settingsSelected = true,
                onTabSelected = onTabSelected!!,
                onSearchClick = onSearchClick!!,
                onSettingsClick = {},
                hubTargetTab = hubTargetTab,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
        backup.overlay()
        if (showLibraryLayoutSheet && !activeServerId.isNullOrBlank()) {
            app.cineark.tv.feature.home.MobileServerLibraryLayoutSheet(
                serverId = activeServerId,
                serverName = activeServerLabel ?: activeAccountLabel ?: "当前服务器",
                rawViews = libraryViews,
                rawLayoutsJson = mobileSettings.serverLibraryLayouts,
                settingsStore = store,
                onDismiss = { showLibraryLayoutSheet = false },
            )
        }
    }
}
