package app.cineark.tv.feature.details

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class DetailsHeroLayoutPolicyTest {

    @Test
    fun heroMinHeightAdaptsToBelowSectionShapeOn540dpTv() {
        // 电影（下方为演职员行）：预留 52dp 露出标题不切头像
        assertEquals(
            488.dp,
            resolveTvDetailsHeroMinHeight(
                viewportHeightDp = 540,
                isSeriesLike = false,
                hasEpisodes = false,
                splitBucketsToSecondRow = false,
            ),
        )
        // 单行选集头剧集（以及异步加载中预留态）：预留 52dp，加载前后零跳动且不切分集卡顶边
        assertEquals(
            488.dp,
            resolveTvDetailsHeroMinHeight(
                viewportHeightDp = 540,
                isSeriesLike = true,
                hasEpisodes = false,
                splitBucketsToSecondRow = false,
            ),
        )
        assertEquals(
            488.dp,
            resolveTvDetailsHeroMinHeight(
                viewportHeightDp = 540,
                isSeriesLike = true,
                hasEpisodes = true,
                splitBucketsToSecondRow = false,
            ),
        )
        // 两行选集头长剧集（分段胶囊在第二行）：预留 100dp 完整托出两行头
        assertEquals(
            440.dp,
            resolveTvDetailsHeroMinHeight(
                viewportHeightDp = 540,
                isSeriesLike = true,
                hasEpisodes = true,
                splitBucketsToSecondRow = true,
            ),
        )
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
