package app.cineark.tv.core.ui.theme

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.adaptive.ArkUiProfile
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class TvViewportRenderTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private data class Window(val w: Int, val h: Int, val dpi: Int, val font: Float = 1f)

    @Test
    fun resizingAndChangingSystemDensityKeepRealCardBoundsInSyncWithProfile() {
        var window by mutableStateOf(Window(1920, 1080, 240))
        var portrait = IntSize.Zero
        var landscape = IntSize.Zero
        var profile = ArkUiProfile()
        var scale = 0f
        var font = 0f
        compose.setContent {
            val current = window
            val system = Density(current.dpi / 160f, current.font)
            CompositionLocalProvider(LocalDensity provides system) {
                // 外层按系统密度构造窗口，应用内部必须按实际测量到的像素布局。
                Box(Modifier.requiredSize(with(system) { current.w.toDp() }, with(system) { current.h.toDp() })) {
                    CineArkTheme {
                        val viewport = LocalArkUiProfile.current
                        val density = LocalDensity.current
                        val dims = LocalArkDimens.current
                        SideEffect {
                            profile = viewport
                            scale = density.density
                            font = density.fontScale
                        }
                        Row(
                            Modifier.padding(horizontal = dims.pageMarginHorizontal, vertical = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(dims.portraitSpacing),
                        ) {
                            ArkMediaCard(
                                title = "宽高比与长片名布局测试", imageUrl = null, aspectRatio = 2f / 3f,
                                onClick = {}, cardWidth = dims.portraitCardWidth,
                                onImageCoordinates = { portrait = it.size },
                            )
                            ArkMediaCard(
                                title = "继续观看", imageUrl = null, aspectRatio = 16f / 9f,
                                onClick = {}, cardWidth = dims.landscapeCardWidth,
                                onImageCoordinates = { landscape = it.size },
                            )
                        }
                    }
                }
            }
        }
        val windows = listOf(
            Window(1920, 1080, 240), Window(1920, 1080, 320), Window(1280, 720, 213),
            Window(3840, 2160, 480), Window(1920, 1200, 240), Window(1920, 1080, 160, 1.15f),
        )
        for (case in windows) {
            compose.runOnIdle { window = case }
            compose.runOnIdle {
                val expectedScale = case.w / 960f
                assertEquals(case.toString(), expectedScale, scale, 0.001f)
                assertEquals(case.font, font, 0.001f)
                assertEquals(960, profile.windowWidthDp)
                assertEquals(if (case.h == 1200) 600 else 540, profile.windowHeightDp)
                assertEquals(case.toString(), 138f * scale, portrait.width.toFloat(), 1f)
                assertEquals(case.toString(), 207f * scale, portrait.height.toFloat(), 1f)
                assertEquals(case.toString(), 222f * scale, landscape.width.toFloat(), 1f)
                assertEquals(case.toString(), 222f * 9 / 16 * scale, landscape.height.toFloat(), 1f)
            }
        }
    }
}
