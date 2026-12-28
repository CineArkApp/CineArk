package app.cineark.tv.feature.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MobileScrubGestureTest {
    @Test
    fun mobileScrubGestureControllerDropsStaleDragCommitOnEpisodeSwitch() {
        val idA = PlaybackSeekIdentity(1L, "epA", "v1", "srcA", "https://example.test/a.wav")
        val idB = PlaybackSeekIdentity(2L, "epB", "v1", "srcB", "https://example.test/b.wav")
        var activeIdentity: PlaybackSeekIdentity? = idA
        val seeks = mutableListOf<Long>()
        val scrubbingStates = mutableListOf<Boolean>()
        var previewPos: Long? = null
        var lastPos = 0L

        val scrub = MobileScrubGestureController(
            durationProvider = { 100_000L },
            trackWidthPxProvider = { 100f },
            seekTo = { seeks += it },
            onUserInteraction = {},
            onScrubStateChange = { scrubbingStates += it },
            onSetScrubbingPosMs = { previewPos = it },
            onSetScrubLastPosMs = { lastPos = it },
            playbackIdentityProvider = { activeIdentity },
        )

        // Start drag on episode A, switch to B before dragging/releasing -> must drop A's commit
        scrub.onDragStart(20f)
        assertEquals(20_000L, previewPos)
        activeIdentity = idB
        assertFalse(scrub.onDrag(70f))
        assertNull(previewPos)
        assertFalse(scrubbingStates.last())
        scrub.onDragEnd()
        assertTrue("stale drag must not seek episode B", seeks.isEmpty())

        // Fresh drag on episode A -> switch to B right before release -> onDragEnd drops commit
        activeIdentity = idA
        scrub.onDragStart(10f)
        assertTrue(scrub.onDrag(60f))
        assertEquals(60_000L, lastPos)
        activeIdentity = idB
        scrub.onDragEnd()
        assertTrue("stale release must not seek episode B", seeks.isEmpty())
        assertNull(previewPos)
        assertFalse(scrubbingStates.last())

        // Valid drag on episode B commits accurately (50f/100f is exact in IEEE 754)
        scrub.onDragStart(25f)
        assertTrue(scrub.onDrag(50f))
        scrub.onDragEnd()
        assertEquals(listOf(50_000L), seeks)
        assertNull(previewPos)
        assertFalse(scrubbingStates.last())
    }
}
