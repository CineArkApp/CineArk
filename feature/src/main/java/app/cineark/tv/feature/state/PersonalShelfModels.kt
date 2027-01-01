package app.cineark.tv.feature.state

import androidx.compose.runtime.Immutable
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.cacheScope
import app.cineark.tv.feature.server.filterAndSortResumeItems
import app.cineark.tv.feature.server.filterNextUpItems

internal const val PERSONAL_REQUEST_TIMEOUT_MS = 8_000L
internal const val PERSONAL_REVISION_COALESCE_MS = 180L
internal const val PERSONAL_RESUME_LIMIT = 100
internal const val DRAWER_INLINE_LIBRARY_MAX = 6

val PERSONAL_FAVORITES_TYPE_ORDER = listOf(
    ItemType.MOVIE,
    ItemType.SERIES,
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
    val nextUpItems: List<LibraryItem> = emptyList(),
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

private fun computePersonalServers(
    servers: List<MediaServer>,
    activeServer: MediaServer?,
    isolatedAccountMode: Boolean,
): List<MediaServer> {
    if (isolatedAccountMode) {
        return listOfNotNull(activeServer?.takeIf { it.isPersonalAuthed() })
    }
    return buildList {
        if (activeServer != null && activeServer.isPersonalAuthed()) add(activeServer)
        servers.forEach { srv ->
            if (srv.isPersonalAuthed() && none { it.id == srv.id }) add(srv)
        }
    }
}

private fun computePersonalHistoryShelf(
    orderedServers: List<MediaServer>,
    activeServerId: String?,
    historyByServer: Map<String, PersonalServerFeedState>,
    resumeItems: List<LibraryItem>,
    nextUpItems: List<LibraryItem> = emptyList(),
): PersonalHistoryShelf {
    val sections = orderedServers.mapNotNull { server ->
        val scope = server.cacheScope()
        val entry = historyByServer[server.id]?.takeIf { it.scope.isEmpty() || it.scope == scope }
        when {
            entry != null && entry.errorMessage != null -> PersonalHistoryServerSection(
                server = server,
                cards = emptyList(),
                errorMessage = entry.errorMessage,
                retrying = entry.retrying,
            )
            entry != null && entry.loaded -> {
                val resume = filterAndSortResumeItems(entry.items)
                val nextUp = filterNextUpItems(entry.nextUpItems, resume)
                val items = resume + nextUp
                if (items.isEmpty()) null
                else PersonalHistoryServerSection(
                    server = server,
                    cards = items.map { PersonalCard(server, it) },
                )
            }
            server.id == activeServerId && (resumeItems.isNotEmpty() || nextUpItems.isNotEmpty()) -> {
                val warmResume = filterAndSortResumeItems(resumeItems)
                val warmNextUp = filterNextUpItems(nextUpItems, warmResume)
                val warm = warmResume + warmNextUp
                if (warm.isEmpty()) null
                else PersonalHistoryServerSection(
                    server = server,
                    cards = warm.map { PersonalCard(server, it) },
                )
            }
            else -> null
        }
    }
    val loading = orderedServers.any { server ->
        val scope = server.cacheScope()
        val entry = historyByServer[server.id]
        val scopeMatches = entry != null && (entry.scope.isEmpty() || entry.scope == scope)
        !scopeMatches || entry.loading || entry.retrying || (!entry.loaded && entry.errorMessage == null)
    }
    return PersonalHistoryShelf(
        servers = orderedServers,
        sections = sections,
        loading = loading,
        isMultiServer = orderedServers.size > 1,
    )
}

private fun computePersonalFavoritesShelf(
    orderedServers: List<MediaServer>,
    activeServerId: String?,
    favoritesByServer: Map<String, PersonalServerFeedState>,
    fallbackFavorites: List<LibraryItem>,
): PersonalFavoritesShelf {
    val sections = orderedServers.mapNotNull { server ->
        val scope = server.cacheScope()
        val entry = favoritesByServer[server.id]?.takeIf { it.scope.isEmpty() || it.scope == scope }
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
            server.id == activeServerId && fallbackFavorites.isNotEmpty() -> {
                val rows = buildFavoriteTypeRows(server, fallbackFavorites)
                if (rows.isEmpty()) null
                else PersonalFavoritesServerSection(server = server, rows = rows)
            }
            else -> null
        }
    }
    val loading = orderedServers.any { server ->
        val scope = server.cacheScope()
        val entry = favoritesByServer[server.id]
        val scopeMatches = entry != null && (entry.scope.isEmpty() || entry.scope == scope)
        !scopeMatches || entry.loading || entry.retrying || (!entry.loaded && entry.errorMessage == null)
    }
    return PersonalFavoritesShelf(
        servers = orderedServers,
        sections = sections,
        loading = loading,
        isMultiServer = orderedServers.size > 1,
    )
}

private fun computePersonalExpandedGridCards(
    target: PersonalExpandedGridTarget,
    historyShelf: () -> PersonalHistoryShelf,
    favoritesShelf: () -> PersonalFavoritesShelf,
): List<PersonalCard> = when (target.feed) {
    PersonalFeed.RESUME -> historyShelf()
        .sections
        .firstOrNull { it.server.id == target.server.id }
        ?.cards
        .orEmpty()
    PersonalFeed.FAVORITES -> {
        val section = favoritesShelf()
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

private fun computeRawServerLibraries(
    serverId: String,
    servers: List<MediaServer>,
    activeServer: MediaServer?,
    allServerLibraries: Map<String, ServerLibrariesState>,
    fallbackLibraryViews: List<MediaLibraryView>,
): ServerLibrariesState {
    val server = servers.firstOrNull { it.id == serverId } ?: activeServer?.takeIf { it.id == serverId }
    val cached = allServerLibraries[serverId]?.takeIf {
        server == null || it.scope.isEmpty() || it.scope == server.cacheScope()
    }
    if (cached != null && (cached.views.isNotEmpty() || cached.loading || cached.error != null)) {
        return cached
    }
    if (serverId == activeServer?.id && fallbackLibraryViews.isNotEmpty()) {
        return ServerLibrariesState(
            views = fallbackLibraryViews,
            loading = false,
            error = null,
            scope = activeServer.cacheScope(),
        )
    }
    return cached ?: ServerLibrariesState()
}

private fun computeOrderedServerLibraries(
    raw: ServerLibrariesState,
    recentIds: List<String>,
    promoteThreshold: Int,
): ServerLibrariesState {
    val views = if (raw.views.size > promoteThreshold) {
        orderLibraryViewsByRecency(raw.views, recentIds)
    } else {
        raw.views
    }
    return raw.copy(views = views)
}

/** 返回全部已登录服务器（独立账户模式下仅返回当前激活账号），始终保证当前激活服务器排在首位。 */
fun MainUiState.personalServers(): List<MediaServer> =
    computePersonalServers(servers, activeServer, isolatedAccountMode)



/**
 * 解析收藏操作目标条目：对单集（EPISODE）默认提升为所属整部剧集（SERIES），
 * 与「收藏页不展示分集」完全闭环，避免产生收藏页看不见的孤立单集收藏。
 */
fun resolveFavoriteTargetItem(item: LibraryItem): LibraryItem {
    val parentSeriesId = item.seriesId?.takeIf { it.isNotBlank() }
    if (item.type == ItemType.EPISODE && parentSeriesId != null) {
        return item.copy(
            id = parentSeriesId,
            name = item.seriesName?.takeIf { it.isNotBlank() } ?: item.name,
            type = ItemType.SERIES,
            indexNumber = null,
            parentIndexNumber = null,
            seriesId = null,
            seriesName = null,
            playbackPositionTicks = null,
            runTicks = null,
        )
    }
    return item
}

/** 单服收藏按媒体类型拆分为「电影」「剧集」等非空行，自动过滤分集收藏并跳过空行。 */
internal fun buildFavoriteTypeRows(
    server: MediaServer,
    items: List<LibraryItem>,
): List<PersonalFavoriteTypeRow> {
    val clean = items
        .filter { it.id.isNotBlank() && it.type != ItemType.EPISODE }
        .distinctBy { it.id }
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
fun MainUiState.personalHistoryShelf(): PersonalHistoryShelf =
    computePersonalHistoryShelf(personalServers(), activeServer?.id, personal.historyByServer, resumeItems, nextUpItems)

/** 投影收藏页视图状态：当前服务器置顶，单服内拆「电影」「剧集」，空行与在线 0 收藏服自动隐藏，失败服保留重试入口。 */
fun MainUiState.personalFavoritesShelf(): PersonalFavoritesShelf =
    computePersonalFavoritesShelf(personalServers(), activeServer?.id, personal.favoritesByServer, favorites)

/** 实时解析「全部」全屏多列网格对应的卡片列表（删除续播或取消收藏后自动同步更新）。 */
fun MainUiState.personalExpandedGridCards(target: PersonalExpandedGridTarget): List<PersonalCard> =
    computePersonalExpandedGridCards(target, ::personalHistoryShelf, ::personalFavoritesShelf)

/** 获取指定服务器的原始媒体库列表状态（当前服未入缓存时回退复用 libraryViews）。 */
fun MainUiState.rawServerLibraries(serverId: String): ServerLibrariesState =
    computeRawServerLibraries(serverId, servers, activeServer, allServerLibraries, libraryViews)

/** 获取左侧抽屉展示用的服务器媒体库状态：超过 6 个库时按最近打开顺序将高频库置顶至前 5。 */
fun MainUiState.orderedServerLibraries(
    serverId: String,
    promoteThreshold: Int = DRAWER_INLINE_LIBRARY_MAX,
): ServerLibrariesState = computeOrderedServerLibraries(
    raw = rawServerLibraries(serverId),
    recentIds = recentLibraryViewIds[serverId].orEmpty(),
    promoteThreshold = promoteThreshold,
)

// —— 领域切片版投影（供 UI 页面/宿主脱离全量 MainUiState 使用，避免跨领域无关重组） ——

fun AccountUiState.personalServers(): List<MediaServer> =
    computePersonalServers(servers, activeServer, isolatedAccountMode)

fun personalHistoryShelf(
    accountState: AccountUiState,
    personalState: PersonalShelfUiState,
    resumeItems: List<LibraryItem>,
    nextUpItems: List<LibraryItem> = emptyList(),
): PersonalHistoryShelf = computePersonalHistoryShelf(
    orderedServers = accountState.personalServers(),
    activeServerId = accountState.activeServer?.id,
    historyByServer = personalState.personal.historyByServer,
    resumeItems = resumeItems,
    nextUpItems = nextUpItems,
)

fun personalFavoritesShelf(
    accountState: AccountUiState,
    personalState: PersonalShelfUiState,
): PersonalFavoritesShelf = computePersonalFavoritesShelf(
    orderedServers = accountState.personalServers(),
    activeServerId = accountState.activeServer?.id,
    favoritesByServer = personalState.personal.favoritesByServer,
    fallbackFavorites = personalState.favorites,
)

fun personalExpandedGridCards(
    target: PersonalExpandedGridTarget,
    accountState: AccountUiState,
    personalState: PersonalShelfUiState,
    resumeItems: List<LibraryItem>,
    nextUpItems: List<LibraryItem> = emptyList(),
): List<PersonalCard> = computePersonalExpandedGridCards(
    target = target,
    historyShelf = { personalHistoryShelf(accountState, personalState, resumeItems, nextUpItems) },
    favoritesShelf = { personalFavoritesShelf(accountState, personalState) },
)

fun rawServerLibraries(
    serverId: String,
    accountState: AccountUiState,
    personalState: PersonalShelfUiState,
    fallbackLibraryViews: List<MediaLibraryView>,
): ServerLibrariesState = computeRawServerLibraries(
    serverId = serverId,
    servers = accountState.servers,
    activeServer = accountState.activeServer,
    allServerLibraries = personalState.allServerLibraries,
    fallbackLibraryViews = fallbackLibraryViews,
)

fun orderedServerLibraries(
    serverId: String,
    accountState: AccountUiState,
    personalState: PersonalShelfUiState,
    fallbackLibraryViews: List<MediaLibraryView>,
    promoteThreshold: Int = DRAWER_INLINE_LIBRARY_MAX,
): ServerLibrariesState = computeOrderedServerLibraries(
    raw = rawServerLibraries(serverId, accountState, personalState, fallbackLibraryViews),
    recentIds = personalState.recentLibraryViewIds[serverId].orEmpty(),
    promoteThreshold = promoteThreshold,
)

