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
    private var minValidTimestampNs: Long = Long.MIN_VALUE
    private var calibratedFramePosition: Long = -1L
    private var calibratedNanoTime: Long = Long.MIN_VALUE
    private var lastProgressHeadFrames: Long = -1L
    private var lastProgressChangeNs: Long = Long.MIN_VALUE
    private var hasObservedHeadProgress: Boolean = false
    private var lastReportedFrames: Long = 0L
    private var lastObservedPlaying: Boolean = false
    private var isStopped: Boolean = false
    private var isPausedDuringStop: Boolean = false
    private var stopHeadFrames: Long = 0L
    private var stopNanoTime: Long = Long.MIN_VALUE
    private var endCarrierFrames: Long = 0L
    private var eosMinPositionUs: Long = 0L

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
        if (isStopped) {
            return computeStoppedSimulatedFrames(nanoTimeProvider()) < endCarrierFrames
        }
        val headFrames = unwrapPlaybackHead(playbackHeadPosition)
        return getWrittenFrames() > headFrames
    }

    fun onPause(playbackHeadPosition: Int) {
        if (isStopped) {
            if (!isPausedDuringStop) {
                stopHeadFrames = computeStoppedSimulatedFrames(nanoTimeProvider())
                isPausedDuringStop = true
            }
            lastObservedPlaying = false
            resetTransientSyncState(null)
            return
        }
        unwrapPlaybackHead(playbackHeadPosition)
        lastObservedPlaying = false
        resetTransientSyncState(null)
    }

    fun onPlay() {
        val nowNs = nanoTimeProvider()
        if (isStopped) {
            if (isPausedDuringStop) {
                stopNanoTime = nowNs
                isPausedDuringStop = false
            }
            lastObservedPlaying = false
            return
        }
        lastObservedPlaying = true
        minValidTimestampNs = nowNs
        resetTransientSyncState(nowNs)
    }

    fun handleEndOfStream(
        playbackHeadPosition: Int,
        isPlaying: Boolean,
        sampleTimestamp: ((outFramePos: LongArray, outNanoTime: LongArray) -> Boolean)? = null,
        eosMinPositionUs: Long = 0L,
    ) {
        if (isStopped) return
        val nowNs = nanoTimeProvider()
        stopHeadFrames = if (carrierSampleRate > 0) {
            computeLiveClampedFrames(playbackHeadPosition, isPlaying, sampleTimestamp, nowNs)
        } else {
            unwrapPlaybackHead(playbackHeadPosition).coerceIn(0L, getWrittenFrames())
        }
        endCarrierFrames = getWrittenFrames()
        stopNanoTime = nowNs
        this.eosMinPositionUs = eosMinPositionUs.coerceAtLeast(0L)
        isStopped = true
        isPausedDuringStop = false
        lastObservedPlaying = false
        resetTransientSyncState(null)
    }

    fun getPositionUs(
        playbackHeadPosition: Int,
        isPlaying: Boolean,
        sampleTimestamp: ((outFramePos: LongArray, outNanoTime: LongArray) -> Boolean)? = null,
    ): Long {
        if (carrierSampleRate <= 0) return 0L
        val nowNs = nanoTimeProvider()
        if (isStopped) {
            val simulatedFrames = computeStoppedSimulatedFrames(nowNs)
            return if (simulatedFrames >= endCarrierFrames) {
                maxOf(framesToUsCeil(endCarrierFrames, carrierSampleRate), eosMinPositionUs)
            } else {
                (simulatedFrames * MICROS_PER_SECOND) / carrierSampleRate.toLong()
            }
        }
        val clampedFrames = computeLiveClampedFrames(playbackHeadPosition, isPlaying, sampleTimestamp, nowNs)
        return (clampedFrames * MICROS_PER_SECOND) / carrierSampleRate.toLong()
    }

    private fun computeLiveClampedFrames(
        playbackHeadPosition: Int,
        isPlaying: Boolean,
        sampleTimestamp: ((outFramePos: LongArray, outNanoTime: LongArray) -> Boolean)?,
        nowNs: Long,
    ): Long {
        val headFrames = unwrapPlaybackHead(playbackHeadPosition)
        val writtenFrames = getWrittenFrames()

        if (!isPlaying && lastObservedPlaying) {
            lastObservedPlaying = false
            resetTransientSyncState(null)
        } else if (isPlaying && !lastObservedPlaying) {
            lastObservedPlaying = true
            minValidTimestampNs = nowNs
            resetTransientSyncState(nowNs)
            lastProgressHeadFrames = headFrames
        }

        if (headFrames != lastProgressHeadFrames) {
            lastProgressHeadFrames = headFrames
            lastProgressChangeNs = nowNs
        } else if (isPlaying && lastProgressChangeNs == Long.MIN_VALUE) {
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
                val afterOrigin = minValidTimestampNs == Long.MIN_VALUE || tsNano >= minValidTimestampNs
                if (afterOrigin && tsFrame >= 0L && tsFrame <= writtenFrames + carrierSampleRate && ageNs in 0L..MAX_TIMESTAMP_AGE_NS) {
                    calibratedFramePosition = tsFrame
                    calibratedNanoTime = tsNano
                } else {
                    calibratedFramePosition = -1L
                    calibratedNanoTime = Long.MIN_VALUE
                }
            } else if (calibratedNanoTime == Long.MIN_VALUE || (nowNs - calibratedNanoTime) > MAX_CALIBRATION_VALIDITY_NS) {
                calibratedFramePosition = -1L
                calibratedNanoTime = Long.MIN_VALUE
            }
        }

        val estimatedFrames = if (
            isPlaying &&
            calibratedFramePosition >= 0L &&
            calibratedNanoTime != Long.MIN_VALUE &&
            (nowNs - calibratedNanoTime) in 0L..MAX_CALIBRATION_VALIDITY_NS
        ) {
            val deltaNs = (nowNs - calibratedNanoTime).coerceAtLeast(0L)
            val deltaFrames = (deltaNs * carrierSampleRate.toLong()) / NANOS_PER_SECOND
            maxOf(headFrames, calibratedFramePosition + deltaFrames)
        } else {
            headFrames
        }

        val clampedFrames = estimatedFrames.coerceIn(0L, writtenFrames)
        val monotonicFrames = maxOf(clampedFrames, lastReportedFrames).coerceAtMost(writtenFrames)
        lastReportedFrames = monotonicFrames
        return monotonicFrames
    }

    private fun computeStoppedSimulatedFrames(nowNs: Long): Long {
        if (isPausedDuringStop || carrierSampleRate <= 0) {
            return stopHeadFrames.coerceIn(0L, endCarrierFrames)
        }
        val remainingFrames = (endCarrierFrames - stopHeadFrames).coerceAtLeast(0L)
        if (remainingFrames <= 0L) return endCarrierFrames
        val elapsedNs = (nowNs - stopNanoTime).coerceAtLeast(0L)
        val rate = carrierSampleRate.toLong()
        val wholeSeconds = elapsedNs / NANOS_PER_SECOND
        val remNs = elapsedNs % NANOS_PER_SECOND
        val maxSeconds = (remainingFrames / rate) + 1L
        if (wholeSeconds > maxSeconds) return endCarrierFrames
        val elapsedFrames = (wholeSeconds * rate) + ((remNs * rate) / NANOS_PER_SECOND)
        return minOf(endCarrierFrames, stopHeadFrames + elapsedFrames).coerceAtLeast(0L)
    }

    fun isStalled(playbackHeadPosition: Int, isPlaying: Boolean): Boolean {
        if (!isPlaying || isStopped) {
            if (!isPlaying && lastObservedPlaying) {
                lastObservedPlaying = false
                resetTransientSyncState(null)
            }
            return false
        }
        val writtenFrames = getWrittenFrames()
        if (writtenFrames <= 0L) return false
        val headFrames = unwrapPlaybackHead(playbackHeadPosition)
        if (headFrames >= writtenFrames) return false
        val nowNs = nanoTimeProvider()
        if (!lastObservedPlaying) {
            lastObservedPlaying = true
            minValidTimestampNs = nowNs
            resetTransientSyncState(nowNs)
            lastProgressHeadFrames = headFrames
            return false
        }
        if (headFrames != lastProgressHeadFrames) {
            lastProgressHeadFrames = headFrames
            lastProgressChangeNs = nowNs
            return false
        }
        // Never tear down the AudioTrack during initial HDMI/AVR PLL lock before the playback head has advanced.
        if (!hasObservedHeadProgress && headFrames == 0L) return false
        return lastProgressChangeNs != Long.MIN_VALUE && (nowNs - lastProgressChangeNs) >= STALL_THRESHOLD_NS
    }

    private fun resetTransientSyncState(stallAnchorNowNs: Long? = null) {
        lastPolledTimestampNs = Long.MIN_VALUE
        calibratedFramePosition = -1L
        calibratedNanoTime = Long.MIN_VALUE
        lastProgressChangeNs = stallAnchorNowNs ?: Long.MIN_VALUE
    }

    fun reset() {
        writtenCarrierBytes = 0L
        lastRawHead = 0L
        rawHeadWrapCount = 0L
        lastProgressHeadFrames = -1L
        hasObservedHeadProgress = false
        lastReportedFrames = 0L
        lastObservedPlaying = false
        isStopped = false
        isPausedDuringStop = false
        stopHeadFrames = 0L
        stopNanoTime = Long.MIN_VALUE
        endCarrierFrames = 0L
        eosMinPositionUs = 0L
        minValidTimestampNs = nanoTimeProvider()
        resetTransientSyncState(null)
    }

    private fun unwrapPlaybackHead(rawSigned: Int): Long {
        val rawUnsigned = rawSigned.toLong() and 0xFFFF_FFFFL
        if (rawUnsigned == 0L && lastRawHead > 0L && lastRawHead < NEAR_WRAP_RAW_HEAD_THRESHOLD) {
            return (rawHeadWrapCount shl 32) + lastRawHead
        }
        if (rawUnsigned < lastRawHead && (lastRawHead - rawUnsigned) > WRAP_DETECT_THRESHOLD) {
            rawHeadWrapCount += 1L
        }
        lastRawHead = rawUnsigned
        val unwrapped = (rawHeadWrapCount shl 32) + rawUnsigned
        if (unwrapped > 0L) hasObservedHeadProgress = true
        return unwrapped
    }

    companion object {
        private const val MICROS_PER_SECOND = 1_000_000L
        private const val NANOS_PER_SECOND = 1_000_000_000L
        private const val TIMESTAMP_POLL_INTERVAL_NS = 200_000_000L
        private const val MAX_TIMESTAMP_AGE_NS = 5_000_000_000L
        private const val MAX_CALIBRATION_VALIDITY_NS = 1_000_000_000L
        private const val STALL_THRESHOLD_NS = 2_000_000_000L
        private const val WRAP_DETECT_THRESHOLD = 0x8000_0000L
        private const val NEAR_WRAP_RAW_HEAD_THRESHOLD = 0xFFFF_0000L

        fun framesToUsCeil(frames: Long, sampleRate: Int): Long {
            if (frames <= 0L || sampleRate <= 0) return 0L
            return (frames * MICROS_PER_SECOND + sampleRate.toLong() - 1L) / sampleRate.toLong()
        }
    }
}
