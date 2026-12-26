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
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
 * 边界保持滚动距离计算（支持非对称前后留白，且在焦点项加留白大于视口时按比例缩放留白防止抖动）。
 */
internal fun computeKeepInBoundsScrollDelta(
    offset: Float,
    size: Float,
    containerSize: Float,
    startPadding: Float,
    endPadding: Float = startPadding,
    deadZone: Float = 0f,
): Float {
    if (containerSize <= 0f) return 0f
    val available = (containerSize - size).coerceAtLeast(0f)
    val totalPad = startPadding + endPadding
    val effStart: Float
    val effEnd: Float
    if (totalPad > available && totalPad > 0f) {
        val ratio = available / totalPad
        effStart = startPadding * ratio
        effEnd = endPadding * ratio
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
 * - `keepWithinBounds = true`（设置「不固定焦点在左侧」或详情页纵向滚动）：
 *   焦点项保持在 `[boundsPaddingDp, containerSize - endBoundsPaddingDp]` 内（支持非对称前后安全留白）。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun rememberArkPivotBringIntoViewSpec(
    pivotOffsetDp: Dp = 58.dp,
    keepWithinBounds: Boolean = false,
    boundsPaddingDp: Dp = 58.dp,
    endBoundsPaddingDp: Dp = boundsPaddingDp,
    enabled: () -> Boolean = { true },
): BringIntoViewSpec {
    if (!LocalArkUiProfile.current.usePivotScroll) return LocalBringIntoViewSpec.current
    val density = LocalDensity.current
    val pivotPx = with(density) { pivotOffsetDp.toPx() }
    val boundsPaddingPx = with(density) { boundsPaddingDp.toPx() }
    val endBoundsPaddingPx = with(density) { endBoundsPaddingDp.toPx() }
    val deadZonePx = with(density) { 1.5.dp.toPx() }
    val currentEnabled by rememberUpdatedState(enabled)
    return remember(pivotPx, boundsPaddingPx, endBoundsPaddingPx, deadZonePx, keepWithinBounds) {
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
                    )
                }
                val fits = size <= containerSize
                var targetPivot = pivotPx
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
                color = ArkFocusText,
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
 * 卡片下方固定高度文字槽：
 * - 始终保留固定高度（twoLines=50dp / 单行=32dp），切换焦点行时仅通过 GPU alpha 淡入淡出，零重排零抖动。
 * - 卡片聚焦时跟随 1.08x 放大平滑下移 5dp 避让外框，文字同步提亮至纯白。
 */
@Composable
fun ArkCardCaption(
    title: String,
    subtitle: String? = null,
    rowFocused: Boolean,
    cardFocused: Boolean,
    twoLines: Boolean = true,
    alwaysShow: Boolean = false,
    subtitleMaxLines: Int = 1,
    modifier: Modifier = Modifier,
) {
    val profile = LocalArkUiProfile.current
    val isCompactMobile = profile.isCompact && !profile.isTv
    val density = LocalDensity.current
    val captionAlphaState = animateFloatAsState(
        targetValue = if (rowFocused) 1f else if (alwaysShow) 0.86f else 0f,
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
        targetValue = if (cardFocused) with(density) { 9.dp.toPx() } else 0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 1100f),
        label = "arkCardCaptionShift",
    )
    val minHeight = if (isCompactMobile) {
        if (twoLines) {
            if (subtitleMaxLines > 1) 58.dp else 44.dp
        } else 28.dp
    } else {
        if (twoLines) {
            if (subtitleMaxLines > 1) 74.dp else 62.dp
        } else 40.dp
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .graphicsLayer {
                alpha = captionAlphaState.value
                translationY = shiftPxState.value
            }
            .padding(top = if (isCompactMobile) 6.dp else 10.dp),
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
                .graphicsLayer { alpha = titleAlphaState.value },
        )
        if (twoLines && !subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 15.sp),
                color = if (cardFocused) CineArkGoldLight.copy(alpha = 0.88f) else ArkTextSecondary.copy(alpha = 0.72f),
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


