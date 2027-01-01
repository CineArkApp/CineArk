package app.cineark.tv.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassFill
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkTextBody
import kotlinx.coroutines.delay
import app.cineark.tv.core.ui.theme.CineArkBeamBrush
import app.cineark.tv.core.ui.theme.ResumePillShape
import app.cineark.tv.feature.state.DashboardTab

/**
 * CineArk TV 影院悬浮导航栏（Cinema Dock，共享于 Dashboard 与 SearchScreen）：
 * - 左翼：磨砂服务器身份卡（圆形头像 + 服务器名称，点击直达「谁在看」切服页）
 * - 中翼：绝对居中的悬浮磨砂 Ark Dock 3 键内容主舱（首页 / 影库 / 搜索）
 * - 右翼：极简设置方圆钮 + 细竖线 + 等宽 TV 实时时钟
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun DashboardTopBar(
    selectedTab: DashboardTab?,
    onTabSelected: (DashboardTab) -> Unit,
    onSearchClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onAccountClick: () -> Unit,
    modifier: Modifier = Modifier,
    searchSelected: Boolean = false,
    hubTargetTab: DashboardTab = DashboardTab.HISTORY,
    accountLabel: String? = null,
    accountAvatarUrl: String? = null,
    canFocus: Boolean = true,
    itemFocusRequesters: List<FocusRequester>? = null,
    onItemFocused: (Int) -> Unit = {},
    onFocusChanged: (Boolean) -> Unit = {},
) {
    val hubSelected = selectedTab != null && isDashboardHubTab(selectedTab)
    var focusedDockIdx by remember { mutableStateOf<Int?>(null) }
    val latestOnTabSelected by rememberUpdatedState(onTabSelected)

    LaunchedEffect(focusedDockIdx, canFocus, selectedTab, hubTargetTab) {
        if (!canFocus) return@LaunchedEffect
        val idx = focusedDockIdx ?: return@LaunchedEffect
        val needsSwitch = when (idx) {
            TOPBAR_IDX_HOME -> selectedTab != DashboardTab.HOME
            TOPBAR_IDX_HUB -> !hubSelected
            else -> false
        }
        if (!needsSwitch) return@LaunchedEffect
        delay(400L)
        when (idx) {
            TOPBAR_IDX_HOME -> latestOnTabSelected(DashboardTab.HOME)
            TOPBAR_IDX_HUB -> latestOnTabSelected(hubTargetTab)
        }
    }

    fun slotMod(idx: Int, prevIdx: Int?, nextIdx: Int?): Modifier {
        val selfReq = itemFocusRequesters?.getOrNull(idx)
        val prevReq = prevIdx?.let { itemFocusRequesters?.getOrNull(it) }
        val nextReq = nextIdx?.let { itemFocusRequesters?.getOrNull(it) }
        return Modifier
            .then(if (selfReq != null) Modifier.focusRequester(selfReq) else Modifier)
            .focusProperties {
                this.canFocus = canFocus
                left = prevReq ?: FocusRequester.Cancel
                right = nextReq ?: FocusRequester.Cancel
            }
            .onFocusChanged {
                if (it.isFocused) {
                    focusedDockIdx = idx
                    onItemFocused(idx)
                } else if (focusedDockIdx == idx) {
                    focusedDockIdx = null
                }
            }
    }

    Box(
        modifier = modifier
            .height(48.dp)
            .onFocusChanged {
                if (!it.hasFocus) {
                    focusedDockIdx = null
                }
                onFocusChanged(it.hasFocus)
            }
            .focusProperties {
                enter = { if (canFocus) FocusRequester.Default else FocusRequester.Cancel }
            }
            .focusGroup(),
    ) {
        // 左翼：保留磨砂服务器身份卡（点击直达「谁在看」）
        DashboardServerIdentityChip(
            label = accountLabel,
            avatarUrl = accountAvatarUrl,
            canFocus = canFocus,
            onClick = onAccountClick,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .then(slotMod(TOPBAR_IDX_ACCOUNT, null, TOPBAR_IDX_HOME)),
        )

        // 中翼：悬浮磨砂 Ark Dock 内容三键主舱（首页 · 影库 · 搜索）
        Row(
            modifier = Modifier
                .align(Alignment.Center)
                .height(42.dp)
                .background(CineArkGlassFill, TopBarDockShape)
                .border(
                    width = 1.dp,
                    brush = TopBarDockBorderBrush,
                    shape = TopBarDockShape,
                )
                .padding(horizontal = 5.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            DashboardArkNavTab(
                text = "首页",
                selected = selectedTab == DashboardTab.HOME,
                canFocus = canFocus,
                onClick = { onTabSelected(DashboardTab.HOME) },
                modifier = slotMod(
                    idx = TOPBAR_IDX_HOME,
                    prevIdx = TOPBAR_IDX_ACCOUNT,
                    nextIdx = TOPBAR_IDX_HUB,
                ),
            )
            DashboardArkNavTab(
                text = "影库",
                selected = hubSelected,
                canFocus = canFocus,
                onClick = {
                    onTabSelected(if (hubSelected) selectedTab!! else hubTargetTab)
                },
                modifier = slotMod(
                    idx = TOPBAR_IDX_HUB,
                    prevIdx = TOPBAR_IDX_HOME,
                    nextIdx = TOPBAR_IDX_SEARCH,
                ),
            )
            DashboardArkSearchTab(
                selected = searchSelected,
                canFocus = canFocus,
                onClick = onSearchClick,
                modifier = slotMod(
                    idx = TOPBAR_IDX_SEARCH,
                    prevIdx = TOPBAR_IDX_HUB,
                    nextIdx = TOPBAR_IDX_SETTINGS,
                ),
            )
        }

        // 右翼：极简设置方圆钮 + 细竖线 + 等宽实时 TV 时钟
        Row(
            modifier = Modifier.align(Alignment.CenterEnd),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            DashboardGlassIconButton(
                icon = Icons.Filled.Settings,
                contentDescription = "设置",
                canFocus = canFocus,
                onClick = onSettingsClick,
                modifier = slotMod(
                    idx = TOPBAR_IDX_SETTINGS,
                    prevIdx = TOPBAR_IDX_SEARCH,
                    nextIdx = null,
                ),
            )
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(14.dp)
                    .background(CineArkGlassBorder),
            )
            DashboardLiveClock()
        }
    }
}

/** 顶栏居中 Ark Dock 内嵌「搜索」标签（与首页/影库等高同舱，聚焦实心琥珀金，选中暖金+底光束）。 */
@Composable
internal fun DashboardArkSearchTab(
    selected: Boolean,
    modifier: Modifier = Modifier,
    canFocus: Boolean = true,
    onClick: () -> Unit,
) {
    DashboardTopBarGlassPill(
        onClick = onClick,
        canFocus = canFocus,
        selected = selected,
        idleGlass = false,
        showFocusGlow = true,
        selectedBorderAlpha = 0f,
        modifier = modifier.height(34.dp),
    ) { focused ->
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .padding(horizontal = 15.dp),
            contentAlignment = Alignment.Center,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Search,
                    contentDescription = "搜索",
                    tint = when {
                        focused || selected -> CineArkGoldLight
                        else -> ArkTextPrimary.copy(alpha = 0.78f)
                    },
                    modifier = Modifier.size(15.dp),
                )
                Text(
                    text = "搜索",
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 14.sp,
                        lineHeight = 18.sp,
                        shadow = if (focused || selected) null else TopBarTextShadow,
                    ),
                    fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium,
                    color = when {
                        focused -> ArkFocusText
                        selected -> CineArkGoldLight
                        else -> ArkTextPrimary.copy(alpha = 0.76f)
                    },
                    maxLines = 1,
                )
            }
            if (selected && !focused) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 2.dp)
                        .width(18.dp)
                        .height(2.5.dp)
                        .clip(ResumePillShape)
                        .background(CineArkBeamBrush),
                )
            }
        }
    }
}

/** 顶栏居中 Ark Dock 导航标签：聚焦实心琥珀金带微光晕，选中呈暖棕金玻璃舱+放映光束底条。 */
@Composable
internal fun DashboardArkNavTab(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    canFocus: Boolean = true,
    onClick: () -> Unit,
) {
    DashboardTopBarGlassPill(
        onClick = onClick,
        canFocus = canFocus,
        selected = selected,
        idleGlass = false,
        showFocusGlow = true,
        selectedBorderAlpha = 0f,
        modifier = modifier.height(34.dp),
    ) { focused ->
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 14.sp,
                    lineHeight = 18.sp,
                    shadow = if (focused || selected) null else TopBarTextShadow,
                ),
                fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium,
                color = when {
                    focused -> ArkFocusText
                    selected -> CineArkGoldLight
                    else -> ArkTextPrimary.copy(alpha = 0.76f)
                },
                maxLines = 1,
            )
            if (selected && !focused) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 2.dp)
                        .width(18.dp)
                        .height(2.5.dp)
                        .clip(ResumePillShape)
                        .background(CineArkBeamBrush),
                )
            }
        }
    }
}

/** 顶栏右侧：CineArk 磨砂「搜索」按钮（聚焦实心琥珀金，搜索页选中呈暖金玻璃舱）。 */
@Composable
internal fun DashboardSearchChip(
    selected: Boolean,
    modifier: Modifier = Modifier,
    canFocus: Boolean = true,
    onClick: () -> Unit,
) {
    DashboardTopBarGlassPill(
        onClick = onClick,
        canFocus = canFocus,
        focusedScale = 1.06f,
        selected = selected,
        selectedBorderAlpha = 0.60f,
        modifier = modifier.height(36.dp),
    ) { focused ->
        Row(
            modifier = Modifier.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.Search,
                contentDescription = "搜索",
                tint = CineArkGoldLight,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = "搜索",
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 13.sp,
                    lineHeight = 16.sp,
                ),
                fontWeight = if (focused || selected) FontWeight.Bold else FontWeight.Medium,
                color = when {
                    focused -> ArkFocusText
                    selected -> CineArkGoldLight
                    else -> ArkTextPrimary
                },
                maxLines = 1,
            )
        }
    }
}

/** 顶栏最右：独立等宽 TV 实时时钟（每分钟整点唤醒一次，零外溢重组）。 */
@Composable
internal fun DashboardLiveClock(modifier: Modifier = Modifier) {
    var clockText by remember { mutableStateOf(formatTopBarClock(System.currentTimeMillis())) }
    LaunchedEffect(Unit) {
        while (true) {
            val now = System.currentTimeMillis()
            clockText = formatTopBarClock(now)
            val waitMs = (60_000L - (now % 60_000L)).coerceAtLeast(1_000L)
            delay(waitMs)
        }
    }
    Text(
        text = clockText,
        style = MaterialTheme.typography.bodyMedium.copy(
            fontSize = 13.5.sp,
            lineHeight = 16.sp,
            fontFeatureSettings = "tnum",
            shadow = TopBarTextShadow,
        ),
        fontWeight = FontWeight.SemiBold,
        color = CineArkTextBody,
        maxLines = 1,
        modifier = modifier,
    )
}
