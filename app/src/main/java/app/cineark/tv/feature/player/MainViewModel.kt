package app.cineark.tv.feature.player

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.cineark.tv.BuildConfig
import app.cineark.tv.app.CineArkApplication
import app.cineark.tv.core.data.cache.BoundedLruMap
import app.cineark.tv.core.data.cache.CachePolicy
import app.cineark.tv.core.data.cache.CacheStorageManager
import app.cineark.tv.core.data.cache.CachedHome
import app.cineark.tv.core.data.cache.LibraryCache
import app.cineark.tv.core.data.cache.TimedValue
import app.cineark.tv.core.data.home.ChartMediaType
import app.cineark.tv.core.data.home.ChartSource
import app.cineark.tv.core.data.home.ChartWork
import app.cineark.tv.core.data.home.HomeChartRow
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.danmaku.DanmakuRepository
import app.cineark.tv.core.player.db.IntroManualMark
import app.cineark.tv.core.player.db.buildIntroMarkScopeKey
import app.cineark.tv.feature.intro.ChapterIntroParser
import app.cineark.tv.feature.intro.IntroLookupRequest
import app.cineark.tv.feature.intro.IntroRepository
import app.cineark.tv.feature.metadata.AggregatedMetadata
import app.cineark.tv.feature.metadata.CastMember
import app.cineark.tv.feature.metadata.ExternalIds
import app.cineark.tv.feature.metadata.Ratings
import app.cineark.tv.core.startup.ServerDiscoveryInitializer
import app.cineark.tv.feature.metadata.providers.ExternalVideoProvider
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.LibraryPage
import app.cineark.tv.feature.server.MediaAudioTrack
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.MediaVersion
import app.cineark.tv.feature.server.PlaySource
import app.cineark.tv.feature.update.GithubReleaseUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.launch

/** 跨服务器搜索分组结果（携带所属服务器以便跨服直开详情与播放）。 */
@Immutable
data class CrossServerSearchGroup(
    val server: MediaServer,
    val items: List<LibraryItem>,
)

/** 详情页「搜索其它版本」候选条目（跨服务器同源匹配结果）。 */
@Immutable
data class CrossServerVersionCandidate(
    val key: String,
    val server: MediaServer,
    val item: LibraryItem,
    val version: MediaVersion? = null,
    val serverLabel: String,
    val displayName: String,
    val resolutionSpec: String,
    val detailSpec: String,
)

/** 演员/演职员详情页状态。 */
@Immutable
data class PersonDetailsState(
    val member: CastMember,
    val biography: String? = null,
    val birthDate: String? = null,
    val deathDate: String? = null,
    val birthPlace: String? = null,
    val works: List<LibraryItem> = emptyList(),
    val episodes: List<LibraryItem> = emptyList(),
    val tmdbCredits: List<ChartWork> = emptyList(),
    val loading: Boolean = false,
    val server: MediaServer? = null,
)

/** 主界面状态。 */
@Immutable
data class MainUiState(
    val servers: List<MediaServer> = emptyList(),
    val serversLoaded: Boolean = false,
    val activeServer: MediaServer? = null,
    val items: List<LibraryItem> = emptyList(),
    val currentItem: LibraryItem? = null,
    val currentItemFavoriteOverride: Boolean? = null,
    val itemFavoriteOverrides: Map<String, Boolean> = emptyMap(),
    val metadata: AggregatedMetadata? = null,
    val loading: Boolean = false,
    val searchLoading: Boolean = false,
    val lastSearchQuery: String = "",
    val error: String? = null,
    val searchResults: List<app.cineark.tv.feature.metadata.providers.TmdbProvider.SearchHit> = emptyList(),
    val serverSearchResults: List<LibraryItem> = emptyList(),
    val crossServerSearchGroups: List<CrossServerSearchGroup> = emptyList(),
    val favorites: List<LibraryItem> = emptyList(),
    val seasons: List<LibraryItem> = emptyList(),
    val episodes: List<LibraryItem> = emptyList(),
    val selectedSeasonId: String? = null,
    val lastPlayedEpisodeId: String? = null,
    val detailsPreviewEpisode: LibraryItem? = null,
    val detailsNotice: Pair<Int, String>? = null,
    val externalVideos: List<app.cineark.tv.feature.metadata.providers.ExternalVideoProvider.ExternalVideo> = emptyList(),
    val updateStatus: String? = null,
    val availableUpdateTag: String? = null,
    val cacheStatus: String? = null,
    val tmdbTestStatus: String? = null,
    val backupStatus: String? = null,
    val resumeItems: List<LibraryItem> = emptyList(),
    val heroItems: List<LibraryItem> = emptyList(),
    val heroMetadata: AggregatedMetadata? = null,
    val heroTrailerUrl: String? = null,
    val homeCharts: List<HomeChartRow> = emptyList(),
    val libraryViews: List<app.cineark.tv.feature.server.MediaLibraryView> = emptyList(),
    val librarySections: List<app.cineark.tv.feature.server.HomeLibrarySection> = emptyList(),
    val libraryViewItems: List<LibraryItem>? = null,
    val libraryTotalCount: Int = 0,
    val libraryHasMore: Boolean = false,
    val libraryLoadingMore: Boolean = false,
    val similarItems: List<LibraryItem> = emptyList(),
    val crossServerVersions: List<CrossServerVersionCandidate> = emptyList(),
    val crossServerSearching: Boolean = false,
    val crossServerServerCount: Int = 0,
    val personDetails: PersonDetailsState? = null,
    val avatarCatalog: List<app.cineark.tv.core.auth.model.AccountLibraryIcon> = emptyList(),
    val avatarCatalogLoading: Boolean = false,
    val avatarCatalogError: String? = null,
)

/** 切换时只继承与账号无关的设置和公共榜单，避免无缓存或离线时显示上一账号的媒体。 */
internal fun MainUiState.forAccount(server: MediaServer?) = MainUiState(
    servers = servers,
    serversLoaded = true,
    activeServer = server,
    loading = server != null,
    homeCharts = homeCharts,
    backupStatus = backupStatus,
    cacheStatus = cacheStatus,
    updateStatus = updateStatus,
    availableUpdateTag = availableUpdateTag,
    tmdbTestStatus = tmdbTestStatus,
    avatarCatalog = avatarCatalog,
    avatarCatalogLoading = avatarCatalogLoading,
    avatarCatalogError = avatarCatalogError,
)

/** 播放结束后的下一步动作：自动连播下一集或退出回到详情页。 */
internal enum class PlaybackEndedAction { AUTO_PLAY_NEXT, EXIT_TO_DETAILS }

/** 纯函数：根据当前播放条目 ID、同季分集列表及是否取消连播，判定播完动作。 */
internal fun resolvePlaybackEndedAction(
    currentItemId: String,
    episodes: List<LibraryItem>,
    suppressedItemId: String?,
): Pair<PlaybackEndedAction, LibraryItem?> {
    if (suppressedItemId == currentItemId) return PlaybackEndedAction.EXIT_TO_DETAILS to null
    val idx = episodes.indexOfFirst { it.id == currentItemId }
    if (idx >= 0 && idx + 1 < episodes.size) {
        return PlaybackEndedAction.AUTO_PLAY_NEXT to episodes[idx + 1]
    }
    return PlaybackEndedAction.EXIT_TO_DETAILS to null
}

/** 一次播放会话。 */
@Immutable
data class PlayerSession(
    val item: LibraryItem,
    val activeVersionId: String? = null,
    val playSource: PlaySource? = null,
    val server: MediaServer? = null,
    val setupError: String? = null,
)

/**
 * 主 ViewModel：由 MainActivity 持有，串联服务器、元数据、片头跳过、播放与弹幕状态。
 */
class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val graph = (app as CineArkApplication).graph
    val httpClient: okhttp3.OkHttpClient get() = graph.httpClient
    private val danmakuRepo get() = graph.danmakuRepository
    private val introRepo get() = graph.introRepository
    val settingsStore get() = graph.settingsStore
    val discovered = androidx.startup.AppInitializer.getInstance(app)
        .initializeComponent(ServerDiscoveryInitializer::class.java).found

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()
    private val _heroMetadata = MutableStateFlow<AggregatedMetadata?>(null)
    val heroMetadata: StateFlow<AggregatedMetadata?> = _heroMetadata.asStateFlow()
    private val _heroTrailerUrl = MutableStateFlow<String?>(null)
    val heroTrailerUrl: StateFlow<String?> = _heroTrailerUrl.asStateFlow()

    private val _currentSession = MutableStateFlow<PlayerSession?>(null)
    val currentSession: StateFlow<PlayerSession?> = _currentSession.asStateFlow()

    private val _controller = MutableStateFlow<PlayerController?>(null)
    val controller: StateFlow<PlayerController?> = _controller.asStateFlow()
    private val windowFocusTracker = WindowFocusPlaybackTracker()
    private var autoNextSuppressedItemId: String? = null
    private val mediaPrefetcher by lazy { MediaPrefetcher(graph.httpClient) }
    private var homeJob: Job? = null
    private var episodesJob: Job? = null
    private var libraryPageJob: Job? = null
    private var accountEpoch = 0L
    private var playbackJob: Job? = null
    private var searchJob: Job? = null
    private var prefetchJob: Job? = null
    private var chartsJob: Job? = null
    private var heroFocusJob: Job? = null
    private var personJob: Job? = null
    private var detailJob: Job? = null
    private var crossServerVersionJob: Job? = null
    private var updateJob: Job? = null
    private var detailsNoticeTick = 0
    private var currentHeroFocusId: String? = null
    private var currentDetailServer: MediaServer? = null
    private val detailBackStack = ArrayDeque<DetailSnapshot>()
    private val personBackStack = ArrayDeque<PersonDetailsState>()

    private data class DetailSnapshot(
        val detailServer: MediaServer?,
        val currentItem: LibraryItem?,
        val currentItemFavoriteOverride: Boolean?,
        val metadata: AggregatedMetadata?,
        val similarItems: List<LibraryItem>,
        val seasons: List<LibraryItem>,
        val episodes: List<LibraryItem>,
        val selectedSeasonId: String?,
        val lastPlayedEpisodeId: String? = null,
        val detailsPreviewEpisode: LibraryItem?,
        val externalVideos: List<app.cineark.tv.feature.metadata.providers.ExternalVideoProvider.ExternalVideo>,
    )

    /** 压入当前详情页快照（从详情跳转相似影片/演员作品前调用）。 */
    fun pushDetailSnapshot() {
        val st = _uiState.value
        if (st.currentItem == null && st.metadata == null) return
        detailBackStack.addLast(
            DetailSnapshot(
                detailServer = currentDetailServer,
                currentItem = st.currentItem,
                currentItemFavoriteOverride = st.currentItemFavoriteOverride,
                metadata = st.metadata,
                similarItems = st.similarItems,
                seasons = st.seasons,
                episodes = st.episodes,
                selectedSeasonId = st.selectedSeasonId,
                lastPlayedEpisodeId = st.lastPlayedEpisodeId,
                detailsPreviewEpisode = st.detailsPreviewEpisode,
                externalVideos = st.externalVideos,
            ),
        )
    }

    /** 弹出并恢复上一级详情页快照；栈空返回 false。 */
    fun popDetailSnapshot(): Boolean {
        detailJob?.cancel()
        val snap = detailBackStack.removeLastOrNull() ?: return false
        currentDetailServer = snap.detailServer
        _uiState.value = _uiState.value.copy(
            currentItem = snap.currentItem,
            currentItemFavoriteOverride = snap.currentItemFavoriteOverride,
            metadata = snap.metadata,
            similarItems = snap.similarItems,
            seasons = snap.seasons,
            episodes = snap.episodes,
            selectedSeasonId = snap.selectedSeasonId,
            lastPlayedEpisodeId = snap.lastPlayedEpisodeId,
            detailsPreviewEpisode = snap.detailsPreviewEpisode,
            externalVideos = snap.externalVideos,
            crossServerVersions = emptyList(),
            crossServerSearching = false,
            crossServerServerCount = 0,
            loading = false,
            error = null,
        )
        return true
    }

    /** 压入当前演职员页快照（避免二级人物跳转丢失上级状态）。 */
    fun pushPersonSnapshot() {
        val cur = _uiState.value.personDetails ?: return
        personBackStack.addLast(cur)
    }

    /** 弹出并恢复上一级演职员页快照；栈空返回 false。 */
    fun popPersonSnapshot(): Boolean {
        personJob?.cancel()
        val snap = personBackStack.removeLastOrNull() ?: return false
        _uiState.value = _uiState.value.copy(personDetails = snap)
        return true
    }

    /** 清空详情与演职员快照栈（resetTo / 切换账号时调用）。 */
    fun clearNavigationSnapshots() {
        detailJob?.cancel()
        personJob?.cancel()
        detailBackStack.clear()
        personBackStack.clear()
    }

    /** 取消进行中的详情加载任务（从详情返回上一页时防旧请求回写覆盖）。 */
    fun cancelPendingDetailLoad() {
        detailJob?.cancel()
    }

    /** 若「继续观看」里的单集自身无评分，则从已加载的剧集/栏目列表中按 seriesId 继承剧集评分。 */
    private fun enrichResumeRatings(
        resume: List<LibraryItem>,
        poolItems: List<LibraryItem>,
        sections: List<app.cineark.tv.feature.server.HomeLibrarySection>,
    ): List<LibraryItem> {
        if (resume.isEmpty()) return resume
        val seriesRatingMap = HashMap<String, Pair<Double?, Int?>>()
        fun collect(item: LibraryItem) {
            if (item.type == ItemType.SERIES && (item.communityRating != null || item.criticRating != null)) {
                seriesRatingMap.putIfAbsent(item.id, item.communityRating to item.criticRating)
            }
        }
        poolItems.forEach(::collect)
        sections.forEach { sec -> sec.items.forEach(::collect) }
        return resume.map { ep ->
            if (ep.type == ItemType.EPISODE && (ep.communityRating == null || ep.criticRating == null)) {
                val sid = ep.seriesId
                val inherited = if (!sid.isNullOrBlank()) seriesRatingMap[sid] else null
                if (inherited != null) {
                    ep.copy(
                        communityRating = ep.communityRating ?: inherited.first,
                        criticRating = ep.criticRating ?: inherited.second,
                    )
                } else ep
            } else ep
        }
    }

    private fun mergeLibraryItemPreservingExisting(base: LibraryItem, fresh: LibraryItem): LibraryItem =
        Companion.mergeLibraryItemPreservingExisting(base, fresh)
    private val playbackReportScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val heroMetaCache = BoundedLruMap<String, AggregatedMetadata>(100)
    private val heroTrailerCache = BoundedLruMap<String, TimedValue<String>>(64)
    private val cacheMetaPrefs by lazy {
        getApplication<Application>().getSharedPreferences("cineark_cache_meta", android.content.Context.MODE_PRIVATE)
    }

    /** 一次性导航事件（深链播放就绪后请求跳到 Player 页）。 */
    private val _navigateToPlayer = MutableStateFlow(0)
    val navigateToPlayer: StateFlow<Int> = _navigateToPlayer.asStateFlow()

    /** 一次性事件（播放结束且无下一集可连播时通知退出播放页回到详情页）。 */
    private val _playbackCompleted = MutableStateFlow(0)
    val playbackCompleted: StateFlow<Int> = _playbackCompleted.asStateFlow()

    init {
        viewModelScope.launch {
            val st = settingsStore.state.value
            val ctx = getApplication<Application>()
            // 单次 IO 读取账号列表与首服首页缓存，原子化落定首屏路由与每日推荐 Hero，彻底消除闪烁登录页。
            val startupEpoch = accountEpoch
            val (servers, cached) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val srvs = graph.serverRepository.servers()
                val firstCache = srvs.firstOrNull()?.let { LibraryCache.read(ctx, it.id) }
                srvs to firstCache
            }
            if (startupEpoch != accountEpoch) return@launch
            val active = servers.firstOrNull()
            if (active != null && cached != null && cached.items.isNotEmpty()) {
                val cachedHero = buildDailyHeroItems(cached.items, st.homeRecFilter, cached.librarySections)
                _uiState.value = _uiState.value.copy(
                    servers = servers,
                    serversLoaded = true,
                    activeServer = active,
                    items = cached.items,
                    heroItems = cachedHero,
                    resumeItems = cached.resumeItems,
                    libraryViews = cached.libraryViews,
                    librarySections = cached.librarySections,
                    loading = false,
                    error = null,
                    libraryViewItems = null,
                )
                if (!st.hideHomeRecommendations) {
                    cachedHero.firstOrNull()?.let { onHeroItemFocused(it) }
                }
            } else if (active != null) {
                _uiState.value = _uiState.value.copy(
                    servers = servers,
                    serversLoaded = true,
                    activeServer = active,
                    loading = true,
                    error = null,
                )
            } else {
                _uiState.value = _uiState.value.copy(
                    servers = emptyList(),
                    serversLoaded = true,
                )
            }
            // 后台静默同步所有账号的真实用户名、服务器名与头像（不阻塞首页渲染）。
            launch { syncAllAccountProfiles(servers) }
            // 首页公共榜单（TMDB / 豆瓣）：不依赖服务器列表，按设置项开关并行拉取。
            if (st.homeRankings) {
                loadHomeCharts()
            }
            // 冷启动后台静默刷新首页最新数据（已提前加载过缓存则跳过重复读盘）。
            if (active != null) {
                loadServerHome(active, skipCacheRead = true)
            }
            // 启动后延迟 15s 清理过期缓存与已删除账号遗留的孤儿文件（不抢占首屏 IO 与带宽）。
            launch(Dispatchers.IO) {
                delay(15_000)
                // 在清理时重新读账号，保留查询开始后刚写入的快照。
                val snapshotTime = System.currentTimeMillis()
                val liveServers = runCatching { graph.serverRepository.servers() }.getOrNull() ?: return@launch
                CacheStorageManager.pruneAll(
                    ctx = ctx,
                    metadataDao = graph.metadataCacheDao,
                    danmakuCache = graph.danmakuDiskCache,
                    bifCache = graph.bifDiskCache,
                    validServerIds = liveServers.map { it.id }.toSet(),
                    nowMs = snapshotTime,
                )
            }
            // 启动后延迟静默检查 GitHub Releases 最新正式版（12 小时节流，避免每次冷启动重复请求）。
            if (st.autoCheckUpdate && GithubReleaseUpdater.isConfigured()) {
                launch {
                    delay(4_000)
                    val nowMs = System.currentTimeMillis()
                    val lastCheckMs = cacheMetaPrefs.getLong(KEY_LAST_AUTO_UPDATE_CHECK_MS, 0L)
                    if (nowMs - lastCheckMs < CachePolicy.AUTO_UPDATE_CHECK_INTERVAL_MS) {
                        return@launch
                    }
                    cacheMetaPrefs.edit().putLong(KEY_LAST_AUTO_UPDATE_CHECK_MS, nowMs).apply()
                    val rel = runCatching {
                        GithubReleaseUpdater.latestRelease(http = graph.httpClient)
                    }.getOrNull()
                    if (rel != null &&
                        GithubReleaseUpdater.isNewerVersion(
                            rel.tag,
                            BuildConfig.VERSION_NAME,
                        ) &&
                        _uiState.value.updateStatus == null
                    ) {
                        _uiState.value = _uiState.value.copy(
                            updateStatus = "发现新版本 ${rel.tag}（点击下载安装）",
                            availableUpdateTag = rel.tag,
                        )
                    }
                }
            }
        }
        // 监听设置项变动（隐藏首页推荐、首页推荐过滤、首页影视榜单、TMDB Key、元数据语言）实时联动业务状态。
        viewModelScope.launch {
            val initial = settingsStore.state.value
            var lastRecFilter = initial.homeRecFilter
            var lastHideHero = initial.hideHomeRecommendations
            var lastChartsKey = Triple(initial.homeRankings, initial.tmdbApiKey.trim(), initial.preferredMetadataLang)
            var lastRatingSources = initial.ratingSources
            settingsStore.state.collect { st ->
                val ratingSourcesChanged = st.ratingSources != lastRatingSources
                if (ratingSourcesChanged) {
                    lastRatingSources = st.ratingSources
                    heroMetaCache.clear()
                    val curHeroId = currentHeroFocusId
                    val curHero = _uiState.value.heroItems.firstOrNull { it.id == curHeroId }
                        ?: _uiState.value.heroItems.firstOrNull()
                    if (!st.hideHomeRecommendations && curHero != null) {
                        onHeroItemFocused(curHero)
                    }
                }
                val filterChanged = st.homeRecFilter != lastRecFilter
                val hideChanged = st.hideHomeRecommendations != lastHideHero
                if (filterChanged || hideChanged) {
                    lastRecFilter = st.homeRecFilter
                    lastHideHero = st.hideHomeRecommendations
                    val pool = _uiState.value.items
                    if (pool.isNotEmpty()) {
                        val nextHero = buildDailyHeroItems(pool, st.homeRecFilter, _uiState.value.librarySections)
                        _uiState.value = _uiState.value.copy(heroItems = nextHero)
                        if (st.hideHomeRecommendations) {
                            heroFocusJob?.cancel()
                            _heroTrailerUrl.value = null
                        } else if (filterChanged || _heroMetadata.value == null) {
                            nextHero.firstOrNull()?.let { onHeroItemFocused(it) }
                        }
                    }
                }
                val chartsKey = Triple(st.homeRankings, st.tmdbApiKey.trim(), st.preferredMetadataLang)
                if (chartsKey != lastChartsKey) {
                    lastChartsKey = chartsKey
                    if (!st.homeRankings) {
                        chartsJob?.cancel()
                        _uiState.value = _uiState.value.copy(homeCharts = emptyList())
                    } else {
                        loadHomeCharts(forceRefresh = true)
                    }
                }
            }
        }
    }

    private fun detailServer(): MediaServer? = currentDetailServer ?: _uiState.value.activeServer

    /** 拉取首页 TMDB / 豆瓣公共影视榜单（SWR：先秒出硬过期内缓存，仅后台静默刷新软过期榜单）。 */
    fun loadHomeCharts(forceRefresh: Boolean = false) {
        if (!settingsStore.state.value.homeRankings) {
            _uiState.value = _uiState.value.copy(homeCharts = emptyList())
            return
        }
        chartsJob?.cancel()
        chartsJob = viewModelScope.launch {
            if (!forceRefresh) {
                val swr = graph.homeChartsRepository.readCachedSnapshot()
                if (swr != null) {
                    _uiState.value = _uiState.value.copy(homeCharts = swr.rows)
                    if (swr.staleCharts.isEmpty()) return@launch
                }
            }
            val rows = runCatching { graph.homeChartsRepository.loadCharts(forceRefresh = forceRefresh) }
                .getOrDefault(emptyList())
            if (settingsStore.state.value.homeRankings && rows.isNotEmpty()) {
                _uiState.value = _uiState.value.copy(homeCharts = rows)
            }
        }
    }

    /** 静默从服务器同步用户名（User.Name）、服务器名（ServerName）与头像 tag。 */
    private suspend fun syncAllAccountProfiles(servers: List<MediaServer>) {
        var changed = false
        for (srv in servers) {
            if (srv.accessToken.isNullOrBlank() || srv.userId.isNullOrBlank()) continue
            val synced = runCatching { graph.serverRepository.syncAccountProfile(srv) }.getOrNull()
            if (synced != null && synced != srv) changed = true
        }
        if (changed) {
            val fresh = graph.serverRepository.servers()
            val curId = _uiState.value.activeServer?.id
            val freshActive = curId?.let { id -> fresh.firstOrNull { it.id == id } } ?: _uiState.value.activeServer
            _uiState.value = _uiState.value.copy(servers = fresh, activeServer = freshActive)
        }
    }

    /** 进入「谁在看」时按需刷新账号资料与头像。 */
    fun refreshAccountProfiles() {
        viewModelScope.launch {
            syncAllAccountProfiles(_uiState.value.servers)
        }
    }

    /** 拉取首页全量数据：媒体条目 + 专用续播列表（/Items/Resume）+ 2:1 媒体库视图（/Views）。 */
    private fun loadServerHome(server: MediaServer?, skipCacheRead: Boolean = false) {
        // 主线程先使所有旧请求失效。即使 A → B → A，也不能接受第一次 A 的结果。
        accountEpoch++
        homeJob?.cancel()
        val previous = _uiState.value
        val switched = server == null || previous.activeServer?.id != server.id ||
            previous.activeServer.userId != server.userId || previous.activeServer.baseUrl != server.baseUrl
        if (switched) {
            if (_currentSession.value != null || playbackJob?.isActive == true) stopPlayback()
            libraryReloadJob?.cancel()
            libraryPageJob?.cancel()
            episodesJob?.cancel()
            searchJob?.cancel()
            heroFocusJob?.cancel()
            crossServerVersionJob?.cancel()
            prefetchJob?.cancel()
            clearNavigationSnapshots()
            currentDetailServer = null
            currentHeroFocusId = null
            activeLibraryCacheViewId = null
            _heroMetadata.value = null
            _heroTrailerUrl.value = null
            heroMetaCache.clear()
            heroTrailerCache.clear()
            viewMemoryCache.clear()
            mediaPrefetcher.clear()
            _uiState.value = previous.forAccount(server)
        }
        if (server == null) return
        homeJob = viewModelScope.launch { fetchServerHome(server, skipCacheRead) }
    }

    private suspend fun fetchServerHome(server: MediaServer, skipCacheRead: Boolean) {
        val st = settingsStore.state.value
        val ctx = getApplication<Application>()
        if (!skipCacheRead) {
            // 冷启动秒开：先展示上次缓存的首页数据，再后台刷新（服务器响应慢时不再长时间空等）。
            val cached = LibraryCache.read(ctx, server.id)
            currentCoroutineContext().ensureActive()
            if (cached != null && cached.items.isNotEmpty()) {
                val cachedHero = buildDailyHeroItems(cached.items, st.homeRecFilter, cached.librarySections)
                _uiState.value = _uiState.value.copy(
                    activeServer = server,
                    items = cached.items,
                    heroItems = cachedHero,
                    resumeItems = cached.resumeItems,
                    libraryViews = cached.libraryViews,
                    librarySections = cached.librarySections,
                    loading = false,
                    error = null,
                    libraryViewItems = null,
                )
                if (!st.hideHomeRecommendations) {
                    cachedHero.firstOrNull()?.let { onHeroItemFocused(it) }
                }
            } else {
                _heroMetadata.value = null
                _heroTrailerUrl.value = null
                _uiState.value = _uiState.value.copy(
                    loading = true,
                    error = null,
                    activeServer = server,
                    heroItems = emptyList(),
                    librarySections = emptyList(),
                    libraryViewItems = null,
                )
            }
        } else if (_uiState.value.items.isEmpty()) {
            _uiState.value = _uiState.value.copy(loading = true, error = null, activeServer = server)
        }
        coroutineScope {
            // 四个请求互不依赖并行：电影 + 剧集（Series）各自拉最新 24 条（附带 Hero 简介/类型/评分/ProviderIds 字段）。
            val resumeDeferred = async { runCatching { graph.serverRepository.resumeItems(server, 20) }.getOrDefault(emptyList()) }
            val viewsDeferred = async { runCatching { graph.serverRepository.userViews(server) }.getOrDefault(emptyList()) }
            val moviesDeferred = async {
                runCatching {
                    graph.serverRepository.browse(
                        server,
                        limit = 24,
                        types = listOf(app.cineark.tv.feature.server.ItemType.MOVIE),
                        includeHeroFields = true,
                    )
                }
            }
            val seriesDeferred = async {
                runCatching {
                    graph.serverRepository.browse(
                        server,
                        limit = 24,
                        types = listOf(app.cineark.tv.feature.server.ItemType.SERIES),
                        includeHeroFields = true,
                    )
                }.getOrDefault(emptyList())
            }
            val moviesRes = moviesDeferred.await()
            val seriesList = seriesDeferred.await()
            ensureActive()
            val moviesList = moviesRes.getOrDefault(emptyList())
            val combined = (moviesList + seriesList).distinctBy { it.id }
            if (moviesRes.isSuccess || seriesList.isNotEmpty()) {
                val fallbackResume = combined
                    .filter { !it.userDataPlayed && (it.playbackPositionTicks ?: 0) > 0 }
                    .sortedByDescending { it.playbackPositionTicks ?: 0 }
                    .take(20)
                val dailyHero = buildDailyHeroItems(combined, settingsStore.state.value.homeRecFilter, _uiState.value.librarySections)
                _uiState.value = _uiState.value.copy(
                    items = combined,
                    heroItems = dailyHero,
                    loading = false,
                    error = null,
                )
                if (!settingsStore.state.value.hideHomeRecommendations) {
                    dailyHero.firstOrNull()?.let { onHeroItemFocused(it) }
                }
                val apiResume = resumeDeferred.await()
                val views = viewsDeferred.await()
                ensureActive()
                val resume = enrichResumeRatings(apiResume.ifEmpty { fallbackResume }, combined, _uiState.value.librarySections)
                _uiState.value = _uiState.value.copy(
                    resumeItems = resume,
                    libraryViews = views,
                )
                LibraryCache.write(
                    ctx,
                    server.id,
                    CachedHome(
                        items = combined,
                        resumeItems = resume,
                        libraryViews = views,
                        librarySections = _uiState.value.librarySections,
                    ),
                )
                // 按媒体库分类（/Views）分批并发拉取每个库的最新入库横栏，首屏 4 个秒出，其余分批补齐。
                if (views.isNotEmpty()) {
                    val sectionMap = java.util.concurrent.ConcurrentHashMap<String, app.cineark.tv.feature.server.HomeLibrarySection>()
                    for (batch in views.chunked(4)) {
                        if (_uiState.value.activeServer?.id != server.id) break
                        batch.map { view ->
                            async {
                                val fallbackTypes = when (view.collectionType?.lowercase()) {
                                    "movies" -> listOf(app.cineark.tv.feature.server.ItemType.MOVIE)
                                    "tvshows" -> listOf(app.cineark.tv.feature.server.ItemType.SERIES)
                                    else -> listOf(app.cineark.tv.feature.server.ItemType.MOVIE, app.cineark.tv.feature.server.ItemType.SERIES)
                                }
                                val latest = runCatching {
                                    graph.serverRepository.latestItems(server, parentId = view.id, limit = 14, fallbackTypes = fallbackTypes)
                                }.getOrDefault(emptyList())
                                if (latest.isNotEmpty()) {
                                    sectionMap[view.id] = app.cineark.tv.feature.server.HomeLibrarySection(view, latest)
                                }
                            }
                        }.awaitAll()
                        ensureActive()
                        val ordered = views.mapNotNull { sectionMap[it.id] }
                        if (_uiState.value.activeServer?.id == server.id && ordered.isNotEmpty()) {
                            _uiState.value = _uiState.value.copy(librarySections = ordered)
                        }
                    }
                    val finalSections = views.mapNotNull { sectionMap[it.id] }
                    if (_uiState.value.activeServer?.id == server.id && finalSections.isNotEmpty()) {
                        val curFilter = settingsStore.state.value.homeRecFilter
                        val refreshedHero = if (curFilter != "未设置") {
                            buildDailyHeroItems(combined, curFilter, finalSections)
                        } else {
                            _uiState.value.heroItems
                        }
                        _uiState.value = _uiState.value.copy(
                            librarySections = finalSections,
                            heroItems = refreshedHero,
                            resumeItems = enrichResumeRatings(_uiState.value.resumeItems, combined, finalSections),
                        )
                        LibraryCache.write(
                            ctx,
                            server.id,
                            CachedHome(
                                items = combined,
                                resumeItems = resume,
                                libraryViews = views,
                                librarySections = finalSections,
                            ),
                        )
                    }
                }
            } else {
                resumeDeferred.cancel()
                viewsDeferred.cancel()
                val e = moviesRes.exceptionOrNull()
                if (_uiState.value.items.isEmpty()) {
                    _uiState.value = _uiState.value.copy(loading = false, error = reportError("openServer", e ?: RuntimeException("browse failed")))
                }
            }
        }
    }

    /** 移除服务器账号（长按菜单「移除账号」）。 */
    fun removeServer(server: app.cineark.tv.feature.server.MediaServer) {
        viewModelScope.launch {
            runCatching { graph.serverRepository.removeByServerId(server.id) }
            val next = graph.serverRepository.servers()
            _uiState.value = _uiState.value.copy(servers = next)
            if (_uiState.value.activeServer?.id == server.id && next.none { it.id == server.id }) {
                loadServerHome(next.firstOrNull())
            }
        }
    }

    /** 加载已配置的在线头像图标库（编辑显示资料 → 图标库）。 */
    fun loadAccountIconCatalog(forceRefresh: Boolean = false) {
        if (_uiState.value.avatarCatalogLoading) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(avatarCatalogLoading = true, avatarCatalogError = null)
            runCatching { graph.accountIconCatalogRepository.loadCatalog(forceRefresh = forceRefresh) }
                .onSuccess { icons ->
                    _uiState.value = _uiState.value.copy(
                        avatarCatalog = icons,
                        avatarCatalogLoading = false,
                        avatarCatalogError = null,
                    )
                }
                .onFailure { e ->
                    _uiState.value = _uiState.value.copy(
                        avatarCatalogLoading = false,
                        avatarCatalogError = e.message ?: "图标库加载失败",
                    )
                }
        }
    }

    /** 更新账号显示资料（服务器显示名 + 用户昵称 + 头像覆盖）。 */
    fun updateAccountProfile(
        serverId: String,
        displayName: String,
        username: String,
        avatarOverride: app.cineark.tv.core.auth.model.AccountAvatar? = null,
        updateAvatar: Boolean = false,
    ) {
        viewModelScope.launch {
            val finalAvatar = if (updateAvatar && avatarOverride is app.cineark.tv.core.auth.model.AccountAvatar.Library) {
                graph.accountIconCatalogRepository.cacheLibraryAvatar(avatarOverride)
            } else {
                avatarOverride
            }
            val updated = runCatching {
                graph.serverRepository.updateProfile(
                    serverId = serverId,
                    displayName = displayName,
                    username = username,
                    avatarOverride = finalAvatar,
                    updateAvatar = updateAvatar,
                )
            }.getOrNull()
            val list = graph.serverRepository.servers()
            val active = if (_uiState.value.activeServer?.id == serverId && updated != null) updated else _uiState.value.activeServer
            _uiState.value = _uiState.value.copy(servers = list, activeServer = active)
        }
    }

    /** 更新服务器连接线路（直接修改 baseUrl）。 */
    fun updateAccountRoute(serverId: String, newBaseUrl: String) {
        viewModelScope.launch {
            val updated = runCatching {
                graph.serverRepository.updateBaseUrl(serverId, newBaseUrl)
            }.getOrNull()
            applyServerListUpdate(serverId, updated, reloadIfActive = true)
        }
    }

    /** 新增自定义服务器线路并切换为当前生效线路。 */
    fun addServerRoute(serverId: String, routeName: String, routeUrl: String) {
        viewModelScope.launch {
            val updated = runCatching {
                graph.serverRepository.addServerRoute(serverId, routeName, routeUrl, select = true)
            }.getOrNull()
            applyServerListUpdate(serverId, updated, reloadIfActive = true)
        }
    }

    /** 切换服务器线路（`routeUrl == null` 切回默认线路）。 */
    fun selectServerRoute(serverId: String, routeUrl: String?) {
        viewModelScope.launch {
            val updated = runCatching {
                graph.serverRepository.selectServerRoute(serverId, routeUrl)
            }.getOrNull()
            applyServerListUpdate(serverId, updated, reloadIfActive = true)
        }
    }

    /** 编辑自定义服务器线路。 */
    fun updateServerRoute(serverId: String, routeId: String, routeName: String, routeUrl: String) {
        viewModelScope.launch {
            val updated = runCatching {
                graph.serverRepository.updateServerRoute(serverId, routeId, routeName, routeUrl)
            }.getOrNull()
            applyServerListUpdate(serverId, updated, reloadIfActive = true)
        }
    }

    /** 删除自定义服务器线路。 */
    fun deleteServerRoute(serverId: String, routeId: String) {
        viewModelScope.launch {
            val updated = runCatching {
                graph.serverRepository.deleteServerRoute(serverId, routeId)
            }.getOrNull()
            applyServerListUpdate(serverId, updated, reloadIfActive = true)
        }
    }

    private suspend fun applyServerListUpdate(
        serverId: String,
        updated: MediaServer?,
        reloadIfActive: Boolean,
    ) {
        val list = graph.serverRepository.servers()
        val wasActive = _uiState.value.activeServer?.id == serverId
        val active = if (wasActive && updated != null) updated else _uiState.value.activeServer
        if (reloadIfActive && wasActive && updated != null) {
            _uiState.value = _uiState.value.copy(servers = list)
            loadServerHome(updated)
        } else {
            _uiState.value = _uiState.value.copy(servers = list, activeServer = active)
        }
    }

    /** 将账号置顶到「谁在看」列表首位。 */
    fun promoteAccount(serverId: String) {
        viewModelScope.launch {
            runCatching { graph.serverRepository.promoteToTop(serverId) }
            _uiState.value = _uiState.value.copy(servers = graph.serverRepository.servers())
        }
    }

    /** 统计当前本地缓存占用并刷新设置页展示。 */
    fun refreshCacheStatus() {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            val summary = runCatching {
                CacheStorageManager.measure(ctx, graph.danmakuDiskCache, graph.bifDiskCache).formatSummary()
            }.getOrNull()
            if (summary != null) {
                _uiState.value = _uiState.value.copy(cacheStatus = summary)
            }
        }
    }

    /** 彻底清除本地缓存（元数据、榜单、首页/视图快照、在线弹幕、BIF 缩略图与 Coil 图片缓存）。 */
    fun clearMediaCache() {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            mediaPrefetcher.clear()
            heroMetaCache.clear()
            heroTrailerCache.clear()
            viewMemoryCache.clear()
            runCatching {
                val before = CacheStorageManager.measure(ctx, graph.danmakuDiskCache, graph.bifDiskCache)
                CacheStorageManager.clearAll(
                    ctx = ctx,
                    metadataDao = graph.metadataCacheDao,
                    homeChartsRepo = graph.homeChartsRepository,
                    danmakuCache = graph.danmakuDiskCache,
                    bifCache = graph.bifDiskCache,
                )
                before.totalBytes
            }
                .onSuccess { freed ->
                    val label = if (freed >= 1024L) {
                        "已清理（释放 ${CacheStorageManager.formatBytes(freed)}）"
                    } else {
                        "已清除本地缓存"
                    }
                    _uiState.value = _uiState.value.copy(cacheStatus = label)
                }
                .onFailure { e -> _uiState.value = _uiState.value.copy(cacheStatus = "清除失败：${e.message}") }
        }
    }

    /** 导出账号与设置到本地备份文件。 */
    fun exportBackup() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(backupStatus = "正在导出备份…")
            runCatching { app.cineark.tv.core.data.backup.BackupManager.exportToDisk(getApplication(), graph.serverAccountDao) }
                .onSuccess { res ->
                    _uiState.value = _uiState.value.copy(
                        backupStatus = "已备份 ${res.accountCount} 个账号与 ${res.settingCount} 项设置 → ${res.filePath}",
                    )
                }
                .onFailure { e ->
                    _uiState.value = _uiState.value.copy(backupStatus = "导出失败：${e.message}")
                }
        }
    }

    /** 生成实时备份快照 JSON（供手机扫码下载即时生成）。 */
    suspend fun exportBackupSnapshotJson(): String {
        val (payload, res) = app.cineark.tv.core.data.backup.BackupManager.exportSnapshotJson(
            getApplication(),
            graph.serverAccountDao,
        )
        _uiState.value = _uiState.value.copy(
            backupStatus = "已生成 ${res.accountCount} 个账号与 ${res.settingCount} 项设置快照",
        )
        return payload
    }

    /** 确认恢复手机扫码上传的备份数据（仅在用户按下「确认覆盖」后写入数据库与设置）。 */
    suspend fun applyRestoredBackup(
        data: app.cineark.tv.core.data.backup.BackupManager.RestoreData,
        onSuccess: () -> Unit = {},
    ): Result<app.cineark.tv.core.data.backup.BackupManager.BackupResult> {
        return runCatching {
            val res = app.cineark.tv.core.data.backup.BackupManager.applyRestoreData(
                ctx = getApplication(),
                dao = graph.serverAccountDao,
                data = data,
                sourceLabel = "手机扫码上传",
            )
            settingsStore.reload()
            val servers = graph.serverRepository.servers()
            _uiState.value = _uiState.value.copy(
                servers = servers,
                backupStatus = "已恢复 ${res.accountCount} 个账号与 ${res.settingCount} 项设置",
            )
            val active = servers.firstOrNull()
            loadServerHome(active)
            onSuccess()
            res
        }.onFailure { e ->
            _uiState.value = _uiState.value.copy(
                backupStatus = "恢复失败：${e.message}",
                error = e.message,
            )
        }
    }

    /** 从本地备份文件恢复账号与设置，并立即刷新内存态与首页。 */
    fun restoreBackup(onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(backupStatus = "正在恢复备份…", error = null)
            runCatching { app.cineark.tv.core.data.backup.BackupManager.restoreFromDisk(getApplication(), graph.serverAccountDao) }
                .onSuccess { res ->
                    settingsStore.reload()
                    val servers = graph.serverRepository.servers()
                    _uiState.value = _uiState.value.copy(
                        servers = servers,
                        backupStatus = "已恢复 ${res.accountCount} 个账号与 ${res.settingCount} 项设置",
                    )
                    val active = servers.firstOrNull()
                    loadServerHome(active)
                    onSuccess()
                }
                .onFailure { e ->
                    _uiState.value = _uiState.value.copy(
                        backupStatus = "恢复失败：${e.message}",
                        error = e.message,
                    )
                }
        }
    }

    /** 测试 TMDB 连接（发一次轻量查询）。 */
    fun testTmdbConnection() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(tmdbTestStatus = "测试中…")
            val key = app.cineark.tv.core.di.AppGraph.resolveTmdbKey(
                settingsStore.state.value.tmdbApiKey,
                app.cineark.tv.BuildConfig.TMDB_API_KEY,
            )
            if (key.isBlank()) {
                _uiState.value = _uiState.value.copy(tmdbTestStatus = "未配置 API Key（当前走维基兜底）")
                return@launch
            }
            runCatching { graph.metadataRepository.search("Inception") }
                .onSuccess { hits ->
                    _uiState.value = _uiState.value.copy(
                        tmdbTestStatus = if (hits.isNotEmpty()) "连接成功（返回 ${hits.size} 条结果）" else "请求已返回但无匹配（请核对 Key）",
                    )
                }
                .onFailure { e ->
                    _uiState.value = _uiState.value.copy(tmdbTestStatus = "连接失败：${e.message}")
                }
        }
    }

    /** 载入收藏列表（首页「收藏」标签 / 收藏页）。 */
    fun loadFavorites() {
        val server = _uiState.value.activeServer ?: return
        val epoch = accountEpoch
        viewModelScope.launch {
            val fav = runCatching { graph.serverRepository.favorites(server) }.getOrNull() ?: return@launch
            if (epoch == accountEpoch) _uiState.value = _uiState.value.copy(favorites = fav)
        }
    }

    /** 收藏/取消收藏当前条目（详情页 ♡ 按钮）；成功后刷新收藏列表。 */
    fun toggleFavorite(onResult: (Boolean) -> Unit = {}) {
        val item = _uiState.value.currentItem ?: return
        toggleItemFavorite(item, onResult)
    }

    private fun emitDetailsNotice(message: String) {
        detailsNoticeTick += 1
        _uiState.value = _uiState.value.copy(detailsNotice = detailsNoticeTick to message)
    }

    /** 消费已展示的详情页一次性提示，防止切入其它剧集详情页时重复弹出。 */
    fun consumeDetailsNotice(tick: Int) {
        if (_uiState.value.detailsNotice?.first == tick) {
            _uiState.value = _uiState.value.copy(detailsNotice = null)
        }
    }

    /** 收藏/取消收藏任意条目（详情页主体或选集长按菜单）；同步服务器并刷新状态。 */
    fun toggleItemFavorite(item: LibraryItem, onResult: (Boolean) -> Unit = {}) {
        val server = detailServer() ?: return
        viewModelScope.launch {
            val epoch = accountEpoch
            val isActive = server.id == _uiState.value.activeServer?.id
            val already = _uiState.value.itemFavoriteOverrides[item.id]
                ?: (if (item.id == _uiState.value.currentItem?.id) _uiState.value.currentItemFavoriteOverride else null)
                ?: (item.userDataFavorite || _uiState.value.favorites.any { it.id == item.id })
            val nextFav = !already
            val ok = runCatching { graph.serverRepository.setFavorite(server, item.id, nextFav) }.getOrDefault(false)
            if (epoch != accountEpoch) return@launch
            if (ok) {
                val updated = item.copy(userDataFavorite = nextFav)
                val nextMap = _uiState.value.itemFavoriteOverrides.toMutableMap().apply {
                    put(item.id, nextFav)
                }
                _uiState.value = _uiState.value.copy(
                    currentItem = if (_uiState.value.currentItem?.id == item.id) updated else _uiState.value.currentItem,
                    items = if (isActive) _uiState.value.items.map { if (it.id == item.id) it.copy(userDataFavorite = nextFav) else it } else _uiState.value.items,
                    episodes = _uiState.value.episodes.map { if (it.id == item.id) it.copy(userDataFavorite = nextFav) else it },
                    detailsPreviewEpisode = _uiState.value.detailsPreviewEpisode?.let { prev ->
                        if (prev.id == item.id) prev.copy(userDataFavorite = nextFav) else prev
                    },
                    itemFavoriteOverrides = nextMap,
                    currentItemFavoriteOverride = if (item.id == _uiState.value.currentItem?.id) {
                        nextFav
                    } else {
                        _uiState.value.currentItemFavoriteOverride
                    },
                )
                if (isActive) loadFavorites()
                if (shouldEmitDetailsNoticeForItem(item, _uiState.value.currentItem)) {
                    emitDetailsNotice(if (nextFav) "已加入收藏" else "已取消收藏")
                }
            } else {
                if (shouldEmitDetailsNoticeForItem(item, _uiState.value.currentItem)) {
                    emitDetailsNotice("收藏操作失败，请稍后重试")
                }
            }
            onResult(ok)
        }
    }

    /** 详情页：载入剧集的季列表（series 类型条目）并默认选第一季。 */
    fun loadSeasons(seriesId: String) {
        val cur = _uiState.value
        if (cur.currentItem?.id == seriesId && cur.seasons.isNotEmpty() && cur.episodes.isNotEmpty()) {
            return
        }
        val server = detailServer() ?: return
        viewModelScope.launch {
            val epoch = accountEpoch
            val list = runCatching { graph.serverRepository.seasons(server, seriesId) }.getOrDefault(emptyList())
            if (epoch != accountEpoch || detailServer()?.id != server.id || _uiState.value.currentItem?.id != seriesId) return@launch
            val first = list.firstOrNull()
            _uiState.value = _uiState.value.copy(seasons = list, selectedSeasonId = first?.id)
            if (first != null) loadEpisodes(first.id, seriesId)
        }
    }

    /** 详情页/播放页抽屉：切换季并载入该季集列表。 */
    fun selectSeason(seasonId: String) {
        _uiState.value = _uiState.value.copy(selectedSeasonId = seasonId)
        val cur = _uiState.value.currentItem
        val seriesId = cur?.seriesId
            ?: _currentSession.value?.item?.seriesId
            ?: cur?.id?.takeIf { cur.type == ItemType.SERIES }
        loadEpisodes(seasonId, seriesId)
    }

    /** 将服务端分集列表与本地 Room 续播进度及内存非零进度合并，避免短时观看被服务端 MinResumeDuration 清零。 */
    private suspend fun mergeEpisodesWithLocalPositions(
        serverId: String,
        serverEpisodes: List<LibraryItem>,
    ): Pair<List<LibraryItem>, String?> {
        if (serverEpisodes.isEmpty()) return emptyList<LibraryItem>() to null
        val posMap = buildMap<String, app.cineark.tv.core.player.db.PlaybackPosition> {
            serverEpisodes.map { it.id }.distinct().chunked(500).forEach { batch ->
                runCatching { graph.playbackPositionDao.getByIds(serverId, batch) }
                    .getOrDefault(emptyList())
                    .forEach { put(it.itemId, it) }
            }
        }
        val memMap = _uiState.value.episodes.associateBy { it.id }
        val merged = serverEpisodes.map { srvEp ->
            val withDb = mergeLocalPlaybackProgress(srvEp, posMap[srvEp.id])
            val memEp = memMap[srvEp.id]
            if (!withDb.userDataPlayed &&
                (withDb.playbackPositionTicks ?: 0L) <= 0L &&
                memEp != null &&
                !memEp.userDataPlayed &&
                (memEp.playbackPositionTicks ?: 0L) > 0L
            ) {
                withDb.copy(
                    playbackPositionTicks = memEp.playbackPositionTicks,
                    runTicks = withDb.runTicks ?: memEp.runTicks,
                )
            } else {
                withDb
            }
        }
        return merged to inferLatestLocalEpisodeId(merged, posMap)
    }

    /** 详情页：载入某季集列表，并为整部剧详情页自动解析待播集的片源与音轨信息。 */
    private fun loadEpisodes(seasonId: String, seriesId: String? = null) {
        val server = detailServer() ?: return
        episodesJob?.cancel()
        episodesJob = viewModelScope.launch {
            val list = runCatching { graph.serverRepository.episodes(server, seasonId, seriesId) }.getOrDefault(emptyList())
            val (mergedList, inferredLastPlayedId) = mergeEpisodesWithLocalPositions(server.id, list)
            ensureActive()
            val effectiveLastPlayedId = _uiState.value.lastPlayedEpisodeId ?: inferredLastPlayedId
            _uiState.value = _uiState.value.copy(
                episodes = mergedList,
                lastPlayedEpisodeId = effectiveLastPlayedId,
            )
            val cur = _uiState.value.currentItem
            if (cur?.type == ItemType.SERIES && mergedList.isNotEmpty()) {
                val candidate = resolveCurrentWatchingEpisode(mergedList, cur, effectiveLastPlayedId)
                if (candidate != null) {
                    val detailed = if (candidate.mediaVersions.isEmpty() || candidate.mediaVersions.all { it.audioTracks.isEmpty() }) {
                        val fetched = runCatching { graph.serverRepository.itemDetail(server, candidate.id) }.getOrNull()
                        if (fetched != null &&
                            !fetched.userDataPlayed &&
                            (fetched.playbackPositionTicks ?: 0L) <= 0L &&
                            (candidate.playbackPositionTicks ?: 0L) > 0L
                        ) {
                            fetched.copy(playbackPositionTicks = candidate.playbackPositionTicks)
                        } else {
                            fetched ?: candidate
                        }
                    } else candidate
                    ensureActive()
                    if (_uiState.value.currentItem?.id == cur.id) {
                        _uiState.value = _uiState.value.copy(detailsPreviewEpisode = detailed)
                    }
                }
            }
        }
    }

    private fun reportError(action: String, e: Throwable): String {
        android.util.Log.e("CineArkVM", "$action failed", e)
        return e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
    }

    /** 添加服务器账号（先存未登录占位，登录在 loginServer 完成）。 */
    fun addServer(name: String, baseUrl: String, type: app.cineark.tv.core.auth.store.db.ServerType, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(error = null)
            runCatching {
                val serverId = "srv-${System.currentTimeMillis()}"
                graph.serverRepository.addServer(
                    app.cineark.tv.core.auth.store.db.ServerAccount(
                        serverId = serverId,
                        userId = "",
                        name = name.ifBlank { baseUrl },
                        baseUrl = baseUrl.trimEnd('/'),
                        accessToken = "",
                        type = type,
                    )
                )
                _uiState.value = _uiState.value.copy(servers = graph.serverRepository.servers())
            }.onSuccess { onDone() }
             .onFailure { e -> _uiState.value = _uiState.value.copy(error = reportError("addServer", e)) }
        }
    }

    /** 登录服务器：登录前自动探测 Emby vs Jellyfin 类型，成功则同步资料并设为活动。 */
    fun loginServer(server: MediaServer, username: String, password: String, onDone: (MediaServer) -> Unit = {}) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(loading = true, error = null)
            val detectedType = runCatching {
                graph.serverRepository.detectServerType(server.baseUrl, server.type)
            }.getOrDefault(server.type)
            val target = server.copy(type = detectedType)
            runCatching { graph.serverRepository.login(target, username, password) }
                .onSuccess { logged ->
                    val synced = runCatching { graph.serverRepository.syncAccountProfile(logged) }.getOrNull() ?: logged
                    val accounts = graph.serverRepository.servers()
                    _uiState.value = _uiState.value.copy(loading = false, error = null, servers = accounts)
                    onDone(synced)
                }
                .onFailure { e -> _uiState.value = _uiState.value.copy(loading = false, error = reportError("loginServer", e)) }
        }
    }

    /** 选中服务器 → 拉库 + Resume + Views。 */
    fun openServer(server: MediaServer) {
        loadServerHome(server)
    }

    private val viewMemoryCache = BoundedLruMap<String, LibraryPage>(24)
    private var activeLibraryParentId: String? = null
    private var activeLibraryTypes: List<ItemType> =
        listOf(ItemType.MOVIE, ItemType.SERIES)
    private var activeLibraryCacheViewId: String? = null
    private var activeLibrarySortBy: String = "DateCreated"
    private var activeLibrarySortOrder: String = "Descending"
    private var activeLibraryCollapseBoxSet: Boolean = false
    private var activeLibraryFilters: String? = null
    private var libraryReloadJob: Job? = null

    /**
     * 打开指定媒体库视图或全库分页浏览：
     * - `view != null`：打开对应 2:1 媒体库（如动画电影 723 / 外语电影 4079），首屏 100 条秒开 + 滚动分页加载全量。
     * - `view == null`：打开全库或指定类型汇总，同样支持从服务端分页拉取全库（不再受首页 48 条预览限制）。
     */
    /** 进入「媒体库」标签时若目录尚未拉取则按需补拉服务器全部媒体库视图。 */
    fun refreshLibraryViewsIfNeeded() {
        val server = _uiState.value.activeServer ?: return
        if (_uiState.value.libraryViews.isNotEmpty()) return
        viewModelScope.launch {
            val views = runCatching { graph.serverRepository.userViews(server) }.getOrDefault(emptyList())
            if (views.isNotEmpty() && _uiState.value.activeServer?.id == server.id) {
                _uiState.value = _uiState.value.copy(libraryViews = views)
            }
        }
    }

    fun openLibraryView(
        view: app.cineark.tv.feature.server.MediaLibraryView?,
        typeFilter: app.cineark.tv.feature.server.ItemType? = null,
    ) {
        val server = _uiState.value.activeServer ?: return
        val parentId = view?.id
        val types = when {
            view != null -> resolveLibraryViewTypes(view.collectionType)
            typeFilter != null -> listOf(typeFilter)
            else -> listOf(app.cineark.tv.feature.server.ItemType.MOVIE, app.cineark.tv.feature.server.ItemType.SERIES)
        }
        val (defaultSort, defaultDesc) = LibrarySortBy.fromSetting(settingsStore.state.value.libraryDefaultSort)
        val sortByApi = defaultSort.apiValue
        val sortOrderApi = if (defaultDesc) "Descending" else "Ascending"
        val isDefaultAddedDesc = sortByApi == "DateCreated" && sortOrderApi == "Descending"
        val cacheId = view?.id ?: "all_${types.joinToString("_") { it.name }}"
        val cacheKey = "${server.id}:$cacheId:$sortByApi:$sortOrderApi"
        activeLibraryParentId = parentId
        activeLibraryTypes = types
        activeLibraryCacheViewId = cacheId
        activeLibrarySortBy = sortByApi
        activeLibrarySortOrder = sortOrderApi
        activeLibraryCollapseBoxSet = false
        activeLibraryFilters = null

        val memHit = viewMemoryCache[cacheKey]
        libraryPageJob?.cancel()
        libraryReloadJob?.cancel()
        libraryReloadJob = viewModelScope.launch {
            val ctx = getApplication<Application>()
            val initial = memHit?.items ?: if (isDefaultAddedDesc) LibraryCache.readView(ctx, server.id, cacheId) else null
            ensureActive()
            if (!initial.isNullOrEmpty()) {
                val initTotal = memHit?.totalCount ?: initial.size
                _uiState.value = _uiState.value.copy(
                    libraryViewItems = initial,
                    libraryTotalCount = initTotal,
                    libraryHasMore = initial.size < initTotal,
                    libraryLoadingMore = false,
                    loading = false,
                    error = null,
                )
            } else {
                _uiState.value = _uiState.value.copy(
                    loading = true,
                    error = null,
                    libraryViewItems = emptyList(),
                    libraryTotalCount = 0,
                    libraryHasMore = false,
                    libraryLoadingMore = false,
                )
            }
            runCatching {
                val firstPage = graph.serverRepository.browsePage(
                    server = server,
                    parentId = parentId,
                    start = 0,
                    limit = 100,
                    types = types,
                    sortBy = sortByApi,
                    sortOrder = sortOrderApi,
                )
                // 非标准目录（如混合/合集/自定义视图）按指定类型查空时，自动回退拉取目录直属子项。
                if (view != null && types.isNotEmpty() && firstPage.items.isEmpty()) {
                    val directPage = graph.serverRepository.browsePage(
                        server = server,
                        parentId = parentId,
                        start = 0,
                        limit = 100,
                        types = emptyList(),
                        sortBy = sortByApi,
                        sortOrder = sortOrderApi,
                    )
                    if (directPage.items.isNotEmpty()) {
                        activeLibraryTypes = emptyList()
                        directPage
                    } else firstPage
                } else firstPage
            }
                .onSuccess { page ->
                    ensureActive()
                    viewMemoryCache[cacheKey] = page
                    _uiState.value = _uiState.value.copy(
                        libraryViewItems = page.items,
                        libraryTotalCount = page.totalCount,
                        libraryHasMore = page.items.size < page.totalCount && page.items.isNotEmpty(),
                        libraryLoadingMore = false,
                        loading = false,
                        error = null,
                    )
                    if (isDefaultAddedDesc) {
                        LibraryCache.writeView(ctx, server.id, cacheId, page.items)
                    }
                }
                .onFailure { e ->
                    ensureActive()
                    if (_uiState.value.libraryViewItems.isNullOrEmpty()) {
                        _uiState.value = _uiState.value.copy(loading = false, error = reportError("openLibraryView", e))
                    } else {
                        _uiState.value = _uiState.value.copy(loading = false)
                    }
                }
        }
    }

    /** 媒体库排序 / 筛选 / 归组合集变更：向服务端全库重新拉取第 0 页，保证 4000+ 大库排序准确。 */
    fun reloadLibraryWithOptions(
        sortBy: String,
        descending: Boolean,
        collapseBoxSetItems: Boolean,
        filters: String?,
        typeOverride: app.cineark.tv.feature.server.ItemType? = null,
    ) {
        val server = _uiState.value.activeServer ?: return
        val parentId = activeLibraryParentId
        val types = if (typeOverride != null) listOf(typeOverride) else activeLibraryTypes
        val sortOrder = if (descending) "Descending" else "Ascending"
        activeLibrarySortBy = sortBy
        activeLibrarySortOrder = sortOrder
        activeLibraryCollapseBoxSet = collapseBoxSetItems
        activeLibraryFilters = filters
        val cacheId = activeLibraryCacheViewId
        libraryPageJob?.cancel()
        libraryReloadJob?.cancel()
        libraryReloadJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                loading = true,
                error = null,
                libraryLoadingMore = false,
            )
            runCatching {
                graph.serverRepository.browsePage(
                    server = server,
                    parentId = parentId,
                    start = 0,
                    limit = 100,
                    types = types,
                    sortBy = sortBy,
                    sortOrder = sortOrder,
                    collapseBoxSetItems = collapseBoxSetItems,
                    filters = filters,
                )
            }.onSuccess { page ->
                ensureActive()
                if (_uiState.value.activeServer?.id != server.id || activeLibraryCacheViewId != cacheId) return@onSuccess
                _uiState.value = _uiState.value.copy(
                    libraryViewItems = page.items,
                    libraryTotalCount = page.totalCount,
                    libraryHasMore = page.items.size < page.totalCount && page.items.isNotEmpty(),
                    libraryLoadingMore = false,
                    loading = false,
                    error = null,
                )
            }.onFailure { e ->
                ensureActive()
                _uiState.value = _uiState.value.copy(loading = false, error = reportError("reloadLibraryWithOptions", e))
            }
        }
    }

    /** 媒体库滚动触底加载下一页（每次追加 100 条直到拉完 TotalRecordCount）。 */
    fun loadMoreLibrary() {
        val st = _uiState.value
        val server = st.activeServer ?: return
        if (st.loading || st.libraryLoadingMore || !st.libraryHasMore) return
        val current = st.libraryViewItems ?: return
        val parentId = activeLibraryParentId
        val types = activeLibraryTypes
        val cacheId = activeLibraryCacheViewId
        val sortBy = activeLibrarySortBy
        val sortOrder = activeLibrarySortOrder
        val collapseBoxSet = activeLibraryCollapseBoxSet
        val filters = activeLibraryFilters
        libraryPageJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(libraryLoadingMore = true)
            runCatching {
                graph.serverRepository.browsePage(
                    server = server,
                    parentId = parentId,
                    start = current.size,
                    limit = 100,
                    types = types,
                    sortBy = sortBy,
                    sortOrder = sortOrder,
                    collapseBoxSetItems = collapseBoxSet,
                    filters = filters,
                )
            }.onSuccess { page ->
                ensureActive()
                if (_uiState.value.activeServer?.id != server.id || activeLibraryCacheViewId != cacheId) return@onSuccess
                val merged = (current + page.items).distinctBy { it.id }
                val total = maxOf(page.totalCount, merged.size)
                val hasMore = page.items.isNotEmpty() && merged.size < total
                if (cacheId != null && !collapseBoxSet && filters.isNullOrBlank()) {
                    viewMemoryCache["${server.id}:$cacheId:$sortBy:$sortOrder"] = app.cineark.tv.feature.server.LibraryPage(merged, total)
                }
                _uiState.value = _uiState.value.copy(
                    libraryViewItems = merged,
                    libraryTotalCount = total,
                    libraryHasMore = hasMore,
                    libraryLoadingMore = false,
                )
            }.onFailure {
                ensureActive()
                _uiState.value = _uiState.value.copy(libraryLoadingMore = false)
            }
        }
    }

    /** 打开条目详情：并发拉取单条完整详情（4K/DV/音轨/演职员）+ TMDB 元数据 + 相似推荐；若开启媒体预取则后台预热流地址。 */
    fun openItem(item: LibraryItem) {
        openItemOnServer(_uiState.value.activeServer, item, fromCrossServer = false)
    }

    /** 从详情页点击「更多类似的」时沿用当前详情页所在服务器，避免跨服 ID 误查主服导致 404。 */
    fun openSimilarItem(item: LibraryItem) {
        val srv = detailServer()
        val isCross = srv != null && srv.id != _uiState.value.activeServer?.id
        openItemOnServer(srv, item, fromCrossServer = isCross)
    }

    /** 在指定服务器上打开条目详情（支持跨服务器搜索直达播放与收藏）。 */
    fun openItemOnServer(
        targetServer: MediaServer?,
        item: LibraryItem,
        fromCrossServer: Boolean = true,
    ) {
        searchJob?.cancel()
        detailJob?.cancel()
        prefetchJob?.cancel()
        crossServerVersionJob?.cancel()
        val server = targetServer ?: _uiState.value.activeServer
        episodesJob?.cancel()
        currentDetailServer = server
        _uiState.value = _uiState.value.copy(
            currentItem = item,
            currentItemFavoriteOverride = null,
            metadata = null,
            similarItems = emptyList(),
            seasons = emptyList(),
            episodes = emptyList(),
            selectedSeasonId = null,
            lastPlayedEpisodeId = null,
            detailsPreviewEpisode = null,
            detailsNotice = null,
            externalVideos = emptyList(),
            crossServerVersions = emptyList(),
            crossServerSearching = false,
            crossServerServerCount = 0,
            loading = true,
            error = null,
        )
        detailJob = viewModelScope.launch {
            val isRemoteServer = fromCrossServer && server != null && server.id != _uiState.value.activeServer?.id
            coroutineScope {
                val detailDef = async {
                    if (server != null) runCatching { graph.serverRepository.itemDetail(server, item.id) }.getOrNull() else null
                }
                val initialSimilarTargetId = resolveSimilarTargetId(item)
                val initialSimilarDef = async {
                    if (server != null) {
                        runCatching { graph.serverRepository.similarItems(server, initialSimilarTargetId, 12) }
                            .getOrDefault(emptyList())
                    } else emptyList()
                }
                val favOverrideDef = async {
                    if (isRemoteServer) {
                        runCatching { graph.serverRepository.favorites(server!!).any { it.id == item.id } }.getOrNull()
                    } else null
                }
                // 先等待单条详情补齐 ProviderIds/评分/类型（绝不让 null 覆盖原有的 communityRating 等字段）。
                val fullItem = detailDef.await()
                val mergedSelf = if (fullItem != null) mergeLibraryItemPreservingExisting(item, fullItem) else item
                val seriesDetail = if (server != null && mergedSelf.type == ItemType.EPISODE && !mergedSelf.seriesId.isNullOrBlank()) {
                    runCatching { graph.serverRepository.itemDetail(server, mergedSelf.seriesId) }.getOrNull()
                } else null
                val finalItem = if (seriesDetail != null) {
                    mergedSelf.copy(
                        seriesName = mergedSelf.seriesName?.takeIf { it.isNotBlank() } ?: seriesDetail.name.takeIf { it.isNotBlank() },
                        overview = mergedSelf.overview?.takeIf { it.isNotBlank() } ?: seriesDetail.overview,
                        genres = mergedSelf.genres.ifEmpty { seriesDetail.genres },
                        communityRating = mergedSelf.communityRating ?: seriesDetail.communityRating,
                        criticRating = mergedSelf.criticRating ?: seriesDetail.criticRating,
                        studios = mergedSelf.studios.ifEmpty { seriesDetail.studios },
                        officialRating = mergedSelf.officialRating ?: seriesDetail.officialRating,
                        backdropUrl = mergedSelf.backdropUrl ?: seriesDetail.backdropUrl,
                        logoUrl = mergedSelf.logoUrl ?: seriesDetail.logoUrl,
                        castMembers = mergedSelf.castMembers.ifEmpty { seriesDetail.castMembers },
                        people = mergedSelf.people.ifEmpty { seriesDetail.people },
                        year = seriesDetail.year ?: mergedSelf.year,
                        imdbId = seriesDetail.imdbId ?: mergedSelf.imdbId,
                        tmdbId = seriesDetail.tmdbId ?: mergedSelf.tmdbId,
                        doubanId = seriesDetail.doubanId ?: mergedSelf.doubanId,
                    )
                } else mergedSelf
                val finalWithLocal = if (finalItem.type != ItemType.SERIES) {
                    val localPos = server?.let { runCatching { graph.playbackPositionDao.get(it.id, finalItem.id) }.getOrNull() }
                    ensureActive()
                    mergeLocalPlaybackProgress(finalItem, localPos)
                } else {
                    finalItem
                }
                if (_uiState.value.currentItem?.id == item.id) {
                    _uiState.value = _uiState.value.copy(currentItem = finalWithLocal)
                }
                if (server != null && finalItem.type == ItemType.EPISODE) {
                    launch { ensureEpisodesLoadedForEpisode(server, finalItem) }
                }
                // 相似推荐独立异步落地：单集改用 seriesId，空结果按同类型/全库兜底，不被慢速外部元数据请求阻塞。
                if (server != null) {
                    launch {
                        val targetId = resolveSimilarTargetId(finalItem)
                        val excludeIds = setOfNotNull(finalItem.id, finalItem.seriesId, item.id)
                        val directHits = if (targetId == initialSimilarTargetId) {
                            initialSimilarDef.await()
                        } else {
                            initialSimilarDef.cancel()
                            runCatching { graph.serverRepository.similarItems(server, targetId, 12) }
                                .getOrDefault(emptyList())
                        }.filterNot { it.id in excludeIds }.distinctBy { it.id }
                        val similar = if (directHits.isNotEmpty()) {
                            directHits.take(12)
                        } else {
                            graph.serverRepository.similarItemsWithFallback(
                                server = server,
                                itemId = "",
                                genres = finalItem.genres,
                                types = resolveSimilarFallbackTypes(finalItem.type),
                                excludeIds = excludeIds,
                                limit = 12,
                            )
                        }
                        if (_uiState.value.currentItem?.id == item.id) {
                            _uiState.value = _uiState.value.copy(similarItems = similar)
                        }
                    }
                } else {
                    initialSimilarDef.cancel()
                }
                // 携带精确 ProviderIds/类型/年份/类型标签并发拉取公开免登录多源评分（豆瓣/IMDb/烂番茄/Bangumi/TMDB）。
                val isTv = finalItem.type == ItemType.SERIES || finalItem.type == ItemType.EPISODE || finalItem.type == ItemType.SEASON
                val enabledSources = AppSettingsStore.parseRatingSources(settingsStore.state.value.ratingSources)
                val mdDef = async {
                    val queryName = finalItem.seriesName?.takeIf { it.isNotBlank() } ?: finalItem.name
                    val tmdbLong = finalItem.tmdbId?.toLongOrNull()
                    var md = runCatching {
                        graph.metadataRepository.fetchForItem(
                            title = queryName,
                            year = finalItem.year,
                            isTv = isTv,
                            imdbId = finalItem.imdbId,
                            tmdbId = tmdbLong,
                            doubanId = finalItem.doubanId,
                            genres = finalItem.genres,
                            enabledRatingSources = enabledSources,
                        )
                    }.getOrNull()
                    if (md == null && finalItem.type != ItemType.EPISODE) {
                        val clean = finalItem.name.replace(
                            Regex("^\\s*(s\\d{1,2}\\s*e\\d{1,3}[-·]?\\s*|第\\s*\\d+\\s*[集话話话][-·:：]?\\s*)", RegexOption.IGNORE_CASE),
                            "",
                        ).trim()
                        if (clean.isNotBlank() && clean != queryName) {
                            md = runCatching {
                                graph.metadataRepository.fetchForItem(
                                    title = clean,
                                    year = finalItem.year,
                                    isTv = isTv,
                                    imdbId = finalItem.imdbId,
                                    tmdbId = tmdbLong,
                                    doubanId = finalItem.doubanId,
                                    genres = finalItem.genres,
                                    enabledRatingSources = enabledSources,
                                )
                            }.getOrNull()
                        }
                    }
                    md
                }
                val favOverride = favOverrideDef.await()
                val rawMd = mdDef.await()
                val serverCast = finalItem.castMembers
                val cleanedRawMd = rawMd?.let { r ->
                    val ov = r.overview.orEmpty()
                    if (isWikipediaDisambiguation(null, ov)) {
                        r.copy(overview = finalItem.overview)
                    } else if (!finalItem.overview.isNullOrBlank() && r.externalIds.tmdb?.contains("wikipedia.org") == true) {
                        r.copy(overview = finalItem.overview)
                    } else r
                }
                val md = when {
                    cleanedRawMd != null -> cleanedRawMd.copy(cast = mergeCastMembers(cleanedRawMd.cast, serverCast))
                    serverCast.isNotEmpty() || !finalItem.overview.isNullOrBlank() -> AggregatedMetadata(
                        title = if (finalItem.type == ItemType.EPISODE && !finalItem.seriesName.isNullOrBlank()) finalItem.seriesName else finalItem.name,
                        year = finalItem.year,
                        overview = finalItem.overview,
                        cast = serverCast,
                    )
                    else -> null
                }
                if (_uiState.value.currentItem?.id == item.id) {
                    _uiState.value = _uiState.value.copy(
                        currentItemFavoriteOverride = favOverride,
                        metadata = md,
                        loading = false,
                        error = if (md == null && fullItem == null) "未找到匹配元数据（检查 TMDB Key 或片名）" else null,
                    )
                    if (settingsStore.state.value.mediaPrefetch && server != null) {
                        prefetchJob?.cancel()
                        prefetchJob = viewModelScope.launch {
                            prefetchForItem(server, finalItem)
                        }
                    }
                }
            }
        }
    }

    /** 标记/取消已看当前条目（详情页 ✓ 按钮）；同步服务器并刷新续播列表。 */
    fun togglePlayed(onResult: (Boolean) -> Unit = {}) {
        val item = _uiState.value.currentItem ?: return
        toggleItemPlayed(item, onResult)
    }

    /** 标记/取消已看任意条目（详情页主体或选集长按菜单）；同步更新剧集列表与续播状态。 */
    fun toggleItemPlayed(item: LibraryItem, onResult: (Boolean) -> Unit = {}) {
        val server = detailServer() ?: return
        val nextPlayed = !item.userDataPlayed
        viewModelScope.launch {
            val epoch = accountEpoch
            val ok = runCatching { graph.serverRepository.setPlayed(server, item.id, nextPlayed) }.getOrDefault(false)
            if (epoch != accountEpoch) return@launch
            if (ok) {
                val updated = item.copy(
                    userDataPlayed = nextPlayed,
                    playbackPositionTicks = if (nextPlayed) null else item.playbackPositionTicks,
                )
                val isSeries = item.type == ItemType.SERIES
                if (isSeries) {
                    _uiState.value.episodes.forEach { ep ->
                        runCatching { graph.playbackPositionDao.delete(server.id, ep.id) }
                    }
                } else {
                    runCatching { graph.playbackPositionDao.delete(server.id, item.id) }
                }
                if (epoch != accountEpoch) return@launch
                _uiState.value = _uiState.value.copy(
                    currentItem = if (_uiState.value.currentItem?.id == item.id) updated else _uiState.value.currentItem,
                    items = if (server.id == _uiState.value.activeServer?.id) {
                        _uiState.value.items.map { if (it.id == item.id) updated else it }
                    } else _uiState.value.items,
                    episodes = when {
                        isSeries -> _uiState.value.episodes.map {
                            it.copy(
                                userDataPlayed = nextPlayed,
                                playbackPositionTicks = if (nextPlayed) null else it.playbackPositionTicks,
                            )
                        }
                        else -> _uiState.value.episodes.map { if (it.id == item.id) updated else it }
                    },
                    detailsPreviewEpisode = _uiState.value.detailsPreviewEpisode?.let { prev ->
                        if (prev.id == item.id || isSeries) {
                            prev.copy(
                                userDataPlayed = nextPlayed,
                                playbackPositionTicks = if (nextPlayed) null else prev.playbackPositionTicks,
                            )
                        } else prev
                    },
                )
                if (isSeries) {
                    _uiState.value.selectedSeasonId?.let { sid -> loadEpisodes(sid, item.id) }
                }
                if (server.id == _uiState.value.activeServer?.id) {
                    refreshResumeFromServer(server)
                }
                if (shouldEmitDetailsNoticeForItem(item, _uiState.value.currentItem)) {
                    emitDetailsNotice(if (nextPlayed) "已标记为已观看" else "已标记为未观看")
                }
            } else {
                if (shouldEmitDetailsNoticeForItem(item, _uiState.value.currentItem)) {
                    emitDetailsNotice("更新观看状态失败")
                }
            }
            onResult(ok)
        }
    }

    /** 打开演职员详情页：优先按 serverPersonId/名字查询服务器作品（电影/剧集 + 单集），并用 TMDB 人物信息补全简介与代表作。 */
    fun openPerson(member: CastMember) {
        val server = detailServer()
        personJob?.cancel()
        _uiState.value = _uiState.value.copy(
            personDetails = PersonDetailsState(
                member = member,
                loading = true,
                server = server,
            ),
        )
        personJob = viewModelScope.launch {
            coroutineScope {
                val resolvedPidDef = async {
                    if (server == null) null
                    else member.serverPersonId?.takeIf { it.isNotBlank() }
                        ?: runCatching { graph.serverRepository.findPersonId(server, member.name) }.getOrNull()
                }
                val tmdbDef = async {
                    runCatching { graph.metadataRepository.fetchPersonDetail(member.tmdbPersonId, member.name) }.getOrNull()
                }
                val pid = resolvedPidDef.await()
                val itemsDef = async {
                    if (server != null && pid != null) {
                        runCatching { graph.serverRepository.personItems(server, pid, member.name) }.getOrDefault(emptyList())
                    } else emptyList()
                }
                val infoDef = async {
                    if (server != null && pid != null) {
                        runCatching { graph.serverRepository.personInfo(server, pid) }.getOrNull()
                    } else null
                }
                val serverItems = itemsDef.await()
                val serverInfo = infoDef.await()
                val tmdbDetail = tmdbDef.await()
                val works = serverItems.filter { it.type == ItemType.MOVIE || it.type == ItemType.SERIES }.distinctBy { it.id }
                val eps = serverItems.filter { it.type == ItemType.EPISODE }.distinctBy { it.id }
                val updatedMember = member.copy(
                    profileUrl = member.profileUrl ?: serverInfo?.imageUrl ?: tmdbDetail?.profileUrl,
                    serverPersonId = member.serverPersonId ?: pid,
                    tmdbPersonId = member.tmdbPersonId ?: tmdbDetail?.id,
                )
                _uiState.value = _uiState.value.copy(
                    personDetails = PersonDetailsState(
                        member = updatedMember,
                        biography = serverInfo?.overview ?: tmdbDetail?.biography,
                        birthDate = serverInfo?.birthDate ?: tmdbDetail?.birthday,
                        deathDate = serverInfo?.deathDate ?: tmdbDetail?.deathday,
                        birthPlace = serverInfo?.birthPlace ?: tmdbDetail?.placeOfBirth,
                        works = works,
                        episodes = eps,
                        tmdbCredits = if (works.isEmpty() && eps.isEmpty()) tmdbDetail?.credits.orEmpty() else emptyList(),
                        loading = false,
                        server = server,
                    ),
                )
            }
        }
    }

    /** 跨服务器 + 同服务器其它媒体库「搜索其它版本」：按 ProviderIds + 标题/年份匹配同源可播副本。 */
    fun searchCrossServerVersions() {
        val currentSrv = detailServer()
        val item = _uiState.value.currentItem
        val md = _uiState.value.metadata
        val otherServers = _uiState.value.servers.filter { !it.accessToken.isNullOrBlank() && it.id != currentSrv?.id }
        val targets = buildList {
            if (currentSrv != null && !currentSrv.accessToken.isNullOrBlank()) add(currentSrv to true)
            otherServers.forEach { add(it to false) }
        }
        crossServerVersionJob?.cancel()
        if (targets.isEmpty() || (item == null && md == null)) {
            _uiState.value = _uiState.value.copy(
                crossServerVersions = emptyList(),
                crossServerSearching = false,
                crossServerServerCount = 0,
            )
            return
        }
        _uiState.value = _uiState.value.copy(
            crossServerVersions = emptyList(),
            crossServerSearching = true,
            crossServerServerCount = targets.size,
        )
        crossServerVersionJob = viewModelScope.launch {
            val isEpisode = item?.type == ItemType.EPISODE
            val excludeSelfId = if (isEpisode) item?.seriesId?.takeIf { it.isNotBlank() } ?: item?.id else item?.id
            val queryTitle = when {
                isEpisode -> item?.seriesName?.takeIf { it.isNotBlank() } ?: md?.title ?: item?.name.orEmpty()
                else -> md?.title?.takeIf { it.isNotBlank() } ?: item?.name.orEmpty()
            }
            val year = md?.year ?: item?.year
            val providerQueries = buildProviderIdQueries(
                tmdbId = if (isEpisode) null else (item?.tmdbId ?: md?.externalIds?.tmdb),
                imdbId = if (isEpisode) null else (item?.imdbId ?: md?.externalIds?.imdb),
                tvdbId = if (isEpisode) null else item?.tvdbId,
            )
            val queryTypes = when {
                isEpisode || item?.type == ItemType.SERIES -> listOf(ItemType.SERIES)
                item?.type == ItemType.MOVIE -> listOf(ItemType.MOVIE)
                else -> listOf(ItemType.MOVIE, ItemType.SERIES)
            }
            val collected = coroutineScope {
                targets.map { (srv, isLocalServer) ->
                    async {
                        runCatching {
                            val providerHits = if (providerQueries.isNotEmpty()) {
                                graph.serverRepository.itemsByProviderIds(srv, providerQueries, queryTypes, 12)
                            } else emptyList()
                            val rawCandidates = if (providerHits.isNotEmpty()) {
                                providerHits
                            } else if (queryTitle.isNotBlank()) {
                                graph.serverRepository.search(srv, queryTitle, 15)
                            } else emptyList()
                            val candidates = if (isLocalServer) {
                                rawCandidates.filterNot { it.id == excludeSelfId || it.id == item?.id }
                            } else rawCandidates
                            val matchedTop = matchCrossServerItem(
                                title = queryTitle,
                                originalTitle = md?.originalTitle,
                                year = year,
                                tmdbId = if (isEpisode) null else (item?.tmdbId ?: md?.externalIds?.tmdb),
                                imdbId = if (isEpisode) null else (item?.imdbId ?: md?.externalIds?.imdb),
                                expectedType = queryTypes.firstOrNull(),
                                candidates = candidates,
                            ) ?: return@runCatching emptyList()

                            val resolvedPlayable = if (isEpisode && matchedTop.type == ItemType.SERIES) {
                                resolveRemoteEpisode(srv, matchedTop.id, item!!.parentIndexNumber, item.indexNumber)
                                    ?: return@runCatching emptyList()
                            } else matchedTop

                            val full = runCatching {
                                graph.serverRepository.itemDetail(srv, resolvedPlayable.id)
                            }.getOrNull() ?: resolvedPlayable

                            buildCrossServerCandidates(srv, full, labelPrefix = if (isLocalServer) "本服 · " else "")
                        }.getOrDefault(emptyList())
                    }
                }.awaitAll().flatten()
            }
            _uiState.value = _uiState.value.copy(
                crossServerVersions = collected,
                crossServerSearching = false,
            )
        }
    }

    private suspend fun resolveRemoteEpisode(
        server: MediaServer,
        seriesId: String,
        seasonNumber: Int?,
        episodeNumber: Int?,
    ): LibraryItem? {
        val seasons = runCatching { graph.serverRepository.seasons(server, seriesId) }.getOrDefault(emptyList())
        if (seasons.isEmpty()) return null
        val targetSeason = seasonNumber?.let { sn ->
            seasons.firstOrNull { it.indexNumber == sn || it.parentIndexNumber == sn }
        } ?: seasons.first()
        val eps = runCatching { graph.serverRepository.episodes(server, targetSeason.id, seriesId) }.getOrDefault(emptyList())
        return episodeNumber?.let { en -> eps.firstOrNull { it.indexNumber == en } } ?: eps.firstOrNull()
    }

    /** 播放跨服务器候选版本。 */
    fun playCrossServerCandidate(candidate: CrossServerVersionCandidate) {
        currentDetailServer = candidate.server
        autoNextSuppressedItemId = null
        _currentSession.value = PlayerSession(item = candidate.item, activeVersionId = candidate.version?.id)
        playbackJob?.cancel()
        playbackJob = viewModelScope.launch {
            startPlayback(candidate.server, candidate.item, candidate.version)
        }
    }

    /** 删除「继续观看」记录（长按菜单「删除该继续播放」）：重置服务器续播位置并清本地进度。 */
    fun removeFromResume(item: LibraryItem) {
        val server = _uiState.value.activeServer ?: return
        _uiState.value = _uiState.value.copy(
            resumeItems = _uiState.value.resumeItems.filterNot { it.id == item.id },
        )
        viewModelScope.launch {
            // Emby/Jellyfin 清除续播位置标准做法：先置已看再置未看以归零 PlaybackPositionTicks。
            runCatching {
                graph.serverRepository.setPlayed(server, item.id, true)
                graph.serverRepository.setPlayed(server, item.id, false)
                graph.playbackPositionDao.upsert(
                    app.cineark.tv.core.player.db.PlaybackPosition(
                        itemId = item.id,
                        serverId = server.id,
                        positionMs = 0L,
                        durationMs = (item.runTicks ?: 0L) / 10_000L,
                        watched = false,
                    ),
                )
            }
            refreshResumeFromServer(server)
        }
    }

    /** 刷新服务端「继续观看」列表并同步首页磁盘缓存。 */
    private suspend fun refreshResumeFromServer(server: MediaServer) {
        val epoch = accountEpoch
        if (_uiState.value.activeServer?.id != server.id) return
        val apiResume = runCatching { graph.serverRepository.resumeItems(server, 20) }.getOrNull() ?: return
        val snapshot = _uiState.value
        if (epoch != accountEpoch || snapshot.activeServer?.id != server.id) return
        val enrichedResume = enrichResumeRatings(apiResume, snapshot.items, snapshot.librarySections)
        _uiState.value = snapshot.copy(resumeItems = enrichedResume)
        LibraryCache.write(
            getApplication(),
            server.id,
            CachedHome(
                items = snapshot.items,
                resumeItems = enrichedResume,
                libraryViews = snapshot.libraryViews,
                librarySections = snapshot.librarySections,
            ),
        )
    }

    /** 播放某条目（支持指定多版本 MediaVersion 与起播预选音轨）：注入外挂字幕 + 默认视频/字幕选流 + 服务端进度上报 + 剧集连播。 */
    fun play(
        item: LibraryItem,
        version: MediaVersion? = null,
        preferredAudio: MediaAudioTrack? = null,
    ) {
        val server = detailServer() ?: return
        autoNextSuppressedItemId = null
        _currentSession.value = PlayerSession(item = item, activeVersionId = version?.id)
        playbackJob?.cancel()
        playbackJob = viewModelScope.launch { startPlayback(server, item, version, preferredAudio = preferredAudio) }
    }

    /** 播放页内切换视频版本，保留当前播放进度无感重载。 */
    fun switchPlaybackVersion(version: MediaVersion) {
        val item = _currentSession.value?.item ?: return
        val server = detailServer() ?: return
        val curPos = _controller.value?.player?.currentPosition?.coerceAtLeast(0L) ?: 0L
        autoNextSuppressedItemId = null
        _currentSession.value = PlayerSession(item = item, activeVersionId = version.id)
        playbackJob?.cancel()
        playbackJob = viewModelScope.launch {
            startPlayback(server, item, version, overrideResumeMs = curPos)
        }
    }

    /** 播放失败时一键重试（可选强制 FFmpeg 音频软解）。 */
    fun retryPlayback(preferFfmpeg: Boolean = false) {
        if (preferFfmpeg) settingsStore.setFfmpegAudioDecode(true)
        val ctrl = _controller.value
        if (ctrl != null) {
            ctrl.retryLast(forceFfmpeg = preferFfmpeg)
            return
        }
        val session = _currentSession.value ?: return
        val ver = session.activeVersionId?.let { id -> session.item.mediaVersions.firstOrNull { it.id == id } }
        play(session.item, ver)
    }

    /** 用户在结尾倒计时卡片点击「取消」后，抑制当前集的自动连播。 */
    fun setAutoNextSuppressed(itemId: String?) {
        autoNextSuppressedItemId = itemId
    }

    /** 单集直达播放或打开详情时自动补拉同季选集列表，确保选集抽屉与自动连播可用。 */
    private suspend fun ensureEpisodesLoadedForEpisode(server: MediaServer, ep: LibraryItem) {
        if (ep.type != ItemType.EPISODE) return
        if (_uiState.value.episodes.any { it.id == ep.id }) return
        val seasonId = ep.seasonId?.takeIf { it.isNotBlank() }
        val seriesId = ep.seriesId?.takeIf { it.isNotBlank() }
        var loadedSeasons: List<LibraryItem> = emptyList()
        var resolvedSeasonId: String? = seasonId
        var eps: List<LibraryItem> = if (seasonId != null) {
            runCatching { graph.serverRepository.episodes(server, seasonId, seriesId) }.getOrDefault(emptyList())
        } else emptyList()
        if (seriesId != null && (eps.isEmpty() || _uiState.value.seasons.isEmpty())) {
            loadedSeasons = runCatching { graph.serverRepository.seasons(server, seriesId) }.getOrDefault(emptyList())
            if (eps.isEmpty() && loadedSeasons.isNotEmpty()) {
                val targetSeason = ep.parentIndexNumber?.let { sn ->
                    loadedSeasons.firstOrNull { it.indexNumber == sn || it.parentIndexNumber == sn }
                } ?: loadedSeasons.firstOrNull()
                if (targetSeason != null) {
                    resolvedSeasonId = targetSeason.id
                    eps = runCatching { graph.serverRepository.episodes(server, targetSeason.id, seriesId) }.getOrDefault(emptyList())
                }
            }
        }
        if (eps.isNotEmpty()) {
            val (mergedEps, inferredLastPlayedId) = mergeEpisodesWithLocalPositions(server.id, eps)
            _uiState.value = _uiState.value.copy(
                seasons = loadedSeasons.ifEmpty { _uiState.value.seasons },
                selectedSeasonId = resolvedSeasonId ?: _uiState.value.selectedSeasonId,
                episodes = mergedEps,
                lastPlayedEpisodeId = _uiState.value.lastPlayedEpisodeId ?: inferredLastPlayedId,
            )
        }
    }

    private suspend fun resolvePlaySourceCached(
        server: MediaServer,
        item: LibraryItem,
        chosenVersion: MediaVersion?,
        consume: Boolean = false,
    ): PlaySource {
        val cached = if (consume) {
            mediaPrefetcher.consumeSource(server.id, item.id, chosenVersion?.id)
        } else {
            mediaPrefetcher.getCachedSource(server.id, item.id, chosenVersion?.id)
        }
        if (cached != null) return cached
        return graph.serverRepository.playSource(
            server = server,
            itemId = item.id,
            mediaSourceId = chosenVersion?.id,
            externalSubtitles = chosenVersion?.externalSubtitles.orEmpty(),
        ).also { src ->
            if (!consume && settingsStore.state.value.mediaPrefetch) {
                mediaPrefetcher.putSource(server.id, item.id, chosenVersion?.id, src)
            }
        }
    }

    private suspend fun prefetchForItem(server: MediaServer, rawItem: LibraryItem) {
        val target: LibraryItem = when (rawItem.type) {
            ItemType.MOVIE, ItemType.EPISODE -> rawItem
            ItemType.SERIES -> {
                val existingEps = _uiState.value.episodes
                val ep = resolveCurrentWatchingEpisode(existingEps, rawItem, _uiState.value.lastPlayedEpisodeId)
                    ?: run {
                        val firstSeason = runCatching { graph.serverRepository.seasons(server, rawItem.id) }.getOrNull()?.firstOrNull()
                        if (firstSeason != null) {
                            runCatching { graph.serverRepository.episodes(server, firstSeason.id, rawItem.id) }.getOrNull()?.firstOrNull()
                        } else null
                    }
                    ?: return
                if (ep.mediaVersions.isEmpty()) {
                    runCatching { graph.serverRepository.itemDetail(server, ep.id) }.getOrNull() ?: ep
                } else ep
            }
            else -> return
        }
        val chosenVersion = selectDefaultVideoVersion(
            target.mediaVersions,
            VideoVersionRule.fromSettings(settingsStore.state.value),
        )
        val source = runCatching { resolvePlaySourceCached(server, target, chosenVersion) }.getOrNull() ?: return
        mediaPrefetcher.warmStreamHead(source)
    }

    private suspend fun startPlayback(
        server: MediaServer,
        rawItem: LibraryItem,
        version: MediaVersion? = null,
        overrideResumeMs: Long? = null,
        preferredAudio: MediaAudioTrack? = null,
    ) {
        try {
        _uiState.value = _uiState.value.copy(loading = true, error = null)
        // 若传入的是剧集（Series）或季（Season），自动解析具体可播单集（优先有续播或未看首集），避免直接请求 Series ID 导致黑屏。
        val resolvedItem = when (rawItem.type) {
            ItemType.SERIES -> {
                val existingEps = _uiState.value.episodes
                val candidate = resolveCurrentWatchingEpisode(existingEps, rawItem, _uiState.value.lastPlayedEpisodeId)
                if (candidate != null) {
                    candidate
                } else {
                    val seasons = runCatching { graph.serverRepository.seasons(server, rawItem.id) }.getOrDefault(emptyList())
                    val firstSeason = seasons.firstOrNull()
                    val eps = if (firstSeason != null) {
                        runCatching { graph.serverRepository.episodes(server, firstSeason.id, rawItem.id) }.getOrDefault(emptyList())
                    } else emptyList()
                    if (seasons.isNotEmpty()) {
                        _uiState.value = _uiState.value.copy(
                            seasons = seasons,
                            selectedSeasonId = firstSeason?.id,
                            episodes = eps,
                        )
                    }
                    resolveCurrentWatchingEpisode(eps, rawItem, _uiState.value.lastPlayedEpisodeId)
                        ?: run {
                            _uiState.value = _uiState.value.copy(loading = false, error = "未找到可播放的分集")
                            return
                        }
                }
            }
            ItemType.SEASON -> {
                val eps = runCatching { graph.serverRepository.episodes(server, rawItem.id, rawItem.seriesId) }.getOrDefault(emptyList())
                eps.firstOrNull { !it.userDataPlayed } ?: eps.firstOrNull() ?: run {
                    _uiState.value = _uiState.value.copy(loading = false, error = "该季暂无可播放分集")
                    return
                }
            }
            else -> rawItem
        }
        val item = if (resolvedItem.mediaVersions.isEmpty() ||
            resolvedItem.chapters.isEmpty() ||
            (resolvedItem.type == ItemType.EPISODE && resolvedItem.seasonId.isNullOrBlank() && resolvedItem.seriesId.isNullOrBlank())
        ) {
            runCatching { graph.serverRepository.itemDetail(server, resolvedItem.id) }.getOrNull() ?: resolvedItem
        } else resolvedItem
        if (item.type == ItemType.EPISODE) {
            val cur = _uiState.value
            val sameSeries = cur.currentItem?.id == item.seriesId ||
                cur.currentItem?.seriesId == item.seriesId ||
                cur.currentItem?.id == item.id ||
                cur.episodes.any { it.id == item.id }
            if (sameSeries) {
                val curItem = cur.currentItem
                val nextCur = if (curItem != null && curItem.type == ItemType.EPISODE) {
                    syncCurrentEpisodeMetadata(curItem, item)
                } else curItem
                val nextPreview = if (curItem?.type == ItemType.SERIES) item else cur.detailsPreviewEpisode
                _uiState.value = cur.copy(
                    currentItem = nextCur,
                    lastPlayedEpisodeId = item.id,
                    detailsPreviewEpisode = nextPreview,
                )
            }
            viewModelScope.launch { ensureEpisodesLoadedForEpisode(server, item) }
        }
        val s = settingsStore.state.value
        // 按设置项多维度「默认视频版本」规则自动优选；若用户显式选择版本则优先生效。
        val chosenVersion = version ?: selectDefaultVideoVersion(
            item.mediaVersions,
            VideoVersionRule.fromSettings(s),
        )
        val source = resolvePlaySourceCached(server, item, chosenVersion, consume = true)
        val durationMs = (item.runTicks ?: 0L) / 10_000L
        val localPos = runCatching { graph.playbackPositionDao.get(server.id, item.id) }.getOrNull()
        currentCoroutineContext().ensureActive()
        val ctrl = PlayerController(
            context = getApplication(),
            danmakuRepo = danmakuRepo,
            introRepo = introRepo,
            positionDao = graph.playbackPositionDao,
            baseHttpClient = graph.httpClient,
        )
        ctrl.setResumeIdentity(item.id, server.id, durationMs)
        val serverResumeMs = (item.playbackPositionTicks ?: 0L) / 10_000L
        val resumeMs = resolveResumePositionMs(
            overrideResumeMs = overrideResumeMs,
            serverPlayed = item.userDataPlayed,
            serverResumeMs = serverResumeMs,
            localPosition = localPos,
            durationMs = durationMs,
        )

        // 接线服务端进度上报（严格串行，独立 IO 作用域保证退出/释放不丢最终 Stopped 与 setPlayed）。
        val srcId = source.mediaSourceId?.takeIf { it.isNotBlank() }
            ?: chosenVersion?.id
            ?: item.mediaVersions.firstOrNull()?.id
            ?: item.id
        val playSessionId = source.playSessionId?.takeIf { it.isNotBlank() }
            ?: UUID.randomUUID().toString().replace("-", "")
        val reportMutex = Mutex()
        val sessionStopped = AtomicBoolean(false)
        val playbackEpoch = accountEpoch
        ctrl.setProgressReporter { posMs, durMs, isPaused, stopped, completed ->
            val effectiveDur = if (durMs > 0L) durMs else durationMs
            val watched = completed || (effectiveDur > 0L && posMs >= effectiveDur * 0.90)
            val reportMs = if (watched && effectiveDur > 0L) maxOf(posMs, effectiveDur) else posMs.coerceAtLeast(0L)
            val ticks = reportMs * 10_000L
            if (stopped) {
                if (!sessionStopped.compareAndSet(false, true)) return@setProgressReporter
                if (playbackEpoch == accountEpoch) {
                    updateItemProgressLocally(item, posMs, effectiveDur, watched, server.id == _uiState.value.activeServer?.id)
                }
                playbackReportScope.launch {
                    reportMutex.withLock {
                        runCatching {
                            graph.serverRepository.reportPlaybackStopped(server, item.id, srcId, ticks, playSessionId)
                        }
                        if (watched) {
                            runCatching {
                                graph.serverRepository.setPlayed(server, item.id, true)
                            }
                        }
                    }
                    viewModelScope.launch refresh@{
                        if (playbackEpoch != accountEpoch) return@refresh
                        if (server.id == _uiState.value.activeServer?.id) {
                            refreshResumeFromServer(server)
                        }
                        refreshSeriesEpisodesAfterPlayback(server, item)
                    }
                }
            } else {
                if (sessionStopped.get()) return@setProgressReporter
                playbackReportScope.launch {
                    reportMutex.withLock {
                        if (!sessionStopped.get()) {
                            runCatching {
                                graph.serverRepository.reportPlaybackProgress(server, item.id, srcId, ticks, isPaused, playSessionId)
                            }
                        }
                    }
                }
            }
        }
        // 播放结束：先更新本地已看状态；剧集有下一集且未取消时自动连播，否则通知退出回详情页。
        ctrl.setOnPlaybackEnded {
            if (playbackEpoch != accountEpoch) return@setOnPlaybackEnded
            updateItemProgressLocally(item, durationMs, durationMs, watched = true, updateHome = server.id == _uiState.value.activeServer?.id)
            val (action, nextEp) = resolvePlaybackEndedAction(
                currentItemId = item.id,
                episodes = _uiState.value.episodes,
                suppressedItemId = autoNextSuppressedItemId,
            )
            if (action == PlaybackEndedAction.AUTO_PLAY_NEXT && nextEp != null) {
                val cur = _uiState.value
                val curItem = cur.currentItem
                if (curItem?.type == ItemType.EPISODE) {
                    _uiState.value = cur.copy(
                        currentItem = syncCurrentEpisodeMetadata(curItem, nextEp),
                        lastPlayedEpisodeId = nextEp.id,
                    )
                } else {
                    _uiState.value = cur.copy(
                        lastPlayedEpisodeId = nextEp.id,
                        detailsPreviewEpisode = if (curItem?.type == ItemType.SERIES) nextEp else cur.detailsPreviewEpisode,
                    )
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
            largeMemoryClassMb = queryLargeMemoryClassMb(getApplication()),
            totalRamMb = queryTotalRamMb(getApplication()),
            isHls = isHls,
        )
        ctrl.prepare(
            source = source,
            resumeFromMs = resumeMs,
            preferFfmpegAudio = s.ffmpegAudioDecode,
            bufferConfig = bufferConfig,
        )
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
        ctrl.setAssFontScaleForLabel(s.subtitleSize)
        loadIntroForController(server, ctrl, item, durationMs, s.introDataSource)
        playbackReportScope.launch {
            reportMutex.withLock {
                if (!sessionStopped.get()) {
                    runCatching {
                        graph.serverRepository.reportPlaybackStart(server, item.id, srcId, resumeMs * 10_000L, playSessionId)
                    }
                }
            }
        }
        val autoSkip = s.introSkipBehavior == "自动跳过"
        ctrl.applyUserPrefs(s.skipIntro && autoSkip, s.skipOutro && autoSkip, s.danmakuOpacity)
        ctrl.applyDanmakuStyle(s.danmakuOpacity, s.danmakuFontSize, s.danmakuSpeed, s.danmakuArea)
        ctrl.setDanmakuEnabled(s.danmakuEnabled && s.danmakuAutoEnable)
        ctrl.setSubtitlePolicy(s.subtitleEnabled, s.preferredSubtitleVersion)
        if (s.danmakuEnabled && s.danmakuAutoEnable) {
            val ep = (item.indexNumber ?: 1)
            ctrl.loadDanmaku(
                animeName = item.seriesName ?: item.name,
                episode = ep,
                durationMs = durationMs,
                sourceSetting = s.danmakuSource,
                customBaseUrl = s.danmakuCustomUrl,
                seasonNumber = item.parentIndexNumber,
                releaseYear = item.year,
            )
        }
        publishPlayback(ctrl, item, activeVersionId = chosenVersion?.id, source = source, server = server)
        // 若开启媒体预取，延迟 4s 避开首帧抢带宽，在后台预取下一集流头。
        if (s.mediaPrefetch) {
            val eps = _uiState.value.episodes
            val nextIdx = eps.indexOfFirst { it.id == item.id } + 1
            if (nextIdx in 1 until eps.size) {
                val nextEp = eps[nextIdx]
                prefetchJob?.cancel()
                prefetchJob = viewModelScope.launch {
                    delay(4_000)
                    prefetchForItem(server, nextEp)
                }
            }
        }
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (t: Throwable) {
            val msg = "${t.javaClass.simpleName}: ${t.localizedMessage ?: t.message ?: "加载播放源失败"}"
            android.util.Log.e("CineArkPlayer", "startPlayback failed: $msg", t)
            _currentSession.value = _currentSession.value?.copy(setupError = msg)
            _uiState.value = _uiState.value.copy(loading = false, error = msg)
        }
    }

    private fun loadIntroForController(
        server: MediaServer,
        ctrl: PlayerController,
        item: LibraryItem,
        durationMs: Long,
        preferredSource: String,
    ) {
        viewModelScope.launch {
            val scopeKey = buildIntroMarkScopeKey(server.id, item)
            val manualMarkDeferred = async {
                runCatching { graph.introManualMarkDao.get(scopeKey) }.getOrNull()
            }
            val serverSegsDeferred = async {
                runCatching { graph.serverRepository.mediaSegments(server, item.id, durationMs) }.getOrDefault(emptyList())
            }
            val seriesDetailDeferred = async {
                if (item.type == ItemType.EPISODE && !item.seriesId.isNullOrBlank()) {
                    val cur = _uiState.value.currentItem
                    if (cur != null && cur.id == item.seriesId &&
                        (!cur.tvdbId.isNullOrBlank() || !cur.tmdbId.isNullOrBlank() || !cur.imdbId.isNullOrBlank())
                    ) {
                        cur
                    } else {
                        runCatching { graph.serverRepository.itemDetail(server, item.seriesId) }.getOrNull()
                    }
                } else null
            }

            val manualMark = manualMarkDeferred.await()
            val serverFromApi = serverSegsDeferred.await()
            val seriesDetail = seriesDetailDeferred.await()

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

    /** 保存本地手动片头片尾标记（剧集按季共享并自动沿用；片尾按距结尾偏移存储以适配集长差异）。 */
    fun saveManualIntroMark(
        item: LibraryItem,
        introStartMs: Long? = null,
        introEndMs: Long? = null,
        outroStartMs: Long? = null,
        durationMs: Long,
    ) {
        val serverId = _currentSession.value?.playSource?.let { _uiState.value.activeServer?.id } ?: _uiState.value.activeServer?.id
        val scopeKey = buildIntroMarkScopeKey(serverId, item)
        val title = item.seriesName?.takeIf { it.isNotBlank() } ?: item.name
        viewModelScope.launch {
            val prev = runCatching { graph.introManualMarkDao.get(scopeKey) }.getOrNull()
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
            runCatching { graph.introManualMarkDao.upsert(updated) }
            _controller.value?.applyManualIntroMark(updated, durationMs)
        }
    }

    /** 清除当前季/片手动片头片尾标记并重新加载自动来源。 */
    fun clearManualIntroMark(item: LibraryItem, durationMs: Long) {
        val server = _uiState.value.activeServer
        val scopeKey = buildIntroMarkScopeKey(server?.id, item)
        viewModelScope.launch {
            runCatching { graph.introManualMarkDao.delete(scopeKey) }
            val ctrl = _controller.value ?: return@launch
            ctrl.applyManualIntroMark(null, durationMs)
            if (server != null) {
                loadIntroForController(server, ctrl, item, durationMs, settingsStore.state.value.introDataSource)
            }
        }
    }

    private fun publishPlayback(
        ctrl: PlayerController,
        item: LibraryItem,
        activeVersionId: String? = null,
        source: PlaySource? = null,
        server: MediaServer? = null,
    ) {
        _controller.value?.release()
        windowFocusTracker.reset()
        _currentSession.value = PlayerSession(
            item = item,
            activeVersionId = activeVersionId,
            playSource = source,
            server = server,
        )
        _controller.value = ctrl
        _uiState.value = _uiState.value.copy(loading = false)
    }

    /** 播完或中断停止后即时同步本地状态，返回详情页/选集立即可见准确已看与续播进度。 */
    private fun updateItemProgressLocally(item: LibraryItem, positionMs: Long, durationMs: Long, watched: Boolean, updateHome: Boolean) {
        if (item.type == ItemType.OTHER) return
        val cur = _uiState.value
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
        _uiState.value = cur.copy(
            currentItem = nextCurrentItem,
            items = if (updateHome) cur.items.map(mark) else cur.items,
            episodes = nextEpisodes,
            lastPlayedEpisodeId = nextLastPlayedId,
            detailsPreviewEpisode = nextPreview,
            resumeItems = if (updateHome) nextResume else cur.resumeItems,
        )
    }

    /** 播放上报落定后刷新当前详情页选集列表，确保分集已看/续播进度与服务器一致。 */
    private suspend fun refreshSeriesEpisodesAfterPlayback(server: MediaServer, item: LibraryItem) {
        if (item.type != ItemType.EPISODE) return
        val epoch = accountEpoch
        if (detailServer()?.id != server.id) return
        val cur = _uiState.value
        val targetSeasonId = cur.selectedSeasonId ?: item.seasonId ?: return
        val matchesCurrentSeries = cur.currentItem?.id == item.seriesId ||
            cur.currentItem?.seriesId == item.seriesId ||
            cur.episodes.any { it.id == item.id }
        if (!matchesCurrentSeries) return
        val refreshed = runCatching {
            graph.serverRepository.episodes(server, targetSeasonId, item.seriesId)
        }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return
        val latestState = _uiState.value
        if (latestState.selectedSeasonId != targetSeasonId) return
        val (mergedWithDb, _) = mergeEpisodesWithLocalPositions(server.id, refreshed)
        val localPlayedEp = latestState.episodes.firstOrNull { it.id == item.id }
        val mergedEpisodes = if (localPlayedEp != null &&
            !localPlayedEp.userDataPlayed &&
            (localPlayedEp.playbackPositionTicks ?: 0L) > 0L
        ) {
            mergedWithDb.map { srvEp ->
                if (srvEp.id == item.id && !srvEp.userDataPlayed && (srvEp.playbackPositionTicks ?: 0L) <= 0L) {
                    srvEp.copy(playbackPositionTicks = localPlayedEp.playbackPositionTicks)
                } else {
                    srvEp
                }
            }
        } else {
            mergedWithDb
        }
        val nextLastPlayedId = latestState.lastPlayedEpisodeId ?: item.id
        val activeEp = resolveCurrentWatchingEpisode(mergedEpisodes, latestState.currentItem, nextLastPlayedId)
        val nextCurrentItem = if (latestState.currentItem?.type == ItemType.EPISODE && activeEp != null) {
            syncCurrentEpisodeMetadata(latestState.currentItem, activeEp)
        } else latestState.currentItem
        val updatedPreview = if (latestState.currentItem?.type == ItemType.SERIES && activeEp != null) {
            val prev = latestState.detailsPreviewEpisode
            if (prev != null && prev.id == activeEp.id && activeEp.mediaVersions.isEmpty()) {
                activeEp.copy(mediaVersions = prev.mediaVersions)
            } else if (activeEp.mediaVersions.isEmpty() || activeEp.mediaVersions.all { it.audioTracks.isEmpty() }) {
                val fetchedDetail = runCatching { graph.serverRepository.itemDetail(server, activeEp.id) }.getOrNull()
                if (fetchedDetail != null &&
                    !fetchedDetail.userDataPlayed &&
                    (fetchedDetail.playbackPositionTicks ?: 0L) <= 0L &&
                    (activeEp.playbackPositionTicks ?: 0L) > 0L
                ) {
                    fetchedDetail.copy(playbackPositionTicks = activeEp.playbackPositionTicks)
                } else {
                    fetchedDetail ?: activeEp
                }
            } else activeEp
        } else {
            latestState.detailsPreviewEpisode?.let { prev ->
                mergedEpisodes.firstOrNull { it.id == prev.id } ?: prev
            }
        }
        val afterRefresh = _uiState.value
        if (epoch != accountEpoch || detailServer()?.id != server.id || afterRefresh.selectedSeasonId != targetSeasonId) return
        _uiState.value = afterRefresh.copy(
            currentItem = nextCurrentItem,
            episodes = mergedEpisodes,
            lastPlayedEpisodeId = nextLastPlayedId,
            detailsPreviewEpisode = updatedPreview,
        )
    }

    /** cineark://open deep link。 */
    fun deepLinkOpen(itemId: String) {
        playbackJob?.cancel()
        playbackJob = viewModelScope.launch {
            val server = _uiState.value.activeServer ?: graph.serverRepository.activeServer() ?: return@launch
            val item = graph.serverRepository.itemDetail(server, itemId)
                ?: runCatching { graph.serverRepository.browse(server).firstOrNull { it.id == itemId } }.getOrNull()
                ?: return@launch
            ensureActive()
            currentDetailServer = server
            if (_uiState.value.currentItem?.id != item.id) {
                _uiState.value = _uiState.value.copy(currentItem = item)
            }
            startPlayback(server, item)
            _navigateToPlayer.value += 1
        }
    }

    /** 清空搜索结果与进行中的搜索请求。 */
    fun clearSearch() {
        searchJob?.cancel()
        _uiState.value = _uiState.value.copy(
            searchLoading = false,
            lastSearchQuery = "",
            error = null,
            serverSearchResults = emptyList(),
            crossServerSearchGroups = emptyList(),
            searchResults = emptyList(),
        )
    }

    /** 关键词实时搜索：保留上一帧结果防闪烁，并发增量刷新当前/全部已登录媒体库与 TMDB/外部源。 */
    fun search(query: String) {
        val q = query.trim()
        if (q.isEmpty()) {
            clearSearch()
            return
        }
        val st = settingsStore.state.value
        val (useLibrarySearch, useTmdbSearch) = AppSettingsStore.parseSearchTargets(st.searchSource)
        val crossServer = st.crossServerSearch
        val active = _uiState.value.activeServer
        val allServers = _uiState.value.servers
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                searchLoading = true,
                error = null,
                serverSearchResults = if (useLibrarySearch) _uiState.value.serverSearchResults else emptyList(),
                crossServerSearchGroups = if (useLibrarySearch && crossServer) _uiState.value.crossServerSearchGroups else emptyList(),
                searchResults = if (useTmdbSearch) _uiState.value.searchResults else emptyList(),
            )
            coroutineScope {
                if (useLibrarySearch) launch {
                    val targets = if (crossServer) {
                        val authed = allServers.filter { !it.accessToken.isNullOrBlank() }
                        val ordered = if (active != null) {
                            listOf(active) + authed.filterNot { it.id == active.id }
                        } else authed
                        ordered.ifEmpty { listOfNotNull(active) }
                    } else {
                        listOfNotNull(active)
                    }
                    if (targets.isNotEmpty()) {
                        val perServer = targets.map { srv ->
                            async {
                                srv to runCatching { graph.serverRepository.search(srv, q, 30) }
                                    .getOrDefault(emptyList())
                            }
                        }.awaitAll()
                        ensureActive()
                        val groups = perServer
                            .filter { it.second.isNotEmpty() }
                            .map { CrossServerSearchGroup(it.first, it.second) }
                        val merged = groups.flatMap { it.items }.distinctBy { it.id }
                        _uiState.value = _uiState.value.copy(
                            serverSearchResults = merged,
                            crossServerSearchGroups = if (crossServer) groups else emptyList(),
                            lastSearchQuery = q,
                        )
                    } else {
                        _uiState.value = _uiState.value.copy(
                            serverSearchResults = emptyList(),
                            crossServerSearchGroups = emptyList(),
                            lastSearchQuery = q,
                        )
                    }
                }
                if (useTmdbSearch) launch {
                    val hits = runCatching { graph.metadataRepository.search(q) }.getOrDefault(emptyList())
                    ensureActive()
                    _uiState.value = _uiState.value.copy(
                        searchResults = hits,
                        lastSearchQuery = q,
                    )
                }
            }
            ensureActive()
            _uiState.value = _uiState.value.copy(
                searchLoading = false,
                lastSearchQuery = q,
            )
        }
    }

    /** 从搜索命中打开详情：拉聚合元数据。 */
    fun openSearchHit(hit: app.cineark.tv.feature.metadata.providers.TmdbProvider.SearchHit) {
        searchJob?.cancel()
        detailJob?.cancel()
        prefetchJob?.cancel()
        currentDetailServer = _uiState.value.activeServer
        detailJob = viewModelScope.launch {
            // 搜索结果无服务器流：清 currentItem，避免详情页误用上一个库条目的播放目标。
            _uiState.value = _uiState.value.copy(
                metadata = null,
                currentItem = null,
                currentItemFavoriteOverride = null,
                similarItems = emptyList(),
                seasons = emptyList(),
                episodes = emptyList(),
                selectedSeasonId = null,
                detailsNotice = null,
                externalVideos = emptyList(),
                loading = true,
            )
            runCatching {
                val enabledSources = AppSettingsStore.parseRatingSources(settingsStore.state.value.ratingSources)
                if (hit.mediaType == "wiki") {
                    graph.metadataRepository.fetchForItem(
                        title = hit.title,
                        year = hit.year,
                        isTv = null,
                        enabledRatingSources = enabledSources,
                    )
                } else if (hit.id > 0L) {
                    graph.metadataRepository.fetchForItem(
                        title = hit.title,
                        year = hit.year,
                        isTv = hit.mediaType == "tv",
                        tmdbId = hit.id,
                        enabledRatingSources = enabledSources,
                    )
                } else {
                    graph.metadataRepository.fetchForItem(
                        title = hit.title,
                        year = hit.year,
                        isTv = null,
                        enabledRatingSources = enabledSources,
                    )
                }
            }
                .onSuccess { md ->
                    val active = _uiState.value.activeServer
                    _uiState.value = _uiState.value.copy(
                        metadata = md,
                        loading = false,
                        error = if (md == null) "未找到匹配元数据（检查 TMDB Key 或片名）" else null,
                    )
                    if (active != null) {
                        val fallbackTypes = when (hit.mediaType) {
                            "tv" -> listOf(ItemType.SERIES)
                            "movie" -> listOf(ItemType.MOVIE)
                            else -> listOf(ItemType.MOVIE, ItemType.SERIES)
                        }
                        val sim = graph.serverRepository.similarItemsWithFallback(
                            server = active,
                            itemId = "",
                            genres = md?.genres.orEmpty(),
                            types = fallbackTypes,
                            excludeIds = emptySet(),
                            limit = 12,
                        )
                        if (_uiState.value.currentItem == null && _uiState.value.metadata === md) {
                            _uiState.value = _uiState.value.copy(similarItems = sim)
                        }
                    }
                }
                .onFailure { e -> _uiState.value = _uiState.value.copy(loading = false, error = e.message) }
        }
    }

    /**
     * 打开首页 TMDB / 豆瓣公共榜单条目详情：
     * 1) 立即展示榜单基础元信息，2) 并发拉取完整 TMDB/豆瓣/维基详情，3) 自动在已配置服务器中匹配可播放条目。
     */
    fun openChartWork(work: ChartWork) {
        searchJob?.cancel()
        prefetchJob?.cancel()
        val active = _uiState.value.activeServer
        currentDetailServer = active
        val initialMd = AggregatedMetadata(
            title = work.title,
            year = work.year,
            overview = work.overview,
            posterUrl = work.posterUrl,
            backdropUrl = work.backdropUrl ?: work.posterUrl,
            ratings = Ratings(
                tmdb = if (work.source == ChartSource.TMDB) work.rating else null,
                douban = if (work.source == ChartSource.DOUBAN) work.rating else null,
            ),
            externalIds = ExternalIds(
                tmdb = work.tmdbId?.toString(),
                douban = work.doubanId,
            ),
        )
        crossServerVersionJob?.cancel()
        detailJob?.cancel()
        _uiState.value = _uiState.value.copy(
            currentItem = null,
            currentItemFavoriteOverride = null,
            metadata = initialMd,
            similarItems = emptyList(),
            seasons = emptyList(),
            episodes = emptyList(),
            selectedSeasonId = null,
            lastPlayedEpisodeId = null,
            detailsPreviewEpisode = null,
            detailsNotice = null,
            externalVideos = emptyList(),
            crossServerVersions = emptyList(),
            crossServerSearching = false,
            crossServerServerCount = 0,
            loading = true,
            error = null,
        )
        val allServers = _uiState.value.servers
        val crossServer = settingsStore.state.value.crossServerSearch
        detailJob = viewModelScope.launch {
            coroutineScope {
                val mdDef = async {
                    val enabledSources = AppSettingsStore.parseRatingSources(settingsStore.state.value.ratingSources)
                    val fetched = runCatching {
                        graph.metadataRepository.fetchForItem(
                            title = work.title,
                            year = work.year,
                            isTv = work.mediaType == ChartMediaType.SERIES,
                            tmdbId = work.tmdbId,
                            doubanId = work.doubanId,
                            enabledRatingSources = enabledSources,
                        )
                    }.getOrNull()
                    if (fetched != null) {
                        fetched.copy(
                            overview = fetched.overview ?: work.overview,
                            posterUrl = fetched.posterUrl ?: work.posterUrl,
                            backdropUrl = fetched.backdropUrl ?: work.backdropUrl ?: fetched.posterUrl ?: work.posterUrl,
                            ratings = fetched.ratings.copy(
                                tmdb = fetched.ratings.tmdb ?: if (work.source == ChartSource.TMDB) work.rating else null,
                                douban = fetched.ratings.douban ?: if (work.source == ChartSource.DOUBAN) work.rating else null,
                            ),
                            externalIds = fetched.externalIds.copy(
                                tmdb = fetched.externalIds.tmdb ?: work.tmdbId?.toString(),
                                douban = fetched.externalIds.douban ?: work.doubanId,
                            ),
                        )
                    } else initialMd
                }
                val matchDef = async {
                    val searchServers = if (crossServer) {
                        val authed = allServers.filter { !it.accessToken.isNullOrBlank() }
                        if (active != null) listOf(active) + authed.filterNot { it.id == active.id } else authed
                    } else listOfNotNull(active)
                    var hitPair: Pair<MediaServer, LibraryItem>? = null
                    for (srv in searchServers) {
                        val candidates = runCatching { graph.serverRepository.search(srv, work.title, 15) }
                            .getOrDefault(emptyList())
                        val matched = matchServerItemForChartWork(work, candidates)
                        if (matched != null) {
                            val detail = runCatching { graph.serverRepository.itemDetail(srv, matched.id) }.getOrNull() ?: matched
                            hitPair = srv to detail
                            break
                        }
                    }
                    hitPair
                }

                val matchedPair = matchDef.await()
                if (matchedPair != null) {
                    val (matchedSrv, fullItem) = matchedPair
                    currentDetailServer = matchedSrv
                    val favOverride = if (matchedSrv.id != active?.id) {
                        runCatching { graph.serverRepository.favorites(matchedSrv).any { it.id == fullItem.id } }.getOrNull()
                    } else null
                    val similar = graph.serverRepository.similarItemsWithFallback(
                        server = matchedSrv,
                        itemId = resolveSimilarTargetId(fullItem),
                        genres = fullItem.genres,
                        types = resolveSimilarFallbackTypes(fullItem.type),
                        excludeIds = setOfNotNull(fullItem.id, fullItem.seriesId),
                        limit = 12,
                    )
                    _uiState.value = _uiState.value.copy(
                        currentItem = fullItem,
                        currentItemFavoriteOverride = favOverride,
                        similarItems = similar,
                    )
                    if (settingsStore.state.value.mediaPrefetch) {
                        prefetchJob?.cancel()
                        prefetchJob = viewModelScope.launch { prefetchForItem(matchedSrv, fullItem) }
                    }
                }
                val md = mdDef.await()
                _uiState.value = _uiState.value.copy(
                    metadata = md,
                    loading = false,
                    error = null,
                )
                if (matchedPair == null && active != null) {
                    val chartTypes = if (work.mediaType == ChartMediaType.SERIES) {
                        listOf(ItemType.SERIES)
                    } else {
                        listOf(ItemType.MOVIE)
                    }
                    val fallbackSimilar = graph.serverRepository.similarItemsWithFallback(
                        server = active,
                        itemId = "",
                        genres = md.genres,
                        types = chartTypes,
                        excludeIds = emptySet(),
                        limit = 12,
                    )
                    if (_uiState.value.currentItem == null && _uiState.value.metadata === md) {
                        _uiState.value = _uiState.value.copy(similarItems = fallbackSimilar)
                    }
                }
            }
        }
    }

    private val externalVideoProvider by lazy { ExternalVideoProvider(graph.httpClient) }

    /**
     * 生成「每日推荐」Hero 精选条目：
     * 按设置项「首页推荐过滤」筛选后，优先挑选具备高清 Backdrop + 简介的电影/剧集，并按当日日期种子轮换排序。
     */
    private fun buildDailyHeroItems(
        pool: List<LibraryItem>,
        filter: String = settingsStore.state.value.homeRecFilter,
        sections: List<app.cineark.tv.feature.server.HomeLibrarySection> = _uiState.value.librarySections,
    ): List<LibraryItem> {
        val excludedIds = computeExcludedViewItemIds(sections, filter)
        val filtered = filterHeroCandidates(pool, filter, excludedIds)
        if (filtered.isEmpty()) return emptyList()
        val withBackdrop = filtered.filter { !it.backdropUrl.isNullOrBlank() }
        val base = (withBackdrop.ifEmpty { filtered }).distinctBy { it.id }
        val rich = base.filter { !it.overview.isNullOrBlank() || !it.logoUrl.isNullOrBlank() }
        val ordered = if (rich.size >= 6) rich else base
        val daySeed = java.time.LocalDate.now().toEpochDay()
        return ordered.shuffled(java.util.Random(daySeed)).take(12)
    }

    /**
     * Hero 缩略图焦点切换：防抖 700ms 后自动拉取 IMDb/TMDB 评分聚合信息，
     * 并解析本地预告片 / RemoteTrailers / IMDb / 豆瓣直链宣传片用于背景自动静默播发。
     */
    fun onHeroItemFocused(item: LibraryItem) {
        if (settingsStore.state.value.hideHomeRecommendations) return
        currentHeroFocusId = item.id
        heroFocusJob?.cancel()
        val cachedMeta = heroMetaCache[item.id]
        val cachedTrailerEntry = heroTrailerCache[item.id]
        val cachedTrailer = cachedTrailerEntry?.takeIf {
            System.currentTimeMillis() - it.storedAtMs < CachePolicy.TRAILER_MEMORY_TTL_MS
        }?.value
        if (cachedTrailerEntry != null && cachedTrailer == null) {
            heroTrailerCache.remove(item.id)
        }
        _heroMetadata.value = cachedMeta
        _heroTrailerUrl.value = cachedTrailer
        val server = _uiState.value.activeServer
        heroFocusJob = viewModelScope.launch {
            kotlinx.coroutines.delay(700)
            if (currentHeroFocusId != item.id) return@launch
            val queryName = item.seriesName?.takeIf { it.isNotBlank() } ?: item.name
            val isTv = item.type == ItemType.SERIES || item.type == ItemType.EPISODE || item.type == ItemType.SEASON
            val enabledSources = AppSettingsStore.parseRatingSources(settingsStore.state.value.ratingSources)
            val md = cachedMeta ?: runCatching {
                graph.metadataRepository.fetchForItem(
                    title = queryName,
                    year = item.year,
                    isTv = isTv,
                    imdbId = item.imdbId,
                    tmdbId = item.tmdbId?.toLongOrNull(),
                    doubanId = item.doubanId,
                    genres = item.genres,
                    enabledRatingSources = enabledSources,
                )
            }.getOrNull()
            ensureActive()
            if (md != null) heroMetaCache[item.id] = md
            if (currentHeroFocusId != item.id) return@launch
            if (md != null) {
                _heroMetadata.value = md
            }
            if (cachedTrailer != null) return@launch
            val trailerUrl = resolveTrailerUrl(server, item, md)
            ensureActive()
            if (trailerUrl != null) {
                heroTrailerCache[item.id] = TimedValue(trailerUrl, System.currentTimeMillis())
                if (currentHeroFocusId == item.id) {
                    _heroTrailerUrl.value = trailerUrl
                }
            }
        }
    }

    private suspend fun resolveTrailerUrl(
        server: MediaServer?,
        item: LibraryItem,
        md: AggregatedMetadata?,
    ): String? {
        val directRemote = item.remoteTrailerUrl?.takeIf { isPlayableDirectUrl(it) }
        if (directRemote != null) return directRemote
        if (server != null) {
            val local = runCatching { graph.serverRepository.localTrailers(server, item.id) }.getOrDefault(emptyList())
            val firstLocal = local.firstOrNull()
            if (firstLocal != null) {
                val src = runCatching { graph.serverRepository.playSource(server, firstLocal.id) }.getOrNull()
                if (src != null && src.streamUrl.isNotBlank()) return src.streamUrl
            }
        }
        val imdbId = item.imdbId ?: md?.externalIds?.imdb
        if (!imdbId.isNullOrBlank()) {
            val imdbVideos = runCatching { externalVideoProvider.imdbPlayback(imdbId) }.getOrDefault(emptyList())
            val direct = imdbVideos.firstOrNull { isPlayableDirectUrl(it.url) }?.url ?: imdbVideos.firstOrNull()?.url
            if (!direct.isNullOrBlank()) return direct
        }
        val doubanId = md?.externalIds?.douban
        if (!doubanId.isNullOrBlank()) {
            val dbVideos = runCatching { externalVideoProvider.doubanTrailers(doubanId) }.getOrDefault(emptyList())
            val direct = dbVideos.firstOrNull { it.url.isNotBlank() }?.url
            if (!direct.isNullOrBlank()) return direct
        }
        return null
    }

    private fun isPlayableDirectUrl(url: String): Boolean {
        val lower = url.lowercase()
        if ("youtube.com" in lower || "youtu.be" in lower || "bilibili.com" in lower) return false
        return lower.startsWith("http://") || lower.startsWith("https://")
    }

    /** 载入外部视频（当前条目的 IMDb tt 播放源 / 豆瓣预告片）。 */
    fun loadExternalVideos() {
        val md = _uiState.value.metadata ?: return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(externalVideos = emptyList())
            val tt = md.externalIds.imdb
            val list = mutableListOf<app.cineark.tv.feature.metadata.providers.ExternalVideoProvider.ExternalVideo>()
            if (tt != null) list += runCatching { externalVideoProvider.imdbPlayback(tt) }.getOrDefault(emptyList())
            _uiState.value = _uiState.value.copy(externalVideos = list)
        }
    }

    /** 播放一个外部视频 URL（预告片/IMDb）。 */
    fun playExternal(url: String) {
        playbackJob?.cancel()
        val source = app.cineark.tv.feature.server.PlaySource("ext", url, "mp4", directPlay = true)
        val ctrl = PlayerController(
            context = getApplication(),
            danmakuRepo = danmakuRepo,
            introRepo = introRepo,
            positionDao = graph.playbackPositionDao,
            baseHttpClient = graph.httpClient,
        )
        ctrl.setOnPlaybackEnded { _playbackCompleted.value += 1 }
        val isHls = source.streamUrl.contains(".m3u8", ignoreCase = true)
        val bufferConfig = resolvePlaybackBufferConfig(
            settings = settingsStore.state.value,
            streamBitrateBps = null,
            largeMemoryClassMb = queryLargeMemoryClassMb(getApplication()),
            totalRamMb = queryTotalRamMb(getApplication()),
            isHls = isHls,
        )
        ctrl.prepare(source = source, bufferConfig = bufferConfig)
        val title = _uiState.value.externalVideos.firstOrNull { it.url == url }?.title ?: "预告片"
        publishPlayback(ctrl, LibraryItem("ext", title, app.cineark.tv.feature.server.ItemType.OTHER))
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
        if (playbackJob?.isActive == true) _uiState.value = _uiState.value.copy(loading = false)
        playbackJob?.cancel()
        prefetchJob?.cancel()
        windowFocusTracker.reset()
        autoNextSuppressedItemId = null
        _controller.value?.release()
        _controller.value = null
        _currentSession.value = null
    }

    /** 检查 GitHub Releases 更新并自动下载安装匹配 ABI 的安装包（含 SHA-256 校验与进度提示）。 */
    fun checkUpdate() {
        if (updateJob?.isActive == true) return
        val ctx = getApplication<android.app.Application>().applicationContext
        updateJob = viewModelScope.launch {
            if (!app.cineark.tv.feature.update.GithubReleaseUpdater.isConfigured()) {
                _uiState.value = _uiState.value.copy(updateStatus = "暂未配置更新通道")
                return@launch
            }
            _uiState.value = _uiState.value.copy(updateStatus = "正在检查 GitHub 更新…")
            cacheMetaPrefs.edit().putLong(KEY_LAST_AUTO_UPDATE_CHECK_MS, System.currentTimeMillis()).apply()
            val curVersion = app.cineark.tv.BuildConfig.VERSION_NAME
            val rel = runCatching {
                app.cineark.tv.feature.update.GithubReleaseUpdater.latestRelease(http = graph.httpClient)
            }.getOrNull()
            when {
                rel == null -> _uiState.value = _uiState.value.copy(updateStatus = "检查失败（请检查网络或 GitHub 连通性）")
                app.cineark.tv.feature.update.GithubReleaseUpdater.isNewerVersion(rel.tag, curVersion) -> {
                    _uiState.value = _uiState.value.copy(
                        updateStatus = "发现新版本 ${rel.tag}，正在准备下载…",
                        availableUpdateTag = rel.tag,
                    )
                    runCatching {
                        app.cineark.tv.feature.update.UpdateCoordinator.downloadAndInstall(
                            ctx = ctx,
                            release = rel,
                            http = graph.httpClient,
                            onProgress = { pct ->
                                _uiState.value = _uiState.value.copy(
                                    updateStatus = "正在下载 ${rel.tag}… $pct%",
                                )
                            },
                        )
                    }.onSuccess { outcome ->
                        val msg = when (outcome) {
                            app.cineark.tv.feature.update.UpdateCoordinator.UpdateInstallOutcome.PERMISSION_REQUIRED ->
                                "请先允许「安装未知应用」权限后重试下载 ${rel.tag}"
                            app.cineark.tv.feature.update.UpdateCoordinator.UpdateInstallOutcome.LAUNCHED_INSTALLER ->
                                "已启动 ${rel.tag} 安装程序"
                        }
                        _uiState.value = _uiState.value.copy(updateStatus = msg)
                    }.onFailure {
                        _uiState.value = _uiState.value.copy(updateStatus = "更新失败：${it.message}")
                    }
                }
                else -> _uiState.value = _uiState.value.copy(
                    updateStatus = "已是最新版本（v$curVersion）",
                    availableUpdateTag = null,
                )
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        stopPlayback()
    }

    companion object {
        private const val KEY_LAST_AUTO_UPDATE_CHECK_MS = "last_auto_update_check_at"

        /** 合并单条完整详情时保留缺失静态字段，但始终以 fresh 权威 UserData（已看/续播进度）为准。 */
        internal fun mergeLibraryItemPreservingExisting(base: LibraryItem, fresh: LibraryItem): LibraryItem =
            fresh.copy(
                year = fresh.year ?: base.year,
                overview = fresh.overview?.takeIf { it.isNotBlank() } ?: base.overview,
                runTicks = fresh.runTicks ?: base.runTicks,
                imageTag = fresh.imageTag ?: base.imageTag,
                parentIndexNumber = fresh.parentIndexNumber ?: base.parentIndexNumber,
                indexNumber = fresh.indexNumber ?: base.indexNumber,
                unplayedItemCount = fresh.unplayedItemCount ?: base.unplayedItemCount,
                seriesName = fresh.seriesName?.takeIf { it.isNotBlank() } ?: base.seriesName,
                status = fresh.status?.takeIf { it.isNotBlank() } ?: base.status,
                endYear = fresh.endYear ?: base.endYear,
                officialRating = fresh.officialRating?.takeIf { it.isNotBlank() } ?: base.officialRating,
                resolution = fresh.resolution ?: base.resolution,
                videoRange = fresh.videoRange ?: base.videoRange,
                audioSummary = fresh.audioSummary ?: base.audioSummary,
                studios = fresh.studios.ifEmpty { base.studios },
                people = fresh.people.ifEmpty { base.people },
                castMembers = fresh.castMembers.ifEmpty { base.castMembers },
                mediaVersions = fresh.mediaVersions.ifEmpty { base.mediaVersions },
                backdropUrl = fresh.backdropUrl ?: base.backdropUrl,
                logoUrl = fresh.logoUrl ?: base.logoUrl,
                genres = fresh.genres.ifEmpty { base.genres },
                communityRating = fresh.communityRating ?: base.communityRating,
                criticRating = fresh.criticRating ?: base.criticRating,
                imdbId = fresh.imdbId ?: base.imdbId,
                tmdbId = fresh.tmdbId ?: base.tmdbId,
                tvdbId = fresh.tvdbId ?: base.tvdbId,
                remoteTrailerUrl = fresh.remoteTrailerUrl ?: base.remoteTrailerUrl,
                seriesId = fresh.seriesId ?: base.seriesId,
                seasonId = fresh.seasonId ?: base.seasonId,
                chapters = fresh.chapters.ifEmpty { base.chapters },
                doubanId = fresh.doubanId ?: base.doubanId,
                trickplay = fresh.trickplay.ifEmpty { base.trickplay },
            )

        /** 统一续播位置解析：优先服务器未完播进度；服务器已标已看时不复活本地旧进度。 */
        internal fun resolveResumePositionMs(
            overrideResumeMs: Long?,
            serverPlayed: Boolean,
            serverResumeMs: Long,
            localPosition: app.cineark.tv.core.player.db.PlaybackPosition?,
            durationMs: Long,
        ): Long {
            if (overrideResumeMs != null) return overrideResumeMs.coerceAtLeast(0L)
            val validServerResume = if (serverResumeMs > 0L && (durationMs <= 0L || serverResumeMs < durationMs * 0.90)) {
                serverResumeMs
            } else 0L
            if (validServerResume > 0L) return validServerResume
            if (serverPlayed) return 0L
            val local = localPosition ?: return 0L
            if (local.watched || local.positionMs <= 0L) return 0L
            val effectiveDur = if (durationMs > 0L) durationMs else local.durationMs
            return if (effectiveDur <= 0L || local.positionMs < effectiveDur * 0.90) local.positionMs else 0L
        }

        /** 相似推荐目标 ID：单集/季统一映射为所属剧集 seriesId，避免向服务端传入 Episode ID 返回空数组。 */
        internal fun resolveSimilarTargetId(item: LibraryItem): String =
            if ((item.type == ItemType.EPISODE || item.type == ItemType.SEASON) && !item.seriesId.isNullOrBlank()) {
                item.seriesId
            } else {
                item.id
            }

        /** 兜底相似推荐查询类型：电影推电影，剧集/单集/季推剧集，其余推电影与剧集。 */
        internal fun resolveSimilarFallbackTypes(type: ItemType?): List<ItemType> = when (type) {
            ItemType.MOVIE -> listOf(ItemType.MOVIE)
            ItemType.SERIES, ItemType.EPISODE, ItemType.SEASON -> listOf(ItemType.SERIES)
            else -> listOf(ItemType.MOVIE, ItemType.SERIES)
        }

        /** 仅当异步操作的目标条目仍属于当前详情页时才弹提示，避免切页后晚回包误弹。 */
        internal fun shouldEmitDetailsNoticeForItem(
            targetItem: LibraryItem,
            currentItem: LibraryItem?,
        ): Boolean {
            val cur = currentItem ?: return false
            if (cur.id == targetItem.id) return true
            if (!targetItem.seriesId.isNullOrBlank() && cur.id == targetItem.seriesId) return true
            if (!targetItem.seriesId.isNullOrBlank() && cur.seriesId == targetItem.seriesId) return true
            return false
        }

        /** 将 Emby/Jellyfin 媒体库视图 collectionType 映射为 browsePage 类型筛选；空列表表示直接列举目录子项。 */
        internal fun resolveLibraryViewTypes(collectionType: String?): List<ItemType> =
            when (collectionType?.trim()?.lowercase()) {
                "movies" -> listOf(ItemType.MOVIE)
                "tvshows" -> listOf(ItemType.SERIES)
                "music" -> listOf(ItemType.MUSIC)
                "boxsets", "playlists", "homevideos", "books", "photos" -> emptyList()
                else -> listOf(ItemType.MOVIE, ItemType.SERIES)
            }

        /** 根据「首页推荐过滤」中勾选的屏蔽媒体库，收集所属条目的 ID 集合。 */
        internal fun computeExcludedViewItemIds(
            sections: List<app.cineark.tv.feature.server.HomeLibrarySection>,
            filter: String,
        ): Set<String> {
            val tokens = filter.split(',', '，').map { it.trim() }.filter { it.isNotEmpty() && it != "未设置" }
            if (tokens.isEmpty() || sections.isEmpty()) return emptySet()
            val excludedSet = tokens.map { it.lowercase() }.toSet()
            return sections
                .filter { sec ->
                    sec.view.name.trim().lowercase() in excludedSet ||
                        sec.view.id.trim().lowercase() in excludedSet
                }
                .flatMap { it.items }
                .map { it.id }
                .toSet()
        }

        /** 按「首页推荐过滤」规则筛选 Hero 候选池：支持多选类型（电影/剧集）、屏蔽媒体库条目与屏蔽关键词（分级/类型）。 */
        internal fun filterHeroCandidates(
            pool: List<LibraryItem>,
            filter: String,
            excludedItemIds: Set<String> = emptySet(),
        ): List<LibraryItem> {
            if (pool.isEmpty()) return emptyList()
            val f = filter.trim()
            if (f.isEmpty() || f == "未设置") return pool
            val tokens = f.split(',', '，').map { it.trim() }.filter { it.isNotEmpty() }
            if (tokens.isEmpty()) return pool
            val wantMovies = tokens.any { it == "仅电影" || it == "电影" }
            val wantSeries = tokens.any { it == "仅剧集" || it == "剧集" }
            val excludeTokens = tokens
                .filterNot { it == "仅电影" || it == "电影" || it == "仅剧集" || it == "剧集" || it == "未设置" }
                .map { it.lowercase() }
            return pool.filter { item ->
                if (item.id in excludedItemIds) return@filter false
                val typeOk = when {
                    wantMovies && !wantSeries -> item.type == ItemType.MOVIE
                    wantSeries && !wantMovies -> item.type == ItemType.SERIES || item.type == ItemType.EPISODE
                    else -> true
                }
                if (!typeOk) return@filter false
                if (excludeTokens.isEmpty()) return@filter true
                val rating = item.officialRating?.trim()?.lowercase().orEmpty()
                val genres = item.genres.map { it.trim().lowercase() }
                excludeTokens.none { tok ->
                    (rating.isNotEmpty() && rating == tok) || genres.any { g -> g == tok || tok in g }
                }
            }
        }

        /** 将首页公共榜单条目匹配到服务器可播库条目（优先 TMDB ID 精确匹配，其次标题+类型+年份）。 */
        internal fun matchServerItemForChartWork(
            work: ChartWork,
            candidates: List<LibraryItem>,
        ): LibraryItem? {
            if (candidates.isEmpty()) return null
            val expectedType = if (work.mediaType == ChartMediaType.MOVIE) ItemType.MOVIE else ItemType.SERIES
            val tmdbStr = work.tmdbId?.toString()
            if (!tmdbStr.isNullOrBlank()) {
                val byId = candidates.firstOrNull { it.tmdbId == tmdbStr && it.type == expectedType }
                    ?: candidates.firstOrNull { it.tmdbId == tmdbStr }
                if (byId != null) return byId
            }
            val targetTitle = normalizeTitle(work.title)
            if (targetTitle.isBlank()) return null
            val typed = candidates.filter { it.type == expectedType }
            val pool = typed.ifEmpty { candidates.filter { it.type == ItemType.MOVIE || it.type == ItemType.SERIES } }
            return pool.firstOrNull { item ->
                val titleMatch = normalizeTitle(item.name) == targetTitle ||
                    normalizeTitle(item.seriesName.orEmpty()) == targetTitle
                val yearMatch = work.year == null || item.year == null || kotlin.math.abs(work.year - item.year) <= 1
                titleMatch && yearMatch
            }
        }

        private fun normalizeTitle(raw: String): String =
            raw.trim().lowercase().replace(Regex("[\\s·:：\\-—_!！?？,，.。'\"()（）]"), "")

        /** 合并 TMDB 演职员与服务器演职员（保留 serverPersonId 及头像兜底）。 */
        internal fun mergeCastMembers(
            tmdbCast: List<CastMember>,
            serverCast: List<CastMember>,
        ): List<CastMember> {
            if (tmdbCast.isEmpty()) return serverCast
            if (serverCast.isEmpty()) return tmdbCast
            val byName = serverCast.associateBy { normalizeTitle(it.name) }
            return tmdbCast.map { tm ->
                val srv = byName[normalizeTitle(tm.name)]
                if (srv != null) {
                    tm.copy(
                        serverPersonId = tm.serverPersonId ?: srv.serverPersonId,
                        profileUrl = tm.profileUrl ?: srv.profileUrl,
                        character = tm.character ?: srv.character,
                    )
                } else tm
            }
        }

        /** 组装 Emby/Jellyfin AnyProviderIdEquals 查询参数（tmdb.X / imdb.ttX / tvdb.X）。 */
        internal fun buildProviderIdQueries(
            tmdbId: String? = null,
            imdbId: String? = null,
            tvdbId: String? = null,
        ): List<String> = buildList {
            tmdbId?.trim()?.takeIf { it.isNotEmpty() }?.let { add("tmdb.$it") }
            imdbId?.trim()?.takeIf { it.isNotEmpty() }?.let { add("imdb.$it") }
            tvdbId?.trim()?.takeIf { it.isNotEmpty() }?.let { add("tvdb.$it") }
        }

        /** 跨服务器条目匹配：优先 TMDB/IMDb ID 精确匹配，其次标题/原名+年份匹配。 */
        internal fun matchCrossServerItem(
            title: String,
            originalTitle: String? = null,
            year: Int? = null,
            tmdbId: String? = null,
            imdbId: String? = null,
            expectedType: ItemType? = null,
            candidates: List<LibraryItem>,
        ): LibraryItem? {
            if (candidates.isEmpty()) return null
            val typed = if (expectedType != null) candidates.filter { it.type == expectedType } else candidates
            val pool = typed.ifEmpty { candidates }
            if (!tmdbId.isNullOrBlank()) {
                pool.firstOrNull { it.tmdbId == tmdbId }?.let { return it }
            }
            if (!imdbId.isNullOrBlank()) {
                pool.firstOrNull { it.imdbId.equals(imdbId, ignoreCase = true) }?.let { return it }
            }
            val targets = listOfNotNull(
                normalizeTitle(title).takeIf { it.isNotEmpty() },
                originalTitle?.let { normalizeTitle(it) }?.takeIf { it.isNotEmpty() },
            )
            if (targets.isEmpty()) return null
            return pool.firstOrNull { item ->
                val itemNames = listOfNotNull(
                    normalizeTitle(item.name).takeIf { it.isNotEmpty() },
                    item.seriesName?.let { normalizeTitle(it) }?.takeIf { it.isNotEmpty() },
                )
                val nameMatch = targets.any { t -> t in itemNames }
                val yearMatch = year == null || item.year == null || kotlin.math.abs(year - item.year) <= 1
                nameMatch && yearMatch
            }
        }

        internal fun buildCrossServerCandidates(
            server: MediaServer,
            item: LibraryItem,
            labelPrefix: String = "",
        ): List<CrossServerVersionCandidate> {
            val serverTitle = server.name.ifBlank { server.baseUrl }
            val userPart = server.username?.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
            val label = "$labelPrefix$serverTitle$userPart"
            if (item.mediaVersions.isEmpty()) {
                val res = item.resolution ?: "默认流"
                val detail = listOfNotNull(item.videoRange, item.audioSummary).joinToString(" · ")
                return listOf(
                    CrossServerVersionCandidate(
                        key = "${server.id}:${item.id}:default",
                        server = server,
                        item = item,
                        version = null,
                        serverLabel = label,
                        displayName = item.name,
                        resolutionSpec = res,
                        detailSpec = detail.ifBlank { "默认播放流" },
                    ),
                )
            }
            return item.mediaVersions.mapIndexed { idx, ver ->
                val mbps = ver.bitrate?.let {
                    if (it >= 1_000_000L) "%.1f Mbps".format(it / 1_000_000.0) else "${it / 1000L} kbps"
                }
                val sizeStr = ver.sizeBytes?.let { bytes ->
                    val gb = bytes / (1024.0 * 1024.0 * 1024.0)
                    if (gb >= 1.0) "%.1f GB".format(gb) else "${bytes / (1024 * 1024)} MB"
                }
                val resHead = listOfNotNull(ver.resolution ?: ver.name, mbps).joinToString(" · ")
                val detail = listOfNotNull(ver.videoCodec, ver.container?.uppercase(), sizeStr).joinToString(" / ")
                CrossServerVersionCandidate(
                    key = "${server.id}:${item.id}:${ver.id}:$idx",
                    server = server,
                    item = item,
                    version = ver,
                    serverLabel = label,
                    displayName = ver.name,
                    resolutionSpec = resHead.ifBlank { ver.name },
                    detailSpec = detail.ifBlank { item.name },
                )
            }
        }

        /** 解析详情页「当前在看」与续播目标单集：优先最新播放集，若已完播则顺延到下一未看集。 */
        internal fun resolveCurrentWatchingEpisode(
            episodes: List<LibraryItem>,
            currentItem: LibraryItem?,
            lastPlayedEpisodeId: String?,
        ): LibraryItem? {
            if (episodes.isEmpty()) return currentItem?.takeIf { it.type == ItemType.EPISODE }
            if (lastPlayedEpisodeId != null) {
                val idx = episodes.indexOfFirst { it.id == lastPlayedEpisodeId }
                if (idx >= 0) {
                    val playedEp = episodes[idx]
                    val inProgress = !playedEp.userDataPlayed && (playedEp.playbackPositionTicks ?: 0L) > 0L
                    if (inProgress) return playedEp
                    if (playedEp.userDataPlayed) {
                        return episodes.drop(idx + 1).firstOrNull { !it.userDataPlayed }
                            ?: episodes.firstOrNull { !it.userDataPlayed && (it.playbackPositionTicks ?: 0L) > 0L }
                            ?: episodes.firstOrNull { !it.userDataPlayed }
                            ?: playedEp
                    }
                    return playedEp
                }
            }
            if (currentItem?.type == ItemType.EPISODE) {
                val curEp = episodes.firstOrNull { it.id == currentItem.id }
                if (curEp != null && !curEp.userDataPlayed && (curEp.playbackPositionTicks ?: 0L) > 0L) {
                    return curEp
                }
            }
            return episodes.firstOrNull { !it.userDataPlayed && (it.playbackPositionTicks ?: 0L) > 0L }
                ?: episodes.firstOrNull { !it.userDataPlayed }
                ?: currentItem?.takeIf { it.type == ItemType.EPISODE }?.let { c ->
                    episodes.firstOrNull { it.id == c.id } ?: c
                }
                ?: episodes.firstOrNull()
        }

        /** 切换详情页当前单集时保留剧集级展示信息（背景图、Logo、演职员、评分与外部 ID）。 */
        internal fun syncCurrentEpisodeMetadata(
            current: LibraryItem,
            targetEpisode: LibraryItem,
        ): LibraryItem = targetEpisode.copy(
            seriesId = targetEpisode.seriesId?.takeIf { it.isNotBlank() } ?: current.seriesId,
            seriesName = targetEpisode.seriesName?.takeIf { it.isNotBlank() } ?: current.seriesName,
            overview = targetEpisode.overview?.takeIf { it.isNotBlank() } ?: current.overview,
            genres = targetEpisode.genres.ifEmpty { current.genres },
            communityRating = targetEpisode.communityRating ?: current.communityRating,
            criticRating = targetEpisode.criticRating ?: current.criticRating,
            studios = targetEpisode.studios.ifEmpty { current.studios },
            officialRating = targetEpisode.officialRating ?: current.officialRating,
            backdropUrl = targetEpisode.backdropUrl ?: current.backdropUrl,
            logoUrl = targetEpisode.logoUrl ?: current.logoUrl,
            castMembers = targetEpisode.castMembers.ifEmpty { current.castMembers },
            people = targetEpisode.people.ifEmpty { current.people },
            year = current.year ?: targetEpisode.year,
            imdbId = current.imdbId ?: targetEpisode.imdbId,
            tmdbId = current.tmdbId ?: targetEpisode.tmdbId,
            doubanId = current.doubanId ?: targetEpisode.doubanId,
            mediaVersions = if (targetEpisode.id == current.id && targetEpisode.mediaVersions.isEmpty()) {
                current.mediaVersions
            } else {
                targetEpisode.mediaVersions
            },
        )

        /** 合并本地 Room 续播进度到媒体条目：仅当条目未标已看、本地未完播且服务端未返回有效进度时补齐。 */
        internal fun mergeLocalPlaybackProgress(
            item: LibraryItem,
            localPos: app.cineark.tv.core.player.db.PlaybackPosition?,
        ): LibraryItem {
            if (localPos == null || item.userDataPlayed || localPos.watched) return item
            if ((item.playbackPositionTicks ?: 0L) > 0L || localPos.positionMs <= 0L) return item
            return item.copy(
                playbackPositionTicks = localPos.positionMs * 10_000L,
                runTicks = item.runTicks ?: localPos.durationMs.takeIf { it > 0L }?.let { it * 10_000L },
            )
        }

        /** 从分集列表与本地续播记录中推断最近一次未完播的单集 ID（供重进剧集详情时定位「当前在看」）。 */
        internal fun inferLatestLocalEpisodeId(
            episodes: List<LibraryItem>,
            localPositions: Map<String, app.cineark.tv.core.player.db.PlaybackPosition>,
        ): String? = episodes
            .filter { !it.userDataPlayed && (it.playbackPositionTicks ?: 0L) > 0L }
            .mapNotNull { ep ->
                val lp = localPositions[ep.id]?.takeIf { !it.watched && it.lastPlayed > 0L } ?: return@mapNotNull null
                ep.id to lp.lastPlayed
            }
            .maxByOrNull { it.second }
            ?.first
    }
}
