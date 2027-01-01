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
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.ui.theme.ArkFocusSubText
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkSuccess
import app.cineark.tv.core.ui.theme.CineArkSuccessSoft
import app.cineark.tv.core.ui.theme.CineArkTextSubtle
import app.cineark.tv.core.ui.theme.CinemaErrorBanner
import app.cineark.tv.core.ui.theme.CinemaGlassCard
import app.cineark.tv.core.ui.theme.CinemaGlassWarmBorder
import app.cineark.tv.core.ui.theme.CinemaGlassWarmBrush
import app.cineark.tv.core.ui.theme.CinemaIconBadge
import app.cineark.tv.core.ui.theme.CinemaStatusPill
import app.cineark.tv.core.ui.theme.CinemaWarmText
import app.cineark.tv.core.ui.theme.TvCinemaFocusBorder
import app.cineark.tv.core.ui.theme.TvCinemaFocusGlassBrush
import app.cineark.tv.core.ui.theme.TvCinemaSecondaryButton
import app.cineark.tv.core.ui.theme.rememberOverlayReturnFocusGate
import app.cineark.tv.core.ui.theme.rememberTrackedFocusRequester
import app.cineark.tv.core.ui.theme.trackedFocusRequester
import app.cineark.tv.feature.settings.BackupQrMode
import app.cineark.tv.feature.settings.BackupQrOverlay
import kotlinx.coroutines.delay

private val TvStepChipShape = RoundedCornerShape(6.dp)
private val TvProtocolAccordionShape = RoundedCornerShape(13.dp)
private val TvSegmentTrackShape = RoundedCornerShape(11.dp)
private val TvSegmentItemShape = RoundedCornerShape(8.dp)

@OptIn(ExperimentalComposeUiApi::class)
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
    qrUrl: String?,
    onBack: (() -> Unit)?,
) {
    var showBackupRestoreQr by remember { mutableStateOf(false) }
    var hadBackupRestoreQr by remember { mutableStateOf(false) }
    var protocolExpanded by remember { mutableStateOf(false) }
    val protocolFocus = remember { FocusRequester() }
    val restoreFocus = rememberTrackedFocusRequester()
    var restoreFocused by remember { mutableStateOf(false) }
    val latestRestoreFocused by rememberUpdatedState(restoreFocused)
    val qrReturnGate = rememberOverlayReturnFocusGate(isOverlayOpen = showBackupRestoreQr) { restoreFocus }

    LaunchedEffect(showBackupRestoreQr) {
        if (showBackupRestoreQr) {
            hadBackupRestoreQr = true
        } else if (hadBackupRestoreQr) {
            val returnEpoch = qrReturnGate.currentEpoch()
            hadBackupRestoreQr = false
            try {
                if (latestRestoreFocused) return@LaunchedEffect
                for (attempt in 0 until 12) {
                    withFrameNanos { }
                    val ok = runCatching { restoreFocus.requester.requestFocus() }.isSuccess
                    withFrameNanos { }
                    if (ok && latestRestoreFocused) break
                    if (attempt >= 4) delay(20)
                }
            } finally {
                qrReturnGate.disarmReturn(returnEpoch)
            }
        }
    }

    val restoreAction: () -> Unit = {
        if (onConfirmRestoreData != null) showBackupRestoreQr = true else onRestoreBackup()
    }
    val serverTypeSummary = when (explicitType) {
        null -> "自动识别"
        ServerType.EMBY -> "Emby"
        ServerType.JELLYFIN -> "Jellyfin"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .focusProperties {
                enter = { qrReturnGate.resolveEnter(showBackupRestoreQr) }
            }
            .focusGroup()
            .padding(horizontal = 56.dp, vertical = 26.dp)
            .testTag("add_account_root"),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        // 顶部统一标题栏：将左右两张功能卡片的顶边与底边完全拉齐
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            AddAccountBrandRow()
            Text(
                text = "添加账号",
                style = MaterialTheme.typography.headlineSmall.copy(fontSize = 24.sp),
                fontWeight = FontWeight.Bold,
                color = ArkTextPrimary,
            )
            Text(
                text = "支持 Emby 与 Jellyfin，自动探测节点",
                style = MaterialTheme.typography.bodySmall,
                color = ArkTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        // 左右等高双栏：扫码登录卡与遥控器手动连接卡严格等高、顶底对齐
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            horizontalArrangement = Arrangement.spacedBy(28.dp),
            verticalAlignment = Alignment.Top,
        ) {
            // 左栏：毛玻璃扫码舞台
            CinemaGlassCard(
                modifier = Modifier
                    .width(332.dp)
                    .fillMaxHeight(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
                verticalSpacing = 12.dp,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CinemaIconBadge(icon = Icons.Rounded.QrCodeScanner, size = 30.dp, iconSize = 16.dp)
                        Text(
                            text = "用手机扫码登录",
                            style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp),
                            fontWeight = FontWeight.SemiBold,
                            color = ArkTextPrimary,
                        )
                    }
                    CinemaStatusPill(
                        text = "局域网",
                        tint = CineArkSuccessSoft,
                        containerColor = CineArkSuccess.copy(alpha = 0.16f),
                        borderColor = CineArkSuccess.copy(alpha = 0.38f),
                    )
                }

                Spacer(Modifier.weight(1f))

                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    QrCodeImage(
                        content = qrUrl,
                        modifier = Modifier.size(180.dp),
                    )
                }

                Spacer(Modifier.weight(1f))

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "同 Wi-Fi 手机扫码填写，电视自动完成登录",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                        color = ArkTextSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TvQrStepChip("1. 扫码")
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = CineArkTextSubtle,
                            modifier = Modifier.size(13.dp),
                        )
                        TvQrStepChip("2. 填凭据")
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = CineArkTextSubtle,
                            modifier = Modifier.size(13.dp),
                        )
                        TvQrStepChip("3. 自动登录")
                    }
                }
            }

            // 右栏：毛玻璃手动登录表单卡片（外框与左栏等高，内容超出时内部平滑滚动）
            CinemaGlassCard(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                contentPadding = PaddingValues(horizontal = 22.dp, vertical = 18.dp),
                verticalSpacing = 10.dp,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "或使用遥控器手动连接",
                        style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp),
                        fontWeight = FontWeight.SemiBold,
                        color = ArkTextPrimary,
                    )
                    TvCinemaSecondaryButton(
                        text = "恢复备份",
                        leadingIcon = Icons.Rounded.Restore,
                        showIdleBorder = false,
                        height = 34.dp,
                        onClick = restoreAction,
                        modifier = Modifier
                            .trackedFocusRequester(restoreFocus)
                            .onFocusChanged { restoreFocused = it.isFocused || it.hasFocus },
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    ArkInputField(
                        value = baseUrl,
                        onValueChange = onBaseUrlChange,
                        label = "服务器地址",
                        placeholder = "如 https://emby.example.com:8096",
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
                        nextFocusRequester = protocolFocus,
                        onDone = { if (submitEnabled) onSubmitLogin() },
                    )

                    // 服务器协议类型（默认折叠，支持遥控器展开与 3 段切换）
                    TvServerProtocolAccordion(
                        expanded = protocolExpanded,
                        explicitType = explicitType,
                        summary = serverTypeSummary,
                        focusRequester = protocolFocus,
                        onToggleExpanded = { protocolExpanded = !protocolExpanded },
                        onSelectServerType = onSelectServerType,
                    )
                }

                if (!loginError.isNullOrBlank()) {
                    CinemaErrorBanner(text = loginError)
                }

                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    AddAccountSubmitButton(
                        text = if (loginLoading) "连接中…" else "连接并登录",
                        onClick = onSubmitLogin,
                        enabled = submitEnabled,
                        loading = loginLoading,
                        modifier = Modifier
                            .focusRequester(submitFocus)
                            .testTag("login_submit_button"),
                    )
                    Text(
                        text = "确定键编辑 · 返回键退出",
                        style = MaterialTheme.typography.labelSmall,
                        color = CineArkTextSubtle,
                        maxLines = 1,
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

@Composable
private fun TvQrStepChip(text: String) {
    Box(
        modifier = Modifier
            .background(Color.White.copy(alpha = 0.08f), TvStepChipShape)
            .padding(horizontal = 7.dp, vertical = 3.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
            color = ArkTextSecondary,
        )
    }
}

@Composable
private fun TvServerProtocolAccordion(
    expanded: Boolean,
    explicitType: ServerType?,
    summary: String,
    focusRequester: FocusRequester,
    onToggleExpanded: () -> Unit,
    onSelectServerType: (ServerType?) -> Unit,
) {
    var headerFocused by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color.White.copy(alpha = 0.045f), TvProtocolAccordionShape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (headerFocused) {
                        Modifier
                            .background(TvCinemaFocusGlassBrush, TvProtocolAccordionShape)
                            .border(2.dp, TvCinemaFocusBorder, TvProtocolAccordionShape)
                    } else {
                        Modifier
                    },
                )
                .focusRequester(focusRequester)
                .onFocusChanged { headerFocused = it.isFocused || it.hasFocus }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onToggleExpanded,
                )
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CinemaIconBadge(
                icon = Icons.Rounded.Tune,
                tint = if (headerFocused || expanded || explicitType != null) CineArkGoldLight else ArkTextSecondary,
                containerColor = if (headerFocused || expanded || explicitType != null) {
                    CineArkGoldLight.copy(alpha = if (headerFocused) 0.22f else 0.16f)
                } else {
                    Color.White.copy(alpha = 0.08f)
                },
                borderColor = if (headerFocused) CineArkGoldLight.copy(alpha = 0.50f) else CineArkGlassBorder,
                size = 30.dp,
                iconSize = 16.dp,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "服务器协议类型",
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp),
                    fontWeight = FontWeight.SemiBold,
                    color = if (headerFocused) ArkFocusText else ArkTextPrimary,
                )
                Text(
                    text = "当前：$summary（反代误判时可指定）",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                    color = if (headerFocused) ArkFocusSubText else ArkTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                contentDescription = null,
                tint = if (headerFocused) CineArkGoldLight else ArkTextSecondary,
                modifier = Modifier.size(20.dp),
            )
        }

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(tween(160)) + fadeIn(tween(140)),
            exit = shrinkVertically(tween(140)) + fadeOut(tween(110)),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, bottom = 10.dp, top = 4.dp)
                    .background(CineArkBg.copy(alpha = 0.85f), TvSegmentTrackShape)
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val options: List<Pair<ServerType?, String>> = listOf(
                    null to "自动识别",
                    ServerType.EMBY to "Emby",
                    ServerType.JELLYFIN to "Jellyfin",
                )
                options.forEach { (typeVal, label) ->
                    TvProtocolSegmentItem(
                        label = label,
                        selected = explicitType == typeVal,
                        onClick = { onSelectServerType(typeVal) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun TvProtocolSegmentItem(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .height(36.dp)
            .then(
                when {
                    focused -> Modifier
                        .background(TvCinemaFocusGlassBrush, TvSegmentItemShape)
                        .border(2.dp, TvCinemaFocusBorder, TvSegmentItemShape)
                    selected -> Modifier
                        .background(CinemaGlassWarmBrush, TvSegmentItemShape)
                        .border(1.dp, CinemaGlassWarmBorder, TvSegmentItemShape)
                    else -> Modifier.background(Color.Transparent, TvSegmentItemShape)
                },
            )
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp),
            fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium,
            color = when {
                focused -> ArkFocusText
                selected -> CinemaWarmText
                else -> ArkTextSecondary
            },
            maxLines = 1,
        )
    }
}
