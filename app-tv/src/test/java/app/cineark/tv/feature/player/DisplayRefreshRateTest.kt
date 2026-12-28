package app.cineark.tv.feature.player

import app.cineark.tv.core.settings.AppSettingsStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import app.cineark.tv.feature.settings.formatRefreshRateDelayLabel

class DisplayRefreshRateTest {

    @Test
    fun normalizeVideoFrameRateSnapsStandardRatesAndRejectsInvalidValues() {
        assertEquals(23.976025f, normalizeVideoFrameRate(23.976f)!!, 0.0001f)
        assertEquals(23.976025f, normalizeVideoFrameRate(23.970f)!!, 0.0001f)
        assertEquals(24f, normalizeVideoFrameRate(24.005f)!!, 0.0001f)
        assertEquals(25f, normalizeVideoFrameRate(24.995f)!!, 0.0001f)
        assertEquals(29.97003f, normalizeVideoFrameRate(29.97f)!!, 0.0001f)
        assertEquals(59.94006f, normalizeVideoFrameRate(59.941f)!!, 0.0001f)
        assertEquals(119.88012f, normalizeVideoFrameRate(119.88f)!!, 0.0001f)
        // 超出容差的非标准帧率原样保留
        assertEquals(36.0f, normalizeVideoFrameRate(36.0f)!!, 0.0001f)
        // 非法值直接返回 null
        assertNull(normalizeVideoFrameRate(null))
        assertNull(normalizeVideoFrameRate(0f))
        assertNull(normalizeVideoFrameRate(-24f))
        assertNull(normalizeVideoFrameRate(5f))
        assertNull(normalizeVideoFrameRate(300f))
        assertNull(normalizeVideoFrameRate(Float.NaN))
        assertNull(normalizeVideoFrameRate(Float.POSITIVE_INFINITY))
    }

    @Test
    fun selectBestLegacyDisplayModePrefersExactMatchThenIntegerMultipleAtSameResolution() {
        val modes = listOf(
            DisplayModeCandidate(modeId = 1, width = 3840, height = 2160, refreshRate = 60.0f),
            DisplayModeCandidate(modeId = 2, width = 3840, height = 2160, refreshRate = 50.0f),
            DisplayModeCandidate(modeId = 3, width = 3840, height = 2160, refreshRate = 24.0f),
            DisplayModeCandidate(modeId = 4, width = 3840, height = 2160, refreshRate = 23.976f),
            DisplayModeCandidate(modeId = 5, width = 3840, height = 2160, refreshRate = 120.0f),
            DisplayModeCandidate(modeId = 6, width = 1920, height = 1080, refreshRate = 23.976f),
        )
        // 精确 1x 匹配 23.976Hz（且不能选 1080p 模式 6）
        assertEquals(
            4,
            selectBestLegacyDisplayModeId(23.976f, 3840, 2160, 60.0f, modes),
        )
        // 已处于目标刷新率时返回 null，避免重复切换黑屏
        assertNull(
            selectBestLegacyDisplayModeId(23.976f, 3840, 2160, 23.976f, modes),
        )
        // 25fps 找不到 25Hz 时优先选 2x=50Hz
        assertEquals(
            2,
            selectBestLegacyDisplayModeId(25.0f, 3840, 2160, 60.0f, modes),
        )
        // 电视缺少 23.976Hz 时退而选 24.0Hz（近似 1x）
        val modesWithout23976 = modes.filterNot { it.modeId == 4 }
        assertEquals(
            3,
            selectBestLegacyDisplayModeId(23.976f, 3840, 2160, 60.0f, modesWithout23976),
        )
        // 若 24Hz 与 23.976Hz 均缺失，可选 120Hz（5x 近似整数倍）
        val modesOnly60And120 = listOf(
            DisplayModeCandidate(modeId = 1, width = 3840, height = 2160, refreshRate = 60.0f),
            DisplayModeCandidate(modeId = 5, width = 3840, height = 2160, refreshRate = 120.0f),
        )
        assertEquals(
            5,
            selectBestLegacyDisplayModeId(23.976f, 3840, 2160, 60.0f, modesOnly60And120),
        )
    }

    @Test
    fun displaySyncDelayGuardsDeviceWindowAndRepeatTrigger() {
        assertTrue(shouldTreatDisplayRateChangeAsSwitch(60.0f, 23.976f))
        assertFalse(shouldTreatDisplayRateChangeAsSwitch(60.0f, 60.01f))
        assertFalse(shouldTreatDisplayRateChangeAsSwitch(0f, 60.0f))

        assertTrue(
            shouldTriggerDisplaySyncDelay(
                enabledOnDevice = true,
                delayMs = 2_000,
                alreadyTriggeredForItem = false,
                withinStartupWindow = true,
                autoPlayActive = true,
            ),
        )
        // 手机/平板内屏不触发黑屏延迟
        assertFalse(
            shouldTriggerDisplaySyncDelay(
                enabledOnDevice = false,
                delayMs = 2_000,
                alreadyTriggeredForItem = false,
                withinStartupWindow = true,
                autoPlayActive = true,
            ),
        )
        // 延迟关闭为 0 时不触发
        assertFalse(
            shouldTriggerDisplaySyncDelay(
                enabledOnDevice = true,
                delayMs = 0,
                alreadyTriggeredForItem = false,
                withinStartupWindow = true,
                autoPlayActive = true,
            ),
        )
        // 同集已触发过一次延迟后不重复卡顿
        assertFalse(
            shouldTriggerDisplaySyncDelay(
                enabledOnDevice = true,
                delayMs = 2_000,
                alreadyTriggeredForItem = true,
                withinStartupWindow = true,
                autoPlayActive = true,
            ),
        )
        // 播放中途超出起播窗口时不打断观看
        assertFalse(
            shouldTriggerDisplaySyncDelay(
                enabledOnDevice = true,
                delayMs = 2_000,
                alreadyTriggeredForItem = false,
                withinStartupWindow = false,
                autoPlayActive = true,
            ),
        )
    }

    @Test
    fun formatLabelsAndSettingsDefaultsMatchSpecification() {
        assertEquals("60 Hz", formatRefreshRateLabel(60.0f))
        assertEquals("23.98 Hz", formatRefreshRateLabel(23.976f))
        assertEquals("59.94 Hz", formatRefreshRateLabel(59.94f))
        assertEquals("", formatRefreshRateLabel(0f))

        assertEquals("关闭", formatRefreshRateDelayLabel(0))
        assertEquals("1.5 秒", formatRefreshRateDelayLabel(1_500))
        assertEquals("2 秒", formatRefreshRateDelayLabel(2_000))

        // 验证旧备份不含新字段时默认向后兼容解码
        val decoded = AppSettingsStore.decodeSettings(emptyMap<String, Any>(), strict = true)
        val tvDecoded = app.cineark.tv.feature.settings.TvSettingsStore.decode(emptyMap<String, Any>(), strict = true)
        assertFalse(tvDecoded.autoMatchFrameRate)
        assertEquals(2_000, tvDecoded.refreshRateSwitchDelayMs)
        assertFalse(decoded.nextEpisodePreload)
        assertEquals(90, decoded.nextEpisodePreloadTriggerPercent)
    }
}
