package app.cineark.tv.feature.account

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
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
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.adaptive.resolveWhoIsWatchingColumns
import app.cineark.tv.core.ui.theme.ArkBgDeep
import app.cineark.tv.core.ui.theme.ArkFocusSubText
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkCanvasElevated
import app.cineark.tv.core.ui.theme.CineArkError
import app.cineark.tv.core.ui.theme.CineArkErrorSoft
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassBorderStrong
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkPalette
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.CineArkTextBody
import app.cineark.tv.core.ui.theme.CineArkTextSubtle
import app.cineark.tv.core.ui.theme.CinemaBrandBadge
import app.cineark.tv.core.ui.theme.CinemaGlassCardBrush
import app.cineark.tv.core.ui.theme.CinemaGlassWarmBorder
import app.cineark.tv.core.ui.theme.CinemaPillShape
import app.cineark.tv.core.ui.theme.ImagePaletteExtractor
import app.cineark.tv.feature.server.formatKeepAliveWatchStatus

private val WhoBgBrush = Brush.verticalGradient(colors = listOf(CineArkCanvasElevated, ArkBgDeep))
private val WhoDefaultGlow = CineArkPalette.Ambient.DefaultGlow
private val WhoMobileRowShape = RoundedCornerShape(18.dp)
private val WhoDashedEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 9f), 0f)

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

/**
 * 移动端 / 平板端账号选择页：
 * - 手机竖屏：单列横向毛玻璃条目（方案 C，左侧大圆角方头像 + 右侧管理按钮）
 * - 手机横屏：2 列横向毛玻璃条目网格
 * - 平板 / 宽屏桌面：无外盒大圆角方头像居中横排（方案 B1，与 TV 端视觉一致，顶部提供管理切换）
 */
@Composable
fun WhoIsWatchingScreen(
    accounts: List<WatchAccount>,
    onAccountChosen: (WatchAccount) -> Unit,
    onAddAccount: () -> Unit,
    modifier: Modifier = Modifier,
    onAccountLongPress: (WatchAccount) -> Unit = {},
) {
    val profile = LocalArkUiProfile.current
    val dimens = LocalArkDimens.current
    val gridCols = resolveWhoIsWatchingColumns(profile)
    val firstFocus = remember { FocusRequester() }
    var focusedAccount by remember(accounts) { mutableStateOf(accounts.firstOrNull()) }
    var editMode by remember { mutableStateOf(false) }
    LaunchedEffect(accounts.isEmpty(), gridCols) {
        if (accounts.isEmpty() || gridCols != null) editMode = false
    }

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
            .background(WhoBgBrush),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(animatedAmbientState.value.copy(alpha = 0.18f), Color.Transparent),
                            radius = (size.maxDimension * 0.65f).coerceAtLeast(1f),
                        ),
                    )
                },
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .horizontalDisplayCutoutPadding()
                .navigationBarsPadding()
                .padding(
                    start = if (gridCols != null) dimens.pageMarginHorizontal else 40.dp,
                    end = if (gridCols != null) dimens.pageMarginHorizontal else 40.dp,
                    top = if (gridCols != null || profile.isPhone) rememberCompactTopSafePadding(extra = 14.dp) else 36.dp,
                    bottom = if (gridCols != null || profile.isPhone) 16.dp else 32.dp,
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(if (gridCols != null) 8.dp else 28.dp))
            Box(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CinemaBrandBadge()
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "谁在看？",
                        style = if (gridCols != null) {
                            MaterialTheme.typography.headlineMedium
                        } else {
                            MaterialTheme.typography.headlineLarge
                        },
                        fontWeight = FontWeight.Bold,
                        color = ArkTextPrimary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (gridCols == null && accounts.isNotEmpty()) {
                    TabletManageTogglePill(
                        editing = editMode,
                        onClick = { editMode = !editMode },
                        modifier = Modifier.align(Alignment.TopEnd),
                    )
                }
            }
            Spacer(Modifier.height(if (gridCols != null) 22.dp else 48.dp))

            var anyCardFocused by remember { mutableStateOf(false) }
            if (gridCols != null) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(gridCols),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .onFocusChanged { anyCardFocused = it.hasFocus },
                ) {
                    gridItemsIndexed(accounts, key = { _, acc -> acc.id }) { idx, account ->
                        MobileAccountRowCard(
                            account = account,
                            onClick = { onAccountChosen(account) },
                            onLongClick = { onAccountLongPress(account) },
                            onFocused = { focusedAccount = account },
                            focusModifier = if (idx == 0) Modifier.focusRequester(firstFocus) else Modifier,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    item(key = "add_account") {
                        MobileAddAccountRowCard(
                            onClick = onAddAccount,
                            onFocused = { focusedAccount = null },
                            focusModifier = if (accounts.isEmpty()) Modifier.focusRequester(firstFocus) else Modifier,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp, vertical = 18.dp)
                        .onFocusChanged { anyCardFocused = it.hasFocus },
                    horizontalArrangement = Arrangement.spacedBy(28.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.Top,
                ) {
                    accounts.forEachIndexed { idx, account ->
                        TabletAccountTile(
                            account = account,
                            rowFocused = anyCardFocused,
                            focusGlowColor = animatedAmbientState.value,
                            editMode = editMode,
                            onClick = {
                                if (editMode) onAccountLongPress(account) else onAccountChosen(account)
                            },
                            onLongClick = { onAccountLongPress(account) },
                            onFocused = { focusedAccount = account },
                            focusModifier = if (idx == 0) Modifier.focusRequester(firstFocus) else Modifier,
                        )
                    }
                    TabletAddAccountTile(
                        rowFocused = anyCardFocused,
                        onClick = onAddAccount,
                        onFocused = { focusedAccount = null },
                        focusModifier = if (accounts.isEmpty()) Modifier.focusRequester(firstFocus) else Modifier,
                    )
                }
            }
        }
    }
}

/** 平板/宽屏右上角「管理 / 完成」切换胶囊。 */
@Composable
private fun TabletManageTogglePill(
    editing: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(CinemaPillShape)
            .background(
                if (editing) CineArkPrimary.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.07f),
                CinemaPillShape,
            )
            .border(
                width = 1.dp,
                color = if (editing) CineArkGoldLight.copy(alpha = 0.55f) else CineArkGlassBorder,
                shape = CinemaPillShape,
            )
            .arkInteractive(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = if (editing) "完成" else "管理",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (editing) CineArkGoldLight else CineArkTextBody,
        )
    }
}

/** 极简保活状态：彩色小圆点 + 轻文字。 */
@Composable
private fun KeepAliveInlineStatus(
    label: String,
    severity: Int,
    active: Boolean = false,
) {
    val dotColor = when (severity) {
        2 -> CineArkError
        1 -> CineArkPrimary
        else -> CineArkTextSubtle
    }
    val textColor = when (severity) {
        2 -> CineArkErrorSoft
        1 -> CineArkGoldLight
        else -> if (active) ArkFocusSubText else CineArkTextSubtle
    }
    Row(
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
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
            fontWeight = if (severity > 0) FontWeight.SemiBold else FontWeight.Normal,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 手机端方案 C：横向毛玻璃账号条目（左侧大圆角方头像 + 中间主副信息与圆点状态 + 右侧管理按钮）。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MobileAccountRowCard(
    account: WatchAccount,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
    onFocused: () -> Unit = {},
    focusModifier: Modifier = Modifier,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    var focused by remember { mutableStateOf(false) }
    val active = focused || hovered
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.985f else 1f,
        animationSpec = tween(durationMillis = 120),
        label = "whoRowScale",
    )
    val avatarSize = 50.dp
    val avatarShape = remember { accountAvatarShape(avatarSize) }
    val keepAlive = remember(account.lastWatchedAtMs) {
        formatKeepAliveWatchStatus(account.lastWatchedAtMs)
    }

    Row(
        modifier = modifier
            .defaultMinSize(minHeight = 76.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .then(focusModifier)
            .onFocusChanged {
                focused = it.isFocused || it.hasFocus
                if (focused) onFocused()
            }
            .clip(WhoMobileRowShape)
            .background(CinemaGlassCardBrush, WhoMobileRowShape)
            .border(
                width = if (active) 1.5.dp else 1.dp,
                color = if (active) CinemaGlassWarmBorder else CineArkGlassBorder,
                shape = WhoMobileRowShape,
            )
            .arkInteractive(
                onClick = onClick,
                onLongClick = onLongClick,
                onLongClickLabel = "账号操作",
                interactionSource = interactionSource,
            )
            .padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            modifier = Modifier
                .size(avatarSize)
                .clip(avatarShape)
                .background(AccountLibraryBackdrop)
                .border(
                    width = if (active) 1.5.dp else 1.dp,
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
                emojiSizeSp = 24,
                showBrandFallback = false,
                fallbackSeed = "${account.userName}:${account.serverName}",
                librarySafePadding = 3.dp,
                initialFontSizeSp = 20,
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = account.userName,
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.5.sp),
                    fontWeight = FontWeight.Bold,
                    color = ArkTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (keepAlive != null) {
                    KeepAliveInlineStatus(
                        label = keepAlive.first,
                        severity = keepAlive.second,
                        active = active,
                    )
                }
            }
            Text(
                text = account.serverName,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                color = ArkTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .arkInteractive(onClick = onLongClick),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.06f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.MoreVert,
                    contentDescription = "管理账号",
                    tint = ArkTextSecondary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

/** 手机端方案 C：暖金虚线横向「添加账号」条目。 */
@Composable
private fun MobileAddAccountRowCard(
    onClick: () -> Unit,
    onFocused: () -> Unit = {},
    focusModifier: Modifier = Modifier,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    var focused by remember { mutableStateOf(false) }
    val active = focused || hovered
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.985f else 1f,
        animationSpec = tween(durationMillis = 120),
        label = "whoAddRowScale",
    )
    val badgeSize = 50.dp
    val badgeShape = remember { accountAvatarShape(badgeSize) }

    Row(
        modifier = modifier
            .defaultMinSize(minHeight = 74.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .then(focusModifier)
            .onFocusChanged {
                focused = it.isFocused || it.hasFocus
                if (focused) onFocused()
            }
            .clip(WhoMobileRowShape)
            .background(
                CineArkPrimary.copy(alpha = if (active) 0.12f else 0.05f),
                WhoMobileRowShape,
            )
            .drawBehind {
                val strokePx = 1.4.dp.toPx()
                val cornerPx = 18.dp.toPx()
                drawRoundRect(
                    color = CineArkGoldLight.copy(alpha = if (active) 0.68f else 0.38f),
                    cornerRadius = CornerRadius(cornerPx, cornerPx),
                    style = Stroke(width = strokePx, pathEffect = WhoDashedEffect),
                )
            }
            .arkInteractive(
                onClick = onClick,
                interactionSource = interactionSource,
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            modifier = Modifier
                .size(badgeSize)
                .clip(badgeShape)
                .background(CineArkPrimary.copy(alpha = 0.16f), badgeShape)
                .border(1.dp, CineArkGoldLight.copy(alpha = 0.42f), badgeShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Default.Add,
                contentDescription = "添加账号",
                tint = CineArkGoldLight,
                modifier = Modifier.size(24.dp),
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = "添加账号",
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.5.sp),
                fontWeight = FontWeight.Bold,
                color = CineArkGoldLight,
                maxLines = 1,
            )
            Text(
                text = "新增 Emby / Jellyfin 服务器",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                color = ArkTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 平板 / 宽屏桌面方案 B1：无外盒大圆角方头像块，与 TV 端视觉一脉相承。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TabletAccountTile(
    account: WatchAccount,
    rowFocused: Boolean = false,
    focusGlowColor: Color = WhoDefaultGlow,
    editMode: Boolean = false,
    tileWidth: Dp = 142.dp,
    avatarSize: Dp = 112.dp,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
    onFocused: () -> Unit = {},
    focusModifier: Modifier = Modifier,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    var focused by remember { mutableStateOf(false) }
    val active = focused || hovered
    val scale by animateFloatAsState(
        targetValue = when {
            active -> 1.05f
            pressed -> 0.97f
            else -> 1f
        },
        animationSpec = tween(durationMillis = 160),
        label = "tabletWhoScale",
    )
    val liftDp by animateDpAsState(
        targetValue = if (active) (-5).dp else 0.dp,
        animationSpec = tween(durationMillis = 160),
        label = "tabletWhoLift",
    )
    val avatarShape = remember(avatarSize) { accountAvatarShape(avatarSize) }
    val safePadding = remember(avatarSize) { (avatarSize.value * 0.06f).dp }
    val keepAlive = remember(account.lastWatchedAtMs) {
        formatKeepAliveWatchStatus(account.lastWatchedAtMs)
    }

    Column(
        modifier = modifier
            .width(tileWidth)
            .zIndex(if (active) 2f else 0f)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationY = liftDp.toPx()
                alpha = if (rowFocused && !active) 0.68f else 1f
            }
            .then(focusModifier)
            .onFocusChanged {
                focused = it.isFocused || it.hasFocus
                if (focused) onFocused()
            }
            .arkInteractive(
                onClick = onClick,
                onLongClick = onLongClick,
                onLongClickLabel = "账号操作",
                interactionSource = interactionSource,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier
                    .size(avatarSize)
                    .drawBehind {
                        if (active) {
                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(
                                        focusGlowColor.copy(alpha = 0.30f),
                                        CineArkPrimary.copy(alpha = 0.12f),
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
                        width = if (active || editMode) 2.5.dp else 1.5.dp,
                        color = if (active || editMode) CineArkGoldLight else CineArkGlassBorderStrong,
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
                    emojiSizeSp = 46,
                    showBrandFallback = false,
                    fallbackSeed = "${account.userName}:${account.serverName}",
                    librarySafePadding = safePadding,
                )
            }
            if (editMode) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 5.dp, y = (-5).dp)
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(CineArkGoldLight, CircleShape)
                        .border(2.dp, ArkBgDeep, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Edit,
                        contentDescription = "管理账号",
                        tint = ArkBgDeep,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = account.userName,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.5.sp),
                fontWeight = FontWeight.Bold,
                color = if (active) Color.White else CineArkTextBody,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = account.serverName,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                color = if (active) ArkFocusSubText else ArkTextSecondary,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (keepAlive != null) {
                Spacer(Modifier.height(2.dp))
                KeepAliveInlineStatus(
                    label = keepAlive.first,
                    severity = keepAlive.second,
                    active = active,
                )
            } else {
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

/** 平板 / 宽屏桌面方案 B1：同形虚线大圆角「添加账号」块。 */
@Composable
private fun TabletAddAccountTile(
    rowFocused: Boolean = false,
    tileWidth: Dp = 142.dp,
    avatarSize: Dp = 112.dp,
    onClick: () -> Unit,
    onFocused: () -> Unit = {},
    focusModifier: Modifier = Modifier,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    var focused by remember { mutableStateOf(false) }
    val active = focused || hovered
    val scale by animateFloatAsState(
        targetValue = when {
            active -> 1.05f
            pressed -> 0.97f
            else -> 1f
        },
        animationSpec = tween(durationMillis = 160),
        label = "tabletWhoAddScale",
    )
    val liftDp by animateDpAsState(
        targetValue = if (active) (-5).dp else 0.dp,
        animationSpec = tween(durationMillis = 160),
        label = "tabletWhoAddLift",
    )
    val cornerDp = remember(avatarSize) { (avatarSize.value * 0.22f).coerceIn(10f, 28f).dp }
    val avatarShape = remember(avatarSize) { accountAvatarShape(avatarSize) }

    Column(
        modifier = modifier
            .width(tileWidth)
            .zIndex(if (active) 2f else 0f)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationY = liftDp.toPx()
                alpha = if (rowFocused && !active) 0.68f else 1f
            }
            .then(focusModifier)
            .onFocusChanged {
                focused = it.isFocused || it.hasFocus
                if (focused) onFocused()
            }
            .arkInteractive(
                onClick = onClick,
                interactionSource = interactionSource,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Box(
            modifier = Modifier
                .size(avatarSize)
                .drawBehind {
                    if (!active) {
                        val strokePx = 1.5.dp.toPx()
                        val cornerPx = cornerDp.toPx()
                        drawRoundRect(
                            color = CineArkGoldLight.copy(alpha = 0.42f),
                            cornerRadius = CornerRadius(cornerPx, cornerPx),
                            style = Stroke(width = strokePx, pathEffect = WhoDashedEffect),
                        )
                    }
                }
                .clip(avatarShape)
                .background(
                    CineArkPrimary.copy(alpha = if (active) 0.16f else 0.06f),
                    avatarShape,
                )
                .then(
                    if (active) Modifier.border(2.5.dp, CineArkGoldLight, avatarShape) else Modifier,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Default.Add,
                contentDescription = "添加账号",
                tint = CineArkGoldLight,
                modifier = Modifier.size(40.dp),
            )
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = "添加账号",
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.5.sp),
                fontWeight = FontWeight.Bold,
                color = if (active) Color.White else CineArkGoldLight,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
            Text(
                text = "Emby / Jellyfin",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                color = if (active) ArkFocusSubText else ArkTextSecondary,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
            Spacer(Modifier.height(16.dp))
        }
    }
}
