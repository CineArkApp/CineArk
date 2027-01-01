package app.cineark.tv.feature.account

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.cineark.tv.R
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.ui.theme.ArkFocusSubText
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkInfo
import app.cineark.tv.core.ui.theme.CineArkInfoSoft
import app.cineark.tv.core.ui.theme.CineArkSuccess
import app.cineark.tv.core.ui.theme.CineArkSuccessSoft
import app.cineark.tv.core.ui.theme.CineArkTextSubtle
import app.cineark.tv.core.ui.theme.CinemaAmbientBackdrop
import app.cineark.tv.core.ui.theme.CinemaBrandBadge
import app.cineark.tv.core.ui.theme.CinemaCardShape
import app.cineark.tv.core.ui.theme.CinemaGlassCard
import app.cineark.tv.core.ui.theme.CinemaGlassCardBrush
import app.cineark.tv.core.ui.theme.CinemaIconBadge
import app.cineark.tv.core.ui.theme.CinemaStatusPill
import app.cineark.tv.core.ui.theme.GlobalHintText
import app.cineark.tv.core.ui.theme.TvCinemaFocusBorder
import app.cineark.tv.core.ui.theme.TvCinemaFocusGlassBrush
import app.cineark.tv.core.ui.theme.TvCinemaFocusScaleSpec
import app.cineark.tv.core.ui.theme.TvCinemaPrimaryButton
import app.cineark.tv.core.ui.theme.TvCinemaSecondaryButton
import app.cineark.tv.core.ui.theme.TvHintSafeBottomPadding
import app.cineark.tv.core.ui.theme.TvHintSafeEndPadding
import app.cineark.tv.feature.server.MediaServer
import kotlinx.coroutines.delay

internal const val SERVER_PICKER_RETURN_SETTINGS = "__settings__"
internal const val SERVER_PICKER_RETURN_ADD = "__add__"
internal fun serverPickerDiscoveredReturnKey(baseUrl: String): String = "disc:$baseUrl"

private val PickerIconBoxShape = RoundedCornerShape(12.dp)

private fun serverTypeIcon(type: ServerType): Int =
    if (type == ServerType.JELLYFIN) R.drawable.ic_server_jellyfin else R.drawable.ic_server_emby

/** TV 服务器选择页：列出已配置或局域网发现的 Jellyfin / Emby 服务器。 */
@Composable
fun ServerPickerScreen(
    servers: List<MediaServer>,
    onServerPicked: (MediaServer) -> Unit,
    modifier: Modifier = Modifier,
    onAddServer: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    discovered: List<MediaServer> = emptyList(),
    onDiscoveredPicked: (MediaServer) -> Unit = {},
    returnFocusKey: String? = null,
    onSaveReturnFocusKey: ((String) -> Unit)? = null,
    onReturnFocusConsumed: (() -> Unit)? = null,
) {
    val initialFocus = remember { FocusRequester() }
    val settingsFocus = remember { FocusRequester() }
    val discoveredReturnFocus = remember { FocusRequester() }
    val listState = rememberLazyListState()
    var focusedKey by remember { mutableStateOf<String?>(null) }
    val latestFocusedKey by rememberUpdatedState(focusedKey)
    var initialFocusHandled by remember { mutableStateOf(false) }
    var activeReturnKey by remember { mutableStateOf(returnFocusKey) }
    LaunchedEffect(returnFocusKey) {
        if (returnFocusKey != null) activeReturnKey = returnFocusKey
    }
    // 首次进页首焦独立于 discovered.size，避免局域网异步发现更新取消协程后锁死 initialFocusHandled。
    LaunchedEffect(returnFocusKey == null) {
        if (returnFocusKey != null || initialFocusHandled) return@LaunchedEffect
        var landed = false
        for (attempt in 0 until 12) {
            withFrameNanos { }
            val ok = runCatching { initialFocus.requestFocus() }.isSuccess
            withFrameNanos { }
            if (ok && latestFocusedKey == SERVER_PICKER_RETURN_ADD) {
                landed = true
                break
            }
            if (attempt >= 4) delay(20)
        }
        if (landed) initialFocusHandled = true
    }
    // 返回恢复焦点独立处理，并在发现条目离屏时先滚动列表再请求焦点。
    LaunchedEffect(returnFocusKey, discovered.size, servers.size) {
        val pending = returnFocusKey ?: return@LaunchedEffect
        val isDiscoveredReturn = pending != SERVER_PICKER_RETURN_SETTINGS && pending != SERVER_PICKER_RETURN_ADD
        val discIdx = if (isDiscoveredReturn) {
            discovered.indexOfFirst { serverPickerDiscoveredReturnKey(it.baseUrl) == pending }
        } else -1
        if (isDiscoveredReturn && discIdx < 0) {
            // 局域网发现尚未回包时不提前消费 returnFocusKey；等待短暂窗口仍未发现再降级回退。
            delay(800)
            if (discovered.none { serverPickerDiscoveredReturnKey(it.baseUrl) == pending }) {
                runCatching { initialFocus.requestFocus() }
                initialFocusHandled = true
                onReturnFocusConsumed?.invoke()
            }
            return@LaunchedEffect
        }
        val (targetReq, desiredKey) = when {
            pending == SERVER_PICKER_RETURN_SETTINGS -> settingsFocus to SERVER_PICKER_RETURN_SETTINGS
            pending == SERVER_PICKER_RETURN_ADD -> initialFocus to SERVER_PICKER_RETURN_ADD
            else -> discoveredReturnFocus to pending
        }
        val targetListItemIndex = if (isDiscoveredReturn && discIdx >= 0) {
            val savedSectionCount = if (servers.isNotEmpty()) 1 + servers.size else 0
            savedSectionCount + 1 + discIdx
        } else null
        var landed = false
        for (attempt in 0 until 16) {
            if (targetListItemIndex != null &&
                listState.layoutInfo.visibleItemsInfo.none { it.index == targetListItemIndex }
            ) {
                listState.scrollToItem(targetListItemIndex)
                withFrameNanos { }
            }
            withFrameNanos { }
            val ok = runCatching { targetReq.requestFocus() }.isSuccess
            withFrameNanos { }
            if (ok && latestFocusedKey == desiredKey) {
                landed = true
                break
            }
            if (attempt >= 4) delay(20)
        }
        if (!landed && targetReq !== initialFocus) {
            runCatching { initialFocus.requestFocus() }
        }
        initialFocusHandled = true
        onReturnFocusConsumed?.invoke()
    }

    Box(modifier = modifier.fillMaxSize()) {
        CinemaAmbientBackdrop()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 56.dp, end = 56.dp, top = 32.dp, bottom = 64.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    CinemaBrandBadge()
                    Text(
                        text = "媒体服务器",
                        style = MaterialTheme.typography.headlineMedium.copy(fontSize = 26.sp),
                        fontWeight = FontWeight.Bold,
                        color = ArkTextPrimary,
                    )
                    Text(
                        text = "选择已保存的服务器账号或添加新连接",
                        style = MaterialTheme.typography.bodySmall,
                        color = ArkTextSecondary,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TvCinemaPrimaryButton(
                        text = "添加服务器",
                        leadingIcon = Icons.Rounded.Add,
                        height = 44.dp,
                        onClick = {
                            onSaveReturnFocusKey?.invoke(SERVER_PICKER_RETURN_ADD)
                            onAddServer()
                        },
                        modifier = Modifier
                            .focusRequester(initialFocus)
                            .onFocusChanged {
                                if (it.isFocused || it.hasFocus) focusedKey = SERVER_PICKER_RETURN_ADD
                                else if (focusedKey == SERVER_PICKER_RETURN_ADD) focusedKey = null
                            },
                    )
                    TvCinemaSecondaryButton(
                        text = "设置",
                        leadingIcon = Icons.Rounded.Settings,
                        onClick = {
                            onSaveReturnFocusKey?.invoke(SERVER_PICKER_RETURN_SETTINGS)
                            onOpenSettings()
                        },
                        modifier = Modifier
                            .focusRequester(settingsFocus)
                            .onFocusChanged {
                                if (it.isFocused || it.hasFocus) focusedKey = SERVER_PICKER_RETURN_SETTINGS
                                else if (focusedKey == SERVER_PICKER_RETURN_SETTINGS) focusedKey = null
                            },
                    )
                }
            }

            if (servers.isEmpty() && discovered.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    CinemaGlassCard(
                        modifier = Modifier.widthIn(max = 560.dp),
                        contentPadding = PaddingValues(28.dp),
                        verticalSpacing = 12.dp,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            CinemaIconBadge(
                                icon = Icons.Rounded.Dns,
                                tint = CineArkGoldLight,
                                size = 44.dp,
                                iconSize = 22.dp,
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "尚未连接媒体服务器",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = ArkTextPrimary,
                                )
                                Text(
                                    text = "未发现服务器，请按确定选择右上角「添加服务器」",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ArkTextSecondary,
                                )
                            }
                        }
                    }
                }
            } else {
                val compactSingle = (servers.size + discovered.size) <= 2
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = if (compactSingle) Alignment.Center else Alignment.TopCenter,
                ) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .widthIn(max = 680.dp)
                            .fillMaxWidth(),
                        contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 10.dp, bottom = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (servers.isNotEmpty()) {
                            item(key = "saved-header") {
                                Text(
                                    text = "已保存的服务器账号 (${servers.size})",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = ArkTextSecondary,
                                    modifier = Modifier.padding(start = 2.dp, bottom = 2.dp),
                                )
                            }
                            items(servers, key = { it.id }) { server ->
                                ServerPickerGlassRow(
                                    server = server,
                                    isLanDiscovered = false,
                                    onClick = { onServerPicked(server) },
                                )
                            }
                        }
                        if (discovered.isNotEmpty()) {
                            item(key = "lan-header") {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                                    modifier = Modifier.padding(
                                        start = 2.dp,
                                        top = if (servers.isNotEmpty()) 8.dp else 0.dp,
                                        bottom = 2.dp,
                                    ),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(CineArkSuccess),
                                    )
                                    Text(
                                        text = "局域网发现 (${discovered.size})",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = ArkTextSecondary,
                                    )
                                }
                            }
                            items(discovered, key = { "disc:${it.baseUrl}" }) { server ->
                                val discKey = serverPickerDiscoveredReturnKey(server.baseUrl)
                                ServerPickerGlassRow(
                                    server = server,
                                    isLanDiscovered = true,
                                    onClick = {
                                        onSaveReturnFocusKey?.invoke(discKey)
                                        onDiscoveredPicked(server)
                                    },
                                    modifier = Modifier
                                        .then(if (activeReturnKey == discKey) Modifier.focusRequester(discoveredReturnFocus) else Modifier)
                                        .onFocusChanged {
                                            if (it.isFocused || it.hasFocus) focusedKey = discKey
                                            else if (focusedKey == discKey) focusedKey = null
                                        },
                                )
                            }
                        }
                    }
                }
            }
        }
        GlobalHintText(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = TvHintSafeEndPadding, bottom = TvHintSafeBottomPadding),
            text = "确定连接 · 返回取消",
        )
    }
}

@Composable
private fun ServerPickerGlassRow(
    server: MediaServer,
    isLanDiscovered: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.02f else 1f,
        animationSpec = TvCinemaFocusScaleSpec,
        label = "pickerRowScale",
    )
    val isEmby = server.type == ServerType.EMBY
    val accent = if (isEmby) CineArkSuccess else CineArkInfo
    val accentSoft = if (isEmby) CineArkSuccessSoft else CineArkInfoSoft
    val pillAccent = if (isLanDiscovered) CineArkSuccess else accent
    val pillText = when {
        isLanDiscovered -> "局域网发现"
        isEmby -> "Emby"
        else -> "Jellyfin"
    }
    val pillTint = if (isLanDiscovered) CineArkSuccessSoft else accentSoft
    val meta = remember(server.username, server.routes.size, isLanDiscovered) {
        buildList {
            server.username?.trim()?.takeIf { it.isNotEmpty() }?.let { add("账号 $it") }
            if (!isLanDiscovered && server.routes.isNotEmpty()) add("${server.routes.size + 1} 条线路")
        }.joinToString(" · ")
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .then(
                if (focused) {
                    Modifier
                        .background(TvCinemaFocusGlassBrush, CinemaCardShape)
                        .border(2.dp, TvCinemaFocusBorder, CinemaCardShape)
                } else {
                    Modifier
                        .background(CinemaGlassCardBrush, CinemaCardShape)
                        .border(1.dp, CineArkGlassBorder, CinemaCardShape)
                },
            )
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .background(accent.copy(alpha = if (focused) 0.22f else 0.16f), PickerIconBoxShape)
                .border(1.dp, accent.copy(alpha = if (focused) 0.55f else 0.34f), PickerIconBoxShape),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = painterResource(serverTypeIcon(server.type)),
                contentDescription = null,
                modifier = Modifier.size(26.dp),
                contentScale = ContentScale.Fit,
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = server.name.ifBlank { server.baseUrl },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
                color = if (focused) ArkFocusText else ArkTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = server.baseUrl,
                style = MaterialTheme.typography.bodySmall,
                color = if (focused) ArkFocusSubText else ArkTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (meta.isNotEmpty()) {
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                    color = if (focused) ArkFocusSubText.copy(alpha = 0.85f) else CineArkTextSubtle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        CinemaStatusPill(
            text = pillText,
            tint = pillTint,
            containerColor = pillAccent.copy(alpha = if (focused) 0.22f else 0.16f),
            borderColor = pillAccent.copy(alpha = if (focused) 0.52f else 0.36f),
        )
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = if (focused) CineArkGoldLight else ArkTextSecondary,
            modifier = Modifier.size(20.dp),
        )
    }
}
