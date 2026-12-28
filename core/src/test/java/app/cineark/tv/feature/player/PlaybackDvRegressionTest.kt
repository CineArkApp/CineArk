package app.cineark.tv.feature.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import app.cineark.tv.core.model.DvProfileRisk
import app.cineark.tv.core.model.classifyDvProfileRisk
import app.cineark.tv.core.model.extractDvProfileFromCodecs
import app.cineark.tv.core.model.formatDynamicRangeLabel
import app.cineark.tv.core.model.normalizeDvProfile
import app.cineark.tv.core.settings.DolbyVisionCompatMode
import app.cineark.tv.feature.player.dv.ActiveDvOutputPath
import app.cineark.tv.feature.player.dv.BitstreamRewriteOutcome
import app.cineark.tv.feature.player.dv.DetectedDvElType
import app.cineark.tv.feature.player.dv.DolbyVisionBitstreamRewriter
import app.cineark.tv.feature.player.dv.DolbyVisionRpuConverter
import app.cineark.tv.feature.player.dv.DolbyVisionRuntimeState
import app.cineark.tv.feature.player.dv.DvP7ConversionFailureTracker
import app.cineark.tv.feature.player.dv.ParsedRpuFrameInfo
import app.cineark.tv.feature.player.dv.canFallbackDolbyVisionToHdr10
import app.cineark.tv.feature.server.LibraryItemParser
import app.cineark.tv.feature.server.MediaVersion
import app.cineark.tv.feature.server.PlaySource
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

@OptIn(UnstableApi::class)
class PlaybackDvRegressionTest {

    private fun nalu(type: Int, payload: ByteArray): ByteArray = ByteArrayOutputStream().apply {
        write(byteArrayOf(0x00, 0x00, 0x00, 0x01))
        write(byteArrayOf(((type and 0x3F) shl 1).toByte(), 0x01))
        write(payload)
    }.toByteArray()

    private fun flipToBuffer(bytes: ByteArray, extraHeadroom: Int = 64): ByteBuffer =
        ByteBuffer.allocateDirect(bytes.size + extraHeadroom).apply {
            put(bytes)
            flip()
        }

    // ------------------------------------------------------------------
    // 1. P7 conversion failure, both orders, thresholds, capacity, reset
    // ------------------------------------------------------------------

    @Test
    fun p7ConversionStepCoversFirstFrameMidStreamCapacityAndEpisodeReset() {
        val bl = nalu(19, byteArrayOf(0x11, 0x12))
        val el = nalu(63, byteArrayOf(0x21, 0x22))
        val rpu = nalu(62, byteArrayOf(0x31, 0x32))
        val frame = bl + el + rpu

        // First-frame conversion failure triggers immediate fallback reason & strips EL+RPU from frame.
        val failConverter = object : DolbyVisionRpuConverter {
            override val isAvailable = true
            override fun inspectUnspec62Nalu(annexBNalu: ByteArray, length: Int) =
                ParsedRpuFrameInfo(7, DetectedDvElType.FEL, false)
            override fun convertUnspec62ToP81(annexBNalu: ByteArray, length: Int): ByteArray? = null
        }
        val firstFailBuf = flipToBuffer(frame)
        val firstTracker = DvP7ConversionFailureTracker()
        val firstStep = processP7ConversionRewriteBuffer(firstFailBuf, DolbyVisionBitstreamRewriter(failConverter), firstTracker)
        assertEquals(BitstreamRewriteOutcome.CONVERSION_FAILED, firstStep.outcome)
        assertEquals("P7 转 P8.1 转换失败", firstStep.fallbackReasonToThrow)
        val stripped = ByteArray(firstFailBuf.limit()).also { firstFailBuf.position(0); firstFailBuf.get(it) }
        assertTrue("Frame must be stripped to BL only", stripped.contentEquals(bl))

        // First-frame insufficient capacity reports dedicated reason immediately.
        val growConverter = object : DolbyVisionRpuConverter {
            override val isAvailable = true
            override fun inspectUnspec62Nalu(annexBNalu: ByteArray, length: Int) =
                ParsedRpuFrameInfo(7, DetectedDvElType.MEL, false)
            override fun convertUnspec62ToP81(annexBNalu: ByteArray, length: Int): ByteArray =
                nalu(62, ByteArray(128) { 0x42 })
        }
        val tightBuf = flipToBuffer(frame, extraHeadroom = 0)
        val capStep = processP7ConversionRewriteBuffer(tightBuf, DolbyVisionBitstreamRewriter(growConverter), DvP7ConversionFailureTracker())
        assertEquals(BitstreamRewriteOutcome.INSUFFICIENT_CAPACITY, capStep.outcome)
        assertEquals("P7 转 P8.1 缓冲不足", capStep.fallbackReasonToThrow)

        // Mid-stream failures tolerate blips until consecutive limit (3), and reset clears counters for next episode.
        var shouldFail = false
        val flakyConverter = object : DolbyVisionRpuConverter {
            override val isAvailable = true
            override fun inspectUnspec62Nalu(annexBNalu: ByteArray, length: Int) =
                ParsedRpuFrameInfo(7, DetectedDvElType.MEL, false)
            override fun convertUnspec62ToP81(annexBNalu: ByteArray, length: Int): ByteArray? =
                if (shouldFail) null else nalu(62, byteArrayOf(0x51, 0x52))
        }
        val midRewriter = DolbyVisionBitstreamRewriter(flakyConverter)
        val midTracker = DvP7ConversionFailureTracker(midStreamConsecutiveLimit = 3, midStreamTotalLimit = 5)
        assertNull(processP7ConversionRewriteBuffer(flipToBuffer(frame), midRewriter, midTracker).fallbackReasonToThrow)
        shouldFail = true
        assertNull(processP7ConversionRewriteBuffer(flipToBuffer(frame), midRewriter, midTracker).fallbackReasonToThrow)
        assertNull(processP7ConversionRewriteBuffer(flipToBuffer(frame), midRewriter, midTracker).fallbackReasonToThrow)
        assertEquals(
            "P7 转 P8.1 转换失败",
            processP7ConversionRewriteBuffer(flipToBuffer(frame), midRewriter, midTracker).fallbackReasonToThrow,
        )

        // Cross-episode reset clears failure history.
        midTracker.reset()
        midRewriter.resetStreamState()
        assertFalse(midTracker.hasSucceededOnce)
        assertEquals(0, midTracker.consecutiveFailures)
        assertEquals(0, midTracker.totalFailures)
    }

    @Test
    fun p7RebuildHandlesBothCallbackOrdersPreventsLoopAndProtectsPlainHevcBaseLayer() {
        val output = PlayerOutputModeController()
        val resources = PlayerSessionResources()
        output.dvCompatMode = DolbyVisionCompatMode.CONVERT_P81
        val dvGen = output.stageDvRuntimeForBuild(forceDvFallback = false)
        val itemGen = output.currentDvMediaItemGeneration()
        val posts = mutableListOf<() -> Unit>()
        val dispatch = PlayerPipelineLifecycle.createDvRuntimeStateDispatcher(output, dvGen, { posts += it }, {})
        val reason = "P7 转 P8.1 转换失败"
        val p7Format = Format.Builder()
            .setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION)
            .setCodecs("dvhe.07.06")
            .build()
        val error = ExoPlaybackException.createForRenderer(
            DvP7ConversionFallbackException(reason),
            "VideoRenderer",
            0,
            p7Format,
            C.FORMAT_HANDLED,
            false,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
        )

        fun tryRecover(): Pair<Boolean, String?> {
            var rebuilt = false
            var capturedReason: String? = null
            PlayerPipelineLifecycle.handleDecoderFallback(
                error = error,
                currentVideoCodecLabel = "DV P7",
                usePreferFfmpeg = false,
                retriedWithFfmpegFallback = resources.retriedWithFfmpegFallback,
                alreadyAtDvBaseLayer = output.isAlreadyAtDvBaseLayer(resources.retriedWithDvFallback),
                forceDvFallback = resources.retriedWithDvFallback,
                excludedVideoDecoders = resources.excludedVideoDecoders,
                sourceDvProfileHint = "7",
                canTryDvP81Fallback = false,
                onMarkDvFallback = { r ->
                    resources.retriedWithDvFallback = true
                    resources.dvFallbackReason = r
                },
                onMarkFfmpegFallback = { resources.retriedWithFfmpegFallback = true },
                onRebuild = { _, dv, _, r ->
                    rebuilt = dv
                    capturedReason = r
                },
            )
            return rebuilt to capturedReason
        }

        // Order A: unconfirmed FALLBACK_HDR10 state arrives BEFORE error -> must still rebuild once.
        dispatch(itemGen, DolbyVisionRuntimeState(output.dvCompatMode, ActiveDvOutputPath.FALLBACK_HDR10, "7", fallbackReason = reason))
        posts.removeAt(0)()
        assertFalse(output.isAlreadyAtDvBaseLayer(resources.retriedWithDvFallback))
        val firstAttempt = tryRecover()
        assertTrue(firstAttempt.first)
        assertEquals(reason, firstAttempt.second)

        // After rebuild enables real base layer -> further failure must NOT rebuild again.
        val rebuiltGen = output.stageDvRuntimeForBuild(forceDvFallback = true, fallbackReason = reason)
        assertTrue(output.isAlreadyAtDvBaseLayer(resources.retriedWithDvFallback))
        assertEquals(reason, output.dvRuntimeState.fallbackReason)
        assertFalse(tryRecover().first)

        // Order B: error arrives before queued stale callback -> rebuild still succeeds once; stale callback rejected.
        val resourcesB = PlayerSessionResources()
        val outputB = PlayerOutputModeController()
        outputB.dvCompatMode = DolbyVisionCompatMode.CONVERT_P81
        val genB = outputB.stageDvRuntimeForBuild(false)
        val itemGenB = outputB.currentDvMediaItemGeneration()
        val postsB = mutableListOf<() -> Unit>()
        val dispatchB = PlayerPipelineLifecycle.createDvRuntimeStateDispatcher(outputB, genB, { postsB += it }, {})
        var rebuiltB = false
        PlayerPipelineLifecycle.handleDecoderFallback(
            error = error,
            currentVideoCodecLabel = "DV P7",
            usePreferFfmpeg = false,
            retriedWithFfmpegFallback = false,
            alreadyAtDvBaseLayer = outputB.isAlreadyAtDvBaseLayer(resourcesB.retriedWithDvFallback),
            forceDvFallback = false,
            excludedVideoDecoders = resourcesB.excludedVideoDecoders,
            sourceDvProfileHint = "7",
            canTryDvP81Fallback = false,
            onMarkDvFallback = { resourcesB.retriedWithDvFallback = true; resourcesB.dvFallbackReason = it },
            onMarkFfmpegFallback = {},
            onRebuild = { _, dv, _, _ -> rebuiltB = dv },
        )
        assertTrue(rebuiltB)
        dispatchB(itemGenB, DolbyVisionRuntimeState(outputB.dvCompatMode, ActiveDvOutputPath.CONVERTED_P81, "7"))
        val rebuiltGenB = outputB.stageDvRuntimeForBuild(forceDvFallback = true, fallbackReason = reason)
        assertTrue(rebuiltGenB > genB)
        postsB.removeAt(0)()
        assertEquals(ActiveDvOutputPath.FALLBACK_HDR10, outputB.dvRuntimeState.activePath)
        assertTrue(outputB.isAlreadyAtDvBaseLayer(false))

        // Plain HEVC fallback already running on real base layer (isBaseLayerActive = true) blocks retry.
        val hevcOutput = PlayerOutputModeController()
        hevcOutput.stageDvRuntimeForBuild(false)
        hevcOutput.applyDvRuntimeIfCurrent(
            hevcOutput.currentDvPipelineGeneration(),
            hevcOutput.currentDvMediaItemGeneration(),
            DolbyVisionRuntimeState(
                configuredMode = DolbyVisionCompatMode.NATIVE,
                activePath = ActiveDvOutputPath.FALLBACK_HDR10,
                sourceProfile = "7",
                fallbackReason = "屏幕/解码器不支持 DV",
                isBaseLayerActive = true,
            ),
        )
        assertTrue(hevcOutput.isAlreadyAtDvBaseLayer(false))
        assertTrue(rebuiltGen > dvGen)

        // Rebuild preserves playback position and track selection snapshot.
        val src = PlaySource("ep1", "https://srv.test/ep1.mkv", "mkv", directPlay = true)
        val target = resolveDecoderRecoveryRebuildTarget(src, playbackReadySeen = true, currentPositionMs = 83_500L, currentInitialResumeMs = 10_000L)
        assertEquals(DecoderRecoveryRebuildTarget(src, 83_500L), target)
        val snapshot = PlaybackRestoreSnapshot(positionMs = 83_500L, subtitleTrackIndex = 2, subtitlesDisabled = false, audioTrackIndex = 1, playbackSpeed = 1f)
        assertEquals(1, snapshot.audioTrackIndex)
        assertEquals(2, snapshot.subtitleTrackIndex)
    }

    // ------------------------------------------------------------------
    // 2. Two-stage P7.6 -> P8.1 -> HDR10 automatic fallback ladder
    // ------------------------------------------------------------------

    @Test
    fun p7NativeTwoStageAutoFallbackTriesP81ThenHdr10WithoutBlacklistingDecoder() {
        val output = PlayerOutputModeController()
        val resources = PlayerSessionResources()
        output.dvCompatMode = DolbyVisionCompatMode.NATIVE
        output.stageDvRuntimeForBuild(forceDvFallback = false)

        val p7Format = Format.Builder()
            .setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION)
            .setCodecs("dvhe.07.06")
            .build()
        val dvInitError = ExoPlaybackException.createForRenderer(
            androidx.media3.exoplayer.mediacodec.MediaCodecRenderer.DecoderInitializationException(
                p7Format,
                IllegalStateException("p7 unsupported"),
                false,
                MediaCodecInfo.newInstance(
                    "c2.vendor.dv.hevc",
                    MimeTypes.VIDEO_DOLBY_VISION,
                    MimeTypes.VIDEO_DOLBY_VISION,
                    null,
                    true,
                    false,
                    true,
                    false,
                    false,
                ),
            ),
            "DvFallbackMediaCodecVideoRenderer",
            0,
            p7Format,
            C.FORMAT_HANDLED,
            false,
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        )

        // Stage 1: NATIVE P7.6 failure -> auto-downgrade to P8.1 without blacklisting codec
        var stage1P81 = false
        var stage1Hdr10 = false
        val handled1 = PlayerPipelineLifecycle.handleDecoderFallback(
            error = dvInitError,
            currentVideoCodecLabel = "DV P7.6",
            usePreferFfmpeg = false,
            retriedWithFfmpegFallback = false,
            alreadyAtDvBaseLayer = output.isAlreadyAtDvBaseLayer(resources.retriedWithDvFallback),
            forceDvFallback = resources.retriedWithDvFallback,
            excludedVideoDecoders = resources.excludedVideoDecoders,
            sourceDvProfileHint = "7.6",
            canTryDvP81Fallback = !resources.retriedWithDvP81Fallback && !resources.retriedWithDvFallback,
            onMarkDvP81Fallback = { resources.retriedWithDvP81Fallback = true },
            onMarkDvFallback = { resources.retriedWithDvFallback = true; resources.dvFallbackReason = it },
            onMarkFfmpegFallback = {},
            onRebuild = { p81, hdr10, _, _ -> stage1P81 = p81; stage1Hdr10 = hdr10 },
        )
        assertTrue(handled1)
        assertTrue(stage1P81)
        assertFalse(stage1Hdr10)
        assertTrue(resources.retriedWithDvP81Fallback)
        assertFalse(resources.retriedWithDvFallback)
        assertTrue(resources.excludedVideoDecoders.isEmpty())

        // Stage 1b: Audio failure while auto-downgraded to P8.1 preserves forceDvP81Fallback
        output.stageDvRuntimeForBuild(forceDvFallback = false, forceDvP81Fallback = true)
        assertEquals(ActiveDvOutputPath.CONVERTED_P81, output.dvRuntimeState.activePath)
        val audioErr = ExoPlaybackException.createForRenderer(
            IllegalStateException("audio track init failed"),
            "MediaCodecAudioRenderer",
            1,
            Format.Builder().setSampleMimeType(MimeTypes.AUDIO_TRUEHD).build(),
            C.FORMAT_HANDLED,
            false,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
        )
        var audioRebuildP81 = false
        var audioRebuildHdr10 = false
        var audioRebuildFfmpeg = false
        val handledAudio = PlayerPipelineLifecycle.handleDecoderFallback(
            error = audioErr,
            currentVideoCodecLabel = "DV P7.6",
            usePreferFfmpeg = false,
            retriedWithFfmpegFallback = false,
            alreadyAtDvBaseLayer = output.isAlreadyAtDvBaseLayer(resources.retriedWithDvFallback),
            forceDvP81Fallback = resources.retriedWithDvP81Fallback,
            forceDvFallback = resources.retriedWithDvFallback,
            excludedVideoDecoders = resources.excludedVideoDecoders,
            sourceDvProfileHint = "7.6",
            canTryDvP81Fallback = false,
            onMarkDvP81Fallback = {},
            onMarkDvFallback = {},
            onMarkFfmpegFallback = { resources.retriedWithFfmpegFallback = true },
            onRebuild = { p81, hdr10, ffmpeg, _ ->
                audioRebuildP81 = p81
                audioRebuildHdr10 = hdr10
                audioRebuildFfmpeg = ffmpeg
            },
        )
        assertTrue(handledAudio)
        assertTrue(audioRebuildP81)
        assertFalse(audioRebuildHdr10)
        assertTrue(audioRebuildFfmpeg)

        // Stage 2: P8.1 also fails -> auto-downgrade to HDR10 without blacklisting dual-MIME HW HEVC codec
        assertFalse(output.isAlreadyAtDvBaseLayer(resources.retriedWithDvFallback))

        var stage2P81 = false
        var stage2Hdr10 = false
        val handled2 = PlayerPipelineLifecycle.handleDecoderFallback(
            error = dvInitError,
            currentVideoCodecLabel = "DV P7.6",
            usePreferFfmpeg = false,
            retriedWithFfmpegFallback = false,
            alreadyAtDvBaseLayer = output.isAlreadyAtDvBaseLayer(resources.retriedWithDvFallback),
            forceDvFallback = resources.retriedWithDvFallback,
            excludedVideoDecoders = resources.excludedVideoDecoders,
            sourceDvProfileHint = "7.6",
            canTryDvP81Fallback = !resources.retriedWithDvP81Fallback && !resources.retriedWithDvFallback,
            onMarkDvP81Fallback = { resources.retriedWithDvP81Fallback = true },
            onMarkDvFallback = { resources.retriedWithDvFallback = true; resources.dvFallbackReason = it },
            onMarkFfmpegFallback = {},
            onRebuild = { p81, hdr10, _, _ -> stage2P81 = p81; stage2Hdr10 = hdr10 },
        )
        assertTrue(handled2)
        assertFalse(stage2P81)
        assertTrue(stage2Hdr10)
        assertTrue(resources.retriedWithDvFallback)
        assertTrue(resources.excludedVideoDecoders.isEmpty())

        // Stage 3: Once on HDR10 base layer -> does not loop DV fallback again
        output.stageDvRuntimeForBuild(forceDvFallback = true)
        assertTrue(output.isAlreadyAtDvBaseLayer(resources.retriedWithDvFallback))
        var stage3P81 = false
        var stage3Hdr10 = false
        PlayerPipelineLifecycle.handleDecoderFallback(
            error = dvInitError,
            currentVideoCodecLabel = "DV P7.6",
            usePreferFfmpeg = false,
            retriedWithFfmpegFallback = false,
            alreadyAtDvBaseLayer = output.isAlreadyAtDvBaseLayer(resources.retriedWithDvFallback),
            forceDvFallback = resources.retriedWithDvFallback,
            excludedVideoDecoders = resources.excludedVideoDecoders,
            sourceDvProfileHint = "7.6",
            canTryDvP81Fallback = false,
            onMarkDvP81Fallback = {},
            onMarkDvFallback = {},
            onMarkFfmpegFallback = {},
            onRebuild = { p81, hdr10, _, _ -> stage3P81 = p81; stage3Hdr10 = hdr10 },
        )
        assertFalse(stage3P81)
        assertFalse(stage3Hdr10)
    }

    // ------------------------------------------------------------------
    // 3. P5 audio first error vs exhausted retry vs genuine P5 video error
    // ------------------------------------------------------------------

    @Test
    fun p5AudioFirstErrorExhaustedRetryAndGenuineVideoErrorAreProperlySeparated() {
        val label = formatVideoCodecLabel(MimeTypes.VIDEO_DOLBY_VISION, "dvhe.05.06")
        val audioError = ExoPlaybackException.createForRenderer(
            IllegalStateException("aac decoder died"),
            "MediaCodecAudioRenderer",
            1,
            Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AAC).build(),
            C.FORMAT_HANDLED,
            false,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
        )
        // First audio failure falls back to FFmpeg audio only.
        assertEquals(
            PlayerRecoveryAction.FALLBACK_AUDIO_FFMPEG,
            resolvePlayerDecoderRecovery(audioError, label, false, false, false, false, emptySet(), "5").action,
        )
        // After audio retry exhausted: neither video fallback nor P5 unsupported message.
        assertEquals(
            PlayerRecoveryAction.NONE,
            resolvePlayerDecoderRecovery(audioError, label, true, true, false, false, emptySet(), "5").action,
        )
        assertFalse(isUnsupportedDvP5Failure(extractDecoderFailureContext(audioError, label, "5")))
        assertFalse(formatPlaybackError(audioError, "5", label).displayMessage.contains("Profile 5"))

        // Genuine P5 video decoding failure IS recognized as unsupported P5.
        val videoError = ExoPlaybackException.createForRenderer(
            IllegalStateException("no dv p5 decoder"),
            "DvFallbackMediaCodecVideoRenderer",
            0,
            Format.Builder().setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION).setCodecs("dvhe.05.06").build(),
            C.FORMAT_UNSUPPORTED_SUBTYPE,
            false,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        )
        assertTrue(isUnsupportedDvP5Failure(extractDecoderFailureContext(videoError, label, "5")))
        assertEquals(UNSUPPORTED_DV_P5_MESSAGE, formatPlaybackError(videoError, "5", label).displayMessage)
    }

    // ------------------------------------------------------------------
    // 7. DV P5 / P7 / P8 parsing and fallback rules
    // ------------------------------------------------------------------

    @Test
    fun dvProfileParsingAndP5P7P8RulesStayConsistent() {
        val parser = LibraryItemParser("https://example.invalid", null, true)
        fun parseVersion(profile: Int, ccid: Int?, codec: String = "hevc"): MediaVersion {
            val ccidField = if (ccid != null) ""","DvBlSignalCompatibilityId":$ccid""" else ""
            val raw = """{"Id":"s","Name":"fx","Type":"Movie","MediaSources":[
              {"Id":"v1","Name":"test","MediaStreams":[
                {"Type":"Video","Codec":"$codec","VideoRange":"DOVI","DvProfile":$profile$ccidField,"DvLevel":9}
              ]}
            ]}"""
            return parser.mapItem(Json.parseToJsonElement(raw).jsonObject).mediaVersions.single()
        }

        // Never treat codecs trailing level (.06 / .09) as compatibility ID.
        assertEquals("7", extractDvProfileFromCodecs("dvhe.07.06"))
        assertEquals("8", extractDvProfileFromCodecs("dvh1.08.09"))

        // P5 keeps display label "5" / "DV P5" and never falls back to HDR10.
        val v5 = parseVersion(5, 0)
        assertEquals("5", v5.dvProfile)
        assertEquals("DV P5", formatDynamicRangeLabel(v5.videoRange, v5.dvProfile))
        assertEquals("5", normalizeDvProfile("5.0"))
        assertEquals(DvProfileRisk.INFO, classifyDvProfileRisk(v5.dvProfile))
        assertFalse(canFallbackDolbyVisionToHdr10("dvhe.05.06", v5.dvProfile))

        // P7.6 & P8.1 (and P8 with default 0 CCID from server) allow HDR10 fallback.
        val v76 = parseVersion(7, 6)
        val v80 = parseVersion(8, 0)
        val v81 = parseVersion(8, 1)
        assertEquals("7.6", v76.dvProfile)
        assertEquals("8", v80.dvProfile)
        assertEquals("8.1", v81.dvProfile)
        assertTrue(canFallbackDolbyVisionToHdr10("dvhe.07.06", v76.dvProfile))
        assertTrue(canFallbackDolbyVisionToHdr10("dvhe.08.06", v80.dvProfile))
        assertTrue(canFallbackDolbyVisionToHdr10("dvhe.08.06", v81.dvProfile))
        assertEquals(DvProfileRisk.WARN, classifyDvProfileRisk(v76.dvProfile))
        assertEquals(DvProfileRisk.SAFE, classifyDvProfileRisk(v81.dvProfile))

        // Non-DV media with "HEVC Main Profile 10" in DisplayTitle must NOT be misclassified as DV.
        val plainHevcRaw = """{"Id":"plain","Name":"Plain Movie","Type":"Movie","MediaSources":[
          {"Id":"v1","Name":"Movie.2160p.HEVC.Main.Profile.10.HDR10.mkv","MediaStreams":[
            {"Type":"Video","Codec":"hevc","VideoRange":"HDR","DisplayTitle":"4K HEVC Main Profile 10 HDR10"}
          ]}
        ]}"""
        val parsedPlain = parser.mapItem(Json.parseToJsonElement(plainHevcRaw).jsonObject)
        assertNull(parsedPlain.dvProfile)
        assertNull(parsedPlain.mediaVersions.single().dvProfile)
    }
}
