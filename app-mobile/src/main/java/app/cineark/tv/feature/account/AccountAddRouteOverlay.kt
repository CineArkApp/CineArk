package app.cineark.tv.feature.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.automirrored.rounded.AltRoute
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.ArkCompactBackButton
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CinemaAmbientBackdrop
import app.cineark.tv.core.ui.theme.CinemaBrandBadge
import app.cineark.tv.core.ui.theme.CinemaErrorBanner
import app.cineark.tv.core.ui.theme.CinemaGlassCard
import app.cineark.tv.core.ui.theme.CinemaIconBadge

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
    val nameFocus = remember { FocusRequester() }
    val compactTopSafe = rememberCompactTopSafePadding(extra = 10.dp)

    Box(modifier = modifier.fillMaxSize()) {
        CinemaAmbientBackdrop()
        Column(
            Modifier
                .align(Alignment.TopCenter)
                .then(if (!profile.isMobileLayout) Modifier.widthIn(max = 560.dp) else Modifier)
                .fillMaxSize()
                .horizontalDisplayCutoutPadding()
                .imePadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, top = compactTopSafe, bottom = 28.dp)
                .testTag("add_route_root"),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ArkCompactBackButton(onClick = onCancel)
                CinemaBrandBadge()
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = if (isEdit) "编辑线路" else "添加线路",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = ArkTextPrimary,
                )
                Text(
                    text = "配置备用接入地址，支持一键测速与播放容灾切换",
                    style = MaterialTheme.typography.bodySmall,
                    color = ArkTextSecondary,
                )
            }

            CinemaGlassCard(
                contentPadding = PaddingValues(16.dp),
                verticalSpacing = 14.dp,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CinemaIconBadge(icon = Icons.AutoMirrored.Rounded.AltRoute, size = 32.dp, iconSize = 17.dp)
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = "节点信息",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = ArkTextPrimary,
                        )
                        Text(
                            text = "填写含协议与端口的地址及线路名称",
                            style = MaterialTheme.typography.labelSmall,
                            color = ArkTextSecondary,
                        )
                    }
                }

                val submitRoute: () -> Unit = {
                    val u = urlInput.trim()
                    val n = nameInput.trim()
                    when {
                        u.isEmpty() -> errorMsg = "请填写线路地址"
                        n.isEmpty() -> errorMsg = "请填写名称"
                        else -> onSubmit(n, u)
                    }
                }
                RouteFormField(
                    value = urlInput,
                    onValueChange = { urlInput = it; errorMsg = null },
                    label = "线路地址",
                    placeholder = "https://example.com:8096",
                    icon = Icons.Filled.Dns,
                    focusRequester = urlFocus,
                    nextFocusRequester = nameFocus,
                    keyboardType = KeyboardType.Uri,
                    tag = "add_route_url_field",
                )
                RouteFormField(
                    value = nameInput,
                    onValueChange = { nameInput = it; errorMsg = null },
                    label = "线路名称",
                    placeholder = "如 家里内网 / 公网加速",
                    icon = Icons.AutoMirrored.Filled.Label,
                    focusRequester = nameFocus,
                    onDone = submitRoute,
                    tag = "add_route_name_field",
                )
                errorMsg?.let { err ->
                    CinemaErrorBanner(text = err)
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val submitEnabled = urlInput.isNotBlank() && nameInput.isNotBlank()
                    RouteSubmitPill(
                        text = if (isEdit) "保存修改" else "添加线路",
                        enabled = submitEnabled,
                        primary = true,
                        onClick = submitRoute,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("add_route_submit_button"),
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
}
