package app.cineark.tv.feature.settings

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsControlsRemoteTest {
    @Test
    fun deferredInputPhaseMaintainsZeroFocusVacuumInvariants() {
        assertTrue(deferredContainerCanFocus(DeferredInputPhase.BROWSING))
        assertTrue(deferredContainerCanFocus(DeferredInputPhase.ENTERING_EDIT))
        assertFalse(deferredContainerCanFocus(DeferredInputPhase.EDITING))
        assertTrue(deferredContainerCanFocus(DeferredInputPhase.EXITING_EDIT))

        assertTrue(deferredContainerUsesLeftRail(DeferredInputPhase.BROWSING))
        assertFalse(deferredContainerUsesLeftRail(DeferredInputPhase.ENTERING_EDIT))
        assertFalse(deferredContainerUsesLeftRail(DeferredInputPhase.EDITING))
        assertFalse(deferredContainerUsesLeftRail(DeferredInputPhase.EXITING_EDIT))
    }
}
