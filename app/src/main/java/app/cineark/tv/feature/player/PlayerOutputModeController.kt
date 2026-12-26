package app.cineark.tv.feature.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.cineark.tv.BuildConfig
import app.cineark.tv.feature.player.audio.ActiveAudioOutputPath
import app.cineark.tv.feature.player.audio.AudioOutputMode
import app.cineark.tv.feature.player.audio.AudioOutputRuntimeState
import app.cineark.tv.feature.player.dv.ActiveDvOutputPath
import app.cineark.tv.feature.player.dv.DolbyVisionCompatMode
import app.cineark.tv.feature.player.dv.DolbyVisionRuntimeState
import java.util.concurrent.atomic.AtomicInteger

/**
 * 音频输出模式与杜比视界兼容模式运行时状态控制器：
 * 集中管理直通/PCM 切换、倍速临时切 PCM、DV P7 兼容策略与世代号防串写。
 */
internal class PlayerOutputModeController {
    var audioOutputMode: AudioOutputMode by mutableStateOf(AudioOutputMode.defaultForPlatform(BuildConfig.IS_TV_FLAVOR))
    var audioRuntimeState: AudioOutputRuntimeState by mutableStateOf(
        AudioOutputRuntimeState(
            configuredMode = audioOutputMode,
            activePath = if (audioOutputMode == AudioOutputMode.PCM) {
                ActiveAudioOutputPath.FFMPEG_PCM
            } else {
                ActiveAudioOutputPath.SYSTEM_PASSTHROUGH
            },
        ),
    )
    var forcePcmAudioForSpeed: Boolean = false
    var dvCompatMode: DolbyVisionCompatMode by mutableStateOf(DolbyVisionCompatMode.DEFAULT)
    var dvRuntimeState: DolbyVisionRuntimeState by mutableStateOf(DolbyVisionRuntimeState())
    var currentSourceDvProfile: String? = null

    private val audioRuntimeGeneration = AtomicInteger(0)
    private val dvRuntimeGeneration = AtomicInteger(0)

    fun resetForPrepare(
        configuredAudioMode: AudioOutputMode,
        configuredDvMode: DolbyVisionCompatMode,
        sourceDvProfile: String?,
    ) {
        audioOutputMode = configuredAudioMode
        dvCompatMode = configuredDvMode
        currentSourceDvProfile = sourceDvProfile
        forcePcmAudioForSpeed = false
    }

    fun stageAudioRuntimeForBuild(forceFfmpegFallback: Boolean): Pair<AudioOutputMode, Int> {
        val usePreferFfmpeg = audioOutputMode == AudioOutputMode.PCM || forceFfmpegFallback
        val effectiveAudioMode = if (usePreferFfmpeg || forcePcmAudioForSpeed) {
            AudioOutputMode.PCM
        } else {
            audioOutputMode
        }
        val gen = audioRuntimeGeneration.incrementAndGet()
        audioRuntimeState = AudioOutputRuntimeState(
            configuredMode = audioOutputMode,
            activePath = if (effectiveAudioMode == AudioOutputMode.PCM) {
                ActiveAudioOutputPath.FFMPEG_PCM
            } else {
                ActiveAudioOutputPath.SYSTEM_PASSTHROUGH
            },
        )
        return effectiveAudioMode to gen
    }

    fun stageDvRuntimeForBuild(forceDvFallback: Boolean): Int {
        val gen = dvRuntimeGeneration.incrementAndGet()
        dvRuntimeState = DolbyVisionRuntimeState(
            configuredMode = dvCompatMode,
            activePath = if (forceDvFallback) ActiveDvOutputPath.FALLBACK_HDR10 else ActiveDvOutputPath.NATIVE,
            sourceProfile = currentSourceDvProfile,
            fallbackReason = if (forceDvFallback) "异常自动降级" else null,
        )
        return gen
    }

    fun resetDvForNextEpisode(sourceDvProfile: String?) {
        currentSourceDvProfile = sourceDvProfile
        dvRuntimeGeneration.incrementAndGet()
        dvRuntimeState = DolbyVisionRuntimeState(
            configuredMode = dvCompatMode,
            activePath = ActiveDvOutputPath.NATIVE,
            sourceProfile = sourceDvProfile,
        )
    }

    fun applyAudioRuntimeIfCurrent(gen: Int, state: AudioOutputRuntimeState): Boolean {
        if (audioRuntimeGeneration.get() != gen) return false
        audioRuntimeState = state
        return true
    }

    fun applyDvRuntimeIfCurrent(gen: Int, state: DolbyVisionRuntimeState): Boolean {
        if (dvRuntimeGeneration.get() != gen) return false
        dvRuntimeState = state
        return true
    }

    fun invalidateAudioRuntime() {
        audioRuntimeGeneration.incrementAndGet()
    }

    fun formatCurrentAudioOutputSummary(
        forceFfmpegFallback: Boolean,
    ): String = audioRuntimeState.formatHudSummary(
        speedForcedPcm = forcePcmAudioForSpeed,
        recoveryForcedPcm = forceFfmpegFallback && audioOutputMode != AudioOutputMode.PCM,
    )

    fun isAlreadyAtDvBaseLayer(retriedWithDvFallback: Boolean): Boolean =
        retriedWithDvFallback ||
            dvRuntimeState.activePath == ActiveDvOutputPath.CONVERTED_HDR10 ||
            dvRuntimeState.activePath == ActiveDvOutputPath.FALLBACK_HDR10
}
