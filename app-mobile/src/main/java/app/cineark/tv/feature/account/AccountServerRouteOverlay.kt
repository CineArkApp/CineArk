package app.cineark.tv.feature.account

import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.auth.model.ServerRoute
import app.cineark.tv.feature.server.RouteProbeResult
import app.cineark.tv.feature.server.ServerRepository
import app.cineark.tv.feature.server.formatRouteProbeTrailing
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkError
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkScrimMedium
import app.cineark.tv.core.ui.theme.PanelBg
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding

/**
 * 服务器多线路管理浮层：
 * - 左栏圆形头像 + 昵称/服务器名。
 * - 右栏：默认线路 ✓ + 自定义线路胶囊列表（右侧带 ✓，长按编辑或删除）+ 「+ 添加线路」入口。
 * - 点击「+ 添加线路」或编辑线路进入移动端表单添加/编辑页。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AccountServerRouteOverlay(
    account: WatchAccount,
    onSelectRoute: (routeUrl: String?) -> Unit,
    onAddRoute: (name: String, url: String) -> Unit,
    onUpdateRoute: (routeId: String, name: String, url: String) -> Unit,
    onDeleteRoute: (routeId: String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    routeError: String? = null,
    routeTesting: Boolean = false,
    routeProbeResults: Map<String, RouteProbeResult> = emptyMap(),
    onTestRoutes: () -> Unit = {},
    onToggleAllowInsecureHttp: (Boolean) -> Unit = {},
) {
    var editingRoute by remember { mutableStateOf<ServerRoute?>(null) }
    var showAddRoute by remember { mutableStateOf(false) }
    var actionRouteTarget by remember { mutableStateOf<ServerRoute?>(null) }

    ArkBackHandler(enabled = actionRouteTarget != null) { actionRouteTarget = null }
    ArkBackHandler(enabled = actionRouteTarget == null && (showAddRoute || editingRoute != null)) {
        showAddRoute = false
        editingRoute = null
    }

    if (showAddRoute || editingRoute != null) {
        val target = editingRoute
        AccountAddRouteOverlay(
            initialName = target?.name.orEmpty(),
            initialUrl = target?.url.orEmpty(),
            isEdit = target != null,
            onSubmit = { name, url ->
                if (target != null) {
                    onUpdateRoute(target.id, name, url)
                } else {
                    onAddRoute(name, url)
                }
                showAddRoute = false
                editingRoute = null
            },
            onCancel = {
                showAddRoute = false
                editingRoute = null
            },
            modifier = modifier,
        )
        return
    }

    val profile = LocalArkUiProfile.current
    val activeDefault = account.selectedRouteUrl.isNullOrBlank()
    val defaultUrlDisplay = account.defaultBaseUrl.ifBlank { account.baseUrl }

    Box(
        modifier
            .fillMaxSize()
            .background(AccountOverlayBgBrush),
    ) {
        // 右上柔和氛围光晕
        Box(
            Modifier
                .fillMaxSize()
                .background(RouteOverlayGlowBrush),
        )
        if (profile.isMobileLayout) {
            val compactTopSafe = rememberCompactTopSafePadding(extra = 10.dp)
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .horizontalDisplayCutoutPadding()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 20.dp, end = 20.dp, top = compactTopSafe, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "服务器线路",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = ArkTextPrimary,
                )
                Text(
                    text = "点击切换线路，长按可编辑或删除。",
                    style = MaterialTheme.typography.bodySmall,
                    color = ArkTextSecondary,
                )
                if (!routeError.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(CineArkError.copy(alpha = 0.14f))
                            .border(1.dp, CineArkError.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        Text(
                            text = routeError,
                            style = MaterialTheme.typography.bodySmall,
                            color = CineArkError,
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                val defNormKey = ServerRepository.normalizeRouteUrl(defaultUrlDisplay).lowercase()
                AccountMenuCapsule(
                    text = "默认线路",
                    subtitle = defaultUrlDisplay,
                    trailing = formatRouteProbeTrailing(activeDefault, routeProbeResults[defNormKey], routeTesting),
                    onClick = { onSelectRoute(null) },
                    modifier = Modifier.fillMaxWidth(),
                )
                account.routes.forEach { route ->
                    val isSelected = !activeDefault &&
                        account.selectedRouteUrl.equals(route.url, ignoreCase = true)
                    val routeKey = ServerRepository.normalizeRouteUrl(route.url).lowercase()
                    AccountMenuCapsule(
                        text = route.name,
                        subtitle = route.url,
                        trailing = formatRouteProbeTrailing(isSelected, routeProbeResults[routeKey], routeTesting),
                        onClick = { onSelectRoute(route.url) },
                        onLongClick = { actionRouteTarget = route },
                        onLongClickLabel = "线路操作",
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Spacer(Modifier.height(4.dp))
                AccountMenuCapsule(
                    text = if (routeTesting) "正在测速全部线路…" else "一键测速",
                    subtitle = "并发检测各线路 HTTP 响应延迟",
                    onClick = { if (!routeTesting) onTestRoutes() },
                    modifier = Modifier.fillMaxWidth(),
                )
                AccountMenuCapsule(
                    text = "添加线路",
                    leadingIcon = Icons.Filled.Add,
                    onClick = { showAddRoute = true },
                    modifier = Modifier.fillMaxWidth(),
                )
                AccountMenuCapsule(
                    text = "明文 HTTP 与跨协议直链",
                    subtitle = "放行公网 HTTP 线路、HTTPS→HTTP 302 与代理",
                    trailing = if (account.allowInsecureHttp) "已开启" else "已关闭",
                    onClick = { onToggleAllowInsecureHttp(!account.allowInsecureHttp) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .horizontalDisplayCutoutPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 36.dp, vertical = 36.dp),
                horizontalArrangement = Arrangement.spacedBy(40.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AccountAvatarStage(
                    account = account,
                    modifier = Modifier.widthIn(max = 240.dp),
                )
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .widthIn(min = 260.dp, max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "服务器线路",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = ArkTextPrimary,
                    )
                    Text(
                        text = "点击切换线路，长按可编辑或删除。",
                        style = MaterialTheme.typography.bodySmall,
                        color = ArkTextSecondary,
                    )
                    if (!routeError.isNullOrBlank()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(CineArkError.copy(alpha = 0.14f))
                                .border(1.dp, CineArkError.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                        ) {
                            Text(
                                text = routeError,
                                style = MaterialTheme.typography.bodySmall,
                                color = CineArkError,
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    val defNormKey = ServerRepository.normalizeRouteUrl(defaultUrlDisplay).lowercase()
                    AccountMenuCapsule(
                        text = "默认线路",
                        subtitle = defaultUrlDisplay,
                        trailing = formatRouteProbeTrailing(activeDefault, routeProbeResults[defNormKey], routeTesting),
                        onClick = { onSelectRoute(null) },
                    )
                    account.routes.forEach { route ->
                        val isSelected = !activeDefault &&
                            account.selectedRouteUrl.equals(route.url, ignoreCase = true)
                        val routeKey = ServerRepository.normalizeRouteUrl(route.url).lowercase()
                        AccountMenuCapsule(
                            text = route.name,
                            subtitle = route.url,
                            trailing = formatRouteProbeTrailing(isSelected, routeProbeResults[routeKey], routeTesting),
                            onClick = { onSelectRoute(route.url) },
                            onLongClick = { actionRouteTarget = route },
                            onLongClickLabel = "线路操作",
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    AccountMenuCapsule(
                        text = if (routeTesting) "正在测速全部线路…" else "一键测速",
                        subtitle = "并发检测各线路 HTTP 响应延迟",
                        onClick = { if (!routeTesting) onTestRoutes() },
                    )
                    AccountMenuCapsule(
                        text = "添加线路",
                        leadingIcon = Icons.Filled.Add,
                        onClick = { showAddRoute = true },
                    )
                    AccountMenuCapsule(
                        text = "明文 HTTP 与跨协议直链",
                        subtitle = "放行公网 HTTP 线路、HTTPS→HTTP 302 与代理",
                        trailing = if (account.allowInsecureHttp) "已开启" else "已关闭",
                        onClick = { onToggleAllowInsecureHttp(!account.allowInsecureHttp) },
                    )
                }
            }
        }

        // 长按自定义线路子菜单（编辑 / 删除）
        val targetRoute = actionRouteTarget
        if (targetRoute != null) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(CineArkScrimMedium)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { actionRouteTarget = null },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    Modifier
                        .fillMaxWidth(0.90f).widthIn(max = 320.dp)
                        .clip(RouteDialogShape)
                        .background(PanelBg)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        )
                        .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = targetRoute.name,
                        style = MaterialTheme.typography.titleLarge,
                        color = ArkTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = targetRoute.url,
                        style = MaterialTheme.typography.bodySmall,
                        color = ArkTextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    RouteActionMenuRow(
                        icon = Icons.Filled.Edit,
                        label = "编辑",
                        onClick = {
                            actionRouteTarget = null
                            editingRoute = targetRoute
                        },
                    )
                    RouteActionMenuRow(
                        icon = Icons.Filled.DeleteOutline,
                        label = "删除",
                        onClick = {
                            actionRouteTarget = null
                            onDeleteRoute(targetRoute.id)
                        },
                    )
                    RouteActionMenuRow(
                        icon = null,
                        label = "取消",
                        onClick = { actionRouteTarget = null },
                    )
                }
            }
        }
    }
}

@Composable
internal fun RouteActionMenuRow(
    icon: ImageVector?,
    label: String,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.02f else 1f,
        animationSpec = FocusScaleSpec,
        label = "routeActionScale",
    )
    Row(
        Modifier
            .fillMaxWidth()
            .height(48.dp)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(RouteActionRowShape)
            .background(if (focused) ArkFocusBg else CineArkGlassHighlight)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .focusable()
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (focused) ArkFocusText else ArkTextPrimary,
                modifier = Modifier.size(20.dp),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            color = if (focused) ArkFocusText else ArkTextPrimary,
        )
    }
}

