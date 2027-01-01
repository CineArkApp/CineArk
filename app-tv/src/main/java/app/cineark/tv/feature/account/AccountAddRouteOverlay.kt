package app.cineark.tv.feature.account

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import app.cineark.tv.feature.server.ServerRepository
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.theme.ArkHintGrey
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CardIdleBg
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkSuccess
import app.cineark.tv.core.ui.theme.CineArkSuccessSoft
import app.cineark.tv.core.ui.theme.CineArkTextSubtle
import app.cineark.tv.core.ui.theme.CinemaAmbientBackdrop
import app.cineark.tv.core.ui.theme.CinemaBrandBadge
import app.cineark.tv.core.ui.theme.CinemaErrorBanner
import app.cineark.tv.core.ui.theme.CinemaGlassCard
import app.cineark.tv.core.ui.theme.CinemaIconBadge
import app.cineark.tv.core.ui.theme.CinemaPillShape
import app.cineark.tv.core.ui.theme.CinemaStatusPill
import app.cineark.tv.core.ui.theme.GlobalHintText
import app.cineark.tv.core.ui.theme.TvHintSafeBottomPadding
import app.cineark.tv.core.ui.theme.TvHintSafeEndPadding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield

private val RouteUrlChipShape = RoundedCornerShape(10.dp)

/**
 * TV 添加 / 编辑服务器线路双栏影院毛玻璃页：
 * - 左栏：扫码玻璃舞台（[QrAddRouteServer] 本地 HTTP 服务，手机提交后自动保存）
 * - 右栏：线路地址与名称毛玻璃表单（遥控器返回键关闭，不显示额外返回箭头）
 */
@OptIn(ExperimentalComposeUiApi::class)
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
    val nameFocus = remember { FocusRequester() }
    val submitFocus = remember { FocusRequester() }
    LaunchedEffect(profile.isTv) {
        if (!profile.isTv) return@LaunchedEffect
        for (attempt in 0 until 8) {
            yield()
            if (runCatching { urlFocus.requestFocus() }.isSuccess) break
            delay(25)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .focusProperties { exit = { FocusRequester.Cancel } }
            .focusGroup(),
    ) {
        CinemaAmbientBackdrop()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 56.dp, end = 56.dp, top = 26.dp, bottom = 66.dp)
                .testTag("add_route_root"),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                CinemaBrandBadge()
                Text(
                    text = if (isEdit) "编辑线路" else "添加线路",
                    style = MaterialTheme.typography.headlineMedium.copy(fontSize = 24.sp),
                    fontWeight = FontWeight.Bold,
                    color = ArkTextPrimary,
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.Top,
            ) {
                // 左栏：扫码玻璃卡（与 AddAccountScreen 保持一致，隐藏局域网原始地址胶囊，改用「局域网」徽章与 3 步引导）
                CinemaGlassCard(
                    modifier = Modifier
                        .weight(0.42f)
                        .fillMaxHeight(),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
                    verticalSpacing = 10.dp,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CinemaIconBadge(
                            icon = Icons.Rounded.QrCodeScanner,
                            tint = CineArkGoldLight,
                            size = 34.dp,
                            iconSize = 18.dp,
                        )
                        Text(
                            text = "用手机扫码填写",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = ArkTextPrimary,
                            modifier = Modifier.weight(1f),
                        )
                        CinemaStatusPill(
                            text = "局域网",
                            tint = CineArkSuccessSoft,
                            containerColor = CineArkSuccess.copy(alpha = 0.16f),
                            borderColor = CineArkSuccess.copy(alpha = 0.36f),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        RouteQrCodeBox(
                            content = qrUrl,
                            modifier = Modifier.size(176.dp),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = "同 Wi-Fi 手机扫码填写，电视自动保存",
                        style = MaterialTheme.typography.bodySmall,
                        color = ArkTextSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RouteQrStepChip("1. 扫码")
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = CineArkTextSubtle,
                            modifier = Modifier.size(13.dp),
                        )
                        RouteQrStepChip("2. 填线路")
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = CineArkTextSubtle,
                            modifier = Modifier.size(13.dp),
                        )
                        RouteQrStepChip("3. 自动保存")
                    }
                }

                // 右栏：手动填写表单卡（与左栏等高，内容可内部滚动，底栏操作按钮吸底齐平）
                CinemaGlassCard(
                    modifier = Modifier
                        .weight(0.58f)
                        .fillMaxHeight(),
                    contentPadding = PaddingValues(horizontal = 22.dp, vertical = 18.dp),
                    verticalSpacing = 12.dp,
                ) {
                    Text(
                        text = "手动填写线路信息",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = ArkTextPrimary,
                    )
                    val submitRoute: () -> Unit = {
                        val u = urlInput.trim()
                        val n = nameInput.trim()
                        when {
                            u.isEmpty() -> errorMsg = "请填写线路地址。"
                            ServerRepository.normalizeRouteUrl(u).toHttpUrlOrNull() == null ->
                                errorMsg = "线路地址格式无效，请输入有效的 http:// 或 https:// 地址。"
                            n.isEmpty() -> errorMsg = "请填写名称。"
                            else -> onSubmit(n, u)
                        }
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        RouteFormField(
                            value = urlInput,
                            onValueChange = { urlInput = it; errorMsg = null },
                            label = "线路地址",
                            placeholder = "如 https://example.com:8096",
                            icon = Icons.Filled.Dns,
                            ime = ImeAction.Next,
                            keyboardType = KeyboardType.Uri,
                            focusRequester = urlFocus,
                            nextFocusRequester = nameFocus,
                            tag = "add_route_url_field",
                        )
                        RouteFormField(
                            value = nameInput,
                            onValueChange = { nameInput = it; errorMsg = null },
                            label = "线路名称",
                            placeholder = "如 家里内网 / 公网直连",
                            icon = Icons.AutoMirrored.Filled.Label,
                            ime = ImeAction.Done,
                            keyboardActions = KeyboardActions(onDone = { submitRoute() }),
                            focusRequester = nameFocus,
                            nextFocusRequester = submitFocus,
                            tag = "add_route_name_field",
                        )
                        if (!errorMsg.isNullOrBlank()) {
                            CinemaErrorBanner(text = errorMsg!!)
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        val submitEnabled = urlInput.isNotBlank() && nameInput.isNotBlank()
                        RouteSubmitPill(
                            text = if (isEdit) "保存修改" else "添加线路",
                            enabled = submitEnabled,
                            primary = true,
                            onClick = submitRoute,
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(submitFocus)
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
        GlobalHintText(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = TvHintSafeEndPadding, bottom = TvHintSafeBottomPadding),
            text = "确定键输入 · 返回键取消",
        )
    }
}

@Composable
private fun RouteQrStepChip(text: String) {
    Box(
        modifier = Modifier
            .background(Color.White.copy(alpha = 0.06f), CinemaPillShape)
            .padding(horizontal = 9.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
            color = ArkTextSecondary,
            maxLines = 1,
        )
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
            .border(1.dp, CineArkGlassBorder, QrBoxShape)
            .padding(10.dp),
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
                strokeWidth = 2.5.dp,
                modifier = Modifier.size(28.dp),
            )
        }
    }
}
