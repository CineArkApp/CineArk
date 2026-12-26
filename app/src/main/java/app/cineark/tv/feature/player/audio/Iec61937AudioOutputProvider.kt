package app.cineark.tv.feature.player.audio

import android.content.Context
import app.cineark.tv.core.settings.AudioOutputMode
import android.media.AudioAttributes as AndroidAudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.media3.common.C
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioOutput
import androidx.media3.exoplayer.audio.AudioOutputProvider
import androidx.media3.exoplayer.audio.AudioTrackAudioOutputProvider
import app.cineark.tv.feature.player.PlayerDiagnosticLogger
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Media3 1.9.3 [AudioOutputProvider] 封装：
 * - 对 AC-3 / E-AC-3 (DD+/Atmos) / DTS / DTS-HD (MA/HRA/DTS:X) / TrueHD 在安全路由上走 FFmpeg `spdif` IEC61937 直通；
 * - 路由非 HDMI/SPDIF（如喇叭/蓝牙/耳机）、缺少 `.so`、不支持 HBR 8ch 或 `AudioTrack` 初始化失败时，
 *   自动降级至系统直通（[AudioTrackAudioOutputProvider]）或通知上层回退 FFmpeg PCM 软解；
 * - 对 `DefaultAudioSink` 暴露 **`sourceEncoding` / `sourceSampleRate` / `sourceChannelMask`**，
 *   底层 `AudioTrack` 实际使用 `ENCODING_IEC61937` 与承载采样率/声道数。
 */
@UnstableApi
internal class Iec61937AudioOutputProvider(
    context: Context,
    private val delegate: AudioOutputProvider = AudioTrackAudioOutputProvider.Builder(context).build(),
    private val routingGuard: Iec61937RoutingGuard = AndroidIec61937RoutingGuard(context),
    private val nativeAvailableProvider: () -> Boolean = { SpdifMuxer.isNativeAvailable },
    private val minBufferSizeQuery: (carrierSampleRate: Int, carrierChannelMask: Int) -> Int = { rate, mask ->
        AudioTrack.getMinBufferSize(rate, mask, AudioFormat.ENCODING_IEC61937)
    },
    private val packetizerFactory: (Iec61937StreamSpec) -> Iec61937Packetizer? = { spec -> SpdifMuxer.create(spec) },
    private val trackSinkFactory: (Iec61937StreamSpec, AudioOutputProvider.OutputConfig, Int) -> Iec61937TrackSink =
        { spec, outputConfig, bufferSizeBytes -> createAndroidIecTrackSink(spec, outputConfig, bufferSizeBytes) },
    private val onRuntimeStateChanged: (AudioOutputRuntimeState) -> Unit = {},
) : AudioOutputProvider {
    private data class PlanKey(
        val encoding: Int,
        val sampleRate: Int,
        val channelMask: Int,
        val audioSessionId: Int,
        val isTunneling: Boolean,
    )

    private data class PendingIecPlan(
        val spec: Iec61937StreamSpec,
        val formatConfig: AudioOutputProvider.FormatConfig,
        val carrierBufferSizeBytes: Int,
    )

    private val failedIecEncodings: MutableSet<Int> = Collections.newSetFromMap(ConcurrentHashMap())
    private val routeBlockedEncodings: MutableSet<Int> = Collections.newSetFromMap(ConcurrentHashMap())
    private val pendingIecPlans = ConcurrentHashMap<PlanKey, PendingIecPlan>()
    private val listeners = CopyOnWriteArraySet<AudioOutputProvider.Listener>()
    private var unregisterRouteListener: (() -> Unit)? = null
    private var released = false

    @Volatile
    private var lastLoggedSupportKey: String? = null

    override fun getFormatSupport(formatConfig: AudioOutputProvider.FormatConfig): AudioOutputProvider.FormatSupport {
        val fmt = formatConfig.format
        val spec = Iec61937FormatResolver.resolveIec61937Spec(fmt.sampleMimeType, fmt.sampleRate, fmt.channelCount)
        if (spec != null) {
            val check = evaluateIecEligibility(spec)
            if (check.bufferSizeBytes != null) {
                logFormatSupportOnce(
                    key = "iec:${spec.sourceMimeType}:${spec.sourceSampleRate}:${fmt.channelCount}:${check.bufferSizeBytes}",
                    message = "getFormatSupport IEC READY mime=${spec.sourceMimeType} src=${spec.sourceSampleRate}Hz/${fmt.channelCount}ch carrier=${spec.carrierSampleRate}Hz/${spec.carrierChannelCount}ch minBuf=${check.minBufferBytes} carrierBuf=${check.bufferSizeBytes}",
                )
                return AudioOutputProvider.FormatSupport.Builder()
                    .setFormatSupportLevel(AudioOutputProvider.FORMAT_SUPPORTED_DIRECTLY)
                    .build()
            }
            val delegated = delegate.getFormatSupport(formatConfig)
            val fallbackPath = if (delegated.supportLevel == AudioOutputProvider.FORMAT_SUPPORTED_DIRECTLY) {
                ActiveAudioOutputPath.SYSTEM_PASSTHROUGH
            } else {
                ActiveAudioOutputPath.FFMPEG_PCM
            }
            logFormatSupportOnce(
                key = "skip:${spec.sourceMimeType}:${spec.sourceSampleRate}:${fmt.channelCount}:${check.fallbackReason}:${delegated.supportLevel}",
                message = "getFormatSupport IEC SKIP mime=${spec.sourceMimeType} src=${spec.sourceSampleRate}Hz/${fmt.channelCount}ch reason=${check.fallbackReason} delegateLevel=${delegated.supportLevel} next=$fallbackPath",
            )
            reportState(fallbackPath, null, check.fallbackReason)
            return delegated
        }
        return delegate.getFormatSupport(formatConfig)
    }

    override fun getOutputConfig(formatConfig: AudioOutputProvider.FormatConfig): AudioOutputProvider.OutputConfig {
        val fmt = formatConfig.format
        val spec = Iec61937FormatResolver.resolveIec61937Spec(fmt.sampleMimeType, fmt.sampleRate, fmt.channelCount)
        if (spec != null) {
            val check = evaluateIecEligibility(spec)
            val carrierBuf = check.bufferSizeBytes
            if (carrierBuf != null) {
                // CRITICAL: Return sourceEncoding & sourceSampleRate so DefaultAudioSink never sees ENCODING_IEC61937 (13).
                val config = AudioOutputProvider.OutputConfig.Builder()
                    .setEncoding(spec.sourceEncoding)
                    .setSampleRate(spec.sourceSampleRate)
                    .setChannelMask(spec.sourceChannelMask)
                    .setBufferSize(carrierBuf)
                    .setAudioAttributes(formatConfig.audioAttributes)
                    .setAudioSessionId(formatConfig.audioSessionId)
                    .setVirtualDeviceId(formatConfig.virtualDeviceId)
                    .setIsTunneling(formatConfig.enableTunneling)
                    .setIsOffload(false)
                    .setUsePlaybackParameters(false)
                    .setUseOffloadGapless(false)
                    .build()
                pendingIecPlans[planKey(config)] = PendingIecPlan(spec, formatConfig, carrierBuf)
                PlayerDiagnosticLogger.i(
                    PlayerDiagnosticLogger.TAG_AUDIO,
                    "getOutputConfig IEC plan codec=${spec.codecId} srcEnc=${PlayerDiagnosticLogger.formatAudioEncodingName(spec.sourceEncoding)} srcRate=${spec.sourceSampleRate} carrierRate=${spec.carrierSampleRate} carrierCh=${spec.carrierChannelCount} buf=$carrierBuf dtshdRate=${spec.dtshdRate}",
                )
                return config
            }
        }
        return delegate.getOutputConfig(formatConfig)
    }

    override fun getAudioOutput(outputConfig: AudioOutputProvider.OutputConfig): AudioOutput {
        val plan = pendingIecPlans[planKey(outputConfig)] ?: return delegate.getAudioOutput(outputConfig)
        val effectiveBufSize = outputConfig.bufferSize.takeIf { it > 0 } ?: plan.carrierBufferSizeBytes
        val frameSize = plan.spec.carrierChannelCount * 2
        val alignedBufSize = if (effectiveBufSize % frameSize == 0) {
            effectiveBufSize
        } else {
            effectiveBufSize + (frameSize - (effectiveBufSize % frameSize))
        }

        // Re-check routing immediately before creating AudioTrack to prevent race on hot-plug.
        val route = routingGuard.evaluateRoute()
        if (!Iec61937RoutePolicy.isSpecAllowedOnRoute(plan.spec, route)) {
            val reason = Iec61937RoutePolicy.fallbackReasonForSpec(plan.spec, route)
            PlayerDiagnosticLogger.w(
                PlayerDiagnosticLogger.TAG_AUDIO,
                "getAudioOutput IEC blocked by hot-plug route check: codec=${plan.spec.codecId} reason=$reason",
            )
            pendingIecPlans.remove(planKey(outputConfig))
            return fallbackToDelegateOrThrow(plan, reason, null)
        }

        var packetizer: Iec61937Packetizer? = null
        return try {
            packetizer = packetizerFactory(plan.spec)
                ?: throw IllegalStateException("FFmpeg spdif muxer 创建失败")
            val trackSink = trackSinkFactory(plan.spec, outputConfig, alignedBufSize)
            PlayerDiagnosticLogger.i(
                PlayerDiagnosticLogger.TAG_AUDIO,
                "getAudioOutput IEC61937_ACTIVE codec=${plan.spec.codecId} carrier=${plan.spec.carrierLabel} buf=$alignedBufSize sessionId=${outputConfig.audioSessionId}",
            )
            reportState(ActiveAudioOutputPath.IEC61937_ACTIVE, plan.spec.carrierLabel, null)
            Iec61937AudioOutput(
                sink = trackSink,
                spec = plan.spec,
                carrierBufferSizeBytes = alignedBufSize,
                packetizer = packetizer,
                onRoutingBecameUnsafe = { deviceType ->
                    PlayerDiagnosticLogger.w(
                        PlayerDiagnosticLogger.TAG_AUDIO,
                        "onRoutingBecameUnsafe device=${PlayerDiagnosticLogger.formatAudioDeviceTypeName(deviceType)} encoding=${PlayerDiagnosticLogger.formatAudioEncodingName(plan.spec.sourceEncoding)}",
                    )
                    routeBlockedEncodings.add(plan.spec.sourceEncoding)
                    pendingIecPlans.remove(planKey(outputConfig))
                    reportState(ActiveAudioOutputPath.SYSTEM_PASSTHROUGH, null, "IEC 路由变更，已自动避让")
                    notifyFormatSupportChanged()
                },
            )
        } catch (t: Throwable) {
            runCatching { packetizer?.close() }
            pendingIecPlans.remove(planKey(outputConfig))
            failedIecEncodings.add(plan.spec.sourceEncoding)
            PlayerDiagnosticLogger.e(
                PlayerDiagnosticLogger.TAG_AUDIO,
                "getAudioOutput IEC failed codec=${plan.spec.codecId}: ${t.javaClass.simpleName}: ${t.message}",
                t,
            )
            fallbackToDelegateOrThrow(plan, "IEC 初始化失败，已自动降级", t)
        }
    }

    private fun fallbackToDelegateOrThrow(
        plan: PendingIecPlan,
        reason: String,
        cause: Throwable?,
    ): AudioOutput {
        val delegateSupport = runCatching { delegate.getFormatSupport(plan.formatConfig) }.getOrNull()
        if (delegateSupport?.supportLevel == AudioOutputProvider.FORMAT_SUPPORTED_DIRECTLY) {
            val fallbackConfig = runCatching { delegate.getOutputConfig(plan.formatConfig) }.getOrNull()
            if (fallbackConfig != null) {
                val fallbackOutput = runCatching { delegate.getAudioOutput(fallbackConfig) }.getOrNull()
                if (fallbackOutput != null) {
                    PlayerDiagnosticLogger.i(
                        PlayerDiagnosticLogger.TAG_AUDIO,
                        "fallbackToDelegate -> SYSTEM_PASSTHROUGH codec=${plan.spec.codecId} enc=${PlayerDiagnosticLogger.formatAudioEncodingName(fallbackConfig.encoding)} reason=$reason",
                    )
                    reportState(ActiveAudioOutputPath.SYSTEM_PASSTHROUGH, null, reason)
                    return fallbackOutput
                }
            }
        }
        PlayerDiagnosticLogger.w(
            PlayerDiagnosticLogger.TAG_AUDIO,
            "fallbackToDelegate -> FFMPEG_PCM codec=${plan.spec.codecId} reason=$reason",
        )
        reportState(ActiveAudioOutputPath.FFMPEG_PCM, null, reason)
        notifyFormatSupportChanged()
        throw if (cause != null) {
            AudioOutputProvider.InitializationException(cause)
        } else {
            AudioOutputProvider.InitializationException()
        }
    }

    override fun addListener(listener: AudioOutputProvider.Listener) {
        listeners.add(listener)
        delegate.addListener(listener)
        if (unregisterRouteListener == null && !released) {
            unregisterRouteListener = routingGuard.registerListener {
                routeBlockedEncodings.clear()
                notifyFormatSupportChanged()
            }
        }
    }

    override fun removeListener(listener: AudioOutputProvider.Listener) {
        listeners.remove(listener)
        delegate.removeListener(listener)
    }

    override fun setClock(clock: Clock) {
        delegate.setClock(clock)
    }

    override fun release() {
        if (released) return
        released = true
        unregisterRouteListener?.invoke()
        unregisterRouteListener = null
        pendingIecPlans.clear()
        listeners.clear()
        delegate.release()
    }

    private data class EligibilityResult(
        val bufferSizeBytes: Int?,
        val fallbackReason: String?,
        val minBufferBytes: Int = -1,
    )

    private fun evaluateIecEligibility(spec: Iec61937StreamSpec): EligibilityResult {
        if (spec.sourceEncoding in failedIecEncodings) {
            return EligibilityResult(null, "本场次 IEC 异常已降级")
        }
        if (spec.sourceEncoding in routeBlockedEncodings) {
            return EligibilityResult(null, "IEC 路由变更，已自动避让")
        }
        if (!nativeAvailableProvider()) {
            return EligibilityResult(null, "未打包 spdif 组件")
        }
        val route = routingGuard.evaluateRoute()
        if (!Iec61937RoutePolicy.isSpecAllowedOnRoute(spec, route)) {
            return EligibilityResult(null, Iec61937RoutePolicy.fallbackReasonForSpec(spec, route))
        }
        val minBuf = runCatching { minBufferSizeQuery(spec.carrierSampleRate, spec.carrierChannelMask) }
            .getOrDefault(-1)
        val carrierBuf = Iec61937FormatResolver.computeCarrierBufferSizeBytes(
            minBufferBytes = minBuf,
            carrierChannelCount = spec.carrierChannelCount,
            isHighBitrate = spec.isHighBitrate,
        )
        return if (carrierBuf != null) {
            EligibilityResult(carrierBuf, null, minBuf)
        } else {
            EligibilityResult(null, "系统不支持 IEC 采样率/声道", minBuf)
        }
    }

    private fun logFormatSupportOnce(key: String, message: String) {
        if (key != lastLoggedSupportKey) {
            lastLoggedSupportKey = key
            PlayerDiagnosticLogger.i(PlayerDiagnosticLogger.TAG_AUDIO, message)
        }
    }

    private fun notifyFormatSupportChanged() {
        listeners.forEach { listener ->
            runCatching { listener.onFormatSupportChanged() }
        }
    }

    private fun reportState(
        path: ActiveAudioOutputPath,
        carrierLabel: String?,
        fallbackReason: String?,
    ) {
        onRuntimeStateChanged(
            AudioOutputRuntimeState(
                configuredMode = AudioOutputMode.IEC61937,
                activePath = path,
                carrierLabel = carrierLabel,
                fallbackReason = fallbackReason,
            ),
        )
    }

    private fun planKey(config: AudioOutputProvider.OutputConfig): PlanKey = PlanKey(
        encoding = config.encoding,
        sampleRate = config.sampleRate,
        channelMask = config.channelMask,
        audioSessionId = config.audioSessionId,
        isTunneling = config.isTunneling,
    )

    companion object {
        private fun createAndroidIecTrackSink(
            spec: Iec61937StreamSpec,
            outputConfig: AudioOutputProvider.OutputConfig,
            bufferSizeBytes: Int,
        ): Iec61937TrackSink {
            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_IEC61937)
                .setSampleRate(spec.carrierSampleRate)
                .setChannelMask(spec.carrierChannelMask)
                .build()
            val attrs = AndroidAudioAttributes.Builder()
                .setUsage(AndroidAudioAttributes.USAGE_MEDIA)
                .setContentType(AndroidAudioAttributes.CONTENT_TYPE_MOVIE)
                .build()
            val sessionId = outputConfig.audioSessionId.takeIf { it != C.AUDIO_SESSION_ID_UNSET } ?: 0
            val track = AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(format)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(bufferSizeBytes)
                .setSessionId(sessionId)
                .build()
            if (track.state != AudioTrack.STATE_INITIALIZED) {
                runCatching { track.release() }
                throw IllegalStateException("IEC61937 AudioTrack init failed (state=${track.state}, rate=${spec.carrierSampleRate}, ch=${spec.carrierChannelCount})")
            }
            return AndroidIec61937TrackSink(track)
        }
    }
}
