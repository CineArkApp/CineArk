package app.cineark.tv.feature.player

import android.app.Application
import app.cineark.tv.core.player.db.IntroManualMarkDao
import app.cineark.tv.core.player.db.PlaybackPositionDao
import app.cineark.tv.core.player.db.SeriesPlaybackPrefDao
import app.cineark.tv.core.player.db.SeriesPlaybackPreference
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.settings.AudioOutputMode
import app.cineark.tv.core.settings.DolbyVisionCompatMode
import app.cineark.tv.feature.danmaku.DanmakuRepository
import app.cineark.tv.feature.intro.IntroRepository
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaAudioTrack
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.MediaVersion
import app.cineark.tv.feature.server.PlaySource
import app.cineark.tv.feature.server.ServerRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import java.util.UUID
import app.cineark.tv.feature.state.AccountUiState
import app.cineark.tv.feature.state.DetailsUiState
import app.cineark.tv.feature.state.PlayerSession
import app.cineark.tv.feature.server.cacheScope
import app.cineark.tv.feature.server.reconcileSeriesAfterEpisodeCompleted
import app.cineark.tv.feature.server.resolveDanmakuMeta
import app.cineark.tv.feature.server.resolveResumePositionMs
import app.cineark.tv.core.data.net.isAuthExpiredHttpError
import app.cineark.tv.feature.server.VideoVersionRule
import app.cineark.tv.feature.server.mergeLibraryItemPreservingExisting
import app.cineark.tv.feature.server.selectDefaultVideoVersion

/** 解析当前播放版本对应的杜比视界 Profile，多版本条目严禁把 Version 0 的字段泄漏给其他版本。 */
internal fun resolveEffectiveSourceDvProfile(
    item: LibraryItem,
    chosenVersion: MediaVersion?,
): String? = when {
    chosenVersion == null -> item.dvProfile
    item.mediaVersions.size > 1 -> chosenVersion.dvProfile
    chosenVersion.dvProfile != null -> chosenVersion.dvProfile
    else -> item.dvProfile
}

internal fun canUsePreloadedNextEpisode(
    version: MediaVersion?,
    preferredAudio: MediaAudioTrack?,
    preloaded: PreloadedNextEpisodeContext?,
    targetServerCacheScope: String,
    targetItemId: String,
    targetAudioOutputMode: AudioOutputMode,
    targetDvCompatMode: DolbyVisionCompatMode,
    activePipelineConfig: PlayerPipelineConfig?,
    currentForcePcmAudioForSpeed: Boolean,
    hasPreloadedSlot: Boolean,
    currentPlaybackSpeed: Float = 1f,
    nextSourceDvProfile: String? = activePipelineConfig?.sourceDvProfile,
): Boolean {
    if (version != null || preferredAudio != null) return false
    if (preloaded == null || !hasPreloadedSlot) return false
    if (preloaded.server.cacheScope() != targetServerCacheScope) return false
    if (preloaded.item.id != targetItemId) return false
    val pipelineConfig = activePipelineConfig ?: return false
    return pipelineConfig.isCompatibleForPreloadedNextEpisode(
        targetAudioOutputMode = targetAudioOutputMode,
        targetDvCompatMode = targetDvCompatMode,
        currentForcePcmAudioForSpeed = currentForcePcmAudioForSpeed,
        currentPlaybackSpeed = currentPlaybackSpeed,
        nextSourceDvProfile = nextSourceDvProfile,
    )
}

/**
 * 播放会话门面协调器：编排控制器生命周期、会话切换、重试与窗口焦点，
 * 源解析/容灾、手动片头标记/弹幕异步加载及下集无缝预载分别委托给专用协作者。
 */
internal class PlaybackSessionCoordinator(
    private val appContext: Application,
    private val httpClient: () -> OkHttpClient,
    private val danmakuRepository: () -> DanmakuRepository,
    private val introRepository: () -> IntroRepository,
    private val serverRepository: () -> ServerRepository,
    private val playbackPositionDao: () -> PlaybackPositionDao,
    private val introManualMarkDao: () -> IntroManualMarkDao,
    private val settingsState: () -> AppSettingsStore.Settings,
    private val disableExoFrameRateSwitching: () -> Boolean = { false },
    private val onEnableFfmpegAudioDecode: () -> Unit,
    private val scope: CoroutineScope,
    private val readAccount: () -> AccountUiState,
    private val readDetails: () -> DetailsUiState,
    private val updateDetails: ((DetailsUiState) -> DetailsUiState) -> Unit,
    private val applyRouteFailover: (updatedServer: MediaServer, updatedServers: List<MediaServer>?) -> Unit,
    private val applyItemProgressLocally: (item: LibraryItem, positionMs: Long, durationMs: Long, watched: Boolean, updateHome: Boolean) -> Unit,
    private val currentEpoch: () -> Long,
    private val detailServer: () -> MediaServer?,
    private val onEnsureEpisodesLoaded: suspend (MediaServer, LibraryItem) -> Unit,
    private val onRefreshResumeFromServer: suspend (MediaServer) -> Unit,
    private val onRefreshSeriesEpisodesAfterPlayback: suspend (MediaServer, LibraryItem) -> Unit,
    private val onBeforePlaybackStart: () -> Unit = {},
    private val trimImageMemoryCache: () -> Unit = { clearCoilMemoryCache(appContext) },
    private val shouldTrimImageMemoryCache: () -> Boolean = ::isJvmHeapPressuredForImageTrim,
    private val startupBackgroundDeferMs: Long = STARTUP_BACKGROUND_DEFER_MS,
    private val seriesPlaybackPrefDao: () -> SeriesPlaybackPrefDao? = { null },
    private val elapsedRealtimeMsProvider: () -> Long = android.os.SystemClock::elapsedRealtime,
) {
    private val _currentSession = MutableStateFlow<PlayerSession?>(null)
    val currentSession: StateFlow<PlayerSession?> = _currentSession.asStateFlow()

    private val _controller = MutableStateFlow<PlayerController?>(null)
    val controller: StateFlow<PlayerController?> = _controller.asStateFlow()

    private val _playbackCompleted = MutableStateFlow(0)
    val playbackCompleted: StateFlow<Int> = _playbackCompleted.asStateFlow()

    fun consumePlaybackCompleted(tick: Int) {
        if (_playbackCompleted.value == tick) _playbackCompleted.value = 0
    }

    private val windowFocusTracker = WindowFocusPlaybackTracker()
    private val seriesPreferenceMutex = Mutex()
    private val mediaPrefetcher by lazy { MediaPrefetcher(httpClient()) }
    private var playbackJob: Job? = null
    private var prefetchJob: Job? = null
    private var deferredStartupJob: Job? = null
    private var deferredDanmakuJob: Job? = null
    private var pendingVersionSwitchResumeMs: Long? = null
    private var lastActivityStoppedElapsedMs: Long = Long.MIN_VALUE
    @Volatile
    private var episodeSessionGen: Long = 0L

    private val sourceResolver = PlaybackSourceResolver(
        serverRepository = serverRepository,
        mediaPrefetcher = { mediaPrefetcher },
        settingsState = settingsState,
        readDetails = readDetails,
        updateDetails = updateDetails,
        applyRouteFailover = applyRouteFailover,
        currentSession = { _currentSession.value },
        updateSession = { _currentSession.value = it },
        hasActivePlayback = ::hasActivePlayback,
    )

    private val introMarkStore = PlaybackIntroMarkStore(
        serverRepository = serverRepository,
        introManualMarkDao = introManualMarkDao,
        settingsState = settingsState,
        scope = scope,
        readDetails = readDetails,
        currentEpoch = currentEpoch,
        currentEpisodeGen = { episodeSessionGen },
        activeController = { _controller.value },
        activeSession = { _currentSession.value },
        updateSession = { _currentSession.value = it },
        resolveTargetServer = { detailServer() ?: readAccount().activeServer },
    )

    private val nextEpisodeCoordinator = PlaybackNextEpisodeCoordinator(
        serverRepository = serverRepository,
        playbackPositionDao = playbackPositionDao,
        seriesPlaybackPrefDao = seriesPlaybackPrefDao,
        settingsState = settingsState,
        sourceResolver = sourceResolver,
        mediaPrefetcher = { mediaPrefetcher },
        introMarkStore = introMarkStore,
        scope = scope,
        readAccount = readAccount,
        readDetails = readDetails,
        updateDetails = updateDetails,
        applyItemProgressLocally = applyItemProgressLocally,
        currentEpoch = currentEpoch,
        activeController = { _controller.value },
        advanceEpisodeGeneration = ::advanceEpisodeGeneration,
        onEnsureEpisodesLoaded = onEnsureEpisodesLoaded,
        onPlayNext = { nextEp -> play(nextEp) },
        onPlaybackCompleted = { _playbackCompleted.value += 1 },
        onBindProgress = ::bindProgress,
        onResetWindowFocus = { windowFocusTracker.reset() },
        onSetSession = { _currentSession.value = it },
    )

    private fun cancelEpisodeBackgroundJobs() {
        deferredStartupJob?.cancel()
        deferredStartupJob = null
        deferredDanmakuJob?.cancel()
        deferredDanmakuJob = null
        introMarkStore.cancelJobs()
    }

    private fun advanceEpisodeGeneration(): Long {
        episodeSessionGen += 1L
        cancelEpisodeBackgroundJobs()
        return episodeSessionGen
    }

    fun hasActivePlayback(): Boolean =
        _currentSession.value != null || _controller.value != null || playbackJob?.isActive == true

    fun cancelPrefetch() {
        prefetchJob?.cancel()
        prefetchJob = null
    }

    private fun prepareForPlaybackStart(allowImageCacheTrim: Boolean) {
        cancelPrefetch()
        advanceEpisodeGeneration()
        onBeforePlaybackStart()
        if (allowImageCacheTrim && shouldTrimImageMemoryCache()) {
            scope.launch(Dispatchers.Default) { trimImageMemoryCache() }
        }
    }

    fun clearPrefetchCache() = mediaPrefetcher.clear()

    fun onAccountSwitched() {
        cancelPrefetch()
        advanceEpisodeGeneration()
        nextEpisodeCoordinator.clearPreloadState()
        mediaPrefetcher.clear()
    }

    fun schedulePrefetch(server: MediaServer, item: LibraryItem) {
        if (hasActivePlayback()) return
        prefetchJob?.cancel()
        prefetchJob = scope.launch {
            if (hasActivePlayback()) return@launch
            sourceResolver.prefetchForItem(server, item)
        }
    }

    private fun releaseActiveControllerBeforeSwitch() {
        val stale = _controller.value ?: return
        _controller.value = null
        runCatching { stale.release() }
    }

    fun playOnServer(
        server: MediaServer,
        item: LibraryItem,
        version: MediaVersion? = null,
        preferredAudio: MediaAudioTrack? = null,
        startFromBeginning: Boolean = false,
    ) {
        pendingVersionSwitchResumeMs = null
        nextEpisodeCoordinator.autoNextSuppressedItemId = null
        val enteringPlayer = _currentSession.value == null && _controller.value == null
        prepareForPlaybackStart(allowImageCacheTrim = enteringPlayer)
        val preloaded = nextEpisodeCoordinator.preloadedNextContext
        val liveCtrl = _controller.value
        val s = settingsState()
        val explicitResumeMs = if (startFromBeginning) 0L else null
        if (!startFromBeginning &&
            liveCtrl != null &&
            canUsePreloadedNextEpisode(
                version = version,
                preferredAudio = preferredAudio,
                preloaded = preloaded,
                targetServerCacheScope = server.cacheScope(),
                targetItemId = item.id,
                targetAudioOutputMode = s.audioOutputModeEnum,
                targetDvCompatMode = s.dvCompatModeEnum,
                activePipelineConfig = liveCtrl.activePipelineConfig,
                currentForcePcmAudioForSpeed = liveCtrl.isSpeedForcedPcm,
                hasPreloadedSlot = liveCtrl.hasPreloadedNextEpisode(item.id),
                currentPlaybackSpeed = liveCtrl.playbackSpeed,
                nextSourceDvProfile = preloaded?.let { resolveEffectiveSourceDvProfile(it.item, it.version) },
            )
        ) {
            playbackJob?.cancel()
            val consumed = nextEpisodeCoordinator.consumePreloadedContext() ?: preloaded ?: run {
                nextEpisodeCoordinator.clearPreloadState(cancelPlayerSlot = true)
                releaseActiveControllerBeforeSwitch()
                _currentSession.value = PlayerSession(item = item, activeVersionId = null, server = server)
                playbackJob = scope.launch { startPlayback(server, item, version = null, preferredAudio = null) }
                return
            }
            playbackJob = scope.launch {
                val switched = nextEpisodeCoordinator.transitionToPreloadedNextEpisode(liveCtrl, consumed)
                if (!switched) {
                    releaseActiveControllerBeforeSwitch()
                    _currentSession.value = PlayerSession(item = item, activeVersionId = null, server = server)
                    startPlayback(server, item, version = null, preferredAudio = null)
                }
            }
            return
        }
        playbackJob?.cancel()
        nextEpisodeCoordinator.clearPreloadState(cancelPlayerSlot = true)
        releaseActiveControllerBeforeSwitch()
        _currentSession.value = PlayerSession(item = item, activeVersionId = version?.id, server = server)
        playbackJob = scope.launch {
            startPlayback(
                server = server,
                rawItem = item,
                version = version,
                overrideResumeMs = explicitResumeMs,
                preferredAudio = preferredAudio,
            )
        }
    }

    fun play(
        item: LibraryItem,
        version: MediaVersion? = null,
        preferredAudio: MediaAudioTrack? = null,
        startFromBeginning: Boolean = false,
    ) {
        val server = detailServer() ?: return
        playOnServer(server, item, version, preferredAudio, startFromBeginning = startFromBeginning)
    }

    fun switchPlaybackVersion(version: MediaVersion) {
        val item = _currentSession.value?.item ?: return
        val server = _currentSession.value?.server ?: detailServer() ?: return
        val curPos = _controller.value?.captureRestoreSnapshot()?.positionMs
            ?: pendingVersionSwitchResumeMs
            ?: 0L
        pendingVersionSwitchResumeMs = curPos
        nextEpisodeCoordinator.autoNextSuppressedItemId = null
        playbackJob?.cancel()
        prepareForPlaybackStart(allowImageCacheTrim = false)
        nextEpisodeCoordinator.clearPreloadState()
        // 切源前先置空并释放旧控制器，促使 SurfaceView 销毁并释放硬件视频层与旧 V4L2/DV 上下文。
        releaseActiveControllerBeforeSwitch()
        _currentSession.value = PlayerSession(item = item, activeVersionId = version.id, server = server)
        playbackJob = scope.launch { startPlayback(server, item, version, overrideResumeMs = curPos) }
    }

    fun retryPlayback(preferFfmpeg: Boolean = false) {
        if (preferFfmpeg) onEnableFfmpegAudioDecode()
        nextEpisodeCoordinator.clearPreloadState()
        val session = _currentSession.value
        val ctrl = _controller.value
        if (ctrl != null && session != null && session.setupError == null) {
            val action = decideRecoveryAction(ctrl.lastFailureInfo, ctrl.sameSourceRetryCount, preferFfmpeg)
            if (action == PlaybackRecoveryAction.RETRY_SAME_SOURCE) {
                ctrl.retryLast(forceFfmpeg = preferFfmpeg)
                return
            }
            val targetServer = session.server ?: detailServer() ?: run {
                ctrl.retryLast(forceFfmpeg = preferFfmpeg)
                return
            }
            if (action == PlaybackRecoveryAction.REQUIRE_REAUTH) {
                advanceEpisodeGeneration()
                playbackJob?.cancel()
                playbackJob = scope.launch {
                    val refreshed = runCatching { serverRepository().account(targetServer.id) }.getOrNull()
                    if (refreshed == null || refreshed.accessToken == targetServer.accessToken) {
                        failPlaybackSetup("账号登录凭据已失效 (HTTP 401)，请返回重新登录该账号")
                        return@launch
                    }
                    val snapshot = ctrl.captureRestoreSnapshot()
                    session.playSource?.streamUrl?.let { mediaPrefetcher.consumePrefetchedHead(it, targetServer.cacheScope()) }
                    mediaPrefetcher.consumeSource(targetServer.cacheScope(), session.item.id, session.activeVersionId)
                    if (_controller.value === ctrl) _controller.value = null
                    runCatching { ctrl.release() }
                    val ver = session.activeVersionId?.let { id -> session.item.mediaVersions.firstOrNull { it.id == id } }
                    startPlayback(refreshed, session.item, ver, snapshot.positionMs, restoreSnapshot = snapshot, bypassPrefetchCache = true, allowRouteFailover = true, preferRouteFailover = false)
                }
                return
            }
            val failure = ctrl.lastFailureInfo
            val snapshot = ctrl.captureRestoreSnapshot()
            session.playSource?.streamUrl?.let { mediaPrefetcher.consumePrefetchedHead(it, targetServer.cacheScope()) }
            mediaPrefetcher.consumeSource(targetServer.cacheScope(), session.item.id, session.activeVersionId)
            advanceEpisodeGeneration()
            _controller.value = null
            runCatching { ctrl.release() }
            val ver = session.activeVersionId?.let { id -> session.item.mediaVersions.firstOrNull { it.id == id } }
            _currentSession.value = session.copy(setupError = null)
            playbackJob?.cancel()
            playbackJob = scope.launch {
                startPlayback(
                    server = targetServer,
                    rawItem = session.item,
                    version = ver,
                    overrideResumeMs = snapshot.positionMs,
                    restoreSnapshot = snapshot,
                    bypassPrefetchCache = true,
                    allowRouteFailover = true,
                    preferRouteFailover = failure?.kind == PlaybackErrorKind.NETWORK_TRANSIENT ||
                        failure?.kind == PlaybackErrorKind.HTTP_SOURCE_EXPIRED,
                )
            }
            return
        }
        if (session == null) return
        advanceEpisodeGeneration()
        if (ctrl != null) {
            _controller.value = null
            runCatching { ctrl.release() }
        }
        val ver = session.activeVersionId?.let { id -> session.item.mediaVersions.firstOrNull { it.id == id } }
        val targetServer = session.server ?: detailServer()
        if (targetServer != null) {
            _currentSession.value = session.copy(setupError = null)
            playbackJob?.cancel()
            playbackJob = scope.launch {
                startPlayback(targetServer, session.item, ver, bypassPrefetchCache = true, allowRouteFailover = true, preferRouteFailover = true)
            }
        } else {
            play(session.item, ver)
        }
    }

    private fun failPlaybackSetup(msg: String) {
        pendingVersionSwitchResumeMs = null
        cancelEpisodeBackgroundJobs()
        nextEpisodeCoordinator.clearPreloadState(cancelPlayerSlot = false)
        releaseActiveControllerBeforeSwitch()
        _currentSession.value = _currentSession.value?.copy(setupError = msg)
        updateDetails { it.copy(loading = false, error = msg) }
    }

    fun setAutoNextSuppressed(itemId: String?) = nextEpisodeCoordinator.setAutoNextSuppressed(itemId)

    fun playWhenResolved(resolve: suspend () -> Pair<MediaServer, LibraryItem>?, onReady: () -> Unit) {
        pendingVersionSwitchResumeMs = null
        playbackJob?.cancel()
        playbackJob = scope.launch {
            val (server, item) = resolve() ?: return@launch
            ensureActive()
            nextEpisodeCoordinator.autoNextSuppressedItemId = null
            val enteringPlayer = _currentSession.value == null && _controller.value == null
            prepareForPlaybackStart(allowImageCacheTrim = enteringPlayer)
            releaseActiveControllerBeforeSwitch()
            startPlayback(server, item, onReady = onReady)
        }
    }

    fun playExternal(url: String) {
        pendingVersionSwitchResumeMs = null
        playbackJob?.cancel()
        val enteringPlayer = _currentSession.value == null && _controller.value == null
        prepareForPlaybackStart(allowImageCacheTrim = enteringPlayer)
        nextEpisodeCoordinator.clearPreloadState(cancelPlayerSlot = false)
        releaseActiveControllerBeforeSwitch()
        val source = PlaySource("ext", url, "mp4", directPlay = true)
        val ctrl = PlayerController(appContext, danmakuRepository(), introRepository(), playbackPositionDao(), httpClient())
        var published = false
        try {
            ctrl.setOnPlaybackEnded { _playbackCompleted.value += 1 }
            val s = settingsState()
            val bufferConfig = resolvePlaybackBufferConfig(
                settings = s,
                streamBitrateBps = null,
                largeMemoryClassMb = queryLargeMemoryClassMb(appContext),
                totalRamMb = queryTotalRamMb(appContext),
                isHls = source.streamUrl.contains(".m3u8", ignoreCase = true),
            )
            ctrl.prepare(
                source = source,
                audioOutputMode = s.audioOutputModeEnum,
                dvCompatMode = s.dvCompatModeEnum,
                bufferConfig = bufferConfig,
                disableExoFrameRateSwitching = disableExoFrameRateSwitching(),
            )
            val title = readDetails().externalVideos.firstOrNull { it.url == url }?.title ?: "预告片"
            publishPlayback(ctrl, LibraryItem("ext", title, ItemType.OTHER))
            published = true
        } finally {
            if (!published) runCatching { ctrl.release() }
        }
    }

    fun onWindowFocus(hasFocus: Boolean) {
        val ctrl = _controller.value ?: return
        val p = ctrl.player ?: return
        if (hasFocus) {
            if (windowFocusTracker.onFocusGained()) p.play()
        } else {
            if (windowFocusTracker.onFocusLost(p.playWhenReady)) p.pause()
            ctrl.flushPausedProgress()
        }
    }

    fun resumeIfPausedByWindowFocus() {
        val p = _controller.value?.player ?: return
        if (windowFocusTracker.onFocusGained()) {
            p.play()
        }
    }

    fun onActivityStart() {
        val stoppedAt = lastActivityStoppedElapsedMs
        lastActivityStoppedElapsedMs = Long.MIN_VALUE
        if (stoppedAt == Long.MIN_VALUE) return
        val ctrl = _controller.value ?: return
        val bgMs = (elapsedRealtimeMsProvider() - stoppedAt).coerceAtLeast(0L)
        ctrl.onForegroundAfterBackground(bgMs)
    }

    fun onActivityStop() {
        val ctrl = _controller.value ?: return
        if (lastActivityStoppedElapsedMs == Long.MIN_VALUE) {
            lastActivityStoppedElapsedMs = elapsedRealtimeMsProvider()
        }
        val p = ctrl.player
        if (p != null && p.playWhenReady) {
            windowFocusTracker.onFocusLost(true)
            p.pause()
        }
        ctrl.flushPausedProgress()
    }

    fun flushPlaybackProgress() {
        _controller.value?.flushPausedProgress()
    }

    fun stopPlayback() {
        lastActivityStoppedElapsedMs = Long.MIN_VALUE
        pendingVersionSwitchResumeMs = null
        if (playbackJob?.isActive == true) updateDetails { it.copy(loading = false) }
        playbackJob?.cancel()
        cancelPrefetch()
        advanceEpisodeGeneration()
        nextEpisodeCoordinator.clearPreloadState(cancelPlayerSlot = false)
        windowFocusTracker.reset()
        nextEpisodeCoordinator.autoNextSuppressedItemId = null
        releaseActiveControllerBeforeSwitch()
        _currentSession.value = null
    }

    fun saveManualIntroMark(
        item: LibraryItem,
        introStartMs: Long? = null,
        introEndMs: Long? = null,
        outroStartMs: Long? = null,
        durationMs: Long,
    ) = introMarkStore.saveManualIntroMark(item, introStartMs, introEndMs, outroStartMs, durationMs)

    fun clearManualIntroMark(item: LibraryItem, durationMs: Long) = introMarkStore.clearManualIntroMark(item, durationMs)

    internal suspend fun attemptPlaybackRouteFailover(
        server: MediaServer,
        repo: ServerRepository = serverRepository(),
    ): MediaServer? = sourceResolver.attemptPlaybackRouteFailover(server, repo)

    internal suspend fun resolveRouteForPlaybackRetry(
        server: MediaServer,
        source: PlaySource?,
        allowRouteFailover: Boolean,
        preferRouteFailover: Boolean,
        repo: ServerRepository = serverRepository(),
    ): MediaServer? = sourceResolver.resolveRouteForPlaybackRetry(server, source, allowRouteFailover, preferRouteFailover, repo)

    private suspend fun awaitInitialPlaybackWindow(
        ctrl: PlayerController,
        playbackEpoch: Long,
        expectedEpisodeGen: Long = episodeSessionGen,
        maxWaitMs: Long = startupBackgroundDeferMs,
    ): Boolean {
        if (maxWaitMs <= 0L) {
            return playbackEpoch == currentEpoch() && expectedEpisodeGen == episodeSessionGen && _controller.value === ctrl
        }
        val deadline = System.currentTimeMillis() + maxWaitMs
        while (System.currentTimeMillis() < deadline) {
            currentCoroutineContext().ensureActive()
            if (playbackEpoch != currentEpoch() || expectedEpisodeGen != episodeSessionGen || _controller.value !== ctrl) return false
            if (ctrl.isPlaying || (!ctrl.isBuffering && ctrl.playerError == null)) return true
            delay(100L)
        }
        currentCoroutineContext().ensureActive()
        return playbackEpoch == currentEpoch() && expectedEpisodeGen == episodeSessionGen && _controller.value === ctrl
    }

    private suspend fun startPlayback(
        server: MediaServer,
        rawItem: LibraryItem,
        version: MediaVersion? = null,
        overrideResumeMs: Long? = null,
        preferredAudio: MediaAudioTrack? = null,
        restoreSnapshot: PlaybackRestoreSnapshot? = null,
        bypassPrefetchCache: Boolean = false,
        allowRouteFailover: Boolean = false,
        preferRouteFailover: Boolean = false,
        onReady: (() -> Unit)? = null,
    ) {
        var pendingCtrl: PlayerController? = null
        try {
            val repo = serverRepository()
            updateDetails { it.copy(loading = true, error = null) }
            if (allowRouteFailover && preferRouteFailover && server.routes.isNotEmpty()) {
                val earlyBackup = resolveRouteForPlaybackRetry(server, null, true, true, repo)
                if (earlyBackup != null) {
                    startPlayback(earlyBackup, rawItem, version, overrideResumeMs, preferredAudio, restoreSnapshot, true, false, false, onReady)
                    return
                }
            }
            val item = sourceResolver.resolvePlayableItem(server, rawItem, repo, ::failPlaybackSetup) ?: return
            if (item.mediaVersions.isNotEmpty()) {
                updateDetails { cur ->
                    val detailItem = cur.currentItem
                    if (detailItem != null && detailItem.id == item.id && detailItem.mediaVersions.isEmpty()) {
                        cur.copy(currentItem = mergeLibraryItemPreservingExisting(detailItem, item))
                    } else {
                        cur
                    }
                }
            }
            nextEpisodeCoordinator.syncEpisodeSelectionState(item)
            val s = settingsState()
            val validVersion = version?.takeIf { v ->
                item.mediaVersions.isEmpty() || item.mediaVersions.any { it.id == v.id }
            }
            val chosenVersion = validVersion ?: selectDefaultVideoVersion(item.mediaVersions, VideoVersionRule.fromSettings(s))
            val source = try {
                sourceResolver.resolvePlaySourceCached(server, item, chosenVersion, consume = true, bypassCache = bypassPrefetchCache)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                if (allowRouteFailover && !isAuthExpiredHttpError(t) && server.routes.isNotEmpty()) {
                    val backupServer = attemptPlaybackRouteFailover(server, repo)
                    if (backupServer != null) {
                        startPlayback(backupServer, item, chosenVersion, overrideResumeMs, preferredAudio, restoreSnapshot, true, false, false, onReady)
                        return
                    }
                }
                throw t
            }
            if (allowRouteFailover && server.routes.isNotEmpty() && source.playSessionId.isNullOrBlank()) {
                val backupServer = resolveRouteForPlaybackRetry(server, source, true, false, repo)
                if (backupServer != null) {
                    startPlayback(backupServer, item, chosenVersion, overrideResumeMs, preferredAudio, restoreSnapshot, true, false, false, onReady)
                    return
                }
            }
            val prefetchedHead = if (!bypassPrefetchCache) {
                mediaPrefetcher.consumePrefetchedHead(source.streamUrl, server.cacheScope())
            } else {
                mediaPrefetcher.consumePrefetchedHead(source.streamUrl, server.cacheScope())
                null
            }
            val durationMs = (item.runTicks ?: 0L) / 10_000L
            val localPos = runCatching { playbackPositionDao().get(server.id, item.id) }.getOrNull()
            val savedSeriesPref = runCatching {
                seriesPlaybackPrefDao()?.get(server.id, resolveSeriesPreferenceKey(item))
            }.getOrNull()
            currentCoroutineContext().ensureActive()
            val ctrl = PlayerController(appContext, danmakuRepository(), introRepository(), baseHttpClient = httpClient())
            pendingCtrl = ctrl
            ctrl.setResumeIdentity(item.id, server.id, durationMs)
            val rememberedAspect = savedSeriesPref?.aspectMode?.let { name ->
                PlayerAspectMode.entries.firstOrNull { it.name == name }
            }
            if (rememberedAspect != null) {
                ctrl.setAspectMode(rememberedAspect, persistPreference = false)
            }
            val resumeMs = resolveResumePositionMs(
                overrideResumeMs = overrideResumeMs,
                serverPlayed = item.userDataPlayed,
                serverResumeMs = (item.playbackPositionTicks ?: 0L) / 10_000L,
                localPosition = localPos,
                serverLastPlayedMs = item.lastPlayedMs,
                durationMs = durationMs,
            )
            val playbackEpoch = currentEpoch()
            nextEpisodeCoordinator.attachPlaybackEndedListener(ctrl, server, item, durationMs, playbackEpoch)
            val isHls = source.container.equals("ts", true) || source.container.equals("m3u8", true) || source.streamUrl.contains(".m3u8", true)
            val bufferConfig = resolvePlaybackBufferConfig(s, chosenVersion?.bitrate, queryLargeMemoryClassMb(appContext), queryTotalRamMb(appContext), isHls)
            val sourceDvProfile = resolveEffectiveSourceDvProfile(item, chosenVersion)
            val initialSpeed = restoreSnapshot?.playbackSpeed
                ?: savedSeriesPref?.playbackSpeed?.takeIf { it in 0.25f..4f }
                ?: 1f
            ctrl.prepare(
                source = source,
                resumeFromMs = resumeMs,
                audioOutputMode = s.audioOutputModeEnum,
                dvCompatMode = s.dvCompatModeEnum,
                sourceDvProfile = sourceDvProfile,
                bufferConfig = bufferConfig,
                disableExoFrameRateSwitching = disableExoFrameRateSwitching(),
                initialPlaybackSpeed = initialSpeed,
                prefetchedHead = prefetchedHead,
            )
            val (initialDanmakuOrigTitle, initialDanmakuSeasonName) = resolveDanmakuMeta(item, readDetails().currentItem, readDetails().seasons)
            val (origLangHint, origTitleHint) = resolveAudioOriginalHints(
                item = item,
                detailItem = readDetails().currentItem,
                metadata = readDetails().metadata,
                danmakuOriginalTitle = initialDanmakuOrigTitle,
            )
            val audioPolicy = AudioTrackPreferencePolicy.fromSettings(
                settings = s,
                originalLanguageHint = origLangHint,
                originalTitleHint = origTitleHint,
            )
            if (restoreSnapshot != null) {
                ctrl.setPendingTrackRestore(restoreSnapshot)
            } else {
                if (preferredAudio != null) {
                    val explicitAudio = PreferredAudioSpec(
                        preferredAudio.audioOrderIndex,
                        preferredAudio.language,
                        preferredAudio.channels,
                        preferredAudio.codec,
                    )
                    ctrl.setPreferredAudio(explicitAudio)
                    persistSeriesPreference(server.id, item) { prev ->
                        prev.copy(
                            audioLanguage = explicitAudio.language,
                            audioCodec = explicitAudio.codec,
                            audioChannels = explicitAudio.channels,
                            audioOrderIndex = explicitAudio.audioOrderIndex,
                        )
                    }
                } else {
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
                }
                val savedSubtitleSpec = savedSeriesPref?.toPreferredSubtitleSpec()
                if (savedSubtitleSpec != null) {
                    ctrl.setPreferredSubtitle(
                        spec = savedSubtitleSpec,
                        fallbackEnabled = s.subtitleEnabled,
                        fallbackPreferredVersion = s.preferredSubtitleVersion,
                    )
                } else {
                    ctrl.setSubtitlePolicy(s.subtitleEnabled, s.preferredSubtitleVersion)
                }
            }
            bindSeriesPreferenceCallbacks(ctrl, server, item)
            ctrl.setAssFontScaleForLabel(s.subtitleSize)
            val autoSkip = s.introSkipBehavior == "自动跳过"
            ctrl.applyUserPrefs(s.skipIntro && autoSkip, s.skipOutro && autoSkip, s.danmakuOpacity)
            ctrl.applyDanmakuStyle(
                opacity = s.danmakuOpacity,
                fontSizeLabel = s.danmakuFontSize,
                speedLabel = s.danmakuSpeed,
                areaLabel = s.danmakuArea,
                blockTop = s.danmakuBlockTop,
                blockBottom = s.danmakuBlockBottom,
                blockColor = s.danmakuBlockColor,
                densityLabel = s.danmakuDensity,
            )
            nextEpisodeCoordinator.attachNextEpisodePreloadTrigger(ctrl, server, item, playbackEpoch)
            publishPlayback(ctrl, item, chosenVersion?.id, source, server, initialDanmakuOrigTitle, initialDanmakuSeasonName)
            pendingCtrl = null
            val episodeGen = advanceEpisodeGeneration()
            bindProgress(ctrl, server, item, source, chosenVersion, resumeMs, playbackEpoch)
            val runDanmakuLoad: () -> Unit = {
                introMarkStore.loadDanmakuForController(server, ctrl, item, durationMs, s, playbackEpoch, initialDanmakuOrigTitle, initialDanmakuSeasonName, episodeGen)
            }
            deferredDanmakuJob?.cancel()
            deferredDanmakuJob = armInitialDanmakuLoad(ctrl, s.danmakuEnabled && s.danmakuAutoEnable, scope, { awaitInitialPlaybackWindow(ctrl, playbackEpoch, episodeGen) }, runDanmakuLoad)
            deferredStartupJob?.cancel()
            deferredStartupJob = scope.launch {
                if (!awaitInitialPlaybackWindow(ctrl, playbackEpoch, episodeGen)) return@launch
                if (item.type == ItemType.EPISODE) launch { onEnsureEpisodesLoaded(server, item) }
                introMarkStore.loadIntroForController(server, ctrl, item, durationMs, s.introDataSource, episodeGen)
            }
            onReady?.invoke()
            if (s.mediaPrefetch) {
                val eps = readDetails().episodes
                val nextIdx = eps.indexOfFirst { it.id == item.id } + 1
                if (nextIdx in 1 until eps.size) {
                    val nextEp = eps[nextIdx]
                    prefetchJob?.cancel()
                    prefetchJob = scope.launch {
                        delay(4_000)
                        sourceResolver.prefetchForItem(server, nextEp, warmStream = false)
                    }
                }
            }
        } catch (ce: CancellationException) {
            pendingCtrl?.let { runCatching { it.release() } }
            throw ce
        } catch (t: Throwable) {
            pendingCtrl?.let { runCatching { it.release() } }
            currentCoroutineContext().ensureActive()
            val msg = "${t.javaClass.simpleName}: ${t.localizedMessage ?: t.message ?: "加载播放源失败"}"
            PlayerDiagnosticLogger.e(PlayerDiagnosticLogger.TAG_PLAYER, "startPlayback failed", t)
            failPlaybackSetup(msg)
        }
    }

    private fun bindProgress(
        ctrl: PlayerController, server: MediaServer, item: LibraryItem, source: PlaySource,
        version: MediaVersion?, resumeMs: Long, epoch: Long,
    ) {
        val sync = serverRepository().progressSync
        val src = source.mediaSourceId?.takeIf { it.isNotBlank() } ?: version?.id ?: item.id
        val session = source.playSessionId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString().replace("-", "")
        sync.start(server.id, item.id, src, session, resumeMs)
        ctrl.setProgressReporter { position, duration, paused, stopped, completed ->
            val dur = duration.takeIf { it > 0 } ?: ((item.runTicks ?: 0) / 10_000L)
            val completedAtMs = if (stopped && completed) System.currentTimeMillis() else 0L
            if (stopped && (ctrl.readyForProgress || completed) && epoch == currentEpoch()) {
                nextEpisodeCoordinator.updateItemProgressLocally(item, position, dur, completed, server.id == readAccount().activeServer?.id)
            }
            sync.report(server.id, item.id, src, session, position, dur, paused, stopped, completed, ctrl.readyForProgress || completed) {
                scope.launch {
                    if (epoch != currentEpoch()) return@launch
                    if (completed && item.type == ItemType.EPISODE && !item.seriesId.isNullOrBlank()) {
                        reconcileSeriesAfterEpisodeCompleted(
                            repo = serverRepository(),
                            dao = playbackPositionDao(),
                            server = server,
                            completedEpisode = item,
                            completedAtMs = completedAtMs,
                        )
                    }
                    if (server.id == readAccount().activeServer?.id) onRefreshResumeFromServer(server)
                    onRefreshSeriesEpisodesAfterPlayback(server, item)
                }
            }
        }
    }

    private fun publishPlayback(
        ctrl: PlayerController,
        item: LibraryItem,
        activeVersionId: String? = null,
        source: PlaySource? = null,
        server: MediaServer? = null,
        danmakuOriginalTitle: String? = null,
        danmakuSeasonName: String? = null,
    ) {
        pendingVersionSwitchResumeMs = null
        val stale = _controller.value
        if (stale != null && stale !== ctrl) {
            _controller.value = null
            runCatching { stale.release() }
        }
        windowFocusTracker.reset()
        _currentSession.value = PlayerSession(item, activeVersionId, source, server, danmakuOriginalTitle = danmakuOriginalTitle, danmakuSeasonName = danmakuSeasonName)
        _controller.value = ctrl
        updateDetails { it.copy(loading = false) }
    }

    private fun bindSeriesPreferenceCallbacks(
        ctrl: PlayerController,
        fallbackServer: MediaServer,
        fallbackItem: LibraryItem,
    ) {
        fun activeTarget(): Pair<String, LibraryItem>? {
            val sess = _currentSession.value
            val srv = sess?.server ?: fallbackServer
            val it = sess?.item ?: fallbackItem
            if (srv.id.isBlank() || it.id.isBlank() || it.type == ItemType.OTHER) return null
            return srv.id to it
        }
        ctrl.setSeriesPreferenceCallbacks(
            onAudioChanged = { audio ->
                val (sid, targetItem) = activeTarget() ?: return@setSeriesPreferenceCallbacks
                persistSeriesPreference(sid, targetItem) { prev ->
                    prev.copy(
                        audioLanguage = audio.language,
                        audioCodec = audio.codec,
                        audioChannels = audio.channels,
                        audioOrderIndex = audio.audioOrderIndex,
                    )
                }
            },
            onSubtitleChanged = { sub ->
                val (sid, targetItem) = activeTarget() ?: return@setSeriesPreferenceCallbacks
                persistSeriesPreference(sid, targetItem) { prev ->
                    if (sub.disabled) {
                        prev.copy(
                            subtitleDisabled = true,
                            subtitleLanguage = null,
                            subtitleLabel = null,
                            subtitleIsExternal = null,
                        )
                    } else {
                        prev.copy(
                            subtitleDisabled = false,
                            subtitleLanguage = sub.language,
                            subtitleLabel = sub.label,
                            subtitleIsExternal = sub.isExternal,
                        )
                    }
                }
            },
            onSpeedChanged = { sp ->
                val (sid, targetItem) = activeTarget() ?: return@setSeriesPreferenceCallbacks
                persistSeriesPreference(sid, targetItem) { prev ->
                    prev.copy(playbackSpeed = sp)
                }
            },
            onAspectChanged = { mode ->
                val (sid, targetItem) = activeTarget() ?: return@setSeriesPreferenceCallbacks
                persistSeriesPreference(sid, targetItem) { prev ->
                    prev.copy(aspectMode = mode.name)
                }
            },
        )
    }

    private fun persistSeriesPreference(
        serverId: String,
        item: LibraryItem,
        transform: (SeriesPlaybackPreference) -> SeriesPlaybackPreference,
    ) {
        val dao = seriesPlaybackPrefDao() ?: return
        val seriesKey = resolveSeriesPreferenceKey(item)
        // Room 的挂起调用会切换线程，读旧值和合并写回必须一起串行。
        scope.launch {
            seriesPreferenceMutex.withLock {
                runCatching {
                    val base = dao.get(serverId, seriesKey) ?: SeriesPlaybackPreference(
                        serverId = serverId,
                        seriesKey = seriesKey,
                    )
                    dao.upsert(transform(base).copy(updatedAt = System.currentTimeMillis()))
                }
            }
        }
    }
}
