package app.cineark.tv.feature.state

import app.cineark.tv.feature.server.HomeLibrarySection
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.filterAndSortResumeItems
import app.cineark.tv.feature.server.isEarlierEpisodeInSeries
import app.cineark.tv.feature.server.resolveCurrentWatchingEpisode
import app.cineark.tv.feature.server.syncCurrentEpisodeMetadata

/** 冷启动首屏快照（原子写入账号、首页、个人架与媒体库切片）。 */
internal data class StartupSessionSnapshot(
    val servers: List<MediaServer>,
    val activeServer: MediaServer?,
    val isolatedAccountMode: Boolean,
    val items: List<LibraryItem> = emptyList(),
    val heroItems: List<LibraryItem> = emptyList(),
    val resumeItems: List<LibraryItem> = emptyList(),
    val nextUpItems: List<LibraryItem> = emptyList(),
    val libraryViews: List<MediaLibraryView> = emptyList(),
    val librarySections: List<HomeLibrarySection> = emptyList(),
    val recentLibraryViewIds: Map<String, List<String>> = emptyMap(),
    val loading: Boolean = false,
    val clearLibraryViewItems: Boolean = false,
)

internal fun MainStateStore.applyStartupSnapshot(snapshot: StartupSessionSnapshot) = update { cur ->
    cur.copy(
        servers = snapshot.servers,
        serversLoaded = true,
        activeServer = snapshot.activeServer,
        isolatedAccountMode = snapshot.isolatedAccountMode,
        items = if (snapshot.items.isNotEmpty() || snapshot.activeServer == null) snapshot.items else cur.items,
        heroItems = if (snapshot.heroItems.isNotEmpty() || snapshot.activeServer == null) snapshot.heroItems else cur.heroItems,
        resumeItems = if (snapshot.resumeItems.isNotEmpty() || snapshot.activeServer == null) snapshot.resumeItems else cur.resumeItems,
        nextUpItems = if (snapshot.nextUpItems.isNotEmpty() || snapshot.activeServer == null) snapshot.nextUpItems else cur.nextUpItems,
        libraryViews = if (snapshot.libraryViews.isNotEmpty() || snapshot.activeServer == null) snapshot.libraryViews else cur.libraryViews,
        librarySections = if (snapshot.librarySections.isNotEmpty() || snapshot.activeServer == null) snapshot.librarySections else cur.librarySections,
        recentLibraryViewIds = snapshot.recentLibraryViewIds,
        loading = snapshot.loading,
        error = null,
        libraryViewItems = if (snapshot.clearLibraryViewItems) null else cur.libraryViewItems,
    )
}

internal fun MainStateStore.applyIsolatedAccountMode(enabled: Boolean) = update { cur ->
    if (enabled) {
        val activeId = cur.activeServer?.id
        val groups = cur.crossServerSearchGroups.filter { it.server.id == activeId }
        cur.copy(
            isolatedAccountMode = true,
            searchHistory = emptyList(),
            searchServerScopeId = null,
            searchLoading = false,
            searchError = null,
            failedSearchServers = emptyList(),
            crossServerSearching = false,
            failedVersionServers = emptyList(),
            crossServerServerCount = 0,
            personal = cur.personal.copy(
                historyByServer = if (activeId != null) cur.personal.historyByServer.filterKeys { it == activeId } else emptyMap(),
                favoritesByServer = if (activeId != null) cur.personal.favoritesByServer.filterKeys { it == activeId } else emptyMap(),
            ),
            personalExpandedGrid = cur.personalExpandedGrid?.takeIf { it.server.id == activeId },
            crossServerSearchGroups = groups,
            serverSearchResults = groups.flatMap { it.items },
            crossServerVersions = if (activeId != null) cur.crossServerVersions.filter { it.server.id == activeId } else emptyList(),
        )
    } else {
        cur.copy(
            isolatedAccountMode = false,
            searchHistory = emptyList(),
            searchLoading = false,
            crossServerSearching = false,
        )
    }
}

internal fun MainStateStore.applyRouteFailover(
    updatedServer: MediaServer,
    updatedServers: List<MediaServer>? = null,
    syncDetailServer: Boolean = false,
) = update { cur ->
    cur.copy(
        servers = updatedServers ?: cur.servers.map { if (it.id == updatedServer.id) updatedServer else it },
        activeServer = if (cur.activeServer?.id == updatedServer.id) updatedServer else cur.activeServer,
        detailServer = if (syncDetailServer && cur.detailServer?.id == updatedServer.id) updatedServer else cur.detailServer,
    )
}

internal fun MainStateStore.commitHomeSnapshot(
    activeServer: MediaServer?,
    items: List<LibraryItem>,
    heroItems: List<LibraryItem>,
    resumeItems: List<LibraryItem>,
    libraryViews: List<MediaLibraryView>,
    librarySections: List<HomeLibrarySection>,
    silentLoading: Boolean,
    clearLibraryViewItems: Boolean,
    loading: Boolean? = null,
    error: String? = null,
    nextUpItems: List<LibraryItem>? = null,
) = update { cur ->
    cur.copy(
        activeServer = activeServer ?: cur.activeServer,
        items = items,
        heroItems = heroItems,
        resumeItems = resumeItems,
        nextUpItems = nextUpItems ?: cur.nextUpItems,
        libraryViews = libraryViews,
        librarySections = librarySections,
        loading = if (silentLoading) cur.loading else (loading ?: cur.loading),
        error = if (silentLoading) cur.error else error,
        libraryViewItems = if (clearLibraryViewItems && !silentLoading) null else cur.libraryViewItems,
    )
}

internal fun MainStateStore.applyItemFavoriteLocally(
    serverId: String,
    item: LibraryItem,
    nextFav: Boolean,
    sameDetailServer: Boolean,
    isActiveServer: Boolean,
    insertIfMissingInPersonal: Boolean,
    removeFromTopLevelFavoritesWhenUnfavorited: Boolean = false,
) = update { cur ->
    val nextMap = cur.itemFavoriteOverrides.toMutableMap().apply {
        put(serverId to item.id, nextFav)
    }
    val nextFavoritesByServer = cur.personal.favoritesByServer[serverId]?.let { existing ->
        val updatedItems = if (nextFav) {
            if (existing.items.any { it.id == item.id }) {
                existing.items.map { if (it.id == item.id) it.copy(userDataFavorite = true) else it }
            } else if (insertIfMissingInPersonal) {
                listOf(item.copy(userDataFavorite = true)) + existing.items
            } else {
                existing.items
            }
        } else {
            existing.items.filterNot { it.id == item.id }
        }
        cur.personal.favoritesByServer + (serverId to existing.copy(items = updatedItems))
    } ?: cur.personal.favoritesByServer
    val sameItem = sameDetailServer && cur.currentItem?.id == item.id
    val nextTopFavorites = when {
        removeFromTopLevelFavoritesWhenUnfavorited && isActiveServer && !nextFav ->
            cur.favorites.filterNot { it.id == item.id }
        isActiveServer && nextFav -> {
            if (cur.favorites.any { it.id == item.id }) {
                cur.favorites.map { if (it.id == item.id) it.copy(userDataFavorite = true) else it }
            } else {
                listOf(item.copy(userDataFavorite = true)) + cur.favorites
            }
        }
        isActiveServer && !nextFav -> cur.favorites.filterNot { it.id == item.id }
        else -> cur.favorites
    }
    val nextHistoryByServer = cur.personal.historyByServer[serverId]?.let { existing ->
        cur.personal.historyByServer + (serverId to existing.copy(
            items = existing.items.map { if (it.id == item.id) it.copy(userDataFavorite = nextFav) else it },
            nextUpItems = existing.nextUpItems.map { if (it.id == item.id) it.copy(userDataFavorite = nextFav) else it },
        ))
    } ?: cur.personal.historyByServer
    cur.copy(
        favorites = nextTopFavorites,
        currentItem = if (sameItem) cur.currentItem?.copy(userDataFavorite = nextFav) else cur.currentItem,
        items = if (isActiveServer) cur.items.map { if (it.id == item.id) it.copy(userDataFavorite = nextFav) else it } else cur.items,
        resumeItems = if (isActiveServer) cur.resumeItems.map { if (it.id == item.id) it.copy(userDataFavorite = nextFav) else it } else cur.resumeItems,
        nextUpItems = if (isActiveServer) cur.nextUpItems.map { if (it.id == item.id) it.copy(userDataFavorite = nextFav) else it } else cur.nextUpItems,
        librarySections = if (isActiveServer) cur.librarySections.map { sec ->
            sec.copy(items = sec.items.map { if (it.id == item.id) it.copy(userDataFavorite = nextFav) else it })
        } else cur.librarySections,
        libraryViewItems = if (isActiveServer) cur.libraryViewItems?.map {
            if (it.id == item.id) it.copy(userDataFavorite = nextFav) else it
        } else cur.libraryViewItems,
        episodes = if (sameDetailServer && !removeFromTopLevelFavoritesWhenUnfavorited) {
            cur.episodes.map { if (it.id == item.id) it.copy(userDataFavorite = nextFav) else it }
        } else cur.episodes,
        detailsPreviewEpisode = if (!removeFromTopLevelFavoritesWhenUnfavorited) {
            cur.detailsPreviewEpisode?.let { prev ->
                if (sameDetailServer && prev.id == item.id) prev.copy(userDataFavorite = nextFav) else prev
            }
        } else cur.detailsPreviewEpisode,
        personal = cur.personal.copy(favoritesByServer = nextFavoritesByServer, historyByServer = nextHistoryByServer),
        itemFavoriteOverrides = nextMap,
        currentItemFavoriteOverride = if (sameItem) nextFav else cur.currentItemFavoriteOverride,
    )
}

internal fun MainStateStore.applyItemPlayedLocally(
    serverId: String,
    item: LibraryItem,
    nextPlayed: Boolean,
    isSeries: Boolean,
    sameDetailServer: Boolean,
    sameSeries: Boolean,
) = update { cur ->
    val updated = item.copy(
        userDataPlayed = nextPlayed,
        playbackPositionTicks = if (nextPlayed) null else item.playbackPositionTicks,
    )
    val isActive = serverId == cur.activeServer?.id
    val shouldClearStaleResume: (LibraryItem) -> Boolean = { candidate ->
        candidate.id == item.id ||
            (isSeries && candidate.seriesId == item.id) ||
            (!isSeries && isEarlierEpisodeInSeries(candidate, item))
    }
    val nextHistoryByServer = if (nextPlayed) {
        cur.personal.historyByServer[serverId]?.let { existing ->
            cur.personal.historyByServer + (serverId to existing.copy(
                items = existing.items.filterNot(shouldClearStaleResume),
                nextUpItems = existing.nextUpItems.filterNot { it.id == item.id || (isSeries && it.seriesId == item.id) },
            ))
        } ?: cur.personal.historyByServer
    } else {
        cur.personal.historyByServer
    }
    val nextFavoritesByServer = cur.personal.favoritesByServer[serverId]?.let { existing ->
        cur.personal.favoritesByServer + (serverId to existing.copy(
            items = existing.items.map { if (it.id == item.id) updated else it },
        ))
    } ?: cur.personal.favoritesByServer
    cur.copy(
        currentItem = if (sameDetailServer && cur.currentItem?.id == item.id) updated else cur.currentItem,
        libraryViewItems = if (isActive) cur.libraryViewItems?.map {
            if (it.id == item.id) it.copy(userDataPlayed = nextPlayed, playbackPositionTicks = updated.playbackPositionTicks) else it
        } else cur.libraryViewItems,
        items = if (isActive) {
            cur.items.map { if (it.id == item.id) updated else it }
        } else cur.items,
        resumeItems = if (isActive && nextPlayed) {
            cur.resumeItems.filterNot(shouldClearStaleResume)
        } else cur.resumeItems,
        nextUpItems = if (isActive && nextPlayed) {
            cur.nextUpItems.filterNot { it.id == item.id || (isSeries && it.seriesId == item.id) }
        } else cur.nextUpItems,
        librarySections = if (isActive) cur.librarySections.map { sec ->
            sec.copy(items = sec.items.map { if (it.id == item.id) updated else it })
        } else cur.librarySections,
        favorites = if (isActive) cur.favorites.map { if (it.id == item.id) updated else it } else cur.favorites,
        personal = cur.personal.copy(
            historyByServer = nextHistoryByServer,
            favoritesByServer = nextFavoritesByServer,
        ),
        serverLastWatchedMs = if (nextPlayed && serverId.isNotBlank()) {
            cur.serverLastWatchedMs + (serverId to System.currentTimeMillis())
        } else cur.serverLastWatchedMs,
        episodes = when {
            !sameDetailServer || (isSeries && !sameSeries) -> cur.episodes
            sameSeries -> cur.episodes.map {
                it.copy(
                    userDataPlayed = nextPlayed,
                    playbackPositionTicks = if (nextPlayed) null else it.playbackPositionTicks,
                )
            }
            else -> cur.episodes.map {
                when {
                    it.id == item.id -> updated
                    nextPlayed && !it.userDataPlayed && (it.playbackPositionTicks ?: 0L) > 0L && isEarlierEpisodeInSeries(it, item) ->
                        it.copy(playbackPositionTicks = null)
                    else -> it
                }
            }
        },
        detailsPreviewEpisode = cur.detailsPreviewEpisode?.let { prev ->
            if (sameDetailServer && (prev.id == item.id || sameSeries)) {
                prev.copy(
                    userDataPlayed = nextPlayed,
                    playbackPositionTicks = if (nextPlayed) null else prev.playbackPositionTicks,
                )
            } else prev
        },
    )
}

internal fun MainStateStore.clearItemFavoriteOverride(serverId: String, itemId: String) = update { cur ->
    val key = serverId to itemId
    val clearCurrentOverride = (cur.detailServer ?: cur.activeServer)?.id == serverId && cur.currentItem?.id == itemId
    if (key !in cur.itemFavoriteOverrides && !clearCurrentOverride) {
        cur
    } else {
        cur.copy(
            itemFavoriteOverrides = cur.itemFavoriteOverrides - key,
            currentItemFavoriteOverride = if (clearCurrentOverride) null else cur.currentItemFavoriteOverride,
        )
    }
}

internal fun MainStateStore.applyResumeRemovedLocally(
    serverId: String,
    item: LibraryItem,
    isActiveServer: Boolean,
    rollback: Boolean,
    restoreInResume: Boolean = false,
    restoreInHistory: Boolean = false,
) = update { cur ->
    if (!rollback) {
        val nextHistoryByServer = cur.personal.historyByServer[serverId]?.let { existing ->
            cur.personal.historyByServer + (serverId to existing.copy(
                items = existing.items.filterNot { it.id == item.id },
            ))
        } ?: cur.personal.historyByServer
        cur.copy(
            resumeItems = if (isActiveServer) cur.resumeItems.filterNot { it.id == item.id } else cur.resumeItems,
            personal = cur.personal.copy(historyByServer = nextHistoryByServer),
        )
    } else {
        val restoredResume = if (isActiveServer && restoreInResume && cur.resumeItems.none { it.id == item.id }) {
            listOf(item) + cur.resumeItems
        } else {
            cur.resumeItems
        }
        val restoredHistory = if (restoreInHistory) {
            cur.personal.historyByServer[serverId]?.let { existing ->
                if (existing.items.any { it.id == item.id }) {
                    cur.personal.historyByServer
                } else {
                    cur.personal.historyByServer + (serverId to existing.copy(
                        items = filterAndSortResumeItems(existing.items + item),
                    ))
                }
            } ?: cur.personal.historyByServer
        } else {
            cur.personal.historyByServer
        }
        cur.copy(
            resumeItems = restoredResume,
            personal = cur.personal.copy(historyByServer = restoredHistory),
        )
    }
}

internal fun MainStateStore.applyItemProgressLocally(
    item: LibraryItem,
    positionMs: Long,
    durationMs: Long,
    watched: Boolean,
    updateHome: Boolean,
    serverId: String? = null,
) {
    if (item.type == ItemType.OTHER) return
    val nextTicks = if (watched || positionMs <= 0L) null else positionMs * 10_000L
    val mark: (LibraryItem) -> LibraryItem = { target ->
        if (target.id == item.id) {
            target.copy(
                userDataPlayed = watched || target.userDataPlayed,
                playbackPositionTicks = nextTicks,
                runTicks = target.runTicks ?: durationMs.takeIf { it > 0L }?.let { it * 10_000L },
            )
        } else target
    }
    update { cur ->
        val nextEpisodes = cur.episodes.map { ep ->
            when {
                ep.id == item.id -> mark(ep)
                watched && !ep.userDataPlayed && (ep.playbackPositionTicks ?: 0L) > 0L && isEarlierEpisodeInSeries(ep, item) ->
                    ep.copy(playbackPositionTicks = null)
                else -> ep
            }
        }
        val promotedFromNextUp = !watched && (nextTicks ?: 0L) > 0L &&
            cur.resumeItems.none { it.id == item.id } &&
            cur.nextUpItems.any { it.id == item.id }
        val nextResume = when {
            watched -> cur.resumeItems.filterNot { it.id == item.id || isEarlierEpisodeInSeries(it, item) }
            promotedFromNextUp -> listOf(mark(item).copy(lastPlayedMs = System.currentTimeMillis())) + cur.resumeItems
            else -> cur.resumeItems.map(mark)
        }
        val targetHistoryServerId = serverId ?: if (updateHome) cur.activeServer?.id else null
        val nextHistoryByServer = if (watched && targetHistoryServerId != null) {
            cur.personal.historyByServer[targetHistoryServerId]?.let { existing ->
                cur.personal.historyByServer + (targetHistoryServerId to existing.copy(
                    items = existing.items.filterNot { it.id == item.id || isEarlierEpisodeInSeries(it, item) },
                    nextUpItems = existing.nextUpItems.filterNot { it.id == item.id },
                ))
            } ?: cur.personal.historyByServer
        } else {
            cur.personal.historyByServer
        }
        val epSeriesId = item.seriesId?.takeIf { it.isNotBlank() }
        val matchesCurrentSeries = item.type == ItemType.EPISODE && (
            (epSeriesId != null && (cur.currentItem?.id == epSeriesId || cur.currentItem?.seriesId == epSeriesId)) ||
                cur.currentItem?.id == item.id ||
                cur.episodes.any { it.id == item.id }
            )
        val nextLastPlayedId = if (matchesCurrentSeries) item.id else cur.lastPlayedEpisodeId
        val activeEp = if (matchesCurrentSeries) {
            resolveCurrentWatchingEpisode(nextEpisodes, cur.currentItem?.let(mark), nextLastPlayedId)
        } else null
        val nextCurrentItem = if (matchesCurrentSeries && cur.currentItem?.type == ItemType.EPISODE && activeEp != null) {
            syncCurrentEpisodeMetadata(cur.currentItem, activeEp)
        } else cur.currentItem?.let(mark)
        val nextPreview = if (matchesCurrentSeries && cur.currentItem?.type == ItemType.SERIES && activeEp != null) {
            val prev = cur.detailsPreviewEpisode
            if (prev != null && prev.id == activeEp.id && activeEp.mediaVersions.isEmpty()) {
                activeEp.copy(mediaVersions = prev.mediaVersions)
            } else activeEp
        } else cur.detailsPreviewEpisode?.let(mark)
        cur.copy(
            currentItem = nextCurrentItem,
            items = if (updateHome) cur.items.map(mark) else cur.items,
            librarySections = if (updateHome) cur.librarySections.map { sec -> sec.copy(items = sec.items.map(mark)) } else cur.librarySections,
            libraryViewItems = if (updateHome) cur.libraryViewItems?.map(mark) else cur.libraryViewItems,
            favorites = if (updateHome) cur.favorites.map(mark) else cur.favorites,
            personal = cur.personal.copy(historyByServer = nextHistoryByServer),
            episodes = nextEpisodes,
            lastPlayedEpisodeId = nextLastPlayedId,
            detailsPreviewEpisode = nextPreview,
            resumeItems = if (updateHome) nextResume else cur.resumeItems,
            nextUpItems = if (updateHome && (watched || (nextTicks ?: 0L) > 0L)) {
                cur.nextUpItems.filterNot { it.id == item.id || (watched && isEarlierEpisodeInSeries(it, item)) }
            } else cur.nextUpItems,
        )
    }
}
