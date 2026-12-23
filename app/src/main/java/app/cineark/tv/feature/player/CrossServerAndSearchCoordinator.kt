package app.cineark.tv.feature.player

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
    private val serverTimeoutMs: Long = 8_000L,
) {
    private sealed interface SearchFetchResult<out T> {
        data class Success<T>(val items: List<T>) : SearchFetchResult<T>
        data class Failure(val message: String) : SearchFetchResult<Nothing>
    }

    private var searchJob: Job? = null
    private var pendingSearch: Job? = null
    private var runningQuery: String? = null
    private var crossServerVersionJob: Job? = null

    fun cancelSearch() {
        pendingSearch?.cancel()
        searchJob?.cancel()
        runningQuery = null
        updateState { if (it.searchLoading) it.copy(searchLoading = false, lastSearchQuery = "") else it }
    }

    fun scheduleSearch(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return clearSearch()
        pendingSearch?.cancel()
        if (runningQuery == q && searchJob?.isActive == true) return
        cancelSearch()
        val state = readState()
        if (state.lastSearchQuery == q && state.searchError == null &&
            (state.serverSearchResults.isNotEmpty() || state.searchResults.isNotEmpty())
        ) return
        pendingSearch = scope.launch {
            delay(320L)
            pendingSearch = null
            search(q)
        }
    }

    fun cancelCrossServerVersionSearch() {
        crossServerVersionJob?.cancel()
    }

    fun onAccountSwitched() {
        cancelSearch()
        crossServerVersionJob?.cancel()
    }

    /** 移除非当前账号时取消在途搜索并剥离该账号的跨服搜索结果与候选版本，防止隐私残留。 */
    fun onServerRemoved(serverId: String) {
        pendingSearch?.cancel()
        searchJob?.cancel()
        runningQuery = null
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
                hadRemovedGroup -> nextGroups.flatMap { it.items }.distinctBy { it.id }
                else -> cur.serverSearchResults
            }
            val nextVersions = cur.crossServerVersions.filterNot { it.server.id == serverId }
            val clearedInFlight = cur.searchLoading || removedActive
            val noResultsLeft = nextServerResults.isEmpty() && cur.searchResults.isEmpty()
            cur.copy(
                searchLoading = false,
                searchError = if (clearedInFlight || hadRemovedGroup) null else cur.searchError,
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
        updateState {
            it.copy(
                searchLoading = false,
                searchError = null,
                lastSearchQuery = "",
                serverSearchResults = emptyList(),
                crossServerSearchGroups = emptyList(),
                searchResults = emptyList(),
            )
        }
    }

    /** 关键词实时搜索：保留上一帧一致结果防闪烁，任一源首次落盘即原子清空未落盘源的旧词残留，避免新旧混排。 */
    fun search(query: String) {
        val q = query.trim()
        if (q.isEmpty()) {
            clearSearch()
            return
        }
        pendingSearch?.cancel()
        if (runningQuery == q && searchJob?.isActive == true) return
        runningQuery = q
        val st = settingsState()
        val (useLibrarySearch, useTmdbSearch) = AppSettingsStore.parseSearchTargets(st.searchSource)
        val crossServer = st.crossServerSearch
        val snapshot = readState()
        val active = snapshot.activeServer
        val allServers = snapshot.servers
        val epoch = currentEpoch()
        searchJob?.cancel()
        searchJob = scope.launch {
            val publishLock = Any()
            var libraryPublished = !useLibrarySearch
            var tmdbPublished = !useTmdbSearch
            var libraryError: String? = null
            var tmdbError: String? = null
            updateState { cur ->
                cur.copy(
                    searchLoading = true,
                    searchError = null,
                    serverSearchResults = if (useLibrarySearch) cur.serverSearchResults else emptyList(),
                    crossServerSearchGroups = if (useLibrarySearch && crossServer) cur.crossServerSearchGroups else emptyList(),
                    searchResults = if (useTmdbSearch) cur.searchResults else emptyList(),
                )
            }
            coroutineScope {
                if (useLibrarySearch) launch {
                    val branchScope = this
                    val targets = if (crossServer) {
                        val authed = allServers.filter { !it.accessToken.isNullOrBlank() }
                        val ordered = if (active != null) {
                            listOf(active) + authed.filterNot { it.id == active.id }
                        } else authed
                        ordered.ifEmpty { listOfNotNull(active) }
                    } else {
                        listOfNotNull(active)
                    }
                    val results = MutableList<CrossServerSearchGroup?>(targets.size) { null }
                    var published = false
                    var succeededServers = 0
                    var failedServers = 0
                    var firstError: String? = null
                    targets.forEachConcurrentResult(3, request = { srv ->
                        fetchServerSearch { serverRepository().search(srv, q, 30) }
                    }) { index, res ->
                        when (res) {
                            is SearchFetchResult.Success -> {
                                succeededServers++
                                if (res.items.isNotEmpty()) {
                                    results[index] = CrossServerSearchGroup(targets[index], res.items)
                                    val groups = results.filterNotNull()
                                    val merged = groups.flatMap { it.items }.distinctBy { it.id }
                                    synchronized(publishLock) {
                                        if (branchScope.isActive && epoch == currentEpoch()) {
                                            libraryPublished = true
                                            updateState { cur ->
                                                cur.copy(
                                                    serverSearchResults = merged,
                                                    crossServerSearchGroups = if (crossServer) groups else emptyList(),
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
                                failedServers++
                                if (firstError == null) firstError = res.message
                            }
                        }
                    }
                    ensureActive()
                    if (targets.isNotEmpty() && succeededServers == 0 && failedServers == targets.size) {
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
                                    crossServerSearchGroups = if (libraryPublished && crossServer) cur.crossServerSearchGroups else emptyList(),
                                    lastSearchQuery = q,
                                )
                            }
                        }
                    }
                }
            }
            ensureActive()
            if (epoch != currentEpoch()) return@launch
            updateState { cur ->
                val hasResults = cur.serverSearchResults.isNotEmpty() || cur.searchResults.isNotEmpty()
                val finalError = if (!hasResults) libraryError ?: tmdbError else null
                cur.copy(
                    searchLoading = false,
                    searchError = finalError,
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
        val otherServers = snapshot.servers.filter { !it.accessToken.isNullOrBlank() && it.id != currentSrv?.id }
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

                val resolvedPlayable = if (isEpisode && matchedTop.type == ItemType.SERIES) {
                    resolveRemoteEpisode(srv, matchedTop.id, item!!.parentIndexNumber, item.indexNumber)
                        ?: return emptyList()
                } else matchedTop

                val full = runCatching {
                    repo.itemDetail(srv, resolvedPlayable.id)
                }.getOrNull() ?: resolvedPlayable

                return buildCrossServerCandidates(srv, full, labelPrefix = if (isLocalServer) "本服 · " else "")
            }
            val results = MutableList<List<CrossServerVersionCandidate>>(targets.size) { emptyList() }
            fun stillCurrent() = epoch == currentEpoch() && readState().currentItem?.id == item?.id
            targets.forEachConcurrentResult(3, request = { target ->
                serverResults { queryVersions(target) }
            }) { index, candidates ->
                if (stillCurrent() && candidates.isNotEmpty()) {
                    results[index] = candidates
                    updateState { it.copy(crossServerVersions = results.flatten()) }
                }
            }
            ensureActive()
            if (stillCurrent()) updateState { it.copy(crossServerSearching = false) }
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

    private suspend fun <T> serverResults(request: suspend () -> List<T>): List<T> = try {
        withTimeoutOrNull(serverTimeoutMs) { request() }.orEmpty()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        emptyList()
    }

    private suspend fun resolveRemoteEpisode(
        server: MediaServer,
        seriesId: String,
        seasonNumber: Int?,
        episodeNumber: Int?,
    ): LibraryItem? {
        val repo = serverRepository()
        val seasons = runCatching { repo.seasons(server, seriesId) }.getOrDefault(emptyList())
        if (seasons.isEmpty()) return null
        val targetSeason = seasonNumber?.let { sn ->
            seasons.firstOrNull { it.indexNumber == sn || it.parentIndexNumber == sn }
        } ?: seasons.first()
        val eps = runCatching { repo.episodes(server, targetSeason.id, seriesId) }.getOrDefault(emptyList())
        return episodeNumber?.let { en -> eps.firstOrNull { it.indexNumber == en } } ?: eps.firstOrNull()
    }
}
