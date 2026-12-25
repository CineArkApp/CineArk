package app.cineark.tv.feature.player

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.BuildConfig
import app.cineark.tv.core.data.backup.BackupManager
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.ArkCompactBackButton
import app.cineark.tv.core.ui.adaptive.ArkSettingsLayoutMode
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.SettingsBackAction
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.adaptive.resolveSettingsBackAction
import app.cineark.tv.core.ui.adaptive.resolveSettingsLayoutMode
import app.cineark.tv.core.ui.adaptive.resolveShouldShowPageBackButton
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkPalette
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
    val focusManager = LocalFocusManager.current
    var selected by remember { mutableStateOf(SettingsCategory.DisplayVisual) }
    var activeSubPage by remember { mutableStateOf<SettingsSubPage?>(null) }
    var lastSubPage by remember { mutableStateOf<SettingsSubPage?>(null) }
    var middlePaneFocused by remember { mutableStateOf(false) }
    var compactDetailOpen by remember { mutableStateOf(false) }
    var activeBackupQrMode by remember { mutableStateOf<BackupQrMode?>(null) }
    val mobileBackup = rememberMobileBackupActions(onConfirmRestoreData, onProvideExportSnapshot)
    var inspector by remember { mutableStateOf(defaultInspectorFor(SettingsCategory.DisplayVisual)) }

    val railFocusRequesters = remember {
        SettingsCategory.entries.associateWith { FocusRequester() }
    }
    val subParentFocusRequesters = remember {
        SettingsSubPage.entries.associateWith { FocusRequester() }
    }
    val middleScrollState = rememberScrollState()

    val fallbackFlow = remember { MutableStateFlow(AppSettingsStore.Settings()) }
    val settings by (store?.state ?: fallbackFlow).collectAsState()

    // 仅 TV 端进入设置页时自动聚焦左侧当前分类
    LaunchedEffect(profile.isTv) {
        if (profile.isTv) {
            runCatching { railFocusRequesters[selected]?.requestFocus() }
        }
    }
    // 切换分类或子页时中栏自动回到顶部
    LaunchedEffect(selected, activeSubPage) {
        middleScrollState.scrollTo(0)
    }
    // 切换分类时同步刷新右下角默认说明卡，防止触摸切类残留上一页聚焦文案
    LaunchedEffect(selected) {
        if (activeSubPage == null) {
            inspector = defaultInspectorFor(selected)
        }
    }
    // 从多选子页返回时精准还原父行焦点（仅 TV 端抢焦）
    LaunchedEffect(activeSubPage, profile.isTv) {
        if (activeSubPage == null && lastSubPage != null) {
            val prev = lastSubPage
            if (profile.isTv) {
                runCatching { subParentFocusRequesters[prev]?.requestFocus() }
            }
            lastSubPage = null
        }
    }

    // 统一按布局模式解析返回键动作（单栏钻取先退回分类列表，多栏先退回左栏）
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
    val railTarget = railFocusRequesters.getValue(selected)
    val subPage = activeSubPage
    val railFocusEnabled = activeSubPage == null && lastSubPage == null

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(SettingsDeckPalette.CanvasBg),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(ambientTintState.value, Color.Transparent),
                            radius = 900f,
                        ),
                    )
                },
        )
        val middlePaneBody: @Composable () -> Unit = {
            if (subPage == SettingsSubPage.OPEN_SOURCE_LICENSES) {
                OpenSourceLicensesSubPage(
                    category = selected,
                    scrollState = middleScrollState,
                    onInspect = { inspector = it },
                    onBackToParent = { activeSubPage = null },
                )
            } else if (subPage != null) {
                SettingsMultiSelectSubPage(
                    subPage = subPage,
                    category = selected,
                    s = settings,
                    store = store,
                    libraryViews = libraryViews,
                    onInspect = { inspector = it },
                    onBackToParent = { activeSubPage = null },
                )
            } else {
                when (selected) {
                    SettingsCategory.DisplayVisual -> DisplayVisualContent(
                        s = settings,
                        store = store,
                        accent = selected.accent,
                        railFocus = railTarget,
                        recFilterFocus = subParentFocusRequesters.getValue(SettingsSubPage.HOME_REC_FILTER),
                        ratingSourcesFocus = subParentFocusRequesters.getValue(SettingsSubPage.RATING_SOURCES),
                        onInspect = { inspector = it },
                        onOpenRecFilter = { openSubPage(SettingsSubPage.HOME_REC_FILTER) },
                        onOpenRatingSources = { openSubPage(SettingsSubPage.RATING_SOURCES) },
                    )
                    SettingsCategory.PlaybackDecode -> PlaybackDecodeContent(
                        s = settings,
                        store = store,
                        accent = selected.accent,
                        railFocus = railTarget,
                        videoVersionFocus = subParentFocusRequesters.getValue(SettingsSubPage.VIDEO_VERSION_POLICY),
                        preferredSubtitlesFocus = subParentFocusRequesters.getValue(SettingsSubPage.PREFERRED_SUBTITLES),
                        onInspect = { inspector = it },
                        onOpenVideoVersionPolicy = { openSubPage(SettingsSubPage.VIDEO_VERSION_POLICY) },
                        onOpenPreferredSubtitles = { openSubPage(SettingsSubPage.PREFERRED_SUBTITLES) },
                    )
                    SettingsCategory.ControlsSkip -> ControlsSkipContent(
                        s = settings,
                        store = store,
                        accent = selected.accent,
                        railFocus = railTarget,
                        introSourcesFocus = subParentFocusRequesters.getValue(SettingsSubPage.INTRO_SOURCES),
                        onInspect = { inspector = it },
                        onOpenIntroSources = { openSubPage(SettingsSubPage.INTRO_SOURCES) },
                    )
                    SettingsCategory.Danmaku -> DanmakuContent(
                        s = settings,
                        store = store,
                        accent = selected.accent,
                        railFocus = railTarget,
                        danmakuSourcesFocus = subParentFocusRequesters.getValue(SettingsSubPage.DANMAKU_SOURCES),
                        onInspect = { inspector = it },
                        onOpenDanmakuSources = { openSubPage(SettingsSubPage.DANMAKU_SOURCES) },
                    )
                    SettingsCategory.LibraryServices -> LibraryServicesContent(
                        s = settings,
                        store = store,
                        accent = selected.accent,
                        railFocus = railTarget,
                        searchSourceFocus = subParentFocusRequesters.getValue(SettingsSubPage.SEARCH_SOURCE),
                        homeChartLayoutsFocus = subParentFocusRequesters.getValue(SettingsSubPage.HOME_CHART_LAYOUTS),
                        tmdbStatus = tmdbStatus,
                        onTestTmdb = onTestTmdb,
                        onInspect = { inspector = it },
                        onOpenSearchSource = { openSubPage(SettingsSubPage.SEARCH_SOURCE) },
                        onOpenHomeChartLayouts = { openSubPage(SettingsSubPage.HOME_CHART_LAYOUTS) },
                    )
                    SettingsCategory.DataAbout -> DataAboutContent(
                        mobileBackup = mobileBackup,
                        settings = settings,
                        store = store,
                        accent = selected.accent,
                        railFocus = railTarget,
                        backupStatus = backupStatus,
                        localBackupExists = localBackupExists,
                        cacheStatus = cacheStatus,
                        updateStatus = updateStatus,
                        licensesFocus = subParentFocusRequesters.getValue(SettingsSubPage.OPEN_SOURCE_LICENSES),
                        onOpenLicenses = { openSubPage(SettingsSubPage.OPEN_SOURCE_LICENSES) },
                        onQrDownloadBackup = {
                            if (onProvideExportSnapshot != null) {
                                activeBackupQrMode = BackupQrMode.EXPORT
                            } else {
                                onExportBackup()
                            }
                        },
                        onQrRestoreBackup = {
                            if (onConfirmRestoreData != null) {
                                activeBackupQrMode = BackupQrMode.RESTORE
                            } else {
                                onRestoreBackup()
                            }
                        },
                        onExportBackup = onExportBackup,
                        onRestoreBackup = onRestoreBackup,
                        onClearCache = onClearCache,
                        onCheckUpdate = onCheckUpdate,
                        onInspect = { inspector = it },
                    )
                }
            }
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
            val showBackBtn = resolveShouldShowPageBackButton(profile)
            val compactTopSafe = rememberCompactTopSafePadding(extra = 6.dp)
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .horizontalDisplayCutoutPadding()
                    .padding(start = 16.dp, end = 16.dp, top = compactTopSafe),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (showBackBtn) {
                        ArkCompactBackButton(
                            onClick = {
                                when (backAction) {
                                    SettingsBackAction.CLOSE_SUB_PAGE -> activeSubPage = null
                                    SettingsBackAction.BACK_TO_CATEGORY_LIST -> compactDetailOpen = false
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
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val crumb = when {
                            subPage != null -> "设置 › ${selected.label}"
                            compactDetailOpen -> "设置"
                            else -> "CineArk v${BuildConfig.VERSION_NAME}"
                        }
                        Text(
                            text = crumb,
                            style = MaterialTheme.typography.labelSmall,
                            color = SettingsDeckPalette.TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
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
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(CineArkPalette.SettingsCategories.DisplayVisual.copy(alpha = 0.16f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .clip(CircleShape)
                                            .background(SettingsDeckPalette.StatusGreen),
                                    )
                                }
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = srvLabel ?: accLabel.orEmpty(),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = SettingsDeckPalette.TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (srvLabel != null && accLabel != null) {
                                        Text(
                                            text = "当前账号：$accLabel",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = SettingsDeckPalette.TextSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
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
                                        .arkInteractive(
                                            onClick = {
                                                selected = category
                                                inspector = defaultInspectorFor(category)
                                                compactDetailOpen = true
                                            },
                                        )
                                        .padding(horizontal = 14.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(category.accent.copy(alpha = 0.16f)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = category.icon,
                                            contentDescription = null,
                                            tint = category.accent,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = category.label,
                                            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                                            fontWeight = FontWeight.SemiBold,
                                            color = SettingsDeckPalette.TextPrimary,
                                            maxLines = 1,
                                        )
                                        Text(
                                            text = category.subtitle,
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                                            color = SettingsDeckPalette.TextSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                        contentDescription = null,
                                        tint = SettingsDeckPalette.TextMuted,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                                if (idx < SettingsCategory.entries.lastIndex) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 66.dp, end = 14.dp)
                                            .height(1.dp)
                                            .background(CineArkGlassHighlight),
                                    )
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
        } else {
            val hPad = if (layoutMode == ArkSettingsLayoutMode.THREE_PANE) 36.dp else 24.dp
            val vPad = if (layoutMode == ArkSettingsLayoutMode.THREE_PANE) 16.dp else 14.dp
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = hPad, vertical = vPad),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (resolveShouldShowPageBackButton(profile)) {
                        ArkCompactBackButton(onClick = onBack)
                    }
                    Box(modifier = Modifier.weight(1f)) {
                        SettingsDeckHeader(
                            selected = selected,
                            subPage = subPage,
                            activeAccountLabel = activeAccountLabel,
                            activeServerLabel = activeServerLabel,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    // 左栏：6 个图标胶囊分类（一屏完整展示）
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
                                modifier = Modifier.focusRequester(railFocusRequesters.getValue(category)),
                                onFocus = {
                                    if (activeSubPage == null && lastSubPage == null) {
                                        if (selected != category) {
                                            selected = category
                                        }
                                        inspector = defaultInspectorFor(category)
                                    }
                                },
                                onClick = {
                                    if (activeSubPage == null && lastSubPage == null) {
                                        selected = category
                                        inspector = defaultInspectorFor(category)
                                        if (profile.isTv) {
                                            focusManager.moveFocus(FocusDirection.Right)
                                        }
                                    }
                                },
                            )
                        }
                    }

                    // 中栏：分组玻璃卡片主操作区（自适应剩余宽度）
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .onFocusChanged { middlePaneFocused = it.hasFocus }
                            .verticalScroll(middleScrollState)
                            .padding(end = 2.dp, bottom = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        middlePaneBody()
                    }

                    // 右栏：仅宽屏/TV 展示实时视觉预览舞台 + 聚焦项动态说明卡
                    if (layoutMode == ArkSettingsLayoutMode.THREE_PANE) {
                        SettingsRightStage(
                            category = selected,
                            settings = settings,
                            inspector = inspector,
                            tmdbStatus = tmdbStatus,
                            cacheStatus = cacheStatus,
                            backupStatus = backupStatus,
                            updateStatus = updateStatus,
                            localBackupExists = localBackupExists,
                            modifier = Modifier.width(244.dp),
                        )
                    }
                }
            }
        }
        }

        val qrMode = activeBackupQrMode
        if (qrMode != null && onProvideExportSnapshot != null && onConfirmRestoreData != null) {
            BackupQrOverlay(
                mode = qrMode,
                onProvideExportSnapshot = onProvideExportSnapshot,
                onConfirmRestoreData = onConfirmRestoreData,
                onLocalRestoreFallback = {
                    activeBackupQrMode = null
                    onRestoreBackup()
                },
                localBackupExists = localBackupExists,
                onDismiss = { activeBackupQrMode = null },
            )
        }
    }
}

@Composable
private fun SettingsDeckHeader(
    selected: SettingsCategory,
    subPage: SettingsSubPage?,
    activeAccountLabel: String?,
    activeServerLabel: String?,
) {
    val contextLabel = remember(activeAccountLabel, activeServerLabel) {
        listOfNotNull(
            activeAccountLabel?.trim()?.takeIf { it.isNotEmpty() },
            activeServerLabel?.trim()?.takeIf { it.isNotEmpty() },
        ).distinct().joinToString(" · ")
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(SettingsHeaderShape)
            .background(SettingsDeckPalette.HeaderGlassBg)
            .border(1.dp, SettingsDeckPalette.CardBorder, SettingsHeaderShape)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(SettingsIconBoxShape)
                    .background(selected.accent.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = null,
                    tint = selected.accent,
                    modifier = Modifier.size(16.dp),
                )
            }
            Text(
                text = "设置中心",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = SettingsDeckPalette.TextPrimary,
            )
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(14.dp)
                    .background(CineArkGlassBorder),
            )
            Text(
                text = if (subPage != null) "${selected.label}  ›  ${subPage.title}" else selected.label,
                style = MaterialTheme.typography.labelLarge,
                color = selected.accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (contextLabel.isNotBlank()) {
                Row(
                    modifier = Modifier
                        .clip(StatusBannerShape)
                        .background(CineArkGlassHighlight)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(SettingsDeckPalette.StatusGreen),
                    )
                    Text(
                        text = contextLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = SettingsDeckPalette.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Box(
                modifier = Modifier
                    .clip(StatusBannerShape)
                    .background(CineArkGlassHighlight)
                    .padding(horizontal = 7.dp, vertical = 3.dp),
            ) {
                Text(
                    text = "v${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.labelSmall,
                    color = SettingsDeckPalette.TextSecondary,
                )
            }
            if (LocalArkUiProfile.current.isTv) {
                Text(
                    text = "←→ 调档 · 确定 · 返回",
                    style = MaterialTheme.typography.labelSmall,
                    color = SettingsDeckPalette.TextMuted,
                )
            }
        }
    }
}
