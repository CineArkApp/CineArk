package app.cineark.tv.feature.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.ArkUiProfile
import app.cineark.tv.feature.state.PlayerSession

@Composable
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun rememberPlayerDisplayRateController(
    profile: ArkUiProfile,
    controller: PlayerController?,
    session: PlayerSession?,
    settings: AppSettingsStore.Settings,
): PlayerDisplaySync? = null
