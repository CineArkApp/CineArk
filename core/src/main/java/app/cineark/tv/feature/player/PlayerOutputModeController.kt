package app.cineark.tv.feature.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.Format
import androidx.media3.common.util.Util
import app.cineark.tv.core.clientPlatform
import app.cineark.tv.feature.player.audio.ActiveAudioOutputPath
import app.cineark.tv.core.settings.AudioOutputMode
import app.cineark.tv.feature.player.audio.AudioOutputRouteType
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
    var audioOutputMode: AudioOutputMode by mutableStateOf(AudioOutputMode.defaultForPlatform(clientPlatform.isTv))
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
    @Volatile var activeAudioDecoderName: String? = null

    internal data class AudioTrackHardwareSpec(
        val encoding: Int = Format.NO_VALUE,
        val sampleRate: Int = 0,
        val channels: Int = 0,
    )

    private val audioRuntimeGeneration = AtomicInteger(0)
    private var activeAudioOutputToken: Long = 0L
    private var activeAudioOutputEncoding: Int? = null
    var activeAudioTrackSpec: AudioTrackHardwareSpec? = null
        private set
    var activeAudioOutputRoute: AudioOutputRouteType = AudioOutputRouteType.UNKNOWN
        private set
    private val preloadedAudioDecoders = HashMap<Long, String>()
    private val preloadedAudioTrackSpecs = HashMap<Long, AudioTrackHardwareSpec>()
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
        activeAudioDecoderName = null
        activeAudioOutputToken = 0L
        activeAudioOutputEncoding = null
        activeAudioTrackSpec = null
        activeAudioOutputRoute = AudioOutputRouteType.UNKNOWN
        preloadedAudioDecoders.clear()
        preloadedAudioTrackSpecs.clear()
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

    fun stageDvRuntimeForBuild(
        forceDvFallback: Boolean,
        fallbackReason: String? = null,
        forceDvP81Fallback: Boolean = false,
    ): Int {
        val gen = dvPipelineGeneration.incrementAndGet()
        activeDvMediaItemGeneration.set(dvMediaItemTokenAllocator.incrementAndGet())
        val initialPath = when {
            forceDvFallback -> ActiveDvOutputPath.FALLBACK_HDR10
            forceDvP81Fallback && dvCompatMode == DolbyVisionCompatMode.NATIVE -> ActiveDvOutputPath.CONVERTED_P81
            else -> ActiveDvOutputPath.NATIVE
        }
        val initialReason = when {
            forceDvFallback -> fallbackReason ?: "异常自动降级"
            forceDvP81Fallback && dvCompatMode == DolbyVisionCompatMode.NATIVE -> "P7 原生解码失败，已自动转 P8.1"
            else -> null
        }
        dvRuntimeState = DolbyVisionRuntimeState(
            configuredMode = dvCompatMode,
            activePath = initialPath,
            sourceProfile = currentSourceDvProfile,
            fallbackReason = initialReason,
            isBaseLayerActive = forceDvFallback,
        )
        return gen
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun resetDvForNextEpisode(
        sourceDvProfile: String?,
        targetMediaItemGen: Long? = null,
    ): Long {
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
            isBaseLayerActive = false,
        )
        preloadedAudioDecoders.keys.removeAll { it < nextMediaItemGen }
        preloadedAudioTrackSpecs.keys.removeAll { it < nextMediaItemGen }
        val preloadedDecoder = preloadedAudioDecoders.remove(nextMediaItemGen)
        val preloadedSpec = preloadedAudioTrackSpecs.remove(nextMediaItemGen)
        val preloadedEncoding = preloadedSpec?.encoding
        if (preloadedSpec != null) {
            activeAudioTrackSpec = preloadedSpec
        }
        if (preloadedDecoder != null) {
            activeAudioDecoderName = preloadedDecoder
        } else if (preloadedEncoding != null && !Util.isEncodingLinearPcm(preloadedEncoding)) {
            activeAudioDecoderName = null
        }
        if (preloadedDecoder != null || preloadedEncoding != null) {
            val cur = audioRuntimeState
            audioRuntimeState = when {
                preloadedEncoding != null && Util.isEncodingLinearPcm(preloadedEncoding) -> {
                    val nextPath = classifyPcmAudioPath(activeAudioDecoderName, forceFfmpegFallback = false, configuredMode = audioOutputMode)
                    activeAudioOutputEncoding = null
                    cur.copy(
                        configuredMode = audioOutputMode,
                        activePath = nextPath,
                        carrierLabel = null,
                        fallbackReason = if (cur.activePath == ActiveAudioOutputPath.SYSTEM_PCM || cur.activePath == ActiveAudioOutputPath.FFMPEG_PCM) cur.fallbackReason else null,
                    )
                }
                preloadedEncoding != null -> {
                    activeAudioDecoderName = null
                    when {
                        cur.activePath == ActiveAudioOutputPath.IEC61937_ACTIVE &&
                            (activeAudioOutputEncoding == null || activeAudioOutputEncoding == preloadedEncoding) -> cur
                        cur.activePath == ActiveAudioOutputPath.SYSTEM_PASSTHROUGH &&
                            (activeAudioOutputEncoding == null || activeAudioOutputEncoding == preloadedEncoding) -> cur
                        else -> {
                            activeAudioOutputEncoding = null
                            AudioOutputRuntimeState(
                                configuredMode = audioOutputMode,
                                activePath = ActiveAudioOutputPath.SYSTEM_PASSTHROUGH,
                            )
                        }
                    }
                }
                else -> {
                    val nextPath = classifyPcmAudioPath(preloadedDecoder, forceFfmpegFallback = false, configuredMode = audioOutputMode)
                    activeAudioOutputEncoding = null
                    cur.copy(
                        configuredMode = audioOutputMode,
                        activePath = nextPath,
                        carrierLabel = null,
                        fallbackReason = if (cur.activePath == ActiveAudioOutputPath.SYSTEM_PCM || cur.activePath == ActiveAudioOutputPath.FFMPEG_PCM) cur.fallbackReason else null,
                    )
                }
            }
        }
        return nextMediaItemGen
    }

    fun applyAudioRuntimeIfCurrent(
        gen: Int,
        state: AudioOutputRuntimeState,
        outputToken: Long? = null,
        sourceEncoding: Int? = null,
    ): Boolean {
        if (audioRuntimeGeneration.get() != gen) return false
        if (outputToken != null && outputToken < activeAudioOutputToken) return false
        if (outputToken != null) activeAudioOutputToken = outputToken
        val isPcm = state.activePath == ActiveAudioOutputPath.SYSTEM_PCM ||
            state.activePath == ActiveAudioOutputPath.FFMPEG_PCM
        activeAudioOutputEncoding = if (isPcm) null else sourceEncoding
        if (!isPcm) {
            activeAudioDecoderName = null
        }
        val refinedState = if (isPcm) {
            val resolvedPath = if (activeAudioDecoderName != null) {
                classifyPcmAudioPath(activeAudioDecoderName, forceFfmpegFallback = false, configuredMode = state.configuredMode)
            } else {
                state.activePath
            }
            state.copy(activePath = resolvedPath)
        } else {
            state
        }
        audioRuntimeState = refinedState
        return true
    }

    fun onAudioDecoderInitialized(audioGen: Int, mediaItemGen: Long?, decoderName: String): Boolean {
        if (audioRuntimeGeneration.get() != audioGen) return false
        val activeMediaGen = activeDvMediaItemGeneration.get()
        if (mediaItemGen != null && mediaItemGen != activeMediaGen) {
            if (mediaItemGen > activeMediaGen) {
                preloadedAudioDecoders[mediaItemGen] = decoderName
            }
            return false
        }
        activeAudioDecoderName = decoderName
        val cur = audioRuntimeState
        if (cur.activePath == ActiveAudioOutputPath.SYSTEM_PCM ||
            cur.activePath == ActiveAudioOutputPath.FFMPEG_PCM ||
            audioOutputMode == AudioOutputMode.PCM
        ) {
            val nextPath = classifyPcmAudioPath(decoderName, forceFfmpegFallback = false, configuredMode = audioOutputMode)
            if (cur.activePath != nextPath) {
                audioRuntimeState = cur.copy(activePath = nextPath)
                return true
            }
        }
        return false
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun onAudioTrackInitialized(
        audioGen: Int,
        mediaItemGen: Long?,
        encoding: Int,
        sampleRate: Int = 0,
        channels: Int = 0,
    ): Boolean {
        if (audioRuntimeGeneration.get() != audioGen) return false
        val newSpec = AudioTrackHardwareSpec(encoding = encoding, sampleRate = sampleRate, channels = channels)
        val activeMediaGen = activeDvMediaItemGeneration.get()
        if (mediaItemGen != null && mediaItemGen != activeMediaGen) {
            if (mediaItemGen > activeMediaGen) {
                preloadedAudioTrackSpecs[mediaItemGen] = newSpec
            }
            return false
        }
        val specChanged = activeAudioTrackSpec != newSpec
        activeAudioTrackSpec = newSpec
        val cur = audioRuntimeState
        val isPcm = Util.isEncodingLinearPcm(encoding)
        val encodingChangedToOtherNonPcm = !isPcm && activeAudioOutputEncoding != null && activeAudioOutputEncoding != encoding
        val nextPath = when {
            isPcm -> classifyPcmAudioPath(activeAudioDecoderName, forceFfmpegFallback = false, configuredMode = audioOutputMode)
            cur.activePath == ActiveAudioOutputPath.IEC61937_ACTIVE &&
                (activeAudioOutputEncoding == null || activeAudioOutputEncoding == encoding) -> ActiveAudioOutputPath.IEC61937_ACTIVE
            cur.activePath == ActiveAudioOutputPath.SYSTEM_PASSTHROUGH -> ActiveAudioOutputPath.SYSTEM_PASSTHROUGH
            else -> ActiveAudioOutputPath.SYSTEM_PASSTHROUGH
        }
        if (isPcm || encodingChangedToOtherNonPcm) {
            activeAudioOutputEncoding = null
        }
        if (!isPcm) {
            activeAudioDecoderName = null
        }
        if (cur.activePath != nextPath) {
            val nextFallbackReason = if (
                isPcm && (cur.activePath == ActiveAudioOutputPath.SYSTEM_PCM || cur.activePath == ActiveAudioOutputPath.FFMPEG_PCM)
            ) {
                cur.fallbackReason
            } else {
                null
            }
            audioRuntimeState = cur.copy(
                activePath = nextPath,
                carrierLabel = if (nextPath == ActiveAudioOutputPath.IEC61937_ACTIVE) cur.carrierLabel else null,
                fallbackReason = nextFallbackReason,
            )
            return true
        } else if (encodingChangedToOtherNonPcm &&
            cur.activePath == ActiveAudioOutputPath.SYSTEM_PASSTHROUGH &&
            cur.fallbackReason != null
        ) {
            audioRuntimeState = cur.copy(fallbackReason = null)
            return true
        }
        return specChanged
    }

    fun onAudioOutputRouteChanged(audioGen: Int, route: AudioOutputRouteType): Boolean {
        if (audioRuntimeGeneration.get() != audioGen) return false
        if (activeAudioOutputRoute == route) return false
        activeAudioOutputRoute = route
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
        activeAudioDecoderName = null
        activeAudioOutputToken = 0L
        activeAudioOutputEncoding = null
        activeAudioTrackSpec = null
        activeAudioOutputRoute = AudioOutputRouteType.UNKNOWN
        preloadedAudioDecoders.clear()
        preloadedAudioTrackSpecs.clear()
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
            (dvRuntimeState.activePath == ActiveDvOutputPath.FALLBACK_HDR10 && dvRuntimeState.isBaseLayerActive)

    companion object {
        internal fun classifyPcmAudioPath(
            decoderName: String?,
            forceFfmpegFallback: Boolean,
            configuredMode: AudioOutputMode,
        ): ActiveAudioOutputPath = when {
            decoderName?.contains("ffmpeg", ignoreCase = true) == true -> ActiveAudioOutputPath.FFMPEG_PCM
            !decoderName.isNullOrBlank() -> ActiveAudioOutputPath.SYSTEM_PCM
            forceFfmpegFallback || configuredMode == AudioOutputMode.PCM -> ActiveAudioOutputPath.FFMPEG_PCM
            else -> ActiveAudioOutputPath.SYSTEM_PCM
        }
    }
}
