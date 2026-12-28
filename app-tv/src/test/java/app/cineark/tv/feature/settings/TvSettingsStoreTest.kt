package app.cineark.tv.feature.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TvSettingsStoreTest {

    @Test
    fun decodeAppliesDefaultsClampingAndLenientFallback() {
        val defaults = TvSettingsStore.decode(emptyMap<String, Any?>())
        assertEquals(TvSettings(), defaults)

        val custom = TvSettingsStore.decode(
            mapOf(
                "seek_step_ms" to 15_000L,
                "seek_delay_sec" to 3,
                "card_glow_enabled" to false,
                "card_border_breathing" to false,
                "exp_unpin_focus" to true,
                "auto_match_frame_rate" to true,
                "refresh_rate_switch_delay_ms" to 9_999,
            ),
            strict = true,
        )
        assertEquals(15_000L, custom.seekStepMs)
        assertEquals(3, custom.seekDelaySec)
        assertEquals(false, custom.cardGlowEnabled)
        assertEquals(false, custom.cardBorderBreathingEnabled)
        assertEquals(true, custom.expUnpinLeftFocus)
        assertEquals(true, custom.autoMatchFrameRate)
        assertEquals(5_000, custom.refreshRateSwitchDelayMs)

        val lenient = TvSettingsStore.decode(
            mapOf("seek_step_ms" to "bad", "auto_match_frame_rate" to 1),
            strict = false,
        )
        assertEquals(30_000L, lenient.seekStepMs)
        assertEquals(false, lenient.autoMatchFrameRate)
    }

    @Test
    fun schemaValidatesTypesStrictly() {
        assertEquals(7, TvSettingsStore.SCHEMA.keys.size)
        TvSettingsStore.SCHEMA.validate("seek_step_ms", 15_000L)
        TvSettingsStore.SCHEMA.validate("seek_delay_sec", 3)
        TvSettingsStore.SCHEMA.validate("auto_match_frame_rate", true)
        TvSettingsStore.SCHEMA.validate("refresh_rate_switch_delay_ms", 2_000)

        val badCases = listOf(
            "seek_step_ms" to 15_000,
            "seek_delay_sec" to 3L,
            "card_glow_enabled" to "true",
            "auto_match_frame_rate" to 1,
            "unknown_key" to true,
        )
        for ((key, value) in badCases) {
            val err = runCatching { TvSettingsStore.SCHEMA.validate(key, value) }.exceptionOrNull()
            assertTrue(key, err is IllegalArgumentException && err.message.orEmpty().contains(key))
        }
    }
}
