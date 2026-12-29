package app.cineark.tv.feature.account

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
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
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkControlIdle
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassFill
import app.cineark.tv.core.ui.theme.CineArkGlassFillWarm
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.CineArkTextOnFocusMuted
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.core.ui.theme.CineArkGoldBrush

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun DrawerServerCard(
    server: MediaServer,
    isActive: Boolean,
    isExpanded: Boolean,
    libraries: DrawerServerLibraries,
    headerFocusRequester: FocusRequester?,
    headerUpFocusRequester: FocusRequester?,
    onSelectServer: () -> Unit,
    onToggleExpanded: () -> Unit,
    onSelectRoute: (routeUrl: String?) -> Unit,
    onOpenLibraryView: (MediaLibraryView) -> Unit,
    onOpenAllLibraries: () -> Unit,
    onRetryLibraries: () -> Unit,
    onManageLibraries: (() -> Unit)? = null,
) {
    val routeChoices = remember(server, isActive) {
        if (isActive) resolveDrawerRouteChoices(server) else emptyList()
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(DrawerServerCardShape)
            .background(if (isActive) CineArkGlassFillWarm else CineArkGlassFill, DrawerServerCardShape)
            .border(
                width = 1.dp,
                color = if (isActive) CineArkPrimary.copy(alpha = 0.55f) else CineArkGlassBorder.copy(alpha = 0.65f),
                shape = DrawerServerCardShape,
            )
            .padding(10.dp),
    ) {
        // 头部：服务器身份行（点击切服）+ 右侧「媒体库 ▾/▴」展开切换钮
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DrawerServerHeaderButton(
                server = server,
                isActive = isActive,
                focusRequester = headerFocusRequester,
                upFocusRequester = headerUpFocusRequester,
                onClick = onSelectServer,
                modifier = Modifier.weight(1f),
            )
            DrawerLibraryTogglePill(
                expanded = isExpanded,
                upFocusRequester = headerUpFocusRequester,
                onClick = onToggleExpanded,
            )
        }

        // 活跃服务器且配置多线路时：单行可横滚线路切换胶囊（首尾边界锁死，杜绝换行逃逸焦）
        if (routeChoices.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, start = 2.dp, end = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "线路",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    color = ArkTextSecondary,
                )
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    routeChoices.forEachIndexed { idx, choice ->
                        DrawerRouteChip(
                            label = choice.label,
                            active = choice.active,
                            blockLeft = idx == 0,
                            blockRight = idx == routeChoices.lastIndex,
                            onClick = { onSelectRoute(choice.routeUrl) },
                        )
                    }
                }
            }
        }

        // 展开后的媒体库 2 列 2:1 原图封面网格
        AnimatedVisibility(
            visible = isExpanded,
            enter = expandVertically(tween(180)) + fadeIn(tween(160)),
            exit = shrinkVertically(tween(150)) + fadeOut(tween(120)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when {
                    libraries.loading && libraries.views.isEmpty() -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(
                                color = CineArkPrimary,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "加载媒体库…",
                                style = MaterialTheme.typography.bodySmall,
                                color = ArkTextSecondary,
                            )
                        }
                    }
                    !libraries.error.isNullOrBlank() && libraries.views.isEmpty() -> {
                        DrawerLibraryRetryCard(onClick = onRetryLibraries)
                    }
                    libraries.views.isEmpty() -> {
                        val allHidden = libraries.rawTotalCount > 0
                        Text(
                            text = if (allHidden) "已隐藏全部 ${libraries.rawTotalCount} 个媒体库" else "暂无媒体库",
                            style = MaterialTheme.typography.bodySmall,
                            color = ArkTextSecondary,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                        )
                    }
                    else -> {
                        val slots = remember(libraries.views) {
                            if (libraries.views.size <= DRAWER_MAX_INLINE_LIBRARIES) {
                                libraries.views.map { DrawerLibrarySlot.ViewCard(it) }
                            } else {
                                val leading = libraries.views
                                    .take(DRAWER_OVERFLOW_LEADING_LIBRARIES)
                                    .map { DrawerLibrarySlot.ViewCard(it) }
                                val remaining = libraries.views.size - DRAWER_OVERFLOW_LEADING_LIBRARIES
                                leading + DrawerLibrarySlot.MoreCard(
                                    remainingCount = remaining,
                                    totalCount = libraries.views.size,
                                )
                            }
                        }
                        slots.chunked(2).forEach { rowSlots ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                rowSlots.forEachIndexed { colIdx, slot ->
                                    val isLeft = colIdx == 0
                                    val isRight = colIdx == 1 || rowSlots.size == 1
                                    when (slot) {
                                        is DrawerLibrarySlot.ViewCard -> DrawerLibraryCoverCard(
                                            view = slot.view,
                                            blockLeft = isLeft,
                                            blockRight = isRight,
                                            onClick = { onOpenLibraryView(slot.view) },
                                            modifier = Modifier.weight(1f),
                                        )
                                        is DrawerLibrarySlot.MoreCard -> DrawerMoreLibrariesCard(
                                            remainingCount = slot.remainingCount,
                                            totalCount = slot.totalCount,
                                            blockLeft = isLeft,
                                            blockRight = isRight,
                                            onClick = onOpenAllLibraries,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                                if (rowSlots.size == 1) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
                if (onManageLibraries != null && libraries.rawTotalCount > 0) {
                    val hiddenCount = (libraries.rawTotalCount - libraries.views.size).coerceAtLeast(0)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(DrawerRouteChipShape)
                            .background(CineArkGlassHighlight)
                            .border(1.dp, CineArkGlassBorder.copy(alpha = 0.7f), DrawerRouteChipShape)
                            .arkInteractive(onClick = onManageLibraries)
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "隐藏媒体库 / 栏目排序",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                            fontWeight = FontWeight.Medium,
                            color = ArkTextPrimary,
                        )
                        Text(
                            text = if (hiddenCount > 0) "已隐藏 $hiddenCount 个 ›" else "调整 ›",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            color = CineArkGoldLight,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun DrawerServerHeaderButton(
    server: MediaServer,
    isActive: Boolean,
    focusRequester: FocusRequester?,
    upFocusRequester: FocusRequester?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val displayName = server.name.trim().ifBlank { server.baseUrl }
    val subtitle = server.username?.trim()?.takeIf { it.isNotEmpty() && !it.equals(displayName, ignoreCase = true) }
    Row(
        modifier = modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .focusProperties {
                left = FocusRequester.Cancel
                if (upFocusRequester != null) up = upFocusRequester
            }
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clip(DrawerServerHeaderShape)
            .then(
                if (focused) {
                    Modifier
                        .background(CineArkGoldBrush, DrawerServerHeaderShape)
                        .border(1.dp, CineArkGoldLight, DrawerServerHeaderShape)
                } else {
                    Modifier
                },
            )
            .arkInteractive(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(CineArkControlIdle)
                .border(
                    width = 1.dp,
                    color = when {
                        focused -> CineArkBg.copy(alpha = 0.25f)
                        isActive -> CineArkPrimary.copy(alpha = 0.65f)
                        else -> CineArkGlassBorder
                    },
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            AccountAvatarCircleContent(
                avatarUrl = server.avatarUrl,
                avatarOverride = server.avatarOverride,
                fallbackInitial = (server.username ?: displayName).take(1).uppercase(),
                serverType = server.type,
                emojiSizeSp = 17,
                showBrandFallback = true,
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = displayName,
                style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                fontWeight = if (focused || isActive) FontWeight.Bold else FontWeight.SemiBold,
                color = when {
                    focused -> ArkFocusText
                    isActive -> CineArkGoldLight
                    else -> ArkTextPrimary
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                    color = if (focused) CineArkTextOnFocusMuted else ArkTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun DrawerLibraryTogglePill(
    expanded: Boolean,
    upFocusRequester: FocusRequester?,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .height(30.dp)
            .focusProperties {
                right = FocusRequester.Cancel
                if (upFocusRequester != null) up = upFocusRequester
            }
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clip(DrawerTogglePillShape)
            .then(
                when {
                    focused -> Modifier
                        .background(CineArkGoldBrush, DrawerTogglePillShape)
                        .border(1.dp, CineArkGoldLight, DrawerTogglePillShape)
                    expanded -> Modifier
                        .background(CineArkPrimary.copy(alpha = 0.16f), DrawerTogglePillShape)
                        .border(1.dp, CineArkPrimary.copy(alpha = 0.45f), DrawerTogglePillShape)
                    else -> Modifier
                        .background(CineArkGlassHighlight, DrawerTogglePillShape)
                        .border(1.dp, CineArkGlassBorder, DrawerTogglePillShape)
                },
            )
            .arkInteractive(onClick = onClick)
            .padding(start = 9.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = "媒体库",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
            fontWeight = if (focused || expanded) FontWeight.SemiBold else FontWeight.Medium,
            color = when {
                focused -> ArkFocusText
                expanded -> CineArkGoldLight
                else -> ArkTextSecondary
            },
            maxLines = 1,
        )
        Icon(
            imageVector = if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
            contentDescription = if (expanded) "收起媒体库" else "展开媒体库",
            tint = when {
                focused -> ArkFocusText
                expanded -> CineArkGoldLight
                else -> ArkTextSecondary
            },
            modifier = Modifier.size(15.dp),
        )
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun DrawerRouteChip(
    label: String,
    active: Boolean,
    blockLeft: Boolean,
    blockRight: Boolean,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.04f else 1f,
        animationSpec = FocusScaleSpec,
        label = "drawerRouteScale",
    )
    Box(
        modifier = Modifier
            .height(26.dp)
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .focusProperties {
                if (blockLeft) left = FocusRequester.Cancel
                if (blockRight) right = FocusRequester.Cancel
            }
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clip(DrawerRouteChipShape)
            .then(
                when {
                    focused -> Modifier
                        .background(CineArkGoldBrush, DrawerRouteChipShape)
                        .border(1.5.dp, CineArkGoldLight, DrawerRouteChipShape)
                    active -> Modifier
                        .background(CineArkGoldBrush, DrawerRouteChipShape)
                    else -> Modifier
                        .background(CineArkGlassHighlight, DrawerRouteChipShape)
                        .border(1.dp, CineArkGlassBorder, DrawerRouteChipShape)
                },
            )
            .arkInteractive(onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
            fontWeight = if (active || focused) FontWeight.Bold else FontWeight.Medium,
            color = if (active || focused) ArkFocusText else ArkTextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

