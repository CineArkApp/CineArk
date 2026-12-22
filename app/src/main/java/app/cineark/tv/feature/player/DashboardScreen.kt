package app.cineark.tv.feature.player

import android.os.Build
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import app.cineark.tv.core.ui.adaptive.ArkAdaptiveSheet
import app.cineark.tv.core.ui.adaptive.ArkDashboardNavChrome
import app.cineark.tv.core.ui.adaptive.ArkInputMode
import app.cineark.tv.core.ui.adaptive.HeroThumbClickAction
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.arkCardHighlight
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.adaptive.resolveDashboardNavChrome
import app.cineark.tv.core.ui.adaptive.resolveHeroThumbClickAction
import app.cineark.tv.core.ui.adaptive.resolveLibraryDirectoryColumns
import app.cineark.tv.core.ui.adaptive.resolveShouldAutoPlayHeroTrailer
import app.cineark.tv.core.ui.adaptive.resolveShouldShowHeroThumbStrip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.cineark.tv.BuildConfig
import app.cineark.tv.R
import app.cineark.tv.core.ui.theme.ArkAccentGold
import app.cineark.tv.core.ui.theme.ArkBgDeep
import app.cineark.tv.core.ui.theme.ArkCardCaption
import app.cineark.tv.core.ui.theme.ArkCardMetrics
import app.cineark.tv.core.ui.theme.ArkCardRatingText
import app.cineark.tv.core.ui.theme.ArkCardShape
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkHintGrey
import app.cineark.tv.core.ui.theme.ArkMediaBookshelfRow
import app.cineark.tv.core.ui.theme.ArkMediaCard
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CardIdleBg
import app.cineark.tv.core.ui.theme.CineArkAccent
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkCanvasElevated
import app.cineark.tv.core.ui.theme.CineArkControlIdle
import app.cineark.tv.core.ui.theme.CineArkError
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassFill
import app.cineark.tv.core.ui.theme.CineArkGlassFillStrong
import app.cineark.tv.core.ui.theme.CineArkGlassFillWarm
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGlassHighlightStrong
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkOnDark
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.CineArkScrimMedium
import app.cineark.tv.core.ui.theme.CineArkScrimSolid
import app.cineark.tv.core.ui.theme.CineArkSuccess
import app.cineark.tv.core.ui.theme.CineArkSurface
import app.cineark.tv.core.ui.theme.CineArkSurfaceElevated
import app.cineark.tv.core.ui.theme.CineArkSurfaceWarm
import app.cineark.tv.core.ui.theme.CineArkCardBackdropBrush
import app.cineark.tv.core.ui.theme.CineArkCardBottomVignette
import app.cineark.tv.core.ui.theme.CineArkTextBody
import app.cineark.tv.core.ui.theme.CineArkTextDim
import app.cineark.tv.core.ui.theme.ImagePaletteExtractor
import app.cineark.tv.core.ui.theme.ArkPivotScrollAnimationSpec
import app.cineark.tv.core.ui.theme.arkCardFocus
import app.cineark.tv.core.ui.theme.arkHorizontalKeyThrottle
import app.cineark.tv.core.ui.theme.arkVerticalKeyThrottle
import app.cineark.tv.core.ui.theme.optionalFocusRequesters
import app.cineark.tv.core.ui.theme.rememberArkPivotBringIntoViewSpec
import app.cineark.tv.core.data.home.ChartWork
import app.cineark.tv.core.data.home.HomeChartLayoutPolicy
import app.cineark.tv.core.data.home.HomeChartRow
import app.cineark.tv.core.data.home.formatChartSourceLabel
import app.cineark.tv.feature.metadata.AggregatedMetadata
import app.cineark.tv.feature.server.HomeLibrarySection
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaLibraryView

/** Dashboard 顶部标签（顶栏标签：推荐 / 媒体库 / 收藏）。 */
enum class DashboardTab { HOME, LIBRARY, FAVORITES }

/** 首页返回焦点目标（精确记录来源分区与条目键，避免跨栏同 ID 串位）。 */
data class DashboardReturnFocus(
    val sectionKey: String,
    val itemKey: String,
    val fallbackIndex: Int = 0,
)

internal const val DASHBOARD_RETURN_TOPBAR_SECTION = "topbar"
internal const val DASHBOARD_RETURN_HERO_SECTION = "hero"
internal const val DASHBOARD_RETURN_VIEW_ALL_KEY = "__view_all__"

internal const val TOPBAR_IDX_ACCOUNT = 0
internal const val TOPBAR_IDX_HOME = 1
internal const val TOPBAR_IDX_LIBRARY = 2
internal const val TOPBAR_IDX_FAVORITES = 3
internal const val TOPBAR_IDX_SEARCH = 4
internal const val TOPBAR_IDX_SETTINGS = 5
internal const val TOPBAR_ITEM_COUNT = 6

internal fun formatTopBarClock(
    epochMillis: Long,
    timeZone: TimeZone = TimeZone.getDefault(),
): String {
    val sdf = SimpleDateFormat("HH:mm", Locale.US)
    sdf.timeZone = timeZone
    return sdf.format(Date(epochMillis))
}

internal data class DashboardSectionEntry(
    val sectionKey: String,
    val columnIndex: Int,
    val itemKeys: List<String>,
    val hasViewAllTail: Boolean = false,
)

internal data class ResolvedDashboardReturnTarget(
    val sectionKey: String,
    val columnIndex: Int,
    val itemIndex: Int,
    val isHero: Boolean = false,
)

internal fun resolveDashboardRowItemIndex(
    itemKeys: List<String>,
    targetKey: String,
    fallbackIndex: Int,
    hasViewAllTail: Boolean = false,
): Int {
    if (targetKey == DASHBOARD_RETURN_VIEW_ALL_KEY && hasViewAllTail) {
        return itemKeys.size
    }
    val exact = itemKeys.indexOf(targetKey)
    if (exact >= 0) return exact
    if (itemKeys.isNotEmpty()) return fallbackIndex.coerceIn(0, itemKeys.lastIndex)
    return if (hasViewAllTail) 0 else -1
}

internal fun resolveDashboardReturnTarget(
    target: DashboardReturnFocus,
    entries: List<DashboardSectionEntry>,
): ResolvedDashboardReturnTarget? {
    if (entries.isEmpty()) return null
    val exactEntry = entries.firstOrNull { it.sectionKey == target.sectionKey }
    if (exactEntry != null) {
        val idx = resolveDashboardRowItemIndex(
            itemKeys = exactEntry.itemKeys,
            targetKey = target.itemKey,
            fallbackIndex = target.fallbackIndex,
            hasViewAllTail = exactEntry.hasViewAllTail,
        )
        if (idx >= 0) {
            return ResolvedDashboardReturnTarget(
                sectionKey = exactEntry.sectionKey,
                columnIndex = exactEntry.columnIndex,
                itemIndex = idx,
                isHero = exactEntry.sectionKey == DASHBOARD_RETURN_HERO_SECTION,
            )
        }
    }
    val fallbackEntry = if (target.sectionKey != DASHBOARD_RETURN_HERO_SECTION) {
        entries.firstOrNull {
            it.sectionKey != DASHBOARD_RETURN_HERO_SECTION && (it.itemKeys.isNotEmpty() || it.hasViewAllTail)
        } ?: entries.firstOrNull { it.itemKeys.isNotEmpty() || it.hasViewAllTail }
    } else {
        entries.firstOrNull { it.itemKeys.isNotEmpty() || it.hasViewAllTail }
    } ?: return null
    return ResolvedDashboardReturnTarget(
        sectionKey = fallbackEntry.sectionKey,
        columnIndex = fallbackEntry.columnIndex,
        itemIndex = 0,
        isHero = fallbackEntry.sectionKey == DASHBOARD_RETURN_HERO_SECTION,
    )
}

// —— Dashboard 语义色板与静态绘制缓存（避免重组与每帧动画重复分配） ——
private val DashboardBg = ArkBgDeep
private val DashboardHeroGradientTop = ArkAccentGold
private val DashboardCardBg = CardIdleBg
private val CineArkGoldBrush = Brush.horizontalGradient(
    listOf(CineArkGoldLight, CineArkPrimary),
)
private val CineArkBeamBrush = Brush.horizontalGradient(
    listOf(CineArkGoldLight, CineArkPrimary, CineArkAccent),
)
private val DashboardLibraryTileBrush = Brush.linearGradient(
    listOf(CineArkSurfaceWarm, CineArkSurface),
)
private val ViewAllIdleBrush = Brush.linearGradient(
    listOf(CineArkSurfaceElevated, ArkBgDeep),
)
private val TopBarDockBorderBrush = Brush.verticalGradient(
    listOf(CineArkGoldLight.copy(alpha = 0.28f), CineArkGlassBorder),
)
private val TopBarScrimBrush = Brush.verticalGradient(
    colorStops = arrayOf(
        0f to CineArkBg.copy(alpha = 0.78f),
        0.55f to CineArkBg.copy(alpha = 0.28f),
        1f to Color.Transparent,
    ),
)
private val AmbientBaseScrimBrush = Brush.verticalGradient(
    colorStops = arrayOf(
        0f to CineArkCanvasElevated,
        0.45f to ArkBgDeep,
        1f to CineArkScrimSolid,
    ),
)
private val HeroFallbackBrush = Brush.verticalGradient(
    colors = listOf(DashboardHeroGradientTop.copy(alpha = 0.5f), DashboardBg),
)
private val HeroLeftScrimBrush = Brush.horizontalGradient(
    colorStops = arrayOf(
        0f to ArkBgDeep.copy(alpha = 0.80f),
        0.46f to ArkBgDeep.copy(alpha = 0.40f),
        1f to Color.Transparent,
    ),
)
private val HeroBottomScrimBrush = Brush.verticalGradient(
    colorStops = arrayOf(
        0f to Color.Transparent,
        0.55f to ArkBgDeep.copy(alpha = 0.40f),
        1f to ArkBgDeep.copy(alpha = 0.95f),
    ),
)
private val HeroMobileBottomScrimBrush = Brush.verticalGradient(
    colorStops = arrayOf(
        0.00f to Color.Transparent,
        0.50f to Color.Transparent,
        0.72f to ArkBgDeep.copy(alpha = 0.56f),
        0.88f to ArkBgDeep.copy(alpha = 0.88f),
        1.00f to ArkBgDeep,
    ),
)
private val MobileTopBarScrimBrush = Brush.verticalGradient(
    colorStops = arrayOf(
        0.00f to ArkBgDeep.copy(alpha = 0.44f),
        0.62f to ArkBgDeep.copy(alpha = 0.14f),
        1.00f to Color.Transparent,
    ),
)
private val ResumePillShape = RoundedCornerShape(percent = 50)
private val TopBarDockShape = RoundedCornerShape(ArkCardMetrics.DockCornerRadius)
private val TopBarItemShape = RoundedCornerShape(ArkCardMetrics.DockItemCornerRadius)
private val TopBarLogoShape = RoundedCornerShape(6.dp)
private val ResumePanelShape = RoundedCornerShape(17.dp)
private val ResumeActionShape = RoundedCornerShape(10.dp)
private val LibraryBadgeShape = RoundedCornerShape(6.dp)
private val HeroThumbShape = RoundedCornerShape(ArkCardMetrics.CompactCornerRadius)
private val HeroRatingPillShape = RoundedCornerShape(3.dp)
private val TopBarScaleSpec = tween<Float>(durationMillis = 150, easing = FastOutSlowInEasing)
private val DASHBOARD_TYPE_ORDER = listOf(
    ItemType.MOVIE, ItemType.SERIES, ItemType.EPISODE,
    ItemType.SEASON, ItemType.MUSIC, ItemType.OTHER,
)
private val FAVORITES_TYPE_ORDER = listOf(
    ItemType.MOVIE, ItemType.EPISODE, ItemType.SERIES,
    ItemType.SEASON, ItemType.MUSIC, ItemType.OTHER,
)

private class AmbientRadialCache {
    var lastColor: Color = Color.Unspecified
    var lastWidth: Float = -1f
    var lastHeight: Float = -1f
    var brush: Brush? = null

    fun resolve(color: Color, width: Float, height: Float): Brush {
        val cached = brush
        if (cached != null && lastColor == color && lastWidth == width && lastHeight == height) {
            return cached
        }
        val next = Brush.radialGradient(
            colorStops = arrayOf(
                0f to color.copy(alpha = 0.30f),
                0.55f to color.copy(alpha = 0.11f),
                1f to Color.Transparent,
            ),
            center = Offset(width * 0.28f, height * 0.08f),
            radius = width * 0.85f,
        )
        lastColor = color
        lastWidth = width
        lastHeight = height
        brush = next
        return next
    }
}

/**
 * Dashboard 首屏。
 *
 * 顶栏导航结构（CineArk 三翼布局）：
 *   左翼：CineArk 品牌徽标 + 琥珀细线 + 服务器身份卡（含在线微点）
 *   中翼：悬浮磨砂 Ark Dock（「推荐」「媒体库」「收藏」）
 *   右翼：搜索胶囊 + 设置方圆钮 + 实时等宽 TV 时钟
 * 内容区：全宽 Hero 焦点轮播 + 继续观看 / 媒体库 / 分类海报行；
 * 卡片聚焦使用琥珀金外框 + 缩放 + 主色环境光晕。
 */
@Composable
fun DashboardScreen(
    items: List<LibraryItem>,
    selectedTab: DashboardTab,
    onTabSelected: (DashboardTab) -> Unit,
    onItemClick: (LibraryItem) -> Unit,
    onSearchClick: () -> Unit = {},
    onSettingsClick: () -> Unit = {},
    onAccountClick: () -> Unit = {},
    onOpenLibrary: (ItemType?, String?) -> Unit = { _, _ -> },
    heroItems: List<LibraryItem> = emptyList(),
    heroMetadata: AggregatedMetadata? = null,
    heroTrailerUrl: String? = null,
    heroMetadataFlow: StateFlow<AggregatedMetadata?>? = null,
    heroTrailerUrlFlow: StateFlow<String?>? = null,
    onHeroFocusChanged: (LibraryItem) -> Unit = {},
    hideHomeRecommendations: Boolean = false,
    homeCharts: List<HomeChartRow> = emptyList(),
    onChartWorkClick: (ChartWork) -> Unit = {},
    libraryViews: List<MediaLibraryView> = emptyList(),
    librarySections: List<HomeLibrarySection> = emptyList(),
    landscapePoster: Boolean = false,
    homeChartLayouts: String = "",
    showCardWatchIndicators: Boolean = true,
    showCardRatings: Boolean = true,
    ratingSources: String = app.cineark.tv.core.settings.AppSettingsStore.DEFAULT_RATING_SOURCES,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    unpinLeftFocus: Boolean = false,
    onLibraryViewClick: (MediaLibraryView) -> Unit = {},
    onRemoveResume: (LibraryItem) -> Unit = {},
    accountLabel: String? = null,
    accountAvatarUrl: String? = null,
    loading: Boolean = false,
    error: String? = null,
    resumeItems: List<LibraryItem> = emptyList(),
    listState: androidx.compose.foundation.lazy.LazyListState? = null,
    favoritesListState: androidx.compose.foundation.lazy.LazyListState? = null,
    rowListStates: MutableMap<String, androidx.compose.foundation.lazy.LazyListState>? = null,
    externalHeroIndex: Int? = null,
    onHeroIndexChange: ((Int) -> Unit)? = null,
    initialHeroLandedExternal: Boolean? = null,
    onInitialHeroLanded: (() -> Unit)? = null,
    returnFocus: DashboardReturnFocus? = null,
    onSaveReturnFocus: ((DashboardReturnFocus) -> Unit)? = null,
    onReturnFocusConsumed: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    // 全屏 Hero + 滚动栏目；悬浮顶栏覆盖在 Hero 之上，下滚后自动淡出，聚焦/回到顶部即恢复。
    val contentFocusRequester = remember { FocusRequester() }
    val topBarRequesters = remember { List(TOPBAR_ITEM_COUNT) { FocusRequester() } }
    var lastTopBarIndex by remember {
        mutableIntStateOf(
            when (selectedTab) {
                DashboardTab.LIBRARY -> TOPBAR_IDX_LIBRARY
                DashboardTab.FAVORITES -> TOPBAR_IDX_FAVORITES
                DashboardTab.HOME -> TOPBAR_IDX_HOME
            },
        )
    }
    val uiProfile = LocalArkUiProfile.current
    val dimens = LocalArkDimens.current
    val navChrome = resolveDashboardNavChrome(uiProfile)
    val isCompactChrome = navChrome == ArkDashboardNavChrome.COMPACT_TOP_AND_BOTTOM
    val scope = rememberCoroutineScope()
    val contentItems = remember(selectedTab, items, librarySections) {
        dashboardItems(selectedTab, items, librarySections)
    }
    val hasFocusableContent = when (selectedTab) {
        DashboardTab.LIBRARY -> libraryViews.isNotEmpty()
        DashboardTab.FAVORITES -> contentItems.isNotEmpty()
        DashboardTab.HOME -> contentItems.isNotEmpty() || homeCharts.isNotEmpty() || libraryViews.isNotEmpty() || resumeItems.isNotEmpty()
    }
    var topBarFocused by remember { mutableStateOf(false) }
    var heroFocused by remember { mutableStateOf(false) }
    var returnToHeroSignal by remember { mutableIntStateOf(0) }
    val focusedBodyImageUrlFlow = remember { MutableStateFlow<String?>(null) }
    var resumeMenuTarget by remember { mutableStateOf<LibraryItem?>(null) }
    ArkBackHandler(enabled = resumeMenuTarget != null) { resumeMenuTarget = null }
    val internalListState = rememberLazyListState()
    val effectiveListState = listState ?: internalListState
    val internalFavListState = rememberLazyListState()
    val effectiveFavListState = favoritesListState ?: internalFavListState
    val internalRowListStates = remember { mutableMapOf<String, androidx.compose.foundation.lazy.LazyListState>() }
    val effectiveRowListStates = rowListStates ?: internalRowListStates
    val effectiveHeroItems = if (selectedTab == DashboardTab.HOME && heroItems.isNotEmpty()) heroItems else contentItems
    val showHero = selectedTab == DashboardTab.HOME && !hideHomeRecommendations && effectiveHeroItems.isNotEmpty()
    LaunchedEffect(returnFocus, selectedTab) {
        if (returnFocus?.sectionKey != DASHBOARD_RETURN_TOPBAR_SECTION) return@LaunchedEffect
        val idx = returnFocus.itemKey.toIntOrNull()?.coerceIn(0, TOPBAR_ITEM_COUNT - 1)
            ?: returnFocus.fallbackIndex.coerceIn(0, TOPBAR_ITEM_COUNT - 1)
        if (selectedTab == DashboardTab.HOME &&
            (effectiveListState.firstVisibleItemIndex > 0 || effectiveListState.firstVisibleItemScrollOffset > 0)
        ) {
            effectiveListState.scrollToItem(0, 0)
        }
        for (attempt in 0 until 12) {
            yield()
            val ok = runCatching { topBarRequesters[idx].requestFocus() }.isSuccess
            if (ok) {
                lastTopBarIndex = idx
                break
            }
            delay(35)
        }
        onReturnFocusConsumed?.invoke()
    }
    val shouldBackToHero by remember(selectedTab, showHero, effectiveListState, uiProfile.isTv) {
        derivedStateOf {
            shouldDashboardBackReturnToHero(
                selectedTab = selectedTab,
                showHero = showHero,
                firstVisibleItemIndex = effectiveListState.firstVisibleItemIndex,
                firstVisibleItemScrollOffset = effectiveListState.firstVisibleItemScrollOffset,
                heroFocused = heroFocused,
                requireHeroFocus = uiProfile.isTv,
            )
        }
    }
    ArkBackHandler(enabled = resumeMenuTarget == null && shouldBackToHero) {
        if (selectedTab != DashboardTab.HOME) {
            onTabSelected(DashboardTab.HOME)
        }
        returnToHeroSignal++
    }
    val showAmbientBackdrop by remember(selectedTab, showHero, effectiveListState) {
        derivedStateOf {
            selectedTab != DashboardTab.HOME ||
                !showHero ||
                effectiveListState.firstVisibleItemIndex > 0 ||
                effectiveListState.firstVisibleItemScrollOffset > 140
        }
    }
    val showTopBar by remember(selectedTab, effectiveListState) {
        derivedStateOf {
            selectedTab != DashboardTab.HOME ||
                (effectiveListState.firstVisibleItemIndex == 0 && effectiveListState.firstVisibleItemScrollOffset < 120) ||
                topBarFocused
        }
    }
    val topBarCanFocus by remember(selectedTab, effectiveListState) {
        derivedStateOf {
            selectedTab != DashboardTab.HOME || effectiveListState.firstVisibleItemIndex == 0 || topBarFocused
        }
    }
    val topBarAlphaState = animateFloatAsState(
        targetValue = if (showTopBar) 1f else 0f,
        animationSpec = tween(durationMillis = 140, easing = FastOutSlowInEasing),
        label = "dashboardTopBarAlpha",
    )
    val topBarTranslationYState = animateFloatAsState(
        targetValue = if (showTopBar) 0f else -110f,
        animationSpec = tween(durationMillis = 150, easing = FastOutSlowInEasing),
        label = "dashboardTopBarTranslateY",
    )
    val returnToTopBar: () -> Unit = {
        scope.launch {
            if (selectedTab == DashboardTab.HOME) {
                if (effectiveListState.firstVisibleItemIndex == 0 && effectiveListState.firstVisibleItemScrollOffset > 0) {
                    effectiveListState.animateScrollBy(-effectiveListState.firstVisibleItemScrollOffset.toFloat(), ArkPivotScrollAnimationSpec)
                } else if (effectiveListState.firstVisibleItemIndex > 0) {
                    effectiveListState.scrollToItem(0, 0)
                }
            }
            runCatching { topBarRequesters[lastTopBarIndex.coerceIn(0, TOPBAR_ITEM_COUNT - 1)].requestFocus() }
        }
    }
    Box(
        modifier
            .fillMaxSize()
            .background(DashboardBg)
            .arkVerticalKeyThrottle(repeatIntervalMs = 225L, enabled = { resumeMenuTarget == null })
            // TV 遥控器 DOWN：从顶栏任意按钮强制下移到内容区（多帧重试，确保离开顶栏不失焦）。
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown &&
                    topBarFocused && resumeMenuTarget == null && hasFocusableContent
                ) {
                    scope.launch {
                        if (showHero && selectedTab == DashboardTab.HOME) {
                            val stripState = effectiveRowListStates.getOrPut(DASHBOARD_RETURN_HERO_SECTION) {
                                androidx.compose.foundation.lazy.LazyListState()
                            }
                            val targetIdx = (externalHeroIndex ?: 0).coerceIn(0, (effectiveHeroItems.size - 1).coerceAtLeast(0))
                            if (stripState.layoutInfo.visibleItemsInfo.none { it.index == targetIdx }) {
                                stripState.scrollToItem(targetIdx)
                            }
                        }
                        for (attempt in 0 until 6) {
                            yield()
                            if (runCatching { contentFocusRequester.requestFocus() }.isSuccess) break
                            delay(24)
                        }
                    }
                    true
                } else false
            },
    ) {
        // 第二屏及以下动态流体环境光晕背景（独立组件，零重组影响内容区）。
        DashboardAmbientBackdrop(
            focusedImageUrlFlow = focusedBodyImageUrlFlow,
            visible = showAmbientBackdrop,
            modifier = Modifier.fillMaxSize(),
        )
        // 顶层滚动容器：LazyColumn 按需渲染媒体库/公共榜单/分类横栏，Hero 从 y=0 全屏铺底（或按设置隐藏）。
        DashboardContent(
            items = contentItems,
            heroItems = effectiveHeroItems,
            heroMetadata = heroMetadata,
            heroTrailerUrl = heroTrailerUrl,
            heroMetadataFlow = heroMetadataFlow,
            heroTrailerUrlFlow = heroTrailerUrlFlow,
            onHeroFocusChanged = onHeroFocusChanged,
            onHeroFocusStateChanged = { heroFocused = it },
            returnToHeroSignal = returnToHeroSignal,
            onBodyCardFocused = { url -> if (!url.isNullOrBlank()) focusedBodyImageUrlFlow.value = url },
            hideHomeRecommendations = hideHomeRecommendations,
            homeCharts = if (selectedTab == DashboardTab.HOME) homeCharts else emptyList(),
            onChartWorkClick = onChartWorkClick,
            tab = selectedTab,
            onItemClick = onItemClick,
            onOpenLibrary = onOpenLibrary,
            libraryViews = libraryViews,
            librarySections = librarySections,
            landscapePoster = landscapePoster,
            homeChartLayouts = homeChartLayouts,
            showCardWatchIndicators = showCardWatchIndicators,
            showCardRatings = showCardRatings,
            ratingSources = ratingSources,
            cardGlowEnabled = cardGlowEnabled,
            cardBorderBreathingEnabled = cardBorderBreathingEnabled,
            unpinLeftFocus = unpinLeftFocus,
            onLibraryViewClick = onLibraryViewClick,
            onResumeLongPress = { resumeMenuTarget = it },
            onNavigateUpToTopBar = returnToTopBar,
            loading = loading,
            error = error,
            resumeItems = resumeItems,
            contentFocusRequester = contentFocusRequester,
            listState = effectiveListState,
            favoritesListState = effectiveFavListState,
            rowListStates = effectiveRowListStates,
            externalHeroIndex = externalHeroIndex,
            onHeroIndexChange = onHeroIndexChange,
            initialHeroLandedExternal = initialHeroLandedExternal,
            onInitialHeroLanded = onInitialHeroLanded,
            returnFocus = returnFocus?.takeUnless { it.sectionKey == DASHBOARD_RETURN_TOPBAR_SECTION },
            onSaveReturnFocus = onSaveReturnFocus,
            onReturnFocusConsumed = onReturnFocusConsumed,
            modifier = Modifier.fillMaxSize(),
        )
        // 顶部柔和暗角渐隐遮罩：保证亮色雪山等剧照上的无框文字、底条与实时时钟清晰锐利。
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .height(if (isCompactChrome) 88.dp else 96.dp)
                .graphicsLayer {
                    alpha = topBarAlphaState.value
                    translationY = topBarTranslationYState.value
                }
                .background(if (isCompactChrome) MobileTopBarScrimBrush else TopBarScrimBrush),
        )
        val saveTopBarFocus: (Int) -> Unit = { idx ->
            onSaveReturnFocus?.invoke(
                DashboardReturnFocus(DASHBOARD_RETURN_TOPBAR_SECTION, idx.toString(), idx),
            )
        }
        if (isCompactChrome) {
            val compactTopSafe = rememberCompactTopSafePadding(extra = 10.dp)
            DashboardCompactTopBar(
                accountLabel = accountLabel,
                accountAvatarUrl = accountAvatarUrl,
                onAccountClick = {
                    saveTopBarFocus(TOPBAR_IDX_ACCOUNT)
                    onAccountClick()
                },
                onSettingsClick = {
                    saveTopBarFocus(TOPBAR_IDX_SETTINGS)
                    onSettingsClick()
                },
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .horizontalDisplayCutoutPadding()
                    .padding(
                        start = dimens.pageMarginHorizontal,
                        end = dimens.pageMarginHorizontal,
                        top = compactTopSafe,
                        bottom = 8.dp,
                    ),
            )
            DashboardMobileBottomBar(
                selectedTab = selectedTab,
                onTabSelected = { tab ->
                    onReturnFocusConsumed?.invoke()
                    onTabSelected(tab)
                },
                onSearchClick = {
                    saveTopBarFocus(TOPBAR_IDX_SEARCH)
                    onSearchClick()
                },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        } else {
            // 悬浮顶栏始终挂载在树内（仅通过透明度/位移平滑收起），确保从 Hero 按上键可随时回到原按钮。
            DashboardTopBar(
                selectedTab = selectedTab,
                librarySelected = selectedTab == DashboardTab.LIBRARY,
                onTabSelected = { tab ->
                    onReturnFocusConsumed?.invoke()
                    onTabSelected(tab)
                },
                onLibraryClick = {
                    onReturnFocusConsumed?.invoke()
                    onTabSelected(DashboardTab.LIBRARY)
                },
                onSearchClick = {
                    saveTopBarFocus(TOPBAR_IDX_SEARCH)
                    onSearchClick()
                },
                onSettingsClick = {
                    saveTopBarFocus(TOPBAR_IDX_SETTINGS)
                    onSettingsClick()
                },
                onAccountClick = {
                    saveTopBarFocus(TOPBAR_IDX_ACCOUNT)
                    onAccountClick()
                },
                accountLabel = accountLabel,
                accountAvatarUrl = accountAvatarUrl,
                itemFocusRequesters = topBarRequesters,
                onItemFocused = { lastTopBarIndex = it },
                onFocusChanged = { topBarFocused = it },
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .padding(horizontal = dimens.pageMarginHorizontal, vertical = 18.dp)
                    .graphicsLayer {
                        alpha = topBarAlphaState.value
                        translationY = topBarTranslationYState.value
                    }
                    .focusProperties { canFocus = topBarCanFocus },
            )
        }
        // 「继续观看」卡片长按右侧面板（手机竖屏切换为底部弹窗，删除该继续播放条目）。
        val target = resumeMenuTarget
        if (target != null) {
            if (uiProfile.useBottomSheetForPanels) {
                ArkAdaptiveSheet(
                    visible = true,
                    onDismiss = { resumeMenuTarget = null },
                    title = target.seriesName?.takeIf { it.isNotBlank() } ?: target.name,
                ) {
                    ResumeDeleteActionRow(
                        autoFocus = false,
                        onRemove = {
                            resumeMenuTarget = null
                            onRemoveResume(target)
                        },
                    )
                }
            } else {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(CineArkScrimMedium)
                        .then(
                            if (!uiProfile.isTv) {
                                Modifier.clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = { resumeMenuTarget = null },
                                )
                            } else {
                                Modifier
                            },
                        ),
                ) {
                    ResumeActionSidePanel(
                        item = target,
                        onRemove = {
                            resumeMenuTarget = null
                            onRemoveResume(target)
                        },
                        modifier = Modifier.align(Alignment.CenterEnd),
                    )
                }
            }
        }
    }
}

@Composable
private fun ResumeDeleteActionRow(
    autoFocus: Boolean,
    onRemove: () -> Unit,
) {
    val firstFocus = remember { FocusRequester() }
    if (autoFocus) {
        LaunchedEffect(Unit) { runCatching { firstFocus.requestFocus() } }
    }
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .height(56.dp)
            .clip(ResumeActionShape)
            .background(if (focused) ArkFocusBg else CineArkGlassHighlight)
            .then(if (autoFocus) Modifier.focusRequester(firstFocus) else Modifier)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .arkInteractive(onClick = onRemove)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = Icons.Filled.DeleteOutline,
            contentDescription = "删除该继续播放",
            tint = if (focused) ArkFocusText else CineArkError,
            modifier = Modifier.size(22.dp),
        )
        Text(
            text = "删除该继续播放",
            style = MaterialTheme.typography.bodyLarge,
            color = if (focused) ArkFocusText else ArkTextPrimary,
        )
    }
}

/** 「继续观看」长按右侧 280dp 面板。 */
@Composable
private fun ResumeActionSidePanel(
    item: LibraryItem,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .width(304.dp)
            .fillMaxHeight()
            .padding(24.dp)
            .clip(ResumePanelShape)
            .background(CineArkGlassFillStrong)
            .border(1.dp, CineArkGlassBorder, ResumePanelShape)
            .padding(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = item.seriesName?.takeIf { it.isNotBlank() } ?: item.name,
            style = MaterialTheme.typography.titleLarge,
            color = ArkTextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(4.dp))
        ResumeDeleteActionRow(autoFocus = true, onRemove = onRemove)
    }
}

/** 手机竖屏/窄窗精简顶栏（方案 A）：品牌徽标 + 服务器身份卡（左），设置图标按钮（右）；搜索已下沉底栏。 */
@Composable
private fun DashboardCompactTopBar(
    accountLabel: String?,
    accountAvatarUrl: String?,
    onAccountClick: () -> Unit,
    onSettingsClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.height(44.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f, fill = false),
        ) {
            Image(
                painter = painterResource(R.drawable.ic_cineark_mark),
                contentDescription = "CineArk",
                modifier = Modifier
                    .size(22.dp)
                    .clip(TopBarLogoShape),
            )
            DashboardServerIdentityChip(
                label = accountLabel,
                avatarUrl = accountAvatarUrl,
                onClick = onAccountClick,
            )
        }
        DashboardGlassIconButton(
            icon = Icons.Filled.Settings,
            contentDescription = "设置",
            onClick = onSettingsClick,
        )
    }
}

private val FloatingDockShape = RoundedCornerShape(28.dp)
private val FloatingDockTabShape = RoundedCornerShape(20.dp)
private val FloatingDockBottomScrim = Brush.verticalGradient(
    listOf(Color.Transparent, CineArkBg.copy(alpha = 0.84f), CineArkBg),
)

/** 手机竖屏/窄窗底部悬浮磨砂胶囊坞（方案 A 四键）：推荐 / 媒体库 / 搜索 / 收藏。 */
@Composable
internal fun DashboardMobileBottomBar(
    selectedTab: DashboardTab?,
    onTabSelected: (DashboardTab) -> Unit,
    onSearchClick: () -> Unit,
    searchSelected: Boolean = false,
    onLibraryClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    data class DockItem(
        val label: String,
        val icon: androidx.compose.ui.graphics.vector.ImageVector,
        val selected: Boolean,
        val onClick: () -> Unit,
    )
    val items = listOf(
        DockItem("推荐", Icons.Filled.Home, selectedTab == DashboardTab.HOME) { onTabSelected(DashboardTab.HOME) },
        DockItem("媒体库", Icons.Filled.VideoLibrary, selectedTab == DashboardTab.LIBRARY) {
            if (onLibraryClick != null) onLibraryClick() else onTabSelected(DashboardTab.LIBRARY)
        },
        DockItem("搜索", Icons.Filled.Search, searchSelected, onSearchClick),
        DockItem("收藏", Icons.Filled.Favorite, selectedTab == DashboardTab.FAVORITES) { onTabSelected(DashboardTab.FAVORITES) },
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(FloatingDockBottomScrim)
            .horizontalDisplayCutoutPadding()
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 12.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp)
                .clip(FloatingDockShape)
                .background(CineArkGlassFillStrong, FloatingDockShape)
                .border(1.dp, CineArkGlassBorder, FloatingDockShape)
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items.forEach { item ->
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(FloatingDockTabShape)
                        .then(
                            if (item.selected) {
                                Modifier.background(CineArkPrimary.copy(alpha = 0.14f), FloatingDockTabShape)
                            } else {
                                Modifier
                            },
                        )
                        .arkInteractive(onClick = item.onClick),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                ) {
                    Icon(
                        imageVector = item.icon,
                        contentDescription = item.label,
                        tint = if (item.selected) CineArkPrimary else ArkTextSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = item.label,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                        fontWeight = if (item.selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (item.selected) CineArkGoldLight else ArkTextSecondary,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/**
 * CineArk 影院悬浮导航栏（Cinema Dock，共享于 Dashboard 与 SearchScreen）：
 * - 左翼：CineArk 品牌徽标与琥珀金字标 + 琥珀细竖线 + 磨砂服务器身份卡
 * - 中翼：绝对居中的悬浮磨砂 Ark Dock 胶囊舱（推荐 / 媒体库 / 收藏，选中琥珀金暖舱+底光束，聚焦实心琥珀金）
 * - 右翼：磨砂「搜索」胶囊 + 设置方圆钮 + 等宽 TV 实时时钟
 */
@Composable
internal fun DashboardTopBar(
    selectedTab: DashboardTab?,
    onTabSelected: (DashboardTab) -> Unit,
    onSearchClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onAccountClick: () -> Unit,
    onLibraryClick: (() -> Unit)? = null,
    librarySelected: Boolean = false,
    searchSelected: Boolean = false,
    accountLabel: String? = null,
    accountAvatarUrl: String? = null,
    itemFocusRequesters: List<FocusRequester>? = null,
    onItemFocused: (Int) -> Unit = {},
    onFocusChanged: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    fun slotMod(idx: Int, prevIdx: Int?, nextIdx: Int?): Modifier {
        val selfReq = itemFocusRequesters?.getOrNull(idx)
        val prevReq = prevIdx?.let { itemFocusRequesters?.getOrNull(it) }
        val nextReq = nextIdx?.let { itemFocusRequesters?.getOrNull(it) }
        return Modifier
            .then(if (selfReq != null) Modifier.focusRequester(selfReq) else Modifier)
            .focusProperties {
                if (prevReq != null) left = prevReq
                if (nextReq != null) right = nextReq
            }
            .onFocusChanged { if (it.isFocused) onItemFocused(idx) }
    }

    val hasLibrary = onLibraryClick != null
    Box(
        modifier = modifier
            .height(48.dp)
            .onFocusChanged { onFocusChanged(it.hasFocus) },
    ) {
        // 左翼：CineArk 品牌徽标 + 琥珀分割线 + 可聚焦服务器身份卡
        Row(
            modifier = Modifier.align(Alignment.CenterStart),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_cineark_mark),
                    contentDescription = "CineArk",
                    modifier = Modifier
                        .size(24.dp)
                        .clip(TopBarLogoShape),
                )
                Text(
                    text = "CINEARK",
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 11.5.sp,
                        lineHeight = 14.sp,
                        letterSpacing = 1.6.sp,
                        shadow = TopBarTextShadow,
                    ),
                    fontWeight = FontWeight.ExtraBold,
                    color = CineArkGoldLight,
                    maxLines = 1,
                )
            }
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(16.dp)
                    .background(CineArkPrimary.copy(alpha = 0.35f)),
            )
            DashboardServerIdentityChip(
                label = accountLabel,
                avatarUrl = accountAvatarUrl,
                onClick = onAccountClick,
                modifier = slotMod(TOPBAR_IDX_ACCOUNT, null, TOPBAR_IDX_HOME),
            )
        }

        // 中翼：悬浮磨砂 Ark Dock 主导航（不 clip 外层，确保聚焦 1.05x 发光不被裁切）
        Row(
            modifier = Modifier
                .align(Alignment.Center)
                .height(42.dp)
                .background(CineArkGlassFill, TopBarDockShape)
                .border(
                    width = 1.dp,
                    brush = TopBarDockBorderBrush,
                    shape = TopBarDockShape,
                )
                .padding(horizontal = 5.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            DashboardArkNavTab(
                text = "推荐",
                selected = selectedTab == DashboardTab.HOME,
                onClick = { onTabSelected(DashboardTab.HOME) },
                modifier = slotMod(
                    idx = TOPBAR_IDX_HOME,
                    prevIdx = TOPBAR_IDX_ACCOUNT,
                    nextIdx = if (hasLibrary) TOPBAR_IDX_LIBRARY else TOPBAR_IDX_FAVORITES,
                ),
            )
            if (onLibraryClick != null) {
                DashboardArkNavTab(
                    text = "媒体库",
                    selected = librarySelected,
                    onClick = onLibraryClick,
                    modifier = slotMod(
                        idx = TOPBAR_IDX_LIBRARY,
                        prevIdx = TOPBAR_IDX_HOME,
                        nextIdx = TOPBAR_IDX_FAVORITES,
                    ),
                )
            }
            DashboardArkNavTab(
                text = "收藏",
                selected = selectedTab == DashboardTab.FAVORITES,
                onClick = { onTabSelected(DashboardTab.FAVORITES) },
                modifier = slotMod(
                    idx = TOPBAR_IDX_FAVORITES,
                    prevIdx = if (hasLibrary) TOPBAR_IDX_LIBRARY else TOPBAR_IDX_HOME,
                    nextIdx = TOPBAR_IDX_SEARCH,
                ),
            )
        }

        // 右翼：搜索胶囊 + 设置方圆钮 + 细竖线 + 等宽实时 TV 时钟
        Row(
            modifier = Modifier.align(Alignment.CenterEnd),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            DashboardSearchChip(
                selected = searchSelected,
                onClick = onSearchClick,
                modifier = slotMod(
                    idx = TOPBAR_IDX_SEARCH,
                    prevIdx = TOPBAR_IDX_FAVORITES,
                    nextIdx = TOPBAR_IDX_SETTINGS,
                ),
            )
            DashboardGlassIconButton(
                icon = Icons.Filled.Settings,
                contentDescription = "设置",
                onClick = onSettingsClick,
                modifier = slotMod(
                    idx = TOPBAR_IDX_SETTINGS,
                    prevIdx = TOPBAR_IDX_SEARCH,
                    nextIdx = null,
                ),
            )
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(14.dp)
                    .background(CineArkGlassBorder),
            )
            DashboardLiveClock()
        }
    }
}

private val TopBarGlassBg = CineArkGlassFill
private val TopBarGlassBorder = CineArkGlassBorder
private val TopBarTextShadow = Shadow(
    color = CineArkScrimSolid.copy(alpha = 0.72f),
    offset = Offset(0f, 1.5f),
    blurRadius = 8f,
)
private val TopBarOnlineDotColor = CineArkSuccess

/**
 * 顶栏统一磨砂/琥珀金聚焦胶囊壳（绘制层 `graphicsLayer` 读取缩放状态，消除 60fps 聚焦重组）。
 */
@Composable
private fun DashboardTopBarGlassPill(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    focusedScale: Float = 1.05f,
    selected: Boolean = false,
    idleGlass: Boolean = true,
    showFocusGlow: Boolean = false,
    selectedBorderAlpha: Float = 0.48f,
    content: @Composable androidx.compose.foundation.layout.BoxScope.(focused: Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) focusedScale else 1f,
        animationSpec = TopBarScaleSpec,
        label = "topBarPillScale",
    )
    Box(
        modifier = modifier
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .then(
                if (showFocusGlow) {
                    Modifier.drawBehind {
                        if (focused) {
                            val spread = 6.dp.toPx()
                            val r = ArkCardMetrics.DockItemCornerRadius.toPx() + spread * 0.5f
                            drawRoundRect(
                                color = CineArkPrimary.copy(alpha = 0.24f),
                                topLeft = Offset(-spread * 0.6f, -spread * 0.6f),
                                size = androidx.compose.ui.geometry.Size(
                                    width = size.width + spread * 1.2f,
                                    height = size.height + spread * 1.2f,
                                ),
                                cornerRadius = CornerRadius(r, r),
                            )
                        }
                    }
                } else {
                    Modifier
                },
            )
            .then(
                when {
                    focused -> Modifier
                        .background(CineArkGoldBrush, TopBarItemShape)
                        .border(1.dp, CineArkGoldLight, TopBarItemShape)
                    selected -> Modifier
                        .background(CineArkGlassFillWarm, TopBarItemShape)
                        .border(1.dp, CineArkPrimary.copy(alpha = selectedBorderAlpha), TopBarItemShape)
                    idleGlass -> Modifier
                        .background(TopBarGlassBg, TopBarItemShape)
                        .border(1.dp, TopBarGlassBorder, TopBarItemShape)
                    else -> Modifier
                },
            )
            .clip(TopBarItemShape)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .focusable(),
        contentAlignment = Alignment.Center,
    ) {
        content(focused)
    }
}

/** 顶栏左侧：CineArk 服务器身份卡（金边圆头像 + 服务器名 + 在线微点，聚焦琥珀金实心填充）。 */
@Composable
private fun DashboardServerIdentityChip(
    label: String?,
    avatarUrl: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val parsedEmoji = remember(avatarUrl) {
        app.cineark.tv.core.auth.model.AccountAvatarPresets.parseEmojiAvatarUri(avatarUrl)
    }
    val optimizedAvatarUrl = remember(avatarUrl) { optimizeCardImageUrl(avatarUrl, 128) }
    var avatarLoaded by remember(optimizedAvatarUrl) { mutableStateOf(false) }
    var avatarFailed by remember(optimizedAvatarUrl) { mutableStateOf(false) }
    val hasVisualAvatar = parsedEmoji != null || (!optimizedAvatarUrl.isNullOrBlank() && avatarLoaded && !avatarFailed)
    val displayText = label?.trim()?.takeIf { it.isNotEmpty() } ?: "账号"

    DashboardTopBarGlassPill(
        onClick = onClick,
        modifier = modifier
            .height(36.dp)
            .widthIn(max = 176.dp),
    ) { focused ->
        Row(
            modifier = Modifier.padding(start = 5.dp, end = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(25.dp)
                    .clip(CircleShape)
                    .background(
                        if (focused && !hasVisualAvatar) CineArkBg.copy(alpha = 0.14f) else CineArkControlIdle,
                    )
                    .border(
                        width = 1.dp,
                        color = if (focused) CineArkBg.copy(alpha = 0.25f) else CineArkPrimary.copy(alpha = 0.50f),
                        shape = CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (!hasVisualAvatar) {
                    Icon(
                        imageVector = Icons.Filled.AccountCircle,
                        contentDescription = "账号",
                        tint = if (focused) ArkFocusText else ArkTextPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                }
                if (parsedEmoji != null) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(Color(parsedEmoji.second)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(text = parsedEmoji.first, fontSize = 13.sp)
                    }
                } else if (!optimizedAvatarUrl.isNullOrBlank() && !avatarFailed) {
                    coil3.compose.AsyncImage(
                        model = optimizedAvatarUrl,
                        contentDescription = "账号",
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        onSuccess = { avatarLoaded = true },
                        onError = { avatarFailed = true },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Text(
                text = displayText,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 12.5.sp,
                    lineHeight = 16.sp,
                ),
                fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
                color = if (focused) ArkFocusText else ArkTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(if (focused) ArkFocusText.copy(alpha = 0.72f) else TopBarOnlineDotColor),
            )
        }
    }
}

/** 顶栏居中 Ark Dock 导航标签：聚焦实心琥珀金带微光晕，选中呈暖棕金玻璃舱+放映光束底条。 */
@Composable
private fun DashboardArkNavTab(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    DashboardTopBarGlassPill(
        onClick = onClick,
        selected = selected,
        idleGlass = false,
        showFocusGlow = true,
        selectedBorderAlpha = 0.48f,
        modifier = modifier.height(34.dp),
    ) { focused ->
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 14.sp,
                    lineHeight = 18.sp,
                    shadow = if (focused || selected) null else TopBarTextShadow,
                ),
                fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium,
                color = when {
                    focused -> ArkFocusText
                    selected -> CineArkGoldLight
                    else -> ArkTextPrimary.copy(alpha = 0.76f)
                },
                maxLines = 1,
            )
            if (selected && !focused) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 2.dp)
                        .width(18.dp)
                        .height(2.5.dp)
                        .clip(ResumePillShape)
                        .background(CineArkBeamBrush),
                )
            }
        }
    }
}

/** 顶栏右侧：CineArk 磨砂「搜索」按钮（聚焦实心琥珀金，搜索页选中呈暖金玻璃舱）。 */
@Composable
private fun DashboardSearchChip(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    DashboardTopBarGlassPill(
        onClick = onClick,
        focusedScale = 1.06f,
        selected = selected,
        selectedBorderAlpha = 0.60f,
        modifier = modifier.height(36.dp),
    ) { focused ->
        Row(
            modifier = Modifier.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.Search,
                contentDescription = "搜索",
                tint = if (focused) ArkFocusText else CineArkGoldLight,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = "搜索",
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 13.sp,
                    lineHeight = 16.sp,
                ),
                fontWeight = if (focused || selected) FontWeight.Bold else FontWeight.Medium,
                color = when {
                    focused -> ArkFocusText
                    selected -> CineArkGoldLight
                    else -> ArkTextPrimary
                },
                maxLines = 1,
            )
        }
    }
}

/** 顶栏右侧：CineArk 方圆磨砂工具按钮（设置）。 */
@Composable
private fun DashboardGlassIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    DashboardTopBarGlassPill(
        onClick = onClick,
        focusedScale = 1.07f,
        modifier = modifier.size(36.dp),
    ) { focused ->
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (focused) ArkFocusText else ArkTextPrimary,
            modifier = Modifier.size(18.dp),
        )
    }
}

/** 顶栏最右：独立等宽 TV 实时时钟（每分钟整点唤醒一次，零外溢重组）。 */
@Composable
private fun DashboardLiveClock(modifier: Modifier = Modifier) {
    var clockText by remember { mutableStateOf(formatTopBarClock(System.currentTimeMillis())) }
    LaunchedEffect(Unit) {
        while (true) {
            val now = System.currentTimeMillis()
            clockText = formatTopBarClock(now)
            val waitMs = (60_000L - (now % 60_000L)).coerceAtLeast(1_000L)
            delay(waitMs)
        }
    }
    Text(
        text = clockText,
        style = MaterialTheme.typography.bodyMedium.copy(
            fontSize = 13.5.sp,
            lineHeight = 16.sp,
            fontFeatureSettings = "tnum",
            shadow = TopBarTextShadow,
        ),
        fontWeight = FontWeight.SemiBold,
        color = CineArkTextBody,
        maxLines = 1,
        modifier = modifier,
    )
}

/** 缩略图 / 卡片封面 URL 降采样（委托至主题库统一实现）。 */
internal fun optimizeCardImageUrl(url: String?, maxWidth: Int = 640): String? =
    app.cineark.tv.core.ui.theme.optimizeCardImageUrl(url, maxWidth)

/** 首页二段式返回键判断：不在第一屏每日推荐（或未聚焦 Hero）时第 1 次返回先回 Hero，第 2 次才退桌面。 */
internal fun shouldDashboardBackReturnToHero(
    selectedTab: DashboardTab,
    showHero: Boolean,
    firstVisibleItemIndex: Int,
    firstVisibleItemScrollOffset: Int,
    heroFocused: Boolean,
    requireHeroFocus: Boolean = true,
): Boolean {
    if (selectedTab != DashboardTab.HOME) return true
    val scrolledDown = firstVisibleItemIndex > 0 || firstVisibleItemScrollOffset > 0
    if (showHero && requireHeroFocus) {
        return scrolledDown || !heroFocused
    }
    return scrolledDown
}

/**
 * 第二屏及以下「焦点海报流体环境光晕」背景（纯 GPU 渐变绘制，零模糊开销、零内容区重组）：
 * 根据当前聚焦卡片主色在屏幕上方平滑晕染低饱和暗色径向微光。
 */
@Composable
private fun DashboardAmbientBackdrop(
    focusedImageUrlFlow: StateFlow<String?>,
    visible: Boolean,
    modifier: Modifier = Modifier,
) {
    val focusedImageUrl by focusedImageUrlFlow.collectAsState()
    val context = LocalContext.current
    var targetAmbient by remember {
        mutableStateOf(Color(ImagePaletteExtractor.DEFAULT_AMBIENT_BACKDROP_ARGB))
    }
    LaunchedEffect(focusedImageUrl, visible) {
        if (!visible) return@LaunchedEffect
        val url = focusedImageUrl?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        val cached = ImagePaletteExtractor.peekCachedColor(url)
        if (cached != null) {
            targetAmbient = ImagePaletteExtractor.deriveAmbientBackdropColor(cached)
        } else {
            delay(160)
            val extracted = ImagePaletteExtractor.extractGlowColor(context, url)
            if (extracted != null) {
                targetAmbient = ImagePaletteExtractor.deriveAmbientBackdropColor(extracted)
            }
        }
    }
    val ambientColorState = animateColorAsState(
        targetValue = targetAmbient,
        animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
        label = "dashboardAmbientColor",
    )
    val backdropAlphaState = animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
        label = "dashboardAmbientAlpha",
    )
    val radialCache = remember { AmbientRadialCache() }
    Box(
        modifier = modifier.drawBehind {
            val a = backdropAlphaState.value
            if (a <= 0.01f) return@drawBehind
            drawRect(brush = AmbientBaseScrimBrush, alpha = a)
            val radialBrush = radialCache.resolve(ambientColorState.value, size.width, size.height)
            drawRect(brush = radialBrush, alpha = a)
        },
    )
}

/** 首页总列表为空时，从分库依次取前 12 条，避免为精选区展开全部媒体库。 */
internal fun dashboardItems(
    tab: DashboardTab,
    items: List<LibraryItem>,
    sections: List<HomeLibrarySection>,
): List<LibraryItem> {
    if (tab != DashboardTab.HOME || items.isNotEmpty() || sections.isEmpty()) return items
    return sections.asSequence().flatMap { it.items.asSequence() }.take(12).toList()
}

private fun Modifier.dashboardSectionVerticalNav(
    entryPos: Int,
    totalCount: Int,
    effectivePosition: () -> Int = { entryPos },
    onNavigateToSection: (Int) -> Unit,
    onNavigateUpToTopBar: () -> Unit,
): Modifier = onPreviewKeyEvent { ev ->
    if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
    val curPos = effectivePosition()
    when (ev.key) {
        Key.DirectionDown -> {
            if (curPos + 1 < totalCount) {
                onNavigateToSection(curPos + 1)
            }
            true
        }
        Key.DirectionUp -> {
            if (curPos > 0) {
                onNavigateToSection(curPos - 1)
            } else {
                onNavigateUpToTopBar()
            }
            true
        }
        else -> false
    }
}

private suspend fun focusDashboardLazySection(
    verticalListState: LazyListState,
    horizontalListState: LazyListState,
    targetColumnIndex: Int,
    targetRequester: FocusRequester,
) {
    val lastVis = verticalListState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
    val firstVis = verticalListState.layoutInfo.visibleItemsInfo.firstOrNull()?.index ?: 0
    if (targetColumnIndex == lastVis + 1 || targetColumnIndex == firstVis - 1) {
        val goingDown = targetColumnIndex > lastVis
        // 仅用 4px 轻推触发相邻离屏行进入组合树，避免 16px 硬跳打断在途弹簧动画。
        verticalListState.scroll { scrollBy(if (goingDown) 4f else -4f) }
    } else {
        verticalListState.scrollToItem(index = targetColumnIndex, scrollOffset = 0)
    }
    yield()
    for (attempt in 0 until 8) {
        val rowVis = verticalListState.layoutInfo.visibleItemsInfo.any { it.index == targetColumnIndex }
        if (rowVis && horizontalListState.layoutInfo.visibleItemsInfo.isNotEmpty() &&
            runCatching { targetRequester.requestFocus() }.isSuccess
        ) {
            break
        }
        delay(16)
    }
}

private suspend fun restoreDashboardSectionReturnFocus(
    verticalListState: LazyListState,
    horizontalListState: LazyListState,
    target: ResolvedDashboardReturnTarget,
    returnCardFocusRequester: FocusRequester,
): Boolean {
    for (attempt in 0 until 18) {
        yield()
        if (verticalListState.layoutInfo.visibleItemsInfo.isEmpty()) {
            delay(16)
            continue
        }
        val visibleRow = verticalListState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == target.columnIndex }
        val viewportEnd = verticalListState.layoutInfo.viewportEndOffset
        val needsVerticalAlign = visibleRow == null ||
            visibleRow.offset < 0 ||
            (viewportEnd > 0 && visibleRow.offset + visibleRow.size > viewportEnd)
        if (needsVerticalAlign) {
            verticalListState.scrollToItem(target.columnIndex, 0)
            delay(16)
            continue
        }
        if (horizontalListState.layoutInfo.visibleItemsInfo.isEmpty()) {
            delay(16)
            continue
        }
        if (horizontalListState.layoutInfo.visibleItemsInfo.none { it.index == target.itemIndex }) {
            horizontalListState.scrollToItem(target.itemIndex)
            delay(16)
            continue
        }
        if (runCatching { returnCardFocusRequester.requestFocus() }.isSuccess) {
            return true
        }
        delay(35)
    }
    return false
}

/** 内容区：hero 大图 + 按 ItemType 分组的横版海报行 + 底部紫药丸；空列表显示占位。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DashboardContent(
    items: List<LibraryItem>,
    heroItems: List<LibraryItem>,
    heroMetadata: AggregatedMetadata?,
    heroTrailerUrl: String?,
    heroMetadataFlow: StateFlow<AggregatedMetadata?>? = null,
    heroTrailerUrlFlow: StateFlow<String?>? = null,
    onHeroFocusChanged: (LibraryItem) -> Unit,
    onHeroFocusStateChanged: (Boolean) -> Unit = {},
    returnToHeroSignal: Int = 0,
    onBodyCardFocused: (String?) -> Unit = {},
    hideHomeRecommendations: Boolean,
    homeCharts: List<HomeChartRow>,
    onChartWorkClick: (ChartWork) -> Unit,
    tab: DashboardTab,
    onItemClick: (LibraryItem) -> Unit,
    onOpenLibrary: (ItemType?, String?) -> Unit = { _, _ -> },
    libraryViews: List<MediaLibraryView> = emptyList(),
    librarySections: List<HomeLibrarySection> = emptyList(),
    landscapePoster: Boolean = false,
    homeChartLayouts: String = "",
    showCardWatchIndicators: Boolean = true,
    showCardRatings: Boolean = true,
    ratingSources: String = app.cineark.tv.core.settings.AppSettingsStore.DEFAULT_RATING_SOURCES,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    unpinLeftFocus: Boolean = false,
    onLibraryViewClick: (MediaLibraryView) -> Unit = {},
    onResumeLongPress: (LibraryItem) -> Unit = {},
    onNavigateUpToTopBar: () -> Unit = {},
    loading: Boolean = false,
    error: String? = null,
    resumeItems: List<LibraryItem> = emptyList(),
    contentFocusRequester: FocusRequester,
    listState: androidx.compose.foundation.lazy.LazyListState = rememberLazyListState(),
    favoritesListState: androidx.compose.foundation.lazy.LazyListState = rememberLazyListState(),
    rowListStates: MutableMap<String, androidx.compose.foundation.lazy.LazyListState> = remember { mutableMapOf() },
    externalHeroIndex: Int? = null,
    onHeroIndexChange: ((Int) -> Unit)? = null,
    initialHeroLandedExternal: Boolean? = null,
    onInitialHeroLanded: (() -> Unit)? = null,
    returnFocus: DashboardReturnFocus? = null,
    onSaveReturnFocus: ((DashboardReturnFocus) -> Unit)? = null,
    onReturnFocusConsumed: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    fun rowListState(key: String): androidx.compose.foundation.lazy.LazyListState =
        rowListStates.getOrPut(key) { androidx.compose.foundation.lazy.LazyListState() }
    val returnCardFocusRequester = remember { FocusRequester() }
    var activeReturnFocus by remember(tab) { mutableStateOf(returnFocus) }
    if (returnFocus != null && returnFocus != activeReturnFocus) {
        activeReturnFocus = returnFocus
    }
    // Hero 精选选择（左右切换焦点立即更新 Backdrop/元信息，并防抖自动播发宣传片）。
    var localHeroIndex by remember(heroItems) { mutableIntStateOf(0) }
    val heroIndex = (externalHeroIndex ?: localHeroIndex).coerceIn(0, (heroItems.size - 1).coerceAtLeast(0))
    val setHeroIndex: (Int) -> Unit = { idx ->
        localHeroIndex = idx
        onHeroIndexChange?.invoke(idx)
    }
    var heroFocused by remember { mutableStateOf(false) }
    val heroStripListState = rowListState(DASHBOARD_RETURN_HERO_SECTION)
    val heroFocusedSync = remember { object { var value = false } }
    val showHero = !hideHomeRecommendations && heroItems.isNotEmpty()
    val heroVisible by remember(showHero) {
        derivedStateOf {
            showHero && listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset < 260
        }
    }
    LaunchedEffect(heroFocused) {
        onHeroFocusStateChanged(heroFocused)
        if (heroFocused) {
            if (listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset > 0) {
                listState.animateScrollBy(-listState.firstVisibleItemScrollOffset.toFloat(), ArkPivotScrollAnimationSpec)
            } else if (listState.firstVisibleItemIndex > 0) {
                listState.scrollToItem(0, 0)
            }
        }
    }
    LaunchedEffect(hideHomeRecommendations) {
        if (hideHomeRecommendations) {
            heroFocusedSync.value = false
            heroFocused = false
            onHeroFocusStateChanged(false)
        }
    }
    // 冷启动首次拿到每日推荐 Hero 时强制锚定 (0, 0) 并聚焦当前激活缩略图。
    // 从详情页返回时若已着陆过（initialHeroLandedExternal == true），跳过回顶以保留原浏览位置！
    var localInitialHeroLanded by remember(tab, hideHomeRecommendations) { mutableStateOf(false) }
    val initialHeroLanded = initialHeroLandedExternal ?: localInitialHeroLanded
    LaunchedEffect(tab, showHero, hideHomeRecommendations) {
        if (tab == DashboardTab.HOME && showHero && !initialHeroLanded && returnFocus == null) {
            listState.scrollToItem(0, 0)
            val targetIdx = heroIndex.coerceIn(0, (heroItems.size - 1).coerceAtLeast(0))
            if (heroStripListState.layoutInfo.visibleItemsInfo.none { it.index == targetIdx }) {
                heroStripListState.scrollToItem(targetIdx)
            }
            for (attempt in 0 until 8) {
                yield()
                if (heroFocusedSync.value) {
                    localInitialHeroLanded = true
                    onInitialHeroLanded?.invoke()
                    break
                }
                val ok = runCatching { contentFocusRequester.requestFocus() }.isSuccess
                if (ok) {
                    localInitialHeroLanded = true
                    onInitialHeroLanded?.invoke()
                    break
                }
                delay(80)
            }
        }
    }
    // 返回键二段式回顶：从第二屏 / 收藏 / 顶栏按第 1 次返回平滑回到第一屏每日推荐并聚焦当前激活卡。
    val heroReturnProfile = LocalArkUiProfile.current
    LaunchedEffect(returnToHeroSignal) {
        if (returnToHeroSignal > 0 && tab == DashboardTab.HOME) {
            listState.animateScrollToItem(0, 0)
            if (!heroReturnProfile.isTv) return@LaunchedEffect
            val targetIdx = heroIndex.coerceIn(0, (heroItems.size - 1).coerceAtLeast(0))
            if (heroStripListState.layoutInfo.visibleItemsInfo.none { it.index == targetIdx }) {
                heroStripListState.scrollToItem(targetIdx)
            }
            for (attempt in 0 until 5) {
                yield()
                val ok = runCatching { contentFocusRequester.requestFocus() }.isSuccess
                if (ok) break
                delay(50)
            }
        }
    }
    val uiProfile = LocalArkUiProfile.current
    val dimens = LocalArkDimens.current
    val isCompactChrome = resolveDashboardNavChrome(uiProfile) == ArkDashboardNavChrome.COMPACT_TOP_AND_BOTTOM
    val sectionEntryRequesters = remember { mutableMapOf<String, FocusRequester>() }
    fun sectionEntryRequester(key: String): FocusRequester =
        sectionEntryRequesters.getOrPut(key) { FocusRequester() }
    val horizontalPivotSpec = rememberArkPivotBringIntoViewSpec(
        pivotOffsetDp = dimens.pageMarginHorizontal,
        keepWithinBounds = unpinLeftFocus,
        boundsPaddingDp = dimens.pageMarginHorizontal,
    )
    val verticalPivotSpec = rememberArkPivotBringIntoViewSpec(
        pivotOffsetDp = if (showHero) 86.dp else 140.dp,
        enabled = { !heroFocusedSync.value },
    )
    // 媒体库标签：直连 Emby/Jellyfin 服务器返回的全部媒体库目录（/Users/{uid}/Views）。
    if (tab == DashboardTab.LIBRARY) {
        DashboardLibraryDirectoriesGrid(
            views = libraryViews,
            loading = loading,
            error = error,
            cardGlowEnabled = cardGlowEnabled,
            cardBorderBreathingEnabled = cardBorderBreathingEnabled,
            entryFocusRequester = contentFocusRequester,
            returnFocus = returnFocus?.takeIf { it.sectionKey == "library_views" },
            onViewClick = { idx, view ->
                onSaveReturnFocus?.invoke(DashboardReturnFocus("library_views", view.id, idx))
                onLibraryViewClick(view)
            },
            onNavigateUpToTopBar = onNavigateUpToTopBar,
            onCardFocused = onBodyCardFocused,
            onReturnFocusConsumed = onReturnFocusConsumed,
            modifier = modifier,
        )
        return
    }
    // 收藏标签：无 Hero、无筛选胶囊，直接按类型分 2:3 竖版海报书架。
    if (tab == DashboardTab.FAVORITES) {
        val favScope = rememberCoroutineScope()
        var favNavJob by remember { mutableStateOf<Job?>(null) }
        var pendingFavSectionIdx by remember { mutableStateOf<Int?>(null) }
        if (items.isEmpty()) {
            LaunchedEffect(returnFocus, loading) {
                if (!loading && returnFocus != null) {
                    onNavigateUpToTopBar()
                    onReturnFocusConsumed?.invoke()
                }
            }
            Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "暂无收藏",
                    style = MaterialTheme.typography.bodyLarge,
                    color = ArkTextSecondary,
                )
            }
            return
        }
        val favGroups = remember(items) { items.groupBy { it.type } }
        val favTypes = remember(favGroups) {
            FAVORITES_TYPE_ORDER.filter { favGroups.containsKey(it) } +
                favGroups.keys.filterNot { it in FAVORITES_TYPE_ORDER }
        }
        val favSectionEntries = remember(favTypes, favGroups) {
            favTypes.mapIndexed { colIdx, type ->
                DashboardSectionEntry(
                    sectionKey = "fav_${type.name}",
                    columnIndex = colIdx,
                    itemKeys = (favGroups[type] ?: emptyList()).map { it.id },
                )
            }
        }
        val navigateToFavSection: (Int) -> Unit = { targetIdx ->
            favSectionEntries.getOrNull(targetIdx)?.let { target ->
                favNavJob?.cancel()
                val hState = rowListState(target.sectionKey)
                val req = if (targetIdx == 0) contentFocusRequester else sectionEntryRequester(target.sectionKey)
                val rowVisNow = favoritesListState.layoutInfo.visibleItemsInfo.any { it.index == target.columnIndex }
                if (rowVisNow && hState.layoutInfo.visibleItemsInfo.isNotEmpty() && runCatching { req.requestFocus() }.isSuccess) {
                    pendingFavSectionIdx = null
                    return@let
                }
                pendingFavSectionIdx = targetIdx
                lateinit var job: Job
                job = favScope.launch {
                    try {
                        focusDashboardLazySection(
                            verticalListState = favoritesListState,
                            horizontalListState = hState,
                            targetColumnIndex = target.columnIndex,
                            targetRequester = req,
                        )
                    } finally {
                        if (favNavJob === job) pendingFavSectionIdx = null
                    }
                }
                favNavJob = job
            }
        }
        val resolvedFavReturn = remember(activeReturnFocus, favSectionEntries) {
            activeReturnFocus?.let { resolveDashboardReturnTarget(it, favSectionEntries) }
        }
        LaunchedEffect(returnFocus, tab, loading, favSectionEntries.size) {
            val pending = returnFocus ?: return@LaunchedEffect
            if (tab != DashboardTab.FAVORITES) return@LaunchedEffect
            val target = resolveDashboardReturnTarget(pending, favSectionEntries)
            if (target == null) {
                if (!loading) {
                    activeReturnFocus = null
                    onReturnFocusConsumed?.invoke()
                }
                return@LaunchedEffect
            }
            val focusedOk = restoreDashboardSectionReturnFocus(
                verticalListState = favoritesListState,
                horizontalListState = rowListState(target.sectionKey),
                target = target,
                returnCardFocusRequester = returnCardFocusRequester,
            )
            if (!focusedOk) {
                runCatching { contentFocusRequester.requestFocus() }
            }
            activeReturnFocus = null
            onReturnFocusConsumed?.invoke()
        }
        val favPivotSpec = rememberArkPivotBringIntoViewSpec(110.dp)
        val favCompactTopSafe = rememberCompactTopSafePadding(extra = 10.dp)
        val favNavBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        CompositionLocalProvider(LocalBringIntoViewSpec provides favPivotSpec) {
            LazyColumn(
                state = favoritesListState,
                modifier = modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    top = if (isCompactChrome) favCompactTopSafe + 56.dp else 104.dp,
                    bottom = if (isCompactChrome) 104.dp + favNavBarBottom else 56.dp,
                ),
            ) {
                itemsIndexed(favTypes, key = { _, it -> it.name }) { entryPos, type ->
                    val isFirst = entryPos == 0
                    val sectionKey = "fav_${type.name}"
                    val favRowMod = Modifier.dashboardSectionVerticalNav(
                        entryPos = entryPos,
                        totalCount = favSectionEntries.size,
                        effectivePosition = {
                            if (favNavJob?.isActive == true) pendingFavSectionIdx ?: entryPos else entryPos
                        },
                        onNavigateToSection = navigateToFavSection,
                        onNavigateUpToTopBar = onNavigateUpToTopBar,
                    )
                    CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalPivotSpec) {
                        FavoritesPosterRow(
                            modifier = favRowMod,
                            listState = rowListState(sectionKey),
                            firstCardFocusRequester = if (isFirst) contentFocusRequester else sectionEntryRequester(sectionKey),
                            returnFocusTargetIndex = resolvedFavReturn?.takeIf { it.sectionKey == sectionKey }?.itemIndex,
                            returnCardFocusRequester = returnCardFocusRequester,
                            title = if (type == ItemType.EPISODE) "收藏的剧" else typeGroupLabel(type),
                            items = favGroups[type] ?: emptyList(),
                            showCardWatchIndicators = showCardWatchIndicators,
                            showCardRatings = showCardRatings,
                            cardGlowEnabled = cardGlowEnabled,
                            cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                            onItemClick = { idx, item ->
                                onSaveReturnFocus?.invoke(DashboardReturnFocus(sectionKey, item.id, idx))
                                onItemClick(item)
                            },
                            onCardFocused = onBodyCardFocused,
                        )
                    }
                }
            }
        }
        return
    }
    val waitingForHero = tab == DashboardTab.HOME && !hideHomeRecommendations && heroItems.isEmpty() && loading
    if (waitingForHero || (items.isEmpty() && homeCharts.isEmpty() && libraryViews.isEmpty() && resumeItems.isEmpty())) {
        LaunchedEffect(returnFocus, loading, waitingForHero) {
            if (!loading && !waitingForHero && returnFocus != null) {
                onReturnFocusConsumed?.invoke()
            }
        }
        Box(modifier.fillMaxSize()) {
            if (!hideHomeRecommendations) {
                DashboardHero(items, Modifier.fillMaxSize())
            }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = when {
                        loading -> "正在载入媒体库…"
                        error != null -> "载入失败：$error"
                        else -> "暂无内容"
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    color = ArkTextSecondary,
                )
            }
        }
        return
    }
    // 首页第一屏全屏仅展示每日推荐 Hero；向下按方向键再平滑切入第二屏首行内容。
    val groups = remember(items, librarySections.isEmpty()) {
        if (librarySections.isEmpty()) items.groupBy { it.type } else emptyMap()
    }
    val orderedTypes = remember(groups) {
        DASHBOARD_TYPE_ORDER.filter { groups.containsKey(it) } +
            groups.keys.filterNot { it in DASHBOARD_TYPE_ORDER }
    }
    val firstSectionKey = when {
        resumeItems.isNotEmpty() -> "resume"
        libraryViews.isNotEmpty() -> "views"
        homeCharts.isNotEmpty() -> "chart_${homeCharts.first().key}"
        librarySections.isNotEmpty() -> "sec_${librarySections.first().view.id}"
        orderedTypes.isNotEmpty() -> "type_${orderedTypes.first().name}"
        else -> null
    }
    val hasBodyRows = firstSectionKey != null
    val coroutineScope = rememberCoroutineScope()
    var verticalNavJob by remember { mutableStateOf<Job?>(null) }
    var pendingHomeSectionIdx by remember { mutableStateOf<Int?>(null) }
    val navigateUpToHero: () -> Unit = {
        verticalNavJob?.cancel()
        pendingHomeSectionIdx = 0
        lateinit var job: Job
        job = coroutineScope.launch {
            try {
                val heroVis = listState.firstVisibleItemIndex == 0
                val targetIdx = heroIndex.coerceIn(0, (heroItems.size - 1).coerceAtLeast(0))
                if (!heroVis) {
                    if (listState.firstVisibleItemIndex == 1) {
                        listState.scroll { scrollBy(-4f) }
                    } else {
                        listState.scrollToItem(index = 0, scrollOffset = 0)
                    }
                }
                if (heroStripListState.layoutInfo.visibleItemsInfo.none { it.index == targetIdx }) {
                    heroStripListState.scrollToItem(targetIdx)
                }
                yield()
                if (runCatching { contentFocusRequester.requestFocus() }.isFailure) {
                    for (attempt in 0 until 5) {
                        delay(20)
                        if (runCatching { contentFocusRequester.requestFocus() }.isSuccess) break
                    }
                }
                if (listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset > 0) {
                    listState.animateScrollBy(-listState.firstVisibleItemScrollOffset.toFloat(), ArkPivotScrollAnimationSpec)
                }
            } finally {
                if (verticalNavJob === job) pendingHomeSectionIdx = null
            }
        }
        verticalNavJob = job
    }
    val homeSectionEntries = remember(
        showHero, heroItems, resumeItems, libraryViews, homeCharts, librarySections, orderedTypes, groups,
    ) {
        buildList {
            var colIdx = 0
            if (showHero) {
                add(DashboardSectionEntry(DASHBOARD_RETURN_HERO_SECTION, colIdx++, heroItems.map { it.id }))
            }
            if (resumeItems.isNotEmpty()) {
                add(DashboardSectionEntry("resume", colIdx++, resumeItems.map { it.id }))
            }
            if (libraryViews.isNotEmpty()) {
                add(DashboardSectionEntry("views", colIdx++, libraryViews.map { it.id }))
            }
            homeCharts.forEach { chart ->
                add(DashboardSectionEntry("chart_${chart.key}", colIdx++, chart.works.map { it.id }))
            }
            if (librarySections.isNotEmpty()) {
                librarySections.forEach { sec ->
                    add(
                        DashboardSectionEntry(
                            sectionKey = "sec_${sec.view.id}",
                            columnIndex = colIdx++,
                            itemKeys = sec.items.map { it.id },
                            hasViewAllTail = true,
                        ),
                    )
                }
            } else if (orderedTypes.isNotEmpty()) {
                orderedTypes.forEach { type ->
                    add(
                        DashboardSectionEntry(
                            sectionKey = "type_${type.name}",
                            columnIndex = colIdx++,
                            itemKeys = (groups[type] ?: emptyList()).map { it.id },
                            hasViewAllTail = true,
                        ),
                    )
                }
            }
        }
    }
    val homeSectionIndexMap = remember(homeSectionEntries) {
        buildMap(homeSectionEntries.size) {
            homeSectionEntries.forEachIndexed { idx, entry -> put(entry.sectionKey, idx) }
        }
    }
    val navigateToHomeSection: (Int) -> Unit = { targetIdx ->
        val target = homeSectionEntries.getOrNull(targetIdx)
        if (target != null) {
            if (target.sectionKey == DASHBOARD_RETURN_HERO_SECTION) {
                navigateUpToHero()
            } else {
                verticalNavJob?.cancel()
                heroFocusedSync.value = false
                heroFocused = false
                val hState = rowListState(target.sectionKey)
                val req = if (!showHero && targetIdx == 0) {
                    contentFocusRequester
                } else {
                    sectionEntryRequester(target.sectionKey)
                }
                val rowVisNow = listState.layoutInfo.visibleItemsInfo.any { it.index == target.columnIndex }
                if (rowVisNow && hState.layoutInfo.visibleItemsInfo.isNotEmpty() && runCatching { req.requestFocus() }.isSuccess) {
                    pendingHomeSectionIdx = null
                    // 目标行已在视口内：0ms 同步交接焦点，交由 verticalPivotSpec 单次弹簧到位。
                } else {
                    pendingHomeSectionIdx = targetIdx
                    lateinit var job: Job
                    job = coroutineScope.launch {
                        try {
                            focusDashboardLazySection(
                                verticalListState = listState,
                                horizontalListState = hState,
                                targetColumnIndex = target.columnIndex,
                                targetRequester = req,
                            )
                        } finally {
                            if (verticalNavJob === job) pendingHomeSectionIdx = null
                        }
                    }
                    verticalNavJob = job
                }
            }
        }
    }
    val navigateDownFromHero: () -> Unit = {
        if (homeSectionEntries.size > 1) {
            navigateToHomeSection(1)
        }
    }
    fun bodyRowFocusRequester(sectionKey: String): FocusRequester {
        val entryPos = homeSectionIndexMap[sectionKey] ?: -1
        return if (!showHero && entryPos == 0) {
            sectionEntryRequesters[sectionKey] = contentFocusRequester
            contentFocusRequester
        } else {
            sectionEntryRequester(sectionKey)
        }
    }
    fun bodyRowNavModifier(sectionKey: String, topPadding: Boolean = false): Modifier {
        val entryPos = homeSectionIndexMap[sectionKey] ?: -1
        val base = if (topPadding && showHero && sectionKey == firstSectionKey) {
            Modifier.padding(top = 26.dp)
        } else Modifier
        if (entryPos < 0) return base
        return base.dashboardSectionVerticalNav(
            entryPos = entryPos,
            totalCount = homeSectionEntries.size,
            effectivePosition = {
                if (verticalNavJob?.isActive == true) pendingHomeSectionIdx ?: entryPos else entryPos
            },
            onNavigateToSection = navigateToHomeSection,
            onNavigateUpToTopBar = onNavigateUpToTopBar,
        )
    }
    val firstRowRequester: FocusRequester = firstSectionKey?.let(::bodyRowFocusRequester) ?: contentFocusRequester
    val resolvedHomeReturn = remember(activeReturnFocus, homeSectionEntries) {
        activeReturnFocus?.let { resolveDashboardReturnTarget(it, homeSectionEntries) }
    }
    LaunchedEffect(returnFocus, tab, loading, homeSectionEntries.size) {
        val pending = returnFocus ?: return@LaunchedEffect
        if (tab != DashboardTab.HOME) return@LaunchedEffect
        if (homeSectionEntries.isEmpty()) {
            if (!loading) {
                activeReturnFocus = null
                onReturnFocusConsumed?.invoke()
            }
            return@LaunchedEffect
        }
        val target = resolveDashboardReturnTarget(pending, homeSectionEntries)
        if (target == null) {
            activeReturnFocus = null
            onReturnFocusConsumed?.invoke()
            return@LaunchedEffect
        }
        if (target.isHero) {
            if (heroIndex != target.itemIndex) {
                setHeroIndex(target.itemIndex)
            }
            if (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0) {
                listState.scrollToItem(0, 0)
            }
        }
        val focusedOk = restoreDashboardSectionReturnFocus(
            verticalListState = listState,
            horizontalListState = rowListState(target.sectionKey),
            target = target,
            returnCardFocusRequester = returnCardFocusRequester,
        )
        if (focusedOk && target.isHero) {
            localInitialHeroLanded = true
            onInitialHeroLanded?.invoke()
        } else if (!focusedOk) {
            val fallbackReq = if (!target.isHero && hasBodyRows) firstRowRequester else contentFocusRequester
            runCatching { fallbackReq.requestFocus() }
        }
        activeReturnFocus = null
        onReturnFocusConsumed?.invoke()
    }
    val compactTopSafe = rememberCompactTopSafePadding(extra = 10.dp)
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    CompositionLocalProvider(LocalBringIntoViewSpec provides verticalPivotSpec) {
        LazyColumn(
            state = listState,
            modifier = modifier,
            // 底部留白改为末尾 Spacer 项，避免 contentPadding(bottom) 缩小 fillParentMaxHeight 导致第一屏露底。
            contentPadding = PaddingValues(
                top = if (showHero) 0.dp else if (isCompactChrome) compactTopSafe + 56.dp else 92.dp,
                bottom = 0.dp,
            ),
        ) {
            if (showHero) {
                item(key = "hero") {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .then(
                                if (isCompactChrome && !uiProfile.isLandscape) Modifier.height(448.dp) else Modifier.fillParentMaxHeight(),
                            )
                            .onFocusChanged {
                                val has = it.hasFocus
                                heroFocusedSync.value = has
                                heroFocused = has
                            },
                    ) {
                        DashboardHero(
                            items = heroItems,
                            heroMetadata = heroMetadata,
                            heroTrailerUrl = heroTrailerUrl,
                            heroMetadataFlow = heroMetadataFlow,
                            heroTrailerUrlFlow = heroTrailerUrlFlow,
                            heroVisible = heroVisible,
                            modifier = Modifier.fillMaxSize(),
                            heroIndex = heroIndex,
                            stripListState = heroStripListState,
                            onHeroSelected = { idx ->
                                if (heroIndex != idx) {
                                    setHeroIndex(idx)
                                    heroItems.getOrNull(idx)?.let(onHeroFocusChanged)
                                }
                            },
                            onHeroItemClick = { idx, item ->
                                setHeroIndex(idx)
                                onSaveReturnFocus?.invoke(DashboardReturnFocus(DASHBOARD_RETURN_HERO_SECTION, item.id, idx))
                                onItemClick(item)
                            },
                            firstCardFocusRequester = contentFocusRequester,
                            returnFocusTargetIndex = resolvedHomeReturn?.takeIf { it.isHero }?.itemIndex,
                            returnCardFocusRequester = returnCardFocusRequester,
                            onNavigateUpToTopBar = onNavigateUpToTopBar,
                            hasBodyRows = hasBodyRows,
                            onNavigateDownFromHero = navigateDownFromHero,
                            showCardRatings = showCardRatings,
                            ratingSources = ratingSources,
                            cardGlowEnabled = cardGlowEnabled,
                            cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                            unpinLeftFocus = unpinLeftFocus,
                        )
                    }
                }
            }
            // 第 1 栏目「继续观看」：16:9 卡 + 底缘进度条（由 /Items/Resume 拉取，有续播才显示）。
            if (resumeItems.isNotEmpty()) {
                item(key = "resume") {
                    CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalPivotSpec) {
                        DashboardResumeRow(
                            modifier = bodyRowNavModifier("resume", topPadding = true),
                            listState = rowListState("resume"),
                            firstCardFocusRequester = bodyRowFocusRequester("resume"),
                            returnFocusTargetIndex = resolvedHomeReturn?.takeIf { it.sectionKey == "resume" }?.itemIndex,
                            returnCardFocusRequester = returnCardFocusRequester,
                            items = resumeItems,
                            showCardWatchIndicators = showCardWatchIndicators,
                            showCardRatings = showCardRatings,
                            cardGlowEnabled = cardGlowEnabled,
                            cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                            onItemClick = { idx, item ->
                                onSaveReturnFocus?.invoke(DashboardReturnFocus("resume", item.id, idx))
                                onItemClick(item)
                            },
                            onItemLongPress = onResumeLongPress,
                            onCardFocused = onBodyCardFocused,
                        )
                    }
                }
            }
            // 第 2 栏目「媒体库」：2:1 宽卡 392×196px（由 /Users/{uid}/Views 拉取，聚焦行展开库名）。
            if (libraryViews.isNotEmpty()) {
                item(key = "views") {
                    CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalPivotSpec) {
                        DashboardLibrariesRow(
                            modifier = bodyRowNavModifier("views", topPadding = true),
                            listState = rowListState("views"),
                            firstCardFocusRequester = bodyRowFocusRequester("views"),
                            returnFocusTargetIndex = resolvedHomeReturn?.takeIf { it.sectionKey == "views" }?.itemIndex,
                            returnCardFocusRequester = returnCardFocusRequester,
                            views = libraryViews,
                            cardGlowEnabled = cardGlowEnabled,
                            cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                            onViewClick = { idx, view ->
                                onSaveReturnFocus?.invoke(DashboardReturnFocus("views", view.id, idx))
                                onLibraryViewClick(view)
                            },
                            onCardFocused = onBodyCardFocused,
                        )
                    }
                }
            }
            // 公共外部榜单聚合行（TMDB / 豆瓣热门与高分榜单）。
            if (homeCharts.isNotEmpty()) {
                items(homeCharts, key = { "chart_${it.key}" }) { chart ->
                    val sectionKey = "chart_${chart.key}"
                    val effectiveIsLandscape = HomeChartLayoutPolicy.resolveIsLandscape(
                        chartKey = chart.key,
                        sourceIsLandscape = chart.isLandscape,
                        raw = homeChartLayouts,
                    )
                    CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalPivotSpec) {
                        DashboardChartRow(
                            modifier = bodyRowNavModifier(sectionKey, topPadding = true),
                            listState = rowListState(sectionKey),
                            firstCardFocusRequester = bodyRowFocusRequester(sectionKey),
                            returnFocusTargetIndex = resolvedHomeReturn?.takeIf { it.sectionKey == sectionKey }?.itemIndex,
                            returnCardFocusRequester = returnCardFocusRequester,
                            chart = chart,
                            effectiveIsLandscape = effectiveIsLandscape,
                            showCardRatings = showCardRatings,
                            cardGlowEnabled = cardGlowEnabled,
                            cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                            onWorkClick = { idx, work ->
                                onSaveReturnFocus?.invoke(DashboardReturnFocus(sectionKey, work.id, idx))
                                onChartWorkClick(work)
                            },
                            onCardFocused = onBodyCardFocused,
                        )
                    }
                }
            }
            if (librarySections.isNotEmpty()) {
                itemsIndexed(librarySections, key = { _, sec -> "sec_${sec.view.id}" }) { _, sec ->
                    val sectionKey = "sec_${sec.view.id}"
                    val rowMod = bodyRowNavModifier(sectionKey, topPadding = true)
                    val cardReq = bodyRowFocusRequester(sectionKey)
                    val targetIdx = resolvedHomeReturn?.takeIf { it.sectionKey == sectionKey }?.itemIndex
                    val onSecItemClick: (Int, LibraryItem) -> Unit = { idx, item ->
                        onSaveReturnFocus?.invoke(DashboardReturnFocus(sectionKey, item.id, idx))
                        onItemClick(item)
                    }
                    val onSecViewAll: () -> Unit = {
                        onSaveReturnFocus?.invoke(
                            DashboardReturnFocus(sectionKey, DASHBOARD_RETURN_VIEW_ALL_KEY, sec.items.size),
                        )
                        onLibraryViewClick(sec.view)
                    }
                    CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalPivotSpec) {
                        DashboardLibraryBookshelfRow(
                            modifier = rowMod,
                            listState = rowListState(sectionKey),
                            firstCardFocusRequester = cardReq,
                            returnFocusTargetIndex = targetIdx,
                            returnCardFocusRequester = returnCardFocusRequester,
                            title = sec.view.name,
                            items = sec.items,
                            isPortrait = !landscapePoster,
                            showCardWatchIndicators = showCardWatchIndicators,
                            showCardRatings = showCardRatings,
                            cardGlowEnabled = cardGlowEnabled,
                            cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                            onItemClick = onSecItemClick,
                            onViewAll = onSecViewAll,
                            onCardFocused = onBodyCardFocused,
                        )
                    }
                }
            } else if (orderedTypes.isNotEmpty()) {
                items(orderedTypes, key = { "type_${it.name}" }) { type ->
                    val label = typeGroupLabel(type)
                    val sectionKey = "type_${type.name}"
                    val groupItems = groups[type] ?: emptyList()
                    CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalPivotSpec) {
                        DashboardLibraryBookshelfRow(
                            modifier = bodyRowNavModifier(sectionKey, topPadding = true),
                            listState = rowListState(sectionKey),
                            firstCardFocusRequester = bodyRowFocusRequester(sectionKey),
                            returnFocusTargetIndex = resolvedHomeReturn?.takeIf { it.sectionKey == sectionKey }?.itemIndex,
                            returnCardFocusRequester = returnCardFocusRequester,
                            title = label,
                            items = groupItems,
                            isPortrait = false,
                            showCardWatchIndicators = showCardWatchIndicators,
                            showCardRatings = showCardRatings,
                            cardGlowEnabled = cardGlowEnabled,
                            cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                            onItemClick = { idx, item ->
                                onSaveReturnFocus?.invoke(DashboardReturnFocus(sectionKey, item.id, idx))
                                onItemClick(item)
                            },
                            onViewAll = {
                                onSaveReturnFocus?.invoke(
                                    DashboardReturnFocus(sectionKey, DASHBOARD_RETURN_VIEW_ALL_KEY, groupItems.size),
                                )
                                onOpenLibrary(type, label)
                            },
                            onCardFocused = onBodyCardFocused,
                        )
                    }
                }
            }
            item(key = "bottom_spacer") {
                Spacer(Modifier.height(if (isCompactChrome) 104.dp + navBarBottom else 72.dp))
            }
        }
    }
}

/**
 * 共用 2:1 媒体库目录卡片（复用在首页「媒体库」横栏与「媒体库」标签 4 列网格中，统一 640px 降采样与静态缓存绘制）。
 */
@Composable
private fun DashboardLibraryViewCard(
    view: MediaLibraryView,
    rowFocused: Boolean,
    cardGlowEnabled: Boolean,
    cardBorderBreathingEnabled: Boolean,
    onClick: () -> Unit,
    onCardFocused: (String?) -> Unit,
    modifier: Modifier = Modifier,
    focusScale: Float = ArkCardMetrics.DefaultCardScale,
    badgeLabel: String? = null,
    showFocusedBottomAccent: Boolean = false,
    captionTwoLines: Boolean = false,
    captionAlwaysShow: Boolean = false,
    entryFocusRequester: FocusRequester? = null,
    returnFocusRequester: FocusRequester? = null,
    onNavigateUpToTopBar: (() -> Unit)? = null,
) {
    val profile = LocalArkUiProfile.current
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    var focused by remember { mutableStateOf(false) }
    val optimizedUrl = remember(view.imageUrl) { optimizeCardImageUrl(view.imageUrl, 640) }
    val clickableModifier = Modifier
        .optionalFocusRequesters(entryFocusRequester, returnFocusRequester)
        .onFocusChanged {
            focused = it.isFocused || it.hasFocus
            if (it.isFocused) onCardFocused(optimizedUrl)
        }
        .then(
            if (onNavigateUpToTopBar != null) {
                Modifier.onPreviewKeyEvent { ev ->
                    if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionUp) {
                        onNavigateUpToTopBar()
                        true
                    } else false
                }
            } else Modifier,
        )
        .arkInteractive(
            onClick = onClick,
            interactionSource = interactionSource,
        )
    Column(
        modifier = modifier.zIndex(if (focused || hovered) 1f else 0f),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 1f)
                .then(clickableModifier)
                .arkCardHighlight(
                    focused = focused,
                    hovered = hovered,
                    pressed = pressed,
                    scale = focusScale,
                    shape = ArkCardShape,
                    imageUrl = optimizedUrl,
                    enableGlow = cardGlowEnabled,
                    enableBreathing = cardBorderBreathingEnabled,
                    dimmed = rowFocused && !focused,
                )
                .background(DashboardLibraryTileBrush, ArkCardShape)
                .clip(ArkCardShape),
            contentAlignment = Alignment.Center,
        ) {
            if (optimizedUrl.isNullOrBlank()) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = 12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .width(22.dp)
                            .height(2.5.dp)
                            .clip(ResumePillShape)
                            .background(CineArkBeamBrush),
                    )
                    Text(
                        text = view.name,
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp),
                        fontWeight = FontWeight.SemiBold,
                        color = ArkTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                coil3.compose.AsyncImage(
                    model = optimizedUrl,
                    contentDescription = view.name,
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    onSuccess = { success ->
                        ImagePaletteExtractor.cacheFromCoilImageAsync(optimizedUrl, success.result.image)
                    },
                    modifier = Modifier.fillMaxSize(),
                )
                CineArkCardBottomVignette(modifier = Modifier.align(Alignment.BottomCenter))
                if (showFocusedBottomAccent && focused) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(2.dp)
                            .background(CineArkPrimary.copy(alpha = 0.75f)),
                    )
                }
            }
            if (!badgeLabel.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .clip(LibraryBadgeShape)
                        .background(CineArkBg.copy(alpha = 0.78f))
                        .border(0.8.dp, CineArkPrimary.copy(alpha = 0.45f), LibraryBadgeShape)
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = badgeLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = CineArkGoldLight,
                        maxLines = 1,
                    )
                }
            }
        }
        val keepCaption = captionAlwaysShow || !profile.useFocusZoom
        ArkCardCaption(
            title = view.name,
            subtitle = badgeLabel,
            rowFocused = if (keepCaption) true else rowFocused,
            cardFocused = if (profile.useFocusZoom) focused else hovered,
            twoLines = captionTwoLines,
            alwaysShow = keepCaption,
        )
    }
}

/**
 * 「媒体库」顶栏标签页：展示服务器 /Users/{uid}/Views 返回的全部媒体库目录（4 列 2:1 卡片网格）。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DashboardLibraryDirectoriesGrid(
    views: List<MediaLibraryView>,
    loading: Boolean,
    error: String?,
    cardGlowEnabled: Boolean,
    cardBorderBreathingEnabled: Boolean,
    entryFocusRequester: FocusRequester,
    returnFocus: DashboardReturnFocus?,
    onViewClick: (Int, MediaLibraryView) -> Unit,
    onNavigateUpToTopBar: () -> Unit,
    onCardFocused: (String?) -> Unit,
    onReturnFocusConsumed: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    if (views.isEmpty()) {
        LaunchedEffect(returnFocus, loading) {
            if (!loading && returnFocus != null) {
                onNavigateUpToTopBar()
                onReturnFocusConsumed?.invoke()
            }
        }
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = when {
                    loading -> "正在载入媒体库目录…"
                    error != null -> "载入失败：$error"
                    else -> "未检测到可用的媒体库目录"
                },
                style = MaterialTheme.typography.bodyLarge,
                color = ArkTextSecondary,
            )
        }
        return
    }
    val gridState = rememberLazyGridState()
    val returnCardFocus = remember { FocusRequester() }
    val targetIdx = remember(views, returnFocus) {
        val pending = returnFocus ?: return@remember -1
        val exact = views.indexOfFirst { it.id == pending.itemKey }
        if (exact >= 0) exact else pending.fallbackIndex.coerceIn(0, views.lastIndex)
    }
    LaunchedEffect(returnFocus, views.size) {
        val pending = returnFocus ?: return@LaunchedEffect
        val idx = targetIdx.coerceIn(0, views.lastIndex)
        for (attempt in 0 until 12) {
            yield()
            if (gridState.layoutInfo.visibleItemsInfo.none { it.index == idx }) {
                gridState.scrollToItem(idx)
                delay(16)
                continue
            }
            if (runCatching { returnCardFocus.requestFocus() }.isSuccess) break
            delay(28)
        }
        if (pending.sectionKey == "library_views") onReturnFocusConsumed?.invoke()
    }
    val profile = LocalArkUiProfile.current
    val dimens = LocalArkDimens.current
    val isCompactMobile = profile.isMobileLayout
    val compactTopSafe = rememberCompactTopSafePadding(extra = 10.dp)
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val dirCols = resolveLibraryDirectoryColumns(profile)
    val gridPivotSpec = rememberArkPivotBringIntoViewSpec(96.dp)
    var gridFocused by remember { mutableStateOf(false) }
    val gridContent: @Composable () -> Unit = {
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Fixed(dirCols),
            contentPadding = PaddingValues(
                start = dimens.pageMarginHorizontal,
                end = dimens.pageMarginHorizontal,
                top = if (isCompactMobile) compactTopSafe + 56.dp else 104.dp,
                bottom = if (isCompactMobile) 104.dp + navBarBottom else 64.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(if (isCompactMobile) 12.dp else 24.dp),
            verticalArrangement = Arrangement.spacedBy(if (isCompactMobile) 12.dp else 28.dp),
            modifier = modifier
                .fillMaxSize()
                .onFocusChanged { gridFocused = it.hasFocus },
        ) {
            gridItemsIndexed(views, key = { _, v -> v.id }) { idx, view ->
                DashboardLibraryViewCard(
                    view = view,
                    rowFocused = gridFocused,
                    cardGlowEnabled = cardGlowEnabled,
                    cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                    focusScale = dimens.wideCardScale,
                    badgeLabel = collectionTypeDisplayLabel(view.collectionType),
                    captionTwoLines = true,
                    captionAlwaysShow = true,
                    entryFocusRequester = if (idx == 0) entryFocusRequester else null,
                    returnFocusRequester = if (idx == targetIdx) returnCardFocus else null,
                    onNavigateUpToTopBar = if (idx < dirCols) onNavigateUpToTopBar else null,
                    onCardFocused = onCardFocused,
                    onClick = { onViewClick(idx, view) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
    if (profile.usePivotScroll) {
        CompositionLocalProvider(LocalBringIntoViewSpec provides gridPivotSpec) {
            gridContent()
        }
    } else {
        gridContent()
    }
}

private fun collectionTypeDisplayLabel(collectionType: String?): String? =
    when (collectionType?.trim()?.lowercase()) {
        "movies" -> "电影"
        "tvshows" -> "剧集"
        "music" -> "音乐"
        "boxsets" -> "合集"
        "playlists" -> "播放列表"
        "homevideos" -> "家庭视频"
        "books" -> "书籍"
        "photos" -> "照片"
        else -> null
    }

/**
 * 「继续观看」栏目：16:9 卡 392×220px + 底缘 3.5dp 进度条（白/半透灰）
 * + 仅聚焦卡左下暗底「继续播放」胶囊 + 居中剧名。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DashboardResumeRow(
    items: List<LibraryItem>,
    onItemClick: (Int, LibraryItem) -> Unit,
    onItemLongPress: (LibraryItem) -> Unit = {},
    onCardFocused: (String?) -> Unit = {},
    showCardWatchIndicators: Boolean = true,
    showCardRatings: Boolean = true,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    listState: androidx.compose.foundation.lazy.LazyListState = rememberLazyListState(),
    firstCardFocusRequester: FocusRequester? = null,
    returnFocusTargetIndex: Int? = null,
    returnCardFocusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
) {
    ArkMediaBookshelfRow(
        title = "继续观看",
        items = items,
        itemKey = { it.id },
        modifier = modifier,
        spacing = LocalArkDimens.current.landscapeSpacing,
        listState = listState,
        firstCardFocusRequester = firstCardFocusRequester,
        returnFocusTargetIndex = returnFocusTargetIndex,
        returnCardFocusRequester = returnCardFocusRequester,
    ) { idx, item, rowFocused, entryReq, returnReq ->
        DashboardResumeCard(
            item = item,
            rowFocused = rowFocused,
            showCardWatchIndicators = showCardWatchIndicators,
            showCardRatings = showCardRatings,
            cardGlowEnabled = cardGlowEnabled,
            cardBorderBreathingEnabled = cardBorderBreathingEnabled,
            onClick = { onItemClick(idx, item) },
            onLongClick = { onItemLongPress(item) },
            onCardFocused = onCardFocused,
            cardFocusRequester = entryReq,
            secondaryFocusRequester = returnReq,
        )
    }
}

/**
 * 「媒体库」2:1 宽卡横栏：
 * 卡宽 196dp × 高 98dp（2:1，圆角 12dp）；非聚焦淡出库名（保留固定槽高防抖动），聚焦行平滑放大标题并淡入库名。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DashboardLibrariesRow(
    views: List<MediaLibraryView>,
    onViewClick: (Int, MediaLibraryView) -> Unit,
    onCardFocused: (String?) -> Unit = {},
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    listState: androidx.compose.foundation.lazy.LazyListState = rememberLazyListState(),
    firstCardFocusRequester: FocusRequester? = null,
    returnFocusTargetIndex: Int? = null,
    returnCardFocusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
) {
    val dimens = LocalArkDimens.current
    ArkMediaBookshelfRow(
        title = "媒体库",
        items = views,
        itemKey = { it.id },
        modifier = modifier,
        spacing = dimens.landscapeSpacing,
        listState = listState,
        firstCardFocusRequester = firstCardFocusRequester,
        returnFocusTargetIndex = returnFocusTargetIndex,
        returnCardFocusRequester = returnCardFocusRequester,
    ) { idx, view, rowFocused, entryReq, returnReq ->
        DashboardLibraryViewCard(
            view = view,
            rowFocused = rowFocused,
            cardGlowEnabled = cardGlowEnabled,
            cardBorderBreathingEnabled = cardBorderBreathingEnabled,
            showFocusedBottomAccent = true,
            entryFocusRequester = entryReq,
            returnFocusRequester = returnReq,
            onCardFocused = onCardFocused,
            onClick = { onViewClick(idx, view) },
            modifier = Modifier.width(dimens.landscapeCardWidth),
        )
    }
}

/**
 * 首页 TMDB / 豆瓣公共影视榜单横栏（今日热门电影 / 热门国产剧 / 高分电影等）：
 * - 横版行（TMDB）：16:9 196×110dp
 * - 竖版行（豆瓣 / 海报兜底）：2:3 124×186dp
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DashboardChartRow(
    chart: HomeChartRow,
    onWorkClick: (Int, ChartWork) -> Unit,
    onCardFocused: (String?) -> Unit = {},
    effectiveIsLandscape: Boolean = chart.isLandscape,
    showCardRatings: Boolean = true,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    listState: androidx.compose.foundation.lazy.LazyListState = rememberLazyListState(),
    firstCardFocusRequester: FocusRequester? = null,
    returnFocusTargetIndex: Int? = null,
    returnCardFocusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
) {
    val dimens = LocalArkDimens.current
    val cardWidth = if (effectiveIsLandscape) dimens.landscapeCardWidth else dimens.portraitCardWidth
    val cardSpacing = if (effectiveIsLandscape) dimens.landscapeSpacing else dimens.portraitSpacing
    val aspectRatio = if (effectiveIsLandscape) 16f / 9f else 2f / 3f
    ArkMediaBookshelfRow(
        title = chart.title,
        items = chart.works,
        itemKey = { it.id },
        modifier = modifier,
        sourceLabel = formatChartSourceLabel(chart),
        spacing = cardSpacing,
        listState = listState,
        firstCardFocusRequester = firstCardFocusRequester,
        returnFocusTargetIndex = returnFocusTargetIndex,
        returnCardFocusRequester = returnCardFocusRequester,
    ) { idx, work, rowFocused, entryReq, returnReq ->
        val imgUrl = if (effectiveIsLandscape) {
            work.backdropUrl ?: work.posterUrl
        } else {
            work.posterUrl ?: work.backdropUrl
        }
        ArkMediaCard(
            title = work.title,
            subtitle = work.year?.toString(),
            imageUrl = imgUrl,
            aspectRatio = aspectRatio,
            cardWidth = cardWidth,
            enablePortraitInLandscapeFallback = effectiveIsLandscape,
            initialPortraitInLandscape = effectiveIsLandscape && work.backdropUrl.isNullOrBlank(),
            rating = work.rating,
            showWatchIndicators = false,
            showRatings = showCardRatings,
            showBottomVignette = showCardRatings,
            rowFocused = rowFocused,
            cardGlowEnabled = cardGlowEnabled,
            cardBorderBreathingEnabled = cardBorderBreathingEnabled,
            cardFocusRequester = entryReq,
            secondaryFocusRequester = returnReq,
            onFocused = onCardFocused,
            onClick = { onWorkClick(idx, work) },
        )
    }
}

/**
 * 统一首页媒体库分类横栏（同时支持 16:9 横版与 2:3 竖版，并附带尾部「查看全部」卡）。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DashboardLibraryBookshelfRow(
    title: String,
    items: List<LibraryItem>,
    isPortrait: Boolean,
    onItemClick: (Int, LibraryItem) -> Unit,
    onViewAll: () -> Unit = {},
    onCardFocused: (String?) -> Unit = {},
    showCardWatchIndicators: Boolean = true,
    showCardRatings: Boolean = true,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    listState: androidx.compose.foundation.lazy.LazyListState = rememberLazyListState(),
    firstCardFocusRequester: FocusRequester? = null,
    returnFocusTargetIndex: Int? = null,
    returnCardFocusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
) {
    val dimens = LocalArkDimens.current
    val cardWidth = if (isPortrait) dimens.portraitCardWidth else dimens.landscapeCardWidth
    val cardSpacing = if (isPortrait) dimens.portraitSpacing else dimens.landscapeSpacing
    val aspectRatio = if (isPortrait) 2f / 3f else 16f / 9f
    val maxWidth = if (isPortrait) 400 else 640
    ArkMediaBookshelfRow(
        title = title,
        items = items,
        itemKey = { it.id },
        modifier = modifier,
        spacing = cardSpacing,
        listState = listState,
        firstCardFocusRequester = firstCardFocusRequester,
        returnFocusTargetIndex = returnFocusTargetIndex,
        returnCardFocusRequester = returnCardFocusRequester,
        trailingItemKey = if (isPortrait) "view_all_portrait_$title" else "view_all_$title",
        trailingItem = { rowFocused, returnReq ->
            DashboardViewAllCard(
                categoryName = title,
                isPortrait = isPortrait,
                rowFocused = rowFocused,
                cardGlowEnabled = cardGlowEnabled,
                cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                cardFocusRequester = returnReq,
                onClick = onViewAll,
            )
        },
    ) { idx, item, rowFocused, entryReq, returnReq ->
        ArkMediaCard(
            title = item.cardTitleText(),
            subtitle = item.cardSubtitleText(),
            imageUrl = if (isPortrait) (item.imageTag ?: item.backdropUrl) else (item.backdropUrl ?: item.imageTag),
            aspectRatio = aspectRatio,
            cardWidth = cardWidth,
            placeholderText = item.name.take(1),
            optimizeMaxWidth = maxWidth,
            played = item.userDataPlayed,
            unplayedCount = item.unplayedItemCount,
            rating = item.communityRating,
            showWatchIndicators = showCardWatchIndicators,
            showRatings = showCardRatings,
            rowFocused = rowFocused,
            cardGlowEnabled = cardGlowEnabled,
            cardBorderBreathingEnabled = cardBorderBreathingEnabled,
            cardFocusRequester = entryReq,
            secondaryFocusRequester = returnReq,
            onFocused = onCardFocused,
            onClick = { onItemClick(idx, item) },
        )
    }
}

/** 分类横栏末尾「查看全部」跳转卡（圆形暗底箭头 + 加粗「查看全部」+ 灰字分类名，底部保留等高占位）。 */
@Composable
private fun DashboardViewAllCard(
    categoryName: String,
    isPortrait: Boolean,
    rowFocused: Boolean = false,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    cardFocusRequester: FocusRequester? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dimens = LocalArkDimens.current
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    var focused by remember { mutableStateOf(false) }
    val cardWidth = if (isPortrait) dimens.portraitCardWidth else dimens.landscapeCardWidth
    val ratio = if (isPortrait) 2f / 3f else 16f / 9f
    Column(
        modifier = modifier
            .width(cardWidth)
            .zIndex(if (focused || hovered) 1f else 0f),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(ratio)
                .then(if (cardFocusRequester != null) Modifier.focusRequester(cardFocusRequester) else Modifier)
                .onFocusChanged { focused = it.isFocused || it.hasFocus }
                .arkInteractive(
                    onClick = onClick,
                    interactionSource = interactionSource,
                )
                .arkCardHighlight(
                    focused = focused,
                    hovered = hovered,
                    pressed = pressed,
                    scale = dimens.defaultCardScale,
                    shape = ArkCardShape,
                    glowColor = CineArkPrimary,
                    enableGlow = cardGlowEnabled,
                    enableBreathing = cardBorderBreathingEnabled,
                    dimmed = rowFocused && !focused,
                )
                .background(
                    if (focused) DashboardLibraryTileBrush else ViewAllIdleBrush,
                    ArkCardShape,
                )
                .clip(ArkCardShape),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.padding(horizontal = 10.dp),
            ) {
                Box(
                    Modifier
                        .size(if (isPortrait) 44.dp else 38.dp)
                        .clip(CircleShape)
                        .then(
                            if (focused) {
                                Modifier.background(CineArkGoldBrush, CircleShape)
                            } else {
                                Modifier
                                    .background(CineArkPrimary.copy(alpha = 0.16f), CircleShape)
                                    .border(1.dp, CineArkPrimary.copy(alpha = 0.45f), CircleShape)
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = "查看全部",
                        tint = if (focused) ArkFocusText else CineArkGoldLight,
                        modifier = Modifier.size(if (isPortrait) 22.dp else 20.dp),
                    )
                }
                Spacer(Modifier.height(if (isPortrait) 12.dp else 8.dp))
                Text(
                    text = "查看全部",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = ArkTextPrimary,
                    maxLines = 1,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = categoryName,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (focused) CineArkGoldLight else ArkTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }
        Spacer(Modifier.height(56.dp))
    }
}

/**
 * 全屏 Hero 聚光灯：右侧 Backdrop + 左/底深色渐暗遮罩；
 * 左侧堆叠 ClearLogo → 类型·年份 → 最多 2 行简介；
 * 下方 16:9 精选缩略图横条（5 张完整 + 左右探头），点击切换驱动上方 Backdrop 与元数据。
 * 无图源时用紫→黑渐变占位。
 */
@OptIn(ExperimentalFoundationApi::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun DashboardHero(
    items: List<LibraryItem>,
    modifier: Modifier = Modifier,
    heroMetadata: AggregatedMetadata? = null,
    heroTrailerUrl: String? = null,
    heroMetadataFlow: StateFlow<AggregatedMetadata?>? = null,
    heroTrailerUrlFlow: StateFlow<String?>? = null,
    heroVisible: Boolean = true,
    heroIndex: Int = 0,
    stripListState: androidx.compose.foundation.lazy.LazyListState = rememberLazyListState(),
    onHeroSelected: (Int) -> Unit = {},
    onHeroItemClick: (Int, LibraryItem) -> Unit = { _, _ -> },
    firstCardFocusRequester: FocusRequester? = null,
    returnFocusTargetIndex: Int? = null,
    returnCardFocusRequester: FocusRequester? = null,
    onNavigateUpToTopBar: () -> Unit = {},
    hasBodyRows: Boolean = false,
    onNavigateDownFromHero: () -> Unit = {},
    showCardRatings: Boolean = true,
    ratingSources: String = app.cineark.tv.core.settings.AppSettingsStore.DEFAULT_RATING_SOURCES,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    unpinLeftFocus: Boolean = false,
) {
    val collectedMeta = heroMetadataFlow?.collectAsStateWithLifecycle()?.value ?: heroMetadata
    val collectedTrailer = heroTrailerUrlFlow?.collectAsStateWithLifecycle()?.value ?: heroTrailerUrl
    val hero = items.getOrNull(heroIndex) ?: items.firstOrNull()
    val heroBgUrl = hero?.backdropUrl ?: hero?.imageTag
    var displayedBgUrl by remember { mutableStateOf(heroBgUrl) }
    LaunchedEffect(heroBgUrl) {
        if (displayedBgUrl == null || heroBgUrl == null) {
            displayedBgUrl = heroBgUrl
        } else {
            delay(110)
            displayedBgUrl = heroBgUrl
        }
    }
    val profile = LocalArkUiProfile.current
    val dimens = LocalArkDimens.current
    val isCompactMobile = profile.isMobileLayout
    val allowAutoTrailer = resolveShouldAutoPlayHeroTrailer(profile)
    val showHeroThumbStrip = resolveShouldShowHeroThumbStrip(profile)
    val safeHeroIndex = if (items.isNotEmpty()) heroIndex.coerceIn(0, items.lastIndex) else 0
    val pagerState = if (!profile.isTv && items.isNotEmpty()) {
        rememberPagerState(initialPage = safeHeroIndex, pageCount = { items.size })
    } else null
    if (pagerState != null) {
        val latestHeroIndex by rememberUpdatedState(safeHeroIndex)
        val latestOnHeroSelected by rememberUpdatedState(onHeroSelected)
        LaunchedEffect(pagerState, items.size) {
            snapshotFlow { pagerState.settledPage }.collect { page ->
                val clamped = page.coerceIn(0, items.lastIndex)
                if (clamped != latestHeroIndex) {
                    latestOnHeroSelected(clamped)
                }
            }
        }
        LaunchedEffect(safeHeroIndex, items.size, showHeroThumbStrip) {
            if (pagerState.currentPage != safeHeroIndex) {
                pagerState.animateScrollToPage(safeHeroIndex)
            }
            if (showHeroThumbStrip) {
                stripListState.animateScrollToItem(safeHeroIndex)
            }
        }
    }
    val context = LocalContext.current
    var trailerReady by remember(hero?.id, collectedTrailer) { mutableStateOf(false) }
    // 防抖释放/创建宣传片播放器：紧凑竖屏手机默认不自动播宣传片以省流量和电量。
    var trailerActive by remember(hero?.id, collectedTrailer, allowAutoTrailer) { mutableStateOf(false) }
    LaunchedEffect(heroVisible, hero?.id, collectedTrailer, allowAutoTrailer) {
        if (allowAutoTrailer && heroVisible && !collectedTrailer.isNullOrBlank()) {
            delay(650)
            trailerActive = true
        } else {
            delay(360)
            trailerActive = false
        }
    }
    val activeTrailerPlayer = remember(hero?.id, collectedTrailer, trailerActive) {
        if (!collectedTrailer.isNullOrBlank() && trailerActive) {
            runCatching {
                val httpFactory = androidx.media3.datasource.DefaultHttpDataSource.Factory()
                    .setAllowCrossProtocolRedirects(true)
                    .setConnectTimeoutMs(10_000)
                    .setReadTimeoutMs(15_000)
                    .setUserAgent("CineArk/${BuildConfig.VERSION_NAME}")
                ExoPlayer.Builder(context)
                    .setMediaSourceFactory(androidx.media3.exoplayer.source.DefaultMediaSourceFactory(httpFactory))
                    .build()
                    .apply {
                        volume = 0f
                        repeatMode = Player.REPEAT_MODE_ONE
                        addListener(object : Player.Listener {
                            override fun onRenderedFirstFrame() {
                                trailerReady = true
                            }
                            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                                trailerReady = false
                            }
                        })
                        setMediaItem(MediaItem.fromUri(collectedTrailer))
                        prepare()
                        playWhenReady = heroVisible
                    }
            }.getOrNull()
        } else null
    }
    LaunchedEffect(activeTrailerPlayer, heroVisible) {
        activeTrailerPlayer?.let { p ->
            runCatching { p.playWhenReady = heroVisible }
        }
    }
    DisposableEffect(activeTrailerPlayer) {
        onDispose {
            runCatching { activeTrailerPlayer?.release() }
        }
    }

    Box(modifier.fillMaxSize()) {
        // 高清 Backdrop：TV 端保持 Crossfade 防抖切换；非 TV 端使用 HorizontalPager 支持左右滑动切换推荐影片与点击进详情。
        if (profile.isTv || pagerState == null || items.isEmpty()) {
            Crossfade(
                targetState = displayedBgUrl,
                animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
                label = "hero_backdrop",
            ) { bgUrl ->
                if (bgUrl != null) {
                    coil3.compose.AsyncImage(
                        model = bgUrl,
                        contentDescription = null,
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(HeroFallbackBrush),
                    )
                }
            }
        } else {
            HorizontalPager(
                state = pagerState,
                key = { items[it].id },
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                val pageItem = items[page]
                val pageBgUrl = pageItem.backdropUrl ?: pageItem.imageTag
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onHeroItemClick(page, pageItem) },
                        ),
                ) {
                    if (pageBgUrl != null) {
                        coil3.compose.AsyncImage(
                            model = pageBgUrl,
                            contentDescription = pageItem.name,
                            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .background(HeroFallbackBrush),
                        )
                    }
                }
            }
        }
        if (activeTrailerPlayer != null) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    }
                },
                update = { view ->
                    if (view.player !== activeTrailerPlayer) view.player = activeTrailerPlayer
                },
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = if (trailerReady) 1f else 0f },
            )
        }
        // 左侧深色渐暗遮罩：仅在非紧凑横屏/TV 端渲染，手机竖屏全幅释放清晰海报。
        if (!isCompactMobile) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(HeroLeftScrimBrush),
            )
        }
        // 底部深色渐暗遮罩。
        Box(
            Modifier
                .fillMaxSize()
                .background(if (isCompactMobile) HeroMobileBottomScrimBrush else HeroBottomScrimBrush),
        )
        // 左侧元数据堆叠（紧凑排版：ClearLogo/片名 → 类型·年份·IMDb·TMDB → 2行简介）+ 精选缩略图横条（底部）。
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(bottom = if (isCompactMobile) 14.dp else 38.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (hero != null) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = dimens.pageMarginHorizontal),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                var logoFailed by remember(hero.id, hero.logoUrl) { mutableStateOf(false) }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(if (isCompactMobile) 48.dp else 64.dp),
                        contentAlignment = Alignment.BottomStart,
                    ) {
                        if (!hero.logoUrl.isNullOrBlank() && !logoFailed) {
                            coil3.compose.AsyncImage(
                                model = hero.logoUrl,
                                contentDescription = hero.name,
                                contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                                alignment = Alignment.CenterStart,
                                onError = { logoFailed = true },
                                modifier = Modifier
                                    .width(if (isCompactMobile) 180.dp else 220.dp)
                                    .height(if (isCompactMobile) 48.dp else 64.dp),
                            )
                        } else {
                            Text(
                                text = hero.seriesName?.takeIf { it.isNotBlank() } ?: hero.name,
                                style = MaterialTheme.typography.headlineMedium.copy(
                                    fontSize = if (isCompactMobile) 24.sp else 28.sp,
                                ),
                                fontWeight = if (isCompactMobile) FontWeight.ExtraBold else FontWeight.Bold,
                                color = ArkTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (!profile.isTv && !isCompactMobile) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (items.size > 1) {
                                Text(
                                    text = "${safeHeroIndex + 1}/${items.size}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ArkTextSecondary,
                                    maxLines = 1,
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .clip(ResumePillShape)
                                    .background(CineArkGlassHighlightStrong)
                                    .border(1.dp, CineArkGlassBorder, ResumePillShape)
                                    .arkInteractive(onClick = { onHeroItemClick(safeHeroIndex, hero) })
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "详情 ›",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = ArkTextPrimary,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
                val genres = (collectedMeta?.genres?.takeIf { it.isNotEmpty() } ?: hero.genres).take(2)
                val genreText = if (genres.isNotEmpty()) genres.joinToString(" / ") else typeGroupLabel(hero.type)
                val enabledSources = remember(ratingSources) {
                    app.cineark.tv.core.settings.AppSettingsStore.parseRatingSources(ratingSources)
                }
                val heroBadges = remember(collectedMeta?.ratings, hero.communityRating, hero.criticRating, enabledSources) {
                    buildRatingBadges(
                        ratings = collectedMeta?.ratings,
                        serverCommunityRating = hero.communityRating,
                        serverCriticRating = hero.criticRating,
                        enabledSources = enabledSources,
                        maxCount = 6,
                    )
                }
                androidx.compose.runtime.key(hero.id) {
                    HeroFacts(
                        summary = listOfNotNull(genreText, hero.year?.toString(), hero.officialRating)
                            .filter { it.isNotBlank() }.joinToString(" · "),
                        badges = heroBadges,
                        compact = isCompactMobile,
                    )
                }
                val overviewText = hero.overview?.takeIf { it.isNotBlank() }
                    ?: collectedMeta?.overview?.takeIf { it.isNotBlank() }
                Box(
                    modifier = Modifier
                        .fillMaxWidth(if (isCompactMobile) 1f else 0.46f)
                        .height(38.dp),
                    contentAlignment = Alignment.TopStart,
                ) {
                    if (!overviewText.isNullOrBlank()) {
                        Text(
                            text = overviewText,
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
                            color = ArkTextSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (isCompactMobile) {
                    if (items.size > 1) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            items.indices.forEach { idx ->
                                val active = idx == safeHeroIndex
                                val dotWidth by animateDpAsState(
                                    targetValue = if (active) 22.dp else 6.dp,
                                    animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                                    label = "heroDotWidth",
                                )
                                Box(
                                    modifier = Modifier
                                        .width(dotWidth)
                                        .height(5.dp)
                                        .clip(CircleShape)
                                        .background(if (active) CineArkPrimary else Color.White.copy(alpha = 0.30f))
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                        ) { onHeroSelected(idx) },
                                )
                            }
                        }
                    }
                } else {
                    Spacer(Modifier.height(4.dp))
                }
                }
            }
            // 精选缩略图横条：TV 与宽屏展示 16:9 缩略图横条；紧凑手机竖屏取消以释放全幅海报画幅。
            if (showHeroThumbStrip && items.isNotEmpty()) {
                var stripFocused by remember { mutableStateOf(false) }
                val heroStripPivotSpec = rememberArkPivotBringIntoViewSpec(
                    pivotOffsetDp = dimens.pageMarginHorizontal,
                    keepWithinBounds = unpinLeftFocus,
                    boundsPaddingDp = dimens.pageMarginHorizontal,
                )
                val heroStripRow: @Composable () -> Unit = {
                    LazyRow(
                        state = stripListState,
                        horizontalArrangement = Arrangement.spacedBy(dimens.heroThumbSpacing),
                        contentPadding = PaddingValues(
                            start = dimens.pageMarginHorizontal,
                            end = dimens.pageMarginHorizontal,
                            top = if (isCompactMobile) 8.dp else 16.dp,
                            bottom = if (isCompactMobile) 6.dp else 14.dp,
                        ),
                        modifier = Modifier
                            .arkHorizontalKeyThrottle()
                            .onFocusChanged { stripFocused = it.hasFocus }
                            .onPreviewKeyEvent { ev ->
                                if (ev.type == KeyEventType.KeyDown) {
                                    when (ev.key) {
                                        Key.DirectionUp -> {
                                            onNavigateUpToTopBar()
                                            true
                                        }
                                        Key.DirectionDown -> if (hasBodyRows) {
                                            onNavigateDownFromHero()
                                            true
                                        } else false
                                        else -> false
                                    }
                                } else false
                            },
                    ) {
                        val activeRequesterIdx = heroIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
                        items(items.size) { idx ->
                            val it2 = items[idx]
                            val thumbInteraction = remember { MutableInteractionSource() }
                            val thumbHovered by thumbInteraction.collectIsHoveredAsState()
                            val thumbPressed by thumbInteraction.collectIsPressedAsState()
                            var focused by remember { mutableStateOf(false) }
                            val thumbUrl = remember(it2.backdropUrl, it2.imageTag) {
                                optimizeCardImageUrl(it2.backdropUrl ?: it2.imageTag, 640)
                            }
                            val isSelected = !focused && idx == heroIndex
                            Box(
                                Modifier
                                    .width(dimens.heroThumbWidth)
                                    .aspectRatio(16f / 9f)
                                    .zIndex(if (focused || thumbHovered) 1f else 0f)
                                    .optionalFocusRequesters(
                                        if (idx == activeRequesterIdx) firstCardFocusRequester else null,
                                        if (idx == returnFocusTargetIndex) returnCardFocusRequester else null,
                                    )
                                    .onFocusChanged {
                                        focused = it.isFocused || it.hasFocus
                                        if (it.isFocused && (profile.isTv || profile.inputMode == ArkInputMode.DPAD)) {
                                            onHeroSelected(idx)
                                        }
                                    }
                                    .arkInteractive(
                                        onClick = {
                                            when (resolveHeroThumbClickAction(profile, tappedIndex = idx, activeIndex = heroIndex)) {
                                                HeroThumbClickAction.SELECT_HERO -> onHeroSelected(idx)
                                                HeroThumbClickAction.OPEN_DETAILS -> onHeroItemClick(idx, it2)
                                            }
                                        },
                                        interactionSource = thumbInteraction,
                                    )
                                    .arkCardHighlight(
                                        focused = focused,
                                        hovered = thumbHovered,
                                        pressed = thumbPressed,
                                        scale = dimens.defaultCardScale,
                                        shape = HeroThumbShape,
                                        imageUrl = thumbUrl,
                                        enableGlow = cardGlowEnabled,
                                        enableBreathing = cardBorderBreathingEnabled,
                                        dimmed = stripFocused && !focused,
                                    )
                                    .drawWithContent {
                                        drawContent()
                                        if (isSelected) {
                                            val r = ArkCardMetrics.CompactCornerRadius.toPx()
                                            drawRoundRect(
                                                color = CineArkPrimary.copy(alpha = 0.85f),
                                                cornerRadius = CornerRadius(r, r),
                                                style = Stroke(width = 1.8.dp.toPx()),
                                            )
                                        }
                                    }
                                    .clip(HeroThumbShape)
                                    .background(DashboardCardBg, HeroThumbShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                var thumbLoaded by remember(thumbUrl) { mutableStateOf(false) }
                                if (!thumbLoaded) {
                                    Text(
                                        text = it2.name.take(1),
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = if (focused) CineArkGoldLight else CineArkTextDim,
                                    )
                                }
                                if (thumbUrl != null) {
                                    coil3.compose.AsyncImage(
                                        model = thumbUrl,
                                        contentDescription = it2.name,
                                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                        onSuccess = { success ->
                                            thumbLoaded = true
                                            ImagePaletteExtractor.cacheFromCoilImageAsync(thumbUrl, success.result.image)
                                        },
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                                if (isSelected) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .padding(bottom = 5.dp)
                                            .width(20.dp)
                                            .height(2.5.dp)
                                            .clip(ResumePillShape)
                                            .background(CineArkGoldBrush),
                                    )
                                }
                                if (showCardRatings) {
                                    ArkCardRatingText(
                                        rating = it2.communityRating,
                                        modifier = Modifier.align(Alignment.BottomEnd),
                                    )
                                }
                            }
                        }
                    }
                }
                if (profile.usePivotScroll) {
                    CompositionLocalProvider(LocalBringIntoViewSpec provides heroStripPivotSpec) {
                        heroStripRow()
                    }
                } else {
                    heroStripRow()
                }
            }
        }
        // 第一屏底部居中向下引导提示动画（离开第一屏自动停播，零 GPU 开销；紧凑竖屏手机隐藏）。
        HeroScrollDownCue(
            visible = !isCompactMobile && hasBodyRows && heroVisible,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 8.dp),
        )
    }
}

/** 每日推荐首屏底部轻量引导动画：轻缓浮动向下箭头 + 低调文案。 */
@Composable
private fun HeroScrollDownCue(
    visible: Boolean,
    modifier: Modifier = Modifier,
) {
    if (!visible) return
    val offsetY = remember { Animatable(0f) }
    val pulseAlpha = remember { Animatable(0.45f) }
    LaunchedEffect(visible) {
        launch {
            offsetY.animateTo(
                targetValue = 4f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 1400, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Reverse,
                ),
            )
        }
        launch {
            pulseAlpha.animateTo(
                targetValue = 0.92f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 1400, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Reverse,
                ),
            )
        }
    }
    Column(
        modifier = modifier.graphicsLayer {
            translationY = offsetY.value * density
            alpha = pulseAlpha.value
        },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        Text(
            text = "向下浏览媒体库",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, lineHeight = 13.sp),
            color = CineArkTextBody.copy(alpha = 0.82f),
            maxLines = 1,
        )
        Icon(
            imageVector = Icons.Filled.KeyboardArrowDown,
            contentDescription = "向下浏览媒体库",
            tint = CineArkGoldLight.copy(alpha = 0.90f),
            modifier = Modifier.size(18.dp),
        )
    }
}

/** 窄屏给评分独立的横向空间，切片时由外层 key 重置滚动位置。 */
@Composable
internal fun HeroFacts(summary: String, badges: List<RatingBadgeModel>, compact: Boolean) {
    val summaryText: @Composable (Modifier) -> Unit = { modifier ->
        Text(
            text = summary,
            modifier = modifier,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
            color = CineArkTextBody,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    val ratings: @Composable () -> Unit = {
        badges.forEach { badge ->
            HeroRatingPill(badge.source, badge.scoreText, badge.accentColor, badge.contentColor)
        }
    }
    if (compact) {
        summaryText(Modifier.fillMaxWidth())
        if (badges.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) { ratings() }
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            summaryText(Modifier.weight(1f, fill = false))
            ratings()
        }
    }
}

@Composable
private fun HeroRatingPill(label: String, score: String, bg: Color, fg: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            Modifier
                .clip(HeroRatingPillShape)
                .background(bg)
                .padding(horizontal = 4.dp, vertical = 1.dp),
        ) {
            Text(
                text = label,
                maxLines = 1,
                softWrap = false,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 10.sp),
                fontWeight = FontWeight.ExtraBold,
                color = fg,
            )
        }
        Text(
            text = score,
            maxLines = 1,
            softWrap = false,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
            color = ArkTextPrimary,
        )
    }
}

/**
 * 收藏页 2:3 竖版海报书架：
 * 卡宽 124dp（248px）、2:3、圆角 12dp、间距 20dp；固定槽高防抖动，支持角标与评分。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FavoritesPosterRow(
    title: String,
    items: List<LibraryItem>,
    onItemClick: (Int, LibraryItem) -> Unit,
    onCardFocused: (String?) -> Unit = {},
    showCardWatchIndicators: Boolean = true,
    showCardRatings: Boolean = true,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    listState: androidx.compose.foundation.lazy.LazyListState = rememberLazyListState(),
    firstCardFocusRequester: FocusRequester? = null,
    returnFocusTargetIndex: Int? = null,
    returnCardFocusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
) {
    val dimens = LocalArkDimens.current
    ArkMediaBookshelfRow(
        title = title,
        items = items,
        itemKey = { it.id },
        modifier = modifier,
        spacing = dimens.portraitSpacing,
        listState = listState,
        firstCardFocusRequester = firstCardFocusRequester,
        returnFocusTargetIndex = returnFocusTargetIndex,
        returnCardFocusRequester = returnCardFocusRequester,
    ) { idx, item, rowFocused, entryReq, returnReq ->
        ArkMediaCard(
            title = item.cardTitleText(),
            subtitle = item.cardSubtitleText(),
            imageUrl = item.imageTag ?: item.backdropUrl,
            aspectRatio = 2f / 3f,
            cardWidth = dimens.portraitCardWidth,
            placeholderText = item.name.take(1),
            optimizeMaxWidth = 400,
            played = item.userDataPlayed,
            unplayedCount = item.unplayedItemCount,
            rating = item.communityRating,
            showWatchIndicators = showCardWatchIndicators,
            showRatings = showCardRatings,
            rowFocused = rowFocused,
            cardGlowEnabled = cardGlowEnabled,
            cardBorderBreathingEnabled = cardBorderBreathingEnabled,
            cardFocusRequester = entryReq,
            secondaryFocusRequester = returnReq,
            onFocused = onCardFocused,
            onClick = { onItemClick(idx, item) },
        )
    }
}

private fun typeGroupLabel(t: ItemType) = when (t) {
    ItemType.MOVIE -> "电影"
    ItemType.EPISODE -> "分集"
    ItemType.SEASON -> "季"
    ItemType.SERIES -> "剧集"
    ItemType.MUSIC -> "音乐"
    ItemType.OTHER -> "其他"
}

/**
 * 「继续观看」卡片（16:9 392×220px，底缘 3.5dp 进度条，聚焦平滑放大+外描边+光晕）。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DashboardResumeCard(
    item: LibraryItem,
    rowFocused: Boolean = false,
    showCardWatchIndicators: Boolean = true,
    showCardRatings: Boolean = true,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
    onCardFocused: (String?) -> Unit = {},
    cardFocusRequester: FocusRequester? = null,
    secondaryFocusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
) {
    val run = item.runTicks ?: 0L
    val pos = item.playbackPositionTicks ?: 0L
    val progress = if (run > 0) (pos.toFloat() / run.toFloat()).coerceIn(0f, 1f) else 0f
    val mainTitle = item.cardTitleText()
    val episodeSub = item.cardSubtitleText()
    ArkMediaCard(
        title = mainTitle,
        subtitle = episodeSub,
        imageUrl = item.backdropUrl ?: item.imageTag,
        aspectRatio = 16f / 9f,
        cardWidth = LocalArkDimens.current.landscapeCardWidth,
        placeholderText = mainTitle.take(1),
        optimizeMaxWidth = 640,
        played = item.userDataPlayed,
        unplayedCount = item.unplayedItemCount,
        rating = item.communityRating,
        showWatchIndicators = showCardWatchIndicators,
        showRatings = showCardRatings,
        showBottomVignette = true,
        strongVignette = true,
        ratingBottomPadding = if (progress > 0f) 10.dp else 0.dp,
        rowFocused = rowFocused,
        cardGlowEnabled = cardGlowEnabled,
        cardBorderBreathingEnabled = cardBorderBreathingEnabled,
        cardFocusRequester = cardFocusRequester,
        secondaryFocusRequester = secondaryFocusRequester,
        onClick = onClick,
        onLongClick = onLongClick,
        onLongClickLabel = "继续观看选项",
        onFocused = onCardFocused,
        modifier = modifier,
    ) { focused ->
        val pillAlphaState = animateFloatAsState(
            targetValue = if (focused) 1f else 0f,
            animationSpec = tween(durationMillis = 100, easing = FastOutSlowInEasing),
            label = "resumePillAlpha",
        )
        if (progress > 0f) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .height(3.5.dp)
                    .clip(ResumePillShape)
                    .background(CineArkOnDark.copy(alpha = 0.24f)),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(progress)
                        .height(3.5.dp)
                        .clip(ResumePillShape)
                        .background(CineArkBeamBrush),
                )
            }
        }
        Row(
            Modifier
                .align(Alignment.BottomStart)
                .padding(start = 8.dp, bottom = 14.dp)
                .graphicsLayer { alpha = pillAlphaState.value }
                .background(CineArkBg.copy(alpha = 0.86f), ResumePillShape)
                .border(1.dp, CineArkPrimary.copy(alpha = 0.72f), ResumePillShape)
                .padding(start = 6.dp, end = 9.dp, top = 3.dp, bottom = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = null,
                tint = CineArkGoldLight,
                modifier = Modifier.size(13.dp),
            )
            Text(
                text = "继续播放",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = ArkTextPrimary,
            )
        }
    }
}
