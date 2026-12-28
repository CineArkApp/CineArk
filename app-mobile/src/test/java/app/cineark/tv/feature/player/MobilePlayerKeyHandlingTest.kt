package app.cineark.tv.feature.player

import androidx.compose.ui.input.key.Key
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MobilePlayerKeyHandlingTest {
    private val ep1 = LibraryItem(id = "e1", name = "E1", type = ItemType.EPISODE)
    private val ep2 = LibraryItem(id = "e2", name = "E2", type = ItemType.EPISODE)

    @Test
    fun mobileHandlesCommonMediaKeysAndIgnoresTvRemoteKeys() {
        var openedPanel = 0
        var closedPanel = 0
        var toggledHud = 0
        val seekDirs = mutableListOf<Int>()
        val selectedEpisodes = mutableListOf<String>()
        var backCalls = 0

        assertFalse(
            handlePlayerGlobalKey(
                key = Key.Menu, controller = null, displayRateController = null,
                episodeDrawerVisible = false, nextEpisode = ep2, episodes = listOf(ep1, ep2),
                currentItemId = ep1.id, panelOpen = false,
                onHandleBack = { backCalls++ }, onTriggerSeekStep = { seekDirs += it },
                onSelectEpisode = { selectedEpisodes += it.id },
                onClosePanel = { closedPanel++ }, onOpenPlaybackPanel = { openedPanel++ },
                onToggleInfoHud = { toggledHud++ },
            ),
        )
        assertFalse(
            handlePlayerGlobalKey(
                key = Key.Info, controller = null, displayRateController = null,
                episodeDrawerVisible = false, nextEpisode = ep2, episodes = listOf(ep1, ep2),
                currentItemId = ep1.id, panelOpen = false,
                onHandleBack = { backCalls++ }, onTriggerSeekStep = { seekDirs += it },
                onSelectEpisode = { selectedEpisodes += it.id },
                onClosePanel = { closedPanel++ }, onOpenPlaybackPanel = { openedPanel++ },
                onToggleInfoHud = { toggledHud++ },
            ),
        )
        assertTrue(
            handlePlayerGlobalKey(
                key = Key.MediaRewind, controller = null, displayRateController = null,
                episodeDrawerVisible = false, nextEpisode = ep2, episodes = listOf(ep1, ep2),
                currentItemId = ep1.id, panelOpen = false,
                onHandleBack = { backCalls++ }, onTriggerSeekStep = { seekDirs += it },
                onSelectEpisode = { selectedEpisodes += it.id },
                onClosePanel = { closedPanel++ }, onOpenPlaybackPanel = { openedPanel++ },
                onToggleInfoHud = { toggledHud++ },
            ),
        )
        assertTrue(
            handlePlayerGlobalKey(
                key = Key.MediaPrevious, controller = null, displayRateController = null,
                episodeDrawerVisible = false, nextEpisode = null, episodes = listOf(ep1, ep2),
                currentItemId = ep2.id, panelOpen = false,
                onHandleBack = { backCalls++ }, onTriggerSeekStep = { seekDirs += it },
                onSelectEpisode = { selectedEpisodes += it.id },
                onClosePanel = { closedPanel++ }, onOpenPlaybackPanel = { openedPanel++ },
                onToggleInfoHud = { toggledHud++ },
            ),
        )
        assertTrue(
            handlePlayerGlobalKey(
                key = Key.Escape, controller = null, displayRateController = null,
                episodeDrawerVisible = false, nextEpisode = ep2, episodes = listOf(ep1, ep2),
                currentItemId = ep1.id, panelOpen = false,
                onHandleBack = { backCalls++ }, onTriggerSeekStep = { seekDirs += it },
                onSelectEpisode = { selectedEpisodes += it.id },
                onClosePanel = { closedPanel++ }, onOpenPlaybackPanel = { openedPanel++ },
                onToggleInfoHud = { toggledHud++ },
            ),
        )

        assertEquals(0, openedPanel)
        assertEquals(0, closedPanel)
        assertEquals(0, toggledHud)
        assertEquals(listOf(-1), seekDirs)
        assertEquals(listOf("e1"), selectedEpisodes)
        assertEquals(1, backCalls)
    }
}
