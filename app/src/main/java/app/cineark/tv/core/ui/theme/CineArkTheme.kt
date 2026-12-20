package app.cineark.tv.core.ui.theme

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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp

val CineArkPrimary = Color(0xFFF5A623)
val CineArkAccent = Color(0xFFFF6B4A)
val CineArkBg = Color(0xFF0B0D12)
val CineArkSurface = Color(0xFF151821)
val CineArkOnDark = Color(0xFFF4F6FA)
val CineArkTextMuted = Color(0xFF9AA3B2)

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
    return minOf(byWidth, byHeight).coerceIn(1.0f, 6.0f)
}

@Composable
fun CineArkTheme(content: @Composable () -> Unit) {
    val currentDensity = LocalDensity.current
    val config = LocalConfiguration.current
    val dm = LocalContext.current.resources.displayMetrics
    val tvDensity = remember(
        dm.widthPixels,
        dm.heightPixels,
        currentDensity.density,
        config.screenWidthDp,
        config.screenHeightDp,
    ) {
        computeTvNormalizedDensity(dm.widthPixels, dm.heightPixels, currentDensity.density)
    }
    val normalizedDensity = Density(
        density = tvDensity,
        fontScale = currentDensity.fontScale.coerceIn(0.90f, 1.15f),
    )
    CompositionLocalProvider(LocalDensity provides normalizedDensity) {
        MaterialTheme(
            colorScheme = darkColorScheme(
                primary = CineArkPrimary,
                onPrimary = CineArkBg,
                secondary = CineArkAccent,
                onSecondary = CineArkBg,
                background = CineArkBg,
                surface = CineArkSurface,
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
