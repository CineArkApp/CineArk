package app.cineark.tv.feature.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.VideoSettings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkInfoSoft
import app.cineark.tv.core.ui.theme.CineArkSuccessSoft
import app.cineark.tv.core.settings.DolbyVisionCompatMode
import app.cineark.tv.core.model.isDolbyVisionRange
import app.cineark.tv.core.model.normalizeDvProfile
import app.cineark.tv.feature.state.PlayerSession

@Composable
internal fun BentoPlaybackRootTab(
    session: PlayerSession,
    controller: PlayerController,
    settings: AppSettingsStore.Settings,
    settingsStore: AppSettingsStore?,
    currentSpeed: Float,
    aspectMode: PlayerAspectMode,
    showInfoHud: Boolean,
    livePosMs: Long = 0L,
    liveDurMs: Long = 0L,
    firstContentFocus: FocusRequester,
    versionRowFocus: FocusRequester,
    chaptersRowFocus: FocusRequester,
    introMarksRowFocus: FocusRequester,
    focusTab: () -> Unit,
    onAspectModeChange: (PlayerAspectMode) -> Unit,
    onToggleInfoHud: () -> Unit,
    onSubRouteChange: (PlaybackSubPanel?) -> Unit,
    onClosePanel: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BentoTileContainer(
                active = false,
                focusRequester = firstContentFocus,
                onMoveUp = focusTab,
                onClick = { onSubRouteChange(PlaybackSubPanel.SPEED) },
                modifier = Modifier
                    .weight(1f)
                    .height(74.dp),
            ) { _ ->
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .padding(horizontal = 13.dp, vertical = 11.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Icon(Icons.Rounded.Speed, null, tint = CineArkGoldLight, modifier = Modifier.size(18.dp))
                    Column {
                        Text("倍速", style = MaterialTheme.typography.labelSmall, color = ArkTextSecondary)
                        Text(
                            text = formatSpeedLabel(currentSpeed),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                        )
                    }
                }
            }

            BentoTileContainer(
                active = false,
                onMoveUp = focusTab,
                onClick = { onAspectModeChange(aspectMode.next()) },
                modifier = Modifier
                    .weight(1f)
                    .height(74.dp),
            ) { _ ->
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .padding(horizontal = 13.dp, vertical = 11.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Icon(Icons.Rounded.AspectRatio, null, tint = CineArkGoldLight, modifier = Modifier.size(18.dp))
                    Column {
                        Text("画幅", style = MaterialTheme.typography.labelSmall, color = ArkTextSecondary)
                        Text(aspectMode.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = Color.White)
                    }
                }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (session.item.mediaVersions.size > 1) {
                BentoTileContainer(
                    active = false,
                    focusRequester = versionRowFocus,
                    onMoveLeft = onClosePanel,
                    onClick = { onSubRouteChange(PlaybackSubPanel.VERSION) },
                    modifier = Modifier
                        .weight(1f)
                        .height(74.dp),
                ) { _ ->
                    Column(
                        modifier = Modifier
                            .fillMaxHeight()
                            .padding(horizontal = 13.dp, vertical = 11.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Icon(Icons.Rounded.VideoSettings, null, tint = CineArkGoldLight, modifier = Modifier.size(18.dp))
                        Column {
                            Text("视频版本", style = MaterialTheme.typography.labelSmall, color = ArkTextSecondary)
                            Text("共 ${session.item.mediaVersions.size} 版", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = CineArkInfoSoft)
                        }
                    }
                }
            }

            BentoTileContainer(
                active = showInfoHud,
                onMoveLeft = if (session.item.mediaVersions.size <= 1) onClosePanel else null,
                onClick = onToggleInfoHud,
                modifier = Modifier
                    .weight(1f)
                    .height(74.dp),
            ) { _ ->
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .padding(horizontal = 13.dp, vertical = 11.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Icon(Icons.Rounded.Info, null, tint = if (showInfoHud) Color.White else CineArkGoldLight, modifier = Modifier.size(18.dp))
                    Column {
                        Text("播放信息", style = MaterialTheme.typography.labelSmall, color = ArkTextSecondary)
                        Text(if (showInfoHud) "已开启" else "已关闭", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = Color.White)
                    }
                }
            }
        }

        val hasVersions = session.item.mediaVersions.isNotEmpty()
        val activeVer = remember(session.item.mediaVersions, session.activeVersionId) {
            session.activeVersionId?.let { id -> session.item.mediaVersions.firstOrNull { it.id == id } }
                ?: session.item.mediaVersions.firstOrNull()
        }
        val verDvProfile = normalizeDvProfile(if (hasVersions) activeVer?.dvProfile else session.item.dvProfile)
        val verRange = if (hasVersions) activeVer?.videoRange else session.item.videoRange
        val isCurrentVideoDv = verDvProfile != null ||
            isDolbyVisionRange(verRange) ||
            normalizeDvProfile(controller.mediaStats.dvProfile) != null ||
            isDolbyVisionCodecLabel(controller.mediaStats.videoCodec)
        if (isCurrentVideoDv) {
            val dvModes = DolbyVisionCompatMode.entries
            val dvIdx = dvModes.indexOf(settings.dvCompatModeEnum).coerceAtLeast(0)
            BentoSegmentedOptionTile(
                label = "杜比 P7",
                options = dvModes.map { it.shortLabel },
                selectedIndex = dvIdx,
                optionFontSize = 11,
                fixedLabelWidth = false,
                onMoveLeft = onClosePanel,
                onSelectIndex = { nextIdx ->
                    val next = dvModes[nextIdx]
                    settingsStore?.setDvCompatMode(next)
                    controller.setDvCompatMode(next)
                },
            )
        }

        val displayChapters = remember(session.item.chapters, liveDurMs) {
            buildDisplayChapters(session.item.chapters, liveDurMs)
        }
        if (hasNavigableChapters(session.item.chapters) && displayChapters.isNotEmpty()) {
            val activeChapterIdx = resolveActiveChapterIndex(displayChapters, livePosMs)
            val chapterBrief = displayChapters.getOrNull(activeChapterIdx)?.title
                ?.let { "${activeChapterIdx + 1}/${displayChapters.size} · $it" }
                ?: "共 ${displayChapters.size} 章"
            BentoTileContainer(
                active = false,
                focusRequester = chaptersRowFocus,
                onMoveLeft = onClosePanel,
                onClick = { onSubRouteChange(PlaybackSubPanel.CHAPTERS) },
                modifier = Modifier.fillMaxWidth(),
            ) { _ ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Rounded.Bookmarks, null, tint = CineArkGoldLight, modifier = Modifier.size(18.dp))
                    Text(
                        text = "章节列表",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = Color.White,
                    )
                    Text(
                        text = chapterBrief,
                        style = MaterialTheme.typography.labelSmall,
                        color = CineArkInfoSoft,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        textAlign = androidx.compose.ui.text.style.TextAlign.End,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = ArkTextSecondary, modifier = Modifier.size(18.dp))
                }
            }
        }

        BentoTileContainer(
            active = false,
            focusRequester = introMarksRowFocus,
            onMoveLeft = onClosePanel,
            onClick = { onSubRouteChange(PlaybackSubPanel.INTRO_MARKS) },
            modifier = Modifier.fillMaxWidth(),
        ) { _ ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Rounded.Bookmarks, null, tint = CineArkSuccessSoft, modifier = Modifier.size(18.dp))
                Text(
                    text = "片头片尾标记",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = Color.White,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = formatIntroStatusBrief(controller.introSegments),
                    style = MaterialTheme.typography.labelSmall,
                    color = CineArkSuccessSoft,
                )
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = ArkTextSecondary, modifier = Modifier.size(18.dp))
            }
        }
    }
}
