package app.cineark.tv.feature.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveShouldShowPageBackButton
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.TvActionPill
import app.cineark.tv.core.ui.theme.TvButton
import app.cineark.tv.core.ui.theme.TvTextField
import app.cineark.tv.feature.server.MediaServer

@Composable
internal fun PasswordVisibilityButton(visible: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
        Icon(
            imageVector = if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
            contentDescription = if (visible) "隐藏密码" else "显示密码",
            tint = ArkTextSecondary,
        )
    }
}

/**
 * 登录页：对已发现或已存但未登录的服务器输入用户名与密码登录。
 * 发现到的服务器没有 token，必须先登录才能拉库——直接 openServer 会鉴权失败。
 */
@Composable
fun LoginScreen(
    server: MediaServer,
    loginLoading: Boolean,
    loginError: String?,
    onLogin: (username: String, password: String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onLoginWithCleartext: ((username: String, password: String, allowInsecureHttp: Boolean) -> Unit)? = null,
) {
    val profile = LocalArkUiProfile.current
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var allowInsecureHttp by remember(server.id, server.allowInsecureHttp) {
        mutableStateOf(server.allowInsecureHttp)
    }
    val initialFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { initialFocus.requestFocus() }
    }
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 28.dp, end = 28.dp, top = 28.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(server.name.ifBlank { server.baseUrl }, style = MaterialTheme.typography.headlineSmall)
                Text(server.baseUrl, style = MaterialTheme.typography.bodySmall)
            }
            if (profile.isTv || resolveShouldShowPageBackButton(profile)) {
                TvActionPill("返回", onClick = onBack)
            }
        }
        TvTextField(
            value = user,
            onValueChange = { user = it },
            label = "用户名",
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth().focusRequester(initialFocus),
        )
        AccountPasswordField(value = pass, onValueChange = { pass = it })
        TvActionPill(
            text = if (allowInsecureHttp) "明文 HTTP 与跨协议直链：已允许" else "明文 HTTP：仅限局域网直连（点击放行公网 HTTP）",
            onClick = { allowInsecureHttp = !allowInsecureHttp },
        )
        TvButton(
            text = "登录",
            onClick = {
                if (onLoginWithCleartext != null) {
                    onLoginWithCleartext(user.trim(), pass, allowInsecureHttp)
                } else {
                    onLogin(user.trim(), pass)
                }
            },
            enabled = user.isNotBlank() && !loginLoading,
            modifier = Modifier.fillMaxWidth(),
        )
        if (loginLoading) CircularProgressIndicator()
        loginError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}
