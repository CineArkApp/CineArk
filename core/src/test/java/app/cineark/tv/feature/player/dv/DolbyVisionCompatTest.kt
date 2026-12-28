package app.cineark.tv.feature.player.dv

import androidx.media3.common.ColorInfo
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.settings.DolbyVisionCompatMode
import app.cineark.tv.feature.player.DecoderFallbackAction
import app.cineark.tv.feature.player.DecoderFailureContext
import app.cineark.tv.feature.player.DvP7ConversionFallbackException
import app.cineark.tv.feature.player.PlayerMediaStats
import app.cineark.tv.feature.player.PlayerRecoveryAction
import app.cineark.tv.feature.player.UNSUPPORTED_DV_P5_MESSAGE
import app.cineark.tv.feature.player.decideDecoderFallback
import app.cineark.tv.feature.player.formatHudVideoCodec
import app.cineark.tv.feature.player.formatPlaybackError
import app.cineark.tv.feature.player.isDolbyVisionMimeType
import app.cineark.tv.feature.player.resolveDvInputBufferRewriteAction
import app.cineark.tv.feature.player.resolvePlayerDecoderRecovery
import app.cineark.tv.feature.player.shouldProactivelyPromoteP7ToP81
import app.cineark.tv.feature.player.shouldStripDolbyVisionMimeForCodec
import app.cineark.tv.core.model.parseDvProfileFromText
import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.ExoPlaybackException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

class DolbyVisionCompatTest {

    private fun nalu(type: Int, payload: ByteArray, startCode4: Boolean = true): ByteArray {
        val header = ((type and 0x3F) shl 1).toByte()
        return ByteArrayOutputStream().apply {
            if (startCode4) {
                write(byteArrayOf(0x00, 0x00, 0x00, 0x01))
            } else {
                write(byteArrayOf(0x00, 0x00, 0x01))
            }
            write(byteArrayOf(header, 0x01))
            write(payload)
        }.toByteArray()
    }

    private fun concat(vararg parts: ByteArray): ByteArray = ByteArrayOutputStream().apply {
        parts.forEach(::write)
    }.toByteArray()

    private fun flipToDirectBuffer(bytes: ByteArray, extraHeadroom: Int = 256): ByteBuffer =
        ByteBuffer.allocateDirect(bytes.size + extraHeadroom).apply {
            put(bytes)
            flip()
        }

    private fun readFlipped(buf: ByteBuffer): ByteArray = ByteArray(buf.limit()).also {
        buf.position(0)
        buf.get(it)
    }

    private class FakeRpuConverter(
        override val isAvailable: Boolean = true,
        private val inspectResult: ParsedRpuFrameInfo? = ParsedRpuFrameInfo(7, DetectedDvElType.FEL, false),
        private val convertFn: (ByteArray) -> ByteArray? = { it },
    ) : DolbyVisionRpuConverter {
        var inspectCalls = 0
        var convertCalls = 0

        override fun inspectUnspec62Nalu(annexBNalu: ByteArray, length: Int): ParsedRpuFrameInfo? {
            inspectCalls += 1
            return inspectResult
        }

        override fun convertUnspec62ToP81(annexBNalu: ByteArray, length: Int): ByteArray? {
            convertCalls += 1
            return convertFn(annexBNalu.copyOf(length))
        }
    }

    @Test
    fun compatModePrefParsingAndSettingsDecoding() {
        assertEquals(DolbyVisionCompatMode.NATIVE, DolbyVisionCompatMode.fromPrefValue(null))
        assertEquals(DolbyVisionCompatMode.CONVERT_P81, DolbyVisionCompatMode.fromPrefValue("P81"))
        assertEquals(DolbyVisionCompatMode.CONVERT_HDR10, DolbyVisionCompatMode.fromPrefValue("hdr10"))
        assertNull(DolbyVisionCompatMode.fromPrefValueOrNull("unknown"))

        assertEquals("native", AppSettingsStore.decodeSettings(emptyMap<String, Any?>()).dvCompatMode)
        assertEquals("p81", AppSettingsStore.decodeSettings(mapOf("dv_compat_mode" to "p81")).dvCompatMode)
        assertEquals(
            "native",
            AppSettingsStore.decodeSettings(mapOf("dv_compat_mode" to "invalid"), strict = false).dvCompatMode,
        )
        val err = runCatching {
            AppSettingsStore.decodeSettings(mapOf("dv_compat_mode" to "invalid"), strict = true)
        }.exceptionOrNull()
        assertTrue(err is IllegalArgumentException)
    }

    @Test
    fun formatRewriterHandlesP81Hdr10FallbackAndNonP7Streams() {
        assertEquals("dvhe.08.06", rewriteDvCodecsToP81("dvhe.07.06"))
        assertEquals("dvh1.08.09", rewriteDvCodecsToP81("dvh1.07.09"))
        assertEquals("dvhe.08.06", rewriteDvCodecsToP81(null))
        assertEquals("dvhe.08.06", rewriteDvCodecsToP81(""))

        val colorInfo = ColorInfo.Builder()
            .setColorSpace(C.COLOR_SPACE_BT2020)
            .setColorRange(C.COLOR_RANGE_LIMITED)
            .setColorTransfer(C.COLOR_TRANSFER_ST2084)
            .build()
        val p7Format = Format.Builder()
            .setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION)
            .setCodecs("dvhe.07.06")
            .setWidth(3840)
            .setHeight(2160)
            .setColorInfo(colorInfo)
            .build()

        // CONVERT_HDR10 -> video/hevc + codecs cleared + colorInfo preserved
        val (hdr10Fmt, hdr10Path) = rewriteFormatForDvCompat(
            p7Format,
            DolbyVisionCompatMode.CONVERT_HDR10,
            forceDvFallback = false,
            libDoviAvailable = true,
        )
        assertEquals(ActiveDvOutputPath.CONVERTED_HDR10, hdr10Path)
        assertEquals(MimeTypes.VIDEO_H265, hdr10Fmt.sampleMimeType)
        assertNull(hdr10Fmt.codecs)
        assertEquals(colorInfo, hdr10Fmt.colorInfo)

        // CONVERT_P81 with libdovi -> dvhe.08.06
        val (p81Fmt, p81Path) = rewriteFormatForDvCompat(
            p7Format,
            DolbyVisionCompatMode.CONVERT_P81,
            forceDvFallback = false,
            libDoviAvailable = true,
        )
        assertEquals(ActiveDvOutputPath.CONVERTED_P81, p81Path)
        assertEquals(MimeTypes.VIDEO_DOLBY_VISION, p81Fmt.sampleMimeType)
        assertEquals("dvhe.08.06", p81Fmt.codecs)

        // CONVERT_P81 without libdovi -> graceful FALLBACK_HDR10
        val (noLibFmt, noLibPath) = rewriteFormatForDvCompat(
            p7Format,
            DolbyVisionCompatMode.CONVERT_P81,
            forceDvFallback = false,
            libDoviAvailable = false,
        )
        assertEquals(ActiveDvOutputPath.FALLBACK_HDR10, noLibPath)
        assertEquals(MimeTypes.VIDEO_H265, noLibFmt.sampleMimeType)
        assertNull(noLibFmt.codecs)

        // forceDvFallback strips P7, P8.1, P5, and dvav (to AVC)
        val p81Input = p7Format.buildUpon().setCodecs("dvhe.08.09").build()
        val (fbP8, fbP8Path) = rewriteFormatForDvCompat(p81Input, DolbyVisionCompatMode.NATIVE, forceDvFallback = true, libDoviAvailable = true)
        assertEquals(ActiveDvOutputPath.FALLBACK_HDR10, fbP8Path)
        assertEquals(MimeTypes.VIDEO_H265, fbP8.sampleMimeType)
        assertNull(fbP8.codecs)

        val p5Input = p7Format.buildUpon().setCodecs("dvhe.05.06").build()
        val (fbP5, fbP5Path) = rewriteFormatForDvCompat(p5Input, DolbyVisionCompatMode.NATIVE, forceDvFallback = true, libDoviAvailable = true)
        assertEquals(ActiveDvOutputPath.NATIVE, fbP5Path)
        assertEquals(MimeTypes.VIDEO_DOLBY_VISION, fbP5.sampleMimeType)
        assertEquals("dvhe.05.06", fbP5.codecs)

        val dvavInput = p7Format.buildUpon().setCodecs("dvav.09.01").build()
        val (fbAvc, _) = rewriteFormatForDvCompat(dvavInput, DolbyVisionCompatMode.NATIVE, forceDvFallback = true, libDoviAvailable = true)
        assertEquals(MimeTypes.VIDEO_H264, fbAvc.sampleMimeType)
        assertNull(fbAvc.codecs)

        // P8.1 and P5 stay NATIVE when not in forced fallback
        assertEquals(
            ActiveDvOutputPath.NATIVE,
            rewriteFormatForDvCompat(p81Input, DolbyVisionCompatMode.CONVERT_P81, forceDvFallback = false, libDoviAvailable = true).second,
        )
        assertEquals(
            ActiveDvOutputPath.NATIVE,
            rewriteFormatForDvCompat(p5Input, DolbyVisionCompatMode.CONVERT_HDR10, forceDvFallback = false, libDoviAvailable = true).second,
        )
    }

    @Test
    fun bitstreamRewriterStripsElAndRpuAcrossStartCodeVariants() {
        val blVps = nalu(32, byteArrayOf(0x11, 0x12), startCode4 = true)
        val blSlice = nalu(19, byteArrayOf(0x21, 0x22, 0x23), startCode4 = false)
        val elSps = nalu(63, byteArrayOf(0x31, 0x32), startCode4 = true)
        val elSlice = nalu(63, byteArrayOf(0x41, 0x42, 0x43), startCode4 = false)
        val rpu = nalu(62, byteArrayOf(0x51, 0x52, 0x53), startCode4 = true)
        val trailing = nalu(1, byteArrayOf(0x61, 0x62), startCode4 = false)

        val frame = concat(blVps, elSps, blSlice, elSlice, rpu, trailing)
        val rewriter = DolbyVisionBitstreamRewriter(FakeRpuConverter())

        // PASS_THROUGH leaves frame untouched
        val passBuf = flipToDirectBuffer(frame)
        assertEquals(
            BitstreamRewriteOutcome.NO_MODIFICATION_NEEDED,
            rewriter.rewriteFlippedAnnexBBuffer(passBuf, BitstreamRewriteAction.PASS_THROUGH),
        )
        assertArrayEquals(frame, readFlipped(passBuf))

        // STRIP_TO_HDR10 removes all NAL 63 and NAL 62 while preserving BL NALUs verbatim
        val stripBuf = flipToDirectBuffer(frame)
        assertEquals(
            BitstreamRewriteOutcome.MODIFIED,
            rewriter.rewriteFlippedAnnexBBuffer(stripBuf, BitstreamRewriteAction.STRIP_TO_HDR10),
        )
        assertArrayEquals(concat(blVps, blSlice, trailing), readFlipped(stripBuf))
    }

    @Test
    fun bitstreamRewriterConvertsRpuForShorterEqualAndLongerPayloads() {
        val bl = nalu(19, byteArrayOf(0x10, 0x11, 0x12))
        val el = nalu(63, byteArrayOf(0x70, 0x71, 0x72, 0x73))
        val rpu = nalu(62, byteArrayOf(0x20, 0x21, 0x22, 0x23))
        val tail = nalu(1, byteArrayOf(0x30, 0x31), startCode4 = false)
        val frame = concat(bl, el, rpu, tail)

        listOf(
            nalu(62, byteArrayOf(0x99.toByte())), // shorter
            nalu(62, byteArrayOf(0x81.toByte(), 0x82.toByte(), 0x83.toByte(), 0x84.toByte())), // equal
            nalu(62, byteArrayOf(0x71, 0x72, 0x73, 0x74, 0x75, 0x76, 0x77, 0x78)), // longer
        ).forEach { replacement ->
            var inspected: ParsedRpuFrameInfo? = null
            val conv = FakeRpuConverter(
                inspectResult = ParsedRpuFrameInfo(7, DetectedDvElType.MEL, false),
                convertFn = { replacement },
            )
            val rewriter = DolbyVisionBitstreamRewriter(conv) { inspected = it }
            val buf = flipToDirectBuffer(frame, extraHeadroom = 64)
            assertEquals(
                BitstreamRewriteOutcome.MODIFIED,
                rewriter.rewriteFlippedAnnexBBuffer(buf, BitstreamRewriteAction.CONVERT_P7_TO_P81),
            )
            assertEquals(DetectedDvElType.MEL, inspected?.elType)
            assertArrayEquals(concat(bl, replacement, tail), readFlipped(buf))
        }
    }

    @Test
    fun bitstreamRewriterGuardsNonP7MissingRpuMalformedTailAndTightCapacity() {
        val bl = nalu(19, byteArrayOf(0x01, 0x02))
        val el = nalu(63, byteArrayOf(0x03, 0x04))
        val rpu = nalu(62, byteArrayOf(0x05, 0x06))

        // First RPU reports Profile 8 -> abort untouched with DETECTED_NON_P7 and skip future frames
        val p8Frame = concat(bl, el, rpu)
        val nonP7Conv = FakeRpuConverter(inspectResult = ParsedRpuFrameInfo(8, DetectedDvElType.NONE, false))
        val nonP7Rewriter = DolbyVisionBitstreamRewriter(nonP7Conv)
        val p8Buf = flipToDirectBuffer(p8Frame)
        assertEquals(
            BitstreamRewriteOutcome.DETECTED_NON_P7,
            nonP7Rewriter.rewriteFlippedAnnexBBuffer(p8Buf, BitstreamRewriteAction.CONVERT_P7_TO_P81),
        )
        assertArrayEquals(p8Frame, readFlipped(p8Buf))
        assertEquals(
            BitstreamRewriteOutcome.NO_MODIFICATION_NEEDED,
            nonP7Rewriter.rewriteFlippedAnnexBBuffer(p8Buf, BitstreamRewriteAction.CONVERT_P7_TO_P81),
        )
        assertEquals(1, nonP7Conv.inspectCalls)

        // Reset stream state (next episode) allows inspecting a new P7 stream again
        nonP7Rewriter.resetStreamState()
        assertEquals(
            BitstreamRewriteOutcome.DETECTED_NON_P7,
            nonP7Rewriter.rewriteFlippedAnnexBBuffer(p8Buf, BitstreamRewriteAction.CONVERT_P7_TO_P81),
        )
        assertEquals(2, nonP7Conv.inspectCalls)

        // Frame without RPU/EL -> NO_MODIFICATION_NEEDED, no exception
        val plainBuf = flipToDirectBuffer(bl)
        assertEquals(
            BitstreamRewriteOutcome.NO_MODIFICATION_NEEDED,
            nonP7Rewriter.rewriteFlippedAnnexBBuffer(plainBuf, BitstreamRewriteAction.STRIP_TO_HDR10),
        )

        // Malformed trailing start code 00 00 01 -> safe, NO_MODIFICATION_NEEDED
        val malformed = concat(bl, byteArrayOf(0x00, 0x00, 0x01))
        val malformedBuf = flipToDirectBuffer(malformed)
        assertEquals(
            BitstreamRewriteOutcome.NO_MODIFICATION_NEEDED,
            DolbyVisionBitstreamRewriter(FakeRpuConverter()).rewriteFlippedAnnexBBuffer(malformedBuf, BitstreamRewriteAction.CONVERT_P7_TO_P81),
        )

        // Tight capacity when replacement grows -> INSUFFICIENT_CAPACITY leaving original frame intact
        val growConv = FakeRpuConverter(convertFn = { nalu(62, ByteArray(128) { 0x42 }) })
        val tightBuf = flipToDirectBuffer(concat(bl, rpu), extraHeadroom = 0)
        assertEquals(
            BitstreamRewriteOutcome.INSUFFICIENT_CAPACITY,
            DolbyVisionBitstreamRewriter(growConv).rewriteFlippedAnnexBBuffer(tightBuf, BitstreamRewriteAction.CONVERT_P7_TO_P81),
        )
        assertArrayEquals(concat(bl, rpu), readFlipped(tightBuf))

        // Failed RPU conversion -> CONVERSION_FAILED with whole frame untouched (never strips EL while keeping P7 RPU)
        val failConv = FakeRpuConverter(convertFn = { null })
        val failFrame = concat(bl, el, rpu)
        val failBuf = flipToDirectBuffer(failFrame)
        assertEquals(
            BitstreamRewriteOutcome.CONVERSION_FAILED,
            DolbyVisionBitstreamRewriter(failConv).rewriteFlippedAnnexBBuffer(failBuf, BitstreamRewriteAction.CONVERT_P7_TO_P81),
        )
        assertArrayEquals(failFrame, readFlipped(failBuf))
    }

    @Test
    fun trimTrailingFillerNaluRemovesAppendedNalu38AndKeepsRpu() {
        val rpu = nalu(62, byteArrayOf(0x19, 0x08, 0x01, 0x02))
        val filler = byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x4C, 0x01, 0xFF.toByte(), 0xFF.toByte())
        val combined = concat(rpu, filler)
        assertEquals(rpu.size, trimTrailingFillerNalu(combined, combined.size))
        assertEquals(rpu.size, trimTrailingFillerNalu(rpu, rpu.size))
    }

    @Test
    fun runtimeStateAndHudCodecLabelsReflectActiveDvPath() {
        assertNull(DolbyVisionRuntimeState(activePath = ActiveDvOutputPath.NATIVE).formatHudSummary())
        assertEquals(
            "libdovi 转 P8.1（已剥离 FEL 增强层）",
            DolbyVisionRuntimeState(
                configuredMode = DolbyVisionCompatMode.CONVERT_P81,
                activePath = ActiveDvOutputPath.CONVERTED_P81,
                elType = DetectedDvElType.FEL,
            ).formatHudSummary(),
        )
        assertEquals(
            "P7 转 HDR10（已剥离 EL/RPU）",
            DolbyVisionRuntimeState(
                configuredMode = DolbyVisionCompatMode.CONVERT_HDR10,
                activePath = ActiveDvOutputPath.CONVERTED_HDR10,
            ).formatHudSummary(),
        )
        assertEquals(
            "HEVC 硬解（已剥离 EL/RPU，异常自动降级）",
            DolbyVisionRuntimeState(
                activePath = ActiveDvOutputPath.FALLBACK_HDR10,
            ).formatHudSummary("HEVC"),
        )

        val baseStats = PlayerMediaStats(
            videoWidth = 3840,
            videoHeight = 2160,
            videoCodec = "DV P7",
            dvProfile = "7",
            videoBaseCodec = "HEVC",
        )
        assertEquals(
            "DV P7.6→P8.1 (HEVC)",
            formatHudVideoCodec(
                baseStats.copy(dvRuntimeState = DolbyVisionRuntimeState(activePath = ActiveDvOutputPath.CONVERTED_P81)),
                serverDvProfile = "7.6",
            ),
        )
        assertEquals(
            "DV P7.6→HDR10 (HEVC)",
            formatHudVideoCodec(
                baseStats.copy(dvRuntimeState = DolbyVisionRuntimeState(activePath = ActiveDvOutputPath.CONVERTED_HDR10)),
                serverDvProfile = "7.6",
            ),
        )
        assertEquals(
            "DV P7.6→HEVC",
            formatHudVideoCodec(
                baseStats.copy(
                    dvFallbackActive = true,
                    dvRuntimeState = DolbyVisionRuntimeState(activePath = ActiveDvOutputPath.FALLBACK_HDR10),
                ),
                serverDvProfile = "7.6",
            ),
        )
    }

    @Test
    fun resolveDvInputBufferRewriteActionSkipsNonHevcDvStreams() {
        assertEquals(
            BitstreamRewriteAction.STRIP_TO_HDR10,
            resolveDvInputBufferRewriteAction(
                streamIsOriginalDv = true,
                streamIsHevcDv = true,
                codecMime = MimeTypes.VIDEO_H265,
                activePath = ActiveDvOutputPath.FALLBACK_HDR10,
            ),
        )
        assertEquals(
            BitstreamRewriteAction.CONVERT_P7_TO_P81,
            resolveDvInputBufferRewriteAction(
                streamIsOriginalDv = true,
                streamIsHevcDv = true,
                codecMime = MimeTypes.VIDEO_DOLBY_VISION,
                activePath = ActiveDvOutputPath.CONVERTED_P81,
            ),
        )
        assertEquals(
            BitstreamRewriteAction.PASS_THROUGH,
            resolveDvInputBufferRewriteAction(
                streamIsOriginalDv = true,
                streamIsHevcDv = false,
                codecMime = MimeTypes.VIDEO_AV1,
                activePath = ActiveDvOutputPath.FALLBACK_HDR10,
            ),
        )
        assertEquals(
            BitstreamRewriteAction.PASS_THROUGH,
            resolveDvInputBufferRewriteAction(
                streamIsOriginalDv = true,
                streamIsHevcDv = false,
                codecMime = MimeTypes.VIDEO_H264,
                activePath = ActiveDvOutputPath.FALLBACK_HDR10,
            ),
        )
    }

    @Test
    fun p7FailureTrackerTriggersImmediatelyOnFirstFailureAndBoundsMidStreamFailures() {
        val tracker = DvP7ConversionFailureTracker(midStreamConsecutiveLimit = 3, midStreamTotalLimit = 5)
        // First-frame conversion failure or tight capacity triggers immediate HDR10 fallback
        assertTrue(tracker.recordFailure(BitstreamRewriteOutcome.CONVERSION_FAILED))
        tracker.reset()
        assertTrue(tracker.recordFailure(BitstreamRewriteOutcome.INSUFFICIENT_CAPACITY))

        // Mid-stream failures tolerate isolated blips, trigger on 3 consecutive or 5 total
        tracker.reset()
        tracker.recordSuccess()
        assertFalse(tracker.recordFailure(BitstreamRewriteOutcome.CONVERSION_FAILED))
        assertFalse(tracker.recordFailure(BitstreamRewriteOutcome.CONVERSION_FAILED))
        tracker.recordSuccess() // resets consecutive counter to 0, total remains 2
        assertFalse(tracker.recordFailure(BitstreamRewriteOutcome.CONVERSION_FAILED))
        assertFalse(tracker.recordFailure(BitstreamRewriteOutcome.CONVERSION_FAILED))
        assertTrue(tracker.recordFailure(BitstreamRewriteOutcome.CONVERSION_FAILED)) // 5th total triggers

        // Reset for next episode clears everything
        tracker.reset()
        assertFalse(tracker.hasSucceededOnce)
        assertEquals(0, tracker.consecutiveFailures)
        assertEquals(0, tracker.totalFailures)
    }

    @Test
    fun p7TwoStageAutoFallbackPrefersP81ThenHdr10AndProtectsP5AndPlainText() {
        val p5Failure = DecoderFailureContext(
            errorCode = PlaybackException.ERROR_CODE_DECODING_FAILED,
            errorCodeName = "ERROR_CODE_DECODING_FAILED",
            rendererMimeType = MimeTypes.VIDEO_DOLBY_VISION,
            rendererCodecs = "dvhe.05.06",
            failedCodecName = "OMX.vendor.dv.broken",
            failedCodecMimeType = MimeTypes.VIDEO_DOLBY_VISION,
            isVideoDecoderException = true,
            currentVideoCodecLabel = "DV P5",
        )
        assertEquals(
            DecoderFallbackAction.EXCLUDE_VIDEO_DECODER,
            decideDecoderFallback(
                p5Failure,
                usePreferFfmpeg = false,
                retriedWithFfmpegFallback = false,
                retriedWithDvFallback = false,
                canTryDvP81Fallback = true,
            ),
        )

        val p7Failure = p5Failure.copy(rendererCodecs = "dvhe.07.06", currentVideoCodecLabel = "DV P7.6", sourceDvProfileHint = "7.6")
        // Stage 1: NATIVE P7.6 failure with libdovi available -> auto-downgrade to P8.1 first
        assertEquals(
            DecoderFallbackAction.FALLBACK_DOLBY_VISION_TO_P81,
            decideDecoderFallback(
                p7Failure,
                usePreferFfmpeg = false,
                retriedWithFfmpegFallback = false,
                retriedWithDvFallback = false,
                canTryDvP81Fallback = true,
            ),
        )
        // Stage 2: After P8.1 already tried (or libdovi unavailable) -> downgrade to HDR10 base layer
        assertEquals(
            DecoderFallbackAction.FALLBACK_DOLBY_VISION_TO_BASE,
            decideDecoderFallback(
                p7Failure,
                usePreferFfmpeg = false,
                retriedWithFfmpegFallback = false,
                retriedWithDvFallback = false,
                canTryDvP81Fallback = false,
            ),
        )
        // Non-P7 (e.g. P8.1) skips P8.1 conversion step and goes straight to HDR10 base layer
        val p81Failure = p5Failure.copy(rendererCodecs = "dvhe.08.06", currentVideoCodecLabel = "DV P8.1", sourceDvProfileHint = "8.1")
        assertEquals(
            DecoderFallbackAction.FALLBACK_DOLBY_VISION_TO_BASE,
            decideDecoderFallback(
                p81Failure,
                usePreferFfmpeg = false,
                retriedWithFfmpegFallback = false,
                retriedWithDvFallback = false,
                canTryDvP81Fallback = true,
            ),
        )
        // Subtitle renderer decoding error during a DV movie must NOT trigger DV video fallback
        val subtitleFailure = DecoderFailureContext(
            errorCode = PlaybackException.ERROR_CODE_DECODING_FAILED,
            errorCodeName = "ERROR_CODE_DECODING_FAILED",
            rendererName = "TextRenderer",
            rendererMimeType = MimeTypes.TEXT_SSA,
            currentVideoCodecLabel = "DV P7.6",
            sourceDvProfileHint = "7.6",
        )
        assertEquals(
            DecoderFallbackAction.NONE,
            decideDecoderFallback(
                subtitleFailure,
                usePreferFfmpeg = true,
                retriedWithFfmpegFallback = true,
                retriedWithDvFallback = false,
                canTryDvP81Fallback = true,
            ),
        )

        // Plain non-DV strings containing bare "Profile N" must NOT be misclassified as DV
        assertNull(parseDvProfileFromText("HEVC Main Profile 10"))
        assertNull(parseDvProfileFromText("AV1 Profile 10"))
        assertNull(parseDvProfileFromText("H.264 High Profile 5.1"))
        assertNull(parseDvProfileFromText("VP9 Profile 2 HDR"))
        assertEquals("7.6", parseDvProfileFromText("Dolby Vision Profile 7.6"))
        assertEquals("8.1", parseDvProfileFromText("Profile 8.1", assumeDolbyVisionContext = true))

        // Explicit P5 error message and P7 conversion failure reason propagation
        val p5ExoEx = ExoPlaybackException.createForRenderer(
            RuntimeException("no dv decoder"),
            "VideoRenderer",
            0,
            Format.Builder().setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION).setCodecs("dvhe.05.06").build(),
            C.FORMAT_UNSUPPORTED_SUBTYPE,
            false,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        )
        assertEquals(UNSUPPORTED_DV_P5_MESSAGE, formatPlaybackError(p5ExoEx, sourceDvProfileHint = "5").displayMessage)

        val p7ConvEx = ExoPlaybackException.createForRenderer(
            DvP7ConversionFallbackException("P7 转 P8.1 转换失败"),
            "VideoRenderer",
            0,
            Format.Builder().setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION).setCodecs("dvhe.07.06").build(),
            C.FORMAT_HANDLED,
            false,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
        )
        val decision = resolvePlayerDecoderRecovery(
            error = p7ConvEx,
            currentVideoCodecLabel = "DV P7.6",
            usePreferFfmpeg = false,
            retriedWithFfmpegFallback = false,
            retriedWithDvFallback = false,
            forceDvFallback = false,
            excludedVideoDecoders = emptySet(),
            sourceDvProfileHint = "7.6",
            canTryDvP81Fallback = false,
        )
        assertEquals(PlayerRecoveryAction.FALLBACK_DOLBY_VISION_TO_BASE, decision.action)
        assertEquals("P7 转 P8.1 转换失败", decision.dvFallbackReason)

        // Auto-downgraded P8.1 HUD summary under NATIVE mode
        assertEquals(
            "自动降级 P8.1（已剥离 FEL 增强层）",
            DolbyVisionRuntimeState(
                configuredMode = DolbyVisionCompatMode.NATIVE,
                activePath = ActiveDvOutputPath.CONVERTED_P81,
                elType = DetectedDvElType.FEL,
            ).formatHudSummary(),
        )
    }

    @Test
    fun vendorDolbyMimeAliasesStayConsistentBetweenConfigureAndQueueDecisions() {
        val dvCodecs = listOf(
            "OMX.MS.HEVCDV.Decoder" to "video/hevcdv",
            "OMX.RTK.video.decoder" to "video/dv_hevc",
            "OMX.realtek.video.decoder.tunneled" to "video/dv_hevc",
            "c2.android.dolby-vision.decoder" to MimeTypes.VIDEO_DOLBY_VISION,
        )
        dvCodecs.forEach { (name, codecMime) ->
            val info = MediaCodecInfo.newInstance(
                name, MimeTypes.VIDEO_DOLBY_VISION, codecMime, null, true, false, true, false, false,
            )
            assertTrue("$name should be recognized as DV mime", isDolbyVisionMimeType(info.codecMimeType))
            assertFalse(
                "$name should keep DV sampleMimeType during configure",
                shouldStripDolbyVisionMimeForCodec(MimeTypes.VIDEO_DOLBY_VISION, info.codecMimeType, info.mimeType),
            )
            assertEquals(
                BitstreamRewriteAction.CONVERT_P7_TO_P81,
                resolveDvInputBufferRewriteAction(true, true, info.codecMimeType, ActiveDvOutputPath.CONVERTED_P81),
            )
            assertEquals(
                BitstreamRewriteAction.CONVERT_P7_TO_P81,
                resolveDvInputBufferRewriteAction(true, true, info.mimeType, ActiveDvOutputPath.CONVERTED_P81),
            )
        }

        // Plain HEVC / AVC fallback still strips DV profile and rewrites to HDR10
        listOf(MimeTypes.VIDEO_H265, MimeTypes.VIDEO_H264).forEach { plainMime ->
            assertFalse(isDolbyVisionMimeType(plainMime))
            assertTrue(shouldStripDolbyVisionMimeForCodec(MimeTypes.VIDEO_DOLBY_VISION, plainMime, plainMime))
            assertEquals(
                BitstreamRewriteAction.STRIP_TO_HDR10,
                resolveDvInputBufferRewriteAction(true, true, plainMime, ActiveDvOutputPath.CONVERTED_P81),
            )
        }
    }

    @Test
    fun hdr10FallbackColorInfoBackfillsMissingColorOnP7AndP81WithoutTouchingValidOrNonHdr10() {
        val p7NoColor = Format.Builder()
            .setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION)
            .setCodecs("dvhe.07.06")
            .setWidth(3840)
            .setHeight(2160)
            .build()

        // Missing container ColorInfo on P7 MKV -> backfilled across NATIVE / P8.1 / HDR10 / fallback
        listOf(
            rewriteFormatForDvCompat(p7NoColor, DolbyVisionCompatMode.NATIVE, forceDvFallback = false, libDoviAvailable = true).first,
            rewriteFormatForDvCompat(p7NoColor, DolbyVisionCompatMode.CONVERT_P81, forceDvFallback = false, libDoviAvailable = true).first,
            rewriteFormatForDvCompat(p7NoColor, DolbyVisionCompatMode.CONVERT_HDR10, forceDvFallback = false, libDoviAvailable = true).first,
            rewriteFormatForDvCompat(p7NoColor, DolbyVisionCompatMode.NATIVE, forceDvFallback = true, libDoviAvailable = true).first,
        ).forEach { fmt ->
            val ci = fmt.colorInfo!!
            assertEquals(C.COLOR_SPACE_BT2020, ci.colorSpace)
            assertEquals(C.COLOR_RANGE_LIMITED, ci.colorRange)
            assertEquals(C.COLOR_TRANSFER_ST2084, ci.colorTransfer)
            assertEquals(10, ci.lumaBitdepth)
            assertEquals(10, ci.chromaBitdepth)
        }

        // Partial ColorInfo (e.g. hdrStaticInfo present but transfer/space unset) preserves hdrStaticInfo
        val staticBytes = byteArrayOf(0x00, 0x01, 0x02, 0x03)
        val partialColor = ColorInfo.Builder().setHdrStaticInfo(staticBytes).build()
        val p7Partial = p7NoColor.buildUpon().setColorInfo(partialColor).build()
        val filledPartial = ensureHdr10FallbackColorInfo(p7Partial).colorInfo!!
        assertEquals(C.COLOR_SPACE_BT2020, filledPartial.colorSpace)
        assertEquals(C.COLOR_TRANSFER_ST2084, filledPartial.colorTransfer)
        assertArrayEquals(staticBytes, filledPartial.hdrStaticInfo)

        // Explicit P8.1 hint with null ColorInfo also backfills BT.2020 PQ
        val p8NoColor = p7NoColor.buildUpon().setCodecs("dvhe.08.06").build()
        val p81Filled = rewriteFormatForDvCompat(
            p8NoColor,
            DolbyVisionCompatMode.NATIVE,
            forceDvFallback = false,
            libDoviAvailable = true,
            sourceDvProfileHint = "8.1",
        ).first
        assertEquals(C.COLOR_TRANSFER_ST2084, p81Filled.colorInfo?.colorTransfer)

        // P5, P8.4 (HLG), P8.2 (SDR), ambiguous P8 without 8.1 hint, and AVC DV are left untouched
        val p5NoColor = p7NoColor.buildUpon().setCodecs("dvhe.05.06").build()
        assertNull(rewriteFormatForDvCompat(p5NoColor, DolbyVisionCompatMode.NATIVE, false, true).first.colorInfo)
        assertNull(rewriteFormatForDvCompat(p8NoColor, DolbyVisionCompatMode.NATIVE, false, true, sourceDvProfileHint = "8.4").first.colorInfo)
        assertNull(rewriteFormatForDvCompat(p8NoColor, DolbyVisionCompatMode.NATIVE, false, true, sourceDvProfileHint = "8.2").first.colorInfo)
        assertNull(rewriteFormatForDvCompat(p8NoColor, DolbyVisionCompatMode.NATIVE, false, true).first.colorInfo)
        val avcDv = p7NoColor.buildUpon().setCodecs("dvav.09.01").build()
        assertNull(rewriteFormatForDvCompat(avcDv, DolbyVisionCompatMode.NATIVE, true, true).first.colorInfo)
    }

    @Test
    fun proactiveP7ToP81PromotionTriggersOnlyWhenDecoderDeclaresP8WithoutP7() {
        val p7Format = Format.Builder()
            .setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION)
            .setCodecs("dvhe.07.06")
            .build()
        val p8Profile = android.media.MediaCodecInfo.CodecProfileLevel.DolbyVisionProfileDvheSt
        val p7Profile = android.media.MediaCodecInfo.CodecProfileLevel.DolbyVisionProfileDvheDtb
        val p5Profile = android.media.MediaCodecInfo.CodecProfileLevel.DolbyVisionProfileDvheStn

        // Amlogic 5X case: declares P5 + P8, no P7 -> proactively promote to P8.1 under NATIVE
        assertTrue(
            shouldProactivelyPromoteP7ToP81(
                dvCompatMode = DolbyVisionCompatMode.NATIVE,
                forceDvP81Fallback = false,
                forceDvFallback = false,
                libDoviAvailable = true,
                format = p7Format,
                sourceDvProfileHint = "7.6",
                declaredDvProfiles = listOf(p5Profile, p8Profile),
            ),
        )

        // Decoder declares P7 support -> keep NATIVE
        assertFalse(
            shouldProactivelyPromoteP7ToP81(
                dvCompatMode = DolbyVisionCompatMode.NATIVE,
                forceDvP81Fallback = false,
                forceDvFallback = false,
                libDoviAvailable = true,
                format = p7Format,
                sourceDvProfileHint = "7.6",
                declaredDvProfiles = listOf(p5Profile, p7Profile, p8Profile),
            ),
        )

        // Unknown / empty profileLevels -> never guess, keep NATIVE
        assertFalse(
            shouldProactivelyPromoteP7ToP81(
                dvCompatMode = DolbyVisionCompatMode.NATIVE,
                forceDvP81Fallback = false,
                forceDvFallback = false,
                libDoviAvailable = true,
                format = p7Format,
                sourceDvProfileHint = "7.6",
                declaredDvProfiles = emptyList(),
            ),
        )

        // libdovi unavailable, non-NATIVE, already in fallback, or non-P7 -> false
        assertFalse(shouldProactivelyPromoteP7ToP81(DolbyVisionCompatMode.NATIVE, false, false, false, p7Format, "7.6", listOf(p8Profile)))
        assertFalse(shouldProactivelyPromoteP7ToP81(DolbyVisionCompatMode.CONVERT_HDR10, false, false, true, p7Format, "7.6", listOf(p8Profile)))
        assertFalse(shouldProactivelyPromoteP7ToP81(DolbyVisionCompatMode.NATIVE, true, false, true, p7Format, "7.6", listOf(p8Profile)))
        assertFalse(shouldProactivelyPromoteP7ToP81(DolbyVisionCompatMode.NATIVE, false, true, true, p7Format, "7.6", listOf(p8Profile)))
        val p8Format = p7Format.buildUpon().setCodecs("dvhe.08.06").build()
        assertFalse(shouldProactivelyPromoteP7ToP81(DolbyVisionCompatMode.NATIVE, false, false, true, p8Format, "8.1", listOf(p8Profile)))
    }
}
