package app.cineark.tv.feature.player.audio

import app.cineark.tv.feature.player.dv.*
import app.cineark.tv.feature.player.resolveDvInputBufferRewriteAction
import app.cineark.tv.feature.player.shouldStripDolbyVisionMimeForCodec
import app.cineark.tv.core.settings.DolbyVisionCompatMode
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
import org.junit.Test
import java.nio.ByteBuffer

@OptIn(UnstableApi::class)
class PlaybackOutputReviewTest {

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
        override fun stop() { playState = AudioTrack.PLAYSTATE_STOPPED; playbackHeadPosition = 0 }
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


    private fun ensureNoWritesAfterRouteChange(type: Int) {
        val sink = FakeTrackSink().apply { maxBytesPerWrite = 16 }
        val packetizer = FakePacketizer(ArrayDeque(listOf(ByteArray(32),ByteArray(16))))
        val flagged = mutableListOf<Int>()
        val out = Iec61937AudioOutput(sink,dtsHdSpec,131072,packetizer,onRoutingBecameUnsafe = {flagged += it})
        out.play()
        val input = ByteBuffer.wrap(byteArrayOf(10,20))
        assertFalse(out.write(input,1,0L))
        val before = sink.writtenBytes.size
        sink.routingListener!!.invoke(type)
        try {
            out.write(input,1,0L)
            out.write(ByteBuffer.wrap(byteArrayOf(30)),1,20000L)
        } catch (_: AudioOutput.WriteException) {}
        out.release()
        assertEquals(before,sink.writtenBytes.size)
    }

    @Test fun speakerMustBlockOldBursts() = ensureNoWritesAfterRouteChange(Iec61937RoutePolicy.TYPE_BUILTIN_SPEAKER)
    @Test fun opticalMustBlockHbr() {
        val optical = AudioRouteDeviceInfo(type=Iec61937RoutePolicy.TYPE_LINE_DIGITAL)
        val decision = Iec61937RoutePolicy.evaluateIec61937Route(listOf(optical),listOf(optical))
        assertFalse(Iec61937RoutePolicy.isSpecAllowedOnRoute(dtsHdSpec,decision))
        ensureNoWritesAfterRouteChange(optical.type)
    }

    @Test fun p5IsNotAnHdr10Fallback() {
        val format = Format.Builder().setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION).setCodecs("dvhe.05.06").build()
        val (out,path) = rewriteFormatForDvCompat(format,DolbyVisionCompatMode.NATIVE,true,true)
        val action = resolveDvInputBufferRewriteAction(true,true,out.sampleMimeType,path)
        assertFalse(path == ActiveDvOutputPath.FALLBACK_HDR10 || action == BitstreamRewriteAction.STRIP_TO_HDR10)
    }

    @Test fun failedRpuCannotBeCountedAsSuccessfulP81() {
        val converter = object : DolbyVisionRpuConverter {
            override val isAvailable = true
            override fun inspectUnspec62Nalu(annexBNalu: ByteArray,length: Int) = ParsedRpuFrameInfo(7,DetectedDvElType.FEL,false)
            override fun convertUnspec62ToP81(annexBNalu: ByteArray,length: Int): ByteArray? = null
        }
        val format = Format.Builder().setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION).setCodecs("dvhe.07.06").build()
        val (out,path) = rewriteFormatForDvCompat(format,DolbyVisionCompatMode.CONVERT_P81,false,converter.isAvailable)
        val action = resolveDvInputBufferRewriteAction(true,true,out.sampleMimeType,path)
        val base = byteArrayOf(0,0,1,2,1,11)
        val el = byteArrayOf(0,0,1,126,1,22)
        val original = byteArrayOf(0,0,1,124,1,33)
        val buf = ByteBuffer.wrap(base+el+original)
        val outcome = DolbyVisionBitstreamRewriter(converter).rewriteFlippedAnnexBBuffer(buf,action)
        val result = ByteArray(buf.remaining()).also {buf.get(it)}
        assertEquals(BitstreamRewriteOutcome.CONVERSION_FAILED, outcome)
        assertFalse(outcome == BitstreamRewriteOutcome.MODIFIED && result.contentEquals(base+original))
    }

    @Test fun capabilityQueryMustNotChangePlayingOutput() {
        val states = mutableListOf<AudioOutputRuntimeState>()
        val sinks = mutableListOf<FakeTrackSink>()
        val provider = ac3Provider(states,sinks)
        fun fmt(mime:String,ch:Int) = AudioOutputProvider.FormatConfig.Builder(Format.Builder()
            .setSampleMimeType(mime).setSampleRate(48000).setChannelCount(ch).build()).build()
        val output = provider.getAudioOutput(provider.getOutputConfig(fmt(MimeTypes.AUDIO_AC3,6)))
        output.play()
        assertEquals(ActiveAudioOutputPath.IEC61937_ACTIVE,states.last().activePath)
        provider.getFormatSupport(fmt(MimeTypes.AUDIO_DTS_HD,8))
        output.release()
        provider.release()
        assertEquals(ActiveAudioOutputPath.IEC61937_ACTIVE,states.last().activePath)
    }

    @Test fun media3ShouldEndAfterPlayedAc3() {
        val states = mutableListOf<AudioOutputRuntimeState>()
        val sinks = mutableListOf<FakeTrackSink>()
        val provider = ac3Provider(states,sinks)
        val media = androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(object: android.app.Application() {
            override fun getApplicationContext(): android.content.Context = this
        })
            .setAudioOutputProvider(provider).build()
        val fmt = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AC3).setSampleRate(48000).setChannelCount(6).build()
        media.configure(fmt,0,null)
        media.play()
        val packet = ByteBuffer.allocateDirect(128).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        assertTrue(media.handleBuffer(packet,0L,1))
        val track = sinks.single()
        track.playbackHeadPosition = 1536
        assertFalse(media.hasPendingData())
        media.playToEndOfStream()
        Thread.sleep(120)
        assertTrue(media.isEnded)
    }

    @Test fun pauseMustNotBeCountedAsAudioPlayback() {
        var now = 1_000_000_000L
        val tracker = Iec61937PositionTracker(48000,4) { now }
        tracker.onBytesWritten(9600*4)
        tracker.getPositionUs(4800,true) { frames,time ->
            frames[0]=4800; time[0]=now; true
        }
        val paused = tracker.getPositionUs(4800,false)
        now += 3_000_000_000L
        val resumed = tracker.getPositionUs(4800,true) { _,_ -> false }
        val stalled = tracker.isStalled(4800,true)
        assertEquals(paused,resumed)
        assertFalse(stalled)
    }

    private fun ac3Provider(states:MutableList<AudioOutputRuntimeState>,sinks:MutableList<FakeTrackSink>): Iec61937AudioOutputProvider {
        val hdmiDecision = Iec61937RouteDecision(
            allowed = true,
            allowHbr8Ch = false,
            advertisedEncodings = setOf(Iec61937FormatResolver.ENCODING_IEC61937),
            reason = "HDMI ready",
        )
        val routingGuard = object : Iec61937RoutingGuard {
            override fun evaluateRoute(): Iec61937RouteDecision = hdmiDecision
            override fun registerListener(onRouteChanged: () -> Unit): () -> Unit {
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

        return Iec61937AudioOutputProvider(
            onRuntimeStateChanged = { states += it },
            context = android.app.Application(),
            delegate = delegate,
            routingGuard = routingGuard,
            nativeAvailableProvider = { true },
            minBufferSizeQuery = { _, _ -> 4096 },
            packetizerFactory = { FakePacketizer(ArrayDeque(listOf(ByteArray(6144)))) },
            trackSinkFactory = { _, _, _ -> FakeTrackSink().also { sinks += it } },
        )
    }

    @Test fun vendorDolbyMimeAliasesShouldKeepProfile() {
        val aliases = listOf("OMX.MS.HEVCDV.Decoder" to "video/hevcdv","OMX.RTK.video.decoder" to "video/dv_hevc")
        val wronglyStripped = aliases.filter { (name,alias) ->
            val codec = androidx.media3.exoplayer.mediacodec.MediaCodecInfo.newInstance(
                name,MimeTypes.VIDEO_DOLBY_VISION,alias,null,true,false,true,false,false)
            val strip = shouldStripDolbyVisionMimeForCodec(MimeTypes.VIDEO_DOLBY_VISION,codec.codecMimeType)
            val action = resolveDvInputBufferRewriteAction(true,true,codec.mimeType,ActiveDvOutputPath.CONVERTED_P81)
            strip && action == BitstreamRewriteAction.CONVERT_P7_TO_P81
        }
        assertTrue(wronglyStripped.toString(),wronglyStripped.isEmpty())
    }
}
