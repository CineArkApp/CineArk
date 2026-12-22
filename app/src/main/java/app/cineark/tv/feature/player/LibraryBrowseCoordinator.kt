package app.cineark.tv.feature.player

import android.app.Application
import app.cineark.tv.core.data.cache.BoundedLruMap
import app.cineark.tv.core.data.cache.LibraryCache
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryPage
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.feature.server.ServerRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/**
 * 媒体库目录浏览、排序筛选、分页加载与收藏列表协调器。
 * 独占维护 `libraryPageJob`、`libraryReloadJob`、`viewMemoryCache` 与 `activeLibrary*` 上下文。
 */
internal class LibraryBrowseCoordinator(
    private val appContext: Application,
    private val serverRepository: ServerRepository,
    private val settingsState: () -> AppSettingsStore.Settings,
    private val scope: CoroutineScope,
    private val readState: () -> MainUiState,
    private val updateState: ((MainUiState) -> MainUiState) -> Unit,
    private val currentEpoch: () -> Long,
    private val reportError: (String, Throwable) -> String,
) {
    private val viewMemoryCache = BoundedLruMap<String, LibraryPage>(24)
    private var activeLibraryParentId: String? = null
    private var activeLibraryTypes: List<ItemType> = listOf(ItemType.MOVIE, ItemType.SERIES)
    private var activeLibraryCacheViewId: String? = null
    private var activeLibrarySortBy: String = "DateCreated"
    private var activeLibrarySortOrder: String = "Descending"
    private var activeLibraryCollapseBoxSet: Boolean = false
    private var activeLibraryFilters: String? = null
    private var libraryPageJob: Job? = null
    private var libraryReloadJob: Job? = null

    /** 切换账号时取消媒体库加载任务并清空内存分页缓存。 */
    fun onAccountSwitched() {
        libraryReloadJob?.cancel()
        libraryPageJob?.cancel()
        activeLibraryCacheViewId = null
        viewMemoryCache.clear()
    }

    /** 清除内存视图缓存（响应设置页「清除本地缓存」）。 */
    fun clearMemoryCache() {
        viewMemoryCache.clear()
    }

    /** 载入收藏列表（首页「收藏」标签 / 收藏页）。 */
    fun loadFavorites() {
        val server = readState().activeServer ?: return
        val epoch = currentEpoch()
        scope.launch {
            val fav = runCatching { serverRepository.favorites(server) }.getOrNull() ?: return@launch
            if (epoch == currentEpoch()) {
                updateState { it.copy(favorites = fav) }
            }
        }
    }

    /** 进入「媒体库」标签时若目录尚未拉取则按需补拉服务器全部媒体库视图。 */
    fun refreshLibraryViewsIfNeeded() {
        val state = readState()
        val server = state.activeServer ?: return
        if (state.libraryViews.isNotEmpty()) return
        val epoch = currentEpoch()
        scope.launch {
            val views = runCatching { serverRepository.userViews(server) }.getOrDefault(emptyList())
            if (views.isNotEmpty() && epoch == currentEpoch() && readState().activeServer?.id == server.id) {
                updateState { it.copy(libraryViews = views) }
            }
        }
    }

    /**
     * 打开指定媒体库视图或全库分页浏览：
     * - `view != null`：打开对应 2:1 媒体库（如动画电影 723 / 外语电影 4079），首屏 100 条秒开 + 滚动分页加载全量。
     * - `view == null`：打开全库或指定类型汇总，同样支持从服务端分页拉取全库（不再受首页 48 条预览限制）。
     */
    fun openLibraryView(
        view: MediaLibraryView?,
        typeFilter: ItemType? = null,
    ) {
        val server = readState().activeServer ?: return
        val parentId = view?.id
        val types = when {
            view != null -> resolveLibraryViewTypes(view.collectionType)
            typeFilter != null -> listOf(typeFilter)
            else -> listOf(ItemType.MOVIE, ItemType.SERIES)
        }
        val (defaultSort, defaultDesc) = LibrarySortBy.fromSetting(settingsState().libraryDefaultSort)
        val sortByApi = defaultSort.apiValue
        val sortOrderApi = if (defaultDesc) "Descending" else "Ascending"
        val isDefaultAddedDesc = sortByApi == "DateCreated" && sortOrderApi == "Descending"
        val cacheId = view?.id ?: "all_${types.joinToString("_") { it.name }}"
        val cacheKey = "${server.id}:$cacheId:$sortByApi:$sortOrderApi"
        activeLibraryParentId = parentId
        activeLibraryTypes = types
        activeLibraryCacheViewId = cacheId
        activeLibrarySortBy = sortByApi
        activeLibrarySortOrder = sortOrderApi
        activeLibraryCollapseBoxSet = false
        activeLibraryFilters = null

        val memHit = viewMemoryCache[cacheKey]
        libraryPageJob?.cancel()
        libraryReloadJob?.cancel()
        libraryReloadJob = scope.launch {
            val initial = memHit?.items ?: if (isDefaultAddedDesc) LibraryCache.readView(appContext, server.id, cacheId) else null
            ensureActive()
            if (!initial.isNullOrEmpty()) {
                val initTotal = memHit?.totalCount ?: initial.size
                updateState {
                    it.copy(
                        libraryViewItems = initial,
                        libraryTotalCount = initTotal,
                        libraryHasMore = initial.size < initTotal,
                        libraryLoadingMore = false,
                        loading = false,
                        error = null,
                    )
                }
            } else {
                updateState {
                    it.copy(
                        loading = true,
                        error = null,
                        libraryViewItems = emptyList(),
                        libraryTotalCount = 0,
                        libraryHasMore = false,
                        libraryLoadingMore = false,
                    )
                }
            }
            runCatching {
                val firstPage = serverRepository.browsePage(
                    server = server,
                    parentId = parentId,
                    start = 0,
                    limit = 100,
                    types = types,
                    sortBy = sortByApi,
                    sortOrder = sortOrderApi,
                )
                // 非标准目录（如混合/合集/自定义视图）按指定类型查空时，自动回退拉取目录直属子项。
                if (view != null && types.isNotEmpty() && firstPage.items.isEmpty()) {
                    val directPage = serverRepository.browsePage(
                        server = server,
                        parentId = parentId,
                        start = 0,
                        limit = 100,
                        types = emptyList(),
                        sortBy = sortByApi,
                        sortOrder = sortOrderApi,
                    )
                    if (directPage.items.isNotEmpty()) {
                        activeLibraryTypes = emptyList()
                        directPage
                    } else firstPage
                } else firstPage
            }
                .onSuccess { page ->
                    ensureActive()
                    viewMemoryCache[cacheKey] = page
                    updateState {
                        it.copy(
                            libraryViewItems = page.items,
                            libraryTotalCount = page.totalCount,
                            libraryHasMore = page.items.size < page.totalCount && page.items.isNotEmpty(),
                            libraryLoadingMore = false,
                            loading = false,
                            error = null,
                        )
                    }
                    if (isDefaultAddedDesc) {
                        LibraryCache.writeView(appContext, server.id, cacheId, page.items)
                    }
                }
                .onFailure { e ->
                    ensureActive()
                    if (readState().libraryViewItems.isNullOrEmpty()) {
                        updateState { it.copy(loading = false, error = reportError("openLibraryView", e)) }
                    } else {
                        updateState { it.copy(loading = false) }
                    }
                }
        }
    }

    /** 媒体库排序 / 筛选 / 归组合集变更：向服务端全库重新拉取第 0 页，保证 4000+ 大库排序准确。 */
    fun reloadLibraryWithOptions(
        sortBy: String,
        descending: Boolean,
        collapseBoxSetItems: Boolean,
        filters: String?,
        typeOverride: ItemType? = null,
    ) {
        val server = readState().activeServer ?: return
        val parentId = activeLibraryParentId
        val types = if (typeOverride != null) listOf(typeOverride) else activeLibraryTypes
        val sortOrder = if (descending) "Descending" else "Ascending"
        activeLibrarySortBy = sortBy
        activeLibrarySortOrder = sortOrder
        activeLibraryCollapseBoxSet = collapseBoxSetItems
        activeLibraryFilters = filters
        val cacheId = activeLibraryCacheViewId
        libraryPageJob?.cancel()
        libraryReloadJob?.cancel()
        libraryReloadJob = scope.launch {
            updateState {
                it.copy(
                    loading = true,
                    error = null,
                    libraryLoadingMore = false,
                )
            }
            runCatching {
                serverRepository.browsePage(
                    server = server,
                    parentId = parentId,
                    start = 0,
                    limit = 100,
                    types = types,
                    sortBy = sortBy,
                    sortOrder = sortOrder,
                    collapseBoxSetItems = collapseBoxSetItems,
                    filters = filters,
                )
            }.onSuccess { page ->
                ensureActive()
                if (readState().activeServer?.id != server.id || activeLibraryCacheViewId != cacheId) return@onSuccess
                updateState {
                    it.copy(
                        libraryViewItems = page.items,
                        libraryTotalCount = page.totalCount,
                        libraryHasMore = page.items.size < page.totalCount && page.items.isNotEmpty(),
                        libraryLoadingMore = false,
                        loading = false,
                        error = null,
                    )
                }
            }.onFailure { e ->
                ensureActive()
                updateState { it.copy(loading = false, error = reportError("reloadLibraryWithOptions", e)) }
            }
        }
    }

    /** 媒体库滚动触底加载下一页（每次追加 100 条直到拉完 TotalRecordCount）。 */
    fun loadMoreLibrary() {
        val st = readState()
        val server = st.activeServer ?: return
        if (st.loading || st.libraryLoadingMore || !st.libraryHasMore) return
        val current = st.libraryViewItems ?: return
        val parentId = activeLibraryParentId
        val types = activeLibraryTypes
        val cacheId = activeLibraryCacheViewId
        val sortBy = activeLibrarySortBy
        val sortOrder = activeLibrarySortOrder
        val collapseBoxSet = activeLibraryCollapseBoxSet
        val filters = activeLibraryFilters
        libraryPageJob?.cancel()
        libraryPageJob = scope.launch {
            updateState { it.copy(libraryLoadingMore = true) }
            runCatching {
                serverRepository.browsePage(
                    server = server,
                    parentId = parentId,
                    start = current.size,
                    limit = 100,
                    types = types,
                    sortBy = sortBy,
                    sortOrder = sortOrder,
                    collapseBoxSetItems = collapseBoxSet,
                    filters = filters,
                )
            }.onSuccess { page ->
                ensureActive()
                if (readState().activeServer?.id != server.id ||
                    activeLibraryCacheViewId != cacheId ||
                    activeLibrarySortBy != sortBy ||
                    activeLibrarySortOrder != sortOrder ||
                    activeLibraryCollapseBoxSet != collapseBoxSet ||
                    activeLibraryFilters != filters
                ) {
                    return@onSuccess
                }
                val merged = (current + page.items).distinctBy { it.id }
                val total = maxOf(page.totalCount, merged.size)
                val hasMore = page.items.isNotEmpty() && merged.size < total
                if (cacheId != null && !collapseBoxSet && filters.isNullOrBlank()) {
                    viewMemoryCache["${server.id}:$cacheId:$sortBy:$sortOrder"] = LibraryPage(merged, total)
                }
                updateState {
                    it.copy(
                        libraryViewItems = merged,
                        libraryTotalCount = total,
                        libraryHasMore = hasMore,
                        libraryLoadingMore = false,
                    )
                }
            }.onFailure {
                ensureActive()
                updateState { it.copy(libraryLoadingMore = false) }
            }
        }
    }
}
