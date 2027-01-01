package app.cineark.tv.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppNavigationBackCooldownTest {

    @Test
    fun swallowsBackPressWithinCooldownWindowAfterPlayerExit() {
        assertTrue(shouldSwallowPostPlayerExitBack(lastPlayerExitElapsedMs = 10_000L, nowElapsedMs = 10_000L))
        assertTrue(shouldSwallowPostPlayerExitBack(lastPlayerExitElapsedMs = 10_000L, nowElapsedMs = 10_250L))
        assertTrue(shouldSwallowPostPlayerExitBack(lastPlayerExitElapsedMs = 10_000L, nowElapsedMs = 10_499L))
    }

    @Test
    fun allowsBackPressAfterCooldownOrWithoutPriorPlayerExit() {
        assertFalse(shouldSwallowPostPlayerExitBack(lastPlayerExitElapsedMs = 10_000L, nowElapsedMs = 10_500L))
        assertFalse(shouldSwallowPostPlayerExitBack(lastPlayerExitElapsedMs = 10_000L, nowElapsedMs = 11_200L))
        assertFalse(shouldSwallowPostPlayerExitBack(lastPlayerExitElapsedMs = Long.MIN_VALUE, nowElapsedMs = 10_000L))
        assertFalse(shouldSwallowPostPlayerExitBack(lastPlayerExitElapsedMs = 10_000L, nowElapsedMs = 9_900L))
        assertFalse(shouldSwallowPostPlayerExitBack(lastPlayerExitElapsedMs = 10_000L, nowElapsedMs = 10_100L, cooldownMs = 0L))
    }
}
