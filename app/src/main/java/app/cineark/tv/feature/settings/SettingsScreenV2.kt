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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import app.cineark.tv.core.ui.adaptive.ArkSettingsLayoutMode
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.SettingsBackAction
import app.cineark.tv.core.ui.adaptive.resolveSettingsBackAction
import app.cineark.tv.core.ui.adaptive.resolveSettingsLayoutMode
import app.cineark.tv.feature.server.MediaLibraryView
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * CineArk 设置中心（Cinema Control Deck 三栏联动版）：
 * 左栏图标胶囊导航（6 类一屏直达） + 中栏玻璃分组卡片（支持 ←/→ 分档步进） + 右栏实时视觉预览与动态说明。
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SettingsScreenV2(
    onBack: () -> Unit,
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
    activeAccountLabel: String? = null,
    activeServerLabel: String? = null,
    modifier: Modifier = Modifier,
) {
    val profile = LocalArkUiProfile.current
    val layoutMode = resolveSettingsLayoutMode(profile)
    val isSinglePane = layoutMode == ArkSettingsLayoutMode.SINGLE_PANE_DRILLDOWN
    var selected by remember { mutableStateOf(SettingsCategory.DisplayVisual) }
    var activeSubPage by remember { mutableStateOf<SettingsSubPage?>(null) }
    var lastSubPage by remember { mutableStateOf<SettingsSubPage?>(null) }
    var middlePaneFocused by remember { mutableStateOf(false) }
    var compactDetailOpen by remember { mutableStateOf(false) }
    var activeBackupQrMode by remember { mutableStateOf<BackupQrMode?>(null) }
    val mobileBackup = rememberMobileBackupActions(onConfirmRestoreData, onProvideExportSnapshot)
    var inspector by remember { mutableStateOf(defaultInspectorFor(SettingsCategory.DisplayVisual, profile)) }

    val railFocusRequesters = remember { SettingsCategory.entries.associateWith { FocusRequester() } }
    val subParentFocusRequesters = remember { SettingsSubPage.entries.associateWith { FocusRequester() } }
    val middleScrollState = rememberScrollState()
    val fallbackFlow = remember { MutableStateFlow(AppSettingsStore.Settings()) }
    val settings by (store?.state ?: fallbackFlow).collectAsState()

    // 仅 TV 端进入设置页时自动聚焦左侧当前分类
    LaunchedEffect(profile.isTv) {
        if (profile.isTv) runCatching { railFocusRequesters[selected]?.requestFocus() }
    }
    LaunchedEffect(selected, activeSubPage) { middleScrollState.scrollTo(0) }
    LaunchedEffect(selected, profile.isTv) {
        if (activeSubPage == null) inspector = defaultInspectorFor(selected, profile)
    }
    // 从多选子页返回时精准还原父行焦点（仅 TV 端抢焦）
    LaunchedEffect(activeSubPage, profile.isTv) {
        if (activeSubPage == null && lastSubPage != null) {
            val prev = lastSubPage
            if (profile.isTv) runCatching { subParentFocusRequesters[prev]?.requestFocus() }
            lastSubPage = null
        }
    }

    val backAction = resolveSettingsBackAction(
        mode = layoutMode,
        hasSubPage = activeSubPage != null,
        compactDetailOpen = compactDetailOpen,
        middlePaneFocused = middlePaneFocused,
    )
    ArkBackHandler(enabled = activeBackupQrMode == null && backAction != SettingsBackAction.EXIT_SCREEN) {
        when (backAction) {
            SettingsBackAction.CLOSE_SUB_PAGE -> activeSubPage = null
            SettingsBackAction.BACK_TO_CATEGORY_LIST -> compactDetailOpen = false
            SettingsBackAction.FOCUS_RAIL -> runCatching { railFocusRequesters[selected]?.requestFocus() }
            SettingsBackAction.EXIT_SCREEN -> Unit
        }
    }

    val openSubPage: (SettingsSubPage) -> Unit = { page ->
        lastSubPage = page
        activeSubPage = page
        inspector = SettingInspectorInfo(
            section = selected.label,
            title = page.title,
            description = page.subtitle,
            hint = when (page) {
                SettingsSubPage.OPEN_SOURCE_LICENSES -> "↑↓ 滚动 · 返回"
                SettingsSubPage.HOME_CHART_LAYOUTS,
                SettingsSubPage.VIDEO_VERSION_POLICY,
                -> "←→ 调档 · 确定套用 · 返回"
                else -> "确定勾选 · 返回"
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
                libraryViews = libraryViews, middleScrollState = middleScrollState,
                railTarget = railFocusRequesters.getValue(selected),
                subParentFocusRequesters = subParentFocusRequesters,
                mobileBackup = mobileBackup, tmdbStatus = tmdbStatus, backupStatus = backupStatus,
                localBackupExists = localBackupExists, cacheStatus = cacheStatus, updateStatus = updateStatus,
                onInspect = { inspector = it }, onOpenSubPage = openSubPage,
                onCloseSubPage = { activeSubPage = null }, onTestTmdb = onTestTmdb,
                onQrDownloadBackup = {
                    if (onProvideExportSnapshot != null) activeBackupQrMode = BackupQrMode.EXPORT else onExportBackup()
                },
                onQrRestoreBackup = {
                    if (onConfirmRestoreData != null) activeBackupQrMode = BackupQrMode.RESTORE else onRestoreBackup()
                },
                onExportBackup = onExportBackup, onRestoreBackup = onRestoreBackup,
                onClearCache = onClearCache, onCheckUpdate = onCheckUpdate,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .focusProperties {
                    enter = { if (activeBackupQrMode != null) FocusRequester.Cancel else FocusRequester.Default }
                }
                .focusGroup(),
        ) {
            if (isSinglePane) {
                SettingsSinglePaneLayout(
                    profile = profile, selected = selected, subPage = subPage,
                    compactDetailOpen = compactDetailOpen, backAction = backAction,
                    activeAccountLabel = activeAccountLabel, activeServerLabel = activeServerLabel,
                    middleScrollState = middleScrollState,
                    onSelectCategory = { category ->
                        selected = category; inspector = defaultInspectorFor(category, profile); compactDetailOpen = true
                    },
                    onCloseSubPage = { activeSubPage = null },
                    onBackToCategoryList = { compactDetailOpen = false },
                    onBack = onBack, middlePaneBody = middlePaneBody,
                )
            } else {
                SettingsMultiPaneLayout(
                    profile = profile, layoutMode = layoutMode, selected = selected, subPage = subPage,
                    railFocusEnabled = railFocusEnabled, railFocusRequesters = railFocusRequesters,
                    middleScrollState = middleScrollState, settings = settings, inspector = inspector,
                    activeAccountLabel = activeAccountLabel, activeServerLabel = activeServerLabel,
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
        }

        val qrMode = activeBackupQrMode
        if (qrMode != null && onProvideExportSnapshot != null && onConfirmRestoreData != null) {
            BackupQrOverlay(
                mode = qrMode,
                onProvideExportSnapshot = onProvideExportSnapshot,
                onConfirmRestoreData = onConfirmRestoreData,
                onLocalRestoreFallback = { activeBackupQrMode = null; onRestoreBackup() },
                localBackupExists = localBackupExists,
                onDismiss = { activeBackupQrMode = null },
            )
        }
    }
}
