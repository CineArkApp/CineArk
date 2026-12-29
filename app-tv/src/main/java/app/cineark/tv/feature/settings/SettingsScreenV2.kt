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
    activeAccountLabel: String? = null,
    activeServerLabel: String? = null,
) {
    val profile = LocalArkUiProfile.current
    val layoutMode = resolveSettingsLayoutMode(profile)
    var selected by remember { mutableStateOf(SettingsCategory.DisplayVisual) }
    var activeSubPage by remember { mutableStateOf<SettingsSubPage?>(null) }
    var lastSubPage by remember { mutableStateOf<SettingsSubPage?>(null) }
    var savedScrollBeforeSubPage by remember { mutableIntStateOf(0) }
    var middlePaneFocused by remember { mutableStateOf(false) }
    val latestMiddlePaneFocused by rememberUpdatedState(middlePaneFocused)
    val backup = rememberDeviceBackup(
        onExportBackup, onRestoreBackup, onProvideExportSnapshot, onConfirmRestoreData, localBackupExists,
    )
    var inspector by remember { mutableStateOf(defaultInspectorFor(SettingsCategory.DisplayVisual, profile)) }

    val railFocusRequesters = remember { SettingsCategory.entries.associateWith { FocusRequester() } }
    val subParentFocusRequesters = remember { SettingsSubPage.entries.associateWith { FocusRequester() } }
    val middleScrollState = rememberScrollState()
    val fallbackFlow = remember { MutableStateFlow(AppSettingsStore.Settings()) }
    val settings by (store?.state ?: fallbackFlow).collectAsState()
    val tvSettings = rememberTvSettings(store)

    // TV 端进入设置页时自动聚焦左侧当前分类
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { railFocusRequesters[selected]?.requestFocus() }
    }
    LaunchedEffect(selected) { middleScrollState.scrollTo(0) }
    LaunchedEffect(activeSubPage) {
        if (activeSubPage != null) middleScrollState.scrollTo(0)
    }
    LaunchedEffect(selected) {
        if (activeSubPage == null) inspector = defaultInspectorFor(selected, profile)
    }
    // 从子页返回时恢复进入前的滚动位置并跨帧确认还原父行焦点（期间锁定左栏避免首帧抢焦）
    LaunchedEffect(activeSubPage) {
        if (activeSubPage == null && lastSubPage != null) {
            val prev = lastSubPage
            withFrameNanos { }
            if (savedScrollBeforeSubPage > 0) {
                middleScrollState.scrollTo(savedScrollBeforeSubPage.coerceIn(0, middleScrollState.maxValue))
                withFrameNanos { }
            }
            if (prev != null) {
                var landed = false
                for (attempt in 0 until 24) {
                    val ok = runCatching { subParentFocusRequesters[prev]?.requestFocus() }.isSuccess
                    withFrameNanos { }
                    if (ok && latestMiddlePaneFocused) {
                        withFrameNanos { }
                        if (latestMiddlePaneFocused) {
                            landed = true
                            break
                        }
                    }
                    if (attempt >= 10) kotlinx.coroutines.delay(16)
                }
                if (!landed && !latestMiddlePaneFocused) {
                    runCatching { railFocusRequesters[selected]?.requestFocus() }
                }
            }
            lastSubPage = null
        }
    }
    // 关闭扫码备份弹窗后，将焦点精确恢复到触发弹窗的备份项（期间锁定左栏防止首帧自动落焦到第 0 分类切走页面）。
    var hadBackupModal by remember { mutableStateOf(false) }
    var restoringBackupModalFocus by remember { mutableStateOf(false) }
    if (backup.modalOpen && !restoringBackupModalFocus) {
        restoringBackupModalFocus = true
    }
    LaunchedEffect(backup.modalOpen) {
        if (backup.modalOpen) {
            hadBackupModal = true
        } else if (hadBackupModal) {
            hadBackupModal = false
            try {
                val restored = backup.restoreFocusAfterModal?.invoke() == true
                if (!restored && !latestMiddlePaneFocused) {
                    restoringBackupModalFocus = false
                    withFrameNanos { }
                    runCatching { railFocusRequesters[selected]?.requestFocus() }
                }
            } finally {
                restoringBackupModalFocus = false
            }
        }
    }

    val backAction = resolveSettingsBackAction(
        mode = layoutMode,
        hasSubPage = activeSubPage != null,
        compactDetailOpen = false,
        middlePaneFocused = middlePaneFocused,
    )
    ArkBackHandler(enabled = !backup.modalOpen && backAction != SettingsBackAction.EXIT_SCREEN) {
        when (backAction) {
            SettingsBackAction.CLOSE_SUB_PAGE -> activeSubPage = null
            SettingsBackAction.FOCUS_RAIL -> runCatching { railFocusRequesters[selected]?.requestFocus() }
            SettingsBackAction.BACK_TO_CATEGORY_LIST, SettingsBackAction.EXIT_SCREEN -> Unit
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
    val railFocusEnabled = activeSubPage == null && lastSubPage == null && !backup.modalOpen && !restoringBackupModalFocus

    Box(modifier = modifier.fillMaxSize().background(SettingsDeckPalette.CanvasBg)) {
        Box(
            modifier = Modifier.fillMaxSize().drawBehind {
                drawRect(brush = Brush.radialGradient(colors = listOf(ambientTintState.value, Color.Transparent), radius = 900f))
            },
        )
        val middlePaneBody: @Composable () -> Unit = {
            SettingsCategoryMiddleContent(
                selected = selected, subPage = subPage, settings = settings, tvSettings = tvSettings, store = store,
                libraryViews = libraryViews, middleScrollState = middleScrollState,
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
                profile = profile, layoutMode = layoutMode, selected = selected, subPage = subPage,
                railFocusEnabled = railFocusEnabled, railFocusRequesters = railFocusRequesters,
                middleScrollState = middleScrollState, settings = settings, tvSettings = tvSettings, inspector = inspector,
                activeAccountLabel = activeAccountLabel, activeServerLabel = activeServerLabel,
                tmdbStatus = tmdbStatus, cacheStatus = cacheStatus, backupStatus = backupStatus,
                updateStatus = updateStatus, localBackupExists = localBackupExists, onBack = onBack,
                onRailFocus = { category ->
                    if (railFocusEnabled) {
                        if (selected != category) selected = category
                        inspector = defaultInspectorFor(category, profile)
                    }
                },
                onRailClick = { category ->
                    if (railFocusEnabled) {
                        selected = category; inspector = defaultInspectorFor(category, profile)
                    }
                },
                onMiddlePaneFocusChanged = { middlePaneFocused = it },
                middlePaneBody = middlePaneBody,
            )
        }
        backup.overlay()
    }
}
