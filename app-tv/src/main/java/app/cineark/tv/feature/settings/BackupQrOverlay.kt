package app.cineark.tv.feature.settings

import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.data.backup.BackupManager
import app.cineark.tv.core.data.backup.BackupTransferServer
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.theme.ArkAccentGold
import app.cineark.tv.core.ui.theme.ArkBtnUnfocused
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkHintGrey
import app.cineark.tv.core.ui.theme.ArkTextOnGold
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkError
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkScrimHeavy
import app.cineark.tv.core.ui.theme.CineArkTextBody
import app.cineark.tv.core.ui.theme.CineArkWarning
import app.cineark.tv.core.ui.theme.CinemaGlassWarmBorder
import app.cineark.tv.core.ui.theme.CinemaGlassWarmBrush
import app.cineark.tv.core.ui.theme.CinemaGoldButtonBrush
import app.cineark.tv.core.ui.theme.CinemaPrimaryFocusBorder
import app.cineark.tv.core.ui.theme.PanelBg
import app.cineark.tv.core.ui.theme.encodeQrBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val BackupDialogShape = RoundedCornerShape(24.dp)
private val BackupQrBoxShape = RoundedCornerShape(14.dp)
private val BackupPillShape = RoundedCornerShape(percent = 50)
private val BackupFocusScaleSpec = spring<Float>(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = 700f,
)

enum class BackupQrMode { EXPORT, RESTORE }

private sealed interface BackupQrUiState {
    data object Starting : BackupQrUiState
    data class ShowingQr(val url: String, val hint: String) : BackupQrUiState
    data class ConfirmRestore(val data: BackupManager.RestoreData) : BackupQrUiState
    data object Restoring : BackupQrUiState
    data class Error(val message: String) : BackupQrUiState
}

/**
 * 手机扫码备份/恢复全屏面板。
 *
 * - [BackupQrMode.EXPORT]：展示二维码，手机扫码后点击下载即时生成备份。
 * - [BackupQrMode.RESTORE]：展示二维码，手机上传备份文件并在电视端弹出「备份已验证」，
 *   仅在用户按下「确认覆盖」后才实际写入数据库与设置存储。
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun BackupQrOverlay(
    mode: BackupQrMode,
    onProvideExportSnapshot: suspend () -> String,
    onConfirmRestoreData: suspend (BackupManager.RestoreData) -> Result<BackupManager.BackupResult>,
    modifier: Modifier = Modifier,
    onLocalRestoreFallback: (() -> Unit)? = null,
    localBackupExists: Boolean = false,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var sessionTick by remember { mutableIntStateOf(0) }
    var uiState by remember { mutableStateOf<BackupQrUiState>(BackupQrUiState.Starting) }
    // 恢复期间保持拦截返回键并吞掉事件，防止落穿到外层退出当前页面中断恢复。
    ArkBackHandler(enabled = true) {
        if (uiState !is BackupQrUiState.Restoring) onDismiss()
    }
    val server = remember { BackupTransferServer() }

    LaunchedEffect(mode, sessionTick) {
        uiState = BackupQrUiState.Starting
        val url = withContext(Dispatchers.IO) {
            if (mode == BackupQrMode.EXPORT) {
                server.startExport(
                    snapshotProvider = onProvideExportSnapshot,
                    onEvent = { ev ->
                        when (ev) {
                            is BackupTransferServer.Event.DownloadGenerating -> {
                                val cur = uiState
                                if (cur is BackupQrUiState.ShowingQr) {
                                    uiState = cur.copy(hint = "生成中…")
                                }
                            }
                            is BackupTransferServer.Event.DownloadStarted -> {
                                val cur = uiState
                                if (cur is BackupQrUiState.ShowingQr) {
                                    uiState = cur.copy(hint = "已开始下载（${(ev.sizeBytes / 1024).coerceAtLeast(1)} KB）")
                                }
                            }
                            is BackupTransferServer.Event.Expired -> {
                                uiState = BackupQrUiState.Error(ev.message)
                            }
                            is BackupTransferServer.Event.Error -> {
                                uiState = BackupQrUiState.Error(ev.message)
                            }
                            else -> Unit
                        }
                    },
                )
            } else {
                server.startRestore(
                    onEvent = { ev ->
                        when (ev) {
                            is BackupTransferServer.Event.ValidatingUpload -> {
                                val cur = uiState
                                if (cur is BackupQrUiState.ShowingQr) {
                                    uiState = cur.copy(hint = "校验中…")
                                }
                            }
                            is BackupTransferServer.Event.Uploaded -> {
                                server.stop()
                                uiState = BackupQrUiState.ConfirmRestore(ev.data)
                            }
                            is BackupTransferServer.Event.Expired -> {
                                uiState = BackupQrUiState.Error(ev.message)
                            }
                            is BackupTransferServer.Event.Error -> {
                                uiState = BackupQrUiState.Error(ev.message)
                            }
                            else -> Unit
                        }
                    },
                )
            }
        }
        if (url.isBlank()) {
            uiState = BackupQrUiState.Error("二维码生成失败，请重试。")
        } else if (uiState is BackupQrUiState.Starting) {
            val defaultHint = if (mode == BackupQrMode.EXPORT) {
                "手机扫码后点击下载。"
            } else {
                "上传后需在电视确认。"
            }
            uiState = BackupQrUiState.ShowingQr(url, defaultHint)
        }
    }
    DisposableEffect(mode, sessionTick) {
        onDispose { server.stop() }
    }
    DisposableEffect(Unit) {
        onDispose { server.shutdown() }
    }

    val profile = LocalArkUiProfile.current
    val primaryFocus = remember { FocusRequester() }
    var primaryFocused by remember { mutableStateOf(false) }
    LaunchedEffect(uiState::class, profile.isTv) {
        if (!profile.isTv) return@LaunchedEffect
        primaryFocused = false
        for (attempt in 0 until 10) {
            withFrameNanos { }
            val ok = runCatching { primaryFocus.requestFocus() }.isSuccess
            withFrameNanos { }
            if (ok && primaryFocused) break
            if (attempt >= 4) kotlinx.coroutines.delay(16)
        }
    }

    Box(
        modifier
            .fillMaxSize()
            .background(CineArkScrimHeavy)
            .pointerInput(Unit) { detectTapGestures {} }
            .focusProperties { exit = { FocusRequester.Cancel } }
            .focusGroup()
            .displayCutoutPadding()
            .navigationBarsPadding()
            .padding(vertical = if (profile.isTv) 0.dp else 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .then(
                    if (profile.isTv) {
                        Modifier.width(520.dp)
                    } else {
                        Modifier.fillMaxWidth(0.92f).widthIn(max = 460.dp)
                    },
                )
                .clip(BackupDialogShape)
                .background(PanelBg)
                .border(1.dp, CineArkGlassBorder, BackupDialogShape)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = if (profile.isTv) 36.dp else 22.dp, vertical = if (profile.isTv) 32.dp else 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = if (mode == BackupQrMode.EXPORT) "下载备份" else "恢复备份",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = ArkTextPrimary,
            )
            when (val st = uiState) {
                is BackupQrUiState.Starting -> {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(
                            color = ArkAccentGold,
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 2.5.dp,
                        )
                        Text("正在启动…", style = MaterialTheme.typography.bodyMedium, color = ArkTextSecondary)
                    }
                    BackupQrPill(
                        text = "取消",
                        primary = false,
                        focusRequester = primaryFocus,
                        onFocusChangedState = { primaryFocused = it },
                        onClick = onDismiss,
                    )
                }
                is BackupQrUiState.ShowingQr -> {
                    Text(
                        text = if (mode == BackupQrMode.EXPORT) "同一局域网手机扫码下载" else "手机扫码上传备份",
                        style = MaterialTheme.typography.bodyMedium,
                        color = CineArkTextBody,
                    )
                    val qrBitmap by produceState<android.graphics.Bitmap?>(null, st.url) {
                        value = withContext(Dispatchers.Default) {
                            runCatching { encodeQrBitmap(st.url) }.getOrNull()
                        }
                    }
                    Box(
                        Modifier
                            .size(196.dp)
                            .clip(BackupQrBoxShape)
                            .background(Color.White)
                            .padding(12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        val bmp = qrBitmap
                        if (bmp != null) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = if (mode == BackupQrMode.EXPORT) "下载备份二维码" else "恢复备份二维码",
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            CircularProgressIndicator(color = CineArkBg, modifier = Modifier.size(28.dp))
                        }
                    }
                    Text(
                        text = st.url,
                        style = MaterialTheme.typography.labelSmall,
                        color = ArkHintGrey,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = st.hint,
                        style = MaterialTheme.typography.bodySmall,
                        color = ArkTextSecondary,
                        textAlign = TextAlign.Center,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (mode == BackupQrMode.RESTORE && localBackupExists && onLocalRestoreFallback != null) {
                            BackupQrPill(
                                text = "从本机恢复",
                                primary = true,
                                focusRequester = primaryFocus,
                                onFocusChangedState = { primaryFocused = it },
                                onClick = onLocalRestoreFallback,
                            )
                            BackupQrPill(
                                text = "取消",
                                primary = false,
                                onClick = onDismiss,
                            )
                        } else {
                            BackupQrPill(
                                text = "取消",
                                primary = false,
                                focusRequester = primaryFocus,
                                onFocusChangedState = { primaryFocused = it },
                                onClick = onDismiss,
                            )
                        }
                    }
                }
                is BackupQrUiState.ConfirmRestore -> {
                    Text(
                        text = "已收到备份",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = ArkAccentGold,
                    )
                    val metaText = buildString {
                        if (st.data.createdAtUtc.isNotBlank()) append("时间：${formatBackupTimestamp(st.data.createdAtUtc)}\n")
                        if (st.data.createdByAppVersion.isNotBlank()) append("版本：${formatBackupAppVersion(st.data.createdByAppVersion)}\n")
                        append("${st.data.accounts.size} 账号 · ${st.data.settings.size} 设置")
                    }
                    Text(
                        text = metaText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = CineArkTextBody,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = "将覆盖当前账号与设置。",
                        style = MaterialTheme.typography.bodySmall,
                        color = CineArkWarning,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        BackupQrPill(
                            text = "确认恢复",
                            primary = true,
                            focusRequester = primaryFocus,
                            onFocusChangedState = { primaryFocused = it },
                            onClick = {
                                uiState = BackupQrUiState.Restoring
                                scope.launch {
                                    val res = onConfirmRestoreData(st.data)
                                    res.onSuccess {
                                        onDismiss()
                                    }.onFailure { e ->
                                        uiState = BackupQrUiState.Error("恢复失败：${e.message}")
                                    }
                                }
                            },
                        )
                        BackupQrPill(
                            text = "取消",
                            primary = false,
                            onClick = onDismiss,
                        )
                    }
                }
                is BackupQrUiState.Restoring -> {
                    Row(
                        modifier = Modifier
                            .focusRequester(primaryFocus)
                            .onFocusChanged { primaryFocused = it.isFocused || it.hasFocus }
                            .focusable(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(
                            color = ArkAccentGold,
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 2.5.dp,
                        )
                        Text("恢复中，请勿退出…", style = MaterialTheme.typography.bodyMedium, color = ArkTextPrimary)
                    }
                }
                is BackupQrUiState.Error -> {
                    Text(
                        text = st.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = CineArkError,
                        textAlign = TextAlign.Center,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        BackupQrPill(
                            text = "重试",
                            primary = true,
                            focusRequester = primaryFocus,
                            onFocusChangedState = { primaryFocused = it },
                            onClick = { sessionTick++ },
                        )
                        BackupQrPill(
                            text = "返回",
                            primary = false,
                            onClick = onDismiss,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BackupQrPill(
    text: String,
    primary: Boolean,
    focusRequester: FocusRequester? = null,
    onFocusChangedState: ((Boolean) -> Unit)? = null,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.05f else 1f,
        animationSpec = BackupFocusScaleSpec,
        label = "backupPillScale",
    )
    Box(
        Modifier
            .height(44.dp)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(BackupPillShape)
            .then(
                when {
                    focused && primary -> Modifier
                        .background(CinemaGoldButtonBrush, BackupPillShape)
                        .border(2.dp, CinemaPrimaryFocusBorder, BackupPillShape)
                    focused -> Modifier
                        .background(ArkFocusBg, BackupPillShape)
                        .border(2.dp, CineArkGoldLight, BackupPillShape)
                    primary -> Modifier
                        .background(CinemaGlassWarmBrush, BackupPillShape)
                        .border(1.dp, CinemaGlassWarmBorder, BackupPillShape)
                    else -> Modifier
                        .background(ArkBtnUnfocused, BackupPillShape)
                        .border(1.dp, CineArkGlassBorder, BackupPillShape)
                },
            )
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged {
                val now = it.isFocused || it.hasFocus
                focused = now
                onFocusChangedState?.invoke(now)
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = when {
                focused && primary -> ArkTextOnGold
                focused -> ArkFocusText
                primary -> CineArkGoldLight
                else -> ArkTextPrimary
            },
        )
    }
}
