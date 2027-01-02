package app.cineark.tv.feature.home

import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.printToString
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import app.cineark.tv.app.CineArkApplication
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveArkUiProfile
import app.cineark.tv.core.ui.platform.ArkBackHandlerHost
import app.cineark.tv.core.ui.platform.LocalArkBackHandlerHost
import app.cineark.tv.core.ui.theme.CineArkTheme
import app.cineark.tv.core.ui.theme.rememberTrackedFocusRequester
import app.cineark.tv.feature.danmaku.DanmakuRepository
import app.cineark.tv.feature.details.DetailsHeroSection
import app.cineark.tv.feature.details.resolveTvDetailsHeroMinHeight
import app.cineark.tv.feature.details.DetailsMediaInfoOverlay
import app.cineark.tv.feature.server.MediaAudioTrack
import app.cineark.tv.feature.player.OsdPanel
import app.cineark.tv.feature.player.PlayerAspectMode
import app.cineark.tv.feature.player.PlayerBentoOsdPanel
import app.cineark.tv.feature.player.PlayerController
import app.cineark.tv.feature.server.DetailsMediaAudioItem
import app.cineark.tv.feature.server.DetailsMediaInfoSpec
import app.cineark.tv.feature.server.DetailsMediaSpecTile
import app.cineark.tv.feature.server.DetailsMediaSubtitleItem
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.feature.server.MediaVersion
import app.cineark.tv.feature.settings.TvSettingsStore
import app.cineark.tv.feature.settings.setTvServerLibraryLayouts
import app.cineark.tv.feature.state.DashboardTab
import app.cineark.tv.feature.state.PlayerSession
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** 本轮 TV 端专项修复与引入功能的真机回归测试。 */
@OptIn(ExperimentalTestApi::class)
class TvAuditVerificationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val host = object : ArkBackHandlerHost {
        @Composable override fun Register(enabled: Boolean, onBack: () -> Unit) {
            BackHandler(enabled, onBack)
        }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    private fun tvScreen(content: @Composable () -> Unit) {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        compose.setContent {
            val inputModeManager = LocalInputModeManager.current
            LaunchedEffect(Unit) {
                inputModeManager.requestInputMode(InputMode.Keyboard)
            }
            val config = LocalConfiguration.current
            val profile = resolveArkUiProfile(
                true,
                windowWidthDp = config.screenWidthDp,
                windowHeightDp = config.screenHeightDp,
            )
            CompositionLocalProvider(LocalArkBackHandlerHost provides host) {
                CineArkTheme(profile = profile) {
                    check(LocalArkUiProfile.current.isTv)
                    content()
                }
            }
        }
    }

    private fun back() {
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    private fun hardwareBack() {
        // 通过系统输入队列发送真实返回键，避免直接调用 Activity 绕过系统返回分发。
        compose.waitForIdle()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(AndroidKeyEvent.KEYCODE_BACK)
        compose.waitForIdle()
    }

    private fun key(k: Key) = compose.onRoot().performKeyInput { pressKey(k) }

    private fun exists(matcher: SemanticsMatcher) =
        compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(matcher: SemanticsMatcher, timeoutMs: Long = 5_000L) {
        try {
            compose.waitUntil(timeoutMs) { exists(matcher) }
        } catch (timeout: ComposeTimeoutException) {
            throw AssertionError(
                "找不到 ${matcher.description}\n" + compose.onRoot().printToString().takeLast(3500),
                timeout,
            )
        }
    }

    @Test
    fun tvTopBarFocusDebounceAndSearchRequiresExplicitEnter() {
        val hero = LibraryItem(id = "hero-1", name = "焦点测试影片", type = ItemType.MOVIE)
        var selectedTab by mutableStateOf(DashboardTab.HOME)
        var initialLanded by mutableStateOf(false)
        var searchClicks by mutableIntStateOf(0)

        tvScreen {
            DashboardScreen(
                items = listOf(hero),
                heroItems = listOf(hero),
                selectedTab = selectedTab,
                onTabSelected = { selectedTab = it },
                onItemClick = {},
                onSearchClick = { searchClicks++ },
                initialHeroLandedExternal = initialLanded,
                onInitialHeroLanded = { initialLanded = true },
            )
        }

        compose.waitUntil(5_000) { initialLanded }
        key(Key.DirectionUp)
        waitFor(hasText("首页") and isFocused())

        // 1. 焦点右移到「影库」：同页 Tab 经 400ms 防抖自动切换，不需按 OK。
        key(Key.DirectionRight)
        waitFor(hasText("影库") and isFocused())
        compose.waitUntil(2_500) { selectedTab == DashboardTab.HISTORY }

        // 2. 焦点右移到「搜索」：停留超过 650ms 绝不可自动跳转搜索页，仅按 OK 才触发。
        key(Key.DirectionRight)
        waitFor(hasText("搜索") and isFocused())
        Thread.sleep(650L)
        compose.waitForIdle()
        assertEquals("顶栏「搜索」落焦停留不应自动触发跨路由跳转", 0, searchClicks)

        key(Key.Enter)
        compose.waitUntil(3_000) { searchClicks == 1 }
        assertEquals(1, searchClicks)
    }

    @Test
    fun tvServerLibraryLayoutOverlayHideAndReorderPersistsToTvSettings() {
        val store = (context.applicationContext as CineArkApplication).graph.settingsStore
        val prevLayouts = TvSettingsStore.read(store).serverLibraryLayouts
        val testServerId = "srv-audit-layout"
        val views = listOf(
            MediaLibraryView("v1", "电影库"),
            MediaLibraryView("v2", "剧集库"),
            MediaLibraryView("v3", "动漫库"),
        )
        var visible by mutableStateOf(true)
        var dismissed by mutableStateOf(false)

        try {
            store.setTvServerLibraryLayouts("")
            tvScreen {
                TvServerLibraryLayoutOverlay(
                    visible = visible,
                    initialServerId = testServerId,
                    serverOptions = listOf(TvLibraryLayoutServerOption(testServerId, "测试主服", views)),
                    settingsStore = store,
                    onDismiss = {
                        dismissed = true
                        visible = false
                    },
                )
            }

            val movieRow = hasText("电影库") and hasClickAction()
            waitFor(movieRow and isFocused())

            // 1. 确定键切换隐藏 / 显示，并实时持久化到 TvSettingsStore。
            key(Key.Enter)
            compose.waitUntil(3_000) {
                "v1" in resolveServerLibraryLayout(TvSettingsStore.read(store).serverLibraryLayouts, testServerId).hiddenIds
            }
            key(Key.Enter)
            compose.waitUntil(3_000) {
                "v1" !in resolveServerLibraryLayout(TvSettingsStore.read(store).serverLibraryLayouts, testServerId).hiddenIds
            }

            // 2. 右键进入排序态 → 下键下移一位 → 遥控器物理返回键退出排序态（不关闭弹窗）→ 再次进入排序态按 Escape 退出 → 返回键关闭弹窗。
            key(Key.DirectionRight)
            waitFor(hasText("排序模式", substring = true))
            key(Key.DirectionDown)
            compose.waitUntil(3_000) {
                resolveServerLibraryLayout(TvSettingsStore.read(store).serverLibraryLayouts, testServerId).orderedIds ==
                    listOf("v2", "v1", "v3")
            }
            hardwareBack()
            waitFor(hasText("确定：隐藏/显示", substring = true))
            assertFalse("排序态按返回键应仅退出排序态，不应直接关闭栏目管理弹窗", dismissed)

            key(Key.DirectionRight)
            waitFor(hasText("排序模式", substring = true))
            key(Key.Escape)
            waitFor(hasText("确定：隐藏/显示", substring = true))
            assertFalse("排序态按 Escape 应仅退出排序态，不应直接关闭栏目管理弹窗", dismissed)

            hardwareBack()
            compose.waitUntil(3_000) { dismissed && !visible }
        } finally {
            store.setTvServerLibraryLayouts(prevLayouts)
        }
    }

    @Test
    fun tvAnchoredContextMenuFocusesNonDestructiveFirstAndKeepsRemoveAtBottom() {
        var favoriteClicks by mutableIntStateOf(0)
        var playedClicks by mutableIntStateOf(0)
        var removeClicks by mutableIntStateOf(0)
        var dismissed by mutableStateOf(false)
        val anchorRegistry = CardMenuAnchorRegistry()

        tvScreen {
            CompositionLocalProvider(LocalCardMenuAnchorRegistry provides anchorRegistry) {
                if (!dismissed) {
                    AnchoredCardContextMenu(
                        anchorRect = Rect(120f, 180f, 400f, 340f),
                        actions = listOf(
                            AnchoredCardMenuAction(
                                label = "收藏",
                                icon = Icons.Filled.FavoriteBorder,
                                onClick = { favoriteClicks++ },
                            ),
                            AnchoredCardMenuAction(
                                label = "标为已看",
                                icon = Icons.Filled.CheckCircle,
                                onClick = { playedClicks++ },
                            ),
                            AnchoredCardMenuAction(
                                label = "移出继续观看",
                                icon = Icons.Filled.DeleteOutline,
                                destructive = true,
                                onClick = { removeClicks++ },
                            ),
                        ),
                        onDismiss = { dismissed = true },
                        focusKey = "resume-audit",
                    )
                }
            }
        }

        val favBtn = hasText("收藏") and hasClickAction()
        val playedBtn = hasText("标为已看") and hasClickAction()
        val removeBtn = hasText("移出继续观看") and hasClickAction()

        // 非破坏项「收藏」自动获焦，破坏项「移出继续观看」绝不得成为首焦，且弹窗期间持续锁住原卡片放大高亮态。
        waitFor(favBtn and isFocused())
        assertEquals("resume-audit", anchorRegistry.activeMenuKey)
        assertFalse(exists(removeBtn and isFocused()))

        // 下移两格到达底部破坏项，再按左右或下均被焦点围栏拦截。
        key(Key.DirectionDown)
        waitFor(playedBtn and isFocused())
        key(Key.DirectionDown)
        waitFor(removeBtn and isFocused())
        key(Key.DirectionDown)
        key(Key.DirectionLeft)
        key(Key.DirectionRight)
        compose.onAllNodes(removeBtn).onFirst().assertIsFocused()

        // 回到首项按确定仅触发收藏，不触发移除，且关闭后释放卡片放大锁定。
        key(Key.DirectionUp)
        key(Key.DirectionUp)
        waitFor(favBtn and isFocused())
        key(Key.Enter)
        compose.waitUntil(3_000) { favoriteClicks == 1 && dismissed && anchorRegistry.activeMenuKey == null }
        assertEquals(0, playedClicks)
        assertEquals(0, removeClicks)
    }

    @Test
    fun tvDetailsMediaInfoOverlayRequiresEnterToSwitchVersionAndScrolls16Subtitles() {
        val v1 = MediaVersion("v1", "蓝光原盘", resolution = "4K", videoRange = "HDR")
        val v2 = MediaVersion("v2", "轻享版", resolution = "1080P")
        val subs = (1..16).map { idx ->
            DetailsMediaSubtitleItem(
                streamIndex = idx,
                languageLabel = "简体中文",
                title = "字幕-${idx.toString().padStart(2, '0')}",
                codecLabel = "ASS",
                isExternal = false,
                isDefault = idx == 1,
                isForced = false,
            )
        }
        val spec = DetailsMediaInfoSpec(
            summaryPill = "MKV · 24.5 GB · 32.0 Mbps",
            resolutionHeader = "4K · HDR",
            dvNotice = null,
            dvNoticeIsWarning = false,
            videoTiles = listOf(
                DetailsMediaSpecTile("编码", "HEVC 10bit"),
                DetailsMediaSpecTile("帧率", "23.976 fps"),
            ),
            audioTracks = listOf(
                DetailsMediaAudioItem(0, "国语", "DTS-HD", false, true, false, "5.1 声道"),
                DetailsMediaAudioItem(1, "英语", "TrueHD", true, false, false, "7.1 声道"),
            ),
            subtitleTracks = subs,
            fileName = "Sample.2026.2160p.mkv",
            filePath = "/media/movies/Sample.2026.2160p.mkv",
        )
        var selectedVersionId by mutableStateOf("v1")
        var selectedAudioOrder by mutableStateOf<Int?>(0)

        tvScreen {
            DetailsMediaInfoOverlay(
                title = "规格测试电影",
                subtitle = "2026 · 科幻",
                spec = spec,
                availableVersions = listOf(v1, v2),
                activeVersionId = selectedVersionId,
                selectedAudioOrder = selectedAudioOrder,
                versionTitleHints = listOf("规格测试电影"),
                itemYear = 2026,
                onSelectVersionId = { selectedVersionId = it },
                onSelectAudioOrder = { selectedAudioOrder = it },
                onDismiss = {},
            )
        }

        val v1Chip = hasText("4K", substring = true) and hasClickAction()
        val v2Chip = hasText("1080P", substring = true) and hasClickAction()
        waitFor(v1Chip and isFocused())

        // 1. 仅把焦点移到第二个版本芯片时，不得自动切换版本。
        key(Key.DirectionRight)
        waitFor(v2Chip and isFocused())
        Thread.sleep(300L)
        compose.waitForIdle()
        assertEquals("仅聚焦版本芯片不应自动切换片源", "v1", selectedVersionId)

        // 2. 显式按确定键才切换版本。
        key(Key.Enter)
        compose.waitUntil(3_000) { selectedVersionId == "v2" }

        // 3. 展开全部 16 条字幕后，末条「字幕-16」可滚动到达并展示。
        val expandBtn = hasText("展开全部 16 条") and hasClickAction()
        waitFor(expandBtn)
        compose.onAllNodes(expandBtn).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
        waitFor(expandBtn and isFocused())
        key(Key.Enter)
        val lastSub = hasText("字幕-16", substring = true)
        waitFor(lastSub)
        compose.onAllNodes(lastSub).onFirst().performScrollTo()
        compose.onAllNodes(lastSub).onFirst().assertIsDisplayed()
    }

    @Test
    fun tvPlayerBentoOsdFits960x540dpWithScrollableDanmakuAndSubtitleTabs() {
        val graph = (context.applicationContext as CineArkApplication).graph
        val ctrl = compose.runOnIdle {
            PlayerController(context, DanmakuRepository(OkHttpClient()), graph.introRepository)
        }
        val movie = LibraryItem(id = "osd-1", name = "面板尺寸验证片", type = ItemType.MOVIE)
        var activeTab by mutableStateOf(OsdPanel.DANMAKU)

        try {
            tvScreen {
                Box(
                    modifier = Modifier.size(960.dp, 540.dp),
                    contentAlignment = Alignment.BottomEnd,
                ) {
                    PlayerBentoOsdPanel(
                        activeTab = activeTab,
                        onTabChange = { activeTab = it },
                        subRoute = null,
                        onSubRouteChange = {},
                        modifier = Modifier.testTag("bento_osd_panel"),
                        session = PlayerSession(item = movie),
                        controller = ctrl,
                        settings = AppSettingsStore.Settings(),
                        settingsStore = null,
                        aspectMode = PlayerAspectMode.FIT,
                        onAspectModeChange = {},
                        showInfoHud = false,
                        onToggleInfoHud = {},
                        onSwitchVersion = {},
                        onClosePanel = {},
                    )
                }
            }

            // 1. 弹幕页：整块浮窗高度被约束在 540dp 视口内（<= 520dp 含边距），底部「禁顶部」可滚动展示。
            waitFor(hasText("禁顶部"))
            val danmakuBounds = compose.onNodeWithTag("bento_osd_panel").getUnclippedBoundsInRoot()
            val danmakuHeightDp = danmakuBounds.bottom - danmakuBounds.top
            assertTrue("弹幕 Bento 面板高度超限: $danmakuHeightDp", danmakuHeightDp <= 525.dp)
            assertTrue("弹幕 Bento 面板顶部被截断: ${danmakuBounds.top}", danmakuBounds.top >= 0.dp)
            compose.onAllNodes(hasText("禁顶部")).onFirst().performScrollTo()
            compose.onAllNodes(hasText("禁顶部")).onFirst().assertIsDisplayed()

            // 2. 字幕页：高度同样不溢出 540dp，底部「关闭字幕」可滚动到达并展示。
            compose.runOnIdle { activeTab = OsdPanel.SUBTITLE }
            waitFor(hasText("关闭字幕"))
            val subBounds = compose.onNodeWithTag("bento_osd_panel").getUnclippedBoundsInRoot()
            val subHeightDp = subBounds.bottom - subBounds.top
            assertTrue("字幕 Bento 面板高度超限: $subHeightDp", subHeightDp <= 525.dp)
            assertTrue("字幕 Bento 面板顶部被截断: ${subBounds.top}", subBounds.top >= 0.dp)
            compose.onAllNodes(hasText("关闭字幕")).onFirst().performScrollTo()
            compose.onAllNodes(hasText("关闭字幕")).onFirst().assertIsDisplayed()
        } finally {
            compose.runOnIdle { ctrl.release() }
        }
    }

    @Test
    fun tvDetailsHeroLiveSpecBarOnePressUpReachesVersionAudioAndDetails() {
        val v1 = MediaVersion(
            id = "v1",
            name = "Remux",
            resolution = "4K",
            videoRange = "DV+HDR10",
            dvProfile = "7.6",
            bitrate = 68_400_000L,
            audioSummary = "TrueHD 7.1",
            audioTracks = listOf(
                MediaAudioTrack(streamIndex = 1, audioOrderIndex = 0, language = "eng", codec = "TrueHD", channelLayout = "7.1", isDefault = true),
                MediaAudioTrack(streamIndex = 2, audioOrderIndex = 1, language = "chi", codec = "AC3", channelLayout = "5.1"),
            ),
        )
        val v2 = MediaVersion(
            id = "v2",
            name = "WebDL",
            resolution = "4K",
            videoRange = "DV+HDR10",
            bitrate = 18_200_000L,
            audioSummary = "DD+ 5.1",
        )
        val movie = LibraryItem(
            id = "hero-1",
            name = "测试影片",
            type = ItemType.MOVIE,
            resolution = "4K",
            videoRange = "DV+HDR10",
            dvProfile = "7.6",
            audioSummary = "TrueHD 7.1",
            mediaVersions = listOf(v1, v2),
        )
        var multiSource by mutableStateOf(true)
        var versionOpened by mutableIntStateOf(0)
        var audioOpened by mutableIntStateOf(0)
        var mediaInfoOpened by mutableIntStateOf(0)

        tvScreen {
            val playFocus = rememberTrackedFocusRequester()
            val specRowFocus = rememberTrackedFocusRequester()
            val versionCapsuleFocus = rememberTrackedFocusRequester()
            val audioCapsuleFocus = rememberTrackedFocusRequester()
            val crossServerButtonFocus = rememberTrackedFocusRequester()
            val overviewBoxFocus = rememberTrackedFocusRequester()
            var playFocused by remember { mutableStateOf(false) }
            val latestPlayFocused by rememberUpdatedState(playFocused)
            LaunchedEffect(Unit) {
                for (attempt in 0 until 8) {
                    withFrameNanos { }
                    if (latestPlayFocused) break
                    runCatching { playFocus.requester.requestFocus() }
                }
            }
            BoxWithConstraints(Modifier.fillMaxSize()) {
                DetailsHeroSection(
                    item = movie,
                    md = null,
                    displayTitle = movie.name,
                    eyebrowText = null,
                    ratingBadges = emptyList(),
                    metaTextLine = "2026 · 2h 10m · 科幻",
                    overview = "一段用于验证焦点顺序的剧情简介。",
                    mediaOwner = movie,
                    activeVersion = v1,
                    activeAudio = v1.audioTracks.first(),
                    hasMultiVersion = multiSource,
                    hasMultiAudio = multiSource,
                    currentWatchingEpisode = null,
                    detailsPreviewEpisode = null,
                    hasEpisodes = false,
                    heroMinHeight = resolveTvDetailsHeroMinHeight(maxHeight, splitBucketsToSecondRow = false),
                    isFavorite = false,
                    isPlayed = false,
                    showCrossServerPanel = false,
                    isCompactMobile = false,
                    sideMargin = 56.dp,
                    playFocus = playFocus,
                    specRowFocus = specRowFocus,
                    versionCapsuleFocus = versionCapsuleFocus,
                    audioCapsuleFocus = audioCapsuleFocus,
                    crossServerButtonFocus = crossServerButtonFocus,
                    overviewBoxFocus = overviewBoxFocus,
                    onHeroFocusChanged = {},
                    onPlayButtonFocusChanged = { playFocused = it },
                    onOpenMediaInfo = { mediaInfoOpened++ },
                    onOpenOverviewReader = {},
                    onOpenVersionPanel = { versionOpened++ },
                    onOpenAudioPanel = { audioOpened++ },
                    onPlay = { _, _ -> },
                    onToggleFavorite = {},
                    onTogglePlayed = {},
                    onOpenCrossServer = {},
                    onJumpDownToEpisodes = {},
                )
            }
        }

        val playBtn = hasText("立即观看") and hasClickAction()
        val versionChip = hasText("68.4 Mbps", substring = true) and hasClickAction()
        val audioChip = hasText("英语 · TrueHD 7.1", substring = true) and hasClickAction()
        waitFor(playBtn and isFocused())
        // 电影首屏：94dp 底部演职员露头预留 + 44dp 左侧独立呼吸底边距 = 138dp，允许焦点放大与像素取整。
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val play = compose.onNode(playBtn).fetchSemanticsNode().boundsInRoot
        val tvScale = minOf(root.width / 960f, root.height / 540f)
        val bottomGap = (root.bottom - play.bottom) / tvScale
        assertTrue("播放胶囊下方留白异常：${bottomGap}dp", bottomGap in 133f..143f)

        // 1. 多源多音轨态：从主播放键按一次 ↑ 直达片源活芯片
        key(Key.DirectionUp)
        waitFor(versionChip and isFocused())
        key(Key.Enter)
        compose.waitUntil(3_000) { versionOpened == 1 }

        // 2. 向右到达多音轨芯片并可确认打开
        key(Key.DirectionRight)
        waitFor(audioChip and isFocused())
        key(Key.Enter)
        compose.waitUntil(3_000) { audioOpened == 1 }

        // 3. 再向右到达尾部详情图标按钮并可打开原媒体详情页，按 ↓ 回到主播放键
        key(Key.DirectionRight)
        key(Key.Enter)
        compose.waitUntil(3_000) { mediaInfoOpened == 1 }
        key(Key.DirectionDown)
        waitFor(playBtn and isFocused())

        // 4. 单片源 + 单音轨退化态：按一次 ↑ 落在整条只读规格栏，确认直接进原媒体详情页
        compose.runOnIdle { multiSource = false }
        compose.waitForIdle()
        key(Key.DirectionUp)
        key(Key.Enter)
        compose.waitUntil(3_000) { mediaInfoOpened == 2 }
    }
}
