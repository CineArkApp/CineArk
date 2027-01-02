package app.cineark.tv.feature.player.audio

import android.media.AudioDeviceInfo
import android.media.AudioRouting
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioOutput
import androidx.media3.extractor.Ac3Util
import androidx.media3.extractor.DtsUtil
import app.cineark.tv.feature.player.PlayerDiagnosticLogger
import java.nio.ByteBuffer
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** 底层 `AudioTrack` 操作抽象，使 [Iec61937AudioOutput] 可在 JVM 单元测试中完整验证。 */
internal interface Iec61937TrackSink {
    val audioSessionId: Int
    val playState: Int
    val playbackHeadPosition: Int
    val routedDevice: AudioRouteDeviceInfo? get() = null
    fun play()
    fun pause()
    fun flush()
    fun stop()
    fun releaseAsync(onReleased: () -> Unit)
    fun writeNonBlocking(buffer: ByteBuffer, sizeBytes: Int): Int
    fun setVolume(volume: Float)
    fun getTimestamp(outFramePosition: LongArray, outNanoTime: LongArray): Boolean
    fun attachAuxEffect(effectId: Int)
    fun setAuxEffectSendLevel(level: Float)
    fun setPreferredDevice(deviceInfo: AudioDeviceInfo?)
    fun setRoutingChangeListener(listener: ((routedDeviceType: Int) -> Unit)?)
    fun setRoutingDeviceChangeListener(listener: ((routedDevice: AudioRouteDeviceInfo) -> Unit)?) {
        setRoutingChangeListener(
            listener?.let { deviceListener ->
                { deviceType -> deviceListener(AudioRouteDeviceInfo(type = deviceType)) }
            },
        )
    }
}

/**
 * 串行化 IEC61937 `AudioTrack` 异步释放与新建的栅栏：
 * - 等待旧 `AudioTrack` 完成 `pause/flush/release` 及 `onReleased` 回调；
 * - 在释放完成后保持短暂 HAL 退场冷却窗（默认 80ms），确保 `AudioFlinger::DirectOutputThread`
 *   完成在途 `out_write()` 与 `adev_close_output_stream()`，避免新轨被 `AudioPolicyManager`
 *   复用同一 `RAW_DIRECT` HAL 流（如 Amlogic `audio_hw_primary` 锁死旧 `hal_internal_format`
 *   或 `get_render_position` 报 `-3`）。
 */
internal class Iec61937ReleaseBarrier(
    private val nanoTimeProvider: () -> Long = System::nanoTime,
    private val postReleaseCooldownMs: Long = 0L,
) {
    private val lock = Object()
    private var pendingReleases = 0
    private var lastReleaseCompletedNs: Long = Long.MIN_VALUE

    fun beginRelease() {
        synchronized(lock) {
            pendingReleases += 1
        }
    }

    fun endRelease() {
        synchronized(lock) {
            if (pendingReleases > 0) {
                pendingReleases -= 1
            }
            if (pendingReleases == 0) {
                lastReleaseCompletedNs = nanoTimeProvider()
                lock.notifyAll()
            }
        }
    }

    fun wasRecentlyReleased(windowMs: Long = RECENT_RELEASE_WINDOW_MS): Boolean {
        val boundedWindowNs = windowMs.coerceAtLeast(0L) * 1_000_000L
        synchronized(lock) {
            if (pendingReleases > 0) return true
            if (lastReleaseCompletedNs == Long.MIN_VALUE || boundedWindowNs == 0L) return false
            val elapsedNs = (nanoTimeProvider() - lastReleaseCompletedNs).coerceAtLeast(0L)
            return elapsedNs < boundedWindowNs
        }
    }

    fun awaitIdle(timeoutMs: Long = DEFAULT_TIMEOUT_MS): Boolean {
        val boundedTimeoutMs = timeoutMs.coerceAtLeast(0L)
        val cooldownNs = postReleaseCooldownMs.coerceAtLeast(0L) * 1_000_000L
        synchronized(lock) {
            fun isCooldownSatisfied(nowNs: Long): Boolean {
                if (cooldownNs <= 0L || lastReleaseCompletedNs == Long.MIN_VALUE) return true
                val elapsedNs = (nowNs - lastReleaseCompletedNs).coerceAtLeast(0L)
                return elapsedNs >= cooldownNs
            }

            val startNs = nanoTimeProvider()
            if (pendingReleases == 0 && isCooldownSatisfied(startNs)) return true
            if (boundedTimeoutMs == 0L) return false
            val deadlineNs = startNs + boundedTimeoutMs * 1_000_000L
            while (true) {
                val nowNs = nanoTimeProvider()
                val remainingToDeadlineNs = deadlineNs - nowNs
                val waitTargetNs = when {
                    pendingReleases > 0 -> remainingToDeadlineNs
                    !isCooldownSatisfied(nowNs) -> {
                        val elapsedNs = (nowNs - lastReleaseCompletedNs).coerceAtLeast(0L)
                        minOf(cooldownNs - elapsedNs, remainingToDeadlineNs)
                    }
                    else -> return true
                }
                if (waitTargetNs <= 0L) {
                    return pendingReleases == 0 && isCooldownSatisfied(nowNs)
                }
                val waitMs = waitTargetNs / 1_000_000L
                val waitNanos = (waitTargetNs % 1_000_000L).toInt()
                try {
                    lock.wait(waitMs, waitNanos)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return pendingReleases == 0 && isCooldownSatisfied(nanoTimeProvider())
                }
            }
        }
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 1_000L
        const val DEFAULT_POST_RELEASE_COOLDOWN_MS = 80L
        const val RECENT_RELEASE_WINDOW_MS = 500L
    }
}

/**
 * 在专用后台执行器上释放底层 `AudioTrack` 并同步触发 [onReleased]：
 * - 不将 [onReleased] 投递到调用方 `ExoPlayer:Playback` Looper（`ExoPlayer.release()` 时该线程会立即 `quit()`
 *   并丢弃队列消息，导致 Media3 `DefaultAudioSink.pendingReleaseCount` 进程级永久泄漏、锁死后续写异常重试与降级）；
 * - 先触发 [onReleased] 再解除 [barrier]，确保下一个 `AudioTrack` 启动前 `pendingReleaseCount` 已归零；
 * - [onReleased] 幂等且异常隔离，保证即使释放或提交失败也最多执行一次。
 */
internal fun executeIecReleaseAsync(
    barrier: Iec61937ReleaseBarrier,
    executor: Executor,
    releaseTrack: () -> Unit,
    onReleased: () -> Unit,
) {
    val started = AtomicBoolean(false)
    barrier.beginRelease()
    val task = Runnable {
        if (!started.compareAndSet(false, true)) return@Runnable
        try {
            runCatching { releaseTrack() }
        } finally {
            try {
                runCatching { onReleased() }
            } finally {
                barrier.endRelease()
            }
        }
    }
    try {
        executor.execute(task)
    } catch (t: Throwable) {
        // 提交失败也必须真正释放底层 track，不能只减少 pendingReleaseCount。
        task.run()
        throw t
    }
}

internal inline fun releaseIecTrack(pause: () -> Unit, flush: () -> Unit, release: () -> Unit) {
    runCatching { pause() }
    runCatching { flush() }
    release()
}

internal class AndroidIec61937TrackSink(
    private val audioTrack: AudioTrack,
) : Iec61937TrackSink {
    private val timestamp = AudioTimestamp()
    private var routingListener: AudioRouting.OnRoutingChangedListener? = null

    override val audioSessionId: Int get() = audioTrack.audioSessionId
    override val playState: Int get() = audioTrack.playState
    override val playbackHeadPosition: Int get() = audioTrack.playbackHeadPosition
    override val routedDevice: AudioRouteDeviceInfo?
        get() = runCatching { audioTrack.routedDevice?.toAudioRouteDeviceInfo() }.getOrNull()

    override fun play() {
        audioTrack.play()
    }

    override fun pause() {
        audioTrack.pause()
    }

    override fun flush() {
        audioTrack.flush()
    }

    override fun stop() {
        audioTrack.stop()
    }

    override fun releaseAsync(onReleased: () -> Unit) {
        setRoutingChangeListener(null)
        executeIecReleaseAsync(
            barrier = releaseBarrier,
            executor = releaseExecutor,
            releaseTrack = {
                releaseIecTrack(audioTrack::pause, audioTrack::flush, audioTrack::release)
            },
            onReleased = onReleased,
        )
    }

    override fun writeNonBlocking(buffer: ByteBuffer, sizeBytes: Int): Int =
        audioTrack.write(buffer, sizeBytes, AudioTrack.WRITE_NON_BLOCKING)

    override fun setVolume(volume: Float) {
        audioTrack.setVolume(volume)
    }

    override fun getTimestamp(outFramePosition: LongArray, outNanoTime: LongArray): Boolean {
        val ok = audioTrack.getTimestamp(timestamp)
        if (ok) {
            outFramePosition[0] = timestamp.framePosition
            outNanoTime[0] = timestamp.nanoTime
        }
        return ok
    }

    override fun attachAuxEffect(effectId: Int) {
        audioTrack.attachAuxEffect(effectId)
    }

    override fun setAuxEffectSendLevel(level: Float) {
        audioTrack.setAuxEffectSendLevel(level)
    }

    override fun setPreferredDevice(deviceInfo: AudioDeviceInfo?) {
        audioTrack.setPreferredDevice(deviceInfo)
    }

    override fun setRoutingChangeListener(listener: ((routedDeviceType: Int) -> Unit)?) {
        setRoutingDeviceChangeListener(
            listener?.let { typeListener ->
                { dev -> typeListener(dev.type) }
            },
        )
    }

    override fun setRoutingDeviceChangeListener(listener: ((routedDevice: AudioRouteDeviceInfo) -> Unit)?) {
        routingListener?.let { prev ->
            runCatching { audioTrack.removeOnRoutingChangedListener(prev) }
            routingListener = null
        }
        if (listener == null) return
        val cb = AudioRouting.OnRoutingChangedListener { routing ->
            routing.routedDevice?.let { dev -> listener(dev.toAudioRouteDeviceInfo()) }
        }
        routingListener = cb
        runCatching { audioTrack.addOnRoutingChangedListener(cb, Handler(Looper.getMainLooper())) }
    }

    companion object {
        private val releaseBarrier = Iec61937ReleaseBarrier(
            postReleaseCooldownMs = Iec61937ReleaseBarrier.DEFAULT_POST_RELEASE_COOLDOWN_MS,
        )
        private val releaseExecutor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "CineArk:IecAudioTrackRelease").apply { isDaemon = true }
        }

        fun awaitPendingReleases(timeoutMs: Long = Iec61937ReleaseBarrier.DEFAULT_TIMEOUT_MS): Boolean =
            releaseBarrier.awaitIdle(timeoutMs)

        fun wasRecentlyReleased(windowMs: Long = Iec61937ReleaseBarrier.RECENT_RELEASE_WINDOW_MS): Boolean =
            releaseBarrier.wasRecentlyReleased(windowMs)
    }
}

/**
 * 直接实现 Media3 1.9.3 [AudioOutput]（刻意不包装 `AudioTrackAudioOutput`，
 * 以规避后者调用 `DefaultAudioSink.getFramesPerEncodedSample(ENCODING_IEC61937)` 抛出的异常）。
 */
@UnstableApi
internal class Iec61937AudioOutput(
    private val sink: Iec61937TrackSink,
    private val spec: Iec61937StreamSpec,
    private val carrierBufferSizeBytes: Int,
    private val packetizer: Iec61937Packetizer,
    private val positionTracker: Iec61937PositionTracker = Iec61937PositionTracker(
        carrierSampleRate = spec.carrierSampleRate,
        carrierFrameSize = spec.carrierChannelCount * 2,
    ),
    private val onRoutingBecameUnsafe: (routedDeviceType: Int) -> Unit = {},
    private val onRouteDeviceObserved: (AudioRouteDeviceInfo) -> Unit = {},
    private val routeEvaluator: (() -> Iec61937RouteDecision)? = null,
    private val wallClockMsProvider: () -> Long = System::currentTimeMillis,
) : AudioOutput {
    internal val streamSpec: Iec61937StreamSpec get() = spec
    private val listeners = CopyOnWriteArraySet<AudioOutput.Listener>()
    private val routeInvalidated = AtomicBoolean(false)
    private var routeTeardownDone = false
    private var scratchInput = ByteArray(0)
    private var pendingIecBytes: ByteBuffer? = null
    private var isPlayingState = false
    private var hasBeenStopped = false
    private var framesPerEncodedSample = 0
    private var acceptedSourceFrames = 0L
    @Volatile
    private var released = false
    private var lastReportedAdvancing = false
    private var advancingAnchorPosUs = Long.MIN_VALUE
    private var loggedFirstPacket = false
    private var lastStallLogged = false
    private var pendingMuxInputBytes = 0
    private var pendingMuxOutputBytes = 0

    init {
        PlayerDiagnosticLogger.i(
            PlayerDiagnosticLogger.TAG_AUDIO,
            "Iec61937AudioOutput init codec=${spec.codecId} srcRate=${spec.sourceSampleRate} carrierRate=${spec.carrierSampleRate} carrierCh=${spec.carrierChannelCount} buf=$carrierBufferSizeBytes audioSession=${sink.audioSessionId}",
        )
        sink.routedDevice?.let(onRouteDeviceObserved)
        sink.setRoutingDeviceChangeListener { routedDevice ->
            if (released) return@setRoutingDeviceChangeListener
            onRouteDeviceObserved(routedDevice)
            if (!isRoutedDeviceAllowed(routedDevice)) {
                routeInvalidated.set(true)
                runCatching { sink.setVolume(0f) }
                onRoutingBecameUnsafe(routedDevice.type)
            }
        }
    }

    private fun isRoutedDeviceAllowed(routedDevice: AudioRouteDeviceInfo): Boolean {
        val routeDecision = routeEvaluator?.invoke()
        val hasRichIdentity = routedDevice.id != 0 ||
            routedDevice.encodings.isNotEmpty() ||
            routedDevice.channelCounts.isNotEmpty() ||
            routedDevice.sampleRates.isNotEmpty()
        return if (hasRichIdentity) {
            Iec61937RoutePolicy.isSpecAllowedOnRoutedDevice(spec, routedDevice, routeDecision)
        } else {
            Iec61937RoutePolicy.isSpecAllowedOnRoutedDevice(spec, routedDevice.type, routeDecision)
        }
    }

    internal fun invalidateForRouteChange(): Boolean {
        if (released) return false
        routeInvalidated.set(true)
        runCatching { sink.setVolume(0f) }
        return true
    }

    private fun teardownInvalidatedTrackOnPlaybackThread() {
        if (!routeTeardownDone && !released) {
            routeTeardownDone = true
            isPlayingState = false
            pendingIecBytes = null
            runCatching { sink.setVolume(0f) }
            runCatching { sink.pause() }
            runCatching { sink.flush() }
            positionTracker.onPause(sink.playbackHeadPosition)
        }
    }

    override fun play() {
        if (released) return
        if (routeInvalidated.get()) {
            teardownInvalidatedTrackOnPlaybackThread()
            return
        }
        if (advancingAnchorPosUs == Long.MIN_VALUE) {
            advancingAnchorPosUs = positionTracker.getPositionUs(
                playbackHeadPosition = sink.playbackHeadPosition,
                isPlaying = false,
            )
        }
        isPlayingState = true
        positionTracker.onPlay()
        if (!hasBeenStopped) {
            sink.play()
        }
    }

    override fun pause() {
        if (released) return
        isPlayingState = false
        lastReportedAdvancing = false
        advancingAnchorPosUs = Long.MIN_VALUE
        positionTracker.onPause(sink.playbackHeadPosition)
        if (!hasBeenStopped) {
            sink.pause()
        }
    }

    override fun write(
        buffer: ByteBuffer,
        encodedAccessUnitCount: Int,
        presentationTimeUs: Long,
    ): Boolean {
        if (released) return false
        if (routeInvalidated.get()) {
            teardownInvalidatedTrackOnPlaybackThread()
            throw AudioOutput.WriteException(ERROR_ROUTING_UNSAFE, true)
        }
        sink.routedDevice?.let { liveDevice ->
            if (!isRoutedDeviceAllowed(liveDevice)) {
                routeInvalidated.set(true)
                teardownInvalidatedTrackOnPlaybackThread()
                onRoutingBecameUnsafe(liveDevice.type)
                throw AudioOutput.WriteException(ERROR_ROUTING_UNSAFE, true)
            }
        }

        // Step 1: If a previous IEC61937 burst was partially written, drain it without re-muxing `buffer`.
        pendingIecBytes?.let { pending ->
            return drainPendingBuffer(pending, buffer, encodedAccessUnitCount)
        }

        val remaining = buffer.remaining()
        if (remaining <= 0) return true

        if (framesPerEncodedSample == 0) {
            framesPerEncodedSample = resolveFramesPerEncodedSample(spec.sourceEncoding, buffer)
        }

        // Copy input bytes without moving buffer.position() until the muxed output is fully accepted.
        if (scratchInput.size < remaining) {
            scratchInput = ByteArray(remaining)
        }
        val dup = buffer.duplicate()
        dup.get(scratchInput, 0, remaining)

        val encoded = packetizer.writePacket(scratchInput, 0, remaining)
            ?: throw AudioOutput.WriteException(ERROR_MUX_FAILED, false)

        // TrueHD MAT 2.0 legitimately buffers ~24 AUs before emitting a 61440-byte frame.
        if (encoded.isEmpty()) {
            buffer.position(buffer.limit())
            recordAcceptedSourceFrames(encodedAccessUnitCount)
            return true
        }

        val iecBuf = ByteBuffer.wrap(encoded)
        pendingMuxInputBytes = remaining
        pendingMuxOutputBytes = encoded.size
        return drainPendingBuffer(iecBuf, buffer, encodedAccessUnitCount)
    }

    private fun drainPendingBuffer(
        pending: ByteBuffer,
        callerInputBuffer: ByteBuffer,
        encodedAccessUnitCount: Int,
    ): Boolean {
        if (routeInvalidated.get()) {
            teardownInvalidatedTrackOnPlaybackThread()
            throw AudioOutput.WriteException(ERROR_ROUTING_UNSAFE, true)
        }
        val toWrite = pending.remaining()
        if (toWrite <= 0) {
            pendingIecBytes = null
            callerInputBuffer.position(callerInputBuffer.limit())
            recordAcceptedSourceFrames(encodedAccessUnitCount)
            return true
        }
        val written = sink.writeNonBlocking(pending, toWrite)
        if (written < 0) {
            pendingIecBytes = null
            val recoverable = (written == AudioTrack.ERROR_DEAD_OBJECT || written == ERROR_NATIVE_DEAD_OBJECT)
            PlayerDiagnosticLogger.w(
                PlayerDiagnosticLogger.TAG_AUDIO,
                "Iec61937AudioOutput write error code=$written recoverable=$recoverable writtenFrames=${positionTracker.getWrittenFrames()}",
            )
            throw AudioOutput.WriteException(written, recoverable)
        }
        if (written > 0) {
            positionTracker.onBytesWritten(written)
            if (!loggedFirstPacket) {
                loggedFirstPacket = true
                PlayerDiagnosticLogger.i(
                    PlayerDiagnosticLogger.TAG_AUDIO,
                    "Iec61937AudioOutput firstPacket codec=${spec.codecId} inBytes=$pendingMuxInputBytes iecBytes=$pendingMuxOutputBytes writtenToTrack=$written",
                )
            }
            if (!lastReportedAdvancing && isPlayingState) {
                val posUs = positionTracker.getPositionUs(
                    playbackHeadPosition = sink.playbackHeadPosition,
                    isPlaying = true,
                    sampleTimestamp = sink::getTimestamp,
                )
                maybeNotifyPositionAdvancing(posUs)
            }
        }
        return if (!pending.hasRemaining()) {
            pendingIecBytes = null
            callerInputBuffer.position(callerInputBuffer.limit())
            recordAcceptedSourceFrames(encodedAccessUnitCount)
            true
        } else {
            pendingIecBytes = pending
            false
        }
    }

    private fun recordAcceptedSourceFrames(encodedAccessUnitCount: Int) {
        if (framesPerEncodedSample > 0) {
            acceptedSourceFrames += framesPerEncodedSample.toLong() * encodedAccessUnitCount.coerceAtLeast(1).toLong()
        }
    }

    override fun flush() {
        if (released) return
        val writtenFrames = positionTracker.getWrittenFrames()
        if (writtenFrames > 0L) {
            PlayerDiagnosticLogger.i(
                PlayerDiagnosticLogger.TAG_AUDIO,
                "Iec61937AudioOutput flush codec=${spec.codecId} writtenFrames=$writtenFrames",
            )
        }
        pendingIecBytes = null
        hasBeenStopped = false
        framesPerEncodedSample = 0
        acceptedSourceFrames = 0L
        lastReportedAdvancing = false
        advancingAnchorPosUs = Long.MIN_VALUE
        loggedFirstPacket = false
        lastStallLogged = false
        packetizer.reset()
        positionTracker.reset()
        sink.flush()
        if (routeInvalidated.get()) {
            teardownInvalidatedTrackOnPlaybackThread()
        }
    }

    override fun stop() {
        if (released || hasBeenStopped) return
        hasBeenStopped = true
        val eosMinPositionUs = Iec61937PositionTracker.framesToUsCeil(acceptedSourceFrames, spec.sourceSampleRate)
        positionTracker.handleEndOfStream(
            playbackHeadPosition = sink.playbackHeadPosition,
            isPlaying = isPlayingState || sink.playState == AudioTrack.PLAYSTATE_PLAYING,
            sampleTimestamp = sink::getTimestamp,
            eosMinPositionUs = eosMinPositionUs,
        )
        isPlayingState = false
        sink.stop()
    }

    override fun release() {
        if (released) return
        released = true
        isPlayingState = false
        pendingIecBytes = null
        runCatching { sink.setRoutingDeviceChangeListener(null) }
        if (routeInvalidated.get()) {
            runCatching { sink.setVolume(0f) }
        }
        runCatching { sink.pause() }
        PlayerDiagnosticLogger.i(
            PlayerDiagnosticLogger.TAG_AUDIO,
            "Iec61937AudioOutput release codec=${spec.codecId} totalWrittenFrames=${positionTracker.getWrittenFrames()}",
        )
        runCatching { packetizer.close() }
        sink.releaseAsync {
            listeners.forEach { listener ->
                runCatching { listener.onReleased() }
            }
        }
    }

    override fun setVolume(volume: Float) {
        if (!released && !routeInvalidated.get()) sink.setVolume(volume)
    }

    override fun isOffloadedPlayback(): Boolean = false

    override fun getAudioSessionId(): Int = sink.audioSessionId

    /** CRITICAL: Return source sample rate (e.g., 48000) to match DefaultAudioSink's encoded frame counter. */
    override fun getSampleRate(): Int = spec.sourceSampleRate

    override fun getBufferSizeInFrames(): Long = carrierBufferSizeBytes.toLong()

    /** CRITICAL: Compute actual playback position using the IEC61937 carrier sample rate (e.g., 192000 for HBR). */
    override fun getPositionUs(): Long {
        if (released) return 0L
        val rawPosUs = positionTracker.getPositionUs(
            playbackHeadPosition = sink.playbackHeadPosition,
            isPlaying = isPlayingState || sink.playState == AudioTrack.PLAYSTATE_PLAYING,
            sampleTimestamp = sink::getTimestamp,
        )
        // 当存在部分写入的待续发 IEC 突发包时，DefaultAudioSink 尚未将该输入包计入 writtenEncodedFrames；
        // 钳制返回值严格小于已确认的 acceptedSourceFrames，防止 hasPendingData() 误判为 false 导致 STATE_BUFFERING 死等。
        val posUs = if (!hasBeenStopped && pendingIecBytes != null && acceptedSourceFrames > 0L && spec.sourceSampleRate > 0) {
            val maxSafeUs = ((acceptedSourceFrames - 1L) * 1_000_000L) / spec.sourceSampleRate.toLong()
            minOf(rawPosUs, maxSafeUs)
        } else {
            rawPosUs
        }
        maybeNotifyPositionAdvancing(posUs)
        return posUs
    }

    private fun maybeNotifyPositionAdvancing(currentPosUs: Long) {
        if (!isPlayingState || lastReportedAdvancing || hasBeenStopped) return
        val anchor = advancingAnchorPosUs
        if (anchor != Long.MIN_VALUE && currentPosUs > anchor) {
            lastReportedAdvancing = true
            val deltaMs = (currentPosUs - anchor) / 1_000L
            val playoutStartMs = (wallClockMsProvider() - deltaMs).coerceAtLeast(0L)
            listeners.forEach { it.onPositionAdvancing(playoutStartMs) }
        }
    }

    override fun getPlaybackParameters(): PlaybackParameters = PlaybackParameters.DEFAULT

    override fun isStalled(): Boolean {
        if (released || hasBeenStopped || routeInvalidated.get()) return false
        val stalled = positionTracker.isStalled(
            playbackHeadPosition = sink.playbackHeadPosition,
            isPlaying = isPlayingState || sink.playState == AudioTrack.PLAYSTATE_PLAYING,
            sampleTimestamp = sink::getTimestamp,
        )
        if (stalled && !lastStallLogged) {
            lastStallLogged = true
            PlayerDiagnosticLogger.w(
                PlayerDiagnosticLogger.TAG_AUDIO,
                "Iec61937AudioOutput stalled codec=${spec.codecId} head=${sink.playbackHeadPosition} writtenFrames=${positionTracker.getWrittenFrames()}",
            )
        } else if (!stalled) {
            lastStallLogged = false
        }
        return stalled
    }

    override fun addListener(listener: AudioOutput.Listener) {
        listeners.add(listener)
    }

    override fun removeListener(listener: AudioOutput.Listener) {
        listeners.remove(listener)
    }

    override fun setPlaybackParameters(playbackParameters: PlaybackParameters) = Unit

    override fun setOffloadDelayPadding(delayInFrames: Int, paddingInFrames: Int) = Unit

    override fun setOffloadEndOfStream() = Unit

    override fun attachAuxEffect(effectId: Int) {
        if (!released) sink.attachAuxEffect(effectId)
    }

    override fun setAuxEffectSendLevel(level: Float) {
        if (!released) sink.setAuxEffectSendLevel(level)
    }

    override fun setPreferredDevice(audioDeviceInfo: AudioDeviceInfo?) {
        if (!released) sink.setPreferredDevice(audioDeviceInfo)
    }

    companion object {
        const val ERROR_MUX_FAILED = -1001
        const val ERROR_ROUTING_UNSAFE = -1002
        private const val ERROR_NATIVE_DEAD_OBJECT = -32

        private fun resolveFramesPerEncodedSample(encoding: Int, buffer: ByteBuffer): Int {
            val dup = buffer.duplicate()
            return when (encoding) {
                C.ENCODING_AC3,
                C.ENCODING_E_AC3,
                C.ENCODING_E_AC3_JOC,
                -> runCatching { Ac3Util.parseAc3SyncframeAudioSampleCount(dup) }.getOrDefault(0)
                C.ENCODING_DTS,
                C.ENCODING_DTS_HD,
                -> runCatching { DtsUtil.parseDtsAudioSampleCount(dup) }.getOrDefault(0)
                C.ENCODING_DOLBY_TRUEHD -> runCatching {
                    val off = Ac3Util.findTrueHdSyncframeOffset(dup)
                    if (off == C.INDEX_UNSET) {
                        0
                    } else {
                        Ac3Util.parseTrueHdSyncframeAudioSampleCount(dup, off) * Ac3Util.TRUEHD_RECHUNK_SAMPLE_COUNT
                    }
                }.getOrDefault(0)
                else -> 0
            }.coerceAtLeast(0)
        }
    }
}
