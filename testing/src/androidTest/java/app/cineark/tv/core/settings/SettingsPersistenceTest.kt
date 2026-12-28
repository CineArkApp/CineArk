package app.cineark.tv.core.settings

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsPersistenceTest {
    @Test
    fun presetAndCustomChangesSurviveReopeningWithoutOverwritingUnrelatedSettings() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = "settings-test-${UUID.randomUUID()}"
        val prefs = context.getSharedPreferences(file, Context.MODE_PRIVATE)
        try {
            val store = AppSettingsStore(prefs, settings = AppSettingsStore.Settings())
            store.setIsolatedAccountMode(true)
            store.applyPlaybackBufferPreset("标准")
            assertFalse(store.state.value.readAheadEnabled)
            store.applyPlaybackBufferPreset("高码率大缓冲")
            assertEquals(90, store.state.value.customBufferDurationSec)
            assertEquals(160, store.state.value.customBufferMemoryMb)
            store.setCustomBufferDurationSec(500)
            store.setCustomBufferMemoryMb(10)
            store.applyVideoVersionPreset("流畅省流")
            assertEquals("省流 ≤8M", store.state.value.videoPrefBitrate)
            store.setVideoPrefBitrate("中等 ≤15M")
            val restored = AppSettingsStore(prefs, settings = store.state.value).state.value
            assertEquals(store.state.value, restored)
            assertTrue(restored.isolatedAccountMode)
            assertTrue(restored.readAheadEnabled)
            assertEquals("自定义", restored.playbackBufferMode)
            assertEquals(180, restored.customBufferDurationSec)
            assertEquals(32, restored.customBufferMemoryMb)
            assertEquals("自定义", restored.defaultVideoVersion)
            assertEquals("中等 ≤15M", restored.videoPrefBitrate)
            assertEquals("封顶 1080p", restored.videoPrefResolution)
        } finally {
            context.deleteSharedPreferences(file)
        }
    }
}
