package app.cineark.tv.feature.player

import androidx.compose.ui.focus.FocusRequester
import app.cineark.tv.core.settings.AppSettingsStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MobilePlayerBackTest {
    private val ui = PlayerOverlayUiState()
    private var exits = 0

    private fun back(confirm: Boolean = true, skipVisible: Boolean = false) {
        ui.handleBack(
            settings = AppSettingsStore.Settings(doubleBackToExitPlayer = confirm),
            showSkipPill = skipVisible,
            promptSegKey = null,
            videoFocusRequester = FocusRequester(),
            onDismissSkipPrompt = {},
            onBack = { exits++ },
        )
    }

    @Test
    fun firstBackCountsWithOrWithoutControls() {
        for (visible in listOf(true, false)) {
            val previousExits = exits
            ui.osdVisible = visible
            back()
            assertFalse(ui.osdVisible)
            assertTrue(ui.exitHintVisible)
            assertEquals(previousExits, exits)
            back()
            assertFalse(ui.exitHintVisible)
            assertEquals(previousExits + 1, exits)
        }
    }

    @Test
    fun skipPromptAppearingAfterControlsCloseDoesNotRequireThirdBack() {
        ui.osdVisible = true
        back()
        back(skipVisible = true)
        assertEquals(1, exits)
    }

    @Test
    fun closingChapterDrawerDoesNotArmExit() {
        ui.chapterDrawerVisible = true
        ui.returnToOsdOnOverlayClose = true
        back()
        assertFalse(ui.chapterDrawerVisible)
        assertTrue(ui.osdVisible)
        assertFalse(ui.exitHintVisible)
        back()
        assertEquals(0, exits)
        back()
        assertEquals(1, exits)
    }

    @Test
    fun disablingConfirmationAllowsSingleBackWithControls() {
        ui.osdVisible = true
        back(confirm = false)
        assertEquals(1, exits)
    }
}
