package app.cineark.tv.feature.account

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.filled.Person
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.R
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkInfo
import app.cineark.tv.core.ui.theme.CineArkInfoSoft
import app.cineark.tv.core.ui.theme.CineArkSuccess
import app.cineark.tv.core.ui.theme.CineArkSuccessSoft
import app.cineark.tv.core.ui.theme.CinemaAmbientBackdrop
import app.cineark.tv.core.ui.theme.CinemaBrandBadge
import app.cineark.tv.core.ui.theme.CinemaErrorBanner
import app.cineark.tv.core.ui.theme.CinemaGlassCard
import app.cineark.tv.core.ui.theme.CinemaStatusPill
import app.cineark.tv.core.ui.theme.GlobalHintText
import app.cineark.tv.core.ui.theme.TvCinemaPrimaryButton
import app.cineark.tv.core.ui.theme.TvHintSafeBottomPadding
import app.cineark.tv.core.ui.theme.TvHintSafeEndPadding
import app.cineark.tv.feature.server.MediaServer
import kotlinx.coroutines.delay
import kotlinx.coroutines.yield

private val TvServerBadgeShape = RoundedCornerShape(12.dp)

/**
 * TV 登录页：对已发现或已存但未登录的服务器输入用户名与密码登录。
 * 遥控器返回键负责退回上一页，不额外渲染返回按钮；自动识别明文/HTTPS，不展示明文 HTTP 开关。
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
    ArkBackHandler { onBack() }
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    val userFocus = remember { FocusRequester() }
    val passFocus = remember { FocusRequester() }
    val submitFocus = remember { FocusRequester() }

    LaunchedEffect(server.id) {
        for (attempt in 0 until 8) {
            yield()
            if (runCatching { userFocus.requestFocus() }.isSuccess) break
            delay(25)
        }
    }

    val isJellyfin = server.type == ServerType.JELLYFIN
    val brandAccent = if (isJellyfin) CineArkInfo else CineArkSuccess
    val brandAccentSoft = if (isJellyfin) CineArkInfoSoft else CineArkSuccessSoft
    val submitEnabled = user.isNotBlank() && !loginLoading
    val doSubmit: () -> Unit = {
        if (onLoginWithCleartext != null) {
            onLoginWithCleartext(user.trim(), pass, true)
        } else {
            onLogin(user.trim(), pass)
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        CinemaAmbientBackdrop()
        Box(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 48.dp, vertical = 28.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 520.dp)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        CinemaBrandBadge()
                        Text(
                            text = "账号登录",
                            style = MaterialTheme.typography.headlineMedium.copy(fontSize = 26.sp),
                            fontWeight = FontWeight.Bold,
                            color = ArkTextPrimary,
                        )
                    }
                    CinemaStatusPill(
                        text = if (isJellyfin) "Jellyfin" else "Emby",
                        tint = brandAccentSoft,
                        containerColor = brandAccent.copy(alpha = 0.16f),
                        borderColor = brandAccent.copy(alpha = 0.38f),
                    )
                }

                // 服务器身份卡（通透暖金玻璃）
                CinemaGlassCard(
                    warm = true,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    verticalSpacing = 0.dp,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .background(brandAccent.copy(alpha = 0.16f), TvServerBadgeShape)
                                .border(1.dp, brandAccent.copy(alpha = 0.38f), TvServerBadgeShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Image(
                                painter = painterResource(
                                    if (isJellyfin) R.drawable.ic_server_jellyfin else R.drawable.ic_server_emby,
                                ),
                                contentDescription = null,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.size(26.dp),
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = server.name.ifBlank { server.baseUrl },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = ArkTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = server.baseUrl,
                                style = MaterialTheme.typography.bodySmall,
                                color = ArkTextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                // 登录凭据毛玻璃卡片
                CinemaGlassCard(
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
                    verticalSpacing = 12.dp,
                ) {
                    ArkInputField(
                        value = user,
                        onValueChange = { user = it },
                        label = "用户名",
                        placeholder = "请输入账号用户名",
                        icon = Icons.Filled.Person,
                        ime = ImeAction.Next,
                        focusRequester = userFocus,
                        nextFocusRequester = passFocus,
                        tag = "login_username_field",
                    )
                    AccountPasswordField(
                        value = pass,
                        onValueChange = { pass = it },
                        focusRequester = passFocus,
                        nextFocusRequester = submitFocus,
                        onDone = { if (submitEnabled) doSubmit() },
                    )
                    if (!loginError.isNullOrBlank()) {
                        CinemaErrorBanner(text = loginError)
                    }
                    Spacer(Modifier.height(2.dp))
                    TvCinemaPrimaryButton(
                        text = if (loginLoading) "正在登录…" else "登录并连接",
                        leadingIcon = Icons.AutoMirrored.Rounded.Login,
                        loading = loginLoading,
                        enabled = submitEnabled,
                        onClick = doSubmit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(submitFocus),
                    )
                }
            }
        }
        GlobalHintText(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = TvHintSafeEndPadding, bottom = TvHintSafeBottomPadding),
            text = "确定键输入 · 返回键返回",
        )
    }
}
