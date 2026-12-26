package app.cineark.tv.feature.account

import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import app.cineark.tv.core.ui.adaptive.ArkCompactBackButton
import app.cineark.tv.core.ui.adaptive.ArkTextField
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.adaptive.resolveShouldShowPageBackButton
import app.cineark.tv.core.ui.adaptive.resolveShouldShowQrLogin
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.R
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.ui.theme.ArkAccentGold
import app.cineark.tv.core.ui.theme.ArkBgDeep
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkHintGrey
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CardIdleBg
import app.cineark.tv.core.ui.theme.CineArkBorderStrong
import app.cineark.tv.core.ui.theme.CineArkControlHover
import app.cineark.tv.core.ui.theme.CineArkControlIdle
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkSurfaceDisabled
import app.cineark.tv.core.ui.theme.CineArkTextDim
import app.cineark.tv.core.ui.theme.TvCardBorder
import app.cineark.tv.feature.state.MainUiState
import app.cineark.tv.feature.settings.BackupQrMode
import app.cineark.tv.feature.settings.BackupQrOverlay
import app.cineark.tv.feature.settings.rememberMobileBackupActions

private val AddAccountLogoShape = RoundedCornerShape(6.dp)
internal val AddAccountFieldShape = RoundedCornerShape(12.dp)
internal val AddAccountPillShape = RoundedCornerShape(percent = 50)
internal val AddAccountQrShape = RoundedCornerShape(8.dp)
internal val AddAccountScaleSpec = spring<Float>(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = 700f,
)

/**
 * 添加账号页。
 *
 * 布局说明：
 *   标题「添加账号」；左栏「用手机扫码登录」+ 二维码 + 底部「恢复备份」；
 *   右栏手动表单：服务器地址 / 用户名 / 密码 +「连接并登录」。
 *   包含服务器地址、用户名、密码输入区与局域网扫码登录入口。
 *   login_password_field / login_submit_button —— 通过 testTag 标记关键输入与提交控件。
 *
 * 业务对接：调用 ServerRepository.addServer + login（Jellyfin / Emby）。
 * 局域网二维码由本地 HTTP 登录服务实时生成。
 */
@Composable
fun AddAccountScreen(
    state: MainUiState,
    onAdd: (name: String, baseUrl: String, type: ServerType) -> Unit,
    onLogin: (name: String, baseUrl: String, type: ServerType, user: String, pass: String) -> Unit,
    onDone: () -> Unit,
    onRestoreBackup: () -> Unit = {},
    onConfirmRestoreData: (suspend (app.cineark.tv.core.data.backup.BackupManager.RestoreData) -> Result<app.cineark.tv.core.data.backup.BackupManager.BackupResult>)? = null,
    localBackupExists: Boolean = false,
    qrUrl: String? = null,
    onQrStart: () -> Unit = {},
    onLoginWithTypeMode: ((name: String, baseUrl: String, explicitType: ServerType?, user: String, pass: String) -> Unit)? = null,
    modifier: Modifier = Modifier,
    qrOnly: Boolean = false,
    onBack: (() -> Unit)? = null,
) {
    val profile = LocalArkUiProfile.current
    val dimens = LocalArkDimens.current
    var showBackupRestoreQr by remember { mutableStateOf(false) }
    var baseUrl by remember { mutableStateOf("") }
    // null = 自动探测（默认），也可手动切为 Emby / Jellyfin 绕过反代屏蔽探测导致的误判。
    var explicitType by remember { mutableStateOf<ServerType?>(null) }
    val serverTypeLabel = when (explicitType) {
        null -> "类型: 自动"
        ServerType.EMBY -> "类型: Emby"
        ServerType.JELLYFIN -> "类型: Jellyfin"
    }
    fun cycleServerType() {
        explicitType = when (explicitType) {
            null -> ServerType.EMBY
            ServerType.EMBY -> ServerType.JELLYFIN
            ServerType.JELLYFIN -> null
        }
    }
    val mobileBackup = rememberMobileBackupActions(onConfirmRestoreData)
    val restoreAction: () -> Unit = mobileBackup?.open ?: {
        if (onConfirmRestoreData != null) showBackupRestoreQr = true else onRestoreBackup()
    }
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    // 默认聚焦服务器地址浏览框（仅 TV 端自动获焦，避免手机端干扰布局）。
    val serverFocus = remember { FocusRequester() }
    val userFocus = remember { FocusRequester() }
    val passFocus = remember { FocusRequester() }
    val submitFocus = remember { FocusRequester() }
    var screenHasFocus by remember { mutableStateOf(false) }
    LaunchedEffect(profile.isTv) {
        if (!profile.isTv) return@LaunchedEffect
        for (attempt in 0 until 10) {
            yield()
            runCatching { serverFocus.requestFocus() }
            yield()
            if (screenHasFocus) break
            delay(25)
        }
    }
    // 仅 TV / Desktop 启动局域网扫码登录服务。
    val showQr = resolveShouldShowQrLogin(profile)
    LaunchedEffect(showQr) {
        if (showQr) onQrStart()
    }

    // 保留无 scheme 原始输入，交给 ServerRepository.resolveServerEndpoint 智能优先探测 HTTPS 再回退 HTTP。
    fun preparedLoginUrl(raw: String): String = raw.trim().trimEnd('/')

    fun submitLogin() {
        val url = preparedLoginUrl(baseUrl)
        val cleanUser = user.trim()
        if (onLoginWithTypeMode != null) {
            onLoginWithTypeMode("", url, explicitType, cleanUser, pass)
        } else {
            onLogin("", url, explicitType ?: ServerType.JELLYFIN, cleanUser, pass)
        }
    }

    val submitEnabled = baseUrl.isNotBlank() && user.isNotBlank() && !state.loginLoading

    // 固定 960×540dp 视口布局：不挂载 verticalScroll，不随焦点或错误文案上下跳动。
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ArkBgDeep)
            .onFocusChanged { screenHasFocus = it.hasFocus },
    ) {
        if (profile.isMobileLayout || !showQr) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxSize()
                    .then(if (!profile.isMobileLayout) Modifier.widthIn(max = 560.dp) else Modifier)
                    .horizontalDisplayCutoutPadding()
                    .verticalScroll(rememberScrollState())
                    .imePadding()
                    .navigationBarsPadding()
                    .padding(
                        start = 20.dp,
                        end = 20.dp,
                        top = rememberCompactTopSafePadding(extra = 10.dp),
                        bottom = 20.dp,
                    )
                    .testTag("add_account_root"),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (onBack != null && resolveShouldShowPageBackButton(profile)) {
                        ArkCompactBackButton(onClick = onBack)
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Image(
                            painter = painterResource(R.drawable.ic_cineark_mark),
                            contentDescription = "CineArk",
                            modifier = Modifier
                                .size(22.dp)
                                .clip(AddAccountLogoShape),
                        )
                        Text(
                            text = "CINEARK",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = 12.sp,
                                letterSpacing = 1.6.sp,
                            ),
                            fontWeight = FontWeight.ExtraBold,
                            color = CineArkGoldLight,
                            maxLines = 1,
                        )
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "添加账号",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = ArkTextPrimary,
                    )
                    Text(
                        "输入 Emby / Jellyfin 服务器信息",
                        style = MaterialTheme.typography.bodySmall,
                        color = ArkTextSecondary,
                    )
                }
                ArkInputField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    placeholder = "服务器地址（如 192.168.1.100:8096）",
                    icon = Icons.Filled.Dns,
                    ime = ImeAction.Next,
                    focusRequester = serverFocus,
                    nextFocusRequester = userFocus,
                    tag = "login_server_field",
                )
                ArkInputField(
                    value = user,
                    onValueChange = { user = it },
                    placeholder = "用户名",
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
                )
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    AddAccountSubmitButton(
                        text = "连接并登录",
                        onClick = ::submitLogin,
                        enabled = submitEnabled,
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(submitFocus)
                            .testTag("login_submit_button"),
                    )
                    AddAccountGhostPill(
                        text = serverTypeLabel,
                        onClick = ::cycleServerType,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (mobileBackup != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(1.dp)
                                    .background(CineArkBorderStrong.copy(alpha = 0.55f)),
                            )
                            Text(
                                text = "或",
                                style = MaterialTheme.typography.labelSmall,
                                color = ArkTextSecondary,
                            )
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(1.dp)
                                    .background(CineArkBorderStrong.copy(alpha = 0.55f)),
                            )
                        }
                    }
                    AddAccountGhostPill(
                        text = if (mobileBackup != null) "从备份恢复" else "恢复备份",
                        onClick = restoreAction,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (mobileBackup != null && localBackupExists) {
                        AddAccountGhostPill(
                            text = "恢复旧备份",
                            onClick = mobileBackup.restoreLegacy,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 32.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    when {
                        state.loginLoading -> CircularProgressIndicator(modifier = Modifier.size(24.dp))
                        state.loginError != null -> Text(
                            text = state.loginError,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        } else {
    Row(
        Modifier
            .fillMaxSize()
            .padding(
                horizontal = if (profile.isTv) 72.dp else dimens.pageMarginHorizontal,
                vertical = if (profile.isTv) 44.dp else 32.dp,
            )
            .testTag("add_account_root"),
        horizontalArrangement = Arrangement.spacedBy(if (profile.isTv) 64.dp else 40.dp),
        verticalAlignment = Alignment.Top,
    ) {
        // 左栏：CineArk 品牌标识 + 扫码登录（固定位置，二维码 196dp）。
        Column(
            modifier = Modifier.width(248.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_cineark_mark),
                    contentDescription = "CineArk",
                    modifier = Modifier
                        .size(22.dp)
                        .clip(AddAccountLogoShape),
                )
                Text(
                    text = "CINEARK",
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 12.sp,
                        letterSpacing = 1.6.sp,
                    ),
                    fontWeight = FontWeight.ExtraBold,
                    color = CineArkGoldLight,
                    maxLines = 1,
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "添加账号",
                style = MaterialTheme.typography.displaySmall.copy(fontSize = 38.sp),
                fontWeight = FontWeight.SemiBold,
                color = ArkTextPrimary,
            )
            Spacer(Modifier.height(18.dp))
            Text("用手机扫码登录", style = MaterialTheme.typography.titleMedium, color = ArkTextPrimary)
            Spacer(Modifier.height(8.dp))
            Text(
                "扫码在手机填写，电视自动登录。",
                style = MaterialTheme.typography.bodySmall,
                color = ArkTextSecondary,
            )
            Spacer(Modifier.height(20.dp))
            QrCodeImage(
                content = qrUrl,
                modifier = Modifier.size(196.dp),
            )
        }

        // 右栏：手动表单 + 固定高度操作行与状态槽（避免加载/报错撑开页面）。
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(top = 62.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            ArkInputField(
                value = baseUrl,
                onValueChange = { baseUrl = it },
                placeholder = "服务器地址（如 192.168.1.100:8096）",
                icon = Icons.Filled.Dns,
                ime = ImeAction.Next,
                focusRequester = serverFocus,
                nextFocusRequester = userFocus,
                tag = "login_server_field",
            )
            ArkInputField(
                value = user,
                onValueChange = { user = it },
                placeholder = "用户名",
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
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AddAccountSubmitButton(
                    text = "连接并登录",
                    onClick = ::submitLogin,
                    enabled = submitEnabled,
                    modifier = Modifier
                        .focusRequester(submitFocus)
                        .testTag("login_submit_button"),
                )
                AddAccountGhostPill(
                    text = serverTypeLabel,
                    onClick = ::cycleServerType,
                )
                AddAccountGhostPill(
                    text = if (mobileBackup != null) "从备份恢复" else "恢复备份",
                    onClick = restoreAction,
                )
            }
            if (mobileBackup != null && localBackupExists) {
                AddAccountGhostPill(
                    text = "恢复旧备份",
                    onClick = mobileBackup.restoreLegacy,
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 32.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                when {
                    state.loginLoading -> CircularProgressIndicator(modifier = Modifier.size(24.dp))
                    state.loginError != null -> Text(
                        text = state.loginError,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
    }
    if (showBackupRestoreQr && onConfirmRestoreData != null) {
        BackupQrOverlay(
            mode = BackupQrMode.RESTORE,
            onProvideExportSnapshot = { "" },
            onConfirmRestoreData = onConfirmRestoreData,
            onLocalRestoreFallback = {
                showBackupRestoreQr = false
                onRestoreBackup()
            },
            localBackupExists = localBackupExists,
            onDismiss = { showBackupRestoreQr = false },
        )
    }
    }
}

