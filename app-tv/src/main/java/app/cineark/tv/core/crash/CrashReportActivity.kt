package app.cineark.tv.core.crash

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.theme.ArkBgDeep
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CardIdleBg
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkTheme
import kotlinx.coroutines.launch
import java.io.File

/**
 * TV 崩溃详情展示页（独立 `:crash` 进程）：
 * 支持遥控器左右切换操作胶囊、上下方向键与翻页键平滑滚动完整崩溃堆栈。
 */
class CrashReportActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val crashPath = intent.getStringExtra(CrashHandler.EXTRA_CRASH_FILE)
        val content = crashPath?.let { runCatching { File(it).readText() }.getOrNull() }
            ?: "未找到崩溃日志"
        setContent {
            CineArkTheme {
                CrashReportScreen(
                    content = content,
                    onCopy = {
                        runCatching {
                            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("CineArk Crash Log", content))
                            Toast.makeText(this, "崩溃日志已复制", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onClose = { finish() },
                )
            }
        }
    }
}

private val CrashActionPillShape = RoundedCornerShape(12.dp)
private val CrashReaderShape = RoundedCornerShape(16.dp)

@Composable
private fun CrashReportScreen(
    content: String,
    onCopy: () -> Unit,
    onClose: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()
    val stepPx = with(LocalDensity.current) { 110.dp.roundToPx() }
    val pagePx = with(LocalDensity.current) { 240.dp.roundToPx() }
    val copyFocus = remember { FocusRequester() }
    val readerFocus = remember { FocusRequester() }
    var readerFocused by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        runCatching { copyFocus.requestFocus() }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = ArkBgDeep) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 40.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "CineArk 发生崩溃",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = ArkTextPrimary,
                    )
                    Text(
                        text = "已脱敏保存崩溃摘要。按 ↓ 进入正文并用 ↑↓ 翻阅堆栈，按返回键关闭。",
                        style = MaterialTheme.typography.bodySmall,
                        color = ArkTextSecondary,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TvCrashActionPill(
                        text = "复制日志",
                        primary = true,
                        onClick = onCopy,
                        modifier = Modifier.focusRequester(copyFocus),
                    )
                    TvCrashActionPill(
                        text = "关闭",
                        primary = false,
                        onClick = onClose,
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(CrashReaderShape)
                    .background(CardIdleBg)
                    .border(
                        width = if (readerFocused) 1.5.dp else 1.dp,
                        color = if (readerFocused) CineArkGoldLight.copy(alpha = 0.88f) else ArkTextSecondary.copy(alpha = 0.22f),
                        shape = CrashReaderShape,
                    )
                    .focusRequester(readerFocus)
                    .onFocusChanged { readerFocused = it.isFocused }
                    .onPreviewKeyEvent { ev ->
                        if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (ev.key) {
                            Key.DirectionDown -> {
                                if (scrollState.value < scrollState.maxValue) {
                                    scope.launch {
                                        scrollState.animateScrollTo((scrollState.value + stepPx).coerceAtMost(scrollState.maxValue))
                                    }
                                }
                                true
                            }
                            Key.DirectionUp -> {
                                if (scrollState.value > 0) {
                                    scope.launch {
                                        scrollState.animateScrollTo((scrollState.value - stepPx).coerceAtLeast(0))
                                    }
                                    true
                                } else {
                                    false
                                }
                            }
                            Key.PageDown -> {
                                scope.launch {
                                    scrollState.animateScrollTo((scrollState.value + pagePx).coerceAtMost(scrollState.maxValue))
                                }
                                true
                            }
                            Key.PageUp -> {
                                scope.launch {
                                    scrollState.animateScrollTo((scrollState.value - pagePx).coerceAtLeast(0))
                                }
                                true
                            }
                            else -> false
                        }
                    }
                    .focusable()
                    .verticalScroll(scrollState)
                    .padding(18.dp),
            ) {
                Text(
                    text = content,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = ArkTextPrimary,
                )
            }
        }
    }
}

@Composable
private fun TvCrashActionPill(
    text: String,
    primary: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val bg = when {
        focused -> CineArkGoldLight
        primary -> CineArkGoldLight.copy(alpha = 0.18f)
        else -> CardIdleBg
    }
    val fg = when {
        focused -> ArkBgDeep
        primary -> CineArkGoldLight
        else -> ArkTextPrimary
    }
    val borderColor = when {
        focused -> CineArkGoldLight
        primary -> CineArkGoldLight.copy(alpha = 0.55f)
        else -> ArkTextSecondary.copy(alpha = 0.35f)
    }
    Box(
        modifier = modifier
            .clip(CrashActionPillShape)
            .background(bg)
            .border(1.5.dp, borderColor, CrashActionPillShape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = fg,
        )
    }
}
