package app.cineark.tv.feature.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.Image
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.theme.TvActionPill
import app.cineark.tv.core.ui.theme.TvButton
import app.cineark.tv.core.ui.theme.TvCard
import app.cineark.tv.core.ui.theme.TvFocusAccent
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.R

/** 服务器类型品牌矢量图标。 */
private fun serverTypeIcon(type: app.cineark.tv.core.auth.store.db.ServerType): Int =
    if (type.name == "JELLYFIN") R.drawable.ic_server_jellyfin else R.drawable.ic_server_emby

/** 服务器选择页：列出已配置或局域网发现的 Jellyfin / Emby 服务器。 */
@Composable
fun ServerPickerScreen(
    state: MainUiState,
    onServerPicked: (MediaServer) -> Unit,
    modifier: Modifier = Modifier,
    onAddServer: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    discovered: List<MediaServer> = emptyList(),
    onDiscoveredPicked: (MediaServer) -> Unit = {},
) {
    val profile = LocalArkUiProfile.current
    val initialFocus = remember { FocusRequester() }
    LaunchedEffect(profile.isTv) {
        if (profile.isTv) runCatching { initialFocus.requestFocus() }
    }
    val hPad = if (profile.isMobileLayout) 16.dp else 28.dp
    val topPad = if (!profile.isTv) rememberCompactTopSafePadding(extra = 10.dp) else 28.dp
    Column(
        modifier
            .fillMaxSize()
            .then(if (!profile.isTv) Modifier.horizontalDisplayCutoutPadding().navigationBarsPadding() else Modifier)
            .padding(start = hPad, end = hPad, top = topPad, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(
                    painter = painterResource(R.drawable.ic_cineark_mark),
                    contentDescription = "CineArk",
                    modifier = Modifier.size(40.dp),
                    contentScale = ContentScale.Fit,
                )
                Text("CineArk", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(start = 10.dp))
            }
            TvActionPill("设置", onClick = onOpenSettings)
        }
        Text("媒体服务器", style = MaterialTheme.typography.titleMedium)
        LazyColumn(
            modifier = Modifier.weight(1f, fill = false),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(state.servers) { server ->
                TvCard(onClick = { onServerPicked(server) }, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth().padding(18.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Image(
                                painter = painterResource(serverTypeIcon(server.type)),
                                contentDescription = null,
                                modifier = Modifier.size(36.dp),
                                contentScale = ContentScale.Fit,
                            )
                            Column(modifier = Modifier.padding(start = 14.dp)) {
                                Text(server.name, style = MaterialTheme.typography.titleMedium)
                                Text(server.baseUrl, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        Text(if (server.type.name == "JELLYFIN") "Jellyfin" else "Emby", color = TvFocusAccent)
                    }
                }
            }
            if (discovered.isNotEmpty()) {
                item { Text("局域网发现", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp)) }
                items(discovered) { server ->
                    TvCard(onClick = { onDiscoveredPicked(server) }, modifier = Modifier.fillMaxWidth()) {
                        Row(
                            Modifier.fillMaxWidth().padding(18.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Image(
                                    painter = painterResource(serverTypeIcon(server.type)),
                                    contentDescription = null,
                                    modifier = Modifier.size(36.dp),
                                    contentScale = ContentScale.Fit,
                                )
                                Column(modifier = Modifier.padding(start = 14.dp)) {
                                    Text(server.name, style = MaterialTheme.typography.titleMedium)
                                    Text(server.baseUrl, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            Text("局域网发现", color = TvFocusAccent)
                        }
                    }
                }
            }
        }
        if (state.servers.isEmpty() && discovered.isEmpty()) {
            val isTv = LocalArkUiProfile.current.isTv
            Text(
                if (isTv) "未发现服务器，请按确认键点击下方“添加服务器”" else "未发现服务器，请点击下方“添加服务器”",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        TvButton(
            text = "添加服务器",
            onClick = onAddServer,
            modifier = Modifier.focusRequester(initialFocus).padding(top = 4.dp),
        )
    }
}
