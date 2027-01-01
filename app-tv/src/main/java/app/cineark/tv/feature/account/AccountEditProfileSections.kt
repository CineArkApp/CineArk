package app.cineark.tv.feature.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.auth.model.AccountAvatar
import app.cineark.tv.core.auth.model.AccountAvatarPresets
import app.cineark.tv.core.auth.model.AccountLibraryIcon
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import coil3.compose.AsyncImage
import coil3.request.ImageRequest

internal fun LazyListScope.accountIconCatalogSection(
    keyPrefix: String,
    hasOnlineCatalog: Boolean,
    iconCatalog: List<AccountLibraryIcon>,
    filteredIconRows: List<List<AccountLibraryIcon>>,
    columns: Int,
    tileSizeDp: Int,
    rowSpacing: Dp,
    labelGap: Dp,
    showCatalogHeader: Boolean,
    iconQuery: String,
    iconCatalogLoading: Boolean,
    selectedAvatar: AccountAvatar?,
    iconContext: android.content.Context,
    onIconQueryChange: (String) -> Unit,
    onLoadIconCatalog: () -> Unit,
    onSelectAvatar: (AccountAvatar) -> Unit,
) {
    if (!hasOnlineCatalog) {
        item(key = "$keyPrefix-placeholder") {
            ThirdPartyIconPackEmptyCard()
        }
        return
    }
    item(key = "$keyPrefix-search") {
        Column(verticalArrangement = Arrangement.spacedBy(if (showCatalogHeader) 10.dp else 8.dp)) {
            AppearanceTextField(
                value = iconQuery,
                onValueChange = onIconQueryChange,
                placeholder = "搜索图标名称",
                leadingIcon = Icons.Filled.Search,
            )
            if (showCatalogHeader) {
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
            }
            if (iconCatalogLoading && iconCatalog.isEmpty()) {
                AppearanceActionButton(
                    text = "加载图标库…",
                    primary = false,
                    onClick = {},
                )
            } else if (iconCatalogLoading) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        color = ArkTextPrimary,
                        modifier = Modifier.size(if (showCatalogHeader) 20.dp else 18.dp),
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
        item(key = "$keyPrefix-empty") {
            Text("无匹配图标", style = MaterialTheme.typography.bodyMedium, color = ArkTextSecondary)
        }
        return
    }
    val selectedLibUrl = (selectedAvatar as? AccountAvatar.Library)?.imageUrl
    itemsIndexed(filteredIconRows, key = { idx, row -> "$keyPrefix-row-$idx-${row.firstOrNull()?.url.orEmpty()}" }) { _, rowIcons ->
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(rowSpacing),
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
                        sizeDp = tileSizeDp,
                        onClick = {
                            onSelectAvatar(
                                AccountAvatar.Library(
                                    fileName = "",
                                    catalogUrl = AccountAvatarPresets.DEFAULT_AVATAR_CATALOG_URL,
                                    imageUrl = icon.url,
                                    name = icon.name,
                                ),
                            )
                        },
                    ) {
                        AsyncImage(
                            model = iconRequest,
                            contentDescription = icon.name,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(4.dp),
                        )
                    }
                    Spacer(Modifier.height(labelGap))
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
            repeat((columns - rowIcons.size).coerceAtLeast(0)) {
                Spacer(Modifier.weight(1f))
            }
        }
    }
}
