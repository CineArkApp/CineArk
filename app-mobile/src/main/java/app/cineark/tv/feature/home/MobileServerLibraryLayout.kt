package app.cineark.tv.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.VerticalAlignTop
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.theme.ArkTextOnGold
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkErrorSoft
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.CineArkScrimMedium
import app.cineark.tv.core.ui.theme.CinemaCircleIconButton
import app.cineark.tv.core.ui.theme.CinemaGlassPanelBrush
import app.cineark.tv.core.ui.theme.CinemaGoldButtonBrush
import app.cineark.tv.core.ui.theme.CinemaIconBadge
import app.cineark.tv.core.ui.theme.CinemaStatusPill
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.feature.settings.setServerLibraryLayouts

private val LayoutSheetShape = RoundedCornerShape(22.dp)
private val LayoutRowShape = RoundedCornerShape(14.dp)
private val LayoutPillShape = RoundedCornerShape(10.dp)

/**
 * 手机/平板端「按服务器隐藏媒体库 & 自定义首页栏目排序」底部/居中磨砂管理面板。
 */
@Composable
internal fun MobileServerLibraryLayoutSheet(
    serverId: String,
    serverName: String,
    rawViews: List<MediaLibraryView>,
    rawLayoutsJson: String,
    settingsStore: AppSettingsStore?,
    onDismiss: () -> Unit,
) {
    ArkBackHandler(enabled = true, onBack = onDismiss)

    val config = remember(rawLayoutsJson, serverId) {
        resolveServerLibraryLayout(rawLayoutsJson, serverId)
    }
    val orderedViews = remember(rawViews, config.orderedIds) {
        applyServerLibraryOrder(rawViews, config.orderedIds)
    }
    val visibleCount = remember(orderedViews, config.hiddenIds) {
        orderedViews.count { it.id !in config.hiddenIds }
    }
    val scrollState = rememberScrollState()

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(CineArkScrimMedium)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
        )
        Column(
            modifier = Modifier
                .navigationBarsPadding()
                .padding(horizontal = 8.dp, vertical = 10.dp)
                .widthIn(max = 520.dp)
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .clip(LayoutSheetShape)
                .background(CinemaGlassPanelBrush, LayoutSheetShape)
                .border(1.dp, Color.White.copy(alpha = 0.14f), LayoutSheetShape)
                .pointerInput(Unit) { detectTapGestures {} }
                .padding(horizontal = 12.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CinemaIconBadge(icon = Icons.Rounded.Layers, size = 36.dp, iconSize = 18.dp)
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "栏目管理",
                                style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
                                fontWeight = FontWeight.Bold,
                                color = ArkTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            CinemaStatusPill(text = "$visibleCount/${orderedViews.size} 显示")
                        }
                        Text(
                            text = "${serverName.ifBlank { "当前服务器" }} · 排序与可见性",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            color = ArkTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (config.isCustomized) {
                        Row(
                            modifier = Modifier
                                .height(32.dp)
                                .clip(LayoutPillShape)
                                .background(CineArkGlassHighlight, LayoutPillShape)
                                .border(1.dp, CineArkGlassBorder, LayoutPillShape)
                                .arkInteractive(onClick = {
                                    val next = resetServerLibraryLayout(rawLayoutsJson, serverId)
                                    settingsStore?.setServerLibraryLayouts(next)
                                })
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(Icons.Rounded.RestartAlt, "恢复默认", tint = CineArkGoldLight, modifier = Modifier.size(14.dp))
                            Text("重置", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = CineArkGoldLight)
                        }
                    }
                    CinemaCircleIconButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = "关闭",
                        onClick = onDismiss,
                        size = 32.dp,
                        iconSize = 17.dp,
                    )
                }
            }

            if (orderedViews.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 28.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("当前服务器尚未加载到媒体库目录", style = MaterialTheme.typography.bodyMedium, color = ArkTextSecondary)
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(scrollState),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    var visibleRank = 0
                    orderedViews.forEachIndexed { idx, view ->
                        val isHidden = view.id in config.hiddenIds
                        if (!isHidden) visibleRank += 1
                        val rankBadge = if (isHidden) "隐" else visibleRank.toString()
                        val typeLabel = collectionTypeDisplayLabel(view.collectionType)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(LayoutRowShape)
                                .background(
                                    if (isHidden) CineArkBg.copy(alpha = 0.50f) else Color.White.copy(alpha = 0.055f),
                                )
                                .border(
                                    width = 0.75.dp,
                                    color = if (isHidden) Color.White.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.14f),
                                    shape = LayoutRowShape,
                                )
                                .padding(horizontal = 9.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (isHidden) Color.White.copy(alpha = 0.08f) else CineArkPrimary.copy(alpha = 0.24f),
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = rankBadge,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isHidden) ArkTextSecondary else CineArkGoldLight,
                                )
                            }

                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = view.name,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontSize = 14.sp,
                                        textDecoration = if (isHidden) TextDecoration.LineThrough else TextDecoration.None,
                                    ),
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isHidden) ArkTextSecondary else ArkTextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = if (isHidden) {
                                        "已隐藏"
                                    } else {
                                        typeLabel ?: "正常显示"
                                    },
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                    color = if (isHidden) CineArkErrorSoft.copy(alpha = 0.90f) else ArkTextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            // 紧凑排序控制槽
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(CineArkBg.copy(alpha = 0.85f), RoundedCornerShape(9.dp))
                                    .border(1.dp, CineArkGlassBorder, RoundedCornerShape(9.dp))
                                    .padding(2.dp),
                                horizontalArrangement = Arrangement.spacedBy(1.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                LayoutIconActionButton(
                                    icon = Icons.Rounded.VerticalAlignTop,
                                    contentDescription = "置顶",
                                    enabled = idx > 0,
                                    onClick = {
                                        val next = pinServerLibraryToTop(rawLayoutsJson, serverId, rawViews, view.id)
                                        settingsStore?.setServerLibraryLayouts(next)
                                    },
                                )
                                LayoutIconActionButton(
                                    icon = Icons.Rounded.KeyboardArrowUp,
                                    contentDescription = "上移",
                                    enabled = idx > 0,
                                    onClick = {
                                        val next = moveServerLibraryInOrder(rawLayoutsJson, serverId, rawViews, view.id, delta = -1)
                                        settingsStore?.setServerLibraryLayouts(next)
                                    },
                                )
                                LayoutIconActionButton(
                                    icon = Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = "下移",
                                    enabled = idx < orderedViews.lastIndex,
                                    onClick = {
                                        val next = moveServerLibraryInOrder(rawLayoutsJson, serverId, rawViews, view.id, delta = +1)
                                        settingsStore?.setServerLibraryLayouts(next)
                                    },
                                )
                            }

                            Row(
                                modifier = Modifier
                                    .width(50.dp)
                                    .height(28.dp)
                                    .clip(LayoutPillShape)
                                    .then(
                                        if (isHidden) Modifier.background(Color.White.copy(alpha = 0.09f), LayoutPillShape)
                                        else Modifier.background(CinemaGoldButtonBrush, LayoutPillShape),
                                    )
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        onClick = {
                                            val next = toggleServerLibraryHidden(rawLayoutsJson, serverId, view.id)
                                            settingsStore?.setServerLibraryLayouts(next)
                                        },
                                    ),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally),
                            ) {
                                Icon(
                                    imageVector = if (isHidden) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = null,
                                    tint = if (isHidden) ArkTextSecondary else ArkTextOnGold,
                                    modifier = Modifier.size(13.dp),
                                )
                                Text(
                                    text = if (isHidden) "隐藏" else "显示",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isHidden) ArkTextSecondary else ArkTextOnGold,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LayoutIconActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(24.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(if (enabled) Color.White.copy(alpha = 0.08f) else Color.Transparent)
            .then(
                if (enabled) {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onClick,
                    )
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) Color.White else ArkTextSecondary.copy(alpha = 0.42f),
            modifier = Modifier.size(16.dp),
        )
    }
}
