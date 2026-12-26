package app.cineark.tv.feature.home

import app.cineark.tv.core.data.home.ChartMediaType
import app.cineark.tv.core.data.home.ChartSource
import app.cineark.tv.core.data.home.ChartWork
import app.cineark.tv.core.data.home.HomeChartRow
import app.cineark.tv.feature.server.HomeLibrarySection
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaLibraryView
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import app.cineark.tv.feature.state.DashboardTab
import app.cineark.tv.feature.state.orderFavoriteDashboardTypes

class DashboardSectionsTest {
    private fun item(id: String, type: ItemType) = LibraryItem(id = id, name = "Item $id", type = type)

    private fun view(id: String, name: String = "View $id") = MediaLibraryView(id = id, name = name)

    private fun chart(key: String, vararg workIds: String) = HomeChartRow(
        key = key,
        title = "Chart $key",
        isLandscape = false,
        works = workIds.map { id ->
            ChartWork(
                source = ChartSource.TMDB,
                mediaType = ChartMediaType.MOVIE,
                id = id,
                title = "Work $id",
            )
        },
    )

    private fun expectedHomeLazyColumnKeys(
        showHero: Boolean,
        resumeItems: List<LibraryItem>,
        libraryViews: List<MediaLibraryView>,
        homeCharts: List<HomeChartRow>,
        librarySections: List<HomeLibrarySection>,
        orderedTypes: List<ItemType>,
    ): List<String> = buildList {
        if (showHero) add(DASHBOARD_RETURN_HERO_SECTION)
        if (resumeItems.isNotEmpty()) add(DASHBOARD_RESUME_SECTION_KEY)
        if (libraryViews.isNotEmpty()) add(DASHBOARD_VIEWS_SECTION_KEY)
        homeCharts.forEach { add(dashboardChartSectionKey(it.key)) }
        if (librarySections.isNotEmpty()) {
            librarySections.forEach { add(dashboardLibrarySectionKey(it.view.id)) }
        } else if (orderedTypes.isNotEmpty()) {
            orderedTypes.forEach { add(dashboardTypeSectionKey(it)) }
        }
        add(DASHBOARD_BOTTOM_SPACER_KEY)
    }

    @Test
    fun homeWithHeroPlacesHeroFirstAndSelectsFirstBodySectionByPriority() {
        val hero = listOf(item("h1", ItemType.MOVIE), item("h2", ItemType.SERIES))
        val resume = listOf(item("r1", ItemType.EPISODE))
        val views = listOf(view("v1"), view("v2"))
        val charts = listOf(chart("tmdb_hot", "w1", "w2"), chart("douban_top", "w3"))
        val libSec = listOf(HomeLibrarySection(view("lib1", "电影库"), listOf(item("s1", ItemType.MOVIE))))
        val fallbackItems = listOf(item("f1", ItemType.SERIES), item("f2", ItemType.MOVIE))
        val typeGroups = groupHomeDashboardItems(fallbackItems, useTypeGroups = true)
        val orderedTypes = orderHomeDashboardTypes(typeGroups)

        assertEquals(
            DASHBOARD_RESUME_SECTION_KEY,
            resolveFirstHomeBodySectionKey(resume, views, charts, libSec, orderedTypes),
        )
        assertEquals(
            DASHBOARD_VIEWS_SECTION_KEY,
            resolveFirstHomeBodySectionKey(emptyList(), views, charts, libSec, orderedTypes),
        )
        assertEquals(
            "chart_tmdb_hot",
            resolveFirstHomeBodySectionKey(emptyList(), emptyList(), charts, libSec, orderedTypes),
        )
        assertEquals(
            "sec_lib1",
            resolveFirstHomeBodySectionKey(emptyList(), emptyList(), emptyList(), libSec, orderedTypes),
        )
        assertEquals(
            "type_MOVIE",
            resolveFirstHomeBodySectionKey(emptyList(), emptyList(), emptyList(), emptyList(), orderedTypes),
        )
        assertNull(
            resolveFirstHomeBodySectionKey(emptyList(), emptyList(), emptyList(), emptyList(), emptyList()),
        )

        val entries = buildHomeDashboardSectionEntries(
            showHero = true,
            heroItems = hero,
            resumeItems = resume,
            libraryViews = views,
            homeCharts = charts,
            librarySections = libSec,
            orderedTypes = emptyList(),
            groups = emptyMap(),
        )
        val indexMap = indexDashboardSections(entries)
        val lazyKeys = expectedHomeLazyColumnKeys(
            showHero = true,
            resumeItems = resume,
            libraryViews = views,
            homeCharts = charts,
            librarySections = libSec,
            orderedTypes = emptyList(),
        )

        assertEquals(
            listOf("hero", "resume", "views", "chart_tmdb_hot", "chart_douban_top", "sec_lib1"),
            entries.map { it.sectionKey },
        )
        assertEquals(entries.indices.toList(), entries.map { it.columnIndex })
        assertEquals(lazyKeys.dropLast(1), entries.map { it.sectionKey })
        assertEquals(DASHBOARD_BOTTOM_SPACER_KEY, lazyKeys.last())
        assertFalse(indexMap.containsKey(DASHBOARD_BOTTOM_SPACER_KEY))
        entries.forEachIndexed { idx, entry ->
            assertEquals(idx, indexMap[entry.sectionKey])
            assertEquals(lazyKeys[idx], entry.sectionKey)
        }
        assertFalse(entries[0].hasViewAllTail)
        assertTrue(entries.last().hasViewAllTail)
    }

    @Test
    fun hiddenHeroAndSparseSectionsKeepContiguousColumnIndicesAndExcludeBottomSpacer() {
        val charts = listOf(chart("douban_hot", "c1", "c2"))
        val items = listOf(
            item("m1", ItemType.MOVIE),
            item("s1", ItemType.SERIES),
        )
        val groups = groupHomeDashboardItems(items, useTypeGroups = true)
        val orderedTypes = orderHomeDashboardTypes(groups)

        val firstKey = resolveFirstHomeBodySectionKey(
            resumeItems = emptyList(),
            libraryViews = emptyList(),
            homeCharts = charts,
            librarySections = emptyList(),
            orderedTypes = orderedTypes,
        )
        val entries = buildHomeDashboardSectionEntries(
            showHero = false,
            heroItems = listOf(item("ignored_hero", ItemType.MOVIE)),
            resumeItems = emptyList(),
            libraryViews = emptyList(),
            homeCharts = charts,
            librarySections = emptyList(),
            orderedTypes = orderedTypes,
            groups = groups,
        )
        val indexMap = indexDashboardSections(entries)
        val lazyKeys = expectedHomeLazyColumnKeys(
            showHero = false,
            resumeItems = emptyList(),
            libraryViews = emptyList(),
            homeCharts = charts,
            librarySections = emptyList(),
            orderedTypes = orderedTypes,
        )

        assertEquals("chart_douban_hot", firstKey)
        assertEquals(listOf("chart_douban_hot", "type_MOVIE", "type_SERIES"), entries.map { it.sectionKey })
        assertEquals(listOf(0, 1, 2), entries.map { it.columnIndex })
        assertEquals(0, indexMap[firstKey])
        assertEquals(lazyKeys.dropLast(1), entries.map { it.sectionKey })
        assertFalse(entries.any { it.sectionKey == DASHBOARD_RETURN_HERO_SECTION })
        assertFalse(entries.any { it.sectionKey == DASHBOARD_BOTTOM_SPACER_KEY })

        val missingSectionFallback = resolveDashboardReturnTarget(
            DashboardReturnFocus("resume", "gone", fallbackIndex = 2),
            entries,
        )
        assertEquals(
            ResolvedDashboardReturnTarget(
                sectionKey = "chart_douban_hot",
                columnIndex = 0,
                itemIndex = 0,
                isHero = false,
            ),
            missingSectionFallback,
        )
    }

    @Test
    fun librarySectionsUseSecPrefixAndSuppressDuplicateTypeGroups() {
        val secA = HomeLibrarySection(view("v_movie", "电影"), listOf(item("m1", ItemType.MOVIE), item("m2", ItemType.MOVIE)))
        val secB = HomeLibrarySection(view("v_anime", "动画"), emptyList())
        val rawItems = listOf(item("m1", ItemType.MOVIE), item("s1", ItemType.SERIES))

        val groups = groupHomeDashboardItems(rawItems, useTypeGroups = false)
        val orderedTypes = orderHomeDashboardTypes(groups)
        val entries = buildHomeDashboardSectionEntries(
            showHero = false,
            heroItems = emptyList(),
            resumeItems = emptyList(),
            libraryViews = emptyList(),
            homeCharts = emptyList(),
            librarySections = listOf(secA, secB),
            orderedTypes = orderedTypes,
            groups = groups,
        )

        assertTrue(groups.isEmpty())
        assertTrue(orderedTypes.isEmpty())
        assertEquals(listOf("sec_v_movie", "sec_v_anime"), entries.map { it.sectionKey })
        assertEquals(listOf("m1", "m2"), entries[0].itemKeys)
        assertTrue(entries[0].hasViewAllTail)
        assertTrue(entries[1].hasViewAllTail)
        assertFalse(entries.any { it.sectionKey.startsWith("type_") })

        val viewAllTarget = resolveDashboardReturnTarget(
            DashboardReturnFocus("sec_v_movie", DASHBOARD_RETURN_VIEW_ALL_KEY, fallbackIndex = 2),
            entries,
        )
        assertEquals(ResolvedDashboardReturnTarget("sec_v_movie", 0, 2, false), viewAllTarget)
        val emptySectionViewAll = resolveDashboardReturnTarget(
            DashboardReturnFocus("sec_v_anime", DASHBOARD_RETURN_VIEW_ALL_KEY, fallbackIndex = 0),
            entries,
        )
        assertEquals(ResolvedDashboardReturnTarget("sec_v_anime", 1, 0, false), emptySectionViewAll)
    }

    @Test
    fun noLibrarySectionsUsesTypeGroupsWithOrderUnknownAppendAndViewAllTail() {
        val rawItems = listOf(
            item("o1", ItemType.OTHER),
            item("e1", ItemType.EPISODE),
            item("s1", ItemType.SERIES),
            item("m1", ItemType.MOVIE),
            item("m2", ItemType.MOVIE),
            item("mu1", ItemType.MUSIC),
        )
        val groups = groupHomeDashboardItems(rawItems, useTypeGroups = true)
        val orderedTypes = orderHomeDashboardTypes(groups)
        assertEquals(
            listOf(ItemType.MOVIE, ItemType.SERIES, ItemType.EPISODE, ItemType.MUSIC, ItemType.OTHER),
            orderedTypes,
        )
        assertEquals(listOf("m1", "m2"), groups[ItemType.MOVIE]?.map { it.id })

        // 验证未列入默认排序常量的未知类型按出现顺序追加到末尾。
        val customOrdered = orderHomeDashboardTypes(
            groups = groups,
            typeOrder = listOf(ItemType.MOVIE, ItemType.SERIES),
        )
        assertEquals(
            listOf(ItemType.MOVIE, ItemType.SERIES, ItemType.OTHER, ItemType.EPISODE, ItemType.MUSIC),
            customOrdered,
        )

        val entries = buildHomeDashboardSectionEntries(
            showHero = false,
            heroItems = emptyList(),
            resumeItems = emptyList(),
            libraryViews = emptyList(),
            homeCharts = emptyList(),
            librarySections = emptyList(),
            orderedTypes = orderedTypes,
            groups = groups,
        )
        assertEquals(
            listOf("type_MOVIE", "type_SERIES", "type_EPISODE", "type_MUSIC", "type_OTHER"),
            entries.map { it.sectionKey },
        )
        assertTrue(entries.all { it.hasViewAllTail })
        assertEquals(listOf("m1", "m2"), entries.first().itemKeys)

        val emptyGroups = groupHomeDashboardItems(emptyList(), useTypeGroups = true)
        assertTrue(emptyGroups.isEmpty())
        assertTrue(orderHomeDashboardTypes(emptyGroups).isEmpty())
        assertTrue(
            buildHomeDashboardSectionEntries(
                showHero = false,
                heroItems = emptyList(),
                resumeItems = emptyList(),
                libraryViews = emptyList(),
                homeCharts = emptyList(),
                librarySections = emptyList(),
                orderedTypes = emptyList(),
                groups = emptyGroups,
            ).isEmpty(),
        )
    }

    @Test
    fun sharedItemIdsBetweenFavoritesAndHomeResolveBySectionAndKeepDistinctKeys() {
        val sharedMovie = item("shared-1", ItemType.MOVIE)
        val extraMovie = item("shared-2", ItemType.MOVIE)
        val sharedEpisode = item("ep-1", ItemType.EPISODE)
        val sharedSeries = item("series-1", ItemType.SERIES)

        val favItems = listOf(sharedSeries, sharedEpisode, extraMovie, sharedMovie)
        val favGroups = groupFavoriteDashboardItems(favItems)
        val favTypes = orderFavoriteDashboardTypes(favGroups)
        val favEntries = buildFavoriteDashboardSectionEntries(favTypes, favGroups)

        // 收藏页按 FAVORITES_TYPE_ORDER 排序：MOVIE → EPISODE → SERIES。
        assertEquals(listOf(ItemType.MOVIE, ItemType.EPISODE, ItemType.SERIES), favTypes)
        assertEquals(listOf("MOVIE", "EPISODE", "SERIES"), favTypes.map(::dashboardFavoriteLayoutKey))
        assertEquals(listOf("fav_MOVIE", "fav_EPISODE", "fav_SERIES"), favEntries.map { it.sectionKey })
        assertEquals(listOf(0, 1, 2), favEntries.map { it.columnIndex })
        assertEquals(listOf("shared-2", "shared-1"), favEntries[0].itemKeys)
        assertTrue(favEntries.none { it.hasViewAllTail })

        // 验证收藏排序也保留未知类型追加规则。
        val customFavTypes = orderFavoriteDashboardTypes(favGroups, typeOrder = listOf(ItemType.MOVIE))
        assertEquals(listOf(ItemType.MOVIE, ItemType.SERIES, ItemType.EPISODE), customFavTypes)

        val homeEntries = buildHomeDashboardSectionEntries(
            showHero = true,
            heroItems = listOf(sharedMovie),
            resumeItems = listOf(extraMovie, sharedMovie),
            libraryViews = emptyList(),
            homeCharts = emptyList(),
            librarySections = listOf(HomeLibrarySection(view("v1"), listOf(sharedMovie, extraMovie))),
            orderedTypes = emptyList(),
            groups = emptyMap(),
        )

        // 同 ID 条目在收藏与首页各分区中严格按 sectionKey + itemKey 定位。
        assertEquals(
            ResolvedDashboardReturnTarget("fav_MOVIE", columnIndex = 0, itemIndex = 1, isHero = false),
            resolveDashboardReturnTarget(DashboardReturnFocus("fav_MOVIE", "shared-1", fallbackIndex = 0), favEntries),
        )
        assertEquals(
            ResolvedDashboardReturnTarget("resume", columnIndex = 1, itemIndex = 1, isHero = false),
            resolveDashboardReturnTarget(DashboardReturnFocus("resume", "shared-1", fallbackIndex = 0), homeEntries),
        )
        assertEquals(
            ResolvedDashboardReturnTarget("sec_v1", columnIndex = 2, itemIndex = 0, isHero = false),
            resolveDashboardReturnTarget(DashboardReturnFocus("sec_v1", "shared-1", fallbackIndex = 1), homeEntries),
        )
        // 目标条目被移除时，同分区按 fallbackIndex 回退；整个分区被移除时回退至首个可用分区第 0 项。
        assertEquals(
            ResolvedDashboardReturnTarget("fav_MOVIE", columnIndex = 0, itemIndex = 1, isHero = false),
            resolveDashboardReturnTarget(DashboardReturnFocus("fav_MOVIE", "removed-id", fallbackIndex = 5), favEntries),
        )
        assertEquals(
            ResolvedDashboardReturnTarget("fav_MOVIE", columnIndex = 0, itemIndex = 0, isHero = false),
            resolveDashboardReturnTarget(DashboardReturnFocus("fav_MUSIC", "m-gone", fallbackIndex = 0), favEntries),
        )
        // 首页非 Hero 分区丢失时回退到首个非 Hero 分区，不回退到 Hero。
        assertEquals(
            ResolvedDashboardReturnTarget("resume", columnIndex = 1, itemIndex = 0, isHero = false),
            resolveDashboardReturnTarget(DashboardReturnFocus("sec_removed", "shared-1", fallbackIndex = 0), homeEntries),
        )
    }

    @Test
    fun dashboardTopBarVisibilityAndFocusGateRespectScrollOffset() {
        // 首页顶部（index=0 且偏移 < 120）时顶栏可见且允许聚焦。
        assertTrue(shouldShowDashboardTopBar(DashboardTab.HOME, 0, 0, topBarFocused = false))
        assertTrue(canDashboardTopBarAcceptFocus(DashboardTab.HOME, 0, 0, topBarFocused = false))
        assertTrue(canDashboardTopBarAcceptFocus(DashboardTab.HOME, 0, DASHBOARD_TOPBAR_SCROLL_OFFSET_LIMIT_PX - 1, topBarFocused = false))

        // 首页仍在 index=0（Hero 残留在视口边缘）但向下滚动已达到阈值时，顶栏隐藏且禁止被 2D 焦点搜索跳入。
        assertFalse(shouldShowDashboardTopBar(DashboardTab.HOME, 0, DASHBOARD_TOPBAR_SCROLL_OFFSET_LIMIT_PX, topBarFocused = false))
        assertFalse(canDashboardTopBarAcceptFocus(DashboardTab.HOME, 0, DASHBOARD_TOPBAR_SCROLL_OFFSET_LIMIT_PX, topBarFocused = false))
        assertFalse(canDashboardTopBarAcceptFocus(DashboardTab.HOME, 0, 480, topBarFocused = false))
        assertFalse(canDashboardTopBarAcceptFocus(DashboardTab.HOME, 1, 0, topBarFocused = false))

        // 显式请求回顶栏聚焦或顶栏已处于焦点内时临时放行，保证回顶/返回焦点恢复链路正常。
        assertTrue(canDashboardTopBarAcceptFocus(DashboardTab.HOME, 1, 0, topBarFocused = false, requestingTopBarFocus = true))
        assertTrue(shouldShowDashboardTopBar(DashboardTab.HOME, 1, 0, topBarFocused = true))
        assertTrue(canDashboardTopBarAcceptFocus(DashboardTab.HOME, 1, 0, topBarFocused = true))

        // 非首页标签（媒体库 / 收藏）始终保持顶栏可见且可聚焦。
        assertTrue(shouldShowDashboardTopBar(DashboardTab.LIBRARY, 3, 240, topBarFocused = false))
        assertTrue(canDashboardTopBarAcceptFocus(DashboardTab.LIBRARY, 3, 240, topBarFocused = false))
        assertTrue(shouldShowDashboardTopBar(DashboardTab.FAVORITES, 2, 180, topBarFocused = false))
        assertTrue(canDashboardTopBarAcceptFocus(DashboardTab.FAVORITES, 2, 180, topBarFocused = false))
    }

    @Test
    fun retryTopBarReturnFocusReadsLiveFocusStateAndClearsRequestingFlag() = runBlocking {
        var focused = false
        var focusedCallbacks = 0
        val requestingTransitions = mutableListOf<Boolean>()
        val attemptsOk = retryTopBarReturnFocus(
            maxAttempts = 5,
            delayMs = 1L,
            onRequestFocus = { focused = true },
            isTopBarFocused = { focused },
            onFocused = { focusedCallbacks++ },
            onSetRequesting = { requestingTransitions += it },
        )
        assertEquals(1, attemptsOk)
        assertEquals(1, focusedCallbacks)
        assertEquals(listOf(true, false), requestingTransitions)

        // 始终未拿到焦点时最多重试 maxAttempts 次并复位 requesting 标志
        val exhaustedTransitions = mutableListOf<Boolean>()
        var exhaustedCallbacks = 0
        val attemptsMiss = retryTopBarReturnFocus(
            maxAttempts = 3,
            delayMs = 1L,
            onRequestFocus = {},
            isTopBarFocused = { false },
            onFocused = { exhaustedCallbacks++ },
            onSetRequesting = { exhaustedTransitions += it },
        )
        assertEquals(3, attemptsMiss)
        assertEquals(0, exhaustedCallbacks)
        assertEquals(listOf(true, false), exhaustedTransitions)
    }
}
