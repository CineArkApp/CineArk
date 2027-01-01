package app.cineark.tv.feature.account

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.auth.model.AccountAvatar
import app.cineark.tv.core.auth.model.AccountLibraryIcon
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkControlIdle
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CinemaAmbientBackdrop
import app.cineark.tv.core.ui.theme.CinemaErrorBanner
import app.cineark.tv.core.ui.theme.CinemaGlassCard
import app.cineark.tv.core.ui.theme.CinemaStatusPill
import app.cineark.tv.core.ui.theme.GlobalHintText
import app.cineark.tv.core.ui.theme.TrackedFocusRequester
import app.cineark.tv.core.ui.theme.TvCinemaPrimaryButton
import app.cineark.tv.core.ui.theme.TvCinemaSecondaryButton
import app.cineark.tv.core.ui.theme.TvHintSafeBottomPadding
import app.cineark.tv.core.ui.theme.TvHintSafeEndPadding

/**
 * TV 端编辑资料页（影院毛玻璃版）：
 * - 顶栏无返回箭头/关闭按钮，仅保留「恢复默认」与琥珀金「保存」（遥控器返回键直接退出）；
 * - 左侧暖金实时预览台，右侧「基本信息」+「头像样式」分组毛玻璃卡片。
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun DeviceEditProfileContent(
    account: WatchAccount,
    nameFieldFocus: TrackedFocusRequester,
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
    modifier: Modifier = Modifier,
) {
    val serverFieldFocus = remember { FocusRequester() }
    val avatarTabFocus = remember { FocusRequester() }
    val filteredIconRows = remember(iconCatalog, iconQuery) {
        val trimmed = iconQuery.trim()
        val filtered = if (trimmed.isEmpty()) iconCatalog else iconCatalog.filter { it.name.contains(trimmed, ignoreCase = true) }
        filtered.chunked(6)
    }
    val iconContext = LocalContext.current
    var overlayHasFocus by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onFocusChanged { overlayHasFocus = it.hasFocus }
            .focusProperties {
                enter = {
                    if (!overlayHasFocus && nameFieldFocus.isAttached) {
                        nameFieldFocus.requester
                    } else {
                        FocusRequester.Default
                    }
                }
                exit = { FocusRequester.Cancel }
            }
            .focusGroup(),
    ) {
        CinemaAmbientBackdrop()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 48.dp, end = 48.dp, top = 22.dp, bottom = 68.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "编辑资料",
                        style = MaterialTheme.typography.headlineMedium.copy(fontSize = 26.sp),
                        fontWeight = FontWeight.Bold,
                        color = ArkTextPrimary,
                    )
                    Text(
                        text = "自定义本机显示的昵称、服务器备注与专属头像",
                        style = MaterialTheme.typography.bodySmall,
                        color = ArkTextSecondary,
                    )
                }
                TvCinemaSecondaryButton(
                    text = "恢复默认",
                    leadingIcon = Icons.Rounded.RestartAlt,
                    height = 40.dp,
                    onClick = onResetDefault,
                )
                TvCinemaPrimaryButton(
                    text = "保存",
                    leadingIcon = Icons.Rounded.Check,
                    height = 40.dp,
                    onClick = onSave,
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                // 左侧暖金实时预览台
                CinemaGlassCard(
                    modifier = Modifier
                        .width(248.dp)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                    warm = true,
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 22.dp),
                    verticalSpacing = 12.dp,
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CinemaStatusPill(text = "实时预览", tint = CineArkGoldLight)
                        Spacer(Modifier.height(4.dp))
                        val previewShape = remember { accountAvatarShape(124.dp) }
                        Box(
                            Modifier
                                .size(124.dp)
                                .clip(previewShape)
                                .background(AccountLibraryBackdrop)
                                .border(2.dp, CineArkGoldLight, previewShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            AccountAvatarCircleContent(
                                avatarUrl = previewAvatarUrl,
                                avatarOverride = selectedAvatar,
                                fallbackInitial = userInput.trim().ifBlank { serverInput }.take(1).uppercase(),
                                serverType = account.serverType,
                                emojiSizeSp = 54,
                                showBrandFallback = selectedAvatar == null,
                                fallbackSeed = "${userInput.trim().ifBlank { account.userName }}:${serverInput.trim().ifBlank { account.serverName }}",
                                librarySafePadding = 8.dp,
                            )
                        }
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = userInput.trim().ifBlank { account.userName },
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = ArkTextPrimary,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = serverInput.trim().ifBlank { account.serverName },
                                style = MaterialTheme.typography.bodySmall,
                                color = ArkTextSecondary,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        CinemaStatusPill(
                            text = if (account.serverType == ServerType.EMBY) "Emby" else "Jellyfin",
                            tint = ArkTextSecondary,
                        )
                    }
                }

                // 右侧双组毛玻璃编辑区
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    CinemaGlassCard(
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
                        verticalSpacing = 10.dp,
                    ) {
                        Text(
                            text = "基本信息",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = ArkTextSecondary,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Text(
                                    text = "显示名称",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.5.sp),
                                    color = ArkTextSecondary,
                                )
                                AppearanceTextField(
                                    value = userInput,
                                    onValueChange = onUserInputChange,
                                    placeholder = account.userName,
                                    leadingIcon = Icons.Rounded.Badge,
                                    focusRequester = nameFieldFocus.requester,
                                    focusAttachment = nameFieldFocus.attachment,
                                    nextFocusRequester = serverFieldFocus,
                                )
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Text(
                                    text = "服务器备注名",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.5.sp),
                                    color = ArkTextSecondary,
                                )
                                AppearanceTextField(
                                    value = serverInput,
                                    onValueChange = onServerInputChange,
                                    placeholder = account.serverName,
                                    leadingIcon = Icons.Rounded.Dns,
                                    focusRequester = serverFieldFocus,
                                    nextFocusRequester = avatarTabFocus,
                                )
                            }
                        }
                    }

                    CinemaGlassCard(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
                        verticalSpacing = 12.dp,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "头像样式",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = ArkTextSecondary,
                            )
                            Row(
                                modifier = Modifier
                                    .clip(PillShape)
                                    .background(Color.White.copy(alpha = 0.06f), PillShape)
                                    .padding(3.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                AVATAR_MODE_TABS.forEachIndexed { idx, label ->
                                    AvatarModeTab(
                                        text = label,
                                        selected = activeTab == idx,
                                        onClick = { onSelectTab(idx) },
                                        modifier = if (idx == 0) Modifier.focusRequester(avatarTabFocus) else Modifier,
                                    )
                                }
                            }
                        }
                        if (iconCatalogError != null && activeTab == AVATAR_TAB_ICON_PACK && hasOnlineCatalog) {
                            CinemaErrorBanner(text = iconCatalogError)
                        }
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentPadding = PaddingValues(bottom = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            if (activeTab == AVATAR_TAB_DEFAULT) {
                                item(key = "default-avatar") {
                                    DefaultAvatarOptionRow(
                                        defaultAvatarUrl = account.defaultAvatarUrl,
                                        serverType = account.serverType,
                                        fallbackInitial = userInput.trim().ifBlank { account.userName }.take(1).uppercase(),
                                        selected = selectedAvatar == null,
                                        onClick = { onSelectAvatar(null) },
                                    )
                                }
                            } else {
                                accountIconCatalogSection(
                                    keyPrefix = "lib",
                                    hasOnlineCatalog = hasOnlineCatalog,
                                    iconCatalog = iconCatalog,
                                    filteredIconRows = filteredIconRows,
                                    columns = 6,
                                    tileSizeDp = 52,
                                    rowSpacing = 14.dp,
                                    labelGap = 5.dp,
                                    showCatalogHeader = true,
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
        }
        GlobalHintText(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = TvHintSafeEndPadding, bottom = TvHintSafeBottomPadding),
            text = "确定编辑 · 返回键取消",
        )
    }
}
