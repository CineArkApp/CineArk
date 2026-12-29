package app.cineark.tv.feature.player

import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.MediaVersion
import app.cineark.tv.feature.server.PlaySource
import app.cineark.tv.feature.server.ServerRepository
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import app.cineark.tv.feature.state.DetailsUiState
import app.cineark.tv.feature.state.PlayerSession
import app.cineark.tv.feature.server.cacheScope
import app.cineark.tv.feature.server.resolveCurrentWatchingEpisode
import app.cineark.tv.feature.server.selectPreferredInitialSeason
import app.cineark.tv.feature.server.VideoVersionRule
import app.cineark.tv.feature.server.selectDefaultVideoVersion

internal class PlaybackSourceResolver(
    private val serverRepository: () -> ServerRepository,
    private val mediaPrefetcher: () -> MediaPrefetcher,
    private val settingsState: () -> AppSettingsStore.Settings,
    private val readDetails: () -> DetailsUiState,
    private val updateDetails: ((DetailsUiState) -> DetailsUiState) -> Unit,
    private val applyRouteFailover: (updatedServer: MediaServer, updatedServers: List<MediaServer>?) -> Unit,
    private val currentSession: () -> PlayerSession?,
    private val updateSession: (PlayerSession) -> Unit,
    private val hasActivePlayback: () -> Boolean,
) {
    internal suspend fun resolvePlaySourceCached(
        server: MediaServer,
        item: LibraryItem,
        chosenVersion: MediaVersion?,
        consume: Boolean = false,
        bypassCache: Boolean = false,
    ): PlaySource {
        val prefetcher = mediaPrefetcher()
        if (!bypassCache) {
            val cached = if (consume) {
                prefetcher.consumeSource(server.cacheScope(), item.id, chosenVersion?.id)
            } else {
                prefetcher.getCachedSource(server.cacheScope(), item.id, chosenVersion?.id)
            }
            if (cached != null) return cached
        } else {
            prefetcher.consumeSource(server.cacheScope(), item.id, chosenVersion?.id)
        }
        return serverRepository().playSource(
            server = server,
            itemId = item.id,
            mediaSourceId = chosenVersion?.id,
            externalSubtitles = chosenVersion?.externalSubtitles.orEmpty(),
            forPlaybackSetup = consume,
        ).also { src ->
            if (!consume && !bypassCache && settingsState().mediaPrefetch) {
                prefetcher.putSource(server.cacheScope(), item.id, chosenVersion?.id, src)
            }
        }
    }

    internal suspend fun prefetchForItem(
        server: MediaServer,
        rawItem: LibraryItem,
        warmStream: Boolean = true,
    ) {
        if (warmStream && hasActivePlayback()) return
        val repo = serverRepository()
        val target: LibraryItem = when (rawItem.type) {
            ItemType.MOVIE, ItemType.EPISODE -> rawItem
            ItemType.SERIES -> {
                val cur = readDetails()
                val ep = resolveCurrentWatchingEpisode(cur.episodes, rawItem, cur.lastPlayedEpisodeId)
                    ?: run {
                        val seasons = runCatching { repo.seasons(server, rawItem.id) }.getOrNull().orEmpty()
                        val nextUp = runCatching { repo.nextUpItems(server, limit = 1, seriesId = rawItem.id).firstOrNull() }.getOrNull()
                        val preferredSeason = selectPreferredInitialSeason(seasons, nextUp)
                        if (preferredSeason != null) {
                            val eps = runCatching { repo.episodes(server, preferredSeason.id, rawItem.id) }.getOrNull().orEmpty()
                            resolveCurrentWatchingEpisode(eps, rawItem, nextUp?.id)
                        } else null
                    }
                    ?: return
                if (ep.mediaVersions.isEmpty()) {
                    runCatching { repo.itemDetail(server, ep.id) }.getOrNull() ?: ep
                } else ep
            }
            else -> return
        }
        val chosenVersion = selectDefaultVideoVersion(
            target.mediaVersions,
            VideoVersionRule.fromSettings(settingsState()),
        )
        val source = runCatching { resolvePlaySourceCached(server, target, chosenVersion) }.getOrNull() ?: return
        if (warmStream) {
            if (hasActivePlayback()) return
            mediaPrefetcher().warmStreamHead(source, server.cacheScope())
        }
    }

    internal suspend fun attemptPlaybackRouteFailover(
        server: MediaServer,
        repo: ServerRepository = serverRepository(),
    ): MediaServer? {
        if (server.routes.isEmpty()) return null
        val backupServer = runCatching { repo.tryFailoverRoute(server) }.getOrNull() ?: return null
        val refreshedList = runCatching { repo.servers() }.getOrNull()
        applyRouteFailover(backupServer, refreshedList)
        val curSession = currentSession()
        if (curSession != null && curSession.server?.id == backupServer.id) {
            updateSession(curSession.copy(server = backupServer, setupError = null))
        }
        return backupServer
    }

    internal suspend fun resolveRouteForPlaybackRetry(
        server: MediaServer,
        source: PlaySource?,
        allowRouteFailover: Boolean,
        preferRouteFailover: Boolean,
        repo: ServerRepository = serverRepository(),
    ): MediaServer? {
        if (!allowRouteFailover || server.routes.isEmpty()) return null
        val shouldProbeCurrent = preferRouteFailover || source == null || source.playSessionId.isNullOrBlank()
        if (!shouldProbeCurrent) return null
        val probe = runCatching { repo.probeSavedRouteHealth(server, server.baseUrl) }.getOrNull()
        if (probe != null && probe.reachable && !probe.identityMismatch) {
            return null
        }
        return attemptPlaybackRouteFailover(server, repo)
    }

    internal suspend fun resolvePlayableItem(
        server: MediaServer,
        rawItem: LibraryItem,
        repo: ServerRepository,
        onFailSetup: (String) -> Unit,
    ): LibraryItem? {
        if (rawItem.isBrowsableContainer()) {
            onFailSetup("该条目为合集或目录，请打开后选择具体影片播放")
            return null
        }
        val resolvedItem = when (rawItem.type) {
            ItemType.SERIES -> {
                val cur = readDetails()
                val candidate = resolveCurrentWatchingEpisode(cur.episodes, rawItem, cur.lastPlayedEpisodeId)
                if (candidate != null) {
                    candidate
                } else {
                    val seasons = runCatching { repo.seasons(server, rawItem.id, forPlaybackSetup = true) }.getOrDefault(emptyList())
                    currentCoroutineContext().ensureActive()
                    val nextUp = runCatching { repo.nextUpItems(server, limit = 1, seriesId = rawItem.id).firstOrNull() }.getOrNull()
                    currentCoroutineContext().ensureActive()
                    val preferredSeason = selectPreferredInitialSeason(seasons, nextUp)
                    val eps = if (preferredSeason != null) {
                        runCatching { repo.episodes(server, preferredSeason.id, rawItem.id, forPlaybackSetup = true) }.getOrDefault(emptyList())
                    } else emptyList()
                    currentCoroutineContext().ensureActive()
                    if (seasons.isNotEmpty()) {
                        updateDetails {
                            it.copy(
                                seasons = seasons,
                                selectedSeasonId = preferredSeason?.id,
                                episodes = eps,
                                lastPlayedEpisodeId = it.lastPlayedEpisodeId ?: nextUp?.id,
                            )
                        }
                    }
                    resolveCurrentWatchingEpisode(eps, rawItem, readDetails().lastPlayedEpisodeId ?: nextUp?.id)
                        ?: run {
                            onFailSetup("无可播分集")
                            return null
                        }
                }
            }
            ItemType.SEASON -> {
                val eps = runCatching { repo.episodes(server, rawItem.id, rawItem.seriesId, forPlaybackSetup = true) }.getOrDefault(emptyList())
                currentCoroutineContext().ensureActive()
                eps.firstOrNull { !it.userDataPlayed } ?: eps.firstOrNull() ?: run {
                    onFailSetup("本季无可播分集")
                    return null
                }
            }
            else -> rawItem
        }
        val item = if (resolvedItem.mediaVersions.isEmpty() ||
            resolvedItem.chapters.isEmpty() ||
            (resolvedItem.type == ItemType.EPISODE && resolvedItem.seasonId.isNullOrBlank() && resolvedItem.seriesId.isNullOrBlank())
        ) {
            runCatching { repo.itemDetail(server, resolvedItem.id, forPlaybackSetup = true) }.getOrNull() ?: resolvedItem
        } else resolvedItem
        currentCoroutineContext().ensureActive()
        return item
    }
}
