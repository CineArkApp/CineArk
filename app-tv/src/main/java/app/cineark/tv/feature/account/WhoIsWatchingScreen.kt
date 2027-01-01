package app.cineark.tv.feature.account

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.cineark.tv.core.auth.model.AccountAvatar
import app.cineark.tv.core.auth.model.ServerRoute
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.adaptive.resolveWhoIsWatchingColumns
import app.cineark.tv.core.ui.theme.ArkFocusSubText
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkError
import app.cineark.tv.core.ui.theme.CineArkErrorSoft
import app.cineark.tv.core.ui.theme.CineArkGlassBorderStrong
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkPalette
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.CineArkTextBody
import app.cineark.tv.core.ui.theme.CineArkTextSubtle
import app.cineark.tv.core.ui.theme.CinemaAmbientBackdrop
import app.cineark.tv.core.ui.theme.CinemaBrandBadge
import app.cineark.tv.core.ui.theme.GlobalHintText
import app.cineark.tv.core.ui.theme.ImagePaletteExtractor
import app.cineark.tv.core.ui.theme.TvCinemaFocusScaleSpec
import app.cineark.tv.core.ui.theme.TvHintSafeBottomPadding
import app.cineark.tv.core.ui.theme.TvHintSafeEndPadding
import app.cineark.tv.core.ui.theme.optionalFocusRequesters
import app.cineark.tv.core.ui.theme.rememberOverlayReturnFocusGate
import app.cineark.tv.core.ui.theme.rememberTrackedFocusRequester
import app.cineark.tv.core.ui.theme.trackFocusAttachment
import app.cineark.tv.feature.server.formatKeepAliveWatchStatus
import kotlinx.coroutines.delay

internal const val WHO_IS_WATCHING_ADD_ACCOUNT_KEY = "__add_account__"

private val WhoDefaultGlow = CineArkPalette.Ambient.DefaultGlow
private val WhoAddDashedEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 9f), 0f)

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

/** TV 端账号选择页（方案 B1）：品牌徽章 + 大标题 + 无外盒大圆角方头像（琥珀金聚焦光环）+ 同形虚线添加块。 */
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
    val firstFocus = rememberTrackedFocusRequester()
    val returnFocus = rememberTrackedFocusRequester()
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
    val gridState = rememberLazyGridState()
    val overlayReturnGate = rememberOverlayReturnFocusGate(isOverlayOpen = hasOverlay) {
        if (resolvedReturnKey != null) returnFocus else firstFocus
    }
    LaunchedEffect(accounts.size, profile.isTv, hasOverlay, returnFocusKey) {
        if (hasOverlay) {
            hadOverlay = true
            return@LaunchedEffect
        }
        val returnEpoch = overlayReturnGate.currentEpoch()
        try {
            if (!profile.isTv) return@LaunchedEffect
            val returningFromOverlay = hadOverlay
            val desiredKey = when {
                returnFocusKey == WHO_IS_WATCHING_ADD_ACCOUNT_KEY -> WHO_IS_WATCHING_ADD_ACCOUNT_KEY
                returnFocusKey != null && accounts.any { it.id == returnFocusKey } -> returnFocusKey
                returningFromOverlay && resolvedReturnKey != null -> resolvedReturnKey
                else -> null
            }
            val useReturnReq = desiredKey != null
            val targetReq = if (useReturnReq) returnFocus.requester else firstFocus.requester
            if (!useReturnReq && !returningFromOverlay && latestScreenHasFocus) return@LaunchedEffect
            if (returningFromOverlay) {
                val alreadyHit = if (desiredKey != null) {
                    latestScreenHasFocus && latestFocusedCardKey == desiredKey
                } else {
                    latestScreenHasFocus
                }
                if (alreadyHit) {
                    hadOverlay = false
                    if (returnFocusKey != null) onReturnFocusConsumed?.invoke()
                    return@LaunchedEffect
                }
            }
            val targetGridIdx = when {
                desiredKey == WHO_IS_WATCHING_ADD_ACCOUNT_KEY -> accounts.size
                desiredKey != null -> accounts.indexOfFirst { it.id == desiredKey }.takeIf { it >= 0 }
                else -> 0
            }
            var landed = false
            for (attempt in 0 until 16) {
                if (targetGridIdx != null &&
                    gridState.layoutInfo.totalItemsCount > 0 &&
                    gridState.layoutInfo.visibleItemsInfo.none { it.index == targetGridIdx }
                ) {
                    gridState.scrollToItem(targetGridIdx.coerceIn(0, gridState.layoutInfo.totalItemsCount - 1))
                    withFrameNanos { }
                }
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
                overlayReturnGate.disarmReturn(returnEpoch)
                if (gridState.layoutInfo.totalItemsCount > 0) {
                    gridState.scrollToItem(0)
                    withFrameNanos { }
                }
                runCatching { firstFocus.requester.requestFocus() }
            }
            hadOverlay = false
            if (returnFocusKey != null) onReturnFocusConsumed?.invoke()
        } finally {
            overlayReturnGate.disarmReturn(returnEpoch)
        }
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
    var prevAmbientColor by remember { mutableStateOf(WhoDefaultGlow) }
    var currentAmbientColor by remember { mutableStateOf(WhoDefaultGlow) }
    val ambientFade = remember { Animatable(1f) }
    LaunchedEffect(ambientColor) {
        if (ambientColor != currentAmbientColor) {
            prevAmbientColor = currentAmbientColor
            currentAmbientColor = ambientColor
            ambientFade.snapTo(0f)
            ambientFade.animateTo(1f, animationSpec = tween(durationMillis = 500))
        }
    }

    Box(
        modifier
            .fillMaxSize()
            .onFocusChanged {
                screenHasFocus = it.hasFocus
                if (!it.hasFocus) focusedCardKey = null
            }
            .focusProperties {
                enter = { overlayReturnGate.resolveEnter(hasOverlay) }
            }
            .focusGroup(),
    ) {
        CinemaAmbientBackdrop()
        // 跟随聚焦账号头像主色的柔和环境光晕（缓存相对半径画刷 + 透明度交叉淡入，避免动画期逐帧建 shader）
        Box(
            Modifier
                .fillMaxSize()
                .drawWithCache {
                    val radius = size.maxDimension * 0.62f
                    val prevBrush = Brush.radialGradient(
                        colors = listOf(prevAmbientColor.copy(alpha = 0.19f), Color.Transparent),
                        radius = radius,
                    )
                    val nextBrush = Brush.radialGradient(
                        colors = listOf(currentAmbientColor.copy(alpha = 0.19f), Color.Transparent),
                        radius = radius,
                    )
                    onDrawBehind {
                        val t = ambientFade.value
                        if (t < 1f) drawRect(brush = prevBrush, alpha = 1f - t)
                        if (t > 0f) drawRect(brush = nextBrush, alpha = t)
                    }
                },
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = if (gridCols != null) dimens.pageMarginHorizontal else 48.dp,
                    end = if (gridCols != null) dimens.pageMarginHorizontal else 48.dp,
                    top = 34.dp,
                    bottom = 32.dp,
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(if (gridCols != null) 14.dp else 36.dp))
            CinemaBrandBadge()
            Spacer(Modifier.height(14.dp))
            Text(
                text = "谁在看？",
                style = MaterialTheme.typography.headlineLarge.copy(fontSize = 34.sp),
                fontWeight = FontWeight.Bold,
                color = ArkTextPrimary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(if (gridCols != null) 28.dp else 52.dp))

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
                    state = gridState,
                    columns = GridCells.Fixed(gridCols),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalArrangement = Arrangement.spacedBy(24.dp),
                    contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 24.dp),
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
                                focusGlowColor = currentAmbientColor,
                                cardWidth = 148.dp,
                                avatarSize = 112.dp,
                                onClick = { onAccountChosen(account) },
                                onLongClick = { handleAccountLongPress(account) },
                                onFocused = { focusedAccount = account },
                                onFocusStateChanged = { nowFocused ->
                                    if (nowFocused) focusedCardKey = account.id
                                    else if (focusedCardKey == account.id) focusedCardKey = null
                                },
                                focusModifier = Modifier
                                    .then(if (idx == 0) Modifier.trackFocusAttachment(firstFocus.attachment) else Modifier)
                                    .then(if (resolvedReturnKey == account.id) Modifier.trackFocusAttachment(returnFocus.attachment) else Modifier)
                                    .optionalFocusRequesters(
                                        if (idx == 0) firstFocus.requester else null,
                                        if (resolvedReturnKey == account.id) returnFocus.requester else null,
                                    ),
                            )
                        }
                    }
                    item(key = "add_account") {
                        Box(contentAlignment = Alignment.Center) {
                            AddAccountCard(
                                rowFocused = anyCardFocused,
                                cardWidth = 148.dp,
                                avatarSize = 112.dp,
                                onClick = handleAddAccount,
                                onFocused = { focusedAccount = null },
                                onFocusStateChanged = { nowFocused ->
                                    if (nowFocused) focusedCardKey = WHO_IS_WATCHING_ADD_ACCOUNT_KEY
                                    else if (focusedCardKey == WHO_IS_WATCHING_ADD_ACCOUNT_KEY) focusedCardKey = null
                                },
                                focusModifier = Modifier
                                    .then(if (accounts.isEmpty()) Modifier.trackFocusAttachment(firstFocus.attachment) else Modifier)
                                    .then(if (resolvedReturnKey == WHO_IS_WATCHING_ADD_ACCOUNT_KEY) Modifier.trackFocusAttachment(returnFocus.attachment) else Modifier)
                                    .optionalFocusRequesters(
                                        if (accounts.isEmpty()) firstFocus.requester else null,
                                        if (resolvedReturnKey == WHO_IS_WATCHING_ADD_ACCOUNT_KEY) returnFocus.requester else null,
                                    ),
                            )
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 32.dp, vertical = 20.dp)
                        .onFocusChanged { anyCardFocused = it.hasFocus },
                    horizontalArrangement = Arrangement.spacedBy(30.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.Top,
                ) {
                    accounts.forEachIndexed { idx, account ->
                        AccountCard(
                            account = account,
                            rowFocused = anyCardFocused,
                            focusGlowColor = currentAmbientColor,
                            onClick = { onAccountChosen(account) },
                            onLongClick = { handleAccountLongPress(account) },
                            onFocused = { focusedAccount = account },
                            onFocusStateChanged = { nowFocused ->
                                if (nowFocused) focusedCardKey = account.id
                                else if (focusedCardKey == account.id) focusedCardKey = null
                            },
                            focusModifier = Modifier
                                .then(if (idx == 0) Modifier.trackFocusAttachment(firstFocus.attachment) else Modifier)
                                .then(if (resolvedReturnKey == account.id) Modifier.trackFocusAttachment(returnFocus.attachment) else Modifier)
                                .optionalFocusRequesters(
                                    if (idx == 0) firstFocus.requester else null,
                                    if (resolvedReturnKey == account.id) returnFocus.requester else null,
                                ),
                        )
                    }
                    AddAccountCard(
                        rowFocused = anyCardFocused,
                        onClick = handleAddAccount,
                        onFocused = { focusedAccount = null },
                        onFocusStateChanged = { nowFocused ->
                            if (nowFocused) focusedCardKey = WHO_IS_WATCHING_ADD_ACCOUNT_KEY
                            else if (focusedCardKey == WHO_IS_WATCHING_ADD_ACCOUNT_KEY) focusedCardKey = null
                        },
                        focusModifier = Modifier
                            .then(if (accounts.isEmpty()) Modifier.trackFocusAttachment(firstFocus.attachment) else Modifier)
                            .then(if (resolvedReturnKey == WHO_IS_WATCHING_ADD_ACCOUNT_KEY) Modifier.trackFocusAttachment(returnFocus.attachment) else Modifier)
                            .optionalFocusRequesters(
                                if (accounts.isEmpty()) firstFocus.requester else null,
                                if (resolvedReturnKey == WHO_IS_WATCHING_ADD_ACCOUNT_KEY) returnFocus.requester else null,
                            ),
                    )
                }
            }
        }
        GlobalHintText(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = TvHintSafeEndPadding, bottom = TvHintSafeBottomPadding),
            text = "确定进入 · 长按管理",
        )
    }
}

/** 极简保活状态：彩色小圆点 + 单行轻文字（替代厚重边框药丸）。 */
@Composable
private fun KeepAliveInlineStatus(
    label: String,
    severity: Int,
    active: Boolean,
) {
    val dotColor = when (severity) {
        2 -> CineArkError
        1 -> CineArkPrimary
        else -> CineArkTextSubtle
    }
    val textColor = when (severity) {
        2 -> CineArkErrorSoft
        1 -> CineArkGoldLight
        else -> if (active) ArkFocusSubText else ArkTextSecondary
    }
    Row(
        modifier = Modifier.height(18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
            fontWeight = if (severity > 0) FontWeight.SemiBold else FontWeight.Normal,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** B1 无外盒大圆角方头像项：焦点与点击挂在整列保证语义与回归测试稳定，视觉上仅头像块亮起琥珀金边与柔和背光。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AccountCard(
    account: WatchAccount,
    rowFocused: Boolean = false,
    focusGlowColor: Color = WhoDefaultGlow,
    cardWidth: Dp = 152.dp,
    avatarSize: Dp = 124.dp,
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
    val active = focused || hovered
    val scaleState = animateFloatAsState(
        targetValue = when {
            active -> 1.06f
            pressed -> 0.97f
            else -> 1f
        },
        animationSpec = TvCinemaFocusScaleSpec,
        label = "whoCardScale",
    )
    val liftDp by animateDpAsState(
        targetValue = if (active) (-6).dp else 0.dp,
        animationSpec = tween(durationMillis = 180),
        label = "whoCardLift",
    )
    val cardAlpha = if (rowFocused && !active) 0.80f else 1f
    val emojiSp = if (avatarSize < 116.dp) 44 else 52
    val avatarShape = remember(avatarSize) { accountAvatarShape(avatarSize) }
    val safePadding = remember(avatarSize) { (avatarSize.value * 0.06f).dp }
    val keepAlive = remember(account.lastWatchedAtMs) {
        formatKeepAliveWatchStatus(account.lastWatchedAtMs)
    }

    Column(
        modifier = modifier
            .width(cardWidth)
            .zIndex(if (active) 2f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
                translationY = liftDp.toPx()
                alpha = cardAlpha
            }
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
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(avatarSize)
                .drawBehind {
                    if (active) {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    focusGlowColor.copy(alpha = 0.34f),
                                    CineArkPrimary.copy(alpha = 0.14f),
                                    Color.Transparent,
                                ),
                                center = Offset(size.width * 0.5f, size.height * 0.55f),
                                radius = size.maxDimension * 0.85f,
                            ),
                            radius = size.maxDimension * 0.85f,
                            center = Offset(size.width * 0.5f, size.height * 0.55f),
                        )
                    }
                }
                .clip(avatarShape)
                .background(AccountLibraryBackdrop)
                .border(
                    width = if (active) 3.dp else 1.5.dp,
                    color = if (active) CineArkGoldLight else CineArkGlassBorderStrong,
                    shape = avatarShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            AccountAvatarCircleContent(
                avatarUrl = account.avatarUrl,
                avatarOverride = account.avatarOverride,
                fallbackInitial = account.userName.take(1).uppercase(),
                serverType = account.serverType,
                initialColor = ArkTextPrimary,
                emojiSizeSp = emojiSp,
                showBrandFallback = false,
                fallbackSeed = "${account.userName}:${account.serverName}",
                librarySafePadding = safePadding,
            )
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Box(
                modifier = Modifier.height(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = account.userName,
                    style = MaterialTheme.typography.titleMedium.copy(
                        lineHeight = 20.sp,
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                    ),
                    fontWeight = FontWeight.Bold,
                    color = if (active) ArkFocusText else CineArkTextBody,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                modifier = Modifier.height(18.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = account.serverName,
                    style = MaterialTheme.typography.bodySmall.copy(
                        lineHeight = 16.sp,
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                    ),
                    color = if (active) ArkFocusSubText else ArkTextSecondary,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (keepAlive != null) {
                Spacer(Modifier.height(2.dp))
                KeepAliveInlineStatus(
                    label = keepAlive.first,
                    severity = keepAlive.second,
                    active = active,
                )
            } else {
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}

/** 最右侧「添加账号」同形虚线大圆角方块：与 AccountCard 等宽对齐，无外层矩形套娃。 */
@Composable
private fun AddAccountCard(
    rowFocused: Boolean = false,
    cardWidth: Dp = 152.dp,
    avatarSize: Dp = 124.dp,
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
    val active = focused || hovered
    val scaleState = animateFloatAsState(
        targetValue = when {
            active -> 1.06f
            pressed -> 0.97f
            else -> 1f
        },
        animationSpec = TvCinemaFocusScaleSpec,
        label = "whoAddCardScale",
    )
    val liftDp by animateDpAsState(
        targetValue = if (active) (-6).dp else 0.dp,
        animationSpec = tween(durationMillis = 180),
        label = "whoAddCardLift",
    )
    val cardAlpha = if (rowFocused && !active) 0.80f else 1f
    val iconSize = if (avatarSize < 116.dp) 38.dp else 44.dp
    val cornerDp = remember(avatarSize) { (avatarSize.value * 0.22f).coerceIn(10f, 28f).dp }
    val avatarShape = remember(avatarSize) { accountAvatarShape(avatarSize) }

    Column(
        modifier = modifier
            .width(cardWidth)
            .zIndex(if (active) 2f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
                translationY = liftDp.toPx()
                alpha = cardAlpha
            }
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
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(avatarSize)
                .drawBehind {
                    if (active) {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    CineArkPrimary.copy(alpha = 0.28f),
                                    Color.Transparent,
                                ),
                                center = Offset(size.width * 0.5f, size.height * 0.55f),
                                radius = size.maxDimension * 0.85f,
                            ),
                            radius = size.maxDimension * 0.85f,
                            center = Offset(size.width * 0.5f, size.height * 0.55f),
                        )
                    } else {
                        val strokePx = 1.6.dp.toPx()
                        val cornerPx = cornerDp.toPx()
                        drawRoundRect(
                            color = CineArkGoldLight.copy(alpha = 0.42f),
                            cornerRadius = CornerRadius(cornerPx, cornerPx),
                            style = Stroke(width = strokePx, pathEffect = WhoAddDashedEffect),
                        )
                    }
                }
                .clip(avatarShape)
                .background(
                    CineArkPrimary.copy(alpha = if (active) 0.18f else 0.06f),
                    avatarShape,
                )
                .then(
                    if (active) {
                        Modifier.border(3.dp, CineArkGoldLight, avatarShape)
                    } else {
                        Modifier
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Default.Add,
                contentDescription = "添加账号",
                tint = CineArkGoldLight,
                modifier = Modifier.size(iconSize),
            )
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Box(
                modifier = Modifier.height(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "添加账号",
                    style = MaterialTheme.typography.titleMedium.copy(
                        lineHeight = 20.sp,
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                    ),
                    fontWeight = FontWeight.Bold,
                    color = if (active) ArkFocusText else CineArkGoldLight,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            }
            Box(
                modifier = Modifier.height(18.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Emby / Jellyfin",
                    style = MaterialTheme.typography.bodySmall.copy(
                        lineHeight = 16.sp,
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                    ),
                    color = if (active) ArkFocusSubText else ArkTextSecondary,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}
