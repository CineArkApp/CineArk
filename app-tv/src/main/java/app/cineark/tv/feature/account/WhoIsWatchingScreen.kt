package app.cineark.tv.feature.account

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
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
import app.cineark.tv.core.auth.model.ServerRoute
import kotlinx.coroutines.delay
import kotlinx.coroutines.yield
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.arkCardHighlight
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.adaptive.resolveShouldShowTvHints
import app.cineark.tv.core.ui.adaptive.resolveWhoIsWatchingColumns
import app.cineark.tv.core.ui.theme.ArkBgDeep
import app.cineark.tv.core.ui.theme.ArkBtnUnfocused
import app.cineark.tv.core.ui.theme.ArkCardMetrics
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkHintGrey
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkBorderSubtle
import app.cineark.tv.core.ui.theme.CineArkCanvasElevated
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassFill
import app.cineark.tv.core.ui.theme.CineArkGlassFillStrong
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkError
import app.cineark.tv.core.ui.theme.CineArkPalette
import app.cineark.tv.core.ui.theme.ImagePaletteExtractor
import app.cineark.tv.core.ui.theme.GlobalHintText
import app.cineark.tv.core.ui.theme.optionalFocusRequesters
import app.cineark.tv.feature.server.formatKeepAliveWatchStatus

internal const val WHO_IS_WATCHING_ADD_ACCOUNT_KEY = "__add_account__"

/** 账号选择页色板（映射至 CineArkTheme 语义色板）。 */
private val WhoBg = ArkBgDeep
private val WhoTextPrimary = ArkTextPrimary
private val WhoTextSecondary = ArkTextSecondary
private val WhoIdleBg = ArkBtnUnfocused
private val WhoFocusBg = ArkFocusBg
private val WhoFocusText = ArkFocusText
private val WhoDefaultGlow = CineArkPalette.Ambient.DefaultGlow
private val WhoBgBrush = Brush.verticalGradient(colors = listOf(CineArkCanvasElevated, WhoBg))
private val WhoLogoShape = RoundedCornerShape(7.dp)

/** 观看账号（含头像、用户名、服务器名与多线路）。 */
data class WatchAccount(
    val id: String,
    val userName: String,
    val serverName: String,
    val avatarUrl: String? = null,
    val defaultAvatarUrl: String? = null,
    val avatarOverride: AccountAvatar? = null,
    val serverType: ServerType = ServerType.JELLYFIN,
    val baseUrl: String = "",
    val defaultBaseUrl: String = baseUrl,
    val routes: List<ServerRoute> = emptyList(),
    val selectedRouteUrl: String? = null,
    val allowInsecureHttp: Boolean = false,
    val lastWatchedAtMs: Long? = null,
)


/** 账号选择页：居中大标题 + 账号卡行 + 添加账号 + 全局提示。 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun WhoIsWatchingScreen(
    accounts: List<WatchAccount>,
    onAccountChosen: (WatchAccount) -> Unit,
    onAddAccount: () -> Unit,
    modifier: Modifier = Modifier,
    onAccountLongPress: (WatchAccount) -> Unit = {},
    hasOverlay: Boolean = false,
    returnFocusKey: String? = null,
    onSaveReturnFocusKey: ((String) -> Unit)? = null,
    onReturnFocusConsumed: (() -> Unit)? = null,
) {
    val profile = LocalArkUiProfile.current
    val dimens = LocalArkDimens.current
    val gridCols = resolveWhoIsWatchingColumns(profile)
    val firstFocus = remember { FocusRequester() }
    val returnFocus = remember { FocusRequester() }
    var screenHasFocus by remember { mutableStateOf(false) }
    var focusedCardKey by remember { mutableStateOf<String?>(null) }
    val latestScreenHasFocus by rememberUpdatedState(screenHasFocus)
    val latestFocusedCardKey by rememberUpdatedState(focusedCardKey)
    var activeReturnKey by remember { mutableStateOf(returnFocusKey) }
    LaunchedEffect(returnFocusKey) {
        if (returnFocusKey != null) activeReturnKey = returnFocusKey
    }
    var hadOverlay by remember { mutableStateOf(false) }
    val resolvedReturnKey = remember(activeReturnKey, accounts) {
        val target = activeReturnKey ?: return@remember null
        when {
            target == WHO_IS_WATCHING_ADD_ACCOUNT_KEY -> WHO_IS_WATCHING_ADD_ACCOUNT_KEY
            accounts.any { it.id == target } -> target
            else -> null
        }
    }
    LaunchedEffect(accounts.size, profile.isTv, hasOverlay, returnFocusKey) {
        if (!profile.isTv) return@LaunchedEffect
        if (hasOverlay) {
            hadOverlay = true
            return@LaunchedEffect
        }
        val returningFromOverlay = hadOverlay
        hadOverlay = false
        val desiredKey = when {
            returnFocusKey == WHO_IS_WATCHING_ADD_ACCOUNT_KEY -> WHO_IS_WATCHING_ADD_ACCOUNT_KEY
            returnFocusKey != null && accounts.any { it.id == returnFocusKey } -> returnFocusKey
            returningFromOverlay && resolvedReturnKey != null -> resolvedReturnKey
            else -> null
        }
        val useReturnReq = desiredKey != null
        val targetReq = if (useReturnReq) returnFocus else firstFocus
        if (!useReturnReq && !returningFromOverlay && latestScreenHasFocus) return@LaunchedEffect
        var landed = false
        for (attempt in 0 until 16) {
            withFrameNanos { }
            val ok = runCatching { targetReq.requestFocus() }.isSuccess
            withFrameNanos { }
            val hit = if (desiredKey != null) {
                latestScreenHasFocus && latestFocusedCardKey == desiredKey
            } else {
                latestScreenHasFocus
            }
            if (ok && hit) {
                landed = true
                break
            }
            if (attempt >= 6) delay(20)
        }
        if (!landed && useReturnReq) {
            runCatching { firstFocus.requestFocus() }
        }
        if (returnFocusKey != null) onReturnFocusConsumed?.invoke()
    }
    var focusedAccount by remember(accounts) { mutableStateOf(accounts.firstOrNull()) }
    val context = LocalContext.current
    var ambientColor by remember { mutableStateOf(WhoDefaultGlow) }
    val focusedAvatarKey = focusedAccount?.avatarUrl
    LaunchedEffect(focusedAvatarKey) {
        ambientColor = if (!focusedAvatarKey.isNullOrBlank()) {
            ImagePaletteExtractor.extractGlowColor(context, focusedAvatarKey) ?: WhoDefaultGlow
        } else {
            WhoDefaultGlow
        }
    }
    val animatedAmbientState = animateColorAsState(
        targetValue = ambientColor,
        animationSpec = tween(durationMillis = 500),
        label = "whoAmbient",
    )

    Box(
        modifier
            .fillMaxSize()
            .background(WhoBgBrush)
            .onFocusChanged {
                screenHasFocus = it.hasFocus
                if (!it.hasFocus) focusedCardKey = null
            }
            .focusProperties {
                enter = { if (hasOverlay) FocusRequester.Cancel else FocusRequester.Default }
            }
            .focusGroup(),
    ) {
        // 跟随聚焦账号头像主色的顶部柔和环境光晕。
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(animatedAmbientState.value.copy(alpha = 0.16f), Color.Transparent),
                            radius = 960f,
                        ),
                    )
                },
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = if (gridCols != null) dimens.pageMarginHorizontal else 48.dp,
                    end = if (gridCols != null) dimens.pageMarginHorizontal else 48.dp,
                    top = 32.dp,
                    bottom = 32.dp,
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(if (gridCols != null) 16.dp else 44.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_cineark_mark),
                    contentDescription = "CineArk",
                    modifier = Modifier
                        .size(26.dp)
                        .clip(WhoLogoShape),
                )
                Text(
                    text = "CINEARK",
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 12.5.sp,
                        letterSpacing = 1.8.sp,
                    ),
                    fontWeight = FontWeight.ExtraBold,
                    color = CineArkGoldLight,
                    maxLines = 1,
                )
            }
            Spacer(Modifier.height(if (gridCols != null) 12.dp else 16.dp))
            Text(
                text = "谁在看？",
                style = if (gridCols != null) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.headlineLarge,
                color = WhoTextPrimary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(if (gridCols != null) 24.dp else 52.dp))
            var anyCardFocused by remember { mutableStateOf(false) }
            val handleAccountLongPress: (WatchAccount) -> Unit = { account ->
                activeReturnKey = account.id
                onSaveReturnFocusKey?.invoke(account.id)
                onAccountLongPress(account)
            }
            val handleAddAccount: () -> Unit = {
                activeReturnKey = WHO_IS_WATCHING_ADD_ACCOUNT_KEY
                onSaveReturnFocusKey?.invoke(WHO_IS_WATCHING_ADD_ACCOUNT_KEY)
                onAddAccount()
            }
            if (gridCols != null) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(gridCols),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .onFocusChanged { anyCardFocused = it.hasFocus },
                ) {
                    gridItemsIndexed(accounts, key = { _, acc -> acc.id }) { idx, account ->
                        Box(contentAlignment = Alignment.Center) {
                            AccountCard(
                                account = account,
                                rowFocused = anyCardFocused,
                                outerSize = 112.dp,
                                avatarSize = 84.dp,
                                onClick = { onAccountChosen(account) },
                                onLongClick = { handleAccountLongPress(account) },
                                onFocused = { focusedAccount = account },
                                onFocusStateChanged = { nowFocused ->
                                    if (nowFocused) focusedCardKey = account.id
                                    else if (focusedCardKey == account.id) focusedCardKey = null
                                },
                                focusModifier = Modifier.optionalFocusRequesters(
                                    if (idx == 0) firstFocus else null,
                                    if (resolvedReturnKey == account.id) returnFocus else null,
                                ),
                            )
                        }
                    }
                    item(key = "add_account") {
                        Box(contentAlignment = Alignment.Center) {
                            AddAccountCard(
                                rowFocused = anyCardFocused,
                                outerSize = 112.dp,
                                avatarSize = 84.dp,
                                onClick = handleAddAccount,
                                onFocused = { focusedAccount = null },
                                onFocusStateChanged = { nowFocused ->
                                    if (nowFocused) focusedCardKey = WHO_IS_WATCHING_ADD_ACCOUNT_KEY
                                    else if (focusedCardKey == WHO_IS_WATCHING_ADD_ACCOUNT_KEY) focusedCardKey = null
                                },
                                focusModifier = Modifier.optionalFocusRequesters(
                                    if (accounts.isEmpty()) firstFocus else null,
                                    if (resolvedReturnKey == WHO_IS_WATCHING_ADD_ACCOUNT_KEY) returnFocus else null,
                                ),
                            )
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (!profile.isTv) Modifier.horizontalScroll(rememberScrollState()) else Modifier)
                        .onFocusChanged { anyCardFocused = it.hasFocus },
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.Top,
                ) {
                    accounts.forEachIndexed { idx, account ->
                        AccountCard(
                            account = account,
                            rowFocused = anyCardFocused,
                            onClick = { onAccountChosen(account) },
                            onLongClick = { handleAccountLongPress(account) },
                            onFocused = { focusedAccount = account },
                            onFocusStateChanged = { nowFocused ->
                                if (nowFocused) focusedCardKey = account.id
                                else if (focusedCardKey == account.id) focusedCardKey = null
                            },
                            focusModifier = Modifier.optionalFocusRequesters(
                                if (idx == 0) firstFocus else null,
                                if (resolvedReturnKey == account.id) returnFocus else null,
                            ),
                        )
                        Spacer(Modifier.width(36.dp))
                    }
                    AddAccountCard(
                        rowFocused = anyCardFocused,
                        onClick = handleAddAccount,
                        onFocused = { focusedAccount = null },
                        onFocusStateChanged = { nowFocused ->
                            if (nowFocused) focusedCardKey = WHO_IS_WATCHING_ADD_ACCOUNT_KEY
                            else if (focusedCardKey == WHO_IS_WATCHING_ADD_ACCOUNT_KEY) focusedCardKey = null
                        },
                        focusModifier = Modifier.optionalFocusRequesters(
                            if (accounts.isEmpty()) firstFocus else null,
                            if (resolvedReturnKey == WHO_IS_WATCHING_ADD_ACCOUNT_KEY) returnFocus else null,
                        ),
                    )
                }
            }
        }
        GlobalHintText(
            modifier = Modifier.align(Alignment.BottomEnd),
            text = "确定进入 · 长按管理",
        )
    }
}

/** 账号卡：固定 176dp 外盒承载 128dp 圆形头像与动态取色环境光晕（聚焦仅视觉放大不改变布局高度，防止头像下塌）。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AccountCard(
    account: WatchAccount,
    rowFocused: Boolean = false,
    outerSize: Dp = 176.dp,
    avatarSize: Dp = 128.dp,
    showManageButton: Boolean = !LocalArkUiProfile.current.isTv,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
    onFocused: () -> Unit = {},
    onFocusStateChanged: (Boolean) -> Unit = {},
    focusModifier: Modifier = Modifier,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    var focused by remember { mutableStateOf(false) }
    val emojiSp = if (avatarSize < 100.dp) 36 else 54
    Column(
        modifier = modifier
            .width(outerSize)
            .zIndex(if (focused || hovered) 1f else 0f),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.size(outerSize),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(avatarSize)
                    .then(focusModifier)
                    .onFocusChanged {
                        val nowFocused = it.isFocused || it.hasFocus
                        focused = nowFocused
                        onFocusStateChanged(nowFocused)
                        if (nowFocused) onFocused()
                    }
                    .arkInteractive(
                        onClick = onClick,
                        onLongClick = onLongClick,
                        onLongClickLabel = "账号操作",
                        interactionSource = interactionSource,
                    )
                    .arkCardHighlight(
                        focused = focused,
                        hovered = hovered,
                        pressed = pressed,
                        scale = ArkCardMetrics.CircleCardScale,
                        ringWidth = 3.dp,
                        shape = CircleShape,
                        imageUrl = account.avatarUrl,
                        glowColor = if (account.avatarUrl.isNullOrBlank()) WhoDefaultGlow else null,
                        dimmed = rowFocused && !focused,
                    )
                    .background(if (focused) WhoFocusBg else WhoIdleBg, CircleShape)
                    .clip(CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                AccountAvatarCircleContent(
                    avatarUrl = account.avatarUrl,
                    avatarOverride = account.avatarOverride,
                    fallbackInitial = account.userName.take(1).uppercase(),
                    serverType = account.serverType,
                    initialColor = if (focused) WhoFocusText else WhoTextPrimary,
                    emojiSizeSp = emojiSp,
                    showBrandFallback = false,
                )
            }
            if (showManageButton) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(2.dp)
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(CineArkGlassFillStrong, CircleShape)
                        .border(1.dp, CineArkGlassBorder, CircleShape)
                        .arkInteractive(onClick = onLongClick),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.MoreVert,
                        contentDescription = "管理账号",
                        tint = WhoTextPrimary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = account.userName,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = WhoTextPrimary,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = account.serverName,
            style = MaterialTheme.typography.bodySmall,
            color = WhoTextSecondary,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val keepAlive = remember(account.lastWatchedAtMs) {
            formatKeepAliveWatchStatus(account.lastWatchedAtMs)
        }
        if (keepAlive != null) {
            val (badgeLabel, severity) = keepAlive
            val badgeColor = when (severity) {
                2 -> CineArkError
                1 -> CineArkGoldLight
                else -> WhoTextSecondary
            }
            Spacer(Modifier.height(3.dp))
            Text(
                text = badgeLabel,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (severity > 0) FontWeight.SemiBold else FontWeight.Normal,
                color = badgeColor,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 最右侧"添加账号"卡片：与 AccountCard 共用 176dp 固定外盒，保证同行垂直对齐不下塌。 */
@Composable
private fun AddAccountCard(
    rowFocused: Boolean = false,
    outerSize: Dp = 176.dp,
    avatarSize: Dp = 128.dp,
    onClick: () -> Unit,
    onFocused: () -> Unit = {},
    onFocusStateChanged: (Boolean) -> Unit = {},
    focusModifier: Modifier = Modifier,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    var focused by remember { mutableStateOf(false) }
    val iconSize = if (avatarSize < 100.dp) 38.dp else 56.dp
    Column(
        modifier = modifier
            .width(outerSize)
            .zIndex(if (focused || hovered) 1f else 0f),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.size(outerSize),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(avatarSize)
                    .then(focusModifier)
                    .onFocusChanged {
                        val nowFocused = it.isFocused || it.hasFocus
                        focused = nowFocused
                        onFocusStateChanged(nowFocused)
                        if (nowFocused) onFocused()
                    }
                    .arkInteractive(
                        onClick = onClick,
                        interactionSource = interactionSource,
                    )
                    .arkCardHighlight(
                        focused = focused,
                        hovered = hovered,
                        pressed = pressed,
                        scale = ArkCardMetrics.CircleCardScale,
                        ringWidth = 3.dp,
                        shape = CircleShape,
                        glowColor = WhoDefaultGlow,
                        dimmed = rowFocused && !focused,
                    )
                    .background(if (focused) WhoFocusBg else WhoIdleBg, CircleShape)
                    .clip(CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = "添加账号",
                    tint = if (focused) WhoFocusText else WhoTextSecondary,
                    modifier = Modifier.size(iconSize),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = "添加账号",
            style = MaterialTheme.typography.titleMedium,
            color = WhoTextPrimary,
            textAlign = TextAlign.Center,
        )
    }
}
