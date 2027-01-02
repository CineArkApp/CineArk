package app.cineark.tv.feature.player

import androidx.media3.ui.PlayerView

internal interface PlayerDisplaySync {
    val currentDisplayRefreshRateHz: Float
    val currentDisplayOutputInfo: PlayerDisplayOutputInfo
        get() = PlayerDisplayOutputInfo(refreshRateHz = currentDisplayRefreshRateHz)
    val syncNoticeText: String?
    fun cancelSyncHoldAndPlay()
    fun attachPlayerView(playerView: PlayerView)
    fun detachPlayerView(playerView: PlayerView)
}
