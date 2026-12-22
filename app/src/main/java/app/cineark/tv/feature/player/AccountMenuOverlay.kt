package app.cineark.tv.feature.player

import app.cineark.tv.core.ui.adaptive.ArkBackHandler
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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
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
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkHintGrey
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CardIdleBg
import app.cineark.tv.core.ui.theme.CineArkBorderStrong
import app.cineark.tv.core.ui.theme.CineArkBorderSubtle
import app.cineark.tv.core.ui.theme.CineArkCanvasElevated
import app.cineark.tv.core.ui.theme.CineArkControlHover
import app.cineark.tv.core.ui.theme.CineArkControlIdle
import app.cineark.tv.core.ui.theme.CineArkError
import app.cineark.tv.core.ui.theme.CineArkGlassBorderStrong
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkScrimMedium
import app.cineark.tv.core.ui.theme.CineArkSurfaceDisabled
import app.cineark.tv.core.ui.theme.CineArkSurfaceElevated
import app.cineark.tv.core.ui.theme.CineArkTextDim
import app.cineark.tv.core.ui.theme.CineArkTextOnFocusMuted
import app.cineark.tv.core.ui.theme.PanelBg
import app.cineark.tv.core.ui.adaptive.ArkTextField
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.adaptive.resolveShouldShowQrLogin
import app.cineark.tv.core.ui.theme.optimizeCardImageUrl
import app.cineark.tv.core.ui.theme.tvClickable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val PillShape = RoundedCornerShape(percent = 50)
private val RouteDialogShape = RoundedCornerShape(18.dp)
private val RouteActionRowShape = RoundedCornerShape(12.dp)
private val QrBoxShape = RoundedCornerShape(16.dp)
private val AccountOverlayBgBrush = Brush.verticalGradient(colors = listOf(ArkBgDeep, CineArkCanvasElevated))
private val RouteOverlayGlowBrush = Brush.radialGradient(
    colors = listOf(ArkAccentGold.copy(alpha = 0.14f), Color.Transparent),
    radius = 900f,
)
private val EMOJI_COLOR_ROWS = AccountAvatarPresets.emojiColors.chunked(6)
private val EMOJI_CATEGORY_CHUNKS = AccountAvatarPresets.emojiCategories.map { (cat, emojis) -> cat to emojis.chunked(8) }
private val AVATAR_TABS_BASIC = listOf("默认", "Emoji")
private val AVATAR_TABS_WITH_CATALOG = listOf("默认", "Emoji", "图标库")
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
    val firstCapsuleFocus = remember { FocusRequester() }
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
                            onClick = { onAction(action) },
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
                    onClick = { onAction(action) },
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
 * - 顶栏：左「编辑显示资料」；右「恢复默认」+「保存」。
 * - 左栏：圆形头像预览 + 实时昵称/服务器名；选中 Emoji 模式时下方展示 12 色「背景颜色」选择器。
 * - 竖线分隔。
 * - 右栏：「显示名称」「服务器备注名」输入框 + 「头像」分段胶囊（默认 / Emoji；配置在线目录时支持图标库）+ 对应选择列表。
 */
@OptIn(ExperimentalLayoutApi::class)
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
    var selectedEmojiColor by remember(account.id) {
        mutableStateOf(
            (account.avatarOverride as? AccountAvatar.Emoji)?.color
                ?: AccountAvatarPresets.emojiColors.first(),
        )
    }
    val hasOnlineCatalog = AccountAvatarPresets.CATALOG_MIRROR_URLS.isNotEmpty() || iconCatalog.isNotEmpty()
    var activeTab by remember(account.id, hasOnlineCatalog) {
        mutableIntStateOf(
            when (account.avatarOverride) {
                is AccountAvatar.Emoji -> 1
                is AccountAvatar.Library -> if (hasOnlineCatalog) 2 else 0
                null -> 0
            },
        )
    }
    var iconQuery by remember(account.id) { mutableStateOf("") }
    val nameFieldFocus = remember { FocusRequester() }
    LaunchedEffect(profile.isTv) {
        if (profile.isTv) runCatching { nameFieldFocus.requestFocus() }
    }
    LaunchedEffect(activeTab, hasOnlineCatalog) {
        if (hasOnlineCatalog && activeTab == 2 && iconCatalog.isEmpty() && !iconCatalogLoading) {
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
                        activeTab = 0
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
                            val avatarTabs = if (hasOnlineCatalog) AVATAR_TABS_WITH_CATALOG else AVATAR_TABS_BASIC
                            avatarTabs.forEachIndexed { idx, label ->
                                AvatarModeTab(
                                    text = label,
                                    selected = activeTab == idx,
                                    onClick = {
                                        activeTab = idx
                                        if (idx == 2 && iconCatalog.isEmpty() && !iconCatalogLoading) {
                                            onLoadIconCatalog()
                                        }
                                    },
                                )
                            }
                        }
                        if (iconCatalogError != null && activeTab == 2) {
                            Text(
                                text = iconCatalogError,
                                style = MaterialTheme.typography.bodySmall,
                                color = CineArkError,
                            )
                        }
                    }
                }
                when (activeTab) {
                    0 -> {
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
                    1 -> {
                        item(key = "mobile-emoji-colors") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("背景颜色", style = MaterialTheme.typography.labelMedium, color = ArkTextSecondary)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    AccountAvatarPresets.emojiColors.forEach { colorLong ->
                                        EmojiColorSwatch(
                                            color = Color(colorLong.toInt()),
                                            selected = selectedEmojiColor == colorLong,
                                            onClick = {
                                                selectedEmojiColor = colorLong
                                                val curEmoji = selectedAvatar as? AccountAvatar.Emoji
                                                selectedAvatar = curEmoji?.copy(color = colorLong)
                                                    ?: AccountAvatar.Emoji("😀", colorLong)
                                            },
                                        )
                                    }
                                }
                            }
                        }
                        val currentEmojiChar = (selectedAvatar as? AccountAvatar.Emoji)?.character
                        EMOJI_CATEGORY_CHUNKS.forEach { (categoryName, chunks) ->
                            item(key = "mobile-emoji-$categoryName") {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(categoryName, style = MaterialTheme.typography.bodyMedium, color = ArkTextSecondary)
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        chunks.flatten().forEach { emoji ->
                                            AvatarPickerCircleTile(
                                                selected = currentEmojiChar == emoji,
                                                sizeDp = 46,
                                                onClick = {
                                                    selectedAvatar = AccountAvatar.Emoji(
                                                        character = emoji,
                                                        color = selectedEmojiColor,
                                                    )
                                                },
                                            ) {
                                                Text(text = emoji, fontSize = 22.sp, textAlign = TextAlign.Center)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    else -> {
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
                                        Text("正在加载图标库…", style = MaterialTheme.typography.bodySmall, color = ArkTextSecondary)
                                    }
                                } else if (iconCatalog.isEmpty()) {
                                    AppearanceActionButton(text = "重新加载", primary = false, onClick = onLoadIconCatalog)
                                }
                            }
                        }
                        if (!iconCatalogLoading && iconCatalog.isNotEmpty() && filteredIconRows.isEmpty()) {
                            item(key = "mobile-lib-empty") {
                                Text("没有匹配的图标", style = MaterialTheme.typography.bodyMedium, color = ArkTextSecondary)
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
        return
    }

    Box(
        modifier
            .fillMaxSize()
            .background(ArkBgDeep)
            .padding(horizontal = 48.dp, vertical = 30.dp),
    ) {
        Column(Modifier.fillMaxSize()) {
            // 顶栏：左大标题 + 右「恢复默认」「保存」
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
                        activeTab = 0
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
                // 左栏：账号预览 + Emoji 背景色板（仅 Emoji 页签显示）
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
                    if (selectedAvatar is AccountAvatar.Emoji || activeTab == 1) {
                        Spacer(Modifier.height(22.dp))
                        Text(
                            text = "背景颜色",
                            style = MaterialTheme.typography.labelMedium,
                            color = ArkTextSecondary,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(10.dp))
                        EMOJI_COLOR_ROWS.forEach { rowColors ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                rowColors.forEach { colorLong ->
                                    val isColorSelected = selectedEmojiColor == colorLong
                                    EmojiColorSwatch(
                                        color = Color(colorLong.toInt()),
                                        selected = isColorSelected,
                                        onClick = {
                                            selectedEmojiColor = colorLong
                                            val curEmoji = selectedAvatar as? AccountAvatar.Emoji
                                            selectedAvatar = curEmoji?.copy(color = colorLong)
                                                ?: AccountAvatar.Emoji("😀", colorLong)
                                        },
                                    )
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                        }
                    }
                }
                // 垂直分割线
                Box(
                    Modifier
                        .width(1.dp)
                        .fillMaxHeight()
                        .padding(bottom = 24.dp)
                        .background(CineArkGlassHighlight),
                )
                // 右栏：显示名称 / 服务器备注名 + 头像分段切换（默认 / Emoji；配置在线目录时支持图标库）+ 选择列表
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
                        val avatarTabs = if (hasOnlineCatalog) AVATAR_TABS_WITH_CATALOG else AVATAR_TABS_BASIC
                        avatarTabs.forEachIndexed { idx, label ->
                            AvatarModeTab(
                                text = label,
                                selected = activeTab == idx,
                                onClick = {
                                    activeTab = idx
                                    if (idx == 2 && iconCatalog.isEmpty() && !iconCatalogLoading) {
                                        onLoadIconCatalog()
                                    }
                                },
                            )
                        }
                    }
                    if (iconCatalogError != null && activeTab == 2) {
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
                            0 -> {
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
                            1 -> {
                                val currentEmojiChar = (selectedAvatar as? AccountAvatar.Emoji)?.character
                                EMOJI_CATEGORY_CHUNKS.forEach { (categoryName, chunks) ->
                                    chunks.forEachIndexed { chunkIdx, rowEmojis ->
                                        item(key = "emoji-$categoryName-$chunkIdx") {
                                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                                if (chunkIdx == 0) {
                                                    Text(
                                                        text = categoryName,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        color = ArkTextSecondary,
                                                    )
                                                }
                                                Row(
                                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                                ) {
                                                    rowEmojis.forEach { emoji ->
                                                        val isSelected = currentEmojiChar == emoji
                                                        AvatarPickerCircleTile(
                                                            selected = isSelected,
                                                            sizeDp = 48,
                                                            onClick = {
                                                                selectedAvatar = AccountAvatar.Emoji(
                                                                    character = emoji,
                                                                    color = selectedEmojiColor,
                                                                )
                                                            },
                                                        ) {
                                                            Text(
                                                                text = emoji,
                                                                fontSize = 24.sp,
                                                                textAlign = TextAlign.Center,
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            else -> {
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
                                            Text("在线图标库", style = MaterialTheme.typography.bodyMedium, color = ArkTextSecondary)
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
                                                Text("正在加载图标库…", style = MaterialTheme.typography.bodySmall, color = ArkTextSecondary)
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
                                            text = "没有匹配的图标",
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
                text = "使用服务器头像；没有头像时使用服务器图标。",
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

@Composable
private fun EmojiColorSwatch(
    color: Color,
    selected: Boolean,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.16f else 1f,
        animationSpec = FocusScaleSpec,
        label = "emojiSwatchScale",
    )
    Box(
        modifier = Modifier
            .size(28.dp)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(CircleShape)
            .background(color)
            .border(
                width = if (focused) 2.5.dp else if (selected) 2.dp else 1.dp,
                color = if (focused || selected) Color.White else CineArkGlassBorderStrong,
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
        if (selected) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = "已选中颜色",
                tint = ArkBgDeep,
                modifier = Modifier.size(14.dp),
            )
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
                    text = "点击切换当前生效线路；长按自定义线路可编辑或删除。",
                    style = MaterialTheme.typography.bodySmall,
                    color = ArkTextSecondary,
                )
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
                        text = "点击切换当前生效线路；长按自定义线路可编辑或删除。",
                        style = MaterialTheme.typography.bodySmall,
                        color = ArkTextSecondary,
                    )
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
            text = "长按确定编辑或删除线路",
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
                placeholder = "线路地址（例: https://example.com:8096）",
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
                        text = "扫描二维码，在手机上填写线路信息，电视将自动保存。",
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
                        placeholder = "线路地址（例: https://example.com:8096）",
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
