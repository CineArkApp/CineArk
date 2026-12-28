package app.cineark.tv.feature.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import app.cineark.tv.core.ui.theme.CineArkInfo
import app.cineark.tv.core.ui.theme.CineArkInfoSoft
import app.cineark.tv.core.ui.theme.CineArkWarning
import app.cineark.tv.core.ui.theme.CineArkWarningSoft
import app.cineark.tv.feature.server.IntroKind
import app.cineark.tv.feature.server.IntroSegment

@Composable
internal fun ProgressBarIntroMarkers(
    segments: List<IntroSegment>,
    durationMs: Long,
    modifier: Modifier = Modifier,
) {
    val ranges = remember(segments, durationMs) { computeSegmentMarkerRanges(segments, durationMs) }
    if (ranges.isEmpty()) return
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas
        ranges.forEach { r ->
            val left = r.startFrac * w
            val segW = ((r.endFrac - r.startFrac) * w).coerceAtLeast(3f)
            val fillColor = if (r.kind == IntroKind.OP) CineArkInfo.copy(alpha = 0.80f) else CineArkWarning.copy(alpha = 0.80f)
            val edgeColor = if (r.kind == IntroKind.OP) CineArkInfoSoft else CineArkWarningSoft
            drawRect(color = fillColor, topLeft = Offset(left, 0f), size = Size(segW, h))
            drawLine(color = edgeColor, start = Offset(left, 0f), end = Offset(left, h), strokeWidth = 2f)
            drawLine(color = edgeColor, start = Offset(left + segW, 0f), end = Offset(left + segW, h), strokeWidth = 2f)
        }
    }
}
