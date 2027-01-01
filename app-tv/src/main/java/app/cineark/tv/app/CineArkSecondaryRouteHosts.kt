package app.cineark.tv.app

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.data.backup.BackupManager
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.feature.account.AddAccountScreen
import app.cineark.tv.feature.account.LoginScreen
import app.cineark.tv.feature.account.ServerPickerScreen
import app.cineark.tv.feature.account.WatchAccount
import app.cineark.tv.feature.account.WhoIsWatchingScreen
import app.cineark.tv.feature.details.MediaDetailsScreen
import app.cineark.tv.feature.details.PersonDetailsScreen
import app.cineark.tv.feature.home.TvLibraryLayoutServerOption
import app.cineark.tv.feature.main.MainViewModel
import app.cineark.tv.feature.player.PlayerScreen
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.settings.SettingsScreenV2
import app.cineark.tv.feature.settings.TvSettings
import app.cineark.tv.feature.settings.resolveBackupRestoreSourceLabel
import app.cineark.tv.feature.state.AccountUiState
import app.cineark.tv.feature.state.personalServers
import app.cineark.tv.feature.state.rawServerLibraries

@Composable
internal fun DetailsRouteHost(
    accountState: AccountUiState,
    appSettings: AppSettingsStore.Settings,
    tvSettings: TvSettings,
    hasServers: Boolean,
    vm: MainViewModel,
    nav: AppNavigationController,
    onStartExternalIntent: (Intent) -> Unit,
) {
    val detailsState by vm.detailsState.collectAsStateWithLifecycle()
    val personalState by vm.personalState.collectAsStateWithLifecycle()
    MediaDetailsScreen(
        detailsState = detailsState,
        servers = accountState.servers,
        activeServer = accountState.activeServer,
        favorites = personalState.favorites,
        loading = detailsState.loading,
        onPlay = { ver, audio -> vm.play(detailsState.currentItem ?: return@MediaDetailsScreen, ver, audio); nav.navigateTo(Route.Player, hasServers) },
        onPlayFromStart = { ver, audio -> vm.play(detailsState.currentItem ?: return@MediaDetailsScreen, ver, audio, startFromBeginning = true); nav.navigateTo(Route.Player, hasServers) },
        onBack = { nav.navigateBack(hasServers, detailsState.currentItem != null) },
        onLoadExternal = { vm.loadExternalVideos() },
        onPlayExternal = { url -> vm.playExternal(url); nav.navigateTo(Route.Player, hasServers) },
        onToggleFavorite = { vm.toggleFavorite() },
        onTogglePlayed = { vm.togglePlayed() },
        onConsumeNotice = { tick -> vm.consumeDetailsNotice(tick) },
        onPlayVersion = { ver -> vm.play(detailsState.currentItem ?: return@MediaDetailsScreen, ver); nav.navigateTo(Route.Player, hasServers) },
        onTrailerClick = { trailer ->
            val url = when {
                trailer.key.startsWith("http://") || trailer.key.startsWith("https://") -> trailer.key
                else -> "https://www.youtube.com/watch?v=${trailer.key}"
            }
            runCatching { onStartExternalIntent(Intent(Intent.ACTION_VIEW, url.toUri())) }
        },
        appSettings = appSettings,
        onFetchSeasons = { seriesId -> vm.loadSeasons(seriesId) },
        onSelectSeason = { seasonId -> vm.selectSeason(seasonId) },
        onPlayEpisode = { ep -> vm.play(ep); nav.navigateTo(Route.Player, hasServers) },
        onPlayEpisodeFromStart = { ep -> vm.play(ep, startFromBeginning = true); nav.navigateTo(Route.Player, hasServers) },
        onPlayEpisodeVersion = { ep, ver -> vm.play(ep, ver); nav.navigateTo(Route.Player, hasServers) },
        onPlayEpisodeWithOptions = { ep, ver, audio, fromStart ->
            vm.play(ep, ver, audio, startFromBeginning = fromStart)
            nav.navigateTo(Route.Player, hasServers)
        },
        onToggleEpisodeFavorite = { ep -> vm.toggleItemFavorite(ep) },
        onToggleEpisodePlayed = { ep -> vm.toggleItemPlayed(ep) },
        onPersonClick = { member -> nav.openPerson(hasServers, member) },
        onSearchCrossServerVersions = { vm.searchCrossServerVersions() },
        onPlayCrossServerCandidate = { cand -> vm.playCrossServerCandidate(cand); nav.navigateTo(Route.Player, hasServers) },
        onSimilarClick = { sim -> nav.openDetails(hasServers, allowSameRoute = true) { vm.openSimilarItem(sim) } },
        detailsTrailerUrlFlow = vm.detailsTrailerUrl,
        detailsTrailerUrlsFlow = vm.detailsTrailerUrls,
        onRequestDetailsTrailer = { vm.requestDetailsTrailer() },
        onDetailsTrailerError = { url -> vm.onDetailsTrailerPlaybackError(url) },
        returnFocus = nav.detailsReturnFocus,
        onSaveReturnFocus = { nav.detailsReturnFocus = it },
        onReturnFocusConsumed = { nav.detailsReturnFocus = null },
        showCardWatchIndicators = appSettings.showCardWatchIndicators,
        showCardRatings = appSettings.showCardRatings,
        ratingSources = appSettings.ratingSources,
        cardGlowEnabled = tvSettings.cardGlowEnabled,
        cardBorderBreathingEnabled = tvSettings.cardBorderBreathingEnabled,
        unpinLeftFocus = tvSettings.expUnpinLeftFocus,
        autoPlayHeroTrailer = tvSettings.autoPlayHeroTrailer,
    )
}

@Composable
internal fun PersonDetailsRouteHost(
    appSettings: AppSettingsStore.Settings,
    tvSettings: TvSettings,
    hasServers: Boolean,
    vm: MainViewModel,
    nav: AppNavigationController,
) {
    val detailsState by vm.detailsState.collectAsStateWithLifecycle()
    PersonDetailsScreen(
        personState = detailsState.personDetails,
        onItemClick = { item ->
            nav.openDetails(hasServers, allowSameRoute = true) {
                vm.openItemOnServer(detailsState.personDetails?.server, item, fromCrossServer = false)
            }
        },
        onChartWorkClick = { work -> nav.openDetails(hasServers, allowSameRoute = true) { vm.openChartWork(work) } },
        onBack = { nav.navigateBack(hasServers, detailsState.currentItem != null) },
        showCardWatchIndicators = appSettings.showCardWatchIndicators,
        showCardRatings = appSettings.showCardRatings,
        cardGlowEnabled = tvSettings.cardGlowEnabled,
        cardBorderBreathingEnabled = tvSettings.cardBorderBreathingEnabled,
        unpinLeftFocus = tvSettings.expUnpinLeftFocus,
        returnFocus = nav.personReturnFocus,
        onSaveReturnFocus = { nav.personReturnFocus = it },
        onReturnFocusConsumed = { nav.personReturnFocus = null },
    )
}

@Composable
internal fun PlayerRouteHost(
    hasServers: Boolean,
    vm: MainViewModel,
    nav: AppNavigationController,
) {
    val detailsState by vm.detailsState.collectAsStateWithLifecycle()
    val session by vm.currentSession.collectAsState()
    val controller by vm.controller.collectAsState()
    val exitToDetails: () -> Unit = {
        val sessionItem = vm.currentSession.value?.item
        val targetItem = if (sessionItem != null && sessionItem.id != "ext") {
            sessionItem
        } else {
            vm.detailsState.value.currentItem
        }
        if (sessionItem?.id == "ext") {
            nav.navigateBack(hasServers, detailsState.currentItem != null)
        } else {
            nav.exitPlayerOnComplete(hasServers, targetItem)
        }
    }
    PlayerScreen(
        session = session,
        controller = controller,
        settingsStore = vm.settingsStore,
        httpClient = vm.previewHttpClient,
        episodes = detailsState.episodes,
        seasons = detailsState.seasons,
        selectedSeasonId = detailsState.selectedSeasonId,
        onSelectSeason = { sid -> vm.selectSeason(sid) },
        onSelectEpisode = { ep -> vm.play(ep) },
        onSwitchVersion = { ver -> vm.switchPlaybackVersion(ver) },
        onRetryPlayback = { forceFfmpeg -> vm.retryPlayback(forceFfmpeg) },
        onCancelAutoNext = { itemId -> vm.setAutoNextSuppressed(itemId) },
        onMarkIntroStart = { item, pos, dur -> vm.saveManualIntroMark(item, introStartMs = pos, durationMs = dur) },
        onMarkIntroEnd = { item, pos, dur -> vm.saveManualIntroMark(item, introEndMs = pos, durationMs = dur) },
        onMarkOutroStart = { item, pos, dur -> vm.saveManualIntroMark(item, outroStartMs = pos, durationMs = dur) },
        onClearIntroMark = { item, dur -> vm.clearManualIntroMark(item, dur) },
        onOpenItemDetails = exitToDetails,
        onBack = { nav.navigateBack(hasServers, detailsState.currentItem != null) },
    )
}

@Composable
internal fun SettingsRouteHost(
    context: Context,
    activeRoute: Route,
    accountState: AccountUiState,
    hasServers: Boolean,
    vm: MainViewModel,
    nav: AppNavigationController,
) {
    val maintenanceState by vm.maintenanceState.collectAsStateWithLifecycle()
    val homeState by vm.homeState.collectAsStateWithLifecycle()
    val personalState by vm.personalState.collectAsStateWithLifecycle()
    val localBackupExists = remember(activeRoute, maintenanceState.backupStatus) {
        BackupManager.defaultBackupFile(context).exists()
    }
    val settingsUiProfile = LocalArkUiProfile.current
    val layoutServers = remember(accountState.activeServer, accountState.servers, accountState.isolatedAccountMode) {
        accountState.personalServers()
    }
    val layoutServerOptions = remember(layoutServers, accountState, personalState, homeState.libraryViews) {
        layoutServers.map { srv ->
            TvLibraryLayoutServerOption(
                serverId = srv.id,
                serverName = srv.name,
                views = rawServerLibraries(srv.id, accountState, personalState, homeState.libraryViews).views,
            )
        }
    }
    LaunchedEffect(Unit) { vm.refreshCacheStatus() }
    SettingsScreenV2(
        onBack = { nav.navigateBack(hasServers, vm.detailsState.value.currentItem != null) },
        store = vm.settingsStore,
        updateStatus = maintenanceState.updateStatus,
        onCheckUpdate = { vm.checkUpdate() },
        cacheStatus = maintenanceState.cacheStatus,
        onClearCache = { vm.clearMediaCache() },
        tmdbStatus = maintenanceState.tmdbTestStatus,
        onTestTmdb = { vm.testTmdbConnection() },
        backupStatus = maintenanceState.backupStatus,
        onExportBackup = { vm.exportBackup() },
        onRestoreBackup = { vm.restoreBackup() },
        onProvideExportSnapshot = { vm.exportBackupSnapshotJson() },
        onConfirmRestoreData = { data ->
            vm.applyRestoredBackup(data = data, sourceLabel = resolveBackupRestoreSourceLabel(settingsUiProfile))
        },
        localBackupExists = localBackupExists,
        libraryViews = homeState.libraryViews,
        activeAccountLabel = accountState.activeServer?.let { displayUserName(it) },
        activeServerLabel = accountState.activeServer?.name,
        activeServerId = accountState.activeServer?.id,
        libraryLayoutServerOptions = layoutServerOptions,
    )
}

@Composable
internal fun ServerPickerRouteHost(
    accountState: AccountUiState,
    hasServers: Boolean,
    vm: MainViewModel,
    nav: AppNavigationController,
) {
    val discovered by vm.discovered.collectAsState()
    ServerPickerScreen(
        servers = accountState.servers,
        discovered = discovered,
        onServerPicked = { server -> vm.openServer(server); nav.resetTo(Route.Dashboard, resetScroll = true) },
        onDiscoveredPicked = { server -> nav.pendingLogin = server; nav.navigateTo(Route.Login, hasServers) },
        onAddServer = { nav.addAccountRoute(hasServers) },
        onOpenSettings = { nav.navigateTo(Route.Settings, hasServers) },
        returnFocusKey = nav.serverPickerReturnKey,
        onSaveReturnFocusKey = { nav.serverPickerReturnKey = it },
        onReturnFocusConsumed = { nav.serverPickerReturnKey = null },
    )
}

@Composable
internal fun LoginRouteHost(
    accountState: AccountUiState,
    hasServers: Boolean,
    vm: MainViewModel,
    nav: AppNavigationController,
) {
    val srv = nav.pendingLogin
    if (srv == null) {
        LaunchedEffect(hasServers) {
            nav.navigateBack(hasServers, vm.detailsState.value.currentItem != null)
        }
        return
    } else {
        DisposableEffect(srv.id) {
            vm.clearLoginState()
            onDispose { vm.clearLoginState() }
        }
        LoginScreen(
            server = srv,
            loginLoading = accountState.loginLoading,
            loginError = accountState.loginError,
            onLogin = { u, p ->
                vm.loginServer(srv, u, p) { logged ->
                    nav.pendingLogin = null
                    vm.openServer(logged)
                    nav.resetTo(postLoginRoute())
                }
            },
            onLoginWithCleartext = { u, p, allowHttp ->
                vm.loginServer(srv.copy(allowInsecureHttp = allowHttp), u, p) { logged ->
                    nav.pendingLogin = null
                    vm.openServer(logged)
                    nav.resetTo(postLoginRoute())
                }
            },
            onBack = { nav.navigateBack(hasServers, vm.detailsState.value.currentItem != null) },
        )
    }
}

@Composable
internal fun WhoIsWatchingRouteHost(
    accountState: AccountUiState,
    hasServers: Boolean,
    vm: MainViewModel,
    nav: AppNavigationController,
) {
    val homeState by vm.homeState.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.refreshAccountProfiles() }
    val accounts = accountState.servers.map { srv ->
        WatchAccount(
            id = srv.id, userName = displayUserName(srv), serverName = srv.name,
            avatarUrl = srv.avatarUrl, defaultAvatarUrl = srv.defaultAvatarUrl,
            avatarOverride = srv.avatarOverride, serverType = srv.type,
            baseUrl = srv.baseUrl, defaultBaseUrl = srv.defaultBaseUrl,
            routes = srv.routes, selectedRouteUrl = srv.selectedRouteUrl,
            allowInsecureHttp = srv.allowInsecureHttp,
            lastWatchedAtMs = accountState.serverLastWatchedMs[srv.id],
        )
    }
    val hasAccountOverlay = nav.menuAccount != null || nav.editingProfileAccount != null || nav.editingRouteAccount != null
    WhoIsWatchingScreen(
        accounts = accounts,
        onAccountChosen = { account ->
            val srv = accountState.servers.firstOrNull { it.id == account.id }
            val active = accountState.activeServer
            val sameActive = srv != null && active != null &&
                srv.id == active.id && srv.userId == active.userId &&
                srv.baseUrl == active.baseUrl && srv.accessToken == active.accessToken &&
                homeState.items.isNotEmpty()
            if (srv != null && !sameActive) {
                vm.openServer(srv); nav.resetTo(Route.Dashboard, resetScroll = true)
            } else if (nav.navState.backStack.isNotEmpty()) {
                nav.navigateBack(hasServers, vm.detailsState.value.currentItem != null)
            } else {
                nav.resetTo(Route.Dashboard, resetScroll = false)
            }
        },
        onAddAccount = { nav.addAccountRoute(hasServers) },
        onAccountLongPress = { account -> nav.menuAccount = account },
        hasOverlay = hasAccountOverlay,
        returnFocusKey = nav.whoIsWatchingReturnKey,
        onSaveReturnFocusKey = { nav.whoIsWatchingReturnKey = it },
        onReturnFocusConsumed = { nav.whoIsWatchingReturnKey = null },
    )
    CineArkAccountOverlaysHost(accounts, accountState, vm, nav, hasServers)
}

@Composable
internal fun AddAccountRouteHost(
    context: Context,
    activeRoute: Route,
    accountState: AccountUiState,
    hasServers: Boolean,
    vm: MainViewModel,
    nav: AppNavigationController,
) {
    val uiProfile = LocalArkUiProfile.current
    DisposableEffect(vm) {
        vm.clearLoginState()
        onDispose { vm.clearLoginState() }
    }
    val localBackupExists = remember(activeRoute) { BackupManager.defaultBackupFile(context).exists() }
    AddAccountScreen(
        loginLoading = accountState.loginLoading,
        loginError = accountState.loginError,
        qrUrl = rememberLoginUrl(context, vm, nav),
        onAdd = { name, base, type -> vm.addServer(name, base, type) { nav.resetTo(Route.ServerPicker) } },
        onLogin = { name, base, type, user, pass ->
            val cleanBase = base.trim().trimEnd('/')
            val srv = MediaServer("srv-${System.currentTimeMillis()}", name.ifBlank { cleanBase }, cleanBase, type = type)
            vm.loginServer(srv, user, pass) { vm.openServer(it); nav.resetTo(postLoginRoute()) }
        },
        onLoginWithTypeMode = { name, base, explicitType, user, pass ->
            val cleanBase = base.trim().trimEnd('/')
            val srv = MediaServer("srv-${System.currentTimeMillis()}", name.ifBlank { cleanBase }, cleanBase, type = explicitType ?: ServerType.JELLYFIN)
            vm.loginServer(srv, user, pass, autoDetectType = explicitType == null) { vm.openServer(it); nav.resetTo(postLoginRoute()) }
        },
        onRestoreBackup = {
            vm.restoreBackup { if (vm.accountState.value.servers.isNotEmpty()) nav.resetTo(Route.Dashboard) }
        },
        onConfirmRestoreData = { data ->
            vm.applyRestoredBackup(data = data, sourceLabel = resolveBackupRestoreSourceLabel(uiProfile)) {
                if (vm.accountState.value.servers.isNotEmpty()) nav.resetTo(Route.Dashboard)
            }
        },
        localBackupExists = localBackupExists,
        onDone = { nav.navigateBack(hasServers, vm.detailsState.value.currentItem != null) },
        onBack = if (hasServers) { { nav.navigateBack(hasServers, vm.detailsState.value.currentItem != null) } } else null,
    )
}
