package app.cineark.tv.feature.account

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveArkUiProfile
import app.cineark.tv.core.ui.platform.ArkBackHandlerHost
import app.cineark.tv.core.ui.platform.LocalArkBackHandlerHost
import app.cineark.tv.feature.library.LibraryScreen
import app.cineark.tv.feature.library.LibraryStatusFilter
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.state.LibraryUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import kotlin.math.abs

class TabletFormReviewTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val backHost = object : ArkBackHandlerHost {
        @androidx.compose.runtime.Composable
        override fun Register(enabled: Boolean, onBack: () -> Unit) {
            androidx.activity.compose.BackHandler(enabled = enabled, onBack = onBack)
        }
    }

    @Test fun tabletAccountWidth() = checkForm(900, false)
    @Test fun tabletRouteWidth() = checkForm(900, true)
    @Test fun phoneAccountWidth() = checkForm(360, false)
    @Test fun phoneRouteWidth() = checkForm(360, true)

    private fun checkForm(width: Int, route: Boolean) {
        val profile = resolveArkUiProfile(false, windowWidthDp = width, windowHeightDp = 650)
        assertEquals(width == 360, profile.isMobileLayout)
        compose.setContent {
            CompositionLocalProvider(LocalArkUiProfile provides profile, LocalArkBackHandlerHost provides backHost) {
                Box(Modifier.requiredSize(width.dp, 650.dp).testTag("form_host")) {
                    if (route) AccountAddRouteOverlay(onSubmit = { _, _ -> }, onCancel = {})
                    else AddAccountScreen(
                        loginLoading = false,
                        loginError = null,
                        onAdd = { _, _, _ -> },
                        onLogin = { _, _, _, _, _ -> },
                        onDone = {},
                    )
                }
            }
        }
        val tag = if (route) "add_route_root" else "add_account_root"
        val hostBounds = compose.onNodeWithTag("form_host", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val contentBounds = compose.onNodeWithTag(tag, useUnmergedTree = true).getUnclippedBoundsInRoot()
        val hostWidthDp = (hostBounds.right - hostBounds.left).value
        val pixels = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().size.width
        val measured = pixels / compose.density.density
        val leftMarginDp = (contentBounds.left - hostBounds.left).value
        val rightMarginDp = (hostBounds.right - contentBounds.right).value
        val limit = if (width > 560) 560 else width
        assertTrue("$tag host=${width}dp, content=${measured}dp, expected <= ${limit}dp", measured in 200f..(limit + 1f))
        if (width > 560) {
            assertTrue("$tag host should remain ${width}dp, got ${hostWidthDp}dp", abs(hostWidthDp - width) <= 2f)
            assertTrue("$tag tablet content should fill cap ~560dp, got ${measured}dp", measured >= 558f)
            assertTrue("$tag tablet content should be centered: left=$leftMarginDp right=$rightMarginDp", abs(leftMarginDp - rightMarginDp) <= 2f)
            assertTrue("$tag tablet left margin expected >= 168dp, got $leftMarginDp", leftMarginDp >= 168f)
        } else {
            assertTrue("$tag phone content should use full width ~${width}dp, got ${measured}dp", measured in (width - 2f)..(width + 1f))
        }
    }

    @Test
    fun narrowWindowRouteFormRemainsOperable() {
        val profile = resolveArkUiProfile(false, windowWidthDp = 320, windowHeightDp = 500)
        var routeSubmitted: Pair<String, String>? = null
        compose.setContent {
            CompositionLocalProvider(LocalArkUiProfile provides profile, LocalArkBackHandlerHost provides backHost) {
                Box(Modifier.requiredSize(320.dp, 500.dp).testTag("form_host")) {
                    AccountAddRouteOverlay(
                        onSubmit = { name, url -> routeSubmitted = name to url },
                        onCancel = {},
                    )
                }
            }
        }
        val inputs = compose.onAllNodes(hasSetTextAction())
        inputs[0].performScrollTo().performTextInput("https://route.test:8096")
        inputs[1].performScrollTo().performTextInput("Home")
        compose.onNodeWithTag("add_route_submit_button").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals("Home" to "https://route.test:8096", routeSubmitted)
        }
    }

    @Test
    fun narrowWindowAccountFormRemainsOperable() {
        val profile = resolveArkUiProfile(false, windowWidthDp = 320, windowHeightDp = 500)
        var loginSubmitted: Triple<String, String, String>? = null
        compose.setContent {
            CompositionLocalProvider(LocalArkUiProfile provides profile, LocalArkBackHandlerHost provides backHost) {
                Box(Modifier.requiredSize(320.dp, 500.dp).testTag("form_host")) {
                    AddAccountScreen(
                        loginLoading = false,
                        loginError = null,
                        onAdd = { _, _, _ -> },
                        onLogin = { _, url, _, user, pass -> loginSubmitted = Triple(url, user, pass) },
                        onDone = {},
                    )
                }
            }
        }
        val inputs = compose.onAllNodes(hasSetTextAction())
        inputs[0].performScrollTo().performTextInput("https://server.test:8096")
        inputs[1].performScrollTo().performTextInput("tester")
        inputs[2].performScrollTo().performTextInput("secret")
        compose.onNodeWithTag("login_submit_button").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(Triple("https://server.test:8096", "tester", "secret"), loginSubmitted)
        }
    }

    @Test
    fun tabletLibraryRightPanelConsumesInteriorTaps() {
        val profile = resolveArkUiProfile(false, windowWidthDp = 900, windowHeightDp = 650)
        val server = MediaServer("srv-1", "墨云影院", "http://192.168.1.2:8096", type = ServerType.EMBY)
        val sampleItems = listOf(
            LibraryItem("m1", "星际穿越", ItemType.MOVIE, year = 2014, communityRating = 9.3, userDataPlayed = true),
            LibraryItem("m2", "千与千寻", ItemType.MOVIE, year = 2001, communityRating = 9.4, userDataPlayed = false),
        )
        var selectedStatus = LibraryStatusFilter.ALL
        compose.setContent {
            CompositionLocalProvider(LocalArkUiProfile provides profile, LocalArkBackHandlerHost provides backHost) {
                Box(Modifier.requiredSize(900.dp, 650.dp)) {
                    LibraryScreen(
                        libraryState = LibraryUiState(libraryViewItems = sampleItems, libraryTotalCount = sampleItems.size),
                        activeServer = server,
                        onItemClicked = {},
                        onBack = {},
                        onOptionsChanged = { _, _, status, _, _ -> selectedStatus = status },
                    )
                }
            }
        }
        compose.onNodeWithText("筛选").performClick()
        compose.waitForIdle()
        // Tapping interior non-interactive header text inside tablet side panel must NOT fall through to scrim dismiss
        compose.onNodeWithText("媒体库选项").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("已播放").performClick()
        compose.runOnIdle {
            assertEquals(LibraryStatusFilter.PLAYED, selectedStatus)
        }
    }
}
