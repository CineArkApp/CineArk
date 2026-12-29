package app.cineark.tv.feature.account

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.theme.ArkBgDeep
import kotlinx.coroutines.delay
import kotlinx.coroutines.yield

internal val AddAccountLogoShape = RoundedCornerShape(6.dp)
internal val AddAccountFieldShape = RoundedCornerShape(12.dp)
internal val AddAccountPillShape = RoundedCornerShape(percent = 50)
internal val AddAccountQrShape = RoundedCornerShape(8.dp)
internal val AddAccountScaleSpec = spring<Float>(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = 700f,
)

@Composable
fun AddAccountScreen(
    loginLoading: Boolean,
    loginError: String?,
    onAdd: (name: String, baseUrl: String, type: ServerType) -> Unit,
    onLogin: (name: String, baseUrl: String, type: ServerType, user: String, pass: String) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    onRestoreBackup: () -> Unit = {},
    onConfirmRestoreData: (suspend (app.cineark.tv.core.data.backup.BackupManager.RestoreData) -> Result<app.cineark.tv.core.data.backup.BackupManager.BackupResult>)? = null,
    localBackupExists: Boolean = false,
    qrUrl: String? = null,
    onLoginWithTypeMode: ((name: String, baseUrl: String, explicitType: ServerType?, user: String, pass: String) -> Unit)? = null,
    onLoginWithOptions: ((name: String, baseUrl: String, explicitType: ServerType?, allowInsecureHttp: Boolean, user: String, pass: String) -> Unit)? = null,
    onBack: (() -> Unit)? = null,
) {
    val profile = LocalArkUiProfile.current
    var baseUrl by remember { mutableStateOf("") }
    // null = 自动探测（默认），也可手动切为 Emby / Jellyfin 绕过反代屏蔽探测导致的误判。
    var explicitType by remember { mutableStateOf<ServerType?>(null) }
    var allowInsecureHttp by remember { mutableStateOf(false) }
    val serverTypeLabel = when (explicitType) {
        null -> "类型: 自动"
        ServerType.EMBY -> "类型: Emby"
        ServerType.JELLYFIN -> "类型: Jellyfin"
    }
    val cleartextLabel = if (allowInsecureHttp) "明文HTTP: 允许" else "明文HTTP: 仅内网"
    fun cycleServerType() {
        explicitType = when (explicitType) {
            null -> ServerType.EMBY
            ServerType.EMBY -> ServerType.JELLYFIN
            ServerType.JELLYFIN -> null
        }
    }
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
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
    fun submitLogin() {
        val url = baseUrl.trim().trimEnd('/')
        val cleanUser = user.trim()
        when {
            onLoginWithOptions != null -> onLoginWithOptions("", url, explicitType, allowInsecureHttp, cleanUser, pass)
            onLoginWithTypeMode != null -> onLoginWithTypeMode("", url, explicitType, cleanUser, pass)
            else -> onLogin("", url, explicitType ?: ServerType.JELLYFIN, cleanUser, pass)
        }
    }

    val submitEnabled = baseUrl.isNotBlank() && user.isNotBlank() && !loginLoading

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ArkBgDeep)
            .onFocusChanged { screenHasFocus = it.hasFocus },
    ) {
        DeviceAddAccountLayout(
            baseUrl = baseUrl, user = user, pass = pass,
            serverTypeLabel = serverTypeLabel, submitEnabled = submitEnabled,
            loginLoading = loginLoading, loginError = loginError,
            localBackupExists = localBackupExists, qrUrl = qrUrl,
            serverFocus = serverFocus, userFocus = userFocus,
            passFocus = passFocus, submitFocus = submitFocus,
            onBaseUrlChange = { baseUrl = it }, onUserChange = { user = it },
            onPassChange = { pass = it }, onSubmitLogin = ::submitLogin,
            onCycleServerType = ::cycleServerType,
            cleartextLabel = cleartextLabel,
            onToggleCleartext = { allowInsecureHttp = !allowInsecureHttp },
            onConfirmRestoreData = onConfirmRestoreData, onRestoreBackup = onRestoreBackup,
            onBack = onBack,
        )
    }
}
