package app.cineark.tv.feature.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import app.cineark.tv.core.ui.theme.TrackedFocusRequester
import app.cineark.tv.core.ui.theme.trackFocusAttachment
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
    firstContentFocus: TrackedFocusRequester,
    versionRowFocus: TrackedFocusRequester,
    introMarksRowFocus: TrackedFocusRequester,
    focusTab: () -> Unit,
    onAspectModeChange: (PlayerAspectMode) -> Unit,
    onToggleInfoHud: () -> Unit,
    onSubRouteChange: (PlaybackSubPanel?) -> Unit,
    onClosePanel: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BentoHorizontalMetricTile(
                icon = Icons.Rounded.Speed,
                title = "倍速",
                value = formatSpeedLabel(currentSpeed),
                focusRequester = firstContentFocus.requester,
                onMoveUp = focusTab,
                onClick = { onSubRouteChange(PlaybackSubPanel.SPEED) },
                modifier = Modifier
                    .weight(1f)
                    .trackFocusAttachment(firstContentFocus.attachment),
            )

            BentoHorizontalMetricTile(
                icon = Icons.Rounded.AspectRatio,
                title = "画幅",
                value = aspectMode.label,
                onMoveUp = focusTab,
                onClick = { onAspectModeChange(aspectMode.next()) },
                modifier = Modifier.weight(1f),
            )
        }

        if (session.item.mediaVersions.size > 1) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BentoHorizontalMetricTile(
                    icon = Icons.Rounded.VideoSettings,
                    title = "片源",
                    value = "共 ${session.item.mediaVersions.size} 个",
                    valueColor = CineArkInfoSoft,
                    focusRequester = versionRowFocus.requester,
                    onMoveLeft = onClosePanel,
                    onClick = { onSubRouteChange(PlaybackSubPanel.VERSION) },
                    modifier = Modifier
                        .weight(1f)
                        .trackFocusAttachment(versionRowFocus.attachment),
                )

                BentoHorizontalMetricTile(
                    icon = Icons.Rounded.Info,
                    title = "播放信息",
                    value = if (showInfoHud) "已开启" else "已关闭",
                    active = showInfoHud,
                    iconTint = if (showInfoHud) CineArkGoldLight else ArkTextSecondary,
                    valueColor = if (showInfoHud) CineArkGoldLight else Color.White,
                    onClick = onToggleInfoHud,
                    modifier = Modifier.weight(1f),
                )
            }
        } else {
            BentoTileContainer(
                active = showInfoHud,
                onMoveLeft = onClosePanel,
                onClick = onToggleInfoHud,
                modifier = Modifier.fillMaxWidth(),
            ) { _ ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        Icons.Rounded.Info,
                        null,
                        tint = if (showInfoHud) CineArkGoldLight else ArkTextSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "播放信息",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = Color.White,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = if (showInfoHud) "已开启" else "已关闭",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (showInfoHud) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (showInfoHud) CineArkGoldLight else ArkTextSecondary,
                    )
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

        val hasMarks = controller.introSegments.isNotEmpty()
        BentoTileContainer(
            active = false,
            focusRequester = introMarksRowFocus.requester,
            focusAttachment = introMarksRowFocus.attachment,
            onMoveLeft = onClosePanel,
            onClick = { onSubRouteChange(PlaybackSubPanel.INTRO_MARKS) },
            modifier = Modifier.fillMaxWidth(),
        ) { _ ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    Icons.Rounded.Bookmarks,
                    null,
                    tint = if (hasMarks) CineArkSuccessSoft else ArkTextSecondary,
                    modifier = Modifier.size(18.dp),
                )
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
                    color = if (hasMarks) CineArkSuccessSoft else ArkTextSecondary,
                )
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = ArkTextSecondary, modifier = Modifier.size(18.dp))
            }
        }
    }
}
