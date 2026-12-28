package app.cineark.tv.feature.account

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveArkUiProfile
import app.cineark.tv.core.ui.platform.ArkBackHandlerHost
import app.cineark.tv.core.ui.platform.LocalArkBackHandlerHost
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class TvFormReviewTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val backHost = object : ArkBackHandlerHost {
        @androidx.compose.runtime.Composable
        override fun Register(enabled: Boolean, onBack: () -> Unit) {
            androidx.activity.compose.BackHandler(enabled = enabled, onBack = onBack)
        }
    }

    @Test
    fun tvAddAccountKeepsTwoColumnQrLayout() {
        val tvProfile = resolveArkUiProfile(true, windowWidthDp = 960, windowHeightDp = 540)
        compose.setContent {
            CompositionLocalProvider(LocalArkUiProfile provides tvProfile, LocalArkBackHandlerHost provides backHost) {
                Box(Modifier.requiredSize(960.dp, 540.dp)) {
                    AddAccountScreen(
                        loginLoading = false,
                        loginError = null,
                        onAdd = { _, _, _ -> },
                        onLogin = { _, _, _, _, _ -> },
                        onDone = {},
                    )
                }
            }
        }
        assertTrue(
            "TV AddAccountScreen should preserve QR two-column login layout",
            compose.onAllNodesWithText("用手机扫码登录").fetchSemanticsNodes().isNotEmpty(),
        )
    }
}
