package app.cineark.tv.feature.player

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import app.cineark.tv.core.ui.theme.ArkAccentGold
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkScrimSolid

internal val PlayerPillShape = RoundedCornerShape(50)
internal val PlayerBadgeShape5 = RoundedCornerShape(5.dp)
internal val PlayerTrackShape2 = RoundedCornerShape(2.dp)
internal val PlayerPauseScrimBrush = Brush.verticalGradient(
    colors = listOf(Color.Transparent, CineArkScrimSolid.copy(alpha = 0.80f)),
)
internal val PlayerOsdScrimBrush = Brush.verticalGradient(
    colors = listOf(Color.Transparent, CineArkScrimSolid.copy(alpha = 0.80f), CineArkScrimSolid.copy(alpha = 0.96f)),
)
internal val PlayerFocusScaleSpec = tween<Float>(durationMillis = 130, easing = FastOutSlowInEasing)

internal val OsdTextPrimary = ArkTextPrimary
internal val OsdTextSecondary = ArkTextSecondary
internal val OsdCircleFocus = ArkFocusBg
internal val OsdCircleIconOnFocus = ArkFocusText
internal val OsdAccentGold = ArkAccentGold
