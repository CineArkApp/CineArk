package app.cineark.tv.feature.player

import androidx.media3.ui.PlayerView
import kotlin.math.abs

internal interface PlayerDisplaySync {
    val currentDisplayRefreshRateHz: Float
    val syncNoticeText: String?
    fun cancelSyncHoldAndPlay()
    fun attachPlayerView(playerView: PlayerView)
    fun detachPlayerView(playerView: PlayerView)
}

/** 格式化刷新率展示（如 60 Hz / 23.98 Hz / 59.94 Hz）。 */
internal fun formatRefreshRateLabel(hz: Float): String {
    if (!hz.isFinite() || hz <= 0f) return ""
    val rounded = kotlin.math.round(hz)
    return if (abs(hz - rounded) < 0.02f) {
        "${rounded.toInt()} Hz"
    } else {
        "%.2f Hz".format(hz)
    }
}
