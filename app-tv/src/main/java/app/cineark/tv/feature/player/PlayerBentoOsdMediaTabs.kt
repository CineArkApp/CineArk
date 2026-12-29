package app.cineark.tv.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveShouldShowIecPassthrough
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkOnDark
import app.cineark.tv.core.ui.theme.CineArkSuccessSoft
import app.cineark.tv.core.ui.theme.CineArkWarning
import app.cineark.tv.core.settings.AudioOutputMode

@Composable
internal fun BentoDanmakuRootTab(
    dmState: DanmakuLoadState,
    danmakuOn: Boolean,
    controller: PlayerController,
    settings: AppSettingsStore.Settings,
    settingsStore: AppSettingsStore?,
    firstContentFocus: FocusRequester,
    pickerFocus: FocusRequester,
    focusTab: () -> Unit,
    onOpenPicker: () -> Unit,
) {
    val (dmSub, dmWarn) = formatDanmakuTileStatus(dmState.loading, dmState.count, dmState.message)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            BentoTileContainer(
                active = danmakuOn,
                focusRequester = firstContentFocus,
                onMoveUp = focusTab,
                onClick = {
                    controller.setDanmakuEnabled(!danmakuOn)
                    settingsStore?.setDanmakuEnabled(!danmakuOn)
                },
                modifier = Modifier
                    .weight(1f)
                    .height(82.dp),
            ) { focused ->
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ChatBubbleOutline,
                        contentDescription = null,
                        tint = if (danmakuOn || focused) Color.White else CineArkOnDark.copy(alpha = 0.76f),
                        modifier = Modifier.size(20.dp),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = "弹幕",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1,
                        )
                        Text(
                            text = if (danmakuOn) "已开启" else "已关闭",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (danmakuOn) CineArkGoldLight else ArkTextSecondary,
                            maxLines = 1,
                        )
                    }
                }
            }

            BentoTileContainer(
                active = false,
                focusRequester = pickerFocus,
                onMoveUp = focusTab,
                onClick = onOpenPicker,
                modifier = Modifier
                    .weight(1f)
                    .height(82.dp),
            ) { _ ->
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = CineArkGoldLight,
                        modifier = Modifier.size(20.dp),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = if (dmState.loading) "搜索中…" else "搜片 / 选集",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1,
                        )
                        Text(
                            text = dmSub,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (dmWarn) CineArkWarning else CineArkSuccessSoft,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        BentoOffsetStepperTile(
            offsetMs = controller.danmakuOffsetMs,
            onAdjust = { delta -> controller.adjustDanmakuOffsetMs(delta) },
            onReset = { controller.setDanmakuOffsetMs(0L) },
        )

        BentoOpacitySliderTile(
            opacity = settings.danmakuOpacity,
            onAdjust = { next ->
                settingsStore?.setDanmakuOpacity(next)
                controller.applyDanmakuStyle(next, settings.danmakuFontSize, settings.danmakuSpeed, settings.danmakuArea)
            },
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val sizeIdx = resolveBentoStepIndex(BENTO_DM_FONT_STEPS, settings.danmakuFontSize, 1)
            BentoCompactValueTile(
                title = "字号",
                value = settings.danmakuFontSize,
                stepTotal = BENTO_DM_FONT_STEPS.size,
                stepIndex = sizeIdx,
                onStep = { dir ->
                    val next = BENTO_DM_FONT_STEPS[(sizeIdx + dir + BENTO_DM_FONT_STEPS.size) % BENTO_DM_FONT_STEPS.size]
                    settingsStore?.setDanmakuFontSize(next)
                    controller.applyDanmakuStyle(settings.danmakuOpacity, next, settings.danmakuSpeed, settings.danmakuArea)
                },
                modifier = Modifier.weight(1f),
            )

            val speedIdx = resolveBentoStepIndex(BENTO_DM_SPEED_STEPS, settings.danmakuSpeed, 1)
            BentoCompactValueTile(
                title = "速度",
                value = settings.danmakuSpeed,
                stepTotal = BENTO_DM_SPEED_STEPS.size,
                stepIndex = speedIdx,
                onStep = { dir ->
                    val next = BENTO_DM_SPEED_STEPS[(speedIdx + dir + BENTO_DM_SPEED_STEPS.size) % BENTO_DM_SPEED_STEPS.size]
                    settingsStore?.setDanmakuSpeed(next)
                    controller.applyDanmakuStyle(settings.danmakuOpacity, settings.danmakuFontSize, next, settings.danmakuArea)
                },
                modifier = Modifier.weight(1f),
            )

            val areaIdx = resolveBentoStepIndex(BENTO_DM_AREA_STEPS, settings.danmakuArea, 3)
            BentoCompactValueTile(
                title = "区域",
                value = danmakuAreaShortLabel(settings.danmakuArea),
                stepTotal = BENTO_DM_AREA_STEPS.size,
                stepIndex = areaIdx,
                leadingIcon = {
                    BentoMiniTvAreaIcon(
                        fillFraction = danmakuAreaFillFraction(settings.danmakuArea),
                        tint = Color.White,
                    )
                },
                onStep = { dir ->
                    val next = BENTO_DM_AREA_STEPS[(areaIdx + dir + BENTO_DM_AREA_STEPS.size) % BENTO_DM_AREA_STEPS.size]
                    settingsStore?.setDanmakuArea(next)
                    controller.applyDanmakuStyle(settings.danmakuOpacity, settings.danmakuFontSize, settings.danmakuSpeed, next)
                },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
internal fun BentoSubtitleTab(
    subTracks: List<Pair<Int, String>>,
    selectedSub: Int?,
    controller: PlayerController,
    settings: AppSettingsStore.Settings,
    settingsStore: AppSettingsStore?,
    listScrollState: ScrollState,
    firstContentFocus: FocusRequester,
    focusTab: () -> Unit,
    onClosePanel: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val subIdx = resolveBentoStepIndex(BENTO_SUB_SIZE_STEPS, settings.subtitleSize, 1)
        BentoSegmentedOptionTile(
            label = "字号",
            options = BENTO_SUB_SIZE_STEPS,
            selectedIndex = subIdx,
            optionFontSize = 12,
            fixedLabelWidth = true,
            focusRequester = firstContentFocus,
            onMoveUp = focusTab,
            onMoveLeft = null,
            onSelectIndex = { nextIdx ->
                val next = BENTO_SUB_SIZE_STEPS[nextIdx]
                settingsStore?.setSubtitleSize(next)
                controller.setAssFontScaleForLabel(next)
            },
        )

        BentoSubtitleOffsetTile(
            offsetMs = controller.subtitleOffsetMs,
            onAdjust = { delta -> controller.adjustSubtitleOffsetMs(delta) },
            onReset = { controller.setSubtitleOffsetMs(0L) },
            onMoveLeft = null,
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 216.dp)
                .verticalScroll(listScrollState)
                .padding(vertical = 3.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            BentoListCard(
                title = "关闭字幕",
                selected = selectedSub == null,
                onMoveLeft = onClosePanel,
                onClick = {
                    controller.disableSubtitles()
                    settingsStore?.setSubtitleEnabled(false)
                },
            )
            subTracks.forEach { (idx, label) ->
                val (cleanTitle, badges) = parseSubtitleTrackDisplay(label)
                BentoListCard(
                    title = cleanTitle,
                    badges = badges,
                    selected = selectedSub == idx,
                    onMoveLeft = onClosePanel,
                    onClick = {
                        controller.selectSubtitleTrack(idx)
                        settingsStore?.setSubtitleEnabled(true)
                    },
                )
            }
        }
    }
}

@Composable
private fun BentoSubtitleOffsetTile(
    offsetMs: Long,
    onAdjust: (Long) -> Unit,
    onReset: () -> Unit,
    onMoveLeft: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "时间偏移",
                style = MaterialTheme.typography.bodyMedium,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = CineArkOnDark.copy(alpha = 0.88f),
            )
            Text(
                text = formatSubtitleOffsetLabel(offsetMs),
                style = MaterialTheme.typography.labelMedium,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (offsetMs == 0L) ArkTextSecondary else CineArkGoldLight,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val steps = listOf(
                "-0.5s" to { onAdjust(-SUBTITLE_OFFSET_COARSE_STEP_MS) },
                "-0.1s" to { onAdjust(-SUBTITLE_OFFSET_MICRO_STEP_MS) },
                "归零" to onReset,
                "+0.1s" to { onAdjust(+SUBTITLE_OFFSET_MICRO_STEP_MS) },
                "+0.5s" to { onAdjust(+SUBTITLE_OFFSET_COARSE_STEP_MS) },
            )
            steps.forEachIndexed { idx, (label, action) ->
                val isResetActive = label == "归零" && offsetMs != 0L
                BentoTileContainer(
                    active = isResetActive,
                    onMoveLeft = if (idx == 0) onMoveLeft else null,
                    onClick = action,
                    modifier = Modifier
                        .weight(1f)
                        .height(34.dp),
                ) { focused ->
                    Box(
                        modifier = Modifier.fillMaxHeight().fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            fontSize = 11.5.sp,
                            fontWeight = if (isResetActive || focused) FontWeight.Bold else FontWeight.SemiBold,
                            color = when {
                                focused -> Color.White
                                isResetActive -> CineArkGoldLight
                                else -> Color.White
                            },
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun BentoAudioTab(
    audioTracks: List<Pair<Int, String>>,
    selectedAud: Int?,
    controller: PlayerController,
    settings: AppSettingsStore.Settings,
    settingsStore: AppSettingsStore?,
    listScrollState: ScrollState,
    firstContentFocus: FocusRequester,
    focusTab: () -> Unit,
    onClosePanel: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val showIec = true
        val audioModes = AudioOutputMode.entriesForPlatform(isTv = showIec)
        val effectiveMode = AudioOutputMode.effectiveForPlatform(settings.audioOutputModeEnum, isTv = showIec)
        val modeIdx = audioModes.indexOf(effectiveMode).coerceAtLeast(0)
        BentoSegmentedOptionTile(
            label = "输出",
            options = audioModes.map { it.shortLabelFor(isTv = showIec) },
            selectedIndex = modeIdx,
            optionFontSize = 11,
            fixedLabelWidth = true,
            focusRequester = firstContentFocus,
            onMoveUp = focusTab,
            onMoveLeft = null,
            onSelectIndex = { nextIdx ->
                val next = audioModes[nextIdx]
                settingsStore?.setAudioOutputMode(next)
                controller.setAudioOutputMode(next)
            },
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 260.dp)
                .verticalScroll(listScrollState)
                .padding(vertical = 3.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (audioTracks.isEmpty()) {
                BentoListCard(
                    title = "无可用音轨",
                    selected = false,
                    onMoveLeft = onClosePanel,
                    onClick = onClosePanel,
                )
            } else {
                audioTracks.forEach { (idx, label) ->
                    val isSel = selectedAud == idx
                    BentoListCard(
                        title = label,
                        subtitle = if (isSel) "当前音轨" else null,
                        badgeRight = if (isSel) "当前" else null,
                        selected = isSel,
                        useSapphireActive = isSel,
                        onMoveLeft = onClosePanel,
                        onClick = { controller.selectAudioTrack(idx) },
                    )
                }
            }
        }
    }
}

@Composable
internal fun BentoSegmentedOptionTile(
    label: String,
    options: List<String>,
    selectedIndex: Int,
    optionFontSize: Int,
    fixedLabelWidth: Boolean,
    focusRequester: FocusRequester? = null,
    onMoveUp: (() -> Unit)? = null,
    onMoveLeft: (() -> Unit)?,
    onSelectIndex: (Int) -> Unit,
) {
    BentoTileContainer(
        active = false,
        focusRequester = focusRequester,
        onMoveUp = onMoveUp,
        onMoveLeft = onMoveLeft,
        onKeyEvent = { event ->
            when (event.key) {
                Key.DirectionLeft -> {
                    onSelectIndex((selectedIndex - 1).coerceAtLeast(0))
                    true
                }
                Key.DirectionRight -> {
                    onSelectIndex((selectedIndex + 1).coerceAtMost(options.lastIndex))
                    true
                }
                else -> false
            }
        },
        onClick = { onSelectIndex((selectedIndex + 1) % options.size) },
        modifier = Modifier.fillMaxWidth(),
    ) { _ ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = CineArkGoldLight,
                maxLines = 1,
                softWrap = false,
                modifier = if (fixedLabelWidth) Modifier.width(34.dp) else Modifier,
            )
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(CineArkBg.copy(alpha = 0.25f))
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                options.forEachIndexed { idx, step ->
                    val active = idx == selectedIndex
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (active) ArkFocusBg else Color.Transparent)
                            .focusProperties { canFocus = false }
                            .clickable { onSelectIndex(idx) }
                            .padding(vertical = 5.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = step,
                            fontSize = optionFontSize.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            color = if (active) ArkFocusText else CineArkOnDark.copy(alpha = 0.72f),
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}
