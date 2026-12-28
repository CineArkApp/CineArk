package app.cineark.tv.feature.player.audio

import android.media.AudioFormat
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Iec61937FormatResolverTest {

    @Test
    fun resolvesDtsHdAs192kHz8ChWithTargetDtshdRate() {
        val spec = Iec61937FormatResolver.resolveIec61937Spec(MimeTypes.AUDIO_DTS_HD, 48_000, 8)
        assertNotNull(spec)
        spec!!
        assertEquals(C.ENCODING_DTS_HD, spec.sourceEncoding)
        assertEquals(48_000, spec.sourceSampleRate)
        assertEquals(AudioFormat.CHANNEL_OUT_7POINT1_SURROUND, spec.sourceChannelMask)
        assertEquals(SpdifCodecId.DTS_HD, spec.codecId)
        assertEquals(192_000, spec.carrierSampleRate)
        assertEquals(AudioFormat.CHANNEL_OUT_7POINT1_SURROUND, spec.carrierChannelMask)
        assertEquals(8, spec.carrierChannelCount)
        assertTrue(spec.isHighBitrate)
        assertEquals(768_000, spec.dtshdRate)
        assertFalse(spec.splitTrueHdAccessUnits)
        assertEquals("HBR 192kHz 8ch", spec.carrierLabel)
    }

    @Test
    fun resolvesTrueHdAs192kHz8ChWithAccessUnitSplitting() {
        val spec = Iec61937FormatResolver.resolveIec61937Spec(MimeTypes.AUDIO_TRUEHD, 48_000, 8)
        assertNotNull(spec)
        spec!!
        assertEquals(C.ENCODING_DOLBY_TRUEHD, spec.sourceEncoding)
        assertEquals(SpdifCodecId.TRUEHD, spec.codecId)
        assertEquals(192_000, spec.carrierSampleRate)
        assertEquals(AudioFormat.CHANNEL_OUT_7POINT1_SURROUND, spec.carrierChannelMask)
        assertEquals(8, spec.carrierChannelCount)
        assertTrue(spec.isHighBitrate)
        assertEquals(0, spec.dtshdRate)
        assertTrue(spec.splitTrueHdAccessUnits)
    }

    @Test
    fun resolvesEac3AndJocAtFourTimesSampleRateOverStereo() {
        val eac3 = Iec61937FormatResolver.resolveIec61937Spec(MimeTypes.AUDIO_E_AC3, 48_000, 6)!!
        assertEquals(C.ENCODING_E_AC3, eac3.sourceEncoding)
        assertEquals(SpdifCodecId.EAC3, eac3.codecId)
        assertEquals(192_000, eac3.carrierSampleRate)
        assertEquals(AudioFormat.CHANNEL_OUT_STEREO, eac3.carrierChannelMask)
        assertEquals(2, eac3.carrierChannelCount)
        assertFalse(eac3.isHighBitrate)

        val joc = Iec61937FormatResolver.resolveIec61937Spec(MimeTypes.AUDIO_E_AC3_JOC, 32_000, 6)!!
        assertEquals(C.ENCODING_E_AC3_JOC, joc.sourceEncoding)
        assertEquals(128_000, joc.carrierSampleRate)
        assertEquals(2, joc.carrierChannelCount)
    }

    @Test
    fun resolvesAc3AndDtsAtSourceRateOverStereo() {
        val ac3 = Iec61937FormatResolver.resolveIec61937Spec(MimeTypes.AUDIO_AC3, 48_000, 6)!!
        assertEquals(C.ENCODING_AC3, ac3.sourceEncoding)
        assertEquals(SpdifCodecId.AC3, ac3.codecId)
        assertEquals(48_000, ac3.carrierSampleRate)
        assertEquals(AudioFormat.CHANNEL_OUT_STEREO, ac3.carrierChannelMask)
        assertFalse(ac3.isHighBitrate)

        val dts = Iec61937FormatResolver.resolveIec61937Spec(MimeTypes.AUDIO_DTS, 44_100, 6)!!
        assertEquals(C.ENCODING_DTS, dts.sourceEncoding)
        assertEquals(SpdifCodecId.DTS, dts.codecId)
        assertEquals(44_100, dts.carrierSampleRate)
        assertEquals(AudioFormat.CHANNEL_OUT_STEREO, dts.carrierChannelMask)
        assertFalse(dts.isHighBitrate)
    }

    @Test
    fun rejectsNonPassthroughCodecs() {
        assertNull(Iec61937FormatResolver.resolveIec61937Spec(MimeTypes.AUDIO_AAC, 48_000, 2))
        assertNull(Iec61937FormatResolver.resolveIec61937Spec(MimeTypes.AUDIO_FLAC, 48_000, 6))
        assertNull(Iec61937FormatResolver.resolveIec61937Spec(MimeTypes.AUDIO_OPUS, 48_000, 6))
        assertNull(Iec61937FormatResolver.resolveIec61937Spec(MimeTypes.AUDIO_RAW, 48_000, 2))
        assertNull(Iec61937FormatResolver.resolveIec61937Spec(null, 48_000, 2))
    }

    @Test
    fun computesAlignedAndBoundedCarrierBufferSizes() {
        assertNull(Iec61937FormatResolver.computeCarrierBufferSizeBytes(0, 8, true))
        assertNull(Iec61937FormatResolver.computeCarrierBufferSizeBytes(-1, 2, false))

        // HBR floor = 128KB, aligned to 16 bytes
        val hbrFloor = Iec61937FormatResolver.computeCarrierBufferSizeBytes(4_096, 8, true)!!
        assertEquals(131_072, hbrFloor)
        assertEquals(0, hbrFloor % 16)

        // HBR cap = 512KB when scaled value exceeds cap
        val hbrCapped = Iec61937FormatResolver.computeCarrierBufferSizeBytes(200_000, 8, true)!!
        assertEquals(524_288, hbrCapped)
        assertEquals(0, hbrCapped % 16)

        // Standard floor = 32KB, cap = 256KB, aligned to 4 bytes
        val stdFloor = Iec61937FormatResolver.computeCarrierBufferSizeBytes(2_000, 2, false)!!
        assertEquals(32_768, stdFloor)
        assertEquals(0, stdFloor % 4)

        val stdScaled = Iec61937FormatResolver.computeCarrierBufferSizeBytes(10_001, 2, false)!!
        assertEquals(40_004, stdScaled)
        assertEquals(0, stdScaled % 4)
    }

    @Test
    fun splitsSixteenConcatenatedTrueHdAccessUnits() {
        val auSizes = List(16) { idx -> 20 + (idx % 4) * 4 } // all even, >= 4 bytes
        val chunk = ByteArray(auSizes.sum())
        var cursor = 0
        for (size in auSizes) {
            val words = size / 2
            chunk[cursor] = (0xA0 or ((words ushr 8) and 0x0F)).toByte() // upper nibble ignored
            chunk[cursor + 1] = (words and 0xFF).toByte()
            cursor += size
        }

        val ranges = Iec61937FormatResolver.splitTrueHdAccessUnits(chunk, 0, chunk.size)
        assertEquals(16, ranges.size)
        assertEquals(auSizes, ranges.map { it.last - it.first + 1 })
        assertEquals(0, ranges.first().first)
        assertEquals(chunk.size - 1, ranges.last().last)
    }

    @Test
    fun handlesSingleInvalidAndTruncatedTrueHdBuffersSafely() {
        val single = byteArrayOf(0x00, 0x06, 0x11, 0x22, 0x33, 0x44, 0x55, 0x66, 0x77, 0x88.toByte(), 0x99.toByte(), 0xAA.toByte())
        val singleRanges = Iec61937FormatResolver.splitTrueHdAccessUnits(single, 0, single.size)
        assertEquals(listOf(0 until 12), singleRanges)

        val invalidHeader = byteArrayOf(0x00, 0x01, 0x02, 0x03, 0x04, 0x05) // auBytes = 2 (< 4)
        val invalidRanges = Iec61937FormatResolver.splitTrueHdAccessUnits(invalidHeader, 0, invalidHeader.size)
        assertEquals(listOf(0 until 6), invalidRanges)

        val truncatedSecond = byteArrayOf(
            0x00, 0x04, 0x01, 0x02, 0x03, 0x04, 0x05, 0x06, // valid 8-byte AU
            0x00, 0x10, 0xAA.toByte(), 0xBB.toByte(),       // claims 32 bytes, only 4 remain
        )
        val truncatedRanges = Iec61937FormatResolver.splitTrueHdAccessUnits(truncatedSecond, 0, truncatedSecond.size)
        assertEquals(listOf(0 until 8, 8 until 12), truncatedRanges)
    }

    @Test
    fun detectsTrueHdAndMlpMajorSyncAccessUnitsAtArbitraryOffsets() {
        val trueHdMajor = ByteArray(16).apply {
            this[0] = 0x00
            this[1] = 0x08 // 16 bytes
            this[4] = 0xF8.toByte()
            this[5] = 0x72
            this[6] = 0x6F
            this[7] = 0xBA.toByte()
        }
        val mlpMajor = trueHdMajor.copyOf().apply { this[7] = 0xBB.toByte() }
        val minorAu = ByteArray(16).apply {
            this[0] = 0x00
            this[1] = 0x08
            this[4] = 0x12
            this[5] = 0x34
            this[6] = 0x56
            this[7] = 0x78
        }

        assertTrue(Iec61937FormatResolver.isTrueHdMajorSyncAccessUnit(trueHdMajor, 0, trueHdMajor.size))
        assertTrue(Iec61937FormatResolver.isTrueHdMajorSyncAccessUnit(mlpMajor, 0, mlpMajor.size))
        assertFalse(Iec61937FormatResolver.isTrueHdMajorSyncAccessUnit(minorAu, 0, minorAu.size))
        assertFalse(Iec61937FormatResolver.isTrueHdMajorSyncAccessUnit(trueHdMajor, 0, 8)) // < 10 bytes
        assertFalse(Iec61937FormatResolver.isTrueHdMajorSyncAccessUnit(trueHdMajor, -1, 16))
        assertFalse(Iec61937FormatResolver.isTrueHdMajorSyncAccessUnit(trueHdMajor, 4, 16))

        val combined = minorAu + trueHdMajor
        assertFalse(Iec61937FormatResolver.isTrueHdMajorSyncAccessUnit(combined, 0, 16))
        assertTrue(Iec61937FormatResolver.isTrueHdMajorSyncAccessUnit(combined, 16, 16))
    }
}
