package app.cineark.tv.feature.player

import androidx.compose.ui.input.key.Key
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TvPlayerKeyHandlingTest {
    private val ep1 = LibraryItem(id = "e1", name = "E1", type = ItemType.EPISODE)
    private val ep2 = LibraryItem(id = "e2", name = "E2", type = ItemType.EPISODE)

    @Test
    fun tvHandlesRemoteMenuInfoAndCommonMediaKeys() {
        var openedPanel = 0
        var closedPanel = 0
        var toggledHud = 0
        val seekDirs = mutableListOf<Int>()
        val selectedEpisodes = mutableListOf<String>()
        var backCalls = 0

        // controller == null 且未开面板时，Menu 键不得虚开空面板锁死焦点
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
        assertTrue(
            handlePlayerGlobalKey(
                key = Key.Menu, controller = null, displayRateController = null,
                episodeDrawerVisible = false, nextEpisode = ep2, episodes = listOf(ep1, ep2),
                currentItemId = ep1.id, panelOpen = false, canOpenPlaybackPanel = true,
                onHandleBack = { backCalls++ }, onTriggerSeekStep = { seekDirs += it },
                onSelectEpisode = { selectedEpisodes += it.id },
                onClosePanel = { closedPanel++ }, onOpenPlaybackPanel = { openedPanel++ },
                onToggleInfoHud = { toggledHud++ },
            ),
        )
        assertTrue(
            handlePlayerGlobalKey(
                key = Key.Menu, controller = null, displayRateController = null,
                episodeDrawerVisible = false, nextEpisode = ep2, episodes = listOf(ep1, ep2),
                currentItemId = ep1.id, panelOpen = true,
                onHandleBack = { backCalls++ }, onTriggerSeekStep = { seekDirs += it },
                onSelectEpisode = { selectedEpisodes += it.id },
                onClosePanel = { closedPanel++ }, onOpenPlaybackPanel = { openedPanel++ },
                onToggleInfoHud = { toggledHud++ },
            ),
        )
        assertTrue(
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
                key = Key.MediaFastForward, controller = null, displayRateController = null,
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
                key = Key.MediaNext, controller = null, displayRateController = null,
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
                key = Key.Escape, controller = null, displayRateController = null,
                episodeDrawerVisible = false, nextEpisode = ep2, episodes = listOf(ep1, ep2),
                currentItemId = ep1.id, panelOpen = false,
                onHandleBack = { backCalls++ }, onTriggerSeekStep = { seekDirs += it },
                onSelectEpisode = { selectedEpisodes += it.id },
                onClosePanel = { closedPanel++ }, onOpenPlaybackPanel = { openedPanel++ },
                onToggleInfoHud = { toggledHud++ },
            ),
        )

        assertEquals(1, openedPanel)
        assertEquals(1, closedPanel)
        assertEquals(1, toggledHud)
        assertEquals(listOf(1), seekDirs)
        assertEquals(listOf("e2"), selectedEpisodes)
        assertEquals(1, backCalls)
    }

    @Test
    fun tvBlocksFastForwardRewindAndMenuWhenPanelOrErrorOverlayIsActive() {
        var openedPanel = 0
        var closedPanel = 0
        val seekDirs = mutableListOf<Int>()

        // Bento 面板打开时，快进/快退键不得在背后触发自动快进
        assertFalse(
            handlePlayerGlobalKey(
                key = Key.MediaFastForward, controller = null, displayRateController = null,
                episodeDrawerVisible = false, nextEpisode = ep2, episodes = listOf(ep1, ep2),
                currentItemId = ep1.id, panelOpen = true, hasError = false,
                onHandleBack = {}, onTriggerSeekStep = { seekDirs += it },
                onSelectEpisode = {}, onClosePanel = { closedPanel++ },
                onOpenPlaybackPanel = { openedPanel++ }, onToggleInfoHud = {},
            ),
        )
        assertFalse(
            handlePlayerGlobalKey(
                key = Key.MediaRewind, controller = null, displayRateController = null,
                episodeDrawerVisible = false, nextEpisode = ep2, episodes = listOf(ep1, ep2),
                currentItemId = ep1.id, panelOpen = true, hasError = false,
                onHandleBack = {}, onTriggerSeekStep = { seekDirs += it },
                onSelectEpisode = {}, onClosePanel = { closedPanel++ },
                onOpenPlaybackPanel = { openedPanel++ }, onToggleInfoHud = {},
            ),
        )
        // 播放报错浮层激活时，快进与 Menu 打开面板均须被屏蔽
        assertFalse(
            handlePlayerGlobalKey(
                key = Key.MediaFastForward, controller = null, displayRateController = null,
                episodeDrawerVisible = false, nextEpisode = ep2, episodes = listOf(ep1, ep2),
                currentItemId = ep1.id, panelOpen = false, hasError = true,
                onHandleBack = {}, onTriggerSeekStep = { seekDirs += it },
                onSelectEpisode = {}, onClosePanel = { closedPanel++ },
                onOpenPlaybackPanel = { openedPanel++ }, onToggleInfoHud = {},
            ),
        )
        assertFalse(
            handlePlayerGlobalKey(
                key = Key.Menu, controller = null, displayRateController = null,
                episodeDrawerVisible = false, nextEpisode = ep2, episodes = listOf(ep1, ep2),
                currentItemId = ep1.id, panelOpen = false, canOpenPlaybackPanel = true, hasError = true,
                onHandleBack = {}, onTriggerSeekStep = { seekDirs += it },
                onSelectEpisode = {}, onClosePanel = { closedPanel++ },
                onOpenPlaybackPanel = { openedPanel++ }, onToggleInfoHud = {},
            ),
        )
        assertTrue(seekDirs.isEmpty())
        assertEquals(0, openedPanel)
        assertEquals(0, closedPanel)
    }
}
