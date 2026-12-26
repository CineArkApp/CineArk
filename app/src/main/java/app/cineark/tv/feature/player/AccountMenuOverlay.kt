package app.cineark.tv.feature.player

import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import app.cineark.tv.R
import app.cineark.tv.core.auth.model.AccountAvatar
import app.cineark.tv.core.auth.model.AccountAvatarPresets
import app.cineark.tv.core.auth.model.AccountLibraryIcon
import app.cineark.tv.core.auth.model.ServerRoute
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.ui.theme.ArkAccentGold
import app.cineark.tv.core.ui.theme.ArkBgDeep
import app.cineark.tv.core.ui.theme.ArkBtnUnfocused
import app.cineark.tv.core.ui.theme.ArkCardMetrics
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkHintGrey
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CardIdleBg
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkBorderStrong
import app.cineark.tv.core.ui.theme.CineArkBorderSubtle
import app.cineark.tv.core.ui.theme.CineArkCanvasElevated
import app.cineark.tv.core.ui.theme.CineArkControlHover
import app.cineark.tv.core.ui.theme.CineArkControlIdle
import app.cineark.tv.core.ui.theme.CineArkError
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassFill
import app.cineark.tv.core.ui.theme.CineArkGlassFillStrong
import app.cineark.tv.core.ui.theme.CineArkGlassFillWarm
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.CineArkScrimMedium
import app.cineark.tv.core.ui.theme.CineArkSurfaceDisabled
import app.cineark.tv.core.ui.theme.CineArkSurfaceElevated
import app.cineark.tv.core.ui.theme.CineArkTextDim
import app.cineark.tv.core.ui.theme.CineArkTextOnFocusMuted
import app.cineark.tv.core.ui.theme.ImagePaletteExtractor
import app.cineark.tv.core.ui.theme.PanelBg
import app.cineark.tv.core.ui.adaptive.ArkTextField
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.adaptive.resolveShouldShowQrLogin
import app.cineark.tv.core.ui.theme.optimizeCardImageUrl
import app.cineark.tv.core.ui.theme.tvClickable
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.feature.server.MediaServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield

private val PillShape = RoundedCornerShape(percent = 50)
private val RouteDialogShape = RoundedCornerShape(18.dp)
private val RouteActionRowShape = RoundedCornerShape(12.dp)
private val QrBoxShape = RoundedCornerShape(16.dp)
private val AccountOverlayBgBrush = Brush.verticalGradient(colors = listOf(ArkBgDeep, CineArkCanvasElevated))
private val RouteOverlayGlowBrush = Brush.radialGradient(
    colors = listOf(ArkAccentGold.copy(alpha = 0.14f), Color.Transparent),
    radius = 900f,
)
private val AVATAR_MODE_TABS = listOf("默认", "图标库")
private const val AVATAR_TAB_DEFAULT = 0
private const val AVATAR_TAB_ICON_PACK = 1
private val IconPackEmptyCardShape = RoundedCornerShape(14.dp)
private val FocusScaleSpec = tween<Float>(durationMillis = 130, easing = FastOutSlowInEasing)

/** 长按菜单可选动作。 */
enum class AccountMenuAction { EDIT_PROFILE, EDIT_CONNECTION, MOVE, SERVER_ROUTE, REMOVE }

/** 长按菜单条目（label + 动作）。 */
val AccountMenuActions: List<Pair<String, AccountMenuAction>> = listOf(
    "编辑显示资料" to AccountMenuAction.EDIT_PROFILE,
    "编辑连接资料" to AccountMenuAction.EDIT_CONNECTION,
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
private fun AccountAvatarStage(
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
    val firstCapsuleFocus = remember { FocusRequester() }
    if (confirmRemoval) {
        Box(modifier.fillMaxSize().background(AccountOverlayBgBrush), contentAlignment = Alignment.Center) {
            Column(Modifier.widthIn(max = 340.dp).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("移除 ${account.userName}？", color = ArkTextPrimary, style = MaterialTheme.typography.titleLarge)
                Text("同时清除此账号在本机的播放记录和手动片头片尾标记。服务器上的记录会保留。", color = ArkTextPrimary)
                AccountMenuCapsule("取消", onClick = { confirmRemoval = false }, focusRequester = firstCapsuleFocus)
                AccountMenuCapsule("确认移除", onClick = { onAction(AccountMenuAction.REMOVE) })
            }
        }
        LaunchedEffect(Unit) {
            if (profile.isTv) runCatching { firstCapsuleFocus.requestFocus() }
        }
        return
    }
    LaunchedEffect(profile.isTv) {
        if (profile.isTv) runCatching { firstCapsuleFocus.requestFocus() }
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
            .background(AccountOverlayBgBrush),
    ) {
        AccountAvatarStage(
            account = account,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 140.dp),
        )
        Column(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .offset(x = 516.dp)
                .width(248.dp),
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

/**
 * 共用胶囊按钮（支持单行/双行副标题、前导图标、尾标 ✓ 与 TV 遥控器长按确定键）：
 * 使用绘制层 `graphicsLayer` 缩放动画（零组合态帧重组）与 `tvClickable` 长按保护。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AccountMenuCapsule(
    text: String,
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null,
    subtitle: String? = null,
    leadingIcon: ImageVector? = null,
    trailing: String? = null,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    modifier: Modifier = Modifier,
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
            .tvClickable(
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

/**
 * 编辑显示资料双栏浮层：
 * - 顶栏：左「编辑显示资料」；右「恢复默认」+「保存」+「取消」。
 * - 左栏：圆形头像预览 + 实时昵称/服务器名。
 * - 竖线分隔。
 * - 右栏：「显示名称」「服务器备注名」输入框 + 「头像」分段胶囊（默认 / 图标库，预留第三方图标包入口）+ 对应选择列表。
 */
@Composable
fun AccountEditProfileOverlay(
    account: WatchAccount,
    iconCatalog: List<AccountLibraryIcon> = emptyList(),
    iconCatalogLoading: Boolean = false,
    iconCatalogError: String? = null,
    onLoadIconCatalog: () -> Unit = {},
    onSave: (displayName: String, username: String, avatarOverride: AccountAvatar?) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val profile = LocalArkUiProfile.current
    val isMobileLayout = profile.isMobileLayout
    var userInput by remember(account.id) { mutableStateOf(account.userName) }
    var serverInput by remember(account.id) { mutableStateOf(account.serverName) }
    var selectedAvatar by remember(account.id) { mutableStateOf(account.avatarOverride) }
    val hasOnlineCatalog = AccountAvatarPresets.CATALOG_MIRROR_URLS.isNotEmpty() || iconCatalog.isNotEmpty()
    var activeTab by remember(account.id) {
        mutableIntStateOf(
            if (account.avatarOverride is AccountAvatar.Library) AVATAR_TAB_ICON_PACK else AVATAR_TAB_DEFAULT,
        )
    }
    var iconQuery by remember(account.id) { mutableStateOf("") }
    val nameFieldFocus = remember { FocusRequester() }
    LaunchedEffect(profile.isTv) {
        if (profile.isTv) runCatching { nameFieldFocus.requestFocus() }
    }
    LaunchedEffect(activeTab, hasOnlineCatalog) {
        if (hasOnlineCatalog && activeTab == AVATAR_TAB_ICON_PACK && iconCatalog.isEmpty() && !iconCatalogLoading) {
            onLoadIconCatalog()
        }
    }

    val previewAvatarUrl = remember(account.defaultAvatarUrl, selectedAvatar) {
        when (val ov = selectedAvatar) {
            null -> account.defaultAvatarUrl
            is AccountAvatar.Emoji -> AccountAvatarPresets.emojiAvatarUri(ov.character, ov.color)
            is AccountAvatar.Library -> ov.imageUrl
        }
    }

    if (isMobileLayout) {
        val compactTopSafe = rememberCompactTopSafePadding(extra = 8.dp)
        val filteredIconRows = remember(iconCatalog, iconQuery) {
            val trimmed = iconQuery.trim()
            val filtered = if (trimmed.isEmpty()) {
                iconCatalog
            } else {
                iconCatalog.filter { it.name.contains(trimmed, ignoreCase = true) }
            }
            filtered.chunked(4)
        }
        val iconContext = LocalContext.current
        Column(
            modifier = modifier
                .fillMaxSize()
                .background(ArkBgDeep)
                .horizontalDisplayCutoutPadding()
                .imePadding()
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, top = compactTopSafe),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "编辑显示资料",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = ArkTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                AppearanceActionButton(
                    text = "保存",
                    primary = true,
                    onClick = { onSave(serverInput, userInput, selectedAvatar) },
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AppearanceActionButton(
                    text = "恢复默认",
                    primary = false,
                    onClick = {
                        userInput = account.userName
                        serverInput = account.serverName
                        selectedAvatar = null
                        activeTab = AVATAR_TAB_DEFAULT
                    },
                )
                AppearanceActionButton(
                    text = "取消",
                    primary = false,
                    onClick = onDismiss,
                )
            }
            Spacer(Modifier.height(14.dp))
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item(key = "mobile-preview") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Box(
                            Modifier
                                .size(76.dp)
                                .border(1.dp, CineArkBorderSubtle, CircleShape)
                                .padding(3.dp)
                                .clip(CircleShape)
                                .background(CineArkControlIdle),
                            contentAlignment = Alignment.Center,
                        ) {
                            AccountAvatarCircleContent(
                                avatarUrl = previewAvatarUrl,
                                avatarOverride = selectedAvatar,
                                fallbackInitial = userInput.trim().ifBlank { serverInput }.take(1).uppercase(),
                                serverType = account.serverType,
                                emojiSizeSp = 34,
                                showBrandFallback = selectedAvatar == null,
                            )
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = userInput.trim().ifBlank { account.userName },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = ArkTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = serverInput.trim().ifBlank { account.serverName },
                                style = MaterialTheme.typography.bodySmall,
                                color = ArkTextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                item(key = "mobile-fields") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("显示名称", style = MaterialTheme.typography.bodyMedium, color = ArkTextSecondary)
                        AppearanceTextField(
                            value = userInput,
                            onValueChange = { userInput = it },
                            placeholder = account.userName,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text("服务器备注名", style = MaterialTheme.typography.bodyMedium, color = ArkTextSecondary)
                        AppearanceTextField(
                            value = serverInput,
                            onValueChange = { serverInput = it },
                            placeholder = account.serverName,
                        )
                    }
                }
                item(key = "mobile-avatar-tabs") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("头像", style = MaterialTheme.typography.bodyMedium, color = ArkTextSecondary)
                        Row(
                            modifier = Modifier
                                .clip(PillShape)
                                .background(PanelBg)
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            AVATAR_MODE_TABS.forEachIndexed { idx, label ->
                                AvatarModeTab(
                                    text = label,
                                    selected = activeTab == idx,
                                    onClick = {
                                        activeTab = idx
                                        if (idx == AVATAR_TAB_ICON_PACK && hasOnlineCatalog && iconCatalog.isEmpty() && !iconCatalogLoading) {
                                            onLoadIconCatalog()
                                        }
                                    },
                                )
                            }
                        }
                        if (iconCatalogError != null && activeTab == AVATAR_TAB_ICON_PACK && hasOnlineCatalog) {
                            Text(
                                text = iconCatalogError,
                                style = MaterialTheme.typography.bodySmall,
                                color = CineArkError,
                            )
                        }
                    }
                }
                when (activeTab) {
                    AVATAR_TAB_DEFAULT -> {
                        item(key = "default-avatar") {
                            DefaultAvatarOptionRow(
                                defaultAvatarUrl = account.defaultAvatarUrl,
                                serverType = account.serverType,
                                fallbackInitial = userInput.trim().ifBlank { account.userName }.take(1).uppercase(),
                                selected = selectedAvatar == null,
                                onClick = { selectedAvatar = null },
                            )
                        }
                    }
                    else -> {
                        if (!hasOnlineCatalog) {
                            item(key = "mobile-icon-pack-placeholder") {
                                ThirdPartyIconPackEmptyCard()
                            }
                        } else {
                            item(key = "mobile-lib-search") {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    AppearanceTextField(
                                        value = iconQuery,
                                        onValueChange = { iconQuery = it },
                                        placeholder = "搜索图标名称",
                                        leadingIcon = Icons.Filled.Search,
                                    )
                                    if (iconCatalogLoading) {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            CircularProgressIndicator(
                                                color = ArkTextPrimary,
                                                modifier = Modifier.size(18.dp),
                                                strokeWidth = 2.dp,
                                            )
                                            Text("加载图标库…", style = MaterialTheme.typography.bodySmall, color = ArkTextSecondary)
                                        }
                                    } else if (iconCatalog.isEmpty()) {
                                        AppearanceActionButton(text = "重新加载", primary = false, onClick = onLoadIconCatalog)
                                    }
                                }
                            }
                            if (!iconCatalogLoading && iconCatalog.isNotEmpty() && filteredIconRows.isEmpty()) {
                                item(key = "mobile-lib-empty") {
                                    Text("无匹配图标", style = MaterialTheme.typography.bodyMedium, color = ArkTextSecondary)
                                }
                            } else {
                                val selectedLibUrl = (selectedAvatar as? AccountAvatar.Library)?.imageUrl
                                itemsIndexed(filteredIconRows, key = { idx, row -> "m-lib-$idx-${row.firstOrNull()?.url.orEmpty()}" }) { _, rowIcons ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        rowIcons.forEach { icon ->
                                            val iconRequest = remember(icon.url) {
                                                ImageRequest.Builder(iconContext).data(icon.url).size(128).build()
                                            }
                                            Column(
                                                modifier = Modifier.weight(1f),
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                            ) {
                                                AvatarPickerCircleTile(
                                                    selected = selectedLibUrl == icon.url,
                                                    sizeDp = 50,
                                                    onClick = {
                                                        selectedAvatar = AccountAvatar.Library(
                                                            fileName = "",
                                                            catalogUrl = AccountAvatarPresets.DEFAULT_AVATAR_CATALOG_URL,
                                                            imageUrl = icon.url,
                                                            name = icon.name,
                                                        )
                                                    },
                                                ) {
                                                    AsyncImage(
                                                        model = iconRequest,
                                                        contentDescription = icon.name,
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier.fillMaxSize(),
                                                    )
                                                }
                                                Spacer(Modifier.height(4.dp))
                                                Text(
                                                    text = icon.name,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = ArkTextSecondary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    textAlign = TextAlign.Center,
                                                )
                                            }
                                        }
                                        repeat((4 - rowIcons.size).coerceAtLeast(0)) {
                                            Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        return
    }

    Box(
        modifier
            .fillMaxSize()
            .background(ArkBgDeep)
            .padding(horizontal = 48.dp, vertical = 30.dp),
    ) {
        Column(Modifier.fillMaxSize()) {
            // 顶栏：左大标题 + 右「恢复默认」「保存」「取消」
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "编辑显示资料",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = ArkTextPrimary,
                )
                Spacer(Modifier.weight(1f))
                AppearanceActionButton(
                    text = "恢复默认",
                    primary = false,
                    onClick = {
                        userInput = account.userName
                        serverInput = account.serverName
                        selectedAvatar = null
                        activeTab = AVATAR_TAB_DEFAULT
                    },
                )
                Spacer(Modifier.width(10.dp))
                AppearanceActionButton(
                    text = "保存",
                    primary = true,
                    onClick = { onSave(serverInput, userInput, selectedAvatar) },
                )
                Spacer(Modifier.width(10.dp))
                AppearanceActionButton(
                    text = "取消",
                    primary = false,
                    onClick = onDismiss,
                )
            }
            Spacer(Modifier.height(24.dp))
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(32.dp),
            ) {
                // 左栏：账号预览
                Column(
                    modifier = Modifier
                        .width(224.dp)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "账号预览",
                        style = MaterialTheme.typography.labelMedium,
                        color = ArkTextSecondary,
                    )
                    Spacer(Modifier.height(18.dp))
                    Box(
                        Modifier
                            .size(132.dp)
                            .border(1.dp, CineArkBorderSubtle, CircleShape)
                            .padding(4.dp)
                            .clip(CircleShape)
                            .background(CineArkControlIdle),
                        contentAlignment = Alignment.Center,
                    ) {
                        AccountAvatarCircleContent(
                            avatarUrl = previewAvatarUrl,
                            avatarOverride = selectedAvatar,
                            fallbackInitial = userInput.trim().ifBlank { serverInput }.take(1).uppercase(),
                            serverType = account.serverType,
                            emojiSizeSp = 58,
                            showBrandFallback = selectedAvatar == null,
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = userInput.trim().ifBlank { account.userName },
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = ArkTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = serverInput.trim().ifBlank { account.serverName },
                        style = MaterialTheme.typography.bodySmall,
                        color = ArkTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                // 垂直分割线
                Box(
                    Modifier
                        .width(1.dp)
                        .fillMaxHeight()
                        .padding(bottom = 24.dp)
                        .background(CineArkGlassHighlight),
                )
                // 右栏：显示名称 / 服务器备注名 + 头像分段切换（默认 / 图标库）+ 选择列表
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                ) {
                    Text("显示名称", style = MaterialTheme.typography.bodyMedium, color = ArkTextSecondary)
                    Spacer(Modifier.height(6.dp))
                    AppearanceTextField(
                        value = userInput,
                        onValueChange = { userInput = it },
                        placeholder = account.userName,
                        focusRequester = nameFieldFocus,
                    )
                    Spacer(Modifier.height(12.dp))
                    Text("服务器备注名", style = MaterialTheme.typography.bodyMedium, color = ArkTextSecondary)
                    Spacer(Modifier.height(6.dp))
                    AppearanceTextField(
                        value = serverInput,
                        onValueChange = { serverInput = it },
                        placeholder = account.serverName,
                    )
                    Spacer(Modifier.height(14.dp))
                    Text("头像", style = MaterialTheme.typography.bodyMedium, color = ArkTextSecondary)
                    Spacer(Modifier.height(8.dp))
                    val filteredIconRows = remember(iconCatalog, iconQuery) {
                        val trimmed = iconQuery.trim()
                        val filtered = if (trimmed.isEmpty()) {
                            iconCatalog
                        } else {
                            iconCatalog.filter { it.name.contains(trimmed, ignoreCase = true) }
                        }
                        filtered.chunked(6)
                    }
                    val iconContext = LocalContext.current
                    Row(
                        modifier = Modifier
                            .clip(PillShape)
                            .background(PanelBg)
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        AVATAR_MODE_TABS.forEachIndexed { idx, label ->
                            AvatarModeTab(
                                text = label,
                                selected = activeTab == idx,
                                onClick = {
                                    activeTab = idx
                                    if (idx == AVATAR_TAB_ICON_PACK && hasOnlineCatalog && iconCatalog.isEmpty() && !iconCatalogLoading) {
                                        onLoadIconCatalog()
                                    }
                                },
                            )
                        }
                    }
                    if (iconCatalogError != null && activeTab == AVATAR_TAB_ICON_PACK && hasOnlineCatalog) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = iconCatalogError,
                            style = MaterialTheme.typography.bodySmall,
                            color = CineArkError,
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentPadding = PaddingValues(bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        when (activeTab) {
                            AVATAR_TAB_DEFAULT -> {
                                item(key = "default-avatar") {
                                    DefaultAvatarOptionRow(
                                        defaultAvatarUrl = account.defaultAvatarUrl,
                                        serverType = account.serverType,
                                        fallbackInitial = userInput.trim().ifBlank { account.userName }.take(1).uppercase(),
                                        selected = selectedAvatar == null,
                                        onClick = { selectedAvatar = null },
                                    )
                                }
                            }
                            else -> {
                                if (!hasOnlineCatalog) {
                                    item(key = "library-icon-pack-placeholder") {
                                        ThirdPartyIconPackEmptyCard()
                                    }
                                } else {
                                    item(key = "library-search") {
                                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                            AppearanceTextField(
                                                value = iconQuery,
                                                onValueChange = { iconQuery = it },
                                                placeholder = "搜索图标名称",
                                                leadingIcon = Icons.Filled.Search,
                                            )
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text("第三方图标库", style = MaterialTheme.typography.bodyMedium, color = ArkTextSecondary)
                                                Text(
                                                    text = if (iconCatalogLoading) "加载中…" else "${iconCatalog.size} 个图标",
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = ArkTextSecondary,
                                                )
                                            }
                                            if (iconCatalogLoading) {
                                                Row(
                                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    CircularProgressIndicator(
                                                        color = ArkTextPrimary,
                                                        modifier = Modifier.size(20.dp),
                                                        strokeWidth = 2.dp,
                                                    )
                                                    Text("加载图标库…", style = MaterialTheme.typography.bodySmall, color = ArkTextSecondary)
                                                }
                                            } else if (iconCatalog.isEmpty()) {
                                                AppearanceActionButton(
                                                    text = "重新加载",
                                                    primary = false,
                                                    onClick = onLoadIconCatalog,
                                                )
                                            }
                                        }
                                    }
                                    if (!iconCatalogLoading && iconCatalog.isNotEmpty() && filteredIconRows.isEmpty()) {
                                        item(key = "library-empty") {
                                            Text(
                                                text = "无匹配图标",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = ArkTextSecondary,
                                            )
                                        }
                                    } else {
                                        val selectedLibUrl = (selectedAvatar as? AccountAvatar.Library)?.imageUrl
                                        itemsIndexed(filteredIconRows, key = { idx, row -> "lib-row-$idx-${row.firstOrNull()?.url.orEmpty()}" }) { _, rowIcons ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                            ) {
                                                rowIcons.forEach { icon ->
                                                    val isSelected = selectedLibUrl == icon.url
                                                    val iconRequest = remember(icon.url) {
                                                        ImageRequest.Builder(iconContext)
                                                            .data(icon.url)
                                                            .size(128)
                                                            .build()
                                                    }
                                                    Column(
                                                        modifier = Modifier.weight(1f),
                                                        horizontalAlignment = Alignment.CenterHorizontally,
                                                    ) {
                                                        AvatarPickerCircleTile(
                                                            selected = isSelected,
                                                            sizeDp = 52,
                                                            onClick = {
                                                                selectedAvatar = AccountAvatar.Library(
                                                                    fileName = "",
                                                                    catalogUrl = AccountAvatarPresets.DEFAULT_AVATAR_CATALOG_URL,
                                                                    imageUrl = icon.url,
                                                                    name = icon.name,
                                                                )
                                                            },
                                                        ) {
                                                            AsyncImage(
                                                                model = iconRequest,
                                                                contentDescription = icon.name,
                                                                contentScale = ContentScale.Crop,
                                                                modifier = Modifier.fillMaxSize(),
                                                            )
                                                        }
                                                        Spacer(Modifier.height(5.dp))
                                                        Text(
                                                            text = icon.name,
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = ArkTextSecondary,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                            textAlign = TextAlign.Center,
                                                        )
                                                    }
                                                }
                                                repeat((6 - rowIcons.size).coerceAtLeast(0)) {
                                                    Spacer(Modifier.weight(1f))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 尚未配置第三方图标包时的静态预留空态卡（不发起无效网络请求）。 */
@Composable
private fun ThirdPartyIconPackEmptyCard(
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(IconPackEmptyCardShape)
            .background(CineArkGlassFill, IconPackEmptyCardShape)
            .border(1.dp, CineArkGlassBorder, IconPackEmptyCardShape)
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(CineArkPrimary.copy(alpha = 0.14f))
                .border(1.dp, CineArkPrimary.copy(alpha = 0.35f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.PhotoLibrary,
                contentDescription = null,
                tint = CineArkGoldLight,
                modifier = Modifier.size(22.dp),
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "暂未配置第三方图标包",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = ArkTextPrimary,
            )
            Text(
                text = "后续支持导入第三方图标包，当前请先使用服务器默认头像。",
                style = MaterialTheme.typography.bodySmall,
                color = ArkTextSecondary,
            )
        }
    }
}

@Composable
private fun DefaultAvatarOptionRow(
    defaultAvatarUrl: String?,
    serverType: ServerType,
    fallbackInitial: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        AvatarPickerCircleTile(
            selected = selected,
            sizeDp = 64,
            onClick = onClick,
        ) {
            AccountAvatarCircleContent(
                avatarUrl = defaultAvatarUrl,
                avatarOverride = null,
                fallbackInitial = fallbackInitial,
                serverType = serverType,
                showBrandFallback = true,
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "默认头像",
                style = MaterialTheme.typography.titleSmall,
                color = ArkTextPrimary,
            )
            Text(
                text = "默认使用服务器头像或图标。",
                style = MaterialTheme.typography.bodySmall,
                color = ArkTextSecondary,
            )
        }
    }
}

@Composable
private fun AvatarPickerCircleTile(
    selected: Boolean,
    sizeDp: Int,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.12f else 1f,
        animationSpec = FocusScaleSpec,
        label = "avatarTileScale",
    )
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(if (focused) CineArkControlHover else CineArkControlIdle)
                .border(
                    width = when {
                        focused -> 2.5.dp
                        selected -> 2.dp
                        else -> 1.5.dp
                    },
                    color = when {
                        focused -> Color.White
                        selected -> ArkAccentGold
                        else -> CineArkGlassHighlight
                    },
                    shape = CircleShape,
                )
                .onFocusChanged { focused = it.isFocused || it.hasFocus }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onClick,
                )
                .focusable(),
            contentAlignment = Alignment.Center,
        ) {
            content()
        }
        if (selected) {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(ArkAccentGold)
                    .border(1.5.dp, ArkBgDeep, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = "已选中",
                    tint = ArkBgDeep,
                    modifier = Modifier.size(12.dp),
                )
            }
        }
    }
}

/** 共用绘制层药丸按钮（统一 AvatarModeTab / AppearanceActionButton / RouteSubmitPill）。 */
@Composable
private fun AccountPillButton(
    text: String,
    height: Dp,
    horizontalPadding: Dp,
    textStyle: TextStyle,
    backgroundColor: (focused: Boolean) -> Color,
    contentColor: (focused: Boolean) -> Color,
    fontWeight: (focused: Boolean) -> FontWeight,
    borderColor: ((focused: Boolean) -> Color)? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused && enabled) 1.05f else 1f,
        animationSpec = FocusScaleSpec,
        label = "accountPillScale",
    )
    val bColor = borderColor?.invoke(focused)
    Box(
        modifier
            .height(height)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(PillShape)
            .background(backgroundColor(focused))
            .then(
                if (bColor != null && bColor != Color.Transparent) {
                    Modifier.border(1.dp, bColor, PillShape)
                } else {
                    Modifier
                },
            )
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .focusable()
            .padding(horizontal = horizontalPadding),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = textStyle,
            fontWeight = fontWeight(focused),
            color = contentColor(focused),
        )
    }
}

@Composable
private fun AvatarModeTab(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    AccountPillButton(
        text = text,
        height = 34.dp,
        horizontalPadding = 18.dp,
        textStyle = MaterialTheme.typography.bodyMedium,
        backgroundColor = { focused ->
            when {
                focused -> ArkFocusBg
                selected -> CineArkSurfaceElevated
                else -> Color.Transparent
            }
        },
        contentColor = { focused ->
            if (focused) ArkFocusText else if (selected) ArkTextPrimary else ArkTextSecondary
        },
        fontWeight = { focused -> if (selected || focused) FontWeight.Bold else FontWeight.Medium },
        onClick = onClick,
    )
}

@Composable
private fun AppearanceActionButton(
    text: String,
    primary: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    AccountPillButton(
        text = text,
        height = 40.dp,
        horizontalPadding = 20.dp,
        textStyle = MaterialTheme.typography.bodyMedium,
        backgroundColor = { focused ->
            when {
                !enabled -> CineArkSurfaceDisabled
                focused -> ArkFocusBg
                primary -> CineArkSurfaceDisabled
                else -> Color.Transparent
            }
        },
        contentColor = { focused ->
            when {
                !enabled -> CineArkTextDim
                focused -> ArkFocusText
                primary -> Color.White
                else -> ArkTextSecondary
            }
        },
        fontWeight = { focused -> if (primary || focused) FontWeight.SemiBold else FontWeight.Medium },
        borderColor = { focused -> if (!focused && !primary) CineArkBorderStrong else Color.Transparent },
        enabled = enabled,
        onClick = onClick,
    )
}

@Composable
private fun AppearanceTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    leadingIcon: ImageVector? = null,
    focusRequester: FocusRequester? = null,
    tag: String? = null,
) {
    ArkTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = placeholder,
        textStyle = MaterialTheme.typography.bodyLarge,
        textColor = ArkTextPrimary,
        placeholderColor = CineArkTextDim,
        hintColor = ArkHintGrey,
        cursorColor = ArkTextPrimary,
        containerBgDefault = CineArkControlIdle,
        containerBgFocused = CineArkControlHover,
        borderDefault = CineArkBorderSubtle,
        borderFocused = ArkFocusBg,
        borderEditing = ArkAccentGold,
        borderWidthDefault = 1.dp,
        borderWidthFocused = 2.dp,
        cornerRadius = 12.dp,
        height = 48.dp,
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalSpacing = 10.dp,
        leadingContent = leadingIcon?.let { icon ->
            {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = ArkHintGrey,
                    modifier = Modifier.size(18.dp),
                )
            }
        },
        containerFocusRequester = focusRequester,
        fieldTestTag = tag,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
    )
}

/**
 * 服务器多线路管理浮层：
 * - 左栏圆形头像 + 昵称/服务器名。
 * - 右栏：默认线路 ✓ + 自定义线路胶囊列表（右侧带 ✓，长按编辑或删除）+ 「+ 添加线路」入口。
 * - 点击「+ 添加线路」或编辑线路进入与 `AddAccountScreen` 同构的双栏扫码添加/编辑页（支持手机扫码填写 + 电视端手动填写）。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AccountServerRouteOverlay(
    account: WatchAccount,
    onSelectRoute: (routeUrl: String?) -> Unit,
    onAddRoute: (name: String, url: String) -> Unit,
    onUpdateRoute: (routeId: String, name: String, url: String) -> Unit,
    onDeleteRoute: (routeId: String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    routeError: String? = null,
) {
    var editingRoute by remember { mutableStateOf<ServerRoute?>(null) }
    var showAddRoute by remember { mutableStateOf(false) }
    var actionRouteTarget by remember { mutableStateOf<ServerRoute?>(null) }

    ArkBackHandler(enabled = actionRouteTarget != null) { actionRouteTarget = null }
    ArkBackHandler(enabled = actionRouteTarget == null && (showAddRoute || editingRoute != null)) {
        showAddRoute = false
        editingRoute = null
    }

    if (showAddRoute || editingRoute != null) {
        val target = editingRoute
        AccountAddRouteOverlay(
            initialName = target?.name.orEmpty(),
            initialUrl = target?.url.orEmpty(),
            isEdit = target != null,
            onSubmit = { name, url ->
                if (target != null) {
                    onUpdateRoute(target.id, name, url)
                } else {
                    onAddRoute(name, url)
                }
                showAddRoute = false
                editingRoute = null
            },
            onCancel = {
                showAddRoute = false
                editingRoute = null
            },
            modifier = modifier,
        )
        return
    }

    val profile = LocalArkUiProfile.current
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(profile.isTv) {
        if (profile.isTv) runCatching { firstFocus.requestFocus() }
    }
    val activeDefault = account.selectedRouteUrl.isNullOrBlank()
    val defaultUrlDisplay = account.defaultBaseUrl.ifBlank { account.baseUrl }

    Box(
        modifier
            .fillMaxSize()
            .background(AccountOverlayBgBrush),
    ) {
        // 右上柔和氛围光晕
        Box(
            Modifier
                .fillMaxSize()
                .background(RouteOverlayGlowBrush),
        )
        if (profile.isMobileLayout) {
            val compactTopSafe = rememberCompactTopSafePadding(extra = 10.dp)
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .horizontalDisplayCutoutPadding()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 20.dp, end = 20.dp, top = compactTopSafe, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "服务器线路",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = ArkTextPrimary,
                )
                Text(
                    text = "点击切换线路，长按可编辑或删除。",
                    style = MaterialTheme.typography.bodySmall,
                    color = ArkTextSecondary,
                )
                if (!routeError.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(CineArkError.copy(alpha = 0.14f))
                            .border(1.dp, CineArkError.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        Text(
                            text = routeError,
                            style = MaterialTheme.typography.bodySmall,
                            color = CineArkError,
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                AccountMenuCapsule(
                    text = "默认线路",
                    subtitle = defaultUrlDisplay,
                    trailing = if (activeDefault) "✓" else null,
                    onClick = { onSelectRoute(null) },
                    modifier = Modifier.fillMaxWidth(),
                )
                account.routes.forEach { route ->
                    val isSelected = !activeDefault &&
                        account.selectedRouteUrl.equals(route.url, ignoreCase = true)
                    AccountMenuCapsule(
                        text = route.name,
                        subtitle = route.url,
                        trailing = if (isSelected) "✓" else null,
                        onClick = { onSelectRoute(route.url) },
                        onLongClick = { actionRouteTarget = route },
                        onLongClickLabel = "线路操作",
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Spacer(Modifier.height(4.dp))
                AccountMenuCapsule(
                    text = "添加线路",
                    leadingIcon = Icons.Filled.Add,
                    onClick = { showAddRoute = true },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 80.dp, vertical = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AccountAvatarStage(account = account)
                Spacer(Modifier.width(96.dp))
                Column(
                    modifier = Modifier
                        .width(340.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "服务器线路",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = ArkTextPrimary,
                    )
                    Text(
                        text = "点击切换线路，长按可编辑或删除。",
                        style = MaterialTheme.typography.bodySmall,
                        color = ArkTextSecondary,
                    )
                    if (!routeError.isNullOrBlank()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(CineArkError.copy(alpha = 0.14f))
                                .border(1.dp, CineArkError.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                        ) {
                            Text(
                                text = routeError,
                                style = MaterialTheme.typography.bodySmall,
                                color = CineArkError,
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    AccountMenuCapsule(
                        text = "默认线路",
                        subtitle = defaultUrlDisplay,
                        trailing = if (activeDefault) "✓" else null,
                        focusRequester = firstFocus,
                        onClick = { onSelectRoute(null) },
                    )
                    account.routes.forEach { route ->
                        val isSelected = !activeDefault &&
                            account.selectedRouteUrl.equals(route.url, ignoreCase = true)
                        AccountMenuCapsule(
                            text = route.name,
                            subtitle = route.url,
                            trailing = if (isSelected) "✓" else null,
                            onClick = { onSelectRoute(route.url) },
                            onLongClick = { actionRouteTarget = route },
                            onLongClickLabel = "线路操作",
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    AccountMenuCapsule(
                        text = "添加线路",
                        leadingIcon = Icons.Filled.Add,
                        onClick = { showAddRoute = true },
                    )
                }
            }
        }
        GlobalHintText(
            modifier = Modifier.align(Alignment.BottomEnd),
            text = "长按确定管理线路",
        )

        // 长按自定义线路子菜单（编辑 / 删除）
        val targetRoute = actionRouteTarget
        if (targetRoute != null) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(CineArkScrimMedium),
                contentAlignment = Alignment.Center,
            ) {
                val editFocus = remember { FocusRequester() }
                LaunchedEffect(targetRoute.id, profile.isTv) {
                    if (profile.isTv) runCatching { editFocus.requestFocus() }
                }
                Column(
                    Modifier
                        .then(
                            if (profile.isTv) {
                                Modifier.width(320.dp)
                            } else {
                                Modifier.fillMaxWidth(0.90f).widthIn(max = 320.dp)
                            },
                        )
                        .clip(RouteDialogShape)
                        .background(PanelBg)
                        .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = targetRoute.name,
                        style = MaterialTheme.typography.titleLarge,
                        color = ArkTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = targetRoute.url,
                        style = MaterialTheme.typography.bodySmall,
                        color = ArkTextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    RouteActionMenuRow(
                        icon = Icons.Filled.Edit,
                        label = "编辑",
                        focusRequester = editFocus,
                        onClick = {
                            actionRouteTarget = null
                            editingRoute = targetRoute
                        },
                    )
                    RouteActionMenuRow(
                        icon = Icons.Filled.DeleteOutline,
                        label = "删除",
                        onClick = {
                            actionRouteTarget = null
                            onDeleteRoute(targetRoute.id)
                        },
                    )
                    RouteActionMenuRow(
                        icon = null,
                        label = "取消",
                        onClick = { actionRouteTarget = null },
                    )
                }
            }
        }
    }
}

@Composable
private fun RouteActionMenuRow(
    icon: ImageVector?,
    label: String,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.02f else 1f,
        animationSpec = FocusScaleSpec,
        label = "routeActionScale",
    )
    Row(
        Modifier
            .fillMaxWidth()
            .height(48.dp)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(RouteActionRowShape)
            .background(if (focused) ArkFocusBg else CineArkGlassHighlight)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .focusable()
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (focused) ArkFocusText else ArkTextPrimary,
                modifier = Modifier.size(20.dp),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            color = if (focused) ArkFocusText else ArkTextPrimary,
        )
    }
}

/**
 * 添加 / 编辑服务器线路双栏页：
 * - 左栏：「用手机扫码填写」+ 二维码（启动 [QrAddRouteServer] 本地 HTTP 服务，手机保存后自动回填保存）
 * - 右栏：电视端手动输入框（`add_route_url_field` / `add_route_name_field`）+ 提交胶囊「添加线路 / 保存修改」+「取消」
 */
@Composable
fun AccountAddRouteOverlay(
    initialName: String = "",
    initialUrl: String = "",
    isEdit: Boolean = false,
    onSubmit: (name: String, url: String) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ArkBackHandler { onCancel() }
    val profile = LocalArkUiProfile.current
    val showQr = resolveShouldShowQrLogin(profile)
    var urlInput by remember(initialUrl) { mutableStateOf(initialUrl) }
    var nameInput by remember(initialName) { mutableStateOf(initialName) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var qrUrl by remember { mutableStateOf<String?>(null) }

    val qrServer = remember { QrAddRouteServer() }
    LaunchedEffect(showQr, initialUrl, initialName, isEdit) {
        if (!showQr) return@LaunchedEffect
        val startedUrl = withContext(Dispatchers.IO) {
            qrServer.start(
                initialUrl = initialUrl,
                initialName = initialName,
                isEdit = isEdit,
            ) { result ->
                onSubmit(result.name, result.url)
            }
        }
        qrUrl = startedUrl.takeIf { it.isNotBlank() }
    }
    DisposableEffect(showQr, initialUrl, initialName, isEdit) {
        onDispose { if (showQr) qrServer.stop() }
    }
    DisposableEffect(Unit) {
        onDispose { qrServer.shutdown() }
    }

    val urlFocus = remember { FocusRequester() }
    LaunchedEffect(profile.isTv) {
        if (profile.isTv) runCatching { urlFocus.requestFocus() }
    }

    if (profile.isMobileLayout) {
        val compactTopSafe = rememberCompactTopSafePadding(extra = 10.dp)
        Column(
            modifier
                .fillMaxSize()
                .background(ArkBgDeep)
                .horizontalDisplayCutoutPadding()
                .imePadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, top = compactTopSafe, bottom = 24.dp)
                .testTag("add_route_root"),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = if (isEdit) "编辑线路" else "添加线路",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold,
                color = ArkTextPrimary,
            )
            RouteFormField(
                value = urlInput,
                onValueChange = { urlInput = it; errorMsg = null },
                placeholder = "线路地址（如 https://example.com:8096）",
                icon = Icons.Filled.Dns,
                focusRequester = urlFocus,
                tag = "add_route_url_field",
            )
            RouteFormField(
                value = nameInput,
                onValueChange = { nameInput = it; errorMsg = null },
                placeholder = "名称",
                icon = Icons.AutoMirrored.Filled.Label,
                tag = "add_route_name_field",
            )
            errorMsg?.let { err ->
                Text(text = err, style = MaterialTheme.typography.bodySmall, color = CineArkError)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val submitEnabled = urlInput.isNotBlank() && nameInput.isNotBlank()
                RouteSubmitPill(
                    text = if (isEdit) "保存修改" else "添加线路",
                    enabled = submitEnabled,
                    primary = true,
                    onClick = {
                        val u = urlInput.trim()
                        val n = nameInput.trim()
                        when {
                            u.isEmpty() -> errorMsg = "请填写线路地址"
                            n.isEmpty() -> errorMsg = "请填写名称"
                            else -> onSubmit(n, u)
                        }
                    },
                    modifier = Modifier.testTag("add_route_submit_button"),
                )
                RouteSubmitPill(
                    text = "取消",
                    enabled = true,
                    primary = false,
                    onClick = onCancel,
                )
            }
        }
        return
    }

    Box(
        modifier
            .fillMaxSize()
            .background(ArkBgDeep),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 80.dp, vertical = 40.dp)
                .testTag("add_route_root"),
        ) {
            Text(
                text = if (isEdit) "编辑线路" else "添加线路",
                style = MaterialTheme.typography.displaySmall.copy(fontSize = 36.sp),
                fontWeight = FontWeight.SemiBold,
                color = ArkTextPrimary,
            )
            Spacer(Modifier.height(28.dp))
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(56.dp),
                verticalAlignment = Alignment.Top,
            ) {
                // 左栏：用手机扫码填写
                Column(
                    modifier = Modifier.weight(0.4f),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "用手机扫码填写",
                        style = MaterialTheme.typography.titleMedium,
                        color = ArkTextPrimary,
                    )
                    Text(
                        text = "扫码在手机填写，电视自动保存。",
                        style = MaterialTheme.typography.bodySmall,
                        color = ArkTextSecondary,
                    )
                    Spacer(Modifier.height(6.dp))
                    RouteQrCodeBox(
                        content = qrUrl,
                        modifier = Modifier.size(180.dp),
                    )
                    qrUrl?.let { u ->
                        Text(
                            text = u,
                            style = MaterialTheme.typography.labelSmall,
                            color = ArkHintGrey,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                // 右栏：手动填写线路地址与名称
                Column(
                    modifier = Modifier
                        .weight(0.6f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    RouteFormField(
                        value = urlInput,
                        onValueChange = { urlInput = it; errorMsg = null },
                        placeholder = "线路地址（如 https://example.com:8096）",
                        icon = Icons.Filled.Dns,
                        focusRequester = urlFocus,
                        tag = "add_route_url_field",
                    )
                    RouteFormField(
                        value = nameInput,
                        onValueChange = { nameInput = it; errorMsg = null },
                        placeholder = "名称",
                        icon = Icons.AutoMirrored.Filled.Label,
                        tag = "add_route_name_field",
                    )
                    errorMsg?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = CineArkError,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        val submitEnabled = urlInput.isNotBlank() && nameInput.isNotBlank()
                        RouteSubmitPill(
                            text = if (isEdit) "保存修改" else "添加线路",
                            enabled = submitEnabled,
                            primary = true,
                            onClick = {
                                val u = urlInput.trim()
                                val n = nameInput.trim()
                                when {
                                    u.isEmpty() -> errorMsg = "请填写线路地址。"
                                    n.isEmpty() -> errorMsg = "请填写名称。"
                                    else -> onSubmit(n, u)
                                }
                            },
                            modifier = Modifier.testTag("add_route_submit_button"),
                        )
                        RouteSubmitPill(
                            text = "取消",
                            enabled = true,
                            primary = false,
                            onClick = onCancel,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RouteFormField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    icon: ImageVector,
    focusRequester: FocusRequester? = null,
    tag: String? = null,
) {
    ArkTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = placeholder,
        textStyle = MaterialTheme.typography.titleMedium,
        textColor = ArkTextPrimary,
        placeholderColor = CineArkTextDim,
        hintColor = ArkHintGrey,
        cursorColor = ArkTextPrimary,
        containerBgDefault = CineArkControlIdle,
        containerBgFocused = CineArkControlHover,
        borderDefault = CineArkBorderStrong,
        borderFocused = ArkFocusBg,
        borderEditing = ArkAccentGold,
        borderWidthDefault = 1.dp,
        borderWidthFocused = 2.dp,
        cornerRadius = 12.dp,
        height = 60.dp,
        contentPadding = PaddingValues(horizontal = 18.dp),
        horizontalSpacing = 14.dp,
        leadingContent = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = ArkHintGrey,
                modifier = Modifier.size(20.dp),
            )
        },
        containerFocusRequester = focusRequester,
        fieldTestTag = tag,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
    )
}

@Composable
private fun RouteSubmitPill(
    text: String,
    enabled: Boolean,
    primary: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AccountPillButton(
        text = text,
        height = 48.dp,
        horizontalPadding = 28.dp,
        textStyle = MaterialTheme.typography.titleMedium,
        backgroundColor = { focused ->
            when {
                !enabled -> CineArkSurfaceDisabled
                focused || primary -> ArkFocusBg
                else -> ArkBtnUnfocused
            }
        },
        contentColor = { focused ->
            when {
                !enabled -> ArkHintGrey
                primary || focused -> ArkFocusText
                else -> ArkTextPrimary
            }
        },
        fontWeight = { FontWeight.Bold },
        enabled = enabled,
        onClick = onClick,
        modifier = modifier,
    )
}

@Composable
private fun RouteQrCodeBox(content: String?, modifier: Modifier = Modifier) {
    val bitmap by produceState<android.graphics.Bitmap?>(null, content) {
        value = null
        if (!content.isNullOrBlank()) {
            value = withContext(Dispatchers.Default) {
                runCatching { QrLoginServer.qrBitmap(content) }.getOrNull()
            }
        }
    }
    Box(
        modifier = modifier
            .clip(QrBoxShape)
            .background(Color.White, QrBoxShape)
            .padding(12.dp),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "添加线路二维码",
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            CircularProgressIndicator(
                color = CardIdleBg,
                modifier = Modifier.size(28.dp),
            )
        }
    }
}

// —— 统一左侧滑出「服务器与媒体库」抽屉（TV 与手机统一从屏幕左侧滑入）——

private val DrawerTvPanelShape = RoundedCornerShape(20.dp)
private val DrawerMobilePanelShape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp)
private val DrawerServerCardShape = RoundedCornerShape(14.dp)
private val DrawerServerHeaderShape = RoundedCornerShape(10.dp)
private val DrawerTogglePillShape = RoundedCornerShape(9.dp)
private val DrawerRouteChipShape = RoundedCornerShape(8.dp)
private val DrawerLibraryCardShape = RoundedCornerShape(10.dp)
private val DrawerFooterButtonShape = RoundedCornerShape(11.dp)
private val DrawerLibraryCardScrim = Brush.verticalGradient(
    colorStops = arrayOf(
        0.0f to Color.Transparent,
        0.42f to CineArkBg.copy(alpha = 0.20f),
        1.0f to CineArkBg.copy(alpha = 0.88f),
    ),
)

private const val DRAWER_MAX_INLINE_LIBRARIES = 6
private const val DRAWER_OVERFLOW_LEADING_LIBRARIES = 5

/** 抽屉中单个服务器的媒体库目录状态快照。 */
@Immutable
data class DrawerServerLibraries(
    val views: List<MediaLibraryView> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
)

internal data class DrawerRouteChoice(
    val label: String,
    val routeUrl: String?,
    val active: Boolean,
)

/** 解析服务器可切换的线路集合（仅当总可用线路数 > 1 时返回非空列表）。 */
internal fun resolveDrawerRouteChoices(server: MediaServer): List<DrawerRouteChoice> {
    if (server.routes.isEmpty()) return emptyList()
    val defaultUrl = server.defaultBaseUrl.ifBlank { server.baseUrl }.trim().trimEnd('/')
    val normalizedSelected = server.selectedRouteUrl?.trim()?.trimEnd('/')
    val activeDefault = normalizedSelected.isNullOrBlank()
    val choices = mutableListOf<DrawerRouteChoice>()
    val hasDefaultInList = server.routes.any {
        it.url.trim().trimEnd('/').equals(defaultUrl, ignoreCase = true)
    }
    if (!hasDefaultInList) {
        choices += DrawerRouteChoice(
            label = "默认",
            routeUrl = null,
            active = activeDefault,
        )
    }
    server.routes.forEach { route ->
        val normalizedRouteUrl = route.url.trim().trimEnd('/')
        val matchesDefault = normalizedRouteUrl.equals(defaultUrl, ignoreCase = true)
        val isSelected = if (hasDefaultInList && activeDefault) {
            matchesDefault
        } else {
            !activeDefault && normalizedSelected.equals(normalizedRouteUrl, ignoreCase = true)
        }
        choices += DrawerRouteChoice(
            label = route.name.ifBlank { route.url },
            routeUrl = if (hasDefaultInList && matchesDefault) null else route.url,
            active = isSelected,
        )
    }
    return if (choices.size > 1) choices else emptyList()
}

private sealed interface DrawerLibrarySlot {
    data class ViewCard(val view: MediaLibraryView) : DrawerLibrarySlot
    data class MoreCard(val remainingCount: Int, val totalCount: Int) : DrawerLibrarySlot
}

/**
 * 统一左侧滑出「服务器与媒体库」抽屉（TV 与手机统一从屏幕左侧滑入，无彩点、无跨服搜索开关）：
 * - 顶栏：「服务器与媒体库」+ 关闭按钮；
 * - 服务器列表：活跃服务器暖金玻璃高亮；多线路活跃服内联展示线路切换胶囊；右侧「媒体库 ▾/▴」默认折叠，点击展开 2 列 2:1 服务器原图目录卡（最多 3 行 6 张，超出显示前 5 张 + 第 6 张「其余 N 个 ›」跳转全屏网格）；
 * - 底栏：「+ 添加服务器」与「管理全部账号」。
 */
@Composable
fun ServerLibraryDrawerOverlay(
    visible: Boolean,
    servers: List<MediaServer>,
    activeServerId: String?,
    librariesForServer: (serverId: String) -> DrawerServerLibraries,
    onSelectServer: (MediaServer) -> Unit,
    onSelectRoute: (serverId: String, routeUrl: String?) -> Unit,
    onOpenLibraryView: (MediaServer, MediaLibraryView) -> Unit,
    onOpenAllLibraries: (MediaServer) -> Unit,
    onRetryServerLibraries: (serverId: String) -> Unit,
    onAddServer: () -> Unit,
    onManageAccounts: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ArkBackHandler(enabled = visible, onBack = onDismiss)

    Box(modifier = modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(durationMillis = 180)),
            exit = fadeOut(tween(durationMillis = 150)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(CineArkScrimMedium)
                    .pointerInput(onDismiss) {
                        detectTapGestures { onDismiss() }
                    },
            )
        }

        AnimatedVisibility(
            visible = visible,
            modifier = Modifier.align(Alignment.CenterStart),
            enter = slideInHorizontally(
                animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
            ) { -it } + fadeIn(tween(durationMillis = 180)),
            exit = slideOutHorizontally(
                animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
            ) { -it } + fadeOut(tween(durationMillis = 140)),
        ) {
            ServerLibraryDrawerPanel(
                visible = visible,
                servers = servers,
                activeServerId = activeServerId,
                librariesForServer = librariesForServer,
                onSelectServer = onSelectServer,
                onSelectRoute = onSelectRoute,
                onOpenLibraryView = onOpenLibraryView,
                onOpenAllLibraries = onOpenAllLibraries,
                onRetryServerLibraries = onRetryServerLibraries,
                onAddServer = onAddServer,
                onManageAccounts = onManageAccounts,
                onDismiss = onDismiss,
            )
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun ServerLibraryDrawerPanel(
    visible: Boolean,
    servers: List<MediaServer>,
    activeServerId: String?,
    librariesForServer: (serverId: String) -> DrawerServerLibraries,
    onSelectServer: (MediaServer) -> Unit,
    onSelectRoute: (serverId: String, routeUrl: String?) -> Unit,
    onOpenLibraryView: (MediaServer, MediaLibraryView) -> Unit,
    onOpenAllLibraries: (MediaServer) -> Unit,
    onRetryServerLibraries: (serverId: String) -> Unit,
    onAddServer: () -> Unit,
    onManageAccounts: () -> Unit,
    onDismiss: () -> Unit,
) {
    val profile = LocalArkUiProfile.current
    val isMobile = profile.isMobileLayout
    var expandedServerIds by remember { mutableStateOf(emptySet<String>()) }
    var panelHasFocus by remember { mutableStateOf(false) }
    val firstServerFocus = remember { FocusRequester() }
    val activeServerFocus = remember { FocusRequester() }
    val closeBtnFocus = remember { FocusRequester() }
    val focusTargetServerId = servers.firstOrNull { it.id == activeServerId }?.id
        ?: servers.firstOrNull()?.id
    val initialServerFocus = if (focusTargetServerId != null && focusTargetServerId == servers.firstOrNull()?.id) {
        firstServerFocus
    } else {
        activeServerFocus
    }
    LaunchedEffect(visible) {
        if (visible) {
            expandedServerIds = emptySet()
        }
    }
    LaunchedEffect(visible, profile.isTv, servers.isNotEmpty(), focusTargetServerId) {
        if (!visible || !profile.isTv) return@LaunchedEffect
        if (servers.isEmpty()) {
            yield()
            runCatching { closeBtnFocus.requestFocus() }
            return@LaunchedEffect
        }
        for (attempt in 0 until 8) {
            yield()
            runCatching { initialServerFocus.requestFocus() }
            yield()
            if (panelHasFocus) return@LaunchedEffect
            if (initialServerFocus !== firstServerFocus) {
                runCatching { firstServerFocus.requestFocus() }
                yield()
                if (panelHasFocus) return@LaunchedEffect
            }
            delay(20)
        }
        if (!panelHasFocus) {
            runCatching { closeBtnFocus.requestFocus() }
        }
    }

    val panelShape = if (isMobile) DrawerMobilePanelShape else DrawerTvPanelShape
    val compactTopSafe = rememberCompactTopSafePadding(extra = 6.dp)
    val panelModifier = if (isMobile) {
        Modifier
            .fillMaxHeight()
            .fillMaxWidth(0.84f)
            .widthIn(min = 290.dp, max = 380.dp)
            .clip(panelShape)
            .background(CineArkGlassFillStrong, panelShape)
            .border(1.dp, CineArkGlassBorder, panelShape)
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Start))
            .navigationBarsPadding()
            .padding(top = compactTopSafe)
    } else {
        Modifier
            .fillMaxHeight()
            .padding(start = 18.dp, top = 18.dp, bottom = 18.dp)
            .width(384.dp)
            .clip(panelShape)
            .background(CineArkGlassFillStrong, panelShape)
            .border(1.dp, CineArkGlassBorder, panelShape)
    }

    Column(
        modifier = panelModifier
            .pointerInput(Unit) { detectTapGestures {} }
            .onFocusChanged { panelHasFocus = it.hasFocus }
            .focusProperties {
                enter = { if (visible) FocusRequester.Default else FocusRequester.Cancel }
                exit = { if (visible) FocusRequester.Cancel else FocusRequester.Default }
            }
            .focusGroup(),
    ) {
        // 抽屉顶栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "服务器与媒体库",
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp),
                fontWeight = FontWeight.SemiBold,
                color = ArkTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            DrawerCloseIconButton(
                onClick = onDismiss,
                focusRequester = closeBtnFocus,
                downFocusRequester = if (servers.isNotEmpty()) firstServerFocus else null,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(CineArkGlassBorder.copy(alpha = 0.55f)),
        )

        // 服务器卡片列表
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (servers.isEmpty()) {
                item(key = "drawer-empty-servers") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "暂无已添加的服务器",
                            style = MaterialTheme.typography.bodyMedium,
                            color = ArkTextSecondary,
                        )
                    }
                }
            } else {
                itemsIndexed(servers, key = { _, srv -> srv.id }) { idx, server ->
                    val isActive = server.id == activeServerId
                    val isExpanded = server.id in expandedServerIds
                    val libState = librariesForServer(server.id)
                    val rowRequester = when {
                        idx == 0 -> firstServerFocus
                        server.id == focusTargetServerId -> activeServerFocus
                        else -> null
                    }
                    DrawerServerCard(
                        server = server,
                        isActive = isActive,
                        isExpanded = isExpanded,
                        libraries = libState,
                        headerFocusRequester = rowRequester,
                        headerUpFocusRequester = if (idx == 0) closeBtnFocus else null,
                        onSelectServer = { onSelectServer(server) },
                        onToggleExpanded = {
                            expandedServerIds = if (isExpanded) {
                                expandedServerIds - server.id
                            } else {
                                expandedServerIds + server.id
                            }
                        },
                        onSelectRoute = { routeUrl -> onSelectRoute(server.id, routeUrl) },
                        onOpenLibraryView = { view -> onOpenLibraryView(server, view) },
                        onOpenAllLibraries = { onOpenAllLibraries(server) },
                        onRetryLibraries = { onRetryServerLibraries(server.id) },
                    )
                }
            }
        }

        // 底栏双按钮：+ 添加服务器 / 管理全部账号
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(CineArkGlassBorder.copy(alpha = 0.55f)),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            DrawerFooterButton(
                text = "+ 添加服务器",
                blockLeft = true,
                blockRight = false,
                onClick = onAddServer,
                modifier = Modifier.weight(1f),
            )
            DrawerFooterButton(
                text = "管理全部账号",
                blockLeft = false,
                blockRight = true,
                onClick = onManageAccounts,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun DrawerCloseIconButton(
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null,
    downFocusRequester: FocusRequester? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.07f else 1f,
        animationSpec = FocusScaleSpec,
        label = "drawerCloseScale",
    )
    Box(
        modifier = Modifier
            .size(34.dp)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .focusProperties {
                up = FocusRequester.Cancel
                left = FocusRequester.Cancel
                right = FocusRequester.Cancel
                if (downFocusRequester != null) down = downFocusRequester
            }
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clip(CircleShape)
            .then(
                if (focused) {
                    Modifier
                        .background(CineArkGoldBrush, CircleShape)
                        .border(1.dp, CineArkGoldLight, CircleShape)
                } else {
                    Modifier
                        .background(CineArkGlassHighlight, CircleShape)
                        .border(1.dp, CineArkGlassBorder, CircleShape)
                },
            )
            .arkInteractive(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Filled.Close,
            contentDescription = "关闭",
            tint = if (focused) ArkFocusText else ArkTextPrimary,
            modifier = Modifier.size(18.dp),
        )
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun DrawerServerCard(
    server: MediaServer,
    isActive: Boolean,
    isExpanded: Boolean,
    libraries: DrawerServerLibraries,
    headerFocusRequester: FocusRequester?,
    headerUpFocusRequester: FocusRequester?,
    onSelectServer: () -> Unit,
    onToggleExpanded: () -> Unit,
    onSelectRoute: (routeUrl: String?) -> Unit,
    onOpenLibraryView: (MediaLibraryView) -> Unit,
    onOpenAllLibraries: () -> Unit,
    onRetryLibraries: () -> Unit,
) {
    val routeChoices = remember(server, isActive) {
        if (isActive) resolveDrawerRouteChoices(server) else emptyList()
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(DrawerServerCardShape)
            .background(if (isActive) CineArkGlassFillWarm else CineArkGlassFill, DrawerServerCardShape)
            .border(
                width = 1.dp,
                color = if (isActive) CineArkPrimary.copy(alpha = 0.55f) else CineArkGlassBorder.copy(alpha = 0.65f),
                shape = DrawerServerCardShape,
            )
            .padding(10.dp),
    ) {
        // 头部：服务器身份行（点击切服）+ 右侧「媒体库 ▾/▴」展开切换钮
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DrawerServerHeaderButton(
                server = server,
                isActive = isActive,
                focusRequester = headerFocusRequester,
                upFocusRequester = headerUpFocusRequester,
                onClick = onSelectServer,
                modifier = Modifier.weight(1f),
            )
            DrawerLibraryTogglePill(
                expanded = isExpanded,
                upFocusRequester = headerUpFocusRequester,
                onClick = onToggleExpanded,
            )
        }

        // 活跃服务器且配置多线路时：单行可横滚线路切换胶囊（首尾边界锁死，杜绝换行逃逸焦）
        if (routeChoices.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, start = 2.dp, end = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "线路",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    color = ArkTextSecondary,
                )
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    routeChoices.forEachIndexed { idx, choice ->
                        DrawerRouteChip(
                            label = choice.label,
                            active = choice.active,
                            blockLeft = idx == 0,
                            blockRight = idx == routeChoices.lastIndex,
                            onClick = { onSelectRoute(choice.routeUrl) },
                        )
                    }
                }
            }
        }

        // 展开后的媒体库 2 列 2:1 原图封面网格
        AnimatedVisibility(
            visible = isExpanded,
            enter = expandVertically(tween(180)) + fadeIn(tween(160)),
            exit = shrinkVertically(tween(150)) + fadeOut(tween(120)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when {
                    libraries.loading && libraries.views.isEmpty() -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(
                                color = CineArkPrimary,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "加载媒体库…",
                                style = MaterialTheme.typography.bodySmall,
                                color = ArkTextSecondary,
                            )
                        }
                    }
                    !libraries.error.isNullOrBlank() && libraries.views.isEmpty() -> {
                        DrawerLibraryRetryCard(onClick = onRetryLibraries)
                    }
                    libraries.views.isEmpty() -> {
                        Text(
                            text = "暂无媒体库",
                            style = MaterialTheme.typography.bodySmall,
                            color = ArkTextSecondary,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                        )
                    }
                    else -> {
                        val slots = remember(libraries.views) {
                            if (libraries.views.size <= DRAWER_MAX_INLINE_LIBRARIES) {
                                libraries.views.map { DrawerLibrarySlot.ViewCard(it) }
                            } else {
                                val leading = libraries.views
                                    .take(DRAWER_OVERFLOW_LEADING_LIBRARIES)
                                    .map { DrawerLibrarySlot.ViewCard(it) }
                                val remaining = libraries.views.size - DRAWER_OVERFLOW_LEADING_LIBRARIES
                                leading + DrawerLibrarySlot.MoreCard(
                                    remainingCount = remaining,
                                    totalCount = libraries.views.size,
                                )
                            }
                        }
                        slots.chunked(2).forEach { rowSlots ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                rowSlots.forEachIndexed { colIdx, slot ->
                                    val isLeft = colIdx == 0
                                    val isRight = colIdx == 1 || rowSlots.size == 1
                                    when (slot) {
                                        is DrawerLibrarySlot.ViewCard -> DrawerLibraryCoverCard(
                                            view = slot.view,
                                            blockLeft = isLeft,
                                            blockRight = isRight,
                                            onClick = { onOpenLibraryView(slot.view) },
                                            modifier = Modifier.weight(1f),
                                        )
                                        is DrawerLibrarySlot.MoreCard -> DrawerMoreLibrariesCard(
                                            remainingCount = slot.remainingCount,
                                            totalCount = slot.totalCount,
                                            blockLeft = isLeft,
                                            blockRight = isRight,
                                            onClick = onOpenAllLibraries,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                                if (rowSlots.size == 1) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun DrawerServerHeaderButton(
    server: MediaServer,
    isActive: Boolean,
    focusRequester: FocusRequester?,
    upFocusRequester: FocusRequester?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val displayName = server.name.trim().ifBlank { server.baseUrl }
    val subtitle = server.username?.trim()?.takeIf { it.isNotEmpty() && !it.equals(displayName, ignoreCase = true) }
    Row(
        modifier = modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .focusProperties {
                left = FocusRequester.Cancel
                if (upFocusRequester != null) up = upFocusRequester
            }
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clip(DrawerServerHeaderShape)
            .then(
                if (focused) {
                    Modifier
                        .background(CineArkGoldBrush, DrawerServerHeaderShape)
                        .border(1.dp, CineArkGoldLight, DrawerServerHeaderShape)
                } else {
                    Modifier
                },
            )
            .arkInteractive(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(CineArkControlIdle)
                .border(
                    width = 1.dp,
                    color = when {
                        focused -> CineArkBg.copy(alpha = 0.25f)
                        isActive -> CineArkPrimary.copy(alpha = 0.65f)
                        else -> CineArkGlassBorder
                    },
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            AccountAvatarCircleContent(
                avatarUrl = server.avatarUrl,
                avatarOverride = server.avatarOverride,
                fallbackInitial = (server.username ?: displayName).take(1).uppercase(),
                serverType = server.type,
                emojiSizeSp = 17,
                showBrandFallback = true,
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = displayName,
                style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                fontWeight = if (focused || isActive) FontWeight.Bold else FontWeight.SemiBold,
                color = when {
                    focused -> ArkFocusText
                    isActive -> CineArkGoldLight
                    else -> ArkTextPrimary
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                    color = if (focused) CineArkTextOnFocusMuted else ArkTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun DrawerLibraryTogglePill(
    expanded: Boolean,
    upFocusRequester: FocusRequester?,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .height(30.dp)
            .focusProperties {
                right = FocusRequester.Cancel
                if (upFocusRequester != null) up = upFocusRequester
            }
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clip(DrawerTogglePillShape)
            .then(
                when {
                    focused -> Modifier
                        .background(CineArkGoldBrush, DrawerTogglePillShape)
                        .border(1.dp, CineArkGoldLight, DrawerTogglePillShape)
                    expanded -> Modifier
                        .background(CineArkPrimary.copy(alpha = 0.16f), DrawerTogglePillShape)
                        .border(1.dp, CineArkPrimary.copy(alpha = 0.45f), DrawerTogglePillShape)
                    else -> Modifier
                        .background(CineArkGlassHighlight, DrawerTogglePillShape)
                        .border(1.dp, CineArkGlassBorder, DrawerTogglePillShape)
                },
            )
            .arkInteractive(onClick = onClick)
            .padding(start = 9.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = "媒体库",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
            fontWeight = if (focused || expanded) FontWeight.SemiBold else FontWeight.Medium,
            color = when {
                focused -> ArkFocusText
                expanded -> CineArkGoldLight
                else -> ArkTextSecondary
            },
            maxLines = 1,
        )
        Icon(
            imageVector = if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
            contentDescription = if (expanded) "收起媒体库" else "展开媒体库",
            tint = when {
                focused -> ArkFocusText
                expanded -> CineArkGoldLight
                else -> ArkTextSecondary
            },
            modifier = Modifier.size(15.dp),
        )
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun DrawerRouteChip(
    label: String,
    active: Boolean,
    blockLeft: Boolean,
    blockRight: Boolean,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.04f else 1f,
        animationSpec = FocusScaleSpec,
        label = "drawerRouteScale",
    )
    Box(
        modifier = Modifier
            .height(26.dp)
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .focusProperties {
                if (blockLeft) left = FocusRequester.Cancel
                if (blockRight) right = FocusRequester.Cancel
            }
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clip(DrawerRouteChipShape)
            .then(
                when {
                    focused -> Modifier
                        .background(CineArkGoldBrush, DrawerRouteChipShape)
                        .border(1.5.dp, CineArkGoldLight, DrawerRouteChipShape)
                    active -> Modifier
                        .background(CineArkGoldBrush, DrawerRouteChipShape)
                    else -> Modifier
                        .background(CineArkGlassHighlight, DrawerRouteChipShape)
                        .border(1.dp, CineArkGlassBorder, DrawerRouteChipShape)
                },
            )
            .arkInteractive(onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
            fontWeight = if (active || focused) FontWeight.Bold else FontWeight.Medium,
            color = if (active || focused) ArkFocusText else ArkTextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 抽屉内 2:1 媒体库原图封面卡片（对齐首页 2:1 媒体库卡片风格）。 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun DrawerLibraryCoverCard(
    view: MediaLibraryView,
    blockLeft: Boolean,
    blockRight: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val profile = LocalArkUiProfile.current
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    var focused by remember { mutableStateOf(false) }
    val optimizedUrl = remember(view.imageUrl) {
        optimizeCardImageUrl(view.imageUrl, ArkCardMetrics.LandscapeImageMaxWidth)
    }
    var loadFailed by remember(optimizedUrl) { mutableStateOf(false) }
    val highlighted = focused || (profile.useHoverEffects && hovered)
    val scaleState = animateFloatAsState(
        targetValue = when {
            highlighted -> 1.04f
            pressed && profile.useTouchRipple -> 0.97f
            else -> 1f
        },
        animationSpec = FocusScaleSpec,
        label = "drawerLibCardScale",
    )
    Box(
        modifier = modifier
            .aspectRatio(2f / 1f)
            .zIndex(if (highlighted) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .focusProperties {
                if (blockLeft) left = FocusRequester.Cancel
                if (blockRight) right = FocusRequester.Cancel
            }
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clip(DrawerLibraryCardShape)
            .background(DashboardLibraryTileBrush, DrawerLibraryCardShape)
            .border(
                width = if (highlighted) 2.dp else 1.dp,
                color = if (highlighted) CineArkGoldLight else CineArkGlassBorder.copy(alpha = 0.72f),
                shape = DrawerLibraryCardShape,
            )
            .arkInteractive(onClick = onClick, interactionSource = interactionSource),
    ) {
        if (!optimizedUrl.isNullOrBlank() && !loadFailed) {
            AsyncImage(
                model = optimizedUrl,
                contentDescription = view.name,
                contentScale = ContentScale.Crop,
                onSuccess = { success ->
                    ImagePaletteExtractor.cacheFromCoilImageAsync(optimizedUrl, success.result.image)
                },
                onError = { loadFailed = true },
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(DrawerLibraryCardScrim),
            )
        } else {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 9.dp, top = 9.dp)
                    .width(20.dp)
                    .height(2.5.dp)
                    .clip(ResumePillShape)
                    .background(CineArkBeamBrush),
            )
        }
        Text(
            text = view.name,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, lineHeight = 15.sp),
            fontWeight = FontWeight.SemiBold,
            color = if (highlighted) CineArkGoldLight else ArkTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 9.dp, vertical = 7.dp),
        )
        if (highlighted) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(CineArkPrimary),
            )
        }
    }
}

/** 抽屉媒体库第 6 格 2:1 溢出卡：「其余 N 个 ›」+ 副文「共 M 个媒体库」。 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun DrawerMoreLibrariesCard(
    remainingCount: Int,
    totalCount: Int,
    blockLeft: Boolean,
    blockRight: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val profile = LocalArkUiProfile.current
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    var focused by remember { mutableStateOf(false) }
    val highlighted = focused || (profile.useHoverEffects && hovered)
    val scaleState = animateFloatAsState(
        targetValue = when {
            highlighted -> 1.04f
            pressed && profile.useTouchRipple -> 0.97f
            else -> 1f
        },
        animationSpec = FocusScaleSpec,
        label = "drawerMoreLibScale",
    )
    Box(
        modifier = modifier
            .aspectRatio(2f / 1f)
            .zIndex(if (highlighted) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .focusProperties {
                if (blockLeft) left = FocusRequester.Cancel
                if (blockRight) right = FocusRequester.Cancel
            }
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clip(DrawerLibraryCardShape)
            .then(
                if (highlighted) {
                    Modifier
                        .background(CineArkGoldBrush, DrawerLibraryCardShape)
                        .border(2.dp, CineArkGoldLight, DrawerLibraryCardShape)
                } else {
                    Modifier
                        .background(CineArkGlassFillWarm, DrawerLibraryCardShape)
                        .border(1.dp, CineArkPrimary.copy(alpha = 0.48f), DrawerLibraryCardShape)
                },
            )
            .arkInteractive(onClick = onClick, interactionSource = interactionSource)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = "其余 $remainingCount 个 ›",
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                fontWeight = FontWeight.Bold,
                color = if (highlighted) ArkFocusText else CineArkGoldLight,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "共 $totalCount 个媒体库",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                color = if (highlighted) CineArkTextOnFocusMuted else ArkTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 抽屉内媒体库加载失败内联磨砂重试卡。 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun DrawerLibraryRetryCard(
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .focusProperties {
                left = FocusRequester.Cancel
                right = FocusRequester.Cancel
            }
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clip(DrawerLibraryCardShape)
            .then(
                if (focused) {
                    Modifier
                        .background(CineArkGoldBrush, DrawerLibraryCardShape)
                        .border(1.5.dp, CineArkGoldLight, DrawerLibraryCardShape)
                } else {
                    Modifier
                        .background(CineArkGlassHighlight, DrawerLibraryCardShape)
                        .border(1.dp, CineArkGlassBorder, DrawerLibraryCardShape)
                },
            )
            .arkInteractive(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = Icons.Filled.Refresh,
            contentDescription = "重试",
            tint = if (focused) ArkFocusText else CineArkGoldLight,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = "目录加载超时 · 点击重试",
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            color = if (focused) ArkFocusText else ArkTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun DrawerFooterButton(
    text: String,
    blockLeft: Boolean,
    blockRight: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.03f else 1f,
        animationSpec = FocusScaleSpec,
        label = "drawerFooterBtnScale",
    )
    Box(
        modifier = modifier
            .height(40.dp)
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .focusProperties {
                if (blockLeft) left = FocusRequester.Cancel
                if (blockRight) right = FocusRequester.Cancel
                down = FocusRequester.Cancel
            }
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clip(DrawerFooterButtonShape)
            .then(
                if (focused) {
                    Modifier
                        .background(CineArkGoldBrush, DrawerFooterButtonShape)
                        .border(1.dp, CineArkGoldLight, DrawerFooterButtonShape)
                } else {
                    Modifier
                        .background(CineArkGlassHighlight, DrawerFooterButtonShape)
                        .border(1.dp, CineArkGlassBorder, DrawerFooterButtonShape)
                },
            )
            .arkInteractive(onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            color = if (focused) ArkFocusText else ArkTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
