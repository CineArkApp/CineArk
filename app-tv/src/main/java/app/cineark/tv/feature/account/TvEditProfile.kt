package app.cineark.tv.feature.account

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import app.cineark.tv.core.ui.theme.ArkBgDeep
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkBorderSubtle
import app.cineark.tv.core.ui.theme.CineArkControlIdle
import app.cineark.tv.core.ui.theme.CineArkError
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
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
    val filteredIconRows = remember(iconCatalog, iconQuery) {
        val trimmed = iconQuery.trim()
        val filtered = if (trimmed.isEmpty()) iconCatalog else iconCatalog.filter { it.name.contains(trimmed, ignoreCase = true) }
        filtered.chunked(6)
    }
    val iconContext = LocalContext.current
    Box(
        modifier
            .fillMaxSize()
            .background(ArkBgDeep)
            .padding(horizontal = 48.dp, vertical = 30.dp),
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "编辑资料",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = ArkTextPrimary,
                )
                Spacer(Modifier.weight(1f))
                AppearanceActionButton(text = "恢复默认", primary = false, onClick = onResetDefault)
                Spacer(Modifier.width(10.dp))
                AppearanceActionButton(text = "保存", primary = true, onClick = onSave)
                Spacer(Modifier.width(10.dp))
                AppearanceActionButton(text = "取消", primary = false, onClick = onDismiss)
            }
            Spacer(Modifier.height(24.dp))
            Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                Column(
                    modifier = Modifier.width(224.dp).fillMaxHeight().verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("账号预览", style = MaterialTheme.typography.labelMedium, color = ArkTextSecondary)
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
                Box(
                    Modifier
                        .width(1.dp)
                        .fillMaxHeight()
                        .padding(bottom = 24.dp)
                        .background(CineArkGlassHighlight),
                )
                Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    Text("显示名称", style = MaterialTheme.typography.bodyMedium, color = ArkTextSecondary)
                    Spacer(Modifier.height(6.dp))
                    AppearanceTextField(
                        value = userInput,
                        onValueChange = onUserInputChange,
                        placeholder = account.userName,
                        focusRequester = nameFieldFocus,
                    )
                    Spacer(Modifier.height(12.dp))
                    Text("服务器备注名", style = MaterialTheme.typography.bodyMedium, color = ArkTextSecondary)
                    Spacer(Modifier.height(6.dp))
                    AppearanceTextField(value = serverInput, onValueChange = onServerInputChange, placeholder = account.serverName)
                    Spacer(Modifier.height(14.dp))
                    Text("头像", style = MaterialTheme.typography.bodyMedium, color = ArkTextSecondary)
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.clip(PillShape).background(PanelBg).padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        AVATAR_MODE_TABS.forEachIndexed { idx, label ->
                            AvatarModeTab(text = label, selected = activeTab == idx, onClick = { onSelectTab(idx) })
                        }
                    }
                    if (iconCatalogError != null && activeTab == AVATAR_TAB_ICON_PACK && hasOnlineCatalog) {
                        Spacer(Modifier.height(6.dp))
                        Text(text = iconCatalogError, style = MaterialTheme.typography.bodySmall, color = CineArkError)
                    }
                    Spacer(Modifier.height(14.dp))
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        contentPadding = PaddingValues(bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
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
}
