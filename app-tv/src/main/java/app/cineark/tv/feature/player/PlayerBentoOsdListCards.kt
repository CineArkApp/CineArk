package app.cineark.tv.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkOnDark
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.FocusAttachmentCounter

@Composable
internal fun BentoListCard(
    title: String,
    subtitle: String? = null,
    badges: List<String> = emptyList(),
    badgeRight: String? = null,
    selected: Boolean,
    useSapphireActive: Boolean = false,
    focusRequester: FocusRequester? = null,
    focusAttachment: FocusAttachmentCounter? = null,
    onMoveUp: (() -> Unit)? = null,
    onMoveLeft: (() -> Unit)? = null,
    subtitleContent: (@Composable (focused: Boolean) -> Unit)? = null,
    onClick: () -> Unit,
) {
    BentoTileContainer(
        active = useSapphireActive && selected,
        focusRequester = focusRequester,
        focusAttachment = focusAttachment,
        onMoveUp = onMoveUp,
        onMoveLeft = onMoveLeft,
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
    ) { focused ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontSize = 13.5.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitleContent != null) {
                    subtitleContent(focused)
                } else if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = ArkTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            badges.forEach { b ->
                Box(
                    modifier = Modifier
                        .clip(BentoBadgeShape)
                        .background(CineArkGlassHighlight)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(b, fontSize = 10.sp, color = CineArkOnDark.copy(alpha = 0.88f), maxLines = 1)
                }
            }
            when {
                !badgeRight.isNullOrBlank() -> Box(
                    modifier = Modifier
                        .clip(BentoPillShape)
                        .background(if (selected) ArkFocusBg else CineArkGlassBorder)
                        .then(
                            if (selected) Modifier.border(1.dp, CineArkGoldLight.copy(alpha = 0.55f), BentoPillShape)
                            else Modifier,
                        )
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text(
                        badgeRight,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (selected) CineArkGoldLight else Color.White,
                    )
                }
                selected -> Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "已选中",
                    tint = CineArkPrimary,
                    modifier = Modifier.size(17.dp),
                )
            }
        }
    }
}

@Composable
internal fun BentoActionValueTile(
    title: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    onMoveUp: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    BentoTileContainer(
        active = false,
        focusRequester = focusRequester,
        onMoveUp = onMoveUp,
        onClick = onClick,
        modifier = modifier.height(64.dp),
    ) { _ ->
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(title, style = MaterialTheme.typography.labelSmall, color = CineArkOnDark.copy(alpha = 0.65f), maxLines = 1)
            Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = accent, maxLines = 1)
        }
    }
}

@Composable
internal fun BentoBackTile(
    label: String,
    onClick: () -> Unit,
) {
    BentoTileContainer(
        active = false,
        onMoveLeft = onClick,
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
    ) { _ ->
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 9.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontSize = 12.5.sp,
                color = CineArkGoldLight,
            )
        }
    }
}

@Composable
internal fun BentoOffsetStepperTile(
    offsetMs: Long,
    onAdjust: (Long) -> Unit,
    onReset: () -> Unit,
    stepMs: Long = DANMAKU_OFFSET_FINE_STEP_MS,
    formatValue: (Long) -> String = ::formatDanmakuOffsetLabel,
    hintText: String = "← -0.5s · 确定归零 · +0.5s →",
    onMoveLeft: (() -> Unit)? = null,
) {
    BentoTileContainer(
        active = offsetMs != 0L,
        onMoveLeft = onMoveLeft,
        onKeyEvent = { event ->
            when (event.key) {
                Key.DirectionLeft -> {
                    onAdjust(-stepMs)
                    true
                }
                Key.DirectionRight -> {
                    onAdjust(+stepMs)
                    true
                }
                else -> false
            }
        },
        onClick = onReset,
        modifier = Modifier.fillMaxWidth(),
    ) { _ ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "时间偏移",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = CineArkOnDark.copy(alpha = 0.88f),
                )
                Text(
                    text = formatValue(offsetMs),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (offsetMs == 0L) Color.White else CineArkGoldLight,
                )
            }
            Text(
                text = hintText,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 11.sp,
                color = ArkTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun BentoMiniPillButton(
    label: String,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    onClick: () -> Unit,
) {
    BentoTileContainer(
        active = highlighted,
        onClick = onClick,
        modifier = modifier.height(36.dp),
    ) { _ ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (highlighted) CineArkGoldLight else Color.White,
                maxLines = 1,
            )
        }
    }
}

/**
 * TV 两段式弹幕搜索输入框：
 * - 浏览态：仅聚焦外层容器，不主动弹出软键盘；按确定切入编辑态。
 * - 编辑态：聚焦 BasicTextField 并唤起输入法；按搜索/完成触发查询，按返回仅退出编辑态。
 */
@Composable
internal fun BentoDanmakuSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    onMoveUp: (() -> Unit)? = null,
) {
    val isTv = LocalArkUiProfile.current.isTv
    var editing by remember { mutableStateOf(!isTv) }
    var awaitingInnerFocus by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    var restoreFocusTick by remember { mutableIntStateOf(0) }
    val innerFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(editing) {
        if (editing && isTv) {
            try {
                requestFocusAfterAttach(innerFocus)
                keyboard?.show()
            } finally {
                awaitingInnerFocus = false
            }
        } else {
            awaitingInnerFocus = false
        }
    }
    LaunchedEffect(restoreFocusTick) {
        if (restoreFocusTick > 0 && isTv && !editing) {
            focusRequester?.let { requestFocusAfterAttach(it) }
        }
    }

    ArkBackHandler(enabled = isTv && editing) {
        awaitingInnerFocus = false
        editing = false
        keyboard?.hide()
        restoreFocusTick += 1
    }

    Box(
        modifier = modifier
            .height(42.dp)
            .clip(BentoTileShape)
            .background(if (focused || editing) BentoTileFocusBrush else BentoTileIdleBrush)
            .then(
                if (focused || editing) {
                    Modifier.border(width = 2.dp, color = CineArkGoldLight, shape = BentoTileShape)
                } else {
                    Modifier
                },
            )
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { st ->
                focused = st.isFocused || st.hasFocus
                if (!st.hasFocus && isTv && editing && !awaitingInnerFocus) {
                    editing = false
                    keyboard?.hide()
                }
            }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                if (editing && isTv) {
                    when (event.key) {
                        Key.Back, Key.Escape -> {
                            awaitingInnerFocus = false
                            editing = false
                            keyboard?.hide()
                            restoreFocusTick += 1
                            true
                        }
                        else -> false
                    }
                } else {
                    when (event.key) {
                        Key.DirectionUp -> if (onMoveUp != null) { onMoveUp(); true } else false
                        Key.Enter, Key.DirectionCenter, Key.NumPadEnter -> {
                            awaitingInnerFocus = true
                            editing = true
                            true
                        }
                        else -> false
                    }
                }
            }
            .then(
                if (!editing) {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {
                            awaitingInnerFocus = true
                            editing = true
                        },
                    )
                } else if (awaitingInnerFocus) {
                    Modifier.focusable()
                } else Modifier,
            )
            .padding(horizontal = 11.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = null,
                tint = if (focused || editing) CineArkGoldLight else ArkTextSecondary,
                modifier = Modifier.size(16.dp),
            )
            if (!editing) {
                Text(
                    text = value.ifBlank { "按确定输入片名" },
                    style = MaterialTheme.typography.bodyMedium,
                    fontSize = 13.sp,
                    color = if (value.isBlank()) ArkTextSecondary else Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            } else {
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    cursorBrush = SolidColor(CineArkGoldLight),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 13.sp,
                        color = Color.White,
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            if (isTv) {
                                editing = false
                                restoreFocusTick += 1
                            }
                            keyboard?.hide()
                            onSubmit()
                        },
                        onDone = {
                            if (isTv) {
                                editing = false
                                restoreFocusTick += 1
                            }
                            keyboard?.hide()
                            onSubmit()
                        },
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(innerFocus),
                )
            }
        }
    }
}
