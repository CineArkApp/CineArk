package app.cineark.tv.feature.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.ArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveShouldShowDisplayRefreshRate
import app.cineark.tv.feature.state.PlayerSession

@Composable
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun rememberPlayerDisplayRateController(
    profile: ArkUiProfile,
    controller: PlayerController?,
    session: PlayerSession?,
    settings: AppSettingsStore.Settings,
): PlayerDisplaySync? {
    val context = LocalContext.current
    val refreshRateEnabled = resolveShouldShowDisplayRefreshRate(profile)
    val displayRateController = remember(context, refreshRateEnabled) {
        if (refreshRateEnabled) {
            DisplayRefreshRateController(context, isTvDevice = true)
        } else {
            null
        }
    }
    DisposableEffect(displayRateController) {
        onDispose { displayRateController?.release() }
    }
    LaunchedEffect(displayRateController, settings.autoMatchFrameRate, settings.refreshRateSwitchDelayMs) {
        displayRateController?.updateSettings(
            autoMatch = settings.autoMatchFrameRate,
            delayMs = settings.refreshRateSwitchDelayMs,
        )
    }
    LaunchedEffect(displayRateController, controller, settings.autoMatchFrameRate, refreshRateEnabled) {
        controller?.setDisableExoFrameRateSwitching(refreshRateEnabled && settings.autoMatchFrameRate)
        displayRateController?.bindController(controller)
        controller?.setOnVideoFrameRateDetected(
            if (displayRateController != null) {
                { fps -> displayRateController.onDecoderFrameRateDetected(fps) }
            } else {
                null
            },
        )
    }
    LaunchedEffect(
        displayRateController,
        session?.item?.id,
        session?.activeVersionId,
        session?.item?.mediaVersions,
        settings.autoMatchFrameRate,
    ) {
        val rateCtrl = displayRateController ?: return@LaunchedEffect
        val currentSession = session ?: return@LaunchedEffect
        val activeVersion = currentSession.activeVersionId?.let { id ->
            currentSession.item.mediaVersions.firstOrNull { it.id == id }
        } ?: currentSession.item.mediaVersions.firstOrNull()
        rateCtrl.onSessionItemChanged(
            itemId = currentSession.item.id,
            metadataFps = activeVersion?.videoFrameRate,
        )
    }
    LaunchedEffect(displayRateController, controller?.mediaStats?.videoFps, settings.autoMatchFrameRate) {
        val rateCtrl = displayRateController ?: return@LaunchedEffect
        val fps = controller?.mediaStats?.videoFps ?: 0f
        if (fps > 0f) {
            rateCtrl.onDecoderFrameRateDetected(fps)
        }
    }
    return displayRateController
}
