package app.cineark.tv.app

import app.cineark.tv.feature.state.DashboardTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppNavigationControllerTest {

    @Test
    fun navStatePushPopAndSameRouteDetailsStacking() {
        var nav = NavState()
        assertEquals(Route.Dashboard, nav.active(hasServers = true))
        assertFalse(nav.canHandleBack(hasServers = true))

        nav = nav.push(Route.Details, hasServers = true)
        nav = nav.push(Route.Details, hasServers = true, allowSameRoute = true)
        assertEquals(listOf(Route.Dashboard, Route.Details), nav.backStack)

        nav = nav.pop(hasServers = true, hasCurrentItem = true)
        assertEquals(Route.Details, nav.active(hasServers = true))
        nav = nav.pop(hasServers = true, hasCurrentItem = true)
        assertEquals(Route.Dashboard, nav.active(hasServers = true))
    }

    @Test
    fun exitPlayerToDetailsHandlesDeepLinkAndDetailsBackStack() {
        val fromDetails = NavState(current = Route.Player, backStack = listOf(Route.Dashboard, Route.Details))
        val popped = fromDetails.exitPlayerToDetails(hasServers = true, hasCurrentItem = true)
        assertEquals(Route.Details, popped.active(hasServers = true))
        assertEquals(listOf(Route.Dashboard), popped.backStack)

        val deepLink = NavState(current = Route.Player, backStack = listOf(Route.Dashboard))
        val fallbackDetails = deepLink.exitPlayerToDetails(hasServers = true, hasCurrentItem = true)
        assertEquals(Route.Details, fallbackDetails.active(hasServers = true))
        assertEquals(listOf(Route.Dashboard), fallbackDetails.backStack)
    }

    @Test
    fun startupHelpersResolveRoutesAndTabs() {
        assertEquals(Route.WhoIsWatching, startupRoute("谁在看"))
        assertEquals(Route.Dashboard, startupRoute("首页推荐"))
        assertEquals(DashboardTab.FAVORITES, startupDashboardTab("收藏"))
        assertEquals(DashboardTab.HOME, startupDashboardTab("首页"))
        assertTrue(NavState().active(hasServers = false) == Route.AddAccount)
    }

    @Test
    fun duplicateSameRoutePushAndColdStartDeepLinkPreserveCleanBackStack() {
        val singlePush = NavState()
            .push(Route.Details, hasServers = true)
            .push(Route.Details, hasServers = true, allowSameRoute = false)
        assertEquals(Route.Details, singlePush.active(hasServers = true))
        assertEquals(listOf(Route.Dashboard), singlePush.backStack)

        val coldDeepLinkFromWhoIsWatching = NavState()
            .reset(startupRoute("谁在看"))
            .push(Route.Player, hasServers = true)
        assertEquals(Route.Player, coldDeepLinkFromWhoIsWatching.active(hasServers = true))
        assertEquals(listOf(Route.WhoIsWatching), coldDeepLinkFromWhoIsWatching.backStack)
    }
}
