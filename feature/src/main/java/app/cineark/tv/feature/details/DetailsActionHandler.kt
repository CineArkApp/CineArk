package app.cineark.tv.feature.details

import app.cineark.tv.core.player.db.PlaybackPositionDao
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.ServerRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import app.cineark.tv.feature.state.AccountUiState
import app.cineark.tv.feature.state.DetailsUiState
import app.cineark.tv.feature.state.PersonalShelfUiState
import app.cineark.tv.feature.state.isDetailFavorite
import app.cineark.tv.feature.state.resolveFavoriteTargetItem
import app.cineark.tv.feature.server.reconcileSeriesAfterEpisodeCompleted
import app.cineark.tv.feature.server.resetResume
import app.cineark.tv.feature.server.resolveSeriesPlayedTarget
import app.cineark.tv.feature.server.shouldEmitDetailsNoticeForItem

/**
 * 详情页用户操作处理器：独占维护 `detailsNoticeTick`，
 * 负责收藏、已看、移除续播与一次性提示消费。
 */
internal class DetailsActionHandler(
    private val serverRepository: () -> ServerRepository,
    private val playbackPositionDao: () -> PlaybackPositionDao,
    private val scope: CoroutineScope,
    private val readAccount: () -> AccountUiState,
    private val readDetails: () -> DetailsUiState,
    private val readPersonal: () -> PersonalShelfUiState,
    private val readResumeItems: () -> List<LibraryItem>,
    private val updateDetails: ((DetailsUiState) -> DetailsUiState) -> Unit,
    private val applyFavoriteLocally: (serverId: String, item: LibraryItem, nextFav: Boolean, sameDetailServer: Boolean, isActiveServer: Boolean) -> Unit,
    private val applyPlayedLocally: (serverId: String, item: LibraryItem, nextPlayed: Boolean, isSeries: Boolean, sameDetailServer: Boolean, sameSeries: Boolean) -> Unit,
    private val applyResumeRemovedLocally: (serverId: String, item: LibraryItem, isActiveServer: Boolean, rollback: Boolean, restoreInResume: Boolean, restoreInHistory: Boolean) -> Unit,
    private val currentEpoch: () -> Long,
    private val detailServer: () -> MediaServer?,
    private val onLoadFavorites: () -> Unit,
    private val onRefreshServerFavorites: (String) -> Unit = {},
    private val onRefreshResumeFromServer: suspend (MediaServer) -> Unit,
    private val onReloadSelectedSeason: (String) -> Unit,
) {
    private var detailsNoticeTick = 0

    private fun emitDetailsNotice(message: String) {
        detailsNoticeTick += 1
        updateDetails { it.copy(detailsNotice = detailsNoticeTick to message) }
    }

    /** 消费已展示的详情页一次性提示，防止切入其它剧集详情页时重复弹出。 */
    fun consumeDetailsNotice(tick: Int) {
        if (readDetails().detailsNotice?.first == tick) {
            updateDetails { it.copy(detailsNotice = null) }
        }
    }

    /** 收藏/取消收藏当前条目（详情页 ♡ 按钮）；成功后刷新收藏列表。 */
    fun toggleFavorite(onResult: (Boolean) -> Unit = {}) {
        val item = readDetails().currentItem ?: return
        toggleItemFavorite(item, onResult = onResult)
    }

    /** 收藏/取消收藏任意条目（详情页主体、选集或首页/影库卡片长按）；单集自动提升为所属整部剧集。 */
    fun toggleItemFavorite(
        item: LibraryItem,
        targetServer: MediaServer? = null,
        onResult: (Boolean) -> Unit = {},
    ) {
        val server = targetServer ?: detailServer() ?: readAccount().activeServer ?: return
        val target = resolveFavoriteTargetItem(item)
        val epoch = currentEpoch()
        val account = readAccount()
        val details = readDetails()
        val personal = readPersonal()
        val isActive = server.id == account.activeServer?.id
        val currentFav = if (isActive) {
            details.isDetailFavorite(target, account.activeServer, personal.favorites, server.id)
        } else {
            val cachedServerFavs = personal.personal.favoritesByServer[server.id]?.items
            if (cachedServerFavs != null) {
                cachedServerFavs.any { it.id == target.id }
            } else {
                details.isDetailFavorite(target, account.activeServer, personal.favorites, server.id)
            }
        }
        val nextFav = !currentFav
        scope.launch {
            val ok = runCatching { serverRepository().setFavorite(server, target.id, nextFav) }.getOrDefault(false)
            if (epoch != currentEpoch()) return@launch
            val sameServer = detailServer()?.id == server.id
            if (!sameServer && !isActive && readAccount().servers.none { it.id == server.id }) return@launch
            if (ok) {
                applyFavoriteLocally(server.id, target, nextFav, sameServer, isActive)
                if (isActive) {
                    onLoadFavorites()
                } else {
                    onRefreshServerFavorites(server.id)
                }
                if (sameServer && shouldEmitDetailsNoticeForItem(target, readDetails().currentItem)) {
                    emitDetailsNotice(if (nextFav) "已加入收藏" else "已取消收藏")
                }
            } else {
                if (sameServer && shouldEmitDetailsNoticeForItem(target, readDetails().currentItem)) {
                    emitDetailsNotice("收藏失败")
                }
            }
            onResult(ok)
        }
    }

    /** 标记/取消已看当前条目（详情页 ✓ 按钮）；同步服务器并刷新续播列表。 */
    fun togglePlayed(onResult: (Boolean) -> Unit = {}) {
        val item = readDetails().currentItem ?: return
        toggleItemPlayed(item, onResult = onResult)
    }

    /** 标记/取消已看任意条目（详情页主体、选集或首页/影库卡片长按）；同步更新剧集列表与续播状态。 */
    fun toggleItemPlayed(
        item: LibraryItem,
        targetServer: MediaServer? = null,
        onResult: (Boolean) -> Unit = {},
    ) {
        val server = targetServer ?: detailServer() ?: readAccount().activeServer ?: return
        val nextPlayed = !item.userDataPlayed
        val epoch = currentEpoch()
        val isSeries = item.type == ItemType.SERIES
        val localSeriesEpisodeIds = if (isSeries) {
            buildSet {
                if (detailServer()?.id == server.id) {
                    readDetails().episodes.filter { it.seriesId == item.id }.forEach { add(it.id) }
                }
                if (server.id == readAccount().activeServer?.id) {
                    readResumeItems().filter { it.seriesId == item.id }.forEach { add(it.id) }
                }
                readPersonal().personal.historyByServer[server.id]?.items.orEmpty()
                    .filter { it.seriesId == item.id }.forEach { add(it.id) }
            }
        } else emptySet()
        val markedAtMs = System.currentTimeMillis()
        scope.launch {
            val repo = serverRepository()
            val ok = runCatching {
                repo.progressSync.edit(server.id) {
                    if (!repo.setPlayed(server, item.id, nextPlayed)) return@edit false
                    // 切号仅取消 UI 回写，已成功的手动操作仍须使旧待同步记录失效。
                    val dao = playbackPositionDao()
                    if (isSeries) localSeriesEpisodeIds.forEach { dao.delete(server.id, it) }
                    else dao.delete(server.id, item.id)
                    true
                }
            }.getOrDefault(false)
            if (epoch != currentEpoch()) return@launch
            if (ok) {
                val sameServer = detailServer()?.id == server.id
                val sameSeries = isSeries && sameServer && readDetails().currentItem?.id == item.id
                applyPlayedLocally(server.id, item, nextPlayed, isSeries, sameServer, sameSeries)
                if (nextPlayed && !isSeries && item.type == ItemType.EPISODE && !item.seriesId.isNullOrBlank()) {
                    val reconcile = reconcileSeriesAfterEpisodeCompleted(
                        repo = repo,
                        dao = playbackPositionDao(),
                        server = server,
                        completedEpisode = item,
                        completedAtMs = markedAtMs,
                    )
                    if (epoch != currentEpoch()) return@launch
                    if (reconcile.markedEntireSeries) {
                        resolveSeriesPlayedTarget(item)?.let { seriesTarget ->
                            val curSameServer = detailServer()?.id == server.id
                            val curSameSeries = curSameServer && (
                                readDetails().currentItem?.id == seriesTarget.id ||
                                    readDetails().currentItem?.seriesId == seriesTarget.id
                                )
                            applyPlayedLocally(server.id, seriesTarget, true, true, curSameServer, curSameSeries)
                        }
                    }
                }
                if (sameSeries) {
                    onReloadSelectedSeason(item.id)
                }
                if (server.id == readAccount().activeServer?.id) {
                    onRefreshResumeFromServer(server)
                }
                if (detailServer()?.id == server.id && shouldEmitDetailsNoticeForItem(item, readDetails().currentItem)) {
                    emitDetailsNotice(if (nextPlayed) "已标为已看" else "已标为未看")
                }
            } else {
                if (detailServer()?.id == server.id && shouldEmitDetailsNoticeForItem(item, readDetails().currentItem)) {
                    emitDetailsNotice("状态更新失败")
                }
            }
            onResult(ok)
        }
    }

    /** 删除「继续观看」记录（长按菜单「删除该继续播放」）：重置服务器续播位置并清本地进度；失败时回滚乐观移除。 */
    fun removeFromResume(item: LibraryItem, target: MediaServer? = null) {
        val server = target ?: readAccount().activeServer ?: return
        val active = server.id == readAccount().activeServer?.id
        val epoch = currentEpoch()
        val hadInResume = active && readResumeItems().any { it.id == item.id }
        val hadInHistory = readPersonal().personal.historyByServer[server.id]?.items?.any { it.id == item.id } == true
        applyResumeRemovedLocally(server.id, item, active, false, false, false)
        scope.launch {
            val repo = serverRepository()
            val ok = runCatching {
                resetResume(repo, playbackPositionDao(), server, item.id, (item.runTicks ?: 0L) / 10_000L)
            }.getOrDefault(false)
            if (epoch != currentEpoch()) return@launch
            if (ok) {
                if (active) onRefreshResumeFromServer(server)
            } else {
                applyResumeRemovedLocally(server.id, item, active, true, hadInResume, hadInHistory)
            }
        }
    }
}
