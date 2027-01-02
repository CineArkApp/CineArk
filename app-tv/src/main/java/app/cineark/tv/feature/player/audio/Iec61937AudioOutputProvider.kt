package app.cineark.tv.feature.player.audio

import android.content.Context
import app.cineark.tv.core.settings.AudioOutputMode
import android.media.AudioAttributes as AndroidAudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.audio.AudioOutput
import androidx.media3.exoplayer.audio.AudioOutputProvider
import androidx.media3.exoplayer.audio.AudioTrackAudioOutputProvider
import app.cineark.tv.feature.player.PlayerDiagnosticLogger
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** 等待必须发生在播放线程开轨前，超时交由 Media3 处理，不抢占尚未释放的 HAL 流。 */
@UnstableApi
private fun requireIecReleaseComplete(awaitRelease: () -> Boolean) {
    if (!awaitRelease()) {
        PlayerDiagnosticLogger.w(PlayerDiagnosticLogger.TAG_AUDIO, "Timed out waiting for previous IEC61937 AudioTrack release")
        throw AudioOutputProvider.InitializationException()
    }
}

/** 从 IEC 切到系统直通或 PCM 时，新播放器也要等待原播放器释放。 */
@UnstableApi
internal class AfterIecAudioOutputProvider(
    private val delegate: AudioOutputProvider,
    private val pcmOnly: Boolean,
    private val awaitRelease: () -> Boolean = { AndroidIec61937TrackSink.awaitPendingReleases() },
) : AudioOutputProvider by delegate {
    override fun getFormatSupport(formatConfig: AudioOutputProvider.FormatConfig): AudioOutputProvider.FormatSupport {
        if (pcmOnly && formatConfig.format.sampleMimeType != MimeTypes.AUDIO_RAW) {
            return AudioOutputProvider.FormatSupport.Builder()
                .setFormatSupportLevel(AudioOutputProvider.FORMAT_UNSUPPORTED)
                .build()
        }
        return delegate.getFormatSupport(formatConfig)
    }

    override fun getAudioOutput(outputConfig: AudioOutputProvider.OutputConfig): AudioOutput {
        requireIecReleaseComplete(awaitRelease)
        return delegate.getAudioOutput(outputConfig)
    }
}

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
    private val onRuntimeStateEvent: ((outputToken: Long, sourceEncoding: Int, state: AudioOutputRuntimeState) -> Unit)? = null,
    private val positionTrackerFactory: (Iec61937StreamSpec) -> Iec61937PositionTracker = { spec ->
        Iec61937PositionTracker(
            carrierSampleRate = spec.carrierSampleRate,
            carrierFrameSize = spec.carrierChannelCount * 2,
        )
    },
    private val activeAudioDecoderNameProvider: () -> String? = { null },
    private val awaitPendingIecRelease: () -> Boolean = { AndroidIec61937TrackSink.awaitPendingReleases() },
    private val onRouteChanged: (AudioOutputRouteType) -> Unit = {},
) : AudioOutputProvider {
    private data class PlanKey(
        val encoding: Int,
        val sampleRate: Int,
        val channelMask: Int,
        val isTunneling: Boolean,
    )

    private data class PendingIecPlan(
        val spec: Iec61937StreamSpec,
        val formatConfig: AudioOutputProvider.FormatConfig,
        val carrierBufferSizeBytes: Int,
    )

    private sealed interface PlanEntry {
        data class Active(val plan: PendingIecPlan) : PlanEntry
        data class Rejected(val reason: String, val cause: Throwable?) : PlanEntry
    }

    private val failedIecEncodings: MutableSet<Int> = Collections.newSetFromMap(ConcurrentHashMap())
    private val routeBlockedEncodings: MutableSet<Int> = Collections.newSetFromMap(ConcurrentHashMap())
    private val pendingIecPlans = ConcurrentHashMap<PlanKey, PlanEntry>()
    private val activeIecOutputs = ConcurrentHashMap<Long, Iec61937AudioOutput>()
    private val lastSkipReasonsByEncoding = ConcurrentHashMap<Int, String>()
    private val nextOutputToken = AtomicLong(0L)
    private val activeOutputToken = AtomicLong(0L)
    private val listeners = CopyOnWriteArraySet<AudioOutputProvider.Listener>()
    private var unregisterRouteListener: (() -> Unit)? = null
    @Volatile
    private var released = false

    @Volatile
    private var pendingRouteFallbackReason: String? = null

    @Volatile
    private var lastLoggedSupportKey: String? = null

    override fun getFormatSupport(formatConfig: AudioOutputProvider.FormatConfig): AudioOutputProvider.FormatSupport {
        val fmt = formatConfig.format
        val spec = Iec61937FormatResolver.resolveIec61937Spec(fmt.sampleMimeType, fmt.sampleRate, fmt.channelCount)
        if (spec != null) {
            val check = evaluateIecEligibility(spec)
            if (check.bufferSizeBytes != null) {
                lastSkipReasonsByEncoding.remove(spec.sourceEncoding)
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
                ActiveAudioOutputPath.SYSTEM_PCM
            }
            check.fallbackReason?.let { lastSkipReasonsByEncoding[spec.sourceEncoding] = it }
            logFormatSupportOnce(
                key = "skip:${spec.sourceMimeType}:${spec.sourceSampleRate}:${fmt.channelCount}:${check.fallbackReason}:${delegated.supportLevel}",
                message = "getFormatSupport IEC SKIP mime=${spec.sourceMimeType} src=${spec.sourceSampleRate}Hz/${fmt.channelCount}ch reason=${check.fallbackReason} delegateLevel=${delegated.supportLevel} next=$fallbackPath",
            )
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
                pendingIecPlans[planKey(config)] = PlanEntry.Active(PendingIecPlan(spec, formatConfig, carrierBuf))
                PlayerDiagnosticLogger.i(
                    PlayerDiagnosticLogger.TAG_AUDIO,
                    "getOutputConfig IEC plan codec=${spec.codecId} srcEnc=${PlayerDiagnosticLogger.formatAudioEncodingName(spec.sourceEncoding)} srcRate=${spec.sourceSampleRate} carrierRate=${spec.carrierSampleRate} carrierCh=${spec.carrierChannelCount} buf=$carrierBuf dtshdRate=${spec.dtshdRate}",
                )
                return config
            }
        }
        val delegated = delegate.getOutputConfig(formatConfig)
        pendingIecPlans.remove(planKey(delegated))
        return delegated
    }

    override fun getAudioOutput(outputConfig: AudioOutputProvider.OutputConfig): AudioOutput {
        val outputToken = nextOutputToken.incrementAndGet()
        val key = planKey(outputConfig)
        val entry = pendingIecPlans[key]
        if (entry is PlanEntry.Rejected) {
            PlayerDiagnosticLogger.w(
                PlayerDiagnosticLogger.TAG_AUDIO,
                "getAudioOutput IEC retry short-circuited enc=${PlayerDiagnosticLogger.formatAudioEncodingName(outputConfig.encoding)} reason=${entry.reason}",
            )
            throw if (entry.cause != null) {
                AudioOutputProvider.InitializationException(entry.cause)
            } else {
                AudioOutputProvider.InitializationException()
            }
        }
        // 覆盖所有开轨分支（含热拔、已失败编码的系统回退）。等待后再读取路由。
        requireIecReleaseComplete(awaitPendingIecRelease)
        if (released) throw AudioOutputProvider.InitializationException()
        val plan = (entry as? PlanEntry.Active)?.plan
        if (plan == null) {
            val delegatedOutput = delegate.getAudioOutput(outputConfig)
            activeOutputToken.set(outputToken)
            attachReleaseTracker(delegatedOutput, outputToken)
            val isPcm = Util.isEncodingLinearPcm(outputConfig.encoding)
            val path = if (isPcm) {
                resolvePcmPathForDecoder(activeAudioDecoderNameProvider())
            } else {
                ActiveAudioOutputPath.SYSTEM_PASSTHROUGH
            }
            val reason = pendingRouteFallbackReason?.also { pendingRouteFallbackReason = null }
                ?: if (!isPcm) lastSkipReasonsByEncoding[outputConfig.encoding] else null
            reportStateIfActive(outputToken, outputConfig.encoding, path, null, reason)
            return delegatedOutput
        }
        val effectiveBufSize = outputConfig.bufferSize.takeIf { it > 0 } ?: plan.carrierBufferSizeBytes
        val frameSize = plan.spec.carrierChannelCount * 2
        val alignedBufSize = if (effectiveBufSize % frameSize == 0) {
            effectiveBufSize
        } else {
            effectiveBufSize + (frameSize - (effectiveBufSize % frameSize))
        }

        if (plan.spec.sourceEncoding in failedIecEncodings || plan.spec.sourceEncoding in routeBlockedEncodings) {
            val reason = if (plan.spec.sourceEncoding in failedIecEncodings) {
                "本场次 IEC 异常已降级"
            } else {
                "IEC 路由变更，已自动避让"
            }
            return fallbackToDelegateOrThrow(outputToken, key, outputConfig, plan, reason, null)
        }

        // Re-check routing immediately before creating AudioTrack to prevent race on hot-plug.
        val route = routingGuard.evaluateRoute()
        if (!Iec61937RoutePolicy.isSpecAllowedOnRoute(plan.spec, route)) {
            val reason = Iec61937RoutePolicy.fallbackReasonForSpec(plan.spec, route)
            PlayerDiagnosticLogger.w(
                PlayerDiagnosticLogger.TAG_AUDIO,
                "getAudioOutput IEC blocked by hot-plug route check: codec=${plan.spec.codecId} reason=$reason",
            )
            return fallbackToDelegateOrThrow(outputToken, key, outputConfig, plan, reason, null)
        }

        var packetizer: Iec61937Packetizer? = null
        val outputReleased = AtomicBoolean(false)
        return try {
            packetizer = packetizerFactory(plan.spec)
                ?: throw IllegalStateException("FFmpeg spdif muxer 创建失败")
            val trackSink = trackSinkFactory(plan.spec, outputConfig, alignedBufSize)
            activeOutputToken.set(outputToken)
            val iecOutput = Iec61937AudioOutput(
                sink = trackSink,
                spec = plan.spec,
                carrierBufferSizeBytes = alignedBufSize,
                packetizer = packetizer,
                positionTracker = positionTrackerFactory(plan.spec),
                onRoutingBecameUnsafe = { deviceType ->
                    if (released || outputReleased.get() || activeOutputToken.get() != outputToken) {
                        PlayerDiagnosticLogger.i(
                            PlayerDiagnosticLogger.TAG_AUDIO,
                            "Ignoring stale onRoutingBecameUnsafe outputId=$outputToken activeOutputId=${activeOutputToken.get()} released=$released outputReleased=${outputReleased.get()} device=${PlayerDiagnosticLogger.formatAudioDeviceTypeName(deviceType)}",
                        )
                        return@Iec61937AudioOutput
                    }
                    PlayerDiagnosticLogger.w(
                        PlayerDiagnosticLogger.TAG_AUDIO,
                        "onRoutingBecameUnsafe device=${PlayerDiagnosticLogger.formatAudioDeviceTypeName(deviceType)} encoding=${PlayerDiagnosticLogger.formatAudioEncodingName(plan.spec.sourceEncoding)}",
                    )
                    routeBlockedEncodings.add(plan.spec.sourceEncoding)
                    pendingIecPlans[key] = PlanEntry.Rejected("IEC 路由变更，已自动避让", null)
                    if (pendingRouteFallbackReason == null) {
                        pendingRouteFallbackReason = "IEC 路由变更，已自动避让"
                    }
                    notifyFormatSupportChanged()
                },
                onRouteDeviceObserved = { dev ->
                    if (!released && !outputReleased.get() && activeOutputToken.get() == outputToken) {
                        val route = resolveAudioOutputRouteType(dev.type)
                        if (route != AudioOutputRouteType.UNKNOWN) onRouteChanged(route)
                    }
                },
                routeEvaluator = routingGuard::evaluateRoute,
            )
            activeIecOutputs[outputToken] = iecOutput
            pendingRouteFallbackReason = null
            attachReleaseTracker(iecOutput, outputToken) { outputReleased.set(true) }
            PlayerDiagnosticLogger.i(
                PlayerDiagnosticLogger.TAG_AUDIO,
                "getAudioOutput IEC61937_ACTIVE codec=${plan.spec.codecId} carrier=${plan.spec.carrierLabel} buf=$alignedBufSize audioSession=${iecOutput.audioSessionId}",
            )
            reportStateIfActive(outputToken, plan.spec.sourceEncoding, ActiveAudioOutputPath.IEC61937_ACTIVE, plan.spec.carrierLabel, null)
            iecOutput
        } catch (t: Throwable) {
            outputReleased.set(true)
            runCatching { packetizer?.close() }
            failedIecEncodings.add(plan.spec.sourceEncoding)
            PlayerDiagnosticLogger.e(
                PlayerDiagnosticLogger.TAG_AUDIO,
                "getAudioOutput IEC failed codec=${plan.spec.codecId}",
                t,
            )
            fallbackToDelegateOrThrow(outputToken, key, outputConfig, plan, "IEC 初始化失败，已自动降级", t)
        }
    }

    private fun fallbackToDelegateOrThrow(
        outputToken: Long,
        key: PlanKey,
        outputConfig: AudioOutputProvider.OutputConfig,
        plan: PendingIecPlan,
        reason: String,
        cause: Throwable?,
    ): AudioOutput {
        val delegateSupport = runCatching { delegate.getFormatSupport(plan.formatConfig) }.getOrNull()
        if (delegateSupport?.supportLevel == AudioOutputProvider.FORMAT_SUPPORTED_DIRECTLY) {
            val rawFallbackConfig = runCatching { delegate.getOutputConfig(plan.formatConfig) }.getOrNull()
            val fallbackConfig = if (
                rawFallbackConfig != null &&
                outputConfig.audioSessionId != C.AUDIO_SESSION_ID_UNSET &&
                rawFallbackConfig.audioSessionId != outputConfig.audioSessionId
            ) {
                rawFallbackConfig.buildUpon().setAudioSessionId(outputConfig.audioSessionId).build()
            } else {
                rawFallbackConfig
            }
            if (fallbackConfig != null) {
                val fallbackOutput = runCatching { delegate.getAudioOutput(fallbackConfig) }.getOrNull()
                if (fallbackOutput != null) {
                    pendingIecPlans.remove(key)
                    activeOutputToken.set(outputToken)
                    attachReleaseTracker(fallbackOutput, outputToken)
                    pendingRouteFallbackReason = null
                    PlayerDiagnosticLogger.i(
                        PlayerDiagnosticLogger.TAG_AUDIO,
                        "fallbackToDelegate -> SYSTEM_PASSTHROUGH codec=${plan.spec.codecId} enc=${PlayerDiagnosticLogger.formatAudioEncodingName(fallbackConfig.encoding)} reason=$reason",
                    )
                    reportStateIfActive(outputToken, fallbackConfig.encoding, ActiveAudioOutputPath.SYSTEM_PASSTHROUGH, null, reason)
                    return fallbackOutput
                }
            }
        }
        pendingIecPlans[key] = PlanEntry.Rejected(reason, cause)
        activeOutputToken.set(outputToken)
        pendingRouteFallbackReason = reason
        PlayerDiagnosticLogger.w(
            PlayerDiagnosticLogger.TAG_AUDIO,
            "fallbackToDelegate -> FFMPEG_PCM codec=${plan.spec.codecId} reason=$reason",
        )
        reportStateIfActive(outputToken, C.ENCODING_PCM_16BIT, ActiveAudioOutputPath.FFMPEG_PCM, null, reason)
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
                if (released) return@registerListener
                routeBlockedEncodings.clear()
                val route = routingGuard.evaluateRoute()
                activeIecOutputs.forEach { (token, active) ->
                    if (!Iec61937RoutePolicy.isSpecAllowedOnRoute(active.streamSpec, route)) {
                        if (active.invalidateForRouteChange() && activeOutputToken.get() == token) {
                            routeBlockedEncodings.add(active.streamSpec.sourceEncoding)
                            pendingRouteFallbackReason = Iec61937RoutePolicy.fallbackReasonForSpec(active.streamSpec, route)
                        }
                    }
                }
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
        activeIecOutputs.clear()
        pendingIecPlans.clear()
        lastSkipReasonsByEncoding.clear()
        activeOutputToken.set(0L)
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

    private fun attachReleaseTracker(
        output: AudioOutput,
        outputToken: Long,
        onReleasedCallback: (() -> Unit)? = null,
    ) {
        output.addListener(object : AudioOutput.Listener {
            override fun onPositionAdvancing(playoutStartSystemTimeMs: Long) = Unit
            override fun onOffloadDataRequest() = Unit
            override fun onOffloadPresentationEnded() = Unit
            override fun onUnderrun() = Unit
            override fun onReleased() {
                onReleasedCallback?.invoke()
                activeIecOutputs.remove(outputToken)
                activeOutputToken.compareAndSet(outputToken, 0L)
            }
        })
    }

    private fun resolvePcmPathForDecoder(decoderName: String?): ActiveAudioOutputPath =
        if (decoderName?.contains("ffmpeg", ignoreCase = true) == true) {
            ActiveAudioOutputPath.FFMPEG_PCM
        } else {
            ActiveAudioOutputPath.SYSTEM_PCM
        }

    private fun reportStateIfActive(
        outputToken: Long,
        sourceEncoding: Int,
        path: ActiveAudioOutputPath,
        carrierLabel: String?,
        fallbackReason: String?,
    ) {
        if (released || activeOutputToken.get() != outputToken) return
        val state = AudioOutputRuntimeState(
            configuredMode = AudioOutputMode.IEC61937,
            activePath = path,
            carrierLabel = carrierLabel,
            fallbackReason = fallbackReason,
        )
        onRuntimeStateChanged(state)
        onRuntimeStateEvent?.invoke(outputToken, sourceEncoding, state)
    }

    private fun planKey(config: AudioOutputProvider.OutputConfig): PlanKey = PlanKey(
        encoding = config.encoding,
        sampleRate = config.sampleRate,
        channelMask = config.channelMask,
        isTunneling = config.isTunneling,
    )

    companion object {
        internal const val IEC_TRACK_RETRY_BACKOFF_MS = 80L

        /**
         * 非隧道模式下每次新建 IEC61937 `AudioTrack` 申请全新的 `audioSessionId`（`AUDIO_SESSION_ID_GENERATE`）：
         * 避免 `TrueHD <-> DTS-HD` 或 `AC-3 <-> DTS` 等同承载参数切轨时，`AudioPolicyManager::openDirectOutput`
         * 按相同 session 复用尚未彻底退场的 `RAW_DIRECT` 流，导致底层 HAL（如 Amlogic `audio_hw_primary`）
         * 锁死在旧流的 `hal_internal_format` 并错报 HDMI 格式。
         */
        internal fun resolveIecAudioTrackSessionId(
            requestedSessionId: Int,
            isTunneling: Boolean,
        ): Int = if (isTunneling && requestedSessionId != C.AUDIO_SESSION_ID_UNSET) {
            requestedSessionId
        } else {
            AudioManager.AUDIO_SESSION_ID_GENERATE
        }

        internal fun <T> buildIecAudioTrackWithRetry(
            buildTrack: () -> T,
            isInitialized: (T) -> Boolean,
            releaseUninit: (T) -> Unit,
            shouldRetryAfterRecentRelease: () -> Boolean,
            sleepRetry: () -> Unit,
            failureMessage: (T?) -> String,
        ): T {
            var lastError: Throwable? = null
            var lastUninit: T? = null
            for (attempt in 0..1) {
                try {
                    val track = buildTrack()
                    if (isInitialized(track)) return track
                    lastUninit = track
                    releaseUninit(track)
                } catch (t: Throwable) {
                    lastError = t
                }
                if (attempt == 0 && shouldRetryAfterRecentRelease()) {
                    PlayerDiagnosticLogger.w(
                        PlayerDiagnosticLogger.TAG_AUDIO,
                        "IEC61937 AudioTrack init failed shortly after previous release; retrying once after ${IEC_TRACK_RETRY_BACKOFF_MS}ms",
                    )
                    sleepRetry()
                } else {
                    break
                }
            }
            throw IllegalStateException(failureMessage(lastUninit), lastError)
        }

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
            val sessionId = resolveIecAudioTrackSessionId(outputConfig.audioSessionId, outputConfig.isTunneling)
            val track = buildIecAudioTrackWithRetry(
                buildTrack = {
                    AudioTrack.Builder()
                        .setAudioAttributes(attrs)
                        .setAudioFormat(format)
                        .setTransferMode(AudioTrack.MODE_STREAM)
                        .setBufferSizeInBytes(bufferSizeBytes)
                        .setSessionId(sessionId)
                        .build()
                },
                isInitialized = { it.state == AudioTrack.STATE_INITIALIZED },
                releaseUninit = { runCatching { it.release() } },
                shouldRetryAfterRecentRelease = { AndroidIec61937TrackSink.wasRecentlyReleased() },
                sleepRetry = { Thread.sleep(IEC_TRACK_RETRY_BACKOFF_MS) },
                failureMessage = { uninit ->
                    "IEC61937 AudioTrack init failed (state=${uninit?.state}, rate=${spec.carrierSampleRate}, ch=${spec.carrierChannelCount})"
                },
            )
            return AndroidIec61937TrackSink(track)
        }
    }
}
