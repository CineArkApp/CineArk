package app.cineark.tv.feature.player

import android.content.Context
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.ArkCompactBackButton
import app.cineark.tv.core.ui.adaptive.ArkSettingsLayoutMode
import app.cineark.tv.core.ui.adaptive.ArkTextField
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.SettingsBackAction
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.adaptive.resolveSettingsBackAction
import app.cineark.tv.core.ui.adaptive.resolveSettingsLayoutMode
import app.cineark.tv.core.ui.adaptive.resolveShouldShowPageBackButton
import app.cineark.tv.core.ui.adaptive.resolveShouldShowQrLogin
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.WifiFind
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.BuildConfig
import app.cineark.tv.core.data.backup.BackupManager
import app.cineark.tv.core.data.home.ChartCardOrientation
import app.cineark.tv.core.data.home.ChartSource
import app.cineark.tv.core.data.home.HomeChart
import app.cineark.tv.core.data.home.HomeChartLayoutPolicy
import app.cineark.tv.core.data.home.HomeChartLayoutPreset
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassBorderStrong
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkPalette
import app.cineark.tv.core.ui.theme.CineArkSurfaceElevated
import app.cineark.tv.core.ui.theme.TvDeferredInputPhase
import app.cineark.tv.core.ui.theme.tvDeferredContainerCanFocus
import app.cineark.tv.core.ui.theme.tvDeferredContainerUsesLeftRail
import app.cineark.tv.feature.server.MediaLibraryView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import kotlin.math.abs

/**
 * 「Cinema Control Deck · 影院控制台」精简 6 大分类。
 * 一屏完整容纳无需滚动左栏，每类自带低饱和强调色与矢量图标。
 */
enum class SettingsCategory(
    val label: String,
    val subtitle: String,
    val accent: Color,
    val icon: ImageVector,
) {
    DisplayVisual("界面与视觉", "首页、海报与焦点", CineArkPalette.SettingsCategories.DisplayVisual, Icons.Rounded.Palette),
    PlaybackDecode("播放与解码", "画质、音频与字幕", CineArkPalette.SettingsCategories.PlaybackDecode, Icons.Rounded.PlayCircle),
    ControlsSkip("播控与跳过", "快进与片头尾跳过", CineArkPalette.SettingsCategories.ControlsSkip, Icons.Rounded.FastForward),
    Danmaku("弹幕体验", "弹幕源与画面样式", CineArkPalette.SettingsCategories.Danmaku, Icons.Rounded.Subtitles),
    LibraryServices("媒体库与服务", "排序、搜索与 TMDb", CineArkPalette.SettingsCategories.LibraryServices, Icons.Rounded.VideoLibrary),
    DataAbout("数据与关于", "备份、缓存与更新", CineArkPalette.SettingsCategories.DataAbout, Icons.Rounded.Storage),
}

private enum class SettingsSubPage(val title: String, val subtitle: String) {
    HOME_REC_FILTER("首页推荐过滤", "勾选内容类型与屏蔽项，返回自动生效"),
    RATING_SOURCES("评分来源", "作用于详情页与首页 Hero，选哪个就拉取并显示哪个"),
    VIDEO_VERSION_POLICY("默认视频版本", "仅在多版本片源时按规则自动优选"),
    SEARCH_SOURCE("搜索来源", "可同时启用多个搜索范围"),
    HOME_CHART_LAYOUTS("榜单卡片版式", "一键套用预设或逐个榜单自定义横版 16:9 / 竖版 2:3"),
    PREFERRED_SUBTITLES("首选字幕版本", "多选字幕优先级或保持自动匹配"),
    INTRO_SOURCES("片头片尾数据来源", "多选聚合跳过时间轴数据库"),
    DANMAKU_SOURCES("弹幕源与地址", "可同时开启公共库与自建源"),
    OPEN_SOURCE_LICENSES("开源许可与声明", "GNU GPL v3.0 与第三方开源组件致谢"),
}

private fun defaultInspectorFor(category: SettingsCategory): SettingInspectorInfo = when (category) {
    SettingsCategory.DisplayVisual -> SettingInspectorInfo(
        section = "界面与视觉",
        title = "影院视觉与焦点质感",
        description = "调整启动入口、推荐过滤、海报比例、角标与光晕，右侧实时预览效果。",
        hint = "→ 进入配置 · 确定直达",
    )
    SettingsCategory.PlaybackDecode -> SettingInspectorInfo(
        section = "播放与解码",
        title = "画质、音频与字幕",
        description = "配置默认视频版本、FFmpeg 音频软解偏好，以及字幕字号、位置和颜色。",
        hint = "→ 进入配置 · 确定直达",
    )
    SettingsCategory.ControlsSkip -> SettingInspectorInfo(
        section = "播控与跳过",
        title = "快进体验与片头尾跳过",
        description = "设定遥控器步进秒数、跳转确认延迟，以及片头片尾标记与多源自动跳过。",
        hint = "→ 进入配置 · 确定直达",
    )
    SettingsCategory.Danmaku -> SettingInspectorInfo(
        section = "弹幕体验",
        title = "弹幕源与画面表现",
        description = "自由组合弹弹play、自建弹弹兼容服务或本地 XML 弹幕，实时调节透明度、字号、速度与显示区域。",
        hint = "→ 进入配置 · 确定直达",
    )
    SettingsCategory.LibraryServices -> SettingInspectorInfo(
        section = "媒体库与服务",
        title = "排序、检索与 TMDb",
        description = "管理媒体库默认排序、跨服务器搜索、首页榜单、后台预取与 TMDb API 密钥。",
        hint = "→ 进入配置 · 确定直达",
    )
    SettingsCategory.DataAbout -> SettingInspectorInfo(
        section = "数据与关于",
        title = "备份、缓存与版本更新",
        description = "通过手机扫码或本地文件安全备份账号与设置，清理元数据缓存并检查应用更新。",
        hint = "→ 进入配置 · 确定直达",
    )
}

/**
 * CineArk 设置中心（Cinema Control Deck 三栏联动版）：
 * 左栏图标胶囊导航（6 类一屏直达） + 中栏玻璃分组卡片（支持 ←/→ 分档步进） + 右栏实时视觉预览与动态说明。
 */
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
                SettingsSubPage.OPEN_SOURCE_LICENSES -> "↑↓ 滚动阅读 · 返回回到上级"
                SettingsSubPage.HOME_CHART_LAYOUTS,
                SettingsSubPage.VIDEO_VERSION_POLICY,
                -> "确定套用或循环 · ←→ 调档 · 返回回到上级"
                else -> "确定勾选 · 返回回到上级"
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

private val RailItemShape = RoundedCornerShape(13.dp)
private val StatusBannerShape = RoundedCornerShape(8.dp)
private val SettingsHeaderShape = RoundedCornerShape(14.dp)
private val SettingsIconBoxShape = RoundedCornerShape(9.dp)
private val RailIndicatorShape = RoundedCornerShape(2.dp)
private val LicenseReaderShape = RoundedCornerShape(12.dp)

private val STARTUP_PAGE_OPTIONS = listOf("首页推荐", "谁在看", "收藏")
private val METADATA_LANG_OPTIONS = listOf("zh", "en", "ja")
private val SUBTITLE_SIZE_OPTIONS = listOf("小", "标准", "大", "特大")
private val BUFFER_MODE_OPTIONS = listOf("自动", "标准", "高码率大缓冲", "自定义")
private val BUFFER_DURATION_OPTIONS = listOf(15, 30, 50, 90, 120, 180)
private val BUFFER_MEMORY_OPTIONS = listOf(32, 64, 96, 128, 160, 192, 256)
private val SUBTITLE_POS_OPTIONS = listOf("底部", "标准", "偏高")
private val SUBTITLE_COLOR_OPTIONS = listOf("白色", "黄色", "浅灰")
private val SEEK_STEP_OPTIONS = listOf(10_000L, 15_000L, 30_000L, 60_000L)
private val SEEK_DELAY_OPTIONS = listOf(0, 1, 3, 5, 8)
private val INTRO_BEHAVIOR_OPTIONS = listOf("自动跳过", "仅提示", "关闭")
private val DANMAKU_OPACITY_OPTIONS = listOf(0.2f, 0.4f, 0.6f, 0.8f, 1.0f)
private val DANMAKU_FONT_OPTIONS = listOf("小", "标准", "大")
private val DANMAKU_SPEED_OPTIONS = listOf("0.75×", "1×", "1.25×", "1.5×")
private val DANMAKU_AREA_OPTIONS = listOf("1/4 屏", "半屏", "3/4 屏", "全屏")
private val LIBRARY_SORT_OPTIONS = listOf("添加日期", "名称", "年份", "时长")
private val SEARCH_SOURCE_POOL = listOf("媒体库", "TMDB")
private val VIDEO_VERSION_PRESETS = listOf(
    "影院发烧" to "优先 4K · DV · 无损源码 7.1 · 最高码率",
    "均衡高画质" to "优先 4K · 杜比 5.1 · 码率 ≤30 Mbps",
    "电视兼容优先" to "避开 DV · 兼容音轨 5.1 · ≤30 Mbps",
    "流畅省流" to "封顶 1080p · SDR · 兼容音轨 · ≤8 Mbps",
)
private val INTRO_SOURCE_OPTIONS = listOf(
    "本地手动" to "默认启用 · 播放页手动标记（国产剧按季自动沿用，最高优先级）",
    "服务器标记" to "默认启用 · Emby MarkerType / Jellyfin MediaSegments 音频指纹",
    "内嵌章节" to "默认启用 · MKV/MP4 章节名及 ASS 歌词 OP/ED 样式自动识别",
    "TheIntroDB" to "默认启用 · 公开免登录众包库（欧美剧 / 电影 OP/ED/前情/预告）",
    "AniSkip" to "默认启用 · 公开免登录番剧跳过库（自动经 AniList 换算 MAL ID）",
    "TheOtherDB" to "可选社区补充源 · 第三方时间轴数据库（默认关闭）",
    "Seekr" to "可选第三方补充源 · 按文件指纹匹配跳过点（默认关闭）",
)
private val DANMAKU_SOURCE_OPTIONS = listOf(
    "弹弹play" to "弹弹play 开放平台 API（标准 v2 协议，需自备或配置应用凭据）",
    "自定义" to "自建弹弹play v2/v3 兼容服务（填写下方根地址后生效）",
    "仅本地" to "读取影片同目录、应用 danmaku 目录或服务端外挂 XML 弹幕",
)
private val SUBTITLE_LANG_OPTIONS = listOf(
    "简体中文" to "优先匹配简中 / CHS 字幕轨",
    "双语" to "优先匹配简英 / 繁英双语字幕",
    "繁体中文" to "优先匹配繁中 / CHT / Big5 字幕轨",
    "英文" to "优先匹配 English 字幕轨",
)
private val HOME_REC_COMMON_EXCLUDES = listOf("恐怖", "惊悚", "动画", "纪录片", "儿童", "R", "TV-MA", "PG-13")

@Composable
private fun SettingsStatusBanner(text: String, accent: Color) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp)
            .clip(StatusBannerShape)
            .background(accent.copy(alpha = 0.12f))
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = accent,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CategoryRailItem(
    category: SettingsCategory,
    selected: Boolean,
    enabled: Boolean = true,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val showFocused = focused && enabled && selected
    val scaleState = animateFloatAsState(
        targetValue = if (showFocused) 1.025f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 700f),
        label = "railItemScale",
    )
    val bgState = animateColorAsState(
        targetValue = when {
            showFocused -> SettingsDeckPalette.RowFocusBg
            selected -> CineArkSurfaceElevated
            else -> Color.Transparent
        },
        animationSpec = tween(130),
        label = "railItemBg",
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.45f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(RailItemShape)
            .drawBehind { drawRect(bgState.value) }
            .border(
                width = 1.dp,
                color = when {
                    showFocused -> Color.Transparent
                    selected -> category.accent.copy(alpha = 0.36f)
                    else -> Color.Transparent
                },
                shape = RailItemShape,
            )
            .focusProperties { canFocus = enabled }
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused && enabled) onFocus()
            }
            .clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 10.dp, vertical = 9.dp),
    ) {
        if (selected && !showFocused) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .width(3.dp)
                    .height(22.dp)
                    .clip(RailIndicatorShape)
                    .background(category.accent),
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = if (selected && !showFocused) 7.dp else 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(SettingsIconBoxShape)
                    .background(
                        when {
                            showFocused -> SettingsDeckPalette.ChipFocusBg
                            selected -> category.accent.copy(alpha = 0.18f)
                            else -> CineArkGlassHighlight
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = category.icon,
                    contentDescription = null,
                    tint = when {
                        showFocused -> SettingsDeckPalette.RowFocusText
                        selected -> category.accent
                        else -> SettingsDeckPalette.TextSecondary
                    },
                    modifier = Modifier.size(16.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = category.label,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (selected || showFocused) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (showFocused) SettingsDeckPalette.RowFocusText else SettingsDeckPalette.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = category.subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (showFocused) SettingsDeckPalette.RowFocusSubText else SettingsDeckPalette.TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

// —— 6 大分类内容区（全部仅展示真实已接线的设置项）——

@Composable
private fun DisplayVisualContent(
    s: AppSettingsStore.Settings,
    store: AppSettingsStore?,
    accent: Color,
    railFocus: FocusRequester,
    recFilterFocus: FocusRequester,
    ratingSourcesFocus: FocusRequester,
    onInspect: (SettingInspectorInfo) -> Unit,
    onOpenRecFilter: () -> Unit,
    onOpenRatingSources: () -> Unit,
) {
    SettingsSectionCard("启动与首页", accent, onInspect, railFocus) {
        stepper(
            label = "启动页面",
            options = STARTUP_PAGE_OPTIONS,
            current = s.startupPage,
            description = "控制 CineArk 启动并加载账号后的默认首屏入口。",
            onSelect = { store?.setStartupPage(it) },
        )
        toggle(
            label = "隐藏首页推荐",
            subtitle = "关闭顶部每日推荐与猜你喜欢栏",
            checked = s.hideHomeRecommendations,
            description = "开启后首页直接聚焦媒体库与继续观看，界面更克制紧凑。",
            onBadge = "已隐藏",
            offBadge = "显示",
            onChange = { store?.setHideHomeRecommendations(it) },
        )
        drill(
            label = "首页推荐过滤",
            summary = formatHomeRecSummary(s.homeRecFilter),
            badgeText = "筛选",
            description = "按内容类型（电影/剧集）、指定媒体库或分级标签屏蔽不希望出现的推荐条目。",
            hint = "确定进入多选筛选",
            modifier = Modifier.focusRequester(recFilterFocus),
            onClick = onOpenRecFilter,
        )
    }

    SettingsSectionCard("海报与焦点质感", accent, onInspect, railFocus) {
        toggle(
            label = "横版海报",
            subtitle = "在支持的媒体行切换为 16:9 横图卡片",
            checked = s.landscapePoster,
            description = "在宽屏电视上展示更多剧照构图；关闭则采用经典 2:3 竖版海报。",
            onBadge = "16:9 横版",
            offBadge = "2:3 竖版",
            onChange = { store?.setLandscapePoster(it) },
        )
        toggle(
            label = "观看状态角标",
            subtitle = "在右上角显示已看/未看集数角标",
            checked = s.showCardWatchIndicators,
            description = "快速识别尚未看完的剧集集数与已完成标记。",
            onBadge = "显示",
            offBadge = "隐藏",
            onChange = { store?.setShowCardWatchIndicators(it) },
        )
        toggle(
            label = "卡片评分角标",
            subtitle = "在右下角显示媒体库/榜单自带评分",
            checked = s.showCardRatings,
            description = "浏览海报墙时在右下角显示评分：媒体库卡片取服务器自带社区评分，公共榜单与搜索结果取原站评分，不受下方「评分来源」多选影响。",
            onBadge = "显示",
            offBadge = "隐藏",
            onChange = { store?.setShowCardRatings(it) },
        )
        val enabledRatingCount = AppSettingsStore.parseRatingSources(s.ratingSources).size
        drill(
            label = "评分来源",
            summary = formatRatingSourcesSummary(s.ratingSources),
            badgeText = "$enabledRatingCount/${AppSettingsStore.ALL_RATING_SOURCES.size}",
            description = "默认启用 TMDB、Bangumi 与媒体库评分；豆瓣、IMDb、烂番茄为可选第三方源（未勾选不发起网络请求）。不影响卡片角标。",
            modifier = Modifier.focusRequester(ratingSourcesFocus),
            onClick = onOpenRatingSources,
        )
        toggle(
            label = "卡片环境光晕",
            subtitle = "聚焦卡片时按封面主色柔和晕染",
            checked = s.cardGlowEnabled,
            description = "自动提取海报主色并在聚焦卡片四周投射影院氛围光。",
            onChange = { store?.setCardGlowEnabled(it) },
        )
        toggle(
            label = "聚焦边框呼吸",
            subtitle = "选中白框呈柔和明暗呼吸效果",
            checked = s.cardBorderBreathingEnabled,
            description = "开启时聚焦白框微微呼吸；关闭则保持恒定高对比度描边。",
            offBadge = "恒亮",
            onChange = { store?.setCardBorderBreathingEnabled(it) },
        )
        toggle(
            label = "焦点自由移动",
            subtitle = "列表滚动时不强制将焦点锁在左侧",
            checked = s.expUnpinLeftFocus,
            description = "横向浏览首页或搜索结果时允许焦点停留在自然位置，不再强制左对齐。",
            onBadge = "自由",
            offBadge = "锁定左侧",
            onChange = { store?.setExpUnpinLeftFocus(it) },
        )
    }

    SettingsSectionCard("语言与元数据", accent, onInspect, railFocus) {
        stepper(
            label = "元数据语言",
            options = METADATA_LANG_OPTIONS,
            current = s.preferredMetadataLang,
            valueLabel = ::formatMetadataLangLabel,
            description = "优先请求的 TMDb 影片标题、简介和海报语言。",
            onSelect = { store?.setPreferredMetadataLang(it) },
        )
    }
}

@Composable
private fun PlaybackDecodeContent(
    s: AppSettingsStore.Settings,
    store: AppSettingsStore?,
    accent: Color,
    railFocus: FocusRequester,
    videoVersionFocus: FocusRequester,
    preferredSubtitlesFocus: FocusRequester,
    onInspect: (SettingInspectorInfo) -> Unit,
    onOpenVideoVersionPolicy: () -> Unit,
    onOpenPreferredSubtitles: () -> Unit,
) {
    SettingsSectionCard("画质与音频解码", accent, onInspect, railFocus) {
        drill(
            label = "默认视频版本",
            summary = formatVideoVersionRuleSummary(s),
            badgeText = "多维策略",
            description = "仅在片源存在多版本时，按分辨率 / DV·HDR·SDR / 音频 / 声道 / 码率优先规则自动选流。",
            hint = "确定配置预设与多维规则",
            modifier = Modifier.focusRequester(videoVersionFocus),
            onClick = onOpenVideoVersionPolicy,
        )
        toggle(
            label = "优先 FFmpeg 音频解码",
            subtitle = "改善 DTS / TrueHD / FLAC 等音轨兼容性",
            checked = s.ffmpegAudioDecode,
            description = "启用内置 FFmpeg 音频解码器处理电视系统硬解不支持的音频格式。",
            onBadge = "FFmpeg 优先",
            offBadge = "系统默认",
            onChange = { store?.setFfmpegAudioDecode(it) },
        )
    }

    SettingsSectionCard("播放缓冲与预读", accent, onInspect, railFocus) {
        stepper(
            label = "缓冲策略",
            options = BUFFER_MODE_OPTIONS,
            current = s.playbackBufferMode,
            description = "自动按码率与设备内存动态分配；选择「自定义」或手动调节下方参数即可精确控制缓冲时长与内存。",
            onSelect = { store?.applyPlaybackBufferPreset(it) },
        )
        stepper(
            label = "缓冲时长",
            options = BUFFER_DURATION_OPTIONS,
            current = s.customBufferDurationSec,
            valueLabel = { "${it} 秒" },
            description = "调整后自动切换为「自定义」，决定播放器前向最大缓冲目标与卡顿后恢复缓冲阈值（仅内存，绝不落盘）。",
            onSelect = { store?.setCustomBufferDurationSec(it) },
        )
        stepper(
            label = "可用缓冲内存",
            options = BUFFER_MEMORY_OPTIONS,
            current = s.customBufferMemoryMb,
            valueLabel = { "${it} MB" },
            description = "调整后自动切换为「自定义」，在 ExoPlayer 堆内存与堆外预读环形缓冲之间安全拆分，并按电视物理内存封顶防 OOM。",
            onSelect = { store?.setCustomBufferMemoryMb(it) },
        )
        toggle(
            label = "单连接堆外预读",
            subtitle = "单 TCP 连接纯内存预读，绝不落盘，兼容禁下载 Emby 服",
            checked = s.readAheadEnabled,
            description = "开启后使用唯一 HTTP 连接向堆外 DirectByteBuffer 顺序预读，填满即停不触发并发下载；若低内存设备偶发回收可关闭。",
            onBadge = "已开启",
            offBadge = "已关闭",
            onChange = { store?.setReadAheadEnabled(it) },
        )
    }

    SettingsSectionCard("字幕偏好与样式", accent, onInspect, railFocus) {
        toggle(
            label = "默认开启字幕",
            subtitle = "起播时自动挂载匹配的字幕轨道",
            checked = s.subtitleEnabled,
            description = "控制影片开始播放时是否默认显示字幕；右侧画框实时预览。",
            onChange = { store?.setSubtitleEnabled(it) },
        )
        drill(
            label = "首选字幕版本",
            summary = formatSubtitlePrefSummary(s.preferredSubtitleVersion),
            badgeText = "多选",
            description = "设置起播时自动匹配的字幕语言优先级（简中/双语/繁中/英文）。",
            modifier = Modifier.focusRequester(preferredSubtitlesFocus),
            onClick = onOpenPreferredSubtitles,
        )
        stepper(
            label = "字幕字号",
            options = SUBTITLE_SIZE_OPTIONS,
            current = s.subtitleSize,
            description = "按观影距离调整播放器字幕大小，右侧画框同步变化。",
            onSelect = { store?.setSubtitleSize(it) },
        )
        stepper(
            label = "字幕位置",
            options = SUBTITLE_POS_OPTIONS,
            current = s.subtitlePosition,
            description = "调节字幕相对屏幕底部的抬升高度。",
            onSelect = { store?.setSubtitlePosition(it) },
        )
        stepper(
            label = "字幕颜色",
            options = SUBTITLE_COLOR_OPTIONS,
            current = s.subtitleColor,
            description = "选择暗场或高亮画面下更舒适的字幕前景色。",
            onSelect = { store?.setSubtitleColor(it) },
        )
    }
}

@Composable
private fun ControlsSkipContent(
    s: AppSettingsStore.Settings,
    store: AppSettingsStore?,
    accent: Color,
    railFocus: FocusRequester,
    introSourcesFocus: FocusRequester,
    onInspect: (SettingInspectorInfo) -> Unit,
    onOpenIntroSources: () -> Unit,
) {
    SettingsSectionCard("进度跳转与标记", accent, onInspect, railFocus) {
        stepper(
            label = "快进 / 快退步长",
            options = SEEK_STEP_OPTIONS,
            current = s.seekStepMs,
            valueLabel = { "${it / 1000L} 秒" },
            description = "播放时按遥控器左右键单次跳转的时长。",
            onSelect = { store?.setSeekStepMs(it) },
        )
        stepper(
            label = "跳转确认延迟",
            options = SEEK_DELAY_OPTIONS,
            current = s.seekDelaySec,
            valueLabel = ::formatSeekDelayLabel,
            description = "连续点按快进/快退时的缓冲等待时间，避免频繁触发重新缓冲。",
            onSelect = { store?.setSeekDelaySec(it) },
        )
        toggle(
            label = "进度条标记片头尾",
            subtitle = "在播放器进度条上高亮 OP 与 ED 区间",
            checked = s.markIntroOnBar,
            description = "拖动进度条时显示绿色 OP 与琥珀色 ED 区间提示，见右侧预览。",
            onBadge = "显示",
            offBadge = "隐藏",
            onChange = { store?.setMarkIntroOnBar(it) },
        )
        toggle(
            label = "返回键二次确认退出",
            subtitle = "播放时需 2 秒内连按两次返回键才退出播放器",
            checked = s.doubleBackToExitPlayer,
            description = "开启后在纯净播放画面按返回键会先弹出确认提示，防止追剧时误触退出。",
            onChange = { store?.setDoubleBackToExitPlayer(it) },
        )
    }

    SettingsSectionCard("片头片尾自动跳过", accent, onInspect, railFocus) {
        stepper(
            label = "跳过行为",
            options = INTRO_BEHAVIOR_OPTIONS,
            current = s.introSkipBehavior,
            description = "检测到片头或片尾区间时的默认响应策略，并与片头开关自动同步。",
            onSelect = { next ->
                store?.setIntroSkipBehavior(next)
                if (next == "关闭") store?.setSkipIntro(false)
                else if (next == "自动跳过") store?.setSkipIntro(true)
            },
        )
        toggle(
            label = "自动跳过片头",
            subtitle = "进入 OP 时间段后自动跳转至正片",
            checked = s.skipIntro,
            description = "追剧时自动略过已识别的片头片段。",
            onChange = { store?.setSkipIntro(it) },
        )
        toggle(
            label = "自动跳过片尾",
            subtitle = "进入 ED 时间段后准备切换下一集",
            checked = s.skipOutro,
            description = "识别片尾演职员区间后自动跳过或进入连播。",
            onChange = { store?.setSkipOutro(it) },
        )
        val enabledIntroCount = AppSettingsStore.parseTokens(s.introDataSource).size
        drill(
            label = "片头片尾数据来源",
            summary = formatIntroSourceSummary(s.introDataSource),
            badgeText = "$enabledIntroCount/${AppSettingsStore.ALL_INTRO_SOURCES.size}",
            description = "默认启用本地手动、服务器标记、内嵌章节、TheIntroDB 与 AniSkip；TheOtherDB 与 Seekr 为可选补充源，按需勾选开启。",
            modifier = Modifier.focusRequester(introSourcesFocus),
            onClick = onOpenIntroSources,
        )
    }
}

@Composable
private fun DanmakuContent(
    s: AppSettingsStore.Settings,
    store: AppSettingsStore?,
    accent: Color,
    railFocus: FocusRequester,
    danmakuSourcesFocus: FocusRequester,
    onInspect: (SettingInspectorInfo) -> Unit,
    onOpenDanmakuSources: () -> Unit,
) {
    SettingsSectionCard("弹幕控制与数据源", accent, onInspect, railFocus) {
        toggle(
            label = "启用弹幕",
            subtitle = "弹幕功能总开关，右侧画布实时联动",
            checked = s.danmakuEnabled,
            description = "关闭后播放器不会加载或渲染任何弹幕层。",
            onChange = { store?.setDanmakuEnabled(it) },
        )
        toggle(
            label = "自动启用弹幕",
            subtitle = "影片起播且匹配到弹幕时自动打开",
            checked = s.danmakuAutoEnable,
            description = "匹配成功时无需手动开启，适合追番和重温经典。",
            onBadge = "自动",
            offBadge = "手动",
            onChange = { store?.setDanmakuAutoEnable(it) },
        )
        toggle(
            label = "记住弹幕选择",
            subtitle = "沿用上次手动开关弹幕的偏好",
            checked = s.danmakuRememberChoice,
            description = "在播放页手动开启或关闭弹幕后，下次播放沿用相同状态。",
            onChange = { store?.setDanmakuRememberChoice(it) },
        )
        val dmCount = AppSettingsStore.parseDanmakuSources(s.danmakuSource).size
        drill(
            label = "弹幕源与自定义地址",
            summary = formatDanmakuSourceSummary(s.danmakuSource, s.danmakuCustomUrl),
            badgeText = "$dmCount/${AppSettingsStore.ALL_DANMAKU_SOURCES.size}",
            description = "多选弹弹play 开放 API、自建弹弹兼容服务或本地同目录 / 服务端外挂 XML 弹幕。",
            hint = "确定进入配置",
            modifier = Modifier.focusRequester(danmakuSourcesFocus),
            onClick = onOpenDanmakuSources,
        )
    }

    SettingsSectionCard("弹幕画面样式", accent, onInspect, railFocus) {
        val closestOpacity = DANMAKU_OPACITY_OPTIONS.minByOrNull { abs(it - s.danmakuOpacity) } ?: 1.0f
        stepper(
            label = "弹幕不透明度",
            options = DANMAKU_OPACITY_OPTIONS,
            current = closestOpacity,
            valueLabel = { "${(it * 100).toInt()}%" },
            description = "降低不透明度可减少对电影画面的遮挡，右侧画布实时展示效果。",
            onSelect = { store?.setDanmakuOpacity(it) },
        )
        stepper(
            label = "弹幕字号",
            options = DANMAKU_FONT_OPTIONS,
            current = s.danmakuFontSize,
            description = "调整电视大屏上的弹幕阅读舒适度。",
            onSelect = { store?.setDanmakuFontSize(it) },
        )
        stepper(
            label = "弹幕滚动速度",
            options = DANMAKU_SPEED_OPTIONS,
            current = s.danmakuSpeed,
            description = "调节横向滚动弹幕穿过屏幕的速度倍率。",
            onSelect = { store?.setDanmakuSpeed(it) },
        )
        stepper(
            label = "弹幕显示区域",
            options = DANMAKU_AREA_OPTIONS,
            current = s.danmakuArea,
            description = "限制弹幕仅在画面上方指定区域滚动，避免挡住底部字幕。",
            onSelect = { store?.setDanmakuArea(it) },
        )
    }
}

@Composable
private fun LibraryServicesContent(
    s: AppSettingsStore.Settings,
    store: AppSettingsStore?,
    accent: Color,
    railFocus: FocusRequester,
    searchSourceFocus: FocusRequester,
    homeChartLayoutsFocus: FocusRequester,
    tmdbStatus: String?,
    onTestTmdb: () -> Unit,
    onInspect: (SettingInspectorInfo) -> Unit,
    onOpenSearchSource: () -> Unit,
    onOpenHomeChartLayouts: () -> Unit,
) {
    SettingsSectionCard("媒体库与搜索", accent, onInspect, railFocus) {
        stepper(
            label = "默认排序方式",
            options = LIBRARY_SORT_OPTIONS,
            current = s.libraryDefaultSort,
            description = "进入媒体库分类页时默认采用的影片排列顺序。",
            onSelect = { store?.setLibraryDefaultSort(it) },
        )
        toggle(
            label = "跨服务器搜索",
            subtitle = "同时检索所有已添加的 Emby / Jellyfin 账号",
            checked = s.crossServerSearch,
            description = "开启后输入关键词会聚合多个媒体服务器的匹配结果。",
            onBadge = "多服聚合",
            offBadge = "仅当前服",
            onChange = { store?.setCrossServerSearch(it) },
        )
        drill(
            label = "搜索来源",
            summary = formatSearchSourceSummary(s.searchSource),
            badgeText = "多选",
            description = "勾选是否同时在本地媒体库与 TMDb 外部资料中检索。",
            modifier = Modifier.focusRequester(searchSourceFocus),
            onClick = onOpenSearchSource,
        )
        toggle(
            label = "首页影视榜单",
            subtitle = "默认关闭；开启后请求 TMDB / 豆瓣公开榜单接口",
            checked = s.homeRankings,
            description = "默认关闭以减少不必要的外部网络请求；手动开启后将在首页呈现来自 TMDB / 豆瓣公开接口的热门电影、剧集与高分榜单发现区。",
            onBadge = "显示",
            offBadge = "隐藏",
            onChange = { store?.setHomeRankings(it) },
        )
        drill(
            label = "榜单卡片版式",
            summary = formatHomeChartLayoutsSummary(s.homeChartLayouts),
            badgeText = formatHomeChartLayoutsBadge(s.homeChartLayouts, s.homeRankings),
            description = "为首页 6 个公共影视榜单配置横版 16:9 / 竖版 2:3 卡片样式，支持快捷预设与单榜微调；开启「首页影视榜单」后即时生效。",
            hint = "确定进入版式设置",
            modifier = Modifier.focusRequester(homeChartLayoutsFocus),
            onClick = onOpenHomeChartLayouts,
        )
        toggle(
            label = "媒体后台预取",
            subtitle = "提前预拉取详情与海报加速打开速度",
            checked = s.mediaPrefetch,
            description = "在闲置时预取常用影片信息，提升遥控器浏览流畅度。",
            onChange = { store?.setMediaPrefetch(it) },
        )
    }

    SettingsSectionCard(title = "TMDb 元数据服务", accent = accent) {
        var keyInput by remember(s.tmdbApiKey) { mutableStateOf(s.tmdbApiKey) }
        var savedHint by remember { mutableStateOf<String?>(null) }

        SettingsDeferredTextField(
            value = keyInput,
            onValueChange = {
                keyInput = it
                savedHint = null
            },
            label = "TMDb API Key / Bearer Token",
            placeholder = "留空则使用内置 Key 或维基兜底",
            accent = accent,
            leftFocusTarget = railFocus,
            onDoneCommit = {
                store?.setTmdbApiKey(keyInput)
                savedHint = if (keyInput.trim().isBlank()) "已清空" else "已保存"
            },
            onFocusInspect = {
                onInspect(
                    SettingInspectorInfo(
                        section = "TMDb 元数据服务",
                        title = "TMDb API 密钥",
                        description = "填写个人 TMDb API Key 或 Bearer Token 可获得更稳定的刮削与高清图。",
                        valueBadge = if (s.tmdbApiKey.isNotBlank()) "已配置" else "未配置",
                        hint = "确定呼出输入法 · ← 返回分类",
                    ),
                )
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 2.dp),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SettingCompactActionButton(
                label = "保存 API Key",
                badge = savedHint ?: if (s.tmdbApiKey.isNotBlank()) "已存" else null,
                icon = Icons.Rounded.Save,
                accent = accent,
                primary = true,
                leftFocusTarget = railFocus,
                modifier = Modifier.weight(1f),
                inspector = SettingInspectorInfo(
                    section = "TMDb 元数据服务",
                    title = "保存 API Key",
                    description = "将当前输入的 Key 持久化到本机设置存储。",
                    valueBadge = savedHint ?: if (s.tmdbApiKey.isNotBlank()) "已配置" else "未配置",
                ),
                onInspect = onInspect,
                onClick = {
                    store?.setTmdbApiKey(keyInput)
                    savedHint = if (keyInput.trim().isBlank()) "已清空" else "已保存"
                },
            )
            SettingCompactActionButton(
                label = "测试连接",
                icon = Icons.Rounded.WifiFind,
                accent = accent,
                primary = false,
                modifier = Modifier.weight(1f),
                inspector = SettingInspectorInfo(
                    section = "TMDb 元数据服务",
                    title = "测试连接",
                    description = "自动保存当前输入并立即探测 TMDb 接口连通性。",
                    valueBadge = tmdbStatus ?: "待测试",
                    hint = "确定发起测试 · ← 返回保存",
                ),
                onInspect = onInspect,
                onClick = {
                    store?.setTmdbApiKey(keyInput)
                    onTestTmdb()
                },
            )
        }
        if (!tmdbStatus.isNullOrBlank()) {
            SettingsStatusBanner(text = tmdbStatus, accent = accent)
        }
        SettingInfoStrip(
            items = listOf(
                "API 地址" to "api.themoviedb.org/3",
                "图片节点" to "image.tmdb.org",
            ),
        )
    }
}

@Composable
private fun DataAboutContent(
    settings: AppSettingsStore.Settings,
    store: AppSettingsStore?,
    accent: Color,
    railFocus: FocusRequester,
    backupStatus: String?,
    localBackupExists: Boolean,
    cacheStatus: String?,
    updateStatus: String?,
    licensesFocus: FocusRequester,
    onOpenLicenses: () -> Unit,
    onQrDownloadBackup: () -> Unit,
    onQrRestoreBackup: () -> Unit,
    onExportBackup: () -> Unit,
    onRestoreBackup: () -> Unit,
    onClearCache: () -> Unit,
    onCheckUpdate: () -> Unit,
    onInspect: (SettingInspectorInfo) -> Unit,
) {
    val showQrBackup = resolveShouldShowQrLogin(LocalArkUiProfile.current)
    SettingsSectionCard("备份与恢复", accent, onInspect, railFocus) {
        if (showQrBackup) {
            action(
                label = "手机扫码下载备份",
                subtitle = "生成局域网二维码，手机扫码保存 JSON",
                icon = Icons.Rounded.QrCode2,
                description = "在同一局域网下用手机扫码下载包含服务器账号与应用设置的备份文件。",
                hint = "确定展示二维码",
                onClick = onQrDownloadBackup,
            )
            action(
                label = "手机扫码上传恢复",
                subtitle = "手机上传备份并在电视端二次确认",
                icon = Icons.Rounded.UploadFile,
                description = "校验备份文件后须经电视端确认才会覆盖现有账号与设置。",
                hint = "确定展示二维码",
                onClick = onQrRestoreBackup,
            )
        }
        action(
            label = "导出到本机文件",
            subtitle = "写入 cineark-backup.json",
            icon = Icons.Rounded.Save,
            description = "直接将账号与设置导出到应用本机存储目录（不含播放进度）。",
            hint = "确定立即导出",
            onClick = onExportBackup,
        )
        action(
            label = "从本机文件恢复",
            subtitle = "读取 cineark-backup.json 恢复数据",
            icon = Icons.Rounded.FolderOpen,
            statusTag = if (localBackupExists) "已有备份" else "无文件",
            statusHighlight = localBackupExists,
            description = "备份包含服务器 Token，请妥善保管；恢复不会影响播放缓存。",
            valueBadge = if (localBackupExists) "已找到本机文件" else "未检测到文件",
            hint = "确定发起恢复",
            onClick = onRestoreBackup,
        )
        if (!backupStatus.isNullOrBlank()) {
            SettingsStatusBanner(text = backupStatus, accent = accent)
        }
    }

    SettingsSectionCard("媒体缓存", accent, onInspect, railFocus) {
        action(
            label = "清除本地缓存",
            subtitle = "清理元数据、弹幕、海报图片与缩略图缓存，不影响账号、设置与观影记录",
            icon = Icons.Rounded.CleaningServices,
            statusTag = cacheStatus ?: "清理",
            description = "清空已缓存的外部元数据、在线弹幕、海报图片、首页快照与 BIF 缩略图，下次浏览时按需重建。",
            valueBadge = cacheStatus ?: "待清理",
            hint = "确定立即清理",
            onClick = onClearCache,
        )
    }

    SettingsSectionCard("应用更新与关于", accent, onInspect, railFocus) {
        toggle(
            label = "启动自动检查更新",
            subtitle = "冷启动后静默检查 GitHub Releases 最新正式版",
            checked = settings.autoCheckUpdate,
            description = "开启后启动时在后台静默检查 CineArkApp/CineArk GitHub Releases 是否有新版本。",
            onBadge = "已开启",
            offBadge = "已关闭",
            onChange = { store?.setAutoCheckUpdate(it) },
        )
        action(
            label = "检查应用更新",
            subtitle = updateStatus ?: "通过 GitHub Releases 检查 CineArkApp/CineArk 最新版本",
            icon = Icons.Rounded.SystemUpdate,
            statusTag = if (updateStatus.isNullOrBlank()) "检查" else null,
            description = "连接 GitHub Releases (CineArkApp/CineArk) 自动匹配当前设备 ABI 并校验 SHA-256 后下载安装。",
            valueBadge = updateStatus ?: "点击检查",
            hint = "确定立即检查",
            onClick = onCheckUpdate,
        )
        action(
            label = "开源许可与声明",
            subtitle = "GNU GPL v3.0 与第三方开源组件致谢",
            icon = Icons.Rounded.Description,
            statusTag = "GPL-3.0",
            description = "查看 CineArk 所采用的 GNU GPL v3.0 开源协议，以及 Media3、FFmpeg、libass、Compose 等第三方开源组件声明。",
            valueBadge = "GPL-3.0",
            hint = "确定查看完整声明",
            modifier = Modifier.focusRequester(licensesFocus),
            onClick = onOpenLicenses,
        )
        val crashContext = LocalContext.current
        val latestCrashFile = remember(crashContext) {
            app.cineark.tv.core.crash.CrashHandler.latestCrashFile(crashContext)
        }
        action(
            label = "最近崩溃日志",
            subtitle = if (latestCrashFile != null) "检测到上次异常退出记录，点击查看并复制完整堆栈" else "暂无本地崩溃记录",
            icon = Icons.Rounded.Description,
            statusTag = if (latestCrashFile != null) "可查看" else "正常",
            statusHighlight = latestCrashFile != null,
            description = "发生异常退出时自动保存在本机 crashes/latest.json，打开后可一键复制堆栈用于排查。",
            valueBadge = if (latestCrashFile != null) "已记录" else "无记录",
            hint = if (latestCrashFile != null) "点击查看日志" else "当前运行正常",
            onClick = {
                if (latestCrashFile != null) {
                    runCatching {
                        crashContext.startActivity(
                            android.content.Intent(
                                crashContext,
                                app.cineark.tv.core.crash.CrashReportActivity::class.java,
                            ).putExtra(
                                app.cineark.tv.core.crash.CrashHandler.EXTRA_CRASH_FILE,
                                latestCrashFile.absolutePath,
                            ),
                        )
                    }
                }
            },
        )
        SettingInfoStrip(
            items = listOf(
                "当前版本" to "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                "项目标识" to BuildConfig.APPLICATION_ID,
                "开源协议" to "GPL-3.0",
            ),
        )
    }
}

internal typealias DeferredInputPhase = TvDeferredInputPhase

internal fun deferredContainerCanFocus(phase: DeferredInputPhase): Boolean =
    tvDeferredContainerCanFocus(phase)

internal fun deferredContainerUsesLeftRail(phase: DeferredInputPhase): Boolean =
    tvDeferredContainerUsesLeftRail(phase)

/** 设置页两段式输入框：复用统一四阶段零空窗 [TvDeferredTextField]。 */
@Composable
private fun SettingsDeferredTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    accent: Color,
    leftFocusTarget: FocusRequester? = null,
    onFocusInspect: (() -> Unit)? = null,
    onDoneCommit: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    ArkTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        label = label,
        labelInside = false,
        placeholder = placeholder,
        textStyle = MaterialTheme.typography.bodyMedium,
        textColor = SettingsDeckPalette.TextPrimary,
        placeholderColor = SettingsDeckPalette.TextMuted,
        labelDefaultColor = SettingsDeckPalette.TextSecondary,
        hintColor = accent,
        cursorColor = accent,
        containerBgDefault = CineArkBg,
        containerBgFocused = CineArkBg,
        borderDefault = CineArkGlassBorderStrong,
        borderFocused = accent,
        borderWidthDefault = 1.dp,
        borderWidthFocused = 2.dp,
        cornerRadius = 10.dp,
        height = 48.dp,
        contentPadding = PaddingValues(horizontal = 14.dp),
        horizontalSpacing = 10.dp,
        leftFocusTarget = leftFocusTarget,
        onFocusChanged = { focused -> if (focused) onFocusInspect?.invoke() },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDoneCommit() }),
    )
}

// —— 升级版多选下钻子页（Material 矢量勾选 + 返回焦点还原）——

@Composable
private fun SettingsMultiSelectSubPage(
    subPage: SettingsSubPage,
    category: SettingsCategory,
    s: AppSettingsStore.Settings,
    store: AppSettingsStore?,
    libraryViews: List<MediaLibraryView>,
    onInspect: (SettingInspectorInfo) -> Unit,
    onBackToParent: () -> Unit,
) {
    val accent = category.accent
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(subPage) { runCatching { firstFocus.requestFocus() } }

    when (subPage) {
        SettingsSubPage.RATING_SOURCES -> {
            SettingsSectionCard(
                title = "评分来源（默认启用 TMDB / Bangumi / 媒体库，其余按需开启）",
                accent = accent,
                onInspect = onInspect,
                inspectorSection = subPage.title,
            ) {
                val all = remember(s.tmdbApiKey) {
                    listOf(
                        "豆瓣" to "可选第三方源 · 公开免登录，覆盖华语剧集/电影/动画（默认关闭）",
                        "IMDb" to "可选第三方源 · 公开免登录，覆盖全球影视与剧集（默认关闭）",
                        "TMDB" to if (s.tmdbApiKey.isNotBlank()) "默认启用 · 已配置 API Key，可拉取 TMDb 评分" else "默认启用 · 需在「媒体库与服务」配置 TMDB Key",
                        "烂番茄" to "可选第三方源 · 公开免登录，影评新鲜度百分比（默认关闭）",
                        "Bangumi" to "默认启用 · 公开免登录，仅对动画/番剧匹配",
                        "媒体库" to "默认启用 · Emby / Jellyfin 服务端自带社区评分与影评率",
                    )
                }
                val selected = AppSettingsStore.parseRatingSources(s.ratingSources)
                tokenMultiSelect(
                    items = all,
                    rawValue = s.ratingSources,
                    orderedPool = AppSettingsStore.ALL_RATING_SOURCES,
                    selectedCheck = { it in selected },
                    offBadge = "已隐藏",
                    hint = "确定勾选 · 返回立即生效",
                    firstItemFocusRequester = firstFocus,
                    onCommit = { store?.setRatingSources(it) },
                )
            }
        }
        SettingsSubPage.VIDEO_VERSION_POLICY -> {
            val isTvProfile = LocalArkUiProfile.current.isTv
            SettingsSectionCard("快捷预设（仅作用于多版本片源）", accent, onInspect, inspectorSection = subPage.title) {
                VIDEO_VERSION_PRESETS.forEachIndexed { idx, (name, desc) ->
                    val displayName = if (!isTvProfile && name == "电视兼容优先") "兼容优先" else name
                    check(
                        label = displayName,
                        subtitle = desc,
                        checked = s.defaultVideoVersion == name,
                        onBadge = "当前预设",
                        offBadge = "点击套用",
                        hint = "确定套用预设 · 下方亦可精细微调",
                        modifier = if (idx == 0) Modifier.focusRequester(firstFocus) else Modifier,
                        onToggle = { store?.applyVideoVersionPreset(name) },
                    )
                }
            }
            SettingsSectionCard("多维度规则（任一调整自动切换为自定义）", accent, onInspect, inspectorSection = subPage.title) {
                stepper("分辨率偏好", VideoVersionRule.RES_OPTIONS, s.videoPrefResolution, "多版本片源时优先选择的清晰度上限或目标。") {
                    store?.setVideoPrefResolution(it)
                }
                stepper(
                    label = "动态范围（DV / HDR / SDR）",
                    options = VideoVersionRule.RANGE_OPTIONS,
                    current = s.videoPrefDynamicRange,
                    inspectorTitle = "动态范围",
                    description = "选「避开 DV」可防止不支持杜比视界的电视偏色。",
                ) { store?.setVideoPrefDynamicRange(it) }
                stepper("音频编码偏好", VideoVersionRule.AUDIO_CODEC_OPTIONS, s.videoPrefAudioCodec, "优先无损源码（TrueHD / DTS-HD）、杜比、DTS 或兼容音轨。") {
                    store?.setVideoPrefAudioCodec(it)
                }
                stepper("声道偏好", VideoVersionRule.AUDIO_CHANNEL_OPTIONS, s.videoPrefAudioChannels, "7.1/多声道优先（含 7.2/Atmos）、5.1 或 2.0 立体声。") {
                    store?.setVideoPrefAudioChannels(it)
                }
                stepper("码率策略", VideoVersionRule.BITRATE_OPTIONS, s.videoPrefBitrate, "上限档位会优先选择不超限的最高码率；全超限时选最低者。") {
                    store?.setVideoPrefBitrate(it)
                }
                stepper("冲突时优先维度", VideoVersionRule.PRIORITY_OPTIONS, s.videoPrefPriority, "当两个版本各有优劣时，决定哪个维度权重最高。") {
                    store?.setVideoPrefPriority(it)
                }
            }
        }
        SettingsSubPage.INTRO_SOURCES -> {
            SettingsSectionCard("片头片尾时间轴源（默认启用前 5 项，其余按需开启）", accent, onInspect, inspectorSection = subPage.title) {
                val selected = AppSettingsStore.parseTokens(s.introDataSource)
                tokenMultiSelect(
                    items = INTRO_SOURCE_OPTIONS,
                    rawValue = s.introDataSource,
                    selectedCheck = { name -> selected.any { it.equals(name, ignoreCase = true) } },
                    firstItemFocusRequester = firstFocus,
                    onCommit = { store?.setIntroDataSource(it) },
                )
            }
        }
        SettingsSubPage.DANMAKU_SOURCES -> {
            SettingsSectionCard("弹幕源（至少保留一项）", accent, onInspect, inspectorSection = subPage.title) {
                val selected = AppSettingsStore.parseTokens(s.danmakuSource)
                tokenMultiSelect(
                    items = DANMAKU_SOURCE_OPTIONS,
                    rawValue = s.danmakuSource,
                    requireAtLeastOne = true,
                    selectedCheck = { name -> selected.any { it.equals(name, ignoreCase = true) } },
                    firstItemFocusRequester = firstFocus,
                    onCommit = { store?.setDanmakuSource(it) },
                )
            }
            SettingsSectionCard("自定义弹幕服务地址", accent, onInspect, inspectorSection = subPage.title) {
                var customUrlInput by remember(s.danmakuCustomUrl) { mutableStateOf(s.danmakuCustomUrl) }
                var savedMsg by remember { mutableStateOf<String?>(null) }
                SettingsDeferredTextField(
                    value = customUrlInput,
                    onValueChange = {
                        customUrlInput = it
                        savedMsg = null
                    },
                    label = "自定义弹幕源地址（开启「自定义」时生效）",
                    placeholder = "https://your-danmaku-api.com",
                    accent = accent,
                    onDoneCommit = {
                        store?.setDanmakuCustomUrl(customUrlInput)
                        savedMsg = if (customUrlInput.trim().isBlank()) "已清空" else "已保存"
                    },
                    onFocusInspect = {
                        onInspect(
                            SettingInspectorInfo(
                                section = subPage.title,
                                title = "自定义弹幕源地址",
                                description = "填写自建弹幕服务根地址，勾选上方「自定义」弹幕源后生效。",
                                valueBadge = if (s.danmakuCustomUrl.isNotBlank()) "已填写" else "未填写",
                                hint = "确定呼出输入法 · 返回回到上级",
                            ),
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                )
                action(
                    label = "保存自定义弹幕地址",
                    subtitle = savedMsg ?: if (s.danmakuCustomUrl.isNotBlank()) s.danmakuCustomUrl else "未填写",
                    icon = Icons.Rounded.Save,
                    statusTag = savedMsg ?: if (s.danmakuCustomUrl.isNotBlank()) "已存" else null,
                    statusHighlight = savedMsg == "已保存",
                    description = "仅在上方勾选「自定义」弹幕源时参与并发拉取。",
                    valueBadge = if (s.danmakuCustomUrl.isNotBlank()) "已填写" else "未填写",
                    hint = "确定保存 · 返回回到上级",
                    onClick = {
                        store?.setDanmakuCustomUrl(customUrlInput)
                        savedMsg = if (customUrlInput.trim().isBlank()) "已清空" else "已保存"
                    },
                )
            }
        }
        SettingsSubPage.HOME_CHART_LAYOUTS -> {
            SettingsSectionCard("快捷预设", accent, onInspect, inspectorSection = subPage.title) {
                val activePreset = HomeChartLayoutPolicy.detectPreset(s.homeChartLayouts)
                HomeChartLayoutPreset.entries.forEachIndexed { idx, preset ->
                    check(
                        label = preset.label,
                        subtitle = preset.description,
                        checked = activePreset == preset,
                        onBadge = "当前预设",
                        offBadge = "点击套用",
                        hint = "确定套用预设 · 下方亦可逐个微调",
                        modifier = if (idx == 0) Modifier.focusRequester(firstFocus) else Modifier,
                        onToggle = { store?.applyHomeChartLayoutPreset(preset) },
                    )
                }
            }
            SettingsSectionCard(
                if (LocalArkUiProfile.current.isTv) "逐个榜单自定义（←→ 调档 · 确定循环）" else "逐个榜单自定义",
                accent,
                onInspect,
                inspectorSection = subPage.title,
            ) {
                val orientations = HomeChartLayoutPolicy.parse(s.homeChartLayouts)
                HomeChart.entries.forEach { chart ->
                    val current = orientations[chart] ?: ChartCardOrientation.AUTO
                    val sourceNote = if (chart.source == ChartSource.TMDB) {
                        "TMDB 优先（无 Key 时回退豆瓣）"
                    } else {
                        "豆瓣公开榜（横版缺剧照时自动模糊铺底）"
                    }
                    stepper(
                        label = chart.title,
                        subtitle = sourceNote,
                        options = ChartCardOrientation.entries,
                        current = current,
                        valueLabel = { it.label },
                        description = "自动：跟随数据源（TMDB 横版 / 豆瓣竖版）；横版 16:9：缺剧照时模糊海报铺底；竖版 2:3：经典海报。",
                        hint = "←→ 调档 · 确定循环 · 返回保存",
                        onSelect = { store?.setHomeChartOrientation(chart, it) },
                    )
                }
            }
        }
        SettingsSubPage.SEARCH_SOURCE -> {
            SettingsSectionCard("搜索范围（至少保留一项）", accent, onInspect, inspectorSection = subPage.title) {
                val (useLib, useTmdb) = AppSettingsStore.parseSearchTargets(s.searchSource)
                val normalizedRaw = buildList {
                    if (useLib) add("媒体库")
                    if (useTmdb) add("TMDB")
                }.joinToString(",")
                tokenMultiSelect(
                    items = listOf(
                        "媒体库" to "搜索当前或跨服务器内的可播放影片",
                        "TMDB" to "搜索 TMDb / 维基百科外部影视资料",
                    ),
                    rawValue = normalizedRaw,
                    orderedPool = SEARCH_SOURCE_POOL,
                    requireAtLeastOne = true,
                    selectedCheck = { if (it == "媒体库") useLib else useTmdb },
                    firstItemFocusRequester = firstFocus,
                    onCommit = { store?.setSearchSource(it) },
                )
            }
        }
        SettingsSubPage.PREFERRED_SUBTITLES -> {
            SettingsSectionCard("字幕语言优先级", accent, onInspect, inspectorSection = subPage.title) {
                val curTokens = AppSettingsStore.parseTokens(s.preferredSubtitleVersion)
                val isAuto = curTokens.isEmpty() || (curTokens.size == 1 && curTokens[0] == "自动")
                val isOff = curTokens.size == 1 && curTokens[0] == "关闭"
                check(
                    label = "自动",
                    subtitle = "默认优先简体中文与外挂字幕（与手动语言互斥）",
                    checked = isAuto,
                    description = "按默认策略自动选择最合适的简体中文或外挂字幕轨。",
                    hint = "确定切换 · 返回保存",
                    modifier = Modifier.focusRequester(firstFocus),
                    onToggle = { store?.setPreferredSubtitleVersion("自动") },
                )
                tokenMultiSelect(
                    items = SUBTITLE_LANG_OPTIONS,
                    rawValue = if (isAuto || isOff) "" else s.preferredSubtitleVersion,
                    selectedCheck = { lang -> !isAuto && !isOff && curTokens.any { it == lang } },
                    onBadge = "已勾选",
                    offBadge = "未勾选",
                    hint = "确定多选 · 返回保存",
                    onCommit = { store?.setPreferredSubtitleVersion(it.ifBlank { "自动" }) },
                )
                check(
                    label = "关闭",
                    subtitle = "不自动选中任何字幕轨",
                    checked = isOff,
                    description = "起播时不自动选择任何字幕轨，需播放时手动开启。",
                    hint = "确定切换 · 返回保存",
                    onToggle = { store?.setPreferredSubtitleVersion(if (isOff) "自动" else "关闭") },
                )
            }
        }
        SettingsSubPage.HOME_REC_FILTER -> {
            val curTokens = AppSettingsStore.parseTokens(s.homeRecFilter).filterNot { it == "未设置" }
            val hasMovies = curTokens.any { it == "仅电影" || it == "电影" }
            val hasSeries = curTokens.any { it == "仅剧集" || it == "剧集" }
            val excludeTokens = curTokens.filterNot {
                it == "仅电影" || it == "电影" || it == "仅剧集" || it == "剧集"
            }

            fun commitFilter(wantM: Boolean, wantS: Boolean, excludes: List<String>) {
                val next = buildList {
                    if (wantM && !wantS) add("仅电影")
                    else if (wantS && !wantM) add("仅剧集")
                    addAll(excludes.distinct())
                }.joinToString(",").ifBlank { "未设置" }
                store?.setHomeRecFilter(next)
            }

            SettingsSectionCard("推荐内容类型（不选或全选均为不限）", accent, onInspect, inspectorSection = subPage.title) {
                action(
                    label = "重置为全部推荐",
                    subtitle = "清除所有类型限制与屏蔽标签",
                    icon = Icons.Rounded.CleaningServices,
                    description = "一键恢复默认首页推荐范围，不限制类型、媒体库或分级。",
                    valueBadge = formatHomeRecSummary(s.homeRecFilter),
                    hint = "确定立即重置",
                    modifier = Modifier.focusRequester(firstFocus),
                    onClick = { store?.setHomeRecFilter("未设置") },
                )
                check("电影", "在每日推荐中展示电影条目", hasMovies, "仅勾电影时首页推荐只展示电影。", "已勾选", "未勾选", "确定切换 · ← 返回分类") {
                    commitFilter(!hasMovies, hasSeries, excludeTokens)
                }
                check("剧集", "在每日推荐中展示剧集条目", hasSeries, "仅勾剧集时首页推荐只展示剧集。", "已勾选", "未勾选", "确定切换 · ← 返回分类") {
                    commitFilter(hasMovies, !hasSeries, excludeTokens)
                }
            }

            val viewNames = remember(libraryViews) {
                libraryViews.map { it.name.trim() }.filter { it.isNotBlank() }.distinct()
            }
            if (viewNames.isNotEmpty()) {
                SettingsSectionCard("屏蔽指定媒体库", accent, onInspect, inspectorSection = subPage.title) {
                    viewNames.forEach { vName ->
                        val checked = excludeTokens.any { it.equals(vName, ignoreCase = true) }
                        check(
                            label = "屏蔽库：$vName",
                            subtitle = "每日推荐中排除来自「$vName」的影片",
                            checked = checked,
                            description = "勾选中后该媒体库不会出现在首页推荐中，仍可从媒体库入口访问。",
                            onBadge = "已屏蔽",
                            offBadge = "正常推荐",
                            hint = "确定切换 · ← 返回分类",
                            onToggle = {
                                val nextEx = if (checked) {
                                    excludeTokens.filterNot { it.equals(vName, ignoreCase = true) }
                                } else {
                                    excludeTokens + vName
                                }
                                commitFilter(hasMovies, hasSeries, nextEx)
                            },
                        )
                    }
                }
            }

            SettingsSectionCard("屏蔽类型 / 分级标签", accent, onInspect, inspectorSection = subPage.title) {
                val commonExcludes = remember(viewNames) {
                    HOME_REC_COMMON_EXCLUDES.filterNot { tok -> viewNames.any { it.equals(tok, ignoreCase = true) } }
                }
                commonExcludes.forEach { tok ->
                    val checked = excludeTokens.any { it.equals(tok, ignoreCase = true) }
                    check(
                        label = "屏蔽：$tok",
                        subtitle = "首页推荐中过滤包含「$tok」的条目",
                        checked = checked,
                        description = "自动隐藏含有该类型或分级标签的推荐影片。",
                        onBadge = "已屏蔽",
                        offBadge = "正常推荐",
                        hint = "确定切换 · ← 返回分类",
                        onToggle = {
                            val nextEx = if (checked) {
                                excludeTokens.filterNot { it.equals(tok, ignoreCase = true) }
                            } else {
                                excludeTokens + tok
                            }
                            commitFilter(hasMovies, hasSeries, nextEx)
                        },
                    )
                }
            }
        }
        SettingsSubPage.OPEN_SOURCE_LICENSES -> Unit
    }

    val navProfile = LocalArkUiProfile.current
    if (navProfile.isTv || resolveShouldShowPageBackButton(navProfile)) {
        SettingsSectionCard("导航", accent, onInspect, inspectorSection = subPage.title) {
            action(
                label = "返回上级分类",
                subtitle = if (navProfile.isTv) {
                    "按遥控器返回键亦可直接回到「${category.label}」"
                } else {
                    "点击或按 Esc 返回「${category.label}」"
                },
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                inspectorTitle = "返回上级",
                description = "修改已实时保存。",
                hint = if (navProfile.isTv) "确定返回 · 或按遥控器返回键" else "点击返回",
                onClick = onBackToParent,
            )
        }
    }
}

@Composable
private fun OpenSourceLicensesSubPage(
    category: SettingsCategory,
    scrollState: ScrollState,
    onInspect: (SettingInspectorInfo) -> Unit,
    onBackToParent: () -> Unit,
) {
    val accent = category.accent
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val readerFocus = remember { FocusRequester() }
    var readerFocused by remember { mutableStateOf(false) }

    val noticeText by produceState(initialValue = "正在读取开源许可声明…", context) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                context.assets.open("licenses/THIRD_PARTY_NOTICES.txt")
                    .bufferedReader(Charsets.UTF_8)
                    .use { it.readText() }
                    .trim()
            }.getOrElse {
                """
                CineArk · 影舟
                开源协议：GNU General Public License v3.0 (GPL-3.0)

                核心第三方组件：
                - AndroidX Media3 / ExoPlayer (Apache License 2.0)
                - org.jellyfin.media3:media3-ffmpeg-decoder (GPL-3.0)
                - libass / ass-media / ass-kt (MIT / ISC / LGPL-2.1+ / FTL)
                - Jetpack Compose / Kotlin / Room / OkHttp / Coil / ZXing (Apache License 2.0)
                - com.android.tools:desugar_jdk_libs (GPL-2.0 with Classpath Exception)

                无法读取本地 THIRD_PARTY_NOTICES.txt，请参阅代码仓库根目录 LICENSE 与 THIRD_PARTY_LICENSES.md。
                """.trimIndent()
            }
        }
    }

    val licenseProfile = LocalArkUiProfile.current
    LaunchedEffect(licenseProfile.isTv) {
        if (licenseProfile.isTv) runCatching { readerFocus.requestFocus() }
    }

    val atBottom = scrollState.maxValue == 0 || scrollState.value >= scrollState.maxValue

    SettingsSectionCard(title = "开源协议与版本信息", accent = accent) {
        SettingInfoStrip(
            items = listOf(
                "应用名称" to "CineArk · 影舟",
                "当前版本" to "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                "项目标识" to BuildConfig.APPLICATION_ID,
                "开源协议" to "GNU GPL v3.0",
            ),
        )
    }

    SettingsSectionCard(title = "完整许可与第三方组件声明", accent = accent) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(LicenseReaderShape)
                .background(CineArkBg)
                .border(
                    width = if (readerFocused) 1.5.dp else 1.dp,
                    color = if (readerFocused) accent.copy(alpha = 0.85f) else SettingsDeckPalette.CardBorder,
                    shape = LicenseReaderShape,
                )
                .focusRequester(readerFocus)
                .onFocusChanged {
                    readerFocused = it.isFocused
                    if (it.isFocused) {
                        onInspect(
                            SettingInspectorInfo(
                                section = SettingsSubPage.OPEN_SOURCE_LICENSES.title,
                                title = "第三方开源组件声明",
                                description = "使用遥控器 ↑ / ↓ 滚动阅读完整 GPL-3.0 与第三方开源组件致谢，滚至底部后按 ↓ 可切换至返回按钮。",
                                valueBadge = "GPL-3.0",
                                hint = "↑↓ 滚动阅读 · 返回回到上级",
                            ),
                        )
                    }
                }
                .onPreviewKeyEvent { ev ->
                    if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (ev.key) {
                        Key.DirectionDown -> {
                            if (scrollState.value < scrollState.maxValue) {
                                scope.launch {
                                    scrollState.animateScrollTo((scrollState.value + 180).coerceAtMost(scrollState.maxValue))
                                }
                                true
                            } else {
                                false
                            }
                        }
                        Key.DirectionUp -> {
                            if (scrollState.value > 0) {
                                scope.launch {
                                    scrollState.animateScrollTo((scrollState.value - 180).coerceAtLeast(0))
                                }
                            }
                            true
                        }
                        Key.PageDown -> {
                            scope.launch {
                                scrollState.animateScrollTo((scrollState.value + 360).coerceAtMost(scrollState.maxValue))
                            }
                            true
                        }
                        Key.PageUp -> {
                            scope.launch {
                                scrollState.animateScrollTo((scrollState.value - 360).coerceAtLeast(0))
                            }
                            true
                        }
                        else -> false
                    }
                }
                .focusable()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (licenseProfile.isTv) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (atBottom) "已滚动至底部 · 按 ↓ 返回上级" else "↑↓ 滚动正文 · 到底后按 ↓ 切换至返回按钮",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (readerFocused) accent else SettingsDeckPalette.TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(CineArkGlassHighlight),
                )
            }
            Text(
                text = noticeText,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.5.sp,
                    lineHeight = 17.sp,
                ),
                color = SettingsDeckPalette.TextSecondary,
            )
        }
    }

    if (licenseProfile.isTv || resolveShouldShowPageBackButton(licenseProfile)) {
        SettingsSectionCard(title = "导航", accent = accent) {
            SettingActionRow(
                label = "返回上级分类",
                subtitle = if (licenseProfile.isTv) {
                    "按遥控器返回键亦可直接回到「${category.label}」"
                } else {
                    "点击或按 Esc 返回「${category.label}」"
                },
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                accent = accent,
                inspector = SettingInspectorInfo(
                    section = SettingsSubPage.OPEN_SOURCE_LICENSES.title,
                    title = "返回上级",
                    description = "返回「${category.label}」。",
                    hint = if (licenseProfile.isTv) "确定返回 · 或按遥控器返回键" else "点击返回",
                ),
                onInspect = onInspect,
                onClick = onBackToParent,
            )
        }
    }
}
