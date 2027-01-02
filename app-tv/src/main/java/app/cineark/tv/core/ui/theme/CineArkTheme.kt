package app.cineark.tv.core.ui.theme

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.ui.adaptive.ArkInputMode
import app.cineark.tv.core.ui.adaptive.ArkUiProfile
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveArkDimens
import app.cineark.tv.core.ui.platform.LocalArkBackHandlerHost
import app.cineark.tv.core.ui.platform.LocalArkWindowChrome
import app.cineark.tv.core.ui.platform.android.AndroidArkBackHandlerHost
import app.cineark.tv.core.ui.platform.android.rememberAndroidArkWindowChrome
import kotlin.math.roundToInt

// —— CineArk 影院琥珀金核心色板（唯一真实来源）——
// Brand / Amber-Gold Spectrum
val CineArkPrimary = Color(0xFFF5A623)
val CineArkGoldLight = Color(0xFFFFD166)
val CineArkGoldDeep = Color(0xFFC97E12)
val CineArkAccent = Color(0xFFFF6B4A)

// Obsidian Canvas & Surfaces
val CineArkBg = Color(0xFF0B0D12)
val CineArkCanvasElevated = Color(0xFF10131B)
val CineArkSurface = Color(0xFF151821)
val CineArkSurfaceElevated = Color(0xFF1D202A)
val CineArkSurfaceWarm = Color(0xFF24201C)
val CineArkControlIdle = Color(0xFF1D212D)
val CineArkControlHover = Color(0xFF272C3A)
val CineArkSurfaceDisabled = Color(0xFF20242E)

// Text & Icon Hierarchy
val CineArkOnDark = Color(0xFFF4F6FA)
val CineArkTextBody = Color(0xFFD6DCE6)
val CineArkTextMuted = Color(0xFF9AA3B2)
val CineArkTextSubtle = Color(0xFF7B8394)
val CineArkTextDim = Color(0xFF5A6275)
val CineArkTextOnFocus = Color(0xFF0B0D12)
val CineArkTextOnFocusMuted = Color(0xFF424857)

// Unified Warm Obsidian Focus Tokens (暗色提亮 + 琥珀金边)
val CineArkFocusSurface = Color(0xFF2D271F)
val CineArkFocusSurfaceEnd = Color(0xFF201E24)
val CineArkFocusSurfaceStrong = Color(0xFF352E23)
val CineArkFocusBorder = CineArkGoldLight
val CineArkFocusText = CineArkOnDark
val CineArkFocusSubText = CineArkTextBody
val CineArkTextOnAccent = CineArkTextOnFocus

// Borders & Frosted Glass
val CineArkBorderSubtle = Color(0xFF2B303E)
val CineArkBorderStrong = Color(0xFF3E4558)
val CineArkBorderGold = CineArkPrimary.copy(alpha = 0.55f)
val CineArkGlassFill = Color(0xFF12151E).copy(alpha = 0.76f)
val CineArkGlassFillStrong = Color(0xFF141822).copy(alpha = 0.94f)
val CineArkGlassFillWarm = Color(0xFF241D14).copy(alpha = 0.88f)
val CineArkGlassHighlight = CineArkOnDark.copy(alpha = 0.09f)
val CineArkGlassHighlightStrong = CineArkOnDark.copy(alpha = 0.16f)
val CineArkGlassBorder = CineArkOnDark.copy(alpha = 0.09f)
val CineArkGlassBorderStrong = CineArkOnDark.copy(alpha = 0.18f)

// Scrims & Vignettes
val CineArkScrimSolid = Color(0xFF07080C)
val CineArkScrimLight = CineArkBg.copy(alpha = 0.42f)
val CineArkScrimMedium = CineArkBg.copy(alpha = 0.68f)
val CineArkScrimHeavy = CineArkBg.copy(alpha = 0.92f)

// Semantic Status
val CineArkSuccess = Color(0xFF34D399)
val CineArkSuccessSoft = Color(0xFF86EFAC)
val CineArkWarning = Color(0xFFFBBF24)
val CineArkWarningSoft = Color(0xFFFDE68A)
val CineArkError = Color(0xFFF87171)
val CineArkErrorSoft = Color(0xFFFCA5A5)
val CineArkInfo = Color(0xFF60A5FA)
val CineArkInfoSoft = Color(0xFF93C5FD)

/**
 * 领域专用语义色板（非 Composable 常量，供 JVM 单测与主题一致复用）。
 */
object CineArkPalette {
    object Ratings {
        val DoubanBg = Color(0xFF00B51D)
        val DoubanFg = CineArkOnDark
        val ImdbBg = Color(0xFFF5C518)
        val ImdbFg = CineArkBg
        val TmdbBg = Color(0xFF01B4E4)
        val TmdbFg = CineArkOnDark
        val RottenTomatoesBg = Color(0xFFFA320A)
        val RottenTomatoesFg = CineArkOnDark
        val BangumiBg = Color(0xFFF09199)
        val BangumiFg = CineArkBg
        val CriticBg = Color(0xFFE11D48)
        val CriticFg = CineArkOnDark
        val ServerBg = Color(0xFF3E4556)
        val ServerFg = CineArkOnDark
    }

    object SettingsCategories {
        val DisplayVisual = CineArkPrimary
        val PlaybackDecode = CineArkAccent
        val ControlsSkip = CineArkSuccess
        val Danmaku = Color(0xFFF472B6)
        val LibraryServices = CineArkGoldLight
        val DataAbout = CineArkInfo
    }

    object MediaPlaceholders {
        val Movie = Color(0xFF5A4634)
        val Series = Color(0xFF365558)
        val Episode = Color(0xFF3D4B66)
        val Season = Color(0xFF6B5232)
        val Music = Color(0xFF633B4D)
        val Other = Color(0xFF393E4D)
    }

    object SubtitleSwatches {
        val Yellow = Color(0xFFFFD54F)
        val LightGray = Color(0xFFCBD2DE)
        val White = CineArkOnDark
    }

    object PreviewStage {
        val BackdropTop = Color(0xFF1A2538)
        val BackdropMid = Color(0xFF0E1422)
        val BackdropBottom = Color(0xFF090C14)
        val PosterTop = Color(0xFF28355E)
        val PosterMid = Color(0xFF17223B)
        val PosterBottom = Color(0xFF0E1320)
        val TimelineTop = Color(0xFF102422)
        val TimelineMid = Color(0xFF0C1418)
        val DanmakuTop = Color(0xFF1F1629)
        val DanmakuMid = Color(0xFF111320)
        val DanmakuBlue = Color(0xFF93C5FD)
        val DanmakuGold = Color(0xFFFDE68A)
        val DanmakuPink = Color(0xFFF9A8D4)
        val AmbientSecondary = Color(0xFF38BDF8)
    }

    object Ambient {
        val DefaultGlow = Color(0xFFD99B3C)
        val PersonDefault = Color(0xFF4A3528)
    }

    object SidePanelFocus {
        val GradientStart = CineArkFocusSurface.copy(alpha = 0.98f)
        val GradientEnd = CineArkFocusSurfaceEnd.copy(alpha = 0.96f)
        val SubtitleText = CineArkFocusSubText
    }
}

private val CineArkTypography = Typography(
    displayLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 54.sp, lineHeight = 62.sp),
    displayMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 42.sp, lineHeight = 50.sp),
    displaySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 34.sp, lineHeight = 42.sp),
    headlineLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 30.sp, lineHeight = 38.sp, letterSpacing = (-0.4).sp),
    headlineMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 26.sp, lineHeight = 34.sp, letterSpacing = (-0.2).sp),
    headlineSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 30.sp),
    titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 24.sp, letterSpacing = 0.15.sp),
    titleSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.1.sp),
    bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp, letterSpacing = 0.25.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.2.sp),
    bodySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.3.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.1.sp),
    labelMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.4.sp),
    labelSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 16.sp, letterSpacing = 0.4.sp),
)

/**
 * 将横屏 Android TV 逻辑视口归一化到 960×540dp（适配 1080p 与 4K 电视/盒子）。
 * 竖屏或窄屏窗口保持系统默认密度。
 */
internal fun computeTvNormalizedDensity(
    widthPx: Int,
    heightPx: Int,
    fallbackDensity: Float,
): Float {
    if (widthPx <= 0 || heightPx <= 0 || widthPx <= heightPx || widthPx < 640) {
        return fallbackDensity
    }
    val byWidth = widthPx / 960f
    val byHeight = heightPx / 540f
    return minOf(byWidth, byHeight)
}

internal data class TvViewport(val density: Density, val profile: ArkUiProfile)

// 先按窗口的实际像素求缩放，再用同一个缩放换算宽高。禁止把系统 dp 当作 TV dp。
internal fun resolveTvViewport(
    widthPx: Int,
    heightPx: Int,
    systemDensity: Density,
    profile: ArkUiProfile = ArkUiProfile(),
): TvViewport {
    val scale = computeTvNormalizedDensity(widthPx, heightPx, systemDensity.density)
    val density = Density(scale, systemDensity.fontScale.coerceIn(0.90f, 1.15f))
    return TvViewport(
        density,
        profile.copy(
            windowWidthDp = (widthPx.coerceAtLeast(0) / scale).roundToInt(),
            windowHeightDp = (heightPx.coerceAtLeast(0) / scale).roundToInt(),
            isLandscape = widthPx >= heightPx,
        ),
    )
}

@Composable
fun CineArkTheme(
    profile: ArkUiProfile? = null,
    @Suppress("UNUSED_PARAMETER") lastInputMode: ArkInputMode? = null,
    content: @Composable () -> Unit,
) {
    val systemDensity = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val widthPx = constraints.maxWidth
        val heightPx = constraints.maxHeight
        val viewport = remember(widthPx, heightPx, systemDensity, profile) {
            resolveTvViewport(
                widthPx, heightPx, systemDensity,
                profile ?: ArkUiProfile(), // TV 始终保留遥控器焦点和滚动行为。
            )
        }
        TvThemeContent(viewport, content)
    }
}

@Composable
private fun TvThemeContent(viewport: TvViewport, content: @Composable () -> Unit) {
    val resolvedProfile = viewport.profile
    val dimens = remember(resolvedProfile) { resolveArkDimens(resolvedProfile) }
    val windowChrome = rememberAndroidArkWindowChrome()
    CompositionLocalProvider(
        LocalDensity provides viewport.density,
        LocalArkUiProfile provides resolvedProfile,
        LocalArkDimens provides dimens,
        LocalArkBackHandlerHost provides AndroidArkBackHandlerHost,
        LocalArkWindowChrome provides windowChrome,
    ) {
        MaterialTheme(
            colorScheme = darkColorScheme(
                primary = CineArkPrimary,
                onPrimary = CineArkBg,
                secondary = CineArkAccent,
                onSecondary = CineArkBg,
                background = CineArkBg,
                surface = CineArkSurface,
                surfaceVariant = CineArkSurfaceElevated,
                outline = CineArkBorderSubtle,
                error = CineArkError,
                onError = CineArkBg,
                onBackground = CineArkOnDark,
                onSurface = CineArkOnDark,
                onSurfaceVariant = CineArkTextMuted,
            ),
            typography = CineArkTypography,
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = CineArkBg,
                contentColor = CineArkOnDark,
                content = content,
            )
        }
    }
}
