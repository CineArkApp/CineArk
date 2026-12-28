package app.cineark.tv.feature.player

import android.app.Application
import android.media.AudioDeviceInfo
import android.media.AudioTrack
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioOutput
import androidx.media3.exoplayer.audio.AudioOutputProvider
import app.cineark.tv.core.settings.AudioOutputMode
import app.cineark.tv.feature.player.audio.ActiveAudioOutputPath
import app.cineark.tv.feature.player.audio.AudioOutputRuntimeState
import app.cineark.tv.feature.player.audio.AudioRouteDeviceInfo
import app.cineark.tv.feature.player.audio.Iec61937AudioOutputProvider
import app.cineark.tv.feature.player.audio.Iec61937FormatResolver
import app.cineark.tv.feature.player.audio.Iec61937Packetizer
import app.cineark.tv.feature.player.audio.Iec61937PositionTracker
import app.cineark.tv.feature.player.audio.Iec61937RouteDecision
import app.cineark.tv.feature.player.audio.Iec61937RoutePolicy
import app.cineark.tv.feature.player.audio.Iec61937RoutingGuard
import app.cineark.tv.feature.player.audio.Iec61937TrackSink
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.LibraryItemParser
import app.cineark.tv.feature.server.MediaVersion
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.util.concurrent.CopyOnWriteArraySet

@OptIn(UnstableApi::class)
class PlaybackRecheckRegressionTest {

    private class FakeTrackSink : Iec61937TrackSink {
        override var audioSessionId: Int = 7
        override var playState: Int = AudioTrack.PLAYSTATE_PLAYING
        override var playbackHeadPosition: Int = 0
        var maxBytesPerWrite: Int = Int.MAX_VALUE
        var released = false
        val writtenBytes = mutableListOf<Byte>()
        var routingTypeListener: ((Int) -> Unit)? = null
        var routingDeviceListener: ((AudioRouteDeviceInfo) -> Unit)? = null

        override fun play() { playState = AudioTrack.PLAYSTATE_PLAYING }
        override fun pause() { playState = AudioTrack.PLAYSTATE_PAUSED }
        override fun flush() = Unit
        override fun stop() { playState = AudioTrack.PLAYSTATE_STOPPED; playbackHeadPosition = 0 }
        override fun releaseAsync(onReleased: () -> Unit) {
            released = true
            onReleased()
        }
        override fun writeNonBlocking(buffer: ByteBuffer, sizeBytes: Int): Int {
            val count = minOf(sizeBytes, buffer.remaining(), maxBytesPerWrite)
            val tmp = ByteArray(count)
            buffer.get(tmp)
            tmp.forEach { writtenBytes.add(it) }
            return count
        }
        override fun setVolume(volume: Float) = Unit
        override fun getTimestamp(outFramePosition: LongArray, outNanoTime: LongArray): Boolean = false
        override fun attachAuxEffect(effectId: Int) = Unit
        override fun setAuxEffectSendLevel(level: Float) = Unit
        override fun setPreferredDevice(deviceInfo: AudioDeviceInfo?) = Unit
        override fun setRoutingChangeListener(listener: ((routedDeviceType: Int) -> Unit)?) {
            routingTypeListener = listener
        }
        override fun setRoutingDeviceChangeListener(listener: ((routedDevice: AudioRouteDeviceInfo) -> Unit)?) {
            routingDeviceListener = listener
            routingTypeListener = listener?.let { dl -> { t -> dl(AudioRouteDeviceInfo(type = t)) } }
        }
    }

    private class FakePacketizer(
        var outputs: ArrayDeque<ByteArray?> = ArrayDeque(),
    ) : Iec61937Packetizer {
        override fun writePacket(input: ByteArray, offset: Int, length: Int): ByteArray? =
            if (outputs.isNotEmpty()) outputs.removeFirst() else ByteArray(0)
        override fun reset(): Boolean = true
        override fun close() = Unit
    }

    private class FakeDelegateOutput : AudioOutput {
        private val listeners = CopyOnWriteArraySet<AudioOutput.Listener>()
        override fun play() = Unit
        override fun pause() = Unit
        override fun write(buffer: ByteBuffer, encodedAccessUnitCount: Int, presentationTimeUs: Long): Boolean {
            buffer.position(buffer.limit())
            return true
        }
        override fun flush() = Unit
        override fun stop() = Unit
        override fun release() { listeners.forEach { it.onReleased() } }
        override fun setVolume(volume: Float) = Unit
        override fun isOffloadedPlayback(): Boolean = false
        override fun getAudioSessionId(): Int = 99
        override fun getSampleRate(): Int = 48_000
        override fun getBufferSizeInFrames(): Long = 4096L
        override fun getPositionUs(): Long = 0L
        override fun getPlaybackParameters() = androidx.media3.common.PlaybackParameters.DEFAULT
        override fun isStalled(): Boolean = false
        override fun addListener(listener: AudioOutput.Listener) { listeners.add(listener) }
        override fun removeListener(listener: AudioOutput.Listener) { listeners.remove(listener) }
        override fun setPlaybackParameters(playbackParameters: androidx.media3.common.PlaybackParameters) = Unit
        override fun setOffloadDelayPadding(delayInFrames: Int, paddingInFrames: Int) = Unit
        override fun setOffloadEndOfStream() = Unit
        override fun attachAuxEffect(effectId: Int) = Unit
        override fun setAuxEffectSendLevel(level: Float) = Unit
        override fun setPreferredDevice(audioDeviceInfo: AudioDeviceInfo?) = Unit
    }

    // ------------------------------------------------------------------
    // 4. IEC multi-device same-type routing, unknown vs explicit, stale token
    // ------------------------------------------------------------------

    @Test
    fun multipleSameTypeHdmiDevicesAreIsolatedByIdAndCapabilities() {
        val dtsHdSpec = Iec61937FormatResolver.resolveIec61937Spec(MimeTypes.AUDIO_DTS_HD, 48_000, 8)!!
        val ddPlusSpec = Iec61937FormatResolver.resolveIec61937Spec(MimeTypes.AUDIO_E_AC3, 48_000, 6)!!
        val ac3Spec = Iec61937FormatResolver.resolveIec61937Spec(MimeTypes.AUDIO_AC3, 48_000, 6)!!

        val tvHdmi = AudioRouteDeviceInfo(
            type = Iec61937RoutePolicy.TYPE_HDMI,
            encodings = setOf(Iec61937FormatResolver.ENCODING_IEC61937),
            channelCounts = setOf(2),
            sampleRates = setOf(48_000),
            productName = "TV",
            id = 101,
        )
        val avrHdmi = AudioRouteDeviceInfo(
            type = Iec61937RoutePolicy.TYPE_HDMI,
            encodings = setOf(Iec61937FormatResolver.ENCODING_IEC61937),
            channelCounts = setOf(8),
            sampleRates = setOf(48_000, 192_000),
            productName = "AVR",
            id = 202,
        )
        val decision = Iec61937RoutePolicy.evaluateIec61937Route(emptyList(), listOf(tvHdmi, avrHdmi))

        assertFalse(Iec61937RoutePolicy.isSpecAllowedOnRoutedDevice(dtsHdSpec, tvHdmi, decision))
        assertFalse(Iec61937RoutePolicy.isSpecAllowedOnRoutedDevice(ddPlusSpec, tvHdmi, decision))
        assertTrue(Iec61937RoutePolicy.isSpecAllowedOnRoutedDevice(ac3Spec, tvHdmi, decision))
        assertTrue(Iec61937RoutePolicy.isSpecAllowedOnRoutedDevice(dtsHdSpec, avrHdmi, decision))

        // Device matched by ID even when callback carries empty capability sets.
        assertFalse(
            Iec61937RoutePolicy.isSpecAllowedOnRoutedDevice(
                dtsHdSpec,
                AudioRouteDeviceInfo(type = Iec61937RoutePolicy.TYPE_HDMI, id = 101),
                decision,
            ),
        )
        assertTrue(
            Iec61937RoutePolicy.isSpecAllowedOnRoutedDevice(
                dtsHdSpec,
                AudioRouteDeviceInfo(type = Iec61937RoutePolicy.TYPE_HDMI, id = 202),
                decision,
            ),
        )

        // Unknown optical capabilities block HBR but allow ordinary AC-3.
        val unknownOptical = AudioRouteDeviceInfo(type = Iec61937RoutePolicy.TYPE_LINE_DIGITAL)
        val opticalOnlyDecision = Iec61937RoutePolicy.evaluateIec61937Route(listOf(unknownOptical), listOf(unknownOptical))
        assertFalse(Iec61937RoutePolicy.isSpecAllowedOnRoutedDevice(dtsHdSpec, unknownOptical, opticalOnlyDecision))
        assertTrue(Iec61937RoutePolicy.isSpecAllowedOnRoutedDevice(ac3Spec, unknownOptical, opticalOnlyDecision))
    }

    @Test
    fun supersededActiveIecOutputCannotBlockNewOutputOrPendingPlan() {
        val sinks = mutableListOf<FakeTrackSink>()
        val hdmiDecision = Iec61937RouteDecision(
            allowed = true,
            allowHbr8Ch = false,
            advertisedEncodings = setOf(Iec61937FormatResolver.ENCODING_IEC61937),
            reason = "HDMI ready",
        )
        val provider = Iec61937AudioOutputProvider(
            context = Application(),
            delegate = object : AudioOutputProvider {
                override fun getFormatSupport(fc: AudioOutputProvider.FormatConfig) =
                    AudioOutputProvider.FormatSupport.Builder()
                        .setFormatSupportLevel(AudioOutputProvider.FORMAT_UNSUPPORTED)
                        .build()
                override fun getOutputConfig(fc: AudioOutputProvider.FormatConfig) = error("unused")
                override fun getAudioOutput(oc: AudioOutputProvider.OutputConfig) = error("unused")
                override fun addListener(l: AudioOutputProvider.Listener) = Unit
                override fun removeListener(l: AudioOutputProvider.Listener) = Unit
                override fun setClock(clock: Clock) = Unit
                override fun release() = Unit
            },
            routingGuard = object : Iec61937RoutingGuard {
                override fun evaluateRoute(): Iec61937RouteDecision = hdmiDecision
                override fun registerListener(onRouteChanged: () -> Unit): () -> Unit = {}
            },
            nativeAvailableProvider = { true },
            minBufferSizeQuery = { _, _ -> 4096 },
            packetizerFactory = { FakePacketizer(ArrayDeque(listOf(ByteArray(6144)))) },
            trackSinkFactory = { _, _, _ -> FakeTrackSink().also { sinks += it } },
        )
        val ac3Cfg = AudioOutputProvider.FormatConfig.Builder(
            Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AC3).setSampleRate(48_000).setChannelCount(6).build(),
        ).build()
        val oldOut = provider.getAudioOutput(provider.getOutputConfig(ac3Cfg))
        val oldCallback = sinks.first().routingDeviceListener!!
        // Do NOT release oldOut yet: simulate superseded still-live track sending a late unsafe event.
        val newOut = provider.getAudioOutput(provider.getOutputConfig(ac3Cfg))
        oldCallback(AudioRouteDeviceInfo(type = Iec61937RoutePolicy.TYPE_BUILTIN_SPEAKER))
        assertEquals(AudioOutputProvider.FORMAT_SUPPORTED_DIRECTLY, provider.getFormatSupport(ac3Cfg).supportLevel)
        // New output remains writable and plan remains intact.
        newOut.play()
        assertTrue(newOut.write(ByteBuffer.wrap(byteArrayOf(1)), 1, 0L))
        oldOut.release()
        newOut.release()
        provider.release()
    }

    // ------------------------------------------------------------------
    // 5. Position tracker short/long pause, isPlaying toggle, seek, wrap, EOS
    // ------------------------------------------------------------------

    @Test
    fun positionTrackerRejectsStaleTimestampsAcrossShortPausePlayingToggleAndSeek() {
        var now = 1_000_000_000L
        val tracker = Iec61937PositionTracker(48_000, 4) { now }
        tracker.onBytesWritten(19_200 * 4) // 400ms written

        val beforePauseNs = now
        val staleSample: (LongArray, LongArray) -> Boolean = { f, t -> f[0] = 4_800; t[0] = beforePauseNs; true }
        assertEquals(100_000L, tracker.getPositionUs(4_800, true, staleSample))

        // Short pause via isPlaying=false -> isPlaying=true without explicit onPause/onPlay.
        assertEquals(100_000L, tracker.getPositionUs(4_800, false))
        now += 400_000_000L
        assertEquals(100_000L, tracker.getPositionUs(4_800, true, staleSample))

        // Fresh timestamp after resume (past 200ms poll interval) IS accepted and extrapolates normally.
        now += 250_000_000L
        val resumedNs = now
        val freshSample: (LongArray, LongArray) -> Boolean = { f, t -> f[0] = 4_800; t[0] = resumedNs; true }
        assertEquals(100_000L, tracker.getPositionUs(4_800, true, freshSample))
        now += 100_000_000L
        assertEquals(200_000L, tracker.getPositionUs(4_800, true, freshSample))

        // Seek (reset) also rejects timestamp older than seek origin.
        tracker.reset()
        tracker.onBytesWritten(19_200 * 4)
        val preSeekNs = now - 50_000_000L
        assertEquals(50_000L, tracker.getPositionUs(2_400, true) { f, t -> f[0] = 9_600; t[0] = preSeekNs; true })

        // End of stream drains smoothly to written carrier duration.
        tracker.handleEndOfStream(playbackHeadPosition = 2_400, isPlaying = true, eosMinPositionUs = 400_000L)
        now += 500_000_000L
        assertEquals(400_000L, tracker.getPositionUs(2_400, false))
        assertFalse(tracker.hasPendingData(2_400))
    }

    // ------------------------------------------------------------------
    // 6. Cross-episode audio output state preservation and token ordering
    // ------------------------------------------------------------------

    @Test
    fun crossEpisodeAudioOutputModePreservesIecPassthroughAndPcmAcrossCallbackOrders() {
        // Case A: IEC -> IEC reused AC-3 output with preloaded init before transition.
        val reused = PlayerOutputModeController()
        reused.audioOutputMode = AudioOutputMode.IEC61937
        val (_, genA) = reused.stageAudioRuntimeForBuild(false)
        reused.stageDvRuntimeForBuild(false)
        val nextA = reused.allocateDvMediaItemGeneration()
        reused.applyAudioRuntimeIfCurrent(
            genA,
            AudioOutputRuntimeState(AudioOutputMode.IEC61937, ActiveAudioOutputPath.IEC61937_ACTIVE, "48kHz 2ch"),
            outputToken = 1L,
            sourceEncoding = C.ENCODING_AC3,
        )
        reused.onAudioTrackInitialized(genA, nextA, C.ENCODING_AC3)
        reused.resetDvForNextEpisode(null, nextA)
        assertEquals(ActiveAudioOutputPath.IEC61937_ACTIVE, reused.audioRuntimeState.activePath)
        assertEquals("48kHz 2ch", reused.audioRuntimeState.carrierLabel)

        // Case B: IEC AC-3 -> IEC DTS-HD new output (token=2 arrives after transition).
        val newIec = PlayerOutputModeController()
        newIec.audioOutputMode = AudioOutputMode.IEC61937
        val (_, genB) = newIec.stageAudioRuntimeForBuild(false)
        newIec.stageDvRuntimeForBuild(false)
        val nextB = newIec.allocateDvMediaItemGeneration()
        newIec.applyAudioRuntimeIfCurrent(
            genB,
            AudioOutputRuntimeState(AudioOutputMode.IEC61937, ActiveAudioOutputPath.IEC61937_ACTIVE, "48kHz 2ch"),
            outputToken = 1L,
            sourceEncoding = C.ENCODING_AC3,
        )
        newIec.onAudioTrackInitialized(genB, nextB, C.ENCODING_DTS_HD)
        newIec.resetDvForNextEpisode(null, nextB)
        // New output token=2 updates to DTS-HD HBR IEC; late token=1 event is ignored.
        assertTrue(
            newIec.applyAudioRuntimeIfCurrent(
                genB,
                AudioOutputRuntimeState(AudioOutputMode.IEC61937, ActiveAudioOutputPath.IEC61937_ACTIVE, "HBR 192kHz 8ch"),
                outputToken = 2L,
                sourceEncoding = C.ENCODING_DTS_HD,
            ),
        )
        assertFalse(
            newIec.applyAudioRuntimeIfCurrent(
                genB,
                AudioOutputRuntimeState(AudioOutputMode.IEC61937, ActiveAudioOutputPath.SYSTEM_PASSTHROUGH, fallbackReason = "stale"),
                outputToken = 1L,
                sourceEncoding = C.ENCODING_AC3,
            ),
        )
        assertEquals(ActiveAudioOutputPath.IEC61937_ACTIVE, newIec.audioRuntimeState.activePath)
        assertEquals("HBR 192kHz 8ch", newIec.audioRuntimeState.carrierLabel)

        // Case C: IEC -> SYSTEM_PASSTHROUGH preserves fallback reason.
        val sysPt = PlayerOutputModeController()
        sysPt.audioOutputMode = AudioOutputMode.IEC61937
        val (_, genC) = sysPt.stageAudioRuntimeForBuild(false)
        sysPt.stageDvRuntimeForBuild(false)
        val nextC = sysPt.allocateDvMediaItemGeneration()
        sysPt.applyAudioRuntimeIfCurrent(
            genC,
            AudioOutputRuntimeState(AudioOutputMode.IEC61937, ActiveAudioOutputPath.SYSTEM_PASSTHROUGH, fallbackReason = "IEC 初始化失败"),
            outputToken = 2L,
            sourceEncoding = C.ENCODING_AC3,
        )
        sysPt.onAudioTrackInitialized(genC, nextC, C.ENCODING_AC3)
        sysPt.resetDvForNextEpisode(null, nextC)
        assertEquals(ActiveAudioOutputPath.SYSTEM_PASSTHROUGH, sysPt.audioRuntimeState.activePath)
        assertEquals("IEC 初始化失败", sysPt.audioRuntimeState.fallbackReason)

        // Case D: IEC -> AAC SYSTEM_PCM and FFmpeg PCM.
        val pcmCtrl = PlayerOutputModeController()
        pcmCtrl.audioOutputMode = AudioOutputMode.IEC61937
        val (_, genD) = pcmCtrl.stageAudioRuntimeForBuild(false)
        pcmCtrl.stageDvRuntimeForBuild(false)
        val nextD1 = pcmCtrl.allocateDvMediaItemGeneration()
        pcmCtrl.applyAudioRuntimeIfCurrent(
            genD,
            AudioOutputRuntimeState(AudioOutputMode.IEC61937, ActiveAudioOutputPath.IEC61937_ACTIVE, "48kHz 2ch"),
            outputToken = 1L,
            sourceEncoding = C.ENCODING_AC3,
        )
        pcmCtrl.onAudioDecoderInitialized(genD, nextD1, "c2.android.aac.decoder")
        pcmCtrl.onAudioTrackInitialized(genD, nextD1, C.ENCODING_PCM_16BIT)
        pcmCtrl.resetDvForNextEpisode(null, nextD1)
        assertEquals(ActiveAudioOutputPath.SYSTEM_PCM, pcmCtrl.audioRuntimeState.activePath)

        val nextD2 = pcmCtrl.allocateDvMediaItemGeneration()
        pcmCtrl.onAudioDecoderInitialized(genD, nextD2, "OMX.ffmpeg.audio.decoder")
        pcmCtrl.onAudioTrackInitialized(genD, nextD2, C.ENCODING_PCM_16BIT)
        pcmCtrl.resetDvForNextEpisode(null, nextD2)
        assertEquals(ActiveAudioOutputPath.FFMPEG_PCM, pcmCtrl.audioRuntimeState.activePath)
    }

    @Test
    fun round2AuditFixesVerifyMetadataIsolationAudioReasonResetHbrEncodingAndTrackCapture() {
        // 1) Multi-version items never leak Version 0's dvProfile into other versions.
        val multiVerItem = LibraryItem(
            id = "mv1",
            name = "Multi",
            type = ItemType.MOVIE,
            dvProfile = "7.6",
            mediaVersions = listOf(
                MediaVersion("v0", "4K DV P7.6", dvProfile = "7.6"),
                MediaVersion("v1", "4K DV P8.1", dvProfile = "8.1"),
                MediaVersion("v2", "4K HDR10", videoRange = "HDR10"),
            ),
        )
        assertEquals("7.6", resolveEffectiveSourceDvProfile(multiVerItem, multiVerItem.mediaVersions[0]))
        assertEquals("8.1", resolveEffectiveSourceDvProfile(multiVerItem, multiVerItem.mediaVersions[1]))
        assertNull(resolveEffectiveSourceDvProfile(multiVerItem, multiVerItem.mediaVersions[2]))

        // 2) Cross-episode SYSTEM_PASSTHROUGH clears stale fallbackReason on encoding change while PCM retains its own reason.
        val ptCtrl = PlayerOutputModeController()
        ptCtrl.audioOutputMode = AudioOutputMode.IEC61937
        val (_, ptGen) = ptCtrl.stageAudioRuntimeForBuild(false)
        ptCtrl.stageDvRuntimeForBuild(false)
        val nextEp = ptCtrl.allocateDvMediaItemGeneration()
        ptCtrl.applyAudioRuntimeIfCurrent(
            ptGen,
            AudioOutputRuntimeState(AudioOutputMode.IEC61937, ActiveAudioOutputPath.SYSTEM_PASSTHROUGH, fallbackReason = "IEC 避让：输出不支持 8ch HBR"),
            outputToken = 1L,
            sourceEncoding = C.ENCODING_DTS_HD,
        )
        ptCtrl.onAudioTrackInitialized(ptGen, nextEp, C.ENCODING_AC3)
        ptCtrl.resetDvForNextEpisode(null, nextEp)
        assertEquals(ActiveAudioOutputPath.SYSTEM_PASSTHROUGH, ptCtrl.audioRuntimeState.activePath)
        assertNull(ptCtrl.audioRuntimeState.fallbackReason)

        val pcmCtrl = PlayerOutputModeController()
        pcmCtrl.audioOutputMode = AudioOutputMode.IEC61937
        val (_, pcmGen) = pcmCtrl.stageAudioRuntimeForBuild(false)
        pcmCtrl.stageDvRuntimeForBuild(false)
        pcmCtrl.applyAudioRuntimeIfCurrent(
            pcmGen,
            AudioOutputRuntimeState(AudioOutputMode.IEC61937, ActiveAudioOutputPath.SYSTEM_PCM, fallbackReason = "IEC 初始化失败"),
            outputToken = 1L,
            sourceEncoding = C.ENCODING_PCM_16BIT,
        )
        assertTrue(pcmCtrl.onAudioDecoderInitialized(pcmGen, pcmCtrl.currentDvMediaItemGeneration(), "OMX.ffmpeg.audio.decoder"))
        assertEquals(ActiveAudioOutputPath.FFMPEG_PCM, pcmCtrl.audioRuntimeState.activePath)
        assertEquals("IEC 初始化失败", pcmCtrl.audioRuntimeState.fallbackReason)

        // Same-episode non-PCM encoding change also clears stale fallbackReason.
        val activePtCtrl = PlayerOutputModeController()
        activePtCtrl.audioOutputMode = AudioOutputMode.IEC61937
        val (_, activePtGen) = activePtCtrl.stageAudioRuntimeForBuild(false)
        activePtCtrl.stageDvRuntimeForBuild(false)
        activePtCtrl.applyAudioRuntimeIfCurrent(
            activePtGen,
            AudioOutputRuntimeState(AudioOutputMode.IEC61937, ActiveAudioOutputPath.SYSTEM_PASSTHROUGH, fallbackReason = "IEC 避让：输出不支持 8ch HBR"),
            outputToken = 1L,
            sourceEncoding = C.ENCODING_DTS_HD,
        )
        assertTrue(activePtCtrl.onAudioTrackInitialized(activePtGen, activePtCtrl.currentDvMediaItemGeneration(), C.ENCODING_AC3))
        assertNull(activePtCtrl.audioRuntimeState.fallbackReason)

        // 3) PCM-only 8ch/192k HDMI + 2ch/48k optical must keep allowHbr8Ch=false and report HBR reason accurately.
        val pcmOnlyHdmi = AudioRouteDeviceInfo(
            type = Iec61937RoutePolicy.TYPE_HDMI,
            encodings = setOf(C.ENCODING_PCM_16BIT),
            channelCounts = setOf(2, 8),
            sampleRates = setOf(48_000, 192_000),
            id = 1,
        )
        val optical = AudioRouteDeviceInfo(
            type = Iec61937RoutePolicy.TYPE_LINE_DIGITAL,
            encodings = setOf(Iec61937FormatResolver.ENCODING_IEC61937),
            channelCounts = setOf(2),
            sampleRates = setOf(48_000),
            id = 2,
        )
        val dtsHdSpec = Iec61937FormatResolver.resolveIec61937Spec(MimeTypes.AUDIO_DTS_HD, 48_000, 8)!!
        val mixedDecision = Iec61937RoutePolicy.evaluateIec61937Route(emptyList(), listOf(pcmOnlyHdmi, optical))
        assertFalse(mixedDecision.allowHbr8Ch)
        assertFalse(Iec61937RoutePolicy.isSpecAllowedOnRoute(dtsHdSpec, mixedDecision))
        assertEquals("IEC 避让：输出不支持 8ch HBR", Iec61937RoutePolicy.fallbackReasonForSpec(dtsHdSpec, mixedDecision))

        // 4) VideoDoViTitle text fallback parses DV profile while stray DvBlSignalCompatibilityId=0 without profile stays null.
        val parser = LibraryItemParser("https://example.invalid", null, true)
        val textP76 = """{"Id":"t1","Name":"fx","Type":"Movie","MediaSources":[
          {"Id":"v1","Name":"test","MediaStreams":[
            {"Type":"Video","Codec":"hevc","VideoDoViTitle":"Profile 7.6"}
          ]}
        ]}"""
        val parsedTextP76 = parser.mapItem(Json.parseToJsonElement(textP76).jsonObject)
        assertEquals("7.6", parsedTextP76.dvProfile)
        assertEquals("7.6", parsedTextP76.mediaVersions.single().dvProfile)

        val strayCompat = """{"Id":"t2","Name":"plain","Type":"Movie","MediaSources":[
          {"Id":"v1","Name":"movie.mkv","MediaStreams":[
            {"Type":"Video","Codec":"hevc","DvBlSignalCompatibilityId":0}
          ]}
        ]}"""
        val parsedStray = parser.mapItem(Json.parseToJsonElement(strayCompat).jsonObject)
        assertNull(parsedStray.dvProfile)

        // 5) PlayerTrackManager keeps unconsumed pendingPreferredAudio before first frame and captures selected track once consumed.
        val trackManager = PlayerTrackManager(playerProvider = { null }, playbackReadySeenProvider = { false }, onTracksChanged = {})
        trackManager.setPreferredAudio(PreferredAudioSpec(audioOrderIndex = 1, language = "jpn", channels = 6, codec = "AC3"))
        trackManager.captureSelectionForDecoderRebuild(playbackReadySeen = false)
        assertTrue(trackManager.hasPendingPolicies())

        trackManager.clearPendingPolicies()
        assertFalse(trackManager.hasPendingPolicies())
        trackManager.captureSelectionForDecoderRebuild(playbackReadySeen = false)
        assertFalse(trackManager.hasPendingPolicies())
    }

    @Test
    fun unenumeratedDigitalDeviceTypeBlocksBlindHbrButAllowsStandardBitrate() {
        val dtsHdSpec = Iec61937FormatResolver.resolveIec61937Spec(MimeTypes.AUDIO_DTS_HD, 48_000, 8)!!
        val ac3Spec = Iec61937FormatResolver.resolveIec61937Spec(MimeTypes.AUDIO_AC3, 48_000, 6)!!

        val optical = AudioRouteDeviceInfo(
            type = Iec61937RoutePolicy.TYPE_LINE_DIGITAL,
            encodings = setOf(Iec61937FormatResolver.ENCODING_IEC61937),
            channelCounts = setOf(2),
            sampleRates = setOf(48_000),
            productName = "Optical",
            id = 11,
        )
        val opticalOnlyDecision = Iec61937RoutePolicy.evaluateIec61937Route(listOf(optical), listOf(optical))
        assertFalse(Iec61937RoutePolicy.isSpecAllowedOnRoutedDevice(dtsHdSpec, Iec61937RoutePolicy.TYPE_HDMI, opticalOnlyDecision))
        assertFalse(Iec61937RoutePolicy.isSpecAllowedOnRoutedDevice(dtsHdSpec, Iec61937RoutePolicy.TYPE_HDMI_EARC, opticalOnlyDecision))
        assertTrue(Iec61937RoutePolicy.isSpecAllowedOnRoutedDevice(ac3Spec, Iec61937RoutePolicy.TYPE_HDMI, opticalOnlyDecision))

        val tv2chHdmi = AudioRouteDeviceInfo(
            type = Iec61937RoutePolicy.TYPE_HDMI,
            encodings = setOf(Iec61937FormatResolver.ENCODING_IEC61937),
            channelCounts = setOf(2),
            sampleRates = setOf(48_000),
            productName = "TV HDMI",
            id = 12,
        )
        val tv2chHdmiDecision = Iec61937RoutePolicy.evaluateIec61937Route(listOf(tv2chHdmi), listOf(tv2chHdmi))
        assertFalse(Iec61937RoutePolicy.isSpecAllowedOnRoutedDevice(dtsHdSpec, Iec61937RoutePolicy.TYPE_HDMI_EARC, tv2chHdmiDecision))
        assertTrue(Iec61937RoutePolicy.isSpecAllowedOnRoutedDevice(ac3Spec, Iec61937RoutePolicy.TYPE_HDMI_EARC, tv2chHdmiDecision))
    }

    @Test
    fun switchingFromPcmToPassthroughClearsStaleAudioDecoderNameBeforeFallback() {
        val ctrl = PlayerOutputModeController()
        ctrl.audioOutputMode = AudioOutputMode.IEC61937
        val (_, audioGen) = ctrl.stageAudioRuntimeForBuild(false)
        ctrl.stageDvRuntimeForBuild(false)
        val epGen = ctrl.currentDvMediaItemGeneration()

        // Initial AAC PCM track records c2.android.aac.decoder.
        ctrl.onAudioDecoderInitialized(audioGen, epGen, "c2.android.aac.decoder")
        ctrl.applyAudioRuntimeIfCurrent(
            audioGen,
            AudioOutputRuntimeState(AudioOutputMode.IEC61937, ActiveAudioOutputPath.SYSTEM_PCM),
            outputToken = 1L,
            sourceEncoding = C.ENCODING_PCM_16BIT,
        )
        assertEquals(ActiveAudioOutputPath.SYSTEM_PCM, ctrl.audioRuntimeState.activePath)

        // Same-episode switch to IEC passthrough must clear the stale AAC decoder name.
        ctrl.applyAudioRuntimeIfCurrent(
            audioGen,
            AudioOutputRuntimeState(AudioOutputMode.IEC61937, ActiveAudioOutputPath.IEC61937_ACTIVE, carrierLabel = "192kHz 8ch"),
            outputToken = 2L,
            sourceEncoding = C.ENCODING_DTS_HD,
        )
        // IEC fallback reports FFMPEG_PCM before onAudioDecoderInitialized("ffmpeg...") arrives.
        ctrl.applyAudioRuntimeIfCurrent(
            audioGen,
            AudioOutputRuntimeState(AudioOutputMode.IEC61937, ActiveAudioOutputPath.FFMPEG_PCM, fallbackReason = "IEC 初始化失败，已自动降级"),
            outputToken = 3L,
            sourceEncoding = C.ENCODING_PCM_16BIT,
        )
        assertEquals(ActiveAudioOutputPath.FFMPEG_PCM, ctrl.audioRuntimeState.activePath)
        assertEquals("IEC 初始化失败，已自动降级", ctrl.audioRuntimeState.fallbackReason)

        // Also verify onAudioTrackInitialized transitioning to non-PCM clears a stale PCM decoder name.
        ctrl.onAudioDecoderInitialized(audioGen, epGen, "c2.android.aac.decoder")
        ctrl.onAudioTrackInitialized(audioGen, epGen, C.ENCODING_AC3)
        ctrl.applyAudioRuntimeIfCurrent(
            audioGen,
            AudioOutputRuntimeState(AudioOutputMode.IEC61937, ActiveAudioOutputPath.FFMPEG_PCM, fallbackReason = "IEC 初始化失败，已自动降级"),
            outputToken = 4L,
            sourceEncoding = C.ENCODING_PCM_16BIT,
        )
        assertEquals(ActiveAudioOutputPath.FFMPEG_PCM, ctrl.audioRuntimeState.activePath)
        assertEquals("IEC 初始化失败，已自动降级", ctrl.audioRuntimeState.fallbackReason)
    }

    @Test
    fun routingCallbackAndDeviceCallbackConvergeInBothArrivalOrders() {
        val dtsHdSpec = Iec61937FormatResolver.resolveIec61937Spec(MimeTypes.AUDIO_DTS_HD, 48_000, 8)!!
        val healthyHdmi = Iec61937RoutePolicy.evaluateIec61937Route(
            activeDevices = listOf(
                AudioRouteDeviceInfo(
                    type = Iec61937RoutePolicy.TYPE_HDMI_EARC,
                    encodings = setOf(Iec61937FormatResolver.ENCODING_IEC61937),
                    channelCounts = setOf(8),
                    sampleRates = setOf(48_000, 192_000),
                    id = 1,
                ),
            ),
            allOutputDevices = emptyList(),
        )
        val btRoute = Iec61937RoutePolicy.evaluateIec61937Route(
            activeDevices = listOf(AudioRouteDeviceInfo(type = Iec61937RoutePolicy.TYPE_BLUETOOTH_A2DP, id = 2)),
            allOutputDevices = emptyList(),
            hasActiveBluetoothOrHeadsetFlag = true,
        )
        val expectedReason = Iec61937RoutePolicy.fallbackReasonForSpec(dtsHdSpec, btRoute)

        fun runOrder(deviceCallbackFirst: Boolean) {
            var currentRoute = healthyHdmi
            var routeListener: (() -> Unit)? = null
            val sinks = mutableListOf<FakeTrackSink>()
            val reportedStates = mutableListOf<AudioOutputRuntimeState>()
            val pcmOutput = object : AudioOutput {
                private val listeners = java.util.concurrent.CopyOnWriteArraySet<AudioOutput.Listener>()
                override fun play() = Unit
                override fun pause() = Unit
                override fun write(buffer: ByteBuffer, encodedAccessUnitCount: Int, presentationTimeUs: Long) = true
                override fun flush() = Unit
                override fun stop() = Unit
                override fun release() { listeners.forEach { it.onReleased() } }
                override fun setVolume(volume: Float) = Unit
                override fun isOffloadedPlayback() = false
                override fun getAudioSessionId() = 19
                override fun getSampleRate() = 48_000
                override fun getBufferSizeInFrames() = 4096L
                override fun getPositionUs() = 0L
                override fun isStalled() = false
                override fun getPlaybackParameters() = androidx.media3.common.PlaybackParameters.DEFAULT
                override fun setPlaybackParameters(playbackParameters: androidx.media3.common.PlaybackParameters) = Unit
                override fun setOffloadDelayPadding(delayInFrames: Int, paddingInFrames: Int) = Unit
                override fun setOffloadEndOfStream() = Unit
                override fun attachAuxEffect(effectId: Int) = Unit
                override fun setAuxEffectSendLevel(level: Float) = Unit
                override fun setPreferredDevice(audioDeviceInfo: android.media.AudioDeviceInfo?) = Unit
                override fun addListener(listener: AudioOutput.Listener) { listeners.add(listener) }
                override fun removeListener(listener: AudioOutput.Listener) { listeners.remove(listener) }
            }
            val delegate = object : AudioOutputProvider {
                override fun getFormatSupport(fc: AudioOutputProvider.FormatConfig) =
                    AudioOutputProvider.FormatSupport.Builder()
                        .setFormatSupportLevel(AudioOutputProvider.FORMAT_UNSUPPORTED)
                        .build()
                override fun getOutputConfig(fc: AudioOutputProvider.FormatConfig) =
                    AudioOutputProvider.OutputConfig.Builder()
                        .setEncoding(C.ENCODING_PCM_16BIT)
                        .setSampleRate(48_000)
                        .setChannelMask(android.media.AudioFormat.CHANNEL_OUT_STEREO)
                        .setBufferSize(4096)
                        .build()
                override fun getAudioOutput(oc: AudioOutputProvider.OutputConfig) = pcmOutput
                override fun addListener(l: AudioOutputProvider.Listener) = Unit
                override fun removeListener(l: AudioOutputProvider.Listener) = Unit
                override fun setClock(clock: Clock) = Unit
                override fun release() = Unit
            }
            val provider = Iec61937AudioOutputProvider(
                context = Application(),
                delegate = delegate,
                routingGuard = object : Iec61937RoutingGuard {
                    override fun evaluateRoute(): Iec61937RouteDecision = currentRoute
                    override fun registerListener(onRouteChanged: () -> Unit): () -> Unit {
                        routeListener = onRouteChanged
                        return {}
                    }
                },
                nativeAvailableProvider = { true },
                minBufferSizeQuery = { _, _ -> 8192 },
                packetizerFactory = { FakePacketizer(ArrayDeque(listOf(ByteArray(6144)))) },
                trackSinkFactory = { _, _, _ -> FakeTrackSink().also { sinks += it } },
                onRuntimeStateChanged = { reportedStates += it },
            )
            provider.addListener(object : AudioOutputProvider.Listener {
                override fun onFormatSupportChanged() = Unit
            })
            val dtsHdCfg = AudioOutputProvider.FormatConfig.Builder(
                Format.Builder().setSampleMimeType(MimeTypes.AUDIO_DTS_HD).setSampleRate(48_000).setChannelCount(8).build(),
            ).build()
            val pcmCfg = AudioOutputProvider.FormatConfig.Builder(
                Format.Builder().setSampleMimeType(MimeTypes.AUDIO_RAW).setPcmEncoding(C.ENCODING_PCM_16BIT).setSampleRate(48_000).setChannelCount(2).build(),
            ).build()

            val active = provider.getAudioOutput(provider.getOutputConfig(dtsHdCfg))
            val routingCb = sinks.single().routingDeviceListener!!
            currentRoute = btRoute

            if (deviceCallbackFirst) {
                routeListener!!.invoke()
                routingCb(AudioRouteDeviceInfo(type = Iec61937RoutePolicy.TYPE_BLUETOOTH_A2DP, id = 2))
            } else {
                routingCb(AudioRouteDeviceInfo(type = Iec61937RoutePolicy.TYPE_BLUETOOTH_A2DP, id = 2))
                routeListener!!.invoke()
            }

            assertTrue(provider.getFormatSupport(dtsHdCfg).supportLevel != AudioOutputProvider.FORMAT_SUPPORTED_DIRECTLY)
            provider.getAudioOutput(provider.getOutputConfig(pcmCfg))
            assertEquals(expectedReason, reportedStates.last().fallbackReason)
            active.release()
            provider.release()
        }

        runOrder(deviceCallbackFirst = false)
        runOrder(deviceCallbackFirst = true)
    }
}
