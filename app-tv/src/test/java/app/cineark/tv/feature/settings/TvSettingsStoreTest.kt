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
                "tv_auto_play_hero_trailer" to false,
                "tv_server_library_layouts" to """{"srv1":{"hidden":["v2"],"order":["v1","v3"]}}""",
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
        assertEquals(false, custom.autoPlayHeroTrailer)
        assertEquals("""{"srv1":{"hidden":["v2"],"order":["v1","v3"]}}""", custom.serverLibraryLayouts)

        val lenient = TvSettingsStore.decode(
            mapOf("seek_step_ms" to "bad", "auto_match_frame_rate" to 1, "tv_auto_play_hero_trailer" to "nope"),
            strict = false,
        )
        assertEquals(30_000L, lenient.seekStepMs)
        assertEquals(false, lenient.autoMatchFrameRate)
        assertEquals(true, lenient.autoPlayHeroTrailer)
    }

    @Test
    fun schemaValidatesTypesStrictly() {
        assertEquals(9, TvSettingsStore.SCHEMA.keys.size)
        TvSettingsStore.SCHEMA.validate("seek_step_ms", 15_000L)
        TvSettingsStore.SCHEMA.validate("seek_delay_sec", 3)
        TvSettingsStore.SCHEMA.validate("auto_match_frame_rate", true)
        TvSettingsStore.SCHEMA.validate("refresh_rate_switch_delay_ms", 2_000)
        TvSettingsStore.SCHEMA.validate("tv_auto_play_hero_trailer", false)
        TvSettingsStore.SCHEMA.validate("tv_server_library_layouts", "")

        val badCases = listOf(
            "seek_step_ms" to 15_000,
            "seek_delay_sec" to 3L,
            "card_glow_enabled" to "true",
            "auto_match_frame_rate" to 1,
            "tv_auto_play_hero_trailer" to "false",
            "tv_server_library_layouts" to 123,
            "unknown_key" to true,
        )
        for ((key, value) in badCases) {
            val err = runCatching { TvSettingsStore.SCHEMA.validate(key, value) }.exceptionOrNull()
            assertTrue(key, err is IllegalArgumentException && err.message.orEmpty().contains(key))
        }
    }

    @Test
    fun lowSpecDeviceDefaultsDisableAutoPlayHeroTrailerUnlessUserOverrides() {
        assertEquals(
            false,
            resolveDefaultAutoPlayHeroTrailer(
                supported64BitAbis = emptyArray(),
                isLowRamDevice = false,
                totalRamBytes = 4_000_000_000L,
            ),
        )
        assertEquals(
            false,
            resolveDefaultAutoPlayHeroTrailer(
                supported64BitAbis = arrayOf("arm64-v8a"),
                isLowRamDevice = true,
                totalRamBytes = 4_000_000_000L,
            ),
        )
        assertEquals(
            false,
            resolveDefaultAutoPlayHeroTrailer(
                supported64BitAbis = arrayOf("arm64-v8a"),
                isLowRamDevice = false,
                totalRamBytes = 2_000_000_000L,
            ),
        )
        assertEquals(
            true,
            resolveDefaultAutoPlayHeroTrailer(
                supported64BitAbis = arrayOf("arm64-v8a"),
                isLowRamDevice = false,
                totalRamBytes = 4_000_000_000L,
            ),
        )

        val lowSpecDefaults = TvSettingsStore.decode(
            emptyMap<String, Any?>(),
            defaultAutoPlayHeroTrailer = false,
        )
        assertEquals(false, lowSpecDefaults.autoPlayHeroTrailer)

        val explicitEnableOnLowSpec = TvSettingsStore.decode(
            mapOf(TvSettingsStore.K_AUTO_PLAY_HERO_TRAILER to true),
            defaultAutoPlayHeroTrailer = false,
        )
        assertEquals(true, explicitEnableOnLowSpec.autoPlayHeroTrailer)
    }

    @Test
    fun cacheStatusSplitAvoidsDuplicatingTotalAndPreservesDetail() {
        val (detail, tag) = splitCacheStatusDisplay("占用 24.5 MB（图片 15.2 MB · 数据 9.3 MB）")
        assertEquals("图片 15.2 MB · 数据 9.3 MB", detail)
        assertEquals("占用 24.5 MB", tag)

        val (emptyDetail, emptyTag) = splitCacheStatusDisplay(null)
        assertEquals("清理海报、弹幕与缩略图缓存", emptyDetail)
        assertEquals("清理", emptyTag)
    }
}
