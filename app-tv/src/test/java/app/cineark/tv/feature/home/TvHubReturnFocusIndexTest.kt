package app.cineark.tv.feature.home

import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.state.PersonalCard
import app.cineark.tv.feature.state.PersonalFavoriteTypeRow
import app.cineark.tv.feature.state.PersonalFavoritesServerSection
import app.cineark.tv.feature.state.PersonalHistoryServerSection
import org.junit.Assert.assertEquals
import org.junit.Test

class TvHubReturnFocusIndexTest {
    private val srvA = MediaServer("srv-a", "主服 A", "https://a.test", ServerType.EMBY, "t1", "u1")
    private val srvB = MediaServer("srv-b", "备服 B", "https://b.test", ServerType.JELLYFIN, "t2", "u2")

    @Test
    fun resolveHubLibraryReturnFlatIndexTracksCrossServerPromotionAndRecencyReorder() {
        // 模拟从备服 B 的第 3 个媒体库返回：备服 B 成为新主服被置顶，且点击的库 v8 被提至首位（flat index = 1，0 为标题）
        val promotedSections = listOf(
            HubServerLibrariesSection(
                server = srvB,
                views = listOf(
                    MediaLibraryView("v8", "动漫"),
                    MediaLibraryView("v1", "电影"),
                    MediaLibraryView("v2", "剧集"),
                ),
            ),
            HubServerLibrariesSection(
                server = srvA,
                views = listOf(
                    MediaLibraryView("a1", "纪录片"),
                    MediaLibraryView("a2", "音乐"),
                ),
            ),
        )
        val resolved = resolveHubLibraryReturnFlatIndex(
            sections = promotedSections,
            effectiveFilterId = null,
            showSectionHeaders = true,
            targetKey = "srv-b:v8",
            fallbackIndex = 12,
        )
        assertEquals("跨服置顶后必须定位到目标库的新扁平索引 1 而非过期 fallbackIndex=12", 1, resolved)

        val resolvedSecondServer = resolveHubLibraryReturnFlatIndex(
            sections = promotedSections,
            effectiveFilterId = null,
            showSectionHeaders = true,
            targetKey = "srv-a:a2",
            fallbackIndex = 0,
        )
        // [0: B hdr, 1: v8, 2: v1, 3: v2, 4: A hdr, 5: a1, 6: a2]
        assertEquals(6, resolvedSecondServer)
    }

    @Test
    fun resolveHubHistoryAndFavoritesReturnFlatIndexMatchRenderedGridLayout() {
        val c1 = PersonalCard(srvA, LibraryItem("m1", "片1", ItemType.MOVIE))
        val c2 = PersonalCard(srvB, LibraryItem("m2", "片2", ItemType.MOVIE))
        val historySections = listOf(
            PersonalHistoryServerSection(srvA, listOf(c1)),
            PersonalHistoryServerSection(srvB, listOf(c2)),
        )
        // [0: A hdr, 1: c1, 2: B hdr, 3: c2]
        assertEquals(
            3,
            resolveHubHistoryReturnFlatIndex(historySections, null, showSectionHeaders = true, targetKey = c2.key, fallbackIndex = 0),
        )

        val epIgnored = PersonalCard(srvA, LibraryItem("e1", "单集", ItemType.EPISODE))
        val favSections = listOf(
            PersonalFavoritesServerSection(
                server = srvA,
                rows = listOf(
                    PersonalFavoriteTypeRow(ItemType.EPISODE, "单集", listOf(epIgnored)),
                    PersonalFavoriteTypeRow(ItemType.MOVIE, "电影", listOf(c1)),
                ),
            ),
            PersonalFavoritesServerSection(
                server = srvB,
                rows = listOf(PersonalFavoriteTypeRow(ItemType.MOVIE, "电影", listOf(c2))),
            ),
        )
        // 过滤单集后：[0: A hdr, 1: c1, 2: B hdr, 3: c2]
        assertEquals(
            3,
            resolveHubFavoritesReturnFlatIndex(favSections, null, showSectionHeaders = true, targetKey = c2.key, fallbackIndex = 9),
        )
        // 目标被移除时安全回退 fallbackIndex
        assertEquals(
            4,
            resolveHubFavoritesReturnFlatIndex(favSections, null, showSectionHeaders = true, targetKey = "missing", fallbackIndex = 4),
        )
    }
}
