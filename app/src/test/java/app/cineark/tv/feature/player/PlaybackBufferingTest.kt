package app.cineark.tv.feature.player

import androidx.media3.common.C
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.server.ExternalSubtitle
import app.cineark.tv.feature.server.PlaySource
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackBufferingTest {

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
        assertEquals(15_000, normalCfg.backBufferMs)
        assertTrue(normalCfg.readAheadBytes > 0)

        val highBitrateCfg = resolvePlaybackBufferConfig(
            settings = autoSettings,
            streamBitrateBps = 45_000_000L,
            largeMemoryClassMb = 512,
            totalRamMb = 4096L,
        )
        assertEquals(90_000, highBitrateCfg.maxBufferMs)
        assertEquals(1_500, highBitrateCfg.bufferForPlaybackMs)
        assertEquals(4_000, highBitrateCfg.bufferForPlaybackAfterRebufferMs)
        assertTrue(highBitrateCfg.targetBufferBytes + highBitrateCfg.readAheadBytes > normalCfg.targetBufferBytes + normalCfg.readAheadBytes)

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
        // 低内存设备必须严格封顶并收缩回看缓冲，防止 OOM/LMK
        assertTrue(customCfg.targetBufferBytes <= 65 * 1024 * 1024)
        assertTrue(customCfg.readAheadBytes <= 24 * 1024 * 1024)
        assertEquals(6_000, customCfg.backBufferMs)

        val midRamCfg = resolvePlaybackBufferConfig(
            settings = autoSettings,
            streamBitrateBps = 12_000_000L,
            largeMemoryClassMb = 256,
            totalRamMb = 2048L,
        )
        assertEquals(10_000, midRamCfg.backBufferMs)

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
    fun heapGuardPausesLoadingAboveTenSecondsWhenFreeHeapBelow64Mb() {
        // 缓冲不足 10s 时即使剩余堆紧张也放行，避免直接卡死起播
        assertTrue(shouldAllowBufferedLoadByHeap(bufferedDurationUs = 9_000_000L, freeHeapBytes = 16L * 1024 * 1024))
        // 缓冲 >= 10s 且剩余堆 < 64MB → 触发熔断停拉
        assertFalse(shouldAllowBufferedLoadByHeap(bufferedDurationUs = 10_000_000L, freeHeapBytes = 63L * 1024 * 1024))
        // 剩余堆 >= 64MB → 允许继续缓冲
        assertTrue(shouldAllowBufferedLoadByHeap(bufferedDurationUs = 25_000_000L, freeHeapBytes = 64L * 1024 * 1024))

        // 下一集预加载必须同时满足预算未满且剩余堆 >= 64MB
        assertTrue(shouldAllowPreloadByBudgetAndHeap(allocatedBytes = 40 * 1024 * 1024, targetBufferBytes = 64 * 1024 * 1024, freeHeapBytes = 80L * 1024 * 1024))
        assertFalse(shouldAllowPreloadByBudgetAndHeap(allocatedBytes = 64 * 1024 * 1024, targetBufferBytes = 64 * 1024 * 1024, freeHeapBytes = 128L * 1024 * 1024))
        assertFalse(shouldAllowPreloadByBudgetAndHeap(allocatedBytes = 16 * 1024 * 1024, targetBufferBytes = 64 * 1024 * 1024, freeHeapBytes = 48L * 1024 * 1024))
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
        assertEquals("已缓冲 42s · 18.5 MB/s · 堆外预读 48M", formatBufferHudText(42_500L, (18.5 * 1024 * 1024).toLong(), 48))
        assertEquals("已缓冲 12s · 512 KB/s", formatBufferHudText(12_000L, 512L * 1024L, 0))
        assertEquals("已缓冲 5s · 空闲", formatBufferHudText(5_000L, 0L, 0))
    }

    @Test
    fun createStreamingHttpClientSharesPoolAndAddsCrossHostAuthStripInterceptor() {
        val base = OkHttpClient.Builder().build()
        val streaming = createStreamingHttpClient(base, primaryHost = "emby.home.test")
        assertSame(base.connectionPool, streaming.connectionPool)
        assertSame(base.dispatcher, streaming.dispatcher)
        assertEquals(listOf(okhttp3.Protocol.HTTP_1_1), streaming.protocols)
        assertEquals(45_000, streaming.readTimeoutMillis)
        assertTrue(streaming.networkInterceptors.isNotEmpty())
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
            primaryHost = "emby.home.test",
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
    fun createStreamingHttpClientForwardsRequiredHeadersAcrossRedirectsAndPreservesExplicitAuth() {
        val captured = mutableMapOf<String, okhttp3.Request>()
        val streaming = createStreamingHttpClient(
            baseClient = OkHttpClient.Builder().build(),
            primaryHost = "emby.home.test",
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
        assertEquals("Bearer webdav-token", crossSent.header("Authorization"))
        assertEquals("CustomUA/9.9", crossSent.header("User-Agent"))
        assertEquals("https://drive.example/", crossSent.header("Referer"))
        assertEquals("sid=abc", crossSent.header("Cookie"))
        assertEquals("bytes=4096-8191", crossSent.header("Range"))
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
}
