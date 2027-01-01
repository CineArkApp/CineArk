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
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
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

internal val FloatingDockShape = RoundedCornerShape(28.dp)
internal val FloatingDockTabShape = RoundedCornerShape(20.dp)
internal val FloatingDockBottomScrim = Brush.verticalGradient(
    colorStops = arrayOf(
        0.0f to Color.Transparent,
        0.34f to CineArkBg.copy(alpha = 0.72f),
        0.74f to CineArkBg.copy(alpha = 0.94f),
        1.0f to CineArkBg,
    ),
)

/** 手机竖屏/窄窗底部悬浮磨砂胶囊坞（四键）：首页 / 影库 / 搜索 / 设置。 */
@Composable
internal fun DashboardMobileBottomBar(
    selectedTab: DashboardTab?,
    onTabSelected: (DashboardTab) -> Unit,
    onSearchClick: () -> Unit,
    modifier: Modifier = Modifier,
    searchSelected: Boolean = false,
    settingsSelected: Boolean = false,
    onSettingsClick: () -> Unit = {},
    hubTargetTab: DashboardTab = DashboardTab.HISTORY,
) {
    data class DockItem(
        val label: String,
        val icon: ImageVector,
        val selected: Boolean,
        val onClick: () -> Unit,
    )
    val hubSelected = selectedTab != null && isDashboardHubTab(selectedTab)
    val items = listOf(
        DockItem("首页", Icons.Filled.Home, selectedTab == DashboardTab.HOME) { onTabSelected(DashboardTab.HOME) },
        DockItem("影库", Icons.Filled.VideoLibrary, hubSelected) {
            onTabSelected(if (hubSelected) selectedTab!! else hubTargetTab)
        },
        DockItem("搜索", Icons.Filled.Search, searchSelected, onSearchClick),
        DockItem("设置", Icons.Filled.Settings, settingsSelected, onSettingsClick),
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(FloatingDockBottomScrim)
            .horizontalDisplayCutoutPadding()
            .navigationBarsPadding()
            .padding(start = 14.dp, end = 14.dp, top = 22.dp, bottom = 10.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .clip(FloatingDockShape)
                .background(CineArkGlassFillStrong, FloatingDockShape)
                .border(1.dp, CineArkGlassBorder, FloatingDockShape)
                .padding(horizontal = 8.dp, vertical = 4.dp),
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
                        modifier = Modifier.size(21.dp),
                    )
                    Text(
                        text = item.label,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp, lineHeight = 14.sp),
                        fontWeight = if (item.selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (item.selected) CineArkGoldLight else ArkTextSecondary,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

