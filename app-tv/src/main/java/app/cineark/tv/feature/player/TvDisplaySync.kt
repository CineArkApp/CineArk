package app.cineark.tv.feature.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import app.cineark.tv.feature.settings.TvSettings
import app.cineark.tv.feature.state.PlayerSession

@Composable
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun rememberPlayerDisplayRateController(
    controller: PlayerController?,
    session: PlayerSession?,
    tvSettings: TvSettings,
): PlayerDisplaySync {
    val context = LocalContext.current
    val displayRateController = remember(context) {
        DisplayRefreshRateController(context, isTvDevice = true)
    }
    DisposableEffect(displayRateController) {
        onDispose { displayRateController.release() }
    }
    LaunchedEffect(displayRateController, tvSettings.autoMatchFrameRate, tvSettings.refreshRateSwitchDelayMs) {
        displayRateController.updateSettings(
            autoMatch = tvSettings.autoMatchFrameRate,
            delayMs = tvSettings.refreshRateSwitchDelayMs,
        )
    }
    LaunchedEffect(displayRateController, controller, tvSettings.autoMatchFrameRate) {
        controller?.setDisableExoFrameRateSwitching(tvSettings.autoMatchFrameRate)
        displayRateController.bindController(controller)
        controller?.setOnVideoFrameRateDetected { fps ->
            displayRateController.onDecoderFrameRateDetected(fps)
        }
    }
    LaunchedEffect(
        displayRateController,
        session?.item?.id,
        session?.activeVersionId,
        session?.item?.mediaVersions,
        tvSettings.autoMatchFrameRate,
    ) {
        val currentSession = session ?: return@LaunchedEffect
        val activeVersion = currentSession.activeVersionId?.let { id ->
            currentSession.item.mediaVersions.firstOrNull { it.id == id }
        } ?: currentSession.item.mediaVersions.firstOrNull()
        displayRateController.onSessionItemChanged(
            itemId = currentSession.item.id,
            metadataFps = activeVersion?.videoFrameRate,
            versionId = activeVersion?.id ?: currentSession.activeVersionId,
        )
    }
    LaunchedEffect(displayRateController, controller?.mediaStats?.videoFps, tvSettings.autoMatchFrameRate) {
        val fps = controller?.mediaStats?.videoFps ?: 0f
        if (fps > 0f) {
            displayRateController.onDecoderFrameRateDetected(fps)
        }
    }
    return displayRateController
}
