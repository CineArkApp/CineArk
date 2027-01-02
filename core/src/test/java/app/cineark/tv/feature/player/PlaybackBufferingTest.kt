package app.cineark.tv.feature.player

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.Timeline
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SinglePeriodTimeline
import app.cineark.tv.core.data.net.StreamingHttpPool
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.server.ExternalSubtitle
import app.cineark.tv.feature.server.PlaySource
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okio.Timeout
import okio.buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

class PlaybackBufferingTest {

    @Test
    fun rejectMediaBrowserDynamicEndpointsAndOriginChanges() {
        val origin = "https://box.test:8443"
        val api = app.cineark.tv.feature.server.MediaBrowserApiClient
        assertFalse(api.sameUrlHost(origin, "http://box.test:8443/v"))
        assertFalse(api.sameUrlHost(origin, "https://box.test/v"))
        for (path in listOf("master.m3u8", "hls1/main/0.ts", "stream", "stream?Static=false",
            "stream?STATIC=true&static=false", "stream.mkv?static=true&TranscodingReasons=video")) {
            val url = Request.Builder().url("$origin/sub/emby/Videos/42/$path").build().url
            assertFalse(path, api.allowsOriginalMediaRequest(url))
        }
        assertTrue(api.allowsOriginalMediaRequest(Request.Builder().url("$origin/Videos/42/stream.mkv?Static=true").build().url))
        assertTrue(api.allowsOriginalMediaRequest(Request.Builder().url("https://cdn.test/signed/native.m3u8").build().url))
    }

    @Test
    fun resolvePlaybackBufferConfigAdaptsByModeBitrateAndRamLimits() {
        val autoSettings = AppSettingsStore.Settings(playbackBufferMode = "自动", readAheadEnabled = true)
        val normalCfg = resolvePlaybackBufferConfig(
            settings = autoSettings,
            streamBitrateBps = 12_000_000L,
            largeMemoryClassMb = 512,
            totalRamMb = 4096L,
        )
        assertEquals(50_000, normalCfg.maxBufferMs)
        assertEquals(1_000, normalCfg.bufferForPlaybackMs)
        assertEquals(2_500, normalCfg.bufferForPlaybackAfterRebufferMs)
        assertEquals(6_000, normalCfg.backBufferMs)
        assertTrue(normalCfg.retainBackBufferFromKeyframe)
        assertTrue(normalCfg.readAheadBytes > 0)

        val unknownBitrateCfg = resolvePlaybackBufferConfig(
            settings = autoSettings,
            streamBitrateBps = null,
            largeMemoryClassMb = 512,
            totalRamMb = 4096L,
        )
        assertEquals(75_000, unknownBitrateCfg.maxBufferMs)
        assertEquals(1_000, unknownBitrateCfg.bufferForPlaybackMs)
        assertEquals(3_000, unknownBitrateCfg.backBufferMs)
        assertFalse(unknownBitrateCfg.retainBackBufferFromKeyframe)
        assertTrue(
            "未知码率（如 .strm）自动模式应分配高于常规低码率的缓冲预算",
            unknownBitrateCfg.targetBufferBytes + unknownBitrateCfg.readAheadBytes >
                normalCfg.targetBufferBytes + normalCfg.readAheadBytes,
        )

        val highBitrateCfg = resolvePlaybackBufferConfig(
            settings = autoSettings,
            streamBitrateBps = 45_000_000L,
            largeMemoryClassMb = 512,
            totalRamMb = 4096L,
        )
        assertEquals(90_000, highBitrateCfg.maxBufferMs)
        assertEquals(1_500, highBitrateCfg.bufferForPlaybackMs)
        assertEquals(4_000, highBitrateCfg.bufferForPlaybackAfterRebufferMs)
        assertEquals(3_000, highBitrateCfg.backBufferMs)
        assertFalse(highBitrateCfg.retainBackBufferFromKeyframe)
        assertTrue(highBitrateCfg.targetBufferBytes + highBitrateCfg.readAheadBytes > normalCfg.targetBufferBytes + normalCfg.readAheadBytes)

        val ultraHighBitrateCfg = resolvePlaybackBufferConfig(
            settings = autoSettings,
            streamBitrateBps = 76_000_000L,
            largeMemoryClassMb = 512,
            totalRamMb = 4096L,
        )
        assertEquals(90_000, ultraHighBitrateCfg.maxBufferMs)
        assertEquals(2_000, ultraHighBitrateCfg.backBufferMs)
        assertFalse(ultraHighBitrateCfg.retainBackBufferFromKeyframe)
        assertTrue(ultraHighBitrateCfg.targetBufferBytes >= 96 * 1024 * 1024)
        assertTrue(ultraHighBitrateCfg.readAheadBytes >= 64 * 1024 * 1024)

        val customCfg = resolvePlaybackBufferConfig(
            settings = AppSettingsStore.Settings(
                playbackBufferMode = "自定义",
                customBufferDurationSec = 120,
                customBufferMemoryMb = 256,
                readAheadEnabled = true,
            ),
            streamBitrateBps = 60_000_000L,
            largeMemoryClassMb = 192,
            totalRamMb = 1500L,
        )
        assertEquals(120_000, customCfg.maxBufferMs)
        // 低内存设备 + 超高码率必须严格封顶并收缩回看缓冲、关闭关键帧对齐回看，防止 OOM/LMK 与前向缓冲饿死
        assertTrue(customCfg.targetBufferBytes <= 65 * 1024 * 1024)
        assertTrue(customCfg.readAheadBytes <= 24 * 1024 * 1024)
        assertEquals(2_000, customCfg.backBufferMs)
        assertFalse(customCfg.retainBackBufferFromKeyframe)

        val midRamCfg = resolvePlaybackBufferConfig(
            settings = autoSettings,
            streamBitrateBps = 12_000_000L,
            largeMemoryClassMb = 256,
            totalRamMb = 2048L,
        )
        assertEquals(4_000, midRamCfg.backBufferMs)

        val disabledReadAhead = resolvePlaybackBufferConfig(
            settings = autoSettings.copy(readAheadEnabled = false),
            streamBitrateBps = 45_000_000L,
            largeMemoryClassMb = 512,
            totalRamMb = 4096L,
        )
        assertEquals(0, disabledReadAhead.readAheadBytes)
        assertEquals(2_000, disabledReadAhead.bufferForPlaybackMs)

        val hlsCfg = resolvePlaybackBufferConfig(
            settings = autoSettings,
            streamBitrateBps = 45_000_000L,
            largeMemoryClassMb = 512,
            totalRamMb = 4096L,
            isHls = true,
        )
        assertEquals(0, hlsCfg.readAheadBytes)
    }

    @Test
    fun heapGuardOnlyThrottlesOnCriticalHeapAndUsesSmoothHysteresis() {
        val mb = 1024L * 1024L
        // 缓冲不足 10s 时即使剩余堆危急也放行，避免直接卡死起播
        assertTrue(shouldAllowBufferedLoadByHeap(bufferedDurationUs = 9_000_000L, freeHeapBytes = 12 * mb, maxHeapBytes = 256 * mb))
        // 剩余 48MB（旧 64MB 阈值会误杀，如今放行继续满速缓冲）
        assertTrue(shouldAllowBufferedLoadByHeap(bufferedDurationUs = 20_000_000L, freeHeapBytes = 48 * mb, maxHeapBytes = 256 * mb))
        // 剩余 28MB 且已占 89%（>=85%）→ 真正危急，触发熔断停拉
        assertFalse(shouldAllowBufferedLoadByHeap(bufferedDurationUs = 10_000_000L, freeHeapBytes = 28 * mb, maxHeapBytes = 256 * mb))
        // 剩余 < 16MB 硬底线无论比例都熔断
        assertFalse(shouldAllowBufferedLoadByHeap(bufferedDurationUs = 10_000_000L, freeHeapBytes = 15 * mb, maxHeapBytes = 96 * mb))
        // 剩余 >= 32MB → 允许继续缓冲
        assertTrue(shouldAllowBufferedLoadByHeap(bufferedDurationUs = 25_000_000L, freeHeapBytes = 32 * mb, maxHeapBytes = 256 * mb))

        // 下一集预加载必须同时满足预算未满且剩余可用堆充足
        assertTrue(shouldAllowPreloadByBudgetAndHeap(allocatedBytes = 40 * 1024 * 1024, targetBufferBytes = 64 * 1024 * 1024, freeHeapBytes = 80 * mb, maxHeapBytes = 256 * mb))
        assertFalse(shouldAllowPreloadByBudgetAndHeap(allocatedBytes = 64 * 1024 * 1024, targetBufferBytes = 64 * 1024 * 1024, freeHeapBytes = 128 * mb, maxHeapBytes = 256 * mb))
        assertFalse(shouldAllowPreloadByBudgetAndHeap(allocatedBytes = 16 * 1024 * 1024, targetBufferBytes = 64 * 1024 * 1024, freeHeapBytes = 20 * mb, maxHeapBytes = 256 * mb))

        // 端到端测试 HeapGuardedLoadControl 迟滞窗口（杜绝 10s 边界高频抖动）
        val freeHeap = AtomicLong(24 * mb)
        val maxHeap = 256 * mb
        val cfg = resolvePlaybackBufferConfig(
            settings = AppSettingsStore.Settings(playbackBufferMode = "自动", readAheadEnabled = true),
            streamBitrateBps = 20_000_000L,
            largeMemoryClassMb = 256,
            totalRamMb = 2048L,
        )
        val loadControl = buildAdaptiveLoadControl(
            config = cfg,
            freeHeapBytesProvider = { freeHeap.get() },
            maxHeapBytesProvider = { maxHeap },
        )
        val pid = PlayerId.UNSET
        loadControl.onPrepared(pid)
        val timeline = SinglePeriodTimeline(
            /* durationUs = */ 600_000_000L,
            /* isSeekable = */ true,
            /* isDynamic = */ false,
            /* useLiveConfiguration = */ false,
            /* manifest = */ null,
            /* mediaItem = */ MediaItem.EMPTY,
        )
        val periodId = MediaSource.MediaPeriodId(timeline.getUidOfPeriod(0))
        fun params(bufferedUs: Long) = LoadControl.Parameters(
            pid,
            timeline,
            periodId,
            0L,
            bufferedUs,
            1.0f,
            true,
            false,
            C.TIME_UNSET,
            0L,
        )
        // 低于 10s 允许加载
        assertTrue(loadControl.shouldContinueLoading(params(8_000_000L)))
        // 到达 10s 且堆危急 → 进入暂停态
        assertFalse(loadControl.shouldContinueLoading(params(10_500_000L)))
        // 即使回落到 9.5s / 6s 仍在迟滞窗口内，禁止高频抖动恢复
        assertFalse(loadControl.shouldContinueLoading(params(9_500_000L)))
        assertFalse(loadControl.shouldContinueLoading(params(6_000_000L)))
        // 排空至 <= 5s 后平滑恢复拉流
        assertTrue(loadControl.shouldContinueLoading(params(5_000_000L)))
        // 再次进入暂停态后，若 GC 回收使堆恢复至 >= 48MB 且占用 <= 78%（如 64MB/256MB=75%），立即恢复
        assertFalse(loadControl.shouldContinueLoading(params(10_500_000L)))
        freeHeap.set(64 * mb)
        assertTrue(loadControl.shouldContinueLoading(params(9_000_000L)))
    }

    @Test
    fun nextEpisodePreloadTriggersByPercentOrTailEofAndGuardsAssAndCrossHost() {
        val dur = 1_000_000L // ~16.7min
        assertFalse(shouldTriggerNextEpisodePreload(positionMs = 500_000L, durationMs = dur, bufferedPositionMs = 560_000L, triggerPercent = 90))
        // 达到 90% 触发
        assertTrue(shouldTriggerNextEpisodePreload(positionMs = 900_000L, durationMs = dur, bufferedPositionMs = 930_000L, triggerPercent = 90))
        // 进度 75% 但当前集已缓冲到 EOF（零并发连接）→ 允许提前预载
        assertTrue(shouldTriggerNextEpisodePreload(positionMs = 750_000L, durationMs = dur, bufferedPositionMs = 999_000L, triggerPercent = 90))
        // 进度不足 70% 即使已缓存到 EOF 也不提前拉下集
        assertFalse(shouldTriggerNextEpisodePreload(positionMs = 600_000L, durationMs = dur, bufferedPositionMs = 1_000_000L, triggerPercent = 90))
        // 极短视频 (<60s) 不触发
        assertFalse(shouldTriggerNextEpisodePreload(positionMs = 45_000L, durationMs = 50_000L, bufferedPositionMs = 50_000L, triggerPercent = 80))

        val ep1 = PlaySource(
            itemId = "ep1",
            streamUrl = "https://emby.home.test/Videos/1/stream.mkv",
            container = "mkv",
            directPlay = true,
            requestHeaders = mapOf("X-Emby-Token" to "tok"),
        )
        val ep2 = PlaySource(
            itemId = "ep2",
            streamUrl = "https://emby.home.test/Videos/2/stream.mkv",
            container = "mkv",
            directPlay = true,
            requestHeaders = mapOf("X-Emby-Token" to "tok"),
        )
        assertTrue(canReusePlayerForPreloadedNextEpisode(ep1, ep2, currentAssLikely = false, nextAssLikely = false))
        // ASS 字幕保守回退标准重载
        assertFalse(canReusePlayerForPreloadedNextEpisode(ep1, ep2, currentAssLikely = true, nextAssLikely = false))
        assertFalse(canReusePlayerForPreloadedNextEpisode(ep1, ep2, currentAssLikely = false, nextAssLikely = true))
        val assSub = ExternalSubtitle(index = 3, language = "zh", title = "特效字幕", codec = "ass", url = "https://emby.home.test/sub.ass")
        assertTrue(isSourceAssLikely(listOf(assSub)))
        // HLS 流回退标准重载
        val hlsEp2 = ep2.copy(streamUrl = "https://emby.home.test/Videos/2/master.m3u8", container = "m3u8", directPlay = false)
        assertFalse(canReusePlayerForPreloadedNextEpisode(ep1, hlsEp2, currentAssLikely = false, nextAssLikely = false))
        // 跨主机或透传头变化回退标准重载
        val otherHostEp2 = ep2.copy(streamUrl = "https://cdn2.other.test/2.mkv")
        assertFalse(canReusePlayerForPreloadedNextEpisode(ep1, otherHostEp2, currentAssLikely = false, nextAssLikely = false))
        val diffHeaderEp2 = ep2.copy(requiredHttpHeaders = mapOf("Referer" to "https://drive.test/"))
        assertFalse(canReusePlayerForPreloadedNextEpisode(ep1, diffHeaderEp2, currentAssLikely = false, nextAssLikely = false))
    }

    @Test
    fun shouldEnableReadAheadFiltersSmallRequestsSubtitlesAndManifests() {
        assertTrue(shouldEnableReadAhead("https", "/emby/Videos/1/stream", C.LENGTH_UNSET.toLong(), 32 * 1024 * 1024))
        assertTrue(shouldEnableReadAhead("http", "/movie.mkv", 2L * 1024 * 1024 * 1024, 32 * 1024 * 1024))
        assertFalse(shouldEnableReadAhead("https", "/master.m3u8", C.LENGTH_UNSET.toLong(), 32 * 1024 * 1024))
        assertFalse(shouldEnableReadAhead("https", "/sub.srt", C.LENGTH_UNSET.toLong(), 32 * 1024 * 1024))
        assertFalse(shouldEnableReadAhead("https", "/sub.ass", C.LENGTH_UNSET.toLong(), 32 * 1024 * 1024))
        assertFalse(shouldEnableReadAhead("https", "/movie.mkv", 256L * 1024L, 32 * 1024 * 1024))
        assertFalse(shouldEnableReadAhead("file", "/movie.mkv", C.LENGTH_UNSET.toLong(), 32 * 1024 * 1024))
        assertFalse(shouldEnableReadAhead("https", "/movie.mkv", C.LENGTH_UNSET.toLong(), 0))
    }

    @Test
    fun sessionDirectBufferSlotReusesSingleBufferAndRespectsBorrowAndDispose() {
        val slot = SessionDirectBufferSlot(capacityBytes = 1024)
        val first = slot.borrow()
        assertNotNull(first)
        assertEquals(1024, first!!.capacity())
        // 并发借用返回 null，次要流自动直通
        assertNull(slot.borrow())
        slot.release(first)
        // 归还后 Seek 复用同一块 DirectByteBuffer
        val second = slot.borrow()
        assertSame(first, second)
        slot.release(second!!)
        slot.dispose()
        assertNull(slot.borrow())
    }

    @Test
    fun resilientLoadErrorHandlingPolicyBacksOffAndFailsFastOnPermanentCodes() {
        assertEquals(1_000L, ResilientLoadErrorHandlingPolicy.resolveRetryDelayMs(null, errorCount = 1))
        assertEquals(2_000L, ResilientLoadErrorHandlingPolicy.resolveRetryDelayMs(503, errorCount = 2))
        assertEquals(4_000L, ResilientLoadErrorHandlingPolicy.resolveRetryDelayMs(500, errorCount = 3))
        assertEquals(8_000L, ResilientLoadErrorHandlingPolicy.resolveRetryDelayMs(502, errorCount = 4))
        assertEquals(8_000L, ResilientLoadErrorHandlingPolicy.resolveRetryDelayMs(502, errorCount = 6))
        assertEquals(C.TIME_UNSET, ResilientLoadErrorHandlingPolicy.resolveRetryDelayMs(502, errorCount = 7))
        assertEquals(C.TIME_UNSET, ResilientLoadErrorHandlingPolicy.resolveRetryDelayMs(401, errorCount = 1))
        assertEquals(C.TIME_UNSET, ResilientLoadErrorHandlingPolicy.resolveRetryDelayMs(403, errorCount = 1))
        assertEquals(C.TIME_UNSET, ResilientLoadErrorHandlingPolicy.resolveRetryDelayMs(404, errorCount = 1))
        assertEquals(C.TIME_UNSET, ResilientLoadErrorHandlingPolicy.resolveRetryDelayMs(410, errorCount = 1))
    }

    @Test
    fun formatBufferHudTextFormatsSpeedAndReadAhead() {
        assertEquals("已缓冲 42s · 18.5 MB/s", formatBufferHudText(42_500L, (18.5 * 1024 * 1024).toLong(), 48))
        assertEquals("已缓冲 12s · 512 KB/s", formatBufferHudText(12_000L, 512L * 1024L, 0))
        assertEquals("已缓冲 5s · 已就绪", formatBufferHudText(5_000L, 0L, 0))
        assertEquals("已缓冲 0s · 缓冲中", formatBufferHudText(0L, 0L, 0))
    }

    @Test
    fun createStreamingHttpClientSharesGlobalStreamingPoolIsolatedFromApiClient() {
        val base = OkHttpClient.Builder().build()
        val streaming1 = createStreamingHttpClient(base, primaryUrl = "https://emby.home.test")
        val streaming2 = createStreamingHttpClient(base, primaryUrl = "https://emby.home.test", activePlayback = true)
        assertNotSame("流媒体必须使用独立 ConnectionPool 隔离 API/图片队列", base.connectionPool, streaming1.connectionPool)
        assertNotSame("流媒体必须使用独立 Dispatcher 隔离 maxRequestsPerHost=3 限制", base.dispatcher, streaming1.dispatcher)
        assertSame("预取与播放器应复用同一全局流媒体 ConnectionPool 保证暖连接复用且零泄漏", StreamingHttpPool.sharedStreamingConnectionPool, streaming1.connectionPool)
        assertSame("预取与播放器应复用同一全局流媒体 Dispatcher 避免每会话新建线程池", StreamingHttpPool.sharedStreamingDispatcher, streaming1.dispatcher)
        assertSame(streaming1.connectionPool, streaming2.connectionPool)
        assertSame(streaming1.dispatcher, streaming2.dispatcher)
        assertEquals(16, streaming1.dispatcher.maxRequests)
        assertEquals(6, streaming1.dispatcher.maxRequestsPerHost)
        assertEquals(listOf(okhttp3.Protocol.HTTP_1_1), streaming1.protocols)
        assertEquals(45_000, streaming1.readTimeoutMillis)
        assertTrue(streaming1.networkInterceptors.isNotEmpty())
    }

    @Test
    fun createStreamingHttpClientAttachesPrimaryAuthAndStripsOnCrossHost() {
        val recordedHeaders = mutableListOf<Pair<String, String?>>()
        val base = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                if (req.url.host == "emby.home.test") {
                    okhttp3.Response.Builder()
                        .request(req)
                        .protocol(okhttp3.Protocol.HTTP_1_1)
                        .code(302)
                        .message("Found")
                        .header("Location", "https://cdn.other.test/video.mp4")
                        .build()
                } else {
                    okhttp3.Response.Builder()
                        .request(req)
                        .protocol(okhttp3.Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .build()
                }
            }
            .build()
        val streaming = createStreamingHttpClient(
            baseClient = base,
            primaryUrl = "https://emby.home.test",
            primaryHostHeaders = mapOf("X-Emby-Token" to "tok-123"),
        )
        // 验证同源拦截器补齐鉴权头、跨域重定向剥离鉴权头（直接通过 networkInterceptor 链验证）
        val interceptor = streaming.networkInterceptors.first()
        val primaryReq = okhttp3.Request.Builder().url("https://emby.home.test/stream.mkv").build()
        val crossReq = okhttp3.Request.Builder()
            .url("https://cdn.other.test/video.mp4")
            .header("X-Emby-Token", "tok-123")
            .header("Authorization", "MediaBrowser Token=\"tok-123\"")
            .build()
        val fakeConn = null
        listOf(primaryReq, crossReq).forEach { r ->
            interceptor.intercept(object : okhttp3.Interceptor.Chain {
                override fun request(): okhttp3.Request = r
                override fun proceed(request: okhttp3.Request): okhttp3.Response {
                    recordedHeaders += request.url.host to request.header("X-Emby-Token")
                    return okhttp3.Response.Builder()
                        .request(request)
                        .protocol(okhttp3.Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .build()
                }
                override fun connection(): okhttp3.Connection? = fakeConn
                override fun call(): okhttp3.Call = throw UnsupportedOperationException()
                override fun connectTimeoutMillis(): Int = 1000
                override fun withConnectTimeout(timeout: Int, unit: java.util.concurrent.TimeUnit) = this
                override fun readTimeoutMillis(): Int = 1000
                override fun withReadTimeout(timeout: Int, unit: java.util.concurrent.TimeUnit) = this
                override fun writeTimeoutMillis(): Int = 1000
                override fun withWriteTimeout(timeout: Int, unit: java.util.concurrent.TimeUnit) = this
            })
        }
        assertEquals("emby.home.test" to "tok-123", recordedHeaders[0])
        assertEquals("cdn.other.test" to null, recordedHeaders[1])
    }

    @Test
    fun streamingForwardsOnlyPublicHeadersAcrossOrigins() {
        val captured = mutableMapOf<String, okhttp3.Request>()
        val streaming = createStreamingHttpClient(
            baseClient = OkHttpClient.Builder().build(),
            primaryUrl = "https://emby.home.test",
            primaryHostHeaders = mapOf(
                "X-Emby-Token" to "emby-tok",
                "X-Emby-Authorization" to "Emby Token=\"emby-tok\"",
                "Authorization" to "Emby Token=\"emby-tok\"",
            ),
            requiredHttpHeaders = mapOf(
                "user-agent" to "CustomUA/9.9",
                "Referer" to "https://drive.example/",
                "Cookie" to "sid=abc",
                "Authorization" to "Bearer webdav-token",
                "Host" to "bad.host",
                "Range" to "bytes=0-1",
                "Content-Length" to "123",
                "Bad" to "x\r\ny",
            ),
        )
        val interceptor = streaming.networkInterceptors.first()
        val primaryReq = okhttp3.Request.Builder()
            .url("https://emby.home.test/stream.mkv")
            .header("User-Agent", "CineArk/default")
            .header("Range", "bytes=0-4095")
            .build()
        val crossReq = okhttp3.Request.Builder()
            .url("https://cdn.other.test/video.mkv")
            .header("User-Agent", "CineArk/default")
            .header("X-Emby-Token", "emby-tok")
            .header("X-Emby-Authorization", "Emby Token=\"emby-tok\"")
            .header("Authorization", "Emby Token=\"emby-tok\"")
            .header("Range", "bytes=4096-8191")
            .build()
        listOf(primaryReq, crossReq).forEach { r ->
            interceptor.intercept(object : okhttp3.Interceptor.Chain {
                override fun request(): okhttp3.Request = r
                override fun proceed(request: okhttp3.Request): okhttp3.Response {
                    captured[request.url.host] = request
                    return okhttp3.Response.Builder()
                        .request(request)
                        .protocol(okhttp3.Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .build()
                }
                override fun connection(): okhttp3.Connection? = null
                override fun call(): okhttp3.Call = throw UnsupportedOperationException()
                override fun connectTimeoutMillis(): Int = 1000
                override fun withConnectTimeout(timeout: Int, unit: java.util.concurrent.TimeUnit) = this
                override fun readTimeoutMillis(): Int = 1000
                override fun withReadTimeout(timeout: Int, unit: java.util.concurrent.TimeUnit) = this
                override fun writeTimeoutMillis(): Int = 1000
                override fun withWriteTimeout(timeout: Int, unit: java.util.concurrent.TimeUnit) = this
            })
        }
        val primarySent = captured.getValue("emby.home.test")
        assertEquals("emby-tok", primarySent.header("X-Emby-Token"))
        assertEquals("CustomUA/9.9", primarySent.header("User-Agent"))
        assertEquals("https://drive.example/", primarySent.header("Referer"))
        assertEquals("sid=abc", primarySent.header("Cookie"))
        assertEquals("Bearer webdav-token", primarySent.header("Authorization"))
        assertEquals("bytes=0-4095", primarySent.header("Range"))
        assertNull(primarySent.header("Host"))
        assertNull(primarySent.header("Content-Length"))
        assertNull(primarySent.header("Bad"))

        val crossSent = captured.getValue("cdn.other.test")
        assertNull(crossSent.header("X-Emby-Token"))
        assertNull(crossSent.header("X-Emby-Authorization"))
        assertNull(crossSent.header("Authorization"))
        assertEquals("CustomUA/9.9", crossSent.header("User-Agent"))
        assertNull(crossSent.header("Referer"))
        assertNull(crossSent.header("Cookie"))
        assertEquals("bytes=4096-8191", crossSent.header("Range"))
    }

    @Test
    fun createStreamingHttpClientStripsAllEmbyClientHeadersOnCrossHostRedirect() {
        val captured = mutableMapOf<String, okhttp3.Request>()
        val embyHeaders = mapOf(
            "X-Emby-Token" to "emby-tok",
            "X-Emby-Authorization" to "MediaBrowser Token=\"emby-tok\"",
            "Authorization" to "MediaBrowser Token=\"emby-tok\"",
            "X-Emby-Client" to "CineArk",
            "X-Emby-Device-Name" to "Android TV",
            "X-Emby-Device-Id" to "cineark-tv-uuid-123",
            "X-Emby-Client-Version" to "0.1.8",
        )
        val streaming = createStreamingHttpClient(
            baseClient = OkHttpClient.Builder().build(),
            primaryUrl = "https://emby.home.test",
            primaryHostHeaders = embyHeaders,
            requiredHttpHeaders = mapOf("Referer" to "https://drive.example/"),
        )
        val interceptor = streaming.networkInterceptors.first()
        val primaryReq = okhttp3.Request.Builder().url("https://emby.home.test/stream.mkv").build()
        val crossReq = okhttp3.Request.Builder()
            .url("https://cdn.other.test/video.mkv")
            .apply { embyHeaders.forEach { (k, v) -> header(k, v) } }
            .build()
        listOf(primaryReq, crossReq).forEach { r ->
            interceptor.intercept(object : okhttp3.Interceptor.Chain {
                override fun request(): okhttp3.Request = r
                override fun proceed(request: okhttp3.Request): okhttp3.Response {
                    captured[request.url.host] = request
                    return okhttp3.Response.Builder()
                        .request(request)
                        .protocol(okhttp3.Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .build()
                }
                override fun connection(): okhttp3.Connection? = null
                override fun call(): okhttp3.Call = throw UnsupportedOperationException()
                override fun connectTimeoutMillis(): Int = 1000
                override fun withConnectTimeout(timeout: Int, unit: java.util.concurrent.TimeUnit) = this
                override fun readTimeoutMillis(): Int = 1000
                override fun withReadTimeout(timeout: Int, unit: java.util.concurrent.TimeUnit) = this
                override fun writeTimeoutMillis(): Int = 1000
                override fun withWriteTimeout(timeout: Int, unit: java.util.concurrent.TimeUnit) = this
            })
        }
        val primarySent = captured.getValue("emby.home.test")
        embyHeaders.forEach { (name, expected) ->
            assertEquals("同源请求应保留 $name", expected, primarySent.header(name))
        }
        assertEquals("https://drive.example/", primarySent.header("Referer"))

        val crossSent = captured.getValue("cdn.other.test")
        embyHeaders.keys.forEach { name ->
            assertNull("跨源重定向必须剥离 $name", crossSent.header(name))
        }
        assertNull(crossSent.header("Referer"))
    }

    @Test
    fun resolveEffectiveUserAgentUsesCustomValueCaseInsensitivelyOrFallsBack() {
        assertEquals("Lavf/60", resolveEffectiveUserAgent(mapOf("user-agent" to " Lavf/60 ")))
        assertTrue(resolveEffectiveUserAgent(emptyMap()).startsWith("CineArk/"))
        assertTrue(resolveEffectiveUserAgent(mapOf("User-Agent" to "   ")).startsWith("CineArk/"))
    }

    @Test
    fun singleStreamReadAheadSurvivesConcurrentCloseNullPointerAndIllegalStateException() {
        fun runRace(closeException: RuntimeException) {
            val enteredRead = java.util.concurrent.CountDownLatch(1)
            val allowThrow = java.util.concurrent.CountDownLatch(1)
            val uncaught = java.util.concurrent.atomic.AtomicReference<Throwable?>(null)
            val prevHandler = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { _, t -> uncaught.compareAndSet(null, t) }
            try {
                val fakeUpstream = object : androidx.media3.datasource.DataSource {
                    override fun addTransferListener(transferListener: androidx.media3.datasource.TransferListener) {}
                    override fun open(dataSpec: androidx.media3.datasource.DataSpec): Long = 2L * 1024L * 1024L
                    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                        enteredRead.countDown()
                        try {
                            allowThrow.await(2, java.util.concurrent.TimeUnit.SECONDS)
                        } catch (_: InterruptedException) {
                            // 模拟 OkHttpDataSource.readInternal 在 close 置空 responseByteStream 后的 NPE/ISE
                        }
                        throw closeException
                    }
                    override fun getUri(): android.net.Uri? = null
                    override fun close() {
                        allowThrow.countDown()
                    }
                }
                val slot = SessionDirectBufferSlot(capacityBytes = 1024 * 1024)
                val dataSource = SingleStreamReadAheadDataSource(fakeUpstream, slot)
                dataSource.startReadAhead(2L * 1024L * 1024L)
                assertTrue(enteredRead.await(2, java.util.concurrent.TimeUnit.SECONDS))
                dataSource.close()
                assertNull("预读线程不应抛出未捕获异常", uncaught.get())
                val borrowed = slot.borrow()
                assertNotNull("close 后 DirectByteBuffer 槽位应正常归还复用", borrowed)
                slot.release(borrowed!!)
                slot.dispose()
            } finally {
                Thread.setDefaultUncaughtExceptionHandler(prevHandler)
            }
        }
        runRace(NullPointerException("responseByteStream was null"))
        runRace(IllegalStateException("closed"))
    }

    @Test
    fun singleStreamReadAheadConvertsUnexpectedRuntimeExceptionToIoExceptionWhenOpen() {
        val fakeUpstream = object : androidx.media3.datasource.DataSource {
            override fun addTransferListener(transferListener: androidx.media3.datasource.TransferListener) {}
            override fun open(dataSpec: androidx.media3.datasource.DataSpec): Long = 2L * 1024L * 1024L
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                throw IllegalStateException("unexpected runtime failure")
            }
            override fun getUri(): android.net.Uri? = null
            override fun close() {}
        }
        val slot = SessionDirectBufferSlot(capacityBytes = 1024 * 1024)
        val dataSource = SingleStreamReadAheadDataSource(fakeUpstream, slot)
        dataSource.startReadAhead(2L * 1024L * 1024L)
        var thrown: Exception? = null
        try {
            dataSource.read(ByteArray(64), 0, 64)
        } catch (e: Exception) {
            thrown = e
        } finally {
            dataSource.close()
            slot.dispose()
        }
        assertTrue("未关闭时的运行期异常应转为 IOException 交由 ExoPlayer 处理", thrown is java.io.IOException)
    }

    @Test
    fun sessionRedirectStateSlidingWindowDetectsPostBurstThrottlingCapsFailoversAndGuardsFalsePositives() {
        val cache = ConcurrentHashMap<String, String>()
        val nowMs = AtomicLong(1_000L)
        val failovers = AtomicInteger(0)
        val state = SessionRedirectState(
            redirectCache = cache,
            clockMs = { nowMs.get() },
            slowDetectWindowMs = 6_000L,
            slowMinBytesPerSec = 128L * 1024L,
            sessionFailoverCount = failovers,
            maxFailoversPerSession = 2,
        )
        val origUrl = "https://emby.home.test/Videos/1/stream.mkv"
        val slowCdn = "https://slow-edge.cdn.test/file.mkv"
        val fastCdn = "https://fast-edge.cdn.test/file.mkv"

        // 1. 首次 302 记录到缓存；读流发生真实网络 IOException 时立即驱逐
        assertNull(state.beginOpen(origUrl, contentLength = 2L * 1024 * 1024 * 1024))
        state.recordResolvedRedirect(origUrl, slowCdn)
        assertEquals(slowCdn, cache[origUrl])
        state.onReadFailed()
        assertNull("读流真实异常应立即驱逐慢节点缓存", cache[origUrl])

        // 2. 初始 10s 突发高速（20 MB/s）后被限速至 10 KB/s：8 秒滑动窗口应在 8s 内踢出旧突发并触发换边（不再被 28 分钟累计均值蒙蔽）
        cache[origUrl] = slowCdn
        assertEquals(slowCdn, state.beginOpen(origUrl, contentLength = 2L * 1024 * 1024 * 1024))
        state.markOpenedViaCache(origUrl, slowCdn)
        for (sec in 1..10) {
            nowMs.addAndGet(1_000L)
            assertFalse(state.onReadSucceeded(bytesRead = 20 * 1024 * 1024, readElapsedMs = 1_000L, nowMs = nowMs.get()))
        }
        var triggered = false
        for (sec in 1..10) {
            nowMs.addAndGet(1_000L)
            if (state.onReadSucceeded(bytesRead = 10 * 1024, readElapsedMs = 1_000L, nowMs = nowMs.get())) {
                triggered = true
                break
            }
        }
        assertTrue("突发高速后转限速必须在 8s 滑动窗口内触发慢节点驱逐与换边", triggered)
        assertNull(cache[origUrl])
        assertEquals(1, failovers.get())

        // 3. 同一会话最多自动换边 2 次，第 3 次不再无限重连（防止慢 ISP 死循环）
        cache[origUrl] = slowCdn
        assertEquals(slowCdn, state.beginOpen(origUrl, contentLength = 2L * 1024 * 1024 * 1024))
        state.markOpenedViaCache(origUrl, slowCdn)
        var triggered2 = false
        for (sec in 1..8) {
            nowMs.addAndGet(1_000L)
            if (state.onReadSucceeded(bytesRead = 10 * 1024, readElapsedMs = 1_000L, nowMs = nowMs.get())) {
                triggered2 = true
                break
            }
        }
        assertTrue("第 2 次慢节点换边应允许触发", triggered2)
        assertEquals(2, failovers.get())

        cache[origUrl] = slowCdn
        assertEquals(slowCdn, state.beginOpen(origUrl, contentLength = 2L * 1024 * 1024 * 1024))
        state.markOpenedViaCache(origUrl, slowCdn)
        for (sec in 1..10) {
            nowMs.addAndGet(1_000L)
            assertFalse("超过每会话 2 次上限后不得继续中断播放", state.onReadSucceeded(bytesRead = 10 * 1024, readElapsedMs = 1_000L, nowMs = nowMs.get()))
        }
        assertEquals(slowCdn, cache[origUrl])

        // 4. 小文件 (<4 MiB) 与低码率 (<512 kbps) 跳过慢节点误杀
        val freshFailovers = AtomicInteger(0)
        val guardedState = SessionRedirectState(
            redirectCache = cache,
            clockMs = { nowMs.get() },
            sessionFailoverCount = freshFailovers,
        )
        cache[origUrl] = fastCdn
        guardedState.beginOpen(origUrl, contentLength = 2L * 1024 * 1024)
        guardedState.markOpenedViaCache(origUrl, fastCdn)
        for (sec in 1..8) {
            nowMs.addAndGet(1_000L)
            assertFalse("小于 4 MiB 文件不得触发慢节点换边", guardedState.onReadSucceeded(10 * 1024, 1_000L, nowMs.get()))
        }
        assertEquals(fastCdn, cache[origUrl])

        guardedState.beginOpen(origUrl, contentLength = 50L * 1024 * 1024, expectedBitrateBps = 256_000L)
        guardedState.markOpenedViaCache(origUrl, fastCdn)
        for (sec in 1..8) {
            nowMs.addAndGet(1_000L)
            assertFalse("低码率流 (<512 kbps) 不得误杀", guardedState.onReadSucceeded(24 * 1024, 1_000L, nowMs.get()))
        }
        assertEquals(fastCdn, cache[origUrl])

        // 5. 正常高速流即使中间暂停 60s（不计入活跃读耗时）绝不误驱逐
        guardedState.beginOpen(origUrl, contentLength = 2L * 1024 * 1024 * 1024, expectedBitrateBps = 20_000_000L)
        guardedState.markOpenedViaCache(origUrl, fastCdn)
        nowMs.addAndGet(2_000L)
        assertFalse(guardedState.onReadSucceeded(10 * 1024 * 1024, 2_000L, nowMs.get()))
        nowMs.addAndGet(60_000L)
        assertFalse(guardedState.onReadSucceeded(10 * 1024 * 1024, 2_000L, nowMs.get()))
        assertEquals(fastCdn, cache[origUrl])
        assertEquals(0, freshFailovers.get())
    }

    @Test
    fun cancellationClassificationPreservesHealthyCacheOnSeekAndEvictsOnSocketTimeout() {
        // 主动关闭 / Call 已取消 / InterruptedIOException / Canceled 消息 → 视为取消（不驱逐 302 缓存）
        assertTrue(isCancellationIoError(IOException("Canceled"), closed = false, upstreamCancelled = false))
        assertTrue(isCancellationIoError(IOException("other"), closed = true, upstreamCancelled = false))
        assertTrue(isCancellationIoError(IOException("other"), closed = false, upstreamCancelled = true))
        assertTrue(isCancellationIoError(InterruptedIOException("interrupted"), closed = false, upstreamCancelled = false))
        // 真实 45s SocketTimeoutException（虽继承自 InterruptedIOException）与网络断流 → 非取消（必须驱逐慢 302 节点）
        assertFalse(isCancellationIoError(SocketTimeoutException("timeout"), closed = false, upstreamCancelled = false))
        assertFalse(isCancellationIoError(IOException("Connection reset by peer"), closed = false, upstreamCancelled = false))
    }

    @Test
    fun sessionCallRegistryCancelsOnlyOwnSessionCallsAndResilientPolicyFastRetriesSlowRedirect() {
        val cancelled1 = AtomicBoolean(false)
        val cancelled2 = AtomicBoolean(false)
        fun fakeCall(flag: AtomicBoolean) = object : Call {
            override fun request(): Request = Request.Builder().url("https://cdn.test/v.mkv").build()
            override fun execute(): Response = throw UnsupportedOperationException()
            override fun enqueue(responseCallback: Callback) = Unit
            override fun cancel() { flag.set(true) }
            override fun isExecuted(): Boolean = false
            override fun isCanceled(): Boolean = flag.get()
            override fun timeout(): Timeout = Timeout.NONE
            override fun clone(): Call = this
        }
        val regA = SessionCallRegistry()
        val regB = SessionCallRegistry()
        val c1 = fakeCall(cancelled1)
        val c2 = fakeCall(cancelled2)
        val trackerA = CancellableCallFactory(Call.Factory { c1 }, regA)
        val trackerB = CancellableCallFactory(Call.Factory { c2 }, regB)
        trackerA.newCall(c1.request())
        trackerB.newCall(c2.request())
        assertEquals(1, regA.activeCount())
        assertEquals(1, regB.activeCount())

        // 释放会话 A 只取消会话 A 的请求，绝不波及共享池中的会话 B
        regA.cancelAll()
        assertTrue(cancelled1.get())
        assertFalse(cancelled2.get())
        assertEquals(0, regA.activeCount())
        assertEquals(1, regB.activeCount())

        // 正常完成时注销 Call，避免长片/HLS 累积引用
        trackerB.releaseCompletedCall()
        assertEquals(0, regB.activeCount())

        // SlowRedirectStreamException 在重试策略中走 200ms 快速换边重试，超限后放弃
        assertEquals(200L, ResilientLoadErrorHandlingPolicy.resolveRetryDelayMs(null, errorCount = 1, maxRetries = 6, isSlowRedirect = true))
        assertEquals(C.TIME_UNSET, ResilientLoadErrorHandlingPolicy.resolveRetryDelayMs(null, errorCount = 7, maxRetries = 6, isSlowRedirect = true))
    }

    @Test
    fun heapGuardEmergencyFillUsesFourToSixSecondHysteresisAndBlocksPreload() {
        val mb = 1024L * 1024L
        val cfg = resolvePlaybackBufferConfig(
            settings = AppSettingsStore.Settings(playbackBufferMode = "标准", readAheadEnabled = false),
            streamBitrateBps = 50_000_000L,
            largeMemoryClassMb = 128,
            totalRamMb = 1500L,
        )
        val loadControl = buildAdaptiveLoadControl(
            config = cfg,
            freeHeapBytesProvider = { 96 * mb },
            maxHeapBytesProvider = { 256 * mb },
        )
        val pid = PlayerId.UNSET
        loadControl.onPrepared(pid)
        // 撑满 DefaultAllocator 触发 DefaultLoadControl 的 targetBufferSizeReached=true
        val allocator = loadControl.getAllocator(pid)
        val allocations = mutableListOf<androidx.media3.exoplayer.upstream.Allocation>()
        while (allocator.totalBytesAllocated < cfg.targetBufferBytes) {
            allocations += allocator.allocate()
        }
        val timeline = SinglePeriodTimeline(600_000_000L, true, false, false, null, MediaItem.EMPTY)
        val periodId = MediaSource.MediaPeriodId(timeline.getUidOfPeriod(0))
        fun params(bufferedUs: Long) = LoadControl.Parameters(
            pid, timeline, periodId, 0L, bufferedUs, 1.0f, true, false, C.TIME_UNSET, 0L,
        )
        try {
            // 缓冲 5s 且已达 targetBufferBytes → 不触发应急补齐
            assertFalse(loadControl.shouldContinueLoading(params(5_000_000L)))
            // 跌破 4s → 进入应急补齐模式
            assertTrue(loadControl.shouldContinueLoading(params(3_500_000L)))
            // 经过 4.0s / 5.5s 仍保持应急补齐迟滞窗口（杜绝 4.0s 高频抖动），同时禁止下集预载
            assertTrue(loadControl.shouldContinueLoading(params(4_200_000L)))
            assertTrue(loadControl.shouldContinueLoading(params(5_500_000L)))
            assertFalse(loadControl.shouldContinuePreloading(pid, timeline, periodId, 0L))
            // 达到 >= 6s 后退出应急补齐
            assertFalse(loadControl.shouldContinueLoading(params(6_000_000L)))
            // 退出后在 5.5s 不会重新触发，直到再次跌破 4s
            assertFalse(loadControl.shouldContinueLoading(params(5_500_000L)))
        } finally {
            allocations.forEach { allocator.release(it) }
        }
    }

    @Test
    fun bitrateDetectionIgnoresAudioOnlyForVideoAndBufferSlotIsolatesEpisodeOwnership() {
        // MKV/.strm 有视频轨但 vFmt.bitrate == NO_VALUE 时绝不用纯音频码率 384kbps（避免 HUD 预读时长暴涨 20 倍）
        assertNull(resolveDetectedCombinedBitrateBps(hasVideoTrack = true, videoBitrate = Format.NO_VALUE, audioBitrate = 384_000))
        assertEquals(20_384_000L, resolveDetectedCombinedBitrateBps(hasVideoTrack = true, videoBitrate = 20_000_000, audioBitrate = 384_000))
        assertEquals(384_000L, resolveDetectedCombinedBitrateBps(hasVideoTrack = false, videoBitrate = Format.NO_VALUE, audioBitrate = 384_000))

        // 下集预载借用槽位后，按 ownerKey 读取当前集预读字节应返回 0，防止 Ep 2 字节污染 Ep 1 HUD
        val slot = SessionDirectBufferSlot(capacityBytes = 1024 * 1024)
        val ep2Buf = slot.borrow(ownerKey = "https://emby.test/ep2.mkv")!!
        slot.updateBufferedBytes(512 * 1024)
        assertEquals(0, slot.bufferedBytesForOwner("https://emby.test/ep1.mkv"))
        assertFalse(slot.isInUseByOwner("https://emby.test/ep1.mkv"))
        assertEquals(512 * 1024, slot.bufferedBytesForOwner("https://emby.test/ep2.mkv"))
        assertTrue(slot.isInUseByOwner("https://emby.test/ep2.mkv"))
        slot.release(ep2Buf)
        slot.dispose()
    }

    @Test
    fun cancellableCallFactoryCancelsActiveCallOnCloseUnblockingReadAheadImmediately() {
        val cancelled = AtomicBoolean(false)
        val fakeCall = object : Call {
            override fun request(): Request = Request.Builder().url("https://cdn.test/v.mkv").build()
            override fun execute(): Response = throw UnsupportedOperationException()
            override fun enqueue(responseCallback: Callback) = Unit
            override fun cancel() { cancelled.set(true) }
            override fun isExecuted(): Boolean = true
            override fun isCanceled(): Boolean = cancelled.get()
            override fun timeout(): Timeout = Timeout.NONE
            override fun clone(): Call = this
        }
        val factory = CancellableCallFactory(Call.Factory { fakeCall })
        factory.newCall(fakeCall.request())
        assertFalse(cancelled.get())

        val readStarted = CountDownLatch(1)
        val unblocked = CountDownLatch(1)
        val fakeUpstream = object : DataSource {
            override fun addTransferListener(transferListener: androidx.media3.datasource.TransferListener) {}
            override fun open(dataSpec: DataSpec): Long = 4L * 1024L * 1024L
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                readStarted.countDown()
                // 模拟 Android Conscrypt 阻塞读：忽略 interrupt，仅在 Call.cancel() 后才立刻抛出 IOException
                unblocked.await(5, TimeUnit.SECONDS)
                throw IOException("Canceled")
            }
            override fun getUri(): android.net.Uri? = null
            override fun close() {}
        }
        val slot = SessionDirectBufferSlot(capacityBytes = 512 * 1024)
        val ds = SingleStreamReadAheadDataSource(
            upstream = fakeUpstream,
            bufferSlot = slot,
            onCancelUpstream = {
                factory.cancelActiveCall()
                unblocked.countDown()
            },
        )
        ds.startReadAhead(4L * 1024L * 1024L)
        assertTrue(readStarted.await(2, TimeUnit.SECONDS))
        val closeStart = System.nanoTime()
        ds.close()
        val closeElapsedMs = (System.nanoTime() - closeStart) / 1_000_000L
        assertTrue("close() 必须调用 activeCall.cancel()", cancelled.get())
        assertTrue("取消活跃 Call 后 close() 应远快于 1.5s 超时（实际 ${closeElapsedMs}ms）", closeElapsedMs < 800L)
        val reborrowed = slot.borrow()
        assertNotNull("毫秒级解阻塞后 DirectByteBuffer 槽位应立即归还复用", reborrowed)
        slot.release(reborrowed!!)
        slot.dispose()
    }

    @Test
    fun singleStreamReadAheadCoalescesMicroReadsWithLowWatermarkAndCapsInitialProbe() {
        val upstreamReadCalls = AtomicInteger(0)
        val totalServed = AtomicLong(0L)
        val fakeUpstream = object : DataSource {
            override fun addTransferListener(transferListener: androidx.media3.datasource.TransferListener) {}
            override fun open(dataSpec: DataSpec): Long = 16L * 1024L * 1024L
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                upstreamReadCalls.incrementAndGet()
                val n = minOf(length, 64 * 1024)
                totalServed.addAndGet(n.toLong())
                return n
            }
            override fun getUri(): android.net.Uri? = null
            override fun close() {}
        }
        val capacity = 4 * 1024 * 1024 // 4 MiB
        val slot = SessionDirectBufferSlot(capacityBytes = capacity)
        val ds = SingleStreamReadAheadDataSource(fakeUpstream, slot, chunkBytes = 64 * 1024)
        try {
            // 模拟 pos=0 探测期封顶 2 MiB
            ds.startReadAhead(16L * 1024L * 1024L, initialCapBytes = READAHEAD_PROBE_INITIAL_CAP_BYTES)
            val deadline1 = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
            while (slot.bufferedBytes < READAHEAD_PROBE_INITIAL_CAP_BYTES && System.nanoTime() < deadline1) {
                Thread.sleep(5)
            }
            Thread.sleep(40)
            assertEquals("pos=0 探测期不应超出 2 MiB 封顶", READAHEAD_PROBE_INITIAL_CAP_BYTES, slot.bufferedBytes)

            // 小额读取 16 KB（未达 256 KB 解锁阈值且未达低水位）不应唤醒上游微读
            val callsBeforeMicro = upstreamReadCalls.get()
            val tiny = ByteArray(4 * 1024)
            repeat(4) { assertEquals(4 * 1024, ds.read(tiny, 0, tiny.size)) }
            Thread.sleep(40)
            assertEquals("满缓冲后微小读取不应触发上游微读抖动", callsBeforeMicro, upstreamReadCalls.get())

            // 连续读取超过 256 KB 解锁全量 4 MiB 预读
            val chunk = ByteArray(64 * 1024)
            repeat(4) { assertEquals(chunk.size, ds.read(chunk, 0, chunk.size)) }
            val deadline2 = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
            while (slot.bufferedBytes < capacity && System.nanoTime() < deadline2) {
                Thread.sleep(5)
            }
            assertEquals("稳态读取超过 256KB 后应放开并填满全部 4 MiB 预读缓冲", capacity, slot.bufferedBytes)

            // 满 4 MiB 后再次验证低水位合并（resumeFree = 512 KB）：读取 64 KB 不应唤醒上游
            val callsAtFull = upstreamReadCalls.get()
            assertEquals(chunk.size, ds.read(chunk, 0, chunk.size))
            Thread.sleep(40)
            assertEquals("低于低水位阈值时不应唤醒上游回填", callsAtFull, upstreamReadCalls.get())
        } finally {
            ds.close()
            slot.dispose()
        }
    }

    @Test
    fun realtimeBandwidthMeterHandlesSubSecondBoundariesStartupBurstAndIdleCutoff() {
        val nowMs = AtomicLong(10_000L)
        val meter = RealtimeBandwidthMeter(clockMs = { nowMs.get() })

        // 1. 起播 200ms 内拉取 2 MiB → 速率应为 10 MB/s（不再因按整秒除以 1s 被低估 5 倍）
        meter.recordTransfer(bytesTransferred = 1 * 1024 * 1024)
        nowMs.set(10_200L)
        meter.recordTransfer(bytesTransferred = 1 * 1024 * 1024)
        val burstRate = meter.currentBytesPerSec()
        assertEquals(10L * 1024L * 1024L, burstRate)

        // 2. 持续 10 MB/s 跨越整秒边界 12_050ms（仅过 50ms）不应出现 33% 暴跌
        nowMs.set(10_999L)
        meter.recordTransfer(bytesTransferred = 8 * 1024 * 1024)
        nowMs.set(11_500L)
        meter.recordTransfer(bytesTransferred = 10 * 1024 * 1024)
        nowMs.set(12_050L)
        meter.recordTransfer(bytesTransferred = 512 * 1024)
        val crossSecRate = meter.currentBytesPerSec()
        assertTrue(
            "跨整秒边界速率应维持 ~10 MB/s 而不暴跌（实际 ${crossSecRate / 1024} KB/s）",
            crossSecRate in (9_500L * 1024L)..(10_500L * 1024L),
        )

        // 3. 与 IDLE_CUTOFF_MS (2.5s) 对齐：10_999ms 写入在 13_000ms（仅 2.001s，age==3）不得提前归零
        val meter2 = RealtimeBandwidthMeter(clockMs = { nowMs.get() })
        nowMs.set(10_999L)
        meter2.recordTransfer(bytesTransferred = 2 * 1024 * 1024)
        nowMs.set(13_000L)
        assertTrue("2.001s 内（<=2.5s）速率不应提前归零", meter2.currentBytesPerSec() > 0L)
        nowMs.set(13_500L)
        assertEquals(0L, meter2.currentBytesPerSec())

        // 4. 超过 2.5s 无传输归零，且估算堆外缓冲时长合理（32 MiB / 2,000,000 B/s = 16,777 ms）
        nowMs.set(14_600L)
        assertEquals(0L, meter.currentBytesPerSec())
        assertEquals(16_777L, estimateReadAheadBufferedMs(readAheadBufferedBytes = 32 * 1024 * 1024, streamBitrateBps = 16_000_000L))
        assertEquals(16_777L, estimateReadAheadBufferedMs(readAheadBufferedBytes = 32 * 1024 * 1024, streamBitrateBps = null))
    }

    @Test
    fun prefetchedHeadDataSourceClosesLazyUpstreamAndReleasesBufferSlotWhenClosedDuringOpen() {
        val openCount = AtomicInteger(0)
        val closeCount = AtomicInteger(0)
        val lazyOpenEntered = CountDownLatch(1)
        val releaseLazyOpen = CountDownLatch(1)
        val fakeUpstream = object : DataSource {
            override fun addTransferListener(transferListener: androidx.media3.datasource.TransferListener) = Unit
            override fun open(dataSpec: DataSpec): Long {
                openCount.incrementAndGet()
                lazyOpenEntered.countDown()
                val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
                while (releaseLazyOpen.count > 0L && System.nanoTime() < deadline) {
                    try {
                        releaseLazyOpen.await(20, TimeUnit.MILLISECONDS)
                    } catch (_: InterruptedException) {
                        // Ignore close()'s thread interrupt so open() completes and verifies closedDuringOpen cleanup.
                    }
                }
                return 4096L
            }
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int = C.RESULT_END_OF_INPUT
            override fun getUri(): android.net.Uri? = null
            override fun close() { closeCount.incrementAndGet() }
        }
        val headBytes = ByteArray(1024) { 7 }
        val headChunk = PrefetchedHeadChunk(
            url = "https://cdn.test/prefetched.mkv",
            bytes = headBytes,
            totalLength = 4096L,
        )
        val prefetched = PrefetchedHeadDataSource(fakeUpstream, headChunk)
        val wrappedPrefetched = object : DataSource by prefetched {
            override fun close() {
                prefetched.close()
                releaseLazyOpen.countDown()
            }
        }
        val slot = SessionDirectBufferSlot(capacityBytes = 512 * 1024)
        val readAhead = SingleStreamReadAheadDataSource(
            upstream = wrappedPrefetched,
            bufferSlot = slot,
            chunkBytes = 1024,
        )
        try {
            val spec = DataSpec.Builder().setUri(android.net.TestUri("https://cdn.test/prefetched.mkv")).build()
            assertEquals(4096L, prefetched.open(spec))
            // 预读线程先读完首段 1024B，随后越界进入懒加载 upstream.open()
            readAhead.startReadAhead(4096L)
            assertTrue("预读线程应进入懒加载 upstream.open()", lazyOpenEntered.await(3, TimeUnit.SECONDS))

            // 在 upstream.open() 阻塞期间调用 close()，由 wrappedPrefetched.close() 放行 open()
            readAhead.close()

            assertEquals("open() 与 close() 次数必须严格成对，不得泄漏上游连接", openCount.get(), closeCount.get())
            assertEquals(1, openCount.get())
            val reborrowed = slot.borrow()
            assertNotNull("close() 后槽位必须立即释放可复用", reborrowed)
            slot.release(reborrowed!!)
        } finally {
            releaseLazyOpen.countDown()
            readAhead.close()
            slot.dispose()
        }
    }

    @Test
    fun heapGuardPreventsImminentStarvationAbove160PercentWhenHeapIsHealthy() {
        val mb = 1024L * 1024L
        val freeHeap = AtomicLong(160 * mb)
        val maxHeap = 512 * mb
        val cfg = resolvePlaybackBufferConfig(
            settings = AppSettingsStore.Settings(playbackBufferMode = "标准", readAheadEnabled = false),
            streamBitrateBps = 76_000_000L,
            largeMemoryClassMb = 128,
            totalRamMb = 1500L,
        )
        val loadControl = buildAdaptiveLoadControl(
            config = cfg,
            freeHeapBytesProvider = { freeHeap.get() },
            maxHeapBytesProvider = { maxHeap },
        )
        val pid = PlayerId.UNSET
        loadControl.onPrepared(pid)
        assertFalse("超高码率应关闭 retainBackBufferFromKeyframe", loadControl.retainBackBufferFromKeyframe(pid))
        assertEquals(2_000_000L, loadControl.getBackBufferDurationUs(pid))

        val allocator = loadControl.getAllocator(pid)
        val allocations = mutableListOf<androidx.media3.exoplayer.upstream.Allocation>()
        val target170Pct = (cfg.targetBufferBytes.toLong() * 170L) / 100L
        while (allocator.totalBytesAllocated.toLong() < target170Pct) {
            allocations += allocator.allocate()
        }
        val timeline = SinglePeriodTimeline(600_000_000L, true, false, false, null, MediaItem.EMPTY)
        val periodId = MediaSource.MediaPeriodId(timeline.getUidOfPeriod(0))
        fun params(bufferedUs: Long) = LoadControl.Parameters(
            pid, timeline, periodId, 0L, bufferedUs, 1.0f, true, false, C.TIME_UNSET, 0L,
        )
        try {
            assertFalse(loadControl.shouldContinueLoading(params(2_500_000L)))
            assertTrue(loadControl.shouldContinueLoading(params(1_000_000L)))
            androidx.media3.common.util.Log.setLogLevel(androidx.media3.common.util.Log.LOG_LEVEL_OFF)
            try {
                assertTrue(loadControl.shouldContinueLoading(params(400_000L)))
                freeHeap.set(12 * mb)
                assertFalse(loadControl.shouldContinueLoading(params(400_000L)))
            } finally {
                androidx.media3.common.util.Log.setLogLevel(androidx.media3.common.util.Log.LOG_LEVEL_ALL)
            }
        } finally {
            allocations.forEach { allocator.release(it) }
        }
    }

    @Test
    fun disableStreamingResponseAsyncTimeoutClears2xxBodyTimeoutAndPreservesSocketReadTimeout() {
        val bodyTimeout = okio.Timeout().timeout(45, TimeUnit.SECONDS).deadlineNanoTime(System.nanoTime() + 1_000_000_000L)
        val fakeBody = object : okhttp3.ResponseBody() {
            private val src = okio.Buffer().writeUtf8("stream-payload")
            private val buffered = object : okio.ForwardingSource(src) {
                override fun timeout(): okio.Timeout = bodyTimeout
            }.buffer()
            override fun contentType(): okhttp3.MediaType? = null
            override fun contentLength(): Long = 14L
            override fun source(): okio.BufferedSource = buffered
        }
        val req = Request.Builder().url("https://emby.home.test/Videos/1/stream.mkv?Static=true").build()
        val okResp = Response.Builder()
            .request(req)
            .protocol(okhttp3.Protocol.HTTP_1_1)
            .code(206)
            .message("Partial Content")
            .body(fakeBody)
            .build()
        val redirectTimeout = okio.Timeout().timeout(45, TimeUnit.SECONDS)
        val redirectResp = Response.Builder()
            .request(req)
            .protocol(okhttp3.Protocol.HTTP_1_1)
            .code(302)
            .message("Found")
            .body(object : okhttp3.ResponseBody() {
                private val buffered = object : okio.ForwardingSource(okio.Buffer()) {
                    override fun timeout(): okio.Timeout = redirectTimeout
                }.buffer()
                override fun contentType(): okhttp3.MediaType? = null
                override fun contentLength(): Long = 0L
                override fun source(): okio.BufferedSource = buffered
            })
            .build()

        assertFalse("302 非流响应不得清掉 AsyncTimeout", disableStreamingResponseAsyncTimeout(redirectResp))
        assertEquals(TimeUnit.SECONDS.toNanos(45), redirectTimeout.timeoutNanos())

        val streaming = createStreamingHttpClient(
            baseClient = OkHttpClient.Builder().build(),
            primaryUrl = "https://emby.home.test",
            activePlayback = true,
        )
        assertEquals(45_000, streaming.readTimeoutMillis)
        val interceptor = streaming.networkInterceptors.first()
        interceptor.intercept(object : okhttp3.Interceptor.Chain {
            override fun request(): Request = req
            override fun proceed(request: Request): Response = okResp
            override fun connection(): okhttp3.Connection? = null
            override fun call(): Call = throw UnsupportedOperationException()
            override fun connectTimeoutMillis(): Int = 15_000
            override fun withConnectTimeout(timeout: Int, unit: TimeUnit) = this
            override fun readTimeoutMillis(): Int = 45_000
            override fun withReadTimeout(timeout: Int, unit: TimeUnit) = this
            override fun writeTimeoutMillis(): Int = 25_000
            override fun withWriteTimeout(timeout: Int, unit: TimeUnit) = this
        })
        assertEquals("流式响应体 AsyncTimeout 必须清零以消除 Okio Watchdog 唤醒", 0L, bodyTimeout.timeoutNanos())
        assertFalse("流式响应体 deadline 必须清零", bodyTimeout.hasDeadline())
    }

    @Test
    fun singleStreamReadAheadBatches8KiBReadsAccuratelyAcrossRingWrapAndError() {
        val totalBytes = 600 * 1024
        val sourceData = ByteArray(totalBytes) { ((it * 73 + 19) and 0xFF).toByte() }
        val upstreamPos = AtomicInteger(0)
        val fakeUpstream = object : DataSource {
            override fun addTransferListener(transferListener: androidx.media3.datasource.TransferListener) = Unit
            override fun open(dataSpec: DataSpec): Long = totalBytes.toLong()
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                val pos = upstreamPos.get()
                if (pos >= totalBytes) return C.RESULT_END_OF_INPUT
                val toCopy = minOf(length, 8 * 1024, totalBytes - pos)
                System.arraycopy(sourceData, pos, buffer, offset, toCopy)
                upstreamPos.addAndGet(toCopy)
                return toCopy
            }
            override fun getUri(): android.net.Uri? = null
            override fun close() = Unit
        }
        val slot = SessionDirectBufferSlot(capacityBytes = 256 * 1024)
        val ds = SingleStreamReadAheadDataSource(fakeUpstream, slot, chunkBytes = 128 * 1024)
        try {
            ds.startReadAhead(totalBytes.toLong())
            val out = java.io.ByteArrayOutputStream(totalBytes)
            val readBuf = ByteArray(19 * 1024)
            while (true) {
                val n = ds.read(readBuf, 0, readBuf.size)
                if (n == C.RESULT_END_OF_INPUT) break
                assertTrue(n > 0)
                out.write(readBuf, 0, n)
            }
            assertTrue("批合并与环形回绕后数据必须逐字节一致", sourceData.contentEquals(out.toByteArray()))
        } finally {
            ds.close()
            slot.dispose()
        }
    }

    @Test
    fun conscryptFdSocketHelperFallsBackCleanlyOnNonConscryptClient() {
        val jvmClient = OkHttpClient.Builder().build()
        assertNull(StreamingHttpPool.resolveConscryptFdSslSocketFactory(jvmClient))
        assertFalse(StreamingHttpPool.tryDisableConscryptEngineSocket(jvmClient.sslSocketFactory))
    }

    @Test
    fun singleStreamReadAheadConsumerCacheServesTinyReadsWithMinimalRingLocking() {
        val totalBytes = 96 * 1024
        val sourceData = ByteArray(totalBytes) { ((it * 131 + 7) and 0xFF).toByte() }
        val upstreamPos = AtomicInteger(0)
        val fakeUpstream = object : DataSource {
            override fun addTransferListener(transferListener: androidx.media3.datasource.TransferListener) = Unit
            override fun open(dataSpec: DataSpec): Long = totalBytes.toLong()
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                val pos = upstreamPos.get()
                if (pos >= totalBytes) return C.RESULT_END_OF_INPUT
                val toCopy = minOf(length, 8 * 1024, totalBytes - pos)
                System.arraycopy(sourceData, pos, buffer, offset, toCopy)
                upstreamPos.addAndGet(toCopy)
                return toCopy
            }
            override fun getUri(): android.net.Uri? = null
            override fun close() = Unit
        }
        val slot = SessionDirectBufferSlot(capacityBytes = 32 * 1024)
        val ds = SingleStreamReadAheadDataSource(fakeUpstream, slot, chunkBytes = 16 * 1024)
        try {
            ds.startReadAhead(totalBytes.toLong())
            val out = java.io.ByteArrayOutputStream(totalBytes)
            val oneByte = ByteArray(1)
            repeat(16 * 1024) {
                assertEquals(1, ds.read(oneByte, 0, 1))
                out.write(oneByte[0].toInt())
            }
            val sevenBytes = ByteArray(7)
            repeat(1000) {
                var got = 0
                while (got < 7) {
                    val n = ds.read(sevenBytes, got, 7 - got)
                    assertTrue(n > 0)
                    got += n
                }
                out.write(sevenBytes)
            }
            val largeBuf = ByteArray(24 * 1024)
            var largeRemaining = 48 * 1024
            while (largeRemaining > 0) {
                val n = ds.read(largeBuf, 0, minOf(largeBuf.size, largeRemaining))
                assertTrue(n > 0)
                out.write(largeBuf, 0, n)
                largeRemaining -= n
            }
            val tailBuf = ByteArray(3)
            while (true) {
                val n = ds.read(tailBuf, 0, tailBuf.size)
                if (n == C.RESULT_END_OF_INPUT) break
                assertTrue(n > 0)
                out.write(tailBuf, 0, n)
            }
            assertTrue("混合 1B/7B/24KiB/3B 读与环形回绕后必须逐字节一致", sourceData.contentEquals(out.toByteArray()))
            assertTrue(
                "16,384 次 1B 读 + 1,000 次 7B 读应被 16 KiB 消费缓存合并为极少数堆外环加锁（实际 ${ds.ringBufferReadCount} 次）",
                ds.ringBufferReadCount <= 24,
            )
        } finally {
            ds.close()
            slot.dispose()
        }
    }
}
