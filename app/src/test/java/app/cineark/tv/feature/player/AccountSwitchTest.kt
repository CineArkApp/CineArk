package app.cineark.tv.feature.player

import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaServer
import org.junit.Assert.*
import org.junit.Test

class AccountSwitchTest {
    @Test
    fun switchingOrRemovingAccountClearsAllPrivateRowsBeforeLoading() {
        val a = MediaServer("a", "A", "https://one.test", ServerType.EMBY)
        val b = a.copy(id = "b", userId = "b")
        val old = LibraryItem("42", "old", ItemType.MOVIE)
        val initial = MainUiState(
            servers = listOf(a, b), activeServer = a, currentItem = old, items = listOf(old),
            favorites = listOf(old), libraryViewItems = listOf(old), resumeItems = listOf(old),
            heroItems = listOf(old), serverSearchResults = listOf(old), itemFavoriteOverrides = mapOf("42" to true),
            updateStatus = "ok",
        )
        for (target in listOf(b, null)) {
            val next = initial.forAccount(target)
            assertEquals(target, next.activeServer)
            assertEquals(target != null, next.loading)
            assertNull(next.currentItem)
            assertNull(next.libraryViewItems)
            assertTrue(next.items.isEmpty() && next.resumeItems.isEmpty() && next.heroItems.isEmpty())
            assertTrue(next.serverSearchResults.isEmpty() && next.favorites.isEmpty() && next.itemFavoriteOverrides.isEmpty())
            assertEquals("ok", next.updateStatus)
        }
    }
}
