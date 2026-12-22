package app.cineark.tv.feature.player

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.theme.ArkAccentGold
import app.cineark.tv.core.ui.theme.ArkBgDeep
import app.cineark.tv.core.ui.theme.ArkCardMetrics
import app.cineark.tv.core.ui.theme.CardIdleBg
import app.cineark.tv.core.ui.theme.CineArkAccent
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkCanvasElevated
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.CineArkScrimSolid
import app.cineark.tv.core.ui.theme.CineArkSurface
import app.cineark.tv.core.ui.theme.CineArkSurfaceElevated
import app.cineark.tv.core.ui.theme.CineArkSurfaceWarm
import app.cineark.tv.core.ui.theme.ImagePaletteExtractor
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow

// —— Dashboard 语义色板与静态绘制缓存（避免重组与每帧动画重复分配） ——
internal val DashboardBg = ArkBgDeep
private val DashboardHeroGradientTop = ArkAccentGold
internal val DashboardCardBg = CardIdleBg
internal val CineArkGoldBrush = Brush.horizontalGradient(
    listOf(CineArkGoldLight, CineArkPrimary),
)
internal val CineArkBeamBrush = Brush.horizontalGradient(
    listOf(CineArkGoldLight, CineArkPrimary, CineArkAccent),
)
internal val DashboardLibraryTileBrush = Brush.linearGradient(
    listOf(CineArkSurfaceWarm, CineArkSurface),
)
internal val ViewAllIdleBrush = Brush.linearGradient(
    listOf(CineArkSurfaceElevated, ArkBgDeep),
)
internal val TopBarDockBorderBrush = Brush.verticalGradient(
    listOf(CineArkGoldLight.copy(alpha = 0.28f), CineArkGlassBorder),
)
internal val TopBarScrimBrush = Brush.verticalGradient(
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
internal val HeroFallbackBrush = Brush.verticalGradient(
    colors = listOf(DashboardHeroGradientTop.copy(alpha = 0.5f), DashboardBg),
)
internal val HeroLeftScrimBrush = Brush.horizontalGradient(
    colorStops = arrayOf(
        0f to ArkBgDeep.copy(alpha = 0.80f),
        0.46f to ArkBgDeep.copy(alpha = 0.40f),
        1f to Color.Transparent,
    ),
)
internal val HeroBottomScrimBrush = Brush.verticalGradient(
    colorStops = arrayOf(
        0f to Color.Transparent,
        0.55f to ArkBgDeep.copy(alpha = 0.40f),
        1f to ArkBgDeep.copy(alpha = 0.95f),
    ),
)
internal val HeroMobileBottomScrimBrush = Brush.verticalGradient(
    colorStops = arrayOf(
        0.00f to Color.Transparent,
        0.50f to Color.Transparent,
        0.72f to ArkBgDeep.copy(alpha = 0.56f),
        0.88f to ArkBgDeep.copy(alpha = 0.88f),
        1.00f to ArkBgDeep,
    ),
)
internal val MobileTopBarScrimBrush = Brush.verticalGradient(
    colorStops = arrayOf(
        0.00f to ArkBgDeep.copy(alpha = 0.44f),
        0.62f to ArkBgDeep.copy(alpha = 0.14f),
        1.00f to Color.Transparent,
    ),
)
internal val ResumePillShape = RoundedCornerShape(percent = 50)
internal val TopBarDockShape = RoundedCornerShape(ArkCardMetrics.DockCornerRadius)
internal val TopBarItemShape = RoundedCornerShape(ArkCardMetrics.DockItemCornerRadius)
internal val TopBarLogoShape = RoundedCornerShape(6.dp)
internal val ResumePanelShape = RoundedCornerShape(17.dp)
internal val ResumeActionShape = RoundedCornerShape(10.dp)
internal val LibraryBadgeShape = RoundedCornerShape(6.dp)
internal val HeroThumbShape = RoundedCornerShape(ArkCardMetrics.CompactCornerRadius)
internal val HeroRatingPillShape = RoundedCornerShape(3.dp)
internal val TopBarScaleSpec = tween<Float>(durationMillis = 150, easing = FastOutSlowInEasing)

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

/** 缩略图 / 卡片封面 URL 降采样（委托至主题库统一实现）。 */
internal fun optimizeCardImageUrl(url: String?, maxWidth: Int = 640): String? =
    app.cineark.tv.core.ui.theme.optimizeCardImageUrl(url, maxWidth)

/**
 * 第二屏及以下「焦点海报流体环境光晕」背景（纯 GPU 渐变绘制，零模糊开销、零内容区重组）：
 * 根据当前聚焦卡片主色在屏幕上方平滑晕染低饱和暗色径向微光。
 */
@Composable
internal fun DashboardAmbientBackdrop(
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
