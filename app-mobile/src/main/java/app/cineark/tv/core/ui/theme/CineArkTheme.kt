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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.ui.adaptive.ArkInputMode
import app.cineark.tv.core.ui.adaptive.ArkUiProfile
import app.cineark.tv.core.ui.adaptive.ArkWindowSize
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveResponsiveArkDimens
import app.cineark.tv.core.ui.platform.LocalArkBackHandlerHost
import app.cineark.tv.core.ui.platform.LocalArkWindowChrome
import app.cineark.tv.core.ui.platform.android.AndroidArkBackHandlerHost
import app.cineark.tv.core.ui.platform.android.rememberAndroidArkUiProfile
import app.cineark.tv.core.ui.platform.android.rememberAndroidArkWindowChrome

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

// Unified Warm Obsidian Focus / Active Tokens（与 TV 端同源）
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

    object EpisodePicker {
        val SegmentTrackBg = Color(0xB80E121B)
        val GridCellCurrentBg = Color(0xE02A2210)
        val GridCellPlayedBg = Color(0xCC111622)
        val GridCellIdleBg = Color(0xD9151B28)
    }

    object MobilePlayerChrome {
        val ConsoleGlassV2Top = Color(0xFF0E1119).copy(alpha = 0.76f)
        val ConsoleGlassV2Bottom = Color(0xFF080A10).copy(alpha = 0.86f)
        val TopOrbBg = Color(0xFF262C3A).copy(alpha = 0.78f)
        val TopOrbV2Bg = Color(0x8A0C1018)
        val HudCardBg = Color(0xEB0B0E16)
        val OsdScrimStrong = Color(0xEB06080E)
        val OsdScrimMidHigh = Color(0xC806080E)
        val OsdScrimMid = Color(0xA606080E)
        val OsdScrimSoft = Color(0x7006080E)
        val TopScrimStrong = Color(0xF505070C)
        val TopScrimMid = Color(0xD605070C)
        val TopScrimSoft = Color(0x6E05070C)
        val SheetGlassTop = Color(0xFF0E121B)
        val SheetGlassBottom = Color(0xFF080A10)
        val ScrimBase = Color(0xFF05070B)
        val CapsuleGlassTop = Color(0xFF1C2130).copy(alpha = 0.88f)
        val CapsuleGlassBottom = Color(0xFF0E111A).copy(alpha = 0.93f)
        val ConsoleGlassTop = Color(0xFF1D2231).copy(alpha = 0.89f)
        val ConsoleGlassBottom = Color(0xFF0D1018).copy(alpha = 0.95f)
    }
}

/**
 * 移动端自适应字号阶梯：
 * - 紧凑手机（<600dp）：收紧 TV 遗留巨型标题（30sp→21–23sp），并抬升过小辅助标签下限至 12sp，
 *   同时按逻辑屏宽（320–430dp）做平滑缩放，彻底消除“大的大、小的小”；
 * - 中屏（600–839dp，手机横屏/小平板）与宽屏（>=840dp，大平板/桌面）平滑过渡至对应阅读尺度。
 */
fun resolveArkTypography(profile: ArkUiProfile): Typography {
    fun scaledSp(base: Float, scale: Float) = (base * scale).sp
    return when {
        profile.isCompact -> {
            val s = (profile.windowWidthDp / 390f).coerceIn(0.95f, 1.05f)
            Typography(
                displayLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = scaledSp(32f, s), lineHeight = scaledSp(38f, s)),
                displayMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = scaledSp(26f, s), lineHeight = scaledSp(32f, s)),
                displaySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = scaledSp(22f, s), lineHeight = scaledSp(28f, s)),
                headlineLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = scaledSp(22f, s), lineHeight = scaledSp(28f, s), letterSpacing = (-0.3).sp),
                headlineMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = scaledSp(20f, s), lineHeight = scaledSp(26f, s), letterSpacing = (-0.2).sp),
                headlineSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = scaledSp(18f, s), lineHeight = scaledSp(24f, s)),
                titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = scaledSp(17.5f, s), lineHeight = scaledSp(23f, s)),
                titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = scaledSp(15f, s), lineHeight = scaledSp(21f, s), letterSpacing = 0.1.sp),
                titleSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = scaledSp(13.5f, s), lineHeight = scaledSp(18f, s), letterSpacing = 0.1.sp),
                bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = scaledSp(14.5f, s), lineHeight = scaledSp(21f, s), letterSpacing = 0.15.sp),
                bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = scaledSp(13.5f, s), lineHeight = scaledSp(19f, s), letterSpacing = 0.15.sp),
                bodySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = scaledSp(12.5f, s), lineHeight = scaledSp(17f, s), letterSpacing = 0.2.sp),
                labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = scaledSp(13.5f, s), lineHeight = scaledSp(18f, s), letterSpacing = 0.1.sp),
                labelMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = scaledSp(12.5f, s), lineHeight = scaledSp(16f, s), letterSpacing = 0.25.sp),
                labelSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 15.sp, letterSpacing = 0.25.sp),
            )
        }
        profile.windowSize == ArkWindowSize.MEDIUM -> Typography(
            displayLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 38.sp, lineHeight = 46.sp),
            displayMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 32.sp, lineHeight = 38.sp),
            displaySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 26.sp, lineHeight = 32.sp),
            headlineLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 25.sp, lineHeight = 32.sp, letterSpacing = (-0.3).sp),
            headlineMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = (-0.2).sp),
            headlineSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp),
            titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 18.5.sp, lineHeight = 24.sp),
            titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 15.5.sp, lineHeight = 22.sp, letterSpacing = 0.1.sp),
            titleSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 19.sp, letterSpacing = 0.1.sp),
            bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 22.sp, letterSpacing = 0.2.sp),
            bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.2.sp),
            bodySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 12.5.sp, lineHeight = 17.sp, letterSpacing = 0.25.sp),
            labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 13.5.sp, lineHeight = 19.sp, letterSpacing = 0.1.sp),
            labelMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 12.5.sp, lineHeight = 16.sp, letterSpacing = 0.3.sp),
            labelSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 15.sp, letterSpacing = 0.3.sp),
        )
        else -> Typography(
            displayLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 46.sp, lineHeight = 54.sp),
            displayMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 36.sp, lineHeight = 44.sp),
            displaySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 30.sp, lineHeight = 36.sp),
            headlineLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 28.sp, lineHeight = 36.sp, letterSpacing = (-0.4).sp),
            headlineMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 24.sp, lineHeight = 32.sp, letterSpacing = (-0.2).sp),
            headlineSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 21.sp, lineHeight = 28.sp),
            titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 19.sp, lineHeight = 25.sp),
            titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 23.sp, letterSpacing = 0.15.sp),
            titleSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.1.sp),
            bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 15.5.sp, lineHeight = 23.sp, letterSpacing = 0.2.sp),
            bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.2.sp),
            bodySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 12.5.sp, lineHeight = 17.sp, letterSpacing = 0.25.sp),
            labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.1.sp),
            labelMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 12.5.sp, lineHeight = 16.sp, letterSpacing = 0.3.sp),
            labelSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.3.sp),
        )
    }
}

@Composable
fun CineArkTheme(
    profile: ArkUiProfile? = null,
    lastInputMode: ArkInputMode? = null,
    content: @Composable () -> Unit,
) {
    val currentDensity = LocalDensity.current
    val resolvedProfile = profile ?: rememberAndroidArkUiProfile(lastInputMode = lastInputMode)
    val dimens = remember(resolvedProfile) { resolveResponsiveArkDimens(resolvedProfile) }
    val typography = remember(resolvedProfile) { resolveArkTypography(resolvedProfile) }
    val windowChrome = rememberAndroidArkWindowChrome()
    val normalizedDensity = Density(
        density = currentDensity.density,
        fontScale = currentDensity.fontScale.coerceIn(0.85f, 1.30f),
    )
    CompositionLocalProvider(
        LocalDensity provides normalizedDensity,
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
            typography = typography,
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
