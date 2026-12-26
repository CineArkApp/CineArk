package app.cineark.tv.feature.player

import androidx.compose.runtime.Immutable
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.ServerRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull

internal const val PERSONAL_REQUEST_TIMEOUT_MS = 8_000L
internal const val PERSONAL_REVISION_COALESCE_MS = 180L
internal const val PERSONAL_RESUME_LIMIT = 100
internal const val DRAWER_INLINE_LIBRARY_MAX = 6

internal val PERSONAL_FAVORITES_TYPE_ORDER = listOf(
    ItemType.MOVIE,
    ItemType.SERIES,
    ItemType.EPISODE,
    ItemType.SEASON,
    ItemType.MUSIC,
    ItemType.OTHER,
)

enum class PersonalFeed { RESUME, FAVORITES }

@Immutable
data class PersonalCard(
    val server: MediaServer,
    val item: LibraryItem,
) {
    val key: String get() = "${server.id}:${item.id}"
    val serverLabel: String get() = server.name.ifBlank { server.type.name }
    val menuTitle: String get() = listOfNotNull(
        item.cardTitleText().takeIf { it.isNotBlank() },
        serverLabel.takeIf { it.isNotBlank() },
    ).joinToString(" · ")
}

@Immutable
data class PersonalServerFeedState(
    val items: List<LibraryItem> = emptyList(),
    val loaded: Boolean = false,
    val loading: Boolean = false,
    val errorMessage: String? = null,
    val retrying: Boolean = false,
    val scope: String = "",
)

@Immutable
data class PersonalState(
    val historyByServer: Map<String, PersonalServerFeedState> = emptyMap(),
    val favoritesByServer: Map<String, PersonalServerFeedState> = emptyMap(),
)

/** 历史页按服务器分组段：仅包含未看完/续播条目；在线 0 条服务器自动隐藏，失败服务器保留错误与重试。 */
@Immutable
data class PersonalHistoryServerSection(
    val server: MediaServer,
    val cards: List<PersonalCard> = emptyList(),
    val errorMessage: String? = null,
    val retrying: Boolean = false,
) {
    val isError: Boolean get() = errorMessage != null && cards.isEmpty()
}

@Immutable
data class PersonalHistoryShelf(
    val servers: List<MediaServer>,
    val sections: List<PersonalHistoryServerSection>,
    val loading: Boolean,
    val isMultiServer: Boolean,
)

/** 收藏页单个服务器内的媒体类型行（如 电影 / 剧集；空行自动隐藏）。 */
@Immutable
data class PersonalFavoriteTypeRow(
    val type: ItemType,
    val title: String,
    val cards: List<PersonalCard>,
)

/** 收藏页按服务器分组段：在线 0 收藏服务器自动隐藏，失败服务器保留错误与重试。 */
@Immutable
data class PersonalFavoritesServerSection(
    val server: MediaServer,
    val rows: List<PersonalFavoriteTypeRow> = emptyList(),
    val errorMessage: String? = null,
    val retrying: Boolean = false,
) {
    val isError: Boolean get() = errorMessage != null && rows.isEmpty()
}

@Immutable
data class PersonalFavoritesShelf(
    val servers: List<MediaServer>,
    val sections: List<PersonalFavoritesServerSection>,
    val loading: Boolean,
    val isMultiServer: Boolean,
)

/** 行尾「全部」卡打开的全屏多列网格目标。 */
@Immutable
data class PersonalExpandedGridTarget(
    val server: MediaServer,
    val feed: PersonalFeed,
    val itemType: ItemType? = null,
    val title: String,
)

/** 左侧抽屉中单个服务器的媒体库加载与缓存状态。 */
@Immutable
data class ServerLibrariesState(
    val views: List<MediaLibraryView> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val scope: String = "",
)

@Immutable
data class DrawerLibraryPreview(
    val visibleViews: List<MediaLibraryView>,
    val overflowCount: Int,
)

internal sealed interface PersonalFetchResult<out T> {
    data class Success<T>(val data: T) : PersonalFetchResult<T>
    data class Failure(val message: String) : PersonalFetchResult<Nothing>
}

internal fun MediaServer.isPersonalAuthed(): Boolean =
    !accessToken.isNullOrBlank() && !userId.isNullOrBlank()

/** 返回全部已登录服务器（独立账户模式下仅返回当前激活账号），始终保证当前激活服务器排在首位。 */
internal fun MainUiState.personalServers(): List<MediaServer> {
    val active = activeServer
    if (isolatedAccountMode) {
        return listOfNotNull(active?.takeIf { it.isPersonalAuthed() })
    }
    return buildList {
        if (active != null && active.isPersonalAuthed()) add(active)
        servers.forEach { srv ->
            if (srv.isPersonalAuthed() && none { it.id == srv.id }) add(srv)
        }
    }
}

/** 历史页严格过滤：仅保留未播完的续播条目，彻底排除已播完（userDataPlayed == true 或进度 >= 100%）。 */
internal fun isUnfinishedResumeItem(item: LibraryItem): Boolean {
    if (item.id.isBlank()) return false
    if (item.userDataPlayed) return false
    val run = item.runTicks
    val pos = item.playbackPositionTicks
    if (run != null && run > 0L && pos != null && pos >= run) return false
    return true
}

/** 对单服续播列表执行未完成过滤、去重，并按最近播放时间降序排列。 */
internal fun filterAndSortResumeItems(items: List<LibraryItem>): List<LibraryItem> =
    items
        .asSequence()
        .filter(::isUnfinishedResumeItem)
        .distinctBy { it.id }
        .sortedByDescending { it.lastPlayedMs ?: Long.MIN_VALUE }
        .toList()

/** 单服收藏按媒体类型拆分为「电影」「剧集」等非空行，自动跳过空行。 */
internal fun buildFavoriteTypeRows(
    server: MediaServer,
    items: List<LibraryItem>,
): List<PersonalFavoriteTypeRow> {
    val clean = items.filter { it.id.isNotBlank() }.distinctBy { it.id }
    if (clean.isEmpty()) return emptyList()
    val groups = clean.groupBy { it.type }
    return orderFavoriteDashboardTypes(groups, PERSONAL_FAVORITES_TYPE_ORDER).mapNotNull { type ->
        val groupItems = groups[type].orEmpty()
        if (groupItems.isEmpty()) {
            null
        } else {
            PersonalFavoriteTypeRow(
                type = type,
                title = typeGroupLabel(type),
                cards = groupItems.map { PersonalCard(server, it) },
            )
        }
    }
}

/** 将最近打开的媒体库视图前置，其余保持服务器原始顺序。 */
internal fun orderLibraryViewsByRecency(
    views: List<MediaLibraryView>,
    recentIds: List<String>,
): List<MediaLibraryView> {
    if (views.size <= 1 || recentIds.isEmpty()) return views
    val byId = views.associateBy { it.id }
    val promoted = recentIds.asSequence().distinct().mapNotNull { byId[it] }.toList()
    if (promoted.isEmpty()) return views
    val promotedIds = promoted.mapTo(HashSet(promoted.size)) { it.id }
    return promoted + views.filterNot { it.id in promotedIds }
}

/** 左侧抽屉媒体库裁剪策略：<=6 个全部按原序展示；>6 个优先将最近打开置顶后展示前 5 个 + 第 6 格「其余 N 个 ›」。 */
internal fun selectDrawerLibraryViews(
    views: List<MediaLibraryView>,
    recentIds: List<String>,
    maxInline: Int = DRAWER_INLINE_LIBRARY_MAX,
): DrawerLibraryPreview {
    if (views.size <= maxInline) {
        return DrawerLibraryPreview(visibleViews = views, overflowCount = 0)
    }
    val ordered = orderLibraryViewsByRecency(views, recentIds)
    val visibleCount = (maxInline - 1).coerceAtLeast(1)
    return DrawerLibraryPreview(
        visibleViews = ordered.take(visibleCount),
        overflowCount = ordered.size - visibleCount,
    )
}

/** 记录最近打开的媒体库 ID（置顶、去重并限制历史上限）。 */
internal fun prependRecentLibraryViewId(
    existing: List<String>,
    viewId: String,
    maxCount: Int = 12,
): List<String> {
    if (viewId.isBlank()) return existing
    return (listOf(viewId) + existing.filterNot { it == viewId }).take(maxCount)
}

/** 投影历史页视图状态：当前服务器置顶，在线 0 条自动隐藏，失败服务器保留重试入口。 */
internal fun MainUiState.personalHistoryShelf(): PersonalHistoryShelf {
    val ordered = personalServers()
    val sections = ordered.mapNotNull { server ->
        val scope = server.cacheScope()
        val entry = personal.historyByServer[server.id]?.takeIf { it.scope.isEmpty() || it.scope == scope }
        when {
            entry != null && entry.errorMessage != null -> PersonalHistoryServerSection(
                server = server,
                cards = emptyList(),
                errorMessage = entry.errorMessage,
                retrying = entry.retrying,
            )
            entry != null && entry.loaded -> {
                val items = filterAndSortResumeItems(entry.items)
                if (items.isEmpty()) null
                else PersonalHistoryServerSection(
                    server = server,
                    cards = items.map { PersonalCard(server, it) },
                )
            }
            server.id == activeServer?.id && resumeItems.isNotEmpty() -> {
                val warm = filterAndSortResumeItems(resumeItems)
                if (warm.isEmpty()) null
                else PersonalHistoryServerSection(
                    server = server,
                    cards = warm.map { PersonalCard(server, it) },
                )
            }
            else -> null
        }
    }
    val loading = ordered.any { server ->
        val scope = server.cacheScope()
        val entry = personal.historyByServer[server.id]
        entry != null && (entry.scope.isEmpty() || entry.scope == scope) && (entry.loading || entry.retrying)
    }
    return PersonalHistoryShelf(
        servers = ordered,
        sections = sections,
        loading = loading,
        isMultiServer = ordered.size > 1,
    )
}

/** 投影收藏页视图状态：当前服务器置顶，单服内拆「电影」「剧集」，空行与在线 0 收藏服自动隐藏，失败服保留重试入口。 */
internal fun MainUiState.personalFavoritesShelf(): PersonalFavoritesShelf {
    val ordered = personalServers()
    val sections = ordered.mapNotNull { server ->
        val scope = server.cacheScope()
        val entry = personal.favoritesByServer[server.id]?.takeIf { it.scope.isEmpty() || it.scope == scope }
        when {
            entry != null && entry.errorMessage != null -> PersonalFavoritesServerSection(
                server = server,
                rows = emptyList(),
                errorMessage = entry.errorMessage,
                retrying = entry.retrying,
            )
            entry != null && entry.loaded -> {
                val rows = buildFavoriteTypeRows(server, entry.items)
                if (rows.isEmpty()) null
                else PersonalFavoritesServerSection(server = server, rows = rows)
            }
            server.id == activeServer?.id && favorites.isNotEmpty() -> {
                val rows = buildFavoriteTypeRows(server, favorites)
                if (rows.isEmpty()) null
                else PersonalFavoritesServerSection(server = server, rows = rows)
            }
            else -> null
        }
    }
    val loading = ordered.any { server ->
        val scope = server.cacheScope()
        val entry = personal.favoritesByServer[server.id]
        entry != null && (entry.scope.isEmpty() || entry.scope == scope) && (entry.loading || entry.retrying)
    }
    return PersonalFavoritesShelf(
        servers = ordered,
        sections = sections,
        loading = loading,
        isMultiServer = ordered.size > 1,
    )
}

/** 实时解析「全部」全屏多列网格对应的卡片列表（删除续播或取消收藏后自动同步更新）。 */
internal fun MainUiState.personalExpandedGridCards(target: PersonalExpandedGridTarget): List<PersonalCard> =
    when (target.feed) {
        PersonalFeed.RESUME -> personalHistoryShelf()
            .sections
            .firstOrNull { it.server.id == target.server.id }
            ?.cards
            .orEmpty()
        PersonalFeed.FAVORITES -> {
            val section = personalFavoritesShelf()
                .sections
                .firstOrNull { it.server.id == target.server.id }
                ?: return emptyList()
            if (target.itemType != null) {
                section.rows.firstOrNull { it.type == target.itemType }?.cards.orEmpty()
            } else {
                section.rows.flatMap { it.cards }
            }
        }
    }

/** 获取指定服务器的原始媒体库列表状态（当前服未入缓存时回退复用 libraryViews）。 */
internal fun MainUiState.rawServerLibraries(serverId: String): ServerLibrariesState {
    val server = servers.firstOrNull { it.id == serverId } ?: activeServer?.takeIf { it.id == serverId }
    val cached = allServerLibraries[serverId]?.takeIf {
        server == null || it.scope.isEmpty() || it.scope == server.cacheScope()
    }
    if (cached != null && (cached.views.isNotEmpty() || cached.loading || cached.error != null)) {
        return cached
    }
    if (serverId == activeServer?.id && libraryViews.isNotEmpty()) {
        return ServerLibrariesState(
            views = libraryViews,
            loading = false,
            error = null,
            scope = activeServer.cacheScope(),
        )
    }
    return cached ?: ServerLibrariesState()
}

/** 获取左侧抽屉展示用的服务器媒体库状态：超过 6 个库时按最近打开顺序将高频库置顶至前 5。 */
internal fun MainUiState.orderedServerLibraries(
    serverId: String,
    promoteThreshold: Int = DRAWER_INLINE_LIBRARY_MAX,
): ServerLibrariesState {
    val raw = rawServerLibraries(serverId)
    val views = if (raw.views.size > promoteThreshold) {
        orderLibraryViewsByRecency(raw.views, recentLibraryViewIds[serverId].orEmpty())
    } else {
        raw.views
    }
    return raw.copy(views = views)
}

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
