package app.cineark.tv.feature.account

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import app.cineark.tv.core.auth.model.AccountAvatar
import app.cineark.tv.core.auth.model.AccountAvatarPresets
import app.cineark.tv.core.auth.model.AccountLibraryIcon
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.theme.rememberTrackedFocusRequester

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
    modifier: Modifier = Modifier,
    iconCatalog: List<AccountLibraryIcon> = emptyList(),
    iconCatalogLoading: Boolean = false,
    iconCatalogError: String? = null,
    onLoadIconCatalog: () -> Unit = {},
    onSave: (displayName: String, username: String, avatarOverride: AccountAvatar?) -> Unit,
    onDismiss: () -> Unit,
) {
    val profile = LocalArkUiProfile.current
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
    val nameFieldFocus = rememberTrackedFocusRequester()
    LaunchedEffect(profile.isTv) {
        if (!profile.isTv) return@LaunchedEffect
        for (attempt in 0 until 8) {
            withFrameNanos { }
            if (runCatching { nameFieldFocus.requester.requestFocus() }.isSuccess) break
        }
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
    val selectTab: (Int) -> Unit = { idx ->
        activeTab = idx
        if (idx == AVATAR_TAB_ICON_PACK && hasOnlineCatalog && iconCatalog.isEmpty() && !iconCatalogLoading) {
            onLoadIconCatalog()
        }
    }
    val resetDefault: () -> Unit = {
        userInput = account.userName
        serverInput = account.serverName
        selectedAvatar = null
        activeTab = AVATAR_TAB_DEFAULT
    }

    DeviceEditProfileContent(
        account = account,
        nameFieldFocus = nameFieldFocus,
        userInput = userInput,
        serverInput = serverInput,
        selectedAvatar = selectedAvatar,
        previewAvatarUrl = previewAvatarUrl,
        activeTab = activeTab,
        hasOnlineCatalog = hasOnlineCatalog,
        iconCatalog = iconCatalog,
        iconCatalogLoading = iconCatalogLoading,
        iconCatalogError = iconCatalogError,
        iconQuery = iconQuery,
        onUserInputChange = { userInput = it },
        onServerInputChange = { serverInput = it },
        onSelectAvatar = { selectedAvatar = it },
        onSelectTab = selectTab,
        onIconQueryChange = { iconQuery = it },
        onLoadIconCatalog = onLoadIconCatalog,
        onResetDefault = resetDefault,
        onSave = { onSave(serverInput, userInput, selectedAvatar) },
        modifier = modifier,
    )
}
