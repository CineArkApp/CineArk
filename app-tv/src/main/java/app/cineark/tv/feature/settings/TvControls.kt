package app.cineark.tv.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.theme.TrackedFocusRequester
import app.cineark.tv.core.ui.theme.trackedFocusRequester

@Composable
internal fun SettingsSectionScope.DeviceFocusRows(tv: TvSettings, store: AppSettingsStore?) {
    Toggle(
        label = "卡片光晕",
        subtitle = "聚焦时显示封面主色光晕",
        checked = tv.cardGlowEnabled,
        description = "聚焦卡片周围投射柔和封面主色光晕。",
        onChange = { store?.setCardGlowEnabled(it) },
    )
    Toggle(
        label = "焦点边框呼吸",
        subtitle = "聚焦边框柔和明暗呼吸",
        checked = tv.cardBorderBreathingEnabled,
        description = "关闭后聚焦边框保持常亮。",
        offBadge = "恒亮",
        onChange = { store?.setCardBorderBreathingEnabled(it) },
    )
    Toggle(
        label = "焦点自由移动",
        subtitle = "横向滚动时不强制靠左对齐",
        checked = tv.expUnpinLeftFocus,
        description = "允许焦点停留在列表当前位置。",
        onBadge = "自由",
        offBadge = "锁定左侧",
        onChange = { store?.setExpUnpinLeftFocus(it) },
    )
}

@Composable
internal fun SettingsSectionScope.DeviceSeekRows(
    tv: TvSettings,
    store: AppSettingsStore?,
    firstRowFocus: TrackedFocusRequester? = null,
) {
    Stepper(
        label = "快进 / 快退步长",
        options = SEEK_STEP_OPTIONS,
        current = tv.seekStepMs,
        valueLabel = { "${it / 1000L} 秒" },
        description = "方向键单次快进或快退时长。",
        modifier = Modifier.trackedFocusRequester(firstRowFocus),
        onSelect = { store?.setSeekStepMs(it) },
    )
    Stepper(
        label = "跳转确认延迟",
        options = SEEK_DELAY_OPTIONS,
        current = tv.seekDelaySec,
        valueLabel = ::formatSeekDelayLabel,
        description = "连按方向键后等待跳转的延迟，设为即时则立即跳转。",
        onSelect = { store?.setSeekDelaySec(it) },
    )
}

@Composable
internal fun DeviceDisplaySettings(
    tv: TvSettings,
    store: AppSettingsStore?,
    accent: Color,
    onInspect: (SettingInspectorInfo) -> Unit,
    railFocus: FocusRequester,
) {
    SettingsSectionCard("显示与刷新率", accent, onInspect, railFocus) {
        Toggle(
            label = "自动匹配视频帧率",
            subtitle = "按片源帧率自动切换刷新率",
            checked = tv.autoMatchFrameRate,
            description = "自动匹配 23.976 / 24 / 25 / 50 / 60Hz；系统已自带匹配可关闭。",
            onBadge = "已开启",
            offBadge = "系统默认",
            onChange = { store?.setAutoMatchFrameRate(it) },
        )
        Stepper(
            label = "切换黑屏延迟起播",
            options = REFRESH_RATE_DELAY_OPTIONS,
            current = tv.refreshRateSwitchDelayMs,
            valueLabel = ::formatRefreshRateDelayLabel,
            description = "HDMI 切换刷新率时暂缓起播，避免黑屏漏看片头。",
            onSelect = { store?.setRefreshRateSwitchDelayMs(it) },
        )
    }
}

internal val REFRESH_RATE_DELAY_OPTIONS = listOf(0, 1_500, 2_000, 3_000, 5_000)
internal val SEEK_STEP_OPTIONS = listOf(10_000L, 15_000L, 30_000L, 60_000L)
internal val SEEK_DELAY_OPTIONS = listOf(0, 1, 3, 5, 8)

internal fun formatRefreshRateDelayLabel(delayMs: Int): String = when {
    delayMs <= 0 -> "关闭"
    delayMs % 1000 == 0 -> "${delayMs / 1000} 秒"
    else -> "%.1f 秒".format(delayMs / 1000.0)
}
