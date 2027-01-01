package app.cineark.tv.feature.state

import androidx.compose.runtime.Immutable
import app.cineark.tv.core.data.home.ChartWork
import app.cineark.tv.core.data.home.HomeChartRow
import app.cineark.tv.feature.metadata.AggregatedMetadata
import app.cineark.tv.feature.metadata.CastMember
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.MediaVersion
import app.cineark.tv.feature.server.PlaySource
import app.cineark.tv.feature.server.CrossServerSearchGroup
import app.cineark.tv.feature.server.CrossServerVersionCandidate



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
    val detailServer: MediaServer? = null,
    val items: List<LibraryItem> = emptyList(),
    val currentItem: LibraryItem? = null,
    val currentItemFavoriteOverride: Boolean? = null,
    val itemFavoriteOverrides: Map<Pair<String, String>, Boolean> = emptyMap(),
    val metadata: AggregatedMetadata? = null,
    val loading: Boolean = false,
    val detailsLoading: Boolean = false,
    val detailsError: String? = null,
    val libraryLoading: Boolean = false,
    val libraryError: String? = null,
    val loginLoading: Boolean = false,
    val loginError: String? = null,
    val routeError: String? = null,
    val pendingRouteConfirmation: PendingRouteConfirmation? = null,
    val routeTesting: Boolean = false,
    val routeProbeResults: Map<String, app.cineark.tv.feature.server.RouteProbeResult> = emptyMap(),
    val serverLastWatchedMs: Map<String, Long> = emptyMap(),
    val searchLoading: Boolean = false,
    val searchError: String? = null,
    val failedSearchServers: List<String> = emptyList(),
    val searchServerScopeId: String? = null,
    val lastSearchQuery: String = "",
    val searchHistory: List<String> = emptyList(),
    val error: String? = null,
    val searchResults: List<app.cineark.tv.feature.metadata.providers.TmdbProvider.SearchHit> = emptyList(),
    val serverSearchResults: List<LibraryItem> = emptyList(),
    val crossServerSearchGroups: List<CrossServerSearchGroup> = emptyList(),
    val favorites: List<LibraryItem> = emptyList(),
    val personal: PersonalState = PersonalState(),
    val personalExpandedGrid: PersonalExpandedGridTarget? = null,
    val allServerLibraries: Map<String, ServerLibrariesState> = emptyMap(),
    val recentLibraryViewIds: Map<String, List<String>> = emptyMap(),
    val allLibrariesGridServer: MediaServer? = null,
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
    val nextUpItems: List<LibraryItem> = emptyList(),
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
    val activeContainerTitle: String? = null,
    val activeContainerIsPlaylist: Boolean = false,
    val activeContainerIsBoxSet: Boolean = false,
    val playlistLocalSortTruncated: Boolean = false,
    val canNavigateUpContainer: Boolean = false,
    val similarItems: List<LibraryItem> = emptyList(),
    val crossServerVersions: List<CrossServerVersionCandidate> = emptyList(),
    val crossServerSearching: Boolean = false,
    val crossServerServerCount: Int = 0,
    val failedVersionServers: List<String> = emptyList(),
    val personDetails: PersonDetailsState? = null,
    val avatarCatalog: List<app.cineark.tv.core.auth.model.AccountLibraryIcon> = emptyList(),
    val avatarCatalogLoading: Boolean = false,
    val avatarCatalogError: String? = null,
    val isolatedAccountMode: Boolean = false,
)

/** 详情页与菜单共用同一判定。首页收藏列表只属于当前账号。 */
fun MainUiState.isDetailFavorite(
    item: LibraryItem,
    serverId: String? = (detailServer ?: activeServer)?.id,
): Boolean {
    if (serverId != null) itemFavoriteOverrides[serverId to item.id]?.let { return it }
    if (serverId == (detailServer ?: activeServer)?.id && item.id == currentItem?.id) {
        currentItemFavoriteOverride?.let { return it }
    }
    return item.userDataFavorite || (serverId == activeServer?.id && favorites.any { it.id == item.id })
}

internal fun MainUiState.searchWarning(failedIds: List<String>): String? {
    if (failedIds.isEmpty()) return null
    val names = servers.filter { it.id in failedIds }.map { it.name }.filter { it.isNotBlank() }
    val failed = if (names.size == failedIds.size && names.size <= 2) names.joinToString("、")
        else "${failedIds.size} 个服务器"
    return "$failed 搜索失败，可重新搜索"
}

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
    serverLastWatchedMs = serverLastWatchedMs,
    allServerLibraries = if (server == null) {
        emptyMap()
    } else {
        val validIds = servers.mapTo(HashSet(servers.size)) { it.id }
        allServerLibraries.filterKeys { it in validIds }
    },
    recentLibraryViewIds = if (server == null) emptyMap() else recentLibraryViewIds,
    isolatedAccountMode = isolatedAccountMode,
    searchHistory = if (isolatedAccountMode) emptyList() else searchHistory,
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
    val danmakuOriginalTitle: String? = null,
    val danmakuSeasonName: String? = null,
)
