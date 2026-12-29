package app.cineark.tv.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkInfoSoft
import app.cineark.tv.core.ui.theme.CineArkSuccessSoft
import app.cineark.tv.core.ui.theme.CineArkWarning
import app.cineark.tv.feature.danmaku.DanmakuCandidateAnime
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.state.PlayerSession

@Composable
internal fun MobileSheetDanmakuPickerSubTab(
    session: PlayerSession,
    subRoute: PlaybackSubPanel?,
    dmState: DanmakuLoadState,
    controller: PlayerController,
    settings: AppSettingsStore.Settings,
    onSubRouteChange: (PlaybackSubPanel?) -> Unit,
) {
    val defaultQuery = session.item.seriesName?.takeIf { it.isNotBlank() } ?: session.item.name
    val epNum = session.item.indexNumber ?: 1
    val durMs = (session.item.runTicks ?: 0L) / 10_000L
    val isLocalOnly = AppSettingsStore.parseDanmakuSources(settings.danmakuSource)
        .none { it == "弹弹play" || it == "自定义" }
    var queryInput by remember(session.item.id) {
        mutableStateOf(controller.danmakuSearchQuery.ifBlank { defaultQuery })
    }
    var pickedAnime by remember(session.item.id, subRoute) {
        mutableStateOf<DanmakuCandidateAnime?>(null)
    }
    ArkBackHandler(enabled = pickedAnime != null) { pickedAnime = null }
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(session.item.id, subRoute) {
        if (!isLocalOnly && controller.danmakuCandidates.isEmpty() && !controller.danmakuSearchLoading && queryInput.isNotBlank()) {
            controller.searchDanmakuCandidates(
                keyword = queryInput,
                sourceSetting = settings.danmakuSource,
                customBaseUrl = settings.danmakuCustomUrl,
                episodeHint = epNum,
            )
        }
    }

    val triggerSearch: () -> Unit = {
        keyboard?.hide()
        pickedAnime = null
        controller.searchDanmakuCandidates(
            keyword = queryInput,
            sourceSetting = settings.danmakuSource,
            customBaseUrl = settings.danmakuCustomUrl,
            episodeHint = epNum,
        )
    }

    val activeAnime = pickedAnime
    if (activeAnime == null) {
        MobileSheetSectionLabel("手动搜片 / 选集")
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
                    .clip(MobileSheetRowShape)
                    .background(Color.Black.copy(alpha = 0.28f))
                    .border(1.dp, CineArkGlassBorder.copy(alpha = 0.6f), MobileSheetRowShape)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Rounded.Search, null, tint = ArkTextSecondary, modifier = Modifier.size(18.dp))
                BasicTextField(
                    value = queryInput,
                    onValueChange = { queryInput = it },
                    singleLine = true,
                    cursorBrush = SolidColor(CineArkGoldLight),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, color = Color.White),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = { triggerSearch() },
                        onDone = { triggerSearch() },
                    ),
                    modifier = Modifier.weight(1f),
                )
            }
            Box(
                modifier = Modifier
                    .height(44.dp)
                    .clip(MobileSheetRowShape)
                    .background(ArkFocusBg)
                    .arkInteractive(onClick = triggerSearch)
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (controller.danmakuSearchLoading) "…" else "搜索",
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = ArkFocusText,
                )
            }
        }
        MobileSheetActionRow(
            icon = Icons.Rounded.Refresh,
            title = "按当前影片重新自动匹配",
            trailingText = defaultQuery,
            accent = CineArkGoldLight,
            onClick = {
                controller.loadDanmaku(
                    animeName = defaultQuery,
                    episode = epNum,
                    durationMs = durMs,
                    sourceSetting = settings.danmakuSource,
                    customBaseUrl = settings.danmakuCustomUrl,
                    seasonNumber = session.item.parentIndexNumber,
                    forceRefresh = true,
                    releaseYear = session.item.year,
                    isMovie = when (session.item.type) {
                        ItemType.MOVIE -> true
                        ItemType.EPISODE -> false
                        else -> null
                    },
                    originalTitle = session.danmakuOriginalTitle
                        ?: session.item.originalTitle?.takeIf { session.item.type == ItemType.MOVIE },
                    seasonName = session.danmakuSeasonName ?: session.item.seasonName,
                )
                onSubRouteChange(null)
            },
        )
        when {
            isLocalOnly -> Text(
                text = "当前仅开启本地弹幕，请在设置中启用在线弹幕源",
                style = MaterialTheme.typography.labelMedium,
                color = CineArkWarning,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
            )
            controller.danmakuSearchLoading -> Text(
                text = "正在搜索「$queryInput」…",
                style = MaterialTheme.typography.labelMedium,
                color = CineArkInfoSoft,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
            )
            controller.danmakuCandidates.isEmpty() -> Text(
                text = controller.danmakuSearchError ?: "输入片名后点击搜索",
                style = MaterialTheme.typography.labelMedium,
                color = ArkTextSecondary,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
            )
            else -> controller.danmakuCandidates.forEach { anime ->
                val isCurrent = anime.animeTitle == dmState.matchedTitle
                val meta = listOfNotNull(anime.sourceLabel, anime.typeLabel, "共 ${anime.episodes.size} 集").joinToString(" · ")
                MobileSheetOptionRow(
                    title = anime.animeTitle,
                    subtitle = meta,
                    selected = isCurrent,
                    onClick = {
                        if (anime.episodes.size == 1) {
                            controller.selectDanmakuCandidateEpisode(anime, anime.episodes[0], durMs)
                            onSubRouteChange(null)
                        } else if (anime.episodes.isNotEmpty()) {
                            pickedAnime = anime
                        }
                    },
                )
            }
        }
        MobileSheetBackRow(onClick = { onSubRouteChange(null) })
    } else {
        MobileSheetSectionLabel("${activeAnime.animeTitle} · 选集")
        activeAnime.episodes.forEach { ep ->
            val isCurrentEp = activeAnime.animeTitle == dmState.matchedTitle &&
                ep.episodeTitle == dmState.matchedEpisodeTitle
            val sub = when {
                isCurrentEp -> "当前弹幕"
                ep.episodeNumber == epNum -> "推荐 · 对应当前第 $epNum 集"
                else -> null
            }
            MobileSheetOptionRow(
                title = ep.episodeTitle,
                subtitle = sub,
                selected = isCurrentEp,
                onClick = {
                    controller.selectDanmakuCandidateEpisode(activeAnime, ep, durMs)
                    pickedAnime = null
                    onSubRouteChange(null)
                },
            )
        }
        MobileSheetBackRow(onClick = { pickedAnime = null })
    }
}

@Composable
internal fun MobileSheetDanmakuRootTab(
    dmState: DanmakuLoadState,
    danmakuOn: Boolean,
    controller: PlayerController,
    settings: AppSettingsStore.Settings,
    settingsStore: AppSettingsStore?,
    onTabChange: (OsdPanel) -> Unit,
    onSubRouteChange: (PlaybackSubPanel?) -> Unit,
) {
    val (dmSub, dmWarn) = formatDanmakuTileStatus(dmState.loading, dmState.count, dmState.message)
    MobileSheetSectionLabel("弹幕控制")
    MobileSheetActionRow(
        icon = Icons.Rounded.ChatBubbleOutline,
        title = "弹幕",
        trailingText = if (danmakuOn) "已开启" else "已关闭",
        accent = if (danmakuOn) CineArkGoldLight else ArkTextSecondary,
        onClick = {
            controller.setDanmakuEnabled(!danmakuOn)
            settingsStore?.setDanmakuEnabled(!danmakuOn)
        },
    )
    MobileSheetActionRow(
        icon = Icons.Rounded.Search,
        title = if (dmState.loading) "搜索中…" else "搜片 / 选集",
        trailingText = dmSub,
        accent = if (dmWarn) CineArkWarning else CineArkSuccessSoft,
        showChevron = true,
        onClick = {
            onTabChange(OsdPanel.DANMAKU)
            onSubRouteChange(PlaybackSubPanel.DANMAKU_PICKER)
        },
    )
    if (dmState.count == 0 && !dmState.loading && !dmState.message.isNullOrBlank()) {
        Text(
            text = dmState.message.orEmpty(),
            style = MaterialTheme.typography.labelMedium,
            color = CineArkWarning,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
        )
    }
    MobileDanmakuOffsetRow(
        offsetMs = controller.danmakuOffsetMs,
        onAdjust = { delta -> controller.adjustDanmakuOffsetMs(delta) },
        onReset = { controller.setDanmakuOffsetMs(0L) },
    )
    MobileSheetSectionLabel("弹幕样式")
    MobileSheetSectionLabel("不透明度")
    val curOpacityLabel = "${(settings.danmakuOpacity.coerceIn(0.2f, 1.0f) * 100).toInt()}%"
    MobileSheetSegmentedRow(
        options = BENTO_OPACITY_STEPS.map { "${(it * 100).toInt()}%" },
        selected = curOpacityLabel,
        onSelect = { label ->
            val next = label.removeSuffix("%").toIntOrNull()?.div(100f) ?: return@MobileSheetSegmentedRow
            settingsStore?.setDanmakuOpacity(next)
            controller.applyDanmakuStyle(next, settings.danmakuFontSize, settings.danmakuSpeed, settings.danmakuArea)
        },
    )
    MobileSheetSectionLabel("字号")
    MobileSheetSegmentedRow(
        options = MobileDmFontSteps,
        selected = settings.danmakuFontSize,
        onSelect = { next ->
            settingsStore?.setDanmakuFontSize(next)
            controller.applyDanmakuStyle(settings.danmakuOpacity, next, settings.danmakuSpeed, settings.danmakuArea)
        },
    )
    MobileSheetSectionLabel("滚动速度")
    MobileSheetSegmentedRow(
        options = MobileDmSpeedSteps,
        selected = settings.danmakuSpeed,
        onSelect = { next ->
            settingsStore?.setDanmakuSpeed(next)
            controller.applyDanmakuStyle(settings.danmakuOpacity, settings.danmakuFontSize, next, settings.danmakuArea)
        },
    )
    MobileSheetSectionLabel("显示区域")
    MobileSheetSegmentedRow(
        options = MobileDmAreaSteps.map(::danmakuAreaShortLabel),
        selected = danmakuAreaShortLabel(settings.danmakuArea),
        onSelect = { short ->
            val next = MobileDmAreaSteps.firstOrNull { danmakuAreaShortLabel(it) == short } ?: "全屏"
            settingsStore?.setDanmakuArea(next)
            controller.applyDanmakuStyle(settings.danmakuOpacity, settings.danmakuFontSize, settings.danmakuSpeed, next)
        },
    )
}
