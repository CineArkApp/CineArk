package app.cineark.tv.feature.search

import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.metadata.MetadataRepository
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.ServerRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import app.cineark.tv.feature.main.CrossServerSearchGroup
import app.cineark.tv.feature.main.CrossServerVersionCandidate
import app.cineark.tv.feature.main.MainUiState
import app.cineark.tv.feature.main.MainViewModel
import app.cineark.tv.feature.details.buildCrossServerCandidates
import app.cineark.tv.feature.details.buildProviderIdQueries
import app.cineark.tv.feature.home.cacheScope
import app.cineark.tv.feature.main.forEachConcurrentResult
import app.cineark.tv.feature.details.matchCrossServerItem

/**
 * 关键词实时搜索与跨服务器版本查询协调器。
 * 独占维护 `searchJob` 与 `crossServerVersionJob`；导航、详情切换与起播继续由 `MainViewModel` 门面编排。
 */
internal class CrossServerAndSearchCoordinator(
    private val serverRepository: () -> ServerRepository,
    private val metadataRepository: () -> MetadataRepository,
    private val settingsState: () -> AppSettingsStore.Settings,
    private val scope: CoroutineScope,
    private val readState: () -> MainUiState,
    private val updateState: ((MainUiState) -> MainUiState) -> Unit,
    private val currentEpoch: () -> Long,
    private val searchHistoryStorage: SearchHistoryStorage = NoOpSearchHistoryStorage,
    private val serverTimeoutMs: Long = 8_000L,
) {
    private sealed interface SearchFetchResult<out T> {
        data class Success<T>(val items: List<T>) : SearchFetchResult<T>
        data class Failure(val message: String) : SearchFetchResult<Nothing>
    }

    private var searchJob: Job? = null
    private var pendingSearch: Job? = null
    private var runningQuery: String? = null
    private var runningScopeKey: String? = null
    private var lastCompletedScopeKey: String? = null
    private var crossServerVersionJob: Job? = null
    private val historyLock = Any()
    private var historyLoaded = false
    private var historyCache: List<String> = emptyList()

    private fun ensureHistoryLoadedLocked(): List<String> {
        if (!historyLoaded) {
            historyCache = searchHistoryStorage.load()
            historyLoaded = true
        }
        return historyCache
    }

    fun hydrateSearchHistory() {
        synchronized(historyLock) {
            if (historyLoaded) return
            val loaded = ensureHistoryLoadedLocked()
            updateState { cur ->
                if (cur.searchHistory == loaded) cur else cur.copy(searchHistory = loaded)
            }
        }
    }

    fun recordSearchHistory(query: String) {
        val normalized = query.trim()
        if (normalized.isEmpty()) return
        synchronized(historyLock) {
            val base = ensureHistoryLoadedLocked()
            val updated = SearchHistoryStore.recordSearchHistoryEntry(base, normalized)
            historyCache = updated
            searchHistoryStorage.save(updated)
            updateState { cur ->
                if (cur.searchHistory == updated) cur else cur.copy(searchHistory = updated)
            }
        }
    }

    fun removeSearchHistory(query: String) {
        val normalized = query.trim()
        if (normalized.isEmpty()) return
        synchronized(historyLock) {
            val base = ensureHistoryLoadedLocked()
            val updated = SearchHistoryStore.removeSearchHistoryEntry(base, normalized)
            historyCache = updated
            searchHistoryStorage.save(updated)
            updateState { cur ->
                if (cur.searchHistory == updated) cur else cur.copy(searchHistory = updated)
            }
        }
    }

    fun clearSearchHistory() {
        synchronized(historyLock) {
            historyLoaded = true
            historyCache = emptyList()
            searchHistoryStorage.save(emptyList())
            updateState { cur ->
                if (cur.searchHistory.isEmpty()) cur else cur.copy(searchHistory = emptyList())
            }
        }
    }

    private fun currentScopeKey(state: MainUiState, settings: AppSettingsStore.Settings): String =
        "${settings.crossServerSearch}|${settings.isolatedAccountMode}|${state.searchServerScopeId.orEmpty()}|${state.activeServer?.cacheScope().orEmpty()}"

    fun cancelSearch() {
        pendingSearch?.cancel()
        searchJob?.cancel()
        runningQuery = null
        runningScopeKey = null
        updateState { if (it.searchLoading) it.copy(searchLoading = false, lastSearchQuery = "") else it }
    }

    fun scheduleSearch(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return clearSearch()
        pendingSearch?.cancel()
        val state = readState()
        val scopeKey = currentScopeKey(state, settingsState())
        if (runningQuery == q && runningScopeKey == scopeKey && searchJob?.isActive == true) return
        cancelSearch()
        if (state.lastSearchQuery == q && lastCompletedScopeKey == scopeKey &&
            state.searchError == null && state.failedSearchServers.isEmpty() &&
            (state.serverSearchResults.isNotEmpty() || state.searchResults.isNotEmpty())
        ) return
        pendingSearch = scope.launch {
            delay(320L)
            pendingSearch = null
            search(q, force = false, recordHistory = false)
        }
    }

    fun cancelCrossServerVersionSearch() {
        crossServerVersionJob?.cancel()
    }

    fun onAccountSwitched() {
        cancelSearch()
        lastCompletedScopeKey = null
        crossServerVersionJob?.cancel()
    }

    /** 移除非当前账号时取消在途搜索并剥离该账号的跨服搜索结果与候选版本，防止隐私残留。 */
    fun onServerRemoved(serverId: String) {
        pendingSearch?.cancel()
        searchJob?.cancel()
        runningQuery = null
        runningScopeKey = null
        lastCompletedScopeKey = null
        crossServerVersionJob?.cancel()
        updateState { cur ->
            val hadRemovedGroup = cur.crossServerSearchGroups.any { it.server.id == serverId }
            val nextGroups = if (hadRemovedGroup) {
                cur.crossServerSearchGroups.filterNot { it.server.id == serverId }
            } else {
                cur.crossServerSearchGroups
            }
            val removedActive = cur.activeServer?.id == serverId
            val nextServerResults = when {
                removedActive -> emptyList()
                hadRemovedGroup -> nextGroups.flatMap { it.items }
                else -> cur.serverSearchResults
            }
            val nextVersions = cur.crossServerVersions.filterNot { it.server.id == serverId }
            val clearedInFlight = cur.searchLoading || removedActive
            val noResultsLeft = nextServerResults.isEmpty() && cur.searchResults.isEmpty()
            cur.copy(
                searchLoading = false,
                searchError = if (clearedInFlight || hadRemovedGroup) null else cur.searchError,
                failedSearchServers = cur.failedSearchServers - serverId,
                searchServerScopeId = if (cur.searchServerScopeId == serverId) null else cur.searchServerScopeId,
                failedVersionServers = cur.failedVersionServers - serverId,
                lastSearchQuery = if (clearedInFlight || (hadRemovedGroup && noResultsLeft)) "" else cur.lastSearchQuery,
                serverSearchResults = nextServerResults,
                crossServerSearchGroups = nextGroups,
                crossServerVersions = nextVersions,
                crossServerSearching = false,
            )
        }
    }

    /** 清空搜索结果与进行中的搜索请求。 */
    fun clearSearch() {
        pendingSearch?.cancel()
        searchJob?.cancel()
        runningQuery = null
        runningScopeKey = null
        lastCompletedScopeKey = null
        updateState {
            it.copy(
                searchLoading = false,
                searchError = null,
                failedSearchServers = emptyList(),
                searchServerScopeId = null,
                lastSearchQuery = "",
                serverSearchResults = emptyList(),
                crossServerSearchGroups = emptyList(),
                searchResults = emptyList(),
            )
        }
    }

    /** 关键词实时搜索：保留上一帧一致结果防闪烁，任一源首次落盘即原子清空未落盘源的旧词残留，避免新旧混排。 */
    fun search(query: String, force: Boolean = false, recordHistory: Boolean = false) {
        val q = query.trim()
        if (q.isEmpty()) {
            clearSearch()
            return
        }
        if (recordHistory) {
            recordSearchHistory(q)
        }
        pendingSearch?.cancel()
        val st = settingsState()
        val snapshot = readState()
        val scopeKey = currentScopeKey(snapshot, st)
        if (!force && runningQuery == q && runningScopeKey == scopeKey && searchJob?.isActive == true) return
        runningQuery = q
        runningScopeKey = scopeKey
        val (useLibrarySearch, useTmdbSearch) = AppSettingsStore.parseSearchTargets(st.searchSource)
        val crossServer = if (st.isolatedAccountMode) false else st.crossServerSearch
        val active = snapshot.activeServer
        val allServers = snapshot.servers
        val authed = allServers.filter { !it.accessToken.isNullOrBlank() }
        val ordered = if (active != null) {
            listOf(active) + authed.filterNot { it.id == active.id }
        } else authed
        val scopedServer = if (st.isolatedAccountMode) {
            active
        } else {
            snapshot.searchServerScopeId?.let { scopeId ->
                ordered.firstOrNull { it.id == scopeId }
            }
        }
        val useCrossServerGroups = !st.isolatedAccountMode && (crossServer || scopedServer != null)
        val clearStaleLibrary = !useLibrarySearch || force ||
            (lastCompletedScopeKey != null && lastCompletedScopeKey != scopeKey)
        val epoch = currentEpoch()
        searchJob?.cancel()
        searchJob = scope.launch {
            val publishLock = Any()
            var libraryPublished = !useLibrarySearch
            var tmdbPublished = !useTmdbSearch
            var libraryError: String? = null
            val failures = mutableListOf<String>()
            var tmdbError: String? = null
            updateState { cur ->
                cur.copy(
                    searchLoading = true,
                    searchError = null,
                    failedSearchServers = emptyList(),
                    serverSearchResults = if (clearStaleLibrary) emptyList() else cur.serverSearchResults,
                    crossServerSearchGroups = if (clearStaleLibrary || !useCrossServerGroups) emptyList() else cur.crossServerSearchGroups,
                    searchResults = if (useTmdbSearch) cur.searchResults else emptyList(),
                )
            }
            coroutineScope {
                if (useLibrarySearch) launch {
                    val branchScope = this
                    val targets = when {
                        scopedServer != null -> listOf(scopedServer)
                        crossServer -> ordered.ifEmpty { listOfNotNull(active) }
                        else -> listOfNotNull(active)
                    }
                    val results = MutableList<CrossServerSearchGroup?>(targets.size) { null }
                    var published = false
                    var firstError: String? = null
                    targets.forEachConcurrentResult(3, request = { srv ->
                        fetchServerSearch { serverRepository().search(srv, q, 30) }
                    }) { index, res ->
                        when (res) {
                            is SearchFetchResult.Success -> {
                                if (res.items.isNotEmpty()) {
                                    results[index] = CrossServerSearchGroup(targets[index], res.items)
                                    val groups = results.filterNotNull()
                                    val merged = groups.flatMap { it.items }
                                    synchronized(publishLock) {
                                        if (branchScope.isActive && epoch == currentEpoch()) {
                                            libraryPublished = true
                                            updateState { cur ->
                                                cur.copy(
                                                    serverSearchResults = merged,
                                                    crossServerSearchGroups = if (useCrossServerGroups) groups else emptyList(),
                                                    searchResults = if (tmdbPublished) cur.searchResults else emptyList(),
                                                    lastSearchQuery = q,
                                                )
                                            }
                                            published = true
                                        }
                                    }
                                }
                            }
                            is SearchFetchResult.Failure -> {
                                failures += targets[index].id
                                if (firstError == null) firstError = res.message
                            }
                        }
                    }
                    ensureActive()
                    if (targets.isNotEmpty() && failures.size == targets.size) {
                        libraryError = firstError ?: "媒体服务器暂不可用，请稍后重试"
                    }
                    if (!published) {
                        synchronized(publishLock) {
                            if (branchScope.isActive && epoch == currentEpoch()) {
                                libraryPublished = true
                                updateState { cur ->
                                    cur.copy(
                                        serverSearchResults = emptyList(),
                                        crossServerSearchGroups = emptyList(),
                                        searchResults = if (tmdbPublished) cur.searchResults else emptyList(),
                                        lastSearchQuery = q,
                                    )
                                }
                            }
                        }
                    }
                }
                if (useTmdbSearch) launch {
                    val branchScope = this
                    val tmdbResult = try {
                        SearchFetchResult.Success(metadataRepository().search(q))
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (e: Exception) {
                        SearchFetchResult.Failure(e.message?.takeIf { it.isNotBlank() } ?: "外部搜索失败，请稍后重试")
                    }
                    ensureActive()
                    val hits = when (tmdbResult) {
                        is SearchFetchResult.Success -> tmdbResult.items
                        is SearchFetchResult.Failure -> {
                            tmdbError = tmdbResult.message
                            emptyList()
                        }
                    }
                    synchronized(publishLock) {
                        if (branchScope.isActive && epoch == currentEpoch()) {
                            tmdbPublished = true
                            updateState { cur ->
                                cur.copy(
                                    searchResults = hits,
                                    serverSearchResults = if (libraryPublished) cur.serverSearchResults else emptyList(),
                                    crossServerSearchGroups = if (libraryPublished && useCrossServerGroups) cur.crossServerSearchGroups else emptyList(),
                                    lastSearchQuery = q,
                                )
                            }
                        }
                    }
                }
            }
            ensureActive()
            if (epoch != currentEpoch()) return@launch
            lastCompletedScopeKey = scopeKey
            updateState { cur ->
                val hasResults = cur.serverSearchResults.isNotEmpty() || cur.searchResults.isNotEmpty()
                val finalError = if (!hasResults) libraryError ?: tmdbError else null
                cur.copy(
                    searchLoading = false,
                    searchError = finalError,
                    failedSearchServers = failures.toList(),
                    lastSearchQuery = q,
                )
            }
        }
    }

    /** 跨服务器 + 同服务器其它媒体库「搜索其它版本」：按 ProviderIds + 标题/年份匹配同源可播副本。 */
    fun searchCrossServerVersions(currentSrv: MediaServer?) {
        val snapshot = readState()
        val item = snapshot.currentItem
        val md = snapshot.metadata
        val otherServers = if (settingsState().isolatedAccountMode) {
            emptyList()
        } else {
            snapshot.servers.filter { !it.accessToken.isNullOrBlank() && it.id != currentSrv?.id }
        }
        val targets = buildList {
            if (currentSrv != null && !currentSrv.accessToken.isNullOrBlank()) add(currentSrv to true)
            otherServers.forEach { add(it to false) }
        }
        crossServerVersionJob?.cancel()
        if (targets.isEmpty() || (item == null && md == null)) {
            updateState {
                it.copy(
                    crossServerVersions = emptyList(),
                    crossServerSearching = false,
                    crossServerServerCount = 0,
                    failedVersionServers = emptyList(),
                )
            }
            return
        }
        val epoch = currentEpoch()
        updateState {
            it.copy(
                crossServerVersions = emptyList(),
                crossServerSearching = true,
                crossServerServerCount = targets.size,
                failedVersionServers = emptyList(),
            )
        }
        crossServerVersionJob = scope.launch {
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
            val repo = serverRepository()
            suspend fun queryVersions(target: Pair<MediaServer, Boolean>): List<CrossServerVersionCandidate> {
                val (srv, isLocalServer) = target
                val providerHits = if (providerQueries.isNotEmpty()) {
                    repo.itemsByProviderIds(srv, providerQueries, queryTypes, 12)
                } else emptyList()
                val rawCandidates = if (providerHits.isNotEmpty()) {
                    providerHits
                } else if (queryTitle.isNotBlank()) {
                    repo.search(srv, queryTitle, 15)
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
                ) ?: return emptyList()

                val resolvedPlayable = if (isEpisode) {
                    if (matchedTop.type != ItemType.SERIES) return emptyList()
                    resolveRemoteEpisode(srv, matchedTop.id, item!!.parentIndexNumber, item.indexNumber)
                        ?: return emptyList()
                } else matchedTop

                val full = runCatching {
                    repo.itemDetail(srv, resolvedPlayable.id)
                }.getOrNull() ?: resolvedPlayable
                if (full.id != resolvedPlayable.id) return emptyList()
                if (isEpisode && (full.type != ItemType.EPISODE ||
                        full.indexNumber?.let { it != item?.indexNumber } == true ||
                        full.parentIndexNumber?.let { it != item?.parentIndexNumber } == true ||
                        full.seriesId?.let { it != matchedTop.id } == true ||
                        (full.seasonId != null && resolvedPlayable.seasonId != null && full.seasonId != resolvedPlayable.seasonId))
                ) return emptyList()

                return buildCrossServerCandidates(srv, full, labelPrefix = if (isLocalServer) "本服 · " else "")
            }
            val results = MutableList<List<CrossServerVersionCandidate>>(targets.size) { emptyList() }
            val failed = mutableListOf<String>()
            fun stillCurrent() = epoch == currentEpoch() && readState().let {
                it.currentItem?.id == item?.id && it.detailServer?.id == snapshot.detailServer?.id
            }
            targets.forEachConcurrentResult(3, request = { target ->
                fetchServerSearch { queryVersions(target) }
            }) { index, result ->
                when (result) {
                    is SearchFetchResult.Failure -> failed += targets[index].first.id
                    is SearchFetchResult.Success -> if (stillCurrent() && result.items.isNotEmpty()) {
                        results[index] = result.items
                        updateState { it.copy(crossServerVersions = results.flatten()) }
                    }
                }
            }
            ensureActive()
            if (stillCurrent()) updateState {
                it.copy(crossServerSearching = false, failedVersionServers = failed.toList())
            }
        }
    }

    private suspend fun <T> fetchServerSearch(request: suspend () -> List<T>): SearchFetchResult<T> = try {
        val items = withTimeoutOrNull(serverTimeoutMs) { request() }
        if (items != null) SearchFetchResult.Success(items)
        else SearchFetchResult.Failure("搜索超时，请稍后重试")
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (e: Exception) {
        SearchFetchResult.Failure(e.message?.takeIf { it.isNotBlank() } ?: "服务器连接失败，请稍后重试")
    }

    private suspend fun resolveRemoteEpisode(
        server: MediaServer,
        seriesId: String,
        seasonNumber: Int?,
        episodeNumber: Int?,
    ): LibraryItem? {
        // 跨服换源必须能确定同一集，不能用列表第一项代替缺失的季或集。
        if (seasonNumber == null || episodeNumber == null) return null
        val repo = serverRepository()
        val targetSeason = repo.seasons(server, seriesId).firstOrNull {
            (it.indexNumber ?: it.parentIndexNumber) == seasonNumber &&
                (it.seriesId == null || it.seriesId == seriesId)
        } ?: return null
        return repo.episodes(server, targetSeason.id, seriesId).firstOrNull {
            it.type == ItemType.EPISODE && it.indexNumber == episodeNumber &&
                (it.parentIndexNumber == null || it.parentIndexNumber == seasonNumber) &&
                (it.seasonId == null || it.seasonId == targetSeason.id) &&
                (it.seriesId == null || it.seriesId == seriesId)
        }
    }
}
