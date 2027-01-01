package app.cineark.tv.feature.settings

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import app.cineark.tv.core.DeviceSettingsSchema
import app.cineark.tv.core.settings.AppSettingsStore

private const val LOW_SPEC_TV_RAM_THRESHOLD_BYTES = 2_500_000_000L

/**
 * 32 位仅支持 armeabi-v7a 或低内存（<= 2.5GB / isLowRamDevice）TV 盒子在叠加背景硬解预告片与动态阴影时
 * 极易出现秒级 GPU 管线阻塞，因此自动播放背景预告片默认关闭（仍可在设置页由用户手动开启）。
 */
internal fun resolveDefaultAutoPlayHeroTrailer(
    supported64BitAbis: Array<String>,
    isLowRamDevice: Boolean,
    totalRamBytes: Long?,
): Boolean {
    if (supported64BitAbis.isEmpty()) return false
    if (isLowRamDevice) return false
    if (totalRamBytes != null && totalRamBytes <= LOW_SPEC_TV_RAM_THRESHOLD_BYTES) return false
    return true
}

internal fun defaultAutoPlayHeroTrailerForDevice(context: Context): Boolean {
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    val isLowRam = am?.isLowRamDevice == true
    val totalRam = am?.let {
        val memInfo = ActivityManager.MemoryInfo()
        it.getMemoryInfo(memInfo)
        memInfo.totalMem.takeIf { total -> total > 0L }
    }
    return resolveDefaultAutoPlayHeroTrailer(
        supported64BitAbis = Build.SUPPORTED_64_BIT_ABIS,
        isLowRamDevice = isLowRam,
        totalRamBytes = totalRam,
    )
}

@Immutable
data class TvSettings(
    val seekStepMs: Long = 30_000L,
    val seekDelaySec: Int = 1,
    val cardGlowEnabled: Boolean = true,
    val cardBorderBreathingEnabled: Boolean = true,
    val expUnpinLeftFocus: Boolean = false,
    val autoMatchFrameRate: Boolean = false,
    val refreshRateSwitchDelayMs: Int = 2_000,
    val autoPlayHeroTrailer: Boolean = true,
    val serverLibraryLayouts: String = "",
)

object TvSettingsStore {
    const val K_SEEK_STEP_MS = "seek_step_ms"
    const val K_SEEK_DELAY_SEC = "seek_delay_sec"
    const val K_CARD_GLOW = "card_glow_enabled"
    const val K_CARD_BORDER_BREATHING = "card_border_breathing"
    const val K_EXP_UNPIN_FOCUS = "exp_unpin_focus"
    const val K_AUTO_MATCH_FRAME_RATE = "auto_match_frame_rate"
    const val K_REFRESH_RATE_SWITCH_DELAY_MS = "refresh_rate_switch_delay_ms"
    const val K_AUTO_PLAY_HERO_TRAILER = "tv_auto_play_hero_trailer"
    const val K_SERVER_LIBRARY_LAYOUTS = "tv_server_library_layouts"

    val KEYS: Set<String> = setOf(
        K_SEEK_STEP_MS,
        K_SEEK_DELAY_SEC,
        K_CARD_GLOW,
        K_CARD_BORDER_BREATHING,
        K_EXP_UNPIN_FOCUS,
        K_AUTO_MATCH_FRAME_RATE,
        K_REFRESH_RATE_SWITCH_DELAY_MS,
        K_AUTO_PLAY_HERO_TRAILER,
        K_SERVER_LIBRARY_LAYOUTS,
    )

    val SCHEMA: DeviceSettingsSchema = object : DeviceSettingsSchema {
        override val keys: Set<String> = KEYS

        override fun validate(key: String, value: Any?) {
            val valid = when (key) {
                K_SEEK_STEP_MS -> value is Long
                K_SEEK_DELAY_SEC, K_REFRESH_RATE_SWITCH_DELAY_MS -> value is Int
                K_CARD_GLOW, K_CARD_BORDER_BREATHING, K_EXP_UNPIN_FOCUS,
                K_AUTO_MATCH_FRAME_RATE, K_AUTO_PLAY_HERO_TRAILER -> value is Boolean
                K_SERVER_LIBRARY_LAYOUTS -> value is String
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

    fun decode(
        values: Map<String, *>,
        strict: Boolean = false,
        defaultAutoPlayHeroTrailer: Boolean = true,
    ): TvSettings = TvSettings(
        seekStepMs = readValue(values, K_SEEK_STEP_MS, 30_000L, strict),
        seekDelaySec = readValue(values, K_SEEK_DELAY_SEC, 1, strict),
        cardGlowEnabled = readValue(values, K_CARD_GLOW, true, strict),
        cardBorderBreathingEnabled = readValue(values, K_CARD_BORDER_BREATHING, true, strict),
        expUnpinLeftFocus = readValue(values, K_EXP_UNPIN_FOCUS, false, strict),
        autoMatchFrameRate = readValue(values, K_AUTO_MATCH_FRAME_RATE, false, strict),
        refreshRateSwitchDelayMs = readValue(values, K_REFRESH_RATE_SWITCH_DELAY_MS, 2_000, strict).coerceIn(0, 5_000),
        autoPlayHeroTrailer = readValue(values, K_AUTO_PLAY_HERO_TRAILER, defaultAutoPlayHeroTrailer, strict),
        serverLibraryLayouts = readValue(values, K_SERVER_LIBRARY_LAYOUTS, "", strict),
    )

    fun read(
        store: AppSettingsStore?,
        defaultAutoPlayHeroTrailer: Boolean = true,
    ): TvSettings =
        if (store == null) {
            TvSettings(autoPlayHeroTrailer = defaultAutoPlayHeroTrailer)
        } else {
            decode(store.rawPrefsSnapshot(), defaultAutoPlayHeroTrailer = defaultAutoPlayHeroTrailer)
        }
}

@Composable
fun rememberTvSettings(store: AppSettingsStore?): TvSettings {
    val context = LocalContext.current
    val defaultAutoTrailer = remember(context) { defaultAutoPlayHeroTrailerForDevice(context) }
    if (store == null) return remember(defaultAutoTrailer) { TvSettings(autoPlayHeroTrailer = defaultAutoTrailer) }
    val revision by store.revision.collectAsState()
    return remember(store, revision, defaultAutoTrailer) { TvSettingsStore.read(store, defaultAutoTrailer) }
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

internal fun AppSettingsStore.setAutoPlayHeroTrailer(v: Boolean) =
    updateDeviceSetting(TvSettingsStore.K_AUTO_PLAY_HERO_TRAILER, v)

internal fun AppSettingsStore.setTvServerLibraryLayouts(v: String) =
    updateDeviceSetting(TvSettingsStore.K_SERVER_LIBRARY_LAYOUTS, v)
