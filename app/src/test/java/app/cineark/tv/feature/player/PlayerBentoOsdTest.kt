package app.cineark.tv.feature.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerBentoOsdTest {

    @Test
    fun stepBentoOpacityClampsAndStepsCleanly() {
        assertEquals(0.2f, stepBentoOpacity(0.2f, -1), 1e-4f)
        assertEquals(0.4f, stepBentoOpacity(0.2f, +1), 1e-4f)
        assertEquals(0.8f, stepBentoOpacity(1.0f, -1), 1e-4f)
        assertEquals(1.0f, stepBentoOpacity(1.0f, +1), 1e-4f)
        assertEquals(0.6f, stepBentoOpacity(0.79f, -1), 1e-4f)
    }

    @Test
    fun danmakuAreaHelpersMapAllSteps() {
        assertEquals(0.25f, danmakuAreaFillFraction("1/4 屏"), 1e-4f)
        assertEquals(0.50f, danmakuAreaFillFraction("半屏"), 1e-4f)
        assertEquals(0.75f, danmakuAreaFillFraction("3/4 屏"), 1e-4f)
        assertEquals(1.00f, danmakuAreaFillFraction("全屏"), 1e-4f)

        assertEquals("1/4", danmakuAreaShortLabel("1/4 屏"))
        assertEquals("半屏", danmakuAreaShortLabel("半屏"))
        assertEquals("3/4", danmakuAreaShortLabel("3/4 屏"))
        assertEquals("全屏", danmakuAreaShortLabel("全屏"))
    }

    @Test
    fun formatDanmakuTileStatusDistinguishesLoadingLoadedAndWarning() {
        val (loadingText, loadingWarn) = formatDanmakuTileStatus(loading = true, count = 0, message = null)
        assertEquals("搜索中…", loadingText)
        assertFalse(loadingWarn)

        val (okText, okWarn) = formatDanmakuTileStatus(loading = false, count = 1284, message = null)
        assertEquals("已加载 1284 条", okText)
        assertFalse(okWarn)

        val (missText, missWarn) = formatDanmakuTileStatus(loading = false, count = 0, message = "未找到第58集弹幕")
        assertTrue(missText.contains("未命中"))
        assertTrue(missWarn)

        val (credText, credWarn) = formatDanmakuTileStatus(
            loading = false,
            count = 0,
            message = "弹弹play 需配置 AppId/Secret 或启用自定义源",
        )
        assertEquals("需配置凭据/自定义源", credText)
        assertTrue(credWarn)

        val (authText, authWarn) = formatDanmakuTileStatus(
            loading = false,
            count = 0,
            message = "弹幕源鉴权失败（401/403），请检查配置",
        )
        assertEquals("需配置凭据/自定义源", authText)
        assertTrue(authWarn)
    }

    @Test
    fun stepPlaybackSpeedClampsAndStepsCleanly() {
        assertEquals(0.5f, stepPlaybackSpeed(0.5f, -1), 1e-4f)
        assertEquals(0.75f, stepPlaybackSpeed(0.5f, +1), 1e-4f)
        assertEquals(1.25f, stepPlaybackSpeed(1.0f, +1), 1e-4f)
        assertEquals(0.75f, stepPlaybackSpeed(1.0f, -1), 1e-4f)
        assertEquals(2.0f, stepPlaybackSpeed(2.0f, +1), 1e-4f)
        assertEquals(1.5f, stepPlaybackSpeed(2.0f, -1), 1e-4f)
    }

    @Test
    fun resolveBentoStepIndexPreservesZeroAndFallsBackWhenMissing() {
        val steps = listOf("小", "标准", "大", "特大")
        assertEquals(0, resolveBentoStepIndex(steps, "小", defaultIndex = 1))
        assertEquals(1, resolveBentoStepIndex(steps, "标准", defaultIndex = 1))
        assertEquals(3, resolveBentoStepIndex(steps, "特大", defaultIndex = 1))
        assertEquals(1, resolveBentoStepIndex(steps, "未知", defaultIndex = 1))
        assertEquals(3, resolveBentoStepIndex(steps, "未知", defaultIndex = 99))
    }
}
