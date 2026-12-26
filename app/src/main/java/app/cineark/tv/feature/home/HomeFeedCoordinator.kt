package app.cineark.tv.feature.home

import android.app.Application
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.data.cache.CachePolicy
import app.cineark.tv.core.data.cache.CachedHome
import app.cineark.tv.core.data.cache.LibraryCache
import app.cineark.tv.core.data.home.HomeChartsRepository
import app.cineark.tv.core.settings.AppSettingsStore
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.time.LocalDate
import java.util.Random
import java.util.concurrent.ConcurrentHashMap
import app.cineark.tv.feature.library.LibraryBrowseCoordinator
import app.cineark.tv.feature.main.MainUiState
import app.cineark.tv.feature.details.computeExcludedViewItemIds
import app.cineark.tv.feature.details.filterHeroCandidates
import app.cineark.tv.feature.main.forEachConcurrentResult
import app.cineark.tv.feature.player.isAuthExpiredHttpError
import app.cineark.tv.feature.details.resolveLibraryViewTypes

internal fun MediaServer.cacheScope(): String {
    val identity = listOf(id, type.name, userId, baseUrl, accessToken).joinToString("|") { "${it?.length}:$it" }
    return java.util.UUID.nameUUIDFromBytes(identity.toByteArray()).toString()
}

internal fun CachedHome.isFreshFor(server: MediaServer, now: Long): Boolean =
    accountScope == server.cacheScope() && (items.isNotEmpty() || librarySections.isNotEmpty()) && cachedAtMs > 1L &&
        now - cachedAtMs in 0L until CachePolicy.SERVER_HOME_SOFT_TTL_MS

internal class HomeFeedCoordinator(
    private val appContext: Application,
    private val serverRepository: () -> ServerRepository,
    private val homeChartsRepository: () -> HomeChartsRepository,
    private val settingsState: () -> AppSettingsStore.Settings,
    private val scope: CoroutineScope,
    private val readState: () -> MainUiState,
    private val updateState: ((MainUiState) -> MainUiState) -> Unit,
    private val currentEpoch: () -> Long,
    private val reportError: (String, Throwable) -> String,
    private val clockMs: () -> Long,
    private val sectionRetryDelayMs: Long,
    private val onHeroItemFocused: (LibraryItem, Boolean) -> Unit,
    private val onClearHeroPresentation: () -> Unit,
    private val onCancelHeroJob: () -> Unit,
) {
    private var homeJob: Job? = null
    private var homeJobSilent: Boolean = false
    private var homeLoadSeq: Long = 0L
    private var activeHomeLoadScope: String? = null
    private var activeHomeSkipCacheRead: Boolean = false
    private var interruptedHomeScope: String? = null
    private var interruptedHomeSkipCacheRead: Boolean = false
    private var chartsJob: Job? = null
    private val fullHomeCachedAtMs = ConcurrentHashMap<String, Long>()

    fun onAccountSwitched() {
        activeHomeLoadScope = null
        activeHomeSkipCacheRead = false
        interruptedHomeScope = null
        interruptedHomeSkipCacheRead = false
    }

    fun cancelBackgroundCacheWrites() {
        homeJob?.cancel()
        homeJob = null
        chartsJob?.cancel()
        chartsJob = null
    }

    fun cancelChartsJob() {
        chartsJob?.cancel()
        chartsJob = null
    }

    fun clearMemoryCaches() {
        fullHomeCachedAtMs.clear()
    }

    fun removeServerCacheTimestamp(scopeKey: String) {
        fullHomeCachedAtMs.remove(scopeKey)
    }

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
        onCancelHeroJob()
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
                    cachedHero.firstOrNull()?.let { onHeroItemFocused(it, false) }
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
                    onClearHeroPresentation()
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
                    dailyHero.firstOrNull()?.let { onHeroItemFocused(it, false) }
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
                        onClearHeroPresentation()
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


}
