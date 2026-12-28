package app.cineark.tv.core.ui.theme

import androidx.compose.animation.core.SpringSpec
import app.cineark.tv.feature.home.optimizeCardImageUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test
    fun `optimizeCardImageUrl downsamples oversized card images only`() {
        val big = "http://nas:8096/Items/1/Images/Backdrop/0?api_key=k&tag=t&maxWidth=1920&quality=85"
        assertEquals(
            "http://nas:8096/Items/1/Images/Backdrop/0?api_key=k&tag=t&maxWidth=640&quality=85",
            optimizeCardImageUrl(big, 640),
        )
        val small = "http://nas:8096/Items/1/Images/Primary?tag=t&maxWidth=400&quality=80"
        assertEquals(small, optimizeCardImageUrl(small, 640))
        val plain = "https://image.tmdb.org/t/p/w500/abc.jpg"
        assertEquals(plain, optimizeCardImageUrl(plain, 640))
    }

    @Test
    fun `theme optimizeCardImageUrl handles portrait landscape null blank and plain urls`() {
        val bigBackdrop = "http://nas:8096/Items/1/Images/Backdrop/0?maxWidth=1920&quality=85"
        assertEquals(
            "http://nas:8096/Items/1/Images/Backdrop/0?maxWidth=640&quality=85",
            app.cineark.tv.core.ui.theme.optimizeCardImageUrl(bigBackdrop, 640),
        )
        val bigPoster = "http://nas:8096/Items/1/Images/Primary?tag=t&maxWidth=1000&quality=80"
        assertEquals(
            "http://nas:8096/Items/1/Images/Primary?tag=t&maxWidth=400&quality=80",
            app.cineark.tv.core.ui.theme.optimizeCardImageUrl(bigPoster, 400),
        )
        val smallPoster = "http://nas:8096/Items/1/Images/Primary?maxWidth=300"
        assertEquals(smallPoster, app.cineark.tv.core.ui.theme.optimizeCardImageUrl(smallPoster, 400))
        assertEquals(null, app.cineark.tv.core.ui.theme.optimizeCardImageUrl(null, 400))
        assertEquals("", app.cineark.tv.core.ui.theme.optimizeCardImageUrl("", 400))
        val plain = "https://image.tmdb.org/t/p/w342/poster.jpg"
        assertEquals(plain, app.cineark.tv.core.ui.theme.optimizeCardImageUrl(plain, 400))
    }

    @Test
    fun `optimizeCardImageUrl appends standard bucket width and quality for unsized MediaBrowser urls`() {
        assertEquals(400, ArkCardMetrics.PortraitImageMaxWidth)
        assertEquals(640, ArkCardMetrics.LandscapeImageMaxWidth)

        val unsizedPoster = "http://nas:8096/Items/1/Images/Primary?tag=t"
        assertEquals(
            "http://nas:8096/Items/1/Images/Primary?tag=t&maxWidth=400&quality=80",
            app.cineark.tv.core.ui.theme.optimizeCardImageUrl(unsizedPoster, ArkCardMetrics.PortraitImageMaxWidth),
        )

        val unsizedEmbyBackdrop = "http://nas:8096/emby/Items/1/Images/Backdrop/0?api_key=k&tag=b"
        assertEquals(
            "http://nas:8096/emby/Items/1/Images/Backdrop/0?api_key=k&tag=b&maxWidth=640&quality=80",
            app.cineark.tv.core.ui.theme.optimizeCardImageUrl(unsizedEmbyBackdrop, ArkCardMetrics.LandscapeImageMaxWidth),
        )

        val withExistingQuality = "http://nas:8096/Items/1/Images/Primary?tag=t&quality=90"
        assertEquals(
            "http://nas:8096/Items/1/Images/Primary?tag=t&quality=90&maxWidth=400",
            app.cineark.tv.core.ui.theme.optimizeCardImageUrl(withExistingQuality, 400),
        )

        val noQueryAvatar = "http://nas:8096/Users/u1/Images/Primary"
        assertEquals(
            "http://nas:8096/Users/u1/Images/Primary?maxWidth=256&quality=80",
            app.cineark.tv.core.ui.theme.optimizeCardImageUrl(noQueryAvatar, 256),
        )

        val emoji = "cineark-emoji://avatar?character=A&color=123"
        assertEquals(emoji, app.cineark.tv.core.ui.theme.optimizeCardImageUrl(emoji, 400))
    }

}
