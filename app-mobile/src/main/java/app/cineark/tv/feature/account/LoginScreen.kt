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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.R
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.ui.adaptive.ArkCompactBackButton
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkInfo
import app.cineark.tv.core.ui.theme.CineArkInfoSoft
import app.cineark.tv.core.ui.theme.CineArkSuccess
import app.cineark.tv.core.ui.theme.CineArkSuccessSoft
import app.cineark.tv.core.ui.theme.CinemaAmbientBackdrop
import app.cineark.tv.core.ui.theme.CinemaBrandBadge
import app.cineark.tv.core.ui.theme.CinemaErrorBanner
import app.cineark.tv.core.ui.theme.CinemaGlassCard
import app.cineark.tv.core.ui.theme.CinemaPrimaryButton
import app.cineark.tv.core.ui.theme.CinemaStatusPill
import app.cineark.tv.feature.server.MediaServer

private val LoginBrandIconShape = RoundedCornerShape(14.dp)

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
 * 影院毛玻璃双卡布局（顶部服务器身份暖金卡 + 下方凭据输入卡），移除多余 HTTP 开关。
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
    val passFocus = remember { FocusRequester() }
    val isEmby = server.type == ServerType.EMBY
    val brandIconRes = if (isEmby) R.drawable.ic_server_emby else R.drawable.ic_server_jellyfin
    val badgeTint = if (isEmby) CineArkSuccessSoft else CineArkInfoSoft
    val badgeColor = if (isEmby) CineArkSuccess else CineArkInfo
    val canSubmit = user.isNotBlank() && !loginLoading

    fun submit() {
        val cleanUser = user.trim()
        if (onLoginWithCleartext != null) {
            onLoginWithCleartext(cleanUser, pass, true)
        } else {
            onLogin(cleanUser, pass)
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        CinemaAmbientBackdrop()
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .then(if (!profile.isMobileLayout) Modifier.widthIn(max = 520.dp) else Modifier)
                .fillMaxSize()
                .horizontalDisplayCutoutPadding()
                .imePadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(
                    start = 20.dp,
                    end = 20.dp,
                    top = rememberCompactTopSafePadding(extra = 10.dp),
                    bottom = 28.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ArkCompactBackButton(onClick = onBack)
                CinemaBrandBadge()
            }

            // 顶部服务器身份暖金玻璃卡
            CinemaGlassCard(
                warm = true,
                contentPadding = PaddingValues(16.dp),
                verticalSpacing = 0.dp,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .background(badgeColor.copy(alpha = 0.16f), LoginBrandIconShape)
                            .border(1.dp, badgeColor.copy(alpha = 0.42f), LoginBrandIconShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            painter = painterResource(brandIconRes),
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = server.name.ifBlank { server.baseUrl },
                                style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.5.sp),
                                fontWeight = FontWeight.Bold,
                                color = ArkTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            CinemaStatusPill(
                                text = if (isEmby) "Emby" else "Jellyfin",
                                tint = badgeTint,
                                containerColor = badgeColor.copy(alpha = 0.18f),
                                borderColor = badgeColor.copy(alpha = 0.40f),
                            )
                        }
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

            // 凭据表单毛玻璃卡
            CinemaGlassCard(
                contentPadding = PaddingValues(16.dp),
                verticalSpacing = 14.dp,
            ) {
                Text(
                    text = "账号凭据",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = ArkTextPrimary,
                )
                ArkInputField(
                    value = user,
                    onValueChange = { user = it },
                    label = "用户名",
                    placeholder = "输入服务器用户名",
                    icon = Icons.Filled.Person,
                    ime = ImeAction.Next,
                    nextFocusRequester = passFocus,
                )
                AccountPasswordField(
                    value = pass,
                    onValueChange = { pass = it },
                    focusRequester = passFocus,
                    onDone = { if (canSubmit) submit() },
                )
                if (!loginError.isNullOrBlank()) {
                    CinemaErrorBanner(text = loginError)
                }
                CinemaPrimaryButton(
                    text = if (loginLoading) "正在登录…" else "登录此服务器",
                    onClick = ::submit,
                    enabled = canSubmit,
                    loading = loginLoading,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
