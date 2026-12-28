package app.cineark.tv.feature.player.dv

import com.suyashbelekar.exoplayerhdrutils.libdovi.ElType
import com.suyashbelekar.exoplayerhdrutils.libdovi.LibDovi
import java.nio.ByteBuffer

internal data class ParsedRpuFrameInfo(
    val profile: Int,
    val elType: DetectedDvElType,
    val hasHdr10Plus: Boolean,
)

/** 纯 Kotlin 抽象接口，便于 JVM 单元测试替换原生 `libdovi_android.so`。 */
internal interface DolbyVisionRpuConverter {
    val isAvailable: Boolean
    fun inspectUnspec62Nalu(annexBNalu: ByteArray, length: Int): ParsedRpuFrameInfo?
    fun convertUnspec62ToP81(annexBNalu: ByteArray, length: Int): ByteArray?
}

internal fun findAnnexBStartCode(data: ByteArray, offset: Int, limit: Int): Int {
    var i = offset.coerceAtLeast(0)
    val end = limit - 2
    while (i < end) {
        if (data[i].toInt() == 0 && data[i + 1].toInt() == 0 && data[i + 2].toInt() == 1) {
            return i
        }
        i++
    }
    return -1
}

/**
 * 裁剪 `LibDovi.processHevcFrame` 在新 RPU 短于旧 RPU 时附加的 HEVC Filler Data (NAL 38)，
 * 避免向最终码流写入无用填充字节。
 */
internal fun trimTrailingFillerNalu(data: ByteArray, length: Int): Int {
    if (length < 6) return length
    val firstMatch = findAnnexBStartCode(data, 0, length)
    if (firstMatch < 0) return length
    val firstPayload = firstMatch + 3
    if (firstPayload >= length) return length
    val searchFrom = (firstPayload + 2).coerceAtMost(length)
    var pos = searchFrom
    while (pos < length) {
        val nextMatch = findAnnexBStartCode(data, pos, length)
        if (nextMatch < 0) break
        val nextPayload = nextMatch + 3
        if (nextPayload >= length) break
        val nextType = (data[nextPayload].toInt() and 0x7E) ushr 1
        if (nextType == 38) {
            return if (nextMatch > searchFrom && data[nextMatch - 1].toInt() == 0) {
                nextMatch - 1
            } else {
                nextMatch
            }
        }
        pos = nextPayload + 1
    }
    return length
}

private fun hasTrailingIncompleteStartCode(data: ByteArray, length: Int): Boolean {
    if (length < 3) return true
    return data[length - 3].toInt() == 0 && data[length - 2].toInt() == 0 && data[length - 1].toInt() == 1
}

/** 基于内嵌 MIT 预编译库 `libdovi_android.so`（源自 `suyash192/ExoplayerHdrUtils` v0.4.1 / `quietvoid/dolby_vision` 3.3）的 RPU 解析与 P8.1 改写桥接。 */
internal class LibDoviRpuConverter : DolbyVisionRpuConverter {
    private val lock = Any()
    private val nativeLib: LibDovi? by lazy {
        runCatching { LibDovi() }.getOrNull()
    }
    private var directBuf: ByteBuffer = ByteBuffer.allocateDirect(INITIAL_DIRECT_CAPACITY)
    private var outScratch: ByteArray = ByteArray(INITIAL_OUT_SCRATCH_SIZE)

    override val isAvailable: Boolean
        get() = nativeLib != null

    override fun inspectUnspec62Nalu(annexBNalu: ByteArray, length: Int): ParsedRpuFrameInfo? {
        val lib = nativeLib ?: return null
        if (length < 6 || length > annexBNalu.size || hasTrailingIncompleteStartCode(annexBNalu, length)) {
            return null
        }
        return synchronized(lock) {
            val buf = ensureDirectCapacity(length)
            buf.clear()
            buf.put(annexBNalu, 0, length)
            val info = runCatching { lib.getFrameInfo(buf, length) }.getOrNull() ?: return@synchronized null
            ParsedRpuFrameInfo(
                profile = info.doviProfile,
                elType = when (info.doviElType) {
                    ElType.FEL -> DetectedDvElType.FEL
                    ElType.MEL -> DetectedDvElType.MEL
                    ElType.NONE -> DetectedDvElType.NONE
                },
                hasHdr10Plus = info.hasHdr10Plus,
            )
        }
    }

    override fun convertUnspec62ToP81(annexBNalu: ByteArray, length: Int): ByteArray? {
        val lib = nativeLib ?: return null
        if (length < 6 || length > annexBNalu.size || hasTrailingIncompleteStartCode(annexBNalu, length)) {
            return null
        }
        return synchronized(lock) {
            val buf = ensureDirectCapacity(length)
            buf.clear()
            buf.put(annexBNalu, 0, length)
            val outLen = runCatching {
                lib.processHevcFrame(buf, length, DOVI_TRANSFORM_TO_P81, false)
            }.getOrNull() ?: return@synchronized null
            if (outLen < 6 || outLen > buf.capacity()) return@synchronized null
            if (outScratch.size < outLen) {
                outScratch = ByteArray(maxOf(outScratch.size * 2, outLen))
            }
            buf.position(0)
            buf.limit(outLen)
            buf.get(outScratch, 0, outLen)
            val trimmedLen = trimTrailingFillerNalu(outScratch, outLen)
            if (trimmedLen < 6) return@synchronized null
            val firstMatch = findAnnexBStartCode(outScratch, 0, trimmedLen)
            val firstPayload = firstMatch + 3
            if (firstMatch < 0 || firstPayload >= trimmedLen) return@synchronized null
            val naluType = (outScratch[firstPayload].toInt() and 0x7E) ushr 1
            if (naluType != 62) return@synchronized null
            outScratch.copyOf(trimmedLen)
        }
    }

    private fun ensureDirectCapacity(requiredLen: Int): ByteBuffer {
        val needed = requiredLen + HEADROOM_BYTES
        if (directBuf.capacity() < needed) {
            val nextCap = maxOf(directBuf.capacity() * 2, needed)
            directBuf = ByteBuffer.allocateDirect(nextCap)
        }
        return directBuf
    }

    companion object {
        private const val DOVI_TRANSFORM_TO_P81 = 1
        private const val INITIAL_DIRECT_CAPACITY = 65_536
        private const val INITIAL_OUT_SCRATCH_SIZE = 16_384
        private const val HEADROOM_BYTES = 16_384

        val isNativeAvailable: Boolean by lazy {
            runCatching { LibDovi() }.isSuccess
        }
    }
}
