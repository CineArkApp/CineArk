package app.cineark.tv.feature.player

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.Add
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.cineark.tv.R
import app.cineark.tv.core.auth.model.AccountAvatar
import app.cineark.tv.core.auth.model.ServerRoute
import app.cineark.tv.core.auth.store.db.ServerType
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
import app.cineark.tv.core.ui.theme.CineArkGlassFill
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkPalette
import app.cineark.tv.core.ui.theme.ImagePaletteExtractor
import app.cineark.tv.core.ui.theme.arkCardFocus
import app.cineark.tv.core.ui.theme.tvClickable

/** 账号选择页色板（映射至 CineArkTheme 语义色板）。 */
private val WhoBg = ArkBgDeep
private val WhoTextPrimary = ArkTextPrimary
private val WhoTextSecondary = ArkTextSecondary
private val WhoHintColor = ArkHintGrey
private val WhoIdleBg = ArkBtnUnfocused
private val WhoFocusBg = ArkFocusBg
private val WhoFocusText = ArkFocusText
private val WhoDefaultGlow = CineArkPalette.Ambient.DefaultGlow
private val WhoBgBrush = Brush.verticalGradient(colors = listOf(CineArkCanvasElevated, WhoBg))
private val WhoLogoShape = RoundedCornerShape(7.dp)
private val GlobalHintShape = RoundedCornerShape(percent = 50)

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
)

/** 右下角 CineArk 遥控键位提示胶囊。 */
@Composable
fun GlobalHintText(
    modifier: Modifier = Modifier.padding(24.dp),
    text: String = "长按确定打开更多选项",
) {
    Box(
        modifier = modifier
            .clip(GlobalHintShape)
            .background(CineArkGlassFill, GlobalHintShape)
            .border(1.dp, CineArkBorderSubtle, GlobalHintShape)
            .padding(horizontal = 14.dp, vertical = 6.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = WhoHintColor,
        )
    }
}

/** 账号选择页：居中大标题 + 账号卡行 + 添加账号 + 全局提示。 */
@Composable
fun WhoIsWatchingScreen(
    accounts: List<WatchAccount>,
    onAccountChosen: (WatchAccount) -> Unit,
    onAddAccount: () -> Unit,
    onAccountLongPress: (WatchAccount) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(accounts.size) {
        runCatching { firstFocus.requestFocus() }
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
            .background(WhoBgBrush),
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
                .padding(horizontal = 48.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(44.dp))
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
            Spacer(Modifier.height(16.dp))
            Text(
                text = "谁在看？",
                style = MaterialTheme.typography.headlineLarge,
                color = WhoTextPrimary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(52.dp))
            var anyCardFocused by remember { mutableStateOf(false) }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { anyCardFocused = it.hasFocus },
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.Top,
            ) {
                accounts.forEachIndexed { idx, account ->
                    AccountCard(
                        account = account,
                        rowFocused = anyCardFocused,
                        onClick = { onAccountChosen(account) },
                        onLongClick = { onAccountLongPress(account) },
                        onFocused = { focusedAccount = account },
                        focusModifier = if (idx == 0) Modifier.focusRequester(firstFocus) else Modifier,
                    )
                    Spacer(Modifier.width(36.dp))
                }
                AddAccountCard(
                    rowFocused = anyCardFocused,
                    onClick = onAddAccount,
                    onFocused = { focusedAccount = null },
                    focusModifier = if (accounts.isEmpty()) Modifier.focusRequester(firstFocus) else Modifier,
                )
            }
        }
        GlobalHintText(
            modifier = Modifier.align(Alignment.BottomEnd),
            text = "确定进入  ·  长按确定管理账号",
        )
    }
}

/** 账号卡：固定 176dp 外盒承载 128dp 圆形头像与动态取色环境光晕（聚焦仅视觉放大不改变布局高度，防止头像下塌）。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AccountCard(
    account: WatchAccount,
    rowFocused: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
    onFocused: () -> Unit = {},
    focusModifier: Modifier = Modifier,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    Column(
        modifier = modifier
            .width(176.dp)
            .zIndex(if (focused) 1f else 0f),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.size(176.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(128.dp)
                    .then(focusModifier)
                    .onFocusChanged {
                        focused = it.isFocused || it.hasFocus
                        if (focused) onFocused()
                    }
                    .tvClickable(
                        onClick = onClick,
                        onLongClick = onLongClick,
                        onLongClickLabel = "账号操作",
                    )
                    .arkCardFocus(
                        focused = focused,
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
                    emojiSizeSp = 54,
                    showBrandFallback = false,
                )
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
    }
}

/** 最右侧"添加账号"卡片：与 AccountCard 共用 176dp 固定外盒，保证同行垂直对齐不下塌。 */
@Composable
private fun AddAccountCard(
    rowFocused: Boolean = false,
    onClick: () -> Unit,
    onFocused: () -> Unit = {},
    focusModifier: Modifier = Modifier,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    Column(
        modifier = modifier
            .width(176.dp)
            .zIndex(if (focused) 1f else 0f),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.size(176.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(128.dp)
                    .then(focusModifier)
                    .onFocusChanged {
                        focused = it.isFocused || it.hasFocus
                        if (focused) onFocused()
                    }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onClick,
                    )
                    .arkCardFocus(
                        focused = focused,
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
                    modifier = Modifier.size(56.dp),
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
