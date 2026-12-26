package app.cineark.tv.feature.player

import android.app.Application
import app.cineark.tv.core.auth.AccountIconCatalogRepository
import app.cineark.tv.core.auth.model.AccountAvatar
import app.cineark.tv.core.auth.store.db.ServerAccount
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.data.cache.BoundedLruMap
import app.cineark.tv.core.data.cache.CachePolicy
import app.cineark.tv.core.data.cache.CachedHome
import app.cineark.tv.core.data.cache.LibraryCache
import app.cineark.tv.core.data.home.HomeChartsRepository
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.metadata.AggregatedMetadata
import app.cineark.tv.feature.metadata.MetadataRepository
import app.cineark.tv.feature.metadata.providers.ExternalVideoProvider
import app.cineark.tv.feature.server.HomeLibrarySection
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.ServerRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.util.Random
import java.util.concurrent.ConcurrentHashMap

internal fun MediaServer.cacheScope(): String {
    val identity = listOf(id, type.name, userId, baseUrl, accessToken).joinToString("|") { "${it?.length}:$it" }
    return java.util.UUID.nameUUIDFromBytes(identity.toByteArray()).toString()
}

internal fun CachedHome.isFreshFor(server: MediaServer, now: Long): Boolean =
    accountScope == server.cacheScope() && (items.isNotEmpty() || librarySections.isNotEmpty()) && cachedAtMs > 1L &&
        now - cachedAtMs in 0L until CachePolicy.SERVER_HOME_SOFT_TTL_MS

/**
 * 首页数据、公共榜单、每日推荐 Hero 元数据/预告片缓存与服务器账号资料管理协调器。
 * 独占维护 `homeJob`、`chartsJob`、`heroFocusJob` 及 `heroMetaCache` / `heroTrailerCache`。
 * `loadServerHome()` 的代次递增、切号判定与跨域重置编排由 `MainViewModel` 门面负责。
 */
internal class HomeAndAccountCoordinator(
    private val appContext: Application,
    private val serverRepository: () -> ServerRepository,
    private val accountIconCatalogRepository: () -> AccountIconCatalogRepository,
    private val homeChartsRepository: () -> HomeChartsRepository,
    private val metadataRepository: () -> MetadataRepository,
    private val externalVideoProvider: () -> ExternalVideoProvider,
    private val settingsState: () -> AppSettingsStore.Settings,
    private val scope: CoroutineScope,
    private val readState: () -> MainUiState,
    private val updateState: ((MainUiState) -> MainUiState) -> Unit,
    private val currentEpoch: () -> Long,
    private val onReloadServerHome: (MediaServer?) -> Unit,
    private val reportError: (String, Throwable) -> String,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val onServerRemoved: (MediaServer) -> Unit = {},
    private val sectionRetryDelayMs: Long = 3_200L,
) {
    private data class CachedTrailer(val urls: List<String>, val storedAtMs: Long)

    private val _heroMetadata = MutableStateFlow<AggregatedMetadata?>(null)
    val heroMetadata: StateFlow<AggregatedMetadata?> = _heroMetadata.asStateFlow()

    private val _heroTrailerUrl = MutableStateFlow<String?>(null)
    val heroTrailerUrl: StateFlow<String?> = _heroTrailerUrl.asStateFlow()

    private var homeJob: Job? = null
    private var homeJobSilent: Boolean = false
    private var homeLoadSeq: Long = 0L
    private var activeHomeLoadScope: String? = null
    private var activeHomeSkipCacheRead: Boolean = false
    private var interruptedHomeScope: String? = null
    private var interruptedHomeSkipCacheRead: Boolean = false
    private var loginJob: Job? = null
    private val loginSeq = java.util.concurrent.atomic.AtomicLong(0L)
    private var chartsJob: Job? = null
    private var heroFocusJob: Job? = null
    private var profileSyncJob: Job? = null
    @Volatile
    private var currentHeroFocusId: String? = null
    private val trailerLock = Any()
    private val activeTrailerCandidates = mutableListOf<String>()
    private val failedTrailerUrls = mutableSetOf<String>()
    private var activeTrailerIndex: Int = 0
    private val heroMetaCache = BoundedLruMap<String, AggregatedMetadata>(100)
    private val heroTrailerCache = BoundedLruMap<String, CachedTrailer>(64)
    private val profileSyncedAtMs = ConcurrentHashMap<String, Long>()
    private val fullHomeCachedAtMs = ConcurrentHashMap<String, Long>()

    fun recordHomeCacheTimestamp(server: MediaServer, cachedAtMs: Long) {
        if (cachedAtMs > 0L) {
            fullHomeCachedAtMs[server.cacheScope()] = cachedAtMs
        }
    }

    fun cancelHomeLoad() {
        val hadActive = homeJob?.isActive == true
        val wasSilent = homeJobSilent
        homeJobSilent = false
        activeHomeLoadScope = null
        activeHomeSkipCacheRead = false
        interruptedHomeScope = null
        interruptedHomeSkipCacheRead = false
        homeJob?.cancel()
        homeJob = null
        if (hadActive && !wasSilent) updateState { it.copy(loading = false) }
    }

    /** 起播前暂停在途首页拉取以释放同主机槽位，并记录断点，待退出播放后自动续拉完整首页。 */
    fun cancelHomeLoadForPlayback() {
        heroFocusJob?.cancel()
        val activeScope = activeHomeLoadScope
        val hadActive = homeJob?.isActive == true
        val wasSilent = homeJobSilent
        if (hadActive && activeScope != null) {
            interruptedHomeScope = activeScope
            interruptedHomeSkipCacheRead = activeHomeSkipCacheRead
        }
        homeJobSilent = false
        activeHomeLoadScope = null
        activeHomeSkipCacheRead = false
        homeJob?.cancel()
        homeJob = null
        if (hadActive && !wasSilent) updateState { it.copy(loading = false) }
    }

    /** 退出播放后若当前服首页加载曾因起播被中断，按需自动续拉，避免返回首页空白或缺失媒体库。 */
    fun resumeInterruptedHomeLoadIfNeeded(server: MediaServer?, epoch: Long): Boolean {
        if (server == null) return false
        val scopeKey = server.cacheScope()
        if (interruptedHomeScope != scopeKey) return false
        val skipCache = interruptedHomeSkipCacheRead
        interruptedHomeScope = null
        interruptedHomeSkipCacheRead = false
        if (homeJob?.isActive == true && activeHomeLoadScope == scopeKey) return false
        val cur = readState()
        if (cur.activeServer?.cacheScope() != scopeKey) return false
        val keepSilent = cur.items.isNotEmpty() ||
            cur.librarySections.isNotEmpty() ||
            cur.libraryViewItems != null ||
            cur.currentItem != null
        startHomeLoad(
            server = server,
            skipCacheRead = skipCache,
            epoch = epoch,
            silentLoading = keepSilent,
        )
        return true
    }

    /** 清理添加账号/登录页自身的加载态与报错，并取消未完成的登录请求。 */
    fun clearLoginState() {
        loginSeq.incrementAndGet()
        loginJob?.cancel()
        loginJob = null
        updateState {
            if (!it.loginLoading && it.loginError == null) it
            else it.copy(loginLoading = false, loginError = null)
        }
    }

    fun onAccountSwitched() {
        heroFocusJob?.cancel()
        activeHomeLoadScope = null
        activeHomeSkipCacheRead = false
        interruptedHomeScope = null
        interruptedHomeSkipCacheRead = false
        synchronized(trailerLock) {
            currentHeroFocusId = null
            activeTrailerCandidates.clear()
            failedTrailerUrls.clear()
            activeTrailerIndex = 0
        }
        _heroMetadata.value = null
        _heroTrailerUrl.value = null
        heroMetaCache.clear()
        heroTrailerCache.clear()
    }

    /** 取消所有可能在清除缓存后回写的后台任务。 */
    fun cancelBackgroundCacheWrites() {
        homeJob?.cancel()
        homeJob = null
        chartsJob?.cancel()
        chartsJob = null
        heroFocusJob?.cancel()
        heroFocusJob = null
    }

    fun clearMemoryCaches() {
        heroMetaCache.clear()
        heroTrailerCache.clear()
        profileSyncedAtMs.clear()
        fullHomeCachedAtMs.clear()
    }

    /** 监听设置项变动（隐藏首页推荐、首页推荐过滤、首页影视榜单、TMDB Key、元数据语言、评分源）实时联动。 */
    fun startSettingsObserver(settingsFlow: StateFlow<AppSettingsStore.Settings>) {
        scope.launch {
            val initial = settingsFlow.value
            var lastRecFilter = initial.homeRecFilter
            var lastHideHero = initial.hideHomeRecommendations
            var lastChartsKey = Triple(initial.homeRankings, initial.tmdbApiKey.trim(), initial.preferredMetadataLang)
            var lastRatingSources = initial.ratingSources
            var lastIsolatedMode = initial.isolatedAccountMode
            settingsFlow.collect { st ->
                if (st.isolatedAccountMode != lastIsolatedMode) {
                    lastIsolatedMode = st.isolatedAccountMode
                    updateState { cur ->
                        if (st.isolatedAccountMode) {
                            val activeId = cur.activeServer?.id
                            cur.copy(
                                isolatedAccountMode = true,
                                personal = cur.personal.copy(
                                    historyByServer = if (activeId != null) cur.personal.historyByServer.filterKeys { it == activeId } else emptyMap(),
                                    favoritesByServer = if (activeId != null) cur.personal.favoritesByServer.filterKeys { it == activeId } else emptyMap(),
                                ),
                                personalExpandedGrid = cur.personalExpandedGrid?.takeIf { it.server.id == activeId },
                                crossServerSearchGroups = if (activeId != null) cur.crossServerSearchGroups.filter { it.server.id == activeId } else emptyList(),
                                crossServerVersions = if (activeId != null) cur.crossServerVersions.filter { it.server.id == activeId } else emptyList(),
                            )
                        } else {
                            cur.copy(isolatedAccountMode = false)
                        }
                    }
                }
                val ratingSourcesChanged = st.ratingSources != lastRatingSources
                if (ratingSourcesChanged) {
                    lastRatingSources = st.ratingSources
                    heroMetaCache.clear()
                    val curHeroId = currentHeroFocusId
                    val heroItems = readState().heroItems
                    val curHero = heroItems.firstOrNull { it.id == curHeroId }
                        ?: heroItems.firstOrNull()
                    if (!st.hideHomeRecommendations && curHero != null) {
                        onHeroItemFocused(curHero, forceRefresh = true)
                    }
                }
                val filterChanged = st.homeRecFilter != lastRecFilter
                val hideChanged = st.hideHomeRecommendations != lastHideHero
                if (filterChanged || hideChanged) {
                    lastRecFilter = st.homeRecFilter
                    lastHideHero = st.hideHomeRecommendations
                    val curState = readState()
                    val pool = curState.items
                    if (pool.isNotEmpty()) {
                        val nextHero = buildDailyHeroItems(pool, st.homeRecFilter, curState.librarySections)
                        updateState { it.copy(heroItems = nextHero) }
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
                        updateState { it.copy(homeCharts = emptyList()) }
                    } else {
                        loadHomeCharts(forceRefresh = true)
                    }
                }
            }
        }
    }

    /** 拉取首页 TMDB / 豆瓣公共影视榜单（SWR：先秒出硬过期内缓存，仅后台静默刷新软过期榜单）。 */
    fun loadHomeCharts(forceRefresh: Boolean = false) {
        if (!settingsState().homeRankings) {
            updateState { it.copy(homeCharts = emptyList()) }
            return
        }
        chartsJob?.cancel()
        chartsJob = scope.launch {
            val chartsRepo = homeChartsRepository()
            if (!forceRefresh) {
                val swr = chartsRepo.readCachedSnapshot()
                if (swr != null) {
                    updateState { it.copy(homeCharts = swr.rows) }
                    if (swr.staleCharts.isEmpty()) return@launch
                }
            }
            val rows = runCatching { chartsRepo.loadCharts(forceRefresh = forceRefresh) }
                .getOrDefault(emptyList())
            if (settingsState().homeRankings && rows.isNotEmpty()) {
                updateState { it.copy(homeCharts = rows) }
            }
        }
    }

    /** 静默从服务器同步用户名（User.Name）、服务器名（ServerName）与头像 tag（按服 10 分钟冷却，防频繁反复请求）。 */
    suspend fun syncAllAccountProfiles(servers: List<MediaServer>, forceRefresh: Boolean = false) {
        val repo = serverRepository()
        val now = clockMs()
        val changes = mutableMapOf<MediaServer, MediaServer>()
        for (srv in servers) {
            currentCoroutineContext().ensureActive()
            if (srv.accessToken.isNullOrBlank() || srv.userId.isNullOrBlank()) continue
            val syncKey = srv.cacheScope()
            val lastSync = profileSyncedAtMs[syncKey]
                ?: LibraryCache.profileSyncedAt(appContext, srv.id, syncKey)?.also { profileSyncedAtMs[syncKey] = it }
            val missingName = srv.username.isNullOrBlank()
            if (!forceRefresh && !missingName && lastSync != null &&
                (now - lastSync) in 0L until CachePolicy.SERVER_ACCOUNT_SYNC_COOLDOWN_MS
            ) {
                continue
            }
            val synced = try {
                repo.syncAccountProfile(srv)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }
            currentCoroutineContext().ensureActive()
            if (synced != null) {
                recordProfileSync(synced)
                if (synced != srv) changes[srv] = synced
            }
        }
        currentCoroutineContext().ensureActive()
        if (changes.isNotEmpty()) {
            // 网络等待期间可能已切换线路、恢复账号或手动编辑资料。只替换仍匹配原快照的条目。
            updateState { cur ->
                cur.copy(
                    servers = cur.servers.map { changes[it] ?: it },
                    activeServer = cur.activeServer?.let { changes[it] ?: it },
                )
            }
        }
    }

    private suspend fun recordProfileSync(server: MediaServer) {
        val key = server.cacheScope()
        val now = clockMs()
        profileSyncedAtMs[key] = now
        LibraryCache.recordProfileSync(appContext, server.id, key, now)
    }

    /** 进入「谁在看」时按需刷新账号资料与头像（带并发去重与按服冷却）。 */
    fun refreshAccountProfiles(forceRefresh: Boolean = false) {
        if (readState().servers.isEmpty()) return
        if (!forceRefresh && profileSyncJob?.isActive == true) return
        profileSyncJob?.cancel()
        profileSyncJob = scope.launch {
            syncAllAccountProfiles(readState().servers, forceRefresh = forceRefresh)
        }
    }

    /** 在门面完成代次递增与切号清理后，启动新的首页全量拉取。`silentLoading = true` 供跨服直开媒体库后台预热首页使用，不覆写 `loading`/`error`/`libraryViewItems`。 */
    fun startHomeLoad(
        server: MediaServer,
        skipCacheRead: Boolean,
        epoch: Long,
        silentLoading: Boolean = false,
    ) {
        homeJob?.cancel()
        homeJobSilent = silentLoading
        val seq = ++homeLoadSeq
        val scopeKey = server.cacheScope()
        activeHomeLoadScope = scopeKey
        activeHomeSkipCacheRead = skipCacheRead
        interruptedHomeScope = null
        interruptedHomeSkipCacheRead = false
        homeJob = scope.launch {
            try {
                fetchServerHome(server, skipCacheRead, epoch, silentLoading)
            } finally {
                if (homeLoadSeq == seq) {
                    activeHomeLoadScope = null
                    activeHomeSkipCacheRead = false
                }
            }
        }
    }

    private suspend fun fetchServerHome(
        server: MediaServer,
        skipCacheRead: Boolean,
        epoch: Long,
        silentLoading: Boolean,
        allowRouteFailover: Boolean = true,
    ) {
        val st = settingsState()
        val repo = serverRepository()
        if (!skipCacheRead) {
            // 冷启动秒开：先展示上次缓存的首页数据，再后台刷新（服务器响应慢时不再长时间空等）。
            val cached = LibraryCache.read(
                ctx = appContext,
                serverId = server.id,
                accountScope = server.cacheScope(),
                nowMs = clockMs(),
                hydrateBaseUrl = server.baseUrl,
                hydrateToken = server.accessToken,
                isEmby = server.type == ServerType.EMBY,
            )
            currentCoroutineContext().ensureActive()
            if (epoch != currentEpoch()) return
            if (cached != null && cached.cachedAtMs > 0L) {
                recordHomeCacheTimestamp(server, cached.cachedAtMs)
            }
            if (cached != null && (cached.items.isNotEmpty() || cached.librarySections.isNotEmpty())) {
                val cachedHero = buildDailyHeroItems(cached.items, st.homeRecFilter, cached.librarySections)
                updateState {
                    it.copy(
                        activeServer = server,
                        items = cached.items,
                        heroItems = cachedHero,
                        resumeItems = cached.resumeItems,
                        libraryViews = cached.libraryViews,
                        librarySections = cached.librarySections,
                        loading = if (silentLoading) it.loading else false,
                        error = if (silentLoading) it.error else null,
                        libraryViewItems = if (silentLoading) it.libraryViewItems else null,
                    )
                }
                if (!silentLoading && !st.hideHomeRecommendations) {
                    cachedHero.firstOrNull()?.let { onHeroItemFocused(it) }
                }
                if (cached.isFreshFor(server, clockMs())) {
                    refreshResumeFromServer(server)
                    return
                }
            } else {
                val curState = readState()
                val preservePartialForSameScope = silentLoading &&
                    curState.activeServer?.cacheScope() == server.cacheScope() &&
                    (curState.items.isNotEmpty() || curState.heroItems.isNotEmpty() || curState.librarySections.isNotEmpty())
                if (!preservePartialForSameScope) {
                    _heroMetadata.value = null
                    _heroTrailerUrl.value = null
                }
                updateState {
                    it.copy(
                        loading = if (silentLoading) it.loading else true,
                        error = if (silentLoading) it.error else null,
                        activeServer = server,
                        heroItems = if (preservePartialForSameScope) it.heroItems else emptyList(),
                        librarySections = if (preservePartialForSameScope) it.librarySections else emptyList(),
                        libraryViewItems = if (silentLoading) it.libraryViewItems else null,
                    )
                }
            }
        } else if (!silentLoading && readState().items.isEmpty()) {
            if (epoch != currentEpoch()) return
            updateState { it.copy(loading = true, error = null, activeServer = server) }
        }
        coroutineScope {
            val previous = readState()
            // 即使首页响应很慢，也要给起播和用户操作保留一个同主机 API 槽位。
            val slots = Semaphore(2)
            fun <T> homeRequest(block: suspend () -> T) = async { slots.withPermit { block() } }
            val resumeDeferred = homeRequest { runCatching { repo.resumeItems(server, 20) }.getOrNull() }
            val viewsDeferred = homeRequest { runCatching { repo.userViews(server) }.getOrNull() }
            val moviesDeferred = homeRequest {
                runCatching {
                    repo.browse(
                        server,
                        limit = 24,
                        types = listOf(ItemType.MOVIE),
                        includeHeroFields = true,
                    )
                }
            }
            val seriesDeferred = homeRequest {
                runCatching {
                    repo.browse(
                        server,
                        limit = 24,
                        types = listOf(ItemType.SERIES),
                        includeHeroFields = true,
                    )
                }
            }
            val moviesRes = moviesDeferred.await()
            val seriesRes = seriesDeferred.await()
            ensureActive()
            if (epoch != currentEpoch()) return@coroutineScope
            val moviesList = moviesRes.getOrElse { previous.items.filter { it.type == ItemType.MOVIE } }
            val seriesList = seriesRes.getOrElse { previous.items.filter { it.type == ItemType.SERIES } }
            val combined = (moviesList + seriesList).distinctBy { it.id }
            if (moviesRes.isSuccess || seriesRes.isSuccess) {
                val fallbackResume = combined
                    .filter { !it.userDataPlayed && (it.playbackPositionTicks ?: 0) > 0 }
                    .sortedByDescending { it.playbackPositionTicks ?: 0 }
                    .take(20)
                val dailyHero = buildDailyHeroItems(combined, settingsState().homeRecFilter, readState().librarySections)
                updateState {
                    it.copy(
                        items = combined,
                        heroItems = dailyHero,
                        loading = if (silentLoading) it.loading else false,
                        error = if (silentLoading) it.error else null,
                    )
                }
                if (!silentLoading && !settingsState().hideHomeRecommendations) {
                    dailyHero.firstOrNull()?.let { onHeroItemFocused(it) }
                }
                val apiResume = resumeDeferred.await()
                var fetchedViews = viewsDeferred.await()?.distinctBy { it.id }
                ensureActive()
                if (epoch != currentEpoch()) return@coroutineScope
                fun stillCurrent() = epoch == currentEpoch() && readState().activeServer?.id == server.id
                // 初始四路并发若触发瞬态错误或 RequestBackoff 3s 冷却导致 /Views 失败，等待冷却窗口后重试一次，避免首页丢失全部媒体库。
                if (fetchedViews == null && stillCurrent()) {
                    if (sectionRetryDelayMs > 0L) delay(sectionRetryDelayMs)
                    ensureActive()
                    if (stillCurrent()) {
                        fetchedViews = try {
                            repo.userViews(server, forceRefresh = true).distinctBy { it.id }
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (_: Throwable) {
                            null
                        }
                    }
                }
                if (!stillCurrent()) return@coroutineScope
                val views = fetchedViews ?: previous.libraryViews.distinctBy { it.id }
                val resume = enrichResumeRatings(apiResume ?: previous.resumeItems.ifEmpty { fallbackResume }, combined, previous.librarySections)
                updateState {
                    it.copy(
                        resumeItems = resume,
                        libraryViews = views,
                    )
                }
                // 目录故障时保留原有横栏，不再根据旧目录批量发起请求。
                val sections = previous.librarySections.associateBy { it.view.id }.toMutableMap()
                val effectiveViews = fetchedViews.orEmpty()
                val failedIndices = mutableListOf<Int>()
                // 前四项已完成，两个工作协程可以独立领取下一栏，慢栏不阻塞其它栏。
                effectiveViews.forEachConcurrentResult(2, request = { view ->
                    if (!stillCurrent()) return@forEachConcurrentResult null
                    fetchViewSectionItems(repo, server, view)
                }) { index, latest ->
                    if (!stillCurrent()) return@forEachConcurrentResult
                    val view = effectiveViews[index]
                    when {
                        latest == null -> failedIndices += index
                        latest.isEmpty() -> sections.remove(view.id)
                        else -> sections[view.id] = HomeLibrarySection(view, latest)
                    }
                    updateState { it.copy(librarySections = mergeHomeLibrarySections(effectiveViews, sections)) }
                }
                ensureActive()
                // 若部分媒体库因短时网络抖动或同主机 RequestBackoff 3s 冷却而级联失败，冷却结束后自动补拉失败分库（最多 2 轮，无进展即止），确保展示全部媒体库。
                var pendingRetry = failedIndices.toList()
                var retryRound = 0
                while (pendingRetry.isNotEmpty() && retryRound < 2 && stillCurrent()) {
                    retryRound++
                    if (sectionRetryDelayMs > 0L) delay(sectionRetryDelayMs)
                    ensureActive()
                    if (!stillCurrent()) break
                    val nextFailed = mutableListOf<Int>()
                    var progressed = false
                    pendingRetry.forEachConcurrentResult(2, request = { viewIdx ->
                        if (!stillCurrent()) return@forEachConcurrentResult null
                        fetchViewSectionItems(repo, server, effectiveViews[viewIdx])
                    }) { retryPos, latest ->
                        if (!stillCurrent()) return@forEachConcurrentResult
                        val viewIdx = pendingRetry[retryPos]
                        val view = effectiveViews[viewIdx]
                        when {
                            latest == null -> nextFailed += viewIdx
                            latest.isEmpty() -> {
                                progressed = true
                                sections.remove(view.id)
                            }
                            else -> {
                                progressed = true
                                sections[view.id] = HomeLibrarySection(view, latest)
                            }
                        }
                        updateState { it.copy(librarySections = mergeHomeLibrarySections(effectiveViews, sections)) }
                    }
                    pendingRetry = nextFailed
                    if (!progressed) break
                }
                ensureActive()
                if (!stillCurrent()) return@coroutineScope
                val complete = moviesRes.isSuccess && seriesRes.isSuccess && fetchedViews != null && pendingRetry.isEmpty()
                val finalSections = if (fetchedViews == null) {
                    previous.librarySections
                } else {
                    mergeHomeLibrarySections(effectiveViews, sections)
                }
                val filter = settingsState().homeRecFilter
                updateState { cur ->
                    cur.copy(
                        librarySections = finalSections,
                        heroItems = if (filter != "未设置") buildDailyHeroItems(combined, filter, finalSections) else cur.heroItems,
                        resumeItems = enrichResumeRatings(cur.resumeItems, combined, finalSections),
                    )
                }
                // 部分失败不延长全量快照的软过期时间。续播有独立的刷新路径。
                val stamp = if (complete) clockMs().coerceAtLeast(1L) else 1L
                recordHomeCacheTimestamp(server, stamp)
                LibraryCache.write(
                    appContext, server.id,
                    CachedHome(combined, readState().resumeItems, views, finalSections, stamp, server.cacheScope()),
                )
            } else {
                resumeDeferred.cancel()
                viewsDeferred.cancel()
                val e = moviesRes.exceptionOrNull() ?: seriesRes.exceptionOrNull()
                val authFailed = isAuthExpiredHttpError(moviesRes.exceptionOrNull()) ||
                    isAuthExpiredHttpError(seriesRes.exceptionOrNull())
                if (authFailed) {
                    fullHomeCachedAtMs.remove(server.cacheScope())
                    LibraryCache.clearServer(appContext, server.id)
                    if (!silentLoading && epoch == currentEpoch() && readState().activeServer?.id == server.id) {
                        _heroMetadata.value = null
                        _heroTrailerUrl.value = null
                        updateState { cur ->
                            cur.copy(
                                items = emptyList(),
                                heroItems = emptyList(),
                                resumeItems = emptyList(),
                                libraryViews = emptyList(),
                                librarySections = emptyList(),
                                loading = false,
                                error = "账号登录凭据已失效 (HTTP 401)，请重新登录该账号",
                            )
                        }
                    }
                    return@coroutineScope
                }
                if (allowRouteFailover && server.routes.isNotEmpty() && epoch == currentEpoch()) {
                    val failedOver = runCatching { repo.tryFailoverRoute(server) }.getOrNull()
                    if (failedOver != null && epoch == currentEpoch()) {
                        val updatedList = runCatching { repo.servers() }.getOrNull()
                        updateState { cur ->
                            cur.copy(
                                servers = updatedList ?: cur.servers.map { if (it.id == failedOver.id) failedOver else it },
                                activeServer = if (cur.activeServer?.id == failedOver.id) failedOver else cur.activeServer,
                            )
                        }
                        fetchServerHome(
                            server = failedOver,
                            skipCacheRead = true,
                            epoch = epoch,
                            silentLoading = silentLoading,
                            allowRouteFailover = false,
                        )
                        return@coroutineScope
                    }
                }
                if (!silentLoading && epoch == currentEpoch()) {
                    updateState { cur ->
                        if (cur.items.isEmpty()) {
                            cur.copy(loading = false, error = reportError("openServer", e ?: RuntimeException("browse failed")))
                        } else {
                            cur.copy(loading = false)
                        }
                    }
                }
            }
        }
    }

    /**
     * 拉取单个媒体库在首页展示的最新入库条目：
     * - 使用 `resolveLibraryViewTypes` 正确匹配 movies / tvshows / music / boxsets / homevideos / playlists 等全类型；
     * - 当指定类型查询返回合法空列表时，与 `LibraryBrowseCoordinator` 一致回退直属子项查询，避免自定义或混合媒体库在首页消失；
     * - 遇到瞬态网络/限流异常返回 null（透传 CancellationException），由上层在冷却后自动补拉。
     */
    private suspend fun fetchViewSectionItems(
        repo: ServerRepository,
        server: MediaServer,
        view: MediaLibraryView,
    ): List<LibraryItem>? {
        val types = resolveLibraryViewTypes(view.collectionType)
        val latest = try {
            repo.latestItems(server, view.id, 14, types)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            return null
        }
        if (latest.isNotEmpty() || types.isEmpty()) return latest
        return try {
            repo.browse(server, parentId = view.id, limit = 14, types = emptyList())
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    /** 若「继续观看」里的单集自身无评分，则从已加载的剧集/栏目列表中按 seriesId 继承剧集评分。 */
    fun enrichResumeRatings(
        resume: List<LibraryItem>,
        poolItems: List<LibraryItem>,
        sections: List<HomeLibrarySection>,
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

    /** 刷新服务端「继续观看」列表并同步首页磁盘缓存（保留上次全量首页同步时间戳，避免滑动重置冷启动软 TTL）。 */
    suspend fun refreshResumeFromServer(server: MediaServer) {
        val epoch = currentEpoch()
        val accountScope = server.cacheScope()
        if (readState().activeServer?.cacheScope() != accountScope) return
        val apiResume = try {
            serverRepository().resumeItems(server, 20)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            return
        }
        currentCoroutineContext().ensureActive()
        val snapshot = readState()
        if (epoch != currentEpoch() || snapshot.activeServer?.cacheScope() != accountScope) return
        val enrichedResume = enrichResumeRatings(apiResume, snapshot.items, snapshot.librarySections)
        updateState { cur ->
            if (epoch != currentEpoch() || cur.activeServer?.cacheScope() != accountScope) cur
            else cur.copy(resumeItems = enrichedResume)
        }
        val preservedCachedAtMs = fullHomeCachedAtMs[accountScope]
            ?: LibraryCache.read(appContext, server.id, accountScope, nowMs = clockMs())?.cachedAtMs?.takeIf { it > 0L }?.also {
                fullHomeCachedAtMs.putIfAbsent(accountScope, it)
            }
            ?: 1L
        currentCoroutineContext().ensureActive()
        val latest = readState()
        if (epoch != currentEpoch() || latest.activeServer?.cacheScope() != accountScope) return
        val finalCachedAtMs = fullHomeCachedAtMs[accountScope] ?: preservedCachedAtMs
        LibraryCache.write(
            appContext,
            server.id,
            CachedHome(
                items = latest.items,
                resumeItems = enrichedResume,
                libraryViews = latest.libraryViews,
                librarySections = latest.librarySections,
                cachedAtMs = finalCachedAtMs,
                accountScope = accountScope,
            ),
        )
    }

    /** 移除服务器账号（长按菜单「移除账号」）。 */
    fun removeServer(server: MediaServer) {
        scope.launch {
            val repo = serverRepository()
            val scopeKey = server.cacheScope()
            fullHomeCachedAtMs.remove(scopeKey)
            profileSyncedAtMs.remove(scopeKey)
            runCatching { repo.removeByServerId(server.id) }
            val next = repo.servers()
            updateState { it.copy(servers = next) }
            val removed = next.none { it.id == server.id }
            if (removed) {
                onServerRemoved(server)
                if (readState().activeServer?.id == server.id) onReloadServerHome(next.firstOrNull())
            }
        }
    }

    /** 加载已配置的在线头像图标库（编辑显示资料 → 图标库）。 */
    fun loadAccountIconCatalog(forceRefresh: Boolean = false) {
        if (readState().avatarCatalogLoading) return
        scope.launch {
            updateState { it.copy(avatarCatalogLoading = true, avatarCatalogError = null) }
            runCatching { accountIconCatalogRepository().loadCatalog(forceRefresh = forceRefresh) }
                .onSuccess { icons ->
                    updateState {
                        it.copy(
                            avatarCatalog = icons,
                            avatarCatalogLoading = false,
                            avatarCatalogError = null,
                        )
                    }
                }
                .onFailure { e ->
                    updateState {
                        it.copy(
                            avatarCatalogLoading = false,
                            avatarCatalogError = e.message ?: "图标库加载失败",
                        )
                    }
                }
        }
    }

    /** 更新账号显示资料（服务器显示名 + 用户昵称 + 头像覆盖）。 */
    fun updateAccountProfile(
        serverId: String,
        displayName: String,
        username: String,
        avatarOverride: AccountAvatar? = null,
        updateAvatar: Boolean = false,
    ) {
        scope.launch {
            val finalAvatar = if (updateAvatar && avatarOverride is AccountAvatar.Library) {
                accountIconCatalogRepository().cacheLibraryAvatar(avatarOverride)
            } else {
                avatarOverride
            }
            val repo = serverRepository()
            val updated = runCatching {
                repo.updateProfile(
                    serverId = serverId,
                    displayName = displayName,
                    username = username,
                    avatarOverride = finalAvatar,
                    updateAvatar = updateAvatar,
                )
            }.getOrNull()
            val list = repo.servers()
            updateState { cur ->
                val active = if (cur.activeServer?.id == serverId && updated != null) updated else cur.activeServer
                cur.copy(servers = list, activeServer = active)
            }
        }
    }

    /** 清空线路管理浮层的验证错误提示。 */
    fun clearRouteError() {
        updateState { it.copy(routeError = null) }
    }

    /** 在修改或切换线路前核验物理服务器身份，防止将登录凭据发送给错误服务器。 */
    private suspend fun ensureRouteIdentitySafe(serverId: String, routeUrl: String?): Boolean {
        val current = readState().servers.firstOrNull { it.id == serverId }
            ?: readState().activeServer?.takeIf { it.id == serverId }
            ?: return true
        val targetUrl = routeUrl?.takeIf { it.isNotBlank() } ?: current.defaultBaseUrl.ifBlank { current.baseUrl }
        val probe = runCatching { serverRepository().verifyRouteIdentity(serverId, targetUrl) }.getOrNull()
            ?: return true
        if (probe.identityMismatch) {
            updateState {
                it.copy(routeError = "线路验证失败：${probe.errorMessage ?: "目标服务器与当前账号不匹配"}，已拒绝切换以保护登录凭据")
            }
            return false
        }
        return true
    }

    /** 更新服务器连接线路（直接修改 baseUrl）。 */
    fun updateAccountRoute(serverId: String, newBaseUrl: String) {
        scope.launch {
            updateState { it.copy(routeError = null) }
            if (!ensureRouteIdentitySafe(serverId, newBaseUrl)) return@launch
            val updated = runCatching { serverRepository().updateBaseUrl(serverId, newBaseUrl) }.getOrNull()
            applyServerListUpdate(serverId, updated, reloadIfActive = true)
        }
    }

    /** 新增自定义服务器线路并切换为当前生效线路。 */
    fun addServerRoute(serverId: String, routeName: String, routeUrl: String) {
        scope.launch {
            updateState { it.copy(routeError = null) }
            if (!ensureRouteIdentitySafe(serverId, routeUrl)) return@launch
            val updated = runCatching {
                serverRepository().addServerRoute(serverId, routeName, routeUrl, select = true)
            }.getOrNull()
            applyServerListUpdate(serverId, updated, reloadIfActive = true)
        }
    }

    /** 切换服务器线路（`routeUrl == null` 切回默认线路）。 */
    fun selectServerRoute(serverId: String, routeUrl: String?) {
        scope.launch {
            updateState { it.copy(routeError = null) }
            if (!ensureRouteIdentitySafe(serverId, routeUrl)) return@launch
            val updated = runCatching { serverRepository().selectServerRoute(serverId, routeUrl) }.getOrNull()
            applyServerListUpdate(serverId, updated, reloadIfActive = true)
        }
    }

    /** 编辑自定义服务器线路。 */
    fun updateServerRoute(serverId: String, routeId: String, routeName: String, routeUrl: String) {
        scope.launch {
            updateState { it.copy(routeError = null) }
            if (!ensureRouteIdentitySafe(serverId, routeUrl)) return@launch
            val updated = runCatching {
                serverRepository().updateServerRoute(serverId, routeId, routeName, routeUrl)
            }.getOrNull()
            applyServerListUpdate(serverId, updated, reloadIfActive = true)
        }
    }

    /** 删除自定义服务器线路。 */
    fun deleteServerRoute(serverId: String, routeId: String) {
        scope.launch {
            updateState { it.copy(routeError = null) }
            val updated = runCatching { serverRepository().deleteServerRoute(serverId, routeId) }.getOrNull()
            applyServerListUpdate(serverId, updated, reloadIfActive = true)
        }
    }

    private suspend fun applyServerListUpdate(
        serverId: String,
        updated: MediaServer?,
        reloadIfActive: Boolean,
    ) {
        val list = serverRepository().servers()
        val wasActive = readState().activeServer?.id == serverId
        if (reloadIfActive && wasActive && updated != null) {
            updateState { it.copy(servers = list) }
            onReloadServerHome(updated)
        } else {
            updateState { cur ->
                val active = if (cur.activeServer?.id == serverId && updated != null) updated else cur.activeServer
                cur.copy(servers = list, activeServer = active)
            }
        }
    }

    /** 将账号置顶到「谁在看」列表首位。 */
    fun promoteAccount(serverId: String) {
        scope.launch {
            val repo = serverRepository()
            runCatching { repo.promoteToTop(serverId) }
            val fresh = repo.servers()
            updateState { it.copy(servers = fresh) }
        }
    }

    /** 添加服务器账号（先存未登录占位，登录在 loginServer 完成）。 */
    fun addServer(name: String, baseUrl: String, type: ServerType, onDone: () -> Unit = {}) {
        scope.launch {
            updateState { it.copy(loginError = null) }
            runCatching {
                val repo = serverRepository()
                val serverId = app.cineark.tv.core.auth.store.db.newAccountId()
                repo.addServer(
                    ServerAccount(
                        serverId = serverId,
                        userId = "",
                        name = name.ifBlank { baseUrl },
                        baseUrl = baseUrl.trimEnd('/'),
                        accessToken = "",
                        type = type,
                    ),
                )
                val fresh = repo.servers()
                updateState { it.copy(servers = fresh, loginError = null) }
            }.onSuccess { onDone() }
                .onFailure { e -> updateState { it.copy(loginError = reportError("addServer", e)) } }
        }
    }

    /** 登录服务器：支持自动探测 Emby vs Jellyfin 或按用户显式指定类型登录，成功则同步资料并设为活动。 */
    fun loginServer(
        server: MediaServer,
        username: String,
        password: String,
        autoDetectType: Boolean = true,
        onDone: (MediaServer) -> Unit = {},
    ) {
        val seq = loginSeq.incrementAndGet()
        loginJob?.cancel()
        loginJob = scope.launch {
            val repo = serverRepository()
            updateState { it.copy(loginLoading = true, loginError = null) }
            try {
                val probe = try {
                    repo.resolveServerEndpoint(server.baseUrl, server.type)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    ServerRepository.ServerEndpointProbe(
                        type = server.type,
                        resolvedBaseUrl = ServerRepository.normalizeRouteUrl(server.baseUrl),
                        definitive = false,
                    )
                }
                ensureActive()
                val effectiveType = if (autoDetectType) probe.type else server.type
                val nextName = if (server.name.isBlank() || server.name.equals(server.baseUrl, ignoreCase = true)) {
                    probe.resolvedBaseUrl
                } else {
                    server.name
                }
                val target = server.copy(
                    type = effectiveType,
                    baseUrl = probe.resolvedBaseUrl,
                    name = nextName,
                )
                val logged = repo.login(
                    server = target,
                    username = username,
                    password = password,
                    allowTypeFallback = autoDetectType && !probe.definitive,
                )
                ensureActive()
                val synced = try {
                    repo.syncAccountProfile(logged)?.also { recordProfileSync(it) } ?: logged
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    logged
                }
                ensureActive()
                val accounts = repo.servers()
                ensureActive()
                if (loginSeq.get() != seq) return@launch
                updateState { it.copy(loginLoading = false, loginError = null, servers = accounts) }
                onDone(synced)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (loginSeq.get() == seq) {
                    updateState { it.copy(loginLoading = false, loginError = reportError("loginServer", e)) }
                }
            } finally {
                if (loginSeq.get() == seq && readState().loginLoading) {
                    updateState { it.copy(loginLoading = false) }
                }
            }
        }
    }

    /**
     * 生成「每日推荐」Hero 精选条目：
     * 按设置项「首页推荐过滤」筛选后，优先挑选具备高清 Backdrop + 简介的电影/剧集，并按当日日期种子轮换排序。
     */
    fun buildDailyHeroItems(
        pool: List<LibraryItem>,
        filter: String = settingsState().homeRecFilter,
        sections: List<HomeLibrarySection> = readState().librarySections,
    ): List<LibraryItem> {
        val excludedIds = computeExcludedViewItemIds(sections, filter)
        val filtered = filterHeroCandidates(pool, filter, excludedIds)
        if (filtered.isEmpty()) return emptyList()
        val withBackdrop = filtered.filter { !it.backdropUrl.isNullOrBlank() }
        val base = (withBackdrop.ifEmpty { filtered }).distinctBy { it.id }
        val rich = base.filter { !it.overview.isNullOrBlank() || !it.logoUrl.isNullOrBlank() }
        val ordered = if (rich.size >= 6) rich else base
        val daySeed = LocalDate.now().toEpochDay()
        return ordered.shuffled(Random(daySeed)).take(12)
    }

    /**
     * Hero 缩略图焦点切换：防抖 700ms 后自动拉取 IMDb/TMDB 评分聚合信息，
     * 并解析本地预告片 / RemoteTrailers / 豆瓣 / IMDb 直链宣传片用于背景自动静默播发。
     * - 同一条目已在加载或已有可用预告片时直接幂等返回，避免重复触发。
     * - 本地/直链预告片与已知外部 ID 预告片无需等待慢速评分聚合；豆瓣与 IMDb 并发解析、先到先播，
     *   避免国内/海外任一网络慢或超时拖死另一条可用直链。
     */
    fun onHeroItemFocused(item: LibraryItem, forceRefresh: Boolean = false) {
        if (settingsState().hideHomeRecommendations) return
        if (!forceRefresh && currentHeroFocusId == item.id &&
            (heroFocusJob?.isActive == true || !_heroTrailerUrl.value.isNullOrBlank())
        ) {
            return
        }
        heroFocusJob?.cancel()
        val cachedMeta = heroMetaCache[item.id]
        val now = clockMs()
        val cachedTrailerEntry = heroTrailerCache[item.id]
        val trailerTtl = if (!cachedTrailerEntry?.urls.isNullOrEmpty()) {
            CachePolicy.TRAILER_MEMORY_TTL_MS
        } else {
            CachePolicy.TRAILER_MISS_MEMORY_TTL_MS
        }
        val hasFreshTrailerCache = cachedTrailerEntry != null && (now - cachedTrailerEntry.storedAtMs) in 0L until trailerTtl
        val cachedUrls = if (hasFreshTrailerCache) cachedTrailerEntry?.urls.orEmpty() else emptyList()
        if (cachedTrailerEntry != null && !hasFreshTrailerCache) {
            heroTrailerCache.remove(item.id)
        }
        synchronized(trailerLock) {
            currentHeroFocusId = item.id
            activeTrailerCandidates.clear()
            activeTrailerCandidates.addAll(cachedUrls)
            failedTrailerUrls.clear()
            activeTrailerIndex = 0
        }
        _heroMetadata.value = cachedMeta
        _heroTrailerUrl.value = cachedUrls.firstOrNull()
        if (cachedMeta != null && hasFreshTrailerCache) return
        val server = readState().activeServer
        val epoch = currentEpoch()
        heroFocusJob = scope.launch {
            delay(700)
            if (epoch != currentEpoch() || currentHeroFocusId != item.id) return@launch
            val queryName = item.seriesName?.takeIf { it.isNotBlank() } ?: item.name
            val isTv = item.type == ItemType.SERIES || item.type == ItemType.EPISODE || item.type == ItemType.SEASON
            val enabledSources = AppSettingsStore.parseRatingSources(settingsState().ratingSources)

            coroutineScope {
                val mdDef = async {
                    cachedMeta ?: try {
                        metadataRepository().fetchForItem(
                            title = queryName,
                            year = item.year,
                            isTv = isTv,
                            imdbId = item.imdbId,
                            tmdbId = item.tmdbId?.toLongOrNull(),
                            doubanId = item.doubanId,
                            genres = item.genres,
                            enabledRatingSources = enabledSources,
                        )
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Exception) {
                        null
                    }
                }
                val metaPublishJob = launch {
                    val md = mdDef.await()
                    ensureActive()
                    if (epoch != currentEpoch()) return@launch
                    if (md != null) heroMetaCache[item.id] = md
                    if (currentHeroFocusId == item.id && md != null) {
                        _heroMetadata.value = md
                    }
                }

                if (hasFreshTrailerCache) {
                    metaPublishJob.join()
                    return@coroutineScope
                }

                // 1) 先拉不依赖外部评分聚合的直链/服务端本地预告片，命中即刻开播。
                val collectedUrls = LinkedHashSet<String>()
                var hadSourceFailure = false
                val (fastUrls, fastFailed) = resolveDirectAndLocalTrailers(server, item)
                if (fastFailed) hadSourceFailure = true
                for (u in fastUrls) {
                    if (collectedUrls.add(u)) {
                        publishTrailerCandidate(epoch, item.id, u)
                    }
                }

                // 2) 若本地/直链未命中，并发解析豆瓣与 IMDb 预告片：
                //    - 已知 item.doubanId / item.imdbId 时立即开查，不阻塞在慢速多源评分；
                //    - 豆瓣就绪立刻开播，IMDb 若先就绪则最多等待豆瓣 400ms 后立刻开播，互不拖死。
                if (collectedUrls.isEmpty()) {
                    val doubanDef = async {
                        val dbId = item.doubanId?.takeIf { it.isNotBlank() }
                            ?: mdDef.await()?.externalIds?.douban?.takeIf { it.isNotBlank() }
                            ?: return@async (emptyList<String>() to false)
                        val (videos, failed) = try {
                            externalVideoProvider().doubanTrailersWithStatus(dbId, isTv = isTv)
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (_: Exception) {
                            emptyList<ExternalVideoProvider.ExternalVideo>() to true
                        }
                        val playable = videos.mapNotNull { it.url.takeIf(::isPlayableDirectUrl) }.distinct()
                        playable.firstOrNull()?.let { publishTrailerCandidate(epoch, item.id, it) }
                        playable to failed
                    }
                    val imdbDef = async {
                        val ttId = item.imdbId?.takeIf { it.isNotBlank() }
                            ?: mdDef.await()?.externalIds?.imdb?.takeIf { it.isNotBlank() }
                            ?: return@async (emptyList<String>() to false)
                        val (videos, failed) = try {
                            externalVideoProvider().imdbPlaybackWithStatus(ttId)
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (_: Exception) {
                            emptyList<ExternalVideoProvider.ExternalVideo>() to true
                        }
                        val playable = videos.mapNotNull { it.url.takeIf(::isPlayableDirectUrl) }.distinct()
                        val firstImdb = playable.firstOrNull()
                        if (firstImdb != null) {
                            // 给快速响应的豆瓣短暂优先窗口，避免并发竞态；若豆瓣慢/超时则立即播 IMDb。
                            if (doubanDef.isActive) {
                                withTimeoutOrNull(400L) { doubanDef.await() }
                            }
                            publishTrailerCandidate(epoch, item.id, firstImdb)
                        }
                        playable to failed
                    }
                    val (dbUrls, dbFailed) = doubanDef.await()
                    val (imdbUrls, imdbFailed) = imdbDef.await()
                    if (dbFailed || imdbFailed) hadSourceFailure = true
                    dbUrls.firstOrNull()?.let { collectedUrls += it }
                    imdbUrls.firstOrNull()?.let { collectedUrls += it }
                }

                metaPublishJob.join()
                ensureActive()
                if (epoch != currentEpoch() || currentHeroFocusId != item.id) return@coroutineScope
                val finalList = collectedUrls.toList()
                if (finalList.isNotEmpty() || !hadSourceFailure) {
                    heroTrailerCache[item.id] = CachedTrailer(finalList, clockMs())
                }
            }
        }
    }

    private fun publishTrailerCandidate(epoch: Long, itemId: String, url: String) {
        if (url.isBlank()) return
        synchronized(trailerLock) {
            if (epoch != currentEpoch() || currentHeroFocusId != itemId) return
            if (url !in activeTrailerCandidates) {
                activeTrailerCandidates.add(url)
            }
            if (_heroTrailerUrl.value.isNullOrBlank() && url !in failedTrailerUrls) {
                activeTrailerIndex = activeTrailerCandidates.indexOf(url).coerceAtLeast(0)
                _heroTrailerUrl.value = url
            }
        }
    }

    /** 当前 Hero 预告片播放失败时，自动切换到下一条可用候选地址（如豆瓣失败切 IMDb）。 */
    fun onHeroTrailerPlaybackError(failedUrl: String) {
        if (failedUrl.isBlank()) return
        synchronized(trailerLock) {
            if (_heroTrailerUrl.value != failedUrl) return
            failedTrailerUrls.add(failedUrl)
            var nextIdx = activeTrailerIndex + 1
            while (nextIdx in activeTrailerCandidates.indices && activeTrailerCandidates[nextIdx] in failedTrailerUrls) {
                nextIdx++
            }
            if (nextIdx in activeTrailerCandidates.indices) {
                activeTrailerIndex = nextIdx
                _heroTrailerUrl.value = activeTrailerCandidates[nextIdx]
            } else {
                activeTrailerIndex = activeTrailerCandidates.size
                _heroTrailerUrl.value = null
            }
        }
    }

    private suspend fun resolveDirectAndLocalTrailers(
        server: MediaServer?,
        item: LibraryItem,
    ): Pair<List<String>, Boolean> {
        val urls = mutableListOf<String>()
        var hadFailure = false
        item.remoteTrailerUrl?.takeIf { isPlayableDirectUrl(it) }?.let { urls += it }
        if (server != null && urls.isEmpty()) {
            val repo = serverRepository()
            val local = try {
                repo.localTrailers(server, item.id)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                hadFailure = true
                emptyList()
            }
            val firstLocal = local.firstOrNull()
            if (firstLocal != null) {
                val src = try {
                    repo.playSource(server, firstLocal.id, forPlaybackSetup = false)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    hadFailure = true
                    null
                }
                src?.streamUrl?.takeIf { it.isNotBlank() }?.let { urls += it }
            }
        }
        return urls.distinct() to hadFailure
    }

    private fun isPlayableDirectUrl(url: String): Boolean {
        val lower = url.lowercase()
        if ("youtube.com" in lower || "youtu.be" in lower || "bilibili.com" in lower) return false
        return lower.startsWith("http://") || lower.startsWith("https://")
    }
}
