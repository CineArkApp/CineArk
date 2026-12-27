package app.cineark.tv.feature.player

import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.mediacodec.MediaCodecDecoderException
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.settings.AudioOutputMode
import app.cineark.tv.core.settings.DolbyVisionCompatMode
import app.cineark.tv.feature.player.dv.ActiveDvOutputPath
import app.cineark.tv.feature.player.dv.rewriteFormatForDvCompat
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.PlaySource
import app.cineark.tv.feature.server.cacheScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PreloadedEpisodePipelineReuseTest {

    private val server = MediaServer(
        id = "srv-1",
        name = "Home",
        baseUrl = "https://video.home.test",
        type = ServerType.JELLYFIN,
        accessToken = "tok",
        userId = "u-1",
    )

    private val ep1 = PlaySource(
        itemId = "ep1",
        streamUrl = "https://video.home.test/Videos/ep1/stream.mkv",
        container = "mkv",
        directPlay = true,
    )

    private val ep2 = ep1.copy(
        itemId = "ep2",
        streamUrl = "https://video.home.test/Videos/ep2/stream.mkv",
    )

    private val ep2Item = LibraryItem(id = "ep2", name = "Episode 2", type = ItemType.EPISODE)

    private fun fakePreloadContext(source: PlaySource = ep2) = PreloadedNextEpisodeContext(
        server = server,
        item = ep2Item,
        version = null,
        source = source,
    )

    private fun codecInfo(name: String, mimeType: String): MediaCodecInfo = MediaCodecInfo.newInstance(
        name,
        mimeType,
        mimeType,
        null,
        false,
        false,
        false,
        false,
        false,
    )

    private class FakePreloadPlaylistHost : PreloadPlaylistHost {
        val items = mutableListOf(MediaItem.EMPTY)
        override var pauseAtEndOfMediaItems: Boolean = false
        override val mediaItemCount: Int get() = items.size

        override fun addMediaItem(mediaItem: MediaItem) {
            items.add(mediaItem)
        }

        override fun removeMediaItems(fromIndex: Int, toIndex: Int) {
            val from = fromIndex.coerceIn(0, items.size)
            val to = toIndex.coerceIn(from, items.size)
            items.subList(from, to).clear()
        }
    }

    @Test
    fun dvFallbackOnEpisodeARejectsPreloadAndTransitionReuseSoEpisodeBUsesFreshNativeP5Pipeline() {
        val resources = PlayerSessionResources()
        val output = PlayerOutputModeController()
        output.dvCompatMode = DolbyVisionCompatMode.NATIVE
        output.audioOutputMode = AudioOutputMode.SYSTEM
        output.currentSourceDvProfile = "7"
        resources.resetForPrepareStart(ep1, bufferConfig = null, prefetchedHead = null)
        val initialPipelineGen = output.stageDvRuntimeForBuild(forceDvFallback = false)

        val dvDecoder = codecInfo("c2.vendor.dv.decoder", MimeTypes.VIDEO_DOLBY_VISION)
        val hevcDecoder = codecInfo("c2.vendor.hevc.decoder", MimeTypes.VIDEO_H265)
        val baseSelector = MediaCodecSelector { mimeType, _, _ ->
            when {
                mimeType.equals(MimeTypes.VIDEO_DOLBY_VISION, ignoreCase = true) -> listOf(dvDecoder)
                mimeType.equals(MimeTypes.VIDEO_H265, ignoreCase = true) -> listOf(hevcDecoder)
                else -> emptyList()
            }
        }

        val p7Format = Format.Builder()
            .setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION)
            .setCodecs("dvhe.07.06")
            .build()
        val dvError = ExoPlaybackException.createForRenderer(
            MediaCodecDecoderException(IllegalStateException("DV init failed"), dvDecoder),
            "DvFallbackMediaCodecVideoRenderer",
            0,
            p7Format,
            C.FORMAT_HANDLED,
            null,
            false,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
        )

        var rebuiltForceDv: Boolean? = null
        var rebuiltForceFfmpeg: Boolean? = null
        val handled = PlayerPipelineLifecycle.handleDecoderFallback(
            error = dvError,
            currentVideoCodecLabel = "DV P7",
            usePreferFfmpeg = false,
            retriedWithFfmpegFallback = resources.retriedWithFfmpegFallback,
            alreadyAtDvBaseLayer = output.isAlreadyAtDvBaseLayer(resources.retriedWithDvFallback),
            forceDvFallback = false,
            excludedVideoDecoders = resources.excludedVideoDecoders,
            onMarkDvFallback = { reason ->
                resources.retriedWithDvFallback = true
                resources.dvFallbackReason = reason
            },
            onMarkFfmpegFallback = { resources.retriedWithFfmpegFallback = true },
            onRebuild = { _, nextForceDv, nextForceFfmpeg, _ ->
                rebuiltForceDv = nextForceDv
                rebuiltForceFfmpeg = nextForceFfmpeg
            },
        )
        assertTrue(handled)
        assertEquals(true, rebuiltForceDv)
        assertEquals(false, rebuiltForceFfmpeg)
        assertTrue(resources.retriedWithDvFallback)
        assertTrue(resources.excludedVideoDecoders.isEmpty())

        val degradedConfig = PlayerPipelineConfig(
            dvCompatMode = output.dvCompatMode,
            forceDvFallback = rebuiltForceDv!!,
            excludedVideoDecoders = resources.excludedVideoDecoders.toSet(),
            configuredAudioOutputMode = output.audioOutputMode,
            effectiveAudioOutputMode = output.audioOutputMode,
            forceFfmpegFallback = rebuiltForceFfmpeg!!,
            forcePcmAudioForSpeed = false,
        )
        assertTrue(degradedConfig.hasFaultDegradation)
        resources.recordBuiltPipelineConfig(degradedConfig)
        val degradedPipelineGen = output.stageDvRuntimeForBuild(forceDvFallback = true)
        assertTrue(degradedPipelineGen > initialPipelineGen)

        // Both lower-level reuse check and PlaybackSessionCoordinator.playOnServer gate must reject reuse.
        assertFalse(
            canReusePlayerForPreloadedNextEpisode(
                currentSource = ep1,
                nextSource = ep2,
                currentAssLikely = false,
                nextAssLikely = false,
                pipelineConfig = degradedConfig,
                targetAudioOutputMode = AudioOutputMode.SYSTEM,
                targetDvCompatMode = DolbyVisionCompatMode.NATIVE,
            ),
        )
        assertFalse(
            canUsePreloadedNextEpisode(
                version = null,
                preferredAudio = null,
                preloaded = fakePreloadContext(),
                targetServerCacheScope = server.cacheScope(),
                targetItemId = ep2.itemId,
                targetAudioOutputMode = AudioOutputMode.SYSTEM,
                targetDvCompatMode = DolbyVisionCompatMode.NATIVE,
                activePipelineConfig = resources.activePipelineConfig,
                currentForcePcmAudioForSpeed = false,
                hasPreloadedSlot = true,
            ),
        )

        // PlayerPreloadSlot must refuse to enqueue B on the degraded pipeline.
        val fakeHost = FakePreloadPlaylistHost()
        val slot = PlayerPreloadSlot()
        assertFalse(
            slot.preloadNextEpisode(
                host = fakeHost,
                currentSource = ep1,
                itemId = ep2.itemId,
                nextSource = ep2,
                currentAssLikely = false,
                pipelineConfig = resources.activePipelineConfig,
                currentPipelineGen = degradedPipelineGen,
                targetAudioOutputMode = AudioOutputMode.SYSTEM,
                targetDvCompatMode = DolbyVisionCompatMode.NATIVE,
                allocateMediaItemGen = output::allocateDvMediaItemGeneration,
                buildMediaItem = { _, _ -> MediaItem.EMPTY },
            ),
        )
        assertEquals(1, fakeHost.items.size)
        assertFalse(fakeHost.pauseAtEndOfMediaItems)
        assertFalse(slot.isNextEpisodePreloaded)

        // Verify degraded renderer/selector vs fresh B pipeline for DV P5.
        val p5Format = Format.Builder()
            .setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION)
            .setCodecs("dvhe.05.06")
            .build()
        val degradedSelector = buildCineArkCodecSelector(
            forceDvFallback = degradedConfig.forceDvFallback,
            excludedVideoDecoders = degradedConfig.excludedVideoDecoders,
            baseSelector = baseSelector,
        )
        assertEquals(
            listOf("c2.vendor.dv.decoder"),
            degradedSelector.getDecoderInfos(MimeTypes.VIDEO_DOLBY_VISION, false, false).map { it.name },
        )
        assertEquals(
            listOf("c2.vendor.hevc.decoder"),
            degradedSelector.getDecoderInfos(MimeTypes.VIDEO_H265, false, false).map { it.name },
        )
        // P5 has no HDR10-compatible base layer so forced DV fallback must not downgrade it to HDR10/HEVC.
        assertEquals(
            ActiveDvOutputPath.NATIVE,
            rewriteFormatForDvCompat(p5Format, DolbyVisionCompatMode.NATIVE, degradedConfig.forceDvFallback, true).second,
        )
        assertEquals(
            ActiveDvOutputPath.FALLBACK_HDR10,
            rewriteFormatForDvCompat(p7Format, DolbyVisionCompatMode.NATIVE, degradedConfig.forceDvFallback, true).second,
        )

        // Fresh standard prepare for B restores native P5 decoding, selector, and runtime state.
        resources.resetForPrepareStart(ep2, bufferConfig = null, prefetchedHead = null)
        output.resetForPrepare(AudioOutputMode.SYSTEM, DolbyVisionCompatMode.NATIVE, "5")
        val freshConfig = PlayerPipelineConfig(
            dvCompatMode = output.dvCompatMode,
            forceDvFallback = false,
            excludedVideoDecoders = resources.excludedVideoDecoders.toSet(),
            configuredAudioOutputMode = output.audioOutputMode,
            effectiveAudioOutputMode = output.audioOutputMode,
        )
        resources.recordBuiltPipelineConfig(freshConfig)
        output.stageDvRuntimeForBuild(forceDvFallback = false)
        assertFalse(freshConfig.hasFaultDegradation)

        val freshSelector = buildCineArkCodecSelector(
            forceDvFallback = freshConfig.forceDvFallback,
            excludedVideoDecoders = freshConfig.excludedVideoDecoders,
            baseSelector = baseSelector,
        )
        assertEquals(
            listOf("c2.vendor.dv.decoder"),
            freshSelector.getDecoderInfos(MimeTypes.VIDEO_DOLBY_VISION, false, false).map { it.name },
        )
        val (freshP5Format, freshP5Path) = rewriteFormatForDvCompat(
            format = p5Format,
            compatMode = DolbyVisionCompatMode.NATIVE,
            forceDvFallback = freshConfig.forceDvFallback,
            libDoviAvailable = true,
        )
        assertEquals(ActiveDvOutputPath.NATIVE, freshP5Path)
        assertEquals(MimeTypes.VIDEO_DOLBY_VISION, freshP5Format.sampleMimeType)
        assertEquals("dvhe.05.06", freshP5Format.codecs)
        assertEquals(ActiveDvOutputPath.NATIVE, output.dvRuntimeState.activePath)
        assertEquals("5", output.dvRuntimeState.sourceProfile)
        assertNull(output.dvRuntimeState.fallbackReason)
    }

    @Test
    fun excludedVideoDecoderWithoutDvFallbackAlsoRejectsReuseAndFreshBRecoversDecoder() {
        val hevc1 = codecInfo("c2.vendor.hevc.1", MimeTypes.VIDEO_H265)
        val hevc2 = codecInfo("c2.vendor.hevc.2", MimeTypes.VIDEO_H265)
        val baseSelector = MediaCodecSelector { mimeType, _, _ ->
            if (mimeType.equals(MimeTypes.VIDEO_H265, ignoreCase = true)) listOf(hevc1, hevc2) else emptyList()
        }
        val excludedConfig = PlayerPipelineConfig(
            dvCompatMode = DolbyVisionCompatMode.NATIVE,
            forceDvFallback = false,
            excludedVideoDecoders = setOf("c2.vendor.hevc.1"),
            configuredAudioOutputMode = AudioOutputMode.SYSTEM,
            effectiveAudioOutputMode = AudioOutputMode.SYSTEM,
        )
        assertTrue(excludedConfig.hasFaultDegradation)
        assertFalse(
            canReusePlayerForPreloadedNextEpisode(
                ep1,
                ep2,
                currentAssLikely = false,
                nextAssLikely = false,
                pipelineConfig = excludedConfig,
                targetAudioOutputMode = AudioOutputMode.SYSTEM,
                targetDvCompatMode = DolbyVisionCompatMode.NATIVE,
            ),
        )
        assertFalse(
            canUsePreloadedNextEpisode(
                version = null,
                preferredAudio = null,
                preloaded = fakePreloadContext(),
                targetServerCacheScope = server.cacheScope(),
                targetItemId = ep2.itemId,
                targetAudioOutputMode = AudioOutputMode.SYSTEM,
                targetDvCompatMode = DolbyVisionCompatMode.NATIVE,
                activePipelineConfig = excludedConfig,
                currentForcePcmAudioForSpeed = false,
                hasPreloadedSlot = true,
            ),
        )

        val degradedSelector = buildCineArkCodecSelector(false, excludedConfig.excludedVideoDecoders, baseSelector)
        assertEquals(
            listOf("c2.vendor.hevc.2"),
            degradedSelector.getDecoderInfos(MimeTypes.VIDEO_H265, false, false).map { it.name },
        )
        val freshSelector = buildCineArkCodecSelector(false, emptySet(), baseSelector)
        assertEquals(
            listOf("c2.vendor.hevc.1", "c2.vendor.hevc.2"),
            freshSelector.getDecoderInfos(MimeTypes.VIDEO_H265, false, false).map { it.name },
        )
    }

    @Test
    fun temporaryFfmpegFallbackRejectsReuseWhileUserSelectedPcmAndSpeedPcmPreserveReuse() {
        listOf(AudioOutputMode.SYSTEM, AudioOutputMode.IEC61937).forEach { configured ->
            val tempFfmpegConfig = PlayerPipelineConfig(
                dvCompatMode = DolbyVisionCompatMode.NATIVE,
                configuredAudioOutputMode = configured,
                effectiveAudioOutputMode = AudioOutputMode.PCM,
                forceFfmpegFallback = true,
            )
            assertTrue(tempFfmpegConfig.hasFaultDegradation)
            assertFalse(
                canReusePlayerForPreloadedNextEpisode(
                    ep1,
                    ep2,
                    false,
                    false,
                    pipelineConfig = tempFfmpegConfig,
                    targetAudioOutputMode = configured,
                    targetDvCompatMode = DolbyVisionCompatMode.NATIVE,
                ),
            )
            assertFalse(
                canUsePreloadedNextEpisode(
                    version = null,
                    preferredAudio = null,
                    preloaded = fakePreloadContext(),
                    targetServerCacheScope = server.cacheScope(),
                    targetItemId = ep2.itemId,
                    targetAudioOutputMode = configured,
                    targetDvCompatMode = DolbyVisionCompatMode.NATIVE,
                    activePipelineConfig = tempFfmpegConfig,
                    currentForcePcmAudioForSpeed = false,
                    hasPreloadedSlot = true,
                ),
            )
        }

        // User-selected PCM (even if previously triggered via forceFfmpeg retry promotion) is NOT fault degradation.
        val userPcmConfig = PlayerPipelineConfig(
            dvCompatMode = DolbyVisionCompatMode.CONVERT_P81,
            configuredAudioOutputMode = AudioOutputMode.PCM,
            effectiveAudioOutputMode = AudioOutputMode.PCM,
            forceFfmpegFallback = false,
        )
        assertFalse(userPcmConfig.hasFaultDegradation)
        assertTrue(
            canReusePlayerForPreloadedNextEpisode(
                ep1,
                ep2,
                false,
                false,
                pipelineConfig = userPcmConfig,
                targetAudioOutputMode = AudioOutputMode.PCM,
                targetDvCompatMode = DolbyVisionCompatMode.CONVERT_P81,
            ),
        )
        assertTrue(
            canUsePreloadedNextEpisode(
                version = null,
                preferredAudio = null,
                preloaded = fakePreloadContext(),
                targetServerCacheScope = server.cacheScope(),
                targetItemId = ep2.itemId,
                targetAudioOutputMode = AudioOutputMode.PCM,
                targetDvCompatMode = DolbyVisionCompatMode.CONVERT_P81,
                activePipelineConfig = userPcmConfig,
                currentForcePcmAudioForSpeed = false,
                hasPreloadedSlot = true,
            ),
        )

        // Speed-forced PCM preserves reuse only while speed-forced PCM and configured audio mode still match.
        val speedPcmConfig = PlayerPipelineConfig(
            dvCompatMode = DolbyVisionCompatMode.NATIVE,
            configuredAudioOutputMode = AudioOutputMode.IEC61937,
            effectiveAudioOutputMode = AudioOutputMode.PCM,
            forceFfmpegFallback = false,
            forcePcmAudioForSpeed = true,
        )
        assertFalse(speedPcmConfig.hasFaultDegradation)
        assertTrue(
            canReusePlayerForPreloadedNextEpisode(
                ep1,
                ep2,
                false,
                false,
                pipelineConfig = speedPcmConfig,
                targetAudioOutputMode = AudioOutputMode.IEC61937,
                targetDvCompatMode = DolbyVisionCompatMode.NATIVE,
                currentForcePcmAudioForSpeed = true,
            ),
        )
        assertFalse(
            canReusePlayerForPreloadedNextEpisode(
                ep1,
                ep2,
                false,
                false,
                pipelineConfig = speedPcmConfig,
                targetAudioOutputMode = AudioOutputMode.IEC61937,
                targetDvCompatMode = DolbyVisionCompatMode.NATIVE,
                currentForcePcmAudioForSpeed = false,
            ),
        )
        assertFalse(
            canUsePreloadedNextEpisode(
                version = null,
                preferredAudio = null,
                preloaded = fakePreloadContext(),
                targetServerCacheScope = server.cacheScope(),
                targetItemId = ep2.itemId,
                targetAudioOutputMode = AudioOutputMode.SYSTEM,
                targetDvCompatMode = DolbyVisionCompatMode.NATIVE,
                activePipelineConfig = speedPcmConfig,
                currentForcePcmAudioForSpeed = true,
                hasPreloadedSlot = true,
            ),
        )
    }

    @Test
    fun normalConsecutiveEpisodesWithSameUserConfigPreservePreloadAndSamePipelineReuse() {
        for (audioMode in AudioOutputMode.entries) {
            for (dvMode in DolbyVisionCompatMode.entries) {
                val resources = PlayerSessionResources()
                val output = PlayerOutputModeController()
                output.audioOutputMode = audioMode
                output.dvCompatMode = dvMode
                val pipelineGen = output.stageDvRuntimeForBuild(false)
                val cleanConfig = PlayerPipelineConfig(
                    dvCompatMode = dvMode,
                    configuredAudioOutputMode = audioMode,
                    effectiveAudioOutputMode = audioMode,
                )
                resources.resetForPrepareStart(ep1, bufferConfig = null, prefetchedHead = null)
                resources.recordBuiltPipelineConfig(cleanConfig)

                val fakeHost = FakePreloadPlaylistHost()
                val slot = PlayerPreloadSlot()
                assertTrue(
                    slot.preloadNextEpisode(
                        host = fakeHost,
                        currentSource = ep1,
                        itemId = ep2.itemId,
                        nextSource = ep2,
                        currentAssLikely = false,
                        pipelineConfig = resources.activePipelineConfig,
                        currentPipelineGen = pipelineGen,
                        targetAudioOutputMode = audioMode,
                        targetDvCompatMode = dvMode,
                        allocateMediaItemGen = output::allocateDvMediaItemGeneration,
                        buildMediaItem = { _, _ -> MediaItem.EMPTY },
                    ),
                )
                assertEquals(2, fakeHost.items.size)
                assertTrue(fakeHost.pauseAtEndOfMediaItems)
                assertTrue(slot.isNextEpisodePreloaded)
                assertTrue(slot.hasPreloadedNextEpisode(fakeHost, ep2.itemId, pipelineGen))
                assertTrue(
                    canUsePreloadedNextEpisode(
                        version = null,
                        preferredAudio = null,
                        preloaded = fakePreloadContext(),
                        targetServerCacheScope = server.cacheScope(),
                        targetItemId = ep2.itemId,
                        targetAudioOutputMode = audioMode,
                        targetDvCompatMode = dvMode,
                        activePipelineConfig = resources.activePipelineConfig,
                        currentForcePcmAudioForSpeed = false,
                        hasPreloadedSlot = true,
                    ),
                )

                val consumed = slot.consumeForTransition(fakeHost, ep2.itemId, pipelineGen)
                assertNotNull(consumed)
                assertEquals(ep2, consumed!!.source)
                resources.resetForNextEpisode(consumed.source)
                assertEquals(cleanConfig, resources.activePipelineConfig)
                assertFalse(resources.retriedWithDvFallback)
                assertFalse(resources.retriedWithFfmpegFallback)
                assertTrue(resources.excludedVideoDecoders.isEmpty())
            }
        }
    }

    @Test
    fun pipelineRebuildAfterPreloadInvalidatesSlotCleansUpAndPreventsDuplicateProgressReport() {
        val persistScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val resources = PlayerSessionResources()
            val output = PlayerOutputModeController()
            output.audioOutputMode = AudioOutputMode.SYSTEM
            output.dvCompatMode = DolbyVisionCompatMode.NATIVE
            val reporter = PlayerProgressReporter(
                persistScope = persistScope,
                positionDao = null,
                handler = Handler(Looper.getMainLooper()),
                playerProvider = { null },
                isWaitingForDisplaySyncProvider = { false },
            )
            val reports = mutableListOf<Triple<String, Long, Boolean>>()
            reporter.setResumeIdentity("ep1", server.id, knownDurationMs = 1_200_000L)
            reporter.resetForPrepare(0L)
            reporter.markPlaybackReady()
            reporter.lastPosMs = 950_000L
            reporter.setProgressReporter { pos, _, _, stopped, _ ->
                reports += Triple("ep1", pos, stopped)
            }

            val cleanConfig = PlayerPipelineConfig(
                dvCompatMode = DolbyVisionCompatMode.NATIVE,
                configuredAudioOutputMode = AudioOutputMode.SYSTEM,
                effectiveAudioOutputMode = AudioOutputMode.SYSTEM,
            )
            val cleanPipelineGen = output.stageDvRuntimeForBuild(false)
            resources.resetForPrepareStart(ep1, bufferConfig = null, prefetchedHead = null)
            resources.recordBuiltPipelineConfig(cleanConfig)

            val fakeHost = FakePreloadPlaylistHost()
            val slot = PlayerPreloadSlot()
            assertTrue(
                slot.preloadNextEpisode(
                    host = fakeHost,
                    currentSource = ep1,
                    itemId = ep2.itemId,
                    nextSource = ep2,
                    currentAssLikely = false,
                    pipelineConfig = resources.activePipelineConfig,
                    currentPipelineGen = cleanPipelineGen,
                    targetAudioOutputMode = AudioOutputMode.SYSTEM,
                    targetDvCompatMode = DolbyVisionCompatMode.NATIVE,
                    allocateMediaItemGen = output::allocateDvMediaItemGeneration,
                    buildMediaItem = { _, _ -> MediaItem.EMPTY },
                ),
            )
            assertEquals(2, fakeHost.items.size)
            assertTrue(fakeHost.pauseAtEndOfMediaItems)

            // (a) Pipeline rebuild advances pipelineGen and records degraded config -> old slot is invalidated.
            val rebuiltPipelineGen = output.stageDvRuntimeForBuild(forceDvFallback = true)
            val degradedConfig = cleanConfig.copy(forceDvFallback = true)
            resources.recordBuiltPipelineConfig(degradedConfig)

            assertFalse(slot.hasPreloadedNextEpisode(fakeHost, ep2.itemId, rebuiltPipelineGen))
            assertNull(slot.consumeForTransition(fakeHost, ep2.itemId, rebuiltPipelineGen))
            assertFalse(
                canUsePreloadedNextEpisode(
                    version = null,
                    preferredAudio = null,
                    preloaded = fakePreloadContext(),
                    targetServerCacheScope = server.cacheScope(),
                    targetItemId = ep2.itemId,
                    targetAudioOutputMode = AudioOutputMode.SYSTEM,
                    targetDvCompatMode = DolbyVisionCompatMode.NATIVE,
                    activePipelineConfig = resources.activePipelineConfig,
                    currentForcePcmAudioForSpeed = false,
                    hasPreloadedSlot = slot.hasPreloadedNextEpisode(fakeHost, ep2.itemId, rebuiltPipelineGen),
                ),
            )

            // (b) Re-entering preloadNextEpisode with incompatible config actively removes stale item 1 and resets pause flag.
            assertFalse(
                slot.preloadNextEpisode(
                    host = fakeHost,
                    currentSource = ep1,
                    itemId = ep2.itemId,
                    nextSource = ep2,
                    currentAssLikely = false,
                    pipelineConfig = degradedConfig,
                    currentPipelineGen = rebuiltPipelineGen,
                    targetAudioOutputMode = AudioOutputMode.SYSTEM,
                    targetDvCompatMode = DolbyVisionCompatMode.NATIVE,
                    allocateMediaItemGen = output::allocateDvMediaItemGeneration,
                    buildMediaItem = { _, _ -> MediaItem.EMPTY },
                ),
            )
            assertEquals(1, fakeHost.items.size)
            assertFalse(fakeHost.pauseAtEndOfMediaItems)
            assertFalse(slot.isNextEpisodePreloaded)
            assertNull(slot.preloadedPipelineGen)

            // Rejecting transition did not mutate reporter identity or emit a premature/duplicate stop report.
            assertEquals("ep1", reporter.resumeItemId)
            assertTrue(reports.isEmpty())
            reporter.flushStoppedReport(completed = false)
            reporter.flushStoppedReport(completed = false)
            assertEquals(listOf(Triple("ep1", 950_000L, true)), reports)
        } finally {
            persistScope.cancel()
        }
    }

    @Test
    fun nonDefaultSpeedOnPassthroughWithoutSpeedPcmRejectsPreloadReuse() {
        val passthroughConfig = PlayerPipelineConfig(
            dvCompatMode = DolbyVisionCompatMode.NATIVE,
            configuredAudioOutputMode = AudioOutputMode.IEC61937,
            effectiveAudioOutputMode = AudioOutputMode.IEC61937,
            forcePcmAudioForSpeed = false,
        )
        assertTrue(
            passthroughConfig.isCompatibleForPreloadedNextEpisode(
                targetAudioOutputMode = AudioOutputMode.IEC61937,
                targetDvCompatMode = DolbyVisionCompatMode.NATIVE,
                currentForcePcmAudioForSpeed = false,
                currentPlaybackSpeed = 1.0f,
            ),
        )
        assertFalse(
            passthroughConfig.isCompatibleForPreloadedNextEpisode(
                targetAudioOutputMode = AudioOutputMode.IEC61937,
                targetDvCompatMode = DolbyVisionCompatMode.NATIVE,
                currentForcePcmAudioForSpeed = false,
                currentPlaybackSpeed = 1.5f,
            ),
        )
        val speedPcmConfig = passthroughConfig.copy(
            effectiveAudioOutputMode = AudioOutputMode.PCM,
            forcePcmAudioForSpeed = true,
        )
        assertTrue(
            speedPcmConfig.isCompatibleForPreloadedNextEpisode(
                targetAudioOutputMode = AudioOutputMode.IEC61937,
                targetDvCompatMode = DolbyVisionCompatMode.NATIVE,
                currentForcePcmAudioForSpeed = true,
                currentPlaybackSpeed = 1.5f,
            ),
        )
    }

    @Test
    fun dvP81AutoFallbackAndCrossEpisodeDvProfileChangeRejectPreloadReuse() {
        val p81Degraded = PlayerPipelineConfig(
            dvCompatMode = DolbyVisionCompatMode.NATIVE,
            forceDvP81Fallback = true,
            configuredAudioOutputMode = AudioOutputMode.SYSTEM,
            effectiveAudioOutputMode = AudioOutputMode.SYSTEM,
            sourceDvProfile = "7.6",
        )
        assertTrue(p81Degraded.hasFaultDegradation)
        assertFalse(
            p81Degraded.isCompatibleForPreloadedNextEpisode(
                targetAudioOutputMode = AudioOutputMode.SYSTEM,
                targetDvCompatMode = DolbyVisionCompatMode.NATIVE,
                nextSourceDvProfile = "7.6",
            ),
        )

        val cleanP7 = PlayerPipelineConfig(
            dvCompatMode = DolbyVisionCompatMode.NATIVE,
            configuredAudioOutputMode = AudioOutputMode.SYSTEM,
            effectiveAudioOutputMode = AudioOutputMode.SYSTEM,
            sourceDvProfile = "7.6",
        )
        assertTrue(
            cleanP7.isCompatibleForPreloadedNextEpisode(
                targetAudioOutputMode = AudioOutputMode.SYSTEM,
                targetDvCompatMode = DolbyVisionCompatMode.NATIVE,
                nextSourceDvProfile = "7.6",
            ),
        )
        assertFalse(
            cleanP7.isCompatibleForPreloadedNextEpisode(
                targetAudioOutputMode = AudioOutputMode.SYSTEM,
                targetDvCompatMode = DolbyVisionCompatMode.NATIVE,
                nextSourceDvProfile = "5",
            ),
        )
        assertFalse(
            cleanP7.isCompatibleForPreloadedNextEpisode(
                targetAudioOutputMode = AudioOutputMode.SYSTEM,
                targetDvCompatMode = DolbyVisionCompatMode.NATIVE,
                nextSourceDvProfile = null,
            ),
        )
    }
}
