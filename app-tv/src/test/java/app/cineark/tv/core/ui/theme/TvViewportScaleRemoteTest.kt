package app.cineark.tv.core.ui.theme

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TvViewportScaleRemoteTest {
    @Test
    fun `dpad repeat throttler lets taps pass and paces long press repeats`() {
        val throttler = DpadRepeatThrottler(repeatIntervalMs = 115L)
        val rightKey = 22
        val leftKey = 21

        // 单点（repeatCount == 0）无论间隔多短均不拦截
        assertFalse(throttler.shouldConsumeRepeat(rightKey, isKeyDown = true, repeatCount = 0, nowMs = 1000L))
        assertFalse(throttler.shouldConsumeRepeat(rightKey, isKeyDown = true, repeatCount = 0, nowMs = 1010L))

        // 长按连发（repeatCount > 0）50ms 内拦截，达到 115ms 放行
        assertTrue(throttler.shouldConsumeRepeat(rightKey, isKeyDown = true, repeatCount = 1, nowMs = 1060L))
        assertTrue(throttler.shouldConsumeRepeat(rightKey, isKeyDown = true, repeatCount = 2, nowMs = 1110L))
        assertFalse(throttler.shouldConsumeRepeat(rightKey, isKeyDown = true, repeatCount = 3, nowMs = 1130L))
        assertTrue(throttler.shouldConsumeRepeat(rightKey, isKeyDown = true, repeatCount = 4, nowMs = 1180L))

        // 松键或切方向立即重置
        assertFalse(throttler.shouldConsumeRepeat(rightKey, isKeyDown = false, repeatCount = 0, nowMs = 1190L))
        assertFalse(throttler.shouldConsumeRepeat(rightKey, isKeyDown = true, repeatCount = 0, nowMs = 1200L))
        assertFalse(throttler.shouldConsumeRepeat(leftKey, isKeyDown = true, repeatCount = 1, nowMs = 1210L))

        // 验证默认 130ms 节流间隔
        val defaultThrottler = DpadRepeatThrottler()
        assertFalse(defaultThrottler.shouldConsumeRepeat(rightKey, isKeyDown = true, repeatCount = 0, nowMs = 2000L))
        assertTrue(defaultThrottler.shouldConsumeRepeat(rightKey, isKeyDown = true, repeatCount = 1, nowMs = 2120L))
        assertFalse(defaultThrottler.shouldConsumeRepeat(rightKey, isKeyDown = true, repeatCount = 2, nowMs = 2135L))
    }
}
