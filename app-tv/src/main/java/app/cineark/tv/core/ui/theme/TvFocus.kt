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


