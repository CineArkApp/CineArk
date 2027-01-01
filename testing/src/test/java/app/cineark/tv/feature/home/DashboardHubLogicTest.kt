package app.cineark.tv.feature.home

import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.state.DashboardTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DashboardHubLogicTest {

    private val srvA = MediaServer("s-a", "墨云阁", "https://a.example", ServerType.EMBY)
    private val srvB = MediaServer("s-b", "星空影院", "https://b.example", ServerType.EMBY)
    private val srvC = MediaServer("s-c", "局域网", "http://192.168.50.10:8096", ServerType.JELLYFIN)

    @Test
    fun hubSubTabsOrderMatchesFrequencyAndClassifiesHubTabs() {
        assertEquals(
            listOf(
                DashboardTab.HISTORY to "观看记录",
                DashboardTab.LIBRARY to "媒体库",
                DashboardTab.FAVORITES to "收藏",
            ),
            HUB_SUB_TABS,
        )
        assertFalse(isDashboardHubTab(DashboardTab.HOME))
        assertTrue(isDashboardHubTab(DashboardTab.HISTORY))
        assertTrue(isDashboardHubTab(DashboardTab.LIBRARY))
        assertTrue(isDashboardHubTab(DashboardTab.FAVORITES))
    }

    @Test
    fun serverFilterPersistsWhenValidAndFallsBackOnSingleOrDeletedServer() {
        val multi = listOf(srvA, srvB)
        assertNull(resolveEffectiveHubServerFilter(null, multi))
        assertEquals("s-b", resolveEffectiveHubServerFilter("s-b", multi))
        assertNull(resolveEffectiveHubServerFilter("deleted-id", multi))
        // 单服时自动归 null（隐藏下拉筛选器）
        assertNull(resolveEffectiveHubServerFilter("s-a", listOf(srvA)))

        assertEquals("全部", formatHubServerFilterLabel(null, multi))
        assertEquals("星空影院", formatHubServerFilterLabel("s-b", multi))
    }

    @Test
    fun filterHubSectionsHidesEmptyOnlineServersAndIsolatesSelectedServer() {
        data class DummySection(val id: String, val count: Int, val isError: Boolean = false)

        val sections = listOf(
            DummySection("s-a", count = 3),
            DummySection("s-b", count = 0, isError = false),
            DummySection("s-c", count = 0, isError = true),
        )

        // 全部服务器：跳过 0 条且无错误的 s-b，保留有数据的 s-a 和失败可重试的 s-c
        val allVisible = filterHubServerSections(
            sections = sections,
            effectiveServerId = null,
            serverIdOf = { it.id },
            isEmptyNonError = { it.count == 0 && !it.isError },
        )
        assertEquals(listOf("s-a", "s-c"), allVisible.map { it.id })

        // 指定单服：即使该服为空也严格只返回该服（展示空态而非其他服）
        val onlyB = filterHubServerSections(
            sections = sections,
            effectiveServerId = "s-b",
            serverIdOf = { it.id },
            isEmptyNonError = { it.count == 0 && !it.isError },
        )
        assertEquals(listOf("s-b"), onlyB.map { it.id })
    }
}
