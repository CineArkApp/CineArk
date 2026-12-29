package app.cineark.tv.feature.library

import android.app.Application
import app.cineark.tv.core.data.cache.BoundedLruMap
import app.cineark.tv.core.data.cache.CachePolicy
import app.cineark.tv.feature.server.LibraryCache
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryPage
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.feature.server.ServerRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import app.cineark.tv.feature.state.AccountUiState
import app.cineark.tv.feature.state.LibraryUiState
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.cacheScope
import app.cineark.tv.feature.server.resolveLibraryViewTypes

/**
 * 媒体库目录浏览、排序筛选、分页加载与收藏列表协调器。
 * 独占维护 `libraryPageJob`、`libraryReloadJob`、`favoritesJob`、`viewMemoryCache` 与 `activeLibrary*` 上下文。
 */
internal class LibraryBrowseCoordinator(
    private val appContext: Application,
    private val serverRepository: ServerRepository,
    private val settingsState: () -> AppSettingsStore.Settings,
    private val scope: CoroutineScope,
    private val readAccount: () -> AccountUiState,
    private val readHomeLibraryViews: () -> List<MediaLibraryView>,
    private val readLibrary: () -> LibraryUiState,
    private val updateLibrary: ((LibraryUiState) -> LibraryUiState) -> Unit,
    private val updateFavorites: (List<LibraryItem>) -> Unit,
    private val updateHomeLibraryViews: (List<MediaLibraryView>) -> Unit,
    private val currentEpoch: () -> Long,
    private val reportError: (String, Throwable) -> String,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private data class CachedLibraryPage(
        val page: LibraryPage,
        val storedAtMs: Long,
        val effectiveTypes: List<ItemType>? = null,
    )

    private val viewMemoryCache = BoundedLruMap<String, CachedLibraryPage>(24)
    private var activeLibraryParentId: String? = null
    private var activeLibraryTypes: List<ItemType> = listOf(ItemType.MOVIE, ItemType.SERIES)
    private var activeLibraryTypeOverride: ItemType? = null
    private var activeLibraryCacheViewId: String? = null
    private var activeLibrarySortBy: String = "DateCreated"
    private var activeLibrarySortOrder: String = "Descending"
    private var activeLibraryCollapseBoxSet: Boolean = false
    private var activeLibraryFilters: String? = null
    private var libraryPageJob: Job? = null
    private var libraryReloadJob: Job? = null
    private var libraryViewsJob: Job? = null
    private var favoritesJob: Job? = null
    private var activeRevision = 0L

    private fun revision(serverId: String) = serverRepository.libraryRevisions.value[serverId] ?: 0L

    /** 离开媒体库期间只失效缓存，回到媒体库才刷新当前筛选（保留已翻页条数，避免返回后截断第 2 页以后的原焦点卡片）。 */
    suspend fun observeLibraryChanges() {
        serverRepository.libraryRevisions.collect {
            val id = readAccount().activeServer?.id ?: return@collect
            if (activeLibraryCacheViewId != null && activeRevision != revision(id)) {
                val preserveLimit = (readLibrary().libraryViewItems?.size ?: 100).coerceIn(100, 500)
                reloadLibraryWithOptions(
                    activeLibrarySortBy, activeLibrarySortOrder == "Descending",
                    activeLibraryCollapseBoxSet, activeLibraryFilters, activeLibraryTypeOverride,
                    minPageSize = preserveLimit,
                )
            }
        }
    }

    private fun buildCacheKey(
        accountScope: String,
        cacheId: String,
        sortBy: String,
        sortOrder: String,
        collapseBoxSet: Boolean,
        filters: String?,
    ): String = "$accountScope:$activeRevision:$cacheId:$sortBy:$sortOrder:$collapseBoxSet:${filters.orEmpty()}"

    private fun freshCachedEntry(key: String): CachedLibraryPage? {
        val hit = viewMemoryCache[key] ?: return null
        val age = clockMs() - hit.storedAtMs
        return if (age in 0L until CachePolicy.LIBRARY_VIEW_MEMORY_TTL_MS) hit else null
    }

    private fun freshCachedPage(key: String): LibraryPage? = freshCachedEntry(key)?.page

    /** 切换账号时取消媒体库与收藏加载任务并清空内存分页缓存。 */
    fun onAccountSwitched() {
        libraryReloadJob?.cancel()
        libraryPageJob?.cancel()
        libraryViewsJob?.cancel()
        favoritesJob?.cancel()
        activeLibraryCacheViewId = null
        activeLibraryTypeOverride = null
        viewMemoryCache.clear()
    }

    /** 取消在途媒体库/收藏加载任务，防止清缓存后立即回写。 */
    fun cancelBackgroundLoads() {
        libraryReloadJob?.cancel()
        libraryPageJob?.cancel()
        libraryViewsJob?.cancel()
        favoritesJob?.cancel()
    }

    /** 清除内存视图缓存（响应设置页「清除本地缓存」）。 */
    fun clearMemoryCache() {
        viewMemoryCache.clear()
    }

    /** 载入收藏列表（首页「收藏」标签 / 收藏页；取消旧请求并复用短周期缓存）。 */
    fun loadFavorites(forceRefresh: Boolean = false) {
        val server = readAccount().activeServer ?: return
        val epoch = currentEpoch()
        val version = revision(server.id)
        favoritesJob?.cancel()
        favoritesJob = scope.launch {
            val fav = try {
                serverRepository.favorites(server, forceRefresh = forceRefresh)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            } ?: return@launch
            ensureActive()
            if (epoch == currentEpoch() && readAccount().activeServer?.id == server.id && revision(server.id) == version) {
                updateFavorites(fav)
            }
        }
    }

    /** 进入「媒体库」标签时若目录尚未拉取则按需补拉服务器全部媒体库视图。 */
    fun refreshLibraryViewsIfNeeded() {
        val server = readAccount().activeServer ?: return
        if (readHomeLibraryViews().isNotEmpty()) return
        if (libraryViewsJob?.isActive == true) return
        val epoch = currentEpoch()
        libraryViewsJob = scope.launch {
            val views = try {
                serverRepository.userViews(server)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                emptyList()
            }
            ensureActive()
            if (views.isNotEmpty() && epoch == currentEpoch() && readAccount().activeServer?.id == server.id) {
                updateHomeLibraryViews(views)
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
        val server = readAccount().activeServer ?: return
        val parentId = view?.id
        val baseTypes = if (view != null) {
            resolveLibraryViewTypes(view.collectionType)
        } else {
            listOf(ItemType.MOVIE, ItemType.SERIES)
        }
        val initialTypeOverride = if (view == null) typeFilter else null
        val types = initialTypeOverride?.let { listOf(it) } ?: baseTypes
        val (defaultSort, defaultDesc) = LibrarySortBy.fromSetting(settingsState().libraryDefaultSort)
        val sortByApi = defaultSort.apiValue
        val sortOrderApi = if (defaultDesc) "Descending" else "Ascending"
        val isDefaultAddedDesc = sortByApi == "DateCreated" && sortOrderApi == "Descending"
        val cacheId = view?.id ?: "all_${types.joinToString("_") { it.name }}"
        val version = revision(server.id)
        activeRevision = version
        val cacheKey = buildCacheKey(server.cacheScope(), cacheId, sortByApi, sortOrderApi, collapseBoxSet = false, filters = null)
        val epoch = currentEpoch()
        activeLibraryParentId = parentId
        activeLibraryTypes = baseTypes
        activeLibraryTypeOverride = initialTypeOverride
        activeLibraryCacheViewId = cacheId
        activeLibrarySortBy = sortByApi
        activeLibrarySortOrder = sortOrderApi
        activeLibraryCollapseBoxSet = false
        activeLibraryFilters = null

        val freshEntry = freshCachedEntry(cacheKey)
        libraryPageJob?.cancel()
        libraryReloadJob?.cancel()
        if (freshEntry != null) {
            if (view != null) freshEntry.effectiveTypes?.let { activeLibraryTypes = it }
            val freshHit = freshEntry.page
            updateLibrary {
                it.copy(
                    libraryViewItems = freshHit.items,
                    libraryTotalCount = freshHit.totalCount,
                    libraryHasMore = freshHit.items.size < freshHit.totalCount && freshHit.items.isNotEmpty(),
                    libraryLoadingMore = false,
                    loading = false,
                    error = null,
                )
            }
            return
        }
        val staleMemHit = viewMemoryCache[cacheKey]?.page
        // 同步切换目标库状态，防止首帧短暂展示首页 items 或上一个库的旧列表并抢占焦点后失焦。
        if (staleMemHit != null && staleMemHit.items.isNotEmpty()) {
            updateLibrary {
                it.copy(
                    libraryViewItems = staleMemHit.items,
                    libraryTotalCount = staleMemHit.totalCount,
                    libraryHasMore = staleMemHit.items.size < staleMemHit.totalCount,
                    libraryLoadingMore = false,
                    loading = false,
                    error = null,
                )
            }
        } else {
            updateLibrary {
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
        libraryReloadJob = scope.launch {
            val initial = staleMemHit?.items ?: if (isDefaultAddedDesc && version == 0L) {
                LibraryCache.readView(
                    ctx = appContext,
                    serverId = server.id,
                    viewId = cacheId,
                    accountScope = server.cacheScope(),
                    hydrateBaseUrl = server.baseUrl,
                    hydrateToken = server.accessToken,
                    isEmby = server.type == app.cineark.tv.core.auth.store.db.ServerType.EMBY,
                )
            } else null
            ensureActive()
            if (epoch != currentEpoch() ||
                readAccount().activeServer?.id != server.id ||
                activeLibraryCacheViewId != cacheId ||
                activeLibraryTypeOverride != initialTypeOverride ||
                activeLibrarySortBy != sortByApi ||
                activeLibrarySortOrder != sortOrderApi ||
                activeLibraryCollapseBoxSet ||
                activeLibraryFilters != null
            ) {
                return@launch
            }
            if (staleMemHit == null && !initial.isNullOrEmpty()) {
                updateLibrary {
                    it.copy(
                        libraryViewItems = initial,
                        libraryTotalCount = initial.size,
                        libraryHasMore = false,
                        libraryLoadingMore = false,
                        loading = false,
                        error = null,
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
                        directPage to emptyList()
                    } else {
                        firstPage to types
                    }
                } else {
                    firstPage to types
                }
            }
                .onSuccess { (page, effectiveTypes) ->
                    ensureActive()
                    if (revision(server.id) != version) return@onSuccess
                    if (epoch != currentEpoch() ||
                        readAccount().activeServer?.id != server.id ||
                        activeLibraryCacheViewId != cacheId ||
                        activeLibraryTypeOverride != initialTypeOverride ||
                        activeLibrarySortBy != sortByApi ||
                        activeLibrarySortOrder != sortOrderApi ||
                        activeLibraryCollapseBoxSet ||
                        activeLibraryFilters != null
                    ) {
                        return@onSuccess
                    }
                    if (view != null) activeLibraryTypes = effectiveTypes
                    val stamp = clockMs()
                    val cachedEntry = CachedLibraryPage(page, stamp, if (view != null) effectiveTypes else null)
                    viewMemoryCache[cacheKey] = cachedEntry
                    val typeKey = effectiveTypes.joinToString("_") { it.name }
                    viewMemoryCache[buildCacheKey(server.cacheScope(), "$cacheId:$typeKey", sortByApi, sortOrderApi, false, null)] =
                        cachedEntry
                    updateLibrary {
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
                        LibraryCache.writeView(appContext, server.id, cacheId, server.cacheScope(), page.items)
                    }
                }
                .onFailure { e ->
                    if (e is CancellationException) throw e
                    ensureActive()
                    if (epoch != currentEpoch() ||
                        readAccount().activeServer?.id != server.id ||
                        activeLibraryCacheViewId != cacheId ||
                        activeLibraryTypeOverride != initialTypeOverride ||
                        activeLibrarySortBy != sortByApi ||
                        activeLibrarySortOrder != sortOrderApi ||
                        activeLibraryCollapseBoxSet ||
                        activeLibraryFilters != null
                    ) {
                        return@onFailure
                    }
                    if (readLibrary().libraryViewItems.isNullOrEmpty()) {
                        updateLibrary { it.copy(loading = false, error = reportError("openLibraryView", e)) }
                    } else {
                        updateLibrary { it.copy(loading = false) }
                    }
                }
        }
    }

    /** 媒体库排序 / 筛选 / 归组合集变更：优先命中未过期内存缓存，未命中时向服务端全库拉取第 0 页。 */
    fun reloadLibraryWithOptions(
        sortBy: String,
        descending: Boolean,
        collapseBoxSetItems: Boolean,
        filters: String?,
        typeOverride: ItemType? = null,
        minPageSize: Int = 100,
    ) {
        val server = readAccount().activeServer ?: return
        val epoch = currentEpoch()
        val parentId = activeLibraryParentId
        val types = if (typeOverride != null) listOf(typeOverride) else activeLibraryTypes
        val sortOrder = if (descending) "Descending" else "Ascending"
        val effectiveLimit = minPageSize.coerceIn(100, 500)
        val version = revision(server.id)
        activeRevision = version
        activeLibraryTypeOverride = typeOverride
        activeLibrarySortBy = sortBy
        activeLibrarySortOrder = sortOrder
        activeLibraryCollapseBoxSet = collapseBoxSetItems
        activeLibraryFilters = filters
        val cacheId = activeLibraryCacheViewId
        val typeKey = types.joinToString("_") { it.name }
        val cacheKey = cacheId?.let {
            buildCacheKey(server.cacheScope(), "$it:$typeKey", sortBy, sortOrder, collapseBoxSetItems, filters)
        }
        libraryPageJob?.cancel()
        libraryReloadJob?.cancel()
        val freshHit = cacheKey?.let(::freshCachedPage)?.takeIf {
            it.items.size >= effectiveLimit || it.items.size >= it.totalCount
        }
        if (freshHit != null) {
            updateLibrary {
                it.copy(
                    libraryViewItems = freshHit.items,
                    libraryTotalCount = freshHit.totalCount,
                    libraryHasMore = freshHit.items.size < freshHit.totalCount && freshHit.items.isNotEmpty(),
                    libraryLoadingMore = false,
                    loading = false,
                    error = null,
                )
            }
            return
        }
        libraryReloadJob = scope.launch {
            updateLibrary {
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
                    limit = effectiveLimit,
                    types = types,
                    sortBy = sortBy,
                    sortOrder = sortOrder,
                    collapseBoxSetItems = collapseBoxSetItems,
                    filters = filters,
                )
            }.onSuccess { page ->
                ensureActive()
                if (revision(server.id) != version) return@onSuccess
                if (epoch != currentEpoch() ||
                    readAccount().activeServer?.id != server.id ||
                    activeLibraryCacheViewId != cacheId ||
                    activeLibraryTypeOverride != typeOverride ||
                    activeLibrarySortBy != sortBy ||
                    activeLibrarySortOrder != sortOrder ||
                    activeLibraryCollapseBoxSet != collapseBoxSetItems ||
                    activeLibraryFilters != filters
                ) {
                    return@onSuccess
                }
                val stamp = clockMs()
                val cachedEntry = CachedLibraryPage(page, stamp, if (typeOverride == null && parentId != null) types else null)
                if (cacheKey != null) {
                    viewMemoryCache[cacheKey] = cachedEntry
                }
                val canUpdateBaseKey = cacheId != null && !collapseBoxSetItems && filters.isNullOrBlank() &&
                    ((parentId != null && typeOverride == null) || cacheId == "all_$typeKey")
                if (canUpdateBaseKey) {
                    viewMemoryCache[buildCacheKey(server.cacheScope(), cacheId!!, sortBy, sortOrder, false, null)] = cachedEntry
                }
                updateLibrary {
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
                if (e is CancellationException) throw e
                ensureActive()
                if (epoch != currentEpoch() ||
                    readAccount().activeServer?.id != server.id ||
                    activeLibraryCacheViewId != cacheId ||
                    activeLibraryTypeOverride != typeOverride ||
                    activeLibrarySortBy != sortBy ||
                    activeLibrarySortOrder != sortOrder ||
                    activeLibraryCollapseBoxSet != collapseBoxSetItems ||
                    activeLibraryFilters != filters
                ) {
                    return@onFailure
                }
                updateLibrary { it.copy(loading = false, error = reportError("reloadLibraryWithOptions", e)) }
            }
        }
    }

    /** 媒体库滚动触底加载下一页（每次追加 100 条直到拉完 TotalRecordCount）。 */
    fun loadMoreLibrary() {
        val server = readAccount().activeServer ?: return
        val st = readLibrary()
        if (st.loading || st.libraryLoadingMore || !st.libraryHasMore) return
        val current = st.libraryViewItems ?: return
        val version = revision(server.id)
        if (version != activeRevision) return
        val epoch = currentEpoch()
        val parentId = activeLibraryParentId
        val typeOverride = activeLibraryTypeOverride
        val types = if (typeOverride != null) listOf(typeOverride) else activeLibraryTypes
        val cacheId = activeLibraryCacheViewId
        val sortBy = activeLibrarySortBy
        val sortOrder = activeLibrarySortOrder
        val collapseBoxSet = activeLibraryCollapseBoxSet
        val filters = activeLibraryFilters
        libraryPageJob?.cancel()
        libraryPageJob = scope.launch {
            updateLibrary { it.copy(libraryLoadingMore = true) }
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
                if (revision(server.id) != version) return@onSuccess
                if (epoch != currentEpoch() ||
                    readAccount().activeServer?.id != server.id ||
                    activeLibraryCacheViewId != cacheId ||
                    activeLibraryTypeOverride != typeOverride ||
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
                if (cacheId != null) {
                    val mergedPage = LibraryPage(merged, total)
                    val stamp = clockMs()
                    val cachedEntry = CachedLibraryPage(mergedPage, stamp, if (typeOverride == null && parentId != null) types else null)
                    val typeKey = types.joinToString("_") { it.name }
                    viewMemoryCache[buildCacheKey(server.cacheScope(), "$cacheId:$typeKey", sortBy, sortOrder, collapseBoxSet, filters)] =
                        cachedEntry
                    val canUpdateBaseKey = !collapseBoxSet && filters.isNullOrBlank() &&
                        ((parentId != null && typeOverride == null) || cacheId == "all_$typeKey")
                    if (canUpdateBaseKey) {
                        viewMemoryCache[buildCacheKey(server.cacheScope(), cacheId, sortBy, sortOrder, false, null)] =
                            cachedEntry
                    }
                }
                updateLibrary {
                    it.copy(
                        libraryViewItems = merged,
                        libraryTotalCount = total,
                        libraryHasMore = hasMore,
                        libraryLoadingMore = false,
                    )
                }
            }.onFailure { e ->
                if (e is CancellationException) throw e
                ensureActive()
                if (epoch == currentEpoch() &&
                    readAccount().activeServer?.id == server.id &&
                    activeLibraryCacheViewId == cacheId &&
                    activeLibraryTypeOverride == typeOverride &&
                    activeLibrarySortBy == sortBy &&
                    activeLibrarySortOrder == sortOrder &&
                    activeLibraryCollapseBoxSet == collapseBoxSet &&
                    activeLibraryFilters == filters
                ) {
                    updateLibrary { it.copy(libraryLoadingMore = false) }
                }
            }
        }
    }
}
