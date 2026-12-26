package app.cineark.tv.feature.details

import app.cineark.tv.feature.metadata.Ratings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DetailsRatingsTest {

    @Test
    fun buildRatingBadgesLabelsEverySourceAndOrdersPriorities() {
        val badges = buildRatingBadges(
            ratings = Ratings(tmdb = 8.4, imdb = 8.7, douban = 9.4, RT = 73, bangumi = 7.5),
            serverCommunityRating = 8.5,
            serverCriticRating = 80,
            maxCount = 5,
        )
        assertEquals(listOf("豆瓣", "IMDb", "TMDB", "烂番茄", "Bangumi"), badges.map { it.source })
        assertEquals(listOf("9.4", "8.7", "8.4", "73%", "7.5"), badges.map { it.scoreText })
    }

    @Test
    fun buildRatingBadgesLabelsServerFallbackHonestlyInsteadOfTmdb() {
        val badges = buildRatingBadges(
            ratings = null,
            serverCommunityRating = 8.8,
            serverCriticRating = 91,
            maxCount = 3,
        )
        assertEquals(listOf("影评", "媒体库"), badges.map { it.source })
        assertEquals(listOf("91%", "8.8"), badges.map { it.scoreText })
        assertFalse(badges.any { it.source == "TMDB" })
    }

    @Test
    fun buildRatingBadgesSkipsInvalidZeroScores() {
        val badges = buildRatingBadges(
            ratings = Ratings(tmdb = 0.0, imdb = -1.0, douban = 8.3, RT = 0, bangumi = 0.0),
            serverCommunityRating = 0.0,
            serverCriticRating = 0,
        )
        assertEquals(listOf("豆瓣"), badges.map { it.source })
        assertTrue(badges.all { it.scoreText.isNotBlank() })
    }

    @Test
    fun buildRatingBadgesRespectsUserEnabledSourcesMultiSelectAndEmpty() {
        val all = Ratings(tmdb = 8.4, imdb = 8.7, douban = 9.4, RT = 73, bangumi = 7.5)
        // 单选
        val onlyImdb = buildRatingBadges(all, serverCommunityRating = 8.5, enabledSources = setOf("IMDb"))
        assertEquals(listOf("IMDb"), onlyImdb.map { it.source })
        // 多选（包含媒体库时与 TMDB 并存全显）
        val multi = buildRatingBadges(
            all,
            serverCommunityRating = 8.5,
            enabledSources = setOf("豆瓣", "TMDB", "媒体库"),
        )
        assertEquals(listOf("豆瓣", "TMDB", "媒体库"), multi.map { it.source })
        // 全取消 -> 隐藏全部
        val none = buildRatingBadges(all, serverCommunityRating = 8.5, enabledSources = emptySet())
        assertTrue(none.isEmpty())
    }
}
