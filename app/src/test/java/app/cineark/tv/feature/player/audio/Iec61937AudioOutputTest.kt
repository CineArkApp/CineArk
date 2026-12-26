package app.cineark.tv.feature.player.audio

import android.media.AudioDeviceInfo
import android.media.AudioTrack
import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioOutput
import androidx.media3.exoplayer.audio.AudioOutputProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.nio.ByteBuffer

@OptIn(UnstableApi::class)
class Iec61937AudioOutputTest {

    private class FakeTrackSink : Iec61937TrackSink {
        override var audioSessionId: Int = 7
        override var playState: Int = AudioTrack.PLAYSTATE_PLAYING
        override var playbackHeadPosition: Int = 0
        var maxBytesPerWrite: Int = Int.MAX_VALUE
        var nextWriteError: Int? = null
        var flushCount = 0
        var released = false
        val writtenBytes = mutableListOf<Byte>()
        var routingListener: ((Int) -> Unit)? = null
        var tsFrame: Long? = null
        var tsNano: Long? = null

        override fun play() { playState = AudioTrack.PLAYSTATE_PLAYING }
        override fun pause() { playState = AudioTrack.PLAYSTATE_PAUSED }
        override fun flush() { flushCount += 1 }
        override fun stop() { playState = AudioTrack.PLAYSTATE_STOPPED }
        override fun releaseAsync(onReleased: () -> Unit) {
            released = true
            onReleased()
        }
        override fun writeNonBlocking(buffer: ByteBuffer, sizeBytes: Int): Int {
            nextWriteError?.let { err ->
                nextWriteError = null
                return err
            }
            val count = minOf(sizeBytes, buffer.remaining(), maxBytesPerWrite)
            val tmp = ByteArray(count)
            buffer.get(tmp)
            tmp.forEach { writtenBytes.add(it) }
            return count
        }
        override fun setVolume(volume: Float) = Unit
        override fun getTimestamp(outFramePosition: LongArray, outNanoTime: LongArray): Boolean {
            val f = tsFrame ?: return false
            val n = tsNano ?: return false
            outFramePosition[0] = f
            outNanoTime[0] = n
            return true
        }
        override fun attachAuxEffect(effectId: Int) = Unit
        override fun setAuxEffectSendLevel(level: Float) = Unit
        override fun setPreferredDevice(deviceInfo: AudioDeviceInfo?) = Unit
        override fun setRoutingChangeListener(listener: ((routedDeviceType: Int) -> Unit)?) {
            routingListener = listener
        }
    }

    private class FakePacketizer(
        var outputs: ArrayDeque<ByteArray?> = ArrayDeque(),
    ) : Iec61937Packetizer {
        var writeCalls = 0
        var resetCalls = 0
        var closed = false

        override fun writePacket(input: ByteArray, offset: Int, length: Int): ByteArray? {
            writeCalls += 1
            return if (outputs.isNotEmpty()) outputs.removeFirst() else ByteArray(0)
        }

        override fun reset(): Boolean {
            resetCalls += 1
            return true
        }

        override fun close() {
            closed = true
        }
    }

    private val dtsHdSpec = Iec61937FormatResolver.resolveIec61937Spec(MimeTypes.AUDIO_DTS_HD, 48_000, 8)!!

    @Test
    fun partialNonBlockingWriteDoesNotReMuxOrAdvanceCallerBuffer() {
        val sink = FakeTrackSink().apply { maxBytesPerWrite = 4 }
        val payload = ByteArray(10) { (it + 1).toByte() }
        val packetizer = FakePacketizer(ArrayDeque(listOf(payload)))
        val output = Iec61937AudioOutput(sink, dtsHdSpec, 131_072, packetizer)
        output.play()

        val callerBuf = ByteBuffer.wrap(byteArrayOf(9, 8, 7, 6))
        assertFalse(output.write(callerBuf, 1, 0L))
        assertEquals(0, callerBuf.position())
        assertEquals(1, packetizer.writeCalls)
        assertEquals(4, sink.writtenBytes.size)

        // Second call drains next 4 bytes without re-muxing.
        assertFalse(output.write(callerBuf, 1, 0L))
        assertEquals(0, callerBuf.position())
        assertEquals(1, packetizer.writeCalls)
        assertEquals(8, sink.writtenBytes.size)

        // Third call drains final 2 bytes and completes callerInputBuffer.
        assertTrue(output.write(callerBuf, 1, 0L))
        assertEquals(callerBuf.limit(), callerBuf.position())
        assertEquals(1, packetizer.writeCalls)
        assertEquals(payload.toList(), sink.writtenBytes)
    }

    @Test
    fun trueHdZeroByteBufferingCycleCompletesCleanlyBeforeMatFrame() {
        val matFrame = ByteArray(64) { 0x5A }
        val sink = FakeTrackSink()
        val packetizer = FakePacketizer(ArrayDeque(listOf(ByteArray(0), ByteArray(0), matFrame)))
        val output = Iec61937AudioOutput(sink, dtsHdSpec, 131_072, packetizer)

        repeat(2) {
            val buf = ByteBuffer.wrap(byteArrayOf(1, 2, 3, 4))
            assertTrue(output.write(buf, 1, 0L))
            assertEquals(buf.limit(), buf.position())
            assertEquals(0, sink.writtenBytes.size)
        }
        val triggerBuf = ByteBuffer.wrap(byteArrayOf(5, 6, 7, 8))
        assertTrue(output.write(triggerBuf, 1, 0L))
        assertEquals(triggerBuf.limit(), triggerBuf.position())
        assertEquals(64, sink.writtenBytes.size)
    }

    @Test
    fun flushResetsPendingStateMuxerAndTracker() {
        val sink = FakeTrackSink().apply { maxBytesPerWrite = 2 }
        val packetizer = FakePacketizer(ArrayDeque(listOf(ByteArray(8) { 1 }, ByteArray(4) { 2 })))
        val tracker = Iec61937PositionTracker(carrierSampleRate = 192_000, carrierFrameSize = 16)
        val output = Iec61937AudioOutput(sink, dtsHdSpec, 131_072, packetizer, tracker)

        val buf1 = ByteBuffer.wrap(byteArrayOf(1, 2, 3))
        assertFalse(output.write(buf1, 1, 0L))
        output.flush()

        assertEquals(1, packetizer.resetCalls)
        assertEquals(1, sink.flushCount)
        assertEquals(0L, tracker.getWrittenFrames())

        sink.maxBytesPerWrite = Int.MAX_VALUE
        val buf2 = ByteBuffer.wrap(byteArrayOf(4, 5))
        assertTrue(output.write(buf2, 1, 0L))
        assertEquals(2, packetizer.writeCalls)
        assertEquals(6, sink.writtenBytes.size)
    }

    @Test
    fun releaseClosesMuxerAndNotifiesListener() {
        val sink = FakeTrackSink()
        val packetizer = FakePacketizer()
        val output = Iec61937AudioOutput(sink, dtsHdSpec, 131_072, packetizer)
        var notified = false
        output.addListener(object : AudioOutput.Listener {
            override fun onPositionAdvancing(playoutStartSystemTimeMs: Long) = Unit
            override fun onOffloadDataRequest() = Unit
            override fun onOffloadPresentationEnded() = Unit
            override fun onUnderrun() = Unit
            override fun onReleased() { notified = true }
        })

        output.release()
        assertTrue(packetizer.closed)
        assertTrue(sink.released)
        assertTrue(notified)
    }

    @Test
    fun negativeWriteErrorThrowsWriteExceptionWithRecoverableFlag() {
        val sink = FakeTrackSink()
        val packetizer = FakePacketizer(ArrayDeque(listOf(ByteArray(8), ByteArray(8))))
        val output = Iec61937AudioOutput(sink, dtsHdSpec, 131_072, packetizer)

        sink.nextWriteError = AudioTrack.ERROR_DEAD_OBJECT
        try {
            output.write(ByteBuffer.wrap(byteArrayOf(1, 2)), 1, 0L)
            fail("Expected WriteException for ERROR_DEAD_OBJECT")
        } catch (e: AudioOutput.WriteException) {
            assertEquals(AudioTrack.ERROR_DEAD_OBJECT, e.errorCode)
            assertTrue(e.isRecoverable)
        }

        sink.nextWriteError = AudioTrack.ERROR_INVALID_OPERATION
        try {
            output.write(ByteBuffer.wrap(byteArrayOf(3, 4)), 1, 0L)
            fail("Expected WriteException for ERROR_INVALID_OPERATION")
        } catch (e: AudioOutput.WriteException) {
            assertEquals(AudioTrack.ERROR_INVALID_OPERATION, e.errorCode)
            assertFalse(e.isRecoverable)
        }
    }

    @Test
    fun exposesSourceSampleRateWhileComputingPositionAtCarrierSampleRate() {
        var nowNs = 0L
        val sink = FakeTrackSink()
        val tracker = Iec61937PositionTracker(
            carrierSampleRate = 192_000,
            carrierFrameSize = 16,
            nanoTimeProvider = { nowNs },
        )
        val packetizer = FakePacketizer(ArrayDeque(listOf(ByteArray(192_000 * 16)))) // 1 second at 192kHz 8ch 16-bit
        val output = Iec61937AudioOutput(sink, dtsHdSpec, 131_072, packetizer, tracker)
        output.play()

        assertEquals(48_000, output.getSampleRate())
        assertTrue(output.write(ByteBuffer.wrap(byteArrayOf(1)), 1, 0L))

        // 96,000 carrier frames at 192kHz = 0.5s (500,000us), NOT 2.0s!
        sink.playbackHeadPosition = 96_000
        assertEquals(500_000L, output.getPositionUs())

        // Timestamp clamping & stall detection.
        nowNs = 1_000_000_000L
        sink.playbackHeadPosition = 100_000
        assertFalse(output.isStalled())
        nowNs = 1_300_000_000L // +300ms stuck
        assertTrue(output.isStalled())
    }

    @Test
    fun positionTrackerHandles32BitPlaybackHeadWrapAround() {
        var nowNs = 0L
        val tracker = Iec61937PositionTracker(
            carrierSampleRate = 192_000,
            carrierFrameSize = 16,
            nanoTimeProvider = { nowNs },
        )
        tracker.onBytesWritten(16 * 100_000)
        // Simulate signed 32-bit wrap from 0xFFFF_F000 -> 0x0000_1000
        tracker.getPositionUs(playbackHeadPosition = 0xFFFF_F000.toInt(), isPlaying = true)
        nowNs = 10_000_000L
        val hasPending = tracker.hasPendingData(playbackHeadPosition = 0x0000_1000)
        assertFalse(hasPending) // wrapped unsigned head > 100_000 written frames
    }

    @Test
    fun routingListenerFlagsUnsafeDevicesAndIgnoresHealthyHdmiEarc() {
        val sink = FakeTrackSink()
        val packetizer = FakePacketizer()
        val flagged = mutableListOf<Int>()
        val output = Iec61937AudioOutput(
            sink = sink,
            spec = dtsHdSpec,
            carrierBufferSizeBytes = 131_072,
            packetizer = packetizer,
            onRoutingBecameUnsafe = { flagged += it },
        )

        sink.routingListener?.invoke(Iec61937RoutePolicy.TYPE_HDMI_EARC)
        assertTrue(flagged.isEmpty())

        sink.routingListener?.invoke(Iec61937RoutePolicy.TYPE_BUILTIN_SPEAKER)
        sink.routingListener?.invoke(Iec61937RoutePolicy.TYPE_LINE_ANALOG)
        assertEquals(
            listOf(
                Iec61937RoutePolicy.TYPE_BUILTIN_SPEAKER,
                Iec61937RoutePolicy.TYPE_LINE_ANALOG,
            ),
            flagged,
        )
        output.release()
    }

    @Test
    fun providerRecoversFromRouteBlockedEncodingOnRouteChangeButKeepsInitFailureBlocked() {
        val hdmiDecision = Iec61937RouteDecision(
            allowed = true,
            allowHbr8Ch = true,
            advertisedEncodings = setOf(Iec61937FormatResolver.ENCODING_IEC61937),
            reason = "HDMI ready",
        )
        var routeChangedCallback: (() -> Unit)? = null
        val routingGuard = object : Iec61937RoutingGuard {
            override fun evaluateRoute(): Iec61937RouteDecision = hdmiDecision
            override fun registerListener(onRouteChanged: () -> Unit): () -> Unit {
                routeChangedCallback = onRouteChanged
                return {}
            }
        }
        val delegate = object : AudioOutputProvider {
            override fun getFormatSupport(formatConfig: AudioOutputProvider.FormatConfig) =
                AudioOutputProvider.FormatSupport.Builder()
                    .setFormatSupportLevel(AudioOutputProvider.FORMAT_UNSUPPORTED)
                    .build()
            override fun getOutputConfig(formatConfig: AudioOutputProvider.FormatConfig) =
                error("unexpected delegate getOutputConfig")
            override fun getAudioOutput(outputConfig: AudioOutputProvider.OutputConfig) =
                error("unexpected delegate getAudioOutput")
            override fun addListener(listener: AudioOutputProvider.Listener) = Unit
            override fun removeListener(listener: AudioOutputProvider.Listener) = Unit
            override fun setClock(clock: Clock) = Unit
            override fun release() = Unit
        }
        var shouldFailPacketizer = false
        val sinks = mutableListOf<FakeTrackSink>()
        val provider = Iec61937AudioOutputProvider(
            context = android.app.Application(),
            delegate = delegate,
            routingGuard = routingGuard,
            nativeAvailableProvider = { true },
            minBufferSizeQuery = { _, _ -> 4096 },
            packetizerFactory = { if (shouldFailPacketizer) null else FakePacketizer() },
            trackSinkFactory = { _, _, _ -> FakeTrackSink().also { sinks += it } },
        )
        var supportChangedCount = 0
        provider.addListener(object : AudioOutputProvider.Listener {
            override fun onFormatSupportChanged() { supportChangedCount++ }
        })

        val fmtConfig = AudioOutputProvider.FormatConfig.Builder(
            Format.Builder()
                .setSampleMimeType(MimeTypes.AUDIO_DTS_HD)
                .setSampleRate(48_000)
                .setChannelCount(8)
                .build(),
        ).build()

        // 1) 正常 HDMI 路由下直通就绪，切换为内置扬声器后进入 routeBlockedEncodings
        assertEquals(
            AudioOutputProvider.FORMAT_SUPPORTED_DIRECTLY,
            provider.getFormatSupport(fmtConfig).supportLevel,
        )
        val outConfig = provider.getOutputConfig(fmtConfig)
        val activeOutput = provider.getAudioOutput(outConfig)
        sinks.last().routingListener?.invoke(Iec61937RoutePolicy.TYPE_BUILTIN_SPEAKER)
        assertEquals(
            AudioOutputProvider.FORMAT_UNSUPPORTED,
            provider.getFormatSupport(fmtConfig).supportLevel,
        )
        assertTrue(supportChangedCount >= 1)
        activeOutput.release()

        // 2) 路由变更事件清空 routeBlockedEncodings，健康 HDMI 下恢复直通
        routeChangedCallback?.invoke()
        assertEquals(
            AudioOutputProvider.FORMAT_SUPPORTED_DIRECTLY,
            provider.getFormatSupport(fmtConfig).supportLevel,
        )

        // 3) packetizer 初始化失败写入 failedIecEncodings，后续路由变更不得清除
        shouldFailPacketizer = true
        val failConfig = provider.getOutputConfig(fmtConfig)
        try {
            provider.getAudioOutput(failConfig)
            fail("Expected InitializationException when packetizer creation fails")
        } catch (_: AudioOutputProvider.InitializationException) {
            // expected
        }
        assertEquals(
            AudioOutputProvider.FORMAT_UNSUPPORTED,
            provider.getFormatSupport(fmtConfig).supportLevel,
        )
        routeChangedCallback?.invoke()
        assertEquals(
            AudioOutputProvider.FORMAT_UNSUPPORTED,
            provider.getFormatSupport(fmtConfig).supportLevel,
        )
        provider.release()
    }
}
