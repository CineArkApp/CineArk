package app.cineark.tv.feature.player

import android.content.Context
import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocusable
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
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
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveArkUiProfile
import app.cineark.tv.core.ui.platform.ArkBackHandlerHost
import app.cineark.tv.core.ui.platform.LocalArkBackHandlerHost
import app.cineark.tv.core.ui.theme.CineArkTheme
import app.cineark.tv.feature.details.MediaDetailsScreen
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaAudioTrack
import app.cineark.tv.feature.server.MediaChapter
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.MediaSubtitleTrack
import app.cineark.tv.feature.server.MediaVersion
import app.cineark.tv.feature.server.PlaySource
import app.cineark.tv.feature.settings.SettingsScreenV2
import app.cineark.tv.feature.settings.TvSettingsStore
import app.cineark.tv.feature.state.DetailsUiState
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
 * Android TV 端第二轮修复专项模拟器运行验证：
 * 1. Bento 章节快跳面板从底栏「章节」胶囊直开及从「设置 -> 章节列表」进入时的首帧真实进度落焦、自动滚动入视口与遥控确认快跳；
 * 2. BackupManager.applyRestoreData 直写恢复后明文 HTTP 白名单即时生效与跨端过滤手机专属设置键。
 */
@OptIn(ExperimentalTestApi::class)
class TvRound2RuntimeVerificationTest {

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

    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun tvChapterPanelSyncsLiveProgressFocusesAndScrollsActiveChapterAndSeeksByDpad() {
        instrumentation.setInTouchMode(false)
        val graph = (context.applicationContext as CineArkApplication).graph
        val wav = buildSilentWav(120)
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").header("Content-Type", "audio/wav")
                .header("Content-Length", wav.size.toString()).body(wav.toResponseBody()).build()
        }.build()

        val chapters = (0 until 20).map { idx ->
            MediaChapter(
                name = "章节标题${idx + 1}",
                startMs = idx * 5_000L,
                markerType = if (idx == 1) "IntroStart" else null,
            )
        }
        val movie = LibraryItem(
            id = "tv-ch-movie",
            name = "剧场版章节验证",
            type = ItemType.MOVIE,
            runTicks = 120_000L * 10_000L,
            chapters = chapters,
        )
        lateinit var ctrl: PlayerController
        instrumentation.runOnMainSync {
            ctrl = PlayerController(context, graph.danmakuRepository, graph.introRepository, baseHttpClient = http)
            ctrl.prepare(PlaySource(movie.id, "https://example.test/tv_ch.wav", "wav", true))
            ctrl.player!!.pause()
        }

        try {
            val profile = resolveArkUiProfile(isTvDevice = true, windowWidthDp = 960, windowHeightDp = 540)
            compose.setContent {
                val inputModeManager = LocalInputModeManager.current
                LaunchedEffect(Unit) {
                    inputModeManager.requestInputMode(InputMode.Keyboard)
                }
                CompositionLocalProvider(LocalArkUiProfile provides profile, LocalArkBackHandlerHost provides backHost) {
                    CineArkTheme(profile = profile) {
                        PlayerScreen(
                            session = PlayerSession(item = movie),
                            controller = ctrl,
                            settingsStore = graph.settingsStore,
                            episodes = listOf(movie),
                            onBack = {},
                        )
                    }
                }
            }

            compose.waitUntil(12_000L) {
                compose.runOnUiThread { (ctrl.player?.duration ?: 0L) > 110_000L }
            }
            // 将真实播放器定位到 72s（第 15 章：70s - 75s）
            compose.runOnUiThread {
                ctrl.player!!.seekTo(72_000L)
                ctrl.player!!.pause()
            }
            compose.waitForIdle()

            // 按下键呼出 TV 底部控制栏：单集无多音轨无字幕时，初始胶囊焦点应直接落在「章节」
            compose.onAllNodes(isFocusable()).onFirst()
                .performSemanticsAction(SemanticsActions.RequestFocus)
                .performKeyInput { pressKey(Key.DirectionDown) }

            val chaptersPillFocused = hasText("章节") and isFocused()
            waitFor(chaptersPillFocused)

            // 按确认键直达底部横向章节卡片抽屉，验证首帧即以真实播放进度 72s 落焦第 15 章并自动滚入视口（绝不误锁第 1 章）
            compose.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
            waitFor(hasText("章节 · 共 20 章"))

            val ch15Focused = hasContentDescription("15. 章节标题15") and isFocused()
            waitFor(ch15Focused)
            compose.waitForIdle()

            val rootBounds = compose.onRoot().getBoundsInRoot()
            val ch15Bounds = compose.onNode(ch15Focused).assertIsDisplayed().getBoundsInRoot()
            assertTrue(
                "TV 底部章节卡片抽屉第 15 章应自动滚入可视窗口: ch15=$ch15Bounds, root=$rootBounds",
                ch15Bounds.left.value >= 0f && ch15Bounds.right.value <= rootBounds.right.value &&
                    ch15Bounds.top.value >= 0f && ch15Bounds.bottom.value <= rootBounds.bottom.value,
            )

            // 按右方向键横向移动到第 16 章（75s）并按确认键快跳
            compose.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
            waitFor(hasContentDescription("16. 章节标题16") and isFocused())
            compose.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }

            compose.waitUntil(5_000L) { !exists(hasText("章节 · 共 20 章")) }
            val jumpedPos = compose.runOnUiThread { ctrl.player!!.currentPosition }
            assertTrue("遥控确认第 16 章应跳至 75000ms 附近，实际=${jumpedPos}ms", jumpedPos in 74_500L..75_500L)

            // 再次打开底部章节抽屉，按上方向键关闭抽屉并精确回到「章节」胶囊（且确认无屏幕返回/关闭按钮）
            compose.onAllNodes(isFocusable()).onFirst()
                .performSemanticsAction(SemanticsActions.RequestFocus)
                .performKeyInput { pressKey(Key.DirectionDown) }
            waitFor(chaptersPillFocused)
            compose.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
            waitFor(hasContentDescription("16. 章节标题16") and isFocused())
            assertFalse("TV 章节抽屉不应渲染触控关闭按钮", exists(hasContentDescription("关闭章节")))
            compose.onRoot().performKeyInput { pressKey(Key.DirectionUp) }
            compose.waitUntil(5_000L) { !exists(hasText("章节 · 共 20 章")) }
            waitFor(chaptersPillFocused)

            // 进入「设置」根面板，验证已按精简规范移除重复的「章节列表」入口
            repeat(6) {
                if (!exists(hasText("设置") and isFocused())) {
                    compose.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
                    compose.waitForIdle()
                }
            }
            waitFor(hasText("设置") and isFocused())
            compose.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
            waitFor(hasText("倍速", substring = true))
            assertFalse("TV 设置面板不应再展示章节列表", exists(hasText("章节列表", substring = true)))
        } finally {
            instrumentation.runOnMainSync { ctrl.release() }
        }
    }

    @Test
    fun tvBackupRestoreImmediatelySyncsCleartextAllowlistAndFiltersMobileKeys() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, AuthDatabase::class.java).build()
        val dao = db.serverAccountDao()
        val prefName = "tv-restore-verify-${UUID.randomUUID()}"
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
                "恢复前公网明文 HTTP 应被拦截",
                runCatching {
                    httpClient.newCall(Request.Builder().url("http://tv-public-emby.example:8096/Items").build())
                        .execute().close()
                }.exceptionOrNull() is ProtocolException,
            )

            val account = ServerAccount(
                serverId = "tv-srv-http",
                userId = "u-tv",
                name = "客厅明文公益服",
                baseUrl = "http://tv-public-emby.example:8096",
                defaultBaseUrl = "http://tv-public-emby.example:8096",
                accessToken = "tok-tv",
                type = ServerType.EMBY,
                lastUsed = 2_000L,
                routesJson = AccountAvatarPresets.encodeRoutes(
                    listOf(ServerRoute(id = "tv-r2", name = "电信直连", url = "http://tv-route2.example:8097")),
                ),
                allowInsecureHttp = true,
            )
            val snapshotJson = BackupManager.encodeSnapshot(
                accounts = listOf(account),
                prefsMap = mapOf(
                    "skip_intro" to false,
                    TvSettingsStore.K_SEEK_DELAY_SEC to 3,
                ),
            )
            val crossClientData = BackupManager.decodeSnapshot(snapshotJson).let { base ->
                base.copy(
                    settings = base.settings + mapOf(
                        "mobile_auto_enter_pip" to false,
                        "mobile_server_library_layouts" to """{"tv-srv-http":{"hiddenIds":["v1"]}}""",
                    ),
                )
            }

            BackupManager.applyRestoreData(isolatedCtx, dao, crossClientData, "tv-verify")

            httpClient.newCall(Request.Builder().url("http://tv-public-emby.example:8096/Items").build()).execute().use { resp ->
                assertEquals(200, resp.code)
            }
            httpClient.newCall(Request.Builder().url("http://tv-route2.example:8097/Items").build()).execute().use { resp ->
                assertEquals(200, resp.code)
            }
            assertTrue(
                "未授权的其他明文域名仍须被拦截",
                runCatching {
                    httpClient.newCall(Request.Builder().url("http://other-unlisted.example:8096/Items").build())
                        .execute().close()
                }.exceptionOrNull() is ProtocolException,
            )

            val store = AppSettingsStore(isolatedPrefs)
            assertEquals(3, TvSettingsStore.read(store).seekDelaySec)
            assertFalse("TV 端恢复跨端备份时不得落盘手机专属键", isolatedPrefs.contains("mobile_auto_enter_pip"))
            assertFalse("TV 端恢复跨端备份时不得落盘手机专属隐藏库配置", isolatedPrefs.contains("mobile_server_library_layouts"))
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

    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun tvUiEnhancementsDetailsPlayerAndSettingsAcceptance() {
        instrumentation.setInTouchMode(false)
        val graph = (context.applicationContext as CineArkApplication).graph
        val wav = buildSilentWav(120)
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").header("Content-Type", "audio/wav")
                .header("Content-Length", wav.size.toString()).body(wav.toResponseBody()).build()
        }.build()

        val srv = MediaServer(
            id = "s-tv-acc",
            name = "公益服 Alpha",
            baseUrl = "https://emby.example",
            type = ServerType.EMBY,
            accessToken = "tok",
            userId = "u1",
        )
        val v1 = MediaVersion(
            id = "v-4k-dv",
            name = "4K Web-DL DoVi",
            fileName = "Frieren.S01E05.2160p.WEB-DL.DV.P81.x265-Ark.mkv",
            filePath = "/mnt/media/anime/Frieren.S01E05.2160p.WEB-DL.DV.P81.x265-Ark.mkv",
            container = "mkv",
            sizeBytes = 4_510_000_000L,
            bitrate = 38_600_000L,
            resolution = "4K",
            videoCodec = "HEVC",
            videoProfile = "Main 10",
            videoWidth = 3840,
            videoHeight = 2160,
            videoFrameRate = 23.976f,
            videoBitDepth = 10,
            videoRange = "DOVI",
            dvProfile = "7.6",
            audioTracks = listOf(
                MediaAudioTrack(1, 0, "jpn", "日语 FLAC 5.1", "FLAC", "5.1", 6, isDefault = true, sampleRate = 48_000, bitrate = 1_800_000L),
                MediaAudioTrack(2, 1, "chi", "国语 AAC 2.0", "AAC", "2.0", 2, sampleRate = 48_000),
            ),
            subtitleTracks = listOf(
                MediaSubtitleTrack(3, "chi", "简日双语", "ASS", isExternal = false, isDefault = true),
                MediaSubtitleTrack(4, "chi", "繁日外挂", "SRT", isExternal = true),
            ),
        )
        val v2 = MediaVersion(
            id = "v-1080p",
            name = "1080p HEVC",
            resolution = "1080P",
            videoCodec = "HEVC",
        )
        val longOverview = "芙莉莲与费伦踏上前往北方诸国旅途的完整剧情简介。".repeat(10)
        val ep5 = LibraryItem(
            id = "ep-5",
            name = "死者的幻影",
            type = ItemType.EPISODE,
            seriesId = "ser-frieren",
            seriesName = "葬送的芙莉莲",
            seasonId = "sea-1",
            parentIndexNumber = 1,
            indexNumber = 5,
            runTicks = 1_440_000L * 10_000L,
            playbackPositionTicks = 1_122_000L * 10_000L,
            overview = longOverview,
            mediaVersions = listOf(v1, v2),
            chapters = listOf(
                MediaChapter("冷开场", 0L),
                MediaChapter("正片", 45_000L),
            ),
        )
        val series = LibraryItem(
            id = "ser-frieren",
            name = "葬送的芙莉莲",
            type = ItemType.SERIES,
            year = 2023,
            overview = longOverview,
            mediaVersions = listOf(v1, v2),
        )
        val season1 = LibraryItem(id = "sea-1", name = "第 1 季", type = ItemType.SEASON, indexNumber = 1)
        val season2 = LibraryItem(id = "sea-2", name = "第 2 季", type = ItemType.SEASON, indexNumber = 2)

        lateinit var ctrl: PlayerController
        instrumentation.runOnMainSync {
            ctrl = PlayerController(context, graph.danmakuRepository, graph.introRepository, baseHttpClient = http)
            ctrl.prepare(PlaySource(ep5.id, "https://example.test/tv_acc.wav", "wav", true))
            ctrl.player!!.pause()
        }

        var stage by mutableIntStateOf(0)
        var playFromStartCount = 0

        try {
            val profile = resolveArkUiProfile(isTvDevice = true, windowWidthDp = 960, windowHeightDp = 540)
            compose.setContent {
                val inputModeManager = LocalInputModeManager.current
                LaunchedEffect(Unit) {
                    inputModeManager.requestInputMode(InputMode.Keyboard)
                }
                CompositionLocalProvider(LocalArkUiProfile provides profile, LocalArkBackHandlerHost provides backHost) {
                    CineArkTheme(profile = profile) {
                        when (stage) {
                            0 -> MediaDetailsScreen(
                                detailsState = DetailsUiState(
                                    detailServer = srv,
                                    currentItem = series,
                                    lastPlayedEpisodeId = ep5.id,
                                    detailsPreviewEpisode = ep5,
                                    seasons = listOf(season1, season2),
                                    selectedSeasonId = season1.id,
                                    episodes = listOf(ep5),
                                ),
                                servers = listOf(srv),
                                activeServer = srv,
                                onPlay = { _, _ -> },
                                onPlayFromStart = { _, _ -> playFromStartCount++ },
                                onBack = {},
                            )
                            1 -> PlayerScreen(
                                session = PlayerSession(item = ep5, server = srv, activeVersionId = v1.id),
                                controller = ctrl,
                                settingsStore = graph.settingsStore,
                                episodes = listOf(ep5),
                                onBack = {},
                            )
                            else -> SettingsScreenV2(
                                store = graph.settingsStore,
                                onBack = {},
                            )
                        }
                    }
                }
            }

            // 1. TV 详情页验收：播放按钮内嵌续播时间戳、从头播放按钮、无眉标/无音轨预选/无 Web-DL 噪音、全量片源轨道弹窗无返回按钮且支持遥控滚动
            waitFor(hasText("继续播放 S1:E5 · 18:42"))
            assertFalse("TV 详情页不应展示顶部金色眉标", exists(hasText("共 2 季 · 本季", substring = true)))
            assertFalse("片源胶囊不应包含 Web-DL 噪音", exists(hasText("Web-DL", substring = true)))
            assertFalse("详情页不应展示起播前音轨预选胶囊", exists(hasText("日语 FLAC", substring = true)))

            val replayBtn = hasContentDescription("从头播放") and hasClickAction()
            waitFor(replayBtn)
            compose.onAllNodes(replayBtn).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
            waitFor(replayBtn and isFocused())
            compose.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
            compose.waitForIdle()
            assertEquals(1, playFromStartCount)

            val overviewTrigger = hasText("展开全文 ›", substring = true) and hasClickAction()
            waitFor(overviewTrigger)
            compose.onAllNodes(overviewTrigger).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
            waitFor(overviewTrigger and isFocused())
            compose.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }

            waitFor(hasText("芙莉莲与费伦踏上前往北方诸国旅途", substring = true))
            assertFalse("TV 剧情简介阅读器不应混入片源与轨道信息", exists(hasText("片源与轨道信息", substring = true)))
            assertFalse(
                "TV 端简介阅读器严禁出现返回/关闭按钮",
                exists(hasContentDescription("返回")) || exists(hasText("返回") and hasClickAction()),
            )
            compose.onRoot().performKeyInput {
                pressKey(Key.DirectionDown)
                pressKey(Key.DirectionDown)
            }
            compose.waitForIdle()
            compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
            compose.waitUntil(5_000L) { exists(overviewTrigger) }

            // 2. TV 播放页验收：Bento 设置页「片源」「杜比 P7」保留原逻辑且无「章节列表」，弹幕/字幕新增密度、屏蔽与位置/颜色调节
            compose.runOnUiThread { stage = 1 }
            compose.waitUntil(12_000L) {
                compose.runOnUiThread { (ctrl.player?.duration ?: 0L) > 110_000L }
            }
            compose.onRoot().performKeyInput { pressKey(Key.Menu) }
            waitFor(hasText("片源"))
            waitFor(hasText("共 2 个"))
            waitFor(hasText("杜比 P7"))
            waitFor(hasText("原生直出"))
            assertFalse("TV 设置页不应展示章节列表", exists(hasText("章节列表", substring = true)))

            // 按遥控器 ↑ 进入顶部分类栏，按 ← 切至「弹幕」分页，再按两次 ← 切至「字幕」分页
            compose.onRoot().performKeyInput {
                pressKey(Key.DirectionUp)
                pressKey(Key.DirectionLeft)
            }
            waitFor(hasText("密度"))
            waitFor(hasText("禁顶部"))
            waitFor(hasText("禁底部"))
            waitFor(hasText("禁彩色"))

            compose.onRoot().performKeyInput {
                pressKey(Key.DirectionLeft)
                pressKey(Key.DirectionLeft)
            }
            waitFor(hasText("位置"))
            waitFor(hasText("颜色"))

            // 3. TV 全局设置验收：按遥控器 ↓ 从「界面与视觉」切至「播放与解码」，验证「默认片源」统一文案
            compose.runOnUiThread { stage = 2 }
            waitFor(hasText("播放与解码"))
            compose.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
            waitFor(hasText("默认片源"))
            assertFalse("全局设置不应残留默认视频版本", exists(hasText("默认视频版本")))
        } finally {
            instrumentation.runOnMainSync { ctrl.release() }
        }
    }
}
