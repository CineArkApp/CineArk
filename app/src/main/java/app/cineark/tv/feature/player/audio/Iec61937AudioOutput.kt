package app.cineark.tv.feature.player.audio

import android.media.AudioDeviceInfo
import android.media.AudioRouting
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioOutput
import app.cineark.tv.feature.player.PlayerDiagnosticLogger
import java.nio.ByteBuffer
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors

/** 底层 `AudioTrack` 操作抽象，使 [Iec61937AudioOutput] 可在 JVM 单元测试中完整验证。 */
internal interface Iec61937TrackSink {
    val audioSessionId: Int
    val playState: Int
    val playbackHeadPosition: Int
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
}

internal class AndroidIec61937TrackSink(
    private val audioTrack: AudioTrack,
) : Iec61937TrackSink {
    private val timestamp = AudioTimestamp()
    private var routingListener: AudioRouting.OnRoutingChangedListener? = null

    override val audioSessionId: Int get() = audioTrack.audioSessionId
    override val playState: Int get() = audioTrack.playState
    override val playbackHeadPosition: Int get() = audioTrack.playbackHeadPosition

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
        val callbackHandler = Looper.myLooper()?.let(::Handler) ?: Handler(Looper.getMainLooper())
        releaseExecutor.execute {
            runCatching {
                audioTrack.flush()
                audioTrack.release()
            }
            callbackHandler.post(onReleased)
        }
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
        routingListener?.let { prev ->
            runCatching { audioTrack.removeOnRoutingChangedListener(prev) }
            routingListener = null
        }
        if (listener == null) return
        val cb = AudioRouting.OnRoutingChangedListener { routing ->
            routing.routedDevice?.let { dev -> listener(dev.type) }
        }
        routingListener = cb
        runCatching { audioTrack.addOnRoutingChangedListener(cb, Handler(Looper.getMainLooper())) }
    }

    companion object {
        private val releaseExecutor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "CineArk:IecAudioTrackRelease").apply { isDaemon = true }
        }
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
) : AudioOutput {
    private val listeners = CopyOnWriteArraySet<AudioOutput.Listener>()
    private var scratchInput = ByteArray(0)
    private var pendingIecBytes: ByteBuffer? = null
    private var isPlayingState = false
    private var released = false
    private var lastReportedAdvancing = false
    private var loggedFirstPacket = false
    private var lastStallLogged = false
    private var pendingMuxInputBytes = 0
    private var pendingMuxOutputBytes = 0

    init {
        PlayerDiagnosticLogger.i(
            PlayerDiagnosticLogger.TAG_AUDIO,
            "Iec61937AudioOutput init codec=${spec.codecId} srcRate=${spec.sourceSampleRate} carrierRate=${spec.carrierSampleRate} carrierCh=${spec.carrierChannelCount} buf=$carrierBufferSizeBytes sessionId=${sink.audioSessionId}",
        )
        sink.setRoutingChangeListener { deviceType ->
            if (Iec61937RoutePolicy.isUnsafeForActiveIecTrack(deviceType)) {
                onRoutingBecameUnsafe(deviceType)
            }
        }
    }

    override fun play() {
        if (released) return
        isPlayingState = true
        sink.play()
    }

    override fun pause() {
        if (released) return
        isPlayingState = false
        sink.pause()
    }

    override fun write(
        buffer: ByteBuffer,
        encodedAccessUnitCount: Int,
        presentationTimeUs: Long,
    ): Boolean {
        if (released) return false

        // Step 1: If a previous IEC61937 burst was partially written, drain it without re-muxing `buffer`.
        pendingIecBytes?.let { pending ->
            return drainPendingBuffer(pending, buffer)
        }

        val remaining = buffer.remaining()
        if (remaining <= 0) return true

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
            return true
        }

        val iecBuf = ByteBuffer.wrap(encoded)
        pendingMuxInputBytes = remaining
        pendingMuxOutputBytes = encoded.size
        return drainPendingBuffer(iecBuf, buffer)
    }

    private fun drainPendingBuffer(pending: ByteBuffer, callerInputBuffer: ByteBuffer): Boolean {
        val toWrite = pending.remaining()
        if (toWrite <= 0) {
            pendingIecBytes = null
            callerInputBuffer.position(callerInputBuffer.limit())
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
                lastReportedAdvancing = true
                val posUs = positionTracker.getPositionUs(
                    playbackHeadPosition = sink.playbackHeadPosition,
                    isPlaying = true,
                    sampleTimestamp = sink::getTimestamp,
                )
                listeners.forEach { it.onPositionAdvancing(posUs) }
            }
        }
        return if (!pending.hasRemaining()) {
            pendingIecBytes = null
            callerInputBuffer.position(callerInputBuffer.limit())
            true
        } else {
            pendingIecBytes = pending
            false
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
        lastReportedAdvancing = false
        loggedFirstPacket = false
        lastStallLogged = false
        packetizer.reset()
        positionTracker.reset()
        sink.flush()
    }

    override fun stop() {
        if (released) return
        isPlayingState = false
        sink.stop()
    }

    override fun release() {
        if (released) return
        released = true
        isPlayingState = false
        pendingIecBytes = null
        PlayerDiagnosticLogger.i(
            PlayerDiagnosticLogger.TAG_AUDIO,
            "Iec61937AudioOutput release codec=${spec.codecId} totalWrittenFrames=${positionTracker.getWrittenFrames()}",
        )
        runCatching { packetizer.close() }
        sink.releaseAsync {
            listeners.forEach { it.onReleased() }
        }
    }

    override fun setVolume(volume: Float) {
        if (!released) sink.setVolume(volume)
    }

    override fun isOffloadedPlayback(): Boolean = false

    override fun getAudioSessionId(): Int = sink.audioSessionId

    /** CRITICAL: Return source sample rate (e.g., 48000) to match DefaultAudioSink's encoded frame counter. */
    override fun getSampleRate(): Int = spec.sourceSampleRate

    override fun getBufferSizeInFrames(): Long = carrierBufferSizeBytes.toLong()

    /** CRITICAL: Compute actual playback position using the IEC61937 carrier sample rate (e.g., 192000 for HBR). */
    override fun getPositionUs(): Long = positionTracker.getPositionUs(
        playbackHeadPosition = sink.playbackHeadPosition,
        isPlaying = isPlayingState || sink.playState == AudioTrack.PLAYSTATE_PLAYING,
        sampleTimestamp = sink::getTimestamp,
    )

    override fun getPlaybackParameters(): PlaybackParameters = PlaybackParameters.DEFAULT

    override fun isStalled(): Boolean {
        val stalled = positionTracker.isStalled(
            playbackHeadPosition = sink.playbackHeadPosition,
            isPlaying = isPlayingState || sink.playState == AudioTrack.PLAYSTATE_PLAYING,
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
        private const val ERROR_NATIVE_DEAD_OBJECT = -32
    }
}
