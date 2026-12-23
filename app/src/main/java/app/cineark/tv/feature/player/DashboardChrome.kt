package app.cineark.tv.feature.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.cineark.tv.R
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.theme.ArkCardMetrics
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkControlIdle
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassFill
import app.cineark.tv.core.ui.theme.CineArkGlassFillStrong
import app.cineark.tv.core.ui.theme.CineArkGlassFillWarm
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.CineArkScrimSolid
import app.cineark.tv.core.ui.theme.CineArkSuccess
import app.cineark.tv.core.ui.theme.CineArkTextBody
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay

/** 手机竖屏/窄窗精简顶栏（方案 A）：品牌徽标 + 服务器身份卡（左），设置图标按钮（右）；搜索已下沉底栏。 */
@Composable
internal fun DashboardCompactTopBar(
    accountLabel: String?,
    accountAvatarUrl: String?,
    onAccountClick: () -> Unit,
    onSettingsClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.height(44.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f, fill = false),
        ) {
            Image(
                painter = painterResource(R.drawable.ic_cineark_mark),
                contentDescription = "CineArk",
                modifier = Modifier
                    .size(22.dp)
                    .clip(TopBarLogoShape),
            )
            DashboardServerIdentityChip(
                label = accountLabel,
                avatarUrl = accountAvatarUrl,
                onClick = onAccountClick,
            )
        }
        DashboardGlassIconButton(
            icon = Icons.Filled.Settings,
            contentDescription = "设置",
            onClick = onSettingsClick,
        )
    }
}

private val FloatingDockShape = RoundedCornerShape(28.dp)
private val FloatingDockTabShape = RoundedCornerShape(20.dp)
private val FloatingDockBottomScrim = Brush.verticalGradient(
    listOf(Color.Transparent, CineArkBg.copy(alpha = 0.84f), CineArkBg),
)

/** 手机竖屏/窄窗底部悬浮磨砂胶囊坞（方案 A 四键）：推荐 / 媒体库 / 搜索 / 收藏。 */
@Composable
internal fun DashboardMobileBottomBar(
    selectedTab: DashboardTab?,
    onTabSelected: (DashboardTab) -> Unit,
    onSearchClick: () -> Unit,
    searchSelected: Boolean = false,
    onLibraryClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    data class DockItem(
        val label: String,
        val icon: ImageVector,
        val selected: Boolean,
        val onClick: () -> Unit,
    )
    val items = listOf(
        DockItem("推荐", Icons.Filled.Home, selectedTab == DashboardTab.HOME) { onTabSelected(DashboardTab.HOME) },
        DockItem("媒体库", Icons.Filled.VideoLibrary, selectedTab == DashboardTab.LIBRARY) {
            if (onLibraryClick != null) onLibraryClick() else onTabSelected(DashboardTab.LIBRARY)
        },
        DockItem("搜索", Icons.Filled.Search, searchSelected, onSearchClick),
        DockItem("收藏", Icons.Filled.Favorite, selectedTab == DashboardTab.FAVORITES) { onTabSelected(DashboardTab.FAVORITES) },
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(FloatingDockBottomScrim)
            .horizontalDisplayCutoutPadding()
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 12.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp)
                .clip(FloatingDockShape)
                .background(CineArkGlassFillStrong, FloatingDockShape)
                .border(1.dp, CineArkGlassBorder, FloatingDockShape)
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items.forEach { item ->
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(FloatingDockTabShape)
                        .then(
                            if (item.selected) {
                                Modifier.background(CineArkPrimary.copy(alpha = 0.14f), FloatingDockTabShape)
                            } else {
                                Modifier
                            },
                        )
                        .arkInteractive(onClick = item.onClick),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                ) {
                    Icon(
                        imageVector = item.icon,
                        contentDescription = item.label,
                        tint = if (item.selected) CineArkPrimary else ArkTextSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = item.label,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                        fontWeight = if (item.selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (item.selected) CineArkGoldLight else ArkTextSecondary,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/**
 * CineArk 影院悬浮导航栏（Cinema Dock，共享于 Dashboard 与 SearchScreen）：
 * - 左翼：CineArk 品牌徽标与琥珀金字标 + 琥珀细竖线 + 磨砂服务器身份卡
 * - 中翼：绝对居中的悬浮磨砂 Ark Dock 胶囊舱（推荐 / 媒体库 / 收藏，选中琥珀金暖舱+底光束，聚焦实心琥珀金）
 * - 右翼：磨砂「搜索」胶囊 + 设置方圆钮 + 等宽 TV 实时时钟
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun DashboardTopBar(
    selectedTab: DashboardTab?,
    onTabSelected: (DashboardTab) -> Unit,
    onSearchClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onAccountClick: () -> Unit,
    onLibraryClick: (() -> Unit)? = null,
    librarySelected: Boolean = false,
    searchSelected: Boolean = false,
    accountLabel: String? = null,
    accountAvatarUrl: String? = null,
    canFocus: Boolean = true,
    itemFocusRequesters: List<FocusRequester>? = null,
    onItemFocused: (Int) -> Unit = {},
    onFocusChanged: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
) {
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
            .onFocusChanged { if (it.isFocused) onItemFocused(idx) }
    }

    val hasLibrary = onLibraryClick != null
    Box(
        modifier = modifier
            .height(48.dp)
            .onFocusChanged { onFocusChanged(it.hasFocus) }
            .focusProperties {
                enter = { if (canFocus) FocusRequester.Default else FocusRequester.Cancel }
            }
            .focusGroup(),
    ) {
        // 左翼：CineArk 品牌徽标 + 琥珀分割线 + 可聚焦服务器身份卡
        Row(
            modifier = Modifier.align(Alignment.CenterStart),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_cineark_mark),
                    contentDescription = "CineArk",
                    modifier = Modifier
                        .size(24.dp)
                        .clip(TopBarLogoShape),
                )
                Text(
                    text = "CINEARK",
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 11.5.sp,
                        lineHeight = 14.sp,
                        letterSpacing = 1.6.sp,
                        shadow = TopBarTextShadow,
                    ),
                    fontWeight = FontWeight.ExtraBold,
                    color = CineArkGoldLight,
                    maxLines = 1,
                )
            }
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(16.dp)
                    .background(CineArkPrimary.copy(alpha = 0.35f)),
            )
            DashboardServerIdentityChip(
                label = accountLabel,
                avatarUrl = accountAvatarUrl,
                canFocus = canFocus,
                onClick = onAccountClick,
                modifier = slotMod(TOPBAR_IDX_ACCOUNT, null, TOPBAR_IDX_HOME),
            )
        }

        // 中翼：悬浮磨砂 Ark Dock 主导航（不 clip 外层，确保聚焦 1.05x 发光不被裁切）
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
                text = "推荐",
                selected = selectedTab == DashboardTab.HOME,
                canFocus = canFocus,
                onClick = { onTabSelected(DashboardTab.HOME) },
                modifier = slotMod(
                    idx = TOPBAR_IDX_HOME,
                    prevIdx = TOPBAR_IDX_ACCOUNT,
                    nextIdx = if (hasLibrary) TOPBAR_IDX_LIBRARY else TOPBAR_IDX_FAVORITES,
                ),
            )
            if (onLibraryClick != null) {
                DashboardArkNavTab(
                    text = "媒体库",
                    selected = librarySelected,
                    canFocus = canFocus,
                    onClick = onLibraryClick,
                    modifier = slotMod(
                        idx = TOPBAR_IDX_LIBRARY,
                        prevIdx = TOPBAR_IDX_HOME,
                        nextIdx = TOPBAR_IDX_FAVORITES,
                    ),
                )
            }
            DashboardArkNavTab(
                text = "收藏",
                selected = selectedTab == DashboardTab.FAVORITES,
                canFocus = canFocus,
                onClick = { onTabSelected(DashboardTab.FAVORITES) },
                modifier = slotMod(
                    idx = TOPBAR_IDX_FAVORITES,
                    prevIdx = if (hasLibrary) TOPBAR_IDX_LIBRARY else TOPBAR_IDX_HOME,
                    nextIdx = TOPBAR_IDX_SEARCH,
                ),
            )
        }

        // 右翼：搜索胶囊 + 设置方圆钮 + 细竖线 + 等宽实时 TV 时钟
        Row(
            modifier = Modifier.align(Alignment.CenterEnd),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            DashboardSearchChip(
                selected = searchSelected,
                canFocus = canFocus,
                onClick = onSearchClick,
                modifier = slotMod(
                    idx = TOPBAR_IDX_SEARCH,
                    prevIdx = TOPBAR_IDX_FAVORITES,
                    nextIdx = TOPBAR_IDX_SETTINGS,
                ),
            )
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

private val TopBarGlassBg = CineArkGlassFill
private val TopBarGlassBorder = CineArkGlassBorder
private val TopBarTextShadow = Shadow(
    color = CineArkScrimSolid.copy(alpha = 0.72f),
    offset = Offset(0f, 1.5f),
    blurRadius = 8f,
)
private val TopBarOnlineDotColor = CineArkSuccess

/**
 * 顶栏统一磨砂/琥珀金聚焦胶囊壳（绘制层 `graphicsLayer` 读取缩放状态，消除 60fps 聚焦重组）。
 */
@Composable
private fun DashboardTopBarGlassPill(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    canFocus: Boolean = true,
    focusedScale: Float = 1.05f,
    selected: Boolean = false,
    idleGlass: Boolean = true,
    showFocusGlow: Boolean = false,
    selectedBorderAlpha: Float = 0.48f,
    content: @Composable BoxScope.(focused: Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) focusedScale else 1f,
        animationSpec = TopBarScaleSpec,
        label = "topBarPillScale",
    )
    Box(
        modifier = modifier
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .then(
                if (showFocusGlow) {
                    Modifier.drawBehind {
                        if (focused) {
                            val spread = 6.dp.toPx()
                            val r = ArkCardMetrics.DockItemCornerRadius.toPx() + spread * 0.5f
                            drawRoundRect(
                                color = CineArkPrimary.copy(alpha = 0.24f),
                                topLeft = Offset(-spread * 0.6f, -spread * 0.6f),
                                size = Size(
                                    width = size.width + spread * 1.2f,
                                    height = size.height + spread * 1.2f,
                                ),
                                cornerRadius = CornerRadius(r, r),
                            )
                        }
                    }
                } else {
                    Modifier
                },
            )
            .then(
                when {
                    focused -> Modifier
                        .background(CineArkGoldBrush, TopBarItemShape)
                        .border(1.dp, CineArkGoldLight, TopBarItemShape)
                    selected -> Modifier
                        .background(CineArkGlassFillWarm, TopBarItemShape)
                        .border(1.dp, CineArkPrimary.copy(alpha = selectedBorderAlpha), TopBarItemShape)
                    idleGlass -> Modifier
                        .background(TopBarGlassBg, TopBarItemShape)
                        .border(1.dp, TopBarGlassBorder, TopBarItemShape)
                    else -> Modifier
                },
            )
            .clip(TopBarItemShape)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .focusProperties { this.canFocus = canFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .focusProperties { this.canFocus = canFocus }
            .focusable(enabled = canFocus),
        contentAlignment = Alignment.Center,
    ) {
        content(focused)
    }
}

/** 顶栏左侧：CineArk 服务器身份卡（金边圆头像 + 服务器名 + 在线微点，聚焦琥珀金实心填充）。 */
@Composable
private fun DashboardServerIdentityChip(
    label: String?,
    avatarUrl: String?,
    canFocus: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val parsedEmoji = remember(avatarUrl) {
        app.cineark.tv.core.auth.model.AccountAvatarPresets.parseEmojiAvatarUri(avatarUrl)
    }
    val optimizedAvatarUrl = remember(avatarUrl) { optimizeCardImageUrl(avatarUrl, 128) }
    var avatarLoaded by remember(optimizedAvatarUrl) { mutableStateOf(false) }
    var avatarFailed by remember(optimizedAvatarUrl) { mutableStateOf(false) }
    val hasVisualAvatar = parsedEmoji != null || (!optimizedAvatarUrl.isNullOrBlank() && avatarLoaded && !avatarFailed)
    val displayText = label?.trim()?.takeIf { it.isNotEmpty() } ?: "账号"

    DashboardTopBarGlassPill(
        onClick = onClick,
        canFocus = canFocus,
        modifier = modifier
            .height(36.dp)
            .widthIn(max = 176.dp),
    ) { focused ->
        Row(
            modifier = Modifier.padding(start = 5.dp, end = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(25.dp)
                    .clip(CircleShape)
                    .background(
                        if (focused && !hasVisualAvatar) CineArkBg.copy(alpha = 0.14f) else CineArkControlIdle,
                    )
                    .border(
                        width = 1.dp,
                        color = if (focused) CineArkBg.copy(alpha = 0.25f) else CineArkPrimary.copy(alpha = 0.50f),
                        shape = CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (!hasVisualAvatar) {
                    Icon(
                        imageVector = Icons.Filled.AccountCircle,
                        contentDescription = "账号",
                        tint = if (focused) ArkFocusText else ArkTextPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                }
                if (parsedEmoji != null) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(Color(parsedEmoji.second)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(text = parsedEmoji.first, fontSize = 13.sp)
                    }
                } else if (!optimizedAvatarUrl.isNullOrBlank() && !avatarFailed) {
                    AsyncImage(
                        model = optimizedAvatarUrl,
                        contentDescription = "账号",
                        contentScale = ContentScale.Crop,
                        onSuccess = { avatarLoaded = true },
                        onError = { avatarFailed = true },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Text(
                text = displayText,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 12.5.sp,
                    lineHeight = 16.sp,
                ),
                fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
                color = if (focused) ArkFocusText else ArkTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(if (focused) ArkFocusText.copy(alpha = 0.72f) else TopBarOnlineDotColor),
            )
        }
    }
}

/** 顶栏居中 Ark Dock 导航标签：聚焦实心琥珀金带微光晕，选中呈暖棕金玻璃舱+放映光束底条。 */
@Composable
private fun DashboardArkNavTab(
    text: String,
    selected: Boolean,
    canFocus: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    DashboardTopBarGlassPill(
        onClick = onClick,
        canFocus = canFocus,
        selected = selected,
        idleGlass = false,
        showFocusGlow = true,
        selectedBorderAlpha = 0.48f,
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
private fun DashboardSearchChip(
    selected: Boolean,
    canFocus: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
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
                tint = if (focused) ArkFocusText else CineArkGoldLight,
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

/** 顶栏右侧：CineArk 方圆磨砂工具按钮（设置）。 */
@Composable
private fun DashboardGlassIconButton(
    icon: ImageVector,
    contentDescription: String,
    canFocus: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    DashboardTopBarGlassPill(
        onClick = onClick,
        canFocus = canFocus,
        focusedScale = 1.07f,
        modifier = modifier.size(36.dp),
    ) { focused ->
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (focused) ArkFocusText else ArkTextPrimary,
            modifier = Modifier.size(18.dp),
        )
    }
}

/** 顶栏最右：独立等宽 TV 实时时钟（每分钟整点唤醒一次，零外溢重组）。 */
@Composable
private fun DashboardLiveClock(modifier: Modifier = Modifier) {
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
