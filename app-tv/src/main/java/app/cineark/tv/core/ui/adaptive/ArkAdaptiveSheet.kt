package app.cineark.tv.core.ui.adaptive

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassFillStrong
import app.cineark.tv.core.ui.theme.CineArkOnDark
import app.cineark.tv.core.ui.theme.CineArkScrimMedium

private val AdaptiveSidePanelShape = RoundedCornerShape(20.dp)

/**
 * TV 右侧毛玻璃浮层容器（保持左键拦截防跳焦）。
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ArkAdaptiveSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    sidePanelWidth: Dp = LocalArkDimens.current.sidePanelWidth,
    horizontalPadding: Dp = 20.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (!visible) return
    ArkBackHandler(enabled = true, onBack = onDismiss)

    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(CineArkScrimMedium),
        )
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .width(sidePanelWidth)
                .fillMaxHeight()
                .padding(24.dp)
                .clip(AdaptiveSidePanelShape)
                .background(CineArkGlassFillStrong.copy(alpha = 1f))
                .border(1.dp, CineArkGlassBorder, AdaptiveSidePanelShape)
                .pointerInput(Unit) { detectTapGestures {} }
                .onPreviewKeyEvent { ev ->
                    ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft
                }
                .focusProperties { exit = { FocusRequester.Cancel } }
                .focusGroup()
                .padding(horizontal = horizontalPadding, vertical = 22.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!title.isNullOrBlank()) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = CineArkOnDark,
                )
                Spacer(Modifier.height(4.dp))
            }
            content()
        }
    }
}
