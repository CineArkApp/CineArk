package app.cineark.tv.feature.search

import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.metadata.MetadataRepository
import app.cineark.tv.feature.metadata.providers.TmdbSearchException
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
import app.cineark.tv.feature.server.CrossServerSearchGroup
import app.cineark.tv.feature.server.CrossServerVersionCandidate
import app.cineark.tv.feature.state.AccountUiState
import app.cineark.tv.feature.state.DetailsUiState
import app.cineark.tv.feature.state.SearchUiState
import app.cineark.tv.feature.server.buildCrossServerCandidates
import app.cineark.tv.feature.server.buildProviderIdQueries
import app.cineark.tv.feature.server.cacheScope
import app.cineark.tv.core.data.net.forEachConcurrentResult
import app.cineark.tv.feature.server.matchCrossServerItem

/**
 * 关键词实时搜索与跨服务器版本查询协调器。
 * 独占维护 `searchJob` 与 `crossServerVersionJob`；导航、详情切换与起播继续由 `MainViewModel` 门面编排。
 */
internal class CrossServerAndSearchCoordinator(
    private val serverRepository: () -> ServerRepository,
    private val metadataRepository: () -> MetadataRepository,
    private val settingsState: () -> AppSettingsStore.Settings,
    private val scope: CoroutineScope,
    private val readAccount: () -> AccountUiState,
    private val readSearch: () -> SearchUiState,
    private val readDetails: () -> DetailsUiState,
    private val updateSearch: ((SearchUiState) -> SearchUiState) -> Unit,
    private val updateDetails: ((DetailsUiState) -> DetailsUiState) -> Unit,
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
    private fun isolated(account: AccountUiState, settings: AppSettingsStore.Settings) =
        account.isolatedAccountMode || settings.isolatedAccountMode

    // SharedPreferences 在进程内已缓存。每次读写绑定同一个账户，避免切号后沿用旧列表。
    private fun editHistory(transform: ((List<String>) -> List<String>)? = null) {
        synchronized(historyLock) {
            val account = readAccount()
            val scoped = isolated(account, settingsState())
            val id = if (scoped) account.activeServer?.id else null
            if (scoped && id.isNullOrBlank()) {
                updateSearch { it.copy(searchHistory = emptyList()) }
                return
            }
            val entries = searchHistoryStorage.load(id)
            val next = transform?.invoke(entries) ?: entries
            if (next != entries) searchHistoryStorage.save(id, next)
            updateSearch { cur ->
                val latest = readAccount()
                if (scoped != isolated(latest, settingsState()) || (scoped && id != latest.activeServer?.id)) cur
                else cur.copy(searchHistory = next)
            }
        }
    }

    fun hydrateSearchHistory() = editHistory()

    fun recordSearchHistory(query: String) {
        if (query.isNotBlank()) editHistory { SearchHistoryStore.recordSearchHistoryEntry(it, query) }
    }

    fun removeSearchHistory(query: String) {
        if (query.isNotBlank()) editHistory { SearchHistoryStore.removeSearchHistoryEntry(it, query) }
    }

    fun clearSearchHistory() = editHistory { emptyList() }

    private fun currentScopeKey(search: SearchUiState, account: AccountUiState, settings: AppSettingsStore.Settings): String =
        "${AppSettingsStore.parseSearchTargets(settings.searchSource)}|${settings.crossServerSearch}|" +
            "${isolated(account, settings)}|${search.searchServerScopeId.orEmpty()}|${account.activeServer?.cacheScope().orEmpty()}"

    fun cancelSearch() {
        pendingSearch?.cancel()
        searchJob?.cancel()
        runningQuery = null
        runningScopeKey = null
        updateSearch { if (it.searchLoading) it.copy(searchLoading = false, lastSearchQuery = "") else it }
    }

    fun scheduleSearch(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return clearSearch()
        pendingSearch?.cancel()
        val state = readSearch()
        val scopeKey = currentScopeKey(state, readAccount(), settingsState())
        if (runningQuery == q && runningScopeKey == scopeKey && searchJob?.isActive == true) return
        val scopeChanged = (runningScopeKey ?: lastCompletedScopeKey)?.let { it != scopeKey } == true
        cancelSearch()
        if (scopeChanged) {
            lastCompletedScopeKey = null
            updateSearch {
                it.copy(
                    serverSearchResults = emptyList(),
                    crossServerSearchGroups = emptyList(),
                    searchResults = emptyList(),
                    failedSearchServers = emptyList(),
                    searchError = null,
                    lastSearchQuery = "",
                )
            }
        }
        if (!scopeChanged && state.lastSearchQuery == q && lastCompletedScopeKey == scopeKey &&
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
        synchronized(historyLock) { searchHistoryStorage.save(serverId, emptyList()) }
        pendingSearch?.cancel()
        searchJob?.cancel()
        runningQuery = null
        runningScopeKey = null
        lastCompletedScopeKey = null
        crossServerVersionJob?.cancel()
        val removedActive = readAccount().activeServer?.id == serverId
        updateSearch { cur ->
            val hadRemovedGroup = cur.crossServerSearchGroups.any { it.server.id == serverId }
            val nextGroups = if (hadRemovedGroup) {
                cur.crossServerSearchGroups.filterNot { it.server.id == serverId }
            } else {
                cur.crossServerSearchGroups
            }
            val nextServerResults = when {
                removedActive -> emptyList()
                hadRemovedGroup -> nextGroups.flatMap { it.items }
                else -> cur.serverSearchResults
            }
            val clearedInFlight = cur.searchLoading || removedActive
            val noResultsLeft = nextServerResults.isEmpty() && cur.searchResults.isEmpty()
            cur.copy(
                searchLoading = false,
                searchHistory = if (removedActive && isolated(readAccount(), settingsState())) emptyList() else cur.searchHistory,
                searchError = if (clearedInFlight || hadRemovedGroup) null else cur.searchError,
                failedSearchServers = cur.failedSearchServers - serverId,
                searchServerScopeId = if (cur.searchServerScopeId == serverId) null else cur.searchServerScopeId,
                lastSearchQuery = if (clearedInFlight || (hadRemovedGroup && noResultsLeft)) "" else cur.lastSearchQuery,
                serverSearchResults = nextServerResults,
                crossServerSearchGroups = nextGroups,
            )
        }
        updateDetails { cur ->
            cur.copy(
                failedVersionServers = cur.failedVersionServers - serverId,
                crossServerVersions = cur.crossServerVersions.filterNot { it.server.id == serverId },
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
        updateSearch {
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
        val searchSnapshot = readSearch()
        val accountSnapshot = readAccount()
        val scopeKey = currentScopeKey(searchSnapshot, accountSnapshot, st)
        if (!force && runningQuery == q && runningScopeKey == scopeKey && searchJob?.isActive == true) return
        runningQuery = q
        runningScopeKey = scopeKey
        val (useLibrarySearch, useTmdbSearch) = AppSettingsStore.parseSearchTargets(st.searchSource)
        val isolatedMode = isolated(accountSnapshot, st)
        val crossServer = !isolatedMode && st.crossServerSearch
        val active = accountSnapshot.activeServer
        val allServers = accountSnapshot.servers
        val authed = allServers.filter { !it.accessToken.isNullOrBlank() }
        val ordered = if (active != null) {
            listOf(active) + authed.filterNot { it.id == active.id }
        } else authed
        val scopedServer = if (isolatedMode) {
            active
        } else {
            searchSnapshot.searchServerScopeId?.let { scopeId ->
                ordered.firstOrNull { it.id == scopeId }
            }
        }
        val useCrossServerGroups = !isolatedMode && (crossServer || scopedServer != null)
        val clearStaleLibrary = !useLibrarySearch || force ||
            (lastCompletedScopeKey != null && lastCompletedScopeKey != scopeKey)
        val epoch = currentEpoch()
        searchJob?.cancel()
        searchJob = scope.launch {
            fun stillCurrent() = isActive && epoch == currentEpoch() &&
                scopeKey == currentScopeKey(readSearch(), readAccount(), settingsState())
            val publishLock = Any()
            var libraryPublished = !useLibrarySearch
            var tmdbPublished = !useTmdbSearch
            var libraryError: String? = null
            val failures = mutableListOf<String>()
            var tmdbError: String? = null
            updateSearch { cur ->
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
                                        if (branchScope.isActive && stillCurrent()) {
                                            libraryPublished = true
                                            updateSearch { cur ->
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
                            if (branchScope.isActive && stillCurrent()) {
                                libraryPublished = true
                                updateSearch { cur ->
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
                    } catch (e: TmdbSearchException) {
                        SearchFetchResult.Failure(e.message)
                    } catch (_: Exception) {
                        SearchFetchResult.Failure("外部搜索失败，请稍后重试")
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
                        if (branchScope.isActive && stillCurrent()) {
                            tmdbPublished = true
                            updateSearch { cur ->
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
            if (!stillCurrent()) return@launch
            lastCompletedScopeKey = scopeKey
            updateSearch { cur ->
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
        val snapshot = readDetails()
        val account = readAccount()
        val item = snapshot.currentItem
        val md = snapshot.metadata
        val isolatedMode = isolated(account, settingsState())
        val otherServers = if (isolatedMode) {
            emptyList()
        } else {
            account.servers.filter { !it.accessToken.isNullOrBlank() && it.id != currentSrv?.id }
        }
        val targets = buildList {
            if (currentSrv != null && !currentSrv.accessToken.isNullOrBlank() &&
                (!isolatedMode || currentSrv.id == account.activeServer?.id)
            ) add(currentSrv to true)
            otherServers.forEach { add(it to false) }
        }
        crossServerVersionJob?.cancel()
        if (targets.isEmpty() || (item == null && md == null)) {
            updateDetails {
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
        updateDetails {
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
                    expectedType = queryTypes.singleOrNull(),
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
            fun stillCurrent() = isActive && epoch == currentEpoch() &&
                isolatedMode == isolated(readAccount(), settingsState()) && readDetails().let {
                it.currentItem?.id == item?.id &&
                    it.detailServer?.id == snapshot.detailServer?.id &&
                    (item != null || it.metadata === md)
            }
            targets.forEachConcurrentResult(3, request = { target ->
                fetchServerSearch { queryVersions(target) }
            }) { index, result ->
                when (result) {
                    is SearchFetchResult.Failure -> failed += targets[index].first.id
                    is SearchFetchResult.Success -> if (stillCurrent() && result.items.isNotEmpty()) {
                        results[index] = result.items
                        updateDetails { it.copy(crossServerVersions = results.flatten()) }
                    }
                }
            }
            ensureActive()
            if (stillCurrent()) updateDetails {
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
