package app.cineark.tv.feature.account

import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.ui.theme.ArkBgDeep
import app.cineark.tv.core.ui.theme.ArkHintGrey
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CardIdleBg
import app.cineark.tv.core.ui.theme.CineArkError
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 添加 / 编辑服务器线路双栏页：
 * - 左栏：「用手机扫码填写」+ 二维码（启动 [QrAddRouteServer] 本地 HTTP 服务，手机保存后自动回填保存）
 * - 右栏：电视端手动输入框（`add_route_url_field` / `add_route_name_field`）+ 提交胶囊「添加线路 / 保存修改」+「取消」
 */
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
    var qrUrl by remember { mutableStateOf<String?>(null) }

    val latestOnSubmit by rememberUpdatedState(onSubmit)
    val qrServer = remember { QrAddRouteServer() }
    LaunchedEffect(qrServer, initialUrl, initialName, isEdit) {
        qrUrl = null
        val server = qrServer
        val startedUrl = withContext(Dispatchers.IO) {
            server.start(
                initialUrl = initialUrl,
                initialName = initialName,
                isEdit = isEdit,
            ) { result ->
                latestOnSubmit(result.name, result.url)
            }
        }
        qrUrl = startedUrl.takeIf { it.isNotBlank() }
    }
    DisposableEffect(qrServer, initialUrl, initialName, isEdit) {
        onDispose { qrServer.stop() }
    }
    DisposableEffect(qrServer) {
        onDispose { qrServer.shutdown() }
    }

    val urlFocus = remember { FocusRequester() }
    LaunchedEffect(profile.isTv) {
        if (profile.isTv) runCatching { urlFocus.requestFocus() }
    }

    Box(
        modifier
            .fillMaxSize()
            .background(ArkBgDeep),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 80.dp, vertical = 40.dp)
                .testTag("add_route_root"),
        ) {
            Text(
                text = if (isEdit) "编辑线路" else "添加线路",
                style = MaterialTheme.typography.displaySmall.copy(fontSize = 36.sp),
                fontWeight = FontWeight.SemiBold,
                color = ArkTextPrimary,
            )
            Spacer(Modifier.height(28.dp))
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(56.dp),
                verticalAlignment = Alignment.Top,
            ) {
                // 左栏：用手机扫码填写
                Column(
                    modifier = Modifier.weight(0.4f),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "用手机扫码填写",
                        style = MaterialTheme.typography.titleMedium,
                        color = ArkTextPrimary,
                    )
                    Text(
                        text = "扫码在手机填写，电视自动保存。",
                        style = MaterialTheme.typography.bodySmall,
                        color = ArkTextSecondary,
                    )
                    Spacer(Modifier.height(6.dp))
                    RouteQrCodeBox(
                        content = qrUrl,
                        modifier = Modifier.size(180.dp),
                    )
                    qrUrl?.let { u ->
                        Text(
                            text = u,
                            style = MaterialTheme.typography.labelSmall,
                            color = ArkHintGrey,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                // 右栏：手动填写线路地址与名称
                Column(
                    modifier = Modifier
                        .weight(0.6f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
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
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = CineArkError,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        val submitEnabled = urlInput.isNotBlank() && nameInput.isNotBlank()
                        RouteSubmitPill(
                            text = if (isEdit) "保存修改" else "添加线路",
                            enabled = submitEnabled,
                            primary = true,
                            onClick = {
                                val u = urlInput.trim()
                                val n = nameInput.trim()
                                when {
                                    u.isEmpty() -> errorMsg = "请填写线路地址。"
                                    n.isEmpty() -> errorMsg = "请填写名称。"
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
    }
}

@Composable
internal fun RouteQrCodeBox(content: String?, modifier: Modifier = Modifier) {
    val bitmap by produceState<android.graphics.Bitmap?>(null, content) {
        value = null
        if (!content.isNullOrBlank()) {
            value = withContext(Dispatchers.Default) {
                runCatching { QrLoginServer.qrBitmap(content) }.getOrNull()
            }
        }
    }
    Box(
        modifier = modifier
            .clip(QrBoxShape)
            .background(Color.White, QrBoxShape)
            .padding(12.dp),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "添加线路二维码",
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            CircularProgressIndicator(
                color = CardIdleBg,
                modifier = Modifier.size(28.dp),
            )
        }
    }
}
