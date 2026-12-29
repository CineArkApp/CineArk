package app.cineark.tv.feature.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.Image
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.theme.TvActionPill
import app.cineark.tv.core.ui.theme.TvButton
import app.cineark.tv.core.ui.theme.TvCard
import app.cineark.tv.core.ui.theme.TvFocusAccent
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.R
import kotlinx.coroutines.delay

internal const val SERVER_PICKER_RETURN_SETTINGS = "__settings__"
internal const val SERVER_PICKER_RETURN_ADD = "__add__"
internal fun serverPickerDiscoveredReturnKey(baseUrl: String): String = "disc:$baseUrl"

/** 服务器类型品牌矢量图标。 */
private fun serverTypeIcon(type: app.cineark.tv.core.auth.store.db.ServerType): Int =
    if (type.name == "JELLYFIN") R.drawable.ic_server_jellyfin else R.drawable.ic_server_emby

/** 服务器选择页：列出已配置或局域网发现的 Jellyfin / Emby 服务器。 */
@Composable
fun ServerPickerScreen(
    servers: List<MediaServer>,
    onServerPicked: (MediaServer) -> Unit,
    modifier: Modifier = Modifier,
    onAddServer: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    discovered: List<MediaServer> = emptyList(),
    onDiscoveredPicked: (MediaServer) -> Unit = {},
    returnFocusKey: String? = null,
    onSaveReturnFocusKey: ((String) -> Unit)? = null,
    onReturnFocusConsumed: (() -> Unit)? = null,
) {
    val initialFocus = remember { FocusRequester() }
    val settingsFocus = remember { FocusRequester() }
    val discoveredReturnFocus = remember { FocusRequester() }
    var focusedKey by remember { mutableStateOf<String?>(null) }
    val latestFocusedKey by rememberUpdatedState(focusedKey)
    var initialFocusHandled by remember { mutableStateOf(false) }
    var activeReturnKey by remember { mutableStateOf(returnFocusKey) }
    LaunchedEffect(returnFocusKey) {
        if (returnFocusKey != null) activeReturnKey = returnFocusKey
    }
    LaunchedEffect(returnFocusKey, discovered.size) {
        val pending = returnFocusKey
        // 消费 returnFocusKey 置空或局域网发现列表更新时，避免二次触发重跑并把焦点抢回「添加服务器」。
        if (pending == null && initialFocusHandled) return@LaunchedEffect
        val (targetReq, desiredKey) = when {
            pending == SERVER_PICKER_RETURN_SETTINGS -> settingsFocus to SERVER_PICKER_RETURN_SETTINGS
            pending == SERVER_PICKER_RETURN_ADD -> initialFocus to SERVER_PICKER_RETURN_ADD
            pending != null && discovered.any { serverPickerDiscoveredReturnKey(it.baseUrl) == pending } ->
                discoveredReturnFocus to pending
            else -> initialFocus to SERVER_PICKER_RETURN_ADD
        }
        initialFocusHandled = true
        var landed = false
        for (attempt in 0 until 12) {
            withFrameNanos { }
            val ok = runCatching { targetReq.requestFocus() }.isSuccess
            withFrameNanos { }
            if (ok && latestFocusedKey == desiredKey) {
                landed = true
                break
            }
            if (attempt >= 4) delay(20)
        }
        if (!landed && targetReq !== initialFocus) {
            runCatching { initialFocus.requestFocus() }
        }
        if (pending != null) onReturnFocusConsumed?.invoke()
    }
    Column(
        modifier
            .fillMaxSize()
            .padding(start = 28.dp, end = 28.dp, top = 28.dp, bottom = 24.dp),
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
            TvActionPill(
                text = "设置",
                onClick = {
                    onSaveReturnFocusKey?.invoke(SERVER_PICKER_RETURN_SETTINGS)
                    onOpenSettings()
                },
                modifier = Modifier
                    .focusRequester(settingsFocus)
                    .onFocusChanged {
                        if (it.isFocused || it.hasFocus) focusedKey = SERVER_PICKER_RETURN_SETTINGS
                        else if (focusedKey == SERVER_PICKER_RETURN_SETTINGS) focusedKey = null
                    },
            )
        }
        Text("媒体服务器", style = MaterialTheme.typography.titleMedium)
        LazyColumn(
            modifier = Modifier.weight(1f, fill = false),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(servers) { server ->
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
                    val discKey = serverPickerDiscoveredReturnKey(server.baseUrl)
                    TvCard(
                        onClick = {
                            onSaveReturnFocusKey?.invoke(discKey)
                            onDiscoveredPicked(server)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (activeReturnKey == discKey) Modifier.focusRequester(discoveredReturnFocus) else Modifier)
                            .onFocusChanged {
                                if (it.isFocused || it.hasFocus) focusedKey = discKey
                                else if (focusedKey == discKey) focusedKey = null
                            },
                    ) {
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
        if (servers.isEmpty() && discovered.isEmpty()) {
            Text(
                "未发现服务器，请添加服务器",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        TvButton(
            text = "添加服务器",
            onClick = {
                onSaveReturnFocusKey?.invoke(SERVER_PICKER_RETURN_ADD)
                onAddServer()
            },
            modifier = Modifier
                .focusRequester(initialFocus)
                .onFocusChanged {
                    if (it.isFocused || it.hasFocus) focusedKey = SERVER_PICKER_RETURN_ADD
                    else if (focusedKey == SERVER_PICKER_RETURN_ADD) focusedKey = null
                }
                .padding(top = 4.dp),
        )
    }
}
