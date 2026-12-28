package app.cineark.tv.feature.main

import android.app.Application
import android.content.Context
import androidx.core.content.edit
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.ServerRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import app.cineark.tv.feature.state.DashboardTab
import app.cineark.tv.feature.state.PersonalCard
import app.cineark.tv.feature.state.PersonalExpandedGridTarget
import app.cineark.tv.feature.state.PersonalFeed
import app.cineark.tv.feature.home.observePersonalShelf
import app.cineark.tv.feature.home.performLoadAllServerLibraries
import app.cineark.tv.feature.home.performRetryPersonalFavoritesServer
import app.cineark.tv.feature.home.performRetryPersonalHistoryServer
import app.cineark.tv.feature.home.performRetryServerLibraries
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.feature.state.AccountUiState
import app.cineark.tv.feature.state.PersonalShelfUiState
import app.cineark.tv.feature.state.personalServers
import app.cineark.tv.feature.state.prependRecentLibraryViewId
import app.cineark.tv.feature.state.rawServerLibraries
import app.cineark.tv.feature.state.typeGroupLabel

/**
 * 跨服个人架与抽屉媒体库协调器：独占维护历史/收藏重试任务、多服媒体库加载任务与最近打开库偏好。
 */
internal class PersonalShelfCoordinator(
    appContext: Application,
    private val serverRepository: () -> ServerRepository,
    private val scope: CoroutineScope,
    private val readAccount: () -> AccountUiState,
    private val readPersonal: () -> PersonalShelfUiState,
    private val readHomeLibraryViews: () -> List<MediaLibraryView>,
    private val updatePersonal: ((PersonalShelfUiState) -> PersonalShelfUiState) -> Unit,
    private val updateHomeLibraryViews: (List<MediaLibraryView>) -> Unit,
    private val applyFavoriteRemovedLocally: (serverId: String, item: LibraryItem, isActiveServer: Boolean) -> Unit,
    private val currentAccountEpoch: () -> Long,
    private val revertFavoriteOverrideLocally: (serverId: String, itemId: String) -> Unit = { _, _ -> },
) {
    private val recentLibraryPrefs by lazy {
        appContext.getSharedPreferences("cineark_recent_library_views", Context.MODE_PRIVATE)
    }
    private val historyRetryJobs = mutableMapOf<String, Job>()
    private val favoritesRetryJobs = mutableMapOf<String, Job>()
    private val serverLibrariesJobs = mutableMapOf<String, Job>()
    private var allServerLibrariesJob: Job? = null

    fun onServerRemoved(serverId: String) {
        historyRetryJobs.remove(serverId)?.cancel()
        favoritesRetryJobs.remove(serverId)?.cancel()
        serverLibrariesJobs.remove(serverId)?.cancel()
        recentLibraryPrefs.edit { remove(serverId) }
        updatePersonal { cur ->
            cur.copy(
                personal = cur.personal.copy(
                    historyByServer = cur.personal.historyByServer - serverId,
                    favoritesByServer = cur.personal.favoritesByServer - serverId,
                ),
                personalExpandedGrid = cur.personalExpandedGrid?.takeUnless { it.server.id == serverId },
                allServerLibraries = cur.allServerLibraries - serverId,
                recentLibraryViewIds = cur.recentLibraryViewIds - serverId,
                allLibrariesGridServer = cur.allLibrariesGridServer?.takeUnless { it.id == serverId },
            )
        }
    }

    fun readRecentLibraryViewIds(validServerIds: Set<String>): Map<String, List<String>> {
        if (validServerIds.isEmpty()) return emptyMap()
        return buildMap {
            recentLibraryPrefs.all.forEach { (serverId, raw) ->
                if (serverId in validServerIds && raw is String && raw.isNotBlank()) {
                    val ids = raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                    if (ids.isNotEmpty()) put(serverId, ids)
                }
            }
        }
    }

    fun recordRecentLibraryView(serverId: String, viewId: String) {
        if (serverId.isBlank() || viewId.isBlank()) return
        val next = prependRecentLibraryViewId(readPersonal().recentLibraryViewIds[serverId].orEmpty(), viewId)
        updatePersonal { cur ->
            cur.copy(recentLibraryViewIds = cur.recentLibraryViewIds + (serverId to next))
        }
        recentLibraryPrefs.edit { putString(serverId, next.joinToString(",")) }
    }

    suspend fun observePersonal(tab: DashboardTab) {
        observePersonalShelf(
            tab = tab,
            repo = serverRepository(),
            readAccount = readAccount,
            readPersonal = readPersonal,
            updatePersonal = updatePersonal,
        )
    }

    fun retryPersonalHistoryServer(serverId: String) {
        historyRetryJobs[serverId]?.cancel()
        historyRetryJobs[serverId] = scope.launch {
            performRetryPersonalHistoryServer(
                serverId = serverId,
                repo = serverRepository(),
                readAccount = readAccount,
                readPersonal = readPersonal,
                updatePersonal = updatePersonal,
            )
        }
    }

    fun retryPersonalFavoritesServer(serverId: String) {
        favoritesRetryJobs[serverId]?.cancel()
        favoritesRetryJobs[serverId] = scope.launch {
            performRetryPersonalFavoritesServer(
                serverId = serverId,
                repo = serverRepository(),
                readAccount = readAccount,
                readPersonal = readPersonal,
                updatePersonal = updatePersonal,
            )
        }
    }

    fun removePersonalFavorite(card: PersonalCard) {
        val server = card.server
        val item = card.item
        val epoch = currentAccountEpoch()
        val isActive = server.id == readAccount().activeServer?.id
        applyFavoriteRemovedLocally(server.id, item, isActive)
        scope.launch {
            val ok = runCatching { serverRepository().setFavorite(server, item.id, false) }.getOrDefault(false)
            if (epoch != currentAccountEpoch()) return@launch
            if (!ok) {
                revertFavoriteOverrideLocally(server.id, item.id)
                retryPersonalFavoritesServer(server.id)
            }
        }
    }

    fun openPersonalExpandedGrid(
        server: MediaServer,
        feed: PersonalFeed,
        itemType: ItemType? = null,
        title: String? = null,
    ) {
        val multiServer = readAccount().personalServers().size > 1
        val suffix = when {
            feed == PersonalFeed.RESUME -> "继续观看"
            itemType != null -> typeGroupLabel(itemType)
            else -> "收藏"
        }
        val resolvedTitle = title?.takeIf { it.isNotBlank() }
            ?: if (multiServer) "${server.name} · $suffix" else suffix
        updatePersonal {
            it.copy(
                personalExpandedGrid = PersonalExpandedGridTarget(
                    server = server,
                    feed = feed,
                    itemType = itemType,
                    title = resolvedTitle,
                ),
            )
        }
    }

    fun closePersonalExpandedGrid() {
        updatePersonal { if (it.personalExpandedGrid == null) it else it.copy(personalExpandedGrid = null) }
    }

    fun loadAllServerLibraries(forceRefresh: Boolean = false) {
        allServerLibrariesJob?.cancel()
        allServerLibrariesJob = scope.launch {
            performLoadAllServerLibraries(
                repo = serverRepository(),
                readAccount = readAccount,
                readPersonal = readPersonal,
                readHomeLibraryViews = readHomeLibraryViews,
                updatePersonal = updatePersonal,
                updateHomeLibraryViews = updateHomeLibraryViews,
                forceRefresh = forceRefresh,
            )
        }
    }

    fun retryServerLibraries(serverId: String) {
        serverLibrariesJobs[serverId]?.cancel()
        serverLibrariesJobs[serverId] = scope.launch {
            performRetryServerLibraries(
                serverId = serverId,
                repo = serverRepository(),
                readAccount = readAccount,
                readPersonal = readPersonal,
                readHomeLibraryViews = readHomeLibraryViews,
                updatePersonal = updatePersonal,
                updateHomeLibraryViews = updateHomeLibraryViews,
            )
        }
    }

    fun openAllLibrariesGrid(server: MediaServer) {
        updatePersonal { it.copy(allLibrariesGridServer = server) }
        val existing = rawServerLibraries(server.id, readAccount(), readPersonal(), readHomeLibraryViews())
        if (existing.views.isEmpty() && !existing.loading) {
            retryServerLibraries(server.id)
        }
    }

    fun closeAllLibrariesGrid() {
        updatePersonal { if (it.allLibrariesGridServer == null) it else it.copy(allLibrariesGridServer = null) }
    }
}
