package app.cineark.tv.feature.account

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import app.cineark.tv.R
import app.cineark.tv.core.auth.model.AccountAvatar
import app.cineark.tv.core.auth.model.AccountAvatarPresets
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.theme.ArkAccentGold
import app.cineark.tv.core.ui.theme.ArkBgDeep
import app.cineark.tv.core.ui.theme.ArkBtnUnfocused
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkCanvasElevated
import app.cineark.tv.core.ui.theme.CineArkSurfaceDisabled
import app.cineark.tv.core.ui.theme.CineArkTextOnFocusMuted
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.theme.optimizeCardImageUrl
import app.cineark.tv.core.ui.adaptive.arkInteractive

internal val PillShape = RoundedCornerShape(percent = 50)
internal val RouteDialogShape = RoundedCornerShape(18.dp)
internal val RouteActionRowShape = RoundedCornerShape(12.dp)
internal val QrBoxShape = RoundedCornerShape(16.dp)
internal val AccountOverlayBgBrush = Brush.verticalGradient(colors = listOf(ArkBgDeep, CineArkCanvasElevated))
internal val RouteOverlayGlowBrush = Brush.radialGradient(
    colors = listOf(ArkAccentGold.copy(alpha = 0.14f), Color.Transparent),
    radius = 900f,
)
internal val AVATAR_MODE_TABS = listOf("默认", "图标库")
internal const val AVATAR_TAB_DEFAULT = 0
internal const val AVATAR_TAB_ICON_PACK = 1
internal val IconPackEmptyCardShape = RoundedCornerShape(14.dp)
internal val FocusScaleSpec = tween<Float>(durationMillis = 130, easing = FastOutSlowInEasing)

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

/**
 * 共用圆形头像内容渲染器：
 * - 若有 [AccountAvatar.Emoji]（或 `cineark-emoji://` URL）直接用圆形底色 + 居中 Emoji 渲染；
 * - 若有 [AccountAvatar.Library] 或普通服务器头像 URL，底层显示品牌/首字母兜底 + 上层 Coil 裁剪铺满；
 * - 无可用图片时显示服务器图标或用户名首字母。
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
    val resolvedUrl = when (avatarOverride) {
        is AccountAvatar.Library -> avatarUrl?.takeIf { it.isNotBlank() } ?: avatarOverride.imageUrl
        else -> avatarUrl
    }
    var loadFailed by remember(resolvedUrl) { mutableStateOf(false) }
    var imgLoaded by remember(resolvedUrl) { mutableStateOf(false) }
    if (!imgLoaded || loadFailed || resolvedUrl.isNullOrBlank()) {
        if (showBrandFallback) {
            val brandRes = if (serverType == ServerType.EMBY) R.drawable.ic_server_emby else R.drawable.ic_server_jellyfin
            Image(
                painter = painterResource(brandRes),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(0.56f),
            )
        } else {
            Text(
                text = fallbackInitial.ifBlank { "F" },
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
                color = initialColor,
            )
        }
    }
    if (!resolvedUrl.isNullOrBlank() && !loadFailed) {
        val optimizedUrl = remember(resolvedUrl) { optimizeCardImageUrl(resolvedUrl, 256) }
        AsyncImage(
            model = optimizedUrl,
            contentDescription = fallbackInitial,
            contentScale = ContentScale.Crop,
            onSuccess = { imgLoaded = true },
            onError = { loadFailed = true },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/** 左侧共用账号身份展示台：金边圆形头像 + 昵称 + 服务器名。 */
@Composable
internal fun AccountAvatarStage(
    account: WatchAccount,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.width(260.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(124.dp)
                .border(3.dp, ArkAccentGold, CircleShape)
                .padding(4.dp)
                .clip(CircleShape)
                .background(CineArkSurfaceDisabled),
            contentAlignment = Alignment.Center,
        ) {
            AccountAvatarCircleContent(
                avatarUrl = account.avatarUrl,
                avatarOverride = account.avatarOverride,
                fallbackInitial = account.userName.take(1).uppercase(),
                serverType = account.serverType,
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = account.userName,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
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
}

/**
 * 全屏账号操作菜单。
 */
@Composable
fun AccountMenuOverlay(
    account: WatchAccount,
    onAction: (AccountMenuAction) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val profile = LocalArkUiProfile.current
    var confirmRemoval by remember(account.id) { mutableStateOf(false) }
    ArkBackHandler(enabled = confirmRemoval) { confirmRemoval = false }
    val firstCapsuleFocus = remember { FocusRequester() }
    if (confirmRemoval) {
        Box(
            modifier
                .fillMaxSize()
                .background(AccountOverlayBgBrush)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { confirmRemoval = false },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier
                    .widthIn(max = 340.dp)
                    .horizontalDisplayCutoutPadding()
                    .navigationBarsPadding()
                    .padding(20.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text("移除 ${account.userName}？", color = ArkTextPrimary, style = MaterialTheme.typography.titleLarge)
                Text("同时清除此账号在本机的播放记录和手动片头片尾标记。服务器上的记录会保留。", color = ArkTextPrimary)
                AccountMenuCapsule("取消", onClick = { confirmRemoval = false }, focusRequester = firstCapsuleFocus)
                AccountMenuCapsule("确认移除", onClick = { onAction(AccountMenuAction.REMOVE) })
            }
        }
        return
    }
    if (profile.isMobileLayout) {
        val compactTopSafe = rememberCompactTopSafePadding(extra = 12.dp)
        Box(
            modifier
                .fillMaxSize()
                .background(AccountOverlayBgBrush)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalDisplayCutoutPadding()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 24.dp, end = 24.dp, top = compactTopSafe, bottom = 24.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AccountAvatarStage(
                    account = account,
                    modifier = Modifier.widthIn(max = 260.dp),
                )
                Spacer(Modifier.height(4.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    AccountMenuActions.forEach { (label, action) ->
                        AccountMenuCapsule(
                            text = label,
                            onClick = { if (action == AccountMenuAction.REMOVE) confirmRemoval = true else onAction(action) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
        return
    }
    Box(
        modifier
            .fillMaxSize()
            .background(AccountOverlayBgBrush)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalDisplayCutoutPadding()
                .navigationBarsPadding()
                .padding(horizontal = 36.dp, vertical = 32.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
            horizontalArrangement = Arrangement.spacedBy(44.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AccountAvatarStage(
                account = account,
                modifier = Modifier.widthIn(max = 260.dp),
            )
            Column(
                modifier = Modifier
                    .widthIn(min = 220.dp, max = 280.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AccountMenuActions.forEachIndexed { index, (label, action) ->
                    AccountMenuCapsule(
                        text = label,
                        onClick = { if (action == AccountMenuAction.REMOVE) confirmRemoval = true else onAction(action) },
                        focusRequester = if (index == 0) firstCapsuleFocus else null,
                    )
                }
            }
        }
    }
}

/**
 * 共用胶囊按钮（支持单行/双行副标题、前导图标、尾标 ✓ 与触屏长按）：
 * 使用绘制层 `graphicsLayer` 缩放动画（零组合态帧重组）与 `arkInteractive` 交互反馈。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AccountMenuCapsule(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    subtitle: String? = null,
    leadingIcon: ImageVector? = null,
    trailing: String? = null,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.04f else 1f,
        animationSpec = FocusScaleSpec,
        label = "accountCapsuleScale",
    )
    val hasDetail = !subtitle.isNullOrBlank() || !trailing.isNullOrBlank()
    Row(
        modifier
            .fillMaxWidth()
            .height(if (subtitle != null) 62.dp else 56.dp)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(PillShape)
            .background(if (focused) ArkFocusBg else ArkBtnUnfocused)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .arkInteractive(
                onClick = onClick,
                onLongClick = onLongClick,
                onLongClickLabel = onLongClickLabel,
            )
            .focusable()
            .padding(horizontal = 22.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (hasDetail) Arrangement.SpaceBetween else Arrangement.Center,
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = if (focused) ArkFocusText else ArkTextPrimary,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(8.dp))
        }
        Column(if (hasDetail) Modifier.weight(1f) else Modifier) {
            Text(
                text = text,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
                color = if (focused) ArkFocusText else ArkTextPrimary,
                textAlign = if (hasDetail) TextAlign.Start else TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (focused) CineArkTextOnFocusMuted else ArkTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!trailing.isNullOrBlank()) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = trailing,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = if (focused) ArkFocusText else ArkAccentGold,
            )
        }
    }
}
