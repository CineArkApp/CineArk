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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveShouldShowTvHints
import app.cineark.tv.feature.server.ItemType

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

internal fun placeholderColor(t: ItemType): Color = when (t) {
    ItemType.MOVIE -> CineArkPalette.MediaPlaceholders.Movie
    ItemType.EPISODE -> CineArkPalette.MediaPlaceholders.Episode
    ItemType.SEASON -> CineArkPalette.MediaPlaceholders.Season
    ItemType.SERIES -> CineArkPalette.MediaPlaceholders.Series
    ItemType.MUSIC -> CineArkPalette.MediaPlaceholders.Music
    ItemType.OTHER -> CineArkPalette.MediaPlaceholders.Other
}

/** 右下角 CineArk 遥控键位提示胶囊。 */
@Composable
fun GlobalHintText(
    modifier: Modifier = Modifier.padding(24.dp),
    text: String = "长按确定更多选项",
) {
    if (!resolveShouldShowTvHints(LocalArkUiProfile.current)) return
    Box(
        modifier = modifier
            .clip(GlobalHintShape)
            .background(CineArkGlassFill, GlobalHintShape)
            .border(1.dp, CineArkBorderSubtle, GlobalHintShape)
            .padding(horizontal = 14.dp, vertical = 6.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = ArkHintGrey,
        )
    }
}
