package app.cineark.tv.feature.state

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MainStateStoreReentrancyTest {
    @Test
    fun accountObserverUpdatingSearchKeepsProjectionConsistent() = runBlocking {
        val store = MainStateStore()
        val collector = launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) {
            store.accountState.collect { account ->
                if (account.serversLoaded) {
                    store.update { it.copy(searchLoading = true) }
                }
            }
        }
        try {
            store.update { it.copy(serversLoaded = true, loading = true) }
            assertTrue(store.uiState.value.searchLoading)
            assertEquals(store.uiState.value.searchLoading, store.searchState.value.searchLoading)
        } finally {
            collector.cancelAndJoin()
        }
    }
}
