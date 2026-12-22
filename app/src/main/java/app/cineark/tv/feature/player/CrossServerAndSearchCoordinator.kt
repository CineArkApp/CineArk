package app.cineark.tv.feature.player

import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.metadata.MetadataRepository
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.ServerRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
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
) {
    private var searchJob: Job? = null
    private var crossServerVersionJob: Job? = null

    fun cancelSearch() {
        searchJob?.cancel()
    }

    fun cancelCrossServerVersionSearch() {
        crossServerVersionJob?.cancel()
    }

    fun onAccountSwitched() {
        searchJob?.cancel()
        crossServerVersionJob?.cancel()
    }

    /** 清空搜索结果与进行中的搜索请求。 */
    fun clearSearch() {
        searchJob?.cancel()
        updateState {
            it.copy(
                searchLoading = false,
                lastSearchQuery = "",
                error = null,
                serverSearchResults = emptyList(),
                crossServerSearchGroups = emptyList(),
                searchResults = emptyList(),
            )
        }
    }

    /** 关键词实时搜索：保留上一帧结果防闪烁，并发增量刷新当前/全部已登录媒体库与 TMDB/外部源。 */
    fun search(query: String) {
        val q = query.trim()
        if (q.isEmpty()) {
            clearSearch()
            return
        }
        val st = settingsState()
        val (useLibrarySearch, useTmdbSearch) = AppSettingsStore.parseSearchTargets(st.searchSource)
        val crossServer = st.crossServerSearch
        val snapshot = readState()
        val active = snapshot.activeServer
        val allServers = snapshot.servers
        val epoch = currentEpoch()
        searchJob?.cancel()
        searchJob = scope.launch {
            updateState { cur ->
                cur.copy(
                    searchLoading = true,
                    error = null,
                    serverSearchResults = if (useLibrarySearch) cur.serverSearchResults else emptyList(),
                    crossServerSearchGroups = if (useLibrarySearch && crossServer) cur.crossServerSearchGroups else emptyList(),
                    searchResults = if (useTmdbSearch) cur.searchResults else emptyList(),
                )
            }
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
                        val repo = serverRepository()
                        val perServer = targets.map { srv ->
                            async {
                                srv to runCatching { repo.search(srv, q, 30) }
                                    .getOrDefault(emptyList())
                            }
                        }.awaitAll()
                        ensureActive()
                        if (epoch != currentEpoch()) return@launch
                        val groups = perServer
                            .filter { it.second.isNotEmpty() }
                            .map { CrossServerSearchGroup(it.first, it.second) }
                        val merged = groups.flatMap { it.items }.distinctBy { it.id }
                        updateState { cur ->
                            cur.copy(
                                serverSearchResults = merged,
                                crossServerSearchGroups = if (crossServer) groups else emptyList(),
                                lastSearchQuery = q,
                            )
                        }
                    } else {
                        if (epoch != currentEpoch()) return@launch
                        updateState { cur ->
                            cur.copy(
                                serverSearchResults = emptyList(),
                                crossServerSearchGroups = emptyList(),
                                lastSearchQuery = q,
                            )
                        }
                    }
                }
                if (useTmdbSearch) launch {
                    val hits = runCatching { metadataRepository().search(q) }.getOrDefault(emptyList())
                    ensureActive()
                    if (epoch != currentEpoch()) return@launch
                    updateState { cur ->
                        cur.copy(
                            searchResults = hits,
                            lastSearchQuery = q,
                        )
                    }
                }
            }
            ensureActive()
            if (epoch != currentEpoch()) return@launch
            updateState { cur ->
                cur.copy(
                    searchLoading = false,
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
            val collected = coroutineScope {
                targets.map { (srv, isLocalServer) ->
                    async {
                        runCatching {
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
                            ) ?: return@runCatching emptyList()

                            val resolvedPlayable = if (isEpisode && matchedTop.type == ItemType.SERIES) {
                                resolveRemoteEpisode(srv, matchedTop.id, item!!.parentIndexNumber, item.indexNumber)
                                    ?: return@runCatching emptyList()
                            } else matchedTop

                            val full = runCatching {
                                repo.itemDetail(srv, resolvedPlayable.id)
                            }.getOrNull() ?: resolvedPlayable

                            buildCrossServerCandidates(srv, full, labelPrefix = if (isLocalServer) "本服 · " else "")
                        }.getOrDefault(emptyList())
                    }
                }.awaitAll().flatten()
            }
            ensureActive()
            if (epoch != currentEpoch() || readState().currentItem?.id != item?.id) return@launch
            updateState {
                it.copy(
                    crossServerVersions = collected,
                    crossServerSearching = false,
                )
            }
        }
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
