package app.cineark.tv.feature.search

import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkHintGrey
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassFill
import androidx.compose.runtime.DisposableEffect

/** 空态下的共享搜索历史区：展示最近确认搜索的关键词，支持点击重搜、单条删除与一键清空。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SearchHistorySection(
    history: List<String>,
    isCompactMobile: Boolean,
    firstItemFocus: FocusRequester,
    bottomPadding: androidx.compose.ui.unit.Dp,
    onSelect: (String) -> Unit,
    onRemove: (String) -> Unit,
    onClearAll: () -> Unit,
    onMoveUpFromHeader: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dimens = LocalArkDimens.current
    val itemFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    DisposableEffect(history) {
        itemFocusRequesters.keys.retainAll(history.toSet())
        onDispose {}
    }
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .then(if (isCompactMobile) Modifier.horizontalDisplayCutoutPadding() else Modifier)
            .padding(
                start = dimens.pageMarginHorizontal,
                end = dimens.pageMarginHorizontal,
                bottom = bottomPadding,
            ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.History,
                    contentDescription = null,
                    tint = ArkTextSecondary,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = "搜索历史",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = ArkTextSecondary,
                )
            }
            SearchHistoryClearButton(
                onClick = onClearAll,
                onMoveUp = onMoveUpFromHeader,
                onMoveDown = { runCatching { firstItemFocus.requestFocus() } },
            )
        }
        Spacer(Modifier.height(if (isCompactMobile) 12.dp else 14.dp))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(if (isCompactMobile) 8.dp else 10.dp),
            verticalArrangement = Arrangement.spacedBy(if (isCompactMobile) 8.dp else 10.dp),
        ) {
            history.forEachIndexed { index, term ->
                val chipFocus = if (index == 0) {
                    firstItemFocus
                } else {
                    itemFocusRequesters.getOrPut(term) { FocusRequester() }
                }
                SearchHistoryChip(
                    term = term,
                    focusRequester = chipFocus,
                    onClick = { onSelect(term) },
                    onRemove = { onRemove(term) },
                )
            }
        }
    }
}

@Composable
internal fun SearchHistoryClearButton(
    onClick: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.05f else 1f,
        animationSpec = SearchFocusScaleSpec,
        label = "searchHistoryClearScale",
    )
    Row(
        modifier = modifier
            .height(30.dp)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(SearchPillShape)
            .background(if (focused) ArkFocusBg else CineArkGlassFill, SearchPillShape)
            .border(1.dp, if (focused) Color.White else CineArkGlassBorder, SearchPillShape)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown) {
                    when (ev.key) {
                        Key.DirectionUp -> { onMoveUp(); true }
                        Key.DirectionDown -> { onMoveDown(); true }
                        else -> false
                    }
                } else false
            }
            .arkInteractive(onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = Icons.Filled.DeleteOutline,
            contentDescription = null,
            tint = if (focused) ArkFocusText else ArkTextSecondary,
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = "清空",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            color = if (focused) ArkFocusText else ArkTextSecondary,
        )
    }
}

@Composable
internal fun SearchHistoryChip(
    term: String,
    focusRequester: FocusRequester,
    onClick: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {

    Row(
        modifier = modifier
            .height(34.dp)
            .clip(SearchPillShape)
            .background(CineArkGlassFill, SearchPillShape)
            .border(1.dp, CineArkGlassBorder, SearchPillShape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .focusRequester(focusRequester)
                .arkInteractive(
                    onClick = onClick,
                    onLongClick = onRemove,
                    onLongClickLabel = "删除搜索历史",
                )
                .padding(start = 13.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                text = term,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
                color = ArkTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 200.dp),
            )
        }
        Box(
            modifier = Modifier
                .padding(end = 5.dp)
                .size(24.dp)
                .clip(CircleShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onRemove,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = "删除 $term",
                tint = ArkHintGrey,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}
