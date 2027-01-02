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
import androidx.core.graphics.createBitmap
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.ArkInputMode
import app.cineark.tv.core.ui.adaptive.ArkTextField
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.TvDefaultArkDimens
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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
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
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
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

val TvFocusAccent = CineArkPrimary
val TvFocusRing = CineArkPrimary
val TvFocusTextOnAccent = CineArkTextOnFocus
val TvCardBg = CineArkSurface
val TvCardFocusedBg = CineArkSurfaceWarm
val TvCardBorder = CineArkBorderSubtle
val TvPillBg = CineArkControlIdle
val TvSelectedBg = CineArkPrimary

// —— CineArk 影院琥珀金主题色板（映射至 CineArkTheme 单一来源）——
/** 全局背景（OLED 曜石黑）。 */
val ArkBgDeep = CineArkBg
/** 主文字（瓷白）。 */
val ArkTextPrimary = CineArkOnDark
/** 次级文字（柔和冷灰）。 */
val ArkTextSecondary = CineArkTextMuted
/** 右下角操作提示灰字。 */
val ArkHintGrey = CineArkTextSubtle
/** 聚焦控件底（暖曜石微金暗色提亮，绝不刺眼反白）。 */
val ArkFocusBg = CineArkFocusSurfaceStrong
/** 聚焦控件上的高对比主字（瓷白）。 */
val ArkFocusText = CineArkFocusText
/** 聚焦控件上的高对比次级字。 */
val ArkFocusSubText = CineArkFocusSubText
/** 聚焦控件统一琥珀金描边。 */
val ArkFocusBorder = CineArkFocusBorder
/** 实心琥珀金底上的深曜石文字/图标（仅用于主 CTA / 金色徽章）。 */
val ArkTextOnGold = CineArkTextOnAccent
/** 未聚焦控件底。 */
val ArkBtnUnfocused = CineArkControlHover
/** 顶栏选中标签药丸底。 */
val ArkTabPillSelected = CineArkGlassFillWarm
/** 顶栏未选中标签药丸底。 */
val ArkTabPillUnselected = CineArkSurfaceElevated
/** 账号/设置圆钮底。 */
val ArkIconCircleBg = CineArkControlIdle
/** 品牌强调色（放映机琥珀金）。 */
val ArkAccentGold = CineArkPrimary

// —— CineArk 焦点系统配色 ——
/** 按钮/列表行/圆钮/Tab 胶囊聚焦：暖曜石暗色提亮填充。 */
val FocusFillBg = CineArkFocusSurfaceStrong
/** 暗色提亮聚焦底上的高对比主字/图标。 */
val FocusFillText = CineArkFocusText
/** 媒体卡片聚焦外描边环（琥珀金）。 */
val CardFocusRing = CineArkPrimary
/** 媒体卡片聚焦暗色内留白缝隙（背景色）。 */
val CardFocusGap = CineArkBg
/** 未聚焦媒体卡底。 */
val CardIdleBg = CineArkSurface
/** 悬空面板底。 */
val PanelBg = CineArkSurface
/** 设置页深色画布。 */
val SettingsCanvasBg = CineArkCanvasElevated
/** 顶栏胶囊底。 */
val TopBarPillBg = CineArkControlIdle
/** 品牌强调色（Switch 轨道 / 头像描边环）。 */
val ArkAccentPrimary = CineArkPrimary
/** 弱灰字。 */
val WeakGrey = CineArkTextDim

/**
 * 卡片环境光晕 9-patch ALPHA_8 位图缓存：
 * 每种 `(cornerPx, spreadPx)` 只生成一次高斯模糊 ALPHA_8 模板，
 * 每帧通过 `drawBitmapMesh(3×3)` + `PorterDuffColorFilter(SRC_IN)` 零分配绘制在卡片背后，
 * 兼容 API 24-35 硬件加速画布且不触发逐帧 Blur。
 */
private object CardAmbientGlowCache {
    private val cache = LruCache<Long, Bitmap>(24)

    fun getOrCreate(cornerPx: Float, spreadPx: Float): Bitmap {
        val ratioKey = ((cornerPx / (cornerPx + spreadPx).coerceAtLeast(1f)) * 100f).roundToInt().coerceIn(2, 40)
        val key = ratioKey.toLong()
        cache.get(key)?.let { if (!it.isRecycled) return it }

        val side = 96
        val inset = side * 0.14f
        val blurRadius = inset * 0.90f
        val radius = (cornerPx / (cornerPx + spreadPx).coerceAtLeast(1f) * inset * 1.4f).coerceIn(2f, inset * 1.5f)
        val bmp = createBitmap(side, side, Bitmap.Config.ALPHA_8)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            maskFilter = BlurMaskFilter(blurRadius, BlurMaskFilter.Blur.NORMAL)
        }
        Canvas(bmp).drawRoundRect(
            inset,
            inset,
            side - inset,
            side - inset,
            radius,
            radius,
            paint,
        )
        cache.put(key, bmp)
        return bmp
    }
}

/** 按钮暗色提亮配方底色：聚焦暖曜石提亮，未聚焦给定的深灰。 */
fun focusFillBg(focused: Boolean, idle: Color): Color = if (focused) FocusFillBg else idle

/** 按钮暗色提亮配方字色：聚焦高对比瓷白，未聚焦给定色。 */
fun focusFillText(focused: Boolean, idle: Color = Color.White): Color = if (focused) FocusFillText else idle

/**
 * 统一 TV 卡片度量（配合 CineArkTheme 960×540dp 归一化画布）。
 * 留足横向间距与顶部/底部安全留白，保证 1.11x 缩放 + 暗缝白框 + 28dp 光晕不被相邻卡片遮挡或裁剪。
 */
object ArkCardMetrics {
    val PageMarginHorizontal: Dp get() = TvDefaultArkDimens.pageMarginHorizontal
    val PortraitWidth: Dp get() = TvDefaultArkDimens.portraitCardWidth
    val LandscapeWidth: Dp get() = TvDefaultArkDimens.landscapeCardWidth
    val HeroThumbWidth: Dp get() = TvDefaultArkDimens.heroThumbWidth
    val PortraitSpacing: Dp get() = TvDefaultArkDimens.portraitSpacing
    val LandscapeSpacing: Dp get() = TvDefaultArkDimens.landscapeSpacing
    val HeroThumbSpacing: Dp get() = TvDefaultArkDimens.heroThumbSpacing
    val RowTopPadding: Dp get() = TvDefaultArkDimens.rowTopPadding
    val PortraitRowTopPadding: Dp get() = TvDefaultArkDimens.portraitRowTopPadding
    val RowBottomPadding: Dp get() = TvDefaultArkDimens.rowBottomPadding
    val CastAvatarSize: Dp get() = TvDefaultArkDimens.castAvatarSize
    val CastSpacing: Dp get() = TvDefaultArkDimens.castSpacing
    val EpisodeSpacing: Dp get() = TvDefaultArkDimens.episodeSpacing
    val CardCornerRadius: Dp get() = TvDefaultArkDimens.cardCornerRadius
    val CompactCornerRadius: Dp get() = TvDefaultArkDimens.compactCornerRadius
    val DockCornerRadius: Dp get() = TvDefaultArkDimens.dockCornerRadius
    val DockItemCornerRadius: Dp get() = TvDefaultArkDimens.dockItemCornerRadius
    val DefaultCardScale: Float get() = TvDefaultArkDimens.defaultCardScale
    val WideCardScale: Float get() = TvDefaultArkDimens.wideCardScale
    val CircleCardScale: Float get() = TvDefaultArkDimens.circleCardScale
    const val PortraitImageMaxWidth: Int = 400
    const val LandscapeImageMaxWidth: Int = 640
}

/**
 * 焦点原语 2：媒体卡片（16:9 / 2:3 / 2:1 / 圆形头像）。
 * - 缩放：无回弹阻尼弹簧（1.0 ↔ scale），仅走 graphicsLayer（不触发重排）。
 * - 聚光灯对比：当同排存在其他聚焦卡时（[dimmed] = true），严格在卡片轮廓内叠加半透暗遮罩，突出选中项。
 * - 边框：暗色隔离槽（gapWidth）+ 高对比白外框（ringWidth），聚焦保持明亮（可选轻微呼吸 1.0 ↔ 0.78）。
 * - 光晕：提取封面主色（ImagePaletteExtractor）通过 9-patch ALPHA_8 模板向四周柔和晕染。
 */
@Composable
fun Modifier.arkCardFocus(
    focused: Boolean,
    scale: Float = ArkCardMetrics.DefaultCardScale,
    ringWidth: Dp = 2.5.dp,
    shape: Shape = RoundedCornerShape(ArkCardMetrics.CardCornerRadius),
    imageUrl: String? = null,
    glowColor: Color? = null,
    enableGlow: Boolean = true,
    enableBreathing: Boolean = true,
    gapWidth: Dp = 3.5.dp,
    dimmed: Boolean = false,
): Modifier {
    val context = LocalContext.current
    val paletteKey = remember(imageUrl) { ImagePaletteExtractor.cacheKey(imageUrl) }
    val currentImageUrl by rememberUpdatedState(imageUrl)
    var extractedColor by remember(paletteKey) {
        mutableStateOf(ImagePaletteExtractor.peekCachedColor(imageUrl))
    }
    if (enableGlow && glowColor == null) {
        LaunchedEffect(focused, paletteKey) {
            if (!focused || paletteKey == null || extractedColor != null) return@LaunchedEffect
            val url = currentImageUrl ?: return@LaunchedEffect
            val cached = ImagePaletteExtractor.peekCachedColor(url)
            if (cached != null) {
                extractedColor = cached
            } else {
                delay(120)
                val latestUrl = currentImageUrl ?: return@LaunchedEffect
                extractedColor = ImagePaletteExtractor.peekCachedColor(latestUrl)
                    ?: ImagePaletteExtractor.extractGlowColor(context, latestUrl)
            }
        }
    }
    val targetGlow = when {
        !enableGlow -> null
        glowColor != null -> glowColor
        extractedColor != null -> extractedColor
        paletteKey != null -> Color(ImagePaletteExtractor.FALLBACK_GLOW_ARGB)
        else -> null
    }
    // 合并 5 路补间动画为单路弹簧进度：聚焦 0ms 瞬亮边框，缩放与光晕同源零重组驱动。
    val focusProgress = animateFloatAsState(
        targetValue = if (focused) 1f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = if (focused) 1400f else 900f,
        ),
        label = "arkCardFocusProgress",
    )
    val breathingFactor = if (enableBreathing) remember { Animatable(1f) } else null
    if (breathingFactor != null) {
        LaunchedEffect(focused) {
            if (focused) {
                breathingFactor.snapTo(1f)
                delay(550)
                breathingFactor.animateTo(
                    targetValue = 0.78f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
                        repeatMode = RepeatMode.Reverse,
                    ),
                )
            } else {
                breathingFactor.snapTo(1f)
            }
        }
    }
    val isFocusedState = rememberUpdatedState(focused)
    val isDimmedState = rememberUpdatedState(dimmed)
    val targetGlowState = rememberUpdatedState(targetGlow)
    return this
        .graphicsLayer {
            val s = 1f + (scale - 1f) * focusProgress.value
            scaleX = s
            scaleY = s
        }
        // 单层 drawWithCache + 光晕位图/Paint 懒初始化：未获焦过的卡片零光晕内存与缓存开销。
        .drawWithCache {
            val outline = shape.createOutline(size, layoutDirection, this@drawWithCache)
            val spreadPx = 28.dp.toPx()
            val ringPx = ringWidth.toPx()
            val gapPx = gapWidth.toPx()
            val moatOutset = gapPx * 0.5f
            val outset = gapPx + ringPx * 0.5f
            val isCircle = shape === CircleShape
            val cornerPx = when (outline) {
                is Outline.Rounded -> {
                    val rr = outline.roundRect
                    min(
                        min(rr.topLeftCornerRadius.x, rr.topLeftCornerRadius.y),
                        min(size.width, size.height) / 2f,
                    ).coerceAtLeast(2f)
                }
                else -> 12.dp.toPx().coerceAtMost(min(size.width, size.height) / 2f)
            }
            val moatCorner = (cornerPx + moatOutset).coerceAtLeast(0f)
            val ringCorner = (cornerPx + outset).coerceAtLeast(0f)
            val idleStrokePx = 1.dp.toPx()
            val innerRimInset = 0.5.dp.toPx()
            val innerRimCorner = (cornerPx - innerRimInset).coerceAtLeast(0f)
            val ringBrush = Brush.linearGradient(
                colors = listOf(CineArkGoldLight, CardFocusRing, CineArkAccent),
                start = Offset(-outset, -outset),
                end = Offset(size.width + outset, size.height + outset),
            )
            val idleBorderBrush = Brush.verticalGradient(
                colors = listOf(
                    CineArkOnDark.copy(alpha = 0.14f),
                    CineArkBorderSubtle.copy(alpha = 0.55f),
                ),
                startY = 0f,
                endY = size.height,
            )
            var glowBmp: Bitmap? = null
            var glowPaint: Paint? = null
            var dstRect: RectF? = null
            var lastTint = 0
            onDrawWithContent {
                val p = focusProgress.value
                val baseGlow = targetGlowState.value
                if (baseGlow != null && p > 0.01f) {
                    val bmp = glowBmp ?: CardAmbientGlowCache.getOrCreate(cornerPx, spreadPx).also { glowBmp = it }
                    if (!bmp.isRecycled) {
                        val paint = glowPaint ?: Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).also { glowPaint = it }
                        val rect = dstRect ?: RectF(-spreadPx, -spreadPx, size.width + spreadPx, size.height + spreadPx).also { dstRect = it }
                        val tintArgb = baseGlow.copy(alpha = (baseGlow.alpha * 0.84f * p).coerceIn(0f, 0.92f)).toArgb()
                        if (tintArgb != lastTint) {
                            paint.color = tintArgb
                            paint.colorFilter = PorterDuffColorFilter(tintArgb, PorterDuff.Mode.SRC_IN)
                            lastTint = tintArgb
                        }
                        drawIntoCanvas { canvas ->
                            canvas.nativeCanvas.drawBitmap(bmp, null, rect, paint)
                        }
                    }
                }
                drawContent()
                val curFocused = isFocusedState.value
                if (!curFocused && isDimmedState.value) {
                    val scrimColor = Color.Black.copy(alpha = 0.28f)
                    if (isCircle) {
                        drawCircle(
                            color = scrimColor,
                            radius = min(size.width, size.height) / 2f,
                        )
                    } else {
                        drawRoundRect(
                            color = scrimColor,
                            topLeft = Offset.Zero,
                            size = size,
                            cornerRadius = CornerRadius(cornerPx, cornerPx),
                        )
                    }
                }
                val bAlpha = (if (curFocused) 1f else p) * (breathingFactor?.value ?: 1f)
                if (bAlpha > 0.01f) {
                    val moatColor = CardFocusGap.copy(alpha = 0.90f * bAlpha)
                    val clampedAlpha = bAlpha.coerceIn(0f, 1f)
                    if (isCircle) {
                        val baseRadius = min(size.width, size.height) / 2f
                        drawCircle(
                            color = moatColor,
                            radius = baseRadius + moatOutset,
                            style = Stroke(width = gapPx),
                        )
                        drawCircle(
                            brush = ringBrush,
                            alpha = clampedAlpha,
                            radius = baseRadius + outset,
                            style = Stroke(width = ringPx),
                        )
                    } else {
                        drawRoundRect(
                            color = CineArkGoldLight.copy(alpha = 0.28f * clampedAlpha),
                            topLeft = Offset(innerRimInset, innerRimInset),
                            size = Size(
                                (size.width - innerRimInset * 2f).coerceAtLeast(0f),
                                (size.height - innerRimInset * 2f).coerceAtLeast(0f),
                            ),
                            cornerRadius = CornerRadius(innerRimCorner, innerRimCorner),
                            style = Stroke(width = idleStrokePx),
                        )
                        drawRoundRect(
                            color = moatColor,
                            topLeft = Offset(-moatOutset, -moatOutset),
                            size = Size(size.width + moatOutset * 2f, size.height + moatOutset * 2f),
                            cornerRadius = CornerRadius(moatCorner, moatCorner),
                            style = Stroke(width = gapPx),
                        )
                        drawRoundRect(
                            brush = ringBrush,
                            alpha = clampedAlpha,
                            topLeft = Offset(-outset, -outset),
                            size = Size(size.width + outset * 2f, size.height + outset * 2f),
                            cornerRadius = CornerRadius(ringCorner, ringCorner),
                            style = Stroke(width = ringPx),
                        )
                    }
                } else {
                    if (isCircle) {
                        drawCircle(
                            brush = idleBorderBrush,
                            radius = (min(size.width, size.height) / 2f - innerRimInset).coerceAtLeast(0f),
                            style = Stroke(width = idleStrokePx),
                        )
                    } else {
                        drawRoundRect(
                            brush = idleBorderBrush,
                            topLeft = Offset(innerRimInset, innerRimInset),
                            size = Size(
                                (size.width - innerRimInset * 2f).coerceAtLeast(0f),
                                (size.height - innerRimInset * 2f).coerceAtLeast(0f),
                            ),
                            cornerRadius = CornerRadius(innerRimCorner, innerRimCorner),
                            style = Stroke(width = idleStrokePx),
                        )
                    }
                }
            }
        }
}

/**
 * 基于 Modifier.Node.onAttach / onDetach 的同步焦点节点挂载计数器：
 * 与 DisposableEffect 不同，onDetach 在 UiApplier.remove 阶段同步递减（早于 onEndApplyChanges 触发的焦点失效重算），
 * 彻底杜绝 focusProperties { enter = { ... } } 返回已卸载 FocusRequester 导致的 IllegalStateException 闪退。
 */
class FocusAttachmentCounter {
    var count: Int = 0
        internal set
    val isAttached: Boolean get() = count > 0
}

private class FocusAttachmentTrackerNode(
    var counter: FocusAttachmentCounter,
) : Modifier.Node() {
    override fun onAttach() {
        counter.count += 1
    }

    override fun onDetach() {
        counter.count = (counter.count - 1).coerceAtLeast(0)
    }

    fun updateCounter(next: FocusAttachmentCounter) {
        if (counter === next) return
        if (isAttached) {
            counter.count = (counter.count - 1).coerceAtLeast(0)
            next.count += 1
        }
        counter = next
    }
}

private class FocusAttachmentTrackerElement(
    private val counter: FocusAttachmentCounter,
) : ModifierNodeElement<FocusAttachmentTrackerNode>() {
    override fun create(): FocusAttachmentTrackerNode = FocusAttachmentTrackerNode(counter)
    override fun update(node: FocusAttachmentTrackerNode) = node.updateCounter(counter)
    override fun InspectorInfo.inspectableProperties() {
        name = "trackFocusAttachment"
    }

    override fun equals(other: Any?): Boolean =
        this === other || (other is FocusAttachmentTrackerElement && counter == other.counter)

    override fun hashCode(): Int = counter.hashCode()
}

fun Modifier.trackFocusAttachment(counter: FocusAttachmentCounter): Modifier =
    this.then(FocusAttachmentTrackerElement(counter))

/**
 * 带同步挂载计数的 [FocusRequester]：用于 `focusProperties { enter = { ... } }`
 * 在浮窗卸载当帧直接安全回焦到原控件，避免先闪到默认首焦点再跳回。
 */
@Stable
class TrackedFocusRequester(
    val requester: FocusRequester = FocusRequester(),
    val attachment: FocusAttachmentCounter = FocusAttachmentCounter(),
) {
    val isAttached: Boolean get() = attachment.isAttached

    fun requestFocusSafely(): Boolean =
        isAttached && runCatching { requester.requestFocus() }.isSuccess
}

@Composable
fun rememberTrackedFocusRequester(): TrackedFocusRequester = remember { TrackedFocusRequester() }

fun Modifier.trackedFocusRequester(target: TrackedFocusRequester?): Modifier =
    if (target == null) {
        this
    } else {
        this
            .trackFocusAttachment(target.attachment)
            .focusRequester(target.requester)
    }

/**
 * 浮窗关闭零闪烁回焦门控：
 * - 浮窗打开期间：`resolveEnter(true)` 返回 [FocusRequester.Cancel]，同时在 `SideEffect` 提交时武装代次；
 * - 浮窗关闭当帧（`isOverlayOpen` 变 `false`，但 `LaunchedEffect` 尚未执行）：
 *   1. 若登记的回焦目标已挂载（`target.isAttached`），`resolveEnter(false)` 直接返回该目标 [FocusRequester]，
 *      让 Compose 在浮窗 `detach` 触发系统补焦的当帧直接落焦原位（0 帧闪烁、无空窗）；
 *   2. 若目标尚未挂载（例如离屏需滚动或已删除），返回 [FocusRequester.Cancel] 拦住默认补焦到首项，
 *      待 `LaunchedEffect` 完成滚动/重试或兜底前调用 [disarmReturn] 放行。
 */
@Stable
class OverlayReturnFocusGate {
    private var lastCommittedOpen: Boolean = false
    private var armedEpoch: Int = 0
    private var disarmedEpoch: Int = 0
    private var returnTargetProvider: (() -> TrackedFocusRequester?)? = null

    val isAwaitingReturn: Boolean
        get() = armedEpoch > disarmedEpoch

    fun setReturnTargetProvider(provider: () -> TrackedFocusRequester?) {
        returnTargetProvider = provider
    }

    /** 在 `SideEffect` 中调用，仅在每次 `false -> true` 提交跃迁时递增武装代次。 */
    fun onCommittedOverlayState(isOverlayOpen: Boolean) {
        if (isOverlayOpen && !lastCommittedOpen) {
            armedEpoch += 1
        }
        lastCommittedOpen = isOverlayOpen
    }

    fun currentEpoch(): Int = armedEpoch

    fun disarmReturn(epoch: Int = armedEpoch) {
        if (epoch > disarmedEpoch) {
            disarmedEpoch = epoch.coerceAtMost(armedEpoch)
        }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    fun resolveEnter(isOverlayOpen: Boolean): FocusRequester {
        if (isOverlayOpen) return FocusRequester.Cancel
        if (!isAwaitingReturn) return FocusRequester.Default
        val target = returnTargetProvider?.invoke()
        return if (target != null && target.isAttached) {
            target.requester
        } else {
            FocusRequester.Cancel
        }
    }
}

@Composable
fun rememberOverlayReturnFocusGate(
    isOverlayOpen: Boolean,
    returnTarget: () -> TrackedFocusRequester?,
): OverlayReturnFocusGate {
    val gate = remember { OverlayReturnFocusGate() }
    gate.setReturnTargetProvider(returnTarget)
    SideEffect {
        gate.onCommittedOverlayState(isOverlayOpen)
    }
    return gate
}



