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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.key
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import app.cineark.tv.core.auth.model.AccountAvatar
import app.cineark.tv.core.auth.model.AccountAvatarPresets
import app.cineark.tv.core.auth.model.AccountLibraryIcon
import app.cineark.tv.core.ui.theme.ArkBgDeep
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkBorderSubtle
import app.cineark.tv.core.ui.theme.CineArkControlIdle
import app.cineark.tv.core.ui.theme.CineArkError
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.PanelBg
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding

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
    val hasOnlineCatalog = AccountAvatarPresets.CATALOG_MIRROR_URLS.isNotEmpty() || iconCatalog.isNotEmpty()
    var activeTab by remember(account.id) {
        mutableIntStateOf(
            if (account.avatarOverride is AccountAvatar.Library) AVATAR_TAB_ICON_PACK else AVATAR_TAB_DEFAULT,
        )
    }
    var iconQuery by remember(account.id) { mutableStateOf("") }
    val nameFieldFocus = remember { FocusRequester() }
    LaunchedEffect(profile.isTv) {
        if (profile.isTv) runCatching { nameFieldFocus.requestFocus() }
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
                        activeTab = AVATAR_TAB_DEFAULT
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
                            AVATAR_MODE_TABS.forEachIndexed { idx, label ->
                                AvatarModeTab(
                                    text = label,
                                    selected = activeTab == idx,
                                    onClick = {
                                        activeTab = idx
                                        if (idx == AVATAR_TAB_ICON_PACK && hasOnlineCatalog && iconCatalog.isEmpty() && !iconCatalogLoading) {
                                            onLoadIconCatalog()
                                        }
                                    },
                                )
                            }
                        }
                        if (iconCatalogError != null && activeTab == AVATAR_TAB_ICON_PACK && hasOnlineCatalog) {
                            Text(
                                text = iconCatalogError,
                                style = MaterialTheme.typography.bodySmall,
                                color = CineArkError,
                            )
                        }
                    }
                }
                when (activeTab) {
                    AVATAR_TAB_DEFAULT -> {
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
                    else -> {
                        if (!hasOnlineCatalog) {
                            item(key = "mobile-icon-pack-placeholder") {
                                ThirdPartyIconPackEmptyCard()
                            }
                        } else {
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
                                            Text("加载图标库…", style = MaterialTheme.typography.bodySmall, color = ArkTextSecondary)
                                        }
                                    } else if (iconCatalog.isEmpty()) {
                                        AppearanceActionButton(text = "重新加载", primary = false, onClick = onLoadIconCatalog)
                                    }
                                }
                            }
                            if (!iconCatalogLoading && iconCatalog.isNotEmpty() && filteredIconRows.isEmpty()) {
                                item(key = "mobile-lib-empty") {
                                    Text("无匹配图标", style = MaterialTheme.typography.bodyMedium, color = ArkTextSecondary)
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
            // 顶栏：左大标题 + 右「恢复默认」「保存」「取消」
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
                        activeTab = AVATAR_TAB_DEFAULT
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
                // 左栏：账号预览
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
                }
                // 垂直分割线
                Box(
                    Modifier
                        .width(1.dp)
                        .fillMaxHeight()
                        .padding(bottom = 24.dp)
                        .background(CineArkGlassHighlight),
                )
                // 右栏：显示名称 / 服务器备注名 + 头像分段切换（默认 / 图标库）+ 选择列表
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
                        AVATAR_MODE_TABS.forEachIndexed { idx, label ->
                            AvatarModeTab(
                                text = label,
                                selected = activeTab == idx,
                                onClick = {
                                    activeTab = idx
                                    if (idx == AVATAR_TAB_ICON_PACK && hasOnlineCatalog && iconCatalog.isEmpty() && !iconCatalogLoading) {
                                        onLoadIconCatalog()
                                    }
                                },
                            )
                        }
                    }
                    if (iconCatalogError != null && activeTab == AVATAR_TAB_ICON_PACK && hasOnlineCatalog) {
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
                            AVATAR_TAB_DEFAULT -> {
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
                            else -> {
                                if (!hasOnlineCatalog) {
                                    item(key = "library-icon-pack-placeholder") {
                                        ThirdPartyIconPackEmptyCard()
                                    }
                                } else {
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
                                                Text("第三方图标库", style = MaterialTheme.typography.bodyMedium, color = ArkTextSecondary)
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
                                                    Text("加载图标库…", style = MaterialTheme.typography.bodySmall, color = ArkTextSecondary)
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
                                                text = "无匹配图标",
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
}

