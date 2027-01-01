package app.cineark.tv.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import app.cineark.tv.core.ui.theme.FocusAttachmentCounter
import app.cineark.tv.core.ui.theme.TrackedFocusRequester
import app.cineark.tv.core.ui.theme.trackFocusAttachment
import app.cineark.tv.core.settings.AudioOutputMode

@Composable
internal fun BentoDanmakuRootTab(
    dmState: DanmakuLoadState,
    danmakuOn: Boolean,
    controller: PlayerController,
    settings: AppSettingsStore.Settings,
    settingsStore: AppSettingsStore?,
    firstContentFocus: TrackedFocusRequester,
    pickerFocus: TrackedFocusRequester,
    focusTab: () -> Unit,
    onOpenPicker: () -> Unit,
) {
    val (dmSub, dmWarn) = formatDanmakuTileStatus(dmState.loading, dmState.count, dmState.message)
    fun syncDanmakuStyle(
        opacity: Float = settings.danmakuOpacity,
        fontSize: String = settings.danmakuFontSize,
        speed: String = settings.danmakuSpeed,
        area: String = settings.danmakuArea,
        blockTop: Boolean = settings.danmakuBlockTop,
        blockBottom: Boolean = settings.danmakuBlockBottom,
        blockColor: Boolean = settings.danmakuBlockColor,
        density: String = settings.danmakuDensity,
    ) {
        controller.applyDanmakuStyle(
            opacity = opacity,
            fontSizeLabel = fontSize,
            speedLabel = speed,
            areaLabel = area,
            blockTop = blockTop,
            blockBottom = blockBottom,
            blockColor = blockColor,
            densityLabel = density,
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BentoHorizontalMetricTile(
                icon = Icons.Rounded.ChatBubbleOutline,
                title = "弹幕",
                value = if (danmakuOn) "已开启" else "已关闭",
                active = danmakuOn,
                iconTint = if (danmakuOn) CineArkGoldLight else CineArkOnDark.copy(alpha = 0.72f),
                valueColor = if (danmakuOn) CineArkGoldLight else ArkTextSecondary,
                titlePrimary = true,
                focusRequester = firstContentFocus.requester,
                onMoveUp = focusTab,
                onClick = {
                    controller.setDanmakuEnabled(!danmakuOn)
                    settingsStore?.setDanmakuEnabled(!danmakuOn)
                },
                modifier = Modifier
                    .weight(1f)
                    .trackFocusAttachment(firstContentFocus.attachment),
            )

            BentoHorizontalMetricTile(
                icon = Icons.Rounded.Search,
                title = if (dmState.loading) "搜索中…" else "搜片 / 选集",
                value = dmSub,
                iconTint = CineArkGoldLight,
                valueColor = if (dmWarn) CineArkWarning else CineArkSuccessSoft,
                titlePrimary = true,
                focusRequester = pickerFocus.requester,
                onMoveUp = focusTab,
                onClick = onOpenPicker,
                modifier = Modifier
                    .weight(1f)
                    .trackFocusAttachment(pickerFocus.attachment),
            )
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
                syncDanmakuStyle(opacity = next)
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
                    syncDanmakuStyle(fontSize = next)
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
                    syncDanmakuStyle(speed = next)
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
                    syncDanmakuStyle(area = next)
                },
                modifier = Modifier.weight(1f),
            )
        }

        val densityIdx = resolveBentoStepIndex(BENTO_DM_DENSITY_STEPS, settings.danmakuDensity, 1)
        BentoSegmentedOptionTile(
            label = "密度",
            options = BENTO_DM_DENSITY_STEPS,
            selectedIndex = densityIdx,
            optionFontSize = 12,
            fixedLabelWidth = true,
            onMoveLeft = null,
            onSelectIndex = { nextIdx ->
                val next = BENTO_DM_DENSITY_STEPS[nextIdx]
                settingsStore?.setDanmakuDensity(next)
                syncDanmakuStyle(density = next)
            },
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val filterItems = listOf(
                Triple("禁顶部", settings.danmakuBlockTop) {
                    val next = !settings.danmakuBlockTop
                    settingsStore?.setDanmakuBlockTop(next)
                    syncDanmakuStyle(blockTop = next)
                },
                Triple("禁底部", settings.danmakuBlockBottom) {
                    val next = !settings.danmakuBlockBottom
                    settingsStore?.setDanmakuBlockBottom(next)
                    syncDanmakuStyle(blockBottom = next)
                },
                Triple("禁彩色", settings.danmakuBlockColor) {
                    val next = !settings.danmakuBlockColor
                    settingsStore?.setDanmakuBlockColor(next)
                    syncDanmakuStyle(blockColor = next)
                },
            )
            filterItems.forEach { (label, active, toggle) ->
                BentoTileContainer(
                    active = active,
                    onClick = toggle,
                    modifier = Modifier
                        .weight(1f)
                        .height(34.dp),
                ) { focused ->
                    Box(
                        modifier = Modifier.fillMaxWidth().fillMaxHeight(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            fontSize = 12.sp,
                            fontWeight = if (active || focused) FontWeight.Bold else FontWeight.Medium,
                            color = when {
                                active -> CineArkGoldLight
                                focused -> Color.White
                                else -> CineArkOnDark.copy(alpha = 0.80f)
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
internal fun BentoSubtitleTab(
    subTracks: List<Pair<Int, String>>,
    selectedSub: Int?,
    controller: PlayerController,
    settings: AppSettingsStore.Settings,
    settingsStore: AppSettingsStore?,
    listScrollState: ScrollState,
    firstContentFocus: TrackedFocusRequester,
    focusTab: () -> Unit,
    onClosePanel: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            val subIdx = resolveBentoStepIndex(BENTO_SUB_SIZE_STEPS, settings.subtitleSize, 1)
            BentoCompactValueTile(
                title = "字号",
                value = settings.subtitleSize,
                stepTotal = BENTO_SUB_SIZE_STEPS.size,
                stepIndex = subIdx,
                focusRequester = firstContentFocus.requester,
                onMoveUp = focusTab,
                onMoveLeft = onClosePanel,
                onStep = { dir ->
                    val next = BENTO_SUB_SIZE_STEPS[(subIdx + dir + BENTO_SUB_SIZE_STEPS.size) % BENTO_SUB_SIZE_STEPS.size]
                    settingsStore?.setSubtitleSize(next)
                    controller.setAssFontScaleForLabel(next)
                },
                modifier = Modifier
                    .weight(1f)
                    .trackFocusAttachment(firstContentFocus.attachment),
            )

            val posIdx = resolveBentoStepIndex(BENTO_SUB_POS_STEPS, settings.subtitlePosition, 1)
            BentoCompactValueTile(
                title = "位置",
                value = settings.subtitlePosition,
                stepTotal = BENTO_SUB_POS_STEPS.size,
                stepIndex = posIdx,
                onMoveUp = focusTab,
                onStep = { dir ->
                    val next = BENTO_SUB_POS_STEPS[(posIdx + dir + BENTO_SUB_POS_STEPS.size) % BENTO_SUB_POS_STEPS.size]
                    settingsStore?.setSubtitlePosition(next)
                },
                modifier = Modifier.weight(1f),
            )

            val colorIdx = resolveBentoStepIndex(BENTO_SUB_COLOR_STEPS, settings.subtitleColor, 0)
            val colorSwatch = when (settings.subtitleColor) {
                "黄色" -> CineArkGoldLight
                "浅灰" -> Color(0xFFB8C0CE)
                else -> Color.White
            }
            BentoCompactValueTile(
                title = "颜色",
                value = settings.subtitleColor,
                stepTotal = BENTO_SUB_COLOR_STEPS.size,
                stepIndex = colorIdx,
                onMoveUp = focusTab,
                leadingIcon = {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(BentoPillShape)
                            .background(colorSwatch),
                    )
                },
                onStep = { dir ->
                    val next = BENTO_SUB_COLOR_STEPS[(colorIdx + dir + BENTO_SUB_COLOR_STEPS.size) % BENTO_SUB_COLOR_STEPS.size]
                    settingsStore?.setSubtitleColor(next)
                },
                modifier = Modifier.weight(1f),
            )
        }

        BentoOffsetStepperTile(
            offsetMs = controller.subtitleOffsetMs,
            onAdjust = { delta -> controller.adjustSubtitleOffsetMs(delta) },
            onReset = { controller.setSubtitleOffsetMs(0L) },
            stepMs = SUBTITLE_OFFSET_MICRO_STEP_MS,
            formatValue = ::formatSubtitleOffsetLabel,
            hintText = "← -0.1s · 确定归零 · +0.1s →",
            onMoveLeft = null,
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 240.dp)
                .verticalScroll(listScrollState)
                .padding(vertical = 2.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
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
internal fun BentoAudioTab(
    audioTracks: List<Pair<Int, String>>,
    selectedAud: Int?,
    controller: PlayerController,
    settings: AppSettingsStore.Settings,
    settingsStore: AppSettingsStore?,
    listScrollState: ScrollState,
    firstContentFocus: TrackedFocusRequester,
    focusTab: () -> Unit,
    onClosePanel: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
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
            focusRequester = firstContentFocus.requester,
            focusAttachment = firstContentFocus.attachment,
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
                .padding(vertical = 2.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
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
                        selected = isSel,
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
    focusAttachment: FocusAttachmentCounter? = null,
    onMoveUp: (() -> Unit)? = null,
    onMoveLeft: (() -> Unit)?,
    onSelectIndex: (Int) -> Unit,
) {
    BentoTileContainer(
        active = false,
        focusRequester = focusRequester,
        focusAttachment = focusAttachment,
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
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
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
                    .clip(RoundedCornerShape(9.dp))
                    .background(CineArkBg.copy(alpha = 0.25f))
                    .padding(2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                options.forEachIndexed { idx, step ->
                    val active = idx == selectedIndex
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(7.dp))
                            .background(if (active) ArkFocusBg else Color.Transparent)
                            .then(
                                if (active) Modifier.border(1.dp, CineArkGoldLight.copy(alpha = 0.55f), RoundedCornerShape(7.dp))
                                else Modifier,
                            )
                            .focusProperties { canFocus = false }
                            .clickable { onSelectIndex(idx) }
                            .padding(vertical = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = step,
                            fontSize = optionFontSize.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            color = if (active) CineArkGoldLight else CineArkOnDark.copy(alpha = 0.72f),
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}
