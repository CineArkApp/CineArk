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
import app.cineark.tv.core.clientPlatform
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.settings.AudioOutputMode
import app.cineark.tv.core.settings.DolbyVisionCompatMode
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

/** 为 Hero 预告片等轻播放场景构建按 DataSource 独立追踪与释放 Call 的工厂，绝不污染或泄漏共享流媒体连接池。 */
@OptIn(UnstableApi::class)
fun buildSessionTrackedHttpDataSourceFactory(
    streamingClient: OkHttpClient,
    userAgent: String,
    sessionCallRegistry: SessionCallRegistry,
): DataSource.Factory = DataSource.Factory {
    val callTracker = CancellableCallFactory(streamingClient, sessionCallRegistry)
    val upstream = OkHttpDataSource.Factory(callTracker)
        .setUserAgent(userAgent)
        .createDataSource()
    object : DataSource by upstream {
        override fun close() {
            try {
                upstream.close()
            } finally {
                callTracker.releaseCompletedCall()
            }
        }
    }
}

@OptIn(UnstableApi::class)
internal fun buildBufferingDataSourceFactory(
    streamingClient: OkHttpClient,
    bandwidthMeter: RealtimeBandwidthMeter,
    redirectCache: ConcurrentHashMap<String, Uri>,
    bufferSlot: SessionDirectBufferSlot?,
    requiredHttpHeaders: Map<String, String> = emptyMap(),
    sessionCallRegistry: SessionCallRegistry? = null,
    sessionFailoverCount: AtomicInteger = AtomicInteger(0),
    expectedBitrateBpsProvider: () -> Long? = { null },
    prefetchedHead: PrefetchedHeadChunk? = null,
): DataSource.Factory {
    val userAgent = resolveEffectiveUserAgent(requiredHttpHeaders)
    return DataSource.Factory {
        val callTracker = CancellableCallFactory(streamingClient, sessionCallRegistry)
        val okHttpSource = OkHttpDataSource.Factory(callTracker)
            .setUserAgent(userAgent)
            .setTransferListener(bandwidthMeter)
            .createDataSource()
        val withRedirect = SessionRedirectDataSource(
            upstream = okHttpSource,
            redirectCache = redirectCache,
            onCancelUpstream = callTracker::cancelActiveCall,
            onCompletedUpstream = callTracker::releaseCompletedCall,
            onResetOpen = callTracker::resetCancelledForOpen,
            isUpstreamCancelled = callTracker::isActiveCallCancelled,
            expectedBitrateBpsProvider = expectedBitrateBpsProvider,
            sessionFailoverCount = sessionFailoverCount,
        )
        val withHeadReuse = if (prefetchedHead != null) {
            PrefetchedHeadDataSource(withRedirect, prefetchedHead)
        } else {
            withRedirect
        }
        if (bufferSlot != null && bufferSlot.capacityBytes > 0) {
            SingleStreamReadAheadDataSource(
                upstream = withHeadReuse,
                bufferSlot = bufferSlot,
                onCancelUpstream = callTracker::cancelActiveCall,
            )
        } else {
            withHeadReuse
        }
    }
}

internal const val DEFAULT_MIN_FREE_HEAP_BYTES: Long = 32L * 1024L * 1024L
internal const val DEFAULT_HARD_MIN_FREE_HEAP_BYTES: Long = 16L * 1024L * 1024L
internal const val DEFAULT_RESUME_FREE_HEAP_BYTES: Long = 48L * 1024L * 1024L
internal const val DEFAULT_CRITICAL_HEAP_USED_PERCENT: Int = 85
internal const val DEFAULT_RESUME_HEAP_USED_PERCENT: Int = 78
internal const val HEAP_GUARD_MIN_BUFFERED_US: Long = 10_000_000L
internal const val HEAP_GUARD_HYSTERESIS_RESUME_US: Long = 5_000_000L
internal const val EMERGENCY_CRITICAL_BUFFER_US: Long = 1_500_000L
internal const val EMERGENCY_FORWARD_BUFFER_US: Long = 4_000_000L
internal const val EMERGENCY_FORWARD_BUFFER_EXIT_US: Long = 6_000_000L
internal const val NEXT_EPISODE_PRELOAD_TARGET_US: Long = 30_000_000L

/** 查询当前进程实时剩余可用 JVM 堆字节数（maxMemory - usedMemory）。 */
internal fun queryRemainingJvmHeapBytes(): Long {
    val rt = Runtime.getRuntime()
    val used = (rt.totalMemory() - rt.freeMemory()).coerceAtLeast(0L)
    return (rt.maxMemory() - used).coerceAtLeast(0L)
}

internal fun queryMaxJvmHeapBytes(): Long = Runtime.getRuntime().maxMemory().coerceAtLeast(0L)

/** 纯函数：判定 JVM 堆是否真正进入危急低水位（剩余 < 32MB 且占用 ≥ 85%，或低于 16MB 硬底线），避免 ART 未 GC 垃圾误触发限速。 */
internal fun isJvmHeapCriticallyLow(
    freeHeapBytes: Long,
    maxHeapBytes: Long = 0L,
    minFreeHeapBytes: Long = DEFAULT_MIN_FREE_HEAP_BYTES,
): Boolean {
    val hardFloor = DEFAULT_HARD_MIN_FREE_HEAP_BYTES.coerceAtMost(minFreeHeapBytes)
    if (freeHeapBytes < hardFloor) return true
    if (freeHeapBytes >= minFreeHeapBytes) return false
    if (maxHeapBytes <= 0L) return true
    val usedBytes = (maxHeapBytes - freeHeapBytes).coerceAtLeast(0L)
    return usedBytes * 100L >= maxHeapBytes * DEFAULT_CRITICAL_HEAP_USED_PERCENT
}

/** 纯函数：判定 JVM 堆是否已回落至安全恢复水位（剩余 ≥ 48MB 且占用 ≤ 78%）。 */
internal fun isJvmHeapRecovered(
    freeHeapBytes: Long,
    maxHeapBytes: Long = 0L,
    resumeFreeHeapBytes: Long = DEFAULT_RESUME_FREE_HEAP_BYTES,
): Boolean {
    if (freeHeapBytes < resumeFreeHeapBytes) return false
    if (maxHeapBytes <= 0L) return true
    val usedBytes = (maxHeapBytes - freeHeapBytes).coerceAtLeast(0L)
    return usedBytes * 100L <= maxHeapBytes * DEFAULT_RESUME_HEAP_USED_PERCENT
}

/** 纯函数：当已缓冲不少于 10s 且实时剩余堆跌破危急红线时暂停继续拉流，防止低内存设备 OOM。 */
internal fun shouldAllowBufferedLoadByHeap(
    bufferedDurationUs: Long,
    freeHeapBytes: Long,
    minBufferedUs: Long = HEAP_GUARD_MIN_BUFFERED_US,
    minFreeHeapBytes: Long = DEFAULT_MIN_FREE_HEAP_BYTES,
    maxHeapBytes: Long = 0L,
): Boolean {
    if (bufferedDurationUs < minBufferedUs) return true
    return !isJvmHeapCriticallyLow(freeHeapBytes, maxHeapBytes, minFreeHeapBytes)
}

/** 纯函数：下一集预加载必须同时满足堆预算未超限且剩余可用 JVM 堆未处于低水位。 */
internal fun shouldAllowPreloadByBudgetAndHeap(
    allocatedBytes: Int,
    targetBufferBytes: Int,
    freeHeapBytes: Long,
    minFreeHeapBytes: Long = DEFAULT_MIN_FREE_HEAP_BYTES,
    maxHeapBytes: Long = 0L,
): Boolean = (targetBufferBytes <= 0 || allocatedBytes < targetBufferBytes) &&
    !isJvmHeapCriticallyLow(freeHeapBytes, maxHeapBytes, minFreeHeapBytes)

/** 判断当前播放进度是否达到触发下一集无缝预加载的条件（达到触发百分比，或当前集缓冲已至文件尾且进度 ≥ 70%）。 */
fun shouldTriggerNextEpisodePreload(
    positionMs: Long,
    durationMs: Long,
    bufferedPositionMs: Long,
    triggerPercent: Int,
): Boolean {
    if (durationMs < 60_000L || positionMs <= 0L) return false
    val progressPct = (positionMs * 100.0) / durationMs.toDouble()
    val clampedTrigger = triggerPercent.coerceIn(75, 95)
    if (progressPct >= clampedTrigger) return true
    val reachedTailEof = bufferedPositionMs >= (durationMs - 2_000L) && progressPct >= 70.0
    return reachedTailEof
}

internal fun isHlsPlaySource(source: PlaySource): Boolean =
    source.container.equals("ts", ignoreCase = true) ||
        source.container.equals("m3u8", ignoreCase = true) ||
        source.streamUrl.contains(".m3u8", ignoreCase = true)

internal fun isSourceAssLikely(
    externalSubtitles: List<ExternalSubtitle>,
    isAssActive: Boolean = false,
    hasAssTrack: Boolean = false,
): Boolean = isAssActive || hasAssTrack || externalSubtitles.any {
    it.codec.equals("ass", ignoreCase = true) || it.codec.equals("ssa", ignoreCase = true)
}

/**
 * 判定两集之间能否安全复用同一个 ExoPlayer 进行原生 Playlist 下一集预加载：
 * - 任一集涉及 ASS/SSA 特效字幕时保守回退标准重载，避免 libass 跨 MediaItem 残留状态；
 * - 仅限直连流且同源主机、请求头与透传头一致时复用，其余情况静默回退常规切集。
 */
internal fun canReusePlayerForPreloadedNextEpisode(
    currentSource: PlaySource,
    nextSource: PlaySource,
    currentAssLikely: Boolean,
    nextAssLikely: Boolean,
    pipelineConfig: PlayerPipelineConfig? = null,
    targetAudioOutputMode: AudioOutputMode? = null,
    targetDvCompatMode: DolbyVisionCompatMode? = null,
    currentForcePcmAudioForSpeed: Boolean? = null,
    currentPlaybackSpeed: Float = 1f,
    nextSourceDvProfile: String? = pipelineConfig?.sourceDvProfile,
): Boolean {
    if (pipelineConfig != null && !pipelineConfig.isCompatibleForPreloadedNextEpisode(
            targetAudioOutputMode = targetAudioOutputMode ?: pipelineConfig.configuredAudioOutputMode,
            targetDvCompatMode = targetDvCompatMode ?: pipelineConfig.dvCompatMode,
            currentForcePcmAudioForSpeed = currentForcePcmAudioForSpeed ?: pipelineConfig.forcePcmAudioForSpeed,
            currentPlaybackSpeed = currentPlaybackSpeed,
            nextSourceDvProfile = nextSourceDvProfile,
        )
    ) {
        return false
    }
    if (currentAssLikely || nextAssLikely) return false
    if (isHlsPlaySource(currentSource) || isHlsPlaySource(nextSource)) return false
    if (!currentSource.directPlay || !nextSource.directPlay ||
        !MediaBrowserApiClient.sameUrlHost(currentSource.streamUrl, nextSource.streamUrl)
    ) return false
    if (currentSource.requestHeaders != nextSource.requestHeaders) return false
    val curReq = MediaBrowserApiClient.sanitizeRequiredHttpHeaders(currentSource.requiredHttpHeaders)
    val nextReq = MediaBrowserApiClient.sanitizeRequiredHttpHeaders(nextSource.requiredHttpHeaders)
    return curReq == nextReq
}

/**
 * 带 JVM 危急堆水位迟滞熔断保护的自适应 LoadControl：
 * - 仅当已缓冲 ≥ 10s 且剩余可用堆真正跌破危急水位（< 32MB 且占用 ≥ 85%，或 < 16MB 硬底线）时进入暂停态；
 * - 进入暂停态后保持迟滞窗口（缓冲回落至 ≤ 5s 或堆恢复至 ≥ 48MB 且占用 ≤ 78% 才恢复），杜绝 10s 边界高频启停与 TCP Zero-Window；
 * - 若 4K 高码率因 backBuffer 叠加顶到 targetBufferBytes 导致前向缓冲不足 4s 且堆充裕，允许短时应急补齐防卡顿；
 * - 下一集 Playlist 预加载共享同一套内存上限与恢复水位红线，绝不与当前集争抢关键内存。
 */
@OptIn(UnstableApi::class)
internal class HeapGuardedLoadControl(
    private val delegate: DefaultLoadControl,
    private val targetBufferBytes: Int,
    private val minFreeHeapBytes: Long = DEFAULT_MIN_FREE_HEAP_BYTES,
    private val resumeFreeHeapBytes: Long = DEFAULT_RESUME_FREE_HEAP_BYTES,
    private val minBufferedUsForGuard: Long = HEAP_GUARD_MIN_BUFFERED_US,
    private val freeHeapBytesProvider: () -> Long = ::queryRemainingJvmHeapBytes,
    private val maxHeapBytesProvider: () -> Long = ::queryMaxJvmHeapBytes,
) : LoadControl {

    @Volatile
    private var heapThrottled: Boolean = false

    @Volatile
    private var emergencyFilling: Boolean = false

    override fun onPrepared(playerId: PlayerId) {
        heapThrottled = false
        emergencyFilling = false
        delegate.onPrepared(playerId)
    }

    override fun onTracksSelected(
        parameters: LoadControl.Parameters,
        trackGroups: TrackGroupArray,
        trackSelections: Array<out ExoTrackSelection?>,
    ) = delegate.onTracksSelected(parameters, trackGroups, trackSelections)

    override fun onStopped(playerId: PlayerId) {
        heapThrottled = false
        emergencyFilling = false
        delegate.onStopped(playerId)
    }

    override fun onReleased(playerId: PlayerId) {
        heapThrottled = false
        emergencyFilling = false
        delegate.onReleased(playerId)
    }

    override fun getAllocator(playerId: PlayerId): Allocator = delegate.getAllocator(playerId)

    override fun getBackBufferDurationUs(playerId: PlayerId): Long = delegate.getBackBufferDurationUs(playerId)

    override fun retainBackBufferFromKeyframe(playerId: PlayerId): Boolean =
        delegate.retainBackBufferFromKeyframe(playerId)

    override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean {
        val freeHeap = freeHeapBytesProvider()
        val maxHeap = maxHeapBytesProvider()
        if (!delegate.shouldContinueLoading(parameters)) {
            val allocatedBytes = runCatching { delegate.getAllocator(parameters.playerId).totalBytesAllocated }.getOrDefault(0)
            val isCriticallyDry = parameters.bufferedDurationUs < EMERGENCY_CRITICAL_BUFFER_US
            val ceilingPercent = if (isCriticallyDry) 200L else 160L
            val emergencyCeiling = if (targetBufferBytes > 0) (targetBufferBytes.toLong() * ceilingPercent) / 100L else Long.MAX_VALUE
            val heapSafe = !isJvmHeapCriticallyLow(freeHeap, maxHeap, minFreeHeapBytes)
            if (!heapSafe || allocatedBytes.toLong() >= emergencyCeiling) {
                emergencyFilling = false
                return false
            }
            if (emergencyFilling) {
                if (parameters.bufferedDurationUs >= EMERGENCY_FORWARD_BUFFER_EXIT_US) {
                    emergencyFilling = false
                    return false
                }
                heapThrottled = false
                return true
            }
            if (parameters.bufferedDurationUs < EMERGENCY_FORWARD_BUFFER_US) {
                emergencyFilling = true
                heapThrottled = false
                return true
            }
            return false
        }
        emergencyFilling = false
        if (heapThrottled) {
            val resumeByDrain = parameters.bufferedDurationUs <= HEAP_GUARD_HYSTERESIS_RESUME_US
            val resumeByHeap = isJvmHeapRecovered(freeHeap, maxHeap, resumeFreeHeapBytes)
            if (!resumeByDrain && !resumeByHeap) return false
            heapThrottled = false
        }
        if (parameters.bufferedDurationUs >= minBufferedUsForGuard &&
            isJvmHeapCriticallyLow(freeHeap, maxHeap, minFreeHeapBytes)
        ) {
            heapThrottled = true
            return false
        }
        return true
    }

    override fun shouldContinuePreloading(
        playerId: PlayerId,
        timeline: Timeline,
        mediaPeriodId: MediaSource.MediaPeriodId,
        bufferedDurationUs: Long,
    ): Boolean {
        if (heapThrottled || emergencyFilling) return false
        if (!delegate.shouldContinuePreloading(playerId, timeline, mediaPeriodId, bufferedDurationUs)) {
            return false
        }
        val allocatedBytes = runCatching { delegate.getAllocator(playerId).totalBytesAllocated }.getOrDefault(0)
        return shouldAllowPreloadByBudgetAndHeap(
            allocatedBytes = allocatedBytes,
            targetBufferBytes = targetBufferBytes,
            freeHeapBytes = freeHeapBytesProvider(),
            minFreeHeapBytes = resumeFreeHeapBytes,
            maxHeapBytes = maxHeapBytesProvider(),
        )
    }

    override fun shouldStartPlayback(parameters: LoadControl.Parameters): Boolean =
        delegate.shouldStartPlayback(parameters)
}

@OptIn(UnstableApi::class)
internal fun buildAdaptiveLoadControl(
    config: PlaybackBufferConfig,
    freeHeapBytesProvider: () -> Long = ::queryRemainingJvmHeapBytes,
    maxHeapBytesProvider: () -> Long = ::queryMaxJvmHeapBytes,
): LoadControl {
    val delegate = DefaultLoadControl.Builder()
        .setBufferDurationsMs(
            config.minBufferMs,
            config.maxBufferMs,
            config.bufferForPlaybackMs,
            config.bufferForPlaybackAfterRebufferMs,
        )
        .setTargetBufferBytes(config.targetBufferBytes)
        .setPrioritizeTimeOverSizeThresholds(false)
        .setBackBuffer(config.backBufferMs, config.retainBackBufferFromKeyframe)
        .build()
    return HeapGuardedLoadControl(
        delegate = delegate,
        targetBufferBytes = config.targetBufferBytes,
        freeHeapBytesProvider = freeHeapBytesProvider,
        maxHeapBytesProvider = maxHeapBytesProvider,
    )
}

