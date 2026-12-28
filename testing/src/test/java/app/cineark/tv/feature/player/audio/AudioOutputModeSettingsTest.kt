package app.cineark.tv.feature.player.audio

import app.cineark.tv.BuildConfig
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.settings.AudioOutputMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class AudioOutputModeSettingsTest {

    @Test
    fun defaultMatchesPlatformFlavor() {
        assertEquals(AudioOutputMode.IEC61937, AudioOutputMode.defaultForPlatform(isTv = true))
        assertEquals(AudioOutputMode.SYSTEM, AudioOutputMode.defaultForPlatform(isTv = false))
        assertEquals(
            AudioOutputMode.defaultForPlatform(BuildConfig.IS_TV_FLAVOR).prefValue,
            AppSettingsStore.DEFAULT_AUDIO_OUTPUT_MODE,
        )
    }

    @Test
    fun parsesValidAndUnknownPrefValues() {
        assertEquals(AudioOutputMode.IEC61937, AudioOutputMode.fromPrefValueOrNull("iec61937"))
        assertEquals(AudioOutputMode.SYSTEM, AudioOutputMode.fromPrefValueOrNull(" SYSTEM "))
        assertEquals(AudioOutputMode.PCM, AudioOutputMode.fromPrefValueOrNull("pcm"))
        assertNull(AudioOutputMode.fromPrefValueOrNull("legacy"))
        assertNull(AudioOutputMode.fromPrefValueOrNull(null))
        assertEquals(AudioOutputMode.IEC61937, AudioOutputMode.fromPrefValue("unknown", isTv = true))
        assertEquals(AudioOutputMode.SYSTEM, AudioOutputMode.fromPrefValue("unknown", isTv = false))
    }

    @Test
    fun decodeSettingsValidatesAudioOutputModeInStrictAndLenientModes() {
        val defaultDecoded = AppSettingsStore.decodeSettings(emptyMap<String, Any?>(), strict = true)
        assertEquals(AppSettingsStore.DEFAULT_AUDIO_OUTPUT_MODE, defaultDecoded.audioOutputMode)

        val pcmDecoded = AppSettingsStore.decodeSettings(mapOf("audio_output_mode" to "pcm"), strict = true)
        assertEquals("pcm", pcmDecoded.audioOutputMode)
        assertEquals(AudioOutputMode.PCM, pcmDecoded.audioOutputModeEnum)

        val lenientFallback = AppSettingsStore.decodeSettings(mapOf("audio_output_mode" to "bad_val"), strict = false)
        assertEquals(AppSettingsStore.DEFAULT_AUDIO_OUTPUT_MODE, lenientFallback.audioOutputMode)

        val strictFailed = runCatching {
            AppSettingsStore.decodeSettings(mapOf("audio_output_mode" to "bad_val"), strict = true)
        }.isFailure
        assertEquals(true, strictFailed)
    }

    @Test
    fun runtimeStateFormatsHudSummaryAccurately() {
        val iecActive = AudioOutputRuntimeState(
            configuredMode = AudioOutputMode.IEC61937,
            activePath = ActiveAudioOutputPath.IEC61937_ACTIVE,
            carrierLabel = "HBR 192kHz 8ch",
        )
        assertEquals("IEC 源码直通 · HBR 192kHz 8ch", iecActive.formatHudSummary())
        assertEquals("FFmpeg 软解 PCM（倍速临时切换）", iecActive.formatHudSummary(speedForcedPcm = true))
        assertEquals("FFmpeg 软解 PCM（异常自动降级）", iecActive.formatHudSummary(recoveryForcedPcm = true))

        val fallback = AudioOutputRuntimeState(
            configuredMode = AudioOutputMode.IEC61937,
            activePath = ActiveAudioOutputPath.SYSTEM_PASSTHROUGH,
            fallbackReason = "未打包 spdif 组件",
        )
        assertEquals("系统直通（未打包 spdif 组件）", fallback.formatHudSummary())

        val systemPlain = AudioOutputRuntimeState(
            configuredMode = AudioOutputMode.SYSTEM,
            activePath = ActiveAudioOutputPath.SYSTEM_PASSTHROUGH,
        )
        assertEquals("系统直通", systemPlain.formatHudSummary())

        val pcmPlain = AudioOutputRuntimeState(
            configuredMode = AudioOutputMode.PCM,
            activePath = ActiveAudioOutputPath.FFMPEG_PCM,
        )
        assertEquals("FFmpeg 软解 PCM", pcmPlain.formatHudSummary())

        val sysPcmPlain = AudioOutputRuntimeState(
            configuredMode = AudioOutputMode.IEC61937,
            activePath = ActiveAudioOutputPath.SYSTEM_PCM,
        )
        assertEquals("系统解码 PCM", sysPcmPlain.formatHudSummary())

        val sysPcmFallback = AudioOutputRuntimeState(
            configuredMode = AudioOutputMode.IEC61937,
            activePath = ActiveAudioOutputPath.SYSTEM_PCM,
            fallbackReason = "IEC 路由变更，已自动避让",
        )
        assertEquals("系统解码 PCM（IEC 路由变更，已自动避让）", sysPcmFallback.formatHudSummary())
    }

    @Test
    fun platformEntriesEffectiveFallbackAndMobileLabelsStayClean() {
        assertEquals(AudioOutputMode.entries, AudioOutputMode.entriesForPlatform(isTv = true))
        assertEquals(listOf(AudioOutputMode.SYSTEM, AudioOutputMode.PCM), AudioOutputMode.entriesForPlatform(isTv = false))

        assertEquals(AudioOutputMode.IEC61937, AudioOutputMode.effectiveForPlatform(AudioOutputMode.IEC61937, isTv = true))
        assertEquals(AudioOutputMode.SYSTEM, AudioOutputMode.effectiveForPlatform(AudioOutputMode.IEC61937, isTv = false))
        assertEquals(AudioOutputMode.PCM, AudioOutputMode.effectiveForPlatform(AudioOutputMode.PCM, isTv = true))
        assertEquals(AudioOutputMode.PCM, AudioOutputMode.effectiveForPlatform(AudioOutputMode.PCM, isTv = false))

        val fromTvBackup = AppSettingsStore.decodeSettings(mapOf("audio_output_mode" to "iec61937"), strict = true)
        assertEquals("iec61937", fromTvBackup.audioOutputMode)
        val expectedEffective = if (BuildConfig.IS_TV_FLAVOR) AudioOutputMode.IEC61937 else AudioOutputMode.SYSTEM
        assertEquals(expectedEffective, fromTvBackup.audioOutputModeEnum)

        val forbidden = listOf("极光", "电视", "盒子", "IEC")
        listOf(AudioOutputMode.SYSTEM, AudioOutputMode.PCM).forEach { mode ->
            val texts = listOf(
                mode.labelFor(isTv = false),
                mode.shortLabelFor(isTv = false),
                mode.subtitleFor(isTv = false),
                mode.descriptionFor(isTv = false),
            )
            texts.forEach { text ->
                forbidden.forEach { word ->
                    assertFalse("移动端文案不应包含 '$word': $text", text.contains(word))
                }
            }
        }
    }
}
