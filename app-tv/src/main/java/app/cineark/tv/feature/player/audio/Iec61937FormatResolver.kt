package app.cineark.tv.feature.player.audio

import android.media.AudioFormat
import androidx.media3.common.C
import androidx.media3.common.MimeTypes

/** 与 `native/ffmpeg-spdif/jni/spdif_jni.cpp` 严格对应的编码 ID。 */
internal enum class SpdifCodecId(val nativeId: Int) {
    AC3(1),
    EAC3(2),
    DTS(3),
    DTS_HD(4),
    TRUEHD(5),
}

/**
 * IEC61937 承载流参数：
 * - [sourceEncoding] / [sourceSampleRate] / [sourceChannelMask] 返回给 Media3 `DefaultAudioSink`
 *   （规避 Media3 1.9.3 不支持 `ENCODING_IEC61937 (13)` 及错误时钟换算的缺陷）；
 * - [carrierSampleRate] / [carrierChannelMask] / [carrierChannelCount] 用于创建底层 `AudioTrack`
 *   并换算实际播放头时间。
 */
internal data class Iec61937StreamSpec(
    val sourceMimeType: String,
    val sourceEncoding: Int,
    val sourceSampleRate: Int,
    val sourceChannelMask: Int,
    val codecId: SpdifCodecId,
    val carrierSampleRate: Int,
    val carrierChannelMask: Int,
    val carrierChannelCount: Int,
    val isHighBitrate: Boolean,
    val dtshdRate: Int,
    val splitTrueHdAccessUnits: Boolean,
    val carrierLabel: String,
)

internal object Iec61937FormatResolver {
    const val ENCODING_IEC61937 = 13
    const val HBR_SAMPLE_RATE_HZ = 192_000
    const val DTS_HD_TARGET_RATE = 768_000

    private const val HBR_MIN_BUFFER_BYTES = 131_072
    private const val HBR_MAX_BUFFER_BYTES = 524_288
    private const val STANDARD_MIN_BUFFER_BYTES = 32_768
    private const val STANDARD_MAX_BUFFER_BYTES = 262_144

    fun resolveIec61937Spec(
        mimeType: String?,
        sampleRate: Int,
        channelCount: Int,
    ): Iec61937StreamSpec? {
        val normalizedMime = mimeType?.trim()?.lowercase() ?: return null
        val srcRate = if (sampleRate > 0) sampleRate else 48_000
        val srcChannelMask = resolveSourceChannelMask(channelCount)

        return when (normalizedMime) {
            MimeTypes.AUDIO_DTS_HD -> Iec61937StreamSpec(
                sourceMimeType = normalizedMime,
                sourceEncoding = C.ENCODING_DTS_HD,
                sourceSampleRate = srcRate,
                sourceChannelMask = srcChannelMask,
                codecId = SpdifCodecId.DTS_HD,
                carrierSampleRate = HBR_SAMPLE_RATE_HZ,
                carrierChannelMask = AudioFormat.CHANNEL_OUT_7POINT1_SURROUND,
                carrierChannelCount = 8,
                isHighBitrate = true,
                dtshdRate = DTS_HD_TARGET_RATE,
                splitTrueHdAccessUnits = false,
                carrierLabel = "HBR 192kHz 8ch",
            )
            MimeTypes.AUDIO_TRUEHD -> Iec61937StreamSpec(
                sourceMimeType = normalizedMime,
                sourceEncoding = C.ENCODING_DOLBY_TRUEHD,
                sourceSampleRate = srcRate,
                sourceChannelMask = srcChannelMask,
                codecId = SpdifCodecId.TRUEHD,
                carrierSampleRate = HBR_SAMPLE_RATE_HZ,
                carrierChannelMask = AudioFormat.CHANNEL_OUT_7POINT1_SURROUND,
                carrierChannelCount = 8,
                isHighBitrate = true,
                dtshdRate = 0,
                splitTrueHdAccessUnits = true,
                carrierLabel = "HBR 192kHz 8ch",
            )
            MimeTypes.AUDIO_E_AC3 -> {
                val carrierRate = (srcRate * 4).coerceIn(128_000, HBR_SAMPLE_RATE_HZ)
                Iec61937StreamSpec(
                    sourceMimeType = normalizedMime,
                    sourceEncoding = C.ENCODING_E_AC3,
                    sourceSampleRate = srcRate,
                    sourceChannelMask = srcChannelMask,
                    codecId = SpdifCodecId.EAC3,
                    carrierSampleRate = carrierRate,
                    carrierChannelMask = AudioFormat.CHANNEL_OUT_STEREO,
                    carrierChannelCount = 2,
                    isHighBitrate = false,
                    dtshdRate = 0,
                    splitTrueHdAccessUnits = false,
                    carrierLabel = "${carrierRate / 1000}kHz 2ch",
                )
            }
            MimeTypes.AUDIO_E_AC3_JOC -> {
                val carrierRate = (srcRate * 4).coerceIn(128_000, HBR_SAMPLE_RATE_HZ)
                Iec61937StreamSpec(
                    sourceMimeType = normalizedMime,
                    sourceEncoding = C.ENCODING_E_AC3_JOC,
                    sourceSampleRate = srcRate,
                    sourceChannelMask = srcChannelMask,
                    codecId = SpdifCodecId.EAC3,
                    carrierSampleRate = carrierRate,
                    carrierChannelMask = AudioFormat.CHANNEL_OUT_STEREO,
                    carrierChannelCount = 2,
                    isHighBitrate = false,
                    dtshdRate = 0,
                    splitTrueHdAccessUnits = false,
                    carrierLabel = "${carrierRate / 1000}kHz 2ch",
                )
            }
            MimeTypes.AUDIO_AC3 -> Iec61937StreamSpec(
                sourceMimeType = normalizedMime,
                sourceEncoding = C.ENCODING_AC3,
                sourceSampleRate = srcRate,
                sourceChannelMask = srcChannelMask,
                codecId = SpdifCodecId.AC3,
                carrierSampleRate = srcRate,
                carrierChannelMask = AudioFormat.CHANNEL_OUT_STEREO,
                carrierChannelCount = 2,
                isHighBitrate = false,
                dtshdRate = 0,
                splitTrueHdAccessUnits = false,
                carrierLabel = "${srcRate / 1000}kHz 2ch",
            )
            MimeTypes.AUDIO_DTS -> Iec61937StreamSpec(
                sourceMimeType = normalizedMime,
                sourceEncoding = C.ENCODING_DTS,
                sourceSampleRate = srcRate,
                sourceChannelMask = srcChannelMask,
                codecId = SpdifCodecId.DTS,
                carrierSampleRate = srcRate,
                carrierChannelMask = AudioFormat.CHANNEL_OUT_STEREO,
                carrierChannelCount = 2,
                isHighBitrate = false,
                dtshdRate = 0,
                splitTrueHdAccessUnits = false,
                carrierLabel = "${srcRate / 1000}kHz 2ch",
            )
            else -> null
        }
    }

    internal fun resolveSourceChannelMask(channelCount: Int): Int = when {
        channelCount >= 8 -> AudioFormat.CHANNEL_OUT_7POINT1_SURROUND
        channelCount >= 6 -> AudioFormat.CHANNEL_OUT_5POINT1
        else -> AudioFormat.CHANNEL_OUT_STEREO
    }

    /**
     * 计算安全的 IEC61937 `AudioTrack` 缓冲字节数：
     * - 至少 4 倍 `minBufferBytes` 并设保守上下限，避免 RK3588 等盒子报 `status=-12`；
     * - 严格按 `carrierChannelCount * 2` 字节帧边界向上取整对齐。
     */
    fun computeCarrierBufferSizeBytes(
        minBufferBytes: Int,
        carrierChannelCount: Int,
        isHighBitrate: Boolean,
    ): Int? {
        if (minBufferBytes <= 0 || carrierChannelCount <= 0) return null
        val frameSize = carrierChannelCount * 2
        val targetMin = if (isHighBitrate) HBR_MIN_BUFFER_BYTES else STANDARD_MIN_BUFFER_BYTES
        val targetMax = if (isHighBitrate) HBR_MAX_BUFFER_BYTES else STANDARD_MAX_BUFFER_BYTES
        val scaled = if (minBufferBytes > targetMax / 4) targetMax else minBufferBytes * 4
        val clamped = maxOf(scaled.coerceIn(targetMin, targetMax), minBufferBytes)
        val remainder = clamped % frameSize
        return if (remainder == 0) clamped else clamped + (frameSize - remainder)
    }

    /**
     * 判断单个 TrueHD/MLP Access Unit 是否携带 Major Sync 头：
     * 规范位于 AU 偏移 4..7 字节，值为 `0xF8 0x72 0x6F 0xBA`（TrueHD）或 `0xBB`（MLP），
     * 且至少 10 字节以包含采样率/每帧采样数字段（对齐 Media3 `Ac3Util` 与 FFmpeg `spdifenc.c`）。
     */
    fun isTrueHdMajorSyncAccessUnit(
        data: ByteArray,
        offset: Int,
        length: Int,
    ): Boolean {
        if (offset < 0 || length < 10 || offset > data.size || length > data.size - offset) {
            return false
        }
        return (data[offset + 4].toInt() and 0xFF) == 0xF8 &&
            (data[offset + 5].toInt() and 0xFF) == 0x72 &&
            (data[offset + 6].toInt() and 0xFF) == 0x6F &&
            ((data[offset + 7].toInt() and 0xFE) == 0xBA)
    }

    /**
     * 将 Media3 `TrueHdSampleRechunker` 拼接的 16-AU 块拆分为独立 TrueHD Access Unit。
     * 每个 AU 首 2 字节的低 12 位为以 16-bit word 计数的帧长度（`* 2` 为字节数）。
     */
    fun splitTrueHdAccessUnits(
        data: ByteArray,
        offset: Int,
        length: Int,
    ): List<IntRange> {
        if (offset < 0 || length <= 0 || offset > data.size || length > data.size - offset) {
            return emptyList()
        }
        val ranges = ArrayList<IntRange>(16)
        forEachTrueHdAccessUnit(data, offset, length) { auOffset, auLen ->
            ranges.add(auOffset until (auOffset + auLen))
        }
        return ranges
    }

    inline fun forEachTrueHdAccessUnit(
        data: ByteArray,
        offset: Int,
        length: Int,
        onAccessUnit: (auOffset: Int, auLength: Int) -> Unit,
    ) {
        if (offset < 0 || length <= 0 || offset > data.size || length > data.size - offset) {
            return
        }
        val end = offset + length
        var pos = offset
        while (pos < end) {
            if (end - pos < 4) {
                onAccessUnit(pos, end - pos)
                break
            }
            val auBytes = (((data[pos].toInt() and 0x0F) shl 8) or (data[pos + 1].toInt() and 0xFF)) * 2
            if (auBytes < 4 || pos + auBytes > end) {
                // Header invalid or truncated: forward the remaining slice once without looping.
                onAccessUnit(pos, end - pos)
                break
            }
            onAccessUnit(pos, auBytes)
            pos += auBytes
        }
    }
}
