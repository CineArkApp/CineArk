package app.cineark.tv.feature.account

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.ui.adaptive.ArkCompactBackButton
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.theme.ArkTextOnGold
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassDivider
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkInfo
import app.cineark.tv.core.ui.theme.CineArkInfoSoft
import app.cineark.tv.core.ui.theme.CineArkTextSubtle
import app.cineark.tv.core.ui.theme.CinemaCardShape
import app.cineark.tv.core.ui.theme.CinemaErrorBanner
import app.cineark.tv.core.ui.theme.CinemaGlassCard
import app.cineark.tv.core.ui.theme.CinemaGoldButtonBrush
import app.cineark.tv.core.ui.theme.CinemaIconBadge
import app.cineark.tv.core.ui.theme.CinemaStatusPill
import app.cineark.tv.feature.settings.rememberMobileBackupActions

private val SegmentTrackShape = RoundedCornerShape(12.dp)
private val SegmentItemShape = RoundedCornerShape(9.dp)

@Composable
internal fun BoxScope.DeviceAddAccountLayout(
    baseUrl: String,
    user: String,
    pass: String,
    explicitType: ServerType?,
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
    onSelectServerType: (ServerType?) -> Unit,
    onConfirmRestoreData: (suspend (app.cineark.tv.core.data.backup.BackupManager.RestoreData) -> Result<app.cineark.tv.core.data.backup.BackupManager.BackupResult>)?,
    onRestoreBackup: () -> Unit,
    onBack: (() -> Unit)?,
) {
    val mobileBackup = rememberMobileBackupActions(onConfirmRestoreData)
    val restoreAction = if (onConfirmRestoreData != null) mobileBackup.open else onRestoreBackup
    val legacyRestoreAction = if (onConfirmRestoreData != null) mobileBackup.restoreLegacy else onRestoreBackup
    val profile = LocalArkUiProfile.current
    var protocolExpanded by remember { mutableStateOf(false) }

    val serverTypeSummary = when (explicitType) {
        null -> "自动识别"
        ServerType.EMBY -> "Emby"
        ServerType.JELLYFIN -> "Jellyfin"
    }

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
                bottom = 28.dp,
            )
            .testTag("add_account_root"),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // 顶栏：返回圆钮 + 品牌微徽章
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (onBack != null) {
                ArkCompactBackButton(onClick = onBack)
            }
            AddAccountBrandRow()
        }

        // 页面主标题
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "添加账号",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = ArkTextPrimary,
            )
            Text(
                text = "连接 Emby 或 Jellyfin 媒体服务器，自动识别协议类型",
                style = MaterialTheme.typography.bodySmall,
                color = ArkTextSecondary,
            )
        }

        // 卡片 1：服务器与凭据表单
        CinemaGlassCard(
            contentPadding = PaddingValues(16.dp),
            verticalSpacing = 14.dp,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CinemaIconBadge(icon = Icons.Filled.Dns, size = 30.dp, iconSize = 16.dp)
                    Text(
                        text = "服务器与凭据",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = ArkTextPrimary,
                    )
                }
                CinemaStatusPill(
                    text = "Emby / Jellyfin",
                    tint = ArkTextSecondary,
                    containerColor = Color.White.copy(alpha = 0.07f),
                    borderColor = CineArkGlassBorder,
                )
            }

            ArkInputField(
                value = baseUrl,
                onValueChange = onBaseUrlChange,
                label = "服务器地址",
                placeholder = "https://emby.example.com:8096",
                icon = Icons.Filled.Dns,
                ime = ImeAction.Next,
                keyboardType = KeyboardType.Uri,
                focusRequester = serverFocus,
                nextFocusRequester = userFocus,
                tag = "login_server_field",
            )
            ArkInputField(
                value = user,
                onValueChange = onUserChange,
                label = "用户名",
                placeholder = "输入账号用户名",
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
                onDone = { if (submitEnabled) onSubmitLogin() },
            )

            if (!loginError.isNullOrBlank()) {
                CinemaErrorBanner(text = loginError)
            }

            AddAccountSubmitButton(
                text = if (loginLoading) "正在探测并连接…" else "连接并登录",
                onClick = onSubmitLogin,
                enabled = submitEnabled,
                loading = loginLoading,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(submitFocus)
                    .testTag("login_submit_button"),
            )
        }

        // 卡片 2：服务器协议类型（默认折叠，仅反代误判时展开指定）
        CinemaGlassCard(
            contentPadding = PaddingValues(0.dp),
            verticalSpacing = 0.dp,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { protocolExpanded = !protocolExpanded }
                    .padding(horizontal = 16.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CinemaIconBadge(
                    icon = Icons.Rounded.Tune,
                    tint = if (protocolExpanded || explicitType != null) CineArkGoldLight else ArkTextSecondary,
                    containerColor = if (protocolExpanded || explicitType != null) {
                        CineArkGoldLight.copy(alpha = 0.16f)
                    } else {
                        Color.White.copy(alpha = 0.08f)
                    },
                    borderColor = if (protocolExpanded || explicitType != null) {
                        CineArkGoldLight.copy(alpha = 0.36f)
                    } else {
                        CineArkGlassBorder
                    },
                    size = 34.dp,
                    iconSize = 17.dp,
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "服务器协议类型",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = ArkTextPrimary,
                    )
                    Text(
                        text = "当前：$serverTypeSummary · 反代误判时可指定",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                        color = ArkTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(
                    imageVector = if (protocolExpanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                    contentDescription = if (protocolExpanded) "收起协议类型" else "展开协议类型",
                    tint = ArkTextSecondary,
                    modifier = Modifier.size(20.dp),
                )
            }

            AnimatedVisibility(
                visible = protocolExpanded,
                enter = expandVertically(tween(180)) + fadeIn(tween(160)),
                exit = shrinkVertically(tween(150)) + fadeOut(tween(120)),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(CineArkGlassDivider),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                            .clip(SegmentTrackShape)
                            .background(CineArkBg.copy(alpha = 0.86f), SegmentTrackShape)
                            .border(1.dp, CineArkGlassBorder, SegmentTrackShape)
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val options: List<Pair<ServerType?, String>> = listOf(
                            null to "自动识别",
                            ServerType.EMBY to "Emby",
                            ServerType.JELLYFIN to "Jellyfin",
                        )
                        options.forEach { (typeVal, label) ->
                            val selected = explicitType == typeVal
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(36.dp)
                                    .clip(SegmentItemShape)
                                    .then(
                                        if (selected) Modifier.background(CinemaGoldButtonBrush, SegmentItemShape)
                                        else Modifier.background(Color.Transparent, SegmentItemShape),
                                    )
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                    ) { onSelectServerType(typeVal) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) ArkTextOnGold else ArkTextSecondary,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }

        // 卡片 3：从备份恢复
        CinemaGlassCard(
            shape = CinemaCardShape,
            contentPadding = PaddingValues(0.dp),
            verticalSpacing = 0.dp,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .arkInteractive(onClick = restoreAction)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CinemaIconBadge(
                    icon = Icons.Rounded.Restore,
                    tint = CineArkInfoSoft,
                    containerColor = CineArkInfo.copy(alpha = 0.16f),
                    borderColor = CineArkInfo.copy(alpha = 0.35f),
                    size = 36.dp,
                    iconSize = 18.dp,
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "从备份恢复",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = ArkTextPrimary,
                    )
                    Text(
                        text = "导入账号、多线路配置与播放偏好设置",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                        color = ArkTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = CineArkTextSubtle,
                    modifier = Modifier.size(20.dp),
                )
            }
            if (localBackupExists) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(CineArkGlassDivider),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color.White.copy(alpha = 0.025f))
                        .arkInteractive(onClick = legacyRestoreAction)
                        .padding(horizontal = 16.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "检测到本机旧版备份文件",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                        color = ArkTextSecondary,
                    )
                    Text(
                        text = "恢复旧备份",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = CineArkGoldLight,
                    )
                }
            }
        }
    }
}
