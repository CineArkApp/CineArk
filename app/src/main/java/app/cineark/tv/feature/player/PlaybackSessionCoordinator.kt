package app.cineark.tv.feature.player

import android.app.Application
import app.cineark.tv.BuildConfig
import app.cineark.tv.core.player.db.IntroManualMark
import app.cineark.tv.core.player.db.IntroManualMarkDao
import app.cineark.tv.core.player.db.PlaybackPositionDao
import app.cineark.tv.core.player.db.buildIntroMarkScopeKey
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.danmaku.DanmakuRepository
import app.cineark.tv.feature.intro.ChapterIntroParser
import app.cineark.tv.feature.intro.IntroLookupRequest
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
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.UUID

/**
 * 播放会话、控制器生命周期、媒体预取、重试、自动连播、手动片头片尾标记、窗口焦点及进度/停播上报协调器。
 * 独占维护 `playbackJob`、`prefetchJob`、`mediaPrefetcher`、`windowFocusTracker`、`autoNextSuppressedItemId`
 * 进度上报由应用级 PlaybackProgressSync 接管。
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
    private val onEnableFfmpegAudioDecode: () -> Unit,
    private val scope: CoroutineScope,
    private val readState: () -> MainUiState,
    private val updateState: ((MainUiState) -> MainUiState) -> Unit,
    private val currentEpoch: () -> Long,
    private val detailServer: () -> MediaServer?,
    private val onEnsureEpisodesLoaded: suspend (MediaServer, LibraryItem) -> Unit,
    private val onRefreshResumeFromServer: suspend (MediaServer) -> Unit,
    private val onRefreshSeriesEpisodesAfterPlayback: suspend (MediaServer, LibraryItem) -> Unit,
    private val onBeforePlaybackStart: () -> Unit = {},
    private val trimImageMemoryCache: () -> Unit = { clearCoilMemoryCache(appContext) },
    private val shouldTrimImageMemoryCache: () -> Boolean = ::isJvmHeapPressuredForImageTrim,
    private val startupBackgroundDeferMs: Long = STARTUP_BACKGROUND_DEFER_MS,
) {
    private val _currentSession = MutableStateFlow<PlayerSession?>(null)
    val currentSession: StateFlow<PlayerSession?> = _currentSession.asStateFlow()

    private val _controller = MutableStateFlow<PlayerController?>(null)
    val controller: StateFlow<PlayerController?> = _controller.asStateFlow()

    /** 一次性事件（播放结束且无下一集可连播时通知退出播放页回到详情页）。 */
    private val _playbackCompleted = MutableStateFlow(0)
    val playbackCompleted: StateFlow<Int> = _playbackCompleted.asStateFlow()

    private data class PreloadedNextEpisodeContext(
        val server: MediaServer,
        val item: LibraryItem,
        val version: MediaVersion?,
        val source: PlaySource,
    )

    private val windowFocusTracker = WindowFocusPlaybackTracker()
    private var autoNextSuppressedItemId: String? = null
    private val mediaPrefetcher by lazy { MediaPrefetcher(httpClient()) }
    private var playbackJob: Job? = null
    private var prefetchJob: Job? = null
    private var deferredStartupJob: Job? = null
    private var deferredDanmakuJob: Job? = null
    private var introLoadJob: Job? = null
    private var danmakuMetaJob: Job? = null
    private var nextEpisodePreloadJob: Job? = null
    private var preloadedNextContext: PreloadedNextEpisodeContext? = null
    @Volatile
    private var episodeSessionGen: Long = 0L

    private fun cancelEpisodeBackgroundJobs() {
        deferredStartupJob?.cancel()
        deferredStartupJob = null
        deferredDanmakuJob?.cancel()
        deferredDanmakuJob = null
        introLoadJob?.cancel()
        introLoadJob = null
        danmakuMetaJob?.cancel()
        danmakuMetaJob = null
    }

    private fun advanceEpisodeGeneration(): Long {
        episodeSessionGen += 1L
        cancelEpisodeBackgroundJobs()
        return episodeSessionGen
    }

    private fun clearNextEpisodePreloadState(cancelPlayerSlot: Boolean = true) {
        nextEpisodePreloadJob?.cancel()
        nextEpisodePreloadJob = null
        preloadedNextContext = null
        if (cancelPlayerSlot) {
            _controller.value?.cancelNextEpisodePreload()
        }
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
            scope.launch(Dispatchers.Default) {
                trimImageMemoryCache()
            }
        }
    }

    fun clearPrefetchCache() {
        mediaPrefetcher.clear()
    }

    fun onAccountSwitched() {
        cancelPrefetch()
        advanceEpisodeGeneration()
        clearNextEpisodePreloadState()
        mediaPrefetcher.clear()
    }

    fun schedulePrefetch(server: MediaServer, item: LibraryItem) {
        if (hasActivePlayback()) return
        prefetchJob?.cancel()
        prefetchJob = scope.launch {
            if (hasActivePlayback()) return@launch
            prefetchForItem(server, item)
        }
    }

    /** 在指定服务器上起播条目（跨服务器候选版本起播由门面先设置详情服务器再调用）。 */
    fun playOnServer(
        server: MediaServer,
        item: LibraryItem,
        version: MediaVersion? = null,
        preferredAudio: MediaAudioTrack? = null,
    ) {
        autoNextSuppressedItemId = null
        val enteringPlayer = _currentSession.value == null && _controller.value == null
        prepareForPlaybackStart(allowImageCacheTrim = enteringPlayer)
        val preloaded = preloadedNextContext
        val liveCtrl = _controller.value
        val s = settingsState()
        if (version == null &&
            preferredAudio == null &&
            preloaded != null &&
            liveCtrl != null &&
            preloaded.server.cacheScope() == server.cacheScope() &&
            preloaded.item.id == item.id &&
            liveCtrl.preferFfmpegAudio == s.ffmpegAudioDecode &&
            liveCtrl.hasPreloadedNextEpisode(item.id)
        ) {
            playbackJob?.cancel()
            nextEpisodePreloadJob?.cancel()
            nextEpisodePreloadJob = null
            preloadedNextContext = null
            playbackJob = scope.launch {
                val switched = transitionToPreloadedNextEpisode(liveCtrl, preloaded)
                if (!switched) {
                    _currentSession.value = PlayerSession(item = item, activeVersionId = null, server = server)
                    startPlayback(server, item, version = null, preferredAudio = null)
                }
            }
            return
        }
        clearNextEpisodePreloadState(cancelPlayerSlot = false)
        _currentSession.value = PlayerSession(item = item, activeVersionId = version?.id, server = server)
        playbackJob?.cancel()
        playbackJob = scope.launch {
            startPlayback(server, item, version, preferredAudio = preferredAudio)
        }
    }

    /** 播放某条目（支持指定多版本 MediaVersion 与起播预选音轨）：注入外挂字幕 + 默认视频/字幕选流 + 服务端进度上报 + 剧集连播。 */
    fun play(
        item: LibraryItem,
        version: MediaVersion? = null,
        preferredAudio: MediaAudioTrack? = null,
    ) {
        val server = detailServer() ?: return
        playOnServer(server, item, version, preferredAudio)
    }

    /** 播放页内切换视频版本，保留当前播放进度无感重载。 */
    fun switchPlaybackVersion(version: MediaVersion) {
        val item = _currentSession.value?.item ?: return
        val server = _currentSession.value?.server ?: detailServer() ?: return
        val curPos = _controller.value?.player?.currentPosition?.coerceAtLeast(0L) ?: 0L
        autoNextSuppressedItemId = null
        prepareForPlaybackStart(allowImageCacheTrim = false)
        clearNextEpisodePreloadState()
        _currentSession.value = PlayerSession(item = item, activeVersionId = version.id, server = server)
        playbackJob?.cancel()
        playbackJob = scope.launch {
            startPlayback(server, item, version, overrideResumeMs = curPos)
        }
    }

    /** 播放失败时分级重试：401 核验令牌引导重登、403/410 或一次同源重试后重新解析 PlaybackInfo 并保留进度/轨道/倍速。 */
    fun retryPlayback(preferFfmpeg: Boolean = false) {
        if (preferFfmpeg) onEnableFfmpegAudioDecode()
        clearNextEpisodePreloadState()
        val session = _currentSession.value
        val ctrl = _controller.value
        if (ctrl != null && session != null && session.setupError == null) {
            val action = decideRecoveryAction(
                failure = ctrl.lastFailureInfo,
                sameSourceRetryCount = ctrl.sameSourceRetryCount,
                forceFfmpeg = preferFfmpeg,
            )
            if (action == PlaybackRecoveryAction.RETRY_SAME_SOURCE) {
                ctrl.retryLast(forceFfmpeg = preferFfmpeg)
                return
            }
            val targetServer = session.server ?: detailServer()
            if (targetServer == null) {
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
                    if (_controller.value === ctrl) {
                        _controller.value = null
                    }
                    runCatching { ctrl.release() }
                    val ver = session.activeVersionId?.let { id -> session.item.mediaVersions.firstOrNull { it.id == id } }
                    startPlayback(
                        server = refreshed,
                        rawItem = session.item,
                        version = ver,
                        overrideResumeMs = snapshot.positionMs,
                        restoreSnapshot = snapshot,
                        bypassPrefetchCache = true,
                        allowRouteFailover = true,
                        preferRouteFailover = false,
                    )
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
                startPlayback(
                    server = targetServer,
                    rawItem = session.item,
                    version = ver,
                    bypassPrefetchCache = true,
                    allowRouteFailover = true,
                    preferRouteFailover = true,
                )
            }
        } else {
            play(session.item, ver)
        }
    }

    private fun failPlaybackSetup(msg: String) {
        cancelEpisodeBackgroundJobs()
        clearNextEpisodePreloadState(cancelPlayerSlot = false)
        val staleCtrl = _controller.value
        if (staleCtrl != null) {
            _controller.value = null
            runCatching { staleCtrl.release() }
        }
        _currentSession.value = _currentSession.value?.copy(setupError = msg)
        updateState { it.copy(loading = false, error = msg) }
    }

    /** 用户在结尾倒计时卡片点击「取消」后，抑制当前集的自动连播并取消已挂载的下一集预加载。 */
    fun setAutoNextSuppressed(itemId: String?) {
        autoNextSuppressedItemId = itemId
        if (itemId != null) {
            clearNextEpisodePreloadState()
        }
    }

    /** 将异步选源和起播纳入同一个任务，切号、停止或新的播放请求都可取消它。 */
    fun playWhenResolved(
        resolve: suspend () -> Pair<MediaServer, LibraryItem>?,
        onReady: () -> Unit,
    ) {
        playbackJob?.cancel()
        playbackJob = scope.launch {
            val (server, item) = resolve() ?: return@launch
            ensureActive()
            autoNextSuppressedItemId = null
            val enteringPlayer = _currentSession.value == null && _controller.value == null
            prepareForPlaybackStart(allowImageCacheTrim = enteringPlayer)
            startPlayback(server, item, onReady = onReady)
        }
    }

    /** 播放一个外部视频 URL（预告片/IMDb）。 */
    fun playExternal(url: String) {
        playbackJob?.cancel()
        val enteringPlayer = _currentSession.value == null && _controller.value == null
        prepareForPlaybackStart(allowImageCacheTrim = enteringPlayer)
        clearNextEpisodePreloadState(cancelPlayerSlot = false)
        val source = PlaySource("ext", url, "mp4", directPlay = true)
        val ctrl = PlayerController(
            context = appContext,
            danmakuRepo = danmakuRepository(),
            introRepo = introRepository(),
            positionDao = playbackPositionDao(),
            baseHttpClient = httpClient(),
        )
        var published = false
        try {
            ctrl.setOnPlaybackEnded { _playbackCompleted.value += 1 }
            val s = settingsState()
            val isHls = source.streamUrl.contains(".m3u8", ignoreCase = true)
            val bufferConfig = resolvePlaybackBufferConfig(
                settings = s,
                streamBitrateBps = null,
                largeMemoryClassMb = queryLargeMemoryClassMb(appContext),
                totalRamMb = queryTotalRamMb(appContext),
                isHls = isHls,
            )
            ctrl.prepare(
                source = source,
                bufferConfig = bufferConfig,
                disableExoFrameRateSwitching = BuildConfig.IS_TV_FLAVOR && s.autoMatchFrameRate,
            )
            val title = readState().externalVideos.firstOrNull { it.url == url }?.title ?: "预告片"
            publishPlayback(ctrl, LibraryItem("ext", title, ItemType.OTHER))
            published = true
        } finally {
            if (!published) {
                runCatching { ctrl.release() }
            }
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

    /** Activity 进入后台时暂停并立即补报当前播放进度。 */
    fun onActivityStop() {
        val ctrl = _controller.value ?: return
        val p = ctrl.player
        if (p != null && p.playWhenReady) {
            windowFocusTracker.onFocusLost(true)
            p.pause()
        }
        ctrl.flushPausedProgress()
    }

    /** 退出播放页时保存进度并释放 ExoPlayer，避免后台继续出声。 */
    fun stopPlayback() {
        if (playbackJob?.isActive == true) updateState { it.copy(loading = false) }
        playbackJob?.cancel()
        cancelPrefetch()
        advanceEpisodeGeneration()
        clearNextEpisodePreloadState(cancelPlayerSlot = false)
        windowFocusTracker.reset()
        autoNextSuppressedItemId = null
        _controller.value?.release()
        _controller.value = null
        _currentSession.value = null
    }

    /** 保存本地手动片头片尾标记（剧集按季共享并自动沿用；片尾按距结尾偏移存储以适配集长差异）。 */
    fun saveManualIntroMark(
        item: LibraryItem,
        introStartMs: Long? = null,
        introEndMs: Long? = null,
        outroStartMs: Long? = null,
        durationMs: Long,
    ) {
        val server = _currentSession.value?.server ?: detailServer() ?: readState().activeServer
        val scopeKey = buildIntroMarkScopeKey(server?.id, item)
        val title = item.seriesName?.takeIf { it.isNotBlank() } ?: item.name
        scope.launch {
            val dao = introManualMarkDao()
            val prev = runCatching { dao.get(scopeKey) }.getOrNull()
            val nextIntroStart = introStartMs ?: prev?.introStartMs ?: 0L
            val nextIntroEnd = introEndMs ?: prev?.introEndMs
            val nextOutroStart = outroStartMs ?: prev?.outroStartMs
            val nextOutroOffset = if (outroStartMs != null && durationMs > outroStartMs) {
                (durationMs - outroStartMs).coerceAtLeast(1L)
            } else {
                prev?.outroOffsetFromEndMs
            }
            val updated = IntroManualMark(
                scopeKey = scopeKey,
                title = title,
                introStartMs = nextIntroStart,
                introEndMs = nextIntroEnd,
                outroOffsetFromEndMs = nextOutroOffset,
                outroStartMs = nextOutroStart,
                updatedAt = System.currentTimeMillis(),
            )
            if (server == null) return@launch
            serverRepository().progressSync.writeIfPresent(server.id) { dao.upsert(updated) }
            if (_currentSession.value?.server?.id == server.id && _currentSession.value?.item?.id == item.id) {
                _controller.value?.applyManualIntroMark(updated, durationMs)
            }
        }
    }

    /** 清除当前季/片手动片头片尾标记并重新加载自动来源。 */
    fun clearManualIntroMark(item: LibraryItem, durationMs: Long) {
        val server = _currentSession.value?.server ?: detailServer() ?: readState().activeServer
        val scopeKey = buildIntroMarkScopeKey(server?.id, item)
        scope.launch {
            runCatching { introManualMarkDao().delete(scopeKey) }
            val ctrl = _controller.value ?: return@launch
            ctrl.applyManualIntroMark(null, durationMs)
            if (server != null) {
                loadIntroForController(server, ctrl, item, durationMs, settingsState().introDataSource)
            }
        }
    }

    private suspend fun resolvePlaySourceCached(
        server: MediaServer,
        item: LibraryItem,
        chosenVersion: MediaVersion?,
        consume: Boolean = false,
        bypassCache: Boolean = false,
    ): PlaySource {
        if (!bypassCache) {
            val cached = if (consume) {
                mediaPrefetcher.consumeSource(server.cacheScope(), item.id, chosenVersion?.id)
            } else {
                mediaPrefetcher.getCachedSource(server.cacheScope(), item.id, chosenVersion?.id)
            }
            if (cached != null) return cached
        } else {
            mediaPrefetcher.consumeSource(server.cacheScope(), item.id, chosenVersion?.id)
        }
        return serverRepository().playSource(
            server = server,
            itemId = item.id,
            mediaSourceId = chosenVersion?.id,
            externalSubtitles = chosenVersion?.externalSubtitles.orEmpty(),
            forPlaybackSetup = consume,
        ).also { src ->
            if (!consume && !bypassCache && settingsState().mediaPrefetch) {
                mediaPrefetcher.putSource(server.cacheScope(), item.id, chosenVersion?.id, src)
            }
        }
    }

    private suspend fun prefetchForItem(
        server: MediaServer,
        rawItem: LibraryItem,
        warmStream: Boolean = true,
    ) {
        if (warmStream && hasActivePlayback()) return
        val repo = serverRepository()
        val target: LibraryItem = when (rawItem.type) {
            ItemType.MOVIE, ItemType.EPISODE -> rawItem
            ItemType.SERIES -> {
                val cur = readState()
                val ep = resolveCurrentWatchingEpisode(cur.episodes, rawItem, cur.lastPlayedEpisodeId)
                    ?: run {
                        val firstSeason = runCatching { repo.seasons(server, rawItem.id) }.getOrNull()?.firstOrNull()
                        if (firstSeason != null) {
                            runCatching { repo.episodes(server, firstSeason.id, rawItem.id) }.getOrNull()?.firstOrNull()
                        } else null
                    }
                    ?: return
                if (ep.mediaVersions.isEmpty()) {
                    runCatching { repo.itemDetail(server, ep.id) }.getOrNull() ?: ep
                } else ep
            }
            else -> return
        }
        val chosenVersion = selectDefaultVideoVersion(
            target.mediaVersions,
            VideoVersionRule.fromSettings(settingsState()),
        )
        val source = runCatching { resolvePlaySourceCached(server, target, chosenVersion) }.getOrNull() ?: return
        if (warmStream) {
            if (hasActivePlayback()) return
            mediaPrefetcher.warmStreamHead(source, server.cacheScope())
        }
    }

    /** 等待首帧缓冲就绪（最长 1.5s 兜底），避免非关键选集/片头/弹幕请求在 0–1.5s 起播窗口争抢连接槽与带宽。 */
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

    internal suspend fun attemptPlaybackRouteFailover(
        server: MediaServer,
        repo: ServerRepository = serverRepository(),
    ): MediaServer? {
        if (server.routes.isEmpty()) return null
        val backupServer = runCatching { repo.tryFailoverRoute(server) }.getOrNull() ?: return null
        val refreshedList = runCatching { repo.servers() }.getOrNull()
        updateState { cur ->
            cur.copy(
                servers = refreshedList ?: cur.servers.map { if (it.id == backupServer.id) backupServer else it },
                activeServer = if (cur.activeServer?.id == backupServer.id) backupServer else cur.activeServer,
                detailServer = if (cur.detailServer?.id == backupServer.id) backupServer else cur.detailServer,
            )
        }
        val curSession = _currentSession.value
        if (curSession != null && curSession.server?.id == backupServer.id) {
            _currentSession.value = curSession.copy(server = backupServer, setupError = null)
        }
        return backupServer
    }

    internal suspend fun resolveRouteForPlaybackRetry(
        server: MediaServer,
        source: PlaySource?,
        allowRouteFailover: Boolean,
        preferRouteFailover: Boolean,
        repo: ServerRepository = serverRepository(),
    ): MediaServer? {
        if (!allowRouteFailover || server.routes.isEmpty()) return null
        val shouldProbeCurrent = preferRouteFailover || source == null || source.playSessionId.isNullOrBlank()
        if (!shouldProbeCurrent) return null
        val probe = runCatching { repo.verifyRouteIdentity(server.id, server.baseUrl) }.getOrNull()
        if (probe != null && probe.reachable && !probe.identityMismatch) {
            return null
        }
        return attemptPlaybackRouteFailover(server, repo)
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
            updateState { it.copy(loading = true, error = null) }
            if (allowRouteFailover && preferRouteFailover && server.routes.isNotEmpty()) {
                val earlyBackup = resolveRouteForPlaybackRetry(
                    server = server,
                    source = null,
                    allowRouteFailover = true,
                    preferRouteFailover = true,
                    repo = repo,
                )
                if (earlyBackup != null) {
                    startPlayback(
                        server = earlyBackup,
                        rawItem = rawItem,
                        version = version,
                        overrideResumeMs = overrideResumeMs,
                        preferredAudio = preferredAudio,
                        restoreSnapshot = restoreSnapshot,
                        bypassPrefetchCache = true,
                        allowRouteFailover = false,
                        preferRouteFailover = false,
                        onReady = onReady,
                    )
                    return
                }
            }
            // 若传入的是剧集（Series）或季（Season），自动解析具体可播单集（优先有续播或未看首集），避免直接请求 Series ID 导致黑屏。
            val resolvedItem = when (rawItem.type) {
                ItemType.SERIES -> {
                    val cur = readState()
                    val candidate = resolveCurrentWatchingEpisode(cur.episodes, rawItem, cur.lastPlayedEpisodeId)
                    if (candidate != null) {
                        candidate
                    } else {
                        val seasons = runCatching { repo.seasons(server, rawItem.id, forPlaybackSetup = true) }.getOrDefault(emptyList())
                        currentCoroutineContext().ensureActive()
                        val firstSeason = seasons.firstOrNull()
                        val eps = if (firstSeason != null) {
                            runCatching { repo.episodes(server, firstSeason.id, rawItem.id, forPlaybackSetup = true) }.getOrDefault(emptyList())
                        } else emptyList()
                        currentCoroutineContext().ensureActive()
                        if (seasons.isNotEmpty()) {
                            updateState {
                                it.copy(
                                    seasons = seasons,
                                    selectedSeasonId = firstSeason?.id,
                                    episodes = eps,
                                )
                            }
                        }
                        resolveCurrentWatchingEpisode(eps, rawItem, readState().lastPlayedEpisodeId)
                            ?: run {
                                failPlaybackSetup("无可播分集")
                                return
                            }
                    }
                }
                ItemType.SEASON -> {
                    val eps = runCatching { repo.episodes(server, rawItem.id, rawItem.seriesId, forPlaybackSetup = true) }.getOrDefault(emptyList())
                    currentCoroutineContext().ensureActive()
                    eps.firstOrNull { !it.userDataPlayed } ?: eps.firstOrNull() ?: run {
                        failPlaybackSetup("本季无可播分集")
                        return
                    }
                }
                else -> rawItem
            }
            val item = if (resolvedItem.mediaVersions.isEmpty() ||
                resolvedItem.chapters.isEmpty() ||
                (resolvedItem.type == ItemType.EPISODE && resolvedItem.seasonId.isNullOrBlank() && resolvedItem.seriesId.isNullOrBlank())
            ) {
                runCatching { repo.itemDetail(server, resolvedItem.id, forPlaybackSetup = true) }.getOrNull() ?: resolvedItem
            } else resolvedItem
            currentCoroutineContext().ensureActive()
            if (item.type == ItemType.EPISODE) {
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
            val s = settingsState()
            // 按设置项多维度「默认视频版本」规则自动优选；若用户显式选择版本则优先生效。
            val chosenVersion = version ?: selectDefaultVideoVersion(
                item.mediaVersions,
                VideoVersionRule.fromSettings(s),
            )
            val source = try {
                resolvePlaySourceCached(server, item, chosenVersion, consume = true, bypassCache = bypassPrefetchCache)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                if (allowRouteFailover && !isAuthExpiredHttpError(t) && server.routes.isNotEmpty()) {
                    val backupServer = attemptPlaybackRouteFailover(server, repo)
                    if (backupServer != null) {
                        startPlayback(
                            server = backupServer,
                            rawItem = item,
                            version = chosenVersion,
                            overrideResumeMs = overrideResumeMs,
                            preferredAudio = preferredAudio,
                            restoreSnapshot = restoreSnapshot,
                            bypassPrefetchCache = true,
                            allowRouteFailover = false,
                            preferRouteFailover = false,
                            onReady = onReady,
                        )
                        return
                    }
                }
                throw t
            }
            if (allowRouteFailover && server.routes.isNotEmpty() && source.playSessionId.isNullOrBlank()) {
                val backupServer = resolveRouteForPlaybackRetry(
                    server = server,
                    source = source,
                    allowRouteFailover = true,
                    preferRouteFailover = false,
                    repo = repo,
                )
                if (backupServer != null) {
                    startPlayback(
                        server = backupServer,
                        rawItem = item,
                        version = chosenVersion,
                        overrideResumeMs = overrideResumeMs,
                        preferredAudio = preferredAudio,
                        restoreSnapshot = restoreSnapshot,
                        bypassPrefetchCache = true,
                        allowRouteFailover = false,
                        preferRouteFailover = false,
                        onReady = onReady,
                    )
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
            currentCoroutineContext().ensureActive()
            val ctrl = PlayerController(
                context = appContext,
                danmakuRepo = danmakuRepository(),
                introRepo = introRepository(),
                baseHttpClient = httpClient(),
            )
            pendingCtrl = ctrl
            ctrl.setResumeIdentity(item.id, server.id, durationMs)
            val serverResumeMs = (item.playbackPositionTicks ?: 0L) / 10_000L
            val resumeMs = resolveResumePositionMs(
                overrideResumeMs = overrideResumeMs,
                serverPlayed = item.userDataPlayed,
                serverResumeMs = serverResumeMs,
                localPosition = localPos,
                serverLastPlayedMs = item.lastPlayedMs,
                durationMs = durationMs,
            )

            val playbackEpoch = currentEpoch()
            // 播放结束：先更新本地已看状态；剧集有下一集且未取消时自动连播，否则通知退出回详情页。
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
                    play(nextEp)
                } else {
                    _playbackCompleted.value += 1
                }
            }

            val isHls = source.container.equals("ts", ignoreCase = true) ||
                source.container.equals("m3u8", ignoreCase = true) ||
                source.streamUrl.contains(".m3u8", ignoreCase = true)
            val bufferConfig = resolvePlaybackBufferConfig(
                settings = s,
                streamBitrateBps = chosenVersion?.bitrate,
                largeMemoryClassMb = queryLargeMemoryClassMb(appContext),
                totalRamMb = queryTotalRamMb(appContext),
                isHls = isHls,
            )
            ctrl.prepare(
                source = source,
                resumeFromMs = resumeMs,
                preferFfmpegAudio = s.ffmpegAudioDecode,
                bufferConfig = bufferConfig,
                disableExoFrameRateSwitching = BuildConfig.IS_TV_FLAVOR && s.autoMatchFrameRate,
                initialPlaybackSpeed = restoreSnapshot?.playbackSpeed ?: 1f,
                prefetchedHead = prefetchedHead,
            )
            if (restoreSnapshot != null) {
                ctrl.setPendingTrackRestore(restoreSnapshot)
            } else {
                if (preferredAudio != null) {
                    ctrl.setPreferredAudio(
                        PreferredAudioSpec(
                            audioOrderIndex = preferredAudio.audioOrderIndex,
                            language = preferredAudio.language,
                            channels = preferredAudio.channels,
                            codec = preferredAudio.codec,
                        ),
                    )
                }
                ctrl.setSubtitlePolicy(s.subtitleEnabled, s.preferredSubtitleVersion)
            }
            ctrl.setAssFontScaleForLabel(s.subtitleSize)
            val autoSkip = s.introSkipBehavior == "自动跳过"
            ctrl.applyUserPrefs(s.skipIntro && autoSkip, s.skipOutro && autoSkip, s.danmakuOpacity)
            ctrl.applyDanmakuStyle(s.danmakuOpacity, s.danmakuFontSize, s.danmakuSpeed, s.danmakuArea)
            val (initialDanmakuOrigTitle, initialDanmakuSeasonName) = resolveDanmakuMeta(
                item = item,
                currentItem = readState().currentItem,
                seasons = readState().seasons,
            )
            attachNextEpisodePreloadTrigger(
                ctrl = ctrl,
                server = server,
                item = item,
                playbackEpoch = playbackEpoch,
            )
            publishPlayback(
                ctrl = ctrl,
                item = item,
                activeVersionId = chosenVersion?.id,
                source = source,
                server = server,
                danmakuOriginalTitle = initialDanmakuOrigTitle,
                danmakuSeasonName = initialDanmakuSeasonName,
            )
            pendingCtrl = null
            val episodeGen = advanceEpisodeGeneration()
            // publishPlayback 先结束旧会话，再开始新版，避免跨版本乱序。
            bindProgress(ctrl, server, item, source, chosenVersion, resumeMs, playbackEpoch)
            val runDanmakuLoad: () -> Unit = {
                loadDanmakuForController(
                    server = server,
                    ctrl = ctrl,
                    item = item,
                    durationMs = durationMs,
                    settings = s,
                    playbackEpoch = playbackEpoch,
                    initialOriginalTitle = initialDanmakuOrigTitle,
                    initialSeasonName = initialDanmakuSeasonName,
                    expectedEpisodeGen = episodeGen,
                )
            }
            val deferInitialDanmaku = s.danmakuEnabled && s.danmakuAutoEnable
            deferredDanmakuJob?.cancel()
            deferredDanmakuJob = armInitialDanmakuLoad(
                ctrl = ctrl,
                autoEnabled = deferInitialDanmaku,
                scope = scope,
                awaitWindow = { awaitInitialPlaybackWindow(ctrl, playbackEpoch, expectedEpisodeGen = episodeGen) },
                load = runDanmakuLoad,
            )
            // 将非关键的分集抽屉补齐与片头片尾探测延后至首帧就绪（或 1.5s 兜底），避免与 PlaybackInfo 和起播拉流抢占带宽与同主机槽位。
            deferredStartupJob?.cancel()
            deferredStartupJob = scope.launch {
                if (!awaitInitialPlaybackWindow(ctrl, playbackEpoch, expectedEpisodeGen = episodeGen)) return@launch
                if (item.type == ItemType.EPISODE) {
                    launch { onEnsureEpisodesLoaded(server, item) }
                }
                loadIntroForController(server, ctrl, item, durationMs, s.introDataSource, expectedEpisodeGen = episodeGen)
            }
            onReady?.invoke()
            // 若开启媒体预取，延迟 4s 仅预解析下一集播放源元数据，不在播放中再开第二路媒体流连接，防止触发服务端并发流限制。
            if (s.mediaPrefetch) {
                val eps = readState().episodes
                val nextIdx = eps.indexOfFirst { it.id == item.id } + 1
                if (nextIdx in 1 until eps.size) {
                    val nextEp = eps[nextIdx]
                    prefetchJob?.cancel()
                    prefetchJob = scope.launch {
                        delay(4_000)
                        prefetchForItem(server, nextEp, warmStream = false)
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
            android.util.Log.e("CineArkPlayer", "startPlayback failed: $msg", t)
            failPlaybackSetup(msg)
        }
    }

    /** 监听当前剧集播放进度，在接近集尾（或当前集已缓冲至文件尾）时按设置预加载下一集至 ExoPlayer Playlist。 */
    private fun attachNextEpisodePreloadTrigger(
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
            if (!s.nextEpisodePreload) return@setOnPreloadCheckTick
            if (autoNextSuppressedItemId == item.id) return@setOnPreloadCheckTick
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
                if (playbackEpoch != currentEpoch() || _controller.value !== ctrl || autoNextSuppressedItemId == item.id) {
                    return@launch
                }
                val chosenVersion = selectDefaultVideoVersion(
                    detailedNext.mediaVersions,
                    VideoVersionRule.fromSettings(settingsState()),
                )
                val nextSource = runCatching {
                    resolvePlaySourceCached(server, detailedNext, chosenVersion, consume = false)
                }.getOrNull() ?: return@launch
                currentCoroutineContext().ensureActive()
                if (playbackEpoch != currentEpoch() || _controller.value !== ctrl || autoNextSuppressedItemId == item.id) {
                    return@launch
                }
                if (ctrl.preloadNextEpisode(detailedNext.id, nextSource)) {
                    preloadedNextContext = PreloadedNextEpisodeContext(
                        server = server,
                        item = detailedNext,
                        version = chosenVersion,
                        source = nextSource,
                    )
                }
            }
        }
    }

    /** 复用当前已预加载的 ExoPlayer 原地无感切入下一集（避免销毁 Surface 与二次 HDMI 握手）。 */
    private suspend fun transitionToPreloadedNextEpisode(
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
            )
        ) {
            return false
        }
        // 消费掉可能残留在 MediaPrefetcher 里的同项缓存，避免 PlaySessionId 跨次复用。
        mediaPrefetcher.consumeSource(server.cacheScope(), item.id, chosenVersion?.id)
        val episodeGen = advanceEpisodeGeneration()

        if (item.type == ItemType.EPISODE) {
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
            scope.launch { onEnsureEpisodesLoaded(server, item) }
        }

        val playbackEpoch = currentEpoch()
        bindProgress(ctrl, server, item, source, chosenVersion, resumeMs, playbackEpoch)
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
                play(nextEp)
            } else {
                _playbackCompleted.value += 1
            }
        }

        ctrl.setAssFontScaleForLabel(s.subtitleSize)
        loadIntroForController(server, ctrl, item, durationMs, s.introDataSource, expectedEpisodeGen = episodeGen)
        val autoSkip = s.introSkipBehavior == "自动跳过"
        ctrl.applyUserPrefs(s.skipIntro && autoSkip, s.skipOutro && autoSkip, s.danmakuOpacity)
        ctrl.applyDanmakuStyle(s.danmakuOpacity, s.danmakuFontSize, s.danmakuSpeed, s.danmakuArea)
        ctrl.setSubtitlePolicy(s.subtitleEnabled, s.preferredSubtitleVersion)
        val (initialDanmakuOrigTitle, initialDanmakuSeasonName) = resolveDanmakuMeta(
            item = item,
            currentItem = readState().currentItem,
            seasons = readState().seasons,
        )
        attachNextEpisodePreloadTrigger(
            ctrl = ctrl,
            server = server,
            item = item,
            playbackEpoch = playbackEpoch,
        )
        windowFocusTracker.reset()
        _currentSession.value = PlayerSession(
            item = item,
            activeVersionId = chosenVersion?.id,
            playSource = source,
            server = server,
            danmakuOriginalTitle = initialDanmakuOrigTitle,
            danmakuSeasonName = initialDanmakuSeasonName,
        )
        updateState { it.copy(loading = false) }
        ctrl.configureInitialDanmaku(s.danmakuEnabled && s.danmakuAutoEnable) {
            loadDanmakuForController(
                server = server,
                ctrl = ctrl,
                item = item,
                durationMs = durationMs,
                settings = s,
                playbackEpoch = playbackEpoch,
                initialOriginalTitle = initialDanmakuOrigTitle,
                initialSeasonName = initialDanmakuSeasonName,
                expectedEpisodeGen = episodeGen,
            )
        }
        return true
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
            if (stopped && (ctrl.readyForProgress || completed) && epoch == currentEpoch()) {
                updateItemProgressLocally(item, position, dur, completed, server.id == readState().activeServer?.id)
            }
            sync.report(server.id, item.id, src, session, position, dur, paused, stopped, completed, ctrl.readyForProgress || completed) {
                scope.launch {
                    if (epoch != currentEpoch()) return@launch
                    if (server.id == readState().activeServer?.id) onRefreshResumeFromServer(server)
                    onRefreshSeriesEpisodesAfterPlayback(server, item)
                }
            }
        }
    }

    private fun loadIntroForController(
        server: MediaServer,
        ctrl: PlayerController,
        item: LibraryItem,
        durationMs: Long,
        preferredSource: String,
        expectedEpisodeGen: Long = episodeSessionGen,
    ) {
        introLoadJob?.cancel()
        introLoadJob = scope.launch {
            val repo = serverRepository()
            val scopeKey = buildIntroMarkScopeKey(server.id, item)
            val manualMarkDeferred = async {
                runCatching { introManualMarkDao().get(scopeKey) }.getOrNull()
            }
            val serverSegsDeferred = async {
                runCatching { repo.mediaSegments(server, item.id, durationMs) }.getOrDefault(emptyList())
            }
            val seriesDetailDeferred = async {
                if (item.type == ItemType.EPISODE && !item.seriesId.isNullOrBlank()) {
                    val cur = readState().currentItem
                    if (cur != null && cur.id == item.seriesId &&
                        (!cur.tvdbId.isNullOrBlank() || !cur.tmdbId.isNullOrBlank() || !cur.imdbId.isNullOrBlank())
                    ) {
                        cur
                    } else {
                        runCatching { repo.itemDetail(server, item.seriesId) }.getOrNull()
                    }
                } else null
            }

            val manualMark = manualMarkDeferred.await()
            val serverFromApi = serverSegsDeferred.await()
            val seriesDetail = seriesDetailDeferred.await()
            currentCoroutineContext().ensureActive()
            if (expectedEpisodeGen != episodeSessionGen ||
                _controller.value !== ctrl ||
                _currentSession.value?.item?.id != item.id ||
                _currentSession.value?.server?.id != server.id
            ) {
                return@launch
            }

            val markerChapters = ChapterIntroParser.parseServerMarkerChapters(item.chapters, durationMs)
            val keywordChapters = ChapterIntroParser.parseKeywordChapters(item.chapters, durationMs)

            val allGenres = (item.genres + seriesDetail?.genres.orEmpty()).map { it.lowercase() }
            val isAnimeHint = allGenres.any { g ->
                "anime" in g || "animation" in g || "动画" in g || "动漫" in g || "番剧" in g
            }
            val queryTitle = item.seriesName?.takeIf { it.isNotBlank() } ?: seriesDetail?.name?.takeIf { it.isNotBlank() } ?: item.name

            val req = IntroLookupRequest(
                itemId = item.id,
                title = queryTitle,
                seriesId = item.seriesId,
                tvdbId = seriesDetail?.tvdbId?.takeIf { it.isNotBlank() } ?: item.tvdbId,
                tmdbId = seriesDetail?.tmdbId?.takeIf { it.isNotBlank() } ?: item.tmdbId,
                imdbId = seriesDetail?.imdbId?.takeIf { it.isNotBlank() } ?: item.imdbId,
                seasonNumber = item.parentIndexNumber,
                episodeNumber = item.indexNumber,
                durationMs = durationMs,
                isAnimeHint = isAnimeHint,
                preferredSource = preferredSource,
                manualSegments = manualMark?.toIntroSegments(durationMs).orEmpty(),
                serverSegments = serverFromApi + markerChapters,
                chapterSegments = keywordChapters,
            )
            ctrl.loadIntro(req)
        }
    }

    private fun loadDanmakuForController(
        server: MediaServer,
        ctrl: PlayerController,
        item: LibraryItem,
        durationMs: Long,
        settings: AppSettingsStore.Settings,
        playbackEpoch: Long,
        initialOriginalTitle: String?,
        initialSeasonName: String?,
        expectedEpisodeGen: Long = episodeSessionGen,
    ) {
        danmakuMetaJob?.cancel()
        val ep = item.indexNumber ?: 1
        val queryName = item.seriesName?.takeIf { it.isNotBlank() } ?: item.name
        val isMovie = when (item.type) {
            ItemType.MOVIE -> true
            ItemType.EPISODE -> false
            else -> null
        }
        if (item.type == ItemType.EPISODE && initialOriginalTitle == null && !item.seriesId.isNullOrBlank()) {
            danmakuMetaJob = scope.launch {
                val seriesDetail = runCatching { serverRepository().itemDetail(server, item.seriesId) }.getOrNull()
                currentCoroutineContext().ensureActive()
                if (playbackEpoch != currentEpoch() ||
                    expectedEpisodeGen != episodeSessionGen ||
                    _controller.value !== ctrl ||
                    _currentSession.value?.item?.id != item.id
                ) {
                    return@launch
                }
                val resolvedOrig = seriesDetail?.originalTitle?.takeIf { it.isNotBlank() }
                val resolvedSeason = initialSeasonName
                    ?: resolveDanmakuMeta(item, seriesDetail ?: readState().currentItem, readState().seasons).second
                if (resolvedOrig != null || resolvedSeason != initialSeasonName) {
                    val cur = _currentSession.value
                    if (cur != null && cur.item.id == item.id) {
                        _currentSession.value = cur.copy(
                            danmakuOriginalTitle = resolvedOrig ?: cur.danmakuOriginalTitle,
                            danmakuSeasonName = resolvedSeason ?: cur.danmakuSeasonName,
                        )
                    }
                }
                // 等待剧集资料期间，用户可能已手动选集或重新搜索。
                if (ctrl.danmakuState != DanmakuLoadState()) return@launch
                ctrl.loadDanmaku(
                    animeName = queryName,
                    episode = ep,
                    durationMs = durationMs,
                    sourceSetting = settings.danmakuSource,
                    customBaseUrl = settings.danmakuCustomUrl,
                    seasonNumber = item.parentIndexNumber,
                    releaseYear = seriesDetail?.year ?: item.year,
                    isMovie = isMovie,
                    originalTitle = resolvedOrig,
                    seasonName = resolvedSeason,
                )
            }
        } else {
            ctrl.loadDanmaku(
                animeName = queryName,
                episode = ep,
                durationMs = durationMs,
                sourceSetting = settings.danmakuSource,
                customBaseUrl = settings.danmakuCustomUrl,
                seasonNumber = item.parentIndexNumber,
                releaseYear = item.year,
                isMovie = isMovie,
                originalTitle = initialOriginalTitle,
                seasonName = initialSeasonName,
            )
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
        _controller.value?.release()
        windowFocusTracker.reset()
        _currentSession.value = PlayerSession(
            item = item,
            activeVersionId = activeVersionId,
            playSource = source,
            server = server,
            danmakuOriginalTitle = danmakuOriginalTitle,
            danmakuSeasonName = danmakuSeasonName,
        )
        _controller.value = ctrl
        updateState { it.copy(loading = false) }
    }

    /** 播完或中断停止后即时同步本地状态，返回详情页/选集立即可见准确已看与续播进度。 */
    private fun updateItemProgressLocally(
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
            val nextResume = if (watched) {
                cur.resumeItems.filterNot { it.id == item.id }
            } else {
                cur.resumeItems.map(mark)
            }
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
            } else {
                cur.currentItem?.let(mark)
            }
            val nextPreview = if (matchesCurrentSeries && cur.currentItem?.type == ItemType.SERIES && activeEp != null) {
                val prev = cur.detailsPreviewEpisode
                if (prev != null && prev.id == activeEp.id && activeEp.mediaVersions.isEmpty()) {
                    activeEp.copy(mediaVersions = prev.mediaVersions)
                } else activeEp
            } else {
                cur.detailsPreviewEpisode?.let(mark)
            }
            cur.copy(
                currentItem = nextCurrentItem,
                items = if (updateHome) cur.items.map(mark) else cur.items,
                librarySections = if (updateHome) cur.librarySections.map { sec ->
                    sec.copy(items = sec.items.map(mark))
                } else cur.librarySections,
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

/** 首次进入播放器前仅在堆占用达到压力红线时按需清理 Coil 内存海报缓存，避免冷启动提前初始化或切集/切版闪烁。 */
internal const val IMAGE_CACHE_TRIM_USED_RATIO: Double = 0.60
internal const val IMAGE_CACHE_TRIM_MIN_FREE_BYTES: Long = 96L * 1024L * 1024L
internal const val STARTUP_BACKGROUND_DEFER_MS: Long = 1_500L

/**
 * 接线起播初始弹幕加载：开启自动加载时先延后到首帧/起播窗口后执行；
 * 若用户在 0–1.5s 延后窗口内主动关闭弹幕，则重新挂回按需加载回调，确保后续再次开启弹幕时自动加载。
 */
internal fun armInitialDanmakuLoad(
    ctrl: PlayerController,
    autoEnabled: Boolean,
    scope: CoroutineScope,
    awaitWindow: suspend () -> Boolean,
    load: () -> Unit,
): Job? {
    var scheduledJob: Job? = null
    ctrl.configureInitialDanmaku(autoEnabled) {
        if (autoEnabled) {
            scheduledJob = scope.launch {
                if (!awaitWindow()) return@launch
                if (ctrl.danmakuState != DanmakuLoadState()) return@launch
                if (!ctrl.isDanmakuEnabled()) {
                    ctrl.configureInitialDanmaku(false, load)
                    return@launch
                }
                load()
            }
        } else {
            load()
        }
    }
    return scheduledJob
}

internal fun shouldTrimImageMemoryCacheOnPlaybackStart(
    usedHeapBytes: Long,
    maxHeapBytes: Long,
): Boolean {
    if (maxHeapBytes <= 0L) return false
    val clampedUsed = usedHeapBytes.coerceIn(0L, maxHeapBytes)
    val remaining = maxHeapBytes - clampedUsed
    return remaining < IMAGE_CACHE_TRIM_MIN_FREE_BYTES ||
        clampedUsed.toDouble() / maxHeapBytes.toDouble() >= IMAGE_CACHE_TRIM_USED_RATIO
}

private fun isJvmHeapPressuredForImageTrim(): Boolean {
    val rt = Runtime.getRuntime()
    val maxHeap = rt.maxMemory()
    val usedHeap = (rt.totalMemory() - rt.freeMemory()).coerceAtLeast(0L)
    return shouldTrimImageMemoryCacheOnPlaybackStart(usedHeap, maxHeap)
}

private fun clearCoilMemoryCache(context: Application) {
    runCatching {
        coil3.SingletonImageLoader.get(context).memoryCache?.clear()
    }
}
