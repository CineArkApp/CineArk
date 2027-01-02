package app.cineark.tv.feature.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.io.InterruptedIOException

/** 预取阶段已下载并校验过的视频首段字节缓存（用于无缝喂给正式播放器避免重复下载，并顺带透传已解析的 302 边缘直链）。 */
class PrefetchedHeadChunk(
    val url: String,
    val bytes: ByteArray,
    val totalLength: Long,
    val responseHeaders: Map<String, List<String>> = emptyMap(),
    val storedAtMs: Long = System.currentTimeMillis(),
    val resolvedUrl: String? = null,
)

private val HEAD_RANGE = Regex("""bytes[ \t]+0-([0-9]+)/([0-9]+)""", RegexOption.IGNORE_CASE)

/** 只复用从零开始、范围与实收字节吻合且总长明确的单个区间。 */
@OptIn(UnstableApi::class)
internal fun parseContentRangeTotalLength(contentRange: String?, receivedBytes: Int? = null): Long {
    val unset = C.LENGTH_UNSET.toLong()
    val match = HEAD_RANGE.matchEntire(contentRange?.trim() ?: return unset) ?: return unset
    val end = match.groupValues[1].toLongOrNull() ?: return unset
    val total = match.groupValues[2].toLongOrNull() ?: return unset
    if (end >= total || end >= MediaPrefetcher.MAX_HEAD_BYTES) return unset
    if (receivedBytes != null && end + 1L != receivedBytes.toLong()) return unset
    return total
}

/**
 * 复用预取首段字节的数据源：
 * - 当正式播放器打开与预取同 URL 且起始偏移在 `[0, headChunk.bytes.size)` 时，先零网络读取内存字节。
 * - 若请求区间完全落入首段内，全程不打开上游网络连接；超出首段后再按精确偏移懒加载打开上游。
 */
@OptIn(UnstableApi::class)
internal class PrefetchedHeadDataSource(
    private val upstream: DataSource,
    private val headChunk: PrefetchedHeadChunk,
) : DataSource {

    private val stateLock = Any()
    @Volatile
    private var closed = false
    private var passThrough = true
    private var upstreamOpened = false
    private var savedSpec: DataSpec? = null
    private var cursor = 0
    private var remainingRequested = C.LENGTH_UNSET.toLong()
    private val transferListeners = mutableListOf<TransferListener>()

    override fun addTransferListener(transferListener: TransferListener) {
        transferListeners += transferListener
        upstream.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val urlMatches = dataSpec.uri.toString() == headChunk.url
        val posInRange = dataSpec.position in 0L until headChunk.bytes.size.toLong()
        if (!urlMatches || headChunk.bytes.isEmpty() || !posInRange) {
            synchronized(stateLock) {
                closed = false
                passThrough = true
                upstreamOpened = true
                savedSpec = null
            }
            val opened = upstream.open(dataSpec)
            val closedDuringOpen = synchronized(stateLock) {
                if (closed) {
                    upstreamOpened = false
                    true
                } else {
                    false
                }
            }
            if (closedDuringOpen) {
                runCatching { upstream.close() }
                throw InterruptedIOException("Prefetched head source closed")
            }
            return opened
        }
        val remaining = when {
            dataSpec.length != C.LENGTH_UNSET.toLong() -> dataSpec.length
            headChunk.totalLength > dataSpec.position -> headChunk.totalLength - dataSpec.position
            else -> C.LENGTH_UNSET.toLong()
        }
        synchronized(stateLock) {
            closed = false
            passThrough = false
            upstreamOpened = false
            savedSpec = dataSpec
            cursor = dataSpec.position.toInt()
            remainingRequested = remaining
        }
        return remaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        val isPassThrough: Boolean
        val curPos: Int
        val curRemaining: Long
        var specToOpen: DataSpec? = null
        synchronized(stateLock) {
            if (closed) return C.RESULT_END_OF_INPUT
            isPassThrough = passThrough
            curPos = cursor
            curRemaining = remainingRequested
            if (!isPassThrough) {
                if (curRemaining == 0L) return C.RESULT_END_OF_INPUT
                if (curPos < headChunk.bytes.size) {
                    val fromHead = headChunk.bytes.size - curPos
                    val capped = if (curRemaining != C.LENGTH_UNSET.toLong()) {
                        minOf(length.toLong(), fromHead.toLong(), curRemaining).toInt()
                    } else {
                        minOf(length, fromHead)
                    }
                    if (capped <= 0) return C.RESULT_END_OF_INPUT
                    System.arraycopy(headChunk.bytes, curPos, buffer, offset, capped)
                    cursor = curPos + capped
                    if (curRemaining != C.LENGTH_UNSET.toLong()) {
                        remainingRequested = curRemaining - capped.toLong()
                    }
                    return capped
                }
                if (headChunk.totalLength > 0L && curPos.toLong() >= headChunk.totalLength) {
                    return C.RESULT_END_OF_INPUT
                }
                if (!upstreamOpened) {
                    val baseSpec = savedSpec ?: return C.RESULT_END_OF_INPUT
                    specToOpen = baseSpec.buildUpon()
                        .setPosition(curPos.toLong())
                        .setLength(curRemaining)
                        .build()
                }
            }
        }
        if (specToOpen != null) {
            upstream.open(specToOpen!!)
            val closedDuringOpen = synchronized(stateLock) {
                if (closed) {
                    upstreamOpened = false
                    true
                } else {
                    upstreamOpened = true
                    false
                }
            }
            if (closedDuringOpen) {
                runCatching { upstream.close() }
                return C.RESULT_END_OF_INPUT
            }
        }
        val n = upstream.read(buffer, offset, length)
        if (!isPassThrough && n > 0) {
            synchronized(stateLock) {
                if (remainingRequested != C.LENGTH_UNSET.toLong()) {
                    remainingRequested = (remainingRequested - n.toLong()).coerceAtLeast(0L)
                }
            }
        }
        return n
    }

    override fun getUri(): Uri? {
        val useUpstream = synchronized(stateLock) { upstreamOpened }
        return if (useUpstream) upstream.uri else synchronized(stateLock) { savedSpec?.uri }
    }

    override fun getResponseHeaders(): Map<String, List<String>> {
        val useUpstream = synchronized(stateLock) { upstreamOpened }
        return if (useUpstream) upstream.responseHeaders else headChunk.responseHeaders
    }

    override fun close() {
        val shouldCloseUpstream = synchronized(stateLock) {
            closed = true
            val wasOpen = passThrough || upstreamOpened
            passThrough = true
            upstreamOpened = false
            savedSpec = null
            wasOpen
        }
        if (shouldCloseUpstream) {
            upstream.close()
        }
    }
}
