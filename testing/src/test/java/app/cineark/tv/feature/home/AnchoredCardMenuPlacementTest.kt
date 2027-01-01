package app.cineark.tv.feature.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AnchoredCardMenuPlacementTest {

    @Test
    fun mobilePlacesBelowLeftAlignedForTopLeftCardAndRightAlignedForTopRightCard() {
        val leftCard = computeAnchoredCardMenuPlacement(
            anchorLeft = 48,
            anchorTop = 600,
            anchorRight = 700,
            anchorBottom = 1100,
            menuWidth = 700,
            menuHeight = 520,
            containerWidth = 1440,
            containerHeight = 3168,
            gapPx = 24,
            horizontalMarginPx = 42,
            topSafeMarginPx = 120,
            bottomSafeMarginPx = 100,
            preferSidePlacement = false,
        )
        assertEquals(48, leftCard.x)
        assertEquals(1124, leftCard.y)
        assertEquals(0f, leftCard.pivotY, 0.001f)

        val rightCard = computeAnchoredCardMenuPlacement(
            anchorLeft = 740,
            anchorTop = 600,
            anchorRight = 1392,
            anchorBottom = 1100,
            menuWidth = 700,
            menuHeight = 520,
            containerWidth = 1440,
            containerHeight = 3168,
            gapPx = 24,
            horizontalMarginPx = 42,
            topSafeMarginPx = 120,
            bottomSafeMarginPx = 100,
            preferSidePlacement = false,
        )
        assertEquals(1392 - 700, rightCard.x)
        assertEquals(1124, rightCard.y)
    }

    @Test
    fun mobileFlipsAboveWhenNearBottomEdge() {
        val bottomCard = computeAnchoredCardMenuPlacement(
            anchorLeft = 48,
            anchorTop = 2400,
            anchorRight = 700,
            anchorBottom = 2900,
            menuWidth = 700,
            menuHeight = 520,
            containerWidth = 1440,
            containerHeight = 3168,
            gapPx = 24,
            horizontalMarginPx = 42,
            topSafeMarginPx = 120,
            bottomSafeMarginPx = 100,
            preferSidePlacement = false,
        )
        assertEquals(48, bottomCard.x)
        assertEquals(2400 - 520 - 24, bottomCard.y)
        assertEquals(1f, bottomCard.pivotY, 0.001f)
    }

    @Test
    fun tvPrefersRightSideAndFlipsLeftOnRightmostColumn() {
        val leftCol = computeAnchoredCardMenuPlacement(
            anchorLeft = 96,
            anchorTop = 260,
            anchorRight = 500,
            anchorBottom = 540,
            menuWidth = 268,
            menuHeight = 200,
            containerWidth = 1920,
            containerHeight = 1080,
            gapPx = 14,
            horizontalMarginPx = 28,
            topSafeMarginPx = 24,
            bottomSafeMarginPx = 24,
            preferSidePlacement = true,
        )
        assertEquals(514, leftCol.x)
        assertEquals(260, leftCol.y)
        assertEquals(0f, leftCol.pivotX, 0.001f)

        val rightCol = computeAnchoredCardMenuPlacement(
            anchorLeft = 1480,
            anchorTop = 260,
            anchorRight = 1860,
            anchorBottom = 540,
            menuWidth = 268,
            menuHeight = 200,
            containerWidth = 1920,
            containerHeight = 1080,
            gapPx = 14,
            horizontalMarginPx = 28,
            topSafeMarginPx = 24,
            bottomSafeMarginPx = 24,
            preferSidePlacement = true,
        )
        assertEquals(1480 - 268 - 14, rightCol.x)
        assertEquals(260, rightCol.y)
        assertEquals(1f, rightCol.pivotX, 0.001f)
    }

    @Test
    fun invalidAnchorFallsBackToCenter() {
        val centered = computeAnchoredCardMenuPlacement(
            anchorLeft = 0,
            anchorTop = 0,
            anchorRight = 0,
            anchorBottom = 0,
            menuWidth = 300,
            menuHeight = 200,
            containerWidth = 1000,
            containerHeight = 800,
            gapPx = 12,
            horizontalMarginPx = 20,
            topSafeMarginPx = 20,
            bottomSafeMarginPx = 20,
            preferSidePlacement = false,
        )
        assertEquals(350, centered.x)
        assertEquals(300, centered.y)
        assertTrue(centered.pivotX == 0.5f && centered.pivotY == 0.5f)
    }
}
