package app.cineark.tv.feature.player.audio

import app.cineark.tv.feature.player.dv.*
import app.cineark.tv.feature.player.*
import app.cineark.tv.core.settings.AudioOutputMode
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.ExoPlaybackException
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
class PlaybackFollowupTest {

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



    @Test fun actualP7FailureDispatchedBeforePlayerErrorMustStillRebuild() {
        val output = PlayerOutputModeController()
        output.dvCompatMode = DolbyVisionCompatMode.CONVERT_P81
        val gen = output.stageDvRuntimeForBuild(false)
        val item = output.currentDvMediaItemGeneration()
        val posts = mutableListOf<() -> Unit>()
        val dispatch = PlayerPipelineLifecycle.createDvRuntimeStateDispatcher(output, gen, { posts += it }, {})
        val stream=DvStreamStateTracker()
        stream.onStreamBound(DvMediaItemTag(item,"7"))
        val reason = "P7 conversion failure"
        val error = ExoPlaybackException.createForRenderer(
            DvP7ConversionFallbackException(reason),"VideoRenderer",0,
            Format.Builder().setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION).setCodecs("dvhe.07.06").build(),
            C.FORMAT_HANDLED,false,PlaybackException.ERROR_CODE_DECODING_FAILED)
        fun recover(): Boolean {
            var rebuilt = false
            PlayerPipelineLifecycle.handleDecoderFallback(
                error = error,
                currentVideoCodecLabel = "DV P7",
                usePreferFfmpeg = false,
                retriedWithFfmpegFallback = false,
                alreadyAtDvBaseLayer = output.isAlreadyAtDvBaseLayer(false),
                forceDvFallback = false,
                excludedVideoDecoders = mutableSetOf(),
                sourceDvProfileHint = "7",
                canTryDvP81Fallback = false,
                onMarkDvFallback = {},
                onMarkFfmpegFallback = {},
                onRebuild = { _, dv, _, _ -> rebuilt = dv },
            )
            return rebuilt
        }
        stream.emitIfChanged(DolbyVisionRuntimeState(output.dvCompatMode,ActiveDvOutputPath.CONVERTED_P81,"7"),dispatch)
        posts.removeAt(0)()
        assertTrue(recover())
        val failures = DvP7ConversionFailureTracker()
        assertTrue(failures.recordFailure(BitstreamRewriteOutcome.CONVERSION_FAILED))
        stream.emitIfChanged(DolbyVisionRuntimeState(output.dvCompatMode,ActiveDvOutputPath.FALLBACK_HDR10,"7",fallbackReason=reason),dispatch)
        posts.removeAt(0)()
        val rebuild = recover()
        assertTrue(rebuild)
    }

    @Test fun p5VideoDoesNotMakeAudioDecoderFailureADvError() {
        val label = formatVideoCodecLabel(MimeTypes.VIDEO_DOLBY_VISION,"dvhe.05.06")
        val error = ExoPlaybackException.createForRenderer(IllegalStateException("audio decode failed"),
            "MediaCodecAudioRenderer",1,Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AAC).build(),
            C.FORMAT_HANDLED,false,PlaybackException.ERROR_CODE_DECODING_FAILED)
        val decision = resolvePlayerDecoderRecovery(error, label, true, true, false, false, emptySet(), "5")
        assertEquals(PlayerRecoveryAction.NONE, decision.action)
        val shouldSwitch = isUnsupportedDvP5Failure(extractDecoderFailureContext(error, label, "5"))
        assertFalse(shouldSwitch)
    }

    @Test fun shortPauseMustRejectTimestampFromBeforePause() {
        var now=1_000_000_000L
        val tracker=Iec61937PositionTracker(48000,4){now}
        tracker.onBytesWritten(9600*4)
        val oldTime=now
        val sample:(LongArray,LongArray)->Boolean = {f,t -> f[0]=4800;t[0]=oldTime;true}
        val start = tracker.getPositionUs(4800,true,sample)
        tracker.onPause(4800)
        now += 400_000_000L
        tracker.onPlay()
        val resumed = tracker.getPositionUs(4800,true,sample)
        assertEquals(start,resumed)
    }

    @Test fun activeArcMustNotInheritAnotherHdmiDevicesHbr() {
        val arc=AudioRouteDeviceInfo(Iec61937RoutePolicy.TYPE_HDMI_ARC,channelCounts=setOf(2),sampleRates=setOf(48000))
        val hdmi=AudioRouteDeviceInfo(Iec61937RoutePolicy.TYPE_HDMI,channelCounts=setOf(8),sampleRates=setOf(192000))
        val alone=Iec61937RoutePolicy.evaluateIec61937Route(listOf(arc),listOf(arc,hdmi))
        assertFalse(Iec61937RoutePolicy.isSpecAllowedOnRoutedDevice(dtsHdSpec,arc.type,alone))
        val aggregate=Iec61937RoutePolicy.evaluateIec61937Route(emptyList(),listOf(arc,hdmi))
        val sink=FakeTrackSink()
        val out=Iec61937AudioOutput(sink,dtsHdSpec,131072,FakePacketizer(ArrayDeque(listOf(ByteArray(16)))),routeEvaluator={aggregate})
        out.play()
        sink.routingListener!!.invoke(arc.type)
        try { out.write(ByteBuffer.wrap(byteArrayOf(1)),1,0L) } catch (_:AudioOutput.WriteException){}
        out.release()
        assertTrue(sink.writtenBytes.isEmpty())
    }

    @Test fun iecPreloadShouldRemainIecAfterTransition() {
        val out=PlayerOutputModeController()
        out.audioOutputMode = AudioOutputMode.IEC61937
        val (_,audioGen)=out.stageAudioRuntimeForBuild(false)
        out.stageDvRuntimeForBuild(false)
        val next=out.allocateDvMediaItemGeneration()
        out.applyAudioRuntimeIfCurrent(audioGen,AudioOutputRuntimeState(AudioOutputMode.IEC61937,ActiveAudioOutputPath.IEC61937_ACTIVE,"48kHz 2ch"))
        out.onAudioTrackInitialized(audioGen,next,C.ENCODING_AC3)
        out.resetDvForNextEpisode(null,next)
        assertEquals(ActiveAudioOutputPath.IEC61937_ACTIVE,out.audioRuntimeState.activePath)
    }

    @Test fun staleRoutingEventCannotBlockNewTrackOfSameEncoding() {
        val states=mutableListOf<AudioOutputRuntimeState>()
        val sinks=mutableListOf<FakeTrackSink>()
        val provider=ac3Provider(states,sinks)
        val cfg=AudioOutputProvider.FormatConfig.Builder(Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AC3).setSampleRate(48000).setChannelCount(6).build()).build()
        val old=provider.getAudioOutput(provider.getOutputConfig(cfg))
        val late=sinks.first().routingListener!!
        old.release()
        val active=provider.getAudioOutput(provider.getOutputConfig(cfg))
        assertEquals(AudioOutputProvider.FORMAT_SUPPORTED_DIRECTLY,provider.getFormatSupport(cfg).supportLevel)
        late(Iec61937RoutePolicy.TYPE_BUILTIN_SPEAKER)
        val level=provider.getFormatSupport(cfg).supportLevel
        active.release()
        provider.release()
        assertEquals(AudioOutputProvider.FORMAT_SUPPORTED_DIRECTLY,level)
    }

    @Test fun ddPlusNeedsTheActualCarrierRate() {
        val optical=AudioRouteDeviceInfo(Iec61937RoutePolicy.TYPE_LINE_DIGITAL,
            encodings=setOf(Iec61937FormatResolver.ENCODING_IEC61937),sampleRates=setOf(48000),channelCounts=setOf(2))
        val decision=Iec61937RoutePolicy.evaluateIec61937Route(listOf(optical),listOf(optical))
        val ac3=Iec61937FormatResolver.resolveIec61937Spec(MimeTypes.AUDIO_AC3,48000,6)!!
        val ddp=Iec61937FormatResolver.resolveIec61937Spec(MimeTypes.AUDIO_E_AC3,48000,6)!!
        assertTrue(Iec61937RoutePolicy.isSpecAllowedOnRoute(ac3,decision))
        val allowed=Iec61937RoutePolicy.isSpecAllowedOnRoutedDevice(ddp,optical.type,decision)
        assertFalse(allowed)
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

}
