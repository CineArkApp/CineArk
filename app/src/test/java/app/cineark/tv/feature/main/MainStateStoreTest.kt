package app.cineark.tv.feature.main

import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaServer
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import app.cineark.tv.feature.state.MainUiState
import app.cineark.tv.feature.state.MainStateStore
import app.cineark.tv.feature.state.forAccount

class MainStateStoreTest {

    @Test
    fun updatingSearchSliceOnlyEmitsSearchFlow() = runBlocking {
        val store = MainStateStore()
        var accountEmissions = 0
        var homeEmissions = 0
        var personalEmissions = 0
        var detailsEmissions = 0
        var libraryEmissions = 0
        var searchEmissions = 0
        var maintenanceEmissions = 0

        val jobs = listOf(
            launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) { store.accountState.collect { accountEmissions++ } },
            launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) { store.homeState.collect { homeEmissions++ } },
            launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) { store.personalState.collect { personalEmissions++ } },
            launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) { store.detailsState.collect { detailsEmissions++ } },
            launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) { store.libraryState.collect { libraryEmissions++ } },
            launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) { store.searchState.collect { searchEmissions++ } },
            launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) { store.maintenanceState.collect { maintenanceEmissions++ } },
        )

        try {
            store.update { it.copy(searchHistory = listOf("沙丘", "三体"), lastSearchQuery = "沙丘") }

            assertEquals(2, searchEmissions)
            assertEquals(1, accountEmissions)
            assertEquals(1, homeEmissions)
            assertEquals(1, personalEmissions)
            assertEquals(1, detailsEmissions)
            assertEquals(1, libraryEmissions)
            assertEquals(1, maintenanceEmissions)
            assertEquals(listOf("沙丘", "三体"), store.uiState.value.searchHistory)
        } finally {
            jobs.forEach { it.cancel() }
        }
    }

    @Test
    fun updatingLibrarySliceOnlyEmitsLibraryFlow() = runBlocking {
        val store = MainStateStore()
        var homeEmissions = 0
        var libraryEmissions = 0
        val j1 = launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) { store.homeState.collect { homeEmissions++ } }
        val j2 = launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) { store.libraryState.collect { libraryEmissions++ } }

        try {
            store.update {
                it.copy(
                    libraryViewItems = listOf(LibraryItem("m1", "Movie", ItemType.MOVIE)),
                    libraryTotalCount = 1,
                    libraryHasMore = false,
                )
            }

            assertEquals(2, libraryEmissions)
            assertEquals(1, homeEmissions)
        } finally {
            j1.cancel()
            j2.cancel()
        }
    }

    @Test
    fun accountSwitchRetainsSearchHistoryAndIsolatedAccountMode() {
        val srvA = MediaServer("a", "A", "https://a.test", type = ServerType.JELLYFIN)
        val srvB = MediaServer("b", "B", "https://b.test", type = ServerType.EMBY)
        val store = MainStateStore(
            MainUiState(
                servers = listOf(srvA, srvB),
                activeServer = srvA,
                items = listOf(LibraryItem("m1", "Movie A", ItemType.MOVIE)),
                searchHistory = listOf("星际穿越", "奥本海默"),
                serverSearchResults = listOf(LibraryItem("s1", "Result A", ItemType.MOVIE)),
                isolatedAccountMode = true,
            ),
        )

        store.replace(store.value.forAccount(srvB))

        assertEquals(srvB, store.accountState.value.activeServer)
        assertTrue(store.accountState.value.isolatedAccountMode)
        assertEquals(listOf("星际穿越", "奥本海默"), store.searchState.value.searchHistory)
        assertTrue(store.searchState.value.serverSearchResults.isEmpty())
        assertTrue(store.homeState.value.items.isEmpty())
        assertFalse(store.detailsState.value.currentItem != null)
    }
}
