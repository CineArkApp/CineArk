package app.cineark.tv.feature.player.audio

/**
 * 面向 IEC61937 承载流的播放头时间跟踪器（纯 Kotlin，可 JVM 单测）：
 * - 按 **`carrierSampleRate`**（如 HBR 192kHz）而非源采样率（48kHz）换算微秒；
 * - 处理 32-bit 无符号 `playbackHeadPosition` 回绕；
 * - 周期性校验并融合 `AudioTimestamp`，单调钳制不超过已写入承载帧数；
 * - 检测播放中长时间不推进的 stalled 状态。
 */
internal class Iec61937PositionTracker(
    private val carrierSampleRate: Int,
    private val carrierFrameSize: Int,
    private val nanoTimeProvider: () -> Long = System::nanoTime,
) {
    private var writtenCarrierBytes: Long = 0L
    private var lastRawHead: Long = 0L
    private var rawHeadWrapCount: Long = 0L
    private var lastPolledTimestampNs: Long = Long.MIN_VALUE
    private var calibratedFramePosition: Long = -1L
    private var calibratedNanoTime: Long = Long.MIN_VALUE
    private var lastProgressHeadFrames: Long = -1L
    private var lastProgressChangeNs: Long = Long.MIN_VALUE

    fun onBytesWritten(bytesWritten: Int) {
        if (bytesWritten > 0) {
            writtenCarrierBytes += bytesWritten.toLong()
        }
    }

    fun getWrittenFrames(): Long {
        if (carrierFrameSize <= 0) return 0L
        return writtenCarrierBytes / carrierFrameSize.toLong()
    }

    fun hasPendingData(playbackHeadPosition: Int): Boolean {
        val headFrames = unwrapPlaybackHead(playbackHeadPosition)
        return getWrittenFrames() > headFrames
    }

    fun getPositionUs(
        playbackHeadPosition: Int,
        isPlaying: Boolean,
        sampleTimestamp: ((outFramePos: LongArray, outNanoTime: LongArray) -> Boolean)? = null,
    ): Long {
        if (carrierSampleRate <= 0) return 0L
        val nowNs = nanoTimeProvider()
        val headFrames = unwrapPlaybackHead(playbackHeadPosition)
        val writtenFrames = getWrittenFrames()

        if (headFrames != lastProgressHeadFrames) {
            lastProgressHeadFrames = headFrames
            lastProgressChangeNs = nowNs
        } else if (lastProgressChangeNs == Long.MIN_VALUE) {
            lastProgressChangeNs = nowNs
        }

        if (isPlaying && sampleTimestamp != null &&
            (lastPolledTimestampNs == Long.MIN_VALUE || nowNs - lastPolledTimestampNs >= TIMESTAMP_POLL_INTERVAL_NS)
        ) {
            lastPolledTimestampNs = nowNs
            val frameOut = LongArray(1)
            val nanoOut = LongArray(1)
            if (sampleTimestamp(frameOut, nanoOut)) {
                val tsFrame = frameOut[0]
                val tsNano = nanoOut[0]
                val ageNs = nowNs - tsNano
                if (tsFrame >= 0L && tsFrame <= writtenFrames + carrierSampleRate && ageNs in 0L..MAX_TIMESTAMP_AGE_NS) {
                    calibratedFramePosition = tsFrame
                    calibratedNanoTime = tsNano
                } else {
                    calibratedFramePosition = -1L
                }
            }
        }

        val estimatedFrames = if (isPlaying && calibratedFramePosition >= 0L && calibratedNanoTime != Long.MIN_VALUE) {
            val deltaNs = (nowNs - calibratedNanoTime).coerceAtLeast(0L)
            val deltaFrames = (deltaNs * carrierSampleRate.toLong()) / NANOS_PER_SECOND
            maxOf(headFrames, calibratedFramePosition + deltaFrames)
        } else {
            headFrames
        }

        val clampedFrames = estimatedFrames.coerceIn(0L, writtenFrames)
        return (clampedFrames * MICROS_PER_SECOND) / carrierSampleRate.toLong()
    }

    fun isStalled(playbackHeadPosition: Int, isPlaying: Boolean): Boolean {
        if (!isPlaying) return false
        val writtenFrames = getWrittenFrames()
        if (writtenFrames <= 0L) return false
        val headFrames = unwrapPlaybackHead(playbackHeadPosition)
        if (headFrames >= writtenFrames) return false
        val nowNs = nanoTimeProvider()
        if (headFrames != lastProgressHeadFrames) {
            lastProgressHeadFrames = headFrames
            lastProgressChangeNs = nowNs
            return false
        }
        return lastProgressChangeNs != Long.MIN_VALUE && (nowNs - lastProgressChangeNs) >= STALL_THRESHOLD_NS
    }

    fun reset() {
        writtenCarrierBytes = 0L
        lastRawHead = 0L
        rawHeadWrapCount = 0L
        lastPolledTimestampNs = Long.MIN_VALUE
        calibratedFramePosition = -1L
        calibratedNanoTime = Long.MIN_VALUE
        lastProgressHeadFrames = -1L
        lastProgressChangeNs = Long.MIN_VALUE
    }

    private fun unwrapPlaybackHead(rawSigned: Int): Long {
        val rawUnsigned = rawSigned.toLong() and 0xFFFF_FFFFL
        if (rawUnsigned < lastRawHead && (lastRawHead - rawUnsigned) > WRAP_DETECT_THRESHOLD) {
            rawHeadWrapCount += 1L
        }
        lastRawHead = rawUnsigned
        return (rawHeadWrapCount shl 32) + rawUnsigned
    }

    companion object {
        private const val MICROS_PER_SECOND = 1_000_000L
        private const val NANOS_PER_SECOND = 1_000_000_000L
        private const val TIMESTAMP_POLL_INTERVAL_NS = 200_000_000L
        private const val MAX_TIMESTAMP_AGE_NS = 5_000_000_000L
        private const val STALL_THRESHOLD_NS = 250_000_000L
        private const val WRAP_DETECT_THRESHOLD = 0x8000_0000L
    }
}
