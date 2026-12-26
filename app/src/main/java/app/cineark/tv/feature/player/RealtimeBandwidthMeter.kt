package app.cineark.tv.feature.player

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.upstream.Allocator
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import app.cineark.tv.BuildConfig
import app.cineark.tv.core.di.AppGraph
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.server.ExternalSubtitle
import app.cineark.tv.feature.server.MediaBrowserApiClient
import app.cineark.tv.feature.server.PlaySource
import kotlinx.coroutines.CancellationException
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** 按精确毫秒跨度统计的 4 桶滑动窗口实时下行速率表（规避整秒边界与起播首秒 33%–95% 偏低失真）。 */
@OptIn(UnstableApi::class)
internal class RealtimeBandwidthMeter(
    private val clockMs: () -> Long = { SystemClock.elapsedRealtime() },
) : TransferListener {
    private val bucketSeconds = LongArray(4) { Long.MIN_VALUE }
    private val bucketBytes = LongArray(4)
    private var burstStartMs: Long = 0L
    private var lastTransferMs: Long = 0L

    override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {}

    override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {}

    override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
        if (!isNetwork || bytesTransferred <= 0) return
        recordTransfer(bytesTransferred)
    }

    internal fun recordTransfer(bytesTransferred: Int, nowMs: Long = clockMs()) {
        if (bytesTransferred <= 0) return
        val sec = nowMs / 1000L
        val idx = (sec and 3L).toInt()
        synchronized(this) {
            if (lastTransferMs == 0L || nowMs - lastTransferMs > IDLE_CUTOFF_MS) {
                burstStartMs = nowMs
                for (i in 0..3) {
                    bucketSeconds[i] = Long.MIN_VALUE
                    bucketBytes[i] = 0L
                }
            }
            if (bucketSeconds[idx] != sec) {
                bucketSeconds[idx] = sec
                bucketBytes[idx] = 0L
            }
            bucketBytes[idx] += bytesTransferred.toLong()
            lastTransferMs = nowMs
        }
    }

    override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {}

    fun currentBytesPerSec(nowMs: Long = clockMs()): Long {
        val curSec = nowMs / 1000L
        synchronized(this) {
            if (lastTransferMs == 0L || nowMs - lastTransferMs > IDLE_CUTOFF_MS) return 0L
            var total = 0L
            var oldestActiveSec = Long.MAX_VALUE
            for (i in 0..3) {
                val bSec = bucketSeconds[i]
                if (bSec == Long.MIN_VALUE) continue
                val age = curSec - bSec
                if (age in 0L..2L && bucketBytes[i] > 0L) {
                    total += bucketBytes[i]
                    if (bSec < oldestActiveSec) oldestActiveSec = bSec
                }
            }
            // 与 IDLE_CUTOFF_MS (2.5s) 对齐：若最后一次传输落在 10.999s 而在 13.000s 查询（仅过去 2.001s，age==3），回退读取 age==3 桶避免提前归零。
            if (total <= 0L) {
                for (i in 0..3) {
                    val bSec = bucketSeconds[i]
                    if (bSec != Long.MIN_VALUE && (curSec - bSec) == 3L && bucketBytes[i] > 0L) {
                        total += bucketBytes[i]
                        oldestActiveSec = bSec
                        break
                    }
                }
            }
            if (total <= 0L || oldestActiveSec == Long.MAX_VALUE) return 0L
            val minFloorSec = minOf(curSec - 2L, oldestActiveSec)
            val windowFloorMs = maxOf(minFloorSec * 1000L, oldestActiveSec * 1000L, burstStartMs)
            val elapsedMs = (nowMs - windowFloorMs).coerceAtLeast(MIN_WINDOW_MS)
            return (total * 1000L) / elapsedMs
        }
    }

    companion object {
        private const val IDLE_CUTOFF_MS = 2_500L
        private const val MIN_WINDOW_MS = 100L
    }
}

/** 根据已选音视频轨计算用于 HUD 预读换算的合并码率；存在视频轨但视频码率未知时返回 null（绝不用纯音频码率虚报 10×–30× 缓冲时长）。 */
internal fun resolveDetectedCombinedBitrateBps(
    hasVideoTrack: Boolean,
    videoBitrate: Int,
    audioBitrate: Int,
): Long? {
    val vBps = videoBitrate.takeIf { it > 0 }?.toLong()
    val aBps = audioBitrate.takeIf { it > 0 }?.toLong()
    return if (hasVideoTrack) {
        vBps?.let { it + (aBps ?: 0L) }
    } else {
        aBps
    }
}

/** 将堆外预读环形缓冲中的已缓存字节换算为额外前向缓冲时长（ms），用于在 HUD 中真实反映总前向缓冲。 */
internal fun estimateReadAheadBufferedMs(
    readAheadBufferedBytes: Int,
    streamBitrateBps: Long?,
): Long {
    if (readAheadBufferedBytes <= 0) return 0L
    val effectiveBps = streamBitrateBps?.takeIf { it > 0L } ?: 16_000_000L
    val bytesPerSec = (effectiveBps / 8L).coerceAtLeast(128L * 1024L)
    return ((readAheadBufferedBytes.toLong() * 1000L) / bytesPerSec).coerceAtMost(600_000L)
}

/** 格式化 HUD 中的缓冲时长、实时下载速率与堆外预读占用。 */
internal fun formatBufferHudText(
    bufferedAheadMs: Long,
    downloadBytesPerSec: Long,
    readAheadMb: Int,
): String {
    val bufferedSec = (bufferedAheadMs.coerceAtLeast(0L) / 1000L)
    val speedText = when {
        downloadBytesPerSec >= 1024L * 1024L -> "%.1f MB/s".format(downloadBytesPerSec / (1024.0 * 1024.0))
        downloadBytesPerSec >= 1024L -> "%d KB/s".format(downloadBytesPerSec / 1024L)
        else -> "空闲"
    }
    return buildString {
        append("已缓冲 ${bufferedSec}s · $speedText")
        if (readAheadMb > 0) append(" · 堆外预读 ${readAheadMb}M")
    }
}


