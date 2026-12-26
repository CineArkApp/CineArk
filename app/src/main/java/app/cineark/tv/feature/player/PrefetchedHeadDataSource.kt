package app.cineark.tv.feature.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener

/** 预取阶段已下载并校验过的视频首段字节缓存（用于无缝喂给正式播放器避免重复下载）。 */
internal class PrefetchedHeadChunk(
    val url: String,
    val bytes: ByteArray,
    val totalLength: Long,
    val responseHeaders: Map<String, List<String>> = emptyMap(),
    val storedAtMs: Long = System.currentTimeMillis(),
)

/** 从 HTTP Content-Range 头（例如 `bytes 0-262143/1234567`）解析资源总字节数。 */
@OptIn(UnstableApi::class)
internal fun parseContentRangeTotalLength(contentRange: String?): Long {
    if (contentRange.isNullOrBlank()) return C.LENGTH_UNSET.toLong()
    val slashIdx = contentRange.lastIndexOf('/')
    if (slashIdx < 0 || slashIdx + 1 >= contentRange.length) return C.LENGTH_UNSET.toLong()
    val totalStr = contentRange.substring(slashIdx + 1).trim()
    if (totalStr == "*") return C.LENGTH_UNSET.toLong()
    return totalStr.toLongOrNull()?.takeIf { it > 0L } ?: C.LENGTH_UNSET.toLong()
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
            passThrough = true
            upstreamOpened = true
            return upstream.open(dataSpec)
        }
        passThrough = false
        upstreamOpened = false
        savedSpec = dataSpec
        cursor = dataSpec.position.toInt()
        remainingRequested = when {
            dataSpec.length != C.LENGTH_UNSET.toLong() -> dataSpec.length
            headChunk.totalLength > dataSpec.position -> headChunk.totalLength - dataSpec.position
            else -> C.LENGTH_UNSET.toLong()
        }
        return remainingRequested
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (passThrough) return upstream.read(buffer, offset, length)
        if (remainingRequested == 0L) return C.RESULT_END_OF_INPUT
        if (cursor < headChunk.bytes.size) {
            val fromHead = headChunk.bytes.size - cursor
            val capped = if (remainingRequested != C.LENGTH_UNSET.toLong()) {
                minOf(length.toLong(), fromHead.toLong(), remainingRequested).toInt()
            } else {
                minOf(length, fromHead)
            }
            if (capped <= 0) return C.RESULT_END_OF_INPUT
            System.arraycopy(headChunk.bytes, cursor, buffer, offset, capped)
            cursor += capped
            if (remainingRequested != C.LENGTH_UNSET.toLong()) {
                remainingRequested -= capped.toLong()
            }
            return capped
        }
        if (remainingRequested == 0L || (headChunk.totalLength > 0L && cursor.toLong() >= headChunk.totalLength)) {
            return C.RESULT_END_OF_INPUT
        }
        if (!upstreamOpened) {
            val baseSpec = savedSpec ?: return C.RESULT_END_OF_INPUT
            val nextSpec = baseSpec.buildUpon()
                .setPosition(cursor.toLong())
                .setLength(remainingRequested)
                .build()
            upstream.open(nextSpec)
            upstreamOpened = true
        }
        val n = upstream.read(buffer, offset, length)
        if (n > 0 && remainingRequested != C.LENGTH_UNSET.toLong()) {
            remainingRequested = (remainingRequested - n.toLong()).coerceAtLeast(0L)
        }
        return n
    }

    override fun getUri(): Uri? = if (upstreamOpened) upstream.uri else savedSpec?.uri

    override fun getResponseHeaders(): Map<String, List<String>> =
        if (upstreamOpened) upstream.responseHeaders else headChunk.responseHeaders

    override fun close() {
        if (passThrough || upstreamOpened) {
            upstream.close()
        }
        passThrough = true
        upstreamOpened = false
        savedSpec = null
    }
}
