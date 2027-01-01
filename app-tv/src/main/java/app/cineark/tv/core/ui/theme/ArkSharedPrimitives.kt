package app.cineark.tv.core.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveShouldShowTvHints

internal val CineArkGoldBrush = Brush.horizontalGradient(
    listOf(CineArkGoldLight, CineArkPrimary),
)
internal val CineArkBeamBrush = Brush.horizontalGradient(
    listOf(CineArkGoldLight, CineArkPrimary, CineArkAccent),
)
internal val DashboardLibraryTileBrush = Brush.linearGradient(
    listOf(CineArkSurfaceWarm, CineArkSurface),
)
internal val ResumePillShape = RoundedCornerShape(percent = 50)

private val GlobalHintShape = RoundedCornerShape(percent = 50)
internal val TvHintSafeEndPadding = 48.dp
internal val TvHintSafeBottomPadding = 28.dp

/** 右下角 CineArk 遥控键位提示胶囊。 */
@Composable
fun GlobalHintText(
    modifier: Modifier = Modifier,
    text: String = "长按确定更多选项",
) {
    if (!resolveShouldShowTvHints(LocalArkUiProfile.current)) return
    Box(
        modifier = modifier
            .clip(GlobalHintShape)
            .background(CineArkGlassFill, GlobalHintShape)
            .border(1.dp, CineArkGlassBorder, GlobalHintShape)
            .padding(horizontal = 14.dp, vertical = 6.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = ArkHintGrey,
        )
    }
}
