package app.cineark.tv.app

import android.os.SystemClock
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.cineark.tv.feature.metadata.CastMember
import app.cineark.tv.feature.home.DASHBOARD_RETURN_TOPBAR_SECTION
import app.cineark.tv.feature.home.DashboardReturnFocus
import app.cineark.tv.feature.state.DashboardTab
import app.cineark.tv.feature.library.LibrarySortBy
import app.cineark.tv.feature.library.LibraryStatusFilter
import app.cineark.tv.feature.main.MainViewModel
import app.cineark.tv.feature.home.TOPBAR_IDX_ACCOUNT
import app.cineark.tv.feature.account.WatchAccount
import app.cineark.tv.feature.details.DetailsReturnFocus
import app.cineark.tv.feature.details.PersonReturnFocus
import app.cineark.tv.feature.search.SearchReturnFocus
import app.cineark.tv.feature.server.cacheScope
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.feature.server.MediaServer

internal const val POST_PLAYER_EXIT_BACK_COOLDOWN_MS = 500L

/**
 * 退出播放页后短暂吞掉积压/连按的返回键，防止在释放解码器与 HDMI 刷新率切回瞬间
 * 把详情页一并连弹回首页触发双重页面重组与 ANR。
 */
internal fun shouldSwallowPostPlayerExitBack(
    lastPlayerExitElapsedMs: Long,
    nowElapsedMs: Long,
    cooldownMs: Long = POST_PLAYER_EXIT_BACK_COOLDOWN_MS,
): Boolean {
    if (lastPlayerExitElapsedMs == Long.MIN_VALUE || cooldownMs <= 0L) return false
    val elapsed = nowElapsedMs - lastPlayerExitElapsedMs
    return elapsed in 0L until cooldownMs
}

/**
 * 导航与浏览滚动状态控制器：集中管理路由栈、抽屉/浮层开关及各列表页返回焦点与滚动状态。
 */
internal class AppNavigationController(
    private val vm: MainViewModel,
) {
    private var lastPlayerExitElapsedMs: Long = Long.MIN_VALUE
    var navState by mutableStateOf(NavState())
    var pendingLogin by mutableStateOf<MediaServer?>(null)
    var dashboardTab by mutableStateOf(DashboardTab.HOME)
    var lastHubTab by mutableStateOf(DashboardTab.HISTORY)
    var hubServerFilterId by mutableStateOf<String?>(null)
    var menuAccount by mutableStateOf<WatchAccount?>(null)
    var editingProfileAccount by mutableStateOf<WatchAccount?>(null)
    var editingRouteAccount by mutableStateOf<WatchAccount?>(null)

    var activeLibraryView by mutableStateOf<MediaLibraryView?>(null)
    var libraryFilterType by mutableStateOf<ItemType?>(null)
    var libraryTitle by mutableStateOf<String?>(null)

    var dashboardListState = LazyListState()
    var historyListState = LazyListState()
    var historyGridState = LazyGridState()
    var hubLibraryGridState = LazyGridState()
    var hubFavoritesGridState = LazyGridState()
    var favoritesListState = LazyListState()
    var personalExpandedGridState = LazyGridState()
    var personalExpandedReturnCardKey by mutableStateOf<String?>(null)
    var dashboardRowListStates = mutableMapOf<String, LazyListState>()
    var dashboardHeroIndex by mutableIntStateOf(0)
    var dashboardInitialHeroLanded by mutableStateOf(false)
    var dashboardReturnFocus by mutableStateOf<DashboardReturnFocus?>(null)

    private data class LibraryContainerBackSnapshot(
        val gridState: LazyGridState,
        val returnFocusItemId: String?,
        val activeView: MediaLibraryView?,
        val title: String?,
        val sortBy: LibrarySortBy?,
        val descending: Boolean?,
        val statusFilter: LibraryStatusFilter?,
        val filterType: ItemType?,
        val collapseCollections: Boolean?,
    )

    var libraryGridState = LazyGridState()
    var librarySortBy by mutableStateOf<LibrarySortBy?>(null)
    var libraryDescending by mutableStateOf<Boolean?>(null)
    var libraryStatusFilter by mutableStateOf<LibraryStatusFilter?>(null)
    var libraryCollapseCollections by mutableStateOf<Boolean?>(null)
    var libraryReturnFocusItemId by mutableStateOf<String?>(null)
    private val libraryContainerScrollStack = ArrayDeque<LibraryContainerBackSnapshot>()
    var searchQuery by mutableStateOf("")
    var searchResultsListState = LazyListState()
    var searchRowListStates = mutableMapOf<String, LazyListState>()
    var searchReturnFocus by mutableStateOf<SearchReturnFocus?>(null)

    private val detailsReturnStack = ArrayDeque<DetailsReturnFocus?>()
    var detailsReturnFocus by mutableStateOf<DetailsReturnFocus?>(null)
    private val personReturnStack = ArrayDeque<PersonReturnFocus?>()
    var personReturnFocus by mutableStateOf<PersonReturnFocus?>(null)
    var whoIsWatchingReturnKey by mutableStateOf<String?>(null)
    var serverPickerReturnKey by mutableStateOf<String?>(null)

    fun isCurrentlyOnPlayerRoute(): Boolean =
        navState.active(vm.accountState.value.servers.isNotEmpty()) == Route.Player

    fun resetBrowseScrollStates() {
        dashboardListState = LazyListState()
        historyListState = LazyListState()
        historyGridState = LazyGridState()
        hubLibraryGridState = LazyGridState()
        hubFavoritesGridState = LazyGridState()
        favoritesListState = LazyListState()
        personalExpandedGridState = LazyGridState()
        personalExpandedReturnCardKey = null
        dashboardRowListStates = mutableMapOf()
        dashboardHeroIndex = 0
        dashboardInitialHeroLanded = false
        dashboardReturnFocus = null
        whoIsWatchingReturnKey = null
        serverPickerReturnKey = null
        vm.closePersonalExpandedGrid()
        vm.closeAllLibrariesGrid()
        resetLibraryBrowseState()
        resetSearchBrowseState()
    }

    fun resetSearchBrowseState() {
        searchQuery = ""
        searchResultsListState = LazyListState()
        searchRowListStates = mutableMapOf()
        searchReturnFocus = null
    }

    fun resetLibraryBrowseState() {
        libraryContainerScrollStack.clear()
        libraryGridState = LazyGridState()
        librarySortBy = null
        libraryDescending = null
        libraryStatusFilter = null
        libraryCollapseCollections = null
        libraryReturnFocusItemId = null
    }

    /** 统一处理条目点击：合集/播放列表/文件夹下钻进入目录页，常规影视条目进入详情页。 */
    fun openItemOrContainer(
        item: LibraryItem,
        hasServers: Boolean,
        targetServer: MediaServer? = null,
        fromCrossServer: Boolean = false,
    ) {
        if (item.isBrowsableContainer()) {
            val activeRoute = navState.active(hasServers)
            val activeSrv = vm.accountState.value.activeServer
            val switchingServer = targetServer != null &&
                (activeSrv == null || targetServer.id != activeSrv.id || targetServer.cacheScope() != activeSrv.cacheScope())
            val isPlaylist = item.serverItemType.equals("Playlist", ignoreCase = true)
            val isBoxSet = item.serverItemType.equals("BoxSet", ignoreCase = true)
            val containerDefaultSort = when {
                isPlaylist -> LibrarySortBy.PLAYLIST_ORDER
                isBoxSet -> LibrarySortBy.PREMIERE
                else -> LibrarySortBy.NAME
            }
            if (activeRoute == Route.Library && !switchingServer) {
                libraryContainerScrollStack.addLast(
                    LibraryContainerBackSnapshot(
                        gridState = libraryGridState,
                        returnFocusItemId = item.id,
                        activeView = activeLibraryView,
                        title = libraryTitle,
                        sortBy = librarySortBy,
                        descending = libraryDescending,
                        statusFilter = libraryStatusFilter,
                        filterType = libraryFilterType,
                        collapseCollections = libraryCollapseCollections,
                    ),
                )
                libraryGridState = LazyGridState()
                libraryReturnFocusItemId = null
                activeLibraryView = null
                libraryTitle = item.name
                librarySortBy = containerDefaultSort
                libraryDescending = false
                libraryStatusFilter = null
                libraryFilterType = null
                libraryCollapseCollections = false
                vm.openContainerItem(item, pushCurrentIfInLibrary = true)
            } else {
                if (switchingServer) {
                    dashboardListState = LazyListState()
                    historyListState = LazyListState()
                    historyGridState = LazyGridState()
                    hubLibraryGridState = LazyGridState()
                    hubFavoritesGridState = LazyGridState()
                    favoritesListState = LazyListState()
                    personalExpandedGridState = LazyGridState()
                    personalExpandedReturnCardKey = null
                    dashboardRowListStates = mutableMapOf()
                    dashboardHeroIndex = 0
                    dashboardInitialHeroLanded = false
                    dashboardReturnFocus = if (dashboardTab != DashboardTab.HOME || vm.settingsStore.state.value.hideHomeRecommendations) {
                        DashboardReturnFocus(DASHBOARD_RETURN_TOPBAR_SECTION, TOPBAR_IDX_ACCOUNT.toString(), TOPBAR_IDX_ACCOUNT)
                    } else null
                    vm.closePersonalExpandedGrid()
                    resetSearchBrowseState()
                }
                resetLibraryBrowseState()
                activeLibraryView = null
                libraryFilterType = null
                libraryTitle = item.name
                librarySortBy = containerDefaultSort
                libraryDescending = false
                vm.openContainerOnServer(targetServer, item, pushCurrentIfInLibrary = false)
                if (switchingServer || (activeRoute == Route.Search && Route.Library in navState.backStack)) {
                    navState = NavState(current = Route.Library, backStack = listOf(Route.Dashboard))
                } else {
                    navigateTo(Route.Library, hasServers)
                }
            }
            return
        }
        if (navState.active(hasServers) == Route.Library) {
            libraryReturnFocusItemId = item.id
        }
        openDetails(hasServers) {
            if (targetServer != null) {
                vm.openItemOnServer(targetServer, item, fromCrossServer = fromCrossServer)
            } else {
                vm.openItem(item)
            }
        }
    }

    fun openLibraryFromDrawerOrGrid(
        srv: MediaServer,
        view: MediaLibraryView,
        hasServers: Boolean,
        activeServer: MediaServer?,
        activeRoute: Route,
        preserveReturnFocus: Boolean = false,
    ) {
        val switchingServer = activeServer == null ||
            srv.id != activeServer.id ||
            srv.cacheScope() != activeServer.cacheScope()
        if (switchingServer) {
            dashboardListState = LazyListState()
            historyListState = LazyListState()
            historyGridState = LazyGridState()
            hubLibraryGridState = LazyGridState()
            hubFavoritesGridState = LazyGridState()
            favoritesListState = LazyListState()
            personalExpandedGridState = LazyGridState()
            personalExpandedReturnCardKey = null
            dashboardRowListStates = mutableMapOf()
            dashboardHeroIndex = 0
            dashboardInitialHeroLanded = false
            if (!preserveReturnFocus) {
                dashboardReturnFocus = if (dashboardTab != DashboardTab.HOME || vm.settingsStore.state.value.hideHomeRecommendations) {
                    DashboardReturnFocus(DASHBOARD_RETURN_TOPBAR_SECTION, TOPBAR_IDX_ACCOUNT.toString(), TOPBAR_IDX_ACCOUNT)
                } else {
                    null
                }
            }
            vm.closePersonalExpandedGrid()
            searchQuery = ""
        }
        resetLibraryBrowseState()
        activeLibraryView = view
        libraryFilterType = null
        libraryTitle = view.name
        vm.openServerLibrary(srv, view)
        if (activeRoute == Route.Search) {
            dashboardReturnFocus = DashboardReturnFocus(
                DASHBOARD_RETURN_TOPBAR_SECTION,
                TOPBAR_IDX_ACCOUNT.toString(),
                TOPBAR_IDX_ACCOUNT,
            )
            navState = NavState(current = Route.Library, backStack = listOf(Route.Dashboard))
        } else {
            if (!switchingServer && !preserveReturnFocus) {
                dashboardReturnFocus = DashboardReturnFocus(
                    DASHBOARD_RETURN_TOPBAR_SECTION,
                    TOPBAR_IDX_ACCOUNT.toString(),
                    TOPBAR_IDX_ACCOUNT,
                )
            }
            navigateTo(Route.Library, hasServers)
        }
    }

    fun navigateTo(target: Route, hasServers: Boolean, allowSameRoute: Boolean = false) {
        lastPlayerExitElapsedMs = Long.MIN_VALUE
        val next = navState.push(target, hasServers, allowSameRoute = allowSameRoute)
        android.util.Log.i("CineArkNav", "push -> $target (allowSame=$allowSameRoute) depth=${next.backStack.size}")
        navState = next
    }

    fun openDetails(
        hasServers: Boolean,
        allowSameRoute: Boolean = false,
        openBlock: () -> Unit,
    ) {
        val cur = navState.active(hasServers)
        if (cur == Route.Details && !allowSameRoute) return
        if (cur == Route.Details || Route.Details in navState.backStack) {
            vm.pushDetailSnapshot()
            detailsReturnStack.addLast(detailsReturnFocus)
        }
        detailsReturnFocus = null
        openBlock()
        navigateTo(Route.Details, hasServers, allowSameRoute = allowSameRoute)
    }

    fun openPerson(hasServers: Boolean, member: CastMember) {
        val cur = navState.active(hasServers)
        if (cur == Route.PersonDetails) return
        if (Route.PersonDetails in navState.backStack) {
            vm.pushPersonSnapshot()
            personReturnStack.addLast(personReturnFocus)
        }
        personReturnFocus = null
        vm.openPerson(member)
        navigateTo(Route.PersonDetails, hasServers)
    }

    fun resetTo(target: Route, resetScroll: Boolean = false) {
        lastPlayerExitElapsedMs = Long.MIN_VALUE
        vm.clearNavigationSnapshots()
        detailsReturnStack.clear()
        detailsReturnFocus = null
        personReturnStack.clear()
        personReturnFocus = null
        if (resetScroll) resetBrowseScrollStates()
        android.util.Log.i("CineArkNav", "reset -> $target (resetScroll=$resetScroll)")
        navState = navState.reset(target)
    }

    fun navigateBack(hasServers: Boolean, hasCurrentItem: Boolean) {
        val cur = navState.active(hasServers)
        val nowMs = SystemClock.elapsedRealtime()
        if (cur != Route.Player && shouldSwallowPostPlayerExitBack(lastPlayerExitElapsedMs, nowMs)) {
            android.util.Log.i("CineArkNav", "swallow rapid back on $cur after player exit")
            return
        }
        if (cur == Route.Library && vm.popLibraryContainer()) {
            val snap = libraryContainerScrollStack.removeLastOrNull()
            libraryGridState = snap?.gridState ?: LazyGridState()
            libraryReturnFocusItemId = snap?.returnFocusItemId
            if (snap != null) {
                activeLibraryView = snap.activeView
                libraryTitle = snap.title
                librarySortBy = snap.sortBy
                libraryDescending = snap.descending
                libraryStatusFilter = snap.statusFilter
                libraryFilterType = snap.filterType
                libraryCollapseCollections = snap.collapseCollections
            }
            return
        }
        when (cur) {
            Route.Player -> {
                lastPlayerExitElapsedMs = SystemClock.elapsedRealtime()
                vm.stopPlayback()
            }
            Route.Login -> pendingLogin = null
            Route.Details -> {
                vm.cancelPendingDetailLoad()
                vm.popDetailSnapshot()
                detailsReturnFocus = detailsReturnStack.removeLastOrNull()
            }
            Route.PersonDetails -> {
                vm.popPersonSnapshot()
                personReturnFocus = personReturnStack.removeLastOrNull()
            }
            else -> Unit
        }
        val next = navState.pop(hasServers, hasCurrentItem)
        android.util.Log.i("CineArkNav", "pop $cur -> ${next.active(hasServers)} depth=${next.backStack.size}")
        navState = next
        if (cur == Route.Player && next.active(hasServers) == Route.Details) {
            vm.refreshCurrentDetailMediaIfMissing()
        }
    }

    fun exitPlayerOnComplete(hasServers: Boolean, currentItem: LibraryItem?) {
        if (navState.active(hasServers) != Route.Player) return
        val cameFromDetails = navState.backStack.lastOrNull() == Route.Details
        val playingServer = vm.currentSession.value?.server ?: vm.detailsState.value.detailServer
        lastPlayerExitElapsedMs = SystemClock.elapsedRealtime()
        vm.stopPlayback()
        val next = navState.exitPlayerToDetails(hasServers, currentItem != null)
        android.util.Log.i("CineArkNav", "playbackComplete -> ${next.active(hasServers)} depth=${next.backStack.size}")
        navState = next
        if (!cameFromDetails && currentItem != null && next.active(hasServers) == Route.Details) {
            val isCross = playingServer != null && playingServer.id != vm.accountState.value.activeServer?.id
            vm.openItemOnServer(playingServer, currentItem, fromCrossServer = isCross)
        } else if (cameFromDetails && next.active(hasServers) == Route.Details) {
            vm.refreshCurrentDetailMediaIfMissing()
        }
    }

    fun addAccountRoute(hasServers: Boolean) = navigateTo(Route.AddAccount, hasServers)
}
