package app.cineark.tv.feature.account

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.feature.settings.BackupQrMode
import app.cineark.tv.feature.settings.BackupQrOverlay
import kotlinx.coroutines.delay

@OptIn(ExperimentalComposeUiApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun BoxScope.DeviceAddAccountLayout(
    baseUrl: String,
    user: String,
    pass: String,
    serverTypeLabel: String,
    submitEnabled: Boolean,
    loginLoading: Boolean,
    loginError: String?,
    localBackupExists: Boolean,
    serverFocus: FocusRequester,
    userFocus: FocusRequester,
    passFocus: FocusRequester,
    submitFocus: FocusRequester,
    onBaseUrlChange: (String) -> Unit,
    onUserChange: (String) -> Unit,
    onPassChange: (String) -> Unit,
    onSubmitLogin: () -> Unit,
    onCycleServerType: () -> Unit,
    onConfirmRestoreData: (suspend (app.cineark.tv.core.data.backup.BackupManager.RestoreData) -> Result<app.cineark.tv.core.data.backup.BackupManager.BackupResult>)?,
    onRestoreBackup: () -> Unit,
    qrUrl: String?,
    onBack: (() -> Unit)?,
    cleartextLabel: String = "明文HTTP: 仅内网",
    onToggleCleartext: () -> Unit = {},
) {
    var showBackupRestoreQr by remember { mutableStateOf(false) }
    var hadBackupRestoreQr by remember { mutableStateOf(false) }
    val cleartextFocus = remember { FocusRequester() }
    val restoreFocus = remember { FocusRequester() }
    var restoreFocused by remember { mutableStateOf(false) }
    val latestRestoreFocused by rememberUpdatedState(restoreFocused)
    LaunchedEffect(showBackupRestoreQr) {
        if (showBackupRestoreQr) {
            hadBackupRestoreQr = true
        } else if (hadBackupRestoreQr) {
            hadBackupRestoreQr = false
            for (attempt in 0 until 12) {
                withFrameNanos { }
                val ok = runCatching { restoreFocus.requestFocus() }.isSuccess
                withFrameNanos { }
                if (ok && latestRestoreFocused) break
                if (attempt >= 4) delay(20)
            }
        }
    }
    val restoreAction: () -> Unit = {
        if (onConfirmRestoreData != null) showBackupRestoreQr = true else onRestoreBackup()
    }
    val profile = LocalArkUiProfile.current
    val dimens = LocalArkDimens.current
    Row(
        Modifier
            .fillMaxSize()
            .focusProperties {
                enter = { if (showBackupRestoreQr) FocusRequester.Cancel else FocusRequester.Default }
            }
            .focusGroup()
            .padding(
                horizontal = if (profile.isTv) 72.dp else dimens.pageMarginHorizontal,
                vertical = if (profile.isTv) 44.dp else 32.dp,
            )
            .testTag("add_account_root"),
        horizontalArrangement = Arrangement.spacedBy(if (profile.isTv) 64.dp else 40.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(modifier = Modifier.width(248.dp)) {
            AddAccountBrandRow()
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
            Text("扫码在手机填写，电视自动登录。", style = MaterialTheme.typography.bodySmall, color = ArkTextSecondary)
            Spacer(Modifier.height(20.dp))
            QrCodeImage(content = qrUrl, modifier = Modifier.size(196.dp))
        }
        Column(
            modifier = Modifier.weight(1f).padding(top = 62.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            ArkInputField(
                value = baseUrl,
                onValueChange = onBaseUrlChange,
                placeholder = "服务器地址（如 192.168.1.100:8096）",
                icon = Icons.Filled.Dns,
                ime = ImeAction.Next,
                focusRequester = serverFocus,
                nextFocusRequester = userFocus,
                tag = "login_server_field",
            )
            ArkInputField(
                value = user,
                onValueChange = onUserChange,
                placeholder = "用户名",
                icon = Icons.Filled.Person,
                ime = ImeAction.Next,
                focusRequester = userFocus,
                nextFocusRequester = passFocus,
                tag = "login_username_field",
            )
            AccountPasswordField(
                value = pass,
                onValueChange = onPassChange,
                focusRequester = passFocus,
                nextFocusRequester = submitFocus,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AddAccountSubmitButton(
                    text = "连接并登录",
                    onClick = onSubmitLogin,
                    enabled = submitEnabled,
                    modifier = Modifier
                        .focusRequester(submitFocus)
                        .testTag("login_submit_button"),
                )
                AddAccountGhostPill(text = serverTypeLabel, onClick = onCycleServerType)
                AddAccountGhostPill(
                    text = cleartextLabel,
                    onClick = onToggleCleartext,
                    modifier = Modifier
                        .focusRequester(cleartextFocus)
                        .focusProperties { right = restoreFocus },
                )
                AddAccountGhostPill(
                    text = "恢复备份",
                    onClick = restoreAction,
                    modifier = Modifier
                        .focusRequester(restoreFocus)
                        .focusProperties { left = cleartextFocus }
                        .onFocusChanged { restoreFocused = it.isFocused || it.hasFocus },
                )
            }
            Box(
                modifier = Modifier.fillMaxWidth().heightIn(min = 32.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                when {
                    loginLoading -> CircularProgressIndicator(modifier = Modifier.size(24.dp))
                    loginError != null -> Text(
                        text = loginError,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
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
