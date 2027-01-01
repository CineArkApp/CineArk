package app.cineark.tv.feature.account

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.R
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkInfo
import app.cineark.tv.core.ui.theme.CineArkInfoSoft
import app.cineark.tv.core.ui.theme.CineArkSuccess
import app.cineark.tv.core.ui.theme.CineArkSuccessSoft
import app.cineark.tv.core.ui.theme.CineArkTextSubtle
import app.cineark.tv.core.ui.theme.CinemaAmbientBackdrop
import app.cineark.tv.core.ui.theme.CinemaCardShape
import app.cineark.tv.core.ui.theme.CinemaGlassCard
import app.cineark.tv.core.ui.theme.CinemaGlassCardBrush
import app.cineark.tv.core.ui.theme.CinemaIconBadge
import app.cineark.tv.core.ui.theme.CinemaPrimaryButton
import app.cineark.tv.core.ui.theme.CinemaSecondaryButton
import app.cineark.tv.core.ui.theme.CinemaStatusPill
import app.cineark.tv.feature.server.MediaServer

private val PickerLogoShape = RoundedCornerShape(12.dp)
private val PickerServerIconShape = RoundedCornerShape(12.dp)

private fun serverTypeIcon(type: ServerType): Int =
    if (type == ServerType.JELLYFIN) R.drawable.ic_server_jellyfin else R.drawable.ic_server_emby

/** 服务器选择页：影院毛玻璃分区卡片，列出已配置与局域网发现的 Emby / Jellyfin 服务器。 */
@Composable
fun ServerPickerScreen(
    servers: List<MediaServer>,
    onServerPicked: (MediaServer) -> Unit,
    modifier: Modifier = Modifier,
    onAddServer: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    discovered: List<MediaServer> = emptyList(),
    onDiscoveredPicked: (MediaServer) -> Unit = {},
) {
    val profile = LocalArkUiProfile.current
    val hPad = if (profile.isMobileLayout) 20.dp else 28.dp
    val topPad = rememberCompactTopSafePadding(extra = 10.dp)

    Box(modifier = modifier.fillMaxSize()) {
        CinemaAmbientBackdrop()
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .then(if (!profile.isMobileLayout) Modifier.widthIn(max = 620.dp) else Modifier)
                .fillMaxSize()
                .horizontalDisplayCutoutPadding()
                .navigationBarsPadding()
                .padding(start = hPad, end = hPad, top = topPad, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // 顶部品牌与设置入口
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_cineark_mark),
                        contentDescription = "CineArk",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(PickerLogoShape),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "选择媒体服务器",
                            style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp),
                            fontWeight = FontWeight.Bold,
                            color = ArkTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "已保存节点与局域网自动发现",
                            style = MaterialTheme.typography.bodySmall,
                            color = ArkTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                CinemaSecondaryButton(
                    text = "设置",
                    leadingIcon = Icons.Rounded.Settings,
                    height = 38.dp,
                    onClick = onOpenSettings,
                )
            }

            if (servers.isEmpty() && discovered.isEmpty()) {
                CinemaGlassCard(
                    contentPadding = PaddingValues(horizontal = 24.dp, vertical = 32.dp),
                    verticalSpacing = 12.dp,
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CinemaIconBadge(icon = Icons.Filled.Dns, size = 48.dp, iconSize = 24.dp)
                        Text(
                            text = "未发现可用媒体服务器",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = ArkTextPrimary,
                        )
                        Text(
                            text = "添加 Emby 或 Jellyfin 服务器地址，即可同步你的私人影库与观看进度",
                            style = MaterialTheme.typography.bodySmall,
                            color = ArkTextSecondary,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (servers.isNotEmpty()) {
                        item(key = "hdr-saved") {
                            Text(
                                text = "已配置服务器 (${servers.size})",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = ArkTextSecondary,
                                modifier = Modifier.padding(start = 4.dp, bottom = 2.dp),
                            )
                        }
                        items(servers, key = { "saved-${it.id}" }) { server ->
                            ServerPickerGlassRow(
                                server = server,
                                isDiscovered = false,
                                onClick = { onServerPicked(server) },
                            )
                        }
                    }
                    if (discovered.isNotEmpty()) {
                        item(key = "hdr-lan") {
                            Row(
                                modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(CineArkSuccess),
                                )
                                Text(
                                    text = "局域网自动发现 (${discovered.size})",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = ArkTextSecondary,
                                )
                            }
                        }
                        items(discovered, key = { "lan-${it.baseUrl}" }) { server ->
                            ServerPickerGlassRow(
                                server = server,
                                isDiscovered = true,
                                onClick = { onDiscoveredPicked(server) },
                            )
                        }
                    }
                }
            }

            CinemaPrimaryButton(
                text = "添加服务器",
                leadingIcon = Icons.Rounded.Add,
                onClick = onAddServer,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun ServerPickerGlassRow(
    server: MediaServer,
    isDiscovered: Boolean,
    onClick: () -> Unit,
) {
    val isEmby = server.type == ServerType.EMBY
    val accent = if (isEmby) CineArkSuccess else CineArkInfo
    val accentSoft = if (isEmby) CineArkSuccessSoft else CineArkInfoSoft
    val badgeText = when {
        isDiscovered -> "局域网发现"
        isEmby -> "Emby"
        else -> "Jellyfin"
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(CinemaCardShape)
            .background(CinemaGlassCardBrush, CinemaCardShape)
            .border(1.dp, CineArkGlassBorder, CinemaCardShape)
            .arkInteractive(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(PickerServerIconShape)
                .background(accent.copy(alpha = 0.16f), PickerServerIconShape)
                .border(1.dp, accent.copy(alpha = 0.36f), PickerServerIconShape),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = painterResource(serverTypeIcon(server.type)),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(26.dp),
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = server.name.ifBlank { server.baseUrl },
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp),
                    fontWeight = FontWeight.SemiBold,
                    color = ArkTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                CinemaStatusPill(
                    text = badgeText,
                    tint = if (isDiscovered) CineArkSuccessSoft else accentSoft,
                    containerColor = (if (isDiscovered) CineArkSuccess else accent).copy(alpha = 0.16f),
                    borderColor = (if (isDiscovered) CineArkSuccess else accent).copy(alpha = 0.38f),
                )
            }
            Text(
                text = server.baseUrl,
                style = MaterialTheme.typography.bodySmall,
                color = ArkTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = buildList {
                server.username?.trim()?.takeIf { it.isNotEmpty() }?.let { add("账号 $it") }
                if (!isDiscovered && server.routes.isNotEmpty()) add("${server.routes.size + 1} 条线路")
            }.joinToString(" · ")
            if (meta.isNotEmpty()) {
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = CineArkTextSubtle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = CineArkTextSubtle,
            modifier = Modifier.size(20.dp),
        )
    }
}
