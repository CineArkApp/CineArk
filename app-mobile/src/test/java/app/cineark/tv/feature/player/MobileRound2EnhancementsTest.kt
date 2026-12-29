package app.cineark.tv.feature.player

import app.cineark.tv.feature.home.ServerLibraryLayoutConfig
import app.cineark.tv.feature.home.applyServerLibraryLayout
import app.cineark.tv.feature.home.applyServerSectionLayout
import app.cineark.tv.feature.home.filterHeroItemsExcludingHiddenSections
import app.cineark.tv.feature.home.filterHomeItemsForLibraryLayout
import app.cineark.tv.feature.home.formatServerLibraryLayoutSummary
import app.cineark.tv.feature.home.moveServerLibraryInOrder
import app.cineark.tv.feature.home.pinServerLibraryToTop
import app.cineark.tv.feature.home.resetServerLibraryLayout
import app.cineark.tv.feature.home.resolveServerLibraryLayout
import app.cineark.tv.feature.home.toggleServerLibraryHidden
import app.cineark.tv.feature.server.HomeLibrarySection
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.feature.server.PlaySource
import app.cineark.tv.feature.settings.MobileSettingsStore
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MobileRound2EnhancementsTest {

    // [F12] 画中画宽高比夹紧、自动进入小窗与后台听剧保活规则
    @Test
    fun pipAspectRatioClampingAndBackgroundPlaybackLifecycleRules() {
        assertEquals(16 to 9, computeClampedPipAspectRatio(0, 0))
        assertEquals(16 to 9, computeClampedPipAspectRatio(-1920, 1080))
        assertEquals(16 to 9, computeClampedPipAspectRatio(1920, 1080))
        assertEquals(4 to 3, computeClampedPipAspectRatio(1440, 1080))

        // 2.40:1 超宽银幕蓝光（3840x1600 = 2.40 > Android PiP 上限 2.39）必须安全夹紧在 2.38
        val (wideNum, wideDen) = computeClampedPipAspectRatio(3840, 1600)
        val wideRatio = wideNum.toDouble() / wideDen.toDouble()
        assertTrue("Ultrawide ratio $wideRatio must be <= 2.39", wideRatio in 0.41841..2.39)
        assertEquals(119 to 50, wideNum to wideDen)

        // 细长竖屏（360x1200 = 0.30 < Android PiP 下限 0.41841）必须安全夹紧在 0.42
        val (tallNum, tallDen) = computeClampedPipAspectRatio(360, 1200)
        val tallRatio = tallNum.toDouble() / tallDen.toDouble()
        assertTrue("Tall ratio $tallRatio must be >= 0.41841", tallRatio in 0.41841..2.39)
        assertEquals(21 to 50, tallNum to tallDen)

        assertTrue(
            shouldAutoEnterPipOnLeave(
                isOnPlayerRoute = true,
                hasActiveSession = true,
                playWhenReady = true,
                hasError = false,
                autoEnterPipEnabled = true,
            ),
        )
        assertFalse(
            shouldAutoEnterPipOnLeave(
                isOnPlayerRoute = true,
                hasActiveSession = true,
                playWhenReady = false,
                hasError = false,
                autoEnterPipEnabled = true,
            ),
        )
        assertFalse(
            shouldAutoEnterPipOnLeave(
                isOnPlayerRoute = false,
                hasActiveSession = true,
                playWhenReady = true,
                hasError = false,
                autoEnterPipEnabled = true,
            ),
        )

        // PiP 模式中不因失焦/onPause 暂停播放
        assertTrue(
            shouldKeepPlaybackAliveInBackground(
                isInPipMode = true,
                isFinishing = false,
                isOnPlayerRoute = true,
                hasActiveSession = true,
                backgroundAudioEnabled = false,
            ),
        )
        // 息屏/切后台时仅当开启「后台听剧」才继续播放音频
        assertFalse(
            shouldKeepPlaybackAliveInBackground(
                isInPipMode = false,
                isFinishing = false,
                isOnPlayerRoute = true,
                hasActiveSession = true,
                backgroundAudioEnabled = false,
            ),
        )
        assertTrue(
            shouldKeepPlaybackAliveInBackground(
                isInPipMode = false,
                isFinishing = false,
                isOnPlayerRoute = true,
                hasActiveSession = true,
                backgroundAudioEnabled = true,
            ),
        )
        // Activity 销毁退出时即使开了后台听剧也必须停止
        assertFalse(
            shouldKeepPlaybackAliveInBackground(
                isInPipMode = true,
                isFinishing = true,
                isOnPlayerRoute = true,
                hasActiveSession = true,
                backgroundAudioEnabled = true,
            ),
        )
        // 用户点击 PiP 小窗关闭按钮 (X) 时，即使开了后台听剧也必须立即暂停
        assertFalse(
            shouldKeepPlaybackAliveInBackground(
                isInPipMode = false,
                isFinishing = false,
                isOnPlayerRoute = true,
                hasActiveSession = true,
                backgroundAudioEnabled = true,
                dismissedFromPip = true,
            ),
        )
        // 手势上滑回桌面时系统先派发 onWindowFocusChanged(false) 再进入 PiP：开启自动画中画时绝不提前误暂停
        assertTrue(
            shouldKeepPlaybackOnWindowFocusLoss(
                isInPipMode = false,
                isFinishing = false,
                isOnPlayerRoute = true,
                hasActiveSession = true,
                backgroundAudioEnabled = false,
                isPipSupported = true,
                autoEnterPipEnabled = true,
            ),
        )
        assertFalse(
            shouldKeepPlaybackOnWindowFocusLoss(
                isInPipMode = false,
                isFinishing = false,
                isOnPlayerRoute = true,
                hasActiveSession = true,
                backgroundAudioEnabled = false,
                isPipSupported = true,
                autoEnterPipEnabled = false,
            ),
        )
    }

    // [F12] 外部播放器调用规格构造（MIME、鉴权 Header 展平与续播毫秒进度）
    @Test
    fun externalPlayerSpecResolvesMimeHeadersAndResumePosition() {
        assertNull(buildExternalPlayerLaunchSpec(null, "测试"))
        assertNull(
            buildExternalPlayerLaunchSpec(
                PlaySource(itemId = "m1", streamUrl = "   ", container = "mkv", directPlay = true, playSessionId = null),
                "测试",
            ),
        )

        val src = PlaySource(
            itemId = "ep-12",
            streamUrl = "https://cdn.emby.example/videos/12/stream.mkv?api_key=abc",
            container = "mkv",
            directPlay = true,
            playSessionId = "ps-1",
            requestHeaders = linkedMapOf(
                "X-Emby-Token" to "tok-secret",
                "User-Agent" to "CineArk/1.0",
            ),
        )
        val spec = buildExternalPlayerLaunchSpec(src, "葬送的芙莉莲 · S1:E12", positionMs = 425_000L)
        assertNotNull(spec)
        assertEquals("video/x-matroska", spec!!.mimeType)
        assertEquals("葬送的芙莉莲 · S1:E12", spec.title)
        assertEquals(425_000L, spec.positionMs)
        assertArrayEquals(
            arrayOf("X-Emby-Token", "tok-secret", "User-Agent", "CineArk/1.0"),
            spec.flatHeaders,
        )

        // 异源 .strm / 302 CDN 直链（requestHeaders 为空，RequiredHttpHeaders 含专属 UA / Referer）必须透传给外部播放器
        val strmSrc = PlaySource(
            itemId = "m-strm",
            streamUrl = "https://alist.cdn.example/d/Movies/Dune.mkv",
            container = "mkv",
            directPlay = true,
            playSessionId = "ps-2",
            requestHeaders = linkedMapOf("user-agent" to "CineArk/1.0"),
            requiredHttpHeaders = linkedMapOf(
                "User-Agent" to "PanDownload/2.0",
                "Referer" to "https://alist.cdn.example/",
            ),
        )
        val strmSpec = buildExternalPlayerLaunchSpec(strmSrc, "沙丘")
        assertNotNull(strmSpec)
        assertFalse("异源 CDN 直链严禁拼接主站 api_key", strmSpec!!.streamUrl.contains("api_key"))
        assertArrayEquals(
            arrayOf("User-Agent", "PanDownload/2.0", "Referer", "https://alist.cdn.example/"),
            strmSpec.flatHeaders,
        )

        // Jellyfin 同源直链默认将 Token 放在 Header 中，导出给 VLC 等外部播放器时自动补齐同源 api_key 防 401
        val jfSameOriginSrc = PlaySource(
            itemId = "jf-1",
            streamUrl = "https://jf.home.example:8443/Videos/jf-1/stream?static=true",
            container = "mkv",
            directPlay = true,
            playSessionId = "ps-jf",
            requestHeaders = linkedMapOf("X-Emby-Token" to "jf-secret-tok"),
            serverOriginUrl = "https://jf.home.example:8443",
            serverAuthHeaders = linkedMapOf("X-Emby-Token" to "jf-secret-tok"),
        )
        val jfSpec = buildExternalPlayerLaunchSpec(jfSameOriginSrc, "Jellyfin 原盘")
        assertNotNull(jfSpec)
        assertEquals(
            "https://jf.home.example:8443/Videos/jf-1/stream?static=true&api_key=jf-secret-tok",
            jfSpec!!.streamUrl,
        )

        assertEquals("application/x-mpegURL", resolveExternalPlayerMimeType("https://a.test/live/master.m3u8?token=1", null))
        assertEquals("video/mp4", resolveExternalPlayerMimeType("https://a.test/stream", "mp4"))
        assertEquals("video/*", resolveExternalPlayerMimeType("https://a.test/direct/302", null))
    }

    // [F13] 按服务器隐藏指定媒体库 & 自定义首页栏目排序（多服隔离、新库追加与 Hero 防穿透）
    @Test
    fun perServerLibraryVisibilityAndSectionOrderingIsolateServersAndFilterHero() {
        val viewsA = listOf(
            MediaLibraryView("v-movies", "4K 电影", "movies"),
            MediaLibraryView("v-anime", "番剧动漫", "tvshows"),
            MediaLibraryView("v-nsfw", "私密专区", "movies"),
            MediaLibraryView("v-doc", "纪录片", "movies"),
        )
        val sectionsA = viewsA.map { v ->
            HomeLibrarySection(
                view = v,
                items = listOf(LibraryItem("${v.id}-item", "${v.name}条目", ItemType.MOVIE)),
            )
        }

        var raw = ""
        // 隐藏 srv-a 的 v-nsfw，并将 v-anime 置顶、v-doc 上移
        raw = toggleServerLibraryHidden(raw, "srv-a", "v-nsfw")
        raw = pinServerLibraryToTop(raw, "srv-a", viewsA, "v-anime")
        raw = moveServerLibraryInOrder(raw, "srv-a", viewsA, "v-doc", delta = -1)

        // srv-b 完全不受 srv-a 配置影响
        val cfgB = resolveServerLibraryLayout(raw, "srv-b")
        assertFalse(cfgB.isCustomized)
        assertEquals(viewsA.map { it.id }, applyServerLibraryLayout(viewsA, cfgB).map { it.id })

        val cfgA = resolveServerLibraryLayout(raw, "srv-a")
        assertTrue(cfgA.isCustomized)
        assertEquals(setOf("v-nsfw"), cfgA.hiddenIds)
        assertEquals("已隐藏 1 个 · 自定义排序", formatServerLibraryLayoutSummary(raw, "srv-a", viewsA.size))

        val projectedViews = applyServerLibraryLayout(viewsA, cfgA)
        assertEquals(listOf("v-anime", "v-movies", "v-doc"), projectedViews.map { it.id })

        val projectedSections = applyServerSectionLayout(sectionsA, cfgA)
        assertEquals(listOf("v-anime", "v-movies", "v-doc"), projectedSections.map { it.view.id })

        // 服务端后续新增的媒体库自动保留在末尾，不被丢弃
        val viewsWithNew = viewsA + MediaLibraryView("v-concerts", "演唱会", "musicvideos")
        assertEquals(
            listOf("v-anime", "v-movies", "v-doc", "v-concerts"),
            applyServerLibraryLayout(viewsWithNew, cfgA).map { it.id },
        )

        // 仅属于被隐藏库（v-nsfw）的条目不得穿透到首页 Hero 大图，同时保留正常库条目
        val heroPool = listOf(
            LibraryItem("v-nsfw-item", "私密条目", ItemType.MOVIE),
            LibraryItem("v-anime-item", "番剧条目", ItemType.MOVIE),
        )
        val filteredHero = filterHeroItemsExcludingHiddenSections(heroPool, sectionsA, cfgA)
        assertEquals(listOf("v-anime-item"), filteredHero.map { it.id })

        // 当用户隐藏当前服全部媒体库时，首页回退 items 池也必须清空，防止回退按类型分组行重新漏出隐藏库内容
        val allHiddenCfg = ServerLibraryLayoutConfig(hiddenIds = viewsA.map { it.id }.toSet())
        val allHomeItems = sectionsA.flatMap { it.items }
        assertTrue(filterHomeItemsForLibraryLayout(allHomeItems, sectionsA, allHiddenCfg).isEmpty())

        // 首屏分段尚未加载完成（loading=true, rawSections=empty）且存在隐藏库时，不得抢先闪出未验明归属的全局 Hero/items
        assertTrue(filterHeroItemsExcludingHiddenSections(heroPool, emptyList(), cfgA, loading = true).isEmpty())
        assertTrue(filterHomeItemsForLibraryLayout(allHomeItems, emptyList(), cfgA, loading = true).isEmpty())

        // 当被隐藏库满 14 条上限且其第 15 条溢出到全局 Hero 池、把原 Hero 全部占满时：既不能漏出第 15 条，又能从可见库自动补位 Hero
        val bigHiddenItems = (1..14).map { idx -> LibraryItem("nsfw-$idx", "私密$idx", ItemType.MOVIE) }
        val overflowHiddenHero = listOf(LibraryItem("nsfw-15", "私密溢出15", ItemType.MOVIE))
        val visibleAnimeHero = LibraryItem("anime-hero", "芙莉莲", ItemType.SERIES, backdropUrl = "https://img.test/bg.jpg")
        val overflowSections = listOf(
            HomeLibrarySection(MediaLibraryView("v-nsfw", "私密专区", "movies"), bigHiddenItems),
            HomeLibrarySection(MediaLibraryView("v-anime", "番剧动漫", "tvshows"), listOf(visibleAnimeHero)),
        )
        val refilledHero = filterHeroItemsExcludingHiddenSections(overflowHiddenHero, overflowSections, cfgA)
        assertEquals(listOf("anime-hero"), refilledHero.map { it.id })

        // 重置 srv-a 后恢复空串默认态
        val resetRaw = resetServerLibraryLayout(raw, "srv-a")
        assertEquals("", resetRaw)
        assertEquals(ServerLibraryLayoutConfig(), resolveServerLibraryLayout(resetRaw, "srv-a"))
    }

    // [F12 / F13 / F15] MobileSettingsStore 校验与章节子抽屉标签路由
    @Test
    fun mobileSettingsSchemaValidatesTypesAndSheetRoutesChaptersUnderMore() {
        val defaults = MobileSettingsStore.decode(emptyMap<String, Any?>())
        assertTrue(defaults.autoEnterPip)
        assertFalse(defaults.backgroundAudioPlayback)
        assertEquals("", defaults.serverLibraryLayouts)

        val decoded = MobileSettingsStore.decode(
            mapOf(
                MobileSettingsStore.K_AUTO_ENTER_PIP to false,
                MobileSettingsStore.K_BACKGROUND_AUDIO to true,
                MobileSettingsStore.K_SERVER_LIBRARY_LAYOUTS to "{\"s1\":{\"hiddenIds\":[\"v1\"]}}",
            ),
            strict = true,
        )
        assertFalse(decoded.autoEnterPip)
        assertTrue(decoded.backgroundAudioPlayback)
        assertEquals(setOf("v1"), resolveServerLibraryLayout(decoded.serverLibraryLayouts, "s1").hiddenIds)

        assertThrows(IllegalArgumentException::class.java) {
            MobileSettingsStore.SCHEMA.validate(MobileSettingsStore.K_AUTO_ENTER_PIP, "not_bool")
        }
        assertEquals(MobileSheetTab.MORE, resolveMobileSheetTab(OsdPanel.PLAYBACK, PlaybackSubPanel.CHAPTERS))
    }
}
