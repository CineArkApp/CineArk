package app.cineark.tv.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.feature.danmaku.DanmakuCandidateAnime
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkErrorSoft
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkInfoSoft
import app.cineark.tv.core.ui.theme.CineArkOnDark
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.CineArkWarning
import app.cineark.tv.core.ui.theme.CineArkWarningSoft
import app.cineark.tv.core.ui.theme.DynamicRangeSpecRow
import app.cineark.tv.feature.server.IntroKind
import app.cineark.tv.feature.server.MediaVersion
import app.cineark.tv.feature.server.stripVersionTitlePrefix
import app.cineark.tv.core.model.formatDynamicRangeLabel
import kotlin.math.abs
import app.cineark.tv.feature.state.PlayerSession

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun BentoDanmakuPickerSubPanel(
    subRoute: PlaybackSubPanel?,
    dmState: DanmakuLoadState,
    session: PlayerSession,
    controller: PlayerController,
    settings: AppSettingsStore.Settings,
    profile: app.cineark.tv.core.ui.adaptive.ArkUiProfile,
    firstContentFocus: FocusRequester,
    focusTab: () -> Unit,
    openedDirectlyToSub: Boolean,
    onSubRouteChange: (PlaybackSubPanel?) -> Unit,
    onClosePanel: () -> Unit,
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
                var prevPickedAnime by remember(session.item.id, subRoute) {
                    mutableStateOf<DanmakuCandidateAnime?>(null)
                }
                val pickerScrollState = rememberScrollState()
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
                LaunchedEffect(pickedAnime) {
                    if (pickedAnime != prevPickedAnime) {
                        prevPickedAnime = pickedAnime
                        pickerScrollState.scrollTo(0)
                        if (profile.isTv) {
                            requestFocusAfterAttach(firstContentFocus)
                        }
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

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val activeAnime = pickedAnime
                    if (activeAnime == null) {
                        // 搜索输入行（两段式 TV 输入框 + 搜索按钮）
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BentoDanmakuSearchField(
                                value = queryInput,
                                onValueChange = { queryInput = it },
                                onSubmit = triggerSearch,
                                focusRequester = firstContentFocus,
                                onMoveUp = focusTab,
                                modifier = Modifier.weight(1f),
                            )
                            BentoTileContainer(
                                active = false,
                                onMoveUp = focusTab,
                                onClick = triggerSearch,
                                modifier = Modifier.height(42.dp),
                            ) { _ ->
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .padding(horizontal = 12.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = if (controller.danmakuSearchLoading) "…" else "搜索",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = CineArkGoldLight,
                                    )
                                }
                            }
                        }

                        // 快捷大步偏移 + 自动重搜行
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            BentoMiniPillButton(
                                label = "-5s",
                                onClick = { controller.adjustDanmakuOffsetMs(-DANMAKU_OFFSET_COARSE_STEP_MS) },
                                modifier = Modifier.weight(1f),
                            )
                            BentoMiniPillButton(
                                label = if (controller.danmakuOffsetMs == 0L) "0.0s" else formatDanmakuOffsetShort(controller.danmakuOffsetMs),
                                highlighted = controller.danmakuOffsetMs != 0L,
                                onClick = { controller.setDanmakuOffsetMs(0L) },
                                modifier = Modifier.weight(1f),
                            )
                            BentoMiniPillButton(
                                label = "+5s",
                                onClick = { controller.adjustDanmakuOffsetMs(+DANMAKU_OFFSET_COARSE_STEP_MS) },
                                modifier = Modifier.weight(1f),
                            )
                            BentoMiniPillButton(
                                label = "自动重搜",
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
                                            app.cineark.tv.feature.server.ItemType.MOVIE -> true
                                            app.cineark.tv.feature.server.ItemType.EPISODE -> false
                                            else -> null
                                        },
                                        originalTitle = session.danmakuOriginalTitle
                                            ?: session.item.originalTitle?.takeIf { session.item.type == app.cineark.tv.feature.server.ItemType.MOVIE },
                                        seasonName = session.danmakuSeasonName ?: session.item.seasonName,
                                    )
                                    onSubRouteChange(null)
                                },
                                modifier = Modifier.weight(1.25f),
                            )
                        }

                        // 候选作品列表
                        when {
                            isLocalOnly -> Text(
                                text = "当前仅开启本地弹幕，请在设置中启用在线弹幕源",
                                style = MaterialTheme.typography.labelSmall,
                                color = CineArkWarning,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                            )
                            controller.danmakuSearchLoading -> Text(
                                text = "正在搜索「$queryInput」…",
                                style = MaterialTheme.typography.labelSmall,
                                color = CineArkInfoSoft,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                            )
                            controller.danmakuCandidates.isEmpty() -> Text(
                                text = controller.danmakuSearchError ?: "输入片名后按确定搜索",
                                style = MaterialTheme.typography.labelSmall,
                                color = ArkTextSecondary,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                            )
                            else -> Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 190.dp)
                                    .verticalScroll(pickerScrollState)
                                    .padding(vertical = 2.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                controller.danmakuCandidates.forEach { anime ->
                                    val isCurrent = anime.animeTitle == dmState.matchedTitle
                                    BentoListCard(
                                        title = anime.animeTitle,
                                        subtitle = "${anime.sourceLabel} · 共 ${anime.episodes.size} 集",
                                        badges = listOfNotNull(anime.typeLabel),
                                        badgeRight = if (anime.episodes.size <= 1) "直选" else "选集",
                                        selected = isCurrent,
                                        useSapphireActive = isCurrent,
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
                        }

                        BentoBackTile(
                            label = if (!profile.isTv) "返回" else "← 返回弹幕",
                            onClick = { onSubRouteChange(null) },
                        )
                    } else {
                        // 阶段 B：选定作品后选择具体集数
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(BentoCardShape14)
                                .background(CineArkBg.copy(alpha = 0.20f))
                                .border(1.dp, CineArkGlassBorder, BentoCardShape14)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = activeAnime.animeTitle,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${activeAnime.sourceLabel} · 共 ${activeAnime.episodes.size} 集 · 请选择对应集数",
                                style = MaterialTheme.typography.labelSmall,
                                color = CineArkInfoSoft,
                                maxLines = 1,
                            )
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 220.dp)
                                .verticalScroll(pickerScrollState)
                                .padding(vertical = 2.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            activeAnime.episodes.forEachIndexed { idx, ep ->
                                val isCurrentEp = activeAnime.animeTitle == dmState.matchedTitle &&
                                    ep.episodeTitle == dmState.matchedEpisodeTitle
                                val isHintEp = ep.episodeNumber == epNum
                                BentoListCard(
                                    title = ep.episodeTitle,
                                    badgeRight = when {
                                        isCurrentEp -> "当前"
                                        isHintEp -> "本集"
                                        else -> null
                                    },
                                    selected = isCurrentEp,
                                    useSapphireActive = isCurrentEp,
                                    focusRequester = if (idx == 0) firstContentFocus else null,
                                    onMoveUp = if (idx == 0) focusTab else null,
                                    onMoveLeft = { pickedAnime = null },
                                    onClick = {
                                        controller.selectDanmakuCandidateEpisode(activeAnime, ep, durMs)
                                        pickedAnime = null
                                        onSubRouteChange(null)
                                    },
                                )
                            }
                        }

                        BentoBackTile(
                            label = if (!profile.isTv) "返回作品列表" else "← 返回作品列表",
                            onClick = { pickedAnime = null },
                        )
                    }
                }

}

@Composable
internal fun BentoPlaybackSubPanel(
    subRoute: PlaybackSubPanel,
    session: PlayerSession,
    controller: PlayerController,
    currentSpeed: Float,
    profile: app.cineark.tv.core.ui.adaptive.ArkUiProfile,
    openedDirectlyToSub: Boolean,
    firstContentFocus: FocusRequester,
    listScrollState: androidx.compose.foundation.ScrollState,
    focusTab: () -> Unit,
    livePosMs: Long,
    liveDurMs: Long,
    onSpeedChanged: (Float) -> Unit,
    onSwitchVersion: (MediaVersion) -> Unit,
    onMarkIntroStart: (Long, Long) -> Unit,
    onMarkIntroEnd: (Long, Long) -> Unit,
    onMarkOutroStart: (Long, Long) -> Unit,
    onClearIntroMark: (Long) -> Unit,
    onSeekChapter: (DisplayChapter) -> Unit = {},
    onSubRouteChange: (PlaybackSubPanel?) -> Unit,
    onClosePanel: () -> Unit,
) {
    when (subRoute) {
            PlaybackSubPanel.SPEED -> {
                val selectedSpeedIdx = SPEED_OPTIONS.indices.minByOrNull { abs(SPEED_OPTIONS[it] - currentSpeed) } ?: 2
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SPEED_OPTION_ROWS.forEachIndexed { rowIdx, pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            pair.forEachIndexed { colIdx, sp ->
                                val flatIdx = rowIdx * 2 + colIdx
                                val isSel = abs(currentSpeed - sp) < 0.02f
                                BentoTileContainer(
                                    active = isSel,
                                    focusRequester = if (flatIdx == selectedSpeedIdx) firstContentFocus else null,
                                    onMoveUp = if (rowIdx == 0) focusTab else null,
                                    onMoveLeft = if (colIdx == 0) {
                                        if (openedDirectlyToSub) onClosePanel else {
                                            { onSubRouteChange(null) }
                                        }
                                    } else null,
                                    onClick = {
                                        controller.setPlaybackSpeed(sp)
                                        onSpeedChanged(sp)
                                        if (openedDirectlyToSub) onClosePanel() else onSubRouteChange(null)
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp),
                                ) { _ ->
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(horizontal = 12.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = formatSpeedLabel(sp),
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                            color = Color.White,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    BentoBackTile(
                        label = if (!profile.isTv) "返回" else if (openedDirectlyToSub) "← 返回控制栏" else "← 返回设置",
                        onClick = { if (openedDirectlyToSub) onClosePanel() else onSubRouteChange(null) },
                    )
                }
            }

            PlaybackSubPanel.VERSION -> {
                val versions = session.item.mediaVersions
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .verticalScroll(listScrollState)
                            .padding(vertical = 3.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val titleHints = listOfNotNull(session.item.seriesName, session.item.name, session.item.originalTitle)
                        versions.forEachIndexed { pos, ver ->
                            val cleanTitle = stripVersionTitlePrefix(ver.name, titleHints, session.item.year)
                                .ifBlank { ver.name.ifBlank { "默认版本" } }
                            val bitrateStr = ver.bitrate?.let { "%.1f Mbps".format(it / 1_000_000.0) }
                            val specExtra = bitrateStr ?: ver.videoCodec?.trim()?.takeIf { it.isNotEmpty() }
                            val rangeLabel = formatDynamicRangeLabel(ver.videoRange, ver.dvProfile)
                            val meta = listOfNotNull(
                                ver.resolution,
                                rangeLabel,
                                ver.audioSummary,
                                specExtra,
                            ).joinToString(" · ")
                            val trailingSpec = listOfNotNull(ver.audioSummary, specExtra)
                                .joinToString(" · ")
                                .takeIf { it.isNotBlank() }
                            val isCurrent = ver.id == session.activeVersionId ||
                                (session.activeVersionId == null && ver.id == versions.firstOrNull()?.id)
                            BentoListCard(
                                title = cleanTitle,
                                subtitle = meta.ifBlank { null },
                                badgeRight = if (isCurrent) "当前" else null,
                                selected = isCurrent,
                                useSapphireActive = isCurrent,
                                focusRequester = if (pos == 0) firstContentFocus else null,
                                onMoveUp = if (pos == 0) focusTab else null,
                                onMoveLeft = { if (openedDirectlyToSub) onClosePanel() else onSubRouteChange(null) },
                                subtitleContent = if (meta.isNotBlank()) {
                                    {
                                        DynamicRangeSpecRow(
                                            leadingText = ver.resolution,
                                            videoRange = ver.videoRange,
                                            dvProfile = ver.dvProfile,
                                            trailingText = trailingSpec,
                                            textStyle = MaterialTheme.typography.labelSmall,
                                            textColor = ArkTextSecondary,
                                            onLightSurface = false,
                                            chipFontSize = 10.5.sp,
                                        )
                                    }
                                } else null,
                                onClick = { if (!isCurrent) onSwitchVersion(ver) },
                            )
                        }
                    }
                    BentoBackTile(
                        label = if (!profile.isTv) "返回" else if (openedDirectlyToSub) "← 返回控制栏" else "← 返回设置",
                        onClick = { if (openedDirectlyToSub) onClosePanel() else onSubRouteChange(null) },
                    )
                }
            }

            PlaybackSubPanel.CHAPTERS -> {
                val chapters = remember(session.item.chapters, liveDurMs) {
                    buildDisplayChapters(session.item.chapters, liveDurMs)
                }
                val activeIdx = resolveActiveChapterIndex(chapters, livePosMs)
                val initialFocusIdx = remember(subRoute, session.item.id, chapters.size) {
                    activeIdx.coerceIn(0, (chapters.size - 1).coerceAtLeast(0))
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .verticalScroll(listScrollState)
                            .padding(vertical = 3.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        chapters.forEachIndexed { pos, ch ->
                            val isCurrent = pos == activeIdx
                            val timeSpan = buildString {
                                append(formatChapterTimestamp(ch.startMs))
                                ch.endMs?.let {
                                    append(" – ")
                                    append(formatChapterTimestamp(it))
                                }
                            }
                            BentoListCard(
                                title = "${ch.index + 1}. ${ch.title}",
                                subtitle = timeSpan,
                                badges = listOfNotNull(ch.markerBadge),
                                badgeRight = if (isCurrent) "当前" else formatChapterTimestamp(ch.startMs),
                                selected = isCurrent,
                                useSapphireActive = isCurrent,
                                focusRequester = if (pos == initialFocusIdx) firstContentFocus else null,
                                onMoveUp = if (pos == 0) focusTab else null,
                                onMoveLeft = { if (openedDirectlyToSub) onClosePanel() else onSubRouteChange(null) },
                                onClick = {
                                    controller.player?.seekTo(ch.startMs)
                                    onSeekChapter(ch)
                                },
                            )
                        }
                    }
                    BentoBackTile(
                        label = if (!profile.isTv) "返回" else if (openedDirectlyToSub) "← 返回控制栏" else "← 返回设置",
                        onClick = { if (openedDirectlyToSub) onClosePanel() else onSubRouteChange(null) },
                    )
                }
            }

            PlaybackSubPanel.INTRO_MARKS -> {
                val segs = controller.introSegments
                val opSeg = segs.firstOrNull { it.kind == IntroKind.OP }
                val edSeg = segs.firstOrNull { it.kind == IntroKind.ED }
                val scopeTag = if (session.item.seriesId != null) "本季" else "本片"
                val hasManual = segs.any { it.source.equals("manual", true) }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(BentoCardShape14)
                            .background(CineArkBg.copy(alpha = 0.18f))
                            .border(1.dp, CineArkGlassBorder, BentoCardShape14)
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = if (opSeg != null) "片头 ${fmtMs(opSeg.startMs)}–${fmtMs(opSeg.endMs)} · ${introSourceDisplayName(opSeg.source)}" else "片头：未识别",
                            style = MaterialTheme.typography.labelSmall,
                            color = CineArkInfoSoft,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = if (edSeg != null) "片尾 ${fmtMs(edSeg.startMs)}–${fmtMs(edSeg.endMs)} · ${introSourceDisplayName(edSeg.source)}" else "片尾：未识别",
                            style = MaterialTheme.typography.labelSmall,
                            color = CineArkWarningSoft,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BentoActionValueTile(
                            title = "片头起点",
                            value = fmtMs(livePosMs),
                            accent = Color.White,
                            focusRequester = firstContentFocus,
                            onMoveUp = focusTab,
                            onClick = { onMarkIntroStart(livePosMs, liveDurMs) },
                            modifier = Modifier.weight(1f),
                        )
                        BentoActionValueTile(
                            title = "片头结束",
                            value = fmtMs(livePosMs),
                            accent = CineArkPrimary,
                            onMoveUp = focusTab,
                            onClick = { onMarkIntroEnd(livePosMs, liveDurMs) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BentoActionValueTile(
                            title = "片尾开始",
                            value = fmtMs(livePosMs),
                            accent = CineArkWarning,
                            onClick = { onMarkOutroStart(livePosMs, liveDurMs) },
                            modifier = Modifier.weight(1f),
                        )
                        BentoActionValueTile(
                            title = if (hasManual) "清除${scopeTag}标记" else "恢复自动识别",
                            value = if (hasManual) "点击清除" else "无手动标记",
                            accent = if (hasManual) CineArkErrorSoft else CineArkOnDark.copy(alpha = 0.52f),
                            onClick = { if (hasManual) onClearIntroMark(liveDurMs) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    BentoBackTile(
                        label = if (!profile.isTv) "返回" else "← 返回设置",
                        onClick = { onSubRouteChange(null) },
                    )
                }
            }


        else -> Unit
    }
}
