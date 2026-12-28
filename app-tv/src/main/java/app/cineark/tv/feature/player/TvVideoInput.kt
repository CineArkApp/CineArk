package app.cineark.tv.feature.player

import androidx.compose.foundation.focusable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.media3.exoplayer.ExoPlayer

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun Modifier.deviceVideoInput(
    controller: PlayerController?,
    player: ExoPlayer?,
    displayRateController: PlayerDisplaySync?,
    osdVisible: Boolean,
    hasModalOverlay: Boolean,
    videoFocusRequester: FocusRequester,
    onTryCommitSeekPreview: () -> Boolean,
    onShowOsdFromVideo: () -> Unit,
    onToggleInfoHud: () -> Unit,
    onTriggerSeekStep: (Int) -> Unit,
): Modifier = this
        .focusRequester(videoFocusRequester)
        .focusProperties { canFocus = !osdVisible && !hasModalOverlay }
        .focusable()
        .onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            if (osdVisible || hasModalOverlay) return@onPreviewKeyEvent false
            when (event.key) {
                // 纯净播放/暂停：绝不弹出 6 颗按钮底栏、绝不抢焦点！
                Key.DirectionCenter, Key.Enter -> {
                    if (controller?.isWaitingForDisplaySync == true) {
                        displayRateController?.cancelSyncHoldAndPlay()
                        return@onPreviewKeyEvent true
                    }
                    if (onTryCommitSeekPreview()) {
                        return@onPreviewKeyEvent true
                    }
                    val p = player
                    if (p != null) {
                        if (p.playWhenReady) p.pause() else p.play()
                    }
                    true
                }
                // ↓ 下键（第 1 下）：呼出底部 6 颗图文胶囊控制栏；再按 ↓ 进入分段选集抽屉。
                Key.DirectionDown -> {
                    onShowOsdFromVideo()
                    true
                }
                // ↑ 上键（净画面）：开关左上角播放信息 HUD。
                Key.DirectionUp -> {
                    onToggleInfoHud()
                    true
                }
                Key.DirectionLeft -> {
                    onTriggerSeekStep(-1)
                    true
                }
                Key.DirectionRight -> {
                    onTriggerSeekStep(1)
                    true
                }
                else -> false
            }
        }
