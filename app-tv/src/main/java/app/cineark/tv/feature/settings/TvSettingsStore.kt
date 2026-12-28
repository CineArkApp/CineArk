package app.cineark.tv.feature.settings

import app.cineark.tv.core.settings.AppSettingsStore

internal fun AppSettingsStore.setSeekStepMs(v: Long) =
    updateDeviceSetting("seek_step_ms", v)

internal fun AppSettingsStore.setSeekDelaySec(v: Int) =
    updateDeviceSetting("seek_delay_sec", v)

internal fun AppSettingsStore.setCardGlowEnabled(v: Boolean) =
    updateDeviceSetting("card_glow_enabled", v)

internal fun AppSettingsStore.setCardBorderBreathingEnabled(v: Boolean) =
    updateDeviceSetting("card_border_breathing", v)

internal fun AppSettingsStore.setAutoMatchFrameRate(v: Boolean) =
    updateDeviceSetting("auto_match_frame_rate", v)

internal fun AppSettingsStore.setRefreshRateSwitchDelayMs(ms: Int) =
    updateDeviceSetting("refresh_rate_switch_delay_ms", ms.coerceIn(0, 5_000))

internal fun AppSettingsStore.setExpUnpinLeftFocus(v: Boolean) =
    updateDeviceSetting("exp_unpin_focus", v)
