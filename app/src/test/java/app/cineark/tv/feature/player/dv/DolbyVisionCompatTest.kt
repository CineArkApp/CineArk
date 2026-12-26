package app.cineark.tv.feature.player.dv

import androidx.media3.common.ColorInfo
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.settings.DolbyVisionCompatMode
import app.cineark.tv.feature.player.PlayerMediaStats
import app.cineark.tv.feature.player.formatHudVideoCodec
import app.cineark.tv.feature.player.resolveDvInputBufferRewriteAction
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
        val (fbP5, _) = rewriteFormatForDvCompat(p5Input, DolbyVisionCompatMode.NATIVE, forceDvFallback = true, libDoviAvailable = true)
        assertEquals(MimeTypes.VIDEO_H265, fbP5.sampleMimeType)
        assertNull(fbP5.codecs)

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
        assertFalse(rewriter.rewriteFlippedAnnexBBuffer(passBuf, BitstreamRewriteAction.PASS_THROUGH))
        assertArrayEquals(frame, readFlipped(passBuf))

        // STRIP_TO_HDR10 removes all NAL 63 and NAL 62 while preserving BL NALUs verbatim
        val stripBuf = flipToDirectBuffer(frame)
        assertTrue(rewriter.rewriteFlippedAnnexBBuffer(stripBuf, BitstreamRewriteAction.STRIP_TO_HDR10))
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
            assertTrue(rewriter.rewriteFlippedAnnexBBuffer(buf, BitstreamRewriteAction.CONVERT_P7_TO_P81))
            assertEquals(DetectedDvElType.MEL, inspected?.elType)
            assertArrayEquals(concat(bl, replacement, tail), readFlipped(buf))
        }
    }

    @Test
    fun bitstreamRewriterGuardsNonP7MissingRpuMalformedTailAndTightCapacity() {
        val bl = nalu(19, byteArrayOf(0x01, 0x02))
        val el = nalu(63, byteArrayOf(0x03, 0x04))
        val rpu = nalu(62, byteArrayOf(0x05, 0x06))

        // First RPU reports Profile 8 -> abort untouched and skip future frames
        val p8Frame = concat(bl, el, rpu)
        val nonP7Conv = FakeRpuConverter(inspectResult = ParsedRpuFrameInfo(8, DetectedDvElType.NONE, false))
        val nonP7Rewriter = DolbyVisionBitstreamRewriter(nonP7Conv)
        val p8Buf = flipToDirectBuffer(p8Frame)
        assertFalse(nonP7Rewriter.rewriteFlippedAnnexBBuffer(p8Buf, BitstreamRewriteAction.CONVERT_P7_TO_P81))
        assertArrayEquals(p8Frame, readFlipped(p8Buf))
        assertFalse(nonP7Rewriter.rewriteFlippedAnnexBBuffer(p8Buf, BitstreamRewriteAction.CONVERT_P7_TO_P81))
        assertEquals(1, nonP7Conv.inspectCalls)

        // Frame without RPU/EL -> false, no exception
        val plainBuf = flipToDirectBuffer(bl)
        assertFalse(nonP7Rewriter.rewriteFlippedAnnexBBuffer(plainBuf, BitstreamRewriteAction.STRIP_TO_HDR10))

        // Malformed trailing start code 00 00 01 -> safe, no exception
        val malformed = concat(bl, byteArrayOf(0x00, 0x00, 0x01))
        val malformedBuf = flipToDirectBuffer(malformed)
        assertFalse(DolbyVisionBitstreamRewriter(FakeRpuConverter()).rewriteFlippedAnnexBBuffer(malformedBuf, BitstreamRewriteAction.CONVERT_P7_TO_P81))

        // Tight capacity when replacement grows -> aborts safely leaving original frame intact
        val growConv = FakeRpuConverter(convertFn = { nalu(62, ByteArray(128) { 0x42 }) })
        val tightBuf = flipToDirectBuffer(concat(bl, rpu), extraHeadroom = 0)
        assertFalse(DolbyVisionBitstreamRewriter(growConv).rewriteFlippedAnnexBBuffer(tightBuf, BitstreamRewriteAction.CONVERT_P7_TO_P81))
        assertArrayEquals(concat(bl, rpu), readFlipped(tightBuf))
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
}
