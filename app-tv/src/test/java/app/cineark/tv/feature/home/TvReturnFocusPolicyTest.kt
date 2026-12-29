package app.cineark.tv.feature.home

import app.cineark.tv.feature.account.SERVER_PICKER_RETURN_ADD
import app.cineark.tv.feature.account.SERVER_PICKER_RETURN_SETTINGS
import app.cineark.tv.feature.account.WHO_IS_WATCHING_ADD_ACCOUNT_KEY
import app.cineark.tv.feature.account.serverPickerDiscoveredReturnKey
import app.cineark.tv.feature.details.DetailsReturnFocus
import app.cineark.tv.feature.details.DetailsReturnSection
import app.cineark.tv.feature.search.SEARCH_RETURN_TOPBAR_ROW_KEY
import app.cineark.tv.feature.search.SearchReturnFocus
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** TV 端各页面返回焦点目标解析与重试策略单测。 */
class TvReturnFocusPolicyTest {

    @Test
    fun resolveDashboardReturnItemKeyDistinguishesCardsTailAndFallback() {
        val entries = listOf(
            DashboardSectionEntry(DASHBOARD_RETURN_HERO_SECTION, columnIndex = 0, itemKeys = listOf("h1", "h2")),
            DashboardSectionEntry(DASHBOARD_RESUME_SECTION_KEY, columnIndex = 1, itemKeys = listOf("r1", "r2")),
            DashboardSectionEntry("sec_v1", columnIndex = 2, itemKeys = listOf("m1", "m2"), hasViewAllTail = true),
        )

        val exactCard = resolveDashboardReturnTarget(DashboardReturnFocus("sec_v1", "m2", 1), entries)!!
        assertEquals("m2", resolveDashboardReturnItemKey(exactCard, entries))

        val viewAll = resolveDashboardReturnTarget(
            DashboardReturnFocus("sec_v1", DASHBOARD_RETURN_VIEW_ALL_KEY, 2),
            entries,
        )!!
        assertEquals(DASHBOARD_RETURN_VIEW_ALL_KEY, resolveDashboardReturnItemKey(viewAll, entries))

        val removedCardFallback = resolveDashboardReturnTarget(
            DashboardReturnFocus(DASHBOARD_RESUME_SECTION_KEY, "deleted", fallbackIndex = 5),
            entries,
        )!!
        assertEquals("r2", resolveDashboardReturnItemKey(removedCardFallback, entries))

        val missingSection = ResolvedDashboardReturnTarget("sec_gone", columnIndex = 9, itemIndex = 0)
        assertNull(resolveDashboardReturnItemKey(missingSection, entries))
    }

    @Test
    fun retryTopBarReturnFocusDoesNotStopOnWrongSlotFocus() = runBlocking {
        var focusedSlot: Int? = TOPBAR_IDX_ACCOUNT
        var requests = 0
        var focusedCallbackFired = false
        val requestingTrace = mutableListOf<Boolean>()

        val attempts = retryTopBarReturnFocus(
            maxAttempts = 8,
            delayMs = 1L,
            onRequestFocus = {
                requests += 1
                // 前两次请求焦点仍停留在账号槽位（模拟首帧自动落焦到顶栏第 0 槽），第 3 次才真正落到设置槽位。
                if (requests >= 3) {
                    focusedSlot = TOPBAR_IDX_SETTINGS
                }
            },
            isTopBarFocused = { focusedSlot == TOPBAR_IDX_SETTINGS },
            onFocused = { focusedCallbackFired = true },
            onSetRequesting = { requestingTrace += it },
        )

        assertEquals(3, attempts)
        assertEquals(3, requests)
        assertTrue(focusedCallbackFired)
        assertEquals(listOf(true, false), requestingTrace)
    }

    @Test
    fun detailsAndSearchAndAccountReturnTargetsPreserveExactKinds() {
        val crossServer = DetailsReturnFocus(DetailsReturnSection.CROSS_SERVER)
        assertEquals(DetailsReturnSection.CROSS_SERVER, crossServer.section)
        assertFalse(crossServer.episodeViewModeGrid)

        val episodeGrid = DetailsReturnFocus(
            section = DetailsReturnSection.EPISODE,
            itemKey = "ep-18",
            scrollY = 420,
            episodeViewModeGrid = true,
        )
        assertTrue(episodeGrid.episodeViewModeGrid)
        assertEquals("ep-18", episodeGrid.itemKey)

        val searchTopBar = SearchReturnFocus(
            rowKey = SEARCH_RETURN_TOPBAR_ROW_KEY,
            cardKey = TOPBAR_IDX_SETTINGS.toString(),
            fallbackIndex = TOPBAR_IDX_SETTINGS,
        )
        assertEquals(SEARCH_RETURN_TOPBAR_ROW_KEY, searchTopBar.rowKey)
        assertEquals(TOPBAR_IDX_SETTINGS, searchTopBar.cardKey.toInt())

        assertEquals("__add_account__", WHO_IS_WATCHING_ADD_ACCOUNT_KEY)
        assertEquals("__settings__", SERVER_PICKER_RETURN_SETTINGS)
        assertEquals("__add__", SERVER_PICKER_RETURN_ADD)
        assertEquals("disc:http://nas.local:8096", serverPickerDiscoveredReturnKey("http://nas.local:8096"))
    }
}
