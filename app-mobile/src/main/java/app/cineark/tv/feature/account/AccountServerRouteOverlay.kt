package app.cineark.tv.feature.account

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.auth.model.ServerRoute
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.ArkCompactBackButton
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkError
import app.cineark.tv.core.ui.theme.CineArkErrorSoft
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassDivider
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.CineArkScrimMedium
import app.cineark.tv.core.ui.theme.CineArkSuccess
import app.cineark.tv.core.ui.theme.CineArkSuccessSoft
import app.cineark.tv.core.ui.theme.CinemaAmbientBackdrop
import app.cineark.tv.core.ui.theme.CinemaCardShape
import app.cineark.tv.core.ui.theme.CinemaErrorBanner
import app.cineark.tv.core.ui.theme.CinemaGlassCard
import app.cineark.tv.core.ui.theme.CinemaGlassDangerBorder
import app.cineark.tv.core.ui.theme.CinemaGlassDangerBrush
import app.cineark.tv.core.ui.theme.CinemaGlassPanelBrush
import app.cineark.tv.core.ui.theme.CinemaGlassWarmBorder
import app.cineark.tv.core.ui.theme.CinemaGlassWarmBrush
import app.cineark.tv.core.ui.theme.CinemaPrimaryButton
import app.cineark.tv.core.ui.theme.CinemaSecondaryButton
import app.cineark.tv.core.ui.theme.CinemaStatusPill
import app.cineark.tv.feature.server.RouteProbeResult
import app.cineark.tv.feature.server.ServerRepository
import app.cineark.tv.feature.state.PendingRouteConfirmation
import app.cineark.tv.feature.state.PendingRouteConfirmationKind

private val RouteActiveIndicatorShape = RoundedCornerShape(2.dp)
private val RouteMoreButtonShape = RoundedCornerShape(9.dp)

/**
 * 移动端服务器多线路管理浮层（v2 + 方案 A）：
 * - 顶栏：返回圆钮 + 标题 + 右上角「一键测速」亮暖玻璃胶囊；
 * - 区块 1：可用线路毛玻璃卡片（默认线路 + 自定义线路，激活项亮暖高光 + 彩色延迟徽章 + 移动端右侧 ⋯ 菜单钮，同时保留长按）；
 * - 区块 2：暖金边框「+ 添加自定义线路」入口（彻底移除多余明文 HTTP 开关）。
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
    pendingRouteConfirmation: PendingRouteConfirmation? = null,
    onConfirmPendingRoute: () -> Unit = {},
    onDismissPendingRouteConfirmation: () -> Unit = {},
) {
    var editingRoute by remember { mutableStateOf<ServerRoute?>(null) }
    var showAddRoute by remember { mutableStateOf(false) }
    var actionRouteTarget by remember { mutableStateOf<ServerRoute?>(null) }
    val activePending = pendingRouteConfirmation?.takeIf { it.serverId == account.id }

    ArkBackHandler(enabled = activePending != null) { onDismissPendingRouteConfirmation() }
    ArkBackHandler(enabled = activePending == null && actionRouteTarget != null) { actionRouteTarget = null }
    ArkBackHandler(enabled = activePending == null && actionRouteTarget == null && (showAddRoute || editingRoute != null)) {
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
    val defNormKey = ServerRepository.normalizeRouteUrl(defaultUrlDisplay).lowercase()

    @Composable
    fun RoutesMainColumn(colModifier: Modifier) {
        Column(
            modifier = colModifier,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 顶栏：返回 + 标题 + 一键测速
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ArkCompactBackButton(onClick = onDismiss)
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "服务器线路",
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp),
                        fontWeight = FontWeight.Bold,
                        color = ArkTextPrimary,
                    )
                    Text(
                        text = if (account.routes.isEmpty()) {
                            "支持并发测速与自动容灾"
                        } else {
                            "点击切换 · 点菜单编辑删除"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                        color = ArkTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(
                    modifier = Modifier
                        .height(36.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(CinemaGlassWarmBrush, RoundedCornerShape(11.dp))
                        .border(1.dp, CinemaGlassWarmBorder, RoundedCornerShape(11.dp))
                        .arkInteractive(enabled = !routeTesting, onClick = onTestRoutes)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (routeTesting) {
                        CircularProgressIndicator(
                            color = CineArkGoldLight,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(14.dp),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Speed,
                            contentDescription = null,
                            tint = CineArkGoldLight,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Text(
                        text = if (routeTesting) "测速中…" else "一键测速",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = CineArkGoldLight,
                    )
                }
            }

            if (!routeError.isNullOrBlank()) {
                CinemaErrorBanner(text = routeError)
            }

            // 区块 1：可用线路卡片
            CinemaGlassCard(
                contentPadding = PaddingValues(0.dp),
                verticalSpacing = 0.dp,
            ) {
                MobileRouteItemRow(
                    name = "默认线路",
                    url = defaultUrlDisplay,
                    selected = activeDefault,
                    probe = routeProbeResults[defNormKey],
                    testing = routeTesting,
                    onClick = { onSelectRoute(null) },
                )
                account.routes.forEach { route ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(CineArkGlassDivider),
                    )
                    val isSelected = !activeDefault &&
                        account.selectedRouteUrl.equals(route.url, ignoreCase = true)
                    val routeKey = ServerRepository.normalizeRouteUrl(route.url).lowercase()
                    MobileRouteItemRow(
                        name = route.name,
                        url = route.url,
                        selected = isSelected,
                        probe = routeProbeResults[routeKey],
                        testing = routeTesting,
                        onClick = { onSelectRoute(route.url) },
                        onMoreClick = { actionRouteTarget = route },
                    )
                }
            }

            // 区块 2：添加自定义线路入口
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(CinemaCardShape)
                    .background(CineArkGoldLight.copy(alpha = 0.08f), CinemaCardShape)
                    .border(1.dp, CineArkGoldLight.copy(alpha = 0.45f), CinemaCardShape)
                    .arkInteractive(onClick = { showAddRoute = true })
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            ) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = null,
                    tint = CineArkGoldLight,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "添加自定义线路",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = CineArkGoldLight,
                )
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        CinemaAmbientBackdrop()
        if (profile.isMobileLayout || profile.windowWidthDp < 700) {
            val compactTopSafe = rememberCompactTopSafePadding(extra = 10.dp)
            RoutesMainColumn(
                Modifier
                    .align(Alignment.TopCenter)
                    .widthIn(max = 560.dp)
                    .fillMaxSize()
                    .horizontalDisplayCutoutPadding()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 20.dp, end = 20.dp, top = compactTopSafe, bottom = 28.dp),
            )
        } else {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .horizontalDisplayCutoutPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 36.dp, vertical = 32.dp),
                horizontalArrangement = Arrangement.spacedBy(32.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AccountAvatarStage(account = account, compactRow = false, modifier = Modifier.width(236.dp))
                RoutesMainColumn(
                    Modifier
                        .weight(1f, fill = false)
                        .widthIn(min = 320.dp, max = 440.dp)
                        .verticalScroll(rememberScrollState()),
                )
            }
        }

        // 自定义线路编辑 / 删除毛玻璃弹窗
        val targetRoute = actionRouteTarget
        if (targetRoute != null) {
            Box(
                Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(CineArkScrimMedium)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { actionRouteTarget = null },
                        ),
                )
                Column(
                    Modifier
                        .fillMaxWidth(0.90f)
                        .widthIn(max = 330.dp)
                        .clip(RouteDialogShape)
                        .background(CinemaGlassPanelBrush, RouteDialogShape)
                        .border(1.dp, CineArkGlassBorder, RouteDialogShape)
                        .pointerInput(Unit) { detectTapGestures {} }
                        .padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = targetRoute.name,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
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
                        danger = true,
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

        // 未通过服务器身份核验的线路二次确认毛玻璃弹窗
        if (activePending != null) {
            val actionTitle = when (activePending.kind) {
                PendingRouteConfirmationKind.ADD_ROUTE -> "仍要保存该自定义线路？"
                PendingRouteConfirmationKind.UPDATE_ROUTE -> "仍要更新该自定义线路？"
                PendingRouteConfirmationKind.UPDATE_BASE -> "仍要更新默认线路地址？"
            }
            val switchHint = when {
                activePending.kind == PendingRouteConfirmationKind.ADD_ROUTE && !activePending.reachable ->
                    "当前探测不可达，确认保存后暂不自动切换，避免影响现有首页与媒体库。"
                else ->
                    "确认后将继续保存该线路地址；仅在确认该域名确实指向同一媒体服务器时再继续，以免向未知站点发送访问凭据。"
            }
            Box(
                Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(CineArkScrimMedium)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onDismissPendingRouteConfirmation,
                        ),
                )
                Column(
                    Modifier
                        .fillMaxWidth(0.90f)
                        .widthIn(max = 380.dp)
                        .clip(RouteDialogShape)
                        .background(CinemaGlassPanelBrush, RouteDialogShape)
                        .border(1.dp, CineArkGlassBorder, RouteDialogShape)
                        .pointerInput(Unit) { detectTapGestures {} }
                        .padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = actionTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = ArkTextPrimary,
                    )
                    Text(
                        text = activePending.routeUrl,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = CineArkGoldLight,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = activePending.reason,
                        style = MaterialTheme.typography.bodySmall,
                        color = ArkTextSecondary,
                    )
                    Text(
                        text = switchHint,
                        style = MaterialTheme.typography.labelSmall,
                        color = ArkTextSecondary,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CinemaSecondaryButton(
                            text = "取消",
                            onClick = onDismissPendingRouteConfirmation,
                            modifier = Modifier.weight(1f),
                        )
                        CinemaPrimaryButton(
                            text = "确认并保存",
                            onClick = onConfirmPendingRoute,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MobileRouteItemRow(
    name: String,
    url: String,
    selected: Boolean,
    probe: RouteProbeResult?,
    testing: Boolean,
    onClick: () -> Unit,
    onMoreClick: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (selected) Modifier.background(CineArkGoldLight.copy(alpha = 0.12f)) else Modifier)
            .arkInteractive(
                onClick = onClick,
                onLongClick = onMoreClick,
                onLongClickLabel = if (onMoreClick != null) "线路操作" else null,
            )
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(28.dp)
                .clip(RouteActiveIndicatorShape)
                .background(if (selected) CineArkGoldLight else Color.Transparent),
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                    color = if (selected) CineArkGoldLight else ArkTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (selected) {
                    CinemaStatusPill(
                        text = "当前",
                        tint = CineArkGoldLight,
                        containerColor = CineArkPrimary.copy(alpha = 0.20f),
                        borderColor = CineArkGoldLight.copy(alpha = 0.48f),
                    )
                }
            }
            Text(
                text = url,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                color = ArkTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        RouteLatencyPill(probe = probe, testing = testing)
        if (onMoreClick != null) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RouteMoreButtonShape)
                    .arkInteractive(onClick = onMoreClick),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RouteMoreButtonShape)
                        .background(CineArkGlassHighlight, RouteMoreButtonShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.MoreVert,
                        contentDescription = "编辑或删除线路",
                        tint = ArkTextSecondary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun RouteLatencyPill(probe: RouteProbeResult?, testing: Boolean) {
    val latency = probe?.latencyMs
    when {
        testing -> CinemaStatusPill(
            text = "测速中",
            tint = ArkTextSecondary,
            containerColor = Color.White.copy(alpha = 0.08f),
            borderColor = CineArkGlassBorder,
        )
        probe == null -> Unit
        probe.identityUnverified -> CinemaStatusPill(
            text = "身份待确认",
            tint = CineArkGoldLight,
            containerColor = CineArkPrimary.copy(alpha = 0.16f),
            borderColor = CineArkPrimary.copy(alpha = 0.38f),
        )
        probe.identityMismatch -> CinemaStatusPill(
            text = "身份不符",
            tint = CineArkErrorSoft,
            containerColor = CineArkError.copy(alpha = 0.16f),
            borderColor = CineArkError.copy(alpha = 0.38f),
        )
        !probe.reachable -> CinemaStatusPill(
            text = "不可达",
            tint = CineArkErrorSoft,
            containerColor = CineArkError.copy(alpha = 0.16f),
            borderColor = CineArkError.copy(alpha = 0.38f),
        )
        latency != null -> {
            val fast = latency < 100L
            val accent = if (fast) CineArkSuccess else CineArkPrimary
            val tint = if (fast) CineArkSuccessSoft else CineArkGoldLight
            CinemaStatusPill(
                text = "$latency ms",
                tint = tint,
                containerColor = accent.copy(alpha = 0.16f),
                borderColor = accent.copy(alpha = 0.38f),
            )
        }
        else -> CinemaStatusPill(
            text = "可用",
            tint = CineArkSuccessSoft,
            containerColor = CineArkSuccess.copy(alpha = 0.16f),
            borderColor = CineArkSuccess.copy(alpha = 0.38f),
        )
    }
}

@Composable
internal fun RouteActionMenuRow(
    icon: ImageVector?,
    label: String,
    danger: Boolean = false,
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
            .height(46.dp)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(RouteActionRowShape)
            .then(
                when {
                    focused -> Modifier.background(ArkFocusBg, RouteActionRowShape)
                    danger -> Modifier
                        .background(CinemaGlassDangerBrush, RouteActionRowShape)
                        .border(1.dp, CinemaGlassDangerBorder, RouteActionRowShape)
                    else -> Modifier
                        .background(CineArkGlassHighlight, RouteActionRowShape)
                        .border(1.dp, CineArkGlassBorder, RouteActionRowShape)
                },
            )
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .arkInteractive(onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = when {
                    focused -> ArkFocusText
                    danger -> CineArkErrorSoft
                    else -> ArkTextPrimary
                },
                modifier = Modifier.size(18.dp),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = if (focused || danger) FontWeight.SemiBold else FontWeight.Medium,
            color = when {
                focused -> ArkFocusText
                danger -> CineArkErrorSoft
                else -> ArkTextPrimary
            },
        )
    }
}
