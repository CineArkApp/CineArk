package app.cineark.tv.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassFillStrong
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.feature.state.DashboardTab

/** 手机竖屏/窄窗精简顶栏：服务器身份卡（左），设置图标按钮（右）；搜索已下沉底栏。 */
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
        DashboardServerIdentityChip(
            label = accountLabel,
            avatarUrl = accountAvatarUrl,
            onClick = onAccountClick,
            modifier = Modifier
                .weight(1f, fill = false)
                .padding(end = 12.dp),
        )
        DashboardGlassIconButton(
            icon = Icons.Filled.Settings,
            contentDescription = "设置",
            onClick = onSettingsClick,
        )
    }
}

internal val FloatingDockShape = RoundedCornerShape(28.dp)
internal val FloatingDockTabShape = RoundedCornerShape(20.dp)
internal val FloatingDockBottomScrim = Brush.verticalGradient(
    listOf(Color.Transparent, CineArkBg.copy(alpha = 0.84f), CineArkBg),
)

/** 手机竖屏/窄窗底部悬浮磨砂胶囊坞（四键）：首页 / 历史 / 收藏 / 搜索。 */
@Composable
internal fun DashboardMobileBottomBar(
    selectedTab: DashboardTab?,
    onTabSelected: (DashboardTab) -> Unit,
    onSearchClick: () -> Unit,
    searchSelected: Boolean = false,
    modifier: Modifier = Modifier,
) {
    data class DockItem(
        val label: String,
        val icon: ImageVector,
        val selected: Boolean,
        val onClick: () -> Unit,
    )
    val items = listOf(
        DockItem("首页", Icons.Filled.Home, selectedTab == DashboardTab.HOME) { onTabSelected(DashboardTab.HOME) },
        DockItem("历史", Icons.Filled.History, selectedTab == DashboardTab.HISTORY) { onTabSelected(DashboardTab.HISTORY) },
        DockItem("收藏", Icons.Filled.Favorite, selectedTab == DashboardTab.FAVORITES) { onTabSelected(DashboardTab.FAVORITES) },
        DockItem("搜索", Icons.Filled.Search, searchSelected, onSearchClick),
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

