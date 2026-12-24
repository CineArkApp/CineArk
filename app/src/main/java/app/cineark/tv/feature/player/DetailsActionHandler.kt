package app.cineark.tv.feature.player

import app.cineark.tv.core.player.db.PlaybackPosition
import app.cineark.tv.core.player.db.PlaybackPositionDao
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.ServerRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * 详情页用户操作处理器：独占维护 `detailsNoticeTick`，
 * 负责收藏、已看、移除续播与一次性提示消费。
 */
internal class DetailsActionHandler(
    private val serverRepository: () -> ServerRepository,
    private val playbackPositionDao: () -> PlaybackPositionDao,
    private val scope: CoroutineScope,
    private val readState: () -> MainUiState,
    private val updateState: ((MainUiState) -> MainUiState) -> Unit,
    private val currentEpoch: () -> Long,
    private val detailServer: () -> MediaServer?,
    private val onLoadFavorites: () -> Unit,
    private val onRefreshResumeFromServer: suspend (MediaServer) -> Unit,
    private val onReloadSelectedSeason: (String) -> Unit,
) {
    private var detailsNoticeTick = 0

    private fun emitDetailsNotice(message: String) {
        detailsNoticeTick += 1
        updateState { it.copy(detailsNotice = detailsNoticeTick to message) }
    }

    /** 消费已展示的详情页一次性提示，防止切入其它剧集详情页时重复弹出。 */
    fun consumeDetailsNotice(tick: Int) {
        if (readState().detailsNotice?.first == tick) {
            updateState { it.copy(detailsNotice = null) }
        }
    }

    /** 收藏/取消收藏当前条目（详情页 ♡ 按钮）；成功后刷新收藏列表。 */
    fun toggleFavorite(onResult: (Boolean) -> Unit = {}) {
        val item = readState().currentItem ?: return
        toggleItemFavorite(item, onResult)
    }

    /** 收藏/取消收藏任意条目（详情页主体或选集长按菜单）；同步服务器并刷新状态。 */
    fun toggleItemFavorite(item: LibraryItem, onResult: (Boolean) -> Unit = {}) {
        val server = detailServer() ?: return
        val epoch = currentEpoch()
        val before = readState()
        val isActive = server.id == before.activeServer?.id
        val nextFav = !before.isDetailFavorite(item, server.id)
        scope.launch {
            val ok = runCatching { serverRepository().setFavorite(server, item.id, nextFav) }.getOrDefault(false)
            if (epoch != currentEpoch()) return@launch
            val sameServer = detailServer()?.id == server.id
            if (!sameServer && !isActive && readState().servers.none { it.id == server.id }) return@launch
            if (ok) {
                updateState { cur ->
                    val nextMap = cur.itemFavoriteOverrides.toMutableMap().apply {
                        put(server.id to item.id, nextFav)
                    }
                    val nextFavoritesByServer = cur.personal.favoritesByServer[server.id]?.let { existing ->
                        val updatedItems = if (nextFav) {
                            if (existing.items.any { it.id == item.id }) {
                                existing.items.map { if (it.id == item.id) it.copy(userDataFavorite = true) else it }
                            } else {
                                listOf(item.copy(userDataFavorite = true)) + existing.items
                            }
                        } else {
                            existing.items.filterNot { it.id == item.id }
                        }
                        cur.personal.favoritesByServer + (server.id to existing.copy(items = updatedItems))
                    } ?: cur.personal.favoritesByServer
                    val sameItem = sameServer && cur.currentItem?.id == item.id
                    cur.copy(
                        currentItem = if (sameItem) cur.currentItem?.copy(userDataFavorite = nextFav) else cur.currentItem,
                        items = if (isActive) cur.items.map { if (it.id == item.id) it.copy(userDataFavorite = nextFav) else it } else cur.items,
                        resumeItems = if (isActive) cur.resumeItems.map { if (it.id == item.id) it.copy(userDataFavorite = nextFav) else it } else cur.resumeItems,
                        librarySections = if (isActive) cur.librarySections.map { sec ->
                            sec.copy(items = sec.items.map { if (it.id == item.id) it.copy(userDataFavorite = nextFav) else it })
                        } else cur.librarySections,
                        libraryViewItems = if (isActive) cur.libraryViewItems?.map {
                            if (it.id == item.id) it.copy(userDataFavorite = nextFav) else it
                        } else cur.libraryViewItems,
                        episodes = if (sameServer) cur.episodes.map { if (it.id == item.id) it.copy(userDataFavorite = nextFav) else it } else cur.episodes,
                        detailsPreviewEpisode = cur.detailsPreviewEpisode?.let { prev ->
                            if (sameServer && prev.id == item.id) prev.copy(userDataFavorite = nextFav) else prev
                        },
                        personal = cur.personal.copy(favoritesByServer = nextFavoritesByServer),
                        itemFavoriteOverrides = nextMap,
                        currentItemFavoriteOverride = if (sameItem) {
                            nextFav
                        } else {
                            cur.currentItemFavoriteOverride
                        },
                    )
                }
                if (isActive) onLoadFavorites()
                if (sameServer && shouldEmitDetailsNoticeForItem(item, readState().currentItem)) {
                    emitDetailsNotice(if (nextFav) "已加入收藏" else "已取消收藏")
                }
            } else {
                if (sameServer && shouldEmitDetailsNoticeForItem(item, readState().currentItem)) {
                    emitDetailsNotice("收藏失败")
                }
            }
            onResult(ok)
        }
    }

    /** 标记/取消已看当前条目（详情页 ✓ 按钮）；同步服务器并刷新续播列表。 */
    fun togglePlayed(onResult: (Boolean) -> Unit = {}) {
        val item = readState().currentItem ?: return
        toggleItemPlayed(item, onResult)
    }

    /** 标记/取消已看任意条目（详情页主体或选集长按菜单）；同步更新剧集列表与续播状态。 */
    fun toggleItemPlayed(item: LibraryItem, onResult: (Boolean) -> Unit = {}) {
        val server = detailServer() ?: return
        val nextPlayed = !item.userDataPlayed
        val epoch = currentEpoch()
        val isSeries = item.type == ItemType.SERIES
        val originalEpisodes = if (isSeries) readState().episodes else emptyList()
        scope.launch {
            val ok = runCatching { serverRepository().setPlayed(server, item.id, nextPlayed) }.getOrDefault(false)
            if (epoch != currentEpoch()) return@launch
            if (ok) {
                val updated = item.copy(
                    userDataPlayed = nextPlayed,
                    playbackPositionTicks = if (nextPlayed) null else item.playbackPositionTicks,
                )
                val dao = playbackPositionDao()
                if (isSeries) {
                    originalEpisodes.forEach { ep ->
                        runCatching { dao.delete(server.id, ep.id) }
                    }
                } else {
                    runCatching { dao.delete(server.id, item.id) }
                }
                if (epoch != currentEpoch()) return@launch
                val sameServer = detailServer()?.id == server.id
                val sameSeries = isSeries && sameServer && readState().currentItem?.id == item.id
                updateState { cur ->
                    val isActive = server.id == cur.activeServer?.id
                    val nextHistoryByServer = if (nextPlayed) {
                        cur.personal.historyByServer[server.id]?.let { existing ->
                            cur.personal.historyByServer + (server.id to existing.copy(
                                items = existing.items.filterNot { it.id == item.id || (isSeries && it.seriesId == item.id) },
                            ))
                        } ?: cur.personal.historyByServer
                    } else {
                        cur.personal.historyByServer
                    }
                    cur.copy(
                        currentItem = if (sameServer && cur.currentItem?.id == item.id) updated else cur.currentItem,
                        libraryViewItems = if (isActive) cur.libraryViewItems?.map {
                            if (it.id == item.id) it.copy(userDataPlayed = nextPlayed, playbackPositionTicks = updated.playbackPositionTicks) else it
                        } else cur.libraryViewItems,
                        items = if (isActive) {
                            cur.items.map { if (it.id == item.id) updated else it }
                        } else cur.items,
                        librarySections = if (isActive) cur.librarySections.map { sec ->
                            sec.copy(items = sec.items.map { if (it.id == item.id) updated else it })
                        } else cur.librarySections,
                        favorites = if (isActive) cur.favorites.map { if (it.id == item.id) updated else it } else cur.favorites,
                        personal = cur.personal.copy(historyByServer = nextHistoryByServer),
                        episodes = when {
                            !sameServer || (isSeries && !sameSeries) -> cur.episodes
                            sameSeries -> cur.episodes.map {
                                it.copy(
                                    userDataPlayed = nextPlayed,
                                    playbackPositionTicks = if (nextPlayed) null else it.playbackPositionTicks,
                                )
                            }
                            else -> cur.episodes.map { if (it.id == item.id) updated else it }
                        },
                        detailsPreviewEpisode = cur.detailsPreviewEpisode?.let { prev ->
                            if (sameServer && (prev.id == item.id || sameSeries)) {
                                prev.copy(
                                    userDataPlayed = nextPlayed,
                                    playbackPositionTicks = if (nextPlayed) null else prev.playbackPositionTicks,
                                )
                            } else prev
                        },
                    )
                }
                if (sameSeries) {
                    onReloadSelectedSeason(item.id)
                }
                if (server.id == readState().activeServer?.id) {
                    onRefreshResumeFromServer(server)
                }
                if (detailServer()?.id == server.id && shouldEmitDetailsNoticeForItem(item, readState().currentItem)) {
                    emitDetailsNotice(if (nextPlayed) "已标为已看" else "已标为未看")
                }
            } else {
                if (detailServer()?.id == server.id && shouldEmitDetailsNoticeForItem(item, readState().currentItem)) {
                    emitDetailsNotice("状态更新失败")
                }
            }
            onResult(ok)
        }
    }

    /** 删除「继续观看」记录（长按菜单「删除该继续播放」）：重置服务器续播位置并清本地进度；失败时回滚乐观移除。 */
    fun removeFromResume(item: LibraryItem, target: MediaServer? = null) {
        val server = target ?: readState().activeServer ?: return
        val active = server.id == readState().activeServer?.id
        val epoch = currentEpoch()
        val beforeState = readState()
        val hadInResume = active && beforeState.resumeItems.any { it.id == item.id }
        val hadInHistory = beforeState.personal.historyByServer[server.id]?.items?.any { it.id == item.id } == true
        updateState { cur ->
            val nextHistoryByServer = cur.personal.historyByServer[server.id]?.let { existing ->
                cur.personal.historyByServer + (server.id to existing.copy(
                    items = existing.items.filterNot { it.id == item.id },
                ))
            } ?: cur.personal.historyByServer
            cur.copy(
                resumeItems = if (active) cur.resumeItems.filterNot { it.id == item.id } else cur.resumeItems,
                personal = cur.personal.copy(historyByServer = nextHistoryByServer),
            )
        }
        scope.launch {
            val repo = serverRepository()
            // Emby/Jellyfin 清除续播位置标准做法：先置已看再置未看以归零 PlaybackPositionTicks。
            val ok = runCatching {
                val markedPlayed = repo.setPlayed(server, item.id, true)
                val resetUnplayed = if (markedPlayed) repo.setPlayed(server, item.id, false) else false
                if (markedPlayed && resetUnplayed) {
                    playbackPositionDao().upsert(
                        PlaybackPosition(
                            itemId = item.id,
                            serverId = server.id,
                            positionMs = 0L,
                            durationMs = (item.runTicks ?: 0L) / 10_000L,
                            watched = false,
                        ),
                    )
                    true
                } else {
                    false
                }
            }.getOrDefault(false)
            if (epoch != currentEpoch()) return@launch
            if (ok) {
                if (active) onRefreshResumeFromServer(server)
            } else {
                updateState { cur ->
                    val restoredResume = if (active && hadInResume && cur.resumeItems.none { it.id == item.id }) {
                        listOf(item) + cur.resumeItems
                    } else {
                        cur.resumeItems
                    }
                    val restoredHistory = if (hadInHistory) {
                        cur.personal.historyByServer[server.id]?.let { existing ->
                            if (existing.items.any { it.id == item.id }) {
                                cur.personal.historyByServer
                            } else {
                                cur.personal.historyByServer + (server.id to existing.copy(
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
        }
    }
}
