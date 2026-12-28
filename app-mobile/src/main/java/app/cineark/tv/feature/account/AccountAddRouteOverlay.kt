package app.cineark.tv.feature.account

import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.theme.ArkBgDeep
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.CineArkError
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding

@Composable
fun AccountAddRouteOverlay(
    modifier: Modifier = Modifier,
    initialName: String = "",
    initialUrl: String = "",
    isEdit: Boolean = false,
    onSubmit: (name: String, url: String) -> Unit,
    onCancel: () -> Unit,
) {
    ArkBackHandler { onCancel() }
    val profile = LocalArkUiProfile.current
    var urlInput by remember(initialUrl) { mutableStateOf(initialUrl) }
    var nameInput by remember(initialName) { mutableStateOf(initialName) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    val urlFocus = remember { FocusRequester() }
    val compactTopSafe = rememberCompactTopSafePadding(extra = 10.dp)
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ArkBgDeep),
    ) {
        Column(
            Modifier
                .align(Alignment.TopCenter)
                .then(if (!profile.isMobileLayout) Modifier.widthIn(max = 560.dp) else Modifier)
                .fillMaxSize()
                .horizontalDisplayCutoutPadding()
                .imePadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, top = compactTopSafe, bottom = 24.dp)
                .testTag("add_route_root"),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = if (isEdit) "编辑线路" else "添加线路",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold,
                color = ArkTextPrimary,
            )
            RouteFormField(
                value = urlInput,
                onValueChange = { urlInput = it; errorMsg = null },
                placeholder = "线路地址（如 https://example.com:8096）",
                icon = Icons.Filled.Dns,
                focusRequester = urlFocus,
                tag = "add_route_url_field",
            )
            RouteFormField(
                value = nameInput,
                onValueChange = { nameInput = it; errorMsg = null },
                placeholder = "线路名称（如 家里 / 公网）",
                icon = Icons.AutoMirrored.Filled.Label,
                tag = "add_route_name_field",
            )
            errorMsg?.let { err ->
                Text(text = err, style = MaterialTheme.typography.bodySmall, color = CineArkError)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val submitEnabled = urlInput.isNotBlank() && nameInput.isNotBlank()
                RouteSubmitPill(
                    text = if (isEdit) "保存修改" else "添加线路",
                    enabled = submitEnabled,
                    primary = true,
                    onClick = {
                        val u = urlInput.trim()
                        val n = nameInput.trim()
                        when {
                            u.isEmpty() -> errorMsg = "请填写线路地址"
                            n.isEmpty() -> errorMsg = "请填写名称"
                            else -> onSubmit(n, u)
                        }
                    },
                    modifier = Modifier.testTag("add_route_submit_button"),
                )
                RouteSubmitPill(
                    text = "取消",
                    enabled = true,
                    primary = false,
                    onClick = onCancel,
                )
            }
        }
    }
}
