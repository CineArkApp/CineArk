package app.cineark.tv.feature.search

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.theme.ArkAccentGold
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkBorderStrong
import app.cineark.tv.core.ui.theme.CineArkControlHover
import app.cineark.tv.core.ui.theme.CineArkControlIdle
import app.cineark.tv.core.ui.theme.CineArkTextDim

@Composable
internal fun DirectArkSearchField(
    query: String,
    searching: Boolean,
    focusRequester: FocusRequester,
    onValueChange: (String) -> Unit,
    onSearch: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var containerFocused by remember { mutableStateOf(false) }
    Row(
        modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(SearchFieldShape)
            .background(if (containerFocused) CineArkControlHover else CineArkControlIdle)
            .border(
                width = if (containerFocused) 1.5.dp else 1.dp,
                color = if (containerFocused) ArkAccentGold else CineArkBorderStrong,
                shape = SearchFieldShape,
            )
            .padding(start = 14.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Filled.Search, contentDescription = null,
            tint = if (containerFocused) ArkAccentGold else ArkTextSecondary, modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(10.dp))
        BasicTextField(
            value = query, onValueChange = onValueChange, singleLine = true,
            cursorBrush = SolidColor(ArkAccentGold),
            textStyle = MaterialTheme.typography.titleMedium.copy(color = ArkTextPrimary),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch() }, onDone = { onSearch() }),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) Text("搜索电影、剧集...", style = MaterialTheme.typography.titleMedium, color = CineArkTextDim)
                    inner()
                }
            },
            modifier = Modifier.weight(1f).focusRequester(focusRequester).onFocusChanged { containerFocused = it.isFocused },
        )
        if (searching) {
            CircularProgressIndicator(
                color = ArkAccentGold, strokeWidth = 2.dp,
                modifier = Modifier.padding(horizontal = 6.dp).size(16.dp),
            )
        }
        if (query.isNotEmpty()) {
            Box(
                Modifier.padding(horizontal = 4.dp).size(28.dp).clip(CircleShape).background(CineArkBorderStrong)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClear),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.Close, contentDescription = "清除", tint = Color.White, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
internal fun SearchFieldActionButtons(
    onSearch: () -> Unit,
    onClear: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
) {
    var searchBtnFocused by remember { mutableStateOf(false) }
    val searchBtnScaleState = animateFloatAsState(
        targetValue = if (searchBtnFocused) 1.06f else 1f,
        animationSpec = SearchFocusScaleSpec, label = "searchBtnScale",
    )
    Box(
        Modifier
            .padding(start = 6.dp)
            .height(30.dp)
            .graphicsLayer { val s = searchBtnScaleState.value; scaleX = s; scaleY = s }
            .clip(SearchPillShape)
            .background(if (searchBtnFocused) ArkFocusBg else CineArkControlHover)
            .onFocusChanged { searchBtnFocused = it.isFocused || it.hasFocus }
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown) {
                    when (ev.key) {
                        Key.DirectionUp -> { onMoveUp(); true }
                        Key.DirectionDown -> { onMoveDown(); true }
                        else -> false
                    }
                } else false
            }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onSearch)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "搜索", style = MaterialTheme.typography.labelMedium,
            fontWeight = if (searchBtnFocused) FontWeight.Bold else FontWeight.Medium,
            color = if (searchBtnFocused) ArkFocusText else ArkTextPrimary,
        )
    }
    var clearFocused by remember { mutableStateOf(false) }
    val clearScaleState = animateFloatAsState(
        targetValue = if (clearFocused) 1.10f else 1f,
        animationSpec = SearchFocusScaleSpec, label = "searchClearScale",
    )
    Box(
        Modifier
            .padding(horizontal = 6.dp)
            .size(30.dp)
            .graphicsLayer { val s = clearScaleState.value; scaleX = s; scaleY = s }
            .clip(CircleShape)
            .background(if (clearFocused) ArkFocusBg else CineArkBorderStrong)
            .onFocusChanged { clearFocused = it.isFocused || it.hasFocus }
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown) {
                    when (ev.key) {
                        Key.DirectionUp -> { onMoveUp(); true }
                        Key.DirectionDown -> { onMoveDown(); true }
                        else -> false
                    }
                } else false
            }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClear),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Filled.Close, contentDescription = "清除",
            tint = if (clearFocused) ArkFocusText else Color.White, modifier = Modifier.size(18.dp),
        )
    }
}
