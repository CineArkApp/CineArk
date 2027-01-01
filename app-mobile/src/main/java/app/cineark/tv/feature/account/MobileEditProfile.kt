package app.cineark.tv.feature.account

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.auth.model.AccountAvatar
import app.cineark.tv.core.auth.model.AccountLibraryIcon
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkControlIdle
import app.cineark.tv.core.ui.theme.CineArkError
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassDivider
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CinemaAmbientBackdrop
import app.cineark.tv.core.ui.theme.CinemaCircleIconButton
import app.cineark.tv.core.ui.theme.CinemaGlassCard
import app.cineark.tv.core.ui.theme.CinemaPrimaryButton
import app.cineark.tv.core.ui.theme.CinemaSecondaryButton

@Composable
internal fun DeviceEditProfileContent(
    account: WatchAccount,
    nameFieldFocus: FocusRequester,
    userInput: String,
    serverInput: String,
    selectedAvatar: AccountAvatar?,
    previewAvatarUrl: String?,
    activeTab: Int,
    hasOnlineCatalog: Boolean,
    iconCatalog: List<AccountLibraryIcon>,
    iconCatalogLoading: Boolean,
    iconCatalogError: String?,
    iconQuery: String,
    onUserInputChange: (String) -> Unit,
    onServerInputChange: (String) -> Unit,
    onSelectAvatar: (AccountAvatar?) -> Unit,
    onSelectTab: (Int) -> Unit,
    onIconQueryChange: (String) -> Unit,
    onLoadIconCatalog: () -> Unit,
    onResetDefault: () -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val profile = LocalArkUiProfile.current
    val compactTopSafe = rememberCompactTopSafePadding(extra = 10.dp)
    val filteredIconRows = remember(iconCatalog, iconQuery) {
        val trimmed = iconQuery.trim()
        val filtered = if (trimmed.isEmpty()) iconCatalog else iconCatalog.filter { it.name.contains(trimmed, ignoreCase = true) }
        filtered.chunked(4)
    }
    val iconContext = LocalContext.current

    Box(modifier = modifier.fillMaxSize()) {
        CinemaAmbientBackdrop()
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .then(if (!profile.isMobileLayout) Modifier.widthIn(max = 580.dp) else Modifier)
                .fillMaxSize()
                .horizontalDisplayCutoutPadding()
                .imePadding()
                .navigationBarsPadding(),
        ) {
            // 单行利落顶栏：关闭圆钮 + 标题 + 恢复默认 + 琥珀金保存（320dp 极窄屏自动收紧间距与重置文案防标题裁切）
            val isNarrowTopBar = profile.windowWidthDp < 360
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = if (isNarrowTopBar) 14.dp else 18.dp,
                        end = if (isNarrowTopBar) 14.dp else 18.dp,
                        top = compactTopSafe,
                        bottom = 12.dp,
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (isNarrowTopBar) 6.dp else 10.dp),
            ) {
                CinemaCircleIconButton(
                    icon = Icons.Rounded.Close,
                    contentDescription = "关闭",
                    onClick = onDismiss,
                    size = 34.dp,
                    iconSize = 18.dp,
                )
                Text(
                    text = "编辑资料",
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = if (isNarrowTopBar) 17.sp else 19.sp),
                    fontWeight = FontWeight.Bold,
                    color = ArkTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                CinemaSecondaryButton(
                    text = if (isNarrowTopBar) "重置" else "恢复默认",
                    height = 36.dp,
                    onClick = onResetDefault,
                )
                CinemaPrimaryButton(
                    text = "保存",
                    height = 36.dp,
                    onClick = onSave,
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(CineArkGlassDivider),
            )

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // 实时预览亮暖玻璃舞台卡
                item(key = "mobile-preview") {
                    CinemaGlassCard(
                        warm = true,
                        shape = RoundedCornerShape(22.dp),
                        contentPadding = PaddingValues(16.dp),
                        verticalSpacing = 0.dp,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            val previewShape = remember { accountAvatarShape(72.dp) }
                            Box(
                                Modifier
                                    .size(72.dp)
                                    .clip(previewShape)
                                    .background(AccountLibraryBackdrop)
                                    .border(1.5.dp, CineArkGoldLight, previewShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                AccountAvatarCircleContent(
                                    avatarUrl = previewAvatarUrl,
                                    avatarOverride = selectedAvatar,
                                    fallbackInitial = userInput.trim().ifBlank { serverInput }.take(1).uppercase(),
                                    serverType = account.serverType,
                                    emojiSizeSp = 32,
                                    showBrandFallback = selectedAvatar == null,
                                    fallbackSeed = "${userInput.trim().ifBlank { account.userName }}:${serverInput.trim().ifBlank { account.serverName }}",
                                    librarySafePadding = 5.dp,
                                    initialFontSizeSp = 28,
                                )
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    text = "实时预览",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = CineArkGoldLight,
                                )
                                Text(
                                    text = userInput.trim().ifBlank { account.userName },
                                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp),
                                    fontWeight = FontWeight.Bold,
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
                }

                // 基本信息毛玻璃卡
                item(key = "mobile-fields") {
                    CinemaGlassCard(
                        contentPadding = PaddingValues(16.dp),
                        verticalSpacing = 12.dp,
                    ) {
                        Text(
                            text = "基本信息",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = ArkTextPrimary,
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("显示名称", style = MaterialTheme.typography.labelSmall, color = ArkTextSecondary)
                            AppearanceTextField(
                                value = userInput,
                                onValueChange = onUserInputChange,
                                placeholder = account.userName,
                                focusRequester = nameFieldFocus,
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("服务器备注名", style = MaterialTheme.typography.labelSmall, color = ArkTextSecondary)
                            AppearanceTextField(
                                value = serverInput,
                                onValueChange = onServerInputChange,
                                placeholder = account.serverName,
                            )
                        }
                    }
                }

                // 头像样式卡片头
                item(key = "mobile-avatar-tabs") {
                    CinemaGlassCard(
                        contentPadding = PaddingValues(16.dp),
                        verticalSpacing = 12.dp,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "头像样式",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = ArkTextPrimary,
                            )
                            Row(
                                modifier = Modifier
                                    .clip(PillShape)
                                    .background(CineArkBg.copy(alpha = 0.85f), PillShape)
                                    .padding(3.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                AVATAR_MODE_TABS.forEachIndexed { idx, label ->
                                    AvatarModeTab(text = label, selected = activeTab == idx, onClick = { onSelectTab(idx) })
                                }
                            }
                        }
                        if (iconCatalogError != null && activeTab == AVATAR_TAB_ICON_PACK && hasOnlineCatalog) {
                            Text(text = iconCatalogError, style = MaterialTheme.typography.bodySmall, color = CineArkError)
                        }
                        if (activeTab == AVATAR_TAB_DEFAULT) {
                            DefaultAvatarOptionRow(
                                defaultAvatarUrl = account.defaultAvatarUrl,
                                serverType = account.serverType,
                                fallbackInitial = userInput.trim().ifBlank { account.userName }.take(1).uppercase(),
                                selected = selectedAvatar == null,
                                onClick = { onSelectAvatar(null) },
                            )
                        }
                    }
                }

                if (activeTab != AVATAR_TAB_DEFAULT) {
                    accountIconCatalogSection(
                        keyPrefix = "mobile-lib",
                        hasOnlineCatalog = hasOnlineCatalog,
                        iconCatalog = iconCatalog,
                        filteredIconRows = filteredIconRows,
                        columns = 4,
                        tileSizeDp = 50,
                        rowSpacing = 10.dp,
                        labelGap = 4.dp,
                        showCatalogHeader = false,
                        iconQuery = iconQuery,
                        iconCatalogLoading = iconCatalogLoading,
                        selectedAvatar = selectedAvatar,
                        iconContext = iconContext,
                        onIconQueryChange = onIconQueryChange,
                        onLoadIconCatalog = onLoadIconCatalog,
                        onSelectAvatar = onSelectAvatar,
                    )
                }
            }
        }
    }
}
