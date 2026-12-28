package app.cineark.tv.feature.details

import app.cineark.tv.feature.metadata.AggregatedMetadata
import app.cineark.tv.feature.metadata.providers.ExternalVideoProvider
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.state.DetailsUiState
import app.cineark.tv.feature.state.PersonDetailsState

/** 单级详情页快照（保留原始可空 detailServer，不经过 activeServer 回退）。 */
internal data class DetailSnapshot(
    val detailServer: MediaServer?,
    val currentItem: LibraryItem?,
    val currentItemFavoriteOverride: Boolean?,
    val metadata: AggregatedMetadata?,
    val similarItems: List<LibraryItem>,
    val seasons: List<LibraryItem>,
    val episodes: List<LibraryItem>,
    val selectedSeasonId: String?,
    val lastPlayedEpisodeId: String? = null,
    val detailsPreviewEpisode: LibraryItem?,
    val externalVideos: List<ExternalVideoProvider.ExternalVideo>,
)

/**
 * 详情页与演职员页导航快照栈。
 * 唯一持有详情栈与人物栈；纯内存数据结构，不启动协程、不持有仓库。
 */
internal class DetailsSnapshotStack {
    private val detailBackStack = ArrayDeque<DetailSnapshot>()
    private val personBackStack = ArrayDeque<PersonDetailsState>()

    /** 若当前状态具备有效详情（条目或元数据非空），按原样压入详情快照与可空 detailServer。 */
    fun pushDetail(state: DetailsUiState, detailServer: MediaServer?): Boolean {
        if (state.currentItem == null && state.metadata == null) return false
        detailBackStack.addLast(
            DetailSnapshot(
                detailServer = detailServer,
                currentItem = state.currentItem,
                currentItemFavoriteOverride = state.currentItemFavoriteOverride,
                metadata = state.metadata,
                similarItems = state.similarItems,
                seasons = state.seasons,
                episodes = state.episodes,
                selectedSeasonId = state.selectedSeasonId,
                lastPlayedEpisodeId = state.lastPlayedEpisodeId,
                detailsPreviewEpisode = state.detailsPreviewEpisode,
                externalVideos = state.externalVideos,
            ),
        )
        return true
    }

    /** 弹出最近一级详情快照；栈空返回 null。 */
    fun popDetail(): DetailSnapshot? = detailBackStack.removeLastOrNull()

    /** 若当前存在演职员详情状态则压入人物栈。 */
    fun pushPerson(state: DetailsUiState): Boolean {
        val cur = state.personDetails ?: return false
        personBackStack.addLast(cur)
        return true
    }

    /** 弹出最近一级演职员快照；栈空返回 null。 */
    fun popPerson(): PersonDetailsState? = personBackStack.removeLastOrNull()

    /** 清空详情栈与演职员栈。 */
    fun clear() {
        detailBackStack.clear()
        personBackStack.clear()
    }

    /** 移除已删除账号对应的历史详情与演职员快照，避免返回栈恢复已删账号数据。 */
    fun removeServerSnapshots(serverId: String) {
        detailBackStack.removeAll { it.detailServer?.id == serverId }
        personBackStack.removeAll { it.server?.id == serverId }
    }

    companion object {
        /** 纯状态恢复函数：仅写回快照字段并清空跨服版本、加载和错误，保留当前账号的新首页数据。 */
        fun restoreDetailState(current: DetailsUiState, snapshot: DetailSnapshot): DetailsUiState =
            current.copy(
                detailServer = snapshot.detailServer,
                currentItem = snapshot.currentItem,
                currentItemFavoriteOverride = snapshot.currentItemFavoriteOverride,
                metadata = snapshot.metadata,
                similarItems = snapshot.similarItems,
                seasons = snapshot.seasons,
                episodes = snapshot.episodes,
                selectedSeasonId = snapshot.selectedSeasonId,
                lastPlayedEpisodeId = snapshot.lastPlayedEpisodeId,
                detailsPreviewEpisode = snapshot.detailsPreviewEpisode,
                externalVideos = snapshot.externalVideos,
                crossServerVersions = emptyList(),
                crossServerSearching = false,
                crossServerServerCount = 0,
                failedVersionServers = emptyList(),
                loading = false,
                error = null,
            )

        /** 纯状态恢复函数：独立恢复演职员详情状态，不影响当前详情或首页字段。 */
        fun restorePersonState(current: DetailsUiState, snapshot: PersonDetailsState): DetailsUiState =
            current.copy(personDetails = snapshot)
    }
}
