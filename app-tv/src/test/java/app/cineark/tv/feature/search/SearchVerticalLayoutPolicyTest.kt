package app.cineark.tv.feature.search

import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.adaptive.resolveArkDimens
import app.cineark.tv.core.ui.theme.computeKeepInBoundsScrollDelta
import app.cineark.tv.core.ui.theme.resolveTvViewport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchVerticalLayoutPolicyTest {

    @Test
    fun singleAndMultiServerLastRowRetainSafeBottomMarginAcrossDpisAndFontScales() {
        val cases = listOf(
            Triple(1280, 720, 213),
            Triple(1920, 1080, 240), // TCL 电视
            Triple(1920, 1080, 320), // BA001 盒子
            Triple(3840, 2160, 480),
            Triple(3840, 2160, 640),
            Triple(1920, 1200, 240),
        )
        for ((w, h, dpi) in cases) {
            for (rawFontScale in listOf(0.90f, 1.0f, 1.15f)) {
                val viewport = resolveTvViewport(w, h, Density(dpi / 160f, rawFontScale))
                val dims = resolveArkDimens(viewport.profile)
                val fontScale = viewport.density.fontScale
                val bounds = resolveSearchVerticalBoundsSpec(
                    fontScale = fontScale,
                    portraitRowTopPadding = dims.portraitRowTopPadding,
                )
                val posterHeightDp = dims.portraitCardWidth.value * 1.5f
                val focusedCaptionExtentDp = SEARCH_CARD_CAPTION_TOP_GAP_DP +
                    SEARCH_CARD_CAPTION_TITLE_LINE_SP * fontScale +
                    SEARCH_CARD_CAPTION_SUBTITLE_GAP_DP +
                    SEARCH_CARD_CAPTION_SUBTITLE_LINE_SP * fontScale +
                    SEARCH_CARD_CAPTION_FOCUS_SHIFT_DP
                val rowHeightDp = bounds.startPaddingDp.value + posterHeightDp + 54f + SearchRowBottomPadding.value
                val row1PosterOffsetDp = rowHeightDp + 8f + bounds.startPaddingDp.value
                // 测试单服（顶栏 94 + 搜索框 47 + 间距 26 = 167dp）与多服（199dp）及多服+告警（223dp）
                val headerHeights = listOf(167f, 199f, 223f)
                for (headerDp in headerHeights) {
                    val containerDp = viewport.profile.windowHeightDp - headerDp
                    val label = "${w}x$h@${dpi}dpi font=$fontScale header=$headerDp"
                    val delta = computeKeepInBoundsScrollDelta(
                        offset = row1PosterOffsetDp,
                        size = posterHeightDp,
                        containerSize = containerDp,
                        startPadding = bounds.startPaddingDp.value,
                        endPadding = bounds.endPaddingDp.value,
                        deadZone = 1.5f,
                        prioritizeEndPadding = true,
                        minStartPadding = bounds.minStartPaddingDp.value,
                    )
                    // 校验 LazyColumn 底部 contentPadding 足以支撑滚动到目标位置
                    val totalContentDp = rowHeightDp * 2f + 8f + bounds.listBottomContentPaddingDp.value
                    val maxScrollDp = (totalContentDp - containerDp).coerceAtLeast(0f)
                    assertTrue("$label maxScroll=$maxScrollDp 应 >= delta=$delta", maxScrollDp >= delta - 0.1f)

                    val finalPosterTopDp = row1PosterOffsetDp - delta
                    val finalPosterBottomDp = finalPosterTopDp + posterHeightDp
                    val finalCaptionBottomDp = finalPosterBottomDp + focusedCaptionExtentDp
                    val bottomSafeDp = containerDp - finalCaptionBottomDp
                    assertTrue(
                        "$label 末行聚焦年份底部安全区 $bottomSafeDp dp 应 >= 24dp",
                        bottomSafeDp >= 24f - 0.1f,
                    )
                    assertTrue(
                        "$label 末行海报顶部余量 $finalPosterTopDp dp 应 >= ${bounds.minStartPaddingDp.value}dp",
                        finalPosterTopDp >= bounds.minStartPaddingDp.value - 0.1f,
                    )
                }
            }
        }
    }

    @Test
    fun movingUpFromSecondRowRestoresFirstRowHeaderCleanly() {
        val bounds = resolveSearchVerticalBoundsSpec(fontScale = 1.0f, portraitRowTopPadding = 20.dp)
        val posterHeightDp = 207f
        val row0PosterOffsetDp = bounds.startPaddingDp.value // 52dp
        val rowHeightDp = 331f
        val row1PosterOffsetDp = rowHeightDp + 8f + bounds.startPaddingDp.value
        val containerDp = 341f // 1080p 多服

        val downDelta = computeKeepInBoundsScrollDelta(
            offset = row1PosterOffsetDp,
            size = posterHeightDp,
            containerSize = containerDp,
            startPadding = bounds.startPaddingDp.value,
            endPadding = bounds.endPaddingDp.value,
            deadZone = 1.5f,
            prioritizeEndPadding = true,
            minStartPadding = bounds.minStartPaddingDp.value,
        )
        val upDelta = computeKeepInBoundsScrollDelta(
            offset = row0PosterOffsetDp - downDelta,
            size = posterHeightDp,
            containerSize = containerDp,
            startPadding = bounds.startPaddingDp.value,
            endPadding = bounds.endPaddingDp.value,
            deadZone = 1.5f,
            prioritizeEndPadding = true,
            minStartPadding = bounds.minStartPaddingDp.value,
        )
        val restoredScroll = (downDelta + upDelta).coerceAtLeast(0f)
        assertTrue("回滚到首行后 scroll=$restoredScroll 应接近顶部", restoredScroll <= 2f)
        assertEquals(83f, bounds.endPaddingDp.value, 0.01f)
    }
}
