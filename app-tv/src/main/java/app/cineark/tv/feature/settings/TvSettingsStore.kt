package app.cineark.tv.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import app.cineark.tv.core.DeviceSettingsSchema
import app.cineark.tv.core.settings.AppSettingsStore

@Immutable
data class TvSettings(
    val seekStepMs: Long = 30_000L,
    val seekDelaySec: Int = 1,
    val cardGlowEnabled: Boolean = true,
    val cardBorderBreathingEnabled: Boolean = true,
    val expUnpinLeftFocus: Boolean = false,
    val autoMatchFrameRate: Boolean = false,
    val refreshRateSwitchDelayMs: Int = 2_000,
)

object TvSettingsStore {
    const val K_SEEK_STEP_MS = "seek_step_ms"
    const val K_SEEK_DELAY_SEC = "seek_delay_sec"
    const val K_CARD_GLOW = "card_glow_enabled"
    const val K_CARD_BORDER_BREATHING = "card_border_breathing"
    const val K_EXP_UNPIN_FOCUS = "exp_unpin_focus"
    const val K_AUTO_MATCH_FRAME_RATE = "auto_match_frame_rate"
    const val K_REFRESH_RATE_SWITCH_DELAY_MS = "refresh_rate_switch_delay_ms"

    val KEYS: Set<String> = setOf(
        K_SEEK_STEP_MS,
        K_SEEK_DELAY_SEC,
        K_CARD_GLOW,
        K_CARD_BORDER_BREATHING,
        K_EXP_UNPIN_FOCUS,
        K_AUTO_MATCH_FRAME_RATE,
        K_REFRESH_RATE_SWITCH_DELAY_MS,
    )

    val SCHEMA: DeviceSettingsSchema = object : DeviceSettingsSchema {
        override val keys: Set<String> = KEYS

        override fun validate(key: String, value: Any?) {
            val valid = when (key) {
                K_SEEK_STEP_MS -> value is Long
                K_SEEK_DELAY_SEC, K_REFRESH_RATE_SWITCH_DELAY_MS -> value is Int
                K_CARD_GLOW, K_CARD_BORDER_BREATHING, K_EXP_UNPIN_FOCUS, K_AUTO_MATCH_FRAME_RATE -> value is Boolean
                else -> false
            }
            require(valid) { "备份设置类型或数值错误：$key" }
        }
    }

    private inline fun <reified T : Any> readValue(
        values: Map<String, *>,
        key: String,
        default: T,
        strict: Boolean,
    ): T {
        if (key !in values) return default
        val raw = values[key]
        if (raw is T) return raw
        require(!strict) { "备份设置类型或数值错误：$key" }
        return default
    }

    fun decode(values: Map<String, *>, strict: Boolean = false): TvSettings = TvSettings(
        seekStepMs = readValue(values, K_SEEK_STEP_MS, 30_000L, strict),
        seekDelaySec = readValue(values, K_SEEK_DELAY_SEC, 1, strict),
        cardGlowEnabled = readValue(values, K_CARD_GLOW, true, strict),
        cardBorderBreathingEnabled = readValue(values, K_CARD_BORDER_BREATHING, true, strict),
        expUnpinLeftFocus = readValue(values, K_EXP_UNPIN_FOCUS, false, strict),
        autoMatchFrameRate = readValue(values, K_AUTO_MATCH_FRAME_RATE, false, strict),
        refreshRateSwitchDelayMs = readValue(values, K_REFRESH_RATE_SWITCH_DELAY_MS, 2_000, strict).coerceIn(0, 5_000),
    )

    fun read(store: AppSettingsStore?): TvSettings =
        if (store == null) TvSettings() else decode(store.rawPrefsSnapshot())
}

@Composable
fun rememberTvSettings(store: AppSettingsStore?): TvSettings {
    if (store == null) return remember { TvSettings() }
    val revision by store.revision.collectAsState()
    return remember(store, revision) { TvSettingsStore.read(store) }
}

internal fun AppSettingsStore.setSeekStepMs(v: Long) =
    updateDeviceSetting(TvSettingsStore.K_SEEK_STEP_MS, v)

internal fun AppSettingsStore.setSeekDelaySec(v: Int) =
    updateDeviceSetting(TvSettingsStore.K_SEEK_DELAY_SEC, v)

internal fun AppSettingsStore.setCardGlowEnabled(v: Boolean) =
    updateDeviceSetting(TvSettingsStore.K_CARD_GLOW, v)

internal fun AppSettingsStore.setCardBorderBreathingEnabled(v: Boolean) =
    updateDeviceSetting(TvSettingsStore.K_CARD_BORDER_BREATHING, v)

internal fun AppSettingsStore.setAutoMatchFrameRate(v: Boolean) =
    updateDeviceSetting(TvSettingsStore.K_AUTO_MATCH_FRAME_RATE, v)

internal fun AppSettingsStore.setRefreshRateSwitchDelayMs(ms: Int) =
    updateDeviceSetting(TvSettingsStore.K_REFRESH_RATE_SWITCH_DELAY_MS, ms.coerceIn(0, 5_000))

internal fun AppSettingsStore.setExpUnpinLeftFocus(v: Boolean) =
    updateDeviceSetting(TvSettingsStore.K_EXP_UNPIN_FOCUS, v)
