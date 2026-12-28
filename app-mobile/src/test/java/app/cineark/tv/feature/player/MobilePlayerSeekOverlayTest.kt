package app.cineark.tv.feature.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MobilePlayerSeekOverlayTest {

    @Test
    fun touchScrubbingStateIsolatesPlaybackIdentities() {
        val idA = PlaybackSeekIdentity(10L, "epA", "v1", "srcA", "https://example.test/a.wav")
        val idB = PlaybackSeekIdentity(11L, "epB", "v1", "srcB", "https://example.test/b.wav")
        val ui = PlayerOverlayUiState()

        ui.updateTouchSeekPreview(idA, originMs = 5_000L, targetMs = 15_000L)
        assertTrue(ui.activeTouchScrubbing(idA))
        assertFalse(ui.activeTouchScrubbing(idB))
        assertEquals(15_000L, ui.activeSeekPreviewMs(idA))

        ui.resetSeekStateForIdentityChange(idB)
        assertFalse(ui.isTouchScrubbing)
        assertNull(ui.touchScrubbingIdentity)
        assertNull(ui.seekPreviewMs)

        ui.updateTouchSeekPreview(idB, originMs = 1_000L, targetMs = 21_000L)
        ui.cancelTouchSeek(idA)
        assertTrue(ui.activeTouchScrubbing(idB))
        assertEquals(21_000L, ui.activeSeekPreviewMs(idB))

        ui.cancelTouchSeek(idB)
        assertFalse(ui.isTouchScrubbing)
        assertNull(ui.seekPreviewMs)
    }
}
