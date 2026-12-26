package app.cineark.tv.feature.home

import android.app.Application
import app.cineark.tv.core.auth.AccountIconCatalogRepository
import app.cineark.tv.core.auth.model.AccountAvatar
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.data.home.HomeChartsRepository
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.metadata.AggregatedMetadata
import app.cineark.tv.feature.metadata.MetadataRepository
import app.cineark.tv.feature.metadata.providers.ExternalVideoProvider
import app.cineark.tv.feature.server.HomeLibrarySection
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.ServerRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import app.cineark.tv.feature.account.AccountAndRouteCoordinator
import app.cineark.tv.feature.state.MainUiState

/**
 * 首页、公共榜单、Hero 预告片与服务器账号管理门面。
 * 具体职责委托给 [HomeFeedCoordinator]、[HeroTrailerCoordinator] 与 [AccountAndRouteCoordinator]。
 */
internal class HomeAndAccountCoordinator(
    appContext: Application,
    serverRepository: () -> ServerRepository,
    accountIconCatalogRepository: () -> AccountIconCatalogRepository,
    homeChartsRepository: () -> HomeChartsRepository,
    metadataRepository: () -> MetadataRepository,
    externalVideoProvider: () -> ExternalVideoProvider,
    private val settingsState: () -> AppSettingsStore.Settings,
    private val scope: CoroutineScope,
    private val readState: () -> MainUiState,
    private val updateState: ((MainUiState) -> MainUiState) -> Unit,
    currentEpoch: () -> Long,
    onReloadServerHome: (MediaServer?) -> Unit,
    reportError: (String, Throwable) -> String,
    clockMs: () -> Long = { System.currentTimeMillis() },
    onServerRemoved: (MediaServer) -> Unit = {},
    sectionRetryDelayMs: Long = 3_200L,
) {
    private val heroCoordinator = HeroTrailerCoordinator(
        serverRepository = serverRepository,
        metadataRepository = metadataRepository,
        externalVideoProvider = externalVideoProvider,
        settingsState = settingsState,
        scope = scope,
        readState = readState,
        currentEpoch = currentEpoch,
        clockMs = clockMs,
    )

    private val homeFeedCoordinator = HomeFeedCoordinator(
        appContext = appContext,
        serverRepository = serverRepository,
        homeChartsRepository = homeChartsRepository,
        settingsState = settingsState,
        scope = scope,
        readState = readState,
        updateState = updateState,
        currentEpoch = currentEpoch,
        reportError = reportError,
        clockMs = clockMs,
        sectionRetryDelayMs = sectionRetryDelayMs,
        onHeroItemFocused = heroCoordinator::onHeroItemFocused,
        onClearHeroPresentation = heroCoordinator::clearPresentation,
        onCancelHeroJob = heroCoordinator::cancelFocusJob,
    )

    private val accountCoordinator = AccountAndRouteCoordinator(
        appContext = appContext,
        serverRepository = serverRepository,
        accountIconCatalogRepository = accountIconCatalogRepository,
        scope = scope,
        readState = readState,
        updateState = updateState,
        onReloadServerHome = onReloadServerHome,
        reportError = reportError,
        clockMs = clockMs,
        onServerRemoved = onServerRemoved,
        onRemoveHomeCacheTimestamp = homeFeedCoordinator::removeServerCacheTimestamp,
    )

    val heroMetadata: StateFlow<AggregatedMetadata?> get() = heroCoordinator.heroMetadata
    val heroTrailerUrl: StateFlow<String?> get() = heroCoordinator.heroTrailerUrl

    fun recordHomeCacheTimestamp(server: MediaServer, cachedAtMs: Long) =
        homeFeedCoordinator.recordHomeCacheTimestamp(server, cachedAtMs)
    fun cancelHomeLoad() = homeFeedCoordinator.cancelHomeLoad()
    fun cancelHomeLoadForPlayback() = homeFeedCoordinator.cancelHomeLoadForPlayback()
    fun resumeInterruptedHomeLoadIfNeeded(server: MediaServer?, epoch: Long): Boolean =
        homeFeedCoordinator.resumeInterruptedHomeLoadIfNeeded(server, epoch)
    fun clearLoginState() = accountCoordinator.clearLoginState()

    fun onAccountSwitched() {
        homeFeedCoordinator.onAccountSwitched()
        heroCoordinator.onAccountSwitched()
    }

    fun cancelBackgroundCacheWrites() {
        homeFeedCoordinator.cancelBackgroundCacheWrites()
        heroCoordinator.cancelFocusJob()
    }

    fun clearMemoryCaches() {
        homeFeedCoordinator.clearMemoryCaches()
        heroCoordinator.clearMemoryCaches()
        accountCoordinator.clearMemoryCaches()
    }

    /** 监听设置项变动（隐藏首页推荐、首页推荐过滤、首页影视榜单、TMDB Key、元数据语言、评分源）实时联动。 */
    fun startSettingsObserver(settingsFlow: StateFlow<AppSettingsStore.Settings>) {
        scope.launch {
            val initial = settingsFlow.value
            var lastRecFilter = initial.homeRecFilter
            var lastHideHero = initial.hideHomeRecommendations
            var lastChartsKey = Triple(initial.homeRankings, initial.tmdbApiKey.trim(), initial.preferredMetadataLang)
            var lastRatingSources = initial.ratingSources
            var lastIsolatedMode = initial.isolatedAccountMode
            settingsFlow.collect { st ->
                if (st.isolatedAccountMode != lastIsolatedMode) {
                    lastIsolatedMode = st.isolatedAccountMode
                    updateState { cur ->
                        if (st.isolatedAccountMode) {
                            val activeId = cur.activeServer?.id
                            cur.copy(
                                isolatedAccountMode = true,
                                personal = cur.personal.copy(
                                    historyByServer = if (activeId != null) cur.personal.historyByServer.filterKeys { it == activeId } else emptyMap(),
                                    favoritesByServer = if (activeId != null) cur.personal.favoritesByServer.filterKeys { it == activeId } else emptyMap(),
                                ),
                                personalExpandedGrid = cur.personalExpandedGrid?.takeIf { it.server.id == activeId },
                                crossServerSearchGroups = if (activeId != null) cur.crossServerSearchGroups.filter { it.server.id == activeId } else emptyList(),
                                crossServerVersions = if (activeId != null) cur.crossServerVersions.filter { it.server.id == activeId } else emptyList(),
                            )
                        } else {
                            cur.copy(isolatedAccountMode = false)
                        }
                    }
                }
                val ratingSourcesChanged = st.ratingSources != lastRatingSources
                if (ratingSourcesChanged) {
                    lastRatingSources = st.ratingSources
                    heroCoordinator.onRatingSourcesChanged()
                }
                val filterChanged = st.homeRecFilter != lastRecFilter
                val hideChanged = st.hideHomeRecommendations != lastHideHero
                if (filterChanged || hideChanged) {
                    lastRecFilter = st.homeRecFilter
                    lastHideHero = st.hideHomeRecommendations
                    val curState = readState()
                    val pool = curState.items
                    if (pool.isNotEmpty()) {
                        val nextHero = buildDailyHeroItems(pool, st.homeRecFilter, curState.librarySections)
                        updateState { it.copy(heroItems = nextHero) }
                        if (st.hideHomeRecommendations) {
                            heroCoordinator.cancelFocusJob()
                            heroCoordinator.clearTrailerUrl()
                        } else if (filterChanged || heroMetadata.value == null) {
                            nextHero.firstOrNull()?.let { onHeroItemFocused(it) }
                        }
                    }
                }
                val chartsKey = Triple(st.homeRankings, st.tmdbApiKey.trim(), st.preferredMetadataLang)
                if (chartsKey != lastChartsKey) {
                    lastChartsKey = chartsKey
                    if (!st.homeRankings) {
                        homeFeedCoordinator.cancelChartsJob()
                        updateState { it.copy(homeCharts = emptyList()) }
                    } else {
                        loadHomeCharts(forceRefresh = true)
                    }
                }
            }
        }
    }


    fun loadHomeCharts(forceRefresh: Boolean = false) = homeFeedCoordinator.loadHomeCharts(forceRefresh)
    suspend fun syncAllAccountProfiles(servers: List<MediaServer>, forceRefresh: Boolean = false) =
        accountCoordinator.syncAllAccountProfiles(servers, forceRefresh)
    fun refreshAccountProfiles(forceRefresh: Boolean = false) = accountCoordinator.refreshAccountProfiles(forceRefresh)
    fun startHomeLoad(server: MediaServer, skipCacheRead: Boolean, epoch: Long, silentLoading: Boolean = false) =
        homeFeedCoordinator.startHomeLoad(server, skipCacheRead, epoch, silentLoading)
    fun enrichResumeRatings(resume: List<LibraryItem>, poolItems: List<LibraryItem>, sections: List<HomeLibrarySection>): List<LibraryItem> =
        homeFeedCoordinator.enrichResumeRatings(resume, poolItems, sections)
    suspend fun refreshResumeFromServer(server: MediaServer) = homeFeedCoordinator.refreshResumeFromServer(server)
    fun removeServer(server: MediaServer) = accountCoordinator.removeServer(server)
    fun loadAccountIconCatalog(forceRefresh: Boolean = false) = accountCoordinator.loadAccountIconCatalog(forceRefresh)
    fun updateAccountProfile(
        serverId: String,
        displayName: String,
        username: String,
        avatarOverride: AccountAvatar? = null,
        updateAvatar: Boolean = false,
    ) = accountCoordinator.updateAccountProfile(serverId, displayName, username, avatarOverride, updateAvatar)
    fun clearRouteError() = accountCoordinator.clearRouteError()
    fun updateAccountRoute(serverId: String, newBaseUrl: String) = accountCoordinator.updateAccountRoute(serverId, newBaseUrl)
    fun addServerRoute(serverId: String, routeName: String, routeUrl: String) = accountCoordinator.addServerRoute(serverId, routeName, routeUrl)
    fun selectServerRoute(serverId: String, routeUrl: String?) = accountCoordinator.selectServerRoute(serverId, routeUrl)
    fun updateServerRoute(serverId: String, routeId: String, routeName: String, routeUrl: String) =
        accountCoordinator.updateServerRoute(serverId, routeId, routeName, routeUrl)
    fun deleteServerRoute(serverId: String, routeId: String) = accountCoordinator.deleteServerRoute(serverId, routeId)
    fun promoteAccount(serverId: String) = accountCoordinator.promoteAccount(serverId)
    fun addServer(name: String, baseUrl: String, type: ServerType, onDone: () -> Unit = {}) =
        accountCoordinator.addServer(name, baseUrl, type, onDone)
    fun loginServer(
        server: MediaServer,
        username: String,
        password: String,
        autoDetectType: Boolean = true,
        onDone: (MediaServer) -> Unit = {},
    ) = accountCoordinator.loginServer(server, username, password, autoDetectType, onDone)
    fun buildDailyHeroItems(
        pool: List<LibraryItem>,
        filter: String = settingsState().homeRecFilter,
        sections: List<HomeLibrarySection> = readState().librarySections,
    ): List<LibraryItem> = homeFeedCoordinator.buildDailyHeroItems(pool, filter, sections)
    fun onHeroItemFocused(item: LibraryItem, forceRefresh: Boolean = false) =
        heroCoordinator.onHeroItemFocused(item, forceRefresh)
    fun onHeroTrailerPlaybackError(failedUrl: String) = heroCoordinator.onHeroTrailerPlaybackError(failedUrl)
}
