package app.cineark.tv.feature.main

import android.app.Application
import app.cineark.tv.core.auth.ActiveAccountStore
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.feature.server.CachedHome
import app.cineark.tv.feature.server.LibraryCache
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.ServerRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import app.cineark.tv.feature.home.HomeAndAccountCoordinator
import app.cineark.tv.feature.server.cacheScope
import app.cineark.tv.feature.server.filterAndSortResumeItems
import app.cineark.tv.feature.server.filterNextUpItems
import app.cineark.tv.feature.home.isFreshFor
import app.cineark.tv.feature.state.StartupSessionSnapshot

internal fun hasRenderableStartupHomeCache(cached: CachedHome?): Boolean =
    cached != null && (cached.items.isNotEmpty() || cached.librarySections.isNotEmpty())

/**
 * 冷启动会话加载器：负责历史搜索回填、账号残留清理、离线进度重放及单次 IO 原子首屏缓存落定。
 */
internal class StartupSessionLoader(
    private val appContext: Application,
    private val serverRepository: () -> ServerRepository,
    private val activeAccountStore: () -> ActiveAccountStore,
    private val settingsState: () -> AppSettingsStore.Settings,
    private val scope: CoroutineScope,
    private val currentHomeEpoch: () -> Long,
    private val applyStartupSnapshot: (StartupSessionSnapshot) -> Unit,
    private val hydrateSearchHistory: suspend () -> Unit,
    private val finishAccountCleanup: suspend () -> Unit,
    private val readRecentLibraryViewIds: (Set<String>) -> Map<String, List<String>>,
    private val homeCoordinator: HomeAndAccountCoordinator,
    private val maintenanceCoordinator: AppMaintenanceCoordinator,
    private val onLoadServerHome: (MediaServer?, Boolean) -> Unit,
) {
    private data class StartupSeed(
        val servers: List<MediaServer>,
        val selected: MediaServer?,
        val cached: CachedHome?,
        val recentViews: Map<String, List<String>>,
    )

    fun start() {
        scope.launch(Dispatchers.IO) {
            finishAccountCleanup()
            val sync = serverRepository().progressSync
            if (!sync.replayPending()) sync.scheduleRetry()
        }
        scope.launch {
            val startupEpoch = currentHomeEpoch()
            val (servers, selected, cached, recentViews) = withContext(Dispatchers.IO) {
                val srvs = serverRepository().servers()
                val picked = ActiveAccountStore.resolveStartupServer(
                    srvs,
                    activeAccountStore().getActiveAccountId(),
                ) { it.id }
                val firstCache = picked?.let { srv ->
                    LibraryCache.read(
                        ctx = appContext,
                        serverId = srv.id,
                        accountScope = srv.cacheScope(),
                        hydrateBaseUrl = srv.baseUrl,
                        hydrateToken = srv.accessToken,
                        isEmby = srv.type == ServerType.EMBY,
                    )
                }
                val recentMap = readRecentLibraryViewIds(srvs.map { it.id }.toSet())
                StartupSeed(srvs, picked, firstCache, recentMap)
            }
            if (startupEpoch != currentHomeEpoch()) return@launch
            val st = settingsState()
            val active = selected
            if (active != null && cached != null && cached.cachedAtMs > 0L) {
                homeCoordinator.recordHomeCacheTimestamp(active, cached.cachedAtMs)
            }
            if (active != null && cached != null && hasRenderableStartupHomeCache(cached)) {
                val cachedHero = homeCoordinator.buildDailyHeroItems(cached.items, st.homeRecFilter, cached.librarySections)
                val cachedResume = filterAndSortResumeItems(cached.resumeItems)
                applyStartupSnapshot(
                    StartupSessionSnapshot(
                        servers = servers,
                        activeServer = active,
                        isolatedAccountMode = st.isolatedAccountMode,
                        items = cached.items,
                        heroItems = cachedHero,
                        resumeItems = cachedResume,
                        nextUpItems = filterNextUpItems(cached.nextUpItems, cachedResume),
                        libraryViews = cached.libraryViews,
                        librarySections = cached.librarySections,
                        recentLibraryViewIds = recentViews,
                        loading = false,
                        clearLibraryViewItems = true,
                    ),
                )
                if (!st.hideHomeRecommendations) {
                    cachedHero.firstOrNull()?.let { homeCoordinator.onHeroItemFocused(it) }
                }
            } else if (active != null) {
                applyStartupSnapshot(
                    StartupSessionSnapshot(
                        servers = servers,
                        activeServer = active,
                        isolatedAccountMode = st.isolatedAccountMode,
                        recentLibraryViewIds = recentViews,
                        loading = true,
                    ),
                )
            } else {
                applyStartupSnapshot(
                    StartupSessionSnapshot(
                        servers = emptyList(),
                        activeServer = null,
                        isolatedAccountMode = st.isolatedAccountMode,
                        recentLibraryViewIds = emptyMap(),
                        loading = false,
                    ),
                )
            }
            launch(Dispatchers.IO) { hydrateSearchHistory() }
            homeCoordinator.refreshAccountProfiles()
            if (st.homeRankings) {
                homeCoordinator.loadHomeCharts()
            }
            if (active != null) {
                val homeCacheFresh = cached?.isFreshFor(active, System.currentTimeMillis()) == true
                if (homeCacheFresh) {
                    launch { homeCoordinator.refreshResumeFromServer(active) }
                } else {
                    onLoadServerHome(active, true)
                }
            }
            maintenanceCoordinator.scheduleStartupMaintenance(autoCheckUpdate = st.autoCheckUpdate)
        }
    }
}
