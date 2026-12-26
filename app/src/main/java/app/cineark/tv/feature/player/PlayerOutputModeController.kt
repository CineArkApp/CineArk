package app.cineark.tv.feature.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.cineark.tv.BuildConfig
import app.cineark.tv.feature.player.audio.ActiveAudioOutputPath
import app.cineark.tv.core.settings.AudioOutputMode
import app.cineark.tv.feature.player.audio.AudioOutputRuntimeState
import app.cineark.tv.feature.player.dv.ActiveDvOutputPath
import app.cineark.tv.core.settings.DolbyVisionCompatMode
import app.cineark.tv.feature.player.dv.DolbyVisionRuntimeState
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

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
    @Volatile var currentSourceDvProfile: String? = null

    private val audioRuntimeGeneration = AtomicInteger(0)
    /** 管线/渲染器生命周期代次：仅在重建或释放播放器时递增，预加载切集复用渲染器时保持不变。 */
    private val dvPipelineGeneration = AtomicInteger(0)
    /** 单集/媒体项代次分配器：全局单调递增且永不复用，确保同 Profile 或 A→B→A 切集旧回调均失效。 */
    private val dvMediaItemTokenAllocator = AtomicLong(0L)
    /** 当前激活媒体项代次：仅在发布新管线/新集初始状态前推进，或释放/失效时推进。 */
    private val activeDvMediaItemGeneration = AtomicLong(0L)

    fun allocateDvMediaItemGeneration(): Long = dvMediaItemTokenAllocator.incrementAndGet()

    fun currentDvPipelineGeneration(): Int = dvPipelineGeneration.get()

    fun currentDvMediaItemGeneration(): Long = activeDvMediaItemGeneration.get()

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
        val gen = dvPipelineGeneration.incrementAndGet()
        activeDvMediaItemGeneration.set(dvMediaItemTokenAllocator.incrementAndGet())
        dvRuntimeState = DolbyVisionRuntimeState(
            configuredMode = dvCompatMode,
            activePath = if (forceDvFallback) ActiveDvOutputPath.FALLBACK_HDR10 else ActiveDvOutputPath.NATIVE,
            sourceProfile = currentSourceDvProfile,
            fallbackReason = if (forceDvFallback) "异常自动降级" else null,
        )
        return gen
    }

    fun resetDvForNextEpisode(sourceDvProfile: String?, targetMediaItemGen: Long? = null): Long {
        val currentActive = activeDvMediaItemGeneration.get()
        val maxAllocated = dvMediaItemTokenAllocator.get()
        val nextMediaItemGen = if (
            targetMediaItemGen != null &&
            targetMediaItemGen > currentActive &&
            targetMediaItemGen <= maxAllocated
        ) {
            targetMediaItemGen
        } else {
            dvMediaItemTokenAllocator.incrementAndGet()
        }
        activeDvMediaItemGeneration.set(nextMediaItemGen)
        currentSourceDvProfile = sourceDvProfile
        dvRuntimeState = DolbyVisionRuntimeState(
            configuredMode = dvCompatMode,
            activePath = ActiveDvOutputPath.NATIVE,
            sourceProfile = sourceDvProfile,
        )
        return nextMediaItemGen
    }

    fun applyAudioRuntimeIfCurrent(gen: Int, state: AudioOutputRuntimeState): Boolean {
        if (audioRuntimeGeneration.get() != gen) return false
        audioRuntimeState = state
        return true
    }

    fun applyDvRuntimeIfCurrent(pipelineGen: Int, mediaItemGen: Long, state: DolbyVisionRuntimeState): Boolean {
        if (dvPipelineGeneration.get() != pipelineGen) return false
        if (activeDvMediaItemGeneration.get() != mediaItemGen) return false
        dvRuntimeState = state
        return true
    }

    fun invalidateAudioRuntime() {
        audioRuntimeGeneration.incrementAndGet()
    }

    fun invalidateDvRuntime() {
        dvPipelineGeneration.incrementAndGet()
        activeDvMediaItemGeneration.set(dvMediaItemTokenAllocator.incrementAndGet())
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
