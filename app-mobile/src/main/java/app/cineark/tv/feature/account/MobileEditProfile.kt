package app.cineark.tv.feature.account

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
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
import app.cineark.tv.core.auth.model.AccountAvatar
import app.cineark.tv.core.auth.model.AccountLibraryIcon
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.theme.ArkBgDeep
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkBorderSubtle
import app.cineark.tv.core.ui.theme.CineArkControlIdle
import app.cineark.tv.core.ui.theme.CineArkError
import app.cineark.tv.core.ui.theme.PanelBg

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
    val compactTopSafe = rememberCompactTopSafePadding(extra = 8.dp)
    val filteredIconRows = remember(iconCatalog, iconQuery) {
        val trimmed = iconQuery.trim()
        val filtered = if (trimmed.isEmpty()) iconCatalog else iconCatalog.filter { it.name.contains(trimmed, ignoreCase = true) }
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
                text = "编辑资料",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = ArkTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            AppearanceActionButton(text = "保存", primary = true, onClick = onSave)
        }
        Spacer(Modifier.height(10.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppearanceActionButton(text = "恢复默认", primary = false, onClick = onResetDefault)
            AppearanceActionButton(text = "取消", primary = false, onClick = onDismiss)
        }
        Spacer(Modifier.height(14.dp))
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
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
                    AppearanceTextField(value = userInput, onValueChange = onUserInputChange, placeholder = account.userName)
                    Spacer(Modifier.height(4.dp))
                    Text("服务器备注名", style = MaterialTheme.typography.bodyMedium, color = ArkTextSecondary)
                    AppearanceTextField(value = serverInput, onValueChange = onServerInputChange, placeholder = account.serverName)
                }
            }
            item(key = "mobile-avatar-tabs") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("头像", style = MaterialTheme.typography.bodyMedium, color = ArkTextSecondary)
                    Row(
                        modifier = Modifier.clip(PillShape).background(PanelBg).padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        AVATAR_MODE_TABS.forEachIndexed { idx, label ->
                            AvatarModeTab(text = label, selected = activeTab == idx, onClick = { onSelectTab(idx) })
                        }
                    }
                    if (iconCatalogError != null && activeTab == AVATAR_TAB_ICON_PACK && hasOnlineCatalog) {
                        Text(text = iconCatalogError, style = MaterialTheme.typography.bodySmall, color = CineArkError)
                    }
                }
            }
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
