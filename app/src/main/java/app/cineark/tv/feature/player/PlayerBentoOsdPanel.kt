package app.cineark.tv.feature.player

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.VideoSettings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.danmaku.DanmakuCandidateAnime
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkAccent
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkErrorSoft
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGlassHighlightStrong
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkInfoSoft
import app.cineark.tv.core.ui.theme.CineArkOnDark
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.CineArkSuccessSoft
import app.cineark.tv.core.ui.theme.CineArkSurfaceElevated
import app.cineark.tv.core.ui.theme.CineArkWarning
import app.cineark.tv.core.ui.theme.CineArkWarningSoft
import app.cineark.tv.core.ui.theme.rememberArkPivotBringIntoViewSpec
import app.cineark.tv.feature.intro.IntroKind
import app.cineark.tv.feature.server.MediaVersion
import kotlinx.coroutines.delay
import kotlin.math.abs

internal val BENTO_OPACITY_STEPS = listOf(0.2f, 0.4f, 0.6f, 0.8f, 1.0f)
private val BENTO_DM_FONT_STEPS = listOf("小", "标准", "大")
private val BENTO_DM_SPEED_STEPS = listOf("0.75×", "1×", "1.25×", "1.5×")
private val BENTO_DM_AREA_STEPS = listOf("1/4 屏", "半屏", "3/4 屏", "全屏")
private val BENTO_SUB_SIZE_STEPS = listOf("小", "标准", "大", "特大")
private val SPEED_OPTION_ROWS = SPEED_OPTIONS.chunked(2)
private val BentoPanelShape = RoundedCornerShape(24.dp)
private val BentoTabBarShape = RoundedCornerShape(15.dp)
private val BentoTabItemShape = RoundedCornerShape(11.dp)
private val BentoTileShape = RoundedCornerShape(16.dp)
private val BentoCardShape14 = RoundedCornerShape(14.dp)
private val BentoTrackShape = RoundedCornerShape(7.dp)
private val BentoBadgeShape = RoundedCornerShape(6.dp)
private val BentoPillShape = RoundedCornerShape(50)
private val BentoGlassBrush = Brush.verticalGradient(
    listOf(CineArkSurfaceElevated.copy(alpha = 0.90f), CineArkBg.copy(alpha = 0.95f)),
)
private val BentoRimBrush = Brush.verticalGradient(
    listOf(CineArkGoldLight.copy(alpha = 0.30f), CineArkGlassBorder),
)
private val BentoTileActiveFocusBrush = Brush.linearGradient(
    listOf(CineArkPrimary.copy(alpha = 0.62f), CineArkAccent.copy(alpha = 0.44f)),
)
private val BentoTileActiveBrush = Brush.linearGradient(
    listOf(CineArkPrimary.copy(alpha = 0.42f), CineArkAccent.copy(alpha = 0.26f)),
)
private val BentoTileFocusBrush = Brush.linearGradient(
    listOf(CineArkGlassHighlightStrong, CineArkGlassHighlight),
)
private val BentoTileIdleBrush = Brush.linearGradient(
    listOf(CineArkGlassHighlight, CineArkGlassHighlight),
)
private val BentoOpacityFillBrush = Brush.horizontalGradient(
    listOf(CineArkPrimary, CineArkGoldLight),
)
private val BentoScaleSpring = spring<Float>(stiffness = Spring.StiffnessMediumLow)

/** 按步进档位调整弹幕不透明度（夹紧在 20%..100%）。 */
internal fun stepBentoOpacity(current: Float, delta: Int): Float {
    val curIdx = BENTO_OPACITY_STEPS.indices.minByOrNull { abs(BENTO_OPACITY_STEPS[it] - current) } ?: 3
    val nextIdx = (curIdx + delta).coerceIn(0, BENTO_OPACITY_STEPS.lastIndex)
    return BENTO_OPACITY_STEPS[nextIdx]
}

/** 按步进档位调整播放倍速（夹紧在 SPEED_OPTIONS 范围内）。 */
internal fun stepPlaybackSpeed(current: Float, delta: Int): Float {
    val curIdx = SPEED_OPTIONS.indices.minByOrNull { abs(SPEED_OPTIONS[it] - current) } ?: 2
    val nextIdx = (curIdx + delta).coerceIn(0, SPEED_OPTIONS.lastIndex)
    return SPEED_OPTIONS[nextIdx]
}

/** 解析字符串档位在选项列表中的索引，保留 index 0（如「小」「0.75×」「1/4 屏」），仅在未命中时回退默认值。 */
internal fun resolveBentoStepIndex(steps: List<String>, current: String, defaultIndex: Int): Int {
    val idx = steps.indexOf(current)
    return if (idx >= 0) idx else defaultIndex.coerceIn(0, (steps.size - 1).coerceAtLeast(0))
}

/** 弹幕区域对应的迷你电视图标填充高度比例。 */
internal fun danmakuAreaFillFraction(area: String): Float = when (area) {
    "1/4 屏" -> 0.25f
    "半屏" -> 0.50f
    "3/4 屏" -> 0.75f
    else -> 1.0f
}

/** 弹幕区域在紧凑三列 Bento 磁贴中的短文案。 */
internal fun danmakuAreaShortLabel(area: String): String = when (area) {
    "1/4 屏" -> "1/4"
    "半屏" -> "半屏"
    "3/4 屏" -> "3/4"
    else -> "全屏"
}

/** 将弹幕加载状态转换为紧凑副标题及是否需要琥珀色提示。 */
internal fun formatDanmakuTileStatus(
    loading: Boolean,
    count: Int,
    message: String?,
): Pair<String, Boolean> = when {
    loading -> "搜索中…" to false
    count > 0 -> "已加载 $count 条" to false
    !message.isNullOrBlank() -> {
        val compact = when {
            "AppId" in message || "鉴权" in message -> "需配置凭据/自定义源"
            else -> message.replace("未找到", "未命中").take(14)
        }
        compact to true
    }
    else -> "未命中弹幕" to true
}

/** 从字幕轨道文案中提取 ASS/外挂徽章并清洗重复词，避免列表标题与左侧徽章重复出现。 */
internal fun parseSubtitleTrackDisplay(rawLabel: String): Pair<String, List<String>> {
    val hasAss = Regex("""\bASS\b""", RegexOption.IGNORE_CASE).containsMatchIn(rawLabel)
    val hasExternal = rawLabel.contains("外挂")
    val badges = buildList {
        if (hasAss) add("ASS")
        if (hasExternal) add("外挂")
    }
    var cleaned = rawLabel
        .replace(Regex("""[（(\[]\s*(?:外挂\s*[/·]\s*)?ASS\s*(?:[/·]\s*外挂)?\s*[）)\]]""", RegexOption.IGNORE_CASE), " ")
        .replace(Regex("""[（(\[]\s*外挂\s*[）)\]]"""), " ")
        .replace(Regex("""外挂\s*/\s*ASS|ASS\s*/\s*外挂""", RegexOption.IGNORE_CASE), " ")
        .replace(Regex("""\bASS\b""", RegexOption.IGNORE_CASE), " ")
        .replace("外挂", " ")
        .replace(Regex("""\s*/\s*"""), " ")
        .replace(Regex("""(\s*·\s*)+"""), " · ")
        .replace(Regex("""^\s*·\s*|\s*·\s*$"""), "")
        .replace(Regex("""\s{2,}"""), " ")
        .trim()
    cleaned = cleaned
        .replace(Regex("""\s+·\s+(#\d+)$"""), " $1")
        .trim()
    if (cleaned.isBlank() || Regex("""^#\d+$""").matches(cleaned)) {
        cleaned = if (cleaned.isBlank()) "字幕" else "字幕 $cleaned"
    }
    return cleaned to badges
}

/** 方案 C：右下角 Bento 磨砂磁贴浮窗（自适应内容高度，零空黑区）。 */
@OptIn(ExperimentalComposeUiApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun PlayerBentoOsdPanel(
    activeTab: OsdPanel,
    onTabChange: (OsdPanel) -> Unit,
    subRoute: PlaybackSubPanel?,
    onSubRouteChange: (PlaybackSubPanel?) -> Unit,
    openedDirectlyToSub: Boolean = false,
    returnToOsd: Boolean = false,
    session: PlayerSession,
    controller: PlayerController,
    settings: AppSettingsStore.Settings,
    settingsStore: AppSettingsStore?,
    aspectMode: PlayerAspectMode,
    onAspectModeChange: (PlayerAspectMode) -> Unit,
    onSpeedChanged: (Float) -> Unit = {},
    showInfoHud: Boolean,
    onToggleInfoHud: () -> Unit,
    onSwitchVersion: (MediaVersion) -> Unit,
    livePosMs: Long = 0L,
    liveDurMs: Long = 0L,
    onMarkIntroStart: (Long, Long) -> Unit = { _, _ -> },
    onMarkIntroEnd: (Long, Long) -> Unit = { _, _ -> },
    onMarkOutroStart: (Long, Long) -> Unit = { _, _ -> },
    onClearIntroMark: (Long) -> Unit = {},
    onClosePanel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val profile = LocalArkUiProfile.current
    val tracksRev = controller.tracksRevision
    val currentSpeed = controller.playbackSpeed
    val dmState = controller.danmakuState
    val danmakuOn = controller.isDanmakuEnabled()

    val tabFocusMap = remember { OsdPanel.entries.associateWith { FocusRequester() } }
    val firstContentFocus = remember { FocusRequester() }
    val versionRowFocus = remember { FocusRequester() }
    val listScrollState = rememberScrollState()
    var tabBarFocused by remember { mutableStateOf(false) }
    var prevSubRoute by remember { mutableStateOf(subRoute) }

    LaunchedEffect(Unit) {
        if (profile.isTv) {
            delay(32)
            runCatching { firstContentFocus.requestFocus() }
        }
    }
    LaunchedEffect(subRoute) {
        if (subRoute != prevSubRoute) {
            val exitedSub = prevSubRoute
            prevSubRoute = subRoute
            if (profile.isTv && !tabBarFocused) {
                delay(32)
                val target = if (subRoute == null && exitedSub == PlaybackSubPanel.VERSION && session.item.mediaVersions.size > 1) {
                    versionRowFocus
                } else firstContentFocus
                runCatching { target.requestFocus() }
            }
        }
    }
    LaunchedEffect(activeTab, subRoute) {
        listScrollState.scrollTo(0)
    }

    val selectedSub = remember(tracksRev, controller) { controller.selectedSubtitleTrackIndex() }
    val selectedAud = remember(tracksRev, controller) { controller.selectedAudioTrackIndex() }
    val subTracks = remember(tracksRev, controller) { controller.subtitleTracks() }
    val audioTracks = remember(tracksRev, controller) { controller.audioTracks() }

    val focusTab: () -> Unit = {
        runCatching { tabFocusMap.getValue(activeTab).requestFocus() }
    }

    val panelSizing = when {
        profile.isTv -> Modifier
            .padding(end = 26.dp, bottom = 22.dp)
            .width(412.dp)
            .wrapContentHeight()
            .heightIn(max = 560.dp)
        profile.isLandscape -> Modifier
            .displayCutoutPadding()
            .padding(end = 12.dp, top = 12.dp, bottom = 12.dp)
            .widthIn(max = 340.dp)
            .fillMaxWidth(0.52f)
            .fillMaxHeight()
        else -> Modifier
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 12.dp)
            .fillMaxWidth()
            .wrapContentHeight()
            .heightIn(max = 420.dp)
    }
    val panelListBringIntoViewSpec = rememberArkPivotBringIntoViewSpec(
        pivotOffsetDp = 12.dp,
        keepWithinBounds = true,
        boundsPaddingDp = 12.dp,
    )
    CompositionLocalProvider(LocalBringIntoViewSpec provides panelListBringIntoViewSpec) {
    Column(
        modifier = modifier
            .then(panelSizing)
            .clip(BentoPanelShape)
            .background(BentoGlassBrush)
            .border(1.dp, BentoRimBrush, BentoPanelShape)
            .focusProperties { exit = { FocusRequester.Cancel } }
            .focusGroup()
            .then(
                if (!profile.isTv) {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    )
                } else {
                    Modifier
                },
            )
            .padding(16.dp),
    ) {
        // 顶部 4 标签磨砂胶囊栏：字幕 | 音轨 | 弹幕 | 设置
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(BentoTabBarShape)
                .background(CineArkBg.copy(alpha = 0.33f))
                .border(1.dp, CineArkGlassBorder, BentoTabBarShape)
                .padding(4.dp)
                .onFocusChanged { tabBarFocused = it.hasFocus }
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown) {
                        runCatching { firstContentFocus.requestFocus() }
                        true
                    } else false
                },
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val allTabs = OsdPanel.entries
            allTabs.forEachIndexed { idx, tab ->
                val isSelected = tab == activeTab
                var focused by remember { mutableStateOf(false) }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(32.dp)
                        .clip(BentoTabItemShape)
                        .background(
                            when {
                                focused -> CineArkGlassHighlightStrong
                                isSelected -> CineArkGlassHighlightStrong
                                else -> Color.Transparent
                            },
                        )
                        .border(
                            width = if (focused) 1.dp else 0.dp,
                            color = if (focused) CineArkGoldLight else Color.Transparent,
                            shape = BentoTabItemShape,
                        )
                        .focusRequester(tabFocusMap.getValue(tab))
                        .onFocusChanged {
                            val f = it.isFocused || it.hasFocus
                            focused = f
                            if (f && activeTab != tab) onTabChange(tab)
                        }
                        .onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when {
                                event.key == Key.DirectionLeft && idx == 0 -> true
                                event.key == Key.DirectionRight && idx == allTabs.lastIndex -> true
                                else -> false
                            }
                        }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {
                            onTabChange(tab)
                            runCatching { firstContentFocus.requestFocus() }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = tab.tabLabel,
                        style = MaterialTheme.typography.labelLarge,
                        fontSize = 13.sp,
                        fontWeight = if (isSelected || focused) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (isSelected || focused) Color.White else ArkTextSecondary,
                        maxLines = 1,
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        when {
            activeTab == OsdPanel.DANMAKU && subRoute == PlaybackSubPanel.DANMAKU_PICKER -> {
                val defaultQuery = session.item.seriesName?.takeIf { it.isNotBlank() } ?: session.item.name
                val epNum = session.item.indexNumber ?: 1
                val durMs = (session.item.runTicks ?: 0L) / 10_000L
                val isLocalOnly = AppSettingsStore.parseDanmakuSources(settings.danmakuSource)
                    .none { it == "弹弹play" || it == "自定义" }
                var queryInput by remember(session.item.id) {
                    mutableStateOf(controller.danmakuSearchQuery.ifBlank { defaultQuery })
                }
                var pickedAnime by remember(session.item.id, subRoute) {
                    mutableStateOf<DanmakuCandidateAnime?>(null)
                }
                val pickerScrollState = rememberScrollState()
                val keyboard = LocalSoftwareKeyboardController.current

                LaunchedEffect(session.item.id, subRoute) {
                    if (!isLocalOnly && controller.danmakuCandidates.isEmpty() && !controller.danmakuSearchLoading && queryInput.isNotBlank()) {
                        controller.searchDanmakuCandidates(
                            keyword = queryInput,
                            sourceSetting = settings.danmakuSource,
                            customBaseUrl = settings.danmakuCustomUrl,
                            episodeHint = epNum,
                        )
                    }
                }
                LaunchedEffect(pickedAnime) {
                    pickerScrollState.scrollTo(0)
                    if (profile.isTv) {
                        delay(32)
                        runCatching { firstContentFocus.requestFocus() }
                    }
                }

                val triggerSearch: () -> Unit = {
                    keyboard?.hide()
                    pickedAnime = null
                    controller.searchDanmakuCandidates(
                        keyword = queryInput,
                        sourceSetting = settings.danmakuSource,
                        customBaseUrl = settings.danmakuCustomUrl,
                        episodeHint = epNum,
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val activeAnime = pickedAnime
                    if (activeAnime == null) {
                        // 搜索输入行（两段式 TV 输入框 + 搜索按钮）
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BentoDanmakuSearchField(
                                value = queryInput,
                                onValueChange = { queryInput = it },
                                onSubmit = triggerSearch,
                                focusRequester = firstContentFocus,
                                onMoveUp = focusTab,
                                modifier = Modifier.weight(1f),
                            )
                            BentoTileContainer(
                                active = false,
                                onMoveUp = focusTab,
                                onClick = triggerSearch,
                                modifier = Modifier.height(42.dp),
                            ) { _ ->
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .padding(horizontal = 12.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = if (controller.danmakuSearchLoading) "…" else "搜索",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = CineArkGoldLight,
                                    )
                                }
                            }
                        }

                        // 快捷大步偏移 + 自动重搜行
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            BentoMiniPillButton(
                                label = "-5s",
                                onClick = { controller.adjustDanmakuOffsetMs(-DANMAKU_OFFSET_COARSE_STEP_MS) },
                                modifier = Modifier.weight(1f),
                            )
                            BentoMiniPillButton(
                                label = if (controller.danmakuOffsetMs == 0L) "0.0s" else formatDanmakuOffsetShort(controller.danmakuOffsetMs),
                                highlighted = controller.danmakuOffsetMs != 0L,
                                onClick = { controller.setDanmakuOffsetMs(0L) },
                                modifier = Modifier.weight(1f),
                            )
                            BentoMiniPillButton(
                                label = "+5s",
                                onClick = { controller.adjustDanmakuOffsetMs(+DANMAKU_OFFSET_COARSE_STEP_MS) },
                                modifier = Modifier.weight(1f),
                            )
                            BentoMiniPillButton(
                                label = "自动重搜",
                                onClick = {
                                    controller.loadDanmaku(
                                        animeName = defaultQuery,
                                        episode = epNum,
                                        durationMs = durMs,
                                        sourceSetting = settings.danmakuSource,
                                        customBaseUrl = settings.danmakuCustomUrl,
                                        seasonNumber = session.item.parentIndexNumber,
                                        forceRefresh = true,
                                        releaseYear = session.item.year,
                                        isMovie = when (session.item.type) {
                                            app.cineark.tv.feature.server.ItemType.MOVIE -> true
                                            app.cineark.tv.feature.server.ItemType.EPISODE -> false
                                            else -> null
                                        },
                                        originalTitle = session.danmakuOriginalTitle
                                            ?: session.item.originalTitle?.takeIf { session.item.type == app.cineark.tv.feature.server.ItemType.MOVIE },
                                        seasonName = session.danmakuSeasonName ?: session.item.seasonName,
                                    )
                                    onSubRouteChange(null)
                                },
                                modifier = Modifier.weight(1.25f),
                            )
                        }

                        // 候选作品列表
                        when {
                            isLocalOnly -> Text(
                                text = "当前仅启用「仅本地」源，请在设置中勾选自定义或弹弹play 后搜片",
                                style = MaterialTheme.typography.labelSmall,
                                color = CineArkWarning,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                            )
                            controller.danmakuSearchLoading -> Text(
                                text = "正在搜索「$queryInput」…",
                                style = MaterialTheme.typography.labelSmall,
                                color = CineArkInfoSoft,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                            )
                            controller.danmakuCandidates.isEmpty() -> Text(
                                text = controller.danmakuSearchError ?: "输入片名关键词后按确定搜索",
                                style = MaterialTheme.typography.labelSmall,
                                color = ArkTextSecondary,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                            )
                            else -> Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 190.dp)
                                    .verticalScroll(pickerScrollState)
                                    .padding(vertical = 2.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                controller.danmakuCandidates.forEach { anime ->
                                    val isCurrent = anime.animeTitle == dmState.matchedTitle
                                    BentoListCard(
                                        title = anime.animeTitle,
                                        subtitle = "${anime.sourceLabel} · 共 ${anime.episodes.size} 集",
                                        badges = listOfNotNull(anime.typeLabel),
                                        badgeRight = if (anime.episodes.size <= 1) "直选" else "选集",
                                        selected = isCurrent,
                                        useSapphireActive = isCurrent,
                                        onClick = {
                                            if (anime.episodes.size == 1) {
                                                controller.selectDanmakuCandidateEpisode(anime, anime.episodes[0], durMs)
                                                onSubRouteChange(null)
                                            } else if (anime.episodes.isNotEmpty()) {
                                                pickedAnime = anime
                                            }
                                        },
                                    )
                                }
                            }
                        }

                        BentoBackTile(
                            label = if (!profile.isTv) "返回" else "← 返回弹幕",
                            onClick = { onSubRouteChange(null) },
                        )
                    } else {
                        // 阶段 B：选定作品后选择具体集数
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(BentoCardShape14)
                                .background(CineArkBg.copy(alpha = 0.20f))
                                .border(1.dp, CineArkGlassBorder, BentoCardShape14)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = activeAnime.animeTitle,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${activeAnime.sourceLabel} · 共 ${activeAnime.episodes.size} 集 · 请选择对应集数",
                                style = MaterialTheme.typography.labelSmall,
                                color = CineArkInfoSoft,
                                maxLines = 1,
                            )
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 220.dp)
                                .verticalScroll(pickerScrollState)
                                .padding(vertical = 2.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            activeAnime.episodes.forEachIndexed { idx, ep ->
                                val isCurrentEp = activeAnime.animeTitle == dmState.matchedTitle &&
                                    ep.episodeTitle == dmState.matchedEpisodeTitle
                                val isHintEp = ep.episodeNumber == epNum
                                BentoListCard(
                                    title = ep.episodeTitle,
                                    badgeRight = when {
                                        isCurrentEp -> "当前"
                                        isHintEp -> "本集"
                                        else -> null
                                    },
                                    selected = isCurrentEp,
                                    useSapphireActive = isCurrentEp,
                                    focusRequester = if (idx == 0) firstContentFocus else null,
                                    onMoveUp = if (idx == 0) focusTab else null,
                                    onMoveLeft = { pickedAnime = null },
                                    onClick = {
                                        controller.selectDanmakuCandidateEpisode(activeAnime, ep, durMs)
                                        pickedAnime = null
                                        onSubRouteChange(null)
                                    },
                                )
                            }
                        }

                        BentoBackTile(
                            label = if (!profile.isTv) "返回作品列表" else "← 返回作品列表",
                            onClick = { pickedAnime = null },
                        )
                    }
                }
            }

            activeTab == OsdPanel.DANMAKU -> {
                val (dmSub, dmWarn) = formatDanmakuTileStatus(dmState.loading, dmState.count, dmState.message)
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    // Row 1：2 列大磁贴（弹幕总开关 + 手动搜片/选集）
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        BentoTileContainer(
                            active = danmakuOn,
                            focusRequester = firstContentFocus,
                            onMoveUp = focusTab,
                            onClick = {
                                controller.setDanmakuEnabled(!danmakuOn)
                                settingsStore?.setDanmakuEnabled(!danmakuOn)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(82.dp),
                        ) { focused ->
                            Column(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ChatBubbleOutline,
                                    contentDescription = null,
                                    tint = if (danmakuOn || focused) Color.White else CineArkOnDark.copy(alpha = 0.76f),
                                    modifier = Modifier.size(20.dp),
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                    Text(
                                        text = "弹幕",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White,
                                        maxLines = 1,
                                    )
                                    Text(
                                        text = if (danmakuOn) "已开启" else "已关闭",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (danmakuOn) CineArkGoldLight else ArkTextSecondary,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }

                        BentoTileContainer(
                            active = false,
                            onMoveUp = focusTab,
                            onClick = { onSubRouteChange(PlaybackSubPanel.DANMAKU_PICKER) },
                            modifier = Modifier
                                .weight(1f)
                                .height(82.dp),
                        ) { _ ->
                            Column(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = null,
                                    tint = CineArkGoldLight,
                                    modifier = Modifier.size(20.dp),
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                    Text(
                                        text = if (dmState.loading) "搜索中…" else "搜片 / 选集",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White,
                                        maxLines = 1,
                                    )
                                    Text(
                                        text = dmSub,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (dmWarn) CineArkWarning else CineArkSuccessSoft,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }

                    // Row 2：通栏时间轴偏移校准条（← 提前 0.5s / → 延后 0.5s / 确定归零）
                    BentoOffsetStepperTile(
                        offsetMs = controller.danmakuOffsetMs,
                        onAdjust = { delta -> controller.adjustDanmakuOffsetMs(delta) },
                        onReset = { controller.setDanmakuOffsetMs(0L) },
                    )

                    // Row 3：通栏粗滑条调节不透明度（支持 ← / → 实时调档）
                    BentoOpacitySliderTile(
                        opacity = settings.danmakuOpacity,
                        onAdjust = { next ->
                            settingsStore?.setDanmakuOpacity(next)
                            controller.applyDanmakuStyle(next, settings.danmakuFontSize, settings.danmakuSpeed, settings.danmakuArea)
                        },
                    )

                    // Row 3：3 列紧凑 Bento 磁贴（字号 / 速度 / 区域）
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val sizeIdx = resolveBentoStepIndex(BENTO_DM_FONT_STEPS, settings.danmakuFontSize, 1)
                        BentoCompactValueTile(
                            title = "字号",
                            value = settings.danmakuFontSize,
                            stepTotal = BENTO_DM_FONT_STEPS.size,
                            stepIndex = sizeIdx,
                            onStep = { dir ->
                                val next = BENTO_DM_FONT_STEPS[(sizeIdx + dir + BENTO_DM_FONT_STEPS.size) % BENTO_DM_FONT_STEPS.size]
                                settingsStore?.setDanmakuFontSize(next)
                                controller.applyDanmakuStyle(settings.danmakuOpacity, next, settings.danmakuSpeed, settings.danmakuArea)
                            },
                            modifier = Modifier.weight(1f),
                        )

                        val speedIdx = resolveBentoStepIndex(BENTO_DM_SPEED_STEPS, settings.danmakuSpeed, 1)
                        BentoCompactValueTile(
                            title = "速度",
                            value = settings.danmakuSpeed,
                            stepTotal = BENTO_DM_SPEED_STEPS.size,
                            stepIndex = speedIdx,
                            onStep = { dir ->
                                val next = BENTO_DM_SPEED_STEPS[(speedIdx + dir + BENTO_DM_SPEED_STEPS.size) % BENTO_DM_SPEED_STEPS.size]
                                settingsStore?.setDanmakuSpeed(next)
                                controller.applyDanmakuStyle(settings.danmakuOpacity, settings.danmakuFontSize, next, settings.danmakuArea)
                            },
                            modifier = Modifier.weight(1f),
                        )

                        val areaIdx = resolveBentoStepIndex(BENTO_DM_AREA_STEPS, settings.danmakuArea, 3)
                        BentoCompactValueTile(
                            title = "区域",
                            value = danmakuAreaShortLabel(settings.danmakuArea),
                            stepTotal = BENTO_DM_AREA_STEPS.size,
                            stepIndex = areaIdx,
                            leadingIcon = {
                                BentoMiniTvAreaIcon(
                                    fillFraction = danmakuAreaFillFraction(settings.danmakuArea),
                                    tint = Color.White,
                                )
                            },
                            onStep = { dir ->
                                val next = BENTO_DM_AREA_STEPS[(areaIdx + dir + BENTO_DM_AREA_STEPS.size) % BENTO_DM_AREA_STEPS.size]
                                settingsStore?.setDanmakuArea(next)
                                controller.applyDanmakuStyle(settings.danmakuOpacity, settings.danmakuFontSize, settings.danmakuSpeed, next)
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            activeTab == OsdPanel.SUBTITLE -> {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .verticalScroll(listScrollState)
                            .padding(vertical = 3.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        BentoListCard(
                            title = "关闭字幕",
                            selected = selectedSub == null,
                            focusRequester = firstContentFocus,
                            onMoveUp = focusTab,
                            onMoveLeft = onClosePanel,
                            onClick = {
                                controller.disableSubtitles()
                                settingsStore?.setSubtitleEnabled(false)
                            },
                        )
                        subTracks.forEach { (idx, label) ->
                            val (cleanTitle, badges) = parseSubtitleTrackDisplay(label)
                            BentoListCard(
                                title = cleanTitle,
                                badges = badges,
                                selected = selectedSub == idx,
                                onMoveLeft = onClosePanel,
                                onClick = {
                                    controller.selectSubtitleTrack(idx)
                                    settingsStore?.setSubtitleEnabled(true)
                                },
                            )
                        }
                    }

                    // 底部通栏字幕字号分段磁贴（4K 电视校准）
                    val subIdx = resolveBentoStepIndex(BENTO_SUB_SIZE_STEPS, settings.subtitleSize, 1)
                    BentoTileContainer(
                        active = false,
                        onKeyEvent = { event ->
                            when (event.key) {
                                Key.DirectionLeft -> {
                                    val next = BENTO_SUB_SIZE_STEPS[(subIdx - 1).coerceAtLeast(0)]
                                    settingsStore?.setSubtitleSize(next)
                                    controller.setAssFontScaleForLabel(next)
                                    true
                                }
                                Key.DirectionRight -> {
                                    val next = BENTO_SUB_SIZE_STEPS[(subIdx + 1).coerceAtMost(BENTO_SUB_SIZE_STEPS.lastIndex)]
                                    settingsStore?.setSubtitleSize(next)
                                    controller.setAssFontScaleForLabel(next)
                                    true
                                }
                                else -> false
                            }
                        },
                        onClick = {
                            val next = BENTO_SUB_SIZE_STEPS[(subIdx + 1) % BENTO_SUB_SIZE_STEPS.size]
                            settingsStore?.setSubtitleSize(next)
                            controller.setAssFontScaleForLabel(next)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { _ ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "字号",
                                style = MaterialTheme.typography.labelLarge,
                                color = CineArkGoldLight,
                                modifier = Modifier.width(34.dp),
                            )
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(CineArkBg.copy(alpha = 0.25f))
                                    .padding(3.dp),
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                BENTO_SUB_SIZE_STEPS.forEach { step ->
                                    val active = settings.subtitleSize == step
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (active) ArkFocusBg else Color.Transparent)
                                            .clickable {
                                                settingsStore?.setSubtitleSize(step)
                                                controller.setAssFontScaleForLabel(step)
                                            }
                                            .padding(vertical = 5.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = step,
                                            fontSize = 12.sp,
                                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                            color = if (active) ArkFocusText else CineArkOnDark.copy(alpha = 0.72f),
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            activeTab == OsdPanel.AUDIO -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 310.dp)
                        .verticalScroll(listScrollState)
                        .padding(vertical = 3.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (audioTracks.isEmpty()) {
                        BentoListCard(
                            title = "无可用音轨",
                            selected = false,
                            focusRequester = firstContentFocus,
                            onMoveUp = focusTab,
                            onMoveLeft = onClosePanel,
                            onClick = onClosePanel,
                        )
                    } else {
                        audioTracks.forEachIndexed { pos, (idx, label) ->
                            val isSel = selectedAud == idx
                            BentoListCard(
                                title = label,
                                subtitle = if (isSel) "当前音轨" else null,
                                badgeRight = if (isSel) "当前" else null,
                                selected = isSel,
                                useSapphireActive = isSel,
                                focusRequester = if (pos == 0) firstContentFocus else null,
                                onMoveUp = if (pos == 0) focusTab else null,
                                onMoveLeft = onClosePanel,
                                onClick = { controller.selectAudioTrack(idx) },
                            )
                        }
                    }
                }
            }

            activeTab == OsdPanel.PLAYBACK && subRoute == PlaybackSubPanel.SPEED -> {
                val selectedSpeedIdx = SPEED_OPTIONS.indices.minByOrNull { abs(SPEED_OPTIONS[it] - currentSpeed) } ?: 2
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SPEED_OPTION_ROWS.forEachIndexed { rowIdx, pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            pair.forEachIndexed { colIdx, sp ->
                                val flatIdx = rowIdx * 2 + colIdx
                                val isSel = abs(currentSpeed - sp) < 0.02f
                                BentoTileContainer(
                                    active = isSel,
                                    focusRequester = if (flatIdx == selectedSpeedIdx) firstContentFocus else null,
                                    onMoveUp = if (rowIdx == 0) focusTab else null,
                                    onMoveLeft = if (colIdx == 0) {
                                        if (openedDirectlyToSub) onClosePanel else {
                                            { onSubRouteChange(null) }
                                        }
                                    } else null,
                                    onClick = {
                                        controller.setPlaybackSpeed(sp)
                                        onSpeedChanged(sp)
                                        if (openedDirectlyToSub) onClosePanel() else onSubRouteChange(null)
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp),
                                ) { _ ->
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(horizontal = 12.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = formatSpeedLabel(sp),
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                            color = Color.White,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    BentoBackTile(
                        label = if (!profile.isTv) "返回" else if (openedDirectlyToSub) "← 返回控制栏" else "← 返回设置",
                        onClick = { if (openedDirectlyToSub) onClosePanel() else onSubRouteChange(null) },
                    )
                }
            }

            activeTab == OsdPanel.PLAYBACK && subRoute == PlaybackSubPanel.VERSION -> {
                val versions = session.item.mediaVersions
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .verticalScroll(listScrollState)
                            .padding(vertical = 3.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        versions.forEachIndexed { pos, ver ->
                            val meta = listOfNotNull(
                                ver.resolution,
                                ver.videoRange,
                                ver.audioSummary,
                                ver.bitrate?.let { "%.1f Mbps".format(it / 1_000_000.0) },
                            ).joinToString(" · ")
                            val isCurrent = ver.id == session.activeVersionId ||
                                (session.activeVersionId == null && ver.id == versions.firstOrNull()?.id)
                            BentoListCard(
                                title = ver.name,
                                subtitle = meta.ifBlank { null },
                                badgeRight = if (isCurrent) "当前" else null,
                                selected = isCurrent,
                                useSapphireActive = isCurrent,
                                focusRequester = if (pos == 0) firstContentFocus else null,
                                onMoveUp = if (pos == 0) focusTab else null,
                                onMoveLeft = { if (openedDirectlyToSub) onClosePanel() else onSubRouteChange(null) },
                                onClick = { if (!isCurrent) onSwitchVersion(ver) },
                            )
                        }
                    }
                    BentoBackTile(
                        label = if (!profile.isTv) "返回" else if (openedDirectlyToSub) "← 返回控制栏" else "← 返回设置",
                        onClick = { if (openedDirectlyToSub) onClosePanel() else onSubRouteChange(null) },
                    )
                }
            }

            activeTab == OsdPanel.PLAYBACK && subRoute == PlaybackSubPanel.INTRO_MARKS -> {
                val segs = controller.introSegments
                val opSeg = segs.firstOrNull { it.kind == IntroKind.OP }
                val edSeg = segs.firstOrNull { it.kind == IntroKind.ED }
                val scopeTag = if (session.item.seriesId != null) "本季" else "本片"
                val hasManual = segs.any { it.source.equals("manual", true) }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(BentoCardShape14)
                            .background(CineArkBg.copy(alpha = 0.18f))
                            .border(1.dp, CineArkGlassBorder, BentoCardShape14)
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = if (opSeg != null) "片头 ${fmtMs(opSeg.startMs)}–${fmtMs(opSeg.endMs)} · ${introSourceDisplayName(opSeg.source)}" else "片头：未识别",
                            style = MaterialTheme.typography.labelSmall,
                            color = CineArkInfoSoft,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = if (edSeg != null) "片尾 ${fmtMs(edSeg.startMs)}–${fmtMs(edSeg.endMs)} · ${introSourceDisplayName(edSeg.source)}" else "片尾：未识别",
                            style = MaterialTheme.typography.labelSmall,
                            color = CineArkWarningSoft,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BentoActionValueTile(
                            title = "片头起点",
                            value = fmtMs(livePosMs),
                            accent = Color.White,
                            focusRequester = firstContentFocus,
                            onMoveUp = focusTab,
                            onClick = { onMarkIntroStart(livePosMs, liveDurMs) },
                            modifier = Modifier.weight(1f),
                        )
                        BentoActionValueTile(
                            title = "片头结束",
                            value = fmtMs(livePosMs),
                            accent = CineArkPrimary,
                            onMoveUp = focusTab,
                            onClick = { onMarkIntroEnd(livePosMs, liveDurMs) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BentoActionValueTile(
                            title = "片尾开始",
                            value = fmtMs(livePosMs),
                            accent = CineArkWarning,
                            onClick = { onMarkOutroStart(livePosMs, liveDurMs) },
                            modifier = Modifier.weight(1f),
                        )
                        BentoActionValueTile(
                            title = if (hasManual) "清除${scopeTag}标记" else "恢复自动识别",
                            value = if (hasManual) "点击清除" else "无手动标记",
                            accent = if (hasManual) CineArkErrorSoft else CineArkOnDark.copy(alpha = 0.52f),
                            onClick = { if (hasManual) onClearIntroMark(liveDurMs) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    BentoBackTile(
                        label = if (!profile.isTv) "返回" else "← 返回设置",
                        onClick = { onSubRouteChange(null) },
                    )
                }
            }

            else -> {
                // OsdPanel.PLAYBACK 根视图：2 列 Bento 磁贴 + 通栏片头片尾标记
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        BentoTileContainer(
                            active = false,
                            focusRequester = firstContentFocus,
                            onMoveUp = focusTab,
                            onClick = { onSubRouteChange(PlaybackSubPanel.SPEED) },
                            modifier = Modifier
                                .weight(1f)
                                .height(74.dp),
                        ) { _ ->
                            Column(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .padding(horizontal = 13.dp, vertical = 11.dp),
                                verticalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Icon(Icons.Rounded.Speed, null, tint = CineArkGoldLight, modifier = Modifier.size(18.dp))
                                Column {
                                    Text("倍速", style = MaterialTheme.typography.labelSmall, color = ArkTextSecondary)
                                    Text(
                                        text = formatSpeedLabel(currentSpeed),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White,
                                    )
                                }
                            }
                        }

                        BentoTileContainer(
                            active = false,
                            onMoveUp = focusTab,
                            onClick = { onAspectModeChange(aspectMode.next()) },
                            modifier = Modifier
                                .weight(1f)
                                .height(74.dp),
                        ) { _ ->
                            Column(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .padding(horizontal = 13.dp, vertical = 11.dp),
                                verticalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Icon(Icons.Rounded.AspectRatio, null, tint = CineArkGoldLight, modifier = Modifier.size(18.dp))
                                Column {
                                    Text("画幅", style = MaterialTheme.typography.labelSmall, color = ArkTextSecondary)
                                    Text(aspectMode.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = Color.White)
                                }
                            }
                        }
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (session.item.mediaVersions.size > 1) {
                            BentoTileContainer(
                                active = false,
                                focusRequester = versionRowFocus,
                                onMoveLeft = onClosePanel,
                                onClick = { onSubRouteChange(PlaybackSubPanel.VERSION) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(74.dp),
                            ) { _ ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .padding(horizontal = 13.dp, vertical = 11.dp),
                                    verticalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Icon(Icons.Rounded.VideoSettings, null, tint = CineArkGoldLight, modifier = Modifier.size(18.dp))
                                    Column {
                                        Text("视频版本", style = MaterialTheme.typography.labelSmall, color = ArkTextSecondary)
                                        Text("共 ${session.item.mediaVersions.size} 版", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = CineArkInfoSoft)
                                    }
                                }
                            }
                        }

                        BentoTileContainer(
                            active = showInfoHud,
                            onMoveLeft = if (session.item.mediaVersions.size <= 1) onClosePanel else null,
                            onClick = onToggleInfoHud,
                            modifier = Modifier
                                .weight(1f)
                                .height(74.dp),
                        ) { _ ->
                            Column(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .padding(horizontal = 13.dp, vertical = 11.dp),
                                verticalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Icon(Icons.Rounded.Info, null, tint = if (showInfoHud) Color.White else CineArkGoldLight, modifier = Modifier.size(18.dp))
                                Column {
                                    Text("信息 HUD", style = MaterialTheme.typography.labelSmall, color = ArkTextSecondary)
                                    Text(if (showInfoHud) "已开启" else "已关闭", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = Color.White)
                                }
                            }
                        }
                    }

                    BentoTileContainer(
                        active = false,
                        onMoveLeft = onClosePanel,
                        onClick = { onSubRouteChange(PlaybackSubPanel.INTRO_MARKS) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { _ ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(Icons.Rounded.Bookmarks, null, tint = CineArkSuccessSoft, modifier = Modifier.size(18.dp))
                            Text(
                                text = "片头片尾标记",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = Color.White,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = formatIntroStatusBrief(controller.introSegments),
                                style = MaterialTheme.typography.labelSmall,
                                color = CineArkSuccessSoft,
                            )
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = ArkTextSecondary, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }

        if (profile.isTv) {
            Spacer(Modifier.height(10.dp))
            val backHint = if (returnToOsd) "返回控制栏" else "返回收起"
            val hintText = when {
                subRoute == PlaybackSubPanel.DANMAKU_PICKER ->
                    "确定输入/选集 · 返回上一步"
                activeTab == OsdPanel.DANMAKU || activeTab == OsdPanel.SUBTITLE ->
                    "↑ 切分类 · ←→ 调档 · 确定 · $backHint"
                else ->
                    "↑ 切分类 · 确定切换 · $backHint"
            }
            Text(
                text = hintText,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 11.sp,
                color = CineArkOnDark.copy(alpha = 0.47f),
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
    }
}

@Composable
private fun BentoTileContainer(
    active: Boolean,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    onMoveUp: (() -> Unit)? = null,
    onMoveLeft: (() -> Unit)? = null,
    onKeyEvent: ((androidx.compose.ui.input.key.KeyEvent) -> Boolean)? = null,
    onClick: () -> Unit,
    content: @Composable (focused: Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused && LocalArkUiProfile.current.useFocusZoom) 1.028f else 1f,
        animationSpec = BentoScaleSpring,
        label = "bentoScale",
    )
    val bgBrush = when {
        active && focused -> BentoTileActiveFocusBrush
        active -> BentoTileActiveBrush
        focused -> BentoTileFocusBrush
        else -> BentoTileIdleBrush
    }
    val borderColor = when {
        focused -> CineArkOnDark.copy(alpha = 0.92f)
        active -> CineArkGoldLight.copy(alpha = 0.60f)
        else -> CineArkGlassBorder
    }
    val borderWidth = if (focused) 1.5.dp else 1.dp

    Box(
        modifier = modifier
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(BentoTileShape)
            .background(bgBrush)
            .border(borderWidth, borderColor, BentoTileShape)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                if (onKeyEvent != null && onKeyEvent(event)) return@onPreviewKeyEvent true
                when (event.key) {
                    Key.DirectionUp -> if (onMoveUp != null) { onMoveUp(); true } else false
                    Key.DirectionLeft -> if (onMoveLeft != null) { onMoveLeft(); true } else false
                    else -> false
                }
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
    ) {
        content(focused)
    }
}

@Composable
private fun BentoOpacitySliderTile(
    opacity: Float,
    onAdjust: (Float) -> Unit,
) {
    val pct = (opacity.coerceIn(0.2f, 1.0f) * 100).toInt()
    val frac = opacity.coerceIn(0.2f, 1.0f)
    BentoTileContainer(
        active = false,
        onKeyEvent = { event ->
            when (event.key) {
                Key.DirectionLeft -> {
                    onAdjust(stepBentoOpacity(opacity, -1))
                    true
                }
                Key.DirectionRight -> {
                    onAdjust(stepBentoOpacity(opacity, +1))
                    true
                }
                else -> false
            }
        },
        onClick = {
            val next = if (opacity >= 0.99f) 0.2f else stepBentoOpacity(opacity, +1)
            onAdjust(next)
        },
        modifier = Modifier.fillMaxWidth(),
    ) { _ ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "不透明度",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = CineArkOnDark.copy(alpha = 0.88f),
                )
                Text(
                    text = "$pct%",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(14.dp)
                    .clip(BentoTrackShape)
                    .background(CineArkGlassHighlightStrong),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(frac)
                        .fillMaxHeight()
                        .clip(BentoTrackShape)
                        .background(BentoOpacityFillBrush),
                )
            }
        }
    }
}

@Composable
private fun BentoCompactValueTile(
    title: String,
    value: String,
    stepTotal: Int,
    stepIndex: Int,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null,
    onStep: (Int) -> Unit,
) {
    BentoTileContainer(
        active = false,
        onClick = { onStep(+1) },
        modifier = modifier.height(84.dp),
    ) { _ ->
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .padding(horizontal = 11.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                color = ArkTextSecondary,
                maxLines = 1,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                leadingIcon?.invoke()
                Text(
                    text = value,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                )
            }
            BentoStepDots(total = stepTotal, activeIndex = stepIndex)
        }
    }
}

@Composable
private fun BentoStepDots(total: Int, activeIndex: Int) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(total) { i ->
            val isActive = i == activeIndex
            Box(
                modifier = Modifier
                    .width(if (isActive) 12.dp else 4.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(if (isActive) Color.White else CineArkGlassHighlightStrong),
            )
        }
    }
}

@Composable
private fun BentoMiniTvAreaIcon(fillFraction: Float, tint: Color) {
    Canvas(modifier = Modifier.size(width = 18.dp, height = 13.dp)) {
        val stroke = 1.3.dp.toPx()
        drawRoundRect(
            color = tint.copy(alpha = 0.85f),
            cornerRadius = CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx()),
            style = Stroke(width = stroke),
        )
        val innerH = (size.height - stroke * 3f).coerceAtLeast(2f)
        val fillH = (innerH * fillFraction.coerceIn(0.18f, 1f)).coerceAtLeast(2f)
        drawRoundRect(
            color = tint.copy(alpha = 0.9f),
            topLeft = Offset(stroke * 1.5f, stroke * 1.5f),
            size = Size(size.width - stroke * 3f, fillH),
            cornerRadius = CornerRadius(1.2.dp.toPx(), 1.2.dp.toPx()),
        )
    }
}

@Composable
private fun BentoListCard(
    title: String,
    subtitle: String? = null,
    badges: List<String> = emptyList(),
    badgeRight: String? = null,
    selected: Boolean,
    useSapphireActive: Boolean = false,
    focusRequester: FocusRequester? = null,
    onMoveUp: (() -> Unit)? = null,
    onMoveLeft: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    BentoTileContainer(
        active = useSapphireActive && selected,
        focusRequester = focusRequester,
        onMoveUp = onMoveUp,
        onMoveLeft = onMoveLeft,
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
    ) { _ ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 13.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontSize = 13.5.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = ArkTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            badges.forEach { b ->
                Box(
                    modifier = Modifier
                        .clip(BentoBadgeShape)
                        .background(CineArkGlassHighlight)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(b, fontSize = 10.sp, color = CineArkOnDark.copy(alpha = 0.88f), maxLines = 1)
                }
            }
            when {
                !badgeRight.isNullOrBlank() -> Box(
                    modifier = Modifier
                        .clip(BentoPillShape)
                        .background(if (selected) ArkFocusBg else CineArkGlassBorder)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text(
                        badgeRight,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (selected) ArkFocusText else Color.White,
                    )
                }
                selected -> Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "已选中",
                    tint = CineArkPrimary,
                    modifier = Modifier.size(17.dp),
                )
            }
        }
    }
}

@Composable
private fun BentoActionValueTile(
    title: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    onMoveUp: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    BentoTileContainer(
        active = false,
        focusRequester = focusRequester,
        onMoveUp = onMoveUp,
        onClick = onClick,
        modifier = modifier.height(64.dp),
    ) { _ ->
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(title, style = MaterialTheme.typography.labelSmall, color = CineArkOnDark.copy(alpha = 0.65f), maxLines = 1)
            Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = accent, maxLines = 1)
        }
    }
}

@Composable
private fun BentoBackTile(
    label: String,
    onClick: () -> Unit,
) {
    BentoTileContainer(
        active = false,
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
    ) { _ ->
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 9.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontSize = 12.5.sp,
                color = CineArkGoldLight,
            )
        }
    }
}

@Composable
private fun BentoOffsetStepperTile(
    offsetMs: Long,
    onAdjust: (Long) -> Unit,
    onReset: () -> Unit,
) {
    BentoTileContainer(
        active = offsetMs != 0L,
        onKeyEvent = { event ->
            when (event.key) {
                Key.DirectionLeft -> {
                    onAdjust(-DANMAKU_OFFSET_FINE_STEP_MS)
                    true
                }
                Key.DirectionRight -> {
                    onAdjust(+DANMAKU_OFFSET_FINE_STEP_MS)
                    true
                }
                else -> false
            }
        },
        onClick = onReset,
        modifier = Modifier.fillMaxWidth(),
    ) { _ ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "时间偏移",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = CineArkOnDark.copy(alpha = 0.88f),
                )
                Text(
                    text = formatDanmakuOffsetLabel(offsetMs),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (offsetMs == 0L) Color.White else CineArkGoldLight,
                )
            }
            Text(
                text = "← 提前 0.5s  ·  确定归零  ·  延后 0.5s →",
                style = MaterialTheme.typography.labelSmall,
                fontSize = 11.sp,
                color = ArkTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun BentoMiniPillButton(
    label: String,
    highlighted: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BentoTileContainer(
        active = highlighted,
        onClick = onClick,
        modifier = modifier.height(36.dp),
    ) { _ ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (highlighted) CineArkGoldLight else Color.White,
                maxLines = 1,
            )
        }
    }
}

/**
 * TV 两段式弹幕搜索输入框：
 * - 浏览态：仅聚焦外层容器，不主动弹出软键盘；按确定切入编辑态。
 * - 编辑态：聚焦 BasicTextField 并唤起输入法；按搜索/完成触发查询，按返回仅退出编辑态。
 */
@Composable
private fun BentoDanmakuSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    onSubmit: () -> Unit,
    focusRequester: FocusRequester? = null,
    onMoveUp: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val isTv = LocalArkUiProfile.current.isTv
    var editing by remember { mutableStateOf(!isTv) }
    var focused by remember { mutableStateOf(false) }
    val innerFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(editing) {
        if (editing && isTv) {
            delay(32)
            runCatching { innerFocus.requestFocus() }
            keyboard?.show()
        }
    }

    Box(
        modifier = modifier
            .height(42.dp)
            .clip(BentoTileShape)
            .background(if (focused || editing) BentoTileFocusBrush else BentoTileIdleBrush)
            .border(
                width = if (focused || editing) 1.5.dp else 1.dp,
                color = if (focused || editing) CineArkOnDark.copy(alpha = 0.92f) else CineArkGlassBorder,
                shape = BentoTileShape,
            )
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { st ->
                focused = st.isFocused || st.hasFocus
                if (!st.hasFocus && isTv && editing) {
                    editing = false
                    keyboard?.hide()
                }
            }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                if (editing && isTv) {
                    when (event.key) {
                        Key.Back, Key.Escape -> {
                            editing = false
                            keyboard?.hide()
                            focusRequester?.let { runCatching { it.requestFocus() } }
                            true
                        }
                        else -> false
                    }
                } else {
                    when (event.key) {
                        Key.DirectionUp -> if (onMoveUp != null) { onMoveUp(); true } else false
                        Key.Enter, Key.DirectionCenter, Key.NumPadEnter -> {
                            editing = true
                            true
                        }
                        else -> false
                    }
                }
            }
            .then(
                if (!editing) {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { editing = true },
                    )
                } else Modifier,
            )
            .padding(horizontal = 11.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = null,
                tint = if (focused || editing) CineArkGoldLight else ArkTextSecondary,
                modifier = Modifier.size(16.dp),
            )
            if (!editing) {
                Text(
                    text = value.ifBlank { "按确定输入片名" },
                    style = MaterialTheme.typography.bodyMedium,
                    fontSize = 13.sp,
                    color = if (value.isBlank()) ArkTextSecondary else Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            } else {
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    cursorBrush = SolidColor(CineArkGoldLight),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 13.sp,
                        color = Color.White,
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            if (isTv) editing = false
                            keyboard?.hide()
                            onSubmit()
                        },
                        onDone = {
                            if (isTv) editing = false
                            keyboard?.hide()
                            onSubmit()
                        },
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(innerFocus),
                )
            }
        }
    }
}
