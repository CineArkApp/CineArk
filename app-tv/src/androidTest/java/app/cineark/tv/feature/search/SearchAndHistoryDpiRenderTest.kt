package app.cineark.tv.feature.search

import androidx.activity.ComponentActivity
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.theme.CineArkTheme
import app.cineark.tv.feature.details.MediaDetailsScreen
import app.cineark.tv.feature.home.DashboardCardAppearance
import app.cineark.tv.feature.home.PersonalResumeCard
import app.cineark.tv.feature.server.CrossServerSearchGroup
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.state.AccountUiState
import app.cineark.tv.feature.state.DetailsUiState
import app.cineark.tv.feature.state.PersonalCard
import app.cineark.tv.feature.state.SearchUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
class SearchAndHistoryDpiRenderTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private data class ViewportCase(val w: Int, val h: Int, val dpi: Int, val font: Float = 1f)

    private val srv1 = MediaServer("s1", "墨云阁", "https://s1.test", ServerType.EMBY, "tok1", "u1")
    private val srv2 = MediaServer("s2", "TFTV", "https://s2.test", ServerType.EMBY, "tok2", "u2")

    private fun movie(id: String, name: String, year: Int = 2022) = LibraryItem(
        id = id,
        name = name,
        type = ItemType.MOVIE,
        year = year,
    )

    private fun series(id: String, name: String, year: Int = 2002) = LibraryItem(
        id = id,
        name = name,
        type = ItemType.SERIES,
        year = year,
        unplayedItemCount = 226,
    )

    @Test
    fun searchLastRowKeepsFocusedTitleYearAndBottomSafeAreaAcrossSingleMultiServerAndReturn() {
        val movies = (1..6).map { movie("m$it", "动作电影 $it", 2015 + it) }
        val shows = listOf(series("tv1", "巅峰拍档", 2002)) + (2..6).map { series("tv$it", "热门剧集 $it", 2020 + it) }
        var viewport by mutableStateOf(ViewportCase(1920, 1080, 240))
        var multiServer by mutableStateOf(true)
        var inDetails by mutableStateOf(false)
        var returnFocus by mutableStateOf<SearchReturnFocus?>(null)
        val resultsListState = LazyListState()
        val rowStates = mutableMapOf<String, LazyListState>()
        var rootBottomPx = 0f

        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        compose.setContent {
            val inputModeManager = LocalInputModeManager.current
            LaunchedEffect(Unit) {
                inputModeManager.requestInputMode(InputMode.Keyboard)
            }
            val current = viewport
            val system = Density(current.dpi / 160f, current.font)
            CompositionLocalProvider(LocalDensity provides system) {
                Box(
                    Modifier
                        .requiredSize(with(system) { current.w.toDp() }, with(system) { current.h.toDp() })
                        .focusGroup()
                        .onGloballyPositioned { rootBottomPx = it.boundsInRoot().bottom },
                ) {
                    CineArkTheme {
                        val servers = if (multiServer) listOf(srv1, srv2) else listOf(srv1)
                        val searchState = if (multiServer) {
                            SearchUiState(
                                crossServerSearchGroups = listOf(CrossServerSearchGroup(srv1, movies + shows)),
                                serverSearchResults = movies + shows,
                                lastSearchQuery = "top",
                            )
                        } else {
                            SearchUiState(
                                serverSearchResults = movies + shows,
                                lastSearchQuery = "top",
                            )
                        }
                        ArkBackHandler(enabled = inDetails) { inDetails = false }
                        if (!inDetails) {
                            SearchScreen(
                                searchState = searchState,
                                accountState = AccountUiState(activeServer = srv1, servers = servers),
                                onSearch = {},
                                onQueryEdited = {},
                                onCancelSearch = {},
                                onPick = {},
                                onPickLibraryItem = { inDetails = true },
                                onPickCrossServerItem = { _, _ -> inDetails = true },
                                onBack = {},
                                crossServerSearch = multiServer,
                                externalQuery = "top",
                                onQueryChange = {},
                                resultsListState = resultsListState,
                                rowListStates = rowStates,
                                returnFocus = returnFocus,
                                onSaveReturnFocus = { returnFocus = it },
                                onReturnFocusConsumed = { returnFocus = null },
                            )
                        } else {
                            MediaDetailsScreen(
                                detailsState = DetailsUiState(currentItem = shows.first()),
                                onPlay = { _, _ -> },
                                onBack = { inDetails = false },
                            )
                        }
                    }
                }
            }
        }

        val cases = listOf(
            ViewportCase(1920, 1080, 240, 1.0f) to true,  // TCL 多服
            ViewportCase(1920, 1080, 320, 1.0f) to false, // BA001 单服
            ViewportCase(1920, 1080, 240, 1.15f) to true, // TCL 多服 + 大字体
        )
        for ((case, isMulti) in cases) {
            compose.runOnIdle {
                viewport = case
                multiServer = isMulti
            }
            compose.waitForIdle()
            val movieCard = hasText("动") and hasClickAction()
            compose.waitUntil(5_000) {
                runCatching { compose.onAllNodes(movieCard).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
            }
            compose.onAllNodes(movieCard).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
            compose.waitUntil(4_000) {
                runCatching { compose.onAllNodes(movieCard and isFocused()).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
            }
            // 按下进入末行「剧集」
            compose.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
            compose.waitForIdle()
            val showCard = hasText("巅") and hasClickAction()
            compose.waitUntil(5_000) {
                runCatching { compose.onAllNodes(showCard and isFocused()).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
            }
            compose.waitForIdle()

            val scale = case.w / 960f
            val yearNode = compose.onNodeWithText("2002")
            yearNode.assertIsDisplayed()
            val yearBottomPx = yearNode.fetchSemanticsNode().boundsInRoot.bottom
            val visualBottomMarginDp = (rootBottomPx - yearBottomPx) / scale
            assertTrue(
                "$case multi=$isMulti 年份底部视觉安全区=${visualBottomMarginDp}dp 应 >= 22dp",
                visualBottomMarginDp >= 22f,
            )

            // 仅在 TCL 多服首轮验证进详情再返回时焦点与安全区一并保持，并回滚至首行
            if (case.dpi == 240 && case.font == 1.0f && isMulti) {
                compose.onRoot().performKeyInput { pressKey(Key.Enter) }
                compose.waitUntil(5_000) { inDetails }
                compose.runOnIdle { inDetails = false }
                compose.waitUntil(5_000) { !inDetails && returnFocus == null }
                compose.waitUntil(5_000) {
                    runCatching { compose.onAllNodes(showCard and isFocused()).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
                }
                compose.waitForIdle()
                compose.onAllNodes(showCard).onFirst().assertIsFocused()
                val returnedYearNode = compose.onNodeWithText("2002")
                returnedYearNode.assertIsDisplayed()
                val returnedBottomMarginDp = (rootBottomPx - returnedYearNode.fetchSemanticsNode().boundsInRoot.bottom) / scale
                assertTrue(
                    "详情返回后年份底部视觉安全区=${returnedBottomMarginDp}dp 应 >= 22dp",
                    returnedBottomMarginDp >= 22f,
                )
            }
            // 按上返回首行，避免跨用例复用 resultsListState 停留在末行
            compose.onRoot().performKeyInput { pressKey(Key.DirectionUp) }
            compose.waitForIdle()
        }
    }

    @Test
    fun watchHistoryLongEpisodeTitlePreservesRemainingTimeAcrossDpisAndFontScales() {
        val longEp = LibraryItem(
            id = "hp-1",
            name = "大难不死的男孩",
            seriesName = "哈利·波特",
            type = ItemType.EPISODE,
            parentIndexNumber = 1,
            indexNumber = 1,
            runTicks = 55L * 60L * 10_000_000L,
            playbackPositionTicks = 14L * 60L * 10_000_000L,
        )
        val extremeEp = LibraryItem(
            id = "ex-1",
            name = "超长测试集名应该在极窄空间被自动隐藏以保护时长",
            seriesName = "超长剧集测试",
            type = ItemType.EPISODE,
            parentIndexNumber = 12,
            indexNumber = 108,
            runTicks = 800L * 60L * 10_000_000L,
            playbackPositionTicks = 35L * 60L * 10_000_000L,
        )
        var viewport by mutableStateOf(ViewportCase(1920, 1080, 240, 1.0f))

        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        compose.setContent {
            val inputModeManager = LocalInputModeManager.current
            LaunchedEffect(Unit) {
                inputModeManager.requestInputMode(InputMode.Keyboard)
            }
            val current = viewport
            val system = Density(current.dpi / 160f, current.font)
            CompositionLocalProvider(LocalDensity provides system) {
                Box(Modifier.requiredSize(with(system) { current.w.toDp() }, with(system) { current.h.toDp() })) {
                    CineArkTheme {
                        val dimens = LocalArkDimens.current
                        val appearance = DashboardCardAppearance(
                            showWatchIndicators = true,
                            showRatings = true,
                            cardGlowEnabled = true,
                            cardBorderBreathingEnabled = true,
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = dimens.pageMarginHorizontal, vertical = 24.dp),
                            horizontalArrangement = Arrangement.spacedBy(18.dp),
                        ) {
                            PersonalResumeCard(
                                card = PersonalCard(srv1, longEp),
                                cardWidth = null,
                                rowFocused = true,
                                cardAppearance = appearance,
                                onClick = {},
                                onMoreClick = {},
                                modifier = Modifier.weight(1f),
                            )
                            PersonalResumeCard(
                                card = PersonalCard(srv1, extremeEp),
                                cardWidth = null,
                                rowFocused = true,
                                cardAppearance = appearance,
                                onClick = {},
                                onMoreClick = {},
                                modifier = Modifier.weight(1f),
                            )
                            Box(Modifier.weight(1f))
                            Box(Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        val cases = listOf(
            ViewportCase(1920, 1080, 240, 1.0f),
            ViewportCase(1920, 1080, 320, 1.0f),
            ViewportCase(1920, 1080, 240, 1.15f),
            ViewportCase(1280, 720, 213, 1.0f),
        )
        for (case in cases) {
            compose.runOnIdle { viewport = case }
            compose.waitForIdle()
            val harryCard = hasText("哈") and hasClickAction()
            // 分别验证未聚焦态与聚焦态（含中间集名跑马灯），集数与剩余时间均不得被截断
            repeat(2) { pass ->
                if (pass == 1) {
                    compose.onAllNodes(harryCard).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
                    compose.waitForIdle()
                }
                listOf("S1:E1", "剩余 41分钟", "S12:E108", "剩余 12小时45分").forEach { expected ->
                    val node = compose.onNodeWithText(expected)
                    node.assertIsDisplayed()
                    val layouts = mutableListOf<TextLayoutResult>()
                    node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                    assertTrue("$case pass=$pass [$expected] 应有文本布局结果", layouts.isNotEmpty())
                    val layout = layouts.first()
                    val visibleEnd = layout.getLineEnd(0, visibleEnd = true)
                    val lineWidth = layout.getLineRight(0) - layout.getLineLeft(0)
                    val diag = "size=${layout.size} lineWidth=$lineWidth ellip=${layout.isLineEllipsized(0)} " +
                        "lines=${layout.lineCount} line0End=$visibleEnd/${expected.length}"
                    assertFalse("$case pass=$pass [$expected] 不得出现省略号 ($diag)", layout.isLineEllipsized(0))
                    assertEquals("$case pass=$pass [$expected] 全部字符必须完整可见 ($diag)", expected.length, visibleEnd)
                    assertTrue(
                        "$case pass=$pass [$expected] 字形宽度不得超出控件测量宽度 ($diag)",
                        lineWidth <= layout.size.width + 1f,
                    )
                }
            }
        }
    }
}
