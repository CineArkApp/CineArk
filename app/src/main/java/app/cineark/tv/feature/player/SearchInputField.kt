package app.cineark.tv.feature.player

import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.theme.ArkAccentGold
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkHintGrey
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkBorderStrong
import app.cineark.tv.core.ui.theme.CineArkBorderSubtle
import app.cineark.tv.core.ui.theme.CineArkControlHover
import app.cineark.tv.core.ui.theme.CineArkControlIdle
import app.cineark.tv.core.ui.theme.CineArkTextDim
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

/** 两段式全宽搜索输入框：浏览态不弹输入法，按确认键进入编辑态并唤起输入法；支持右侧搜索/清除按钮。 */
@Composable
internal fun ArkSearchField(
    query: String,
    searching: Boolean = false,
    focusRequester: FocusRequester,
    onValueChange: (String) -> Unit,
    onSearch: () -> Unit,
    onClear: () -> Unit,
    onMoveUp: () -> Unit = {},
    onMoveDown: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val useDeferred = LocalArkUiProfile.current.useDeferredTextInput
    val inputFocus = remember { FocusRequester() }
    var containerFocused by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var inputEverFocused by remember(editing) { mutableStateOf(false) }
    val keyboardController = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()

    fun exitEditing(afterExit: (() -> Unit)? = null) {
        editing = false
        keyboardController?.hide()
        scope.launch {
            yield()
            runCatching {
                if (afterExit != null) afterExit() else focusRequester.requestFocus()
            }
        }
    }

    if (!useDeferred) {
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
                imageVector = Icons.Filled.Search,
                contentDescription = null,
                tint = if (containerFocused) ArkAccentGold else ArkTextSecondary,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(10.dp))
            BasicTextField(
                value = query,
                onValueChange = onValueChange,
                singleLine = true,
                cursorBrush = SolidColor(ArkAccentGold),
                textStyle = MaterialTheme.typography.titleMedium.copy(color = ArkTextPrimary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = { onSearch() },
                    onDone = { onSearch() },
                ),
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) {
                            Text(
                                "搜索电影、剧集...",
                                style = MaterialTheme.typography.titleMedium,
                                color = CineArkTextDim,
                            )
                        }
                        inner()
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focusRequester)
                    .onFocusChanged { containerFocused = it.isFocused },
            )
            if (searching) {
                CircularProgressIndicator(
                    color = ArkAccentGold,
                    strokeWidth = 2.dp,
                    modifier = Modifier
                        .padding(horizontal = 6.dp)
                        .size(16.dp),
                )
            }
            if (query.isNotEmpty()) {
                Box(
                    Modifier
                        .padding(horizontal = 4.dp)
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(CineArkBorderStrong)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onClear,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = "清除",
                        tint = Color.White,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
        return
    }

    ArkBackHandler(enabled = editing) { exitEditing() }

    LaunchedEffect(editing) {
        if (editing) {
            yield()
            runCatching { inputFocus.requestFocus() }
            keyboardController?.show()
        }
    }

    val highlighted = editing || containerFocused
    Row(
        modifier
            .fillMaxWidth()
            .height(47.dp)
            .clip(SearchFieldShape)
            .background(if (highlighted) CineArkControlHover else CineArkControlIdle)
            .border(
                width = if (highlighted) 2.dp else 1.dp,
                color = when {
                    editing -> ArkAccentGold
                    containerFocused -> ArkFocusBg
                    else -> CineArkBorderStrong
                },
                shape = SearchFieldShape,
            )
            .padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Filled.Search,
            contentDescription = null,
            tint = if (highlighted) ArkAccentGold else ArkTextSecondary,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(12.dp))
        Row(
            modifier = Modifier
                .weight(1f)
                .focusRequester(focusRequester)
                .onFocusChanged { containerFocused = it.isFocused }
                .onPreviewKeyEvent { event ->
                    if (!editing && event.type == KeyEventType.KeyDown) {
                        when (event.key) {
                            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                                editing = true
                                true
                            }
                            Key.DirectionUp -> {
                                onMoveUp()
                                true
                            }
                            Key.DirectionDown -> {
                                onMoveDown()
                                true
                            }
                            else -> false
                        }
                    } else false
                }
                .clickable(
                    enabled = !editing,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) { editing = true }
                .focusable(enabled = !editing),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!editing) {
                Text(
                    text = query.ifEmpty { "搜索电影、剧集..." },
                    style = MaterialTheme.typography.titleMedium,
                    color = if (query.isEmpty()) CineArkTextDim else ArkTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (containerFocused && LocalArkUiProfile.current.isTv) {
                    Text(
                        text = "确定输入",
                        style = MaterialTheme.typography.labelSmall,
                        color = ArkHintGrey,
                    )
                }
            } else {
                BasicTextField(
                    value = query,
                    onValueChange = onValueChange,
                    singleLine = true,
                    cursorBrush = SolidColor(ArkAccentGold),
                    textStyle = MaterialTheme.typography.titleMedium.copy(color = ArkTextPrimary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = { exitEditing(afterExit = onSearch) },
                        onDone = { exitEditing(afterExit = onSearch) },
                    ),
                    decorationBox = { inner ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (query.isEmpty()) {
                                Text(
                                    "搜索电影、剧集...",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = CineArkTextDim,
                                )
                            }
                            inner()
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(inputFocus)
                        .onFocusChanged { st ->
                            if (st.isFocused) {
                                inputEverFocused = true
                            } else if (inputEverFocused) {
                                editing = false
                                keyboardController?.hide()
                            }
                        }
                        .onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when {
                                (event.key == Key.Enter || event.key == Key.NumPadEnter) && query.isNotBlank() -> {
                                    exitEditing(afterExit = onSearch)
                                    true
                                }
                                event.key == Key.DirectionUp -> {
                                    exitEditing(afterExit = onMoveUp)
                                    true
                                }
                                event.key == Key.DirectionDown -> {
                                    exitEditing(afterExit = onMoveDown)
                                    true
                                }
                                event.key == Key.Escape -> {
                                    exitEditing()
                                    true
                                }
                                else -> false
                            }
                        },
                )
            }
        }
        if (searching) {
            CircularProgressIndicator(
                color = ArkAccentGold,
                strokeWidth = 2.dp,
                modifier = Modifier
                    .padding(horizontal = 6.dp)
                    .size(16.dp),
            )
        }
        if (query.isNotEmpty()) {
            var searchBtnFocused by remember { mutableStateOf(false) }
            val searchBtnScaleState = animateFloatAsState(
                targetValue = if (searchBtnFocused) 1.06f else 1f,
                animationSpec = SearchFocusScaleSpec,
                label = "searchBtnScale",
            )
            Box(
                Modifier
                    .padding(start = 6.dp)
                    .height(30.dp)
                    .graphicsLayer {
                        val s = searchBtnScaleState.value
                        scaleX = s
                        scaleY = s
                    }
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
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {
                            keyboardController?.hide()
                            onSearch()
                        },
                    )
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "搜索",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (searchBtnFocused) FontWeight.Bold else FontWeight.Medium,
                    color = if (searchBtnFocused) ArkFocusText else ArkTextPrimary,
                )
            }
            var clearFocused by remember { mutableStateOf(false) }
            val clearScaleState = animateFloatAsState(
                targetValue = if (clearFocused) 1.10f else 1f,
                animationSpec = SearchFocusScaleSpec,
                label = "searchClearScale",
            )
            Box(
                Modifier
                    .padding(horizontal = 6.dp)
                    .size(30.dp)
                    .graphicsLayer {
                        val s = clearScaleState.value
                        scaleX = s
                        scaleY = s
                    }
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
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onClear,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = "清除",
                    tint = if (clearFocused) ArkFocusText else Color.White,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

/** 空态：正中大号暗灰放大镜 + 提示文字。 */
@Composable
internal fun SearchEmptyState(bottomPadding: androidx.compose.ui.unit.Dp = 0.dp) {
    Box(Modifier.fillMaxSize().padding(bottom = bottomPadding), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                Icons.Filled.Search,
                contentDescription = null,
                tint = CineArkBorderSubtle,
                modifier = Modifier.size(96.dp),
            )
            Spacer(Modifier.height(18.dp))
            Text(
                "搜索电影、剧集...",
                style = MaterialTheme.typography.titleMedium,
                color = CineArkTextDim,
            )
        }
    }
}

