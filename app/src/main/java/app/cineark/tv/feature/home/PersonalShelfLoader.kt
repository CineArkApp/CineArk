package app.cineark.tv.feature.home

import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.ServerRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull
import app.cineark.tv.feature.state.MainUiState
import app.cineark.tv.core.data.net.forEachConcurrentResult
import app.cineark.tv.feature.server.cacheScope
import app.cineark.tv.feature.server.filterAndSortResumeItems
import app.cineark.tv.feature.state.DashboardTab
import app.cineark.tv.feature.state.PERSONAL_REQUEST_TIMEOUT_MS
import app.cineark.tv.feature.state.PERSONAL_REVISION_COALESCE_MS
import app.cineark.tv.feature.state.PERSONAL_RESUME_LIMIT
import app.cineark.tv.feature.state.PersonalServerFeedState
import app.cineark.tv.feature.state.ServerLibrariesState
import app.cineark.tv.feature.state.PersonalFetchResult
import app.cineark.tv.feature.state.personalServers

internal suspend fun <T> fetchWithPersonalTimeout(
    timeoutMs: Long = PERSONAL_REQUEST_TIMEOUT_MS,
    block: suspend () -> T,
): PersonalFetchResult<T> = try {
    val result = withTimeoutOrNull(timeoutMs) { block() }
    if (result != null) PersonalFetchResult.Success(result)
    else PersonalFetchResult.Failure("连接超时")
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (e: Exception) {
    val msg = e.message?.takeIf { it.isNotBlank() }
    PersonalFetchResult.Failure(
        if (msg != null && msg.contains("timeout", ignoreCase = true)) "连接超时" else "连接失败",
    )
}

/** 仅在「历史」和「收藏」页观察跨服数据；首页严格仅使用当前服 `resumeItems`，不做跨服聚合。 */
internal suspend fun observePersonalShelf(
    tab: DashboardTab,
    repo: ServerRepository,
    read: () -> MainUiState,
    timeoutMs: Long = PERSONAL_REQUEST_TIMEOUT_MS,
    revisionDebounceMs: Long = PERSONAL_REVISION_COALESCE_MS,
    update: ((MainUiState) -> MainUiState) -> Unit,
) {
    when (tab) {
        DashboardTab.HISTORY -> observePersonalHistory(repo, read, timeoutMs, revisionDebounceMs, update)
        DashboardTab.FAVORITES -> observePersonalFavorites(repo, read, timeoutMs, revisionDebounceMs, update)
        DashboardTab.HOME, DashboardTab.LIBRARY -> return
    }
}

/** 历史页观测器：并发拉取所有已登录服务器的 /Items/Resume（严禁拉取 IsPlayed）；后续仅针对变更服做防抖增量刷新，不打断其它服或清除失败服重试入口。 */
internal suspend fun observePersonalHistory(
    repo: ServerRepository,
    read: () -> MainUiState,
    timeoutMs: Long = PERSONAL_REQUEST_TIMEOUT_MS,
    revisionDebounceMs: Long = PERSONAL_REVISION_COALESCE_MS,
    update: ((MainUiState) -> MainUiState) -> Unit,
) {
    val servers = read().personalServers()
    if (servers.isEmpty()) return
    val serverScopes = servers.associate { it.id to it.cacheScope() }
    var committedRevisions: Map<String, Long>? = null
    repo.libraryRevisions
        .map { revs -> servers.associate { it.id to (revs[it.id] ?: 0L) } }
        .distinctUntilChanged()
        .collectLatest { currentRevs ->
            val prevRevs = committedRevisions
            val targetServers = if (prevRevs == null) {
                servers
            } else {
                if (revisionDebounceMs > 0L) delay(revisionDebounceMs)
                servers.filter { srv -> currentRevs[srv.id] != prevRevs[srv.id] }
            }
            committedRevisions = currentRevs
            if (targetServers.isEmpty()) return@collectLatest
            val targetIds = targetServers.mapTo(HashSet(targetServers.size)) { it.id }
            update { cur ->
                val currentMap = cur.personal.historyByServer
                val nextMap = buildMap {
                    servers.forEach { server ->
                        val scope = serverScopes.getValue(server.id)
                        val prev = currentMap[server.id]?.takeIf { it.scope == scope }
                        if (server.id in targetIds) {
                            put(
                                server.id,
                                (prev ?: PersonalServerFeedState(scope = scope)).copy(
                                    loading = true,
                                    errorMessage = null,
                                    retrying = false,
                                    scope = scope,
                                ),
                            )
                        } else if (prev != null) {
                            put(server.id, prev)
                        }
                    }
                }
                cur.copy(personal = cur.personal.copy(historyByServer = nextMap))
            }
            targetServers.forEachConcurrentResult(3, request = { server ->
                fetchWithPersonalTimeout(timeoutMs) {
                    filterAndSortResumeItems(repo.resumeItems(server, PERSONAL_RESUME_LIMIT))
                }
            }) { index, result ->
                val server = targetServers[index]
                val scope = serverScopes.getValue(server.id)
                update { cur ->
                    val curSrv = cur.personalServers().firstOrNull { it.id == server.id }
                    if (curSrv == null || curSrv.cacheScope() != scope) return@update cur
                    val nextEntry = when (result) {
                        is PersonalFetchResult.Success -> PersonalServerFeedState(
                            items = result.data,
                            loaded = true,
                            loading = false,
                            errorMessage = null,
                            retrying = false,
                            scope = scope,
                        )
                        is PersonalFetchResult.Failure -> PersonalServerFeedState(
                            items = emptyList(),
                            loaded = true,
                            loading = false,
                            errorMessage = result.message,
                            retrying = false,
                            scope = scope,
                        )
                    }
                    cur.copy(
                        personal = cur.personal.copy(
                            historyByServer = cur.personal.historyByServer + (server.id to nextEntry),
                        ),
                    )
                }
            }
        }
}

/** 历史页单服重试：仅重新拉取指定服务器的未看完续播记录。 */
internal suspend fun performRetryPersonalHistoryServer(
    serverId: String,
    repo: ServerRepository,
    read: () -> MainUiState,
    timeoutMs: Long = PERSONAL_REQUEST_TIMEOUT_MS,
    update: ((MainUiState) -> MainUiState) -> Unit,
) {
    val server = read().personalServers().firstOrNull { it.id == serverId } ?: return
    val scope = server.cacheScope()
    update { cur ->
        val prev = cur.personal.historyByServer[serverId]?.takeIf { it.scope == scope }
        val retryingEntry = (prev ?: PersonalServerFeedState(errorMessage = "连接超时", scope = scope)).copy(
            loading = true,
            retrying = true,
            scope = scope,
        )
        cur.copy(
            personal = cur.personal.copy(
                historyByServer = cur.personal.historyByServer + (serverId to retryingEntry),
            ),
        )
    }
    val result = fetchWithPersonalTimeout(timeoutMs) {
        filterAndSortResumeItems(repo.resumeItems(server, PERSONAL_RESUME_LIMIT))
    }
    update { cur ->
        val curSrv = cur.personalServers().firstOrNull { it.id == serverId }
        if (curSrv == null || curSrv.cacheScope() != scope) return@update cur
        val nextEntry = when (result) {
            is PersonalFetchResult.Success -> PersonalServerFeedState(
                items = result.data,
                loaded = true,
                loading = false,
                errorMessage = null,
                retrying = false,
                scope = scope,
            )
            is PersonalFetchResult.Failure -> PersonalServerFeedState(
                items = emptyList(),
                loaded = true,
                loading = false,
                errorMessage = result.message,
                retrying = false,
                scope = scope,
            )
        }
        cur.copy(
            personal = cur.personal.copy(
                historyByServer = cur.personal.historyByServer + (serverId to nextEntry),
            ),
        )
    }
}

/** 收藏页观测器：并发拉取所有已登录服务器的收藏列表，同步当前服 `favorites`；后续仅针对变更服增量刷新，不打断其它服或清除失败服重试入口。 */
internal suspend fun observePersonalFavorites(
    repo: ServerRepository,
    read: () -> MainUiState,
    timeoutMs: Long = PERSONAL_REQUEST_TIMEOUT_MS,
    revisionDebounceMs: Long = PERSONAL_REVISION_COALESCE_MS,
    update: ((MainUiState) -> MainUiState) -> Unit,
) {
    val servers = read().personalServers()
    if (servers.isEmpty()) return
    val serverScopes = servers.associate { it.id to it.cacheScope() }
    var committedRevisions: Map<String, Long>? = null
    repo.libraryRevisions
        .map { revs -> servers.associate { it.id to (revs[it.id] ?: 0L) } }
        .distinctUntilChanged()
        .collectLatest { currentRevs ->
            val prevRevs = committedRevisions
            val targetServers = if (prevRevs == null) {
                servers
            } else {
                if (revisionDebounceMs > 0L) delay(revisionDebounceMs)
                servers.filter { srv -> currentRevs[srv.id] != prevRevs[srv.id] }
            }
            committedRevisions = currentRevs
            if (targetServers.isEmpty()) return@collectLatest
            val targetIds = targetServers.mapTo(HashSet(targetServers.size)) { it.id }
            update { cur ->
                val currentMap = cur.personal.favoritesByServer
                val nextMap = buildMap {
                    servers.forEach { server ->
                        val scope = serverScopes.getValue(server.id)
                        val prev = currentMap[server.id]?.takeIf { it.scope == scope }
                        if (server.id in targetIds) {
                            put(
                                server.id,
                                (prev ?: PersonalServerFeedState(scope = scope)).copy(
                                    loading = true,
                                    errorMessage = null,
                                    retrying = false,
                                    scope = scope,
                                ),
                            )
                        } else if (prev != null) {
                            put(server.id, prev)
                        }
                    }
                }
                cur.copy(personal = cur.personal.copy(favoritesByServer = nextMap))
            }
            targetServers.forEachConcurrentResult(3, request = { server ->
                fetchWithPersonalTimeout(timeoutMs) {
                    repo.favorites(server)
                }
            }) { index, result ->
                val server = targetServers[index]
                val scope = serverScopes.getValue(server.id)
                update { cur ->
                    val curSrv = cur.personalServers().firstOrNull { it.id == server.id }
                    if (curSrv == null || curSrv.cacheScope() != scope) return@update cur
                    val isActive = cur.activeServer?.id == server.id
                    val nextEntry = when (result) {
                        is PersonalFetchResult.Success -> PersonalServerFeedState(
                            items = result.data,
                            loaded = true,
                            loading = false,
                            errorMessage = null,
                            retrying = false,
                            scope = scope,
                        )
                        is PersonalFetchResult.Failure -> PersonalServerFeedState(
                            items = emptyList(),
                            loaded = true,
                            loading = false,
                            errorMessage = result.message,
                            retrying = false,
                            scope = scope,
                        )
                    }
                    cur.copy(
                        favorites = if (isActive && result is PersonalFetchResult.Success) result.data else cur.favorites,
                        personal = cur.personal.copy(
                            favoritesByServer = cur.personal.favoritesByServer + (server.id to nextEntry),
                        ),
                    )
                }
            }
        }
}

/** 收藏页单服重试：仅重新拉取指定服务器的收藏列表。 */
internal suspend fun performRetryPersonalFavoritesServer(
    serverId: String,
    repo: ServerRepository,
    read: () -> MainUiState,
    timeoutMs: Long = PERSONAL_REQUEST_TIMEOUT_MS,
    update: ((MainUiState) -> MainUiState) -> Unit,
) {
    val server = read().personalServers().firstOrNull { it.id == serverId } ?: return
    val scope = server.cacheScope()
    update { cur ->
        val prev = cur.personal.favoritesByServer[serverId]?.takeIf { it.scope == scope }
        val retryingEntry = (prev ?: PersonalServerFeedState(errorMessage = "连接超时", scope = scope)).copy(
            loading = true,
            retrying = true,
            scope = scope,
        )
        cur.copy(
            personal = cur.personal.copy(
                favoritesByServer = cur.personal.favoritesByServer + (serverId to retryingEntry),
            ),
        )
    }
    val result = fetchWithPersonalTimeout(timeoutMs) {
        repo.favorites(server, forceRefresh = true)
    }
    update { cur ->
        val curSrv = cur.personalServers().firstOrNull { it.id == serverId }
        if (curSrv == null || curSrv.cacheScope() != scope) return@update cur
        val isActive = cur.activeServer?.id == serverId
        val nextEntry = when (result) {
            is PersonalFetchResult.Success -> PersonalServerFeedState(
                items = result.data,
                loaded = true,
                loading = false,
                errorMessage = null,
                retrying = false,
                scope = scope,
            )
            is PersonalFetchResult.Failure -> PersonalServerFeedState(
                items = emptyList(),
                loaded = true,
                loading = false,
                errorMessage = result.message,
                retrying = false,
                scope = scope,
            )
        }
        cur.copy(
            favorites = if (isActive && result is PersonalFetchResult.Success) result.data else cur.favorites,
            personal = cur.personal.copy(
                favoritesByServer = cur.personal.favoritesByServer + (serverId to nextEntry),
            ),
        )
    }
}

/** 左侧抽屉并发加载并缓存全部已登录服务器的媒体库视图列表。 */
internal suspend fun performLoadAllServerLibraries(
    repo: ServerRepository,
    read: () -> MainUiState,
    forceRefresh: Boolean = false,
    timeoutMs: Long = PERSONAL_REQUEST_TIMEOUT_MS,
    update: ((MainUiState) -> MainUiState) -> Unit,
) {
    val snapshot = read()
    val servers = snapshot.personalServers()
    if (servers.isEmpty()) return
    val serverScopes = servers.associate { it.id to it.cacheScope() }
    val targets = mutableListOf<MediaServer>()
    val seeded = mutableMapOf<String, ServerLibrariesState>()
    servers.forEach { server ->
        val scope = serverScopes.getValue(server.id)
        val existing = snapshot.allServerLibraries[server.id]?.takeIf { it.scope == scope }
        when {
            !forceRefresh && server.id == snapshot.activeServer?.id && snapshot.libraryViews.isNotEmpty() -> {
                seeded[server.id] = ServerLibrariesState(
                    views = snapshot.libraryViews,
                    loading = false,
                    error = null,
                    scope = scope,
                )
            }
            !forceRefresh && existing != null && (existing.views.isNotEmpty() || existing.loading) -> {
                seeded[server.id] = existing
            }
            else -> {
                targets += server
                seeded[server.id] = (existing ?: ServerLibrariesState(scope = scope)).copy(
                    loading = true,
                    error = null,
                    scope = scope,
                )
            }
        }
    }
    update { cur ->
        val activeIds = servers.mapTo(HashSet(servers.size)) { it.id }
        val kept = cur.allServerLibraries.filterKeys { it in activeIds }
        cur.copy(allServerLibraries = kept + seeded)
    }
    if (targets.isEmpty()) return
    targets.forEachConcurrentResult(3, request = { server ->
        fetchWithPersonalTimeout(timeoutMs) {
            repo.userViews(server, forceRefresh = forceRefresh)
        }
    }) { index, result ->
        val server = targets[index]
        val scope = serverScopes.getValue(server.id)
        update { cur ->
            val curSrv = cur.personalServers().firstOrNull { it.id == server.id }
            if (curSrv == null || curSrv.cacheScope() != scope) return@update cur
            val nextEntry = when (result) {
                is PersonalFetchResult.Success -> ServerLibrariesState(
                    views = result.data,
                    loading = false,
                    error = null,
                    scope = scope,
                )
                is PersonalFetchResult.Failure -> ServerLibrariesState(
                    views = emptyList(),
                    loading = false,
                    error = result.message,
                    scope = scope,
                )
            }
            cur.copy(
                allServerLibraries = cur.allServerLibraries + (server.id to nextEntry),
                libraryViews = if (cur.activeServer?.id == server.id && result is PersonalFetchResult.Success && cur.libraryViews.isEmpty()) {
                    result.data
                } else {
                    cur.libraryViews
                },
            )
        }
    }
}

/** 左侧抽屉单服媒体库重试。 */
internal suspend fun performRetryServerLibraries(
    serverId: String,
    repo: ServerRepository,
    read: () -> MainUiState,
    timeoutMs: Long = PERSONAL_REQUEST_TIMEOUT_MS,
    update: ((MainUiState) -> MainUiState) -> Unit,
) {
    val server = read().personalServers().firstOrNull { it.id == serverId } ?: return
    val scope = server.cacheScope()
    update { cur ->
        val prev = cur.allServerLibraries[serverId]?.takeIf { it.scope == scope }
        cur.copy(
            allServerLibraries = cur.allServerLibraries + (
                serverId to (prev ?: ServerLibrariesState(scope = scope)).copy(
                    loading = true,
                    error = null,
                    scope = scope,
                )
            ),
        )
    }
    val result = fetchWithPersonalTimeout(timeoutMs) {
        repo.userViews(server, forceRefresh = true)
    }
    update { cur ->
        val curSrv = cur.personalServers().firstOrNull { it.id == serverId }
        if (curSrv == null || curSrv.cacheScope() != scope) return@update cur
        val nextEntry = when (result) {
            is PersonalFetchResult.Success -> ServerLibrariesState(
                views = result.data,
                loading = false,
                error = null,
                scope = scope,
            )
            is PersonalFetchResult.Failure -> ServerLibrariesState(
                views = emptyList(),
                loading = false,
                error = result.message,
                scope = scope,
            )
        }
        cur.copy(
            allServerLibraries = cur.allServerLibraries + (serverId to nextEntry),
            libraryViews = if (cur.activeServer?.id == serverId && result is PersonalFetchResult.Success && cur.libraryViews.isEmpty()) {
                result.data
            } else {
                cur.libraryViews
            },
        )
    }
}
