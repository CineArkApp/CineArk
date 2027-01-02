package app.cineark.tv.core.ui.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.os.SystemClock
import android.util.LruCache
import android.view.inputmethod.InputMethodManager
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.ArkInputMode
import app.cineark.tv.core.ui.adaptive.ArkTextField
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 枢轴滚动物理规格：Compose 1.7.5 UpdatableAnimationState 每帧传入的是单帧 delta 而非累计时长，
 * 必须使用无回弹 spring，避免 tween 导致的极慢爬行与焦点漂移。
 */
internal val ArkPivotScrollAnimationSpec: AnimationSpec<Float> = spring(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = 1150f,
)

/**
 * 边界保持滚动距离计算（支持非对称前后留白）：
 * - 默认在焦点项加留白大于视口时按比例缩放留白防止抖动；
 * - 当 `prioritizeEndPadding = true` 时（如搜索结果海报行），在保障 `minStartPadding` 顶边焦点环的前提下，
 *   优先满足下方 `endPadding`（聚焦标题/年份 + 底部安全区）不被裁切。
 */
internal fun computeKeepInBoundsScrollDelta(
    offset: Float,
    size: Float,
    containerSize: Float,
    startPadding: Float,
    endPadding: Float = startPadding,
    deadZone: Float = 0f,
    prioritizeEndPadding: Boolean = false,
    minStartPadding: Float = 0f,
): Float {
    if (containerSize <= 0f) return 0f
    val available = (containerSize - size).coerceAtLeast(0f)
    val totalPad = startPadding + endPadding
    val effStart: Float
    val effEnd: Float
    if (totalPad > available && totalPad > 0f) {
        if (prioritizeEndPadding) {
            val safeMinStart = minStartPadding.coerceIn(0f, available * 0.35f)
            effEnd = endPadding.coerceAtMost((available - safeMinStart).coerceAtLeast(0f))
            effStart = (available - effEnd).coerceAtLeast(0f)
        } else {
            val ratio = available / totalPad
            effStart = startPadding * ratio
            effEnd = endPadding * ratio
        }
    } else {
        effStart = startPadding
        effEnd = endPadding
    }
    val end = offset + size
    val minStart = effStart
    val maxEnd = containerSize - effEnd
    val distance = when {
        (offset >= minStart && end <= maxEnd) || (offset < minStart && end > maxEnd) -> 0f
        offset < minStart -> offset - minStart
        end > maxEnd -> end - maxEnd
        else -> 0f
    }
    return if (abs(distance) <= deadZone) 0f else distance
}

/**
 * 统一枢轴/边界滚动规格：
 * - 默认固定枢轴：焦点卡前缘平稳对齐至 `pivotOffsetDp`（接近末尾自动限幅；1.5dp 死区防微抖）。
 * - `keepWithinBounds = true`（设置「不固定焦点在左侧」、详情页或搜索页纵向滚动）：
 *   焦点项保持在 `[boundsPaddingDp, containerSize - endBoundsPaddingDp]` 内（支持非对称前后安全留白与底边优先策略）。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun rememberArkPivotBringIntoViewSpec(
    pivotOffsetDp: Dp = 58.dp,
    keepWithinBounds: Boolean = false,
    boundsPaddingDp: Dp = 58.dp,
    endBoundsPaddingDp: Dp = boundsPaddingDp,
    prioritizeEndPadding: Boolean = false,
    minStartPaddingDp: Dp = 0.dp,
    pivotOffsetDpProvider: (() -> Dp)? = null,
    enabled: () -> Boolean = { true },
): BringIntoViewSpec {
    if (!LocalArkUiProfile.current.usePivotScroll) return LocalBringIntoViewSpec.current
    val density = LocalDensity.current
    val pivotPx = with(density) { pivotOffsetDp.toPx() }
    val boundsPaddingPx = with(density) { boundsPaddingDp.toPx() }
    val endBoundsPaddingPx = with(density) { endBoundsPaddingDp.toPx() }
    val minStartPaddingPx = with(density) { minStartPaddingDp.toPx() }
    val deadZonePx = with(density) { 1.5.dp.toPx() }
    val currentEnabled by rememberUpdatedState(enabled)
    val currentPivotProvider by rememberUpdatedState(pivotOffsetDpProvider)
    return remember(
        density,
        pivotPx,
        boundsPaddingPx,
        endBoundsPaddingPx,
        minStartPaddingPx,
        deadZonePx,
        keepWithinBounds,
        prioritizeEndPadding,
    ) {
        object : BringIntoViewSpec {
            override val scrollAnimationSpec: AnimationSpec<Float> = ArkPivotScrollAnimationSpec

            override fun calculateScrollDistance(
                offset: Float,
                size: Float,
                containerSize: Float,
            ): Float {
                if (!currentEnabled.invoke() || containerSize <= 0f) return 0f
                if (keepWithinBounds) {
                    return computeKeepInBoundsScrollDelta(
                        offset = offset,
                        size = size,
                        containerSize = containerSize,
                        startPadding = boundsPaddingPx,
                        endPadding = endBoundsPaddingPx,
                        deadZone = deadZonePx,
                        prioritizeEndPadding = prioritizeEndPadding,
                        minStartPadding = minStartPaddingPx,
                    )
                }
                val fits = size <= containerSize
                var targetPivot = currentPivotProvider?.invoke()?.let { with(density) { it.toPx() } } ?: pivotPx
                if (fits && (containerSize - targetPivot) < size) {
                    targetPivot = containerSize - size
                }
                val distance = offset - targetPivot.roundToInt()
                return if (abs(distance) <= deadZonePx) 0f else distance
            }
        }
    }
}

/**
 * 统一横向书架入口焦点控制器：
 * - 当焦点从行外经由上下方向键切入未获焦的横向 `LazyRow` 时，拦截 Compose 默认 2D 几何寻焦，
 *   强制落焦至当前最左可见首卡（未滚动过即第 1 张卡片），彻底消除顶部宽控件按 ↓ 误落第 2 张卡并触发左枢轴左滑的问题。
 * - 通过 `attachedCount` 实时跟踪 `entryRequester` 挂载计数，绝不向 Compose 返回未初始化的 `FocusRequester`。
 */
@Stable
class ArkHorizontalRowEntryFocus internal constructor(
    val entryRequester: FocusRequester,
    private val entryIndexState: State<Int>,
) {
    var rowFocused: Boolean by mutableStateOf(false)
        internal set
    internal val attachmentCounter = FocusAttachmentCounter()
    internal val isAttached: Boolean get() = attachmentCounter.isAttached

    val entryIndex: Int get() = entryIndexState.value

    fun shouldAttach(index: Int): Boolean = index == entryIndex
}

@Composable
fun rememberArkHorizontalRowEntryFocus(
    listState: LazyListState,
    itemCount: Int,
    externalEntryRequester: FocusRequester? = null,
    customEntryIndex: (() -> Int)? = null,
): ArkHorizontalRowEntryFocus {
    val internalRequester = remember { FocusRequester() }
    val requester = externalEntryRequester ?: internalRequester
    val entryIndexState = remember(listState, itemCount, customEntryIndex) {
        derivedStateOf {
            if (itemCount <= 0) {
                -1
            } else {
                (customEntryIndex?.invoke() ?: listState.firstVisibleItemIndex)
                    .coerceIn(0, itemCount - 1)
            }
        }
    }
    return remember(requester, entryIndexState) {
        ArkHorizontalRowEntryFocus(requester, entryIndexState)
    }
}

@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.arkHorizontalRowEntryContainer(
    entryFocus: ArkHorizontalRowEntryFocus,
    enabled: Boolean = true,
    onRowFocusChanged: ((Boolean) -> Unit)? = null,
): Modifier = this
    .focusProperties {
        enter = { direction ->
            if (enabled &&
                !entryFocus.rowFocused &&
                (direction == FocusDirection.Down || direction == FocusDirection.Up) &&
                entryFocus.isAttached
            ) {
                entryFocus.entryRequester
            } else {
                FocusRequester.Default
            }
        }
    }
    .focusGroup()
    .onFocusChanged {
        val hasFocus = it.hasFocus
        entryFocus.rowFocused = hasFocus
        onRowFocusChanged?.invoke(hasFocus)
    }

@Composable
fun Modifier.arkHorizontalRowEntryItem(
    entryFocus: ArkHorizontalRowEntryFocus,
    index: Int,
    attachRequester: Boolean = true,
): Modifier {
    val isEntry = entryFocus.shouldAttach(index)
    return if (isEntry && attachRequester) {
        this
            .trackFocusAttachment(entryFocus.attachmentCounter)
            .focusRequester(entryFocus.entryRequester)
    } else {
        this
    }
}

/**
 * CineArk 影院栏目标题组件：
 * 左侧嵌入放映机琥珀金→珊瑚橙竖向灯柱，文字固定 21sp 并通过 GPU graphicsLayer 做 0.88x ↔ 1.0x 缩放与透明度过渡。
 */
@Composable
fun ArkSectionTitle(
    title: String,
    rowFocused: Boolean,
    modifier: Modifier = Modifier,
    sourceLabel: String? = null,
) {
    val titleScaleState = animateFloatAsState(
        targetValue = if (rowFocused) 1f else 0.88f,
        animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing),
        label = "arkSectionTitleScale",
    )
    val titleAlphaState = animateFloatAsState(
        targetValue = if (rowFocused) 1f else 0.62f,
        animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing),
        label = "arkSectionTitleAlpha",
    )
    val pillarScaleYState = animateFloatAsState(
        targetValue = if (rowFocused) 1f else 0.72f,
        animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing),
        label = "arkSectionPillarScale",
    )
    val pillarAlphaState = animateFloatAsState(
        targetValue = if (rowFocused) 1f else 0.42f,
        animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing),
        label = "arkSectionPillarAlpha",
    )
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .width(3.5.dp)
                .height(18.dp)
                .graphicsLayer {
                    scaleY = pillarScaleYState.value
                    alpha = pillarAlphaState.value
                }
                .clip(RoundedCornerShape(2.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(CineArkGoldLight, CineArkPrimary, CineArkAccent),
                    ),
                ),
        )
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.graphicsLayer {
                scaleX = titleScaleState.value
                scaleY = titleScaleState.value
                transformOrigin = TransformOrigin(0f, 0.85f)
                alpha = titleAlphaState.value
            },
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineLarge.copy(
                    fontSize = 21.sp,
                    lineHeight = 26.sp,
                ),
                fontWeight = if (rowFocused) FontWeight.SemiBold else FontWeight.Medium,
                color = ArkTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (!sourceLabel.isNullOrBlank()) {
                Text(
                    text = sourceLabel,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        fontWeight = FontWeight.Normal,
                    ),
                    color = ArkTextSecondary.copy(alpha = 0.78f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(bottom = 2.dp),
                )
            }
        }
    }
}

private val ArkWatchPillShape = RoundedCornerShape(7.dp)
private val ArkWatchPillBrush = Brush.horizontalGradient(listOf(CineArkGoldLight, CineArkPrimary))
private val ArkRatingBadgeShape = RoundedCornerShape(6.dp)

/** 卡片右上角观看状态角标（CineArk 曜石金边已看 ✓ / 琥珀金未看集数胶囊）。 */
@Composable
fun ArkCardWatchBadge(
    played: Boolean,
    unplayedCount: Int?,
    modifier: Modifier = Modifier,
) {
    val count = unplayedCount?.takeIf { it > 0 }
    if (!played && count == null) return
    if (played) {
        Box(
            modifier = modifier
                .padding(7.dp)
                .size(22.dp)
                .background(CineArkBg.copy(alpha = 0.84f), CircleShape)
                .border(1.dp, CineArkPrimary.copy(alpha = 0.78f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = "已完成",
                tint = CineArkGoldLight,
                modifier = Modifier.size(13.dp),
            )
        }
    } else if (count != null) {
        Box(
            modifier = modifier
                .padding(7.dp)
                .defaultMinSize(minWidth = 22.dp, minHeight = 20.dp)
                .background(ArkWatchPillBrush, ArkWatchPillShape)
                .border(0.8.dp, CineArkGoldLight.copy(alpha = 0.75f), ArkWatchPillShape)
                .padding(horizontal = 6.dp, vertical = 2.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    lineHeight = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum",
                ),
                color = ArkTextOnGold,
                maxLines = 1,
            )
        }
    }
}

/** 卡片右下角社区评分徽标：磨砂曜石底 + 琥珀金细边 + 暖金星标。 */
@Composable
fun ArkCardRatingText(
    rating: Double?,
    modifier: Modifier = Modifier,
) {
    val score = rating?.takeIf { it > 0.0 } ?: return
    Row(
        modifier = modifier
            .padding(end = 7.dp, bottom = 7.dp)
            .background(CineArkBg.copy(alpha = 0.82f), ArkRatingBadgeShape)
            .border(0.8.dp, CineArkPrimary.copy(alpha = 0.38f), ArkRatingBadgeShape)
            .padding(horizontal = 6.dp, vertical = 2.5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.5.dp),
    ) {
        Text(
            text = "★",
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.sp,
                lineHeight = 12.sp,
                fontWeight = FontWeight.Bold,
            ),
            color = CineArkGoldLight,
            maxLines = 1,
        )
        Text(
            text = String.format(Locale.ROOT, "%.1f", score),
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.sp,
                lineHeight = 12.sp,
                fontWeight = FontWeight.Bold,
                fontFeatureSettings = "tnum",
            ),
            color = ArkTextPrimary,
            maxLines = 1,
        )
    }
}

/**
 * 三段优先级副标题模型（用于观看记录等包含「集数 · 集名 · 剩余时间」的卡片副标题）：
 * - `leading`（如 S1:E1）与 `trailing`（如 剩余 41分钟）为高优先级，优先完整保留；
 * - `middle`（如分集标题）占用剩余宽度，超长省略且聚焦时在中间槽位跑马灯滚动；空间极窄时自动降级隐藏 `middle`。
 */
@Immutable
data class ArkCardSubtitleParts(
    val leading: String? = null,
    val middle: String? = null,
    val trailing: String? = null,
    val leadingSeparator: String = " · ",
    val trailingSeparator: String = " · ",
) {
    fun isEmpty(): Boolean =
        leading.isNullOrBlank() && middle.isNullOrBlank() && trailing.isNullOrBlank()

    fun toPlainText(): String? = buildString {
        val l = leading?.trim()?.takeIf { it.isNotEmpty() }
        val m = middle?.trim()?.takeIf { it.isNotEmpty() }
        val t = trailing?.trim()?.takeIf { it.isNotEmpty() }
        if (l != null) append(l)
        if (m != null) {
            if (isNotEmpty()) append(leadingSeparator)
            append(m)
        }
        if (t != null) {
            if (isNotEmpty()) append(trailingSeparator)
            append(t)
        }
    }.ifBlank { null }
}

internal data class PrioritySubtitleLayoutPlan(
    val showLeading: Boolean = false,
    val leadingNeedsEllipsis: Boolean = false,
    val showLeadingSeparator: Boolean = false,
    val showMiddle: Boolean = false,
    val middleNeedsTruncation: Boolean = false,
    val showTrailingSeparator: Boolean = false,
    val showTrailing: Boolean = false,
    val trailingNeedsEllipsis: Boolean = false,
)

/**
 * 按实际测量的单行像素宽度分配三段副标题展示策略：
 * 1. `trailing`（剩余时间）与 `leading`（集数/年份）优先完整保留；
 * 2. `middle`（集名）使用剩余宽度；放得下完整展示，放不下但剩余宽度 `>= minTruncatedMiddleWidth` 时在中间槽截断/聚焦跑马灯；
 * 3. 若剩余宽度不足 `minTruncatedMiddleWidth`，自动隐藏 `middle` 退回 `leading · trailing`。
 */
internal fun resolvePrioritySubtitleLayout(
    maxWidth: Int,
    leadingWidth: Int,
    hasLeading: Boolean,
    leadingSepWidth: Int,
    middleNaturalWidth: Int,
    hasMiddle: Boolean,
    trailingSepWidth: Int,
    trailingWidth: Int,
    hasTrailing: Boolean,
    minTruncatedMiddleWidth: Int,
): PrioritySubtitleLayoutPlan {
    if (maxWidth <= 0 || (!hasLeading && !hasMiddle && !hasTrailing)) {
        return PrioritySubtitleLayoutPlan()
    }
    return when {
        hasLeading && hasMiddle && hasTrailing -> {
            val availForMiddle = maxWidth - leadingWidth - leadingSepWidth - trailingSepWidth - trailingWidth
            if (availForMiddle >= middleNaturalWidth || availForMiddle >= minTruncatedMiddleWidth) {
                PrioritySubtitleLayoutPlan(
                    showLeading = true,
                    showLeadingSeparator = true,
                    showMiddle = true,
                    middleNeedsTruncation = middleNaturalWidth > availForMiddle,
                    showTrailingSeparator = true,
                    showTrailing = true,
                )
            } else {
                resolvePrioritySubtitleLayout(
                    maxWidth = maxWidth,
                    leadingWidth = leadingWidth,
                    hasLeading = true,
                    leadingSepWidth = leadingSepWidth,
                    middleNaturalWidth = 0,
                    hasMiddle = false,
                    trailingSepWidth = trailingSepWidth,
                    trailingWidth = trailingWidth,
                    hasTrailing = true,
                    minTruncatedMiddleWidth = minTruncatedMiddleWidth,
                )
            }
        }
        hasLeading && hasTrailing -> {
            val total = leadingWidth + trailingSepWidth + trailingWidth
            if (total <= maxWidth) {
                PrioritySubtitleLayoutPlan(
                    showLeading = true,
                    showTrailingSeparator = true,
                    showTrailing = true,
                )
            } else {
                val remForLeading = maxWidth - trailingWidth - trailingSepWidth
                if (remForLeading > 0) {
                    PrioritySubtitleLayoutPlan(
                        showLeading = true,
                        leadingNeedsEllipsis = leadingWidth > remForLeading,
                        showTrailingSeparator = true,
                        showTrailing = true,
                        trailingNeedsEllipsis = trailingWidth > maxWidth,
                    )
                } else {
                    PrioritySubtitleLayoutPlan(
                        showTrailing = true,
                        trailingNeedsEllipsis = trailingWidth > maxWidth,
                    )
                }
            }
        }
        hasMiddle && hasTrailing -> {
            val availForMiddle = maxWidth - trailingSepWidth - trailingWidth
            if (availForMiddle >= middleNaturalWidth || availForMiddle >= minTruncatedMiddleWidth) {
                PrioritySubtitleLayoutPlan(
                    showMiddle = true,
                    middleNeedsTruncation = middleNaturalWidth > availForMiddle,
                    showTrailingSeparator = true,
                    showTrailing = true,
                    trailingNeedsEllipsis = trailingWidth > maxWidth,
                )
            } else {
                PrioritySubtitleLayoutPlan(
                    showTrailing = true,
                    trailingNeedsEllipsis = trailingWidth > maxWidth,
                )
            }
        }
        hasLeading && hasMiddle -> {
            val availForMiddle = maxWidth - leadingWidth - leadingSepWidth
            if (availForMiddle >= middleNaturalWidth || availForMiddle >= minTruncatedMiddleWidth) {
                PrioritySubtitleLayoutPlan(
                    showLeading = true,
                    showLeadingSeparator = true,
                    showMiddle = true,
                    middleNeedsTruncation = middleNaturalWidth > availForMiddle,
                )
            } else {
                PrioritySubtitleLayoutPlan(
                    showLeading = true,
                    leadingNeedsEllipsis = leadingWidth > maxWidth,
                )
            }
        }
        hasLeading -> PrioritySubtitleLayoutPlan(
            showLeading = true,
            leadingNeedsEllipsis = leadingWidth > maxWidth,
        )
        hasMiddle -> PrioritySubtitleLayoutPlan(
            showMiddle = true,
            middleNeedsTruncation = middleNaturalWidth > maxWidth,
        )
        else -> PrioritySubtitleLayoutPlan(
            showTrailing = true,
            trailingNeedsEllipsis = trailingWidth > maxWidth,
        )
    }
}

@Composable
internal fun ArkPrioritySubtitleRow(
    parts: ArkCardSubtitleParts,
    style: TextStyle,
    color: Color,
    cardFocused: Boolean,
    modifier: Modifier = Modifier,
) {
    val leading = parts.leading?.trim()?.takeIf { it.isNotEmpty() }
    val middle = parts.middle?.trim()?.takeIf { it.isNotEmpty() }
    val trailing = parts.trailing?.trim()?.takeIf { it.isNotEmpty() }
    if (leading == null && middle == null && trailing == null) return

    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer(cacheSize = 16)
    val minTruncatedMiddlePx = with(density) { 28.sp.roundToPx() }
    val measureWidth: (String?) -> Int = { text ->
        if (text.isNullOrEmpty()) 0
        else textMeasurer.measure(text = text, style = style, maxLines = 1, softWrap = false).size.width
    }

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val maxWidthPx = constraints.maxWidth
        val leadingW = remember(textMeasurer, leading, style, density) { measureWidth(leading) }
        val leadingSepW = remember(textMeasurer, parts.leadingSeparator, style, density) { measureWidth(parts.leadingSeparator) }
        val middleW = remember(textMeasurer, middle, style, density) { measureWidth(middle) }
        val trailingSepW = remember(textMeasurer, parts.trailingSeparator, style, density) { measureWidth(parts.trailingSeparator) }
        val trailingW = remember(textMeasurer, trailing, style, density) { measureWidth(trailing) }
        val plan = remember(
            maxWidthPx,
            leadingW,
            leading != null,
            leadingSepW,
            middleW,
            middle != null,
            trailingSepW,
            trailingW,
            trailing != null,
            minTruncatedMiddlePx,
        ) {
            resolvePrioritySubtitleLayout(
                maxWidth = maxWidthPx,
                leadingWidth = leadingW,
                hasLeading = leading != null,
                leadingSepWidth = leadingSepW,
                middleNaturalWidth = middleW,
                hasMiddle = middle != null,
                trailingSepWidth = trailingSepW,
                trailingWidth = trailingW,
                hasTrailing = trailing != null,
                minTruncatedMiddleWidth = minTruncatedMiddlePx,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (plan.showLeading && leading != null) {
                Text(
                    text = leading,
                    style = style,
                    color = color,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = if (plan.leadingNeedsEllipsis) Modifier.weight(1f, fill = false) else Modifier,
                )
            }
            if (plan.showLeadingSeparator) {
                Text(
                    text = parts.leadingSeparator,
                    style = style,
                    color = color,
                    maxLines = 1,
                )
            }
            if (plan.showMiddle && middle != null) {
                Text(
                    text = middle,
                    style = style,
                    color = color,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .then(
                            if (cardFocused && plan.middleNeedsTruncation) {
                                Modifier.basicMarquee(
                                    iterations = Int.MAX_VALUE,
                                    initialDelayMillis = 700,
                                    repeatDelayMillis = 1500,
                                    velocity = 30.dp,
                                )
                            } else {
                                Modifier
                            },
                        ),
                )
            }
            if (plan.showTrailingSeparator) {
                Text(
                    text = parts.trailingSeparator,
                    style = style,
                    color = color,
                    maxLines = 1,
                )
            }
            if (plan.showTrailing && trailing != null) {
                Text(
                    text = trailing,
                    style = style,
                    color = color,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = if (plan.trailingNeedsEllipsis) Modifier.weight(1f, fill = false) else Modifier,
                )
            }
        }
    }
}

/**
 * 卡片下方固定高度文字槽：
 * - 始终保留固定高度（twoLines=50dp / 单行=32dp），切换焦点行时仅通过 GPU alpha 淡入淡出，零重排零抖动。
 * - 卡片聚焦时跟随 1.08x 放大平滑下移 5dp 避让外框，文字同步提亮至纯白。
 */
@Composable
fun ArkCardCaption(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    subtitleParts: ArkCardSubtitleParts? = null,
    rowFocused: Boolean,
    cardFocused: Boolean,
    twoLines: Boolean = true,
    alwaysShow: Boolean = false,
    subtitleMaxLines: Int = 1,
) {
    val profile = LocalArkUiProfile.current
    val density = LocalDensity.current
    val captionAlphaState = animateFloatAsState(
        targetValue = if (rowFocused) 1f else if (alwaysShow) 0.72f else 0f,
        animationSpec = tween(
            durationMillis = if (rowFocused) 120 else 90,
            easing = FastOutSlowInEasing,
        ),
        label = "arkCardCaptionAlpha",
    )
    val titleAlphaState = animateFloatAsState(
        targetValue = if (cardFocused) 1f else if (!profile.useFocusZoom) 0.94f else 0.56f,
        animationSpec = tween(durationMillis = 100, easing = FastOutSlowInEasing),
        label = "arkCardTitleAlpha",
    )
    val shiftPxState = animateFloatAsState(
        targetValue = if (cardFocused) with(density) { 12.dp.toPx() } else 0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 1100f),
        label = "arkCardCaptionShift",
    )
    val minHeight = if (twoLines) {
        if (subtitleMaxLines > 1) 66.dp else 54.dp
    } else 34.dp
    val subtitleStyle = MaterialTheme.typography.bodySmall.copy(lineHeight = 15.sp)
    val subtitleColor = if (cardFocused) CineArkGoldLight.copy(alpha = 0.88f) else ArkTextSecondary.copy(alpha = 0.72f)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .graphicsLayer {
                alpha = captionAlphaState.value
                translationY = shiftPxState.value
            }
            .padding(top = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = if (cardFocused) FontWeight.SemiBold else FontWeight.Normal,
            color = ArkTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (cardFocused) {
                        Modifier.basicMarquee(
                            iterations = Int.MAX_VALUE,
                            initialDelayMillis = 700,
                            repeatDelayMillis = 1500,
                            velocity = 30.dp,
                        )
                    } else {
                        Modifier
                    },
                )
                .graphicsLayer { alpha = titleAlphaState.value },
        )
        if (twoLines && subtitleParts != null && !subtitleParts.isEmpty()) {
            ArkPrioritySubtitleRow(
                parts = subtitleParts,
                style = subtitleStyle,
                color = subtitleColor,
                cardFocused = cardFocused,
                modifier = Modifier.padding(top = 2.dp),
            )
        } else if (twoLines && !subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                style = subtitleStyle,
                color = subtitleColor,
                maxLines = subtitleMaxLines,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
            )
        }
    }
}

/**
 * 透明 DstIn 垂直边缘渐隐遮罩：
 * - 仅在 `showTopFade || showBottomFade` 为真时启用 `CompositingStrategy.Offscreen`，静止未滚动时零离屏开销；
 * - 相比不透明纯色遮罩，内容通过 alpha 通道平滑淡入任意动态氛围背景，彻底消除背景色差导致的 1px 水平暗线。
 */
fun Modifier.arkVerticalEdgeFade(
    topFadeHeight: Dp = 0.dp,
    bottomFadeHeight: Dp = 0.dp,
    showTopFade: Boolean = topFadeHeight > 0.dp,
    showBottomFade: Boolean = bottomFadeHeight > 0.dp,
): Modifier {
    val applyTop = showTopFade && topFadeHeight > 0.dp
    val applyBottom = showBottomFade && bottomFadeHeight > 0.dp
    if (!applyTop && !applyBottom) return this
    return this
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            if (applyTop) {
                val topPx = topFadeHeight.toPx().coerceAtMost(size.height * 0.5f)
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to Color.Transparent,
                        1f to Color.Black,
                        startY = 0f,
                        endY = topPx,
                    ),
                    size = Size(size.width, topPx),
                    blendMode = BlendMode.DstIn,
                )
            }
            if (applyBottom) {
                val botPx = bottomFadeHeight.toPx().coerceAtMost(size.height * 0.5f)
                val startY = (size.height - botPx).coerceAtLeast(0f)
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to Color.Black,
                        1f to Color.Transparent,
                        startY = startY,
                        endY = size.height,
                    ),
                    topLeft = Offset(0f, startY),
                    size = Size(size.width, botPx),
                    blendMode = BlendMode.DstIn,
                )
            }
        }
}


