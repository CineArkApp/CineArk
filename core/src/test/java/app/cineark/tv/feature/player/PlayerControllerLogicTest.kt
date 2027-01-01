package app.cineark.tv.feature.player

import android.app.Application
import app.cineark.tv.core.player.db.PlaybackPosition
import app.cineark.tv.feature.danmaku.DanmakuCandidateAnime
import app.cineark.tv.feature.danmaku.DanmakuRepository
import app.cineark.tv.feature.intro.IntroRepository
import okhttp3.OkHttpClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

class PlayerControllerLogicTest {
    @Test
    fun pauseEventsAreMergedUntilSeekResumeOrNewSession() {
        val filter = PauseReportFilter()
        assertTrue(filter.accept(1000, true))
        assertFalse(filter.accept(1010, true))
        assertTrue(filter.accept(8000, true))
        assertTrue(filter.accept(8000, false))
        assertTrue(filter.accept(8000, true))
        filter.reset()
        assertTrue(filter.accept(8000, true))
    }

    @Test
    fun progressHeartbeatIntervalIs20SecondsAndSuppressesWhenDebouncedReportPending() {
        assertEquals(20_000L, PROGRESS_HEARTBEAT_INTERVAL_MS)
        assertEquals(1_500L, BUFFER_STALL_REPORT_DEBOUNCE_MS)
        assertEquals(1_500L, SEEK_REPORT_DEBOUNCE_MS)

        // 10s（旧阈值）和 19.999s 均不触发定期上报
        assertFalse(
            shouldSendPeriodicProgressReport(
                nowMs = 11_000L,
                lastReportAtMs = 1_000L,
                positionMs = 10_000L,
                hasPendingDebouncedReport = false,
            ),
        )
        assertFalse(
            shouldSendPeriodicProgressReport(
                nowMs = 20_999L,
                lastReportAtMs = 1_000L,
                positionMs = 20_000L,
                hasPendingDebouncedReport = false,
            ),
        )
        // 达到 20s 且进度有效、无待结算防抖任务时触发上报
        assertTrue(
            shouldSendPeriodicProgressReport(
                nowMs = 21_000L,
                lastReportAtMs = 1_000L,
                positionMs = 20_000L,
                hasPendingDebouncedReport = false,
            ),
        )
        // 进度为 0 不上报
        assertFalse(
            shouldSendPeriodicProgressReport(
                nowMs = 30_000L,
                lastReportAtMs = 1_000L,
                positionMs = 0L,
                hasPendingDebouncedReport = false,
            ),
        )
        // 快进或缓冲防抖尚未结算期间，不抢发周期心跳
        assertFalse(
            shouldSendPeriodicProgressReport(
                nowMs = 30_000L,
                lastReportAtMs = 1_000L,
                positionMs = 25_000L,
                hasPendingDebouncedReport = true,
            ),
        )
        // 暂停态不得继续触发周期心跳
        assertFalse(
            shouldSendPeriodicProgressReport(
                nowMs = 30_000L,
                lastReportAtMs = 1_000L,
                positionMs = 25_000L,
                hasPendingDebouncedReport = false,
                playing = false,
            ),
        )
    }

    @Test
    fun classifyIsPlayingChangeDistinguishesRealPauseResumeFromTransientBuffering() {
        // 首次开播就绪 → 立即上报播放中
        assertEquals(
            PlaybackStateReportAction.REPORT_IMMEDIATELY,
            classifyIsPlayingChange(
                playing = true,
                playWhenReady = true,
                lastReportedPlaying = null,
                lastReportedPlayWhenReady = null,
            ),
        )

        // 用户真实暂停（playWhenReady 变为 false）→ 立即上报暂停
        assertEquals(
            PlaybackStateReportAction.REPORT_IMMEDIATELY,
            classifyIsPlayingChange(
                playing = false,
                playWhenReady = false,
                lastReportedPlaying = true,
                lastReportedPlayWhenReady = true,
            ),
        )

        // 已上报暂停后重复收到 onIsPlayingChanged(false) → 忽略去重
        assertEquals(
            PlaybackStateReportAction.IGNORE_AND_CANCEL_BUFFER_DEBOUNCE,
            classifyIsPlayingChange(
                playing = false,
                playWhenReady = false,
                lastReportedPlaying = false,
                lastReportedPlayWhenReady = false,
            ),
        )

        // 用户从暂停态恢复播放 → 立即上报播放中
        assertEquals(
            PlaybackStateReportAction.REPORT_IMMEDIATELY,
            classifyIsPlayingChange(
                playing = true,
                playWhenReady = true,
                lastReportedPlaying = false,
                lastReportedPlayWhenReady = false,
            ),
        )

        // 播放中瞬时缓冲卡顿（playWhenReady 仍为 true，playing 翻为 false）→ 进入 1500ms 防抖
        assertEquals(
            PlaybackStateReportAction.DEBOUNCE_BUFFER_STALL,
            classifyIsPlayingChange(
                playing = false,
                playWhenReady = true,
                lastReportedPlaying = true,
                lastReportedPlayWhenReady = true,
            ),
        )

        // 瞬时缓冲在 1500ms 内恢复（上次仍上报为 playing=true）→ 取消防抖且不上报任何请求
        assertEquals(
            PlaybackStateReportAction.IGNORE_AND_CANCEL_BUFFER_DEBOUNCE,
            classifyIsPlayingChange(
                playing = true,
                playWhenReady = true,
                lastReportedPlaying = true,
                lastReportedPlayWhenReady = true,
            ),
        )

        // 长卡顿已上报为暂停（lastReportedPlaying=false）后恢复播放 → 立即上报恢复
        assertEquals(
            PlaybackStateReportAction.REPORT_IMMEDIATELY,
            classifyIsPlayingChange(
                playing = true,
                playWhenReady = true,
                lastReportedPlaying = false,
                lastReportedPlayWhenReady = true,
            ),
        )

        // 暂停态点击恢复但仍在缓冲（lastReportedPlaying 已经是 false）→ 不重复触发暂停防抖
        assertEquals(
            PlaybackStateReportAction.IGNORE_AND_CANCEL_BUFFER_DEBOUNCE,
            classifyIsPlayingChange(
                playing = false,
                playWhenReady = true,
                lastReportedPlaying = false,
                lastReportedPlayWhenReady = false,
            ),
        )
    }

    @Test
    fun resolvePendingTrackRestoreWaitsUntilTracksReadyAndDropsInvalidAfterReady() {
        assertEquals(
            TrackRestoreDecision.NONE,
            resolvePendingTrackRestore(pendingIndex = null, trackCount = 2, playbackReadySeen = true),
        )
        assertEquals(
            TrackRestoreDecision.WAIT_FOR_TRACKS,
            resolvePendingTrackRestore(pendingIndex = 1, trackCount = 0, playbackReadySeen = false),
        )
        assertEquals(
            TrackRestoreDecision.APPLY,
            resolvePendingTrackRestore(pendingIndex = 1, trackCount = 3, playbackReadySeen = false),
        )
        assertEquals(
            TrackRestoreDecision.WAIT_FOR_TRACKS,
            resolvePendingTrackRestore(pendingIndex = 3, trackCount = 2, playbackReadySeen = false),
        )
        assertEquals(
            TrackRestoreDecision.DROP_OUT_OF_RANGE,
            resolvePendingTrackRestore(pendingIndex = 3, trackCount = 2, playbackReadySeen = true),
        )
    }

    @Test
    fun serializedProgressPersisterEnforcesFifoAcrossSessionsAndProtectsTerminalWatched() = runBlocking {
        val persistScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val controllerScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val activeWriters = AtomicInteger(0)
            val maxConcurrentWriters = AtomicInteger(0)
            val written = Collections.synchronizedList(mutableListOf<PlaybackPosition>())
            val firstWriteEntered = CompletableDeferred<Unit>()
            val releaseFirstWrite = CompletableDeferred<Unit>()
            val writeCount = AtomicInteger(0)

            val persister = SerializedProgressPersister(persistScope) { entity ->
                val cur = activeWriters.incrementAndGet()
                maxConcurrentWriters.accumulateAndGet(cur, ::maxOf)
                try {
                    if (writeCount.incrementAndGet() == 1) {
                        firstWriteEntered.complete(Unit)
                        releaseFirstWrite.await()
                    }
                    written.add(entity)
                } finally {
                    activeWriters.decrementAndGet()
                }
            }

            val gen0First = PlaybackPosition(
                itemId = "ep1",
                serverId = "s1",
                positionMs = 120_000L,
                durationMs = 1_200_000L,
                watched = false,
            )
            val gen0Stale = PlaybackPosition(
                itemId = "ep1",
                serverId = "s1",
                positionMs = 600_000L,
                durationMs = 1_200_000L,
                watched = false,
            )
            val gen0Terminal = PlaybackPosition(
                itemId = "ep1",
                serverId = "s1",
                positionMs = 0L,
                durationMs = 1_200_000L,
                watched = true,
            )
            val gen1Replay = PlaybackPosition(
                itemId = "ep1",
                serverId = "s1",
                positionMs = 45_000L,
                durationMs = 1_200_000L,
                watched = false,
            )

            // 1. gen=0 首条未完播写入正在执行时，后续未完播与终态完播先后入队
            val j1 = persister.enqueue(gen0First, lockTerminalWatched = false)
            assertNotNull(j1)
            firstWriteEntered.await()

            val j2 = persister.enqueue(gen0Stale, lockTerminalWatched = false)
            val j3 = persister.enqueue(gen0Terminal, lockTerminalWatched = true)
            assertNotNull(j2)
            assertNotNull(j3)

            // 2. 同会话终态锁定后，新的未完播写入必须立即被拒绝
            assertNull(
                "forceWatched=true 入队后不得再接受同会话非完播写入",
                persister.enqueue(gen0First.copy(positionMs = 900_000L, watched = false), lockTerminalWatched = false),
            )

            // 3. 在 gen=0 队列尚未排空前调用 resetSession() 重播同一条目，新写入必须严格排在 gen=0 终态之后
            persister.resetSession()
            assertFalse(persister.terminalWatchedSaved)
            val j4 = persister.enqueue(gen1Replay, lockTerminalWatched = false)
            assertNotNull(j4)

            // 4. 模拟播放器 release() 取消主作用域：独立持久化作用域仍须按严格 FIFO 完成全部写入
            controllerScope.cancel()
            releaseFirstWrite.complete(Unit)

            j1!!.join()
            j2!!.join()
            j3!!.join()
            j4!!.join()

            assertEquals("单消费者队列必须保证任意时刻最多 1 个写入协程在执行", 1, maxConcurrentWriters.get())
            // gen0Stale 属于 gen=0 且该会话已锁定终态，必须被跳过；gen0Terminal 必须在 gen1Replay 之前完成
            assertEquals(listOf(gen0First, gen0Terminal, gen1Replay), written.toList())
            assertFalse("新会话未完播，不应继承旧会话 terminalWatchedSaved", persister.terminalWatchedSaved)
        } finally {
            controllerScope.cancel()
            persistScope.cancel()
        }
    }

    @Test
    fun midSessionScrubPast90PercentAndRewindStillPersistsRewoundPosition() = runBlocking {
        val persistScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val written = Collections.synchronizedList(mutableListOf<PlaybackPosition>())
            val persister = SerializedProgressPersister(persistScope) { entity ->
                written.add(entity)
            }

            // 中途误拖到 92%（saveProgress(forceWatched = false) → watched=true 但不锁终态）
            val overshoot = PlaybackPosition(
                itemId = "movie1",
                serverId = "s1",
                positionMs = 0L,
                durationMs = 1_200_000L,
                watched = true,
            )
            val rewound = PlaybackPosition(
                itemId = "movie1",
                serverId = "s1",
                positionMs = 360_000L,
                durationMs = 1_200_000L,
                watched = false,
            )

            val j1 = persister.enqueue(overshoot, lockTerminalWatched = false)
            assertNotNull(j1)
            j1!!.join()
            assertFalse("非 forceWatched 写入不得永久锁定终态", persister.terminalWatchedSaved)

            // 立即回拖到 30% 并停播，必须正常落盘 30% 续播进度
            val j2 = persister.enqueue(rewound, lockTerminalWatched = false)
            assertNotNull("回拖到 30% 后的未完播写入不得被拒绝", j2)
            j2!!.join()

            assertEquals(listOf(overshoot, rewound), written.toList())
            assertFalse(written.last().watched)
            assertEquals(360_000L, written.last().positionMs)
        } finally {
            persistScope.cancel()
        }
    }

    @Test
    fun forceWatchedTerminalLatchRollsBackOnWriteFailureAndResetsOnReplay() = runBlocking {
        val persistScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val attempts = AtomicInteger(0)
            val written = Collections.synchronizedList(mutableListOf<PlaybackPosition>())
            val persister = SerializedProgressPersister(persistScope) { entity ->
                if (attempts.incrementAndGet() == 1) {
                    throw IllegalStateException("Simulated SQLite busy")
                }
                written.add(entity)
            }

            val terminalWatched = PlaybackPosition(
                itemId = "movie2",
                serverId = "s1",
                positionMs = 0L,
                durationMs = 1_200_000L,
                watched = true,
            )
            val inProgress = PlaybackPosition(
                itemId = "movie2",
                serverId = "s1",
                positionMs = 500_000L,
                durationMs = 1_200_000L,
                watched = false,
            )

            // 1. 首次终态落盘失败 → 回滚待定锁，不得永久卡死后续保存
            val failedTerminal = persister.enqueue(terminalWatched, lockTerminalWatched = true)
            assertNotNull(failedTerminal)
            failedTerminal!!.join()
            assertFalse("终态落盘失败后 terminalWatchedSaved 必须为 false", persister.terminalWatchedSaved)

            // 2. 回滚后，普通写入和终态重试均可正常执行
            val afterRollback = persister.enqueue(inProgress, lockTerminalWatched = false)
            assertNotNull("终态落盘失败回滚后，后续写入不应被永久拦截", afterRollback)
            afterRollback!!.join()
            assertEquals(listOf(inProgress), written.toList())

            val retryTerminal = persister.enqueue(terminalWatched, lockTerminalWatched = true)
            assertNotNull(retryTerminal)
            retryTerminal!!.join()
            assertTrue("重试成功后 terminalWatchedSaved 必须为 true", persister.terminalWatchedSaved)

            // 3. 终态真正落盘后，同会话未完播写入被拒绝
            assertNull(persister.enqueue(inProgress, lockTerminalWatched = false))

            // 4. resetSession()（对应 prepare() 重播同一条目）后重新允许落盘
            persister.resetSession()
            assertFalse(persister.terminalWatchedSaved)
            val replayWrite = persister.enqueue(inProgress.copy(positionMs = 60_000L), lockTerminalWatched = false)
            assertNotNull(replayWrite)
            replayWrite!!.join()
            assertEquals(60_000L, written.last().positionMs)
            assertFalse(written.last().watched)
        } finally {
            persistScope.cancel()
        }
    }

    @Test
    fun introDanmakuControllerResetForNextEpisodeClearsSearchState() = runBlocking {
        val ctrl = PlayerIntroDanmakuController(
            context = Application(),
            scope = this,
            danmakuRepo = DanmakuRepository(OkHttpClient()),
            introRepo = IntroRepository(OkHttpClient()),
            playerProvider = { null },
            lastSourceProvider = { null },
            resumeItemIdProvider = { null },
            onStartTicker = {},
        )
        ctrl.danmakuSearchLoading = true
        ctrl.danmakuSearchQuery = "进击的巨人"
        ctrl.danmakuSearchError = "超时"
        ctrl.danmakuCandidates = listOf(
            DanmakuCandidateAnime(
                animeId = "1",
                animeTitle = "进击的巨人",
                sourceLabel = "弹弹play",
                apiRoot = "https://api.dandanplay.net",
                useV2 = true,
                episodes = emptyList(),
            ),
        )

        ctrl.resetForNextEpisode()

        assertFalse(ctrl.danmakuSearchLoading)
        assertEquals("", ctrl.danmakuSearchQuery)
        assertNull(ctrl.danmakuSearchError)
        assertTrue(ctrl.danmakuCandidates.isEmpty())
    }

    @Test
    fun applyDanmakuStylePartialArgumentsPreserveExistingBlockFlags() = runBlocking {
        val ctrl = PlayerIntroDanmakuController(
            context = Application(),
            scope = this,
            danmakuRepo = DanmakuRepository(OkHttpClient()),
            introRepo = IntroRepository(OkHttpClient()),
            playerProvider = { null },
            lastSourceProvider = { null },
            resumeItemIdProvider = { null },
            onStartTicker = {},
        )
        ctrl.applyDanmakuStyle(
            opacity = 0.85f,
            fontSizeLabel = "标准",
            speedLabel = "1×",
            areaLabel = "半屏",
            blockTop = true,
            blockBottom = true,
            blockColor = true,
            densityLabel = "清爽",
        )
        assertTrue(ctrl.currentDanmakuConfig.blockTop)
        assertTrue(ctrl.currentDanmakuConfig.blockBottom)
        assertTrue(ctrl.currentDanmakuConfig.blockColor)

        // 仅修改字号/速度而不传屏蔽参数时，已开启的屏蔽位必须保持为 true
        ctrl.applyDanmakuStyle(
            opacity = 0.85f,
            fontSizeLabel = "大",
            speedLabel = "1.25×",
            areaLabel = "全屏",
        )
        assertTrue("局部样式调用不得重置 blockTop", ctrl.currentDanmakuConfig.blockTop)
        assertTrue("局部样式调用不得重置 blockBottom", ctrl.currentDanmakuConfig.blockBottom)
        assertTrue("局部样式调用不得重置 blockColor", ctrl.currentDanmakuConfig.blockColor)
    }

    @Test
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun subtitleOffsetSampleStreamShiftsDataBuffersAndPreservesEosAndFormatReads() {
        assertEquals(12_500_000L, computeShiftedSubtitleSampleTimeUs(10_000_000L, 2_500L))
        assertEquals(-4_000_000L, computeShiftedSubtitleSampleTimeUs(1_000_000L, -5_000L))
        assertEquals(-SUBTITLE_OFFSET_MAX_MS * 1_000L, computeShiftedSubtitleSampleTimeUs(0L, -120_000L))
        assertEquals(
            androidx.media3.common.C.TIME_UNSET,
            computeShiftedSubtitleSampleTimeUs(androidx.media3.common.C.TIME_UNSET, 2_500L),
        )
        assertEquals(
            androidx.media3.common.C.TIME_END_OF_SOURCE,
            computeShiftedSubtitleSampleTimeUs(androidx.media3.common.C.TIME_END_OF_SOURCE, 2_500L),
        )

        var offsetMs = 2_500L
        var nextResult = androidx.media3.common.C.RESULT_BUFFER_READ
        var nextTimeUs = 10_000_000L
        var nextEos = false
        val fakeDelegate = object : androidx.media3.exoplayer.source.SampleStream {
            override fun isReady(): Boolean = true
            override fun maybeThrowError() {}
            override fun skipData(positionUs: Long): Int = 0
            override fun readData(
                formatHolder: androidx.media3.exoplayer.FormatHolder,
                buffer: androidx.media3.decoder.DecoderInputBuffer,
                readFlags: Int,
            ): Int {
                buffer.clear()
                if (nextEos) buffer.addFlag(androidx.media3.common.C.BUFFER_FLAG_END_OF_STREAM)
                buffer.timeUs = nextTimeUs
                return nextResult
            }
        }
        val wrapped = SubtitleOffsetSampleStream(fakeDelegate) { offsetMs }
        val fmtHolder = androidx.media3.exoplayer.FormatHolder()
        val buf = androidx.media3.decoder.DecoderInputBuffer(
            androidx.media3.decoder.DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_DISABLED,
        )

        // 正向延后偏移
        assertEquals(androidx.media3.common.C.RESULT_BUFFER_READ, wrapped.readData(fmtHolder, buf, 0))
        assertEquals(12_500_000L, buf.timeUs)

        // 负向提前偏移（保留负向媒体时间由 BaseRenderer 叠加 streamOffsetUs，避免提前截断跨 0 点字幕尾部）
        offsetMs = -15_000L
        assertEquals(androidx.media3.common.C.RESULT_BUFFER_READ, wrapped.readData(fmtHolder, buf, 0))
        assertEquals(-5_000_000L, buf.timeUs)

        // EOS 缓冲不得改写时间戳
        offsetMs = 3_000L
        nextEos = true
        nextTimeUs = 20_000_000L
        assertEquals(androidx.media3.common.C.RESULT_BUFFER_READ, wrapped.readData(fmtHolder, buf, 0))
        assertTrue(buf.isEndOfStream)
        assertEquals(20_000_000L, buf.timeUs)

        // FORMAT_READ 不得改写
        nextEos = false
        nextResult = androidx.media3.common.C.RESULT_FORMAT_READ
        nextTimeUs = 5_000_000L
        assertEquals(androidx.media3.common.C.RESULT_FORMAT_READ, wrapped.readData(fmtHolder, buf, 0))
        assertEquals(5_000_000L, buf.timeUs)
    }

    @Test
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun subtitleOffsetSampleStreamReplaysCachedCuesOnPositiveSeekAndDeduplicatesDelegate() {
        var offsetMs = 0L
        val incoming = ArrayDeque<Pair<Long, ByteArray>>()
        incoming.addLast(92_000_000L to "cue-92".encodeToByteArray())
        incoming.addLast(96_000_000L to "cue-96".encodeToByteArray())
        incoming.addLast(99_000_000L to "cue-99".encodeToByteArray())
        var skippedToUs = -1L
        val fakeDelegate = object : androidx.media3.exoplayer.source.SampleStream {
            override fun isReady(): Boolean = incoming.isNotEmpty()
            override fun maybeThrowError() {}
            override fun skipData(positionUs: Long): Int {
                skippedToUs = positionUs
                return 0
            }
            override fun readData(
                formatHolder: androidx.media3.exoplayer.FormatHolder,
                buffer: androidx.media3.decoder.DecoderInputBuffer,
                readFlags: Int,
            ): Int {
                val next = incoming.removeFirstOrNull() ?: return androidx.media3.common.C.RESULT_NOTHING_READ
                buffer.clear()
                buffer.timeUs = next.first
                buffer.ensureSpaceForWrite(next.second.size)
                buffer.data?.put(next.second)
                return androidx.media3.common.C.RESULT_BUFFER_READ
            }
        }
        val wrapped = SubtitleOffsetSampleStream(fakeDelegate, { offsetMs }, enableReplayBuffer = true)
        val fmtHolder = androidx.media3.exoplayer.FormatHolder()
        val buf = androidx.media3.decoder.DecoderInputBuffer(
            androidx.media3.decoder.DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_NORMAL,
        )

        // 正常顺序播放，缓存 92s / 96s / 99s 原始字幕样本
        val initialTimes = mutableListOf<Long>()
        repeat(3) {
            assertEquals(androidx.media3.common.C.RESULT_BUFFER_READ, wrapped.readData(fmtHolder, buf, 0))
            initialTimes += buf.timeUs
        }
        assertEquals(listOf(92_000_000L, 96_000_000L, 99_000_000L), initialTimes)

        // 用户在 100s 处设置 +5.0s 正偏移并触发 seekTo(100s)；底层流从视频关键帧 98s 重新吐出 99s 和 101s
        offsetMs = 5_000L
        incoming.addLast(99_000_000L to "cue-99".encodeToByteArray())
        incoming.addLast(101_000_000L to "cue-101".encodeToByteArray())
        wrapped.onSeekToUs(100_000_000L)

        // 回放队列先交付 92s(+5=97s)、96s(+5=101s)、99s(+5=104s)，再跳过底层重复的 99s，直接交付 101s(+5=106s)
        val replayed = mutableListOf<Pair<Long, String>>()
        repeat(4) {
            assertEquals(androidx.media3.common.C.RESULT_BUFFER_READ, wrapped.readData(fmtHolder, buf, 0))
            buf.flip()
            val bytes = ByteArray(buf.data!!.remaining())
            buf.data!!.get(bytes)
            replayed += buf.timeUs to String(bytes)
        }
        assertEquals(
            listOf(
                97_000_000L to "cue-92",
                101_000_000L to "cue-96",
                104_000_000L to "cue-99",
                106_000_000L to "cue-101",
            ),
            replayed,
        )
        assertEquals(androidx.media3.common.C.RESULT_NOTHING_READ, wrapped.readData(fmtHolder, buf, 0))

        // skipData 应按偏移换算原始媒体时间
        wrapped.skipData(110_000_000L)
        assertEquals(105_000_000L, skippedToUs)
    }

    @Test
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun lazyExternalSubtitleOffsetMediaPeriodShiftsSeekAndPreservesMergingContract() {
        var offsetMs = 5_000L
        var innerCreatedCount = 0
        var lastInnerPreparePosUs = -1L
        var lastInnerSeekUs = -1L
        val fmt = androidx.media3.common.Format.Builder()
            .setSampleMimeType(androidx.media3.common.MimeTypes.APPLICATION_MEDIA3_CUES)
            .setCodecs(androidx.media3.common.MimeTypes.APPLICATION_SUBRIP)
            .setId("ext:1")
            .build()
        val innerTrackGroups = androidx.media3.exoplayer.source.TrackGroupArray(
            androidx.media3.common.TrackGroup("ext:1", fmt),
        )
        val innerSampleStream = object : androidx.media3.exoplayer.source.SampleStream {
            override fun isReady(): Boolean = true
            override fun maybeThrowError() {}
            override fun skipData(positionUs: Long): Int = 0
            override fun readData(
                formatHolder: androidx.media3.exoplayer.FormatHolder,
                buffer: androidx.media3.decoder.DecoderInputBuffer,
                readFlags: Int,
            ): Int {
                buffer.clear()
                buffer.timeUs = 95_000_000L
                return androidx.media3.common.C.RESULT_BUFFER_READ
            }
        }
        val fakeInnerPeriod = object : androidx.media3.exoplayer.source.MediaPeriod {
            override fun prepare(callback: androidx.media3.exoplayer.source.MediaPeriod.Callback, positionUs: Long) {
                lastInnerPreparePosUs = positionUs
                callback.onPrepared(this)
            }
            override fun maybeThrowPrepareError() {}
            override fun getTrackGroups(): androidx.media3.exoplayer.source.TrackGroupArray = innerTrackGroups
            override fun selectTracks(
                selections: Array<out androidx.media3.exoplayer.trackselection.ExoTrackSelection?>,
                mayRetainStreamFlags: BooleanArray,
                streams: Array<androidx.media3.exoplayer.source.SampleStream?>,
                streamResetFlags: BooleanArray,
                positionUs: Long,
            ): Long {
                streams[0] = if (selections.firstOrNull() != null) innerSampleStream else null
                return positionUs
            }
            override fun discardBuffer(positionUs: Long, toKeyframe: Boolean) {}
            override fun readDiscontinuity(): Long = androidx.media3.common.C.TIME_UNSET
            override fun seekToUs(positionUs: Long): Long {
                lastInnerSeekUs = positionUs
                return positionUs
            }
            override fun getAdjustedSeekPositionUs(
                positionUs: Long,
                seekParameters: androidx.media3.exoplayer.SeekParameters,
            ): Long = positionUs
            override fun getBufferedPositionUs(): Long = androidx.media3.common.C.TIME_END_OF_SOURCE
            override fun getNextLoadPositionUs(): Long = androidx.media3.common.C.TIME_END_OF_SOURCE
            override fun continueLoading(loadingInfo: androidx.media3.exoplayer.LoadingInfo): Boolean = false
            override fun isLoading(): Boolean = false
            override fun reevaluateBuffer(positionUs: Long) {}
        }
        val fakeInnerSource = object : androidx.media3.exoplayer.source.BaseMediaSource() {
            override fun getMediaItem(): androidx.media3.common.MediaItem =
                androidx.media3.common.MediaItem.fromUri("https://sub.test/a.srt")
            override fun prepareSourceInternal(mediaTransferListener: androidx.media3.datasource.TransferListener?) {}
            override fun maybeThrowSourceInfoRefreshError() {}
            override fun releaseSourceInternal() {}
            override fun createPeriod(
                id: androidx.media3.exoplayer.source.MediaSource.MediaPeriodId,
                allocator: androidx.media3.exoplayer.upstream.Allocator,
                startPositionUs: Long,
            ): androidx.media3.exoplayer.source.MediaPeriod {
                innerCreatedCount++
                return fakeInnerPeriod
            }
            override fun releasePeriod(mediaPeriod: androidx.media3.exoplayer.source.MediaPeriod) {}
        }
        val allocator = androidx.media3.exoplayer.upstream.DefaultAllocator(true, 1024)
        val period = LazyExternalSubtitleOffsetMediaPeriod(
            innerSource = fakeInnerSource,
            periodId = androidx.media3.exoplayer.source.MediaSource.MediaPeriodId("sub"),
            allocator = allocator,
            trackFormat = fmt,
            subtitleOffsetMsProvider = { offsetMs },
        )
        var prepared = false
        period.prepare(
            object : androidx.media3.exoplayer.source.MediaPeriod.Callback {
                override fun onPrepared(mediaPeriod: androidx.media3.exoplayer.source.MediaPeriod) { prepared = true }
                override fun onContinueLoadingRequested(source: androidx.media3.exoplayer.source.MediaPeriod) {}
            },
            0L,
        )
        assertTrue(prepared)
        assertEquals("未选中外挂字幕前不得提前创建/下载子周期", 0, innerCreatedCount)
        assertEquals(androidx.media3.common.C.TIME_END_OF_SOURCE, period.bufferedPositionUs)

        // 选中字幕轨在 100s，+5s 正偏移应以 95s 准备子周期，但向 MergingMediaPeriod 返回原始 100s
        val sel = androidx.media3.exoplayer.trackselection.FixedTrackSelection(period.trackGroups[0], 0)
        val streams = arrayOfNulls<androidx.media3.exoplayer.source.SampleStream>(1)
        val selectedRetPos = period.selectTracks(arrayOf(sel), booleanArrayOf(false), streams, booleanArrayOf(false), 100_000_000L)
        assertEquals(100_000_000L, selectedRetPos)
        assertEquals(1, innerCreatedCount)
        assertEquals(95_000_000L, lastInnerPreparePosUs)

        // 读取到的原始 95s 样本经 +5s 偏移后变为 100s
        val buf = androidx.media3.decoder.DecoderInputBuffer(
            androidx.media3.decoder.DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_DISABLED,
        )
        assertEquals(
            androidx.media3.common.C.RESULT_BUFFER_READ,
            streams[0]!!.readData(androidx.media3.exoplayer.FormatHolder(), buf, 0),
        )
        assertEquals(100_000_000L, buf.timeUs)

        // 正偏移 seekToUs(120s) -> 子周期 seek 115s，返回 120s
        assertEquals(120_000_000L, period.seekToUs(120_000_000L))
        assertEquals(115_000_000L, lastInnerSeekUs)

        // 负偏移 (-4s) seekToUs(120s) -> 子周期 seek 124s，返回 120s
        offsetMs = -4_000L
        assertEquals(120_000_000L, period.seekToUs(120_000_000L))
        assertEquals(124_000_000L, lastInnerSeekUs)
    }

    @Test
    fun resolvePlayerBackActionDismissesAutoNextBeforeExit() {
        assertEquals(
            PlayerBackAction.DISMISS_AUTO_NEXT,
            resolvePlayerBackAction(
                hasPanelSub = false,
                hasPanel = false,
                episodeDrawerVisible = false,
                infoHudVisible = false,
                seekPreviewActive = false,
                osdVisible = false,
                autoNextCardVisible = true,
            ),
        )
    }
}
