package app.cineark.tv.feature.state

import androidx.compose.runtime.Immutable
import app.cineark.tv.core.auth.model.AccountLibraryIcon
import app.cineark.tv.core.data.home.HomeChartRow
import app.cineark.tv.feature.metadata.AggregatedMetadata
import app.cineark.tv.feature.metadata.providers.ExternalVideoProvider
import app.cineark.tv.feature.metadata.providers.TmdbProvider
import app.cineark.tv.feature.server.HomeLibrarySection
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.RouteProbeResult
import app.cineark.tv.feature.server.CrossServerSearchGroup
import app.cineark.tv.feature.server.CrossServerVersionCandidate

enum class PendingRouteConfirmationKind {
    ADD_ROUTE,
    UPDATE_ROUTE,
    UPDATE_BASE,
}

@Immutable
data class PendingRouteConfirmation(
    val serverId: String,
    val routeId: String? = null,
    val routeName: String = "",
    val routeUrl: String,
    val reason: String,
    val reachable: Boolean = false,
    val kind: PendingRouteConfirmationKind,
)

@Immutable
data class AccountUiState(
    val servers: List<MediaServer> = emptyList(),
    val serversLoaded: Boolean = false,
    val activeServer: MediaServer? = null,
    val loginLoading: Boolean = false,
    val loginError: String? = null,
    val routeError: String? = null,
    val pendingRouteConfirmation: PendingRouteConfirmation? = null,
    val routeTesting: Boolean = false,
    val routeProbeResults: Map<String, RouteProbeResult> = emptyMap(),
    val serverLastWatchedMs: Map<String, Long> = emptyMap(),
    val avatarCatalog: List<AccountLibraryIcon> = emptyList(),
    val avatarCatalogLoading: Boolean = false,
    val avatarCatalogError: String? = null,
    val isolatedAccountMode: Boolean = false,
)

@Immutable
data class HomeUiState(
    val items: List<LibraryItem> = emptyList(),
    val resumeItems: List<LibraryItem> = emptyList(),
    val nextUpItems: List<LibraryItem> = emptyList(),
    val heroItems: List<LibraryItem> = emptyList(),
    val heroMetadata: AggregatedMetadata? = null,
    val heroTrailerUrl: String? = null,
    val homeCharts: List<HomeChartRow> = emptyList(),
    val libraryViews: List<MediaLibraryView> = emptyList(),
    val librarySections: List<HomeLibrarySection> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
)

@Immutable
data class PersonalShelfUiState(
    val favorites: List<LibraryItem> = emptyList(),
    val personal: PersonalState = PersonalState(),
    val personalExpandedGrid: PersonalExpandedGridTarget? = null,
    val allServerLibraries: Map<String, ServerLibrariesState> = emptyMap(),
    val recentLibraryViewIds: Map<String, List<String>> = emptyMap(),
    val allLibrariesGridServer: MediaServer? = null,
)

@Immutable
data class DetailsUiState(
    val detailServer: MediaServer? = null,
    val currentItem: LibraryItem? = null,
    val currentItemFavoriteOverride: Boolean? = null,
    val itemFavoriteOverrides: Map<Pair<String, String>, Boolean> = emptyMap(),
    val metadata: AggregatedMetadata? = null,
    val seasons: List<LibraryItem> = emptyList(),
    val episodes: List<LibraryItem> = emptyList(),
    val selectedSeasonId: String? = null,
    val lastPlayedEpisodeId: String? = null,
    val detailsPreviewEpisode: LibraryItem? = null,
    val detailsNotice: Pair<Int, String>? = null,
    val externalVideos: List<ExternalVideoProvider.ExternalVideo> = emptyList(),
    val similarItems: List<LibraryItem> = emptyList(),
    val crossServerVersions: List<CrossServerVersionCandidate> = emptyList(),
    val crossServerSearching: Boolean = false,
    val crossServerServerCount: Int = 0,
    val failedVersionServers: List<String> = emptyList(),
    val personDetails: PersonDetailsState? = null,
    val loading: Boolean = false,
    val error: String? = null,
)

@Immutable
data class LibraryUiState(
    val libraryViewItems: List<LibraryItem>? = null,
    val libraryTotalCount: Int = 0,
    val libraryHasMore: Boolean = false,
    val libraryLoadingMore: Boolean = false,
    val activeContainerTitle: String? = null,
    val activeContainerIsPlaylist: Boolean = false,
    val activeContainerIsBoxSet: Boolean = false,
    val playlistLocalSortTruncated: Boolean = false,
    val canNavigateUpContainer: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
)

@Immutable
data class SearchUiState(
    val searchLoading: Boolean = false,
    val searchError: String? = null,
    val failedSearchServers: List<String> = emptyList(),
    val searchServerScopeId: String? = null,
    val lastSearchQuery: String = "",
    val searchHistory: List<String> = emptyList(),
    val searchResults: List<TmdbProvider.SearchHit> = emptyList(),
    val serverSearchResults: List<LibraryItem> = emptyList(),
    val crossServerSearchGroups: List<CrossServerSearchGroup> = emptyList(),
)

@Immutable
data class MaintenanceUiState(
    val updateStatus: String? = null,
    val availableUpdateTag: String? = null,
    val cacheStatus: String? = null,
    val tmdbTestStatus: String? = null,
    val backupStatus: String? = null,
)

internal fun MainUiState.toAccountState() = AccountUiState(
    servers = servers,
    serversLoaded = serversLoaded,
    activeServer = activeServer,
    loginLoading = loginLoading,
    loginError = loginError,
    routeError = routeError,
    pendingRouteConfirmation = pendingRouteConfirmation,
    routeTesting = routeTesting,
    routeProbeResults = routeProbeResults,
    serverLastWatchedMs = serverLastWatchedMs,
    avatarCatalog = avatarCatalog,
    avatarCatalogLoading = avatarCatalogLoading,
    avatarCatalogError = avatarCatalogError,
    isolatedAccountMode = isolatedAccountMode,
)

internal fun MainUiState.toHomeState() = HomeUiState(
    items = items,
    resumeItems = resumeItems,
    nextUpItems = nextUpItems,
    heroItems = heroItems,
    heroMetadata = heroMetadata,
    heroTrailerUrl = heroTrailerUrl,
    homeCharts = homeCharts,
    libraryViews = libraryViews,
    librarySections = librarySections,
    loading = loading,
    error = error,
)

internal fun MainUiState.toPersonalState() = PersonalShelfUiState(
    favorites = favorites,
    personal = personal,
    personalExpandedGrid = personalExpandedGrid,
    allServerLibraries = allServerLibraries,
    recentLibraryViewIds = recentLibraryViewIds,
    allLibrariesGridServer = allLibrariesGridServer,
)

internal fun MainUiState.toDetailsState() = DetailsUiState(
    detailServer = detailServer,
    currentItem = currentItem,
    currentItemFavoriteOverride = currentItemFavoriteOverride,
    itemFavoriteOverrides = itemFavoriteOverrides,
    metadata = metadata,
    seasons = seasons,
    episodes = episodes,
    selectedSeasonId = selectedSeasonId,
    lastPlayedEpisodeId = lastPlayedEpisodeId,
    detailsPreviewEpisode = detailsPreviewEpisode,
    detailsNotice = detailsNotice,
    externalVideos = externalVideos,
    similarItems = similarItems,
    crossServerVersions = crossServerVersions,
    crossServerSearching = crossServerSearching,
    crossServerServerCount = crossServerServerCount,
    failedVersionServers = failedVersionServers,
    personDetails = personDetails,
    loading = detailsLoading,
    error = detailsError,
)

internal fun MainUiState.toLibraryState() = LibraryUiState(
    libraryViewItems = libraryViewItems,
    libraryTotalCount = libraryTotalCount,
    libraryHasMore = libraryHasMore,
    libraryLoadingMore = libraryLoadingMore,
    activeContainerTitle = activeContainerTitle,
    activeContainerIsPlaylist = activeContainerIsPlaylist,
    activeContainerIsBoxSet = activeContainerIsBoxSet,
    playlistLocalSortTruncated = playlistLocalSortTruncated,
    canNavigateUpContainer = canNavigateUpContainer,
    loading = libraryLoading,
    error = libraryError,
)

internal fun MainUiState.toSearchState() = SearchUiState(
    searchLoading = searchLoading,
    searchError = searchError,
    failedSearchServers = failedSearchServers,
    searchServerScopeId = searchServerScopeId,
    lastSearchQuery = lastSearchQuery,
    searchHistory = searchHistory,
    searchResults = searchResults,
    serverSearchResults = serverSearchResults,
    crossServerSearchGroups = crossServerSearchGroups,
)

internal fun MainUiState.toMaintenanceState() = MaintenanceUiState(
    updateStatus = updateStatus,
    availableUpdateTag = availableUpdateTag,
    cacheStatus = cacheStatus,
    tmdbTestStatus = tmdbTestStatus,
    backupStatus = backupStatus,
)

internal fun MainUiState.withAccount(slice: AccountUiState) = copy(
    servers = slice.servers,
    serversLoaded = slice.serversLoaded,
    activeServer = slice.activeServer,
    loginLoading = slice.loginLoading,
    loginError = slice.loginError,
    routeError = slice.routeError,
    pendingRouteConfirmation = slice.pendingRouteConfirmation,
    routeTesting = slice.routeTesting,
    routeProbeResults = slice.routeProbeResults,
    serverLastWatchedMs = slice.serverLastWatchedMs,
    avatarCatalog = slice.avatarCatalog,
    avatarCatalogLoading = slice.avatarCatalogLoading,
    avatarCatalogError = slice.avatarCatalogError,
    isolatedAccountMode = slice.isolatedAccountMode,
)

internal fun MainUiState.withHome(slice: HomeUiState) = copy(
    items = slice.items,
    resumeItems = slice.resumeItems,
    nextUpItems = slice.nextUpItems,
    heroItems = slice.heroItems,
    heroMetadata = slice.heroMetadata,
    heroTrailerUrl = slice.heroTrailerUrl,
    homeCharts = slice.homeCharts,
    libraryViews = slice.libraryViews,
    librarySections = slice.librarySections,
    loading = slice.loading,
    error = slice.error,
)

internal fun MainUiState.withPersonal(slice: PersonalShelfUiState) = copy(
    favorites = slice.favorites,
    personal = slice.personal,
    personalExpandedGrid = slice.personalExpandedGrid,
    allServerLibraries = slice.allServerLibraries,
    recentLibraryViewIds = slice.recentLibraryViewIds,
    allLibrariesGridServer = slice.allLibrariesGridServer,
)

internal fun MainUiState.withDetails(slice: DetailsUiState) = copy(
    detailServer = slice.detailServer,
    currentItem = slice.currentItem,
    currentItemFavoriteOverride = slice.currentItemFavoriteOverride,
    itemFavoriteOverrides = slice.itemFavoriteOverrides,
    metadata = slice.metadata,
    seasons = slice.seasons,
    episodes = slice.episodes,
    selectedSeasonId = slice.selectedSeasonId,
    lastPlayedEpisodeId = slice.lastPlayedEpisodeId,
    detailsPreviewEpisode = slice.detailsPreviewEpisode,
    detailsNotice = slice.detailsNotice,
    externalVideos = slice.externalVideos,
    similarItems = slice.similarItems,
    crossServerVersions = slice.crossServerVersions,
    crossServerSearching = slice.crossServerSearching,
    crossServerServerCount = slice.crossServerServerCount,
    failedVersionServers = slice.failedVersionServers,
    personDetails = slice.personDetails,
    detailsLoading = slice.loading,
    detailsError = slice.error,
)

internal fun MainUiState.withLibrary(slice: LibraryUiState) = copy(
    libraryViewItems = slice.libraryViewItems,
    libraryTotalCount = slice.libraryTotalCount,
    libraryHasMore = slice.libraryHasMore,
    libraryLoadingMore = slice.libraryLoadingMore,
    activeContainerTitle = slice.activeContainerTitle,
    activeContainerIsPlaylist = slice.activeContainerIsPlaylist,
    activeContainerIsBoxSet = slice.activeContainerIsBoxSet,
    playlistLocalSortTruncated = slice.playlistLocalSortTruncated,
    canNavigateUpContainer = slice.canNavigateUpContainer,
    libraryLoading = slice.loading,
    libraryError = slice.error,
)

internal fun MainUiState.withSearch(slice: SearchUiState) = copy(
    searchLoading = slice.searchLoading,
    searchError = slice.searchError,
    failedSearchServers = slice.failedSearchServers,
    searchServerScopeId = slice.searchServerScopeId,
    lastSearchQuery = slice.lastSearchQuery,
    searchHistory = slice.searchHistory,
    searchResults = slice.searchResults,
    serverSearchResults = slice.serverSearchResults,
    crossServerSearchGroups = slice.crossServerSearchGroups,
)

internal fun MainUiState.withMaintenance(slice: MaintenanceUiState) = copy(
    updateStatus = slice.updateStatus,
    availableUpdateTag = slice.availableUpdateTag,
    cacheStatus = slice.cacheStatus,
    tmdbTestStatus = slice.tmdbTestStatus,
    backupStatus = slice.backupStatus,
)

/** 详情页与菜单共用同一判定（领域切片版）。首页收藏列表只属于当前账号。 */
fun DetailsUiState.isDetailFavorite(
    item: LibraryItem,
    activeServer: MediaServer?,
    favorites: List<LibraryItem>,
    serverId: String? = (detailServer ?: activeServer)?.id,
): Boolean {
    if (serverId != null) itemFavoriteOverrides[serverId to item.id]?.let { return it }
    if (serverId == (detailServer ?: activeServer)?.id && item.id == currentItem?.id) {
        currentItemFavoriteOverride?.let { return it }
    }
    return item.userDataFavorite || (serverId == activeServer?.id && favorites.any { it.id == item.id })
}

/** 格式化跨服搜索/找版本失败提示文案（领域切片版）。 */
fun formatSearchWarning(servers: List<MediaServer>, failedIds: List<String>): String? {
    if (failedIds.isEmpty()) return null
    val names = servers.filter { it.id in failedIds }.map { it.name }.filter { it.isNotBlank() }
    val failed = if (names.size == failedIds.size && names.size <= 2) names.joinToString("、")
        else "${failedIds.size} 个服务器"
    return "$failed 搜索失败，可重新搜索"
}
