package app.cineark.tv.core.ui.adaptive

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassFillStrong
import app.cineark.tv.core.ui.theme.CineArkOnDark

/** 非 TV 紧凑手机在全 App 隐藏状态栏且延展至挖孔区时的顶部安全避让高度。 */
@Composable
fun rememberCompactTopSafePadding(extra: Dp = 10.dp): Dp {
    val cutoutTop = WindowInsets.displayCutout.asPaddingValues().calculateTopPadding()
    return maxOf(cutoutTop, 26.dp) + extra
}

/** 仅对左右两侧应用挖孔区安全避让，避免与顶部 `rememberCompactTopSafePadding` 叠加。 */
@Composable
fun Modifier.horizontalDisplayCutoutPadding(): Modifier =
    windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))

/**
 * 触屏与桌面端通用的 40dp 圆形磨砂返回按钮。
 */
@Composable
fun ArkCompactBackButton(
    onClick: () -> Unit,
    contentDescription: String = "返回",
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(CineArkGlassFillStrong, CircleShape)
            .border(1.dp, CineArkGlassBorder, CircleShape)
            .arkInteractive(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = contentDescription,
            tint = CineArkOnDark,
            modifier = Modifier.size(20.dp),
        )
    }
}
