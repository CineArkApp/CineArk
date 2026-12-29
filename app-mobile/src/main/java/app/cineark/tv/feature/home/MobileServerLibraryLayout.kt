package app.cineark.tv.feature.home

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.VerticalAlignTop
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkErrorSoft
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassFillStrong
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.CineArkScrimMedium
import app.cineark.tv.core.ui.theme.CineArkSuccessSoft
import app.cineark.tv.feature.server.HomeLibrarySection
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.feature.settings.setServerLibraryLayouts
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val layoutJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = false
}

@Immutable
@Serializable
data class ServerLibraryLayoutConfig(
    val hiddenIds: Set<String> = emptySet(),
    val orderedIds: List<String> = emptyList(),
) {
    val isCustomized: Boolean
        get() = hiddenIds.isNotEmpty() || orderedIds.isNotEmpty()
}

internal fun parseAllServerLibraryLayouts(raw: String): Map<String, ServerLibraryLayoutConfig> {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return emptyMap()
    return runCatching {
        layoutJson.decodeFromString<Map<String, ServerLibraryLayoutConfig>>(trimmed)
    }.getOrDefault(emptyMap())
}

internal fun encodeAllServerLibraryLayouts(layouts: Map<String, ServerLibraryLayoutConfig>): String {
    val cleaned = layouts.mapNotNull { (serverId, cfg) ->
        if (serverId.isBlank()) return@mapNotNull null
        val normHidden = cfg.hiddenIds.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val normOrdered = cfg.orderedIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (normHidden.isEmpty() && normOrdered.isEmpty()) null
        else serverId to ServerLibraryLayoutConfig(hiddenIds = normHidden, orderedIds = normOrdered)
    }.toMap()
    return if (cleaned.isEmpty()) "" else layoutJson.encodeToString(cleaned)
}

internal fun resolveServerLibraryLayout(
    raw: String,
    serverId: String?,
): ServerLibraryLayoutConfig {
    if (serverId.isNullOrBlank()) return ServerLibraryLayoutConfig()
    return parseAllServerLibraryLayouts(raw)[serverId] ?: ServerLibraryLayoutConfig()
}

/** 按用户自定义顺序排列全部媒体库（含隐藏项），未出现在 orderedIds 中的新库保留服务端原始顺序追加在末尾。 */
internal fun applyServerLibraryOrder(
    views: List<MediaLibraryView>,
    orderedIds: List<String>,
): List<MediaLibraryView> {
    if (views.size <= 1 || orderedIds.isEmpty()) return views
    val byId = views.associateBy { it.id }
    val orderedSet = HashSet<String>(orderedIds.size)
    val head = orderedIds.mapNotNull { id ->
        byId[id]?.takeIf { orderedSet.add(id) }
    }
    val tail = views.filterNot { it.id in orderedSet }
    return head + tail
}

/** 按服务器配置过滤掉已隐藏媒体库并套用自定义排序。 */
internal fun applyServerLibraryLayout(
    views: List<MediaLibraryView>,
    config: ServerLibraryLayoutConfig,
): List<MediaLibraryView> {
    if (!config.isCustomized || views.isEmpty()) return views
    val ordered = applyServerLibraryOrder(views, config.orderedIds)
    return if (config.hiddenIds.isEmpty()) ordered else ordered.filterNot { it.id in config.hiddenIds }
}

/** 按服务器配置过滤首页媒体库栏目并套用同一自定义排序。 */
internal fun applyServerSectionLayout(
    sections: List<HomeLibrarySection>,
    config: ServerLibraryLayoutConfig,
): List<HomeLibrarySection> {
    if (!config.isCustomized || sections.isEmpty()) return sections
    val visible = if (config.hiddenIds.isEmpty()) {
        sections
    } else {
        sections.filterNot { it.view.id in config.hiddenIds }
    }
    if (visible.size <= 1 || config.orderedIds.isEmpty()) return visible
    val byId = visible.associateBy { it.view.id }
    val orderedSet = HashSet<String>(config.orderedIds.size)
    val head = config.orderedIds.mapNotNull { id ->
        byId[id]?.takeIf { orderedSet.add(id) }
    }
    val tail = visible.filterNot { it.view.id in orderedSet }
    return head + tail
}

private const val HOME_SECTION_PREVIEW_CAP = 14

/**
 * 排除归属于已隐藏媒体库栏目的首页 Hero 轮播项，避免被隐藏库的内容穿透至顶栏大图：
 * - [loading] 且 [rawSections] 尚未返回时暂不展示未验明归属的全局条目，防止首屏 1–2 秒闪现隐藏库内容；
 * - 若被隐藏栏目达到单栏 14 条上限（其第 15..24 条可能溢出在全局 browse 池中），严格仅保留已确认属于可见栏目的条目；
 * - 若过滤后原 Hero 池为空但仍有可见栏目，自动从可见栏目中按用户排序挑选带剧照条目补位，避免顶栏大图塌陷。
 */
internal fun filterHeroItemsExcludingHiddenSections(
    heroItems: List<LibraryItem>,
    rawSections: List<HomeLibrarySection>,
    config: ServerLibraryLayoutConfig,
    loading: Boolean = false,
): List<LibraryItem> {
    if (config.hiddenIds.isEmpty()) return heroItems
    if (rawSections.isEmpty()) return if (loading) emptyList() else heroItems
    val visibleSections = applyServerSectionLayout(rawSections, config)
    if (visibleSections.isEmpty()) return emptyList()
    val hiddenSections = rawSections.filter { it.view.id in config.hiddenIds }
    if (hiddenSections.isEmpty()) return heroItems
    val visibleItemIds = visibleSections
        .asSequence()
        .flatMap { it.items.asSequence() }
        .map { it.id }
        .toSet()
    val hiddenMayOverflowPreview = hiddenSections.any { it.items.size >= HOME_SECTION_PREVIEW_CAP }
    val hiddenOnlyIds = hiddenSections
        .asSequence()
        .flatMap { it.items.asSequence() }
        .map { it.id }
        .filterNot { it in visibleItemIds }
        .toSet()
    val kept = heroItems.filter { item ->
        if (hiddenMayOverflowPreview) {
            item.id in visibleItemIds
        } else {
            item.id !in hiddenOnlyIds
        }
    }
    if (kept.isNotEmpty()) return kept
    val fallbackPool = visibleSections
        .asSequence()
        .flatMap { it.items.asSequence() }
        .distinctBy { it.id }
        .toList()
    val withBackdrop = fallbackPool.filter { !it.backdropUrl.isNullOrBlank() }
    return (withBackdrop.ifEmpty { fallbackPool }).take(12)
}

/**
 * 按服务器隐藏库配置过滤首页回退 items 池：
 * - [loading] 且 [rawSections] 尚未返回时返回空列表，防止分段未加载完成前先闪出隐藏库条目；
 * - 当服务端存在媒体库栏目且已被用户全部隐藏时，返回空列表，防止首页回退到「按电影/剧集类型分组」重新漏出被隐藏库内容；
 * - 若被隐藏栏目达到 14 条上限，严格收敛至可见栏目条目池。
 */
internal fun filterHomeItemsForLibraryLayout(
    items: List<LibraryItem>,
    rawSections: List<HomeLibrarySection>,
    config: ServerLibraryLayoutConfig,
    loading: Boolean = false,
): List<LibraryItem> {
    if (config.hiddenIds.isEmpty() || items.isEmpty()) return items
    if (rawSections.isEmpty()) return if (loading) emptyList() else items
    val visibleSections = rawSections.filterNot { it.view.id in config.hiddenIds }
    if (visibleSections.isEmpty()) return emptyList()
    val hiddenSections = rawSections.filter { it.view.id in config.hiddenIds }
    if (hiddenSections.isEmpty()) return items
    val visibleItemIds = visibleSections
        .asSequence()
        .flatMap { it.items.asSequence() }
        .map { it.id }
        .toSet()
    if (hiddenSections.any { it.items.size >= HOME_SECTION_PREVIEW_CAP }) {
        return items.filter { it.id in visibleItemIds }
    }
    val hiddenOnlyIds = hiddenSections
        .asSequence()
        .flatMap { it.items.asSequence() }
        .map { it.id }
        .filterNot { it in visibleItemIds }
        .toSet()
    return if (hiddenOnlyIds.isEmpty()) items else items.filterNot { it.id in hiddenOnlyIds }
}

internal fun toggleServerLibraryHidden(
    raw: String,
    serverId: String,
    viewId: String,
): String {
    if (serverId.isBlank() || viewId.isBlank()) return raw
    val all = parseAllServerLibraryLayouts(raw).toMutableMap()
    val cur = all[serverId] ?: ServerLibraryLayoutConfig()
    val nextHidden = if (viewId in cur.hiddenIds) cur.hiddenIds - viewId else cur.hiddenIds + viewId
    all[serverId] = cur.copy(hiddenIds = nextHidden)
    return encodeAllServerLibraryLayouts(all)
}

internal fun moveServerLibraryInOrder(
    raw: String,
    serverId: String,
    allViews: List<MediaLibraryView>,
    viewId: String,
    delta: Int,
): String {
    if (serverId.isBlank() || viewId.isBlank() || allViews.size <= 1 || delta == 0) return raw
    val all = parseAllServerLibraryLayouts(raw).toMutableMap()
    val cur = all[serverId] ?: ServerLibraryLayoutConfig()
    val currentOrder = applyServerLibraryOrder(allViews, cur.orderedIds).map { it.id }.toMutableList()
    val idx = currentOrder.indexOf(viewId)
    if (idx < 0) return raw
    val targetIdx = (idx + delta).coerceIn(0, currentOrder.lastIndex)
    if (targetIdx == idx) return raw
    val item = currentOrder.removeAt(idx)
    currentOrder.add(targetIdx, item)
    val defaultOrder = allViews.map { it.id }
    val savedOrder = if (currentOrder == defaultOrder) emptyList() else currentOrder
    all[serverId] = cur.copy(orderedIds = savedOrder)
    return encodeAllServerLibraryLayouts(all)
}

internal fun pinServerLibraryToTop(
    raw: String,
    serverId: String,
    allViews: List<MediaLibraryView>,
    viewId: String,
): String = moveServerLibraryInOrder(raw, serverId, allViews, viewId, delta = -allViews.size)

internal fun resetServerLibraryLayout(
    raw: String,
    serverId: String,
): String {
    if (serverId.isBlank()) return raw
    val all = parseAllServerLibraryLayouts(raw).toMutableMap()
    all.remove(serverId)
    return encodeAllServerLibraryLayouts(all)
}

internal fun formatServerLibraryLayoutSummary(
    raw: String,
    serverId: String?,
    totalViewsCount: Int = 0,
): String {
    val cfg = resolveServerLibraryLayout(raw, serverId)
    if (!cfg.isCustomized) {
        return if (totalViewsCount > 0) "全部显示（共 $totalViewsCount 个）· 默认排序" else "全部显示 · 默认排序"
    }
    val hiddenPart = if (cfg.hiddenIds.isNotEmpty()) "已隐藏 ${cfg.hiddenIds.size} 个" else "全部显示"
    val orderPart = if (cfg.orderedIds.isNotEmpty()) "自定义排序" else "默认排序"
    return "$hiddenPart · $orderPart"
}

private val LayoutSheetShape = RoundedCornerShape(22.dp)
private val LayoutRowShape = RoundedCornerShape(14.dp)
private val LayoutPillShape = RoundedCornerShape(10.dp)

/**
 * 手机/平板端「按服务器隐藏媒体库 & 自定义首页栏目排序」底部/居中磨砂管理面板。
 */
@Composable
internal fun MobileServerLibraryLayoutSheet(
    serverId: String,
    serverName: String,
    rawViews: List<MediaLibraryView>,
    rawLayoutsJson: String,
    settingsStore: AppSettingsStore?,
    onDismiss: () -> Unit,
) {
    ArkBackHandler(enabled = true, onBack = onDismiss)

    val config = remember(rawLayoutsJson, serverId) {
        resolveServerLibraryLayout(rawLayoutsJson, serverId)
    }
    val orderedViews = remember(rawViews, config.orderedIds) {
        applyServerLibraryOrder(rawViews, config.orderedIds)
    }
    val visibleCount = remember(orderedViews, config.hiddenIds) {
        orderedViews.count { it.id !in config.hiddenIds }
    }
    val scrollState = rememberScrollState()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CineArkScrimMedium)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            ),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            modifier = Modifier
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 12.dp)
                .widthIn(max = 520.dp)
                .fillMaxWidth()
                .heightIn(max = 540.dp)
                .clip(LayoutSheetShape)
                .background(CineArkGlassFillStrong)
                .border(1.dp, CineArkGlassBorder, LayoutSheetShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                )
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "${serverName.ifBlank { "当前服务器" }} · 栏目管理",
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.5.sp),
                        fontWeight = FontWeight.Bold,
                        color = ArkTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "显示 $visibleCount / ${orderedViews.size} 个媒体库 · 同步控制首页栏目与媒体库目录",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                        color = ArkTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (config.isCustomized) {
                        Row(
                            modifier = Modifier
                                .height(34.dp)
                                .clip(LayoutPillShape)
                                .background(CineArkGlassHighlight)
                                .border(1.dp, CineArkGlassBorder, LayoutPillShape)
                                .arkInteractive(onClick = {
                                    val next = resetServerLibraryLayout(rawLayoutsJson, serverId)
                                    settingsStore?.setServerLibraryLayouts(next)
                                })
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(Icons.Rounded.RestartAlt, "恢复默认", tint = CineArkGoldLight, modifier = Modifier.size(15.dp))
                            Text("重置", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = CineArkGoldLight)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(CineArkGlassHighlight)
                            .border(1.dp, CineArkGlassBorder, CircleShape)
                            .arkInteractive(onClick = onDismiss),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Close, "关闭", tint = ArkTextPrimary, modifier = Modifier.size(17.dp))
                    }
                }
            }

            if (orderedViews.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 28.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("当前服务器尚未加载到媒体库目录", style = MaterialTheme.typography.bodyMedium, color = ArkTextSecondary)
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(scrollState),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    var visibleRank = 0
                    orderedViews.forEachIndexed { idx, view ->
                        val isHidden = view.id in config.hiddenIds
                        if (!isHidden) visibleRank += 1
                        val rankBadge = if (isHidden) "隐" else visibleRank.toString()
                        val typeLabel = collectionTypeDisplayLabel(view.collectionType)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(LayoutRowShape)
                                .background(
                                    if (isHidden) CineArkBg.copy(alpha = 0.42f) else Color.White.copy(alpha = 0.06f),
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (isHidden) CineArkGlassBorder.copy(alpha = 0.32f) else CineArkGlassBorder.copy(alpha = 0.65f),
                                    shape = LayoutRowShape,
                                )
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (isHidden) Color.White.copy(alpha = 0.08f) else CineArkPrimary.copy(alpha = 0.24f),
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = rankBadge,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isHidden) ArkTextSecondary else CineArkGoldLight,
                                )
                            }

                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = view.name,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.5.sp),
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isHidden) ArkTextSecondary else ArkTextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = listOfNotNull(typeLabel, if (isHidden) "已在首页与媒体库隐藏" else "正常显示").joinToString(" · "),
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                    color = if (isHidden) CineArkErrorSoft.copy(alpha = 0.85f) else ArkTextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            LayoutIconActionButton(
                                icon = Icons.Rounded.VerticalAlignTop,
                                contentDescription = "置顶",
                                enabled = idx > 0,
                                onClick = {
                                    val next = pinServerLibraryToTop(rawLayoutsJson, serverId, rawViews, view.id)
                                    settingsStore?.setServerLibraryLayouts(next)
                                },
                            )
                            LayoutIconActionButton(
                                icon = Icons.Rounded.KeyboardArrowUp,
                                contentDescription = "上移",
                                enabled = idx > 0,
                                onClick = {
                                    val next = moveServerLibraryInOrder(rawLayoutsJson, serverId, rawViews, view.id, delta = -1)
                                    settingsStore?.setServerLibraryLayouts(next)
                                },
                            )
                            LayoutIconActionButton(
                                icon = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = "下移",
                                enabled = idx < orderedViews.lastIndex,
                                onClick = {
                                    val next = moveServerLibraryInOrder(rawLayoutsJson, serverId, rawViews, view.id, delta = +1)
                                    settingsStore?.setServerLibraryLayouts(next)
                                },
                            )

                            Row(
                                modifier = Modifier
                                    .height(34.dp)
                                    .clip(LayoutPillShape)
                                    .background(
                                        if (isHidden) Color.White.copy(alpha = 0.08f) else ArkFocusBg.copy(alpha = 0.90f),
                                    )
                                    .arkInteractive(onClick = {
                                        val next = toggleServerLibraryHidden(rawLayoutsJson, serverId, view.id)
                                        settingsStore?.setServerLibraryLayouts(next)
                                    })
                                    .padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = if (isHidden) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = null,
                                    tint = if (isHidden) ArkTextSecondary else ArkFocusText,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = if (isHidden) "已隐藏" else "显示",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isHidden) ArkTextSecondary else ArkFocusText,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LayoutIconActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(if (enabled) CineArkGlassHighlight else Color.White.copy(alpha = 0.03f))
            .border(
                width = 1.dp,
                color = if (enabled) CineArkGlassBorder else Color.Transparent,
                shape = CircleShape,
            )
            .then(if (enabled) Modifier.arkInteractive(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) Color.White else ArkTextSecondary.copy(alpha = 0.35f),
            modifier = Modifier.size(16.dp),
        )
    }
}
