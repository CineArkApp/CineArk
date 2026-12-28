package app.cineark.tv.core.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Brush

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
