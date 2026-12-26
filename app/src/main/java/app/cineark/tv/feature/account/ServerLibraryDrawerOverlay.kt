package app.cineark.tv.feature.account

import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassFillStrong
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkScrimMedium
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.feature.server.MediaServer
import kotlinx.coroutines.delay
import kotlinx.coroutines.yield
import app.cineark.tv.core.ui.theme.CineArkGoldBrush

// —— 统一左侧滑出「服务器与媒体库」抽屉（TV 与手机统一从屏幕左侧滑入）——

internal val DrawerTvPanelShape = RoundedCornerShape(20.dp)
internal val DrawerMobilePanelShape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp)
internal val DrawerServerCardShape = RoundedCornerShape(14.dp)
internal val DrawerServerHeaderShape = RoundedCornerShape(10.dp)
internal val DrawerTogglePillShape = RoundedCornerShape(9.dp)
internal val DrawerRouteChipShape = RoundedCornerShape(8.dp)
internal val DrawerLibraryCardShape = RoundedCornerShape(10.dp)
internal val DrawerFooterButtonShape = RoundedCornerShape(11.dp)
internal val DrawerLibraryCardScrim = Brush.verticalGradient(
    colorStops = arrayOf(
        0.0f to Color.Transparent,
        0.42f to CineArkBg.copy(alpha = 0.20f),
        1.0f to CineArkBg.copy(alpha = 0.88f),
    ),
)

internal const val DRAWER_MAX_INLINE_LIBRARIES = 6
internal const val DRAWER_OVERFLOW_LEADING_LIBRARIES = 5

/** 抽屉中单个服务器的媒体库目录状态快照。 */
@Immutable
data class DrawerServerLibraries(
    val views: List<MediaLibraryView> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
)

internal data class DrawerRouteChoice(
    val label: String,
    val routeUrl: String?,
    val active: Boolean,
)

/** 解析服务器可切换的线路集合（仅当总可用线路数 > 1 时返回非空列表）。 */
internal fun resolveDrawerRouteChoices(server: MediaServer): List<DrawerRouteChoice> {
    if (server.routes.isEmpty()) return emptyList()
    val defaultUrl = server.defaultBaseUrl.ifBlank { server.baseUrl }.trim().trimEnd('/')
    val normalizedSelected = server.selectedRouteUrl?.trim()?.trimEnd('/')
    val activeDefault = normalizedSelected.isNullOrBlank()
    val choices = mutableListOf<DrawerRouteChoice>()
    val hasDefaultInList = server.routes.any {
        it.url.trim().trimEnd('/').equals(defaultUrl, ignoreCase = true)
    }
    if (!hasDefaultInList) {
        choices += DrawerRouteChoice(
            label = "默认",
            routeUrl = null,
            active = activeDefault,
        )
    }
    server.routes.forEach { route ->
        val normalizedRouteUrl = route.url.trim().trimEnd('/')
        val matchesDefault = normalizedRouteUrl.equals(defaultUrl, ignoreCase = true)
        val isSelected = if (hasDefaultInList && activeDefault) {
            matchesDefault
        } else {
            !activeDefault && normalizedSelected.equals(normalizedRouteUrl, ignoreCase = true)
        }
        choices += DrawerRouteChoice(
            label = route.name.ifBlank { route.url },
            routeUrl = if (hasDefaultInList && matchesDefault) null else route.url,
            active = isSelected,
        )
    }
    return if (choices.size > 1) choices else emptyList()
}

internal sealed interface DrawerLibrarySlot {
    data class ViewCard(val view: MediaLibraryView) : DrawerLibrarySlot
    data class MoreCard(val remainingCount: Int, val totalCount: Int) : DrawerLibrarySlot
}

/**
 * 统一左侧滑出「服务器与媒体库」抽屉（TV 与手机统一从屏幕左侧滑入，无彩点、无跨服搜索开关）：
 * - 顶栏：「服务器与媒体库」+ 关闭按钮；
 * - 服务器列表：活跃服务器暖金玻璃高亮；多线路活跃服内联展示线路切换胶囊；右侧「媒体库 ▾/▴」默认折叠，点击展开 2 列 2:1 服务器原图目录卡（最多 3 行 6 张，超出显示前 5 张 + 第 6 张「其余 N 个 ›」跳转全屏网格）；
 * - 底栏：「+ 添加服务器」与「管理全部账号」。
 */
@Composable
fun ServerLibraryDrawerOverlay(
    visible: Boolean,
    servers: List<MediaServer>,
    activeServerId: String?,
    librariesForServer: (serverId: String) -> DrawerServerLibraries,
    onSelectServer: (MediaServer) -> Unit,
    onSelectRoute: (serverId: String, routeUrl: String?) -> Unit,
    onOpenLibraryView: (MediaServer, MediaLibraryView) -> Unit,
    onOpenAllLibraries: (MediaServer) -> Unit,
    onRetryServerLibraries: (serverId: String) -> Unit,
    onAddServer: () -> Unit,
    onManageAccounts: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ArkBackHandler(enabled = visible, onBack = onDismiss)

    Box(modifier = modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(durationMillis = 180)),
            exit = fadeOut(tween(durationMillis = 150)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(CineArkScrimMedium)
                    .pointerInput(onDismiss) {
                        detectTapGestures { onDismiss() }
                    },
            )
        }

        AnimatedVisibility(
            visible = visible,
            modifier = Modifier.align(Alignment.CenterStart),
            enter = slideInHorizontally(
                animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
            ) { -it } + fadeIn(tween(durationMillis = 180)),
            exit = slideOutHorizontally(
                animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
            ) { -it } + fadeOut(tween(durationMillis = 140)),
        ) {
            ServerLibraryDrawerPanel(
                visible = visible,
                servers = servers,
                activeServerId = activeServerId,
                librariesForServer = librariesForServer,
                onSelectServer = onSelectServer,
                onSelectRoute = onSelectRoute,
                onOpenLibraryView = onOpenLibraryView,
                onOpenAllLibraries = onOpenAllLibraries,
                onRetryServerLibraries = onRetryServerLibraries,
                onAddServer = onAddServer,
                onManageAccounts = onManageAccounts,
                onDismiss = onDismiss,
            )
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun ServerLibraryDrawerPanel(
    visible: Boolean,
    servers: List<MediaServer>,
    activeServerId: String?,
    librariesForServer: (serverId: String) -> DrawerServerLibraries,
    onSelectServer: (MediaServer) -> Unit,
    onSelectRoute: (serverId: String, routeUrl: String?) -> Unit,
    onOpenLibraryView: (MediaServer, MediaLibraryView) -> Unit,
    onOpenAllLibraries: (MediaServer) -> Unit,
    onRetryServerLibraries: (serverId: String) -> Unit,
    onAddServer: () -> Unit,
    onManageAccounts: () -> Unit,
    onDismiss: () -> Unit,
) {
    val profile = LocalArkUiProfile.current
    val isMobile = profile.isMobileLayout
    var expandedServerIds by remember { mutableStateOf(emptySet<String>()) }
    var panelHasFocus by remember { mutableStateOf(false) }
    val firstServerFocus = remember { FocusRequester() }
    val activeServerFocus = remember { FocusRequester() }
    val closeBtnFocus = remember { FocusRequester() }
    val focusTargetServerId = servers.firstOrNull { it.id == activeServerId }?.id
        ?: servers.firstOrNull()?.id
    val initialServerFocus = if (focusTargetServerId != null && focusTargetServerId == servers.firstOrNull()?.id) {
        firstServerFocus
    } else {
        activeServerFocus
    }
    LaunchedEffect(visible) {
        if (visible) {
            expandedServerIds = emptySet()
        }
    }
    LaunchedEffect(visible, profile.isTv, servers.isNotEmpty(), focusTargetServerId) {
        if (!visible || !profile.isTv) return@LaunchedEffect
        if (servers.isEmpty()) {
            yield()
            runCatching { closeBtnFocus.requestFocus() }
            return@LaunchedEffect
        }
        for (attempt in 0 until 8) {
            yield()
            runCatching { initialServerFocus.requestFocus() }
            yield()
            if (panelHasFocus) return@LaunchedEffect
            if (initialServerFocus !== firstServerFocus) {
                runCatching { firstServerFocus.requestFocus() }
                yield()
                if (panelHasFocus) return@LaunchedEffect
            }
            delay(20)
        }
        if (!panelHasFocus) {
            runCatching { closeBtnFocus.requestFocus() }
        }
    }

    val panelShape = if (isMobile) DrawerMobilePanelShape else DrawerTvPanelShape
    val compactTopSafe = rememberCompactTopSafePadding(extra = 6.dp)
    val panelModifier = if (isMobile) {
        Modifier
            .fillMaxHeight()
            .fillMaxWidth(0.84f)
            .widthIn(min = 290.dp, max = 380.dp)
            .clip(panelShape)
            .background(CineArkGlassFillStrong, panelShape)
            .border(1.dp, CineArkGlassBorder, panelShape)
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Start))
            .navigationBarsPadding()
            .padding(top = compactTopSafe)
    } else {
        Modifier
            .fillMaxHeight()
            .padding(start = 18.dp, top = 18.dp, bottom = 18.dp)
            .width(384.dp)
            .clip(panelShape)
            .background(CineArkGlassFillStrong, panelShape)
            .border(1.dp, CineArkGlassBorder, panelShape)
    }

    Column(
        modifier = panelModifier
            .pointerInput(Unit) { detectTapGestures {} }
            .onFocusChanged { panelHasFocus = it.hasFocus }
            .focusProperties {
                enter = { if (visible) FocusRequester.Default else FocusRequester.Cancel }
                exit = { if (visible) FocusRequester.Cancel else FocusRequester.Default }
            }
            .focusGroup(),
    ) {
        // 抽屉顶栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "服务器与媒体库",
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp),
                fontWeight = FontWeight.SemiBold,
                color = ArkTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            DrawerCloseIconButton(
                onClick = onDismiss,
                focusRequester = closeBtnFocus,
                downFocusRequester = if (servers.isNotEmpty()) firstServerFocus else null,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(CineArkGlassBorder.copy(alpha = 0.55f)),
        )

        // 服务器卡片列表
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (servers.isEmpty()) {
                item(key = "drawer-empty-servers") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "暂无已添加的服务器",
                            style = MaterialTheme.typography.bodyMedium,
                            color = ArkTextSecondary,
                        )
                    }
                }
            } else {
                itemsIndexed(servers, key = { _, srv -> srv.id }) { idx, server ->
                    val isActive = server.id == activeServerId
                    val isExpanded = server.id in expandedServerIds
                    val libState = librariesForServer(server.id)
                    val rowRequester = when {
                        idx == 0 -> firstServerFocus
                        server.id == focusTargetServerId -> activeServerFocus
                        else -> null
                    }
                    DrawerServerCard(
                        server = server,
                        isActive = isActive,
                        isExpanded = isExpanded,
                        libraries = libState,
                        headerFocusRequester = rowRequester,
                        headerUpFocusRequester = if (idx == 0) closeBtnFocus else null,
                        onSelectServer = { onSelectServer(server) },
                        onToggleExpanded = {
                            expandedServerIds = if (isExpanded) {
                                expandedServerIds - server.id
                            } else {
                                expandedServerIds + server.id
                            }
                        },
                        onSelectRoute = { routeUrl -> onSelectRoute(server.id, routeUrl) },
                        onOpenLibraryView = { view -> onOpenLibraryView(server, view) },
                        onOpenAllLibraries = { onOpenAllLibraries(server) },
                        onRetryLibraries = { onRetryServerLibraries(server.id) },
                    )
                }
            }
        }

        // 底栏双按钮：+ 添加服务器 / 管理全部账号
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(CineArkGlassBorder.copy(alpha = 0.55f)),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            DrawerFooterButton(
                text = "+ 添加服务器",
                blockLeft = true,
                blockRight = false,
                onClick = onAddServer,
                modifier = Modifier.weight(1f),
            )
            DrawerFooterButton(
                text = "管理全部账号",
                blockLeft = false,
                blockRight = true,
                onClick = onManageAccounts,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun DrawerCloseIconButton(
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null,
    downFocusRequester: FocusRequester? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.07f else 1f,
        animationSpec = FocusScaleSpec,
        label = "drawerCloseScale",
    )
    Box(
        modifier = Modifier
            .size(34.dp)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .focusProperties {
                up = FocusRequester.Cancel
                left = FocusRequester.Cancel
                right = FocusRequester.Cancel
                if (downFocusRequester != null) down = downFocusRequester
            }
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clip(CircleShape)
            .then(
                if (focused) {
                    Modifier
                        .background(CineArkGoldBrush, CircleShape)
                        .border(1.dp, CineArkGoldLight, CircleShape)
                } else {
                    Modifier
                        .background(CineArkGlassHighlight, CircleShape)
                        .border(1.dp, CineArkGlassBorder, CircleShape)
                },
            )
            .arkInteractive(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Filled.Close,
            contentDescription = "关闭",
            tint = if (focused) ArkFocusText else ArkTextPrimary,
            modifier = Modifier.size(18.dp),
        )
    }
}

