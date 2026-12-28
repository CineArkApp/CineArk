package app.cineark.tv.core.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppSettingsMultiSelectTest {

    @Test
    fun parseTokensSplitsCommaChineseCommaAndDeduplicates() {
        assertEquals(
            listOf("TheOtherDB", "IntroDB", "Seekr"),
            AppSettingsStore.parseTokens(" TheOtherDB, IntroDB，Seekr , TheOtherDB "),
        )
        assertEquals(emptyList<String>(), AppSettingsStore.parseTokens(" , ， "))
    }

    @Test
    fun toggleTokenPreservesPoolOrderAndRespectsMinOne() {
        val pool = listOf("TheOtherDB", "IntroDB", "Seekr")
        val added = AppSettingsStore.toggleToken("TheOtherDB", "Seekr", orderedPool = pool)
        assertEquals("TheOtherDB,Seekr", added)

        val addedMiddle = AppSettingsStore.toggleToken(added, "IntroDB", orderedPool = pool)
        assertEquals("TheOtherDB,IntroDB,Seekr", addedMiddle)

        val removed = AppSettingsStore.toggleToken("TheOtherDB", "TheOtherDB", orderedPool = pool, requireAtLeastOne = false)
        assertEquals("", removed)

        val locked = AppSettingsStore.toggleToken("TheOtherDB", "TheOtherDB", orderedPool = pool, requireAtLeastOne = true)
        assertEquals("TheOtherDB", locked)
    }

    @Test
    fun parseSearchTargetsSupportsLegacyAndMultiSelectValues() {
        assertEquals(true to true, AppSettingsStore.parseSearchTargets("全部"))
        assertEquals(true to true, AppSettingsStore.parseSearchTargets("媒体库,TMDB"))
        assertEquals(true to false, AppSettingsStore.parseSearchTargets("媒体库"))
        assertEquals(false to true, AppSettingsStore.parseSearchTargets("TMDB"))
        assertEquals(true to true, AppSettingsStore.parseSearchTargets(""))
    }

    @Test
    fun defaultRatingSourcesFollowCompliancePolicy() {
        assertEquals("TMDB,Bangumi,媒体库", AppSettingsStore.DEFAULT_RATING_SOURCES)
        assertEquals(
            setOf("TMDB", "Bangumi", "媒体库"),
            AppSettingsStore.parseRatingSources(AppSettingsStore.DEFAULT_RATING_SOURCES),
        )
        listOf("豆瓣", "IMDb", "烂番茄").forEach { optIn ->
            assertTrue("$optIn should remain selectable", optIn in AppSettingsStore.ALL_RATING_SOURCES)
            val updated = AppSettingsStore.toggleToken(
                raw = AppSettingsStore.DEFAULT_RATING_SOURCES,
                token = optIn,
                orderedPool = AppSettingsStore.ALL_RATING_SOURCES,
            )
            assertTrue(optIn in AppSettingsStore.parseRatingSources(updated))
        }
    }

    @Test
    fun defaultIntroSourcesFollowCompliancePolicy() {
        assertEquals(
            "本地手动,服务器标记,内嵌章节,TheIntroDB,AniSkip",
            AppSettingsStore.DEFAULT_INTRO_SOURCES,
        )
        assertEquals(
            listOf("本地手动", "服务器标记", "内嵌章节", "TheIntroDB", "AniSkip"),
            AppSettingsStore.parseTokens(AppSettingsStore.DEFAULT_INTRO_SOURCES),
        )
        listOf("TheOtherDB", "Seekr").forEach { optIn ->
            assertTrue("$optIn should remain selectable", optIn in AppSettingsStore.ALL_INTRO_SOURCES)
            val updated = AppSettingsStore.toggleToken(
                raw = AppSettingsStore.DEFAULT_INTRO_SOURCES,
                token = optIn,
                orderedPool = AppSettingsStore.ALL_INTRO_SOURCES,
            )
            assertTrue(optIn in AppSettingsStore.parseTokens(updated))
        }
    }

    @Test
    fun settingsDefaultsMatchCompliancePolicy() {
        val defaults = AppSettingsStore.Settings()
        assertFalse(defaults.homeRankings)
        assertEquals("", defaults.homeChartLayouts)
        assertEquals(AppSettingsStore.DEFAULT_RATING_SOURCES, defaults.ratingSources)
        assertEquals(AppSettingsStore.DEFAULT_INTRO_SOURCES, defaults.introDataSource)
        assertEquals(AppSettingsStore.DEFAULT_DANMAKU_SOURCES, defaults.danmakuSource)
    }

    @Test
    fun defaultDanmakuSourcesExcludeThirdPartyScrapersAndSanitizeLegacy() {
        assertEquals(listOf("弹弹play", "自定义", "仅本地"), AppSettingsStore.ALL_DANMAKU_SOURCES)
        assertEquals("弹弹play,仅本地", AppSettingsStore.DEFAULT_DANMAKU_SOURCES)
        assertEquals("弹弹play", AppSettingsStore.sanitizeDanmakuSources("B站弹幕,弹弹play"))
        assertEquals(AppSettingsStore.DEFAULT_DANMAKU_SOURCES, AppSettingsStore.sanitizeDanmakuSources("B站弹幕"))
        assertEquals(AppSettingsStore.DEFAULT_DANMAKU_SOURCES, AppSettingsStore.sanitizeDanmakuSources(""))
        assertEquals("自定义,仅本地", AppSettingsStore.sanitizeDanmakuSources("自定义,仅本地"))
    }
}
