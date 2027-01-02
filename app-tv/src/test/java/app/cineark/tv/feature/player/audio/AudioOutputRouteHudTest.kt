package app.cineark.tv.feature.player.audio

import androidx.media3.common.C
import app.cineark.tv.core.settings.AudioOutputMode
import app.cineark.tv.feature.player.HudTextTone
import app.cineark.tv.feature.player.PlayerMediaStats
import app.cineark.tv.feature.player.VideoDecodeMode
import app.cineark.tv.feature.player.buildPlayerInfoHudModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioOutputRouteHudTest {

    @Test
    fun androidDeviceTypeMapsAccuratelyAcrossApiLevels() {
        assertEquals(AudioOutputRouteType.HDMI_EARC, resolveAudioOutputRouteType(29))
        assertEquals(AudioOutputRouteType.HDMI_ARC, resolveAudioOutputRouteType(10))
        assertEquals(AudioOutputRouteType.HDMI, resolveAudioOutputRouteType(9))
        assertEquals(AudioOutputRouteType.SPDIF, resolveAudioOutputRouteType(6))
        assertEquals(AudioOutputRouteType.SPEAKER, resolveAudioOutputRouteType(2))
        assertEquals(AudioOutputRouteType.SPEAKER, resolveAudioOutputRouteType(24))
        assertEquals(AudioOutputRouteType.BLUETOOTH, resolveAudioOutputRouteType(8))
        assertEquals(AudioOutputRouteType.BLUETOOTH, resolveAudioOutputRouteType(26))
        assertEquals(AudioOutputRouteType.WIRED_HEADSET, resolveAudioOutputRouteType(4))
        assertEquals(AudioOutputRouteType.USB, resolveAudioOutputRouteType(11))
        assertEquals(AudioOutputRouteType.UNKNOWN, resolveAudioOutputRouteType(0))
    }

    @Test
    fun trueHdOverHdmiArcUsesHonestSystemHandoffCopyAndInfoTone() {
        val state = AudioOutputRuntimeState(
            configuredMode = AudioOutputMode.SYSTEM,
            activePath = ActiveAudioOutputPath.SYSTEM_PASSTHROUGH,
        )
        val model = buildPlayerInfoHudModel(
            stats = PlayerMediaStats(
                videoWidth = 3840,
                videoHeight = 2160,
                videoCodec = "HEVC",
                videoDecodeMode = VideoDecodeMode.HARDWARE,
                audioCodec = "TrueHD",
                audioChannels = 8,
                audioSampleRate = 48_000,
                audioOutputState = state,
                audioTrackEncoding = C.ENCODING_DOLBY_TRUEHD,
                audioTrackSampleRate = 48_000,
                audioTrackChannels = 8,
                audioOutputRoute = AudioOutputRouteType.HDMI_ARC,
            ),
        )
        val row = model.rows.first { it.label == "输出" }
        assertEquals("HDMI ARC 输出 · 48 kHz · 7.1（可能转码）", row.segments.joinToString("") { it.text })
        assertEquals(HudTextTone.INFO, row.segments.first().tone)
    }

    @Test
    fun losslessOverEarcAndLossyOverArcStayNormalWithoutMisleadingPassthroughClaim() {
        val state = AudioOutputRuntimeState(
            configuredMode = AudioOutputMode.SYSTEM,
            activePath = ActiveAudioOutputPath.SYSTEM_PASSTHROUGH,
        )
        assertEquals(
            "HDMI eARC 输出 · 48 kHz · 7.1",
            state.formatDetailedHudOutput(
                trackEncoding = C.ENCODING_DOLBY_TRUEHD,
                trackSampleRate = 48_000,
                trackChannels = 8,
                routeType = AudioOutputRouteType.HDMI_EARC,
            ),
        )
        assertEquals(
            AudioOutputHudTone.NORMAL,
            state.resolveHudTone(
                trackEncoding = C.ENCODING_DOLBY_TRUEHD,
                routeType = AudioOutputRouteType.HDMI_EARC,
            ),
        )
        assertEquals(
            "HDMI ARC 输出 · 48 kHz · 5.1",
            state.formatDetailedHudOutput(
                trackEncoding = C.ENCODING_E_AC3_JOC,
                trackSampleRate = 48_000,
                trackChannels = 6,
                routeType = AudioOutputRouteType.HDMI_ARC,
            ),
        )
        assertEquals(
            "光纤输出 · 48 kHz · 5.1",
            state.formatDetailedHudOutput(
                trackEncoding = C.ENCODING_AC3,
                trackSampleRate = 48_000,
                trackChannels = 6,
                routeType = AudioOutputRouteType.SPDIF,
            ),
        )
        assertFalse(state.isDegraded(trackEncoding = C.ENCODING_AC3, routeType = AudioOutputRouteType.SPDIF))
    }

    @Test
    fun impossiblePassthroughRoutesFlagWarningWithPlainChineseReason() {
        val state = AudioOutputRuntimeState(
            configuredMode = AudioOutputMode.SYSTEM,
            activePath = ActiveAudioOutputPath.SYSTEM_PASSTHROUGH,
        )
        assertEquals(
            "扬声器解码 · 48 kHz · 7.1",
            state.formatDetailedHudOutput(
                trackEncoding = C.ENCODING_DOLBY_TRUEHD,
                trackSampleRate = 48_000,
                trackChannels = 8,
                routeType = AudioOutputRouteType.SPEAKER,
            ),
        )
        assertTrue(state.isDegraded(trackEncoding = C.ENCODING_DOLBY_TRUEHD, routeType = AudioOutputRouteType.SPEAKER))

        assertEquals(
            "光纤输出 · 48 kHz · 7.1（不支持无损）",
            state.formatDetailedHudOutput(
                trackEncoding = C.ENCODING_DTS_HD,
                trackSampleRate = 48_000,
                trackChannels = 8,
                routeType = AudioOutputRouteType.SPDIF,
            ),
        )
        assertTrue(state.isDegraded(trackEncoding = C.ENCODING_DTS_HD, routeType = AudioOutputRouteType.SPDIF))

        assertEquals(
            "光纤输出 · 48 kHz · 5.1（不支持 DD+）",
            state.formatDetailedHudOutput(
                trackEncoding = C.ENCODING_E_AC3,
                trackSampleRate = 48_000,
                trackChannels = 6,
                routeType = AudioOutputRouteType.SPDIF,
            ),
        )
        assertTrue(state.isDegraded(trackEncoding = C.ENCODING_E_AC3, routeType = AudioOutputRouteType.SPDIF))
    }

    @Test
    fun iecFallbackToArcNeverStacksDoubleParentheses() {
        val fallback = AudioOutputRuntimeState(
            configuredMode = AudioOutputMode.IEC61937,
            activePath = ActiveAudioOutputPath.SYSTEM_PASSTHROUGH,
            fallbackReason = "IEC 避让：输出不支持 8ch HBR",
        )
        assertEquals(
            "HDMI ARC 输出 · 48 kHz · 7.1（IEC 避让：输出不支持 8ch HBR）",
            fallback.formatDetailedHudOutput(
                trackEncoding = C.ENCODING_DOLBY_TRUEHD,
                trackSampleRate = 48_000,
                trackChannels = 8,
                routeType = AudioOutputRouteType.HDMI_ARC,
            ),
        )
        assertEquals(
            AudioOutputHudTone.WARNING,
            fallback.resolveHudTone(
                trackEncoding = C.ENCODING_DOLBY_TRUEHD,
                routeType = AudioOutputRouteType.HDMI_ARC,
            ),
        )
    }
}
