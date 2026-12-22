package app.cineark.tv.app

import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.di.AppGraph
import app.cineark.tv.feature.server.MediaServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MainActivityRoutingTest {

    @Test
    fun postLoginRouteLandsOnDashboardInsteadOfPlayer() {
        val route = MainActivity.postLoginRoute()
        assertEquals(MainActivity.Route.Dashboard, route)
        assertNotEquals(MainActivity.Route.Player, route)
    }

    @Test
    fun resolveTmdbKeyPrefersUserSettingOverBuildConfig() {
        assertEquals("user-key", AppGraph.resolveTmdbKey("  user-key  ", "build-key"))
        assertEquals("build-key", AppGraph.resolveTmdbKey("   ", "  build-key "))
        assertEquals("", AppGraph.resolveTmdbKey("", "  "))
    }

    @Test
    fun navStateReturnsToDashboardFromDetailsSearchLibraryAndWhoIsWatching() {
        val root = MainActivity.NavState()
        assertEquals(MainActivity.Route.Dashboard, root.active(hasServers = true))
        assertFalse(root.canHandleBack(hasServers = true))

        for (dest in listOf(
            MainActivity.Route.Details,
            MainActivity.Route.Search,
            MainActivity.Route.Library,
            MainActivity.Route.Settings,
            MainActivity.Route.WhoIsWatching,
        )) {
            val pushed = root.push(dest, hasServers = true)
            assertEquals(dest, pushed.active(hasServers = true))
            assertTrue("进入 $dest 后应可拦截返回", pushed.canHandleBack(hasServers = true))
            val popped = pushed.pop(hasServers = true, hasCurrentItem = true)
            assertEquals("从 $dest 返回应回到 Dashboard", MainActivity.Route.Dashboard, popped.active(hasServers = true))
        }
    }

    @Test
    fun navStatePopsMultiStepPlayerAndAccountFlowsInOrder() {
        var nav = MainActivity.NavState()
        nav = nav.push(MainActivity.Route.Search, hasServers = true)
        nav = nav.push(MainActivity.Route.Details, hasServers = true)
        nav = nav.push(MainActivity.Route.Player, hasServers = true)
        assertEquals(MainActivity.Route.Player, nav.active(true))

        nav = nav.pop(hasServers = true, hasCurrentItem = true)
        assertEquals(MainActivity.Route.Details, nav.active(true))
        nav = nav.push(MainActivity.Route.PersonDetails, hasServers = true)
        assertEquals(MainActivity.Route.PersonDetails, nav.active(true))
        nav = nav.pop(hasServers = true, hasCurrentItem = true)
        assertEquals(MainActivity.Route.Details, nav.active(true))
        nav = nav.pop(hasServers = true, hasCurrentItem = true)
        assertEquals(MainActivity.Route.Search, nav.active(true))
        nav = nav.pop(hasServers = true, hasCurrentItem = true)
        assertEquals(MainActivity.Route.Dashboard, nav.active(true))
        assertFalse(nav.canHandleBack(true))

        // 谁在看 -> 添加账号 -> BACK -> 谁在看 -> BACK -> Dashboard
        nav = nav.push(MainActivity.Route.WhoIsWatching, hasServers = true)
        nav = nav.push(MainActivity.Route.AddAccount, hasServers = true)
        nav = nav.pop(hasServers = true, hasCurrentItem = false)
        assertEquals(MainActivity.Route.WhoIsWatching, nav.active(true))
        nav = nav.pop(hasServers = true, hasCurrentItem = false)
        assertEquals(MainActivity.Route.Dashboard, nav.active(true))
    }

    @Test
    fun navStateFirstLaunchWithNoServersDoesNotTrapBack() {
        val emptyStart = MainActivity.NavState()
        assertEquals(MainActivity.Route.AddAccount, emptyStart.active(hasServers = false))
        assertFalse("无账号首屏 AddAccount 按返回应允许退出应用", emptyStart.canHandleBack(hasServers = false))
    }

    @Test
    fun displayUserNamePrefersUsernameAndAvoidsRawUuid() {
        val withUser = MediaServer(
            id = "s1", name = "家庭媒体库", baseUrl = "https://example.com",
            type = ServerType.EMBY, userId = "c8f1a2b3c4d5e6f708192a3b4c5d6e7f", username = "demo_user",
        )
        assertEquals("demo_user", MainActivity.displayUserName(withUser))

        val legacyUuidOnly = MediaServer(
            id = "s2", name = "家庭媒体库", baseUrl = "https://example.com",
            type = ServerType.EMBY, userId = "c8f1a2b3c4d5e6f708192a3b4c5d6e7f", username = null,
        )
        assertEquals("家庭媒体库", MainActivity.displayUserName(legacyUuidOnly))

        val readableUserId = MediaServer(
            id = "s3", name = "家里服", baseUrl = "http://nas:8096",
            type = ServerType.JELLYFIN, userId = "alice", username = null,
        )
        assertEquals("alice", MainActivity.displayUserName(readableUserId))

        val urlNamedLegacy = MediaServer(
            id = "s4", name = "https://media.example.com:443", baseUrl = "https://media.example.com:443",
            type = ServerType.EMBY, userId = "c8f1a2b3c4d5e6f708192a3b4c5d6e7f", username = null,
        )
        assertEquals("media.example.com", MainActivity.displayUserName(urlNamedLegacy))
    }

    @Test
    fun startupRouteAndTabHonorUserSettings() {
        assertEquals(MainActivity.Route.Dashboard, MainActivity.startupRoute("首页推荐"))
        assertEquals(MainActivity.Route.Dashboard, MainActivity.startupRoute("首页"))
        assertEquals(MainActivity.Route.WhoIsWatching, MainActivity.startupRoute("谁在看"))
        assertEquals(MainActivity.Route.Dashboard, MainActivity.startupRoute("收藏"))

        assertEquals(
            app.cineark.tv.feature.player.DashboardTab.HOME,
            MainActivity.startupDashboardTab("首页推荐"),
        )
        assertEquals(
            app.cineark.tv.feature.player.DashboardTab.FAVORITES,
            MainActivity.startupDashboardTab("收藏"),
        )

        val root = MainActivity.NavState()
        assertEquals(
            MainActivity.Route.WhoIsWatching,
            root.active(hasServers = true, defaultHomeRoute = MainActivity.Route.WhoIsWatching),
        )
        assertEquals(
            MainActivity.Route.AddAccount,
            root.active(hasServers = false, defaultHomeRoute = MainActivity.Route.WhoIsWatching),
        )
    }

    @Test
    fun mainUiStateStartsWithServersLoadedFalse() {
        val initial = app.cineark.tv.feature.player.MainUiState()
        assertFalse("冷启动数据库查询完成前 serversLoaded 必须为 false", initial.serversLoaded)
    }

    @Test
    fun dashboardBackReturnsToHeroBeforeExitingToLauncher() {
        // 收藏页按返回先回首页每日推荐
        assertTrue(
            app.cineark.tv.feature.player.shouldDashboardBackReturnToHero(
                selectedTab = app.cineark.tv.feature.player.DashboardTab.FAVORITES,
                showHero = true,
                firstVisibleItemIndex = 0,
                firstVisibleItemScrollOffset = 0,
                heroFocused = false,
            ),
        )
        // 第二屏及以下按返回先回 Hero
        assertTrue(
            app.cineark.tv.feature.player.shouldDashboardBackReturnToHero(
                selectedTab = app.cineark.tv.feature.player.DashboardTab.HOME,
                showHero = true,
                firstVisibleItemIndex = 1,
                firstVisibleItemScrollOffset = 0,
                heroFocused = false,
            ),
        )
        // Hero 位置存在滚动偏移时先回 (0, 0)
        assertTrue(
            app.cineark.tv.feature.player.shouldDashboardBackReturnToHero(
                selectedTab = app.cineark.tv.feature.player.DashboardTab.HOME,
                showHero = true,
                firstVisibleItemIndex = 0,
                firstVisibleItemScrollOffset = 120,
                heroFocused = true,
            ),
        )
        // 停在顶部但焦点在顶栏（未聚焦 Hero）时先回到 Hero
        assertTrue(
            app.cineark.tv.feature.player.shouldDashboardBackReturnToHero(
                selectedTab = app.cineark.tv.feature.player.DashboardTab.HOME,
                showHero = true,
                firstVisibleItemIndex = 0,
                firstVisibleItemScrollOffset = 0,
                heroFocused = false,
            ),
        )
        // 已处于第一屏每日推荐且 Hero 聚焦：放行返回退出到桌面
        assertFalse(
            app.cineark.tv.feature.player.shouldDashboardBackReturnToHero(
                selectedTab = app.cineark.tv.feature.player.DashboardTab.HOME,
                showHero = true,
                firstVisibleItemIndex = 0,
                firstVisibleItemScrollOffset = 0,
                heroFocused = true,
            ),
        )
        // 隐藏每日推荐时：滚动过则先回顶部，已在顶部则退出
        assertTrue(
            app.cineark.tv.feature.player.shouldDashboardBackReturnToHero(
                selectedTab = app.cineark.tv.feature.player.DashboardTab.HOME,
                showHero = false,
                firstVisibleItemIndex = 2,
                firstVisibleItemScrollOffset = 0,
                heroFocused = false,
            ),
        )
        assertFalse(
            app.cineark.tv.feature.player.shouldDashboardBackReturnToHero(
                selectedTab = app.cineark.tv.feature.player.DashboardTab.HOME,
                showHero = false,
                firstVisibleItemIndex = 0,
                firstVisibleItemScrollOffset = 0,
                heroFocused = false,
            ),
        )
    }

    @Test
    fun navStateSupportsNestedDetailsAndPersonBackStacks() {
        // Dashboard -> Library -> Details(A) -> Similar(B) -> Back -> Details(A) -> Back -> Library -> Back -> Dashboard
        var nav = MainActivity.NavState()
        nav = nav.push(MainActivity.Route.Library, hasServers = true)
        nav = nav.push(MainActivity.Route.Details, hasServers = true)
        nav = nav.push(MainActivity.Route.Details, hasServers = true, allowSameRoute = true)
        assertEquals(MainActivity.Route.Details, nav.active(true))
        assertEquals(3, nav.backStack.size)

        nav = nav.pop(hasServers = true, hasCurrentItem = true)
        assertEquals(MainActivity.Route.Details, nav.active(true))
        nav = nav.pop(hasServers = true, hasCurrentItem = true)
        assertEquals(MainActivity.Route.Library, nav.active(true))
        nav = nav.pop(hasServers = true, hasCurrentItem = false)
        assertEquals(MainActivity.Route.Dashboard, nav.active(true))

        // Library -> Details(A) -> PersonDetails -> Details(B) -> Back -> PersonDetails -> Back -> Details(A) -> Back -> Library
        nav = nav.push(MainActivity.Route.Library, hasServers = true)
        nav = nav.push(MainActivity.Route.Details, hasServers = true)
        nav = nav.push(MainActivity.Route.PersonDetails, hasServers = true)
        nav = nav.push(MainActivity.Route.Details, hasServers = true, allowSameRoute = true)
        assertEquals(MainActivity.Route.Details, nav.active(true))

        nav = nav.pop(hasServers = true, hasCurrentItem = true)
        assertEquals(MainActivity.Route.PersonDetails, nav.active(true))
        nav = nav.pop(hasServers = true, hasCurrentItem = true)
        assertEquals(MainActivity.Route.Details, nav.active(true))
        nav = nav.pop(hasServers = true, hasCurrentItem = true)
        assertEquals(MainActivity.Route.Library, nav.active(true))
        nav = nav.pop(hasServers = true, hasCurrentItem = false)
        assertEquals(MainActivity.Route.Dashboard, nav.active(true))
    }

    @Test
    fun dashboardReturnFocusRestoresExactSectionAndHandlesFallbacks() {
        val entries = listOf(
            app.cineark.tv.feature.player.DashboardSectionEntry(
                sectionKey = app.cineark.tv.feature.player.DASHBOARD_RETURN_HERO_SECTION,
                columnIndex = 0,
                itemKeys = listOf("shared-1", "hero-2"),
            ),
            app.cineark.tv.feature.player.DashboardSectionEntry(
                sectionKey = "resume",
                columnIndex = 1,
                itemKeys = listOf("shared-1", "resume-2", "resume-3"),
            ),
            app.cineark.tv.feature.player.DashboardSectionEntry(
                sectionKey = "sec_movies",
                columnIndex = 2,
                itemKeys = listOf("m-1", "shared-1", "m-3"),
                hasViewAllTail = true,
            ),
        )

        // 同一 itemId 出现在多个分区时，必须精准回到原来源分区与原卡片位置
        val fromMovies = app.cineark.tv.feature.player.resolveDashboardReturnTarget(
            app.cineark.tv.feature.player.DashboardReturnFocus("sec_movies", "shared-1", 1),
            entries,
        )
        assertEquals("sec_movies", fromMovies?.sectionKey)
        assertEquals(2, fromMovies?.columnIndex)
        assertEquals(1, fromMovies?.itemIndex)
        assertFalse(fromMovies?.isHero == true)

        val fromResume = app.cineark.tv.feature.player.resolveDashboardReturnTarget(
            app.cineark.tv.feature.player.DashboardReturnFocus("resume", "shared-1", 0),
            entries,
        )
        assertEquals("resume", fromResume?.sectionKey)
        assertEquals(1, fromResume?.columnIndex)
        assertEquals(0, fromResume?.itemIndex)

        val fromHero = app.cineark.tv.feature.player.resolveDashboardReturnTarget(
            app.cineark.tv.feature.player.DashboardReturnFocus(
                app.cineark.tv.feature.player.DASHBOARD_RETURN_HERO_SECTION,
                "shared-1",
                0,
            ),
            entries,
        )
        assertEquals(app.cineark.tv.feature.player.DASHBOARD_RETURN_HERO_SECTION, fromHero?.sectionKey)
        assertEquals(0, fromHero?.columnIndex)
        assertEquals(0, fromHero?.itemIndex)
        assertTrue(fromHero?.isHero == true)

        // 查看全部卡片：还原到 items.size 索引位置
        val fromViewAll = app.cineark.tv.feature.player.resolveDashboardReturnTarget(
            app.cineark.tv.feature.player.DashboardReturnFocus(
                "sec_movies",
                app.cineark.tv.feature.player.DASHBOARD_RETURN_VIEW_ALL_KEY,
                3,
            ),
            entries,
        )
        assertEquals("sec_movies", fromViewAll?.sectionKey)
        assertEquals(3, fromViewAll?.itemIndex)

        // 原条目被移除（如标记已看移出继续观看）时，夹紧回退到相邻索引
        val removedItem = app.cineark.tv.feature.player.resolveDashboardRowItemIndex(
            itemKeys = listOf("resume-a", "resume-b"),
            targetKey = "removed-id",
            fallbackIndex = 5,
            hasViewAllTail = false,
        )
        assertEquals(1, removedItem)

        // 整行消失（如继续观看清空）时，不误跳回 Hero，回退到首个非 Hero 内容行
        val withoutResume = entries.filterNot { it.sectionKey == "resume" }
        val fallbackRow = app.cineark.tv.feature.player.resolveDashboardReturnTarget(
            app.cineark.tv.feature.player.DashboardReturnFocus("resume", "resume-2", 1),
            withoutResume,
        )
        assertEquals("sec_movies", fallbackRow?.sectionKey)
        assertEquals(0, fallbackRow?.itemIndex)
        assertFalse(fallbackRow?.isHero == true)

        // 每日推荐 Hero 被隐藏时，回退到首个内容行
        val withoutHero = entries.filterNot { it.sectionKey == app.cineark.tv.feature.player.DASHBOARD_RETURN_HERO_SECTION }
        val heroHiddenFallback = app.cineark.tv.feature.player.resolveDashboardReturnTarget(
            app.cineark.tv.feature.player.DashboardReturnFocus(
                app.cineark.tv.feature.player.DASHBOARD_RETURN_HERO_SECTION,
                "hero-2",
                1,
            ),
            withoutHero,
        )
        assertEquals("resume", heroHiddenFallback?.sectionKey)
        assertEquals(0, heroHiddenFallback?.itemIndex)

        // 收藏页分组命中与分组清空回退
        val favEntries = listOf(
            app.cineark.tv.feature.player.DashboardSectionEntry("fav_MOVIE", 0, listOf("fm-1", "fm-2")),
            app.cineark.tv.feature.player.DashboardSectionEntry("fav_SERIES", 1, listOf("fs-1")),
        )
        val favHit = app.cineark.tv.feature.player.resolveDashboardReturnTarget(
            app.cineark.tv.feature.player.DashboardReturnFocus("fav_SERIES", "fs-1", 0),
            favEntries,
        )
        assertEquals("fav_SERIES", favHit?.sectionKey)
        assertEquals(1, favHit?.columnIndex)
        assertEquals(0, favHit?.itemIndex)

        val favRemovedGroup = app.cineark.tv.feature.player.resolveDashboardReturnTarget(
            app.cineark.tv.feature.player.DashboardReturnFocus("fav_SERIES", "fs-1", 0),
            favEntries.filter { it.sectionKey == "fav_MOVIE" },
        )
        assertEquals("fav_MOVIE", favRemovedGroup?.sectionKey)
        assertEquals(0, favRemovedGroup?.itemIndex)
    }

    @Test
    fun topBarClockAndIndicesAreConsistent() {
        val utc = java.util.TimeZone.getTimeZone("UTC")
        assertEquals("00:00", app.cineark.tv.feature.player.formatTopBarClock(0L, utc))
        assertEquals(
            "14:05",
            app.cineark.tv.feature.player.formatTopBarClock((14 * 60 + 5) * 60_000L, utc),
        )
        val indices = listOf(
            app.cineark.tv.feature.player.TOPBAR_IDX_ACCOUNT,
            app.cineark.tv.feature.player.TOPBAR_IDX_HOME,
            app.cineark.tv.feature.player.TOPBAR_IDX_LIBRARY,
            app.cineark.tv.feature.player.TOPBAR_IDX_FAVORITES,
            app.cineark.tv.feature.player.TOPBAR_IDX_SEARCH,
            app.cineark.tv.feature.player.TOPBAR_IDX_SETTINGS,
        )
        assertEquals(listOf(0, 1, 2, 3, 4, 5), indices)
        assertEquals(app.cineark.tv.feature.player.TOPBAR_ITEM_COUNT, indices.size)
    }

    @Test
    fun navStateExitPlayerToDetailsHandlesNormalDeepLinkAndNoOp() {
        // 正常流程：Dashboard -> Details -> Player -> 播完退出回到 Details
        var nav = MainActivity.NavState()
            .push(MainActivity.Route.Details, hasServers = true)
            .push(MainActivity.Route.Player, hasServers = true)
        nav = nav.exitPlayerToDetails(hasServers = true, hasCurrentItem = true)
        assertEquals(MainActivity.Route.Details, nav.active(true))
        assertEquals(listOf(MainActivity.Route.Dashboard), nav.backStack)

        // 深链流程：Dashboard -> Player（有 currentItem）-> 播完落地 Details
        val deepLinkNav = MainActivity.NavState()
            .push(MainActivity.Route.Player, hasServers = true)
            .exitPlayerToDetails(hasServers = true, hasCurrentItem = true)
        assertEquals(MainActivity.Route.Details, deepLinkNav.active(true))
        assertEquals(listOf(MainActivity.Route.Dashboard), deepLinkNav.backStack)

        // 深链流程无 currentItem -> 回退 Dashboard
        val deepLinkEmpty = MainActivity.NavState()
            .push(MainActivity.Route.Player, hasServers = true)
            .exitPlayerToDetails(hasServers = true, hasCurrentItem = false)
        assertEquals(MainActivity.Route.Dashboard, deepLinkEmpty.active(true))

        // 非播放页调用保持不变
        val stayDetails = nav.exitPlayerToDetails(hasServers = true, hasCurrentItem = true)
        assertEquals(nav, stayDetails)
    }

    @Test
    fun dashboardBackReturnsToHeroFromLibraryTab() {
        assertTrue(
            app.cineark.tv.feature.player.shouldDashboardBackReturnToHero(
                selectedTab = app.cineark.tv.feature.player.DashboardTab.LIBRARY,
                showHero = true,
                firstVisibleItemIndex = 0,
                firstVisibleItemScrollOffset = 0,
                heroFocused = false,
            ),
        )
    }

    @Test
    fun dashboardBackExitsDirectlyAtTopOnTouchDevicesWithoutHeroFocus() {
        assertFalse(
            app.cineark.tv.feature.player.shouldDashboardBackReturnToHero(
                selectedTab = app.cineark.tv.feature.player.DashboardTab.HOME,
                showHero = true,
                firstVisibleItemIndex = 0,
                firstVisibleItemScrollOffset = 0,
                heroFocused = false,
                requireHeroFocus = false,
            ),
        )
        assertTrue(
            app.cineark.tv.feature.player.shouldDashboardBackReturnToHero(
                selectedTab = app.cineark.tv.feature.player.DashboardTab.HOME,
                showHero = true,
                firstVisibleItemIndex = 1,
                firstVisibleItemScrollOffset = 0,
                heroFocused = false,
                requireHeroFocus = false,
            ),
        )
        assertTrue(
            app.cineark.tv.feature.player.shouldDashboardBackReturnToHero(
                selectedTab = app.cineark.tv.feature.player.DashboardTab.LIBRARY,
                showHero = true,
                firstVisibleItemIndex = 0,
                firstVisibleItemScrollOffset = 0,
                heroFocused = false,
                requireHeroFocus = false,
            ),
        )
    }
}
