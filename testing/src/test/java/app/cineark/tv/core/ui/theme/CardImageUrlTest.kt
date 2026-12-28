package app.cineark.tv.core.ui.theme

import app.cineark.tv.feature.home.optimizeCardImageUrl
import org.junit.Assert.assertEquals
import org.junit.Test

class CardImageUrlTest {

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
