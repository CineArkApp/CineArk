package app.cineark.tv.feature.player

import app.cineark.tv.core.player.db.PlaybackPositionDao
import app.cineark.tv.core.player.db.SeriesPlaybackPrefDao
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.MediaVersion
import app.cineark.tv.feature.server.PlaySource
import app.cineark.tv.feature.server.ServerRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import app.cineark.tv.feature.state.AccountUiState
import app.cineark.tv.feature.state.DetailsUiState
import app.cineark.tv.feature.state.PlaybackEndedAction
import app.cineark.tv.feature.state.PlayerSession
import app.cineark.tv.feature.server.cacheScope
import app.cineark.tv.feature.server.resolveCurrentWatchingEpisode
import app.cineark.tv.feature.server.resolveDanmakuMeta
import app.cineark.tv.feature.state.resolvePlaybackEndedAction
import app.cineark.tv.feature.server.resolveResumePositionMs
import app.cineark.tv.feature.server.syncCurrentEpisodeMetadata
import app.cineark.tv.feature.server.VideoVersionRule
import app.cineark.tv.feature.server.selectDefaultVideoVersion

internal data class PreloadedNextEpisodeContext(
    val server: MediaServer,
    val item: LibraryItem,
    val version: MediaVersion?,
    val source: PlaySource,
)

internal class PlaybackNextEpisodeCoordinator(
    private val serverRepository: () -> ServerRepository,
    private val playbackPositionDao: () -> PlaybackPositionDao,
    private val seriesPlaybackPrefDao: () -> SeriesPlaybackPrefDao? = { null },
    private val settingsState: () -> AppSettingsStore.Settings,
    private val sourceResolver: PlaybackSourceResolver,
    private val mediaPrefetcher: () -> MediaPrefetcher,
    private val introMarkStore: PlaybackIntroMarkStore,
    private val scope: CoroutineScope,
    private val readAccount: () -> AccountUiState,
    private val readDetails: () -> DetailsUiState,
    private val updateDetails: ((DetailsUiState) -> DetailsUiState) -> Unit,
    private val applyItemProgressLocally: (item: LibraryItem, positionMs: Long, durationMs: Long, watched: Boolean, updateHome: Boolean) -> Unit,
    private val currentEpoch: () -> Long,
    private val activeController: () -> PlayerController?,
    private val advanceEpisodeGeneration: () -> Long,
    private val onEnsureEpisodesLoaded: suspend (MediaServer, LibraryItem) -> Unit,
    private val onPlayNext: (LibraryItem) -> Unit,
    private val onPlaybackCompleted: () -> Unit,
    private val onBindProgress: (PlayerController, MediaServer, LibraryItem, PlaySource, MediaVersion?, Long, Long) -> Unit,
    private val onResetWindowFocus: () -> Unit,
    private val onSetSession: (PlayerSession) -> Unit,
) {
    var autoNextSuppressedItemId: String? = null
    private var nextEpisodePreloadJob: Job? = null
    var preloadedNextContext: PreloadedNextEpisodeContext? = null
        private set

    fun clearPreloadState(cancelPlayerSlot: Boolean = true) {
        nextEpisodePreloadJob?.cancel()
        nextEpisodePreloadJob = null
        preloadedNextContext = null
        if (cancelPlayerSlot) {
            activeController()?.cancelNextEpisodePreload()
        }
    }

    fun consumePreloadedContext(): PreloadedNextEpisodeContext? {
        nextEpisodePreloadJob?.cancel()
        nextEpisodePreloadJob = null
        return preloadedNextContext.also { preloadedNextContext = null }
    }

    fun setAutoNextSuppressed(itemId: String?) {
        autoNextSuppressedItemId = itemId
        if (itemId != null) clearPreloadState()
    }

    fun syncEpisodeSelectionState(item: LibraryItem) {
        if (item.type != ItemType.EPISODE) return
        updateDetails { cur ->
            val sameSeries = cur.currentItem?.id == item.seriesId ||
                cur.currentItem?.seriesId == item.seriesId ||
                cur.currentItem?.id == item.id ||
                cur.episodes.any { it.id == item.id }
            if (!sameSeries) cur
            else {
                val curItem = cur.currentItem
                val nextCur = if (curItem != null && curItem.type == ItemType.EPISODE) {
                    syncCurrentEpisodeMetadata(curItem, item)
                } else curItem
                val nextPreview = if (curItem?.type == ItemType.SERIES) item else cur.detailsPreviewEpisode
                cur.copy(
                    currentItem = nextCur,
                    lastPlayedEpisodeId = item.id,
                    detailsPreviewEpisode = nextPreview,
                )
            }
        }
    }

    fun attachPlaybackEndedListener(
        ctrl: PlayerController,
        server: MediaServer,
        item: LibraryItem,
        durationMs: Long,
        playbackEpoch: Long,
    ) {
        ctrl.setOnPlaybackEnded {
            if (playbackEpoch != currentEpoch()) return@setOnPlaybackEnded
            updateItemProgressLocally(item, durationMs, durationMs, watched = true, updateHome = server.id == readAccount().activeServer?.id)
            val (action, nextEp) = resolvePlaybackEndedAction(
                currentItemId = item.id,
                episodes = readDetails().episodes,
                suppressedItemId = autoNextSuppressedItemId,
            )
            if (action == PlaybackEndedAction.AUTO_PLAY_NEXT && nextEp != null) {
                updateDetails { cur ->
                    val curItem = cur.currentItem
                    if (curItem?.type == ItemType.EPISODE) {
                        cur.copy(
                            currentItem = syncCurrentEpisodeMetadata(curItem, nextEp),
                            lastPlayedEpisodeId = nextEp.id,
                        )
                    } else {
                        cur.copy(
                            lastPlayedEpisodeId = nextEp.id,
                            detailsPreviewEpisode = if (curItem?.type == ItemType.SERIES) nextEp else cur.detailsPreviewEpisode,
                        )
                    }
                }
                onPlayNext(nextEp)
            } else {
                onPlaybackCompleted()
            }
        }
    }

    fun attachNextEpisodePreloadTrigger(
        ctrl: PlayerController,
        server: MediaServer,
        item: LibraryItem,
        playbackEpoch: Long,
    ) {
        if (item.type != ItemType.EPISODE) {
            ctrl.setOnPreloadCheckTick(null)
            return
        }
        var triggeredForEpisode = false
        ctrl.setOnPreloadCheckTick { posMs, durMs, bufferedPosMs ->
            if (triggeredForEpisode) return@setOnPreloadCheckTick
            val s = settingsState()
            if (!s.nextEpisodePreload || autoNextSuppressedItemId == item.id) return@setOnPreloadCheckTick
            if (!ctrl.canReusePipelineForPreloadedNextEpisode(s.audioOutputModeEnum, s.dvCompatModeEnum)) {
                return@setOnPreloadCheckTick
            }
            if (!shouldTriggerNextEpisodePreload(posMs, durMs, bufferedPosMs, s.nextEpisodePreloadTriggerPercent)) {
                return@setOnPreloadCheckTick
            }
            val eps = readDetails().episodes
            val nextIdx = eps.indexOfFirst { it.id == item.id } + 1
            if (nextIdx !in 1 until eps.size) return@setOnPreloadCheckTick
            val nextEp = eps[nextIdx]
            triggeredForEpisode = true
            nextEpisodePreloadJob?.cancel()
            nextEpisodePreloadJob = scope.launch {
                val repo = serverRepository()
                val detailedNext = if (nextEp.mediaVersions.isEmpty() || nextEp.chapters.isEmpty()) {
                    runCatching { repo.itemDetail(server, nextEp.id) }.getOrNull() ?: nextEp
                } else nextEp
                currentCoroutineContext().ensureActive()
                if (playbackEpoch != currentEpoch() || activeController() !== ctrl || autoNextSuppressedItemId == item.id) {
                    return@launch
                }
                val chosenVersion = selectDefaultVideoVersion(
                    detailedNext.mediaVersions,
                    VideoVersionRule.fromSettings(settingsState()),
                )
                val nextSource = runCatching {
                    sourceResolver.resolvePlaySourceCached(server, detailedNext, chosenVersion, consume = false)
                }.getOrNull() ?: return@launch
                currentCoroutineContext().ensureActive()
                if (playbackEpoch != currentEpoch() || activeController() !== ctrl || autoNextSuppressedItemId == item.id) {
                    return@launch
                }
                val latestSettings = settingsState()
                val nextDvProfile = resolveEffectiveSourceDvProfile(detailedNext, chosenVersion)
                if (!ctrl.canReusePipelineForPreloadedNextEpisode(
                        targetAudioOutputMode = latestSettings.audioOutputModeEnum,
                        targetDvCompatMode = latestSettings.dvCompatModeEnum,
                        nextSourceDvProfile = nextDvProfile,
                    )
                ) {
                    return@launch
                }
                if (ctrl.preloadNextEpisode(
                        detailedNext.id,
                        nextSource,
                        sourceDvProfile = nextDvProfile,
                        expectedAudioOutputMode = latestSettings.audioOutputModeEnum,
                        expectedDvCompatMode = latestSettings.dvCompatModeEnum,
                    )
                ) {
                    preloadedNextContext = PreloadedNextEpisodeContext(server, detailedNext, chosenVersion, nextSource)
                }
            }
        }
    }

    suspend fun transitionToPreloadedNextEpisode(
        ctrl: PlayerController,
        preloaded: PreloadedNextEpisodeContext,
    ): Boolean {
        val server = preloaded.server
        val item = preloaded.item
        val chosenVersion = preloaded.version
        val source = preloaded.source
        val s = settingsState()
        val durationMs = (item.runTicks ?: 0L) / 10_000L
        val localPos = runCatching { playbackPositionDao().get(server.id, item.id) }.getOrNull()
        val savedSeriesPref = runCatching {
            seriesPlaybackPrefDao()?.get(server.id, resolveSeriesPreferenceKey(item))
        }.getOrNull()
        currentCoroutineContext().ensureActive()
        val latestSettings = settingsState()
        val serverResumeMs = (item.playbackPositionTicks ?: 0L) / 10_000L
        val resumeMs = resolveResumePositionMs(
            overrideResumeMs = null,
            serverPlayed = item.userDataPlayed,
            serverResumeMs = serverResumeMs,
            localPosition = localPos,
            serverLastPlayedMs = item.lastPlayedMs,
            durationMs = durationMs,
        )
        val (initialDanmakuOrigTitle, initialDanmakuSeasonName) = resolveDanmakuMeta(
            item = item,
            currentItem = readDetails().currentItem,
            seasons = readDetails().seasons,
        )
        val sourceDvProfile = resolveEffectiveSourceDvProfile(item, chosenVersion)
        val playbackEpoch = currentEpoch()
        var episodeGen = 0L
        if (!ctrl.transitionToPreloadedNextEpisode(
                itemId = item.id,
                serverId = server.id,
                knownDurationMs = durationMs,
                resumeFromMs = resumeMs,
                sourceDvProfile = sourceDvProfile,
                expectedAudioOutputMode = latestSettings.audioOutputModeEnum,
                expectedDvCompatMode = latestSettings.dvCompatModeEnum,
                onBeforePlaylistSwitch = {
                    episodeGen = advanceEpisodeGeneration()
                    onSetSession(
                        PlayerSession(
                            item = item,
                            activeVersionId = chosenVersion?.id,
                            playSource = source,
                            server = server,
                            danmakuOriginalTitle = initialDanmakuOrigTitle,
                            danmakuSeasonName = initialDanmakuSeasonName,
                        ),
                    )
                },
            )
        ) {
            return false
        }
        mediaPrefetcher().consumeSource(server.cacheScope(), item.id, chosenVersion?.id)
        if (item.type == ItemType.EPISODE) {
            syncEpisodeSelectionState(item)
            scope.launch { onEnsureEpisodesLoaded(server, item) }
        }
        onBindProgress(ctrl, server, item, source, chosenVersion, resumeMs, playbackEpoch)
        attachPlaybackEndedListener(ctrl, server, item, durationMs, playbackEpoch)
        ctrl.setAssFontScaleForLabel(latestSettings.subtitleSize)
        introMarkStore.loadIntroForController(server, ctrl, item, durationMs, latestSettings.introDataSource, expectedEpisodeGen = episodeGen)
        val autoSkip = latestSettings.introSkipBehavior == "自动跳过"
        ctrl.applyUserPrefs(latestSettings.skipIntro && autoSkip, latestSettings.skipOutro && autoSkip, latestSettings.danmakuOpacity)
        ctrl.applyDanmakuStyle(
            opacity = latestSettings.danmakuOpacity,
            fontSizeLabel = latestSettings.danmakuFontSize,
            speedLabel = latestSettings.danmakuSpeed,
            areaLabel = latestSettings.danmakuArea,
            blockTop = latestSettings.danmakuBlockTop,
            blockBottom = latestSettings.danmakuBlockBottom,
            blockColor = latestSettings.danmakuBlockColor,
            densityLabel = latestSettings.danmakuDensity,
        )
        savedSeriesPref?.playbackSpeed?.takeIf { it in 0.25f..4f }?.let { rememberedSpeed ->
            if (kotlin.math.abs(ctrl.playbackSpeed - rememberedSpeed) > 0.01f) {
                ctrl.setPlaybackSpeed(rememberedSpeed, persistPreference = false)
            }
        }
        savedSeriesPref?.aspectMode?.let { name ->
            PlayerAspectMode.entries.firstOrNull { it.name == name }
        }?.let { rememberedAspect ->
            ctrl.setAspectMode(rememberedAspect, persistPreference = false)
        }
        val (origLangHint, origTitleHint) = resolveAudioOriginalHints(
            item = item,
            detailItem = readDetails().currentItem,
            metadata = readDetails().metadata,
            danmakuOriginalTitle = initialDanmakuOrigTitle,
        )
        val audioPolicy = AudioTrackPreferencePolicy.fromSettings(
            settings = latestSettings,
            originalLanguageHint = origLangHint,
            originalTitleHint = origTitleHint,
        )
        val savedAudioSpec = savedSeriesPref?.toPreferredAudioSpec()
        if (savedAudioSpec != null) {
            ctrl.setPreferredAudio(savedAudioSpec, fallbackPolicy = audioPolicy)
        } else {
            val policyPreferredTrack = chosenVersion?.audioTracks
                ?.takeIf { it.size > 1 }
                ?.let { selectPreferredAudioTrack(it, audioPolicy) }
            if (policyPreferredTrack != null) {
                ctrl.setPreferredAudio(
                    spec = policyPreferredTrack.toPreferredAudioSpec(),
                    fallbackPolicy = audioPolicy,
                )
            } else {
                ctrl.setAudioTrackPolicy(audioPolicy)
            }
        }
        val savedSubtitleSpec = savedSeriesPref?.toPreferredSubtitleSpec()
        if (savedSubtitleSpec != null) {
            ctrl.setPreferredSubtitle(
                spec = savedSubtitleSpec,
                fallbackEnabled = latestSettings.subtitleEnabled,
                fallbackPreferredVersion = latestSettings.preferredSubtitleVersion,
            )
        } else {
            ctrl.setSubtitlePolicy(latestSettings.subtitleEnabled, latestSettings.preferredSubtitleVersion)
        }
        attachNextEpisodePreloadTrigger(ctrl, server, item, playbackEpoch)
        onResetWindowFocus()
        updateDetails { it.copy(loading = false) }
        ctrl.configureInitialDanmaku(latestSettings.danmakuEnabled && latestSettings.danmakuAutoEnable) {
            introMarkStore.loadDanmakuForController(
                server, ctrl, item, durationMs, latestSettings, playbackEpoch,
                initialDanmakuOrigTitle, initialDanmakuSeasonName, expectedEpisodeGen = episodeGen,
            )
        }
        return true
    }

    fun updateItemProgressLocally(
        item: LibraryItem,
        positionMs: Long,
        durationMs: Long,
        watched: Boolean,
        updateHome: Boolean,
    ) = applyItemProgressLocally(item, positionMs, durationMs, watched, updateHome)
}
