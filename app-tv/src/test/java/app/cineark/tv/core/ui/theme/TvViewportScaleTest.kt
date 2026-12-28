package app.cineark.tv.core.ui.theme

import androidx.compose.animation.core.SpringSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TvViewportScaleTest {

    @Test
    fun `1080p screen reporting 1_5x normalizes to 2_0x`() {
        assertEquals(2.0f, computeTvNormalizedDensity(1920, 1080, 1.5f), 0.001f)
    }

    @Test
    fun `1080p screen reporting 2_0x stays 2_0x`() {
        assertEquals(2.0f, computeTvNormalizedDensity(1920, 1080, 2.0f), 0.001f)
    }

    @Test
    fun `4k screen reporting 3_0x normalizes to 4_0x`() {
        assertEquals(4.0f, computeTvNormalizedDensity(3840, 2160, 3.0f), 0.001f)
    }

    @Test
    fun `720p landscape normalizes proportionally`() {
        assertEquals(1.3333f, computeTvNormalizedDensity(1280, 720, 1.0f), 0.001f)
    }

    @Test
    fun `16_10 landscape clamps by limiting dimension`() {
        assertEquals(2.0f, computeTvNormalizedDensity(1920, 1200, 1.5f), 0.001f)
    }

    @Test
    fun `portrait window keeps fallback density`() {
        assertEquals(2.75f, computeTvNormalizedDensity(1080, 1920, 2.75f), 0.001f)
    }

    @Test
    fun `invalid or narrow dimensions keep fallback density`() {
        assertEquals(1.5f, computeTvNormalizedDensity(0, 0, 1.5f), 0.001f)
        assertEquals(1.5f, computeTvNormalizedDensity(400, 300, 1.5f), 0.001f)
    }

    @Test
    fun `pivot scroll animation spec must be spring not tween`() {
        assertTrue(
            "Compose 1.7 UpdatableAnimationState 传入单帧 delta，必须使用 SpringSpec",
            ArkPivotScrollAnimationSpec is SpringSpec<Float>,
        )
    }
}
