package app.cineark.tv.feature.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.StreamKey
import androidx.media3.common.Timeline
import androidx.media3.exoplayer.source.MediaSource
import app.cineark.tv.core.settings.DolbyVisionCompatMode
import app.cineark.tv.feature.player.dv.ActiveDvOutputPath
import app.cineark.tv.feature.player.dv.DetectedDvElType
import app.cineark.tv.feature.player.dv.DolbyVisionRuntimeState
import com.google.common.collect.ImmutableList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PreloadedEpisodeDelayedDvCallbackTest {

    @Test
    fun queuedEventFromEpisodeAMustNotOverwriteEpisodeB() {
        val mode = DolbyVisionCompatMode.CONVERT_P81
        val output = PlayerOutputModeController()
        output.dvCompatMode = mode
        output.currentSourceDvProfile = "7"
        val pipeline = output.stageDvRuntimeForBuild(false)
        val genA = output.currentDvMediaItemGeneration()

        val queued = ArrayDeque<() -> Unit>()
        var refreshCount = 0
        val dispatch = PlayerPipelineLifecycle.createDvRuntimeStateDispatcher(
            outputMode = output,
            dvGen = pipeline,
            post = { queued.addLast(it) },
            onFormatChanged = { refreshCount += 1 },
        )

        // A is still current when this event is captured and enqueued.
        dispatch(genA, DolbyVisionRuntimeState(mode, ActiveDvOutputPath.CONVERTED_P81, "7"))

        // B starts on the same player before the handler processes A.
        val genB = output.allocateDvMediaItemGeneration()
        output.resetDvForNextEpisode("5", genB)
        val expectedB = output.dvRuntimeState

        queued.removeFirst().invoke()
        assertEquals(expectedB, output.dvRuntimeState)
        assertEquals(0, refreshCount)
    }

    @Test
    fun lateEventFromEpisodeAMustNotOverwriteAppliedStateOfEpisodeB() {
        val mode = DolbyVisionCompatMode.CONVERT_P81
        val output = PlayerOutputModeController()
        output.dvCompatMode = mode
        output.currentSourceDvProfile = "7"
        val pipeline = output.stageDvRuntimeForBuild(false)
        val genA = output.currentDvMediaItemGeneration()

        val queued = ArrayDeque<() -> Unit>()
        var refreshCount = 0
        val dispatch = PlayerPipelineLifecycle.createDvRuntimeStateDispatcher(
            outputMode = output,
            dvGen = pipeline,
            post = { queued.addLast(it) },
            onFormatChanged = { refreshCount += 1 },
        )

        // A event queued before switch.
        dispatch(genA, DolbyVisionRuntimeState(mode, ActiveDvOutputPath.CONVERTED_P81, "7"))

        // Switch to B and let B's valid callback take effect first.
        val genB = output.allocateDvMediaItemGeneration()
        output.resetDvForNextEpisode("5", genB)
        val stateB = DolbyVisionRuntimeState(mode, ActiveDvOutputPath.NATIVE, "5")
        dispatch(genB, stateB)

        assertEquals(2, queued.size)
        val delayedA = queued.removeFirst()
        val validB = queued.removeFirst()

        validB.invoke()
        assertEquals(stateB, output.dvRuntimeState)
        assertEquals(1, refreshCount)

        delayedA.invoke()
        assertEquals(stateB, output.dvRuntimeState)
        assertEquals(1, refreshCount)
    }

    @Test
    fun sameProfileConsecutiveEpisodesRejectStaleAndAcceptNextEpisodeFirstEvent() {
        val mode = DolbyVisionCompatMode.CONVERT_P81
        val output = PlayerOutputModeController()
        output.dvCompatMode = mode
        output.currentSourceDvProfile = "7"
        val pipeline = output.stageDvRuntimeForBuild(false)
        val genA = output.currentDvMediaItemGeneration()

        val queued = ArrayDeque<() -> Unit>()
        var refreshCount = 0
        val dispatch = PlayerPipelineLifecycle.createDvRuntimeStateDispatcher(
            outputMode = output,
            dvGen = pipeline,
            post = { queued.addLast(it) },
            onFormatChanged = { refreshCount += 1 },
        )
        val tracker = DvStreamStateTracker()
        val sharedP7State = DolbyVisionRuntimeState(
            configuredMode = mode,
            activePath = ActiveDvOutputPath.CONVERTED_P81,
            sourceProfile = "7",
            elType = DetectedDvElType.FEL,
        )

        // Episode A stream bound and emits its P7->P8.1 state; duplicate event in same stream is deduplicated.
        tracker.onStreamBound(DvMediaItemTag(genA, "7"))
        assertTrue(tracker.emitIfChanged(sharedP7State, dispatch))
        assertFalse(tracker.emitIfChanged(sharedP7State, dispatch))
        assertEquals(1, queued.size)

        // Preload and switch to Episode B (same Profile 7).
        val genB = output.allocateDvMediaItemGeneration()
        output.resetDvForNextEpisode("7", genB)
        val expectedBInitial = output.dvRuntimeState

        // Drain stale queued A callback -> rejected.
        queued.removeFirst().invoke()
        assertEquals(expectedBInitial, output.dvRuntimeState)
        assertEquals(0, refreshCount)

        // Simulate late event emitted by old stream A before playback thread processes seekTo(B).
        val lateStateFromA = sharedP7State.copy(elType = DetectedDvElType.MEL)
        assertTrue(tracker.emitIfChanged(lateStateFromA, dispatch))
        queued.removeFirst().invoke()
        assertEquals(expectedBInitial, output.dvRuntimeState)
        assertEquals(0, refreshCount)

        // Now renderer switches to Episode B stream and emits identical sharedP7State -> must NOT be deduplicated.
        tracker.onStreamBound(DvMediaItemTag(genB, "7"))
        assertTrue(tracker.emitIfChanged(sharedP7State, dispatch))
        queued.removeFirst().invoke()
        assertEquals(sharedP7State, output.dvRuntimeState)
        assertEquals(1, refreshCount)
    }

    @Test
    fun rapidEpisodeSwitchAtoBtoARejectsStaleCallbacksFromFirstAAndB() {
        val mode = DolbyVisionCompatMode.CONVERT_P81
        val output = PlayerOutputModeController()
        output.dvCompatMode = mode
        output.currentSourceDvProfile = "7"
        val pipeline = output.stageDvRuntimeForBuild(false)
        val genA1 = output.currentDvMediaItemGeneration()

        val queued = ArrayDeque<() -> Unit>()
        var refreshCount = 0
        val dispatch = PlayerPipelineLifecycle.createDvRuntimeStateDispatcher(
            outputMode = output,
            dvGen = pipeline,
            post = { queued.addLast(it) },
            onFormatChanged = { refreshCount += 1 },
        )

        val stateA1 = DolbyVisionRuntimeState(mode, ActiveDvOutputPath.CONVERTED_P81, "7", DetectedDvElType.FEL)
        dispatch(genA1, stateA1)

        val genB = output.allocateDvMediaItemGeneration()
        output.resetDvForNextEpisode("5", genB)
        val stateB = DolbyVisionRuntimeState(mode, ActiveDvOutputPath.NATIVE, "5")
        dispatch(genB, stateB)

        val genA2 = output.allocateDvMediaItemGeneration()
        output.resetDvForNextEpisode("7", genA2)
        val expectedA2Initial = output.dvRuntimeState

        assertNotEquals(genA1, genA2)
        assertNotEquals(genB, genA2)

        // Drain stale callbacks from A#1 and B -> both must be rejected.
        queued.removeFirst().invoke()
        queued.removeFirst().invoke()
        assertEquals(expectedA2Initial, output.dvRuntimeState)
        assertEquals(0, refreshCount)

        // Valid callback for A#2 must succeed (even with same Profile 7 as A#1).
        val stateA2 = DolbyVisionRuntimeState(mode, ActiveDvOutputPath.CONVERTED_P81, "7", DetectedDvElType.MEL)
        dispatch(genA2, stateA2)
        queued.removeFirst().invoke()
        assertEquals(stateA2, output.dvRuntimeState)
        assertEquals(1, refreshCount)
    }

    @Test
    fun pipelineRebuildAndReleaseInvalidateQueuedAndNewEventsFromOldPipeline() {
        val mode = DolbyVisionCompatMode.CONVERT_P81
        val output = PlayerOutputModeController()
        output.dvCompatMode = mode
        output.currentSourceDvProfile = "7"

        val queued = ArrayDeque<() -> Unit>()
        var refreshCount = 0

        val oldPipeline = output.stageDvRuntimeForBuild(false)
        val oldGen = output.currentDvMediaItemGeneration()
        val oldDispatch = PlayerPipelineLifecycle.createDvRuntimeStateDispatcher(
            outputMode = output,
            dvGen = oldPipeline,
            post = { queued.addLast(it) },
            onFormatChanged = { refreshCount += 1 },
        )
        oldDispatch(oldGen, DolbyVisionRuntimeState(mode, ActiveDvOutputPath.CONVERTED_P81, "7"))

        // Rebuild pipeline.
        val newPipeline = output.stageDvRuntimeForBuild(forceDvFallback = true)
        val newGen = output.currentDvMediaItemGeneration()
        val expectedRebuildState = output.dvRuntimeState
        val newDispatch = PlayerPipelineLifecycle.createDvRuntimeStateDispatcher(
            outputMode = output,
            dvGen = newPipeline,
            post = { queued.addLast(it) },
            onFormatChanged = { refreshCount += 1 },
        )

        // Queued old-pipeline event and newly emitted old-pipeline event (even passing null or newGen) are rejected.
        queued.removeFirst().invoke()
        oldDispatch(null, DolbyVisionRuntimeState(mode, ActiveDvOutputPath.CONVERTED_P81, "7"))
        assertTrue(queued.isEmpty())
        oldDispatch(newGen, DolbyVisionRuntimeState(mode, ActiveDvOutputPath.CONVERTED_P81, "7"))
        queued.removeFirst().invoke()
        assertEquals(expectedRebuildState, output.dvRuntimeState)
        assertEquals(0, refreshCount)

        // New pipeline event succeeds.
        val validNewState = DolbyVisionRuntimeState(mode, ActiveDvOutputPath.FALLBACK_HDR10, "7", fallbackReason = "异常自动降级")
        newDispatch(newGen, validNewState)
        queued.removeFirst().invoke()
        assertEquals(validNewState, output.dvRuntimeState)
        assertEquals(1, refreshCount)

        // Release invalidates queued and future events from new pipeline.
        newDispatch(newGen, DolbyVisionRuntimeState(mode, ActiveDvOutputPath.NATIVE, "5"))
        output.invalidateDvRuntime()
        queued.removeFirst().invoke()
        newDispatch(null, DolbyVisionRuntimeState(mode, ActiveDvOutputPath.NATIVE, "5"))
        assertTrue(queued.isEmpty())
        assertEquals(validNewState, output.dvRuntimeState)
        assertEquals(1, refreshCount)
    }

    @Test
    fun earlyPreloadStreamEventForNextEpisodeDoesNotPolluteCurrentEpisode() {
        val mode = DolbyVisionCompatMode.CONVERT_P81
        val output = PlayerOutputModeController()
        output.dvCompatMode = mode
        output.currentSourceDvProfile = "7"
        val pipeline = output.stageDvRuntimeForBuild(false)
        val genA = output.currentDvMediaItemGeneration()

        val queued = ArrayDeque<() -> Unit>()
        var refreshCount = 0
        val dispatch = PlayerPipelineLifecycle.createDvRuntimeStateDispatcher(
            outputMode = output,
            dvGen = pipeline,
            post = { queued.addLast(it) },
            onFormatChanged = { refreshCount += 1 },
        )
        val tracker = DvStreamStateTracker()

        // Episode A is active and applied.
        val stateA = DolbyVisionRuntimeState(mode, ActiveDvOutputPath.CONVERTED_P81, "7")
        tracker.onStreamBound(DvMediaItemTag(genA, "7"))
        assertTrue(tracker.emitIfChanged(stateA, dispatch))
        queued.removeFirst().invoke()
        assertEquals(stateA, output.dvRuntimeState)
        assertEquals(1, refreshCount)

        // Preload allocates genB while A is still active; early read of stream B must not overwrite A.
        val genB = output.allocateDvMediaItemGeneration()
        val stateB = DolbyVisionRuntimeState(mode, ActiveDvOutputPath.NATIVE, "5")
        tracker.onStreamBound(DvMediaItemTag(genB, "5"))
        assertTrue(tracker.emitIfChanged(stateB, dispatch))
        queued.removeFirst().invoke()
        assertEquals(stateA, output.dvRuntimeState)
        assertEquals(1, refreshCount)

        // When transition switches to B, re-binding stream B resets deduplication so B's valid state applies.
        output.resetDvForNextEpisode("5", genB)
        tracker.onStreamBound(DvMediaItemTag(genB, "5"))
        assertTrue(tracker.emitIfChanged(stateB, dispatch))
        queued.removeFirst().invoke()
        assertEquals(stateB, output.dvRuntimeState)
        assertEquals(2, refreshCount)
    }

    @Test
    fun resolveDvMediaItemTagExtractsIdentityFromTimelineAndHandlesBoundaryCases() {
        val tagA = DvMediaItemTag(mediaItemGen = 11L, sourceDvProfile = "7")
        val tagB = DvMediaItemTag(mediaItemGen = 12L, sourceDvProfile = "5")
        val itemA = createTaggedMediaItem("epA", tagA)
        val itemB = createTaggedMediaItem("epB", tagB)
        val untaggedItem = createTaggedMediaItem("epC", tag = null)

        val twoWindowTimeline = FakeMediaItemTimeline(
            listOf("periodA" to itemA, "periodB" to itemB),
        )
        assertEquals(tagA, resolveDvMediaItemTag(twoWindowTimeline, MediaSource.MediaPeriodId("periodA")))
        assertEquals(tagB, resolveDvMediaItemTag(twoWindowTimeline, MediaSource.MediaPeriodId("periodB")))

        // After removeMediaItem(0), window 0 now holds B with its original periodUid/tag.
        val afterRemoveTimeline = FakeMediaItemTimeline(listOf("periodB" to itemB))
        assertEquals(tagB, resolveDvMediaItemTag(afterRemoveTimeline, MediaSource.MediaPeriodId("periodB")))
        assertNull(resolveDvMediaItemTag(afterRemoveTimeline, MediaSource.MediaPeriodId("periodA")))

        // Boundary cases.
        assertNull(resolveDvMediaItemTag(null, MediaSource.MediaPeriodId("periodA")))
        assertNull(resolveDvMediaItemTag(Timeline.EMPTY, MediaSource.MediaPeriodId("periodA")))
        assertNull(resolveDvMediaItemTag(twoWindowTimeline, null))
        assertNull(resolveDvMediaItemTag(twoWindowTimeline, MediaSource.MediaPeriodId("unknown")))
        assertNull(
            resolveDvMediaItemTag(
                FakeMediaItemTimeline(listOf("periodC" to untaggedItem)),
                MediaSource.MediaPeriodId("periodC"),
            ),
        )
    }

    @Test
    fun unresolvedNullTagLateEventFromEpisodeAMustNotOverwriteEpisodeB() {
        val mode = DolbyVisionCompatMode.CONVERT_P81
        val output = PlayerOutputModeController()
        output.dvCompatMode = mode
        output.currentSourceDvProfile = "7"
        val pipeline = output.stageDvRuntimeForBuild(false)
        val genA = output.currentDvMediaItemGeneration()
        val tracker = DvStreamStateTracker()
        val queued = ArrayDeque<() -> Unit>()
        var refreshCount = 0
        val dispatch = PlayerPipelineLifecycle.createDvRuntimeStateDispatcher(
            outputMode = output,
            dvGen = pipeline,
            post = { queued.addLast(it) },
            onFormatChanged = { refreshCount += 1 },
        )

        tracker.onStreamBound(null)
        tracker.onInputFormatReset { null }
        val genB = output.allocateDvMediaItemGeneration()
        output.resetDvForNextEpisode("5", genB)
        val expectedB = output.dvRuntimeState

        val staleAState = DolbyVisionRuntimeState(mode, ActiveDvOutputPath.CONVERTED_P81, "7")
        assertFalse(tracker.emitIfChanged(staleAState, dispatch))
        assertEquals(staleAState, tracker.pendingUnboundState)
        assertTrue(queued.isEmpty())
        assertEquals(expectedB, output.dvRuntimeState)
        assertEquals(0, refreshCount)

        // Even if A's real tag resolves later on timeline update, main-thread generation check rejects genA.
        assertTrue(tracker.onTimelineUpdated({ DvMediaItemTag(genA, "7") }, dispatch))
        assertNull(tracker.pendingUnboundState)
        assertEquals(1, queued.size)
        queued.removeFirst().invoke()
        assertEquals(expectedB, output.dvRuntimeState)
        assertEquals(0, refreshCount)

        // Direct null-gen dispatch must never fall back to B's active generation.
        dispatch(null, staleAState)
        assertTrue(queued.isEmpty())
        assertEquals(expectedB, output.dvRuntimeState)
        assertEquals(0, refreshCount)
    }

    @Test
    fun unresolvedEpisodeBRecoversIdentityWithIdenticalStateWithoutDedupSwallowing() {
        val mode = DolbyVisionCompatMode.CONVERT_P81
        val output = PlayerOutputModeController()
        output.dvCompatMode = mode
        output.currentSourceDvProfile = "7"
        val pipeline = output.stageDvRuntimeForBuild(false)
        val genA = output.currentDvMediaItemGeneration()
        val tracker = DvStreamStateTracker()
        val queued = ArrayDeque<() -> Unit>()
        var refreshCount = 0
        val dispatch = PlayerPipelineLifecycle.createDvRuntimeStateDispatcher(
            outputMode = output,
            dvGen = pipeline,
            post = { queued.addLast(it) },
            onFormatChanged = { refreshCount += 1 },
        )

        val sharedP7State = DolbyVisionRuntimeState(
            configuredMode = mode,
            activePath = ActiveDvOutputPath.CONVERTED_P81,
            sourceProfile = "7",
            elType = DetectedDvElType.FEL,
        )
        tracker.onStreamBound(DvMediaItemTag(genA, "7"))
        assertTrue(tracker.emitIfChanged(sharedP7State, dispatch))
        queued.removeFirst().invoke()
        assertEquals(sharedP7State, output.dvRuntimeState)
        assertEquals(1, refreshCount)

        // Switch to B (same Profile 7), bind with unresolved null tag, and emit identical state.
        val genB = output.allocateDvMediaItemGeneration()
        output.resetDvForNextEpisode("7", genB)
        val initialB = output.dvRuntimeState
        tracker.onStreamBound(null)
        assertFalse(tracker.emitIfChanged(sharedP7State, dispatch))
        assertEquals(sharedP7State, tracker.pendingUnboundState)
        assertTrue(queued.isEmpty())
        assertEquals(initialB, output.dvRuntimeState)
        assertEquals(1, refreshCount)

        // Once B's tag resolves on timeline update, the pending state flushes under genB.
        assertTrue(tracker.onTimelineUpdated({ DvMediaItemTag(genB, "7") }, dispatch))
        assertNull(tracker.pendingUnboundState)
        assertEquals(1, queued.size)
        queued.removeFirst().invoke()
        assertEquals(sharedP7State, output.dvRuntimeState)
        assertEquals(2, refreshCount)

        // Subsequent identical state on the same bound stream B is deduplicated.
        assertFalse(tracker.emitIfChanged(sharedP7State, dispatch))
        assertTrue(queued.isEmpty())
    }

    @Test
    fun pendingUnboundStateClearedOnStreamSwitchInputResetAndDisableOrReset() {
        val mode = DolbyVisionCompatMode.CONVERT_P81
        val output = PlayerOutputModeController()
        output.dvCompatMode = mode
        output.currentSourceDvProfile = "7"
        val pipeline = output.stageDvRuntimeForBuild(false)
        val genB = output.allocateDvMediaItemGeneration()
        output.resetDvForNextEpisode("5", genB)
        val expectedBInitial = output.dvRuntimeState

        val queued = ArrayDeque<() -> Unit>()
        var refreshCount = 0
        val dispatch = PlayerPipelineLifecycle.createDvRuntimeStateDispatcher(
            outputMode = output,
            dvGen = pipeline,
            post = { queued.addLast(it) },
            onFormatChanged = { refreshCount += 1 },
        )
        val stateA = DolbyVisionRuntimeState(mode, ActiveDvOutputPath.CONVERTED_P81, "7")
        val stateB1 = DolbyVisionRuntimeState(mode, ActiveDvOutputPath.FALLBACK_HDR10, "5", fallbackReason = "异常自动降级")
        val stateB2 = DolbyVisionRuntimeState(mode, ActiveDvOutputPath.FALLBACK_HDR10, "5", elType = DetectedDvElType.MEL, fallbackReason = "异常自动降级")

        // (a) Stream switches to B before unresolved A resolves -> A's pending state must not emit under B.
        val trackerSwitch = DvStreamStateTracker()
        trackerSwitch.onStreamBound(null)
        assertFalse(trackerSwitch.emitIfChanged(stateA, dispatch))
        trackerSwitch.onStreamBound(null)
        assertNull(trackerSwitch.pendingUnboundState)
        assertFalse(trackerSwitch.onTimelineUpdated({ DvMediaItemTag(genB, "5") }, dispatch))
        assertTrue(queued.isEmpty())
        assertEquals(expectedBInitial, output.dvRuntimeState)
        assertEquals(0, refreshCount)

        // (b) disable/reset (clear) discards pending state so a later timeline update never emits it.
        val trackerClear = DvStreamStateTracker()
        trackerClear.onStreamBound(null)
        assertFalse(trackerClear.emitIfChanged(stateA, dispatch))
        trackerClear.clear()
        assertNull(trackerClear.pendingUnboundState)
        assertFalse(trackerClear.onTimelineUpdated({ DvMediaItemTag(genB, "5") }, dispatch))
        assertTrue(queued.isEmpty())
        assertEquals(expectedBInitial, output.dvRuntimeState)
        assertEquals(0, refreshCount)

        // (c) Multiple unresolved updates keep the latest state (preserving fallbackReason) and flush only latest.
        val trackerLatest = DvStreamStateTracker()
        trackerLatest.onStreamBound(null)
        assertFalse(trackerLatest.emitIfChanged(stateB1, dispatch))
        assertEquals("异常自动降级", trackerLatest.latestKnownState?.fallbackReason)
        assertFalse(trackerLatest.emitIfChanged(stateB2, dispatch))
        assertEquals(stateB2, trackerLatest.latestKnownState)
        assertTrue(trackerLatest.onTimelineUpdated({ DvMediaItemTag(genB, "5") }, dispatch))
        assertEquals(1, queued.size)
        queued.removeFirst().invoke()
        assertEquals(stateB2, output.dvRuntimeState)
        assertEquals(1, refreshCount)

        // (d) onInputFormatReset clears pending state, resolves tagB, and accepts subsequent stateB2 cleanly.
        val genB2 = output.allocateDvMediaItemGeneration()
        output.resetDvForNextEpisode("5", genB2)
        val trackerReset = DvStreamStateTracker()
        trackerReset.onStreamBound(null)
        assertFalse(trackerReset.emitIfChanged(stateA, dispatch))
        trackerReset.onInputFormatReset { DvMediaItemTag(genB2, "5") }
        assertNull(trackerReset.pendingUnboundState)
        assertEquals(DvMediaItemTag(genB2, "5"), trackerReset.streamMediaItemTag)
        assertTrue(trackerReset.emitIfChanged(stateB2, dispatch))
        assertEquals(1, queued.size)
        queued.removeFirst().invoke()
        assertEquals(stateB2, output.dvRuntimeState)
        assertEquals(2, refreshCount)
    }

    @Test
    fun resetDvForNextEpisodeNeverReusesStaleOrUnallocatedTargetGeneration() {
        val output = PlayerOutputModeController()
        output.dvCompatMode = DolbyVisionCompatMode.CONVERT_P81
        output.currentSourceDvProfile = "7"
        val pipeline = output.stageDvRuntimeForBuild(false)
        val gen1 = output.currentDvMediaItemGeneration()

        // Passing already-active/stale gen1 must allocate a strictly newer generation.
        val afterStaleTarget = output.resetDvForNextEpisode("7", targetMediaItemGen = gen1)
        assertTrue(afterStaleTarget > gen1)
        assertFalse(output.applyDvRuntimeIfCurrent(pipeline, gen1, DolbyVisionRuntimeState(sourceProfile = "7")))
        assertTrue(output.applyDvRuntimeIfCurrent(pipeline, afterStaleTarget, DolbyVisionRuntimeState(sourceProfile = "7")))

        // Passing an unallocated future token must also fall back to a newly allocated monotonic token.
        val unallocated = afterStaleTarget + 100L
        val afterUnallocated = output.resetDvForNextEpisode("5", targetMediaItemGen = unallocated)
        assertTrue(afterUnallocated > afterStaleTarget)
        assertNotEquals(unallocated, afterUnallocated)
        assertFalse(output.applyDvRuntimeIfCurrent(pipeline, afterStaleTarget, DolbyVisionRuntimeState(sourceProfile = "7")))
        assertFalse(output.applyDvRuntimeIfCurrent(pipeline, unallocated, DolbyVisionRuntimeState(sourceProfile = "5")))
        assertTrue(output.applyDvRuntimeIfCurrent(pipeline, afterUnallocated, DolbyVisionRuntimeState(sourceProfile = "5")))
    }

    private fun createTaggedMediaItem(mediaId: String, tag: Any?): MediaItem {
        val localConfigCtor = MediaItem.LocalConfiguration::class.java.getDeclaredConstructor(
            Uri::class.java,
            String::class.java,
            MediaItem.DrmConfiguration::class.java,
            MediaItem.AdsConfiguration::class.java,
            List::class.java,
            String::class.java,
            ImmutableList::class.java,
            Any::class.java,
            Long::class.javaPrimitiveType,
        ).apply { isAccessible = true }
        val localConfig = localConfigCtor.newInstance(
            null,
            null,
            null,
            null,
            emptyList<StreamKey>(),
            null,
            ImmutableList.of<MediaItem.SubtitleConfiguration>(),
            tag,
            C.TIME_UNSET,
        )
        val mediaItemCtor = MediaItem::class.java.getDeclaredConstructor(
            String::class.java,
            MediaItem.ClippingProperties::class.java,
            MediaItem.LocalConfiguration::class.java,
            MediaItem.LiveConfiguration::class.java,
            androidx.media3.common.MediaMetadata::class.java,
            MediaItem.RequestMetadata::class.java,
        ).apply { isAccessible = true }
        return mediaItemCtor.newInstance(
            mediaId,
            MediaItem.EMPTY.clippingProperties,
            localConfig,
            MediaItem.LiveConfiguration.UNSET,
            androidx.media3.common.MediaMetadata.EMPTY,
            MediaItem.RequestMetadata.EMPTY,
        )
    }

    private class FakeMediaItemTimeline(
        private val entries: List<Pair<Any, MediaItem>>,
    ) : Timeline() {
        override fun getWindowCount(): Int = entries.size

        override fun getWindow(windowIndex: Int, window: Window, defaultPositionProjectionUs: Long): Window =
            window.set(
                /* uid = */ entries[windowIndex].first,
                /* mediaItem = */ entries[windowIndex].second,
                /* manifest = */ null,
                /* presentationStartTimeMs = */ C.TIME_UNSET,
                /* windowStartTimeMs = */ C.TIME_UNSET,
                /* elapsedRealtimeEpochOffsetMs = */ C.TIME_UNSET,
                /* isSeekable = */ true,
                /* isDynamic = */ false,
                /* liveConfiguration = */ null,
                /* defaultPositionUs = */ 0L,
                /* durationUs = */ 60_000_000L,
                /* firstPeriodIndex = */ windowIndex,
                /* lastPeriodIndex = */ windowIndex,
                /* positionInFirstPeriodUs = */ 0L,
            )

        override fun getPeriodCount(): Int = entries.size

        override fun getPeriod(periodIndex: Int, period: Period, setIds: Boolean): Period =
            period.set(
                /* id = */ if (setIds) entries[periodIndex].first else null,
                /* uid = */ if (setIds) entries[periodIndex].first else null,
                /* windowIndex = */ periodIndex,
                /* durationUs = */ 60_000_000L,
                /* positionInWindowUs = */ 0L,
            )

        override fun getIndexOfPeriod(uid: Any): Int = entries.indexOfFirst { it.first == uid }

        override fun getUidOfPeriod(periodIndex: Int): Any = entries[periodIndex].first
    }
}
