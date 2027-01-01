package app.cineark.tv.feature.search

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.theme.ArkAccentGold
import app.cineark.tv.core.ui.theme.ArkFocusBorder
import app.cineark.tv.core.ui.theme.ArkHintGrey
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkBorderSubtle
import app.cineark.tv.core.ui.theme.CineArkFocusSurface
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkTextDim
import app.cineark.tv.core.ui.theme.CinemaInputFieldIdleBg
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

/** 两段式全宽搜索输入框：浏览态不弹输入法，按确认键进入编辑态并唤起输入法；支持右侧搜索/清除按钮。 */
@Composable
internal fun ArkSearchField(
    query: String,
    modifier: Modifier = Modifier,
    searching: Boolean = false,
    focusRequester: FocusRequester,
    onValueChange: (String) -> Unit,
    onSearch: () -> Unit,
    onClear: () -> Unit,
    onMoveUp: () -> Unit = {},
    onMoveDown: () -> Unit = {},
) {
    val useDeferred = LocalArkUiProfile.current.useDeferredTextInput
    if (!useDeferred) {
        DirectArkSearchField(query, searching, focusRequester, onValueChange, onSearch, onClear, modifier)
        return
    }

    val inputFocus = remember { FocusRequester() }
    var containerFocused by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var exitingEdit by remember { mutableStateOf(false) }
    var inputEverFocused by remember(editing) { mutableStateOf(false) }
    val keyboardController = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()

    // 两帧零空窗交接：先将焦点归还给搜索框容器再卸载 BasicTextField，避免回车提交时掉空跳至顶栏账号。
    fun exitEditing(restoreFocus: Boolean = true, afterExit: (() -> Unit)? = null) {
        if (!editing && !exitingEdit) return
        exitingEdit = true
        keyboardController?.hide()
        scope.launch {
            withFrameNanos { }
            if (restoreFocus) runCatching { focusRequester.requestFocus() }
            editing = false
            exitingEdit = false
            if (afterExit != null) {
                withFrameNanos { }
                runCatching { afterExit() }
            }
        }
    }

    ArkBackHandler(enabled = editing) { exitEditing(restoreFocus = true) }
    LaunchedEffect(editing) {
        if (editing) {
            withFrameNanos { }
            runCatching { inputFocus.requestFocus() }
            keyboardController?.show()
        }
    }

    val highlighted = editing || containerFocused
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .height(47.dp)
                .clip(SearchFieldShape)
                .background(if (highlighted) CineArkFocusSurface else CinemaInputFieldIdleBg)
                .border(
                    width = if (highlighted) 2.dp else 1.dp,
                    color = when {
                        editing -> ArkAccentGold
                        containerFocused -> ArkFocusBorder
                        else -> CineArkGlassBorder
                    },
                    shape = SearchFieldShape,
                )
                .padding(start = 16.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Filled.Search, contentDescription = null,
                tint = if (highlighted) ArkAccentGold else ArkTextSecondary, modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(12.dp))
            Row(
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focusRequester)
                    .onFocusChanged { containerFocused = it.isFocused || it.hasFocus }
                    .onPreviewKeyEvent { event ->
                        if (!editing && event.type == KeyEventType.KeyDown) {
                            when (event.key) {
                                Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> { editing = true; true }
                                Key.DirectionUp -> { onMoveUp(); true }
                                Key.DirectionDown -> { onMoveDown(); true }
                                else -> false
                            }
                        } else false
                    }
                    .then(
                        if (!editing) {
                            Modifier
                                .semantics(mergeDescendants = true) {
                                    onClick(label = "编辑搜索词") {
                                        editing = true
                                        true
                                    }
                                }
                                .pointerInput(Unit) {
                                    detectTapGestures(onTap = { editing = true })
                                }
                        } else {
                            Modifier
                        },
                    )
                    .focusable(enabled = !editing || exitingEdit),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (!editing) {
                    Text(
                        text = query.ifEmpty { "搜索电影、剧集..." },
                        style = MaterialTheme.typography.titleMedium,
                        color = if (query.isEmpty()) CineArkTextDim else ArkTextPrimary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                    )
                    if (containerFocused && LocalArkUiProfile.current.isTv) {
                        Text(text = "确定输入", style = MaterialTheme.typography.labelSmall, color = ArkHintGrey)
                    }
                } else {
                    BasicTextField(
                        value = query, onValueChange = onValueChange, singleLine = true,
                        cursorBrush = SolidColor(ArkAccentGold),
                        textStyle = MaterialTheme.typography.titleMedium.copy(color = ArkTextPrimary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = { exitEditing(restoreFocus = true, afterExit = onSearch) },
                            onDone = { exitEditing(restoreFocus = true, afterExit = onSearch) },
                        ),
                        decorationBox = { inner ->
                            Box(contentAlignment = Alignment.CenterStart) {
                                if (query.isEmpty()) Text("搜索电影、剧集...", style = MaterialTheme.typography.titleMedium, color = CineArkTextDim)
                                inner()
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(inputFocus)
                            .onFocusChanged { st ->
                                if (st.isFocused) inputEverFocused = true
                                else if (inputEverFocused && !exitingEdit) {
                                    editing = false
                                    keyboardController?.hide()
                                }
                            }
                            .onPreviewKeyEvent { event ->
                                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                when {
                                    (event.key == Key.Enter || event.key == Key.NumPadEnter) && query.isNotBlank() -> {
                                        exitEditing(restoreFocus = true, afterExit = onSearch)
                                        true
                                    }
                                    event.key == Key.DirectionUp -> { exitEditing(restoreFocus = true, afterExit = onMoveUp); true }
                                    event.key == Key.DirectionDown -> { exitEditing(restoreFocus = true, afterExit = onMoveDown); true }
                                    event.key == Key.Escape -> { exitEditing(restoreFocus = true); true }
                                    else -> false
                                }
                            },
                    )
                }
            }
            if (searching) {
                CircularProgressIndicator(
                    color = ArkAccentGold, strokeWidth = 2.dp,
                    modifier = Modifier.padding(start = 8.dp).size(16.dp),
                )
            }
        }
        if (query.isNotEmpty()) {
            SearchFieldActionButtons(
                onSearch = { keyboardController?.hide(); onSearch() },
                onClear = onClear, onMoveUp = onMoveUp, onMoveDown = onMoveDown,
            )
        }
    }
}

/** 空态：正中大号暗灰放大镜 + 提示文字。 */
@Composable
internal fun SearchEmptyState(bottomPadding: Dp = 0.dp) {
    Box(Modifier.fillMaxSize().padding(bottom = bottomPadding), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Filled.Search, contentDescription = null, tint = CineArkBorderSubtle, modifier = Modifier.size(96.dp))
            Spacer(Modifier.height(18.dp))
            Text("搜索电影、剧集...", style = MaterialTheme.typography.titleMedium, color = CineArkTextDim)
        }
    }
}
