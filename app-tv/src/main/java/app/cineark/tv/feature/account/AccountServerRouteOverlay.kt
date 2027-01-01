package app.cineark.tv.feature.account

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Speed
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
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.cineark.tv.core.auth.model.ServerRoute
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.theme.ArkFocusSubText
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkError
import app.cineark.tv.core.ui.theme.CineArkErrorSoft
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.CineArkSuccess
import app.cineark.tv.core.ui.theme.CineArkSuccessSoft
import app.cineark.tv.core.ui.theme.CinemaAmbientBackdrop
import app.cineark.tv.core.ui.theme.CinemaDangerFocusBg
import app.cineark.tv.core.ui.theme.CinemaDangerFocusBorder
import app.cineark.tv.core.ui.theme.CinemaErrorBanner
import app.cineark.tv.core.ui.theme.CinemaGlassCard
import app.cineark.tv.core.ui.theme.CinemaGlassDangerBorder
import app.cineark.tv.core.ui.theme.CinemaGlassDangerBrush
import app.cineark.tv.core.ui.theme.CinemaGlassPanelBrush
import app.cineark.tv.core.ui.theme.CinemaModalBackdropScrim
import app.cineark.tv.core.ui.theme.CinemaWarmText
import app.cineark.tv.core.ui.theme.CinemaGlassWarmBorder
import app.cineark.tv.core.ui.theme.CinemaGlassWarmBrush
import app.cineark.tv.core.ui.theme.CinemaIconBadge
import app.cineark.tv.core.ui.theme.CinemaRowShape
import app.cineark.tv.core.ui.theme.CinemaStatusPill
import app.cineark.tv.core.ui.theme.GlobalHintText
import app.cineark.tv.core.ui.theme.TvCinemaFocusBorder
import app.cineark.tv.core.ui.theme.TvCinemaFocusGlassBrush
import app.cineark.tv.core.ui.theme.TvCinemaFocusScaleSpec
import app.cineark.tv.core.ui.theme.TvCinemaSecondaryButton
import app.cineark.tv.core.ui.theme.TvHintSafeBottomPadding
import app.cineark.tv.core.ui.theme.TvHintSafeEndPadding
import app.cineark.tv.core.ui.theme.FocusAttachmentCounter
import app.cineark.tv.core.ui.theme.TrackedFocusRequester
import app.cineark.tv.core.ui.theme.rememberOverlayReturnFocusGate
import app.cineark.tv.core.ui.theme.rememberTrackedFocusRequester
import app.cineark.tv.core.ui.theme.trackFocusAttachment
import app.cineark.tv.core.ui.theme.trackedFocusRequester
import app.cineark.tv.core.ui.theme.tvClickable
import app.cineark.tv.feature.server.RouteProbeResult
import app.cineark.tv.feature.server.ServerRepository
import app.cineark.tv.feature.state.PendingRouteConfirmation
import app.cineark.tv.feature.state.PendingRouteConfirmationKind

/**
 * TV 服务器多线路管理浮层（影院毛玻璃版）：
 * - 左栏：暖金账号身份展示台；
 * - 右栏：顶栏「服务器线路」+「一键测速」按钮、通透亮暖高亮的线路卡片列表（长按弹出编辑/删除）与「添加线路」按钮；
 * - 已按策略移除明文 HTTP 开关与冗余返回箭头（由物理返回键关闭）。
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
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
    pendingRouteConfirmation: PendingRouteConfirmation? = null,
    onConfirmPendingRoute: () -> Unit = {},
    onDismissPendingRouteConfirmation: () -> Unit = {},
) {
    var editingRoute by remember { mutableStateOf<ServerRoute?>(null) }
    var showAddRoute by remember { mutableStateOf(false) }
    var actionRouteTarget by remember { mutableStateOf<ServerRoute?>(null) }
    val activePending = pendingRouteConfirmation?.takeIf { it.serverId == account.id }
    val hasSubDialog = actionRouteTarget != null || activePending != null
    val hasAddOrEditOverlay = showAddRoute || editingRoute != null
    val hasAnySubOverlay = hasSubDialog || hasAddOrEditOverlay
    val profile = LocalArkUiProfile.current
    val firstFocus = rememberTrackedFocusRequester()
    val routeReturnFocus = rememberTrackedFocusRequester()
    val addRouteFocus = rememberTrackedFocusRequester()
    var lastActionRouteId by remember { mutableStateOf<String?>(null) }
    var pendingDeletedRouteId by remember { mutableStateOf<String?>(null) }
    var hadActionDialog by remember { mutableStateOf(false) }
    var hadPendingDialog by remember { mutableStateOf(false) }
    var returnToAddButton by remember { mutableStateOf(false) }
    var hadSubOverlay by remember { mutableStateOf(false) }
    var overlayHasFocus by remember { mutableStateOf(false) }
    val latestOverlayHasFocus by rememberUpdatedState(overlayHasFocus)
    val actionReturnGate = rememberOverlayReturnFocusGate(isOverlayOpen = hasAnySubOverlay) {
        when {
            activePending != null || hadPendingDialog -> firstFocus
            returnToAddButton -> addRouteFocus
            else -> {
                val targetId = lastActionRouteId
                val isDeletingTarget = targetId != null && targetId == pendingDeletedRouteId
                if (targetId != null && !isDeletingTarget && account.routes.any { it.id == targetId }) {
                    routeReturnFocus
                } else {
                    firstFocus
                }
            }
        }
    }

    ArkBackHandler(enabled = activePending != null) { onDismissPendingRouteConfirmation() }
    ArkBackHandler(enabled = activePending == null && actionRouteTarget != null) { actionRouteTarget = null }
    ArkBackHandler(enabled = activePending == null && actionRouteTarget == null && hasAddOrEditOverlay) {
        returnToAddButton = showAddRoute
        lastActionRouteId = editingRoute?.id
        showAddRoute = false
        editingRoute = null
    }

    LaunchedEffect(profile.isTv) {
        if (!profile.isTv) return@LaunchedEffect
        for (attempt in 0 until 10) {
            withFrameNanos { }
            if (latestOverlayHasFocus) break
            if (runCatching { firstFocus.requester.requestFocus() }.isSuccess) {
                withFrameNanos { }
                if (latestOverlayHasFocus) break
            }
        }
    }
    LaunchedEffect(hasAddOrEditOverlay, hasAnySubOverlay, profile.isTv) {
        if (hasAddOrEditOverlay) {
            hadSubOverlay = true
        } else if (hadSubOverlay && hasAnySubOverlay) {
            // 切换到二次确认弹窗等其它子浮层：交接门控，不提前解防也不抢焦。
            hadSubOverlay = false
            returnToAddButton = false
        } else if (hadSubOverlay && profile.isTv) {
            val returnEpoch = actionReturnGate.currentEpoch()
            try {
                val toAddButton = returnToAddButton
                val req = when {
                    toAddButton -> addRouteFocus.requester
                    lastActionRouteId != null && account.routes.any { it.id == lastActionRouteId } -> routeReturnFocus.requester
                    else -> firstFocus.requester
                }
                withFrameNanos { }
                if (!latestOverlayHasFocus) {
                    var landed = false
                    for (attempt in 0 until 10) {
                        if (runCatching { req.requestFocus() }.isSuccess) {
                            withFrameNanos { }
                            if (latestOverlayHasFocus) {
                                landed = true
                                break
                            }
                        }
                        withFrameNanos { }
                    }
                    if (!landed && req !== firstFocus.requester) {
                        actionReturnGate.disarmReturn(returnEpoch)
                        runCatching { firstFocus.requester.requestFocus() }
                    }
                }
                hadSubOverlay = false
                returnToAddButton = false
            } finally {
                actionReturnGate.disarmReturn(returnEpoch)
            }
        }
    }
    LaunchedEffect(actionRouteTarget, hasAnySubOverlay, account.routes.size) {
        if (actionRouteTarget != null) {
            hadActionDialog = true
            lastActionRouteId = actionRouteTarget?.id
        } else if (hadActionDialog && hasAnySubOverlay) {
            // 例如点击「编辑」直接打开编辑浮层：保持 actionReturnGate 武装，等待编辑浮层关闭时统一回焦。
            hadActionDialog = false
        } else if (hadActionDialog) {
            val returnEpoch = actionReturnGate.currentEpoch()
            try {
                val targetId = lastActionRouteId
                val isDeletingTarget = targetId != null && targetId == pendingDeletedRouteId
                if (isDeletingTarget && account.routes.any { it.id == targetId }) {
                    // 等待删除回调移除线路；若删除失败或超时（2.5s），主动解防门控并恢复焦点，杜绝永久卡死。
                    kotlinx.coroutines.delay(2_500L)
                }
                val stillExists = targetId != null && account.routes.any { it.id == targetId }
                val useRouteReq = stillExists && !isDeletingTarget
                val req = if (useRouteReq) routeReturnFocus.requester else firstFocus.requester
                var restored = false
                for (attempt in 0 until 12) {
                    withFrameNanos { }
                    if (runCatching { req.requestFocus() }.isSuccess) {
                        withFrameNanos { }
                        if (latestOverlayHasFocus) {
                            restored = true
                            break
                        }
                    }
                }
                if (!restored && useRouteReq) {
                    actionReturnGate.disarmReturn(returnEpoch)
                    runCatching { firstFocus.requester.requestFocus() }
                }
                hadActionDialog = false
                pendingDeletedRouteId = null
            } finally {
                actionReturnGate.disarmReturn(returnEpoch)
            }
        }
    }
    LaunchedEffect(activePending) {
        if (activePending != null) {
            hadPendingDialog = true
        } else if (hadPendingDialog) {
            val returnEpoch = actionReturnGate.currentEpoch()
            try {
                for (attempt in 0 until 10) {
                    withFrameNanos { }
                    if (runCatching { firstFocus.requester.requestFocus() }.isSuccess) {
                        withFrameNanos { }
                        if (latestOverlayHasFocus) break
                    }
                }
                hadPendingDialog = false
            } finally {
                actionReturnGate.disarmReturn(returnEpoch)
            }
        }
    }
    val activeDefault = account.selectedRouteUrl.isNullOrBlank()
    val defaultUrlDisplay = account.defaultBaseUrl.ifBlank { account.baseUrl }

    Box(modifier = modifier.fillMaxSize()) {
        CinemaAmbientBackdrop()
        Row(
            modifier = Modifier
                .fillMaxSize()
                .onFocusChanged { overlayHasFocus = it.hasFocus }
                .focusProperties {
                    enter = {
                        val gateTarget = actionReturnGate.resolveEnter(hasAnySubOverlay)
                        if (gateTarget != FocusRequester.Default) {
                            gateTarget
                        } else if (!overlayHasFocus && firstFocus.isAttached) {
                            firstFocus.requester
                        } else {
                            FocusRequester.Default
                        }
                    }
                    exit = { if (hasAnySubOverlay) FocusRequester.Default else FocusRequester.Cancel }
                }
                .focusGroup()
                .padding(start = 68.dp, end = 68.dp, top = 34.dp, bottom = 64.dp),
            horizontalArrangement = Arrangement.spacedBy(52.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AccountAvatarStage(account = account)
            Column(
                modifier = Modifier
                    .width(460.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "服务器线路",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = ArkTextPrimary,
                        )
                        Text(
                            text = "按确定切换线路，长按可编辑或删除",
                            style = MaterialTheme.typography.bodySmall,
                            color = ArkTextSecondary,
                        )
                    }
                    TvCinemaSecondaryButton(
                        text = if (routeTesting) "测速中…" else "一键测速",
                        leadingIcon = Icons.Rounded.Speed,
                        loading = routeTesting,
                        enabled = true,
                        height = 40.dp,
                        onClick = { if (!routeTesting) onTestRoutes() },
                    )
                }

                if (!routeError.isNullOrBlank()) {
                    CinemaErrorBanner(text = routeError)
                }

                CinemaGlassCard(
                    contentPadding = PaddingValues(14.dp),
                    verticalSpacing = 8.dp,
                ) {
                    val defNormKey = ServerRepository.normalizeRouteUrl(defaultUrlDisplay).lowercase()
                    val defProbe = routeProbeResults[defNormKey]
                    TvRouteItemRow(
                        name = "默认线路",
                        url = defaultUrlDisplay,
                        active = activeDefault,
                        isDefault = true,
                        probeResult = defProbe,
                        testing = routeTesting,
                        focusRequester = firstFocus,
                        onClick = { onSelectRoute(null) },
                    )
                    account.routes.forEach { route ->
                        val isSelected = !activeDefault &&
                            account.selectedRouteUrl.equals(route.url, ignoreCase = true)
                        val routeKey = ServerRepository.normalizeRouteUrl(route.url).lowercase()
                        val probe = routeProbeResults[routeKey]
                        TvRouteItemRow(
                            name = route.name,
                            url = route.url,
                            active = isSelected,
                            isDefault = false,
                            probeResult = probe,
                            testing = routeTesting,
                            focusRequester = if (route.id == lastActionRouteId) routeReturnFocus else null,
                            onClick = { onSelectRoute(route.url) },
                            onLongClick = {
                                returnToAddButton = false
                                lastActionRouteId = route.id
                                actionRouteTarget = route
                            },
                        )
                    }
                }

                TvCinemaSecondaryButton(
                    text = "添加线路",
                    leadingIcon = Icons.Filled.Add,
                    warm = true,
                    height = 44.dp,
                    onClick = {
                        returnToAddButton = true
                        showAddRoute = true
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .trackedFocusRequester(addRouteFocus),
                )
            }
        }
        GlobalHintText(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = TvHintSafeEndPadding, bottom = TvHintSafeBottomPadding),
            text = "确定切换 · 长按管理线路 · 返回关闭",
        )

        // 长按自定义线路子菜单（编辑 / 删除）
        val targetRoute = actionRouteTarget
        if (targetRoute != null) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(CinemaModalBackdropScrim)
                    .focusProperties { exit = { FocusRequester.Cancel } }
                    .focusGroup(),
                contentAlignment = Alignment.Center,
            ) {
                val editFocus = remember { FocusRequester() }
                LaunchedEffect(targetRoute.id, profile.isTv) {
                    if (!profile.isTv) return@LaunchedEffect
                    for (attempt in 0 until 8) {
                        withFrameNanos { }
                        if (runCatching { editFocus.requestFocus() }.isSuccess) break
                    }
                }
                Column(
                    Modifier
                        .width(340.dp)
                        .clip(RouteDialogShape)
                        .background(CinemaGlassPanelBrush, RouteDialogShape)
                        .border(1.dp, CineArkGlassBorder, RouteDialogShape)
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
                        focusRequester = editFocus,
                        onClick = {
                            returnToAddButton = false
                            lastActionRouteId = targetRoute.id
                            actionRouteTarget = null
                            editingRoute = targetRoute
                        },
                    )
                    RouteActionMenuRow(
                        icon = Icons.Filled.DeleteOutline,
                        label = "删除",
                        danger = true,
                        onClick = {
                            pendingDeletedRouteId = targetRoute.id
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

        // 未通过服务器身份核验的线路二次确认弹窗（支持遥控器焦点）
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
            val cancelFocus = rememberTrackedFocusRequester()
            var pendingDialogHasFocus by remember { mutableStateOf(false) }
            Box(
                Modifier
                    .fillMaxSize()
                    .background(CinemaModalBackdropScrim)
                    .onFocusChanged { pendingDialogHasFocus = it.hasFocus }
                    .focusProperties {
                        enter = {
                            if (profile.isTv && !pendingDialogHasFocus && cancelFocus.isAttached) {
                                cancelFocus.requester
                            } else {
                                FocusRequester.Default
                            }
                        }
                        exit = { FocusRequester.Cancel }
                    }
                    .focusGroup(),
                contentAlignment = Alignment.Center,
            ) {
                LaunchedEffect(activePending.routeUrl, profile.isTv) {
                    if (!profile.isTv) return@LaunchedEffect
                    for (attempt in 0 until 8) {
                        withFrameNanos { }
                        if (pendingDialogHasFocus) break
                        if (runCatching { cancelFocus.requester.requestFocus() }.isSuccess) break
                    }
                }
                Column(
                    Modifier
                        .width(420.dp)
                        .clip(RouteDialogShape)
                        .background(CinemaGlassPanelBrush, RouteDialogShape)
                        .border(1.dp, CineArkGlassBorder, RouteDialogShape)
                        .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = actionTitle,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = ArkTextPrimary,
                    )
                    Text(
                        text = activePending.routeUrl,
                        style = MaterialTheme.typography.bodyMedium,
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
                    Spacer(Modifier.height(4.dp))
                    RouteActionMenuRow(
                        icon = null,
                        label = "确认并保存",
                        onClick = onConfirmPendingRoute,
                    )
                    RouteActionMenuRow(
                        icon = null,
                        label = "取消",
                        focusRequester = cancelFocus.requester,
                        focusAttachment = cancelFocus.attachment,
                        onClick = onDismissPendingRouteConfirmation,
                    )
                }
            }
        }

        if (hasAddOrEditOverlay) {
            val target = editingRoute
            AccountAddRouteOverlay(
                initialName = target?.name.orEmpty(),
                initialUrl = target?.url.orEmpty(),
                isEdit = target != null,
                onSubmit = { name, url ->
                    if (target != null) {
                        lastActionRouteId = target.id
                        returnToAddButton = false
                        onUpdateRoute(target.id, name, url)
                    } else {
                        returnToAddButton = true
                        onAddRoute(name, url)
                    }
                    showAddRoute = false
                    editingRoute = null
                },
                onCancel = {
                    returnToAddButton = showAddRoute
                    lastActionRouteId = target?.id
                    showAddRoute = false
                    editingRoute = null
                },
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(20f),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TvRouteItemRow(
    name: String,
    url: String,
    active: Boolean,
    isDefault: Boolean,
    probeResult: RouteProbeResult?,
    testing: Boolean,
    focusRequester: TrackedFocusRequester?,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.02f else 1f,
        animationSpec = TvCinemaFocusScaleSpec,
        label = "tvRouteItemScale",
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .then(
                when {
                    focused -> Modifier
                        .background(TvCinemaFocusGlassBrush, CinemaRowShape)
                        .border(2.dp, TvCinemaFocusBorder, CinemaRowShape)
                    active -> Modifier
                        .background(CinemaGlassWarmBrush, CinemaRowShape)
                        .border(1.dp, CinemaGlassWarmBorder, CinemaRowShape)
                    else -> Modifier
                        .background(Color.White.copy(alpha = 0.03f), CinemaRowShape)
                },
            )
            .trackedFocusRequester(focusRequester)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .tvClickable(
                onClick = onClick,
                onLongClick = onLongClick,
                onLongClickLabel = if (onLongClick != null) "线路操作" else null,
            )
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CinemaIconBadge(
            icon = if (isDefault) Icons.Rounded.Dns else Icons.Rounded.Router,
            tint = if (active || focused) CineArkGoldLight else ArkTextSecondary,
            containerColor = (if (active || focused) CineArkGoldLight else Color.White).copy(alpha = if (focused) 0.20f else 0.14f),
            borderColor = if (active || focused) CineArkGoldLight.copy(alpha = if (focused) 0.48f else 0.34f) else CineArkGlassBorder,
            size = 34.dp,
            iconSize = 18.dp,
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp),
                    fontWeight = if (active || focused) FontWeight.Bold else FontWeight.SemiBold,
                    color = when {
                        focused -> ArkFocusText
                        active -> CinemaWarmText
                        else -> ArkTextPrimary
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (active) {
                    CinemaStatusPill(
                        text = "当前",
                        tint = CineArkGoldLight,
                        containerColor = CineArkPrimary.copy(alpha = 0.22f),
                        borderColor = CineArkGoldLight.copy(alpha = 0.50f),
                    )
                }
            }
            Text(
                text = url,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                color = if (focused) ArkFocusSubText else ArkTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        TvRouteLatencyPill(
            probe = probeResult,
            testing = testing,
        )
    }
}

@Composable
private fun TvRouteLatencyPill(
    probe: RouteProbeResult?,
    testing: Boolean,
) {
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
            val (accent, tint) = when {
                latency < 100L -> CineArkSuccess to CineArkSuccessSoft
                latency <= 300L -> CineArkPrimary to CineArkGoldLight
                else -> CineArkError to CineArkErrorSoft
            }
            CinemaStatusPill(
                text = "$latency ms",
                tint = tint,
                containerColor = accent.copy(alpha = 0.16f),
                borderColor = accent.copy(alpha = 0.42f),
            )
        }
        else -> CinemaStatusPill(
            text = "可用",
            tint = CineArkSuccessSoft,
            containerColor = CineArkSuccess.copy(alpha = 0.16f),
            borderColor = CineArkSuccess.copy(alpha = 0.42f),
        )
    }
}

@Composable
internal fun RouteActionMenuRow(
    icon: ImageVector?,
    label: String,
    danger: Boolean = false,
    focusRequester: FocusRequester? = null,
    focusAttachment: FocusAttachmentCounter? = null,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.025f else 1f,
        animationSpec = TvCinemaFocusScaleSpec,
        label = "routeActionScale",
    )
    Row(
        Modifier
            .fillMaxWidth()
            .height(46.dp)
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .then(
                when {
                    focused && danger -> Modifier
                        .background(CinemaDangerFocusBg, RouteActionRowShape)
                        .border(2.dp, CinemaDangerFocusBorder, RouteActionRowShape)
                    focused -> Modifier
                        .background(TvCinemaFocusGlassBrush, RouteActionRowShape)
                        .border(2.dp, TvCinemaFocusBorder, RouteActionRowShape)
                    danger -> Modifier
                        .background(CinemaGlassDangerBrush, RouteActionRowShape)
                        .border(1.dp, CinemaGlassDangerBorder, RouteActionRowShape)
                    else -> Modifier
                        .background(CineArkGlassHighlight, RouteActionRowShape)
                },
            )
            .then(if (focusAttachment != null) Modifier.trackFocusAttachment(focusAttachment) else Modifier)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = when {
                    focused && danger -> Color.White
                    focused -> CineArkGoldLight
                    danger -> CineArkError
                    else -> ArkTextPrimary
                },
                modifier = Modifier.size(19.dp),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            color = when {
                focused && danger -> Color.White
                focused -> ArkFocusText
                danger -> CineArkErrorSoft
                else -> ArkTextPrimary
            },
        )
    }
}
