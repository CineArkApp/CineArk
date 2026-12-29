package app.cineark.tv.feature.player

import android.content.Context
import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.printToString
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import app.cineark.tv.app.CineArkApplication
import app.cineark.tv.core.auth.model.AccountAvatarPresets
import app.cineark.tv.core.auth.model.ServerRoute
import app.cineark.tv.core.auth.store.db.AuthDatabase
import app.cineark.tv.core.auth.store.db.ServerAccount
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.data.backup.BackupManager
import app.cineark.tv.core.data.net.restrictCleartextToLan
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.resolveArkUiProfile
import app.cineark.tv.core.ui.platform.ArkBackHandlerHost
import app.cineark.tv.core.ui.platform.LocalArkBackHandlerHost
import app.cineark.tv.core.ui.platform.LocalArkWindowChrome
import app.cineark.tv.core.ui.platform.NoOpArkWindowChrome
import app.cineark.tv.core.ui.theme.CineArkTheme
import app.cineark.tv.feature.home.DashboardScreen
import app.cineark.tv.feature.home.ServerLibraryLayoutConfig
import app.cineark.tv.feature.home.applyServerLibraryLayout
import app.cineark.tv.feature.home.applyServerSectionLayout
import app.cineark.tv.feature.home.filterHeroItemsExcludingHiddenSections
import app.cineark.tv.feature.home.filterHomeItemsForLibraryLayout
import app.cineark.tv.feature.server.HomeLibrarySection
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaChapter
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.feature.server.PlaySource
import app.cineark.tv.feature.settings.MobileSettingsStore
import app.cineark.tv.feature.state.DashboardTab
import app.cineark.tv.feature.state.PlayerSession
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.net.InetSocketAddress
import java.net.ProtocolException
import java.net.Proxy
import java.util.UUID

/**
 * 移动端（手机/平板）第二轮修复专项 UI 与存储运行验证：
 * 1. 章节抽屉从底栏胶囊直开及从「更多 -> 章节列表」进入时的自动滚动定位与点击快跳；
 * 2. 隐藏媒体库在首页冷启动分段未返回窗口期（loading=true）防闪现、>=14 条溢出拦截及 Hero 轮播自动回填；
 * 3. BackupManager.applyRestoreData 直写恢复后明文 HTTP 白名单（主线路 + 备用线路）即时生效与端专属设置恢复。
 */
@OptIn(ExperimentalTestApi::class)
class MobileRound2RuntimeVerificationTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context: Context get() = instrumentation.targetContext

    private val backHost = object : ArkBackHandlerHost {
        @Composable
        override fun Register(enabled: Boolean, onBack: () -> Unit) {
            BackHandler(enabled = enabled, onBack = onBack)
        }
    }

    private fun exists(matcher: SemanticsMatcher): Boolean =
        compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(matcher: SemanticsMatcher, timeoutMs: Long = 6_000L) {
        try {
            compose.waitUntil(timeoutMs) { exists(matcher) }
        } catch (timeout: ComposeTimeoutException) {
            throw AssertionError(
                "等待节点超时: ${matcher.description}\n" + compose.onRoot().printToString().takeLast(3500),
                timeout,
            )
        }
    }

    @Test
    fun mobileChapterSheetAutoScrollsToActiveChapterFromBothPillAndMoreMenu() {
        val wav = buildSilentWav(120)
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").header("Content-Type", "audio/wav")
                .header("Content-Length", wav.size.toString()).body(wav.toResponseBody()).build()
        }.build()
        val graph = (context.applicationContext as CineArkApplication).graph
        val chapters = (0 until 20).map { idx ->
            MediaChapter(
                name = "章节标题${idx + 1}",
                startMs = idx * 5_000L,
                markerType = if (idx == 1) "IntroStart" else null,
            )
        }
        val ep = LibraryItem(
            id = "ep-ch-mobile",
            name = "终章测试",
            type = ItemType.EPISODE,
            seriesId = "show-ch",
            seriesName = "葬送的芙莉莲",
            parentIndexNumber = 1,
            indexNumber = 28,
            runTicks = 120_000L * 10_000L,
            chapters = chapters,
        )
        lateinit var ctrl: PlayerController
        instrumentation.runOnMainSync {
            ctrl = PlayerController(context, graph.danmakuRepository, graph.introRepository, baseHttpClient = client)
            ctrl.prepare(PlaySource(ep.id, "https://example.test/ch.wav", "wav", true))
            ctrl.player!!.pause()
        }

        try {
            compose.setContent {
                val config = LocalConfiguration.current
                val profile = resolveArkUiProfile(
                    isTvDevice = false,
                    windowWidthDp = config.screenWidthDp,
                    windowHeightDp = config.screenHeightDp,
                )
                CompositionLocalProvider(LocalArkBackHandlerHost provides backHost) {
                    CineArkTheme(profile = profile) {
                        CompositionLocalProvider(LocalArkWindowChrome provides NoOpArkWindowChrome) {
                            PlayerScreen(
                                session = PlayerSession(item = ep),
                                controller = ctrl,
                                settingsStore = graph.settingsStore,
                                onBack = {},
                            )
                        }
                    }
                }
            }

            compose.waitUntil(12_000L) {
                compose.runOnUiThread { (ctrl.player?.duration ?: 0L) > 110_000L }
            }

            // 定位到 72s（第 15 章：70s - 75s），验证底栏「章节」胶囊直开自动滚动到第 15 章
            compose.runOnUiThread {
                ctrl.player!!.seekTo(72_000L)
                ctrl.player!!.pause()
            }
            compose.waitForIdle()

            val chaptersPill = hasText("章节") and hasClickAction()
            if (!exists(chaptersPill)) {
                compose.onRoot().performTouchInput { click() }
            }
            waitFor(chaptersPill)
            val pillNode = compose.onAllNodes(chaptersPill).onFirst()
            if (exists(chaptersPill and hasAnyAncestor(hasScrollAction()))) {
                pillNode.performScrollTo()
            }
            pillNode.performTouchInput { click() }

            val ch15Matcher = hasText("15. 章节标题15", substring = true)
            waitFor(ch15Matcher)
            compose.waitForIdle()

            val rootBounds = compose.onRoot().getBoundsInRoot()
            val ch15Bounds = compose.onNode(ch15Matcher).assertIsDisplayed().getBoundsInRoot()
            assertTrue(
                "第 15 章应自动滚入抽屉可视区域内: ch15Bounds=$ch15Bounds, root=$rootBounds",
                ch15Bounds.top.value >= 0f && ch15Bounds.bottom.value <= rootBounds.bottom.value,
            )

            // 点击第 16 章（75s），验证立即快跳并自动收起抽屉
            val ch16Matcher = hasText("16. 章节标题16", substring = true)
            compose.onNode(ch16Matcher).performTouchInput { click() }
            compose.waitUntil(5_000L) { !exists(hasText("章节快跳（共 20 章）")) }
            val jumpedPos = compose.runOnUiThread { ctrl.player!!.currentPosition }
            assertTrue("点击第 16 章应跳转至 75000ms 附近，实际=${jumpedPos}ms", jumpedPos in 74_500L..75_500L)

            // 路径 B：将播放进度切回 2s（第 1 章），从顶栏「更多选项与详情」向下滚动点击「章节列表」，验证自动滚回顶部显示第 1 章
            compose.runOnUiThread {
                ctrl.player!!.seekTo(2_000L)
                ctrl.player!!.pause()
            }
            compose.waitForIdle()
            val moreBtn = hasContentDescription("更多选项与详情")
            if (!exists(moreBtn)) {
                compose.onRoot().performTouchInput { click() }
            }
            waitFor(moreBtn)
            compose.onNode(moreBtn).performTouchInput { click() }

            val moreChaptersEntry = hasText("章节列表", substring = true) and hasClickAction()
            waitFor(moreChaptersEntry)
            val entryNode = compose.onAllNodes(moreChaptersEntry).onFirst()
            if (exists(moreChaptersEntry and hasAnyAncestor(hasScrollAction()))) {
                entryNode.performScrollTo()
            }
            entryNode.performTouchInput { click() }

            val ch1Matcher = hasText("1. 章节标题1")
            waitFor(ch1Matcher)
            compose.waitForIdle()
            compose.onNode(ch1Matcher).assertIsDisplayed()
        } finally {
            instrumentation.runOnMainSync { ctrl.release() }
        }
    }

    @Test
    fun mobileHiddenLibraryNeverFlashesDuringColdLoadAndHandlesPreviewCapOverflowAndHeroRefill() {
        val layoutConfig = ServerLibraryLayoutConfig(
            orderedIds = listOf("v-anime", "v-doc"),
            hiddenIds = setOf("v-secret"),
        )
        val rawViews = listOf(
            MediaLibraryView("v-secret", "私密专区", "movies"),
            MediaLibraryView("v-doc", "纪录片库", "movies"),
            MediaLibraryView("v-anime", "番剧动漫", "tvshows"),
        )
        val secretPreview14 = (1..14).map { idx ->
            LibraryItem("sec-$idx", "私密影片$idx", ItemType.MOVIE, backdropUrl = "https://img.test/sec$idx.jpg")
        }
        val secretOverflow15 = LibraryItem(
            id = "sec-15",
            name = "私密第15部溢出片",
            type = ItemType.MOVIE,
            backdropUrl = "https://img.test/sec15.jpg",
        )
        val animeItem = LibraryItem(
            id = "ani-1",
            name = "动漫置顶大片",
            type = ItemType.SERIES,
            backdropUrl = "https://img.test/ani1.jpg",
        )
        val docItem = LibraryItem(
            id = "doc-1",
            name = "自然探索纪录片",
            type = ItemType.MOVIE,
            backdropUrl = "https://img.test/doc1.jpg",
        )

        var loading by mutableStateOf(true)
        var rawSections by mutableStateOf<List<HomeLibrarySection>>(emptyList())
        val globalHero = listOf(secretPreview14.first(), secretOverflow15)
        val globalItems = secretPreview14 + secretOverflow15 + listOf(docItem, animeItem)

        compose.setContent {
            val config = LocalConfiguration.current
            val profile = resolveArkUiProfile(
                isTvDevice = false,
                windowWidthDp = config.screenWidthDp,
                windowHeightDp = config.screenHeightDp,
            )
            val visibleViews = applyServerLibraryLayout(rawViews, layoutConfig)
            val visibleSections = applyServerSectionLayout(rawSections, layoutConfig)
            val visibleHero = filterHeroItemsExcludingHiddenSections(
                heroItems = globalHero,
                rawSections = rawSections,
                config = layoutConfig,
                loading = loading,
            )
            val visibleItems = filterHomeItemsForLibraryLayout(
                items = globalItems,
                rawSections = rawSections,
                config = layoutConfig,
                loading = loading,
            )
            CompositionLocalProvider(LocalArkBackHandlerHost provides backHost) {
                CineArkTheme(profile = profile) {
                    DashboardScreen(
                        items = visibleItems,
                        heroItems = visibleHero,
                        libraryViews = visibleViews,
                        librarySections = visibleSections,
                        selectedTab = DashboardTab.HOME,
                        onTabSelected = {},
                        listState = LazyListState(),
                        onItemClick = {},
                    )
                }
            }
        }

        // 阶段 1：loading=true 且分段尚未返回（1-2 秒冷启动窗口），隐藏库海报与标题绝不可闪现
        compose.waitForIdle()
        assertFalse("冷启动分段未就绪时不得闪现隐藏库首片", exists(hasText("私密影片1", substring = true)))
        assertFalse("冷启动分段未就绪时不得闪现隐藏库溢出片", exists(hasText("私密第15部溢出片", substring = true)))
        assertFalse("媒体库入口不得显示已隐藏的私密专区", exists(hasText("私密专区", substring = true)))

        // 阶段 2：分段返回（私密专区满 14 条预览），验证第 15 条溢出片也被白名单拦下，且 Hero 自动用排在首位的番剧动漫回填
        compose.runOnIdle {
            rawSections = listOf(
                HomeLibrarySection(rawViews[0], secretPreview14),
                HomeLibrarySection(rawViews[1], listOf(docItem)),
                HomeLibrarySection(rawViews[2], listOf(animeItem)),
            )
            loading = false
        }
        waitFor(hasText("动漫置顶大片", substring = true))
        waitFor(hasText("番剧动漫", substring = true))
        compose.waitForIdle()

        assertFalse("分段加载完成后不得泄漏隐藏库条目", exists(hasText("私密影片1", substring = true)))
        assertFalse("分段加载完成后不得泄漏 >=14 上限外的第 15 条隐藏库溢出片", exists(hasText("私密第15部溢出片", substring = true)))
        assertFalse("分段加载完成后不得渲染隐藏库标题", exists(hasText("私密专区", substring = true)))
    }

    @Test
    fun mobileBackupRestoreImmediatelySyncsCleartextAllowlistAndPreservesMobileSettings() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, AuthDatabase::class.java).build()
        val dao = db.serverAccountDao()
        val prefName = "mobile-restore-verify-${UUID.randomUUID()}"
        val isolatedPrefs = context.getSharedPreferences(prefName, Context.MODE_PRIVATE)
        val isolatedCtx = object : ContextWrapper(context) {
            override fun getSharedPreferences(name: String, mode: Int) = isolatedPrefs
        }
        val proxyBackend = MockWebServer()
        proxyBackend.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                MockResponse().setResponseCode(200).setBody("OK:${request.requestLine}")
        }
        proxyBackend.start()

        val httpClient = OkHttpClient.Builder()
            .proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", proxyBackend.port)))
            .restrictCleartextToLan()
            .build()

        try {
            BackupManager.applyRestoreData(
                ctx = isolatedCtx,
                dao = dao,
                data = BackupManager.RestoreData(accounts = emptyList(), settings = emptyMap()),
                sourceLabel = "clear",
            )
            assertTrue(
                "恢复前公网明文 HTTP 必须被 MediaNetworkPolicy 拦截",
                runCatching {
                    httpClient.newCall(Request.Builder().url("http://public-emby.example:8096/Items").build())
                        .execute().close()
                }.exceptionOrNull() is ProtocolException,
            )

            val allowedAccount = ServerAccount(
                serverId = "srv-allow-http",
                userId = "u1",
                name = "明文公益服",
                baseUrl = "http://public-emby.example:8096",
                defaultBaseUrl = "http://public-emby.example:8096",
                accessToken = "tok-allow",
                type = ServerType.EMBY,
                lastUsed = 1_000L,
                routesJson = AccountAvatarPresets.encodeRoutes(
                    listOf(ServerRoute(id = "r-line2", name = "备用直连", url = "http://line2-emby.example:8097")),
                ),
                allowInsecureHttp = true,
            )
            val blockedAccount = ServerAccount(
                serverId = "srv-block-http",
                userId = "u2",
                name = "严格HTTPS服",
                baseUrl = "https://secure-emby.example",
                defaultBaseUrl = "https://secure-emby.example",
                accessToken = "tok-sec",
                type = ServerType.EMBY,
                lastUsed = 900L,
                routesJson = AccountAvatarPresets.encodeRoutes(
                    listOf(ServerRoute(id = "r-unauth", name = "未授权明文线", url = "http://unauth-line.example:8098")),
                ),
                allowInsecureHttp = false,
            )
            val snapshotJson = BackupManager.encodeSnapshot(
                accounts = listOf(allowedAccount, blockedAccount),
                prefsMap = mapOf(
                    "skip_intro" to false,
                    MobileSettingsStore.K_AUTO_ENTER_PIP to false,
                    MobileSettingsStore.K_BACKGROUND_AUDIO to true,
                    MobileSettingsStore.K_SERVER_LIBRARY_LAYOUTS to """{"srv-allow-http":{"hiddenIds":["v-hide"]}}""",
                ),
            )
            val crossClientDecoded = BackupManager.decodeSnapshot(snapshotJson).let { base ->
                base.copy(settings = base.settings + ("seek_delay_sec" to 4))
            }

            BackupManager.applyRestoreData(isolatedCtx, dao, crossClientDecoded, "mobile-verify")

            httpClient.newCall(Request.Builder().url("http://public-emby.example:8096/Items").build()).execute().use { resp ->
                assertEquals(200, resp.code)
            }
            httpClient.newCall(Request.Builder().url("http://line2-emby.example:8097/Items").build()).execute().use { resp ->
                assertEquals(200, resp.code)
            }
            assertTrue(
                "未开启 allowInsecureHttp 的服务器明文线路必须继续被拦截",
                runCatching {
                    httpClient.newCall(Request.Builder().url("http://unauth-line.example:8098/Items").build())
                        .execute().close()
                }.exceptionOrNull() is ProtocolException,
            )

            val store = AppSettingsStore(isolatedPrefs)
            val restoredMobile = MobileSettingsStore.read(store)
            assertFalse(restoredMobile.autoEnterPip)
            assertTrue(restoredMobile.backgroundAudioPlayback)
            assertTrue(restoredMobile.serverLibraryLayouts.contains("v-hide"))
            assertFalse("移动端恢复备份时应自动剔除 TV 专属设置键", isolatedPrefs.contains("seek_delay_sec"))
        } finally {
            runCatching {
                BackupManager.applyRestoreData(
                    ctx = isolatedCtx,
                    dao = dao,
                    data = BackupManager.RestoreData(accounts = emptyList(), settings = emptyMap()),
                    sourceLabel = "cleanup",
                )
            }
            db.close()
            context.deleteSharedPreferences(prefName)
            runCatching { proxyBackend.shutdown() }
        }
    }
}
