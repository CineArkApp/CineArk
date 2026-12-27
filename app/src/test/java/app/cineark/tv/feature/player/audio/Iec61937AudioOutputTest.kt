package app.cineark.tv.feature.player.audio

import android.media.AudioDeviceInfo
import android.media.AudioTrack
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioOutput
import androidx.media3.exoplayer.audio.AudioOutputProvider
import androidx.media3.exoplayer.audio.DefaultAudioSink
import app.cineark.tv.core.settings.AudioOutputMode
import app.cineark.tv.feature.player.PlayerOutputModeController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CopyOnWriteArraySet

@OptIn(UnstableApi::class)
class Iec61937AudioOutputTest {

    private class FakeTrackSink : Iec61937TrackSink {
        override var audioSessionId: Int = 7
        override var playState: Int = AudioTrack.PLAYSTATE_PLAYING
        override var playbackHeadPosition: Int = 0
        override var routedDevice: AudioRouteDeviceInfo? = null
        var maxBytesPerWrite: Int = Int.MAX_VALUE
        var nextWriteError: Int? = null
        var flushCount = 0
        var stopCount = 0
        var playCount = 0
        var pauseCount = 0
        var pausedBeforeRelease = false
        var volumeBeforeRelease = 1f
        var released = false
        var lastVolume = 1f
        val writtenBytes = mutableListOf<Byte>()
        var routingListener: ((Int) -> Unit)? = null
        var tsFrame: Long? = null
        var tsNano: Long? = null

        override fun play() {
            playCount += 1
            playState = AudioTrack.PLAYSTATE_PLAYING
        }
        override fun pause() {
            pauseCount += 1
            playState = AudioTrack.PLAYSTATE_PAUSED
        }
        override fun flush() { flushCount += 1 }
        override fun stop() {
            stopCount += 1
            playState = AudioTrack.PLAYSTATE_STOPPED
            playbackHeadPosition = 0
        }
        override fun releaseAsync(onReleased: () -> Unit) {
            pausedBeforeRelease = (playState == AudioTrack.PLAYSTATE_PAUSED)
            volumeBeforeRelease = lastVolume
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
        override fun setVolume(volume: Float) { this.lastVolume = volume }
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

        // Timestamp clamping & stall detection (short 300ms pause/glitch must not stall; >= 2s triggers stall).
        nowNs = 1_000_000_000L
        sink.playbackHeadPosition = 100_000
        assertFalse(output.isStalled())
        nowNs = 1_300_000_000L // +300ms -> still within AVR tolerance
        assertFalse(output.isStalled())
        nowNs = 3_100_000_000L // +2.1s stuck after head advanced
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

    private class FakePcmAudioOutput(
        private val sampleRate: Int = 48_000,
    ) : AudioOutput {
        private val listeners = CopyOnWriteArraySet<AudioOutput.Listener>()
        var writtenBytes = 0
        var released = false

        override fun play() = Unit
        override fun pause() = Unit
        override fun write(buffer: ByteBuffer, encodedAccessUnitCount: Int, presentationTimeUs: Long): Boolean {
            writtenBytes += buffer.remaining()
            buffer.position(buffer.limit())
            return true
        }
        override fun flush() = Unit
        override fun stop() = Unit
        override fun release() {
            released = true
            listeners.forEach { it.onReleased() }
        }
        override fun setVolume(volume: Float) = Unit
        override fun isOffloadedPlayback(): Boolean = false
        override fun getAudioSessionId(): Int = 11
        override fun getSampleRate(): Int = sampleRate
        override fun getBufferSizeInFrames(): Long = 4096L
        override fun getPositionUs(): Long = 0L
        override fun getPlaybackParameters(): PlaybackParameters = PlaybackParameters.DEFAULT
        override fun isStalled(): Boolean = false
        override fun addListener(listener: AudioOutput.Listener) { listeners.add(listener) }
        override fun removeListener(listener: AudioOutput.Listener) { listeners.remove(listener) }
        override fun setPlaybackParameters(playbackParameters: PlaybackParameters) = Unit
        override fun setOffloadDelayPadding(delayInFrames: Int, paddingInFrames: Int) = Unit
        override fun setOffloadEndOfStream() = Unit
        override fun attachAuxEffect(effectId: Int) = Unit
        override fun setAuxEffectSendLevel(level: Float) = Unit
        override fun setPreferredDevice(audioDeviceInfo: AudioDeviceInfo?) = Unit
    }

    private fun testAppContext(): android.content.Context = object : android.app.Application() {
        override fun getApplicationContext(): android.content.Context = this
    }

    private fun formatConfig(mime: String, sampleRate: Int, channels: Int, pcmEncoding: Int = Format.NO_VALUE) =
        AudioOutputProvider.FormatConfig.Builder(
            Format.Builder()
                .setSampleMimeType(mime)
                .setSampleRate(sampleRate)
                .setChannelCount(channels)
                .apply { if (pcmEncoding != Format.NO_VALUE) setPcmEncoding(pcmEncoding) }
                .build(),
        ).build()

    private fun ac3Packet(): ByteBuffer = ByteBuffer.allocateDirect(128).order(ByteOrder.LITTLE_ENDIAN)

    private fun trueHdChunk(): ByteBuffer = ByteBuffer.allocateDirect(16).order(ByteOrder.LITTLE_ENDIAN).apply {
        put(4, 0xF8.toByte())
        put(5, 0x72.toByte())
        put(6, 0x6F.toByte())
        put(7, 0xBA.toByte())
        put(8, 0x00.toByte()) // 40 samples/AU * 16 = 640 frames
    }

    @Test
    fun ac3WithTailDrainsMonotonicallyWithoutCuttingOff() {
        var nowNs = 0L
        val sinks = mutableListOf<FakeTrackSink>()
        val decision = Iec61937RouteDecision(true, false, setOf(Iec61937FormatResolver.ENCODING_IEC61937), "HDMI ready")
        val provider = Iec61937AudioOutputProvider(
            context = testAppContext(),
            delegate = unsupportedDelegate(),
            routingGuard = fixedRoutingGuard(decision),
            nativeAvailableProvider = { true },
            minBufferSizeQuery = { _, _ -> 4096 },
            packetizerFactory = { FakePacketizer(ArrayDeque(listOf(ByteArray(6144)))) },
            trackSinkFactory = { _, _, _ -> FakeTrackSink().also { sinks += it } },
            positionTrackerFactory = { spec ->
                Iec61937PositionTracker(spec.carrierSampleRate, spec.carrierChannelCount * 2) { nowNs }
            },
        )
        val sink = DefaultAudioSink.Builder(testAppContext()).setAudioOutputProvider(provider).build()
        val fmt = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AC3).setSampleRate(48_000).setChannelCount(6).build()
        sink.configure(fmt, 0, null)
        sink.play()
        assertTrue(sink.handleBuffer(ac3Packet(), 0L, 1))
        val track = sinks.single()
        track.playbackHeadPosition = 768 // Half played (16ms remaining)
        assertTrue(sink.hasPendingData())
        sink.playToEndOfStream()
        assertFalse("Must not cut off remaining 16ms tail immediately on stop", sink.isEnded)

        nowNs = 10_000_000L // +10ms (26ms < 32ms)
        assertFalse(sink.isEnded)

        nowNs = 20_000_000L // +20ms (36ms >= 32ms)
        assertTrue(sink.isEnded)
        provider.release()
    }

    @Test
    fun stopIsIdempotentAndFlushResetsEosDrainState() {
        var nowNs = 0L
        val sink = FakeTrackSink()
        val ac3Spec = Iec61937FormatResolver.resolveIec61937Spec(MimeTypes.AUDIO_AC3, 48_000, 6)!!
        val tracker = Iec61937PositionTracker(48_000, 4) { nowNs }
        val packetizer = FakePacketizer(ArrayDeque(listOf(ByteArray(6144))))
        val output = Iec61937AudioOutput(sink, ac3Spec, 32_768, packetizer, tracker)
        output.play()
        assertTrue(output.write(ac3Packet(), 1, 0L))
        sink.playbackHeadPosition = 1536

        output.stop()
        output.stop()
        assertEquals(1, sink.stopCount)
        assertEquals(32_000L, output.getPositionUs())

        output.flush()
        assertEquals(1, sink.flushCount)
        assertEquals(0L, output.getPositionUs())
        val prevPlayCount = sink.playCount
        output.play()
        assertEquals(prevPlayCount + 1, sink.playCount)
        output.release()
    }

    @Test
    fun trueHdZeroOutputBufferAndPartialTailMatFrameEndCleanlyInDefaultAudioSink() {
        val hbrDecision = Iec61937RouteDecision(true, true, setOf(Iec61937FormatResolver.ENCODING_IEC61937), "HDMI ready")

        // Case A: zero emitted carrier bytes (still buffering initial MAT frame)
        val zeroProvider = Iec61937AudioOutputProvider(
            context = testAppContext(),
            delegate = unsupportedDelegate(),
            routingGuard = fixedRoutingGuard(hbrDecision),
            nativeAvailableProvider = { true },
            minBufferSizeQuery = { _, _ -> 4096 },
            packetizerFactory = { FakePacketizer(ArrayDeque(listOf(ByteArray(0)))) },
            trackSinkFactory = { _, _, _ -> FakeTrackSink() },
        )
        val zeroSink = DefaultAudioSink.Builder(testAppContext()).setAudioOutputProvider(zeroProvider).build()
        val trueHdFmt = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_TRUEHD).setSampleRate(48_000).setChannelCount(8).build()
        zeroSink.configure(trueHdFmt, 0, null)
        zeroSink.play()
        assertTrue(zeroSink.handleBuffer(trueHdChunk(), 0L, 1))
        zeroSink.playToEndOfStream()
        assertTrue(zeroSink.isEnded)
        zeroProvider.release()

        // Case B: 1 MAT frame emitted (61440 bytes = 20ms @ 192kHz 8ch) + 1 trailing buffered AU (zero bytes)
        var nowNs = 0L
        val partialProvider = Iec61937AudioOutputProvider(
            context = testAppContext(),
            delegate = unsupportedDelegate(),
            routingGuard = fixedRoutingGuard(hbrDecision),
            nativeAvailableProvider = { true },
            minBufferSizeQuery = { _, _ -> 4096 },
            packetizerFactory = { FakePacketizer(ArrayDeque(listOf(ByteArray(61_440), ByteArray(0)))) },
            trackSinkFactory = { _, _, _ -> FakeTrackSink() },
            positionTrackerFactory = { spec ->
                Iec61937PositionTracker(spec.carrierSampleRate, spec.carrierChannelCount * 2) { nowNs }
            },
        )
        val partialSink = DefaultAudioSink.Builder(testAppContext()).setAudioOutputProvider(partialProvider).build()
        partialSink.configure(trueHdFmt, 0, null)
        partialSink.play()
        assertTrue(partialSink.handleBuffer(trueHdChunk(), 0L, 1))
        assertTrue(partialSink.handleBuffer(trueHdChunk(), 13_333L, 1))
        partialSink.playToEndOfStream()

        nowNs = 10_000_000L // 10ms < 20ms MAT frame duration -> must still drain
        assertFalse(partialSink.isEnded)
        nowNs = 25_000_000L // 25ms >= 20ms MAT frame drained -> advances to EOS
        assertTrue(partialSink.isEnded)
        partialProvider.release()
    }

    @Test
    fun defaultAudioSinkTransitionsFromAc3IecToPcmCleanly() {
        var nowNs = 0L
        val states = mutableListOf<AudioOutputRuntimeState>()
        val iecSinks = mutableListOf<FakeTrackSink>()
        val pcmOutputs = mutableListOf<FakePcmAudioOutput>()
        val decision = Iec61937RouteDecision(true, false, setOf(Iec61937FormatResolver.ENCODING_IEC61937), "HDMI ready")
        val pcmDelegate = object : AudioOutputProvider {
            override fun getFormatSupport(formatConfig: AudioOutputProvider.FormatConfig) =
                AudioOutputProvider.FormatSupport.Builder()
                    .setFormatSupportLevel(AudioOutputProvider.FORMAT_SUPPORTED_DIRECTLY)
                    .build()
            override fun getOutputConfig(formatConfig: AudioOutputProvider.FormatConfig) =
                AudioOutputProvider.OutputConfig.Builder()
                    .setEncoding(C.ENCODING_PCM_16BIT)
                    .setSampleRate(48_000)
                    .setChannelMask(android.media.AudioFormat.CHANNEL_OUT_STEREO)
                    .setBufferSize(8192)
                    .setAudioAttributes(formatConfig.audioAttributes)
                    .setAudioSessionId(formatConfig.audioSessionId)
                    .build()
            override fun getAudioOutput(outputConfig: AudioOutputProvider.OutputConfig): AudioOutput =
                FakePcmAudioOutput().also { pcmOutputs += it }
            override fun addListener(listener: AudioOutputProvider.Listener) = Unit
            override fun removeListener(listener: AudioOutputProvider.Listener) = Unit
            override fun setClock(clock: Clock) = Unit
            override fun release() = Unit
        }
        val provider = Iec61937AudioOutputProvider(
            context = testAppContext(),
            delegate = pcmDelegate,
            routingGuard = fixedRoutingGuard(decision),
            nativeAvailableProvider = { true },
            minBufferSizeQuery = { _, _ -> 4096 },
            packetizerFactory = { FakePacketizer(ArrayDeque(listOf(ByteArray(6144)))) },
            trackSinkFactory = { _, _, _ -> FakeTrackSink().also { iecSinks += it } },
            onRuntimeStateChanged = { states += it },
            positionTrackerFactory = { spec ->
                Iec61937PositionTracker(spec.carrierSampleRate, spec.carrierChannelCount * 2) { nowNs }
            },
        )
        val sink = DefaultAudioSink.Builder(testAppContext()).setAudioOutputProvider(provider).build()
        val ac3Fmt = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AC3).setSampleRate(48_000).setChannelCount(6).build()
        sink.configure(ac3Fmt, 0, null)
        sink.play()
        assertTrue(sink.handleBuffer(ac3Packet(), 0L, 1))
        iecSinks.single().playbackHeadPosition = 1536
        assertEquals(ActiveAudioOutputPath.IEC61937_ACTIVE, states.last().activePath)

        // Switch same sink to PCM (e.g. next track or next episode AAC)
        val pcmFmt = Format.Builder()
            .setSampleMimeType(MimeTypes.AUDIO_RAW)
            .setSampleRate(48_000)
            .setChannelCount(2)
            .setPcmEncoding(C.ENCODING_PCM_16BIT)
            .build()
        sink.configure(pcmFmt, 0, null)
        val pcmBuf = ByteBuffer.allocateDirect(64).order(ByteOrder.LITTLE_ENDIAN)
        assertTrue(sink.handleBuffer(pcmBuf, 32_000L, 1))
        assertEquals(1, pcmOutputs.size)
        assertEquals(ActiveAudioOutputPath.SYSTEM_PCM, states.last().activePath)
        provider.release()
    }

    @Test
    fun routeInvalidationBlocksPendingBurstNewWritesPlayAndFlush() {
        val sink = FakeTrackSink().apply { maxBytesPerWrite = 16 }
        val packetizer = FakePacketizer(ArrayDeque(listOf(ByteArray(32), ByteArray(16))))
        val output = Iec61937AudioOutput(sink, dtsHdSpec, 131_072, packetizer)
        output.play()
        assertFalse(output.write(ByteBuffer.wrap(byteArrayOf(1, 2)), 1, 0L))
        assertEquals(16, sink.writtenBytes.size)

        sink.routingListener?.invoke(Iec61937RoutePolicy.TYPE_BUILTIN_SPEAKER)
        val prevPlays = sink.playCount
        output.play()
        assertEquals(prevPlays, sink.playCount)
        assertEquals(0f, sink.lastVolume, 0.0001f)

        try {
            output.write(ByteBuffer.wrap(byteArrayOf(1, 2)), 1, 0L)
            fail("Expected WriteException after routing became unsafe")
        } catch (e: AudioOutput.WriteException) {
            assertEquals(Iec61937AudioOutput.ERROR_ROUTING_UNSAFE, e.errorCode)
            assertTrue(e.isRecoverable)
        }
        assertEquals(16, sink.writtenBytes.size)

        // Flush must not revive an invalidated track
        output.flush()
        try {
            output.write(ByteBuffer.wrap(byteArrayOf(3, 4)), 1, 20_000L)
            fail("Expected invalidated output to stay blocked after flush")
        } catch (e: AudioOutput.WriteException) {
            assertEquals(Iec61937AudioOutput.ERROR_ROUTING_UNSAFE, e.errorCode)
        }
        assertEquals(16, sink.writtenBytes.size)
        output.release()
    }

    @Test
    fun opticalAllowsOrdinaryAc3AndProviderInvalidatesOldHbrOnDeviceCallback() {
        val hdmiHbr = Iec61937RouteDecision(true, true, setOf(Iec61937FormatResolver.ENCODING_IEC61937), "HDMI ready")
        val opticalOnly = Iec61937RouteDecision(true, false, setOf(Iec61937FormatResolver.ENCODING_IEC61937), "Optical ready")
        var currentDecision = hdmiHbr
        var routeCallback: (() -> Unit)? = null
        val routingGuard = object : Iec61937RoutingGuard {
            override fun evaluateRoute(): Iec61937RouteDecision = currentDecision
            override fun registerListener(onRouteChanged: () -> Unit): () -> Unit {
                routeCallback = onRouteChanged
                return {}
            }
        }
        val sinks = mutableListOf<FakeTrackSink>()
        val provider = Iec61937AudioOutputProvider(
            context = testAppContext(),
            delegate = unsupportedDelegate(),
            routingGuard = routingGuard,
            nativeAvailableProvider = { true },
            minBufferSizeQuery = { _, _ -> 4096 },
            packetizerFactory = { FakePacketizer(ArrayDeque(listOf(ByteArray(32)))) },
            trackSinkFactory = { _, _, _ -> FakeTrackSink().apply { maxBytesPerWrite = 16 }.also { sinks += it } },
        )
        provider.addListener(object : AudioOutputProvider.Listener {
            override fun onFormatSupportChanged() = Unit
        })

        // Start DTS-HD on HDMI
        val dtsCfg = formatConfig(MimeTypes.AUDIO_DTS_HD, 48_000, 8)
        val hbrOut = provider.getAudioOutput(provider.getOutputConfig(dtsCfg))
        hbrOut.play()
        assertFalse(hbrOut.write(ByteBuffer.wrap(byteArrayOf(1)), 1, 0L))
        assertEquals(16, sinks.last().writtenBytes.size)

        // Device callback downgrades route to optical -> active HBR track is immediately blocked
        currentDecision = opticalOnly
        routeCallback?.invoke()
        try {
            hbrOut.write(ByteBuffer.wrap(byteArrayOf(1)), 1, 0L)
            fail("Expected active HBR output to be blocked after optical route change")
        } catch (e: AudioOutput.WriteException) {
            assertEquals(Iec61937AudioOutput.ERROR_ROUTING_UNSAFE, e.errorCode)
        }
        assertEquals(16, sinks.last().writtenBytes.size)

        // Ordinary AC-3 remains allowed on optical
        val ac3Cfg = formatConfig(MimeTypes.AUDIO_AC3, 48_000, 6)
        assertEquals(AudioOutputProvider.FORMAT_SUPPORTED_DIRECTLY, provider.getFormatSupport(ac3Cfg).supportLevel)
        val ac3Out = provider.getAudioOutput(provider.getOutputConfig(ac3Cfg))
        ac3Out.play()
        sinks.last().routingListener?.invoke(Iec61937RoutePolicy.TYPE_LINE_DIGITAL)
        assertFalse(ac3Out.write(ByteBuffer.wrap(byteArrayOf(2)), 1, 0L))
        assertEquals(16, sinks.last().writtenBytes.size)

        // Restoring HDMI allows creating a fresh DTS-HD output while the old one stays blocked
        currentDecision = hdmiHbr
        routeCallback?.invoke()
        assertEquals(AudioOutputProvider.FORMAT_SUPPORTED_DIRECTLY, provider.getFormatSupport(dtsCfg).supportLevel)
        val freshHbrOut = provider.getAudioOutput(provider.getOutputConfig(dtsCfg))
        freshHbrOut.play()
        try {
            hbrOut.write(ByteBuffer.wrap(byteArrayOf(3)), 1, 0L)
            fail("Old invalidated output must never revive")
        } catch (_: AudioOutput.WriteException) {
            // expected
        }
        hbrOut.release()
        ac3Out.release()
        freshHbrOut.release()
        provider.release()
    }

    @Test
    fun pauseResetAndStaleCalibrationExpiryAndWrapAcrossPause() {
        var now = 1_000_000_000L
        val tracker = Iec61937PositionTracker(48_000, 4) { now }
        tracker.onBytesWritten(48_000 * 4) // 1s written
        assertEquals(100_000L, tracker.getPositionUs(4_800, true) { f, t -> f[0] = 4_800; t[0] = now; true })

        // Pause 3s -> resume with unavailable timestamp -> stays at 100ms, not stalled
        tracker.onPause(4_800)
        now += 3_000_000_000L
        tracker.onPlay()
        assertEquals(100_000L, tracker.getPositionUs(4_800, true) { _, _ -> false })
        assertFalse(tracker.isStalled(4_800, true))

        // Short 300ms window after resume does not falsely stall; genuine >= 2s stall triggers isStalled
        now += 300_000_000L
        assertFalse(tracker.isStalled(4_800, true))
        now += 1_800_000_000L
        assertTrue(tracker.isStalled(4_800, true))

        // Calibration expires when timestamp polling fails past validity window (1s): stops extrapolating without backward jump
        val calStart = now
        tracker.getPositionUs(9_600, true) { f, t -> f[0] = 9_600; t[0] = calStart; true }
        now += 500_000_000L // within 1s validity -> extrapolates
        assertEquals(700_000L, tracker.getPositionUs(9_600, true) { _, _ -> false })
        now += 700_000_000L // 1.2s elapsed > 1s validity + poll fails -> holds monotonic floor (700ms) instead of jumping backward or extrapolating further
        assertEquals(700_000L, tracker.getPositionUs(9_600, true) { _, _ -> false })

        // Seek reset clears state; 32-bit wrap persists across pause
        tracker.reset()
        tracker.onBytesWritten(100_000 * 4)
        tracker.getPositionUs(0xFFFF_F000.toInt(), true)
        tracker.onPause(0xFFFF_F800.toInt())
        now += 1_000_000_000L
        tracker.onPlay()
        assertFalse(tracker.hasPendingData(0x0000_1000))
    }

    @Test
    fun switchingIecToAacAndBackTracksSystemPcmFfmpegPcmAndIgnoresStaleCallbacks() {
        val states = mutableListOf<AudioOutputRuntimeState>()
        var decoderName: String? = "c2.android.aac.decoder"
        val decision = Iec61937RouteDecision(true, false, setOf(Iec61937FormatResolver.ENCODING_IEC61937), "HDMI ready")
        val pcmDelegate = object : AudioOutputProvider {
            override fun getFormatSupport(formatConfig: AudioOutputProvider.FormatConfig) =
                AudioOutputProvider.FormatSupport.Builder()
                    .setFormatSupportLevel(AudioOutputProvider.FORMAT_SUPPORTED_DIRECTLY)
                    .build()
            override fun getOutputConfig(formatConfig: AudioOutputProvider.FormatConfig) =
                AudioOutputProvider.OutputConfig.Builder()
                    .setEncoding(C.ENCODING_PCM_16BIT)
                    .setSampleRate(48_000)
                    .setChannelMask(android.media.AudioFormat.CHANNEL_OUT_STEREO)
                    .setBufferSize(8192)
                    .setAudioAttributes(formatConfig.audioAttributes)
                    .setAudioSessionId(formatConfig.audioSessionId)
                    .build()
            override fun getAudioOutput(outputConfig: AudioOutputProvider.OutputConfig) = FakePcmAudioOutput()
            override fun addListener(listener: AudioOutputProvider.Listener) = Unit
            override fun removeListener(listener: AudioOutputProvider.Listener) = Unit
            override fun setClock(clock: Clock) = Unit
            override fun release() = Unit
        }
        val provider = Iec61937AudioOutputProvider(
            context = testAppContext(),
            delegate = pcmDelegate,
            routingGuard = fixedRoutingGuard(decision),
            nativeAvailableProvider = { true },
            minBufferSizeQuery = { _, _ -> 4096 },
            packetizerFactory = { FakePacketizer() },
            trackSinkFactory = { _, _, _ -> FakeTrackSink() },
            onRuntimeStateChanged = { states += it },
            activeAudioDecoderNameProvider = { decoderName },
        )

        val ac3Cfg = formatConfig(MimeTypes.AUDIO_AC3, 48_000, 6)
        val aacCfg = formatConfig(MimeTypes.AUDIO_RAW, 48_000, 2, C.ENCODING_PCM_16BIT)

        // 1) AC-3 IEC active; querying unsupported DTS-HD does not alter runtime state
        val outIec = provider.getAudioOutput(provider.getOutputConfig(ac3Cfg))
        assertEquals(ActiveAudioOutputPath.IEC61937_ACTIVE, states.last().activePath)
        provider.getFormatSupport(formatConfig(MimeTypes.AUDIO_DTS_HD, 48_000, 8))
        assertEquals(ActiveAudioOutputPath.IEC61937_ACTIVE, states.last().activePath)

        // 2) Switch to AAC (system decoder PCM)
        val outSysPcm = provider.getAudioOutput(provider.getOutputConfig(aacCfg))
        assertEquals(ActiveAudioOutputPath.SYSTEM_PCM, states.last().activePath)

        // 3) Releasing old IEC output does not change current SYSTEM_PCM state
        outIec.release()
        assertEquals(ActiveAudioOutputPath.SYSTEM_PCM, states.last().activePath)

        // 4) Switch to FFmpeg-decoded PCM track
        decoderName = "OMX.ffmpeg.audio.decoder"
        val outFfmpegPcm = provider.getAudioOutput(provider.getOutputConfig(aacCfg))
        assertEquals(ActiveAudioOutputPath.FFMPEG_PCM, states.last().activePath)

        // 5) Switch back to AC-3 IEC
        val outIecAgain = provider.getAudioOutput(provider.getOutputConfig(ac3Cfg))
        assertEquals(ActiveAudioOutputPath.IEC61937_ACTIVE, states.last().activePath)

        outSysPcm.release()
        outFfmpegPcm.release()
        outIecAgain.release()
        provider.release()

        // Controller-level preload guard: future episode decoder/track callbacks must not overwrite current episode
        val controller = PlayerOutputModeController()
        controller.audioOutputMode = AudioOutputMode.IEC61937
        val (_, audioGen) = controller.stageAudioRuntimeForBuild(forceFfmpegFallback = false)
        controller.applyAudioRuntimeIfCurrent(
            audioGen,
            AudioOutputRuntimeState(AudioOutputMode.IEC61937, ActiveAudioOutputPath.IEC61937_ACTIVE, "48kHz 2ch"),
        )
        val nextEpisodeGen = controller.allocateDvMediaItemGeneration()
        assertFalse(controller.onAudioDecoderInitialized(audioGen, nextEpisodeGen, "c2.android.aac.decoder"))
        assertFalse(controller.onAudioTrackInitialized(audioGen, nextEpisodeGen, C.ENCODING_PCM_16BIT))
        assertEquals(ActiveAudioOutputPath.IEC61937_ACTIVE, controller.audioRuntimeState.activePath)

        // After transitioning to next episode, preloaded audio metadata applies cleanly
        controller.resetDvForNextEpisode(sourceDvProfile = null, targetMediaItemGen = nextEpisodeGen)
        assertEquals(ActiveAudioOutputPath.SYSTEM_PCM, controller.audioRuntimeState.activePath)
    }

    @Test
    fun audioSessionIdMutationAfterInitialOpenStillMatchesIec61937PlanOnFlush() {
        val states = mutableListOf<AudioOutputRuntimeState>()
        val createdSessionIds = mutableListOf<Int>()
        var delegateCalls = 0
        val decision = Iec61937RouteDecision(true, true, setOf(Iec61937FormatResolver.ENCODING_IEC61937), "HDMI ready")
        val guardDelegate = object : AudioOutputProvider {
            override fun getFormatSupport(formatConfig: AudioOutputProvider.FormatConfig) =
                AudioOutputProvider.FormatSupport.Builder()
                    .setFormatSupportLevel(AudioOutputProvider.FORMAT_UNSUPPORTED)
                    .build()
            override fun getOutputConfig(formatConfig: AudioOutputProvider.FormatConfig) =
                error("unexpected delegate getOutputConfig")
            override fun getAudioOutput(outputConfig: AudioOutputProvider.OutputConfig): AudioOutput {
                delegateCalls += 1
                error("delegate.getAudioOutput must not be called after sessionId update")
            }
            override fun addListener(listener: AudioOutputProvider.Listener) = Unit
            override fun removeListener(listener: AudioOutputProvider.Listener) = Unit
            override fun setClock(clock: Clock) = Unit
            override fun release() = Unit
        }
        val provider = Iec61937AudioOutputProvider(
            context = testAppContext(),
            delegate = guardDelegate,
            routingGuard = fixedRoutingGuard(decision),
            nativeAvailableProvider = { true },
            minBufferSizeQuery = { _, _ -> 8192 },
            packetizerFactory = { FakePacketizer(ArrayDeque(listOf(ByteArray(6144)))) },
            trackSinkFactory = { _, cfg, _ ->
                createdSessionIds += cfg.audioSessionId
                FakeTrackSink().apply { audioSessionId = if (cfg.audioSessionId == 0) 42 else cfg.audioSessionId }
            },
            onRuntimeStateChanged = { states += it },
        )

        val dtsCfg = formatConfig(MimeTypes.AUDIO_DTS_HD, 48_000, 8)
        val initialOutputCfg = provider.getOutputConfig(dtsCfg)
        assertEquals(C.AUDIO_SESSION_ID_UNSET, initialOutputCfg.audioSessionId)
        val firstOutput = provider.getAudioOutput(initialOutputCfg)
        assertEquals(42, firstOutput.audioSessionId)
        firstOutput.release()

        // Simulate Media3 DefaultAudioSink.flush() reusing configuration.outputConfig mutated with Android's assigned sessionId=42.
        val mutatedAfterFlush = initialOutputCfg.buildUpon().setAudioSessionId(42).build()
        val secondOutput = provider.getAudioOutput(mutatedAfterFlush)
        assertTrue(secondOutput is Iec61937AudioOutput)
        assertEquals(42, secondOutput.audioSessionId)
        assertEquals(listOf(C.AUDIO_SESSION_ID_UNSET, 42), createdSessionIds)
        assertEquals(0, delegateCalls)
        assertEquals(ActiveAudioOutputPath.IEC61937_ACTIVE, states.last().activePath)
        secondOutput.release()
        provider.release()
    }

    @Test
    fun rejectedIecPlanShortCircuitsRetryWithoutCallingDelegate() {
        var delegateGetOutputCalls = 0
        var routeDecision = Iec61937RouteDecision(true, true, setOf(Iec61937FormatResolver.ENCODING_IEC61937), "HDMI ready")
        val trackingDelegate = object : AudioOutputProvider {
            override fun getFormatSupport(formatConfig: AudioOutputProvider.FormatConfig) =
                AudioOutputProvider.FormatSupport.Builder()
                    .setFormatSupportLevel(AudioOutputProvider.FORMAT_UNSUPPORTED)
                    .build()
            override fun getOutputConfig(formatConfig: AudioOutputProvider.FormatConfig) =
                error("unexpected delegate getOutputConfig")
            override fun getAudioOutput(outputConfig: AudioOutputProvider.OutputConfig): AudioOutput {
                delegateGetOutputCalls += 1
                return FakePcmAudioOutput()
            }
            override fun addListener(listener: AudioOutputProvider.Listener) = Unit
            override fun removeListener(listener: AudioOutputProvider.Listener) = Unit
            override fun setClock(clock: Clock) = Unit
            override fun release() = Unit
        }
        val provider = Iec61937AudioOutputProvider(
            context = testAppContext(),
            delegate = trackingDelegate,
            routingGuard = object : Iec61937RoutingGuard {
                override fun evaluateRoute(): Iec61937RouteDecision = routeDecision
                override fun registerListener(onRouteChanged: () -> Unit): () -> Unit = {}
            },
            nativeAvailableProvider = { true },
            minBufferSizeQuery = { _, _ -> 8192 },
            packetizerFactory = { FakePacketizer() },
            trackSinkFactory = { _, _, _ -> FakeTrackSink() },
        )

        val ac3Cfg = formatConfig(MimeTypes.AUDIO_AC3, 48_000, 6)
        val outputCfg = provider.getOutputConfig(ac3Cfg)

        // Hot-plug switch to Bluetooth right before getAudioOutput()
        routeDecision = Iec61937RouteDecision(false, false, emptySet(), "蓝牙或耳机输出中")
        try {
            provider.getAudioOutput(outputCfg)
            fail("Expected InitializationException on hot-plug unsafe route")
        } catch (_: AudioOutputProvider.InitializationException) {
            // expected
        }
        // Simulate DefaultAudioSink's 50ms retry with the exact same OutputConfig
        try {
            provider.getAudioOutput(outputCfg)
            fail("Retry must still fail with InitializationException instead of bypassing routingGuard")
        } catch (_: AudioOutputProvider.InitializationException) {
            // expected
        }
        assertEquals(0, delegateGetOutputCalls)
        provider.release()
    }

    @Test
    fun coldStartZeroHeadDoesNotStallDuringAvrLockWindow() {
        var nowNs = 1_000_000_000L
        val tracker = Iec61937PositionTracker(192_000, 16) { nowNs }
        tracker.onBytesWritten(192_000 * 16)
        tracker.onPlay()
        assertFalse(tracker.isStalled(0, true))
        nowNs += 300_000_000L
        assertFalse(tracker.isStalled(0, true))
        nowNs += 2_500_000_000L
        assertFalse("Cold-start head==0 during AVR PLL lock must not trigger destructive flush", tracker.isStalled(0, true))

        // Once head advances past 0, a genuine >= 2s freeze triggers stall recovery
        assertFalse(tracker.isStalled(10_000, true))
        nowNs += 2_100_000_000L
        assertTrue(tracker.isStalled(10_000, true))
    }

    @Test
    fun releasePausesAndMutesInvalidatedTrackAndRejectsVolumeUnmute() {
        val sink = FakeTrackSink()
        val output = Iec61937AudioOutput(sink, dtsHdSpec, 131_072, FakePacketizer())
        output.play()
        assertEquals(AudioTrack.PLAYSTATE_PLAYING, sink.playState)

        // Route invalidation immediately mutes and blocks subsequent setVolume unmuting
        assertTrue(output.invalidateForRouteChange())
        assertEquals(0f, sink.lastVolume, 0.0001f)
        output.setVolume(1f)
        assertEquals(0f, sink.lastVolume, 0.0001f)

        // release() synchronously pauses before releaseAsync()
        output.release()
        assertTrue(sink.pausedBeforeRelease)
        assertEquals(0f, sink.volumeBeforeRelease, 0.0001f)
    }

    @Test
    fun onPositionAdvancingFiresWithWallClockMsOnlyAfterHeadAdvances() {
        var wallMs = 1_700_000_000_000L
        val sink = FakeTrackSink()
        val packetizer = FakePacketizer(ArrayDeque(listOf(ByteArray(48_000 * 4))))
        val ac3Spec = Iec61937FormatResolver.resolveIec61937Spec(MimeTypes.AUDIO_AC3, 48_000, 6)!!
        val output = Iec61937AudioOutput(
            sink = sink,
            spec = ac3Spec,
            carrierBufferSizeBytes = 32_768,
            packetizer = packetizer,
            wallClockMsProvider = { wallMs },
        )
        val advancingEvents = mutableListOf<Long>()
        output.addListener(object : AudioOutput.Listener {
            override fun onPositionAdvancing(playoutStartSystemTimeMs: Long) {
                advancingEvents += playoutStartSystemTimeMs
            }
            override fun onOffloadDataRequest() = Unit
            override fun onOffloadPresentationEnded() = Unit
            override fun onUnderrun() = Unit
            override fun onReleased() = Unit
        })

        output.play()
        assertTrue(output.write(ByteBuffer.wrap(byteArrayOf(1, 2)), 1, 0L))
        // Head is still 0 -> must NOT report advancing with 0L (1970 epoch)
        assertTrue(advancingEvents.isEmpty())

        // Advance head by 24,000 frames (= 500ms at 48kHz)
        wallMs += 500L
        sink.playbackHeadPosition = 24_000
        assertEquals(500_000L, output.getPositionUs())
        assertEquals(listOf(1_700_000_000_000L), advancingEvents)
        output.release()
    }

    @Test
    fun synchronousRoutedDeviceCheckInWriteBlocksUnsafeDeviceImmediately() {
        val sink = FakeTrackSink().apply {
            routedDevice = AudioRouteDeviceInfo(type = Iec61937RoutePolicy.TYPE_BUILTIN_SPEAKER)
        }
        val flagged = mutableListOf<Int>()
        val output = Iec61937AudioOutput(
            sink = sink,
            spec = dtsHdSpec,
            carrierBufferSizeBytes = 131_072,
            packetizer = FakePacketizer(ArrayDeque(listOf(ByteArray(64)))),
            onRoutingBecameUnsafe = { flagged += it },
        )
        output.play()
        try {
            output.write(ByteBuffer.wrap(byteArrayOf(1, 2, 3)), 1, 0L)
            fail("Expected synchronous routedDevice check to block speaker output before writing")
        } catch (e: AudioOutput.WriteException) {
            assertEquals(Iec61937AudioOutput.ERROR_ROUTING_UNSAFE, e.errorCode)
        }
        assertTrue(sink.writtenBytes.isEmpty())
        assertEquals(listOf(Iec61937RoutePolicy.TYPE_BUILTIN_SPEAKER), flagged)
        output.release()
    }

    @Test
    fun transientZeroHeadPastHalfRangeDoesNotTriggerFalseWrapAndLongStopDoesNotOverflow() {
        var nowNs = 1_000_000_000L
        val tracker = Iec61937PositionTracker(192_000, 16) { nowNs }
        tracker.onBytesWritten(16 * 100_000)
        // Past 0x8000_0000 (~3h06m at 192kHz), transient HAL 0 reading must NOT add +2^32 wraparound.
        tracker.getPositionUs(0x8000_1000.toInt(), true)
        assertEquals(100_000L * 1_000_000L / 192_000L, tracker.getPositionUs(0, true))
        // Still below real wrap: a slightly larger value should not jump by 2^32
        assertFalse(tracker.hasPendingData(0x8000_2000.toInt()))

        // Stopped simulation with 24h elapsed must not overflow Long
        tracker.reset()
        tracker.onBytesWritten(16 * 192_000)
        tracker.handleEndOfStream(0, true)
        nowNs += 24L * 3_600L * 1_000_000_000L
        assertFalse(tracker.hasPendingData(0))
        assertEquals(1_000_000L, tracker.getPositionUs(0, false))
    }

    @Test
    fun preloadedEpisodeReusingFfmpegDecoderPreservesFfmpegPcmPath() {
        val controller = PlayerOutputModeController()
        controller.audioOutputMode = AudioOutputMode.SYSTEM
        val (_, audioGen) = controller.stageAudioRuntimeForBuild(forceFfmpegFallback = false)
        val ep1Gen = controller.currentDvMediaItemGeneration()
        controller.onAudioDecoderInitialized(audioGen, ep1Gen, "OMX.ffmpeg.audio.decoder")
        controller.onAudioTrackInitialized(audioGen, ep1Gen, C.ENCODING_PCM_16BIT)
        assertEquals(ActiveAudioOutputPath.FFMPEG_PCM, controller.audioRuntimeState.activePath)

        // Episode 2 reuses the FFmpeg decoder (no new onAudioDecoderInitialized) and re-inits PCM AudioTrack
        val ep2Gen = controller.allocateDvMediaItemGeneration()
        assertFalse(controller.onAudioTrackInitialized(audioGen, ep2Gen, C.ENCODING_PCM_16BIT))
        controller.resetDvForNextEpisode(sourceDvProfile = null, targetMediaItemGen = ep2Gen)
        assertEquals(ActiveAudioOutputPath.FFMPEG_PCM, controller.audioRuntimeState.activePath)
    }

    private fun fixedRoutingGuard(decision: Iec61937RouteDecision) = object : Iec61937RoutingGuard {
        override fun evaluateRoute(): Iec61937RouteDecision = decision
        override fun registerListener(onRouteChanged: () -> Unit): () -> Unit = {}
    }

    private fun unsupportedDelegate() = object : AudioOutputProvider {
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
}
