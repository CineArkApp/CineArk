package app.cineark.tv.feature.account

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.WarningAmber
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.cineark.tv.R
import app.cineark.tv.core.auth.model.AccountAvatar
import app.cineark.tv.core.auth.model.AccountAvatarPresets
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.theme.ArkBgDeep
import app.cineark.tv.core.ui.theme.ArkFocusSubText
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkCanvasElevated
import app.cineark.tv.core.ui.theme.CineArkError
import app.cineark.tv.core.ui.theme.CineArkErrorSoft
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkInfo
import app.cineark.tv.core.ui.theme.CineArkSuccess
import app.cineark.tv.core.ui.theme.CineArkSurfaceDisabled
import app.cineark.tv.core.ui.theme.CinemaAccentPurple
import app.cineark.tv.core.ui.theme.CinemaAmbientBackdrop
import app.cineark.tv.core.ui.theme.CinemaButtonShape
import app.cineark.tv.core.ui.theme.CinemaDangerFocusBg
import app.cineark.tv.core.ui.theme.CinemaDangerFocusBorder
import app.cineark.tv.core.ui.theme.CinemaGlassCard
import app.cineark.tv.core.ui.theme.CinemaGlassDangerBorder
import app.cineark.tv.core.ui.theme.CinemaGlassDangerBrush
import app.cineark.tv.core.ui.theme.CinemaIconBadge
import app.cineark.tv.core.ui.theme.CinemaModalBackdropScrim
import app.cineark.tv.core.ui.theme.CinemaRowShape
import app.cineark.tv.core.ui.theme.CinemaStatusPill
import app.cineark.tv.core.ui.theme.GlobalHintText
import app.cineark.tv.core.ui.theme.TrackedFocusRequester
import app.cineark.tv.core.ui.theme.TvCinemaFocusBorder
import app.cineark.tv.core.ui.theme.TvCinemaFocusGlassBrush
import app.cineark.tv.core.ui.theme.TvCinemaFocusScaleSpec
import app.cineark.tv.core.ui.theme.TvCinemaSecondaryButton
import app.cineark.tv.core.ui.theme.TvHintSafeBottomPadding
import app.cineark.tv.core.ui.theme.TvHintSafeEndPadding
import app.cineark.tv.core.ui.theme.optimizeCardImageUrl
import app.cineark.tv.core.ui.theme.rememberOverlayReturnFocusGate
import app.cineark.tv.core.ui.theme.rememberTrackedFocusRequester
import app.cineark.tv.core.ui.theme.trackedFocusRequester
import app.cineark.tv.core.ui.theme.tvClickable
import coil3.compose.AsyncImage

internal val PillShape = RoundedCornerShape(percent = 50)
internal val RouteDialogShape = RoundedCornerShape(20.dp)
internal val RouteActionRowShape = RoundedCornerShape(12.dp)
internal val QrBoxShape = RoundedCornerShape(16.dp)
internal val AccountOverlayBgBrush = Brush.verticalGradient(colors = listOf(ArkBgDeep, CineArkCanvasElevated))
internal val AVATAR_MODE_TABS = listOf("默认", "图标库")
internal const val AVATAR_TAB_DEFAULT = 0
internal const val AVATAR_TAB_ICON_PACK = 1
internal val IconPackEmptyCardShape = RoundedCornerShape(14.dp)
internal val FocusScaleSpec = tween<Float>(durationMillis = 130, easing = FastOutSlowInEasing)

private val MenuPurpleTint = CinemaAccentPurple

/** 长按菜单可选动作。 */
enum class AccountMenuAction { EDIT_PROFILE, EDIT_CONNECTION, MOVE, SERVER_ROUTE, REMOVE }

/** 长按菜单条目（label + 动作）。 */
val AccountMenuActions: List<Pair<String, AccountMenuAction>> = listOf(
    "编辑资料" to AccountMenuAction.EDIT_PROFILE,
    "编辑服务器连接" to AccountMenuAction.EDIT_CONNECTION,
    "移动" to AccountMenuAction.MOVE,
    "服务器线路" to AccountMenuAction.SERVER_ROUTE,
    "移除账号" to AccountMenuAction.REMOVE,
)

/** 第三方透明图标库暗玻璃底托色。 */
internal val AccountLibraryBackdrop = Color(0xFF171B25)

/** 按头像边长比例计算大圆角方块外形（约 22% 圆角，兼顾第三方方形图标包与视觉柔润度）。 */
internal fun accountAvatarShape(size: Dp): RoundedCornerShape =
    RoundedCornerShape((size.value * 0.22f).coerceIn(10f, 28f).dp)

private val CinemaAvatarFallbackPalettes: List<List<Color>> = listOf(
    listOf(Color(0xFF5C3A1D), Color(0xFF281912)),
    listOf(Color(0xFF1B3B5A), Color(0xFF101C2C)),
    listOf(Color(0xFF5A213C), Color(0xFF24111E)),
    listOf(Color(0xFF1D443B), Color(0xFF10201E)),
    listOf(Color(0xFF392B52), Color(0xFF1A1628)),
)

/** 根据账号标识稳定生成低饱和影院渐变底，替代纯灰兜底。 */
internal fun cinemaAvatarFallbackBrush(seed: String): Brush {
    val palette = CinemaAvatarFallbackPalettes[
        (seed.hashCode() and Int.MAX_VALUE) % CinemaAvatarFallbackPalettes.size
    ]
    return Brush.linearGradient(colors = palette)
}

/**
 * 共用头像内容渲染器：
 * - 第三方图标库（[AccountAvatar.Library]）使用 `ContentScale.Fit` + 安全内距 + 暗玻璃底托，避免裁切透明/异形 Logo；
 * - 服务器默认头像保持 `ContentScale.Crop` 满铺；
 * - 无图兜底使用低饱和影院渐变底 + 首字母。
 */
@Composable
internal fun AccountAvatarCircleContent(
    avatarUrl: String?,
    avatarOverride: AccountAvatar?,
    fallbackInitial: String,
    serverType: ServerType = ServerType.JELLYFIN,
    initialColor: Color = ArkTextPrimary,
    emojiSizeSp: Int = 52,
    showBrandFallback: Boolean = false,
    fallbackSeed: String = fallbackInitial,
    librarySafePadding: Dp = 5.dp,
    initialFontSizeSp: Int? = null,
) {
    val parsedEmoji = remember(avatarOverride, avatarUrl) {
        when (avatarOverride) {
            is AccountAvatar.Emoji -> avatarOverride.character to avatarOverride.color.toInt()
            else -> AccountAvatarPresets.parseEmojiAvatarUri(avatarUrl)
        }
    }
    if (parsedEmoji != null) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(parsedEmoji.second)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = parsedEmoji.first,
                fontSize = emojiSizeSp.sp,
                textAlign = TextAlign.Center,
            )
        }
        return
    }
    val isLibraryAvatar = avatarOverride is AccountAvatar.Library
    val resolvedUrl = when (avatarOverride) {
        is AccountAvatar.Library -> avatarUrl?.takeIf { it.isNotBlank() } ?: avatarOverride.imageUrl
        else -> avatarUrl
    }
    var loadFailed by remember(resolvedUrl) { mutableStateOf(false) }
    var imgLoaded by remember(resolvedUrl) { mutableStateOf(false) }
    if (!imgLoaded || loadFailed || resolvedUrl.isNullOrBlank()) {
        if (showBrandFallback) {
            val brandRes = if (serverType == ServerType.EMBY) R.drawable.ic_server_emby else R.drawable.ic_server_jellyfin
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(AccountLibraryBackdrop),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(brandRes),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(0.56f),
                )
            }
        } else {
            val fallbackBrush = remember(fallbackSeed) { cinemaAvatarFallbackBrush(fallbackSeed) }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(fallbackBrush)
                    .drawBehind {
                        drawRect(
                            brush = Brush.radialGradient(
                                colors = listOf(Color.White.copy(alpha = 0.16f), Color.Transparent),
                                center = Offset(size.width * 0.28f, size.height * 0.22f),
                                radius = (size.maxDimension * 0.68f).coerceAtLeast(1f),
                            ),
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = fallbackInitial.ifBlank { "F" },
                    style = if (initialFontSizeSp != null) {
                        MaterialTheme.typography.titleLarge.copy(fontSize = initialFontSizeSp.sp)
                    } else {
                        MaterialTheme.typography.displaySmall
                    },
                    fontWeight = FontWeight.Bold,
                    color = initialColor,
                )
            }
        }
    }
    if (!resolvedUrl.isNullOrBlank() && !loadFailed) {
        val optimizedUrl = remember(resolvedUrl) { optimizeCardImageUrl(resolvedUrl, 256) }
        if (isLibraryAvatar && imgLoaded) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(AccountLibraryBackdrop),
            )
        }
        AsyncImage(
            model = optimizedUrl,
            contentDescription = fallbackInitial,
            contentScale = if (isLibraryAvatar) ContentScale.Fit else ContentScale.Crop,
            onSuccess = { imgLoaded = true },
            onError = { loadFailed = true },
            modifier = Modifier
                .fillMaxSize()
                .then(if (isLibraryAvatar) Modifier.padding(librarySafePadding) else Modifier),
        )
    }
}

/** 左侧共用影院毛玻璃账号身份展示台：暖金玻璃卡 + 大圆角方头像 + 昵称 + 服务器类型徽章。 */
@Composable
internal fun AccountAvatarStage(
    account: WatchAccount,
    modifier: Modifier = Modifier,
) {
    val stageAvatarShape = remember { accountAvatarShape(116.dp) }
    CinemaGlassCard(
        modifier = modifier.width(276.dp),
        warm = true,
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 26.dp),
        verticalSpacing = 12.dp,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier
                    .size(116.dp)
                    .clip(stageAvatarShape)
                    .background(AccountLibraryBackdrop)
                    .border(2.dp, CineArkGoldLight, stageAvatarShape),
                contentAlignment = Alignment.Center,
            ) {
                AccountAvatarCircleContent(
                    avatarUrl = account.avatarUrl,
                    avatarOverride = account.avatarOverride,
                    fallbackInitial = account.userName.take(1).uppercase(),
                    serverType = account.serverType,
                    fallbackSeed = "${account.userName}:${account.serverName}",
                    librarySafePadding = 7.dp,
                )
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = account.userName,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = ArkTextPrimary,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = account.serverName,
                    style = MaterialTheme.typography.bodyMedium,
                    color = ArkTextSecondary,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            CinemaStatusPill(
                text = if (account.serverType == ServerType.EMBY) "Emby 服务器" else "Jellyfin 服务器",
                tint = CineArkGoldLight,
            )
            if (account.baseUrl.isNotBlank()) {
                Text(
                    text = account.baseUrl,
                    style = MaterialTheme.typography.labelSmall,
                    color = ArkTextSecondary.copy(alpha = 0.78f),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * TV 全屏账号操作菜单：左侧暖金身份台 + 右侧图标徽章分组卡片 + 独立危险操作卡与二次确认玻璃弹窗。
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun AccountMenuOverlay(
    account: WatchAccount,
    onAction: (AccountMenuAction) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    canReorder: Boolean = true,
) {
    val profile = LocalArkUiProfile.current
    var confirmRemoval by remember(account.id) { mutableStateOf(false) }
    val firstCapsuleFocus = rememberTrackedFocusRequester()
    val removeCapsuleFocus = rememberTrackedFocusRequester()
    val confirmCancelFocus = remember { FocusRequester() }
    var returningFromConfirm by remember(account.id) { mutableStateOf(false) }
    var menuHasFocus by remember(account.id) { mutableStateOf(false) }
    val latestMenuHasFocus by rememberUpdatedState(menuHasFocus)
    val confirmReturnGate = rememberOverlayReturnFocusGate(isOverlayOpen = confirmRemoval) {
        removeCapsuleFocus
    }
    ArkBackHandler(enabled = confirmRemoval) {
        returningFromConfirm = true
        confirmRemoval = false
    }

    LaunchedEffect(profile.isTv, confirmRemoval) {
        if (!profile.isTv) return@LaunchedEffect
        if (confirmRemoval) {
            for (attempt in 0 until 8) {
                withFrameNanos { }
                if (runCatching { confirmCancelFocus.requestFocus() }.isSuccess) break
            }
            return@LaunchedEffect
        }
        val returnEpoch = confirmReturnGate.currentEpoch()
        val fromConfirm = returningFromConfirm
        returningFromConfirm = false
        try {
            val targetReq = if (fromConfirm) removeCapsuleFocus.requester else firstCapsuleFocus.requester
            if (fromConfirm) {
                withFrameNanos { }
                if (latestMenuHasFocus) return@LaunchedEffect
            }
            for (attempt in 0 until 8) {
                withFrameNanos { }
                if (runCatching { targetReq.requestFocus() }.isSuccess) {
                    withFrameNanos { }
                    if (latestMenuHasFocus) break
                }
            }
        } finally {
            confirmReturnGate.disarmReturn(returnEpoch)
        }
    }

    val primaryActions = remember(canReorder) {
        AccountMenuActions.filter { (_, action) ->
            action != AccountMenuAction.REMOVE && (canReorder || action != AccountMenuAction.MOVE)
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .onFocusChanged { menuHasFocus = it.hasFocus }
                .focusProperties {
                    enter = {
                        val gateTarget = confirmReturnGate.resolveEnter(confirmRemoval)
                        if (gateTarget != FocusRequester.Default) {
                            gateTarget
                        } else if (!menuHasFocus && firstCapsuleFocus.isAttached) {
                            firstCapsuleFocus.requester
                        } else {
                            FocusRequester.Default
                        }
                    }
                    exit = { if (confirmRemoval) FocusRequester.Default else FocusRequester.Cancel }
                }
                .focusGroup(),
        ) {
            CinemaAmbientBackdrop()
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 72.dp, vertical = 36.dp),
                horizontalArrangement = Arrangement.spacedBy(56.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AccountAvatarStage(account = account)
                Column(
                    modifier = Modifier.width(384.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    CinemaGlassCard(
                        contentPadding = PaddingValues(14.dp),
                        verticalSpacing = 6.dp,
                    ) {
                        Text(
                            text = "服务器账号管理 · ${account.userName}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = ArkTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 6.dp, bottom = 2.dp),
                        )
                        primaryActions.forEachIndexed { index, (label, action) ->
                            val (icon, tint, subtitle) = when (action) {
                                AccountMenuAction.EDIT_PROFILE -> Triple(
                                    Icons.Rounded.Person,
                                    CineArkGoldLight,
                                    "自定义头像、显示名与服务器备注",
                                )
                                AccountMenuAction.EDIT_CONNECTION -> Triple(
                                    Icons.Rounded.Dns,
                                    CineArkInfo,
                                    "修改服务器地址或重新登录凭据",
                                )
                                AccountMenuAction.MOVE -> Triple(
                                    Icons.Rounded.SwapHoriz,
                                    MenuPurpleTint,
                                    "调整账号在列表中的展示顺序",
                                )
                                AccountMenuAction.SERVER_ROUTE -> Triple(
                                    Icons.Rounded.Hub,
                                    CineArkSuccess,
                                    "管理多线路节点与一键测速",
                                )
                                AccountMenuAction.REMOVE -> Triple(
                                    Icons.Rounded.DeleteOutline,
                                    CineArkError,
                                    "",
                                )
                            }
                            TvAccountMenuRow(
                                title = label,
                                subtitle = subtitle,
                                icon = icon,
                                iconTint = tint,
                                danger = false,
                                showChevron = action != AccountMenuAction.MOVE,
                                focusRequester = if (index == 0) firstCapsuleFocus else null,
                                onClick = { onAction(action) },
                            )
                        }
                    }
                    TvAccountMenuRow(
                        title = "移除账号",
                        subtitle = "仅清除本机登录与本地记录",
                        icon = Icons.Rounded.DeleteOutline,
                        iconTint = CineArkError,
                        danger = true,
                        showChevron = false,
                        focusRequester = removeCapsuleFocus,
                        onClick = {
                            returningFromConfirm = true
                            confirmRemoval = true
                        },
                    )
                }
            }
            GlobalHintText(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = TvHintSafeEndPadding, bottom = TvHintSafeBottomPadding),
                text = "确定选择 · 返回关闭",
            )
        }

        if (confirmRemoval) {
            Box(
                Modifier
                    .fillMaxSize()
                    .zIndex(10f)
                    .background(CinemaModalBackdropScrim)
                    .focusProperties { exit = { FocusRequester.Cancel } }
                    .focusGroup(),
                contentAlignment = Alignment.Center,
            ) {
                CinemaAmbientBackdrop()
                CinemaGlassCard(
                    modifier = Modifier.width(420.dp),
                    danger = true,
                    contentPadding = PaddingValues(26.dp),
                    verticalSpacing = 14.dp,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CinemaIconBadge(
                            icon = Icons.Rounded.WarningAmber,
                            tint = CineArkError,
                            size = 40.dp,
                            iconSize = 22.dp,
                        )
                        Text(
                            text = "移除 ${account.userName}？",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = ArkTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = "同时清除此账号在本机的播放记录和手动片头片尾标记。服务器上的记录会保留。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = ArkTextSecondary,
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        TvCinemaSecondaryButton(
                            text = "取消",
                            showIdleBorder = false,
                            onClick = {
                                returningFromConfirm = true
                                confirmRemoval = false
                            },
                            height = 44.dp,
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(confirmCancelFocus),
                        )
                        TvCinemaDangerButton(
                            text = "确认移除",
                            onClick = { onAction(AccountMenuAction.REMOVE) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TvAccountMenuRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    iconTint: Color,
    danger: Boolean,
    showChevron: Boolean = true,
    focusRequester: TrackedFocusRequester?,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.025f else 1f,
        animationSpec = TvCinemaFocusScaleSpec,
        label = "tvMenuRowScale",
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .then(
                when {
                    focused && danger -> Modifier
                        .background(CinemaDangerFocusBg, CinemaRowShape)
                        .border(2.dp, CinemaDangerFocusBorder, CinemaRowShape)
                    focused -> Modifier
                        .background(TvCinemaFocusGlassBrush, CinemaRowShape)
                        .border(2.dp, TvCinemaFocusBorder, CinemaRowShape)
                    danger -> Modifier
                        .background(CinemaGlassDangerBrush, CinemaRowShape)
                        .border(1.dp, CinemaGlassDangerBorder, CinemaRowShape)
                    else -> Modifier
                        .background(Color.White.copy(alpha = 0.03f), CinemaRowShape)
                },
            )
            .trackedFocusRequester(focusRequester)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .tvClickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CinemaIconBadge(
            icon = icon,
            tint = if (focused && danger) Color.White else iconTint,
            containerColor = if (focused && danger) Color.White.copy(alpha = 0.18f) else iconTint.copy(alpha = if (focused) 0.22f else 0.16f),
            borderColor = if (focused && danger) Color.White.copy(alpha = 0.45f) else iconTint.copy(alpha = if (focused) 0.52f else 0.34f),
            size = 34.dp,
            iconSize = 18.dp,
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp),
                fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
                color = when {
                    focused && danger -> Color.White
                    focused -> ArkFocusText
                    danger -> CineArkErrorSoft
                    else -> ArkTextPrimary
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                    color = when {
                        focused && danger -> Color.White.copy(alpha = 0.88f)
                        focused -> ArkFocusSubText
                        else -> ArkTextSecondary
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (showChevron) {
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = when {
                    focused && danger -> Color.White
                    focused -> CineArkGoldLight
                    else -> ArkTextSecondary
                },
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun TvCinemaDangerButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.04f else 1f,
        animationSpec = TvCinemaFocusScaleSpec,
        label = "tvDangerBtnScale",
    )
    Box(
        modifier = modifier
            .height(44.dp)
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(CinemaButtonShape)
            .then(
                if (focused) {
                    Modifier
                        .background(CinemaDangerFocusBg, CinemaButtonShape)
                        .border(2.dp, CinemaDangerFocusBorder, CinemaButtonShape)
                } else {
                    Modifier
                        .background(CinemaGlassDangerBrush, CinemaButtonShape)
                        .border(1.dp, CinemaGlassDangerBorder, CinemaButtonShape)
                },
            )
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
            fontWeight = FontWeight.Bold,
            color = if (focused) Color.White else CineArkErrorSoft,
            maxLines = 1,
        )
    }
}
