package app.cineark.tv.feature.home

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import app.cineark.tv.core.ui.theme.ArkBgDeep

internal val MobileTopBarScrimBrush = Brush.verticalGradient(
    colorStops = arrayOf(
        0.00f to ArkBgDeep.copy(alpha = 0.44f),
        0.62f to ArkBgDeep.copy(alpha = 0.14f),
        1.00f to Color.Transparent,
    ),
)
