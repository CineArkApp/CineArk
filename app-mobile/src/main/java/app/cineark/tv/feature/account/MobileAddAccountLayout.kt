package app.cineark.tv.feature.account

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.adaptive.ArkCompactBackButton
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.adaptive.resolveShouldShowPageBackButton
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkBorderStrong
import app.cineark.tv.feature.settings.rememberMobileBackupActions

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
    onBack: (() -> Unit)?,
    cleartextLabel: String = "明文 HTTP: 仅限内网直连",
    onToggleCleartext: () -> Unit = {},
) {
    val mobileBackup = rememberMobileBackupActions(onConfirmRestoreData)
    val restoreAction = mobileBackup.open
    val profile = LocalArkUiProfile.current
    Column(
        modifier = Modifier
            .align(Alignment.TopCenter)
            .then(if (!profile.isMobileLayout) Modifier.widthIn(max = 560.dp) else Modifier)
            .fillMaxSize()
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
            AddAccountBrandRow()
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
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AddAccountSubmitButton(
                text = "连接并登录",
                onClick = onSubmitLogin,
                enabled = submitEnabled,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(submitFocus)
                    .testTag("login_submit_button"),
            )
            AddAccountGhostPill(
                text = serverTypeLabel,
                onClick = onCycleServerType,
                modifier = Modifier.fillMaxWidth(),
            )
            AddAccountGhostPill(
                text = cleartextLabel,
                onClick = onToggleCleartext,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(Modifier.weight(1f).height(1.dp).background(CineArkBorderStrong.copy(alpha = 0.55f)))
                Text("或", style = MaterialTheme.typography.labelSmall, color = ArkTextSecondary)
                Box(Modifier.weight(1f).height(1.dp).background(CineArkBorderStrong.copy(alpha = 0.55f)))
            }
            AddAccountGhostPill(
                text = "从备份恢复",
                onClick = restoreAction,
                modifier = Modifier.fillMaxWidth(),
            )
            if (localBackupExists) {
                AddAccountGhostPill(
                    text = "恢复旧备份",
                    onClick = mobileBackup.restoreLegacy,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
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
                )
            }
        }
    }
}
