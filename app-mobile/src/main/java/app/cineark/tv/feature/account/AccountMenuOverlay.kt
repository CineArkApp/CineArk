package app.cineark.tv.feature.account

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.automirrored.rounded.AltRoute
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.SwapHoriz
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.R
import app.cineark.tv.core.auth.model.AccountAvatar
import app.cineark.tv.core.auth.model.AccountAvatarPresets
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.theme.ArkAccentGold
import app.cineark.tv.core.ui.theme.ArkBgDeep
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkCanvasElevated
import app.cineark.tv.core.ui.theme.CineArkError
import app.cineark.tv.core.ui.theme.CineArkErrorSoft
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassDivider
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkInfo
import app.cineark.tv.core.ui.theme.CineArkInfoSoft
import app.cineark.tv.core.ui.theme.CineArkScrimMedium
import app.cineark.tv.core.ui.theme.CineArkSuccess
import app.cineark.tv.core.ui.theme.CineArkSuccessSoft
import app.cineark.tv.core.ui.theme.CineArkSurfaceDisabled
import app.cineark.tv.core.ui.theme.CineArkTextSubtle
import app.cineark.tv.core.ui.theme.CinemaAccentPurple
import app.cineark.tv.core.ui.theme.CinemaAccentPurpleSoft
import app.cineark.tv.core.ui.theme.CinemaAmbientBackdrop
import app.cineark.tv.core.ui.theme.CinemaAvatarBackdrop
import app.cineark.tv.core.ui.theme.CinemaAvatarFallbackPalettes
import app.cineark.tv.core.ui.theme.CinemaButtonShape
import app.cineark.tv.core.ui.theme.CinemaDangerFocusBg
import app.cineark.tv.core.ui.theme.CinemaGlassCard
import app.cineark.tv.core.ui.theme.CinemaGlassPanelBrush
import app.cineark.tv.core.ui.theme.CinemaIconBadge
import app.cineark.tv.core.ui.theme.CinemaSecondaryButton
import app.cineark.tv.core.ui.theme.CinemaStatusPill
import app.cineark.tv.core.ui.theme.optimizeCardImageUrl
import coil3.compose.AsyncImage

internal val PillShape = RoundedCornerShape(percent = 50)
internal val RouteDialogShape = RoundedCornerShape(22.dp)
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

private val MenuPurpleTint = CinemaAccentPurpleSoft
private val MenuPurpleColor = CinemaAccentPurple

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
internal val AccountLibraryBackdrop = CinemaAvatarBackdrop

/** 按头像边长比例计算大圆角方块外形（约 22% 圆角，兼顾第三方方形图标包与视觉柔润度）。 */
internal fun accountAvatarShape(size: Dp): RoundedCornerShape =
    RoundedCornerShape((size.value * 0.22f).coerceIn(10f, 28f).dp)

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

/** 毛玻璃账号身份卡片（支持竖排舞台模式与紧凑横排模式）。 */
@Composable
internal fun AccountAvatarStage(
    account: WatchAccount,
    modifier: Modifier = Modifier,
    compactRow: Boolean = false,
) {
    val isEmby = account.serverType == ServerType.EMBY
    val badgeColor = if (isEmby) CineArkSuccess else CineArkInfo
    val badgeTint = if (isEmby) CineArkSuccessSoft else CineArkInfoSoft
    val compactAvatarShape = remember { accountAvatarShape(64.dp) }
    val stageAvatarShape = remember { accountAvatarShape(104.dp) }
    CinemaGlassCard(
        modifier = modifier,
        shape = RoundedCornerShape(22.dp),
        contentPadding = PaddingValues(18.dp),
        verticalSpacing = 0.dp,
    ) {
        if (compactRow) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    Modifier
                        .size(64.dp)
                        .clip(compactAvatarShape)
                        .background(AccountLibraryBackdrop)
                        .border(1.5.dp, CineArkGoldLight, compactAvatarShape),
                    contentAlignment = Alignment.Center,
                ) {
                    AccountAvatarCircleContent(
                        avatarUrl = account.avatarUrl,
                        avatarOverride = account.avatarOverride,
                        fallbackInitial = account.userName.take(1).uppercase(),
                        serverType = account.serverType,
                        emojiSizeSp = 28,
                        fallbackSeed = "${account.userName}:${account.serverName}",
                        librarySafePadding = 4.dp,
                        initialFontSizeSp = 24,
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = account.userName,
                            style = MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp),
                            fontWeight = FontWeight.Bold,
                            color = ArkTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        CinemaStatusPill(
                            text = if (isEmby) "Emby" else "Jellyfin",
                            tint = badgeTint,
                            containerColor = badgeColor.copy(alpha = 0.16f),
                            borderColor = badgeColor.copy(alpha = 0.38f),
                        )
                    }
                    Text(
                        text = account.serverName,
                        style = MaterialTheme.typography.bodySmall,
                        color = ArkTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (account.baseUrl.isNotBlank()) {
                        Text(
                            text = account.baseUrl,
                            style = MaterialTheme.typography.labelSmall,
                            color = CineArkTextSubtle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    Modifier
                        .size(104.dp)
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
                        emojiSizeSp = 44,
                        fallbackSeed = "${account.userName}:${account.serverName}",
                        librarySafePadding = 6.dp,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = account.userName,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = ArkTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    CinemaStatusPill(
                        text = if (isEmby) "Emby" else "Jellyfin",
                        tint = badgeTint,
                        containerColor = badgeColor.copy(alpha = 0.16f),
                        borderColor = badgeColor.copy(alpha = 0.38f),
                    )
                }
                Text(
                    text = account.serverName,
                    style = MaterialTheme.typography.bodyMedium,
                    color = ArkTextSecondary,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (account.baseUrl.isNotBlank()) {
                    Text(
                        text = account.baseUrl,
                        style = MaterialTheme.typography.labelSmall,
                        color = CineArkTextSubtle,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** 全屏账号操作菜单：身份毛玻璃卡 + 分组管理菜单卡 + 独立红玻璃危险移除卡。 */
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
    ArkBackHandler(enabled = confirmRemoval) { confirmRemoval = false }

    if (confirmRemoval) {
        Box(
            modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(CineArkScrimMedium)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { confirmRemoval = false },
                    ),
            )
            Column(
                modifier = Modifier
                    .padding(horizontal = 24.dp)
                    .widthIn(max = 360.dp)
                    .fillMaxWidth()
                    .clip(RouteDialogShape)
                    .background(CinemaGlassPanelBrush, RouteDialogShape)
                    .border(1.dp, CineArkGlassBorder, RouteDialogShape)
                    .pointerInput(Unit) { detectTapGestures {} }
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                CinemaIconBadge(
                    icon = Icons.Filled.DeleteOutline,
                    tint = CineArkErrorSoft,
                    containerColor = CineArkError.copy(alpha = 0.16f),
                    borderColor = CineArkError.copy(alpha = 0.38f),
                    size = 48.dp,
                    iconSize = 24.dp,
                )
                Text(
                    text = "移除 ${account.userName}？",
                    color = ArkTextPrimary,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = "同时清除此账号在本机的播放记录和手动片头片尾标记。服务器上的记录会保留。",
                    color = ArkTextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CinemaSecondaryButton(
                        text = "取消",
                        onClick = { confirmRemoval = false },
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .clip(CinemaButtonShape)
                            .background(CinemaDangerFocusBg, CinemaButtonShape)
                            .arkInteractive(onClick = { onAction(AccountMenuAction.REMOVE) }),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "确认移除",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                        )
                    }
                }
            }
        }
        return
    }

    val manageItems = buildList {
        add(AccountMenuRowSpec("编辑资料", "修改显示名称、服务器备注与头像", Icons.Filled.Edit, CineArkGoldLight, CineArkGoldLight, AccountMenuAction.EDIT_PROFILE))
        add(AccountMenuRowSpec("编辑服务器连接", "更新服务器地址或切换登录", Icons.Filled.Dns, CineArkInfoSoft, CineArkInfo, AccountMenuAction.EDIT_CONNECTION))
        add(AccountMenuRowSpec("服务器线路", "多线路切换与并发测速", Icons.AutoMirrored.Rounded.AltRoute, CineArkSuccessSoft, CineArkSuccess, AccountMenuAction.SERVER_ROUTE))
        if (canReorder) {
            add(AccountMenuRowSpec("移动", "置顶调整账号排列顺序", Icons.Rounded.SwapHoriz, MenuPurpleTint, MenuPurpleColor, AccountMenuAction.MOVE))
        }
    }

    @Composable
    fun ActionCardsColumn(columnModifier: Modifier) {
        Column(
            modifier = columnModifier,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CinemaGlassCard(
                contentPadding = PaddingValues(0.dp),
                verticalSpacing = 0.dp,
            ) {
                manageItems.forEachIndexed { idx, spec ->
                    if (idx > 0) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(CineArkGlassDivider),
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .arkInteractive(onClick = { onAction(spec.action) })
                            .padding(horizontal = 16.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CinemaIconBadge(
                            icon = spec.icon,
                            tint = spec.iconTint,
                            containerColor = spec.accentColor.copy(alpha = 0.16f),
                            borderColor = spec.accentColor.copy(alpha = 0.35f),
                            size = 36.dp,
                            iconSize = 18.dp,
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = spec.title,
                                style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp),
                                fontWeight = FontWeight.SemiBold,
                                color = ArkTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = spec.subtitle,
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
                }
            }

            // 独立红玻璃危险卡片
            CinemaGlassCard(
                danger = true,
                contentPadding = PaddingValues(0.dp),
                verticalSpacing = 0.dp,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .arkInteractive(onClick = { confirmRemoval = true })
                        .padding(horizontal = 16.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CinemaIconBadge(
                        icon = Icons.Filled.DeleteOutline,
                        tint = CineArkErrorSoft,
                        containerColor = CineArkError.copy(alpha = 0.18f),
                        borderColor = CineArkError.copy(alpha = 0.40f),
                        size = 36.dp,
                        iconSize = 18.dp,
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "移除账号",
                            style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp),
                            fontWeight = FontWeight.SemiBold,
                            color = CineArkErrorSoft,
                        )
                        Text(
                            text = "从本设备移除此账号及本地播放记录",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                            color = CineArkErrorSoft.copy(alpha = 0.72f),
                        )
                    }
                }
            }
        }
    }

    Box(
        modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        CinemaAmbientBackdrop(
            modifier = Modifier.clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            ),
        )
        if (profile.isMobileLayout || profile.windowWidthDp < 700) {
            val compactTopSafe = rememberCompactTopSafePadding(extra = 12.dp)
            Column(
                modifier = Modifier
                    .widthIn(max = 520.dp)
                    .fillMaxWidth()
                    .horizontalDisplayCutoutPadding()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 20.dp, end = 20.dp, top = compactTopSafe, bottom = 24.dp)
                    .pointerInput(Unit) { detectTapGestures {} },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                AccountAvatarStage(account = account, compactRow = true, modifier = Modifier.fillMaxWidth())
                ActionCardsColumn(Modifier.fillMaxWidth())
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalDisplayCutoutPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 36.dp, vertical = 32.dp),
                horizontalArrangement = Arrangement.spacedBy(32.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AccountAvatarStage(
                    account = account,
                    compactRow = false,
                    modifier = Modifier
                        .width(248.dp)
                        .pointerInput(Unit) { detectTapGestures {} },
                )
                ActionCardsColumn(
                    Modifier
                        .widthIn(min = 280.dp, max = 380.dp)
                        .verticalScroll(rememberScrollState())
                        .pointerInput(Unit) { detectTapGestures {} },
                )
            }
        }
    }
}

private data class AccountMenuRowSpec(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val iconTint: Color,
    val accentColor: Color,
    val action: AccountMenuAction,
)
