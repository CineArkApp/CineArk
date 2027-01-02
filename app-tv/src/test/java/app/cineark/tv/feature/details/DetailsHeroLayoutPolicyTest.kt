package app.cineark.tv.feature.details

import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Density
import app.cineark.tv.core.ui.theme.resolveTvViewport
import org.junit.Assert.assertEquals
import org.junit.Test

class DetailsHeroLayoutPolicyTest {

    @Test
    fun movieAndSeriesReserveTheSameSpaceAcrossSystemDensities() {
        for (dpi in listOf(160, 213, 240, 320, 480, 640)) {
            val height = resolveTvViewport(1920, 1080, Density(dpi / 160f)).profile.windowHeightDp.dp
            assertEquals(488.dp, resolveTvDetailsHeroMinHeight(height, splitBucketsToSecondRow = false))
            assertEquals(440.dp, resolveTvDetailsHeroMinHeight(height, splitBucketsToSecondRow = true))
        }
    }

    @Test
    fun heroUsesAvailableHeightAndBoundsForNonStandardWindows() {
        assertEquals(448.dp, resolveTvDetailsHeroMinHeight(500.dp, false))
        assertEquals(548.dp, resolveTvDetailsHeroMinHeight(600.dp, false))
        assertEquals(500.dp, resolveTvDetailsHeroMinHeight(600.dp, true))
        assertEquals(396.dp, resolveTvDetailsHeroMinHeight(450.dp, true))
        assertEquals(560.dp, resolveTvDetailsHeroMinHeight(800.dp, false))
    }

    @Test
    fun episodeHeaderUpTargetNeverLandsOnRightUtilityTools() {
        // 单季短剧/中剧（无多季、无分段）：按 ↑ 直接跳出回 Hero 播放按钮，绝不拐到排序或剧照/网格
        assertEquals(
            EpisodeHeaderFocusTarget.MOVE_UP_OUT,
            resolveEpisodeHeaderUpTarget(bucketCount = 1, seasonCount = 1, episodeCount = 10, hasSortToggle = true),
        )
        assertEquals(
            EpisodeHeaderFocusTarget.MOVE_UP_OUT,
            resolveEpisodeHeaderUpTarget(bucketCount = 1, seasonCount = 1, episodeCount = 15, hasSortToggle = true),
        )
        // 多季无分段：按 ↑ 落到分季下拉胶囊
        assertEquals(
            EpisodeHeaderFocusTarget.SEASON,
            resolveEpisodeHeaderUpTarget(bucketCount = 1, seasonCount = 12, episodeCount = 12, hasSortToggle = true),
        )
        // 有分段（无论单季还是多季）：按 ↑ 优先落到当前分段胶囊
        assertEquals(
            EpisodeHeaderFocusTarget.BUCKET,
            resolveEpisodeHeaderUpTarget(bucketCount = 4, seasonCount = 1, episodeCount = 80, hasSortToggle = true),
        )
        assertEquals(
            EpisodeHeaderFocusTarget.BUCKET,
            resolveEpisodeHeaderUpTarget(bucketCount = 20, seasonCount = 10, episodeCount = 1000, hasSortToggle = true),
        )
    }
}
