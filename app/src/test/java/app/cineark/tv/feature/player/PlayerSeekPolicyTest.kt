package app.cineark.tv.feature.player

import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.PlaySource
import app.cineark.tv.feature.state.PlayerSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerSeekPolicyTest {

    @Test
    fun resolveEffectiveSeekStepMsRespectsAllFourConfiguredOptionsAndFloorsAtFiveSeconds() {
        assertEquals(10_000L, resolveEffectiveSeekStepMs(10_000L))
        assertEquals(15_000L, resolveEffectiveSeekStepMs(15_000L))
        assertEquals(30_000L, resolveEffectiveSeekStepMs(30_000L))
        assertEquals(60_000L, resolveEffectiveSeekStepMs(60_000L))
        assertEquals(5_000L, resolveEffectiveSeekStepMs(1_000L))
        assertEquals(5_000L, resolveEffectiveSeekStepMs(0L))
        assertEquals(5_000L, resolveEffectiveSeekStepMs(-10_000L))
    }

    @Test
    fun computeAcceleratedSeekStepMsCoversAllFourStepsAndCapsAt120Seconds() {
        val cases = listOf(
            10_000L to listOf(10_000L, 10_000L, 20_000L, 20_000L, 40_000L, 40_000L),
            15_000L to listOf(15_000L, 15_000L, 30_000L, 30_000L, 60_000L, 60_000L),
            30_000L to listOf(30_000L, 30_000L, 60_000L, 60_000L, 120_000L, 120_000L),
            60_000L to listOf(60_000L, 60_000L, 120_000L, 120_000L, 120_000L, 120_000L),
        )
        val counts = listOf(0, 2, 3, 6, 7, 10)
        for ((base, expected) in cases) {
            val actual = counts.map { computeAcceleratedSeekStepMs(base, it) }
            assertEquals("base=$base", expected, actual)
        }
    }

    @Test
    fun allocatePlaybackMediaTokenIsStrictlyMonotonicAcrossAtoBtoA() {
        val tA1 = PlayerController.allocatePlaybackMediaToken()
        val tB = PlayerController.allocatePlaybackMediaToken()
        val tA2 = PlayerController.allocatePlaybackMediaToken()
        assertTrue(tA1 > 0L)
        assertTrue(tB > tA1)
        assertTrue(tA2 > tB)
        assertNotEquals(tA1, tA2)
    }

    @Test
    fun playbackSeekIdentityDistinguishesVersionsAndTokensWhileIgnoringDanmakuMetadata() {
        val idA1 = PlaybackSeekIdentity(1L, "epA", "v1", "src1", "https://example.test/a1")
        val idA2Version = PlaybackSeekIdentity(1L, "epA", "v2", "src1", "https://example.test/a1")
        val idA2Token = PlaybackSeekIdentity(3L, "epA", "v1", "src1", "https://example.test/a1")
        assertNotEquals(idA1, idA2Version)
        assertNotEquals(idA1, idA2Token)

        // verify non-identity metadata fields are excluded from identity comparison
        val item = LibraryItem(id = "epA", name = "A", type = ItemType.EPISODE)
        val src = PlaySource("epA", "https://example.test/a1", "mkv", true, mediaSourceId = "src1")
        val session1 = PlayerSession(item = item, activeVersionId = "v1", playSource = src, danmakuOriginalTitle = null)
        val session2 = session1.copy(danmakuOriginalTitle = "Orig", danmakuSeasonName = "S1")
        assertEquals(
            PlaybackSeekIdentity(1L, session1.item.id, session1.activeVersionId, session1.playSource?.mediaSourceId, session1.playSource?.streamUrl),
            PlaybackSeekIdentity(1L, session2.item.id, session2.activeVersionId, session2.playSource?.mediaSourceId, session2.playSource?.streamUrl),
        )
    }

    @Test
    fun overlaySeekStateIsolatesIdentitiesPreservesScreenPrefsAndNeverClearsNewPreview() {
        val idA = PlaybackSeekIdentity(10L, "epA", "v1", "srcA", "https://example.test/a.wav")
        val idB = PlaybackSeekIdentity(11L, "epB", "v1", "srcB", "https://example.test/b.wav")
        val ui = PlayerOverlayUiState(isMobileTouch = false)

        // Page-level prefs must survive episode identity transitions
        ui.showInfoHud = true
        ui.aspectMode = PlayerAspectMode.ZOOM

        // Stage preview, origin, touch scrubbing and streak for episode A
        ui.seekPreviewIdentity = idA
        ui.seekOriginMs = 5_000L
        ui.seekPreviewMs = 15_000L
        ui.isTouchScrubbing = true
        ui.touchScrubbingIdentity = idA
        ui.lastSeekIdentity = idA
        ui.lastSeekDir = 1
        ui.lastSeekKeyAtMs = 1_000L
        ui.consecutiveSeekCount = 5

        assertEquals(15_000L, ui.activeSeekPreviewMs(idA))
        assertEquals(5_000L, ui.activeSeekOriginMs(idA))
        assertNull(ui.activeSeekPreviewMs(idB))
        assertNull(ui.activeSeekOriginMs(idB))
        assertFalse(ui.activeTouchScrubbing(idB))

        // Transition to episode B clears A's preview/origin/touch/streak while keeping screen prefs
        ui.resetSeekStateForIdentityChange(idB)
        assertNull(ui.seekPreviewMs)
        assertNull(ui.seekOriginMs)
        assertNull(ui.seekPreviewIdentity)
        assertFalse(ui.isTouchScrubbing)
        assertNull(ui.touchScrubbingIdentity)
        assertEquals(0, ui.consecutiveSeekCount)
        assertEquals(0, ui.lastSeekDir)
        assertEquals(0L, ui.lastSeekKeyAtMs)
        assertNull(ui.lastSeekIdentity)
        assertTrue(ui.showInfoHud)
        assertEquals(PlayerAspectMode.ZOOM, ui.aspectMode)

        // Episode B immediately creates its own preview; stale callbacks from A must not touch B
        ui.seekPreviewIdentity = idB
        ui.seekOriginMs = 1_000L
        ui.seekPreviewMs = 21_000L
        ui.lastSeekIdentity = idB
        ui.lastSeekDir = 1
        ui.consecutiveSeekCount = 2

        ui.clearSeekPreviewForIdentity(idA)
        assertEquals(21_000L, ui.activeSeekPreviewMs(idB))
        assertEquals(1_000L, ui.activeSeekOriginMs(idB))
        assertEquals(2, ui.consecutiveSeekCount)

        assertFalse(
            ui.commitPendingSeekIfValid(
                expectedIdentity = idA,
                expectedTargetMs = 15_000L,
                currentIdentityProvider = { idB },
                controller = null,
            ),
        )
        assertEquals(21_000L, ui.activeSeekPreviewMs(idB))
        assertEquals(1_000L, ui.activeSeekOriginMs(idB))

        ui.cancelTouchSeek(idA)
        assertEquals(21_000L, ui.activeSeekPreviewMs(idB))

        // Matching identity clears preview cleanly if live identity already moved away
        assertFalse(
            ui.commitPendingSeekIfValid(
                expectedIdentity = idB,
                expectedTargetMs = 21_000L,
                currentIdentityProvider = { PlaybackSeekIdentity(12L, "epA", "v1", "srcA", "https://example.test/a.wav") },
                controller = null,
            ),
        )
        assertNull(ui.seekPreviewMs)
        assertNull(ui.seekPreviewIdentity)
    }

    @Test
    fun resetSeekStateForIdentityChangePreservesMatchingActivePreview() {
        val idB = PlaybackSeekIdentity(21L, "epB", "v1", "srcB", "https://example.test/b.wav")
        val ui = PlayerOverlayUiState(isMobileTouch = false)
        ui.seekPreviewIdentity = idB
        ui.seekOriginMs = 2_000L
        ui.seekPreviewMs = 12_000L
        ui.lastSeekIdentity = idB
        ui.consecutiveSeekCount = 3

        ui.resetSeekStateForIdentityChange(idB)
        assertEquals(12_000L, ui.activeSeekPreviewMs(idB))
        assertEquals(2_000L, ui.activeSeekOriginMs(idB))
        assertEquals(3, ui.consecutiveSeekCount)
    }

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
