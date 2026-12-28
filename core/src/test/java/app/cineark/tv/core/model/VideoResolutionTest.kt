package app.cineark.tv.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VideoResolutionTest {

    @Test
    fun classifiesStandardAndCroppedWidescreenResolutions() {
        // 标准 16:9
        assertEquals("8K", formatVideoResolutionBadge(7680, 4320))
        assertEquals("4K", formatVideoResolutionBadge(3840, 2160))
        assertEquals("1440p", formatVideoResolutionBadge(2560, 1440))
        assertEquals("1080p", formatVideoResolutionBadge(1920, 1080))
        assertEquals("720p", formatVideoResolutionBadge(1280, 720))

        // 2.39:1 / 2.76:1 切黑边宽银幕与 DCI 电影比例，不能仅按高度误降档
        assertEquals("8K", formatVideoResolutionBadge(7680, 3200))
        assertEquals("4K", formatVideoResolutionBadge(3832, 1600))
        assertEquals("4K", formatVideoResolutionBadge(3840, 1600))
        assertEquals("4K", formatVideoResolutionBadge(3840, 1392))
        assertEquals("4K", formatVideoResolutionBadge(4096, 1716))
        assertEquals("1440p", formatVideoResolutionBadge(3440, 1440))
        assertEquals("1080p", formatVideoResolutionBadge(2560, 1080))
        assertEquals("1080p", formatVideoResolutionBadge(1920, 800))
        assertEquals("1080p", formatVideoResolutionBadge(1916, 796))
        assertEquals("1080p", formatVideoResolutionBadge(2048, 858))
        assertEquals("720p", formatVideoResolutionBadge(1280, 534))
    }

    @Test
    fun classifiesFourThreePortraitAndSingleDimensionInputs() {
        // 4:3 / 学院比例
        assertEquals("8K", formatVideoResolutionBadge(5760, 4320))
        assertEquals("4K", formatVideoResolutionBadge(2880, 2160))
        assertEquals("4K", formatVideoResolutionBadge(2572, 2160))
        assertEquals("1440p", formatVideoResolutionBadge(1920, 1440))
        assertEquals("1080p", formatVideoResolutionBadge(1440, 1080))
        assertEquals("720p", formatVideoResolutionBadge(960, 720))

        // 竖屏视频
        assertEquals("4K", formatVideoResolutionBadge(2160, 3840))
        assertEquals("1080p", formatVideoResolutionBadge(1080, 1920))
        assertEquals("720p", formatVideoResolutionBadge(720, 1280))

        // 单维度缺失（兼容仅报 Width 或仅报 Height 的流元数据）
        assertEquals("4K", formatVideoResolutionBadge(3840, 0))
        assertEquals("4K", formatVideoResolutionBadge(0, 2160))
        assertEquals("1080p", formatVideoResolutionBadge(1920, 0))
        assertEquals("1080p", formatVideoResolutionBadge(0, 1080))
        assertEquals("720p", formatVideoResolutionBadge(1280, 0))
        assertEquals("720p", formatVideoResolutionBadge(0, 720))
    }

    @Test
    fun handlesLowResolutionAndInvalidInputs() {
        assertNull(formatVideoResolutionBadge(0, 0))
        assertNull(formatVideoResolutionBadge(-1, -1))
        assertNull(formatVideoResolutionBadge(0, 0, fallbackToRawHeight = true))

        // 低于 720p：关闭回退时返回 null，开启回退时输出短边/有效边高度
        assertNull(formatVideoResolutionBadge(854, 480, fallbackToRawHeight = false))
        assertEquals("480p", formatVideoResolutionBadge(854, 480, fallbackToRawHeight = true))
        assertEquals("480p", formatVideoResolutionBadge(480, 854, fallbackToRawHeight = true))
        assertEquals("576p", formatVideoResolutionBadge(720, 576, fallbackToRawHeight = true))
        assertEquals("480p", formatVideoResolutionBadge(0, 480, fallbackToRawHeight = true))
        assertEquals("640p", formatVideoResolutionBadge(640, 0, fallbackToRawHeight = true))
    }
}
