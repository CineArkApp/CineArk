package app.cineark.tv.feature.home

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TvHubGridNavigationPolicyTest {

    @Test
    fun pivotSwitchesBetweenTopAlignedAndHeaderAwareClearance() {
        assertEquals(20.dp, resolveHubGridPivotDp(belowSectionHeader = false, fontScale = 0.90f))
        assertEquals(20.dp, resolveHubGridPivotDp(belowSectionHeader = false, fontScale = 1.00f))
        assertEquals(20.dp, resolveHubGridPivotDp(belowSectionHeader = false, fontScale = 1.15f))

        assertEquals(80.dp, resolveHubGridPivotDp(belowSectionHeader = true, fontScale = 1.00f))
        assertEquals(83.6f, resolveHubGridPivotDp(belowSectionHeader = true, fontScale = 1.15f).value, 0.01f)
        assertEquals(83.6f, resolveHubGridPivotDp(belowSectionHeader = true, fontScale = 1.50f).value, 0.01f)
    }

    @Test
    fun visibleEntryIndexSkipsHeadersAndTopClippedRowsToPickFirstFullyVisibleCard() {
        val focusable = setOf(1, 2, 3, 4, 5, 6, 7, 8, 10, 11)
        val slots = listOf(
            // 上一行被顶部裁切掉大半（仅剩 60px 在视口内）
            HubVisibleGridSlot(flatIndex = 1, offsetX = 116, offsetY = -270, height = 330),
            HubVisibleGridSlot(flatIndex = 2, offsetX = 540, offsetY = -270, height = 330),
            // 非可聚焦的服务器分组头
            HubVisibleGridSlot(flatIndex = 9, offsetX = 116, offsetY = 12, height = 96),
            // 当前视口首行完整可见卡片（先出现右卡再出现左卡，应按 offsetX 选最左卡 10）
            HubVisibleGridSlot(flatIndex = 11, offsetX = 540, offsetY = 148, height = 330),
            HubVisibleGridSlot(flatIndex = 10, offsetX = 116, offsetY = 148, height = 330),
        )
        assertEquals(10, resolveHubVisibleEntryFlatIndex(slots, focusable))
    }

    @Test
    fun visibleEntryIndexFallsBackGracefullyWhenOnlyClippedOrErrorItemsVisible() {
        val focusable = setOf(0, 4)
        val clippedOnly = listOf(
            HubVisibleGridSlot(flatIndex = 0, offsetX = 116, offsetY = -80, height = 330),
        )
        assertEquals(0, resolveHubVisibleEntryFlatIndex(clippedOnly, focusable))

        // 仅可见非聚焦分组标题时返回 null，交由调用方回退
        val headersOnly = listOf(
            HubVisibleGridSlot(flatIndex = 2, offsetX = 116, offsetY = 20, height = 96),
        )
        assertNull(resolveHubVisibleEntryFlatIndex(headersOnly, focusable))
    }
}
