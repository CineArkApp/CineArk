package app.cineark.tv.feature.player

import android.os.Handler
import android.os.Looper
import app.cineark.tv.feature.server.PlaySource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PreloadedEpisodeDecoderRecoveryTest {

    @Test
    fun decoderRecoveryAfterPreloadSwitchUsesNextEpisodeSourceAndResumeBeforeFirstFrame() {
        val persistScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val res = PlayerSessionResources()
            val reporter = PlayerProgressReporter(
                persistScope = persistScope,
                positionDao = null,
                handler = Handler(Looper.getMainLooper()),
                playerProvider = { null },
                isWaitingForDisplaySyncProvider = { false },
            )
            val srcA = PlaySource("epA", "https://srv.test/Videos/epA/stream.mkv", "mkv", directPlay = true)
            val srcB = PlaySource("epB", "https://srv.test/Videos/epB/stream.mkv", "mkv", directPlay = true)
            val reports = mutableListOf<Triple<String, Long, Boolean>>()

            res.resetForPrepareStart(srcA, bufferConfig = null, prefetchedHead = null)
            reporter.setResumeIdentity("epA", "srv1", knownDurationMs = 1_500_000L)
            reporter.resetForPrepare(120_000L)
            reporter.setProgressReporter { pos, _, _, stopped, _ ->
                reports += Triple("epA", pos, stopped)
            }

            // 预加载切集到 B：复用原监听器的情况下，res.lastSource 与 reporter 身份已切换到 B
            res.resetForNextEpisode(srcB)
            reporter.resetForNextEpisode("epB", "srv1", knownDurationMs = 1_600_000L, resumeFromMs = 15_000L)
            reporter.setProgressReporter { pos, _, _, stopped, _ ->
                reports += Triple("epB", pos, stopped)
            }

            val target = resolveDecoderRecoveryRebuildTarget(
                currentSource = res.lastSource,
                playbackReadySeen = reporter.playbackReadySeen,
                currentPositionMs = 0L,
                currentInitialResumeMs = reporter.initialResumeMs,
            )
            assertNotNull(target)
            assertEquals(srcB, target!!.source)
            assertEquals(15_000L, target.resumePosMs)

            // 模拟 prepareInternal 重建：保留 B 的 resumeItemId 和进度回调
            reporter.resetForPrepare(target.resumePosMs)
            reporter.markPlaybackReady()
            reporter.lastPosMs = target.resumePosMs
            reporter.flushStoppedReport(completed = false)

            assertEquals("epB", reporter.resumeItemId)
            assertEquals(listOf(Triple("epB", 15_000L, true)), reports)
        } finally {
            persistScope.cancel()
        }
    }

    @Test
    fun decoderRecoveryAfterPreloadSwitchUsesCurrentPositionWhenReady() {
        val persistScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val res = PlayerSessionResources()
            val reporter = PlayerProgressReporter(
                persistScope = persistScope,
                positionDao = null,
                handler = Handler(Looper.getMainLooper()),
                playerProvider = { null },
                isWaitingForDisplaySyncProvider = { false },
            )
            val srcA = PlaySource("epA", "https://srv.test/Videos/epA/stream.mkv", "mkv", directPlay = true)
            val srcB = PlaySource("epB", "https://srv.test/Videos/epB/stream.mkv", "mkv", directPlay = true)
            val reports = mutableListOf<Pair<String, Long>>()

            res.resetForPrepareStart(srcA, bufferConfig = null, prefetchedHead = null)
            reporter.setResumeIdentity("epA", "srv1", knownDurationMs = 1_500_000L)
            reporter.resetForPrepare(120_000L)

            res.resetForNextEpisode(srcB)
            reporter.resetForNextEpisode("epB", "srv1", knownDurationMs = 1_600_000L, resumeFromMs = 15_000L)
            reporter.setProgressReporter { pos, _, _, _, _ -> reports += "epB" to pos }
            reporter.markPlaybackReady()

            val target = resolveDecoderRecoveryRebuildTarget(
                currentSource = res.lastSource,
                playbackReadySeen = reporter.playbackReadySeen,
                currentPositionMs = 42_000L,
                currentInitialResumeMs = reporter.initialResumeMs,
            )
            assertNotNull(target)
            assertEquals(srcB, target!!.source)
            assertEquals(42_000L, target.resumePosMs)

            reporter.lastPosMs = target.resumePosMs
            reporter.flushStoppedReport(completed = false)
            assertEquals("epB", reporter.resumeItemId)
            assertEquals(listOf("epB" to 42_000L), reports)
        } finally {
            persistScope.cancel()
        }
    }

    @Test
    fun decoderRecoveryReturnsNullWhenSourceReleased() {
        val target = resolveDecoderRecoveryRebuildTarget(
            currentSource = null,
            playbackReadySeen = false,
            currentPositionMs = 5_000L,
            currentInitialResumeMs = 10_000L,
        )
        assertNull(target)
    }
}
