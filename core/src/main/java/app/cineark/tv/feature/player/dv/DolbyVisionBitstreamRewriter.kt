package app.cineark.tv.feature.player.dv

import java.nio.ByteBuffer

internal enum class BitstreamRewriteAction {
    PASS_THROUGH,
    CONVERT_P7_TO_P81,
    STRIP_TO_HDR10,
}

/** 帧改写结果：严格区分无需修改、成功改写、非 P7 识别、RPU 转换失败与缓冲容量不足。 */
internal enum class BitstreamRewriteOutcome {
    NO_MODIFICATION_NEEDED,
    MODIFIED,
    DETECTED_NON_P7,
    CONVERSION_FAILED,
    INSUFFICIENT_CAPACITY,
}

/** P7 转 P8.1 失败有界恢复跟踪器：首帧失败立即降级，中途失败在连续或累计达上限后降级。 */
internal class DvP7ConversionFailureTracker(
    private val midStreamConsecutiveLimit: Int = 3,
    private val midStreamTotalLimit: Int = 5,
) {
    var hasSucceededOnce: Boolean = false
        private set
    var consecutiveFailures: Int = 0
        private set
    var totalFailures: Int = 0
        private set

    fun recordSuccess() {
        hasSucceededOnce = true
        consecutiveFailures = 0
    }

    fun recordFailure(outcome: BitstreamRewriteOutcome): Boolean {
        if (outcome != BitstreamRewriteOutcome.CONVERSION_FAILED &&
            outcome != BitstreamRewriteOutcome.INSUFFICIENT_CAPACITY
        ) {
            return false
        }
        consecutiveFailures += 1
        totalFailures += 1
        if (!hasSucceededOnce) return true
        return consecutiveFailures >= midStreamConsecutiveLimit || totalFailures >= midStreamTotalLimit
    }

    fun reset() {
        hasSucceededOnce = false
        consecutiveFailures = 0
        totalFailures = 0
    }
}

/**
 * 面向 MediaCodec 已 flip 的 Annex-B 视频帧缓冲区的零 GC 改写器：
 * - [BitstreamRewriteAction.STRIP_TO_HDR10]：丢弃所有 NAL 63（EL）与 NAL 62（RPU）；
 * - [BitstreamRewriteAction.CONVERT_P7_TO_P81]：丢弃所有 NAL 63（EL），仅将孤立 NAL 62（RPU）送入 `libdovi` 转为 P8.1。
 * 遇到无 RPU、尾随残缺起始码、非 P7 RPU、RPU 转换失败或缓冲区容量不足时，保证整帧原子回滚并明确返回原因枚举。
 */
internal class DolbyVisionBitstreamRewriter(
    private val converter: DolbyVisionRpuConverter,
    private val onRpuInspected: ((ParsedRpuFrameInfo) -> Unit)? = null,
) {
    private var rpuScratch = ByteArray(INITIAL_RPU_SCRATCH)
    private var tailInputScratch = ByteArray(INITIAL_TAIL_SCRATCH)
    private var tailOutputScratch = ByteArray(INITIAL_TAIL_SCRATCH)

    var detectedInfo: ParsedRpuFrameInfo? = null
        private set
    private var streamConfirmedNonP7 = false

    fun resetStreamState() {
        detectedInfo = null
        streamConfirmedNonP7 = false
    }

    /** 改写已 flip（`position = 0, limit = frameSize`）的 Annex-B [ByteBuffer]，返回结构化改写结果。 */
    fun rewriteFlippedAnnexBBuffer(
        buffer: ByteBuffer,
        action: BitstreamRewriteAction,
    ): BitstreamRewriteOutcome {
        if (action == BitstreamRewriteAction.PASS_THROUGH) return BitstreamRewriteOutcome.NO_MODIFICATION_NEEDED
        if (buffer.isReadOnly) return BitstreamRewriteOutcome.NO_MODIFICATION_NEEDED
        if (action == BitstreamRewriteAction.CONVERT_P7_TO_P81 && streamConfirmedNonP7) {
            return BitstreamRewriteOutcome.NO_MODIFICATION_NEEDED
        }
        val frameSize = buffer.limit()
        if (frameSize < 5) return BitstreamRewriteOutcome.NO_MODIFICATION_NEEDED

        val firstModifiedOffset = findFirstModifiedNaluOffset(buffer, frameSize)
        if (firstModifiedOffset < 0) return BitstreamRewriteOutcome.NO_MODIFICATION_NEEDED

        val tailLen = frameSize - firstModifiedOffset
        if (tailInputScratch.size < tailLen) {
            tailInputScratch = ByteArray(maxOf(tailInputScratch.size * 2, tailLen))
        }
        val prevPos = buffer.position()
        val prevLimit = buffer.limit()
        buffer.position(firstModifiedOffset)
        buffer.limit(frameSize)
        buffer.get(tailInputScratch, 0, tailLen)

        var tailOutLen = 0
        var offset = 0
        while (offset < tailLen) {
            val matchIdx = findAnnexBStartCode(tailInputScratch, offset, tailLen)
            if (matchIdx < 0) {
                tailOutLen = appendBytes(tailInputScratch, offset, tailLen - offset, tailOutLen)
                break
            }
            val startIdx = if (matchIdx > offset && tailInputScratch[matchIdx - 1].toInt() == 0) {
                matchIdx - 1
            } else {
                matchIdx
            }
            if (startIdx > offset) {
                tailOutLen = appendBytes(tailInputScratch, offset, startIdx - offset, tailOutLen)
            }
            val payloadIdx = matchIdx + 3
            if (payloadIdx >= tailLen) {
                tailOutLen = appendBytes(tailInputScratch, startIdx, tailLen - startIdx, tailOutLen)
                break
            }
            val nextMatch = findAnnexBStartCode(tailInputScratch, payloadIdx, tailLen)
            val endIdx = if (nextMatch >= 0) {
                if (nextMatch > payloadIdx && tailInputScratch[nextMatch - 1].toInt() == 0) {
                    nextMatch - 1
                } else {
                    nextMatch
                }
            } else {
                tailLen
            }
            val naluLen = endIdx - startIdx
            val naluType = (tailInputScratch[payloadIdx].toInt() and 0x7E) ushr 1

            when {
                naluType == NALU_TYPE_EL -> {
                    // 两种模式都彻底丢弃 P7 EL 增强层（NAL 63）。
                }
                naluType == NALU_TYPE_RPU -> when (action) {
                    BitstreamRewriteAction.STRIP_TO_HDR10 -> {
                        // 转 HDR10 / 降级基础层时一并丢弃 RPU（NAL 62）。
                    }
                    BitstreamRewriteAction.CONVERT_P7_TO_P81 -> {
                        if (rpuScratch.size < naluLen) {
                            rpuScratch = ByteArray(maxOf(rpuScratch.size * 2, naluLen))
                        }
                        System.arraycopy(tailInputScratch, startIdx, rpuScratch, 0, naluLen)
                        if (detectedInfo == null) {
                            val info = converter.inspectUnspec62Nalu(rpuScratch, naluLen)
                            if (info != null) {
                                detectedInfo = info
                                onRpuInspected?.invoke(info)
                                if (info.profile != 7 && info.profile != 0) {
                                    streamConfirmedNonP7 = true
                                    buffer.position(prevPos)
                                    buffer.limit(prevLimit)
                                    return BitstreamRewriteOutcome.DETECTED_NON_P7
                                }
                            }
                        }
                        val converted = converter.convertUnspec62ToP81(rpuScratch, naluLen)
                        if (converted != null) {
                            tailOutLen = appendBytes(converted, 0, converted.size, tailOutLen)
                        } else {
                            // Never mix unconverted P7 RPU back into a P8.1 stream or report partial success.
                            buffer.position(prevPos)
                            buffer.limit(prevLimit)
                            return BitstreamRewriteOutcome.CONVERSION_FAILED
                        }
                    }
                    BitstreamRewriteAction.PASS_THROUGH -> Unit
                }
                else -> {
                    tailOutLen = appendBytes(tailInputScratch, startIdx, naluLen, tailOutLen)
                }
            }
            offset = endIdx
        }

        val newTotal = firstModifiedOffset + tailOutLen
        if (newTotal > buffer.capacity()) {
            buffer.position(prevPos)
            buffer.limit(prevLimit)
            return BitstreamRewriteOutcome.INSUFFICIENT_CAPACITY
        }
        buffer.limit(buffer.capacity())
        buffer.position(firstModifiedOffset)
        buffer.put(tailOutputScratch, 0, tailOutLen)
        buffer.position(0)
        buffer.limit(newTotal)
        return BitstreamRewriteOutcome.MODIFIED
    }

    private fun findFirstModifiedNaluOffset(buffer: ByteBuffer, frameSize: Int): Int {
        var offset = 0
        while (offset < frameSize) {
            val matchIdx = findStartCodeInBuffer(buffer, offset, frameSize)
            if (matchIdx < 0) return -1
            val startIdx = if (matchIdx > offset && buffer.get(matchIdx - 1).toInt() == 0) {
                matchIdx - 1
            } else {
                matchIdx
            }
            val payloadIdx = matchIdx + 3
            if (payloadIdx >= frameSize) return -1
            val naluType = (buffer.get(payloadIdx).toInt() and 0x7E) ushr 1
            if (naluType == NALU_TYPE_RPU || naluType == NALU_TYPE_EL) {
                return startIdx
            }
            offset = payloadIdx + 1
        }
        return -1
    }

    private fun findStartCodeInBuffer(buffer: ByteBuffer, offset: Int, limit: Int): Int {
        var i = offset.coerceAtLeast(0)
        val end = limit - 2
        while (i < end) {
            if (buffer.get(i).toInt() == 0 && buffer.get(i + 1).toInt() == 0 && buffer.get(i + 2).toInt() == 1) {
                return i
            }
            i++
        }
        return -1
    }

    private fun appendBytes(src: ByteArray, srcOffset: Int, length: Int, outPos: Int): Int {
        if (length <= 0) return outPos
        val needed = outPos + length
        if (tailOutputScratch.size < needed) {
            tailOutputScratch = tailOutputScratch.copyOf(maxOf(tailOutputScratch.size * 2, needed))
        }
        System.arraycopy(src, srcOffset, tailOutputScratch, outPos, length)
        return needed
    }

    companion object {
        private const val NALU_TYPE_RPU = 62
        private const val NALU_TYPE_EL = 63
        private const val INITIAL_RPU_SCRATCH = 4_096
        private const val INITIAL_TAIL_SCRATCH = 16_384
    }
}
