package app.cineark.tv.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.ArkFormFactor
import app.cineark.tv.core.ui.adaptive.ArkInputMode
import app.cineark.tv.core.ui.adaptive.ArkRawInputEvent
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveInputModeTransition
import app.cineark.tv.core.ui.platform.android.classifyAndroidKeyEvent
import app.cineark.tv.core.ui.platform.android.detectIsAndroidTv
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.collectAsState
import app.cineark.tv.core.crash.RecoveryActivity
import app.cineark.tv.core.crash.StartupGuard
import app.cineark.tv.core.ui.theme.ArkBgDeep
import app.cineark.tv.core.ui.theme.CineArkTheme
import app.cineark.tv.core.ui.theme.GlobalTvLongPressKeyGuard
import app.cineark.tv.feature.player.PlayerScreen
import app.cineark.tv.feature.player.MainViewModel
import app.cineark.tv.feature.player.TvKeyState
import app.cineark.tv.feature.player.ServerPickerScreen
import app.cineark.tv.feature.player.AddAccountScreen
import app.cineark.tv.feature.player.CrossServerVersionCandidate
import app.cineark.tv.feature.player.DASHBOARD_RETURN_TOPBAR_SECTION
import app.cineark.tv.feature.player.DashboardLibraryDirectoriesGrid
import app.cineark.tv.feature.player.DashboardReturnFocus
import app.cineark.tv.feature.player.DashboardScreen
import app.cineark.tv.feature.player.DashboardTab
import app.cineark.tv.feature.player.DrawerServerLibraries
import app.cineark.tv.feature.player.ServerLibraryDrawerOverlay
import app.cineark.tv.feature.player.TOPBAR_IDX_ACCOUNT
import app.cineark.tv.feature.player.TOPBAR_IDX_FAVORITES
import app.cineark.tv.feature.player.TOPBAR_IDX_HISTORY
import app.cineark.tv.feature.player.TOPBAR_IDX_HOME
import app.cineark.tv.feature.player.cacheScope
import app.cineark.tv.feature.player.orderedServerLibraries
import app.cineark.tv.feature.player.personalExpandedGridCards
import app.cineark.tv.feature.player.personalFavoritesShelf
import app.cineark.tv.feature.player.personalHistoryShelf
import app.cineark.tv.feature.player.personalServers
import app.cineark.tv.feature.player.rawServerLibraries
import app.cineark.tv.feature.player.LibraryScreen
import app.cineark.tv.feature.player.LibrarySortBy
import app.cineark.tv.feature.player.LibraryStatusFilter
import app.cineark.tv.feature.player.MediaDetailsScreen
import app.cineark.tv.feature.player.PersonDetailsScreen
import app.cineark.tv.feature.player.SearchScreen
import app.cineark.tv.feature.player.SettingsScreenV2
import app.cineark.tv.feature.player.WhoIsWatchingScreen
import app.cineark.tv.feature.player.WatchAccount
import app.cineark.tv.feature.player.AccountMenuOverlay
import app.cineark.tv.feature.player.AccountMenuAction
import app.cineark.tv.feature.player.AccountEditProfileOverlay
import app.cineark.tv.feature.player.AccountServerRouteOverlay
import app.cineark.tv.feature.player.LoginScreen
import app.cineark.tv.feature.player.resolveBackupRestoreSourceLabel
import app.cineark.tv.feature.server.ItemType

/**
 * 主 Activity。
 *
 * 启动与路由入口：
 *   extractItemId(Intent)：itemId 取 extra "cineark.tv.itemId"，否则 data query "itemId"（空串视为 null）。
 *   dispatchKeyEvent：ACTION_DOWN/UP -> TvKeyState.onKey。
 *   onCreate：若处于崩溃恢复模式则跳转 RecoveryActivity，否则初始化 Compose 路由与深链。
 *   onNewIntent：处理深链 itemId。
 *   onWindowFocusChanged(false)：TvKeyState.clear + 播放暂停。
 */
class MainActivity : ComponentActivity() {

    private val vm: MainViewModel by viewModels()
    private val keyState = TvKeyState()
    private val isTvDevice by lazy { detectIsAndroidTv(this) }
    private var lastInputMode by mutableStateOf<ArkInputMode?>(null)

    private fun recordInputEvent(raw: ArkRawInputEvent) {
        val formFactor = if (isTvDevice) ArkFormFactor.TV else ArkFormFactor.PHONE
        val current = lastInputMode ?: if (isTvDevice) ArkInputMode.DPAD else ArkInputMode.TOUCH
        val next = resolveInputModeTransition(formFactor, current, raw)
        if (next != lastInputMode) {
            lastInputMode = next
        }
    }
    // 添加账号扫码登录：启动电视端局域网 HTTP 表单服务。
    private val qrLoginServer by lazy { app.cineark.tv.feature.player.QrLoginServer(this) }
    private var qrUrl by mutableStateOf<String?>(null)
    // 首屏策略：无服务器时直接进入添加账号页，并保留显式回退栈。
    private var navState by mutableStateOf(NavState())
    private var pendingLogin by mutableStateOf<app.cineark.tv.feature.server.MediaServer?>(null)
    // Dashboard 顶栏标签（首页/历史/收藏），受控状态。
    private var dashboardTab by mutableStateOf(DashboardTab.HOME)
    // 左侧服务器与媒体库抽屉显示状态。
    private var serverDrawerVisible by mutableStateOf(false)
    // 账号选择页长按账号打开操作菜单与资料/线路编辑浮层。
    private var menuAccount by mutableStateOf<WatchAccount?>(null)
    private var editingProfileAccount by mutableStateOf<WatchAccount?>(null)
    private var editingRouteAccount by mutableStateOf<WatchAccount?>(null)
    // 从 Dashboard 进入媒体库网格页时携带的初始分类筛选与标题，以及跨页面返回时保留的浏览状态。
    private var activeLibraryView by mutableStateOf<app.cineark.tv.feature.server.MediaLibraryView?>(null)
    private var libraryFilterType by mutableStateOf<ItemType?>(null)
    private var libraryTitle by mutableStateOf<String?>(null)
    private var dashboardListState = LazyListState()
    private var historyListState = LazyListState()
    private var historyGridState = LazyGridState()
    private var favoritesListState = LazyListState()
    private var personalExpandedGridState = LazyGridState()
    private var personalExpandedReturnCardKey by mutableStateOf<String?>(null)
    private var dashboardRowListStates = mutableMapOf<String, LazyListState>()
    private var dashboardHeroIndex by mutableStateOf(0)
    private var dashboardInitialHeroLanded by mutableStateOf(false)
    private var dashboardReturnFocus by mutableStateOf<DashboardReturnFocus?>(null)
    private var libraryGridState = LazyGridState()
    private var librarySortBy by mutableStateOf<LibrarySortBy?>(null)
    private var libraryDescending by mutableStateOf<Boolean?>(null)
    private var libraryStatusFilter by mutableStateOf<LibraryStatusFilter?>(null)
    private var libraryCollapseCollections by mutableStateOf<Boolean?>(null)
    private var libraryReturnFocusItemId by mutableStateOf<String?>(null)
    private var searchQuery by mutableStateOf("")

    private fun resetBrowseScrollStates() {
        dashboardListState = LazyListState()
        historyListState = LazyListState()
        historyGridState = LazyGridState()
        favoritesListState = LazyListState()
        personalExpandedGridState = LazyGridState()
        personalExpandedReturnCardKey = null
        dashboardRowListStates = mutableMapOf()
        dashboardHeroIndex = 0
        dashboardInitialHeroLanded = false
        dashboardReturnFocus = null
        serverDrawerVisible = false
        vm.closePersonalExpandedGrid()
        vm.closeAllLibrariesGrid()
        resetLibraryBrowseState()
        searchQuery = ""
    }

    private fun openLibraryFromDrawerOrGrid(
        srv: app.cineark.tv.feature.server.MediaServer,
        view: app.cineark.tv.feature.server.MediaLibraryView,
        hasServers: Boolean,
        activeServer: app.cineark.tv.feature.server.MediaServer?,
        activeRoute: Route,
    ) {
        val switchingServer = activeServer == null ||
            srv.id != activeServer.id ||
            srv.cacheScope() != activeServer.cacheScope()
        if (switchingServer) {
            dashboardListState = LazyListState()
            historyListState = LazyListState()
            historyGridState = LazyGridState()
            favoritesListState = LazyListState()
            personalExpandedGridState = LazyGridState()
            personalExpandedReturnCardKey = null
            dashboardRowListStates = mutableMapOf()
            dashboardHeroIndex = 0
            dashboardInitialHeroLanded = false
            dashboardReturnFocus = if (dashboardTab != DashboardTab.HOME || vm.settingsStore.state.value.hideHomeRecommendations) {
                DashboardReturnFocus(DASHBOARD_RETURN_TOPBAR_SECTION, TOPBAR_IDX_ACCOUNT.toString(), TOPBAR_IDX_ACCOUNT)
            } else {
                null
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
            navigateTo(Route.Library, hasServers)
        }
    }

    private fun resetLibraryBrowseState() {
        libraryGridState = LazyGridState()
        librarySortBy = null
        libraryDescending = null
        libraryStatusFilter = null
        libraryCollapseCollections = null
        libraryReturnFocusItemId = null
    }

    private fun navigateTo(target: Route, hasServers: Boolean, allowSameRoute: Boolean = false) {
        val next = navState.push(target, hasServers, allowSameRoute = allowSameRoute)
        android.util.Log.i("CineArkNav", "push -> $target (allowSame=$allowSameRoute) depth=${next.backStack.size}")
        navState = next
    }

    private fun openDetails(
        hasServers: Boolean,
        allowSameRoute: Boolean = false,
        openBlock: () -> Unit,
    ) {
        val cur = navState.active(hasServers)
        if (cur == Route.Details || Route.Details in navState.backStack) {
            vm.pushDetailSnapshot()
        }
        openBlock()
        navigateTo(Route.Details, hasServers, allowSameRoute = allowSameRoute)
    }

    private fun openPerson(hasServers: Boolean, member: app.cineark.tv.feature.metadata.CastMember) {
        val cur = navState.active(hasServers)
        if (cur == Route.PersonDetails || Route.PersonDetails in navState.backStack) {
            vm.pushPersonSnapshot()
        }
        vm.openPerson(member)
        navigateTo(Route.PersonDetails, hasServers)
    }

    private fun resetTo(target: Route, resetScroll: Boolean = false) {
        vm.clearNavigationSnapshots()
        if (resetScroll) resetBrowseScrollStates()
        android.util.Log.i("CineArkNav", "reset -> $target (resetScroll=$resetScroll)")
        navState = navState.reset(target)
    }

    private fun navigateBack(hasServers: Boolean, hasCurrentItem: Boolean) {
        val cur = navState.active(hasServers)
        when (cur) {
            Route.Player -> vm.stopPlayback()
            Route.Login -> pendingLogin = null
            Route.Details -> {
                vm.cancelPendingDetailLoad()
                vm.popDetailSnapshot()
            }
            Route.PersonDetails -> vm.popPersonSnapshot()
            else -> Unit
        }
        val next = navState.pop(hasServers, hasCurrentItem)
        android.util.Log.i("CineArkNav", "pop $cur -> ${next.active(hasServers)} depth=${next.backStack.size}")
        navState = next
    }

    private fun exitPlayerOnComplete(
        hasServers: Boolean,
        currentItem: app.cineark.tv.feature.server.LibraryItem?,
    ) {
        if (navState.active(hasServers) != Route.Player) return
        val cameFromDetails = navState.backStack.lastOrNull() == Route.Details
        val playingServer = vm.currentSession.value?.server ?: vm.uiState.value.detailServer
        vm.stopPlayback()
        val next = navState.exitPlayerToDetails(hasServers, currentItem != null)
        android.util.Log.i("CineArkNav", "playbackComplete -> ${next.active(hasServers)} depth=${next.backStack.size}")
        navState = next
        if (!cameFromDetails && currentItem != null && next.active(hasServers) == Route.Details) {
            val isCross = playingServer != null && playingServer.id != vm.uiState.value.activeServer?.id
            vm.openItemOnServer(playingServer, currentItem, fromCrossServer = isCross)
        }
    }

    private fun addAccountRoute(hasServers: Boolean) {
        navigateTo(Route.AddAccount, hasServers)
    }

    private val qrLoginStartSeq = java.util.concurrent.atomic.AtomicLong(0L)
    private val qrLoginExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "qr-login-start").apply { isDaemon = true }
    }

    @Volatile
    private var qrLoginStarting = false

    /** 停止扫码登录本地服务并清空当前二维码地址（离开添加账号页时立即释放局域网端口）。 */
    private fun stopQrLogin() {
        qrLoginStartSeq.incrementAndGet()
        qrLoginStarting = false
        qrUrl = null
        qrLoginServer.stop()
    }

    /** 异步启动扫码服务（避免在组合期主线程做 Socket/网卡枚举 I/O）；就绪后切回主线程刷新 qrUrl。 */
    private fun startQrLoginAsync() {
        if (qrUrl != null || qrLoginStarting) return
        qrLoginStarting = true
        val seq = qrLoginStartSeq.incrementAndGet()
        android.util.Log.i("QrLogin", "startQrLoginAsync: launching seq=$seq")
        runCatching {
            qrLoginExecutor.execute {
                if (qrLoginStartSeq.get() != seq) return@execute
                val url = qrLoginServer.start { result ->
                    if (qrLoginStartSeq.get() != seq) return@start
                    // 手机已填好：保留原始无协议地址，交给 loginServer 优先探测 HTTPS 再回退 HTTP。
                    val type = app.cineark.tv.core.auth.store.db.ServerType.JELLYFIN
                    val preparedUrl = result.serverUrl.trim().trimEnd('/')
                    val srv = app.cineark.tv.feature.server.MediaServer(
                        id = "srv-${System.currentTimeMillis()}",
                        name = result.serverName.ifBlank { preparedUrl },
                        baseUrl = preparedUrl,
                        type = type,
                    )
                    vm.loginServer(srv, result.username, result.password) {
                        stopQrLogin()
                        vm.openServer(it)
                        resetTo(postLoginRoute())
                    }
                }
                if (qrLoginStartSeq.get() != seq) {
                    qrLoginServer.stop()
                    return@execute
                }
                runOnUiThread {
                    if (qrLoginStartSeq.get() != seq) return@runOnUiThread
                    qrLoginStarting = false
                    val hasServers = vm.uiState.value.servers.isNotEmpty()
                    val configuredStart = startupRoute(vm.settingsStore.state.value.startupPage)
                    val stillOnAddAccount = !isDestroyed && !isFinishing &&
                        navState.active(hasServers, configuredStart) == Route.AddAccount
                    if (stillOnAddAccount) {
                        qrUrl = url.takeIf { it.isNotBlank() }
                        android.util.Log.i("QrLogin", "startQrLoginAsync: qrUrl set to $url")
                    } else {
                        stopQrLogin()
                    }
                }
            }
        }.onFailure {
            if (qrLoginStartSeq.get() == seq) {
                qrLoginStarting = false
            }
        }
    }

    private fun isCurrentlyOnPlayerRoute(): Boolean =
        navState.active(vm.uiState.value.servers.isNotEmpty()) == Route.Player

    private fun applyNonTvSystemBars(hideNavigationBar: Boolean) {
        if (isTvDevice) return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val attrs = window.attributes
                attrs.layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
                window.attributes = attrs
            }
            WindowCompat.getInsetsController(window, window.decorView).apply {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                isAppearanceLightStatusBars = false
                isAppearanceLightNavigationBars = false
                if (hideNavigationBar) {
                    hide(WindowInsetsCompat.Type.systemBars())
                } else {
                    hide(WindowInsetsCompat.Type.statusBars())
                    show(WindowInsetsCompat.Type.navigationBars())
                }
            }
        }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 处于恢复模式时跳转恢复页
        if (StartupGuard.recoveryMode) {
            startActivity(
                Intent(this, RecoveryActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
            )
            finish()
            return
        }
        StartupGuard.write(this, StartupGuard.recoveryCount)
        if (!isTvDevice) {
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            @Suppress("DEPRECATION")
            run {
                window.statusBarColor = 0xFF0B0D12.toInt()
                window.navigationBarColor = 0xFF0B0D12.toInt()
            }
            applyNonTvSystemBars(hideNavigationBar = false)
        }
        setContent {
            CineArkTheme(lastInputMode = lastInputMode) {
                val state by vm.uiState.collectAsStateWithLifecycle()
                val appSettings by vm.settingsStore.state.collectAsState()
                val hasServers = state.servers.isNotEmpty()
                val configuredStartRoute = startupRoute(appSettings.startupPage)
                // 首屏路由：无服务器直达 AddAccount；有服务器按设置项「启动页面」（首页推荐/谁在看/收藏）落页。
                val activeRoute = navState.active(hasServers, configuredStartRoute)
                if (activeRoute == Route.Dashboard && state.serversLoaded &&
                    (dashboardTab == DashboardTab.HISTORY || dashboardTab == DashboardTab.FAVORITES)
                ) {
                    LaunchedEffect(dashboardTab, state.activeServer?.id, state.servers, state.isolatedAccountMode) {
                        vm.observePersonal(dashboardTab)
                    }
                }
                LaunchedEffect(serverDrawerVisible, state.allLibrariesGridServer?.id, state.servers, state.isolatedAccountMode) {
                    if ((serverDrawerVisible || state.allLibrariesGridServer != null) && state.servers.isNotEmpty()) {
                        vm.loadAllServerLibraries()
                    }
                }
                if (activeRoute == Route.Library) {
                    LaunchedEffect(state.activeServer?.id) { vm.observeLibraryChanges() }
                }
                LaunchedEffect(state.serversLoaded, hasServers) {
                    if (state.serversLoaded && navState.current == null && hasServers) {
                        val tab = startupDashboardTab(appSettings.startupPage)
                        dashboardTab = tab
                        resetTo(configuredStartRoute)
                    } else if (state.serversLoaded && !hasServers) {
                        val cur = navState.current
                        val allowWithoutServers = cur == null ||
                            cur == Route.AddAccount ||
                            cur == Route.Login ||
                            cur == Route.ServerPicker ||
                            cur == Route.Settings
                        if (!allowWithoutServers) {
                            resetTo(Route.AddAccount, resetScroll = true)
                        }
                    }
                }
                // 遥控器返回键逐级回退，避免在子页面直接退出到桌面（仅拦截当前活跃路由上可见的浮层）。
                val accountOverlayActive = activeRoute == Route.WhoIsWatching &&
                    (menuAccount != null || editingProfileAccount != null || editingRouteAccount != null)
                val rootDrawerOrGridActive = (activeRoute == Route.Dashboard || activeRoute == Route.Search) &&
                    (serverDrawerVisible || state.allLibrariesGridServer != null)
                val dashboardOverlayActive = activeRoute == Route.Dashboard && state.personalExpandedGrid != null
                val hasOverlay = accountOverlayActive || rootDrawerOrGridActive || dashboardOverlayActive
                ArkBackHandler(enabled = hasOverlay) {
                    when {
                        accountOverlayActive && editingProfileAccount != null -> editingProfileAccount = null
                        accountOverlayActive && editingRouteAccount != null -> {
                            vm.clearRouteError()
                            editingRouteAccount = null
                        }
                        accountOverlayActive && menuAccount != null -> menuAccount = null
                        rootDrawerOrGridActive && serverDrawerVisible -> serverDrawerVisible = false
                        rootDrawerOrGridActive && state.allLibrariesGridServer != null -> vm.closeAllLibrariesGrid()
                        dashboardOverlayActive && state.personalExpandedGrid != null -> {
                            personalExpandedReturnCardKey = null
                            vm.closePersonalExpandedGrid()
                        }
                    }
                }
                ArkBackHandler(enabled = state.serversLoaded && !hasOverlay && navState.canHandleBack(hasServers)) {
                    navigateBack(hasServers, state.currentItem != null)
                }
                // 深链播放就绪 → 跳到 Player 页（一次性事件计数驱动）。
                val navTick by vm.navigateToPlayer.collectAsState()
                LaunchedEffect(navTick) {
                    if (navTick > 0) navigateTo(Route.Player, hasServers)
                }
                // 播放结束且无下一集自动连播 → 退出播放页回到详情页。
                val completedTick by vm.playbackCompleted.collectAsState()
                LaunchedEffect(completedTick) {
                    if (completedTick > 0) exitPlayerOnComplete(hasServers, vm.uiState.value.currentItem)
                }
                if (!state.serversLoaded) {
                    Box(Modifier.fillMaxSize().background(ArkBgDeep))
                } else Box(Modifier.fillMaxSize()) {
                    val hasRootOverlay = (activeRoute == Route.Dashboard || activeRoute == Route.Search) &&
                        (serverDrawerVisible || state.allLibrariesGridServer != null)
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .focusProperties {
                                enter = { if (hasRootOverlay) FocusRequester.Cancel else FocusRequester.Default }
                            }
                            .focusGroup(),
                    ) {
                    when (activeRoute) {
                    Route.Dashboard -> DashboardScreen(
                        personalHistoryShelf = remember(state.activeServer, state.servers, state.personal, state.resumeItems) {
                            state.personalHistoryShelf()
                        },
                        personalFavoritesShelf = remember(state.activeServer, state.servers, state.personal, state.favorites) {
                            state.personalFavoritesShelf()
                        },
                        onPersonalClick = { card ->
                            openDetails(hasServers) {
                                vm.openItemOnServer(card.server, card.item, fromCrossServer = card.server.id != state.activeServer?.id)
                            }
                        },
                        onPersonalPlay = { card ->
                            if (card.item.type == ItemType.SERIES || card.item.type == ItemType.SEASON) {
                                openDetails(hasServers) {
                                    vm.openItemOnServer(card.server, card.item, fromCrossServer = card.server.id != state.activeServer?.id)
                                }
                            } else {
                                vm.playCrossServerCandidate(
                                    CrossServerVersionCandidate(
                                        key = card.key,
                                        server = card.server,
                                        item = card.item,
                                        version = null,
                                        serverLabel = card.serverLabel,
                                        displayName = card.item.cardTitleText(),
                                        resolutionSpec = "",
                                        detailSpec = "",
                                    ),
                                )
                                navigateTo(Route.Player, hasServers)
                            }
                        },
                        onRemoveResume = { item -> vm.removeFromResume(item) },
                        onRemovePersonalResume = { card -> vm.removePersonalResumeItem(card) },
                        onRemovePersonalFavorite = { card -> vm.removePersonalFavorite(card) },
                        onRetryHistoryServer = { serverId -> vm.retryPersonalHistoryServer(serverId) },
                        onRetryFavoritesServer = { serverId -> vm.retryPersonalFavoritesServer(serverId) },
                        personalExpandedGrid = state.personalExpandedGrid,
                        personalExpandedGridCards = remember(
                            state.personalExpandedGrid,
                            state.activeServer,
                            state.servers,
                            state.personal,
                            state.favorites,
                            state.resumeItems,
                        ) {
                            state.personalExpandedGrid?.let { state.personalExpandedGridCards(it) }.orEmpty()
                        },
                        personalExpandedGridState = personalExpandedGridState,
                        personalExpandedReturnCardKey = personalExpandedReturnCardKey,
                        onPersonalExpandedItemClick = { card ->
                            personalExpandedReturnCardKey = card.key
                            openDetails(hasServers) {
                                vm.openItemOnServer(card.server, card.item, fromCrossServer = card.server.id != state.activeServer?.id)
                            }
                        },
                        onPersonalExpandedReturnFocusConsumed = { personalExpandedReturnCardKey = null },
                        onOpenPersonalExpandedGrid = { server, feed, itemType, title ->
                            personalExpandedGridState = LazyGridState()
                            personalExpandedReturnCardKey = null
                            vm.openPersonalExpandedGrid(server, feed, itemType, title)
                        },
                        onClosePersonalExpandedGrid = {
                            personalExpandedReturnCardKey = null
                            vm.closePersonalExpandedGrid()
                        },
                        hasExternalOverlay = hasRootOverlay,
                        items = if (dashboardTab == DashboardTab.FAVORITES) state.favorites else state.items,
                        selectedTab = dashboardTab,
                        onTabSelected = { tab ->
                            dashboardTab = tab
                            dashboardReturnFocus = null
                            if (tab == DashboardTab.LIBRARY) vm.refreshLibraryViewsIfNeeded()
                        },
                        onItemClick = { item ->
                            openDetails(hasServers) { vm.openItem(item) }
                        },
                        onSearchClick = {
                            searchQuery = ""
                            android.util.Log.i("CineArkNav", "onSearchClick -> Route.Search")
                            navigateTo(Route.Search, hasServers)
                        },
                        onSettingsClick = { navigateTo(Route.Settings, hasServers) },
                        onAccountClick = { serverDrawerVisible = true },
                        onOpenLibrary = { type, title ->
                            resetLibraryBrowseState()
                            activeLibraryView = null
                            vm.openLibraryView(null, type)
                            libraryFilterType = type
                            libraryTitle = title
                            navigateTo(Route.Library, hasServers)
                        },
                        heroItems = state.heroItems,
                        heroMetadataFlow = vm.heroMetadata,
                        heroTrailerUrlFlow = vm.heroTrailerUrl,
                        heroTrailerAuthUrl = remember(state.activeServer?.baseUrl) {
                            state.activeServer?.baseUrl
                        },
                        heroTrailerAuthHeaders = remember(state.activeServer?.accessToken) {
                            state.activeServer?.accessToken?.takeIf { it.isNotBlank() }
                                ?.let { tok -> mapOf("X-Emby-Token" to tok) }
                                .orEmpty()
                        },
                        onHeroFocusChanged = { item -> vm.onHeroItemFocused(item) },
                        onHeroTrailerError = { url -> vm.onHeroTrailerPlaybackError(url) },
                        hideHomeRecommendations = appSettings.hideHomeRecommendations,
                        homeCharts = if (dashboardTab != DashboardTab.HOME || !appSettings.homeRankings) {
                            emptyList()
                        } else {
                            state.homeCharts
                        },
                        onChartWorkClick = { work ->
                            openDetails(hasServers) { vm.openChartWork(work) }
                        },
                        libraryViews = state.libraryViews,
                        librarySections = if (dashboardTab != DashboardTab.HOME) emptyList() else state.librarySections,
                        landscapePoster = appSettings.landscapePoster,
                        homeChartLayouts = appSettings.homeChartLayouts,
                        showCardWatchIndicators = appSettings.showCardWatchIndicators,
                        showCardRatings = appSettings.showCardRatings,
                        ratingSources = appSettings.ratingSources,
                        cardGlowEnabled = appSettings.cardGlowEnabled,
                        cardBorderBreathingEnabled = appSettings.cardBorderBreathingEnabled,
                        unpinLeftFocus = appSettings.expUnpinLeftFocus,
                        onLibraryViewClick = { view ->
                            resetLibraryBrowseState()
                            activeLibraryView = view
                            libraryFilterType = null
                            libraryTitle = view.name
                            vm.openLibraryView(view)
                            navigateTo(Route.Library, hasServers)
                        },
                        accountLabel = state.activeServer?.name?.takeIf { it.isNotBlank() }
                            ?: state.activeServer?.let { displayUserName(it) },
                        accountAvatarUrl = state.activeServer?.avatarUrl,
                        loading = state.loading,
                        error = state.error,
                        resumeItems = if (dashboardTab != DashboardTab.HOME) emptyList() else state.resumeItems,
                        listState = dashboardListState,
                        historyListState = historyListState,
                        historyGridState = historyGridState,
                        favoritesListState = favoritesListState,
                        rowListStates = dashboardRowListStates,
                        externalHeroIndex = dashboardHeroIndex,
                        onHeroIndexChange = { dashboardHeroIndex = it },
                        initialHeroLandedExternal = dashboardInitialHeroLanded,
                        onInitialHeroLanded = { dashboardInitialHeroLanded = true },
                        returnFocus = dashboardReturnFocus,
                        onSaveReturnFocus = { dashboardReturnFocus = it },
                        onReturnFocusConsumed = { dashboardReturnFocus = null },
                    )
                    Route.ServerPicker -> ServerPickerScreen(
                        state = state,
                        discovered = vm.discovered.collectAsState().value,
                        onServerPicked = { server ->
                            vm.openServer(server)
                            resetTo(Route.Dashboard, resetScroll = true)
                        },
                        onDiscoveredPicked = { server ->
                            // 发现到的服务器无 token：先登录再拉库。
                            pendingLogin = server
                            navigateTo(Route.Login, hasServers)
                        },
                        onAddServer = { addAccountRoute(hasServers) },
                        onOpenSettings = { navigateTo(Route.Settings, hasServers) },
                    )
                    Route.Login -> {
                        val srv = pendingLogin
                        if (srv == null) {
                            navigateBack(hasServers, state.currentItem != null)
                        } else {
                            DisposableEffect(srv.id) {
                                vm.clearLoginState()
                                onDispose { vm.clearLoginState() }
                            }
                            LoginScreen(
                                server = srv,
                                state = state,
                                onLogin = { u, p ->
                                    vm.loginServer(srv, u, p) { logged ->
                                        pendingLogin = null
                                        vm.openServer(logged)
                                        resetTo(postLoginRoute())
                                    }
                                },
                                onBack = { navigateBack(hasServers, state.currentItem != null) },
                            )
                        }
                    }
                    Route.Search -> SearchScreen(
                        state = state,
                        onSearch = { q -> vm.search(q) },
                        onQueryEdited = vm::scheduleSearch,
                        onCancelSearch = vm::cancelSearch,
                        onClearSearch = { vm.clearSearch() },
                        onRemoveSearchHistory = vm::removeSearchHistory,
                        onClearSearchHistory = vm::clearSearchHistory,
                        onPickLibraryItem = { item -> openDetails(hasServers) { vm.openItem(item) } },
                        onPickCrossServerItem = { srv, item ->
                            openDetails(hasServers) { vm.openItemOnServer(srv, item) }
                        },
                        onPick = { hit -> openDetails(hasServers) { vm.openSearchHit(hit) } },
                        onBack = { navigateBack(hasServers, state.currentItem != null) },
                        onTabSelected = { tab ->
                            dashboardTab = tab
                            val tabIdx = when (tab) {
                                DashboardTab.HISTORY -> TOPBAR_IDX_HISTORY
                                DashboardTab.FAVORITES -> TOPBAR_IDX_FAVORITES
                                else -> TOPBAR_IDX_HOME
                            }
                            dashboardReturnFocus = DashboardReturnFocus(DASHBOARD_RETURN_TOPBAR_SECTION, tabIdx.toString(), tabIdx)
                            resetTo(Route.Dashboard)
                        },
                        onSettingsClick = { navigateTo(Route.Settings, hasServers) },
                        onAccountClick = { serverDrawerVisible = true },
                        hasExternalOverlay = hasRootOverlay,
                        crossServerSearch = appSettings.crossServerSearch && !appSettings.isolatedAccountMode,
                        onToggleCrossServerSearch = { enabled -> vm.setCrossServerSearch(enabled, searchQuery) },
                        onSelectSearchServerScope = { serverId -> vm.selectSearchServerScope(serverId, searchQuery) },
                        showCardWatchIndicators = appSettings.showCardWatchIndicators,
                        showCardRatings = appSettings.showCardRatings,
                        cardGlowEnabled = appSettings.cardGlowEnabled,
                        cardBorderBreathingEnabled = appSettings.cardBorderBreathingEnabled,
                        unpinLeftFocus = appSettings.expUnpinLeftFocus,
                        externalQuery = searchQuery,
                        onQueryChange = { searchQuery = it },
                    )
                    Route.Settings -> {
                        val localBackupExists = remember(activeRoute) {
                            app.cineark.tv.core.data.backup.BackupManager.defaultBackupFile(this@MainActivity).exists()
                        }
                        val settingsUiProfile = LocalArkUiProfile.current
                        LaunchedEffect(Unit) { vm.refreshCacheStatus() }
                        SettingsScreenV2(
                            onBack = { navigateBack(hasServers, state.currentItem != null) },
                            store = vm.settingsStore,
                            updateStatus = state.updateStatus,
                            onCheckUpdate = { vm.checkUpdate() },
                            cacheStatus = state.cacheStatus,
                            onClearCache = { vm.clearMediaCache() },
                            tmdbStatus = state.tmdbTestStatus,
                            onTestTmdb = { vm.testTmdbConnection() },
                            backupStatus = state.backupStatus,
                            onExportBackup = { vm.exportBackup() },
                            onRestoreBackup = { vm.restoreBackup() },
                            onProvideExportSnapshot = { vm.exportBackupSnapshotJson() },
                            onConfirmRestoreData = { data ->
                                vm.applyRestoredBackup(
                                    data = data,
                                    sourceLabel = resolveBackupRestoreSourceLabel(settingsUiProfile),
                                )
                            },
                            localBackupExists = localBackupExists,
                            libraryViews = state.libraryViews,
                            activeAccountLabel = state.activeServer?.let { displayUserName(it) },
                            activeServerLabel = state.activeServer?.name,
                        )
                    }
                    Route.WhoIsWatching -> {
                        // 每次进入「谁在看」静默校验并补齐服务器名、用户名与头像。
                        LaunchedEffect(Unit) { vm.refreshAccountProfiles() }
                        val accounts = state.servers.map { srv ->
                            WatchAccount(
                                id = srv.id,
                                userName = displayUserName(srv),
                                serverName = srv.name,
                                avatarUrl = srv.avatarUrl,
                                defaultAvatarUrl = srv.defaultAvatarUrl,
                                avatarOverride = srv.avatarOverride,
                                serverType = srv.type,
                                baseUrl = srv.baseUrl,
                                defaultBaseUrl = srv.defaultBaseUrl,
                                routes = srv.routes,
                                selectedRouteUrl = srv.selectedRouteUrl,
                            )
                        }
                        WhoIsWatchingScreen(
                            accounts = accounts,
                            onAccountChosen = { account ->
                                val srv = state.servers.firstOrNull { it.id == account.id }
                                val active = state.activeServer
                                val sameActive = srv != null && active != null &&
                                    srv.id == active.id &&
                                    srv.userId == active.userId &&
                                    srv.baseUrl == active.baseUrl &&
                                    srv.accessToken == active.accessToken &&
                                    state.items.isNotEmpty()
                                if (srv != null && !sameActive) {
                                    vm.openServer(srv)
                                    resetTo(Route.Dashboard, resetScroll = true)
                                } else {
                                    resetTo(Route.Dashboard, resetScroll = false)
                                }
                            },
                            onAddAccount = { addAccountRoute(hasServers) },
                            onAccountLongPress = { account -> menuAccount = account },
                        )
                        val menu = menuAccount?.let { target ->
                            accounts.firstOrNull { it.id == target.id } ?: target
                        }
                        if (menu != null) {
                            AccountMenuOverlay(
                                account = menu,
                                onAction = { action ->
                                    when (action) {
                                        AccountMenuAction.EDIT_PROFILE -> { editingProfileAccount = menu }
                                        AccountMenuAction.EDIT_CONNECTION -> { navigateTo(Route.ServerPicker, hasServers) }
                                        AccountMenuAction.MOVE -> { vm.promoteAccount(menu.id) }
                                        AccountMenuAction.SERVER_ROUTE -> {
                                            vm.clearRouteError()
                                            editingRouteAccount = menu
                                        }
                                        AccountMenuAction.REMOVE -> {
                                            state.servers.firstOrNull { it.id == menu.id }?.let { vm.removeServer(it) }
                                        }
                                    }
                                    menuAccount = null
                                },
                                onDismiss = { menuAccount = null },
                            )
                        }
                        val editProfile = editingProfileAccount?.let { target ->
                            accounts.firstOrNull { it.id == target.id } ?: target
                        }
                        if (editProfile != null) {
                            AccountEditProfileOverlay(
                                account = editProfile,
                                iconCatalog = state.avatarCatalog,
                                iconCatalogLoading = state.avatarCatalogLoading,
                                iconCatalogError = state.avatarCatalogError,
                                onLoadIconCatalog = { vm.loadAccountIconCatalog() },
                                onSave = { serverName, userName, avatarOverride ->
                                    vm.updateAccountProfile(
                                        serverId = editProfile.id,
                                        displayName = serverName,
                                        username = userName,
                                        avatarOverride = avatarOverride,
                                        updateAvatar = true,
                                    )
                                    editingProfileAccount = null
                                },
                                onDismiss = { editingProfileAccount = null },
                            )
                        }
                        val editRoute = editingRouteAccount?.let { target ->
                            accounts.firstOrNull { it.id == target.id } ?: target
                        }
                        if (editRoute != null) {
                            AccountServerRouteOverlay(
                                account = editRoute,
                                onSelectRoute = { routeUrl -> vm.selectServerRoute(editRoute.id, routeUrl) },
                                onAddRoute = { name, url -> vm.addServerRoute(editRoute.id, name, url) },
                                onUpdateRoute = { routeId, name, url -> vm.updateServerRoute(editRoute.id, routeId, name, url) },
                                onDeleteRoute = { routeId -> vm.deleteServerRoute(editRoute.id, routeId) },
                                onDismiss = {
                                    vm.clearRouteError()
                                    editingRouteAccount = null
                                },
                                routeError = state.routeError,
                            )
                        }
                    }
                    Route.Library -> LibraryScreen(
                        state = state,
                        onItemClicked = { item ->
                            libraryReturnFocusItemId = item.id
                            openDetails(hasServers) { vm.openItem(item) }
                        },
                        onBack = { navigateBack(hasServers, state.currentItem != null) },
                        onSearch = {
                            searchQuery = ""
                            navigateTo(Route.Search, hasServers)
                        },
                        onLoadMore = { vm.loadMoreLibrary() },
                        onReloadOptions = { sortApi, desc, collapse, filterApi, typeFilter ->
                            vm.reloadLibraryWithOptions(sortApi, desc, collapse, filterApi, typeFilter)
                        },
                        initialTypeFilter = libraryFilterType,
                        titleOverride = libraryTitle,
                        defaultSortSetting = appSettings.libraryDefaultSort,
                        showCardWatchIndicators = appSettings.showCardWatchIndicators,
                        showCardRatings = appSettings.showCardRatings,
                        cardGlowEnabled = appSettings.cardGlowEnabled,
                        cardBorderBreathingEnabled = appSettings.cardBorderBreathingEnabled,
                        externalGridState = libraryGridState,
                        externalSortBy = librarySortBy,
                        externalDescending = libraryDescending,
                        externalStatusFilter = libraryStatusFilter,
                        externalTypeFilter = libraryFilterType,
                        externalCollapseCollections = libraryCollapseCollections,
                        onOptionsChanged = { sort, desc, status, type, collapse ->
                            librarySortBy = sort
                            libraryDescending = desc
                            libraryStatusFilter = status
                            libraryFilterType = type
                            libraryCollapseCollections = collapse
                        },
                        returnFocusItemId = libraryReturnFocusItemId,
                        onReturnFocusConsumed = { libraryReturnFocusItemId = null },
                        activeLibraryViewId = activeLibraryView?.id,
                        unpinLeftFocus = appSettings.expUnpinLeftFocus,
                    )
                    Route.Details -> MediaDetailsScreen(
                        state = state,
                        onPlay = { ver, audio ->
                            vm.play(state.currentItem ?: return@MediaDetailsScreen, ver, audio)
                            navigateTo(Route.Player, hasServers)
                        },
                        onBack = { navigateBack(hasServers, state.currentItem != null) },
                        onLoadExternal = { vm.loadExternalVideos() },
                        onPlayExternal = { url -> vm.playExternal(url); navigateTo(Route.Player, hasServers) },
                        onToggleFavorite = { vm.toggleFavorite() },
                        onTogglePlayed = { vm.togglePlayed() },
                        onConsumeNotice = { tick -> vm.consumeDetailsNotice(tick) },
                        onPlayVersion = { ver ->
                            vm.play(state.currentItem ?: return@MediaDetailsScreen, ver)
                            navigateTo(Route.Player, hasServers)
                        },
                        onTrailerClick = { trailer ->
                            val url = when {
                                trailer.key.startsWith("http://") || trailer.key.startsWith("https://") -> trailer.key
                                trailer.site.equals("YouTube", ignoreCase = true) || trailer.site.isBlank() ->
                                    "https://www.youtube.com/watch?v=${trailer.key}"
                                else -> "https://www.youtube.com/watch?v=${trailer.key}"
                            }
                            runCatching {
                                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                            }
                        },
                        appSettings = appSettings,
                        onFetchSeasons = { seriesId -> vm.loadSeasons(seriesId) },
                        onSelectSeason = { seasonId -> vm.selectSeason(seasonId) },
                        onPlayEpisode = { ep ->
                            vm.play(ep)
                            navigateTo(Route.Player, hasServers)
                        },
                        onPlayEpisodeVersion = { ep, ver ->
                            vm.play(ep, ver)
                            navigateTo(Route.Player, hasServers)
                        },
                        onToggleEpisodeFavorite = { ep -> vm.toggleItemFavorite(ep) },
                        onToggleEpisodePlayed = { ep -> vm.toggleItemPlayed(ep) },
                        onPersonClick = { member ->
                            openPerson(hasServers, member)
                        },
                        onSearchCrossServerVersions = { vm.searchCrossServerVersions() },
                        onPlayCrossServerCandidate = { cand ->
                            vm.playCrossServerCandidate(cand)
                            navigateTo(Route.Player, hasServers)
                        },
                        onSimilarClick = { sim ->
                            openDetails(hasServers, allowSameRoute = true) { vm.openSimilarItem(sim) }
                        },
                        showCardWatchIndicators = appSettings.showCardWatchIndicators,
                        showCardRatings = appSettings.showCardRatings,
                        ratingSources = appSettings.ratingSources,
                        cardGlowEnabled = appSettings.cardGlowEnabled,
                        cardBorderBreathingEnabled = appSettings.cardBorderBreathingEnabled,
                    )
                    Route.PersonDetails -> PersonDetailsScreen(
                        personState = state.personDetails,
                        onItemClick = { item ->
                            openDetails(hasServers, allowSameRoute = true) {
                                vm.openItemOnServer(state.personDetails?.server, item, fromCrossServer = false)
                            }
                        },
                        onChartWorkClick = { work ->
                            openDetails(hasServers, allowSameRoute = true) {
                                vm.openChartWork(work)
                            }
                        },
                        onBack = { navigateBack(hasServers, state.currentItem != null) },
                        showCardWatchIndicators = appSettings.showCardWatchIndicators,
                        showCardRatings = appSettings.showCardRatings,
                        cardGlowEnabled = appSettings.cardGlowEnabled,
                        cardBorderBreathingEnabled = appSettings.cardBorderBreathingEnabled,
                        unpinLeftFocus = appSettings.expUnpinLeftFocus,
                    )
                    Route.AddAccount -> {
                        DisposableEffect(Unit) {
                            vm.clearLoginState()
                            onDispose {
                                stopQrLogin()
                                vm.clearLoginState()
                            }
                        }
                        val localBackupExists = remember(activeRoute) {
                            app.cineark.tv.core.data.backup.BackupManager.defaultBackupFile(this@MainActivity).exists()
                        }
                        val uiProfile = LocalArkUiProfile.current
                        AddAccountScreen(
                            state = state,
                            qrOnly = !hasServers && uiProfile.isTv,
                            qrUrl = qrUrl,
                            onQrStart = { startQrLoginAsync() },
                            onAdd = { name, base, type ->
                                vm.addServer(name, base, type) { resetTo(Route.ServerPicker) }
                            },
                            onLogin = { name, base, type, user, pass ->
                                val cleanBase = base.trim().trimEnd('/')
                                val srv = app.cineark.tv.feature.server.MediaServer(
                                    id = "srv-${System.currentTimeMillis()}",
                                    name = name.ifBlank { cleanBase },
                                    baseUrl = cleanBase,
                                    type = type,
                                )
                                vm.loginServer(srv, user, pass) {
                                    vm.openServer(it)
                                    resetTo(postLoginRoute())
                                }
                            },
                            onLoginWithTypeMode = { name, base, explicitType, user, pass ->
                                val cleanBase = base.trim().trimEnd('/')
                                val srv = app.cineark.tv.feature.server.MediaServer(
                                    id = "srv-${System.currentTimeMillis()}",
                                    name = name.ifBlank { cleanBase },
                                    baseUrl = cleanBase,
                                    type = explicitType ?: app.cineark.tv.core.auth.store.db.ServerType.JELLYFIN,
                                )
                                vm.loginServer(srv, user, pass, autoDetectType = explicitType == null) {
                                    vm.openServer(it)
                                    resetTo(postLoginRoute())
                                }
                            },
                            onRestoreBackup = {
                                vm.restoreBackup {
                                    if (vm.uiState.value.servers.isNotEmpty()) {
                                        resetTo(Route.Dashboard)
                                    }
                                }
                            },
                            onConfirmRestoreData = { data ->
                                vm.applyRestoredBackup(
                                    data = data,
                                    sourceLabel = resolveBackupRestoreSourceLabel(uiProfile),
                                ) {
                                    if (vm.uiState.value.servers.isNotEmpty()) {
                                        resetTo(Route.Dashboard)
                                    }
                                }
                            },
                            localBackupExists = localBackupExists,
                            onDone = { navigateBack(hasServers, state.currentItem != null) },
                            onBack = if (hasServers) {
                                { navigateBack(hasServers, state.currentItem != null) }
                            } else {
                                null
                            },
                        )
                    }
                    Route.Player -> PlayerScreen(
                        session = vm.currentSession.collectAsState().value,
                        controller = vm.controller.collectAsState().value,
                        settingsStore = vm.settingsStore,
                        httpClient = vm.previewHttpClient,
                        episodes = state.episodes,
                        seasons = state.seasons,
                        selectedSeasonId = state.selectedSeasonId,
                        onSelectSeason = { sid -> vm.selectSeason(sid) },
                        onSelectEpisode = { ep -> vm.play(ep) },
                        onSwitchVersion = { ver -> vm.switchPlaybackVersion(ver) },
                        onRetryPlayback = { forceFfmpeg -> vm.retryPlayback(forceFfmpeg) },
                        onCancelAutoNext = { itemId -> vm.setAutoNextSuppressed(itemId) },
                        onMarkIntroStart = { item, pos, dur -> vm.saveManualIntroMark(item, introStartMs = pos, durationMs = dur) },
                        onMarkIntroEnd = { item, pos, dur -> vm.saveManualIntroMark(item, introEndMs = pos, durationMs = dur) },
                        onMarkOutroStart = { item, pos, dur -> vm.saveManualIntroMark(item, outroStartMs = pos, durationMs = dur) },
                        onClearIntroMark = { item, dur -> vm.clearManualIntroMark(item, dur) },
                        onOpenItemDetails = {
                            exitPlayerOnComplete(hasServers, vm.currentSession.value?.item ?: vm.uiState.value.currentItem)
                        },
                        onBack = { navigateBack(hasServers, state.currentItem != null) },
                    )
                    }
                    }
                    // 左侧抽屉点击「其余 N 个 ›」展开的全屏 2:1 媒体库目录网格。
                    val allLibServer = state.allLibrariesGridServer
                    if (allLibServer != null && (activeRoute == Route.Dashboard || activeRoute == Route.Search)) {
                        val rawLibs = state.rawServerLibraries(allLibServer.id)
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .focusProperties {
                                    enter = { if (serverDrawerVisible) FocusRequester.Cancel else FocusRequester.Default }
                                }
                                .focusGroup(),
                        ) {
                            DashboardLibraryDirectoriesGrid(
                                server = allLibServer,
                                views = rawLibs.views,
                                onOpenLibraryView = { srv, view ->
                                    vm.closeAllLibrariesGrid()
                                    openLibraryFromDrawerOrGrid(
                                        srv = srv,
                                        view = view,
                                        hasServers = hasServers,
                                        activeServer = state.activeServer,
                                        activeRoute = activeRoute,
                                    )
                                },
                                onBack = { vm.closeAllLibrariesGrid() },
                                loading = rawLibs.loading,
                                error = rawLibs.error,
                                onRetry = { vm.retryServerLibraries(allLibServer.id) },
                                cardGlowEnabled = appSettings.cardGlowEnabled,
                                cardBorderBreathingEnabled = appSettings.cardBorderBreathingEnabled,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                    // 左滑统一服务器与媒体库抽屉（TV 与手机均从左侧滑出，仅展示已认证服务器）。
                    if (activeRoute == Route.Dashboard || activeRoute == Route.Search) {
                        val drawerServers = remember(state.activeServer, state.servers, state.isolatedAccountMode) {
                            state.personalServers()
                        }
                        ServerLibraryDrawerOverlay(
                            visible = serverDrawerVisible,
                            servers = drawerServers,
                            activeServerId = state.activeServer?.id,
                            librariesForServer = { serverId ->
                                val lib = state.orderedServerLibraries(serverId)
                                DrawerServerLibraries(
                                    views = lib.views,
                                    loading = lib.loading,
                                    error = lib.error,
                                )
                            },
                            onSelectServer = { srv ->
                                serverDrawerVisible = false
                                if (srv.accessToken.isNullOrBlank() || srv.userId.isNullOrBlank()) {
                                    pendingLogin = srv
                                    navigateTo(Route.Login, hasServers)
                                    return@ServerLibraryDrawerOverlay
                                }
                                val active = state.activeServer
                                val sameActive = active != null &&
                                    srv.id == active.id &&
                                    srv.userId == active.userId &&
                                    srv.baseUrl == active.baseUrl &&
                                    srv.accessToken == active.accessToken &&
                                    state.items.isNotEmpty()
                                if (!sameActive) {
                                    vm.openServer(srv)
                                    resetTo(Route.Dashboard, resetScroll = true)
                                    if (dashboardTab != DashboardTab.HOME || appSettings.hideHomeRecommendations) {
                                        dashboardReturnFocus = DashboardReturnFocus(
                                            DASHBOARD_RETURN_TOPBAR_SECTION,
                                            TOPBAR_IDX_ACCOUNT.toString(),
                                            TOPBAR_IDX_ACCOUNT,
                                        )
                                    }
                                } else if (activeRoute != Route.Dashboard) {
                                    dashboardReturnFocus = DashboardReturnFocus(
                                        DASHBOARD_RETURN_TOPBAR_SECTION,
                                        TOPBAR_IDX_ACCOUNT.toString(),
                                        TOPBAR_IDX_ACCOUNT,
                                    )
                                    resetTo(Route.Dashboard, resetScroll = false)
                                }
                            },
                            onSelectRoute = { serverId, routeUrl ->
                                vm.selectServerRoute(serverId, routeUrl)
                            },
                            onOpenLibraryView = { srv, view ->
                                serverDrawerVisible = false
                                openLibraryFromDrawerOrGrid(
                                    srv = srv,
                                    view = view,
                                    hasServers = hasServers,
                                    activeServer = state.activeServer,
                                    activeRoute = activeRoute,
                                )
                            },
                            onOpenAllLibraries = { srv ->
                                serverDrawerVisible = false
                                vm.openAllLibrariesGrid(srv)
                            },
                            onRetryServerLibraries = { serverId ->
                                vm.retryServerLibraries(serverId)
                            },
                            onAddServer = {
                                serverDrawerVisible = false
                                addAccountRoute(hasServers)
                            },
                            onManageAccounts = {
                                serverDrawerVisible = false
                                navigateTo(Route.WhoIsWatching, hasServers)
                            },
                            onDismiss = { serverDrawerVisible = false },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
        if (savedInstanceState == null) {
            val itemId = itemId(intent)
            if (itemId != null) {
                vm.deepLinkOpen(itemId)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val itemId = itemId(intent)
        if (itemId != null) {
            vm.deepLinkOpen(itemId)
        }
    }

    // AndroidX Core 标记了其内部转发实现。这里覆写的是 Activity 公开回调，未消费的键必须交还父类。
    @android.annotation.SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            classifyAndroidKeyEvent(event.keyCode)?.let(::recordInputEvent)
        }
        val nowMs = event.eventTime.takeIf { it > 0L } ?: android.os.SystemClock.uptimeMillis()
        if (GlobalTvLongPressKeyGuard.guard.shouldSwallowKeyEvent(
                keyCode = event.keyCode,
                isKeyDown = event.action == KeyEvent.ACTION_DOWN,
                isKeyUp = event.action == KeyEvent.ACTION_UP,
                repeatCount = event.repeatCount,
                nowMs = nowMs,
            )
        ) {
            if (event.action == KeyEvent.ACTION_UP) keyState.onKey(event.keyCode, false)
            return true
        }
        when (event.action) {
            KeyEvent.ACTION_DOWN -> keyState.onKey(event.keyCode, true)
            KeyEvent.ACTION_UP -> keyState.onKey(event.keyCode, false)
        }
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            val isMouse = ev.pointerCount > 0 && ev.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE
            recordInputEvent(if (isMouse) ArkRawInputEvent.MOUSE_POINTER else ArkRawInputEvent.TOUCH)
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_HOVER_MOVE || ev.actionMasked == MotionEvent.ACTION_SCROLL) {
            val fromMouse = ev.isFromSource(InputDevice.SOURCE_MOUSE) ||
                (ev.pointerCount > 0 && ev.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE)
            if (fromMouse) {
                recordInputEvent(ArkRawInputEvent.MOUSE_POINTER)
            }
        }
        return super.dispatchGenericMotionEvent(ev)
    }

    override fun onResume() {
        super.onResume()
        applyNonTvSystemBars(hideNavigationBar = isCurrentlyOnPlayerRoute())
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            applyNonTvSystemBars(hideNavigationBar = isCurrentlyOnPlayerRoute())
        } else {
            keyState.clear()
            GlobalTvLongPressKeyGuard.guard.clear()
        }
        vm.onWindowFocus(hasFocus)
    }

    override fun onStop() {
        super.onStop()
        vm.onActivityStop()
    }

    override fun onDestroy() {
        super.onDestroy()
        qrLoginStartSeq.incrementAndGet()
        qrLoginExecutor.shutdownNow()
        qrLoginServer.shutdown()
    }

    companion object {
        @JvmField val K: Int = 0
        private val RAW_UUID_REGEX = Regex("^[0-9a-fA-F]{32}$|^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")

        /** 登录成功后的默认落地页：进入首页 Dashboard，避免空会话进入播放页或旧版纯列表。 */
        internal fun postLoginRoute(): Route = Route.Dashboard

        /** 根据设置项「启动页面」（首页推荐 / 谁在看 / 收藏）解析冷启动首屏路由。 */
        internal fun startupRoute(startupPage: String): Route = when (startupPage.trim()) {
            "谁在看" -> Route.WhoIsWatching
            else -> Route.Dashboard
        }

        /** 根据设置项「启动页面」解析 Dashboard 初始标签（收藏 vs 首页）。 */
        internal fun startupDashboardTab(startupPage: String): DashboardTab = when (startupPage.trim()) {
            "收藏" -> DashboardTab.FAVORITES
            else -> DashboardTab.HOME
        }

        /** 谁在看账号显示名：优先登录用户名，忽略 Emby/Jellyfin 原始 UUID，兜底清洗后的服务器名/主机名。 */
        internal fun displayUserName(server: app.cineark.tv.feature.server.MediaServer): String {
            server.username?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
            server.userId?.trim()?.takeIf { it.isNotEmpty() && !RAW_UUID_REGEX.matches(it) }?.let { return it }
            val fallback = server.name.ifBlank { server.baseUrl }.trim()
            return fallback
                .removePrefix("https://")
                .removePrefix("http://")
                .substringBefore('/')
                .substringBefore(':')
                .ifBlank { fallback }
        }

        /** 从 Intent 提取 itemId：优先取 extra "cineark.tv.itemId"，其次取 data query 参数 "itemId"。 */
        fun itemId(intent: Intent?): String? {
            if (intent == null) return null
            intent.getStringExtra("cineark.tv.itemId")?.takeIf { it.isNotBlank() }?.let { return it }
            return intent.data?.getQueryParameter("itemId")?.takeIf { it.isNotBlank() }
        }
    }

    internal data class NavState(
        val current: Route? = null,
        val backStack: List<Route> = emptyList(),
    ) {
        fun active(hasServers: Boolean, defaultHomeRoute: Route = Route.Dashboard): Route =
            current ?: if (hasServers) defaultHomeRoute else Route.AddAccount

        fun push(
            target: Route,
            hasServers: Boolean,
            defaultHomeRoute: Route = Route.Dashboard,
            allowSameRoute: Boolean = false,
        ): NavState {
            val from = active(hasServers, defaultHomeRoute)
            if (from == target && !allowSameRoute) return copy(current = target)
            val nextStack = if (!allowSameRoute && backStack.lastOrNull() == from) backStack else backStack + from
            return NavState(current = target, backStack = nextStack)
        }

        fun reset(target: Route): NavState = NavState(current = target, backStack = emptyList())

        fun canHandleBack(hasServers: Boolean): Boolean {
            if (backStack.isNotEmpty()) return true
            val cur = active(hasServers)
            return cur != Route.Dashboard && !(cur == Route.AddAccount && !hasServers)
        }

        fun pop(hasServers: Boolean, hasCurrentItem: Boolean): NavState {
            if (backStack.isNotEmpty()) {
                return NavState(current = backStack.last(), backStack = backStack.dropLast(1))
            }
            val fallback = when (active(hasServers)) {
                Route.Player -> if (hasCurrentItem) Route.Details else if (hasServers) Route.Dashboard else Route.AddAccount
                Route.Login -> if (hasServers) Route.ServerPicker else Route.AddAccount
                Route.AddAccount -> if (hasServers) Route.WhoIsWatching else Route.AddAccount
                Route.Details, Route.PersonDetails, Route.Search, Route.Library,
                Route.Settings, Route.ServerPicker, Route.WhoIsWatching, Route.Dashboard ->
                    if (hasServers) Route.Dashboard else Route.AddAccount
            }
            return NavState(current = fallback, backStack = emptyList())
        }

        /** 播放结束后退出回详情页：已在返回栈顶时直接 pop；深链直达时回落到详情页（若无条目则走默认 pop）。 */
        fun exitPlayerToDetails(hasServers: Boolean, hasCurrentItem: Boolean): NavState {
            if (active(hasServers) != Route.Player) return this
            if (backStack.lastOrNull() == Route.Details) {
                return pop(hasServers, hasCurrentItem)
            }
            return if (hasCurrentItem) {
                NavState(current = Route.Details, backStack = backStack)
            } else {
                pop(hasServers, hasCurrentItem)
            }
        }
    }

    internal sealed interface Route {
        data object ServerPicker : Route
        data object Dashboard : Route
        data object AddAccount : Route
        data object Login : Route
        data object Search : Route
        data object Settings : Route
        data object Library : Route
        data object Details : Route
        data object PersonDetails : Route
        data object Player : Route
        data object WhoIsWatching : Route
    }
}

