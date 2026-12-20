package app.cineark.tv.core.settings

import org.junit.Assert.assertEquals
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
}
