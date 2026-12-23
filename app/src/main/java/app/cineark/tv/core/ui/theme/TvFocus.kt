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
/** 聚焦控件底（瓷白，配深字）。 */
val ArkFocusBg = CineArkOnDark
/** 亮底控件上的深字。 */
val ArkFocusText = CineArkTextOnFocus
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
/** 按钮/列表行/圆钮/Tab 胶囊聚焦：瓷白填充。 */
val FocusFillBg = CineArkOnDark
/** 亮底上的深曜石文字/图标。 */
val FocusFillText = CineArkTextOnFocus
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
        val bmp = Bitmap.createBitmap(side, side, Bitmap.Config.ALPHA_8)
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

/** 按钮反白配方底色：聚焦浅白，未聚焦给定的深灰。 */
fun focusFillBg(focused: Boolean, idle: Color): Color = if (focused) FocusFillBg else idle

/** 按钮反白配方字色：聚焦深炭黑，未聚焦白。 */
fun focusFillText(focused: Boolean, idle: Color = Color.White): Color = if (focused) FocusFillText else idle

/**
 * 统一 TV 卡片度量（配合 CineArkTheme 960×540dp 归一化画布）。
 * 留足横向间距与顶部/底部安全留白，保证 1.11x 缩放 + 暗缝白框 + 28dp 光晕不被相邻卡片遮挡或裁剪。
 */
object ArkCardMetrics {
    val PageMarginHorizontal: Dp = 58.dp
    val PortraitWidth: Dp = 138.dp
    val LandscapeWidth: Dp = 222.dp
    val HeroThumbWidth: Dp = 164.dp
    val PortraitSpacing: Dp = 26.dp
    val LandscapeSpacing: Dp = 28.dp
    val HeroThumbSpacing: Dp = 22.dp
    val RowTopPadding: Dp = 24.dp
    val RowBottomPadding: Dp = 20.dp
    val CastAvatarSize: Dp = 134.dp
    val CastSpacing: Dp = 26.dp
    val EpisodeSpacing: Dp = 28.dp
    val CardCornerRadius: Dp = 14.dp
    val CompactCornerRadius: Dp = 10.dp
    val DockCornerRadius: Dp = 16.dp
    val DockItemCornerRadius: Dp = 12.dp
    const val DefaultCardScale: Float = 1.11f
    const val WideCardScale: Float = 1.09f
    const val CircleCardScale: Float = 1.12f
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
 * TV 遥控器长按方向键平滑节流器：
 * - 单次点按（repeatCount == 0）始终 0ms 放行，绝不拖慢手动连点；
 * - 长按连发（repeatCount > 0）按 repeatIntervalMs（默认 115ms ≈ 8.7 张/秒）稳步步进，
 *   确保每张经过的卡片都能完整呈现白框、放大、光晕与左枢轴平滑滑入动画，彻底消除 50ms 硬件连发掉帧感。
 */
internal class DpadRepeatThrottler(private val repeatIntervalMs: Long = 130L) {
    private var lastAcceptedKey: Int = -1
    private var lastAcceptedTimeMs: Long = 0L

    fun shouldConsumeRepeat(keyCode: Int, isKeyDown: Boolean, repeatCount: Int, nowMs: Long): Boolean {
        if (!isKeyDown) {
            if (keyCode == lastAcceptedKey) {
                lastAcceptedKey = -1
                lastAcceptedTimeMs = 0L
            }
            return false
        }
        if (repeatCount <= 0 || keyCode != lastAcceptedKey) {
            lastAcceptedKey = keyCode
            lastAcceptedTimeMs = nowMs
            return false
        }
        return if (nowMs - lastAcceptedTimeMs < repeatIntervalMs) {
            true
        } else {
            lastAcceptedTimeMs = nowMs
            false
        }
    }
}

/** 横向卡片行挂载：仅对长按左右连发（repeatCount > 0）做 130ms 节流，单点 0ms 瞬响。 */
@Composable
fun Modifier.arkHorizontalKeyThrottle(repeatIntervalMs: Long = 130L): Modifier {
    if (LocalArkUiProfile.current.inputMode != ArkInputMode.DPAD) return this
    val throttler = remember(repeatIntervalMs) { DpadRepeatThrottler(repeatIntervalMs) }
    return this.onPreviewKeyEvent { ev ->
        val k = ev.key
        if (k != Key.DirectionLeft && k != Key.DirectionRight) return@onPreviewKeyEvent false
        val native = ev.nativeKeyEvent
        val isDown = ev.type == KeyEventType.KeyDown
        val now = native.eventTime.takeIf { it > 0L } ?: SystemClock.uptimeMillis()
        throttler.shouldConsumeRepeat(
            keyCode = native.keyCode,
            isKeyDown = isDown,
            repeatCount = native.repeatCount,
            nowMs = now,
        )
    }
}

/** 纵向页面根容器挂载：共享单一节流器按 225ms 步进长按上下连发（repeatCount > 0），单点 0ms 瞬响，确保每行枢轴弹簧完整落定。 */
@Composable
fun Modifier.arkVerticalKeyThrottle(
    repeatIntervalMs: Long = 225L,
    enabled: () -> Boolean = { true },
): Modifier {
    if (LocalArkUiProfile.current.inputMode != ArkInputMode.DPAD) return this
    val throttler = remember(repeatIntervalMs) { DpadRepeatThrottler(repeatIntervalMs) }
    val currentEnabled by rememberUpdatedState(enabled)
    return this.onPreviewKeyEvent { ev ->
        val k = ev.key
        if (k != Key.DirectionUp && k != Key.DirectionDown) return@onPreviewKeyEvent false
        val native = ev.nativeKeyEvent
        val isDown = ev.type == KeyEventType.KeyDown
        val now = native.eventTime.takeIf { it > 0L } ?: SystemClock.uptimeMillis()
        val consumed = throttler.shouldConsumeRepeat(
            keyCode = native.keyCode,
            isKeyDown = isDown,
            repeatCount = native.repeatCount,
            nowMs = now,
        )
        if (!isDown || !currentEnabled()) false else consumed
    }
}

/** TV 遥控器 OK/Enter 键长按检测动作。 */
internal enum class TvLongPressAction { NONE, CONSUME, CLICK, LONG_CLICK }

/**
 * 全局按键防误确认守卫（可单元测试）：
 * 长按触发弹出菜单并抢焦后，物理遥控器的残余连发 KeyDown 与松手 KeyUp 会直接落到新菜单首项，
 * 导致「按出来选项，松开马上就确认」。
 * 在调用 onLongClick 前调用 [suppressUntilKeyUp]，由 Activity.dispatchKeyEvent 吞掉同键的残余连发与松手事件。
 */
internal class TvLongPressKeyGuard(private val safetyTimeoutMs: Long = 10_000L) {
    private var suppressedKeyCode: Int? = null
    private var suppressedAtMs: Long = 0L

    fun suppressUntilKeyUp(keyCode: Int, nowMs: Long) {
        suppressedKeyCode = keyCode
        suppressedAtMs = nowMs
    }

    fun shouldSwallowKeyEvent(
        keyCode: Int,
        isKeyDown: Boolean,
        isKeyUp: Boolean,
        repeatCount: Int,
        nowMs: Long,
    ): Boolean {
        val target = suppressedKeyCode ?: return false
        if (nowMs - suppressedAtMs > safetyTimeoutMs) {
            clear()
            return false
        }
        if (keyCode != target) return false
        return when {
            isKeyDown && repeatCount > 0 -> true
            isKeyUp -> {
                clear()
                true
            }
            isKeyDown && repeatCount == 0 -> {
                clear()
                false
            }
            else -> false
        }
    }

    fun clear() {
        suppressedKeyCode = null
        suppressedAtMs = 0L
    }
}

internal object GlobalTvLongPressKeyGuard {
    val guard = TvLongPressKeyGuard()
}

/**
 * 纯逻辑 TV OK 长按状态机（可单元测试）：
 * - 短按（KeyDown → KeyUp 且未超时）→ CLICK；
 * - 长按（定时器触发或硬件 isLongPress 标志置位）→ LONG_CLICK，并在随后的 KeyUp 中返回 CONSUME 吞掉误触发短按；
 * - 失焦/销毁时调用 onCancel() 防止延迟回调误弹菜单。
 */
internal class TvOkLongPressController(private val longPressTimeoutMs: Long = 480L) {
    private var active = false
    private var longPressTriggered = false
    private var downAtMs = 0L

    fun onKeyDown(repeatCount: Int, isLongPressFlag: Boolean, nowMs: Long): TvLongPressAction {
        if (repeatCount == 0) {
            active = true
            longPressTriggered = false
            downAtMs = nowMs
            return if (isLongPressFlag) {
                longPressTriggered = true
                TvLongPressAction.LONG_CLICK
            } else {
                TvLongPressAction.CONSUME
            }
        }
        if (!active) return TvLongPressAction.CONSUME
        if (!longPressTriggered && (isLongPressFlag || (nowMs - downAtMs) >= longPressTimeoutMs)) {
            longPressTriggered = true
            return TvLongPressAction.LONG_CLICK
        }
        return TvLongPressAction.CONSUME
    }

    fun onTimerElapsed(): Boolean {
        if (!active || longPressTriggered) return false
        longPressTriggered = true
        return true
    }

    fun onKeyUp(): TvLongPressAction {
        if (!active) return TvLongPressAction.NONE
        val wasLong = longPressTriggered
        active = false
        longPressTriggered = false
        return if (wasLong) TvLongPressAction.CONSUME else TvLongPressAction.CLICK
    }

    fun onCancel() {
        active = false
        longPressTriggered = false
        downAtMs = 0L
    }
}

/**
 * 兼容 TV 遥控器物理 OK/Enter 长按与 Menu 键的点击修饰符。
 * 解决 Compose 1.7.5 combinedClickable 仅对触屏长按生效、TV 遥控器长按无响应的问题。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.tvClickable(
    enabled: Boolean = true,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    longPressTimeoutMs: Long = 480L,
    onLongClickLabel: String? = null,
): Modifier {
    if (onLongClick == null) {
        return this.clickable(
            enabled = enabled,
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = onClick,
        )
    }
    val scope = rememberCoroutineScope()
    val currentOnClick by rememberUpdatedState(onClick)
    val currentOnLongClick by rememberUpdatedState(onLongClick)
    val controller = remember(longPressTimeoutMs) { TvOkLongPressController(longPressTimeoutMs) }
    var timerJob by remember { mutableStateOf<Job?>(null) }
    var activeNativeKeyCode by remember { mutableStateOf<Int?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            timerJob?.cancel()
            timerJob = null
            activeNativeKeyCode = null
            controller.onCancel()
        }
    }

    return this
        .onFocusChanged { fs ->
            if (!fs.isFocused && !fs.hasFocus) {
                timerJob?.cancel()
                timerJob = null
                activeNativeKeyCode = null
                controller.onCancel()
            }
        }
        .onPreviewKeyEvent { ev ->
            if (!enabled) return@onPreviewKeyEvent false
            if (ev.type == KeyEventType.KeyDown && ev.key == Key.Menu && ev.nativeKeyEvent.repeatCount == 0) {
                timerJob?.cancel()
                timerJob = null
                activeNativeKeyCode = null
                controller.onCancel()
                currentOnLongClick()
                return@onPreviewKeyEvent true
            }
            val isOkKey = ev.key == Key.DirectionCenter || ev.key == Key.Enter || ev.key == Key.NumPadEnter
            if (!isOkKey) return@onPreviewKeyEvent false
            when (ev.type) {
                KeyEventType.KeyDown -> {
                    val nativeKeyCode = ev.nativeKeyEvent.keyCode
                    if (ev.nativeKeyEvent.repeatCount == 0) {
                        activeNativeKeyCode = nativeKeyCode
                    }
                    val now = ev.nativeKeyEvent.eventTime.takeIf { it > 0L } ?: SystemClock.uptimeMillis()
                    when (controller.onKeyDown(ev.nativeKeyEvent.repeatCount, ev.nativeKeyEvent.isLongPress, now)) {
                        TvLongPressAction.LONG_CLICK -> {
                            timerJob?.cancel()
                            timerJob = null
                            GlobalTvLongPressKeyGuard.guard.suppressUntilKeyUp(
                                activeNativeKeyCode ?: nativeKeyCode,
                                SystemClock.uptimeMillis(),
                            )
                            activeNativeKeyCode = null
                            currentOnLongClick()
                            true
                        }
                        TvLongPressAction.CONSUME -> {
                            if (ev.nativeKeyEvent.repeatCount == 0) {
                                timerJob?.cancel()
                                timerJob = scope.launch {
                                    delay(longPressTimeoutMs)
                                    if (controller.onTimerElapsed()) {
                                        GlobalTvLongPressKeyGuard.guard.suppressUntilKeyUp(
                                            activeNativeKeyCode ?: android.view.KeyEvent.KEYCODE_DPAD_CENTER,
                                            SystemClock.uptimeMillis(),
                                        )
                                        activeNativeKeyCode = null
                                        currentOnLongClick()
                                    }
                                }
                            }
                            true
                        }
                        else -> false
                    }
                }
                KeyEventType.KeyUp -> {
                    timerJob?.cancel()
                    timerJob = null
                    activeNativeKeyCode = null
                    when (controller.onKeyUp()) {
                        TvLongPressAction.CLICK -> {
                            currentOnClick()
                            true
                        }
                        TvLongPressAction.CONSUME -> true
                        else -> false
                    }
                }
                else -> false
            }
        }
        .combinedClickable(
            enabled = enabled,
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = onClick,
            onLongClick = onLongClick,
            onLongClickLabel = onLongClickLabel,
        )
}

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

private val TvFocusButtonShape = RoundedCornerShape(10.dp)
private val TvFocusActionPillShape = RoundedCornerShape(8.dp)
private val TvFocusCardShape = RoundedCornerShape(12.dp)
private val TvFocusControlScaleSpec = spring<Float>(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = 700f,
)

/** 电视端高对比度主/次按钮：遥控器聚焦时切亮青底 + 白粗框 + 轻微放大。 */
@Composable
fun TvButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    secondary: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.03f else 1f,
        animationSpec = TvFocusControlScaleSpec,
        label = "tvBtnScale",
    )
    val bg = when {
        !enabled -> CineArkSurfaceDisabled
        focused -> TvFocusAccent
        secondary -> TvPillBg
        else -> TvSelectedBg
    }
    val fg = when {
        !enabled -> CineArkTextDim
        focused -> TvFocusTextOnAccent
        secondary -> ArkTextPrimary
        else -> TvFocusTextOnAccent
    }
    val border = when {
        focused -> BorderStroke(3.dp, TvFocusRing)
        secondary -> BorderStroke(1.dp, TvCardBorder)
        else -> null
    }
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = TvFocusButtonShape,
        border = border,
        colors = ButtonDefaults.buttonColors(
            containerColor = bg,
            contentColor = fg,
            disabledContainerColor = CineArkSurfaceDisabled,
            disabledContentColor = CineArkTextDim,
        ),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        modifier = modifier
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .onFocusChanged { focused = it.isFocused },
    ) {
        Text(text, fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium)
    }
}

/** 电视端高对比度可点击文字标签（设置 / 返回 / 搜索 / 电视 / 播放）。 */
@Composable
fun TvActionPill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.06f else 1f,
        animationSpec = TvFocusControlScaleSpec,
        label = "tvPillScale",
    )
    val bg = when {
        focused -> TvFocusAccent
        selected -> TvSelectedBg
        else -> TvPillBg
    }
    val fg = if (focused || selected) TvFocusTextOnAccent else ArkTextPrimary
    val borderColor = when {
        focused -> TvFocusRing
        selected -> TvFocusAccent
        else -> TvCardBorder
    }
    Box(
        modifier = modifier
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(TvFocusActionPillShape)
            .background(bg)
            .border(if (focused) 3.dp else 1.dp, borderColor, TvFocusActionPillShape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = if (selected) "✓ $text" else text,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = if (focused || selected) FontWeight.Bold else FontWeight.Medium,
            color = fg,
        )
    }
}

/** 电视端高对比度列表卡片：聚焦时亮青粗框 + 蓝灰提亮 + 轻微放大。 */
@Composable
fun TvCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.02f else 1f,
        animationSpec = TvFocusControlScaleSpec,
        label = "tvCardScale",
    )
    Card(
        onClick = onClick,
        shape = TvFocusCardShape,
        colors = CardDefaults.cardColors(
            containerColor = if (focused) TvCardFocusedBg else TvCardBg,
            contentColor = ArkTextPrimary,
        ),
        border = BorderStroke(if (focused) 3.dp else 1.dp, if (focused) TvFocusAccent else TvCardBorder),
        modifier = modifier
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .onFocusChanged { focused = it.isFocused || it.hasFocus },
        content = content,
    )
}

/** TV 两段式输入框焦点状态机：四阶段零空窗交接，避免 FocusTarget 提前摘除导致跳焦。 */
enum class TvDeferredInputPhase {
    BROWSING,
    ENTERING_EDIT,
    EDITING,
    EXITING_EDIT,
}

fun tvDeferredContainerCanFocus(phase: TvDeferredInputPhase): Boolean =
    phase != TvDeferredInputPhase.EDITING

fun tvDeferredContainerUsesLeftRail(phase: TvDeferredInputPhase): Boolean =
    phase == TvDeferredInputPhase.BROWSING

/**
 * 统一电视端两段式延迟输入框：
 * - 浏览态不唤起输入法，按确定键/点击进入编辑态；
 * - 四阶段零空窗焦点交接（BROWSING → ENTERING_EDIT → EDITING → EXITING_EDIT）；
 * - 支持内嵌/外置标签、前置图标、左侧栏焦点逃逸、测试标签及全套 KeyboardActions 回调。
 */
@Composable
fun TvDeferredTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    labelInside: Boolean = true,
    placeholder: String? = null,
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    textColor: Color = ArkTextPrimary,
    placeholderColor: Color = ArkHintGrey,
    labelDefaultColor: Color = ArkTextSecondary,
    hintColor: Color = TvFocusAccent,
    cursorColor: Color = TvFocusAccent,
    containerBgDefault: Color = TvCardBg,
    containerBgFocused: Color = TvCardFocusedBg,
    borderDefault: Color = TvCardBorder,
    borderFocused: Color = TvFocusAccent,
    borderEditing: Color = borderFocused,
    borderWidthDefault: Dp = 1.dp,
    borderWidthFocused: Dp = 2.dp,
    cornerRadius: Dp = 10.dp,
    height: Dp? = null,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
    horizontalSpacing: Dp = 10.dp,
    leadingContent: (@Composable () -> Unit)? = null,
    leftFocusTarget: FocusRequester? = null,
    containerFocusRequester: FocusRequester? = null,
    fieldTestTag: String? = null,
    onFocusChanged: ((Boolean) -> Unit)? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    val containerFocus = containerFocusRequester ?: remember { FocusRequester() }
    val inputFocus = remember { FocusRequester() }
    var containerFocused by remember { mutableStateOf(false) }
    var phase by remember { mutableStateOf(TvDeferredInputPhase.BROWSING) }
    var swallowConfirmKeyUp by remember { mutableStateOf(false) }
    var pendingExitMoveDir by remember { mutableStateOf<FocusDirection?>(null) }
    var textFieldValue by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    if (textFieldValue.text != value) {
        textFieldValue = TextFieldValue(value, TextRange(value.length))
    }
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val view = LocalView.current

    fun showSoftKeyboard() {
        keyboardController?.show()
        val imm = view.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
    }

    fun requestEnterEdit() {
        if (phase == TvDeferredInputPhase.BROWSING) {
            textFieldValue = TextFieldValue(value, TextRange(value.length))
            phase = TvDeferredInputPhase.ENTERING_EDIT
        }
    }

    fun requestExitEdit(moveDir: FocusDirection? = null) {
        if (phase == TvDeferredInputPhase.ENTERING_EDIT || phase == TvDeferredInputPhase.EDITING) {
            pendingExitMoveDir = moveDir
            keyboardController?.hide()
            phase = TvDeferredInputPhase.EXITING_EDIT
        }
    }

    ArkBackHandler(enabled = phase != TvDeferredInputPhase.BROWSING) { requestExitEdit() }

    LaunchedEffect(phase == TvDeferredInputPhase.ENTERING_EDIT) {
        if (phase != TvDeferredInputPhase.ENTERING_EDIT) return@LaunchedEffect
        withFrameNanos { }
        runCatching { inputFocus.requestFocus() }
        delay(80)
        if (phase == TvDeferredInputPhase.ENTERING_EDIT) {
            runCatching { inputFocus.requestFocus() }
            delay(120)
        }
        if (phase == TvDeferredInputPhase.ENTERING_EDIT) {
            phase = TvDeferredInputPhase.BROWSING
        }
    }

    LaunchedEffect(phase == TvDeferredInputPhase.EDITING) {
        if (phase != TvDeferredInputPhase.EDITING) return@LaunchedEffect
        withFrameNanos { }
        showSoftKeyboard()
        delay(60)
        if (phase == TvDeferredInputPhase.EDITING) {
            showSoftKeyboard()
        }
    }

    LaunchedEffect(phase == TvDeferredInputPhase.EXITING_EDIT) {
        if (phase != TvDeferredInputPhase.EXITING_EDIT) return@LaunchedEffect
        keyboardController?.hide()
        withFrameNanos { }
        runCatching { containerFocus.requestFocus() }
        val dir = pendingExitMoveDir
        pendingExitMoveDir = null
        phase = TvDeferredInputPhase.BROWSING
        if (dir != null) {
            withFrameNanos { }
            runCatching { focusManager.moveFocus(dir) }
        }
    }

    val editingLike = phase != TvDeferredInputPhase.BROWSING
    val highlighted = editingLike || containerFocused
    val shape = RoundedCornerShape(cornerRadius)
    val borderColor = when {
        editingLike -> borderEditing
        containerFocused -> borderFocused
        else -> borderDefault
    }
    val hasExternalLabel = !labelInside && !label.isNullOrBlank()
    val containerModifier = (if (hasExternalLabel) Modifier.fillMaxWidth() else modifier)
        .then(if (height != null) Modifier.height(height) else Modifier)
        .clip(shape)
        .background(if (highlighted) containerBgFocused else containerBgDefault)
        .border(
            width = if (highlighted) borderWidthFocused else borderWidthDefault,
            color = borderColor,
            shape = shape,
        )
        .focusRequester(containerFocus)
        .focusProperties {
            canFocus = tvDeferredContainerCanFocus(phase)
            if (leftFocusTarget != null && tvDeferredContainerUsesLeftRail(phase)) {
                left = leftFocusTarget
            }
        }
        .onFocusChanged { st ->
            containerFocused = st.isFocused
            onFocusChanged?.invoke(st.isFocused)
        }
        .onPreviewKeyEvent { ev ->
            val isConfirm = ev.key == Key.DirectionCenter ||
                ev.key == Key.Enter ||
                ev.key == Key.NumPadEnter
            if (isConfirm && ev.type == KeyEventType.KeyUp && swallowConfirmKeyUp) {
                swallowConfirmKeyUp = false
                return@onPreviewKeyEvent true
            }
            if (phase == TvDeferredInputPhase.BROWSING && ev.type == KeyEventType.KeyDown && isConfirm) {
                swallowConfirmKeyUp = true
                requestEnterEdit()
                true
            } else false
        }
        .onKeyEvent { ev ->
            phase == TvDeferredInputPhase.EDITING &&
                (ev.key == Key.DirectionLeft || ev.key == Key.DirectionRight)
        }
        .pointerInput(Unit) {
            detectTapGestures {
                if (phase == TvDeferredInputPhase.BROWSING) requestEnterEdit()
            }
        }
        .focusable()
        .padding(contentPadding)
        .then(if (fieldTestTag != null) Modifier.testTag(fieldTestTag) else Modifier)

    @Composable
    fun InputRowContent() {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(horizontalSpacing),
        ) {
            leadingContent?.invoke()
            if (phase == TvDeferredInputPhase.BROWSING) {
                Text(
                    text = value.ifEmpty { placeholder.orEmpty() },
                    style = textStyle,
                    color = if (value.isEmpty()) placeholderColor else textColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (containerFocused) {
                    Text(
                        text = "确定输入",
                        style = MaterialTheme.typography.labelSmall,
                        color = hintColor,
                    )
                }
            } else {
                BasicTextField(
                    value = textFieldValue,
                    onValueChange = { next ->
                        textFieldValue = next
                        if (next.text != value) onValueChange(next.text)
                    },
                    singleLine = true,
                    cursorBrush = SolidColor(cursorColor),
                    textStyle = textStyle.copy(color = textColor),
                    keyboardOptions = keyboardOptions,
                    keyboardActions = KeyboardActions(
                        onDone = {
                            keyboardActions.onDone?.invoke(this)
                            requestExitEdit()
                        },
                        onGo = {
                            keyboardActions.onGo?.invoke(this)
                            requestExitEdit()
                        },
                        onNext = {
                            keyboardActions.onNext?.invoke(this)
                            requestExitEdit(moveDir = FocusDirection.Down)
                        },
                        onSearch = {
                            keyboardActions.onSearch?.invoke(this)
                            requestExitEdit()
                        },
                        onSend = {
                            keyboardActions.onSend?.invoke(this)
                            requestExitEdit()
                        },
                        onPrevious = {
                            keyboardActions.onPrevious?.invoke(this)
                            requestExitEdit(moveDir = FocusDirection.Up)
                        },
                    ),
                    decorationBox = { inner ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (textFieldValue.text.isEmpty() && !placeholder.isNullOrEmpty()) {
                                Text(
                                    text = placeholder,
                                    style = textStyle,
                                    color = placeholderColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            inner()
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(inputFocus)
                        .onFocusChanged { st ->
                            if (st.isFocused) {
                                if (phase == TvDeferredInputPhase.ENTERING_EDIT) {
                                    phase = TvDeferredInputPhase.EDITING
                                }
                            } else if (phase == TvDeferredInputPhase.EDITING) {
                                phase = TvDeferredInputPhase.BROWSING
                                keyboardController?.hide()
                            }
                        }
                        .onPreviewKeyEvent { ev ->
                            when {
                                ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionCenter -> {
                                    showSoftKeyboard()
                                    true
                                }
                                ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionUp -> {
                                    requestExitEdit(moveDir = FocusDirection.Up)
                                    true
                                }
                                ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionDown -> {
                                    requestExitEdit(moveDir = FocusDirection.Down)
                                    true
                                }
                                ev.type == KeyEventType.KeyDown && ev.key == Key.Escape -> {
                                    requestExitEdit()
                                    true
                                }
                                else -> false
                            }
                        },
                )
            }
        }
    }

    if (hasExternalLabel) {
        Column(
            modifier = modifier,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = label.orEmpty(),
                style = MaterialTheme.typography.labelSmall,
                color = if (highlighted) borderFocused else labelDefaultColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Box(
                modifier = containerModifier,
                contentAlignment = Alignment.CenterStart,
            ) {
                InputRowContent()
            }
        }
    } else if (!label.isNullOrBlank()) {
        Column(
            modifier = containerModifier,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (highlighted) borderFocused else labelDefaultColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            InputRowContent()
        }
    } else {
        Box(
            modifier = containerModifier,
            contentAlignment = Alignment.CenterStart,
        ) {
            InputRowContent()
        }
    }
}

/** 电视端两段式高对比度单行输入框：浏览态不弹输入法，按确认键/点击后进入编辑态并唤起输入法。 */
@Composable
fun TvTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String? = null,
    placeholder: String? = null,
    modifier: Modifier = Modifier,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    ArkTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        label = label,
        labelInside = true,
        placeholder = placeholder,
        textStyle = MaterialTheme.typography.bodyLarge,
        textColor = ArkTextPrimary,
        placeholderColor = ArkHintGrey,
        labelDefaultColor = ArkTextSecondary,
        hintColor = TvFocusAccent,
        cursorColor = TvFocusAccent,
        containerBgDefault = TvCardBg,
        containerBgFocused = TvCardFocusedBg,
        borderDefault = TvCardBorder,
        borderFocused = TvFocusAccent,
        borderWidthDefault = 1.dp,
        borderWidthFocused = 3.dp,
        cornerRadius = 10.dp,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
    )
}
