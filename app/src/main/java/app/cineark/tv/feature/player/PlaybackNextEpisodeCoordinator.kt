package app.cineark.tv.feature.player

import app.cineark.tv.core.player.db.PlaybackPositionDao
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
import app.cineark.tv.feature.state.MainUiState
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
    private val settingsState: () -> AppSettingsStore.Settings,
    private val sourceResolver: PlaybackSourceResolver,
    private val mediaPrefetcher: () -> MediaPrefetcher,
    private val introMarkStore: PlaybackIntroMarkStore,
    private val scope: CoroutineScope,
    private val readState: () -> MainUiState,
    private val updateState: ((MainUiState) -> MainUiState) -> Unit,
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
        updateState { cur ->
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
            updateItemProgressLocally(item, durationMs, durationMs, watched = true, updateHome = server.id == readState().activeServer?.id)
            val (action, nextEp) = resolvePlaybackEndedAction(
                currentItemId = item.id,
                episodes = readState().episodes,
                suppressedItemId = autoNextSuppressedItemId,
            )
            if (action == PlaybackEndedAction.AUTO_PLAY_NEXT && nextEp != null) {
                updateState { cur ->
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
            if (!shouldTriggerNextEpisodePreload(posMs, durMs, bufferedPosMs, s.nextEpisodePreloadTriggerPercent)) {
                return@setOnPreloadCheckTick
            }
            val eps = readState().episodes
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
                if (ctrl.preloadNextEpisode(detailedNext.id, nextSource)) {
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
        currentCoroutineContext().ensureActive()
        val serverResumeMs = (item.playbackPositionTicks ?: 0L) / 10_000L
        val resumeMs = resolveResumePositionMs(
            overrideResumeMs = null,
            serverPlayed = item.userDataPlayed,
            serverResumeMs = serverResumeMs,
            localPosition = localPos,
            serverLastPlayedMs = item.lastPlayedMs,
            durationMs = durationMs,
        )
        if (!ctrl.transitionToPreloadedNextEpisode(
                itemId = item.id,
                serverId = server.id,
                knownDurationMs = durationMs,
                resumeFromMs = resumeMs,
                sourceDvProfile = chosenVersion?.dvProfile ?: item.dvProfile,
            )
        ) {
            return false
        }
        mediaPrefetcher().consumeSource(server.cacheScope(), item.id, chosenVersion?.id)
        val episodeGen = advanceEpisodeGeneration()
        if (item.type == ItemType.EPISODE) {
            syncEpisodeSelectionState(item)
            scope.launch { onEnsureEpisodesLoaded(server, item) }
        }
        val playbackEpoch = currentEpoch()
        onBindProgress(ctrl, server, item, source, chosenVersion, resumeMs, playbackEpoch)
        attachPlaybackEndedListener(ctrl, server, item, durationMs, playbackEpoch)
        ctrl.setAssFontScaleForLabel(s.subtitleSize)
        introMarkStore.loadIntroForController(server, ctrl, item, durationMs, s.introDataSource, expectedEpisodeGen = episodeGen)
        val autoSkip = s.introSkipBehavior == "自动跳过"
        ctrl.applyUserPrefs(s.skipIntro && autoSkip, s.skipOutro && autoSkip, s.danmakuOpacity)
        ctrl.applyDanmakuStyle(s.danmakuOpacity, s.danmakuFontSize, s.danmakuSpeed, s.danmakuArea)
        ctrl.setSubtitlePolicy(s.subtitleEnabled, s.preferredSubtitleVersion)
        val (initialDanmakuOrigTitle, initialDanmakuSeasonName) = resolveDanmakuMeta(
            item = item,
            currentItem = readState().currentItem,
            seasons = readState().seasons,
        )
        attachNextEpisodePreloadTrigger(ctrl, server, item, playbackEpoch)
        onResetWindowFocus()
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
        updateState { it.copy(loading = false) }
        ctrl.configureInitialDanmaku(s.danmakuEnabled && s.danmakuAutoEnable) {
            introMarkStore.loadDanmakuForController(
                server, ctrl, item, durationMs, s, playbackEpoch,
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
    ) {
        if (item.type == ItemType.OTHER) return
        val nextTicks = if (watched || positionMs <= 0L) null else positionMs * 10_000L
        val mark: (LibraryItem) -> LibraryItem = { target ->
            if (target.id == item.id) {
                target.copy(
                    userDataPlayed = watched || target.userDataPlayed,
                    playbackPositionTicks = nextTicks,
                    runTicks = target.runTicks ?: durationMs.takeIf { it > 0L }?.let { it * 10_000L },
                )
            } else target
        }
        updateState { cur ->
            val nextEpisodes = cur.episodes.map(mark)
            val nextResume = if (watched) cur.resumeItems.filterNot { it.id == item.id } else cur.resumeItems.map(mark)
            val matchesCurrentSeries = item.type == ItemType.EPISODE && (
                cur.currentItem?.id == item.seriesId ||
                    cur.currentItem?.seriesId == item.seriesId ||
                    cur.currentItem?.id == item.id ||
                    cur.episodes.any { it.id == item.id }
                )
            val nextLastPlayedId = if (matchesCurrentSeries) item.id else cur.lastPlayedEpisodeId
            val activeEp = if (matchesCurrentSeries) {
                resolveCurrentWatchingEpisode(nextEpisodes, cur.currentItem?.let(mark), nextLastPlayedId)
            } else null
            val nextCurrentItem = if (matchesCurrentSeries && cur.currentItem?.type == ItemType.EPISODE && activeEp != null) {
                syncCurrentEpisodeMetadata(cur.currentItem, activeEp)
            } else cur.currentItem?.let(mark)
            val nextPreview = if (matchesCurrentSeries && cur.currentItem?.type == ItemType.SERIES && activeEp != null) {
                val prev = cur.detailsPreviewEpisode
                if (prev != null && prev.id == activeEp.id && activeEp.mediaVersions.isEmpty()) {
                    activeEp.copy(mediaVersions = prev.mediaVersions)
                } else activeEp
            } else cur.detailsPreviewEpisode?.let(mark)
            cur.copy(
                currentItem = nextCurrentItem,
                items = if (updateHome) cur.items.map(mark) else cur.items,
                librarySections = if (updateHome) cur.librarySections.map { sec -> sec.copy(items = sec.items.map(mark)) } else cur.librarySections,
                libraryViewItems = if (updateHome) cur.libraryViewItems?.map(mark) else cur.libraryViewItems,
                favorites = if (updateHome) cur.favorites.map(mark) else cur.favorites,
                episodes = nextEpisodes,
                lastPlayedEpisodeId = nextLastPlayedId,
                detailsPreviewEpisode = nextPreview,
                resumeItems = if (updateHome) nextResume else cur.resumeItems,
            )
        }
    }
}
